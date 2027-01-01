package com.example.data.media

import android.content.Context
import android.net.Uri
import android.webkit.CookieManager
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import com.example.data.local.MediaDao
import com.example.data.local.MediaRepository
import com.example.data.local.StorageDestination
import com.example.data.model.DownloadMediaType
import com.example.data.model.DownloadStatus
import com.example.data.model.ExtractionStatus
import com.example.data.model.YouTubeFeedClip
import com.example.data.remote.BackgroundWebCaptureEngine
import com.example.data.remote.JsCipherEngine
import com.example.data.remote.UmpDemuxer
import com.example.data.remote.WebViewStreamExtractor
import com.example.data.remote.YouTubeFeedService
import com.example.data.remote.appendPoTokenIfMissing
import com.example.data.remote.isProgressiveVideoPlaybackUrl
import com.example.data.remote.isStreamUrlUnexpired
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.PushbackInputStream
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext

enum class CacheJobState {
    QUEUED,
    RESOLVING,
    CACHING,
    EXPORTING,
    EXTRACTING_AUDIO,
    COMPLETED,
    FAILED
}

data class ClipCacheJob(
    val clipId: String,
    val title: String,
    val state: CacheJobState,
    val progressPercent: Int = 0,
    val cachedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val autoSaveToStorage: Boolean = true,
    val autoExtractAudio: Boolean = false,
    val preferAudioOnly: Boolean = false,
    val errorMessage: String? = null
) {
    val isActive: Boolean
        get() = state == CacheJobState.QUEUED ||
            state == CacheJobState.RESOLVING ||
            state == CacheJobState.CACHING ||
            state == CacheJobState.EXPORTING ||
            state == CacheJobState.EXTRACTING_AUDIO
}

internal fun computeWriterProgressPercent(bytesCached: Long, requestLength: Long): Int {
    return when {
        requestLength > 0L && bytesCached >= requestLength -> 100
        requestLength > 0L -> ((bytesCached * 100L) / requestLength).toInt().coerceIn(0, 99)
        bytesCached > 0L -> 50
        else -> 0
    }
}

internal fun countActiveCacheJobs(jobs: Map<String, ClipCacheJob>): Int {
    return jobs.values.count { it.isActive }
}

@OptIn(UnstableApi::class)
class BatchCacheManager(
    private val context: Context,
    private val repository: MediaRepository,
    private val mediaDao: MediaDao,
    private val feedService: YouTubeFeedService,
    private val webViewExtractor: WebViewStreamExtractor? = null,
    private val audioExtractor: AudioExtractor,
    private val scope: CoroutineScope,
    private val onNotify: (String) -> Unit,
    private val getAudioQualityKbps: () -> Int,
    private val getMaxCacheSizeGb: () -> Int = { 10 },
    private val getRemoveFromCacheAfterDownload: () -> Boolean = { true },
    private val getDefaultStorageDestination: () -> StorageDestination = { StorageDestination.APP_STORAGE },
    private val getCustomStorageTreeUri: () -> String? = { null },
    private val getCustomStorageFolderLabel: () -> String? = { null },
    private val getPreferredDownloadQuality: () -> com.example.data.local.DownloadQuality = { com.example.data.local.DownloadQuality.AUTO },
    private val onCacheLimitReached: (clipTitle: String, usedBytes: Long, limitBytes: Long) -> Unit = { _, _, _ -> },
    private val onClipSucceeded: (clipId: String) -> Unit = {},
    private val onClipFailed: (
        clip: YouTubeFeedClip,
        autoSaveToStorage: Boolean,
        autoExtractAudio: Boolean,
        preferAudioOnly: Boolean,
        errorMessage: String
    ) -> Unit = { _, _, _, _, _ -> },
    private val maxConcurrent: Int = 3
) {
    private val semaphore = Semaphore(permits = maxConcurrent)
    private val resolveSemaphore = Semaphore(permits = 1)
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val activeWriters = ConcurrentHashMap<String, CacheWriter>()
    private val activeClips = ConcurrentHashMap<String, YouTubeFeedClip>()

    private val _jobs = MutableStateFlow<Map<String, ClipCacheJob>>(emptyMap())
    val jobs: StateFlow<Map<String, ClipCacheJob>> = _jobs.asStateFlow()

    private val _diagnostics = MutableStateFlow<List<CacheDownloadDiagnosticEntry>>(emptyList())
    val diagnostics: StateFlow<List<CacheDownloadDiagnosticEntry>> = _diagnostics.asStateFlow()

    fun recordDiagnostic(entry: CacheDownloadDiagnosticEntry) {
        _diagnostics.update { current ->
            val withoutSameClip = current.filterNot { it.clipId == entry.clipId }
            (listOf(entry) + withoutSameClip).take(40)
        }
        if (entry.stage == CacheDownloadStage.FAILED) {
            val contextBlock = buildString {
                appendLine("Clip ID: ${entry.clipId}")
                if (!entry.sourceLabel.isNullOrBlank()) appendLine("Source: ${entry.sourceLabel}")
                if (!entry.streamDebugSummary.isNullOrBlank()) appendLine(entry.streamDebugSummary.trim())
                if (!entry.attemptDetails.isNullOrBlank()) appendLine(entry.attemptDetails.trim())
            }.trim().takeIf { it.isNotEmpty() }
            AppErrorLogger.recordMessage(
                category = AppErrorCategory.DOWNLOAD,
                title = entry.title,
                message = entry.errorMessage?.takeIf { it.isNotBlank() } ?: entry.statusHeadline,
                stackTrace = entry.stackTrace.orEmpty(),
                contextDetails = contextBlock,
                dedupeKey = "download_${entry.clipId}"
            )
        }
    }

    fun clearDiagnostics() {
        _diagnostics.value = emptyList()
    }

    fun getClipForJob(clipId: String): YouTubeFeedClip? = activeClips[clipId]

    fun enqueueClips(
        clips: List<YouTubeFeedClip>,
        autoSaveToStorage: Boolean,
        autoExtractAudio: Boolean,
        forceRedownload: Boolean = false,
        preferAudioOnly: Boolean = false
    ): Int {
        val effectivePreferAudio = preferAudioOnly ||
            getPreferredDownloadQuality() == com.example.data.local.DownloadQuality.AUDIO_ONLY
        val uniqueClips = clips.distinctBy { it.id }
        var scheduledCount = 0
        for (clip in uniqueClips) {
            val current = _jobs.value[clip.id]
            if (current != null && current.isActive) {
                continue
            }
            scheduledCount++
            activeClips[clip.id] = clip
            upsertJob(
                ClipCacheJob(
                    clipId = clip.id,
                    title = clip.title,
                    state = CacheJobState.QUEUED,
                    progressPercent = 0,
                    autoSaveToStorage = autoSaveToStorage || autoExtractAudio || effectivePreferAudio,
                    autoExtractAudio = autoExtractAudio,
                    preferAudioOnly = effectivePreferAudio
                )
            )
            val job = scope.launch(Dispatchers.IO) {
                try {
                    semaphore.withPermit {
                        runSingleClipPipeline(
                            clip = clip,
                            autoSaveToStorage = autoSaveToStorage || autoExtractAudio || effectivePreferAudio,
                            autoExtractAudio = autoExtractAudio && !effectivePreferAudio,
                            forceRedownload = forceRedownload,
                            preferAudioOnly = effectivePreferAudio
                        )
                    }
                } finally {
                    activeJobs.remove(clip.id)
                    activeWriters.remove(clip.id)
                }
            }
            activeJobs[clip.id] = job
        }
        if (scheduledCount > 0) {
            AppCache.notifyCacheChanged()
        }
        return scheduledCount
    }

    fun cancelClip(clipId: String) {
        activeWriters.remove(clipId)?.cancel()
        activeJobs.remove(clipId)?.cancel()
        _jobs.update { it - clipId }
        AppCache.notifyCacheChanged()
    }

    fun cancelAllActive() {
        val ids = activeJobs.keys.toList()
        ids.forEach { id ->
            activeWriters.remove(id)?.cancel()
            activeJobs.remove(id)?.cancel()
        }
        _jobs.update { current ->
            current.filterValues { !it.isActive }
        }
        AppCache.notifyCacheChanged()
    }

    fun clearFinishedJobs() {
        _jobs.update { current ->
            current.filterValues { it.isActive }
        }
    }

    private suspend fun runSingleClipPipeline(
        clip: YouTubeFeedClip,
        autoSaveToStorage: Boolean,
        autoExtractAudio: Boolean,
        forceRedownload: Boolean = false,
        preferAudioOnly: Boolean = false
    ) {
        val appContext = context.applicationContext
        var lastSourceLabel: String? = null
        val accumulatedTrace = mutableListOf<String>()
        var lastStackTrace: String? = null
        var lastDownloadErrorMsg: String? = null
        var lastDownloadSourceLabel: String? = null
        var resolvedForSummary: ResolvedCacheStream? = null

        fun buildCurrentDebugSummary(): String {
            val webSnap = clip.youtubeVideoId?.let { yt ->
                AppCache.getWebCaptureSnapshot(appContext, clip.id, yt)
            } ?: AppCache.getWebCaptureSnapshot(appContext, clip.id, null)
            return buildStreamDebugSummary(
                signedIn = !feedService.getYouTubeCookieHeader().isNullOrBlank(),
                webCapture = webSnap,
                resolved = resolvedForSummary
            )
        }

        recordDiagnostic(
            CacheDownloadDiagnosticEntry(
                clipId = clip.id,
                title = clip.title,
                stage = CacheDownloadStage.IN_PROGRESS,
                statusHeadline = "Preparing cache job...",
                streamDebugSummary = buildCurrentDebugSummary()
            )
        )
        try {
            val existing = repository.getMediaById(clip.id)
            val existingOfflineVideo = existing?.localVideoPath?.let(::File)
            val hasHealthyOfflineVideo = !preferAudioOnly &&
                existing?.isOfflineVideoAvailable == true &&
                isValidLocalMediaFile(
                    file = existingOfflineVideo,
                    expectedDurationSeconds = clip.durationSeconds,
                    isAudioOnly = false
                )

            if (!preferAudioOnly && (forceRedownload || (existingOfflineVideo != null && existingOfflineVideo.exists() && !hasHealthyOfflineVideo))) {
                if (existingOfflineVideo != null && existingOfflineVideo.exists()) {
                    runCatching { existingOfflineVideo.delete() }
                }
                // Clear buffered media bytes while keeping any live Web Player captured URLs/tokens for this attempt
                AppCache.clearBufferedCacheOnly(
                    context = appContext,
                    clipId = clip.id,
                    directStreamUrl = clip.directStreamUrl ?: existing?.directStreamUrl,
                    youtubeVideoId = clip.youtubeVideoId ?: existing?.youtubeVideoId
                )
            } else if (hasHealthyOfflineVideo && existingOfflineVideo != null) {
                if (autoExtractAudio && !existing.isOfflineAudioAvailable) {
                    extractAudioForItem(clip.id, existing, existingOfflineVideo.absolutePath)
                }
                if (getRemoveFromCacheAfterDownload()) {
                    AppCache.removeClipFromCache(
                        context = appContext,
                        clipId = clip.id,
                        directStreamUrl = existing.directStreamUrl,
                        youtubeVideoId = clip.youtubeVideoId ?: existing.youtubeVideoId
                    )
                }
                val fileSize = existingOfflineVideo.length()
                val savedLabel = existing.savedLocationLabel
                    ?.takeIf { it.isNotBlank() }
                    ?: "App Offline Storage (offline_videos/${existingOfflineVideo.name})"
                updateJob(clip.id) {
                    it.copy(
                        state = CacheJobState.COMPLETED,
                        progressPercent = 100,
                        cachedBytes = fileSize,
                        totalBytes = fileSize,
                        errorMessage = null
                    )
                }
                recordDiagnostic(
                    CacheDownloadDiagnosticEntry(
                        clipId = clip.id,
                        title = clip.title,
                        stage = CacheDownloadStage.SUCCESS,
                        statusHeadline = "Already downloaded offline",
                        sourceLabel = "Local Offline File",
                        cacheOk = !getRemoveFromCacheAfterDownload(),
                        cachedBytes = fileSize,
                        totalBytes = fileSize,
                        downloadOk = true,
                        savedLocation = savedLabel,
                        downloadedBytes = fileSize
                    )
                )
                repository.reconcileRestoredLinksForMediaId(clip.id)
                onClipSucceeded(clip.id)
                AppCache.notifyCacheChanged()
                return
            }

            var streamHint = if (!clip.youtubeVideoId.isNullOrBlank()) {
                AppCache.getRegisteredStreamUrl(appContext, clip.id)
            } else {
                if (forceRedownload) clip.directStreamUrl else (clip.directStreamUrl ?: existing?.directStreamUrl)
            }
            var initialCacheStatus = if (forceRedownload) {
                CachedClipStatus(null, 0L, -1L, false, 0)
            } else {
                AppCache.getClipCacheStatus(
                    context = appContext,
                    clipId = clip.id,
                    directStreamUrl = streamHint,
                    youtubeVideoId = clip.youtubeVideoId ?: existing?.youtubeVideoId
                )
            }

            var resolvedAudioFallback = preferAudioOnly
            if (initialCacheStatus.isFullyCached) {
                val cachedExt = resolveStreamMediaExtension(
                    streamUrl = streamHint,
                    fallbackSourceUrl = clip.sourceUrl,
                    isAudioHint = clip.platformName.contains("Audio", ignoreCase = true)
                )
                val cachedIsAudio = isAudioMediaExtension(cachedExt)
                val cachedValidationError = AppCache.validateCachedClip(
                    context = appContext,
                    clipId = clip.id,
                    expectedDurationSeconds = clip.durationSeconds,
                    isAudioOnly = cachedIsAudio,
                    directStreamUrl = streamHint,
                    youtubeVideoId = clip.youtubeVideoId ?: existing?.youtubeVideoId
                )
                if (cachedValidationError != null) {
                    AppCache.clearBufferedCacheOnly(
                        context = appContext,
                        clipId = clip.id,
                        directStreamUrl = streamHint,
                        youtubeVideoId = clip.youtubeVideoId ?: existing?.youtubeVideoId
                    )
                    initialCacheStatus = CachedClipStatus(null, 0L, -1L, false, 0)
                } else {
                    resolvedAudioFallback = cachedIsAudio
                }
            }

            if (forceRedownload || !initialCacheStatus.isFullyCached) {
                val maxGb = getMaxCacheSizeGb()
                if (AppCache.isCacheLimitReached(appContext, maxGb)) {
                    val usedBytes = AppCache.getTotalCacheBytes(appContext)
                    val limitBytes = maxCacheBytesForGb(maxGb)
                    _jobs.update { it - clip.id }
                    AppCache.notifyCacheChanged()
                    onCacheLimitReached(clip.title, usedBytes, limitBytes)
                    return
                }
                updateJob(clip.id) {
                    it.copy(
                        state = CacheJobState.RESOLVING,
                        progressPercent = initialCacheStatus.progressPercent,
                        cachedBytes = initialCacheStatus.cachedBytes,
                        totalBytes = initialCacheStatus.contentLength
                    )
                }

                recordDiagnostic(
                    CacheDownloadDiagnosticEntry(
                        clipId = clip.id,
                        title = clip.title,
                        stage = CacheDownloadStage.IN_PROGRESS,
                        statusHeadline = "Resolving progressive MP4/audio stream...",
                        cachedBytes = initialCacheStatus.cachedBytes,
                        totalBytes = initialCacheStatus.contentLength
                    )
                )

                val failedSources = linkedSetOf<String>()
                val maxAttempts = if (clip.youtubeVideoId != null) 4 else 2
                var attemptIndex = 0
                var succeeded = false
                var resolvedStream: ResolvedCacheStream? = null
                var lastAttemptUsedWebCapture = false

                while (attemptIndex < maxAttempts) {
                    val isRetryAttempt = attemptIndex > 0
                    if (isRetryAttempt) {
                        accumulatedTrace += "--- Retrying with fresh fallback resolution (attempt ${attemptIndex + 1}/$maxAttempts, excluding=${failedSources.joinToString(",")}) ---"
                        updateJob(clip.id) { it.copy(state = CacheJobState.RESOLVING, progressPercent = 0) }
                        val canTryCapturedAdaptiveFallback = lastAttemptUsedWebCapture &&
                            !clip.youtubeVideoId.isNullOrBlank() &&
                            lastSourceLabel?.contains("Progressive", ignoreCase = true) == true &&
                            !failedSources.any { it.contains("Adaptive", ignoreCase = true) }
                        val skipWebCaptureThisAttempt = lastAttemptUsedWebCapture && !canTryCapturedAdaptiveFallback
                        if (skipWebCaptureThisAttempt && !clip.youtubeVideoId.isNullOrBlank()) {
                            AppCache.clearClipWebCapture(appContext, clip.id, clip.youtubeVideoId)
                        }
                        resolvedStream = resolvePlayableStream(
                            appContext = appContext,
                            clip = clip,
                            savedDirectUrl = null,
                            forceFresh = !canTryCapturedAdaptiveFallback,
                            skipRegisteredWebCapture = skipWebCaptureThisAttempt,
                            allowBackgroundWebCapture = true,
                            excludeSourceLabels = failedSources,
                            preferAudioOnly = preferAudioOnly
                        )
                    } else {
                        resolvedStream = resolvePlayableStream(
                            appContext = appContext,
                            clip = clip,
                            savedDirectUrl = if (forceRedownload) null else existing?.directStreamUrl,
                            forceFresh = forceRedownload,
                            skipRegisteredWebCapture = false,
                            allowBackgroundWebCapture = true,
                            excludeSourceLabels = emptySet(),
                            preferAudioOnly = preferAudioOnly
                        )
                    }

                    val activeStream = resolvedStream
                    lastAttemptUsedWebCapture = activeStream.fromRegisteredCache
                    resolvedForSummary = activeStream
                    lastSourceLabel = activeStream.sourceLabel
                    if (activeStream.attemptTrace.isNotEmpty()) {
                        accumulatedTrace.addAll(activeStream.attemptTrace)
                    }
                    streamHint = activeStream.url
                    resolvedAudioFallback = preferAudioOnly || activeStream.isAudioOnly

                    repository.saveOrMarkWatched(
                        clip.copy(
                            directStreamUrl = if (activeStream.isAdaptivePair) null else activeStream.url,
                            isDirectDownloadable = true
                        )
                    )
                    if (!activeStream.isAdaptivePair) {
                        AppCache.registerClipStream(
                            context = appContext,
                            clipId = clip.id,
                            streamUrl = activeStream.url,
                            youtubeVideoId = clip.youtubeVideoId ?: existing?.youtubeVideoId,
                            userAgent = activeStream.userAgent,
                            cookieHeader = activeStream.cookieHeader,
                            refererUrl = activeStream.refererUrl
                        )
                    }
                    recordDiagnostic(
                        CacheDownloadDiagnosticEntry(
                            clipId = clip.id,
                            title = clip.title,
                            stage = CacheDownloadStage.IN_PROGRESS,
                            statusHeadline = if (activeStream.isAdaptivePair) {
                                "Downloading & muxing adaptive video + audio..."
                            } else {
                                "Downloading stream to cache..."
                            },
                            sourceLabel = lastSourceLabel,
                            attemptDetails = accumulatedTrace.takeIf { it.isNotEmpty() }?.joinToString("\n"),
                            streamDebugSummary = buildCurrentDebugSummary()
                        )
                    )

                    var validationError: String? = null
                    var attemptError: Throwable? = null
                    try {
                        if (activeStream.isAdaptivePair) {
                            downloadAndMuxAdaptivePairToSimpleCache(
                                appContext = appContext,
                                clip = clip,
                                resolved = activeStream
                            )
                        } else {
                            writeStreamToSimpleCache(
                                appContext = appContext,
                                clipId = clip.id,
                                streamUrl = activeStream.url,
                                userAgent = activeStream.userAgent,
                                cookieHeader = activeStream.cookieHeader,
                                refererUrl = activeStream.refererUrl,
                                allowCookieFallback = activeStream.fromRegisteredCache
                            )
                        }
                        validationError = AppCache.validateCachedClip(
                            context = appContext,
                            clipId = clip.id,
                            expectedDurationSeconds = clip.durationSeconds,
                            isAudioOnly = resolvedAudioFallback,
                            directStreamUrl = activeStream.url,
                            youtubeVideoId = clip.youtubeVideoId ?: existing?.youtubeVideoId
                        )
                        if (validationError != null) {
                            accumulatedTrace += "Attempt ${attemptIndex + 1} validation (${activeStream.sourceLabel}): $validationError"
                        }
                    } catch (err: Throwable) {
                        if (err is CancellationException) throw err
                        attemptError = err
                        lastStackTrace = err.stackTraceToString()
                        accumulatedTrace += "Attempt ${attemptIndex + 1} (${activeStream.sourceLabel}) failed: ${err.localizedMessage ?: err::class.java.simpleName}"
                    }

                    if (attemptError == null && validationError == null) {
                        succeeded = true
                        break
                    }
                    lastDownloadErrorMsg = attemptError?.localizedMessage?.takeIf { it.isNotBlank() }
                        ?: validationError?.takeIf { it.isNotBlank() }
                        ?: lastDownloadErrorMsg
                    lastDownloadSourceLabel = activeStream.sourceLabel

                    // Purge only buffered media bytes while preserving WebView capture metadata for retries
                    AppCache.clearBufferedCacheOnly(
                        context = appContext,
                        clipId = clip.id,
                        directStreamUrl = activeStream.url,
                        youtubeVideoId = clip.youtubeVideoId ?: existing?.youtubeVideoId
                    )
                    failedSources += activeStream.sourceLabel

                    val hasNextAttempt = attemptIndex + 1 < maxAttempts &&
                        (activeStream.fromRegisteredCache || clip.youtubeVideoId != null)
                    if (!hasNextAttempt) {
                        if (attemptError != null) throw attemptError
                        throw IllegalStateException(validationError ?: "Cached stream validation failed.")
                    }
                    attemptIndex++
                }
                if (!succeeded) {
                    throw IllegalStateException(
                        lastDownloadErrorMsg ?: "All stream download attempts failed."
                    )
                }
                AppCache.markClipFullyBuffered(appContext, clip.id)
            }

            val postCacheStatus = AppCache.getClipCacheStatus(
                context = appContext,
                clipId = clip.id,
                directStreamUrl = streamHint,
                youtubeVideoId = clip.youtubeVideoId ?: existing?.youtubeVideoId
            )

            var exportedInfo: ExportedStorageInfo? = null
            if (autoSaveToStorage) {
                updateJob(clip.id) {
                    it.copy(state = CacheJobState.EXPORTING, progressPercent = 100)
                }
                exportedInfo = ensureExportedToOfflineStorage(
                    appContext = appContext,
                    clip = clip,
                    streamHint = streamHint,
                    forceAudioOnly = resolvedAudioFallback,
                    forceRedownload = forceRedownload
                )
                if (exportedInfo == null) {
                    throw IllegalStateException("Cached stream could not be exported to offline storage.")
                }

                if (autoExtractAudio && !resolvedAudioFallback) {
                    val item = repository.getMediaById(clip.id)
                    if (item != null && !item.isOfflineAudioAvailable) {
                        extractAudioForItem(clip.id, item, exportedInfo.path)
                    }
                }

                if (getRemoveFromCacheAfterDownload()) {
                    AppCache.removeClipFromCache(
                        context = appContext,
                        clipId = clip.id,
                        directStreamUrl = streamHint,
                        youtubeVideoId = clip.youtubeVideoId ?: existing?.youtubeVideoId
                    )
                }
            }

            repository.reconcileRestoredLinksForMediaId(clip.id)

            val finalStatus = AppCache.getClipCacheStatus(
                context = appContext,
                clipId = clip.id,
                directStreamUrl = streamHint,
                youtubeVideoId = clip.youtubeVideoId
            )
            updateJob(clip.id) {
                it.copy(
                    state = CacheJobState.COMPLETED,
                    progressPercent = 100,
                    cachedBytes = finalStatus.cachedBytes,
                    totalBytes = finalStatus.contentLength,
                    errorMessage = null
                )
            }
            val traceText = accumulatedTrace.takeIf { it.isNotEmpty() }?.joinToString("\n")
            val summaryText = buildCurrentDebugSummary()
            if (exportedInfo != null) {
                val keptInCache = !getRemoveFromCacheAfterDownload()
                recordDiagnostic(
                    CacheDownloadDiagnosticEntry(
                        clipId = clip.id,
                        title = clip.title,
                        stage = CacheDownloadStage.SUCCESS,
                        statusHeadline = if (keptInCache) "Cached & saved offline" else "Saved offline & cleaned cache",
                        sourceLabel = lastSourceLabel ?: "Stream Cache",
                        cacheOk = keptInCache,
                        cachedBytes = maxOf(postCacheStatus.cachedBytes, finalStatus.cachedBytes),
                        totalBytes = postCacheStatus.contentLength,
                        downloadOk = true,
                        savedLocation = exportedInfo.savedLocationLabel,
                        downloadedBytes = exportedInfo.fileSizeBytes,
                        attemptDetails = traceText,
                        streamDebugSummary = summaryText
                    )
                )
            } else {
                recordDiagnostic(
                    CacheDownloadDiagnosticEntry(
                        clipId = clip.id,
                        title = clip.title,
                        stage = CacheDownloadStage.CACHED_ONLY,
                        statusHeadline = "Cached 100% (ready to save offline)",
                        sourceLabel = lastSourceLabel ?: "Stream Cache",
                        cacheOk = true,
                        cachedBytes = postCacheStatus.cachedBytes,
                        totalBytes = postCacheStatus.contentLength,
                        downloadOk = false,
                        attemptDetails = traceText,
                        streamDebugSummary = summaryText
                    )
                )
            }
            onClipSucceeded(clip.id)
            AppCache.notifyCacheChanged()
        } catch (ce: CancellationException) {
            _jobs.update { it - clip.id }
            AppCache.notifyCacheChanged()
            throw ce
        } catch (t: Throwable) {
            val rawMessage = t.localizedMessage?.takeIf { it.isNotBlank() } ?: "Caching failed"
            val message = selectPreferredFailureMessage(
                finalErrorMessage = rawMessage,
                lastDownloadErrorMessage = lastDownloadErrorMsg,
                lastDownloadSourceLabel = lastDownloadSourceLabel
            )
            val combinedTraceLines = buildList {
                addAll(accumulatedTrace)
                val excTrace = (t as? CacheResolutionException)?.attemptDetails
                if (!excTrace.isNullOrBlank()) {
                    excTrace.lines().filter { it.isNotBlank() }.forEach { line ->
                        if (line !in this) add(line)
                    }
                }
            }
            val traceDetails = combinedTraceLines.takeIf { it.isNotEmpty() }?.joinToString("\n")
                ?: (t as? CacheResolutionException)?.attemptDetails
            val currentStack = runCatching { t.stackTraceToString() }.getOrNull()?.takeIf { it.isNotBlank() }
            val fullStack = buildString {
                if (!currentStack.isNullOrBlank()) {
                    append(currentStack.trim())
                }
                val prevStack = lastStackTrace
                if (!prevStack.isNullOrBlank() && prevStack != currentStack) {
                    if (isNotEmpty()) appendLine("\n--- Earlier Attempt Stack Trace ---")
                    append(prevStack.trim())
                }
            }.ifBlank { null }
            val partialStatus = AppCache.getClipCacheStatus(
                context = appContext,
                clipId = clip.id,
                directStreamUrl = clip.directStreamUrl,
                youtubeVideoId = clip.youtubeVideoId
            )
            updateJob(clip.id) {
                it.copy(
                    state = CacheJobState.FAILED,
                    errorMessage = message
                )
            }
            recordDiagnostic(
                CacheDownloadDiagnosticEntry(
                    clipId = clip.id,
                    title = clip.title,
                    stage = CacheDownloadStage.FAILED,
                    statusHeadline = "Cache / download failed",
                    sourceLabel = lastSourceLabel,
                    cacheOk = false,
                    cachedBytes = partialStatus.cachedBytes,
                    totalBytes = partialStatus.contentLength,
                    downloadOk = false,
                    errorMessage = message,
                    attemptDetails = traceDetails,
                    stackTrace = fullStack,
                    streamDebugSummary = buildCurrentDebugSummary()
                )
            )
            onClipFailed(clip, autoSaveToStorage, autoExtractAudio, preferAudioOnly, message)
            AppCache.notifyCacheChanged()
            onNotify("\"${clip.title}\": $message")
        }
    }

    private fun buildStreamDebugSummary(
        signedIn: Boolean,
        webCapture: WebCaptureSnapshot?,
        resolved: ResolvedCacheStream?
    ): String = buildString {
        append("SignedIn=$signedIn")
        if (webCapture != null) {
            append(" | WebPlayer=(prog=${!webCapture.progressiveUrl.isNullOrBlank() && webCapture.progressiveFromWebPlayer}")
            append(", playerJson=${webCapture.playerResponseJson?.length ?: 0}B")
            append(", playerJs=${webCapture.playerJsPath != null}")
            append(", adaptive=${webCapture.adaptivePair != null}")
            append(", pot=${!webCapture.poToken.isNullOrBlank()})")
        }
        if (resolved != null) {
            append(" | Resolved=(src=${resolved.sourceLabel}")
            if (resolved.isAdaptivePair) {
                append(", v=${summarizeStreamUrlForLog(resolved.adaptiveVideoUrl)}")
                append(", a=${summarizeStreamUrlForLog(resolved.adaptiveAudioUrl)}")
            } else {
                append(", url=${summarizeStreamUrlForLog(resolved.url)}")
            }
            append(", fromWeb=${resolved.fromRegisteredCache})")
        }
    }

    private class CacheResolutionException(
        message: String,
        val attemptDetails: String? = null
    ) : IllegalStateException(message)

    private data class ExportedStorageInfo(
        val path: String,
        val savedLocationLabel: String,
        val fileSizeBytes: Long
    )

    private data class ResolvedCacheStream(
        val url: String,
        val adaptiveVideoUrl: String? = null,
        val adaptiveAudioUrl: String? = null,
        val adaptiveVideoIsWebm: Boolean = false,
        val adaptiveAudioIsWebm: Boolean = false,
        val refererUrl: String? = null,
        val userAgent: String? = null,
        val cookieHeader: String? = null,
        val fromRegisteredCache: Boolean = false,
        val isAudioOnly: Boolean = false,
        val sourceLabel: String = "Direct Stream",
        val attemptTrace: List<String> = emptyList()
    ) {
        val isAdaptivePair: Boolean
            get() = !adaptiveVideoUrl.isNullOrBlank() && !adaptiveAudioUrl.isNullOrBlank()
    }

    private suspend fun resolvePlayableStream(
        appContext: Context,
        clip: YouTubeFeedClip,
        savedDirectUrl: String?,
        forceFresh: Boolean,
        skipRegisteredWebCapture: Boolean = false,
        allowBackgroundWebCapture: Boolean = true,
        excludeSourceLabels: Set<String> = emptySet(),
        preferAudioOnly: Boolean = false
    ): ResolvedCacheStream {
        val videoId = clip.youtubeVideoId
        if (!videoId.isNullOrBlank()) {
            return resolveSemaphore.withPermit {
                val jsEngineInitOk = JsCipherEngine.ensureInitialized(appContext)
                val cachedGlobalJs = AppCache.getLatestPlayerJsPath(appContext)?.also {
                    feedService.setLastDiscoveredPlayerJsPath(it)
                }
                val cachedGlobalPot = AppCache.getLatestPoToken(appContext)?.also {
                    feedService.setLastCapturedPoToken(it)
                }

                val preTrace = mutableListOf(
                    "Attempt context: mode=${if (skipRegisteredWebCapture) "fresh-retry" else if (forceFresh) "force-fresh" else "primary"}, " +
                        "jsAvail=$jsEngineInitOk (${JsCipherEngine.getDiagnosticStatus()}), " +
                        "globalJs=${cachedGlobalJs?.takeLast(32) ?: "none"}, " +
                        "globalPot=${if (cachedGlobalPot.isNullOrBlank()) "no" else "yes(${cachedGlobalPot.length})"}"
                )
                val webCapture = AppCache.getWebCaptureSnapshot(appContext, clip.id, videoId)
                val effectiveClipJs = webCapture.playerJsPath?.also {
                    feedService.setLastDiscoveredPlayerJsPath(it)
                } ?: cachedGlobalJs
                val effectiveClipPot = if (webCapture.hasAnyCapture) {
                    webCapture.poToken?.also { feedService.setLastCapturedPoToken(it) }
                } else {
                    cachedGlobalPot
                }

                if (!skipRegisteredWebCapture && webCapture.hasAnyCapture) {
                    when (
                        val webRes = feedService.resolveFromWebViewCapture(
                            capture = webCapture,
                            preferAudioOnly = preferAudioOnly,
                            excludeSourceLabels = excludeSourceLabels
                        )
                    ) {
                        is YouTubeFeedService.CacheStreamResolutionResult.DirectStream -> {
                            return@withPermit ResolvedCacheStream(
                                url = webRes.url,
                                refererUrl = webCapture.refererUrl,
                                userAgent = webRes.userAgent,
                                cookieHeader = webRes.cookieHeader,
                                fromRegisteredCache = true,
                                isAudioOnly = webRes.isAudioOnly,
                                sourceLabel = webRes.sourceLabel,
                                attemptTrace = webRes.attemptTrace
                            )
                        }
                        is YouTubeFeedService.CacheStreamResolutionResult.AdaptivePair -> {
                            return@withPermit ResolvedCacheStream(
                                url = webRes.videoUrl,
                                adaptiveVideoUrl = webRes.videoUrl,
                                adaptiveAudioUrl = webRes.audioUrl,
                                adaptiveVideoIsWebm = webRes.videoIsWebm,
                                adaptiveAudioIsWebm = webRes.audioIsWebm,
                                refererUrl = webRes.refererUrl,
                                userAgent = webRes.userAgent,
                                cookieHeader = webRes.cookieHeader,
                                fromRegisteredCache = true,
                                isAudioOnly = false,
                                sourceLabel = webRes.sourceLabel,
                                attemptTrace = webRes.attemptTrace
                            )
                        }
                        is YouTubeFeedService.CacheStreamResolutionResult.Unavailable -> {
                            preTrace.addAll(webRes.attemptTrace)
                            preTrace += "WebView capture fallback: ${webRes.reason}"
                        }
                    }
                } else if (!skipRegisteredWebCapture) {
                    preTrace += "No WebView capture snapshot yet for $videoId (load in Web Player first for best results)"
                }

                val res = feedService.resolveProgressiveStreamForCache(
                    videoId = videoId,
                    preferAudioOnly = preferAudioOnly,
                    excludeSourceLabels = excludeSourceLabels,
                    poTokenOverride = effectiveClipPot,
                    playerJsPathOverride = effectiveClipJs
                )
                feedService.getLastDiscoveredPlayerJsPath()?.let { discoveredPath ->
                    AppCache.registerGlobalPlayerJsPath(appContext, discoveredPath)
                }
                delay(150L)
                when (res) {
                    is YouTubeFeedService.CacheStreamResolutionResult.DirectStream -> {
                        return@withPermit ResolvedCacheStream(
                            url = res.url,
                            refererUrl = res.refererUrl,
                            userAgent = res.userAgent,
                            cookieHeader = res.cookieHeader,
                            isAudioOnly = res.isAudioOnly,
                            sourceLabel = res.sourceLabel,
                            attemptTrace = preTrace + res.attemptTrace
                        )
                    }
                    is YouTubeFeedService.CacheStreamResolutionResult.AdaptivePair -> {
                        return@withPermit ResolvedCacheStream(
                            url = res.videoUrl,
                            adaptiveVideoUrl = res.videoUrl,
                            adaptiveAudioUrl = res.audioUrl,
                            adaptiveVideoIsWebm = res.videoIsWebm,
                            adaptiveAudioIsWebm = res.audioIsWebm,
                            refererUrl = res.refererUrl,
                            userAgent = res.userAgent,
                            cookieHeader = res.cookieHeader,
                            isAudioOnly = false,
                            sourceLabel = res.sourceLabel,
                            attemptTrace = preTrace + res.attemptTrace
                        )
                    }
                    is YouTubeFeedService.CacheStreamResolutionResult.Unavailable -> {
                        val combined = (preTrace + res.attemptTrace).toMutableList()
                        if (allowBackgroundWebCapture) {
                            combined += "--- Silent Background WebView Capture Fallback ---"
                            recordDiagnostic(
                                CacheDownloadDiagnosticEntry(
                                    clipId = clip.id,
                                    title = clip.title,
                                    stage = CacheDownloadStage.IN_PROGRESS,
                                    statusHeadline = "Capturing via silent Web Player fallback...",
                                    attemptDetails = combined.joinToString("\n")
                                )
                            )
                            val captureOutcome = BackgroundWebCaptureEngine.captureStreamForVideo(
                                context = appContext,
                                clipId = clip.id,
                                videoId = videoId,
                                timeoutMs = 24_000L,
                                skipJsonOnlyEarlyFinish = excludeSourceLabels.any {
                                    it.equals("Web Player JSON Progressive", ignoreCase = true)
                                }
                            )
                            combined.addAll(captureOutcome.traceLines)
                            val freshCapture = AppCache.getWebCaptureSnapshot(appContext, clip.id, videoId)
                            if (freshCapture.hasAnyCapture) {
                                when (
                                    val bgRes = feedService.resolveFromWebViewCapture(
                                        capture = freshCapture,
                                        preferAudioOnly = false,
                                        excludeSourceLabels = excludeSourceLabels
                                    )
                                ) {
                                    is YouTubeFeedService.CacheStreamResolutionResult.DirectStream -> {
                                        return@withPermit ResolvedCacheStream(
                                            url = bgRes.url,
                                            refererUrl = freshCapture.refererUrl,
                                            userAgent = bgRes.userAgent,
                                            cookieHeader = bgRes.cookieHeader,
                                            fromRegisteredCache = true,
                                            isAudioOnly = bgRes.isAudioOnly,
                                            sourceLabel = "Silent ${bgRes.sourceLabel}",
                                            attemptTrace = combined + bgRes.attemptTrace
                                        )
                                    }
                                    is YouTubeFeedService.CacheStreamResolutionResult.AdaptivePair -> {
                                        return@withPermit ResolvedCacheStream(
                                            url = bgRes.videoUrl,
                                            adaptiveVideoUrl = bgRes.videoUrl,
                                            adaptiveAudioUrl = bgRes.audioUrl,
                                            adaptiveVideoIsWebm = bgRes.videoIsWebm,
                                            adaptiveAudioIsWebm = bgRes.audioIsWebm,
                                            refererUrl = bgRes.refererUrl,
                                            userAgent = bgRes.userAgent,
                                            cookieHeader = bgRes.cookieHeader,
                                            fromRegisteredCache = true,
                                            isAudioOnly = false,
                                            sourceLabel = "Silent ${bgRes.sourceLabel}",
                                            attemptTrace = combined + bgRes.attemptTrace
                                        )
                                    }
                                    is YouTubeFeedService.CacheStreamResolutionResult.Unavailable -> {
                                        combined.addAll(bgRes.attemptTrace)
                                        combined += "Silent WebView capture resolve unavailable: ${bgRes.reason}"
                                    }
                                }
                            } else {
                                combined += "Silent WebView capture did not produce stream metadata"
                            }
                        }

                        combined += "--- Public Mirror Proxy Fallback (Invidious / Piped / Cobalt) ---"
                        val mirrorRes = runCatching {
                            feedService.fetchPublicMirrorStream(
                                videoId = videoId,
                                preferAudioOnly = false,
                                allowHls = false,
                                timeoutMs = 9000L
                            )
                        }.getOrNull()
                        if (mirrorRes != null && !mirrorRes.isHls && mirrorRes.url.isNotBlank()) {
                            combined += "Public mirror resolved successfully via ${mirrorRes.sourceLabel ?: "Mirror"}"
                            return@withPermit ResolvedCacheStream(
                                url = mirrorRes.url,
                                userAgent = mirrorRes.userAgent,
                                cookieHeader = null,
                                refererUrl = null,
                                fromRegisteredCache = true,
                                isAudioOnly = mirrorRes.url.contains("mime=audio", ignoreCase = true),
                                sourceLabel = "Public Mirror (${mirrorRes.sourceLabel ?: "Proxy"})",
                                attemptTrace = combined
                            )
                        } else {
                            combined += "Public mirror proxy fallback did not yield a direct media stream"
                        }

                        val details = combined.takeIf { it.isNotEmpty() }?.joinToString("\n")
                        throw CacheResolutionException(
                            message = res.reason,
                            attemptDetails = details
                        )
                    }
                }
            }
        }

        val registeredNonYt = if (!forceFresh) {
            AppCache.getRegisteredStreamUrl(appContext, clip.id)?.takeIf { it.isNotBlank() }
        } else null
        val resolvedFromInput = if (clip.directStreamUrl.isNullOrBlank() && savedDirectUrl.isNullOrBlank() && registeredNonYt == null) {
            feedService.resolveInputUrl(clip.sourceUrl)?.directStreamUrl?.takeIf { it.isNotBlank() }
        } else null

        var direct = (if (!forceFresh) clip.directStreamUrl?.takeIf { it.isNotBlank() } else null)
            ?: (if (!forceFresh) savedDirectUrl?.takeIf { it.isNotBlank() } else null)
            ?: registeredNonYt
            ?: resolvedFromInput

        var resolvedUa: String? = AppCache.getRegisteredUserAgent(appContext, clip.id)
        var resolvedCookie: String? = AppCache.getRegisteredCookieHeader(appContext, clip.id)
        var sourceLabel = if (registeredNonYt != null) "Registered Stream URL" else "Direct URL"

        if (direct.isNullOrBlank() && webViewExtractor != null) {
            val targetPage = clip.embedUrl?.takeIf { it.isNotBlank() } ?: clip.sourceUrl
            when (val webRes = webViewExtractor.extractStreamFromUrl(targetPage, refererUrl = clip.sourceUrl)) {
                is YouTubeFeedService.PlaybackResolutionResult.Stream -> {
                    direct = webRes.url
                    resolvedUa = webRes.userAgent
                    resolvedCookie = webRes.cookieHeader
                    sourceLabel = "WebView Extractor"
                }
                is YouTubeFeedService.PlaybackResolutionResult.Blocked -> {
                    throw CacheResolutionException(webRes.reason)
                }
            }
        }

        if (direct.isNullOrBlank()) {
            throw CacheResolutionException("No direct stream URL found for \"${clip.title}\".")
        }
        return ResolvedCacheStream(
            url = direct,
            refererUrl = AppCache.getRegisteredReferer(appContext, clip.id),
            userAgent = resolvedUa ?: YouTubeFeedService.MOBILE_USER_AGENT,
            cookieHeader = resolvedCookie ?: runCatching { CookieManager.getInstance().getCookie(direct) }.getOrNull(),
            fromRegisteredCache = registeredNonYt != null && direct == registeredNonYt,
            sourceLabel = sourceLabel
        )
    }

    private suspend fun downloadTrackFile(
        url: String,
        outFile: File,
        userAgent: String?,
        cookieHeader: String?,
        refererUrl: String?,
        isAudioTrack: Boolean,
        clipId: String,
        progressStart: Int,
        progressSpan: Int,
        allowCookieFallback: Boolean = true
    ) {
        val streamHost = runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault("")
        val isYouTubeRelated = streamHost.equals("youtube.com", true) ||
            streamHost.endsWith(".youtube.com", true) ||
            streamHost.equals("googlevideo.com", true) ||
            streamHost.endsWith(".googlevideo.com", true)
        val isBrowserUa = userAgent.isNullOrBlank() ||
            userAgent.contains("Mozilla/5.0", ignoreCase = true) ||
            userAgent.contains("AppleWebKit/", ignoreCase = true)
        val effectiveOrigin = refererUrl?.let { ref ->
            runCatching {
                val u = Uri.parse(ref)
                if (!u.scheme.isNullOrBlank() && !u.host.isNullOrBlank()) "${u.scheme}://${u.host}" else null
            }.getOrNull()
        } ?: if (userAgent?.contains("Mobile", ignoreCase = true) == true) {
            "https://m.youtube.com"
        } else {
            "https://www.youtube.com"
        }
        val effectiveCookie = cookieHeader?.takeIf { it.isNotBlank() }
            ?: if (allowCookieFallback && isYouTubeRelated && isBrowserUa) feedService.getYouTubeCookieHeader()
            else if (allowCookieFallback && !isYouTubeRelated) runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()?.takeIf { it.isNotBlank() }
            else null

        val reqBuilder = Request.Builder()
            .url(url)
            .header("Accept", "*/*")
            .header("Accept-Encoding", "identity")
        if (!userAgent.isNullOrBlank()) {
            reqBuilder.header("User-Agent", userAgent)
        } else {
            reqBuilder.header("User-Agent", YouTubeFeedService.MOBILE_USER_AGENT)
        }
        if (isYouTubeRelated && isBrowserUa) {
            reqBuilder.header("Referer", refererUrl?.takeIf { it.isNotBlank() } ?: "$effectiveOrigin/")
            reqBuilder.header("Origin", effectiveOrigin)
        }
        if (!effectiveCookie.isNullOrBlank() && (isBrowserUa || !isYouTubeRelated)) {
            reqBuilder.header("Cookie", effectiveCookie)
        }

        val dlClient = feedService.httpClient.newBuilder()
            .followRedirects(true)
            .readTimeout(45, java.util.concurrent.TimeUnit.SECONDS)
            .build()
        val altHostClient = feedService.httpClient.newBuilder()
            .followRedirects(true)
            .connectTimeout(4, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
            .build()

        var lastPct = -1
        var lastEmit = 0L
        fun emitProgress(downloaded: Long, totalLen: Long) {
            val frac = if (totalLen > 0L) (downloaded.toFloat() / totalLen.toFloat()).coerceIn(0f, 1f) else 0.5f
            val pct = (progressStart + (frac * progressSpan).toInt()).coerceIn(0, 99)
            val now = System.currentTimeMillis()
            if (pct != lastPct || (now - lastEmit) >= 250L) {
                lastPct = pct
                lastEmit = now
                updateJob(clipId) {
                    it.copy(
                        state = CacheJobState.CACHING,
                        progressPercent = pct,
                        cachedBytes = downloaded,
                        totalBytes = totalLen
                    )
                }
                AppCache.notifyCacheChanged()
            }
        }

        var shouldRetryChunkedRange = false
        var resumeFromOffset = 0L
        var resumeKnownTotal = parseClenFromUrl(url)
        var initialUsedUmp = false
        try {
            dlClient.newCall(reqBuilder.build()).execute().use { resp ->
                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                if (!resp.isSuccessful) {
                    if (isYouTubeRelated && (resp.code == 403 || resp.code == 416)) {
                        shouldRetryChunkedRange = true
                        return@use
                    }
                    val errBody = runCatching { resp.body?.string()?.take(240).orEmpty().trim() }.getOrDefault("")
                    throw IllegalStateException(
                        "HTTP ${resp.code} ${resp.message} for ${summarizeStreamUrlForLog(url)} " +
                            "(ct=${contentType.ifBlank { "none" }}, pot=${if (url.contains("pot=", true)) "yes" else "no"}, " +
                            "cookie=${!effectiveCookie.isNullOrBlank()}${if (errBody.isNotBlank()) ", body=$errBody" else ""})"
                    )
                }
                if (contentType.contains("text/html") ||
                    contentType.contains("application/xhtml") ||
                    contentType.contains("application/json") ||
                    contentType.contains("text/plain")
                ) {
                    val errBody = runCatching { resp.body?.string()?.take(200).orEmpty().trim() }.getOrDefault("")
                    throw IllegalStateException(
                        "Non-media response Content-Type=$contentType for ${summarizeStreamUrlForLog(url)}" +
                            if (errBody.isNotBlank()) " ($errBody)" else ""
                    )
                }
                val body = resp.body ?: throw IllegalStateException("Empty HTTP response body for ${summarizeStreamUrlForLog(url)}.")
                val headerTotal = parseContentRangeTotalBytes(resp.header("Content-Range"))
                val totalLen = when {
                    headerTotal > 0L -> headerTotal
                    resp.code == 200 && body.contentLength() > 0L -> body.contentLength()
                    else -> body.contentLength()
                }
                if (totalLen > 0L) {
                    resumeKnownTotal = totalLen
                }

                PushbackInputStream(body.byteStream(), 512).use { pbInput ->
                    val probe = ByteArray(512)
                    var probeLen = 0
                    while (probeLen < 64) {
                        val r = pbInput.read(probe, probeLen, probe.size - probeLen)
                        if (r < 0) break
                        probeLen += r
                    }
                    val prefix = if (probeLen > 0) probe.copyOf(probeLen) else ByteArray(0)
                    if (prefix.isEmpty()) {
                        throw IllegalStateException("Server returned 0 bytes for ${summarizeStreamUrlForLog(url)}.")
                    }
                    val asciiHead = String(prefix, 0, minOf(prefix.size, 128), Charsets.ISO_8859_1).trimStart().lowercase()
                    if (asciiHead.startsWith("<!doctype") || asciiHead.startsWith("<html") || asciiHead.startsWith("{")) {
                        throw IllegalStateException("Stream returned HTML/JSON instead of media (${asciiHead.take(80)}) for ${summarizeStreamUrlForLog(url)}")
                    }
                    pbInput.unread(prefix, 0, prefix.size)

                    val useUmpDemux = (contentType.contains("yt-ump", ignoreCase = true) || url.contains("ump=1", ignoreCase = true)) &&
                        !UmpDemuxer.looksLikeRawContainer(prefix)
                    initialUsedUmp = useUmpDemux

                    val callerContext = kotlin.coroutines.coroutineContext
                    FileOutputStream(outFile).use { fos ->
                        if (useUmpDemux) {
                            val demuxedBytes = UmpDemuxer.demuxStream(pbInput, fos) { written ->
                                callerContext.ensureActive()
                                emitProgress(written, totalLen)
                            }
                            if (demuxedBytes <= 0L) {
                                throw IllegalStateException("UMP stream contained 0 media payload bytes for ${summarizeStreamUrlForLog(url)}")
                            }
                        } else {
                            var downloaded = 0L
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = pbInput.read(buf)
                                if (read < 0) break
                                if (read == 0) continue
                                fos.write(buf, 0, read)
                                downloaded += read
                                resumeFromOffset = downloaded
                                emitProgress(downloaded, totalLen)
                            }
                        }
                    }
                }
            }
            if (!initialUsedUmp) {
                val writtenOnDisk = outFile.length()
                val plan = computeRangeResumeState(
                    writtenBytes = writtenOnDisk,
                    knownTotalBytes = resumeKnownTotal,
                    hadTransferError = false,
                    usedUmp = false
                )
                if (plan.shouldResumeWithRange) {
                    shouldRetryChunkedRange = true
                    resumeFromOffset = plan.resumeOffset
                }
            }
        } catch (ioe: java.io.IOException) {
            if (!isYouTubeRelated && !isRetryableStreamTransferException(ioe)) {
                throw ioe
            }
            val writtenOnDisk = if (initialUsedUmp) 0L else outFile.length()
            val plan = computeRangeResumeState(
                writtenBytes = writtenOnDisk,
                knownTotalBytes = resumeKnownTotal,
                hadTransferError = true,
                usedUmp = initialUsedUmp
            )
            shouldRetryChunkedRange = plan.shouldResumeWithRange
            resumeFromOffset = plan.resumeOffset
            if (!shouldRetryChunkedRange) throw ioe
        }

        if (shouldRetryChunkedRange) {
            val isGoogleVideo = streamHost.equals("googlevideo.com", true) ||
                streamHost.endsWith(".googlevideo.com", true)
            var activeChunkSize = 2L * 1024L * 1024L
            var offset = resumeFromOffset.coerceAtLeast(0L)
            var knownTotal = resumeKnownTotal
            var totalWritten = offset
            var useUmpForRange = false
            var queryRangeDisabled = !isGoogleVideo
            val appendToExisting = offset > 0L
            val callerContext = kotlin.coroutines.coroutineContext
            var progressHops = 0
            val maxProgressHops = 256
            val candidateUrls = if (isGoogleVideo) {
                listOf(url) + buildAlternateGoogleVideoUrls(url, maxAlternates = 5)
            } else {
                listOf(url)
            }
            var activeUrlIndex = 0
            val triedHostLabels = LinkedHashSet<String>()
            val baseHostLabel = streamHost.substringBefore('.').ifBlank { streamHost }
            triedHostLabels.add(baseHostLabel)
            val maxPrimaryStalledRetries = 4
            val maxAltHostStalledRetries = 2
            val maxTotalStalledRetries = 12
            var totalStalledRetries = 0
            var chunkCompletedAll = false
            var lastOverallError: Throwable? = null
            var primaryHostError: Throwable? = null

            FileOutputStream(outFile, appendToExisting).use { fos ->
                while (true) {
                    callerContext.ensureActive()
                    var stopLoop = false
                    var chunkCompleted = false
                    var stalledRetriesOnHost = 0
                    var lastChunkError: Throwable? = null

                    while (!chunkCompleted && totalStalledRetries < maxTotalStalledRetries) {
                        callerContext.ensureActive()
                        if (stalledRetriesOnHost > 0 || totalStalledRetries > 0) {
                            val backoffMs = 200L * stalledRetriesOnHost.coerceIn(1, 4)
                            delay(backoffMs)
                            callerContext.ensureActive()
                        }
                        val activeUrl = candidateUrls[activeUrlIndex]
                        val activeHost = runCatching { java.net.URI(activeUrl).host.orEmpty() }.getOrDefault(streamHost)
                        val activeHostShort = activeHost.substringBefore('.').ifBlank { activeHost }
                        triedHostLabels.add(activeHostShort)

                        val endByte = if (knownTotal > 0L) {
                            (offset + activeChunkSize - 1L).coerceAtMost(knownTotal - 1L)
                        } else {
                            offset + activeChunkSize - 1L
                        }
                        val requestedChunkLen = (endByte - offset + 1L).coerceAtLeast(1L)
                        val isAlternateHost = activeUrlIndex > 0
                        val useQueryRangeThisTry = shouldUseQueryRangeForAttempt(
                            isGoogleVideo = isGoogleVideo,
                            queryRangeDisabled = queryRangeDisabled,
                            usedUmpForRange = useUmpForRange,
                            attemptIndex = stalledRetriesOnHost
                        )
                        // Alternate between fresh close socket (attempts 0..1) and pooled HTTP/2 / keep-alive (attempts 2..3)
                        val useCloseSocket = stalledRetriesOnHost < 2
                        val sendNoCache = stalledRetriesOnHost >= 3 || (isAlternateHost && stalledRetriesOnHost >= 1)
                        val rangeMode = buildString {
                            append(if (useQueryRangeThisTry) "query-range" else "header-range")
                            append(if (useCloseSocket) ",close" else ",keepalive")
                            if (sendNoCache) append(",nocache")
                        }
                        val requestUrl = if (useQueryRangeThisTry) {
                            buildGoogleVideoRangeUrl(activeUrl, offset, endByte)
                        } else {
                            activeUrl
                        }
                        val rangeReqBuilder = reqBuilder.build().newBuilder()
                            .url(requestUrl)
                        if (useCloseSocket) {
                            rangeReqBuilder.header("Connection", "close")
                        } else {
                            rangeReqBuilder.removeHeader("Connection")
                        }
                        if (sendNoCache) {
                            rangeReqBuilder.header("Cache-Control", "no-cache")
                            rangeReqBuilder.header("Pragma", "no-cache")
                        }
                        if (useQueryRangeThisTry) {
                            rangeReqBuilder.removeHeader("Range")
                        } else {
                            rangeReqBuilder.header("Range", "bytes=$offset-$endByte")
                        }
                        val rangeReq = rangeReqBuilder.build()

                        var shouldRetryThisChunk = false
                        var switchToNextHost = false
                        var hadForwardProgress = false
                        var chunkBytesWrittenRaw = 0L
                        var skippedBytesCount = 0L
                        var respMeta = "no-resp"
                        try {
                            val activeClient = if (isAlternateHost) altHostClient else dlClient
                            activeClient.newCall(rangeReq).execute().use { resp ->
                                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                                val respCl = resp.header("Content-Length") ?: "-1"
                                val respCr = resp.header("Content-Range") ?: "none"
                                respMeta = "http=${resp.code},proto=${resp.protocol},cl=$respCl,cr=$respCr,host=$activeHostShort"
                                if (!resp.isSuccessful) {
                                    if (resp.code == 416 && offset > 0L) {
                                        stopLoop = true
                                        chunkCompleted = true
                                        return@use
                                    }
                                    if (useQueryRangeThisTry && (resp.code == 400 || resp.code == 403 || resp.code == 404)) {
                                        if (isAlternateHost) {
                                            switchToNextHost = true
                                            shouldRetryThisChunk = true
                                            return@use
                                        }
                                        queryRangeDisabled = true
                                        lastChunkError = IllegalStateException("Query-range HTTP ${resp.code}, falling back to header-range ($respMeta)")
                                        shouldRetryThisChunk = true
                                        return@use
                                    }
                                    if (isAlternateHost && (resp.code == 400 || resp.code == 403 || resp.code == 404 || resp.code == 410)) {
                                        switchToNextHost = true
                                        shouldRetryThisChunk = true
                                        return@use
                                    }
                                    val errBody = runCatching { resp.body?.string()?.take(240).orEmpty().trim() }.getOrDefault("")
                                    val errMsg = "HTTP ${resp.code} ${resp.message} ($rangeMode $offset-$endByte/$knownTotal, $respMeta) for ${summarizeStreamUrlForLog(activeUrl)} " +
                                        "(ct=${contentType.ifBlank { "none" }}, pot=${if (activeUrl.contains("pot=", true)) "yes" else "no"}, " +
                                        "cookie=${!effectiveCookie.isNullOrBlank()}${if (errBody.isNotBlank()) ", body=$errBody" else ""})"
                                    val transientHttp = resp.code == 429 || resp.code in 500..599 ||
                                        (resp.code == 403 && stalledRetriesOnHost == 0)
                                    if (transientHttp && totalStalledRetries + 1 < maxTotalStalledRetries) {
                                        lastChunkError = IllegalStateException(errMsg)
                                        shouldRetryThisChunk = true
                                        return@use
                                    }
                                    if (activeUrlIndex + 1 < candidateUrls.size) {
                                        lastChunkError = IllegalStateException(errMsg)
                                        switchToNextHost = true
                                        shouldRetryThisChunk = true
                                        return@use
                                    }
                                    throw IllegalStateException(errMsg)
                                }
                                if (contentType.contains("text/html") ||
                                    contentType.contains("application/xhtml") ||
                                    contentType.contains("application/json") ||
                                    contentType.contains("text/plain")
                                ) {
                                    if (isAlternateHost) {
                                        switchToNextHost = true
                                        shouldRetryThisChunk = true
                                        return@use
                                    }
                                    val errBody = runCatching { resp.body?.string()?.take(200).orEmpty().trim() }.getOrDefault("")
                                    throw IllegalStateException(
                                        "Non-media ranged response Content-Type=$contentType ($respMeta) for ${summarizeStreamUrlForLog(activeUrl)}" +
                                            if (errBody.isNotBlank()) " ($errBody)" else ""
                                    )
                                }

                                val rangeTotal = parseContentRangeTotalBytes(resp.header("Content-Range"))
                                if (rangeTotal > 0L) {
                                    knownTotal = rangeTotal
                                }
                                val body = resp.body ?: throw IllegalStateException("Empty ranged body ($respMeta) for ${summarizeStreamUrlForLog(activeUrl)}.")
                                if (knownTotal <= 0L && resp.code == 200 && !useQueryRangeThisTry && body.contentLength() > 0L) {
                                    knownTotal = body.contentLength()
                                }

                                var chunkRawRead = 0L
                                var skipRemaining = if (resp.code == 200 && !useQueryRangeThisTry && offset > 0L) offset else 0L
                                PushbackInputStream(body.byteStream(), 512).use { pbInput ->
                                    if (offset == 0L) {
                                        val probe = ByteArray(512)
                                        var probeLen = 0
                                        while (probeLen < 64) {
                                            val r = pbInput.read(probe, probeLen, probe.size - probeLen)
                                            if (r < 0) break
                                            probeLen += r
                                        }
                                        val prefix = if (probeLen > 0) probe.copyOf(probeLen) else ByteArray(0)
                                        if (prefix.isEmpty()) {
                                            throw java.io.EOFException("Server returned 0 bytes on $rangeMode request ($respMeta) for ${summarizeStreamUrlForLog(activeUrl)}.")
                                        }
                                        val asciiHead = String(prefix, 0, minOf(prefix.size, 128), Charsets.ISO_8859_1).trimStart().lowercase()
                                        if (asciiHead.startsWith("<!doctype") || asciiHead.startsWith("<html") || asciiHead.startsWith("{")) {
                                            throw IllegalStateException("Stream returned HTML/JSON on Range request (${asciiHead.take(80)})")
                                        }
                                        pbInput.unread(prefix, 0, prefix.size)
                                        useUmpForRange = (contentType.contains("yt-ump", ignoreCase = true) || activeUrl.contains("ump=1", ignoreCase = true)) &&
                                            !UmpDemuxer.looksLikeRawContainer(prefix)
                                    }

                                    if (useUmpForRange) {
                                        val demuxed = UmpDemuxer.demuxStream(pbInput, fos) { written ->
                                            callerContext.ensureActive()
                                            emitProgress(totalWritten + written, knownTotal)
                                        }
                                        chunkRawRead = body.contentLength().coerceAtLeast(demuxed)
                                        totalWritten += demuxed
                                    } else {
                                        val buf = ByteArray(64 * 1024)
                                        while (true) {
                                            callerContext.ensureActive()
                                            val read = pbInput.read(buf)
                                            if (read < 0) break
                                            if (read == 0) continue
                                            if (skipRemaining > 0L) {
                                                val toSkip = minOf(skipRemaining, read.toLong()).toInt()
                                                skipRemaining -= toSkip
                                                skippedBytesCount += toSkip
                                                val left = read - toSkip
                                                if (left > 0) {
                                                    fos.write(buf, toSkip, left)
                                                    chunkRawRead += left
                                                    chunkBytesWrittenRaw += left
                                                    totalWritten += left
                                                    emitProgress(totalWritten, knownTotal)
                                                }
                                            } else {
                                                fos.write(buf, 0, read)
                                                chunkRawRead += read
                                                chunkBytesWrittenRaw += read
                                                totalWritten += read
                                                emitProgress(totalWritten, knownTotal)
                                            }
                                        }
                                    }
                                }

                                offset += chunkRawRead
                                val finishedFull200 = resp.code == 200 && !useQueryRangeThisTry && (knownTotal <= 0L || offset >= knownTotal)
                                val queryRangeReachedEof = useQueryRangeThisTry && chunkRawRead < requestedChunkLen && knownTotal <= 0L
                                if (chunkRawRead <= 0L && offset > 0L && (knownTotal <= 0L || offset < knownTotal)) {
                                    // Server returned 200/206 with 0 usable bytes before EOF -> treat as stalled chunk and retry/failover
                                    throw java.io.EOFException("Zero usable bytes returned ($respMeta, skipped=${skippedBytesCount}B)")
                                }
                                if (finishedFull200 || queryRangeReachedEof || (chunkRawRead <= 0L && (resp.code != 200 || useQueryRangeThisTry)) || (knownTotal > 0L && offset >= knownTotal)) {
                                    stopLoop = true
                                }
                                chunkCompleted = true
                            }
                        } catch (ioe: java.io.IOException) {
                            if (useUmpForRange && chunkBytesWrittenRaw == 0L && totalWritten > 0L) {
                                throw ioe
                            }
                            if (chunkBytesWrittenRaw > 0L) {
                                offset += chunkBytesWrittenRaw
                            }
                            val detailedErr = java.io.IOException(
                                "${ioe.message ?: ioe::class.java.simpleName} " +
                                    "(offset=$offset/${if (knownTotal > 0L) knownTotal else "?"}, " +
                                    "chunk=${activeChunkSize / 1024}KB, lastRead=${chunkBytesWrittenRaw}B, skipped=${skippedBytesCount}B, " +
                                    "retries=${totalStalledRetries + 1}/$maxTotalStalledRetries, hops=$progressHops/$maxProgressHops, " +
                                    "mode=$rangeMode, $respMeta, hosts=${triedHostLabels.joinToString(",")})",
                                ioe
                            )
                            lastChunkError = detailedErr
                            lastOverallError = detailedErr
                            if (!isAlternateHost) {
                                primaryHostError = detailedErr
                            }
                            val isConnectFailure = ioe is java.net.SocketTimeoutException ||
                                ioe is java.net.ConnectException ||
                                ioe is java.net.UnknownHostException
                            if (!useUmpForRange && chunkBytesWrittenRaw >= 4L * 1024L && progressHops < maxProgressHops) {
                                hadForwardProgress = true
                                progressHops++
                                if (chunkBytesWrittenRaw < activeChunkSize / 2L) {
                                    activeChunkSize = computeNextChunkSize(activeChunkSize, shrink = true)
                                }
                                shouldRetryThisChunk = true
                            } else {
                                activeChunkSize = computeNextChunkSize(activeChunkSize, shrink = true)
                                val hostLimit = if (isAlternateHost) maxAltHostStalledRetries else maxPrimaryStalledRetries
                                if ((isAlternateHost && isConnectFailure || stalledRetriesOnHost + 1 >= hostLimit) &&
                                    activeUrlIndex + 1 < candidateUrls.size
                                ) {
                                    switchToNextHost = true
                                }
                                shouldRetryThisChunk = !useUmpForRange && totalStalledRetries + 1 < maxTotalStalledRetries
                            }
                            if (!shouldRetryThisChunk) throw (primaryHostError ?: detailedErr)
                        }
                        if (shouldRetryThisChunk) {
                            if (hadForwardProgress) {
                                stalledRetriesOnHost = 0
                                totalStalledRetries = 0
                            } else if (switchToNextHost && activeUrlIndex + 1 < candidateUrls.size) {
                                activeUrlIndex++
                                stalledRetriesOnHost = 0
                                totalStalledRetries++
                            } else {
                                stalledRetriesOnHost++
                                totalStalledRetries++
                            }
                        }
                    }
                    if (!chunkCompleted) {
                        throw (primaryHostError ?: lastChunkError ?: lastOverallError ?: IllegalStateException("Ranged download failed at offset $offset/$knownTotal (hosts=${triedHostLabels.joinToString(",")})"))
                    }
                    chunkCompletedAll = stopLoop
                    if (stopLoop) break
                }
            }
            if (!chunkCompletedAll && knownTotal > 0L && offset < knownTotal) {
                throw (lastOverallError ?: IllegalStateException("Incomplete ranged download ($offset/$knownTotal)"))
            }
        }

        val header = runCatching {
            outFile.inputStream().use { fis ->
                val b = ByteArray(256)
                val r = fis.read(b)
                if (r > 0) b.copyOf(r) else ByteArray(0)
            }
        }.getOrDefault(ByteArray(0))
        val err = validateMediaHeaderAndSize(
            headerBytes = header,
            fileSizeBytes = outFile.length(),
            isAudioOnly = isAudioTrack
        )
        if (err != null) {
            val headHex = header.take(16).joinToString("") { "%02x".format(it) }
            throw IllegalStateException("$err (${summarizeStreamUrlForLog(url)}, size=${outFile.length()}B, headHex=$headHex)")
        }
    }

    private suspend fun downloadAndMuxAdaptivePairToSimpleCache(
        appContext: Context,
        clip: YouTubeFeedClip,
        resolved: ResolvedCacheStream
    ) {
        val videoUrl = resolved.adaptiveVideoUrl ?: throw IllegalStateException("Missing adaptive video stream.")
        val audioUrl = resolved.adaptiveAudioUrl ?: throw IllegalStateException("Missing adaptive audio stream.")
        val tempDir = File(appContext.cacheDir, "adaptive_mux_${clip.id.hashCode()}_${System.nanoTime()}").apply {
            mkdirs()
        }
        try {
            updateJob(clip.id) { it.copy(state = CacheJobState.CACHING, progressPercent = 1) }

            val videoTmp = File(tempDir, if (resolved.adaptiveVideoIsWebm) "video.webm" else "video.mp4")
            val audioTmp = File(tempDir, if (resolved.adaptiveAudioIsWebm) "audio.webm" else "audio.m4a")
            val outMp4Tmp = File(tempDir, "muxed.mp4")
            val outWebmTmp = File(tempDir, "muxed.webm")

            downloadTrackFile(
                url = videoUrl,
                outFile = videoTmp,
                userAgent = resolved.userAgent,
                cookieHeader = resolved.cookieHeader,
                refererUrl = resolved.refererUrl,
                isAudioTrack = false,
                clipId = clip.id,
                progressStart = 0,
                progressSpan = 45,
                allowCookieFallback = resolved.fromRegisteredCache
            )
            downloadTrackFile(
                url = audioUrl,
                outFile = audioTmp,
                userAgent = resolved.userAgent,
                cookieHeader = resolved.cookieHeader,
                refererUrl = resolved.refererUrl,
                isAudioTrack = true,
                clipId = clip.id,
                progressStart = 45,
                progressSpan = 35,
                allowCookieFallback = resolved.fromRegisteredCache
            )

            updateJob(clip.id) { it.copy(state = CacheJobState.CACHING, progressPercent = 82) }
            val muxResult = MediaMuxerHelper.muxVideoAndAudio(
                videoFile = videoTmp,
                audioFile = audioTmp,
                outputMp4File = outMp4Tmp,
                outputWebmFile = outWebmTmp,
                onProgress = { pct ->
                    val overall = (82 + (pct * 13) / 100).coerceIn(82, 95)
                    updateJob(clip.id) { it.copy(state = CacheJobState.CACHING, progressPercent = overall) }
                }
            )

            val simpleCache = AppCache.getInstance(appContext)
            val cacheWriteSinkFactory = CacheDataSink.Factory()
                .setCache(simpleCache)
                .setFragmentSize(512L * 1024L)
            val cacheDataSource = CacheDataSource.Factory()
                .setCache(simpleCache)
                .setUpstreamDataSourceFactory(FileDataSource.Factory())
                .setCacheWriteDataSinkFactory(cacheWriteSinkFactory)
                .createDataSourceForDownloading()

            val cacheKey = AppCache.cacheKeyForClip(clip.id)
            val dataSpec = DataSpec.Builder()
                .setUri(Uri.fromFile(muxResult.outputFile))
                .setKey(cacheKey)
                .build()

            val totalSize = muxResult.outputFile.length()
            val writer = CacheWriter(
                cacheDataSource,
                dataSpec,
                ByteArray(128 * 1024)
            ) { requestLength, bytesCached, _ ->
                val effLen = if (requestLength > 0L) requestLength else totalSize
                val frac = if (effLen > 0L) (bytesCached.toFloat() / effLen.toFloat()).coerceIn(0f, 1f) else 1f
                val pct = (95 + (frac * 5f).toInt()).coerceIn(95, 100)
                updateJob(clip.id) {
                    it.copy(
                        state = CacheJobState.CACHING,
                        progressPercent = pct,
                        cachedBytes = bytesCached,
                        totalBytes = effLen
                    )
                }
                AppCache.notifyCacheChanged()
            }
            activeWriters[clip.id] = writer
            writer.cache()
        } finally {
            runCatching { tempDir.deleteRecursively() }
        }
    }

    private suspend fun writeStreamToSimpleCache(
        appContext: Context,
        clipId: String,
        streamUrl: String,
        userAgent: String?,
        cookieHeader: String?,
        refererUrl: String? = null,
        allowCookieFallback: Boolean = true
    ) {
        val tempDir = File(appContext.cacheDir, "prog_dl_${clipId.hashCode()}_${System.nanoTime()}").apply { mkdirs() }
        try {
            val rawFile = File(tempDir, "stream.mp4")
            downloadTrackFile(
                url = streamUrl,
                outFile = rawFile,
                userAgent = userAgent,
                cookieHeader = cookieHeader,
                refererUrl = refererUrl,
                isAudioTrack = streamUrl.contains("mime=audio", ignoreCase = true),
                clipId = clipId,
                progressStart = 0,
                progressSpan = 100,
                allowCookieFallback = allowCookieFallback
            )
            val simpleCache = AppCache.getInstance(appContext)
            val cacheWriteSinkFactory = CacheDataSink.Factory()
                .setCache(simpleCache)
                .setFragmentSize(512L * 1024L)
            val cacheDataSource = CacheDataSource.Factory()
                .setCache(simpleCache)
                .setUpstreamDataSourceFactory(FileDataSource.Factory())
                .setCacheWriteDataSinkFactory(cacheWriteSinkFactory)
                .createDataSourceForDownloading()
            val cacheKey = AppCache.cacheKeyForClip(clipId)
            val dataSpec = DataSpec.Builder()
                .setUri(Uri.fromFile(rawFile))
                .setKey(cacheKey)
                .build()
            val totalSize = rawFile.length()
            var lastEmitAt = 0L
            var lastPct = -1
            updateJob(clipId) { it.copy(state = CacheJobState.CACHING) }

            val writer = CacheWriter(
                cacheDataSource,
                dataSpec,
                ByteArray(128 * 1024)
            ) { requestLength, bytesCached, _ ->
                val effLen = if (requestLength > 0L) requestLength else totalSize
                val pct = computeWriterProgressPercent(bytesCached, effLen)
                val now = System.currentTimeMillis()
                if (pct != lastPct || (now - lastEmitAt) >= 250L || (effLen > 0L && bytesCached >= effLen)) {
                    lastPct = pct
                    lastEmitAt = now
                    updateJob(clipId) {
                        it.copy(
                            state = CacheJobState.CACHING,
                            progressPercent = pct,
                            cachedBytes = bytesCached,
                            totalBytes = effLen
                        )
                    }
                    AppCache.notifyCacheChanged()
                }
            }
            activeWriters[clipId] = writer
            writer.cache()
        } catch (err: Throwable) {
            if (err is CancellationException) throw err
            throw IllegalStateException(
                "${err.localizedMessage ?: err::class.java.simpleName} [${summarizeStreamUrlForLog(streamUrl)}]",
                err
            )
        } finally {
            runCatching { tempDir.deleteRecursively() }
        }
    }

    private suspend fun ensureExportedToOfflineStorage(
        appContext: Context,
        clip: YouTubeFeedClip,
        streamHint: String?,
        forceAudioOnly: Boolean = false,
        forceRedownload: Boolean = false
    ): ExportedStorageInfo? {
        val existing = repository.getMediaById(clip.id)
        val rawExt = resolveStreamMediaExtension(
            streamUrl = streamHint ?: clip.directStreamUrl ?: existing?.directStreamUrl,
            fallbackSourceUrl = clip.sourceUrl,
            isAudioHint = forceAudioOnly || clip.platformName.contains("Audio", ignoreCase = true)
        )
        val headerMagic = AppCache.readCachedClipHeader(
            context = appContext,
            clipId = clip.id,
            directStreamUrl = streamHint,
            youtubeVideoId = clip.youtubeVideoId ?: existing?.youtubeVideoId,
            maxBytes = 16
        )
        val isEbmlWebm = headerMagic.size >= 4 &&
            (headerMagic[0].toInt() and 0xFF) == 0x1A &&
            (headerMagic[1].toInt() and 0xFF) == 0x45 &&
            (headerMagic[2].toInt() and 0xFF) == 0xDF &&
            (headerMagic[3].toInt() and 0xFF) == 0xA3
        val ext = when {
            !forceAudioOnly && isEbmlWebm -> "webm"
            !forceAudioOnly && headerMagic.size >= 8 && String(headerMagic, 4, 4, Charsets.ISO_8859_1) == "ftyp" -> "mp4"
            else -> rawExt
        }
        val isAudioOnly = forceAudioOnly || isAudioMediaExtension(ext)

        val existingFile = if (isAudioOnly) {
            existing?.localAudioPath?.let(::File)
        } else {
            existing?.localVideoPath?.let(::File)
        }
        if (!forceRedownload && existingFile != null && isValidLocalMediaFile(existingFile, clip.durationSeconds, isAudioOnly)) {
            val label = existing?.savedLocationLabel?.takeIf { it.isNotBlank() }
                ?: "App Offline Storage (${if (isAudioOnly) "offline_audio" else "offline_videos"}/${existingFile.name})"
            return ExportedStorageInfo(
                path = existingFile.absolutePath,
                savedLocationLabel = label,
                fileSizeBytes = existingFile.length()
            )
        } else if (existingFile != null && existingFile.exists()) {
            runCatching { existingFile.delete() }
        }

        val targetDir = File(
            appContext.filesDir,
            if (isAudioOnly) "offline_audio" else "offline_videos"
        ).apply { mkdirs() }
        val outFile = resolveUniqueLocalFile(targetDir, clip.title, ext, clip.id)
        val exported = AppCache.exportCachedClipToFile(
            context = appContext,
            clipId = clip.id,
            outFile = outFile,
            directStreamUrl = streamHint,
            youtubeVideoId = clip.youtubeVideoId ?: existing?.youtubeVideoId
        )
        if (!exported || !outFile.exists() || outFile.length() <= 0L) {
            return null
        }

        val validationError = validateExportedMediaFile(
            file = outFile,
            expectedDurationSeconds = clip.durationSeconds,
            isAudioOnly = isAudioOnly
        )
        if (validationError != null) {
            runCatching { outFile.delete() }
            AppCache.clearBufferedCacheOnly(
                context = appContext,
                clipId = clip.id,
                directStreamUrl = streamHint,
                youtubeVideoId = clip.youtubeVideoId ?: existing?.youtubeVideoId
            )
            throw IllegalStateException(validationError)
        }

        val entity = repository.prepareForDownload(
            clip = clip.copy(directStreamUrl = streamHint ?: clip.directStreamUrl),
            downloadType = if (isAudioOnly) DownloadMediaType.AUDIO_ONLY else DownloadMediaType.VIDEO,
            scheduledTimeMillis = null
        )
        mediaDao.updateDownloadProgress(
            id = entity.id,
            status = DownloadStatus.COMPLETED,
            progress = 100,
            downloadedBytes = outFile.length(),
            totalBytes = outFile.length(),
            localVideoPath = if (isAudioOnly) entity.localVideoPath else outFile.absolutePath,
            localAudioPath = if (isAudioOnly) outFile.absolutePath else entity.localAudioPath,
            errorMessage = null
        )
        val folderName = if (isAudioOnly) "offline_audio" else "offline_videos"
        var savedLocationLabel = "App Offline Storage ($folderName/${outFile.name})"

        when (getDefaultStorageDestination()) {
            StorageDestination.APP_STORAGE -> Unit
            StorageDestination.DEVICE_MEDIA -> {
                if (isAudioOnly) {
                    MediaExportHelper.exportAudioToDeviceMusic(
                        context = appContext,
                        sourceAudioPath = outFile.absolutePath,
                        displayTitle = clip.title,
                        artist = clip.channelName,
                        sourcePlatform = clip.platformName
                    )
                        .onSuccess {
                            savedLocationLabel = "Music/OfflineVideoTube/${outFile.nameWithoutExtension}.${outFile.extension}"
                        }
                        .onFailure { err ->
                            AppErrorLogger.recordError(
                                category = AppErrorCategory.STORAGE,
                                title = "Auto-export to Music folder failed",
                                error = err,
                                contextDetails = "Clip: ${clip.title} (${clip.id}) | File: ${outFile.absolutePath}"
                            )
                            onNotify("Saved in app storage; Music export failed: ${err.localizedMessage}")
                        }
                } else {
                    MediaExportHelper.exportVideoToDeviceMovies(
                        context = appContext,
                        sourceVideoPath = outFile.absolutePath,
                        displayTitle = clip.title,
                        artist = clip.channelName,
                        sourcePlatform = clip.platformName
                    )
                        .onSuccess {
                            savedLocationLabel = "Movies/OfflineVideoTube/${outFile.nameWithoutExtension}.${outFile.extension}"
                        }
                        .onFailure { err ->
                            AppErrorLogger.recordError(
                                category = AppErrorCategory.STORAGE,
                                title = "Auto-export to Movies folder failed",
                                error = err,
                                contextDetails = "Clip: ${clip.title} (${clip.id}) | File: ${outFile.absolutePath}"
                            )
                            onNotify("Saved in app storage; Movies export failed: ${err.localizedMessage}")
                        }
                }
            }
            StorageDestination.DEVICE_DOWNLOADS -> {
                MediaExportHelper.exportMediaToDeviceDownloads(
                    context = appContext,
                    sourcePath = outFile.absolutePath,
                    displayTitle = clip.title,
                    isAudio = isAudioOnly
                )
                    .onSuccess {
                        savedLocationLabel = "Downloads/OfflineVideoTube/${outFile.nameWithoutExtension}.${outFile.extension}"
                    }
                    .onFailure { err ->
                        AppErrorLogger.recordError(
                            category = AppErrorCategory.STORAGE,
                            title = "Auto-export to Downloads folder failed",
                            error = err,
                            contextDetails = "Clip: ${clip.title} (${clip.id}) | AudioOnly: $isAudioOnly | File: ${outFile.absolutePath}"
                        )
                        onNotify("Saved in app storage; Downloads export failed: ${err.localizedMessage}")
                    }
            }
            StorageDestination.CUSTOM_PICKER -> {
                val customTreeUriStr = getCustomStorageTreeUri()?.takeIf { it.isNotBlank() }
                if (customTreeUriStr != null) {
                    val treeUri = Uri.parse(customTreeUriStr)
                    MediaExportHelper.copyPermanentMediaToTreeUri(
                        context = appContext,
                        treeUri = treeUri,
                        sourcePath = outFile.absolutePath,
                        targetFileName = outFile.name,
                        isAudio = isAudioOnly
                    )
                        .onSuccess { ref ->
                            savedLocationLabel = ref.relativePath
                        }
                        .onFailure { err ->
                            val label = getCustomStorageFolderLabel().orEmpty().ifBlank { "custom folder" }
                            AppErrorLogger.recordError(
                                category = AppErrorCategory.STORAGE,
                                title = "Auto-export to custom folder failed",
                                error = err,
                                contextDetails = "Clip: ${clip.title} (${clip.id}) | Folder: $label | TreeUri: $customTreeUriStr"
                            )
                            onNotify("Saved in app storage; export to $label failed: ${err.localizedMessage}")
                        }
                }
            }
        }

        repository.updateSavedLocationLabel(entity.id, savedLocationLabel)
        if (isAudioOnly) {
            repository.updateAudioExtraction(
                id = entity.id,
                status = ExtractionStatus.COMPLETED,
                progress = 100,
                localAudioPath = outFile.absolutePath,
                bitrateKbps = getAudioQualityKbps()
            )
        }
        return ExportedStorageInfo(
            path = outFile.absolutePath,
            savedLocationLabel = savedLocationLabel,
            fileSizeBytes = outFile.length()
        )
    }

    private suspend fun extractAudioForItem(
        clipId: String,
        item: com.example.data.model.MediaItemEntity,
        videoPath: String
    ) {
        val bitrate = getAudioQualityKbps()
        updateJob(clipId) {
            it.copy(state = CacheJobState.EXTRACTING_AUDIO, progressPercent = 5)
        }
        repository.updateAudioExtraction(
            id = item.id,
            status = ExtractionStatus.EXTRACTING,
            progress = 5,
            localAudioPath = null,
            bitrateKbps = bitrate
        )
        var lastPct = 5
        when (
            val res = audioExtractor.extractHighQualityAudio(
                inputVideoPath = videoPath,
                outputFileName = sanitizeMediaFileName(item.title, item.id),
                bitrateKbps = bitrate,
                title = item.title,
                artist = item.channelName,
                onProgress = { pct ->
                    if (pct != lastPct) {
                        lastPct = pct
                        updateJob(clipId) {
                            it.copy(state = CacheJobState.EXTRACTING_AUDIO, progressPercent = pct)
                        }
                        scope.launch(Dispatchers.IO) {
                            repository.updateAudioExtraction(
                                id = item.id,
                                status = ExtractionStatus.EXTRACTING,
                                progress = pct,
                                localAudioPath = null,
                                bitrateKbps = bitrate
                            )
                        }
                    }
                }
            )
        ) {
            is AudioExtractionResult.Success -> {
                repository.updateAudioExtraction(
                    id = item.id,
                    status = ExtractionStatus.COMPLETED,
                    progress = 100,
                    localAudioPath = res.outputPath,
                    bitrateKbps = bitrate
                )
            }
            is AudioExtractionResult.Failure -> {
                repository.updateAudioExtraction(
                    id = item.id,
                    status = ExtractionStatus.FAILED,
                    progress = 0,
                    localAudioPath = null,
                    bitrateKbps = bitrate,
                    errorMessage = res.reason
                )
            }
        }
    }

    private fun upsertJob(job: ClipCacheJob) {
        _jobs.update { it + (job.clipId to job) }
    }

    private fun updateJob(clipId: String, transform: (ClipCacheJob) -> ClipCacheJob) {
        _jobs.update { current ->
            val existing = current[clipId] ?: return@update current
            current + (clipId to transform(existing))
        }
    }
}

internal data class RangeResumePlan(
    val shouldResumeWithRange: Boolean,
    val resumeOffset: Long
)

internal fun isRetryableStreamTransferException(error: Throwable): Boolean {
    if (error is java.net.ProtocolException ||
        error is java.io.EOFException ||
        error is java.net.SocketTimeoutException ||
        error is java.net.SocketException ||
        error is java.io.InterruptedIOException
    ) {
        return true
    }
    val msg = error.message.orEmpty().lowercase()
    return msg.contains("unexpected end of stream") ||
        msg.contains("connection reset") ||
        msg.contains("broken pipe") ||
        msg.contains("stream was reset") ||
        msg.contains("timeout")
}

internal fun computeRangeResumeState(
    writtenBytes: Long,
    knownTotalBytes: Long,
    hadTransferError: Boolean,
    usedUmp: Boolean
): RangeResumePlan {
    if (usedUmp) {
        return RangeResumePlan(
            shouldResumeWithRange = hadTransferError,
            resumeOffset = 0L
        )
    }
    val safeWritten = writtenBytes.coerceAtLeast(0L)
    if (hadTransferError) {
        return RangeResumePlan(
            shouldResumeWithRange = true,
            resumeOffset = safeWritten
        )
    }
    val isShortRead = knownTotalBytes > 0L && safeWritten in 1L until knownTotalBytes
    return RangeResumePlan(
        shouldResumeWithRange = isShortRead,
        resumeOffset = if (isShortRead) safeWritten else 0L
    )
}

internal fun parseContentRangeTotalBytes(header: String?): Long {
    if (header.isNullOrBlank()) return -1L
    val slashIdx = header.lastIndexOf('/')
    if (slashIdx < 0 || slashIdx + 1 >= header.length) return -1L
    val totalPart = header.substring(slashIdx + 1).trim()
    if (totalPart == "*") return -1L
    return totalPart.toLongOrNull()?.takeIf { it > 0L } ?: -1L
}

internal fun parseClenFromUrl(url: String): Long {
    val match = Regex("""[?&]clen=(\d+)""").find(url) ?: return -1L
    return match.groupValues.getOrNull(1)?.toLongOrNull()?.takeIf { it > 0L } ?: -1L
}

internal fun buildGoogleVideoRangeUrl(url: String, startOffset: Long, endByte: Long): String {
    val stripped = YouTubeFeedService.stripUrlQueryParam(url, "range")
    val safeStart = startOffset.coerceAtLeast(0L)
    val safeEnd = endByte.coerceAtLeast(safeStart)
    val hashIdx = stripped.indexOf('#')
    val base = if (hashIdx >= 0) stripped.substring(0, hashIdx) else stripped
    val fragment = if (hashIdx >= 0) stripped.substring(hashIdx) else ""
    val sep = if (base.contains('?')) '&' else '?'
    return "$base${sep}range=$safeStart-$safeEnd$fragment"
}

internal fun computeNextChunkSize(currentChunkSize: Long, shrink: Boolean): Long {
    if (!shrink) return currentChunkSize.coerceIn(64L * 1024L, 2L * 1024L * 1024L)
    return when {
        currentChunkSize > 1024L * 1024L -> 1024L * 1024L
        currentChunkSize > 512L * 1024L -> 512L * 1024L
        currentChunkSize > 256L * 1024L -> 256L * 1024L
        currentChunkSize > 128L * 1024L -> 128L * 1024L
        else -> 64L * 1024L
    }
}

internal fun shouldUseQueryRangeForAttempt(
    isGoogleVideo: Boolean,
    queryRangeDisabled: Boolean,
    usedUmpForRange: Boolean,
    attemptIndex: Int
): Boolean {
    if (!isGoogleVideo || queryRangeDisabled || usedUmpForRange) return false
    return attemptIndex % 2 == 0
}

internal fun rewriteUrlHost(url: String, newHost: String): String? {
    val cleanHost = newHost.trim().lowercase()
    if (cleanHost.isBlank() || cleanHost.contains('/') || cleanHost.contains(' ') || cleanHost.contains('@')) {
        return null
    }
    return runCatching {
        val uri = java.net.URI(url)
        val scheme = uri.scheme?.takeIf { it.equals("https", true) || it.equals("http", true) } ?: return null
        val authority = uri.rawAuthority ?: return null
        val portSuffix = if (uri.port > 0) ":${uri.port}" else ""
        val schemePrefix = "$scheme://"
        if (!url.startsWith(schemePrefix, ignoreCase = true)) return null
        val afterScheme = url.substring(schemePrefix.length)
        val rest = afterScheme.substring(authority.length)
        "$schemePrefix$cleanHost$portSuffix$rest"
    }.getOrNull()
}

internal fun buildAlternateGoogleVideoUrls(url: String, maxAlternates: Int = 5): List<String> {
    if (maxAlternates <= 0) return emptyList()
    val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return emptyList()
    val currentHost = uri.host?.lowercase()?.takeIf { it.isNotBlank() } ?: return emptyList()
    val isGv = currentHost == "googlevideo.com" || currentHost.endsWith(".googlevideo.com")
    if (!isGv) return emptyList()

    val candidateHosts = LinkedHashSet<String>()
    // 1. Prefer explicit fallback_host query parameter if it stays on googlevideo.com
    val fallbackMatch = Regex("""(?:^|&)fallback_host=([^&#]+)""").find(uri.rawQuery.orEmpty())
    if (fallbackMatch != null) {
        val decoded = runCatching {
            java.net.URLDecoder.decode(fallbackMatch.groupValues[1], "UTF-8")
        }.getOrDefault(fallbackMatch.groupValues[1]).trim().lowercase()
        val isAllowedFallback = decoded == "googlevideo.com" || decoded.endsWith(".googlevideo.com")
        if (isAllowedFallback && decoded != currentHost) {
            candidateHosts.add(decoded)
        }
    }

    // 2. Sibling rr1..rr5 / r1..r5 hosts within the same ISP cache cluster
    val siblingMatch = Regex("""^(rr?)(\d+)(---sn-[a-z0-9-]+\.googlevideo\.com)$""").matchEntire(currentHost)
    if (siblingMatch != null) {
        val prefix = siblingMatch.groupValues[1]
        val currentIdx = siblingMatch.groupValues[2]
        val suffix = siblingMatch.groupValues[3]
        for (idx in 1..5) {
            val idxStr = idx.toString()
            if (idxStr != currentIdx) {
                candidateHosts.add("$prefix$idxStr$suffix")
            }
        }
    }

    return candidateHosts
        .mapNotNull { host -> rewriteUrlHost(url, host) }
        .filterNot { it == url }
        .distinct()
        .take(maxAlternates)
}

internal fun selectPreferredFailureMessage(
    finalErrorMessage: String,
    lastDownloadErrorMessage: String?,
    lastDownloadSourceLabel: String?
): String {
    val cleanFinal = finalErrorMessage.trim()
    val cleanDownload = lastDownloadErrorMessage?.trim()?.takeIf { it.isNotBlank() } ?: return cleanFinal
    val isGenericExclusionBlock = cleanFinal.contains("No playable format available", ignoreCase = true) ||
        cleanFinal.contains("Could not resolve a direct downloadable stream", ignoreCase = true)
    if (!isGenericExclusionBlock) return cleanFinal
    val srcSuffix = lastDownloadSourceLabel?.takeIf { it.isNotBlank() }?.let { " [$it]" }.orEmpty()
    return "$cleanDownload$srcSuffix (all fallback streams also failed)"
}

