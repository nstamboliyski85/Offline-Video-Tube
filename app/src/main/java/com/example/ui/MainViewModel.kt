package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppDatabase
import com.example.data.local.AudioAnimationMode
import com.example.data.local.BackupPermanentMediaHint
import com.example.data.local.ContainerTrackTarget
import com.example.data.local.CustomMirrorEntry
import com.example.data.local.DownloadQuality
import com.example.data.local.MediaRepository
import com.example.data.local.PreviouslyDownloadedBackupStore
import com.example.data.local.RestoredFolderRestoreSpec
import com.example.data.local.RestoredPlaylistRestoreSpec
import com.example.data.local.StorageDestination
import com.example.data.local.UserPreferencesRepository
import com.example.data.local.UserSettings
import com.example.data.local.extractCanonicalYouTubeId
import com.example.data.local.hasValidLocalMedia
import com.example.data.local.mergeCustomMirror
import com.example.data.local.normalizeCustomMirrorKind
import com.example.data.local.normalizeCustomMirrorUrl
import com.example.data.local.normalizeLooseSongTitleKey
import com.example.BuildConfig
import com.example.data.media.AppCache
import com.example.data.media.ApkInspectionResult
import com.example.data.media.AppErrorCategory
import com.example.data.media.AppErrorLogEntry
import com.example.data.media.AppErrorLogger
import com.example.data.media.AppUpdateManager
import com.example.data.media.AppUpdateState
import com.example.data.media.GitHubReleaseInfo
import com.example.data.media.compareVersionNames
import com.example.data.media.normalizeGitHubRepoSlug
import com.example.data.media.AudioExtractionResult
import com.example.data.media.AudioExtractor
import com.example.data.media.BatchCacheManager
import com.example.data.media.CacheDownloadDiagnosticEntry
import com.example.data.media.CacheDownloadStage
import com.example.data.media.CacheJobState
import com.example.data.media.CachedClipStatus
import com.example.data.media.ClipCacheJob
import com.example.data.media.CleanupCandidate
import com.example.data.media.DiscoveredOfflineMedia
import com.example.data.media.EqualizerPresets
import com.example.data.media.findExistingOfflineMatchForClip
import com.example.data.media.findLibraryCleanupCandidates
import com.example.data.media.MediaExportHelper
import com.example.data.media.PermanentMediaRef
import com.example.data.media.buildPermanentBackupFileName
import com.example.data.media.Mp3CutResult
import com.example.data.media.Mp3CutterEngine
import com.example.data.media.Mp3Id3TagHelper
import com.example.data.media.Mp3Id3Tags
import com.example.data.media.OfflineCacheTarget
import com.example.data.media.OfflinePlaybackController
import com.example.data.media.OfflinePlayerState
import com.example.data.media.RetryQueueEntry
import com.example.data.media.RetryQueueManager
import com.example.data.media.FirebaseSmartHearRepository
import com.example.data.media.SmartHearAudioRecorder
import com.example.data.media.SmartHearMatch
import com.example.data.media.SmartHearRepository
import com.example.data.media.StorageHeavyItem
import com.example.data.media.StorageItemCategory
import com.example.data.media.StorageUsageBreakdown
import com.example.data.media.SystemToneType
import com.example.data.media.computeStorageUsageBreakdown
import com.example.data.media.readDeviceStorageStats
import com.example.data.media.isAudioMediaExtension
import com.example.data.media.isValidLocalMediaFile
import com.example.data.media.maxCacheBytesForGb
import com.example.data.media.resolveStreamMediaExtension
import com.example.data.media.resolveUniqueLocalFile
import com.example.data.media.sanitizeMediaFileName
import com.example.data.media.validateExportedMediaFile
import com.example.data.model.DownloadMediaType
import com.example.data.model.DownloadStatus
import com.example.data.model.ExtractionStatus
import com.example.data.model.FolderEntity
import com.example.data.model.FolderWithContent
import com.example.data.model.MediaItemEntity
import com.example.data.model.PlaylistEntity
import com.example.data.model.PlaylistWithItems
import com.example.data.model.YouTubeFeedClip
import com.example.data.remote.MirrorHealthResult
import com.example.data.remote.WebViewStreamExtractor
import com.example.data.remote.YouTubeFeedService
import com.example.data.remote.isProgressiveVideoPlaybackUrl
import com.example.data.remote.isStreamUrlUnexpired
import com.example.data.remote.sanitizeCapturedStreamUrl
import com.example.ui.theme.ThemePreference
import kotlinx.coroutines.Dispatchers
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class LibraryFilter {
    ALL,
    VIDEOS,
    AUDIO,
    PLAYLISTS
}

data class CachedClipUiItem(
    val clip: YouTubeFeedClip,
    val savedEntity: MediaItemEntity?,
    val cacheStatus: CachedClipStatus,
    val cacheJob: ClipCacheJob? = null,
    val isPinned: Boolean = false
)

data class CacheLimitAlertState(
    val attemptedClipTitle: String,
    val usedBytes: Long,
    val limitBytes: Long,
    val maxCacheSizeGb: Int,
    val alreadyOfflineCachedCount: Int
)

private fun MediaItemEntity.toFeedClip(): YouTubeFeedClip = YouTubeFeedClip(
    id = id,
    title = title,
    channelName = channelName,
    sourceUrl = sourceUrl,
    directStreamUrl = directStreamUrl,
    embedUrl = embedUrl,
    platformName = platformName,
    youtubeVideoId = youtubeVideoId,
    thumbnailUrl = thumbnailUrl,
    durationSeconds = durationSeconds,
    isDirectDownloadable = !directStreamUrl.isNullOrBlank()
)

data class WatchUiState(
    val searchOrUrlInput: String = "",
    val activeSearchQuery: String = "",
    val isLoadingFeed: Boolean = false,
    val isResolvingUrl: Boolean = false,
    val isSearchingYouTube: Boolean = false,
    val isResolvingActiveStream: Boolean = false,
    val activeStreamUserAgent: String? = null,
    val activeStreamCookieHeader: String? = null,
    val activeStreamBlockReason: String? = null,
    val activeStreamRequiresSignIn: Boolean = false,
    val isYouTubeSignedIn: Boolean = false,
    val autoPlayRequestNonce: Long = 0L,
    val pauseMainPlayerNonce: Long = 0L,
    val searchResults: List<YouTubeFeedClip> = emptyList(),
    val searchCurrentPage: Int = 1,
    val searchPageSize: Int = 10,
    val searchContinuationToken: String? = null,
    val searchContinuationIsYtMusic: Boolean = false,
    val isLoadingMoreSearch: Boolean = false,
    val searchError: String? = null,
    val searchYouTubeAudioOnly: Boolean = false,
    val recentSearches: List<String> = emptyList(),
    val activeClip: YouTubeFeedClip? = null,
    val feedError: String? = null
)

data class ExternalUrlSheetState(
    val isOpen: Boolean = false,
    val urlInput: String = "",
    val isResolving: Boolean = false,
    val resolvedClip: YouTubeFeedClip? = null,
    val errorMessage: String? = null
)

enum class SmartHearPhase {
    IDLE,
    LISTENING,
    ANALYZING,
    SUCCESS,
    ERROR
}

data class SmartHearState(
    val isSheetOpen: Boolean = false,
    val phase: SmartHearPhase = SmartHearPhase.IDLE,
    val amplitude: Float = 0f,
    val elapsedSeconds: Int = 0,
    val maxSeconds: Int = SmartHearAudioRecorder.MAX_RECORDING_SECONDS,
    val heardSummary: String = "",
    val matches: List<SmartHearMatch> = emptyList(),
    val errorMessage: String? = null,
    val descriptionInput: String = ""
)

data class SleepTimerState(
    val isActive: Boolean = false,
    val remainingSeconds: Long = 0L,
    val durationMinutes: Int = 0
)

enum class Mp3CutDestination(val label: String, val subtitle: String) {
    MUSIC_MP3_CUT("OfflineVideoTube/mp3Cut", "Music/OfflineVideoTube/mp3Cut"),
    DOWNLOADS_MP3_CUT("Downloads/mp3Cut", "Downloads/OfflineVideoTube/mp3Cut"),
    APP_MP3_CUT("App Storage", "App Offline Storage (offline_audio/mp3Cut)"),
    RINGTONES("Ringtones", "Ringtones/OfflineVideoTube (System Ringtone)"),
    ALARMS("Alarms", "Alarms/OfflineVideoTube (System Alarm)"),
    CUSTOM_PICKER("Choose Folder", "Pick custom save location")
}

data class Mp3CutterUiState(
    val selectedItem: MediaItemEntity? = null,
    val mp3FilePath: String? = null,
    val durationMs: Long = 0L,
    val waveformPeaks: List<Float> = emptyList(),
    val isPreparingMp3: Boolean = false,
    val prepareProgress: Int = 0,
    val prepareStatus: String = "",
    val isCutting: Boolean = false,
    val cutProgress: Int = 0,
    val isSavingTags: Boolean = false,
    val isExportingTone: Boolean = false,
    val tagTitle: String = "",
    val tagArtist: String = "",
    val tagAlbum: String = "Offline Video Tube",
    val errorMessage: String? = null,
    val lastSavedSummary: String? = null,
    val lastSavedToneType: SystemToneType? = null,
    val lastCutEntity: MediaItemEntity? = null
)

data class DuplicateDownloadPromptState(
    val clip: YouTubeFeedClip,
    val existingItem: MediaItemEntity,
    val autoSaveToStorage: Boolean = true,
    val autoExtractAudio: Boolean = false,
    val preferAudioOnly: Boolean = false
)

data class OfflineSuggestionsState(
    val sourceMediaId: String? = null,
    val sameArtistOnly: Boolean = false,
    val items: List<YouTubeFeedClip> = emptyList(),
    val currentPage: Int = 1,
    val pageSize: Int = 5,
    val continuationToken: String? = null,
    val usesNextEndpoint: Boolean = false,
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val errorMessage: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private var searchJob: Job? = null
    private var streamResolveJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var mp3PrepareJob: Job? = null
    private var suggestionsJob: Job? = null
    private var apkDownloadJob: Job? = null
    private var smartHearMonitorJob: Job? = null
    private var smartHearAnalysisJob: Job? = null

    private val database = AppDatabase.getInstance(application)
    private val repository = MediaRepository(application, database.mediaDao())
    private val prefsRepository = UserPreferencesRepository(application)
    private val feedService = YouTubeFeedService()
    private val webViewExtractor = WebViewStreamExtractor(application, feedService)
    private val audioExtractor = AudioExtractor(application)
    private val mp3CutterEngine = Mp3CutterEngine(application)
    private val smartHearRepository: SmartHearRepository = FirebaseSmartHearRepository()
    private val smartHearRecorder = SmartHearAudioRecorder(application)

    private val retryQueueManager: RetryQueueManager = RetryQueueManager(
        context = application,
        onAutoResume = { eligibleEntries ->
            viewModelScope.launch(Dispatchers.IO) {
                val maxGb = userSettings.value.maxCacheSizeGb
                if (AppCache.isCacheLimitReached(application, maxGb)) return@launch
                var resumed = 0
                eligibleEntries.forEach { entry ->
                    val clip = entry.toFeedClip()
                    val started = batchCacheManager.enqueueClips(
                        clips = listOf(clip),
                        autoSaveToStorage = entry.autoSaveToStorage,
                        autoExtractAudio = entry.autoExtractAudio,
                        forceRedownload = false,
                        preferAudioOnly = entry.preferAudioOnly
                    )
                    resumed += started
                }
                if (resumed > 0) {
                    _snackbarEvents.tryEmit("Network restored — auto-retrying $resumed queued download${if (resumed == 1) "" else "s"}...")
                }
            }
        }
    )

    val retryQueueEntries: StateFlow<List<RetryQueueEntry>> = retryQueueManager.entries
    val retryAutoResumeEnabled: StateFlow<Boolean> = retryQueueManager.autoResumeEnabled

    private val batchCacheManager: BatchCacheManager = BatchCacheManager(
        context = application,
        repository = repository,
        mediaDao = database.mediaDao(),
        feedService = feedService,
        webViewExtractor = webViewExtractor,
        audioExtractor = audioExtractor,
        scope = viewModelScope,
        onNotify = { message -> _snackbarEvents.tryEmit(message) },
        getAudioQualityKbps = { userSettings.value.audioQualityKbps },
        getPreferredDownloadQuality = { userSettings.value.preferredDownloadQuality },
        getMaxCacheSizeGb = { userSettings.value.maxCacheSizeGb },
        getRemoveFromCacheAfterDownload = { userSettings.value.removeFromCacheAfterDownload },
        getDefaultStorageDestination = { userSettings.value.defaultStorageDestination },
        getCustomStorageTreeUri = { userSettings.value.customStorageTreeUri },
        getCustomStorageFolderLabel = { userSettings.value.customStorageFolderLabel },
        onCacheLimitReached = { title, usedBytes, limitBytes ->
            triggerCacheLimitAlert(title, usedBytes, limitBytes)
        },
        onClipSucceeded = { clipId ->
            retryQueueManager.removeEntry(clipId)
            _ytMusicProposals.update { it - clipId }
        },
        onClipFailed = { clip, autoSave, autoExtract, preferAudio, errorMessage ->
            retryQueueManager.recordFailure(
                clip = clip,
                autoSaveToStorage = autoSave,
                autoExtractAudio = autoExtract,
                preferAudioOnly = preferAudio,
                errorMessage = errorMessage
            )
            if (!clip.id.startsWith("local_") && !clip.id.startsWith("cut_")) {
                viewModelScope.launch {
                    val alt = feedService.findYouTubeMusicAlternative(
                        title = clip.title,
                        channelName = clip.channelName,
                        excludeVideoId = clip.youtubeVideoId
                    )
                    if (alt != null) {
                        _ytMusicProposals.update { current -> current + (clip.id to alt) }
                        _snackbarEvents.tryEmit(
                            "Cache failed for \"${clip.title}\" — YouTube Music alternative ready"
                        )
                    }
                }
            }
        },
        maxConcurrent = 3
    )

    val cacheJobs: StateFlow<Map<String, ClipCacheJob>> = batchCacheManager.jobs

    val playbackController = OfflinePlaybackController(
        context = application,
        scope = viewModelScope,
        onPersistPosition = { id, pos -> repository.updatePlaybackPosition(id, pos) },
        onPlaybackError = { message -> _snackbarEvents.tryEmit(message) },
        resolveEntitiesByIds = { ids -> repository.getMediaByIds(ids) }
    )

    val playerState: StateFlow<OfflinePlayerState> = playbackController.state

    val userSettings: StateFlow<UserSettings> = prefsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserSettings())

    val allMedia: StateFlow<List<MediaItemEntity>> = repository.allMedia
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val watchedClips: StateFlow<List<MediaItemEntity>> = repository.watchedClips
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val offlineVideos: StateFlow<List<MediaItemEntity>> = repository.offlineVideos
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val offlineAudio: StateFlow<List<MediaItemEntity>> = repository.offlineAudio
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val playlistsWithItems: StateFlow<List<PlaylistWithItems>> = repository.playlistsWithItems
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val foldersWithContent: StateFlow<List<FolderWithContent>> = repository.foldersWithContent
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _watchState = MutableStateFlow(WatchUiState())
    val watchState: StateFlow<WatchUiState> = _watchState.asStateFlow()

    private val _ytMusicProposals = MutableStateFlow<Map<String, YouTubeFeedClip>>(emptyMap())
    val ytMusicProposals: StateFlow<Map<String, YouTubeFeedClip>> = _ytMusicProposals.asStateFlow()

    private val _externalUrlSheetState = MutableStateFlow(ExternalUrlSheetState())
    val externalUrlSheetState: StateFlow<ExternalUrlSheetState> = _externalUrlSheetState.asStateFlow()

    private val _smartHearState = MutableStateFlow(SmartHearState())
    val smartHearState: StateFlow<SmartHearState> = _smartHearState.asStateFlow()

    private val _cachedSearchQuery = MutableStateFlow("")
    val cachedSearchQuery: StateFlow<String> = _cachedSearchQuery.asStateFlow()

    private val _mirrorHealthResults = MutableStateFlow<List<MirrorHealthResult>>(emptyList())
    val mirrorHealthResults: StateFlow<List<MirrorHealthResult>> = _mirrorHealthResults.asStateFlow()

    private val _isProbingMirrors = MutableStateFlow(false)
    val isProbingMirrors: StateFlow<Boolean> = _isProbingMirrors.asStateFlow()

    val cleanupCandidates: StateFlow<List<CleanupCandidate>> = allMedia
        .map { list -> findLibraryCleanupCandidates(list) }
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val cachedClips: StateFlow<List<CachedClipUiItem>> = combine(
        AppCache.cacheUpdates,
        allMedia,
        _watchState,
        batchCacheManager.jobs
    ) { _, mediaList, watch, activeJobMap ->
        val appContext = getApplication<Application>()
        val savedById = mediaList.associateBy { it.id }
        val candidates = linkedMapOf<String, YouTubeFeedClip>()
        watch.activeClip?.let { candidates[it.id] = it }
        watch.searchResults.forEach { candidates.putIfAbsent(it.id, it) }
        activeJobMap.keys.forEach { jobId ->
            batchCacheManager.getClipForJob(jobId)?.let { candidates.putIfAbsent(jobId, it) }
        }
        mediaList.forEach { entity ->
            candidates.putIfAbsent(entity.id, entity.toFeedClip())
        }

        candidates.values.mapNotNull { clip ->
            val saved = savedById[clip.id]
            val job = activeJobMap[clip.id]
            val streamHint = clip.directStreamUrl ?: saved?.directStreamUrl
            val status = AppCache.getClipCacheStatus(
                context = appContext,
                clipId = clip.id,
                directStreamUrl = streamHint,
                youtubeVideoId = clip.youtubeVideoId ?: saved?.youtubeVideoId
            )
            if (status.isInCache || job != null) {
                CachedClipUiItem(
                    clip = clip,
                    savedEntity = saved,
                    cacheStatus = status,
                    cacheJob = job,
                    isPinned = AppCache.isClipPinned(appContext, clip.id)
                )
            } else {
                null
            }
        }.sortedWith(
            compareByDescending<CachedClipUiItem> { it.cacheJob?.isActive == true }
                .thenByDescending { it.isPinned }
                .thenByDescending { it.cacheStatus.isFullyCached }
                .thenByDescending { it.savedEntity?.isOfflineVideoAvailable == true }
                .thenByDescending { it.cacheStatus.cachedBytes }
        )
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val cacheDownloadDiagnostics: StateFlow<List<CacheDownloadDiagnosticEntry>> = combine(
        batchCacheManager.diagnostics,
        allMedia,
        cachedClips
    ) { sessionEntries, mediaList, cachedList ->
        val merged = LinkedHashMap<String, CacheDownloadDiagnosticEntry>()
        sessionEntries.forEach { entry ->
            merged[entry.clipId] = entry
        }
        val mediaById = mediaList.associateBy { it.id }

        cachedList.forEach { item ->
            if (!merged.containsKey(item.clip.id)) {
                val saved = item.savedEntity ?: mediaById[item.clip.id]
                val file = saved?.localVideoPath?.let(::File)
                val durCheck = if (item.clip.id.startsWith("local_") || item.clip.id.startsWith("cut_")) 1L else item.clip.durationSeconds
                val offlineOk = saved?.isOfflineVideoAvailable == true &&
                    isValidLocalMediaFile(file, expectedDurationSeconds = durCheck, isAudioOnly = false)
                val offlineAudioOk = saved?.isOfflineAudioAvailable == true &&
                    isValidLocalMediaFile(saved.localAudioPath?.let(::File), expectedDurationSeconds = durCheck, isAudioOnly = true)
                val stage = when {
                    item.cacheJob?.state == CacheJobState.FAILED || saved?.downloadStatus == DownloadStatus.FAILED ->
                        CacheDownloadStage.FAILED
                    item.cacheJob?.isActive == true ->
                        CacheDownloadStage.IN_PROGRESS
                    offlineOk || offlineAudioOk ->
                        CacheDownloadStage.SUCCESS
                    item.cacheStatus.isFullyCached ->
                        CacheDownloadStage.CACHED_ONLY
                    item.cacheStatus.isPartiallyCached ->
                        CacheDownloadStage.IN_PROGRESS
                    else ->
                        CacheDownloadStage.FAILED
                }
                val sizeBytes = file?.takeIf { it.exists() }?.length()
                    ?: saved?.downloadedBytes?.takeIf { it > 0L }
                    ?: item.cacheStatus.cachedBytes
                val headline = when (stage) {
                    CacheDownloadStage.SUCCESS -> "Saved offline"
                    CacheDownloadStage.CACHED_ONLY -> "Cached 100% (ready to save offline)"
                    CacheDownloadStage.IN_PROGRESS -> "Caching ${item.cacheStatus.progressPercent}%"
                    CacheDownloadStage.FAILED -> saved?.errorMessage ?: item.cacheJob?.errorMessage ?: "Download/cache incomplete"
                }
                merged[item.clip.id] = CacheDownloadDiagnosticEntry(
                    clipId = item.clip.id,
                    title = item.clip.title,
                    stage = stage,
                    statusHeadline = headline,
                    sourceLabel = if (offlineOk || offlineAudioOk) "Offline Storage" else "Watch Stream Cache",
                    cacheOk = item.cacheStatus.isFullyCached,
                    cachedBytes = item.cacheStatus.cachedBytes,
                    totalBytes = item.cacheStatus.contentLength,
                    downloadOk = offlineOk || offlineAudioOk,
                    savedLocation = saved?.savedLocationLabel,
                    downloadedBytes = if (offlineOk || offlineAudioOk) sizeBytes else 0L,
                    errorMessage = if (stage == CacheDownloadStage.FAILED) headline else null,
                    timestampMs = maxOf(saved?.watchedAt ?: 0L, saved?.createdAt ?: 0L)
                )
            }
        }

        mediaList
            .filter {
                !merged.containsKey(it.id) &&
                    (it.downloadStatus == DownloadStatus.FAILED ||
                        it.isOfflineVideoAvailable ||
                        it.isOfflineAudioAvailable)
            }
            .take(25)
            .forEach { entity ->
                val isFailed = entity.downloadStatus == DownloadStatus.FAILED
                val savedFile = entity.localVideoPath?.let(::File) ?: entity.localAudioPath?.let(::File)
                val bytes = savedFile?.takeIf { it.exists() }?.length() ?: entity.downloadedBytes
                merged[entity.id] = CacheDownloadDiagnosticEntry(
                    clipId = entity.id,
                    title = entity.title,
                    stage = if (isFailed) CacheDownloadStage.FAILED else CacheDownloadStage.SUCCESS,
                    statusHeadline = if (isFailed) {
                        entity.errorMessage ?: "Download failed"
                    } else {
                        "Saved offline"
                    },
                    sourceLabel = if (isFailed) "Download Manager" else "Offline Library",
                    cacheOk = false,
                    cachedBytes = 0L,
                    totalBytes = entity.totalBytes,
                    downloadOk = !isFailed,
                    savedLocation = entity.savedLocationLabel,
                    downloadedBytes = if (!isFailed) bytes else 0L,
                    errorMessage = if (isFailed) (entity.errorMessage ?: "Download failed") else null,
                    timestampMs = maxOf(entity.watchedAt, entity.createdAt)
                )
            }

        merged.values.toList()
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val appErrorLogs: StateFlow<List<AppErrorLogEntry>> = AppErrorLogger.entries

    fun clearCacheDiagnostics() {
        batchCacheManager.clearDiagnostics()
    }

    fun clearAppErrorLogs() {
        AppErrorLogger.clear()
    }

    val storageUsageBreakdown: StateFlow<StorageUsageBreakdown> = combine(
        allMedia,
        cachedClips,
        AppCache.cacheUpdates,
        userSettings
    ) { mediaList, cachedList, _, settings ->
        val appContext = getApplication<Application>()
        var videosBytes = 0L
        var audioBytes = 0L
        var videosCount = 0
        var audioCount = 0
        val seenVideoPaths = HashSet<String>()
        val seenAudioPaths = HashSet<String>()
        val heavyItems = mutableListOf<StorageHeavyItem>()

        mediaList.forEach { item ->
            item.localVideoPath
                ?.let(::File)
                ?.takeIf { it.exists() && it.length() > 0L }
                ?.let { file ->
                    if (seenVideoPaths.add(file.absolutePath)) {
                        val size = file.length()
                        videosBytes += size
                        videosCount++
                        heavyItems.add(
                            StorageHeavyItem(
                                clipId = item.id,
                                title = item.title,
                                channelName = item.channelName,
                                category = StorageItemCategory.VIDEO,
                                bytes = size
                            )
                        )
                    }
                }
            item.localAudioPath
                ?.let(::File)
                ?.takeIf { it.exists() && it.length() > 0L }
                ?.let { file ->
                    if (seenAudioPaths.add(file.absolutePath)) {
                        val size = file.length()
                        audioBytes += size
                        audioCount++
                        heavyItems.add(
                            StorageHeavyItem(
                                clipId = item.id,
                                title = item.title,
                                channelName = item.channelName,
                                category = StorageItemCategory.AUDIO,
                                bytes = size
                            )
                        )
                    }
                }
        }

        val cacheBytes = AppCache.getTotalCacheBytes(appContext)
        var pinnedBytes = 0L
        var pinnedCount = 0
        cachedList.forEach { cached ->
            val bytes = cached.cacheStatus.cachedBytes.coerceAtLeast(0L)
            if (cached.isPinned) {
                pinnedCount++
                pinnedBytes += bytes
            }
            if (bytes > 0L) {
                heavyItems.add(
                    StorageHeavyItem(
                        clipId = cached.clip.id,
                        title = cached.clip.title,
                        channelName = cached.clip.channelName,
                        category = StorageItemCategory.CACHE,
                        bytes = bytes,
                        isPinned = cached.isPinned
                    )
                )
            }
        }

        val (deviceTotalBytes, deviceAvailableBytes) = readDeviceStorageStats(appContext)
        val topLargest = heavyItems
            .sortedByDescending { it.bytes }
            .take(5)

        computeStorageUsageBreakdown(
            offlineVideosBytes = videosBytes,
            offlineAudioBytes = audioBytes,
            cacheBytes = cacheBytes,
            maxCacheSizeGb = settings.maxCacheSizeGb,
            offlineVideosCount = videosCount,
            offlineAudioCount = audioCount,
            cachedClipsCount = cachedList.size,
            pinnedCacheBytes = pinnedBytes,
            pinnedCacheCount = pinnedCount,
            deviceTotalBytes = deviceTotalBytes,
            deviceAvailableBytes = deviceAvailableBytes,
            topLargestItems = topLargest
        )
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), StorageUsageBreakdown())

    private val _watchBatchMode = MutableStateFlow(false)
    val watchBatchMode: StateFlow<Boolean> = _watchBatchMode.asStateFlow()

    private val _selectedWatchBatchIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedWatchBatchIds: StateFlow<Set<String>> = _selectedWatchBatchIds.asStateFlow()

    private val _libraryFilter = MutableStateFlow(LibraryFilter.ALL)
    val libraryFilter: StateFlow<LibraryFilter> = _libraryFilter.asStateFlow()

    private val _librarySearch = MutableStateFlow("")
    val librarySearch: StateFlow<String> = _librarySearch.asStateFlow()

    private val _selectedBatchIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedBatchIds: StateFlow<Set<String>> = _selectedBatchIds.asStateFlow()

    private val _openedFolderId = MutableStateFlow<Long?>(null)
    val openedFolder: StateFlow<FolderWithContent?> = combine(
        foldersWithContent,
        _openedFolderId
    ) { folders, id ->
        if (id == null) null else folders.find { it.folder.id == id }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val openedFolderOrderedItems: StateFlow<List<MediaItemEntity>> = _openedFolderId
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList()) else repository.observeOrderedFolderItems(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _openedPlaylistId = MutableStateFlow<Long?>(null)
    val openedPlaylist: StateFlow<PlaylistWithItems?> = combine(
        playlistsWithItems,
        _openedPlaylistId
    ) { playlists, id ->
        if (id == null) null else playlists.find { it.playlist.id == id }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val openedPlaylistOrderedItems: StateFlow<List<MediaItemEntity>> = _openedPlaylistId
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList()) else repository.observeOrderedPlaylistItems(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _playlistPickerMediaIds = MutableStateFlow<List<String>?>(null)
    val playlistPickerMediaIds: StateFlow<List<String>?> = _playlistPickerMediaIds.asStateFlow()

    private val _storageLocationPromptClip = MutableStateFlow<YouTubeFeedClip?>(null)
    val storageLocationPromptClip: StateFlow<YouTubeFeedClip?> = _storageLocationPromptClip.asStateFlow()

    private val _pendingCustomPickerClip = MutableStateFlow<YouTubeFeedClip?>(null)
    val pendingCustomPickerClip: StateFlow<YouTubeFeedClip?> = _pendingCustomPickerClip.asStateFlow()

    private val _sleepTimerState = MutableStateFlow(SleepTimerState())
    val sleepTimerState: StateFlow<SleepTimerState> = _sleepTimerState.asStateFlow()

    private val _mp3CutterState = MutableStateFlow(Mp3CutterUiState())
    val mp3CutterState: StateFlow<Mp3CutterUiState> = _mp3CutterState.asStateFlow()

    private val _offlineSuggestionsState = MutableStateFlow(OfflineSuggestionsState())
    val offlineSuggestionsState: StateFlow<OfflineSuggestionsState> = _offlineSuggestionsState.asStateFlow()

    private val _isScanningDeviceFolders = MutableStateFlow(false)
    val isScanningDeviceFolders: StateFlow<Boolean> = _isScanningDeviceFolders.asStateFlow()

    private val backupStateStore = PreviouslyDownloadedBackupStore.fromContext(application)

    private val _previouslyDownloadedBackupIds = MutableStateFlow(backupStateStore.getPreviouslyDownloadedIds())
    val previouslyDownloadedBackupIds: StateFlow<Set<String>> = _previouslyDownloadedBackupIds.asStateFlow()

    private val _isBackupBusy = MutableStateFlow(false)
    val isBackupBusy: StateFlow<Boolean> = _isBackupBusy.asStateFlow()

    private val _backupStatusText = MutableStateFlow<String?>(null)
    val backupStatusText: StateFlow<String?> = _backupStatusText.asStateFlow()

    private val _pendingRestoredClipsToDownload = MutableStateFlow<List<YouTubeFeedClip>>(emptyList())
    val pendingRestoredClipsToDownload: StateFlow<List<YouTubeFeedClip>> = _pendingRestoredClipsToDownload.asStateFlow()

    private val _duplicateDownloadPrompt = MutableStateFlow<DuplicateDownloadPromptState?>(null)
    val duplicateDownloadPrompt: StateFlow<DuplicateDownloadPromptState?> = _duplicateDownloadPrompt.asStateFlow()

    private val _appUpdateState = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    val appUpdateState: StateFlow<AppUpdateState> = _appUpdateState.asStateFlow()

    private val _localApkUpdates = MutableStateFlow<List<ApkInspectionResult>>(emptyList())
    val localApkUpdates: StateFlow<List<ApkInspectionResult>> = _localApkUpdates.asStateFlow()

    private val _cacheLimitAlert = MutableStateFlow<CacheLimitAlertState?>(null)
    val cacheLimitAlert: StateFlow<CacheLimitAlertState?> = _cacheLimitAlert.asStateFlow()

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    private val smartPolicyMutex = Mutex()
    private var smartPolicyMonitorJob: Job? = null

    init {
        viewModelScope.launch {
            playbackController.pauseExternalPlayersNonce.collect { nonce ->
                if (nonce > 0L) {
                    _watchState.update {
                        it.copy(
                            pauseMainPlayerNonce = it.pauseMainPlayerNonce + 1L,
                            autoPlayRequestNonce = 0L
                        )
                    }
                }
            }
        }
        viewModelScope.launch {
            playerState.collect { pState ->
                val current = pState.currentItem
                if (pState.isFullPlayerOpen && current != null &&
                    _offlineSuggestionsState.value.sourceMediaId != current.id
                ) {
                    loadOfflinePlayerSuggestions(current, _offlineSuggestionsState.value.sameArtistOnly)
                }
            }
        }
        viewModelScope.launch {
            allMedia.collect { list ->
                val activeIds = buildSet {
                    playbackController.state.value.currentItem?.id?.let(::add)
                    playbackController.state.value.queue.forEach { add(it.id) }
                }
                if (activeIds.isNotEmpty()) {
                    list.forEach { entity ->
                        if (entity.id in activeIds) {
                            playbackController.updateMediaItemSnapshot(entity)
                        }
                    }
                }
            }
        }
        viewModelScope.launch {
            userSettings.collect { settings ->
                playbackController.setCrossfadeSeconds(settings.crossfadeSeconds)
                feedService.setPreferredMaxVideoHeight(settings.preferredDownloadQuality.maxHeight)
                feedService.setCustomMirrors(settings.customMirrors)
                feedService.setCustomMirrorUrl(settings.preferredMirrorOrigin)
                _watchState.update { it.copy(recentSearches = settings.recentSearches) }
                if (settings.cacheAutoCleanupDays > 0) {
                    viewModelScope.launch(Dispatchers.IO) {
                        AppCache.pruneExpiredUnpinnedCache(getApplication(), settings.cacheAutoCleanupDays)
                    }
                }
                if (settings.smartStoragePolicyEnabled) {
                    scheduleSmartStoragePolicyRun(400L)
                }
                if (_watchState.value.activeClip == null) {
                    val defaultClip = resolveDefaultActiveClip(settings.lastSearchedClip)
                    if (defaultClip != null) {
                        _watchState.update { state ->
                            if (state.activeClip == null) {
                                state.copy(activeClip = defaultClip)
                            } else {
                                state
                            }
                        }
                    }
                }
            }
        }
        viewModelScope.launch {
            combine(AppCache.cacheUpdates, allMedia) { _, _ -> Unit }.collect {
                if (userSettings.value.smartStoragePolicyEnabled) {
                    scheduleSmartStoragePolicyRun(2000L)
                }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { AppCache.getInstance(getApplication()) }
        }
        refreshFeeds()
    }

    private fun scheduleSmartStoragePolicyRun(delayMs: Long = 1500L) {
        smartPolicyMonitorJob?.cancel()
        smartPolicyMonitorJob = viewModelScope.launch {
            delay(delayMs)
            if (userSettings.value.smartStoragePolicyEnabled) {
                runSmartStoragePolicyInternal(emitSummarySnackbar = false)
            }
        }
    }

    private suspend fun runSmartStoragePolicyInternal(emitSummarySnackbar: Boolean) {
        smartPolicyMutex.withLock {
            val result = withContext(Dispatchers.IO) {
                val appContext = getApplication<Application>()
                val offlineTargets = repository.getAllMediaSnapshot()
                    .filter { item ->
                        item.isOfflineVideoAvailable &&
                            isValidLocalMediaFile(
                                file = item.localVideoPath?.let(::File),
                                expectedDurationSeconds = item.durationSeconds,
                                isAudioOnly = false
                            )
                    }
                    .map { item ->
                        OfflineCacheTarget(
                            clipId = item.id,
                            directStreamUrl = item.directStreamUrl,
                            youtubeVideoId = item.youtubeVideoId
                        )
                    }
                val activeIds = batchCacheManager.jobs.value
                    .filterValues { it.isActive }
                    .keys
                AppCache.enforceSmartStoragePolicy(
                    context = appContext,
                    offlineTargets = offlineTargets,
                    activeJobIds = activeIds,
                    maxCacheSizeGb = userSettings.value.maxCacheSizeGb
                )
            }
            if (emitSummarySnackbar) {
                val parts = buildList {
                    if (result.offlineDuplicatesRemoved > 0) {
                        add(
                            if (result.offlineDuplicatesRemoved == 1) "1 offline copy"
                            else "${result.offlineDuplicatesRemoved} offline copies"
                        )
                    }
                    if (result.expiredRemoved > 0) {
                        add("${result.expiredRemoved} expired (>30d)")
                    }
                }
                if (parts.isNotEmpty()) {
                    _snackbarEvents.tryEmit("Smart Storage Policy freed ${parts.joinToString(" & ")} from cache")
                } else if (result.triggeredCapacityCleanup) {
                    _snackbarEvents.tryEmit("Smart Storage Policy active (storage >85% capacity)")
                } else {
                    _snackbarEvents.tryEmit("Smart Storage Policy enabled")
                }
            }
        }
    }

    private suspend fun resolveDefaultActiveClip(lastSearchedClip: YouTubeFeedClip?): YouTubeFeedClip? =
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            val appContext = getApplication<Application>()
            val allSnapshot = repository.getAllMediaSnapshot()
            val latestCachedOrOffline = allSnapshot
                .sortedByDescending { maxOf(it.watchedAt, it.createdAt) }
                .firstOrNull { entity ->
                    val status = AppCache.getClipCacheStatus(
                        context = appContext,
                        clipId = entity.id,
                        directStreamUrl = entity.directStreamUrl,
                        youtubeVideoId = entity.youtubeVideoId
                    )
                    status.isInCache || entity.isOfflineVideoAvailable || entity.isOfflineAudioAvailable
                }
            if (latestCachedOrOffline != null) {
                return@withContext latestCachedOrOffline.toFeedClip()
            }
            if (lastSearchedClip != null) {
                return@withContext lastSearchedClip
            }
            allSnapshot
                .filter { it.watchedAt > 0L }
                .maxByOrNull { it.watchedAt }
                ?.toFeedClip()
        }

    fun refreshFeeds() {
        viewModelScope.launch {
            val signedIn = feedService.isYouTubeSignedIn()
            _watchState.update { it.copy(isLoadingFeed = true, feedError = null, isYouTubeSignedIn = signedIn) }
            val defaultClip = _watchState.value.activeClip
                ?: resolveDefaultActiveClip(userSettings.value.lastSearchedClip)
            _watchState.update { state ->
                state.copy(
                    isLoadingFeed = false,
                    activeClip = state.activeClip ?: defaultClip,
                    feedError = null
                )
            }
        }
    }

    fun updateSearchOrUrlInput(value: String) {
        _watchState.update { state ->
            if (value.isBlank()) {
                searchJob?.cancel()
                state.copy(
                    searchOrUrlInput = value,
                    activeSearchQuery = "",
                    isSearchingYouTube = false,
                    searchResults = emptyList(),
                    searchCurrentPage = 1,
                    searchContinuationToken = null,
                    isLoadingMoreSearch = false,
                    searchError = null
                )
            } else {
                state.copy(searchOrUrlInput = value)
            }
        }
    }

    fun clearYouTubeSearch() {
        searchJob?.cancel()
        _watchState.update {
            it.copy(
                searchOrUrlInput = "",
                activeSearchQuery = "",
                isSearchingYouTube = false,
                searchResults = emptyList(),
                searchCurrentPage = 1,
                searchContinuationToken = null,
                isLoadingMoreSearch = false,
                searchError = null
            )
        }
    }

    fun submitSearchOrUrl() {
        val raw = _watchState.value.searchOrUrlInput.trim()
        if (raw.isBlank()) {
            clearYouTubeSearch()
            return
        }

        val looksLikeUrlOrId = feedService.looksLikeUrl(raw) ||
            feedService.extractYouTubeId(raw) != null

        if (looksLikeUrlOrId) {
            resolveAndWatchUrl(raw)
        } else {
            searchYouTube(raw)
        }
    }

    fun openSmartHearSheet() {
        smartHearMonitorJob?.cancel()
        smartHearRecorder.cancel()
        _smartHearState.update {
            it.copy(
                isSheetOpen = true,
                phase = if (it.phase == SmartHearPhase.LISTENING) SmartHearPhase.IDLE else it.phase,
                amplitude = 0f,
                elapsedSeconds = 0
            )
        }
    }

    fun dismissSmartHearSheet() {
        smartHearMonitorJob?.cancel()
        smartHearAnalysisJob?.cancel()
        smartHearRecorder.cancel()
        _smartHearState.value = SmartHearState(isSheetOpen = false)
    }

    fun startSmartHearListening() {
        smartHearAnalysisJob?.cancel()
        smartHearMonitorJob?.cancel()

        val startResult = smartHearRecorder.start()
        if (startResult.isFailure) {
            val msg = startResult.exceptionOrNull()?.localizedMessage
                ?: "Could not access microphone. Check permission and try again."
            _smartHearState.update {
                it.copy(
                    phase = SmartHearPhase.ERROR,
                    amplitude = 0f,
                    elapsedSeconds = 0,
                    errorMessage = msg
                )
            }
            return
        }

        _smartHearState.update {
            it.copy(
                isSheetOpen = true,
                phase = SmartHearPhase.LISTENING,
                amplitude = 0f,
                elapsedSeconds = 0,
                heardSummary = "",
                matches = emptyList(),
                errorMessage = null
            )
        }

        smartHearMonitorJob = viewModelScope.launch {
            while (true) {
                val elapsedMs = smartHearRecorder.elapsedMillis()
                val elapsedSec = (elapsedMs / 1000L).toInt().coerceAtMost(SmartHearAudioRecorder.MAX_RECORDING_SECONDS)
                val amp = smartHearRecorder.pollNormalizedAmplitude()
                _smartHearState.update {
                    it.copy(
                        amplitude = amp,
                        elapsedSeconds = elapsedSec
                    )
                }
                if (elapsedMs >= SmartHearAudioRecorder.MAX_RECORDING_DURATION_MS) {
                    stopSmartHearListeningAndAnalyze()
                    break
                }
                delay(100L)
            }
        }
    }

    fun stopSmartHearListeningAndAnalyze() {
        if (_smartHearState.value.phase != SmartHearPhase.LISTENING) return
        smartHearMonitorJob?.cancel()
        smartHearAnalysisJob?.cancel()

        _smartHearState.update {
            it.copy(
                phase = SmartHearPhase.ANALYZING,
                amplitude = 0f,
                errorMessage = null
            )
        }

        smartHearAnalysisJob = viewModelScope.launch {
            val recorded = smartHearRecorder.stopAndRead()
            val clip = recorded.getOrElse { err ->
                _smartHearState.update {
                    it.copy(
                        phase = SmartHearPhase.ERROR,
                        errorMessage = err.localizedMessage ?: "Could not capture audio clip."
                    )
                }
                return@launch
            }

            val hint = _smartHearState.value.descriptionInput.trim().takeIf { it.isNotBlank() }
            smartHearRepository.identifyAudio(
                audioBytes = clip.bytes,
                mimeType = clip.mimeType,
                hintText = hint
            ).onSuccess { result ->
                _smartHearState.update {
                    it.copy(
                        phase = SmartHearPhase.SUCCESS,
                        heardSummary = result.heardSummary,
                        matches = result.matches,
                        errorMessage = null
                    )
                }
            }.onFailure { err ->
                _smartHearState.update {
                    it.copy(
                        phase = SmartHearPhase.ERROR,
                        errorMessage = err.localizedMessage ?: "Smart Ear failed to identify the audio."
                    )
                }
            }
        }
    }

    fun updateSmartHearDescriptionInput(text: String) {
        _smartHearState.update { it.copy(descriptionInput = text) }
    }

    fun submitSmartHearDescription() {
        val description = _smartHearState.value.descriptionInput.trim()
        if (description.isBlank()) return
        smartHearMonitorJob?.cancel()
        smartHearRecorder.cancel()
        smartHearAnalysisJob?.cancel()

        _smartHearState.update {
            it.copy(
                phase = SmartHearPhase.ANALYZING,
                amplitude = 0f,
                heardSummary = "",
                matches = emptyList(),
                errorMessage = null
            )
        }

        smartHearAnalysisJob = viewModelScope.launch {
            smartHearRepository.identifyFromDescription(description)
                .onSuccess { result ->
                    _smartHearState.update {
                        it.copy(
                            phase = SmartHearPhase.SUCCESS,
                            heardSummary = result.heardSummary,
                            matches = result.matches,
                            errorMessage = null
                        )
                    }
                }
                .onFailure { err ->
                    _smartHearState.update {
                        it.copy(
                            phase = SmartHearPhase.ERROR,
                            errorMessage = err.localizedMessage ?: "Could not analyze description."
                        )
                    }
                }
        }
    }

    fun applySmartHearMatch(match: SmartHearMatch, audioOnly: Boolean = _watchState.value.searchYouTubeAudioOnly) {
        val query = match.searchQuery.ifBlank { "${match.artist} ${match.title}".trim() }
        if (query.isBlank()) return
        dismissSmartHearSheet()
        searchYouTube(query = query, audioOnly = audioOnly)
    }

    fun setSearchYouTubeAudioOnly(audioOnly: Boolean) {
        _watchState.update { it.copy(searchYouTubeAudioOnly = audioOnly) }
        val state = _watchState.value
        val candidate = state.activeSearchQuery.ifBlank { state.searchOrUrlInput }.trim()
        val looksLikeUrlOrId = candidate.startsWith("http://", ignoreCase = true) ||
            candidate.startsWith("https://", ignoreCase = true) ||
            candidate.startsWith("www.", ignoreCase = true) ||
            candidate.contains("youtu.be/", ignoreCase = true) ||
            candidate.contains("youtube.com/", ignoreCase = true) ||
            candidate.contains("music.youtube.com/", ignoreCase = true) ||
            Regex("^[A-Za-z0-9_-]{11}$").matches(candidate)
        if (candidate.isNotBlank() && !looksLikeUrlOrId) {
            searchYouTube(candidate, audioOnly = audioOnly)
        }
    }

    fun searchYouTube(
        query: String = _watchState.value.searchOrUrlInput.trim(),
        audioOnly: Boolean = _watchState.value.searchYouTubeAudioOnly
    ) {
        val cleaned = query.trim()
        if (cleaned.isBlank()) return
        searchJob?.cancel()
        viewModelScope.launch {
            prefsRepository.addRecentSearch(cleaned)
        }
        searchJob = viewModelScope.launch {
            _watchState.update {
                it.copy(
                    searchOrUrlInput = cleaned,
                    activeSearchQuery = cleaned,
                    searchYouTubeAudioOnly = audioOnly,
                    isSearchingYouTube = true,
                    searchCurrentPage = 1,
                    searchContinuationToken = null,
                    searchContinuationIsYtMusic = audioOnly,
                    isLoadingMoreSearch = false,
                    searchError = null
                )
            }
            val result = if (audioOnly) {
                feedService.searchYouTubeMusicSongsExtended(cleaned)
            } else {
                feedService.searchYouTubeExtended(cleaned)
            }
            val finalClips = result.clips

            finalClips.firstOrNull()?.let { firstResult ->
                prefsRepository.setLastSearchedClip(firstResult)
            }
            _watchState.update {
                it.copy(
                    isSearchingYouTube = false,
                    searchResults = finalClips,
                    searchCurrentPage = 1,
                    searchContinuationToken = result.continuationToken,
                    searchContinuationIsYtMusic = result.isYtMusic,
                    searchError = if (finalClips.isEmpty()) {
                        val errMsg = if (audioOnly) {
                            "No YouTube Music audio tracks found for \"$cleaned\". Try another title or artist."
                        } else {
                            "Song not available from YouTube. Try proposing a YouTube Music audio alternative for \"$cleaned\"."
                        }
                        AppErrorLogger.recordMessage(
                            category = AppErrorCategory.SEARCH,
                            title = if (audioOnly) "YouTube Music search returned no results" else "YouTube search returned no results",
                            message = errMsg,
                            contextDetails = "Query: \"$cleaned\" | AudioOnly: $audioOnly",
                            dedupeKey = "search_empty_${if (audioOnly) "audio" else "video"}"
                        )
                        errMsg
                    } else null
                )
            }
        }
    }

    fun searchYouTubeMusicAlternative(query: String = _watchState.value.activeSearchQuery) {
        val base = query.ifBlank { _watchState.value.searchOrUrlInput }.trim()
        if (base.isBlank()) {
            _snackbarEvents.tryEmit("Enter a search term first")
            return
        }
        _snackbarEvents.tryEmit("Searching YouTube Music audio for \"$base\"...")
        searchYouTube(base, audioOnly = true)
    }

    fun proposeAndSearchYouTubeMusic(clip: YouTubeFeedClip) {
        val cleanedTitle = YouTubeFeedService.cleanTitleForAudioLookup(clip.title)
        val cleanedArtist = clip.channelName.trim()
            .removeSuffix(" - Topic")
            .removeSuffix(" VEVO")
            .removeSuffix("VEVO")
            .trim()
            .takeIf {
                it.isNotBlank() &&
                    !it.equals("YouTube", ignoreCase = true) &&
                    !it.equals("YouTube Music", ignoreCase = true) &&
                    !it.equals("Imported Device Media", ignoreCase = true) &&
                    !cleanedTitle.contains(it, ignoreCase = true)
            }
        val query = listOfNotNull(cleanedTitle, cleanedArtist).joinToString(" ").trim()
        if (query.isBlank()) return
        _snackbarEvents.tryEmit("Finding YouTube Music audio for \"$cleanedTitle\"...")
        searchYouTube(query, audioOnly = true)
    }

    fun cacheProposedYouTubeMusicTrack(failedClipId: String, proposal: YouTubeFeedClip) {
        _ytMusicProposals.update { it - failedClipId }
        cacheClip(
            clip = proposal,
            autoSaveToStorage = false,
            autoExtractAudio = true,
            preferAudioOnly = true
        )
    }

    fun removeRecentSearch(query: String) {
        viewModelScope.launch {
            prefsRepository.removeRecentSearch(query)
        }
    }

    fun clearRecentSearches() {
        viewModelScope.launch {
            prefsRepository.clearRecentSearches()
        }
    }

    fun nextSearchPage() {
        val current = _watchState.value
        val pageSize = current.searchPageSize
        val totalCachedPages = (current.searchResults.size + pageSize - 1) / pageSize
        if (current.searchCurrentPage < totalCachedPages) {
            _watchState.update { it.copy(searchCurrentPage = it.searchCurrentPage + 1) }
            return
        }
        val token = current.searchContinuationToken
        if (!token.isNullOrBlank() && !current.isLoadingMoreSearch) {
            loadSearchContinuation(token, advancePage = true)
        }
    }

    fun previousSearchPage() {
        _watchState.update {
            if (it.searchCurrentPage > 1) it.copy(searchCurrentPage = it.searchCurrentPage - 1) else it
        }
    }

    fun goToSearchPage(page: Int) {
        val current = _watchState.value
        val pageSize = current.searchPageSize
        val totalCachedPages = maxOf(1, (current.searchResults.size + pageSize - 1) / pageSize)
        if (page in 1..totalCachedPages) {
            _watchState.update { it.copy(searchCurrentPage = page) }
        } else if (page > totalCachedPages && !current.searchContinuationToken.isNullOrBlank()) {
            loadSearchContinuation(current.searchContinuationToken, advancePage = true)
        }
    }

    private fun loadSearchContinuation(token: String, advancePage: Boolean = false) {
        val snapshot = _watchState.value
        if (snapshot.isLoadingMoreSearch) return
        viewModelScope.launch {
            _watchState.update { it.copy(isLoadingMoreSearch = true) }
            val continuationRes = if (snapshot.searchContinuationIsYtMusic) {
                feedService.fetchYouTubeMusicContinuation(token)
            } else {
                feedService.fetchSearchContinuation(token)
            }
            _watchState.update { state ->
                val rawCombined = (state.searchResults + continuationRes.clips).distinctBy { it.id }
                val finalCombined = if (state.searchYouTubeAudioOnly && !state.searchContinuationIsYtMusic) {
                    YouTubeFeedService.rankYouTubeAudioResults(rawCombined, state.activeSearchQuery)
                } else {
                    rawCombined
                }
                state.copy(
                    searchResults = finalCombined,
                    searchContinuationToken = continuationRes.continuationToken,
                    isLoadingMoreSearch = false,
                    searchCurrentPage = if (advancePage) state.searchCurrentPage + 1 else state.searchCurrentPage
                )
            }
        }
    }

    fun resolveAndWatchUrl(url: String) {
        viewModelScope.launch {
            _watchState.update { it.copy(isResolvingUrl = true) }
            val resolved = feedService.resolveInputUrl(url)
            _watchState.update { it.copy(isResolvingUrl = false) }
            if (resolved != null) {
                watchClip(resolved)
                val statusHint = if (resolved.directStreamUrl != null) {
                    "Loaded ${resolved.platformName}: ready to watch, cache & download"
                } else {
                    "Loaded ${resolved.platformName}: ${resolved.title}"
                }
                _snackbarEvents.tryEmit(statusHint)
            } else {
                AppErrorLogger.recordMessage(
                    category = AppErrorCategory.SEARCH,
                    title = "URL could not be resolved",
                    message = "Input did not resolve to a supported video or audio URL.",
                    contextDetails = "Input: ${url.take(300)}",
                    dedupeKey = "url_resolve_failed"
                )
                _snackbarEvents.tryEmit("Enter a valid video or audio link (Vimeo, Dailymotion, Streamable, Archive.org, MP4/MP3, YouTube, or web URL)")
            }
        }
    }

    fun openPasteExternalUrlSheet(initialUrl: String = "") {
        _externalUrlSheetState.update {
            ExternalUrlSheetState(
                isOpen = true,
                urlInput = initialUrl
            )
        }
        if (initialUrl.isNotBlank()) {
            resolveExternalUrlPreview(initialUrl)
        }
    }

    fun dismissPasteExternalUrlSheet() {
        _externalUrlSheetState.value = ExternalUrlSheetState()
    }

    fun updatePasteExternalUrlInput(value: String) {
        _externalUrlSheetState.update {
            it.copy(
                urlInput = value,
                errorMessage = null,
                resolvedClip = if (value.isBlank()) null else it.resolvedClip
            )
        }
    }

    fun resolveExternalUrlPreview(rawOverride: String? = null) {
        val raw = (rawOverride ?: _externalUrlSheetState.value.urlInput).trim()
        if (raw.isBlank()) {
            _externalUrlSheetState.update {
                it.copy(errorMessage = "Paste a video or audio clip link first.")
            }
            return
        }
        viewModelScope.launch {
            _externalUrlSheetState.update {
                it.copy(
                    urlInput = raw,
                    isResolving = true,
                    errorMessage = null
                )
            }
            val resolved = feedService.resolveInputUrl(raw)
            _externalUrlSheetState.update {
                if (resolved != null) {
                    it.copy(
                        isResolving = false,
                        resolvedClip = resolved,
                        errorMessage = null
                    )
                } else {
                    AppErrorLogger.recordMessage(
                        category = AppErrorCategory.SEARCH,
                        title = "External URL preview resolve failed",
                        message = "Could not recognize a valid URL.",
                        contextDetails = "Input: ${raw.take(300)}",
                        dedupeKey = "external_url_preview_failed"
                    )
                    it.copy(
                        isResolving = false,
                        resolvedClip = null,
                        errorMessage = "Could not recognize a valid URL. Include a domain or full https:// link."
                    )
                }
            }
        }
    }

    fun watchResolvedExternalClip() {
        val clip = _externalUrlSheetState.value.resolvedClip
        if (clip != null) {
            dismissPasteExternalUrlSheet()
            watchClip(clip)
            return
        }
        val raw = _externalUrlSheetState.value.urlInput.trim()
        if (raw.isBlank()) return
        viewModelScope.launch {
            _externalUrlSheetState.update { it.copy(isResolving = true, errorMessage = null) }
            val resolved = feedService.resolveInputUrl(raw)
            if (resolved != null) {
                dismissPasteExternalUrlSheet()
                watchClip(resolved)
            } else {
                _externalUrlSheetState.update {
                    it.copy(isResolving = false, errorMessage = "Enter a valid clip URL to watch.")
                }
            }
        }
    }

    fun cacheResolvedExternalClip() {
        val currentClip = _externalUrlSheetState.value.resolvedClip
        val raw = _externalUrlSheetState.value.urlInput.trim()
        viewModelScope.launch {
            val clip = currentClip ?: run {
                _externalUrlSheetState.update { it.copy(isResolving = true, errorMessage = null) }
                feedService.resolveInputUrl(raw)
            }
            if (clip == null) {
                _externalUrlSheetState.update {
                    it.copy(isResolving = false, errorMessage = "Enter a valid clip URL to cache.")
                }
                return@launch
            }
            repository.saveOrMarkWatched(clip)
            dismissPasteExternalUrlSheet()
            cacheClip(clip, autoSaveToStorage = false, autoExtractAudio = false)
        }
    }

    fun cacheAudioOnlyResolvedExternalClip() {
        val currentClip = _externalUrlSheetState.value.resolvedClip
        val raw = _externalUrlSheetState.value.urlInput.trim()
        viewModelScope.launch {
            val clip = currentClip ?: run {
                _externalUrlSheetState.update { it.copy(isResolving = true, errorMessage = null) }
                feedService.resolveInputUrl(raw)
            }
            if (clip == null) {
                _externalUrlSheetState.update {
                    it.copy(isResolving = false, errorMessage = "Enter a valid clip or YouTube Music URL to cache audio.")
                }
                return@launch
            }
            repository.saveOrMarkWatched(clip)
            dismissPasteExternalUrlSheet()
            cacheClip(clip, autoSaveToStorage = false, autoExtractAudio = true, preferAudioOnly = true)
        }
    }

    fun downloadResolvedExternalClip() {
        val currentClip = _externalUrlSheetState.value.resolvedClip
        val raw = _externalUrlSheetState.value.urlInput.trim()
        viewModelScope.launch {
            val clip = currentClip ?: run {
                _externalUrlSheetState.update { it.copy(isResolving = true, errorMessage = null) }
                feedService.resolveInputUrl(raw)
            }
            if (clip == null) {
                _externalUrlSheetState.update {
                    it.copy(isResolving = false, errorMessage = "Enter a valid clip URL to download.")
                }
                return@launch
            }
            repository.saveOrMarkWatched(clip)
            dismissPasteExternalUrlSheet()
            cacheClip(
                clip = clip,
                autoSaveToStorage = true,
                autoExtractAudio = userSettings.value.autoExtractAudioOnDownload
            )
        }
    }

    fun onStreamCaptured(
        clipId: String,
        streamUrl: String,
        userAgent: String? = null,
        cookieHeader: String? = null
    ) {
        val sanitized = sanitizeCapturedStreamUrl(streamUrl) ?: return
        val appContext = getApplication<Application>()
        val isGoogleVideo = sanitized.contains("googlevideo.com", ignoreCase = true)
        val effectiveUa = userAgent ?: if (isGoogleVideo) YouTubeFeedService.MOBILE_USER_AGENT else null
        val effectiveCookie = cookieHeader ?: if (isGoogleVideo) feedService.getYouTubeCookieHeader() else null
        val activeBefore = _watchState.value.activeClip
        val youtubeId = if (activeBefore?.id == clipId) activeBefore.youtubeVideoId else null

        AppCache.registerClipStream(
            context = appContext,
            clipId = clipId,
            streamUrl = sanitized,
            youtubeVideoId = youtubeId,
            userAgent = effectiveUa,
            cookieHeader = effectiveCookie
        )

        _watchState.update { state ->
            val active = state.activeClip
            val canUpgradeStream = active != null &&
                active.id == clipId &&
                (active.directStreamUrl.isNullOrBlank() || active.directStreamUrl.contains(".m3u8", ignoreCase = true))
            if (canUpgradeStream && active != null) {
                state.copy(
                    activeClip = active.copy(
                        directStreamUrl = sanitized,
                        isDirectDownloadable = true
                    ),
                    activeStreamUserAgent = effectiveUa ?: state.activeStreamUserAgent,
                    activeStreamCookieHeader = effectiveCookie ?: state.activeStreamCookieHeader,
                    activeStreamBlockReason = null,
                    activeStreamRequiresSignIn = false,
                    isResolvingActiveStream = false
                )
            } else {
                state
            }
        }
        if (!isGoogleVideo) {
            viewModelScope.launch {
                repository.updateCapturedStreamUrl(clipId, sanitized)
            }
        }
    }

    fun onMainPlayerStartedPlaying() {
        playbackController.pauseIfPlaying()
    }

    fun watchClip(clip: YouTubeFeedClip) {
        playbackController.pauseIfPlaying()
        streamResolveJob?.cancel()
        val sanitizedClip = if (!clip.youtubeVideoId.isNullOrBlank() &&
            clip.directStreamUrl?.contains("googlevideo.com", ignoreCase = true) == true
        ) {
            clip.copy(directStreamUrl = null)
        } else {
            clip
        }
        val needsResolve = !sanitizedClip.youtubeVideoId.isNullOrBlank() && sanitizedClip.directStreamUrl.isNullOrBlank()
        _watchState.update {
            it.copy(
                activeClip = sanitizedClip,
                activeStreamUserAgent = null,
                activeStreamCookieHeader = null,
                activeStreamBlockReason = null,
                activeStreamRequiresSignIn = false,
                isResolvingActiveStream = needsResolve,
                autoPlayRequestNonce = it.autoPlayRequestNonce + 1L
            )
        }
        viewModelScope.launch {
            repository.saveOrMarkWatched(sanitizedClip)
            prefsRepository.setLastSearchedClip(sanitizedClip)
        }
        if (needsResolve) {
            resolveActiveYouTubeStream(sanitizedClip)
        }
    }

    fun ensureActiveStreamResolved(clip: YouTubeFeedClip) {
        val videoId = clip.youtubeVideoId ?: return
        if (!clip.directStreamUrl.isNullOrBlank() || _watchState.value.isResolvingActiveStream) return
        streamResolveJob?.cancel()
        _watchState.update {
            it.copy(
                isResolvingActiveStream = true,
                activeStreamBlockReason = null,
                activeStreamRequiresSignIn = false
            )
        }
        resolveActiveYouTubeStream(clip.copy(youtubeVideoId = videoId))
    }

    fun refreshYouTubeSignInStatus() {
        val signedIn = feedService.isYouTubeSignedIn()
        val currentClip = _watchState.value.activeClip
        _watchState.update {
            it.copy(
                isYouTubeSignedIn = signedIn,
                activeStreamBlockReason = null,
                activeStreamRequiresSignIn = false
            )
        }
        if (signedIn && currentClip != null && !currentClip.youtubeVideoId.isNullOrBlank()) {
            playbackController.pauseIfPlaying()
            val cleared = currentClip.copy(directStreamUrl = null)
            _watchState.update {
                it.copy(
                    activeClip = cleared,
                    isResolvingActiveStream = true,
                    autoPlayRequestNonce = it.autoPlayRequestNonce + 1L
                )
            }
            resolveActiveYouTubeStream(cleared)
            _snackbarEvents.tryEmit("Signed in to YouTube — reloading video stream")
        }
    }

    fun signOutYouTube() {
        feedService.signOutYouTube()
        _watchState.update {
            it.copy(
                isYouTubeSignedIn = false,
                activeStreamCookieHeader = null
            )
        }
        _snackbarEvents.tryEmit("Signed out of YouTube session")
    }

    private fun resolveActiveYouTubeStream(clip: YouTubeFeedClip) {
        val videoId = clip.youtubeVideoId ?: return
        streamResolveJob = viewModelScope.launch {
            val appContext = getApplication<Application>()
            val cacheStatus = AppCache.getClipCacheStatus(
                context = appContext,
                clipId = clip.id,
                directStreamUrl = clip.directStreamUrl,
                youtubeVideoId = videoId
            )
            val cachedUrl = AppCache.getRegisteredStreamUrl(appContext, clip.id)

            var resolvedResult: YouTubeFeedService.PlaybackResolutionResult =
                if (!cachedUrl.isNullOrBlank() &&
                    isProgressiveVideoPlaybackUrl(cachedUrl) &&
                    isStreamUrlUnexpired(cachedUrl)
                ) {
                    YouTubeFeedService.PlaybackResolutionResult.Stream(
                        url = cachedUrl,
                        isHls = false,
                        userAgent = AppCache.getRegisteredUserAgent(appContext, clip.id)
                            ?: YouTubeFeedService.MOBILE_USER_AGENT,
                        cookieHeader = AppCache.getRegisteredCookieHeader(appContext, clip.id)
                            ?: feedService.getYouTubeCookieHeader()
                    )
                } else {
                    feedService.resolveYouTubePlaybackUrl(videoId)
                }

            if (resolvedResult is YouTubeFeedService.PlaybackResolutionResult.Blocked) {
                val webResult = webViewExtractor.extractStream(videoId)
                if (webResult is YouTubeFeedService.PlaybackResolutionResult.Stream) {
                    resolvedResult = webResult
                } else if (cacheStatus.isFullyCached && !cachedUrl.isNullOrBlank()) {
                    resolvedResult = YouTubeFeedService.PlaybackResolutionResult.Stream(
                        url = cachedUrl,
                        isHls = false,
                        userAgent = AppCache.getRegisteredUserAgent(appContext, clip.id),
                        cookieHeader = AppCache.getRegisteredCookieHeader(appContext, clip.id)
                    )
                } else if (webResult is YouTubeFeedService.PlaybackResolutionResult.Blocked) {
                    resolvedResult = webResult
                }
            }

            if (resolvedResult is YouTubeFeedService.PlaybackResolutionResult.Stream &&
                !resolvedResult.isHls
            ) {
                AppCache.registerClipStream(
                    context = appContext,
                    clipId = clip.id,
                    streamUrl = resolvedResult.url,
                    youtubeVideoId = videoId,
                    userAgent = resolvedResult.userAgent,
                    cookieHeader = resolvedResult.cookieHeader ?: feedService.getYouTubeCookieHeader(),
                    fromWebPlayer = false
                )
            }

            _watchState.update { state ->
                val current = state.activeClip
                if (current != null && current.id == clip.id) {
                    when (val finalRes = resolvedResult) {
                        is YouTubeFeedService.PlaybackResolutionResult.Stream -> state.copy(
                            activeClip = current.copy(
                                directStreamUrl = finalRes.url,
                                isDirectDownloadable = !finalRes.isHls
                            ),
                            activeStreamUserAgent = finalRes.userAgent,
                            activeStreamCookieHeader = finalRes.cookieHeader,
                            activeStreamBlockReason = null,
                            activeStreamRequiresSignIn = false,
                            isResolvingActiveStream = false
                        )
                        is YouTubeFeedService.PlaybackResolutionResult.Blocked -> state.copy(
                            activeStreamBlockReason = finalRes.reason,
                            activeStreamRequiresSignIn = finalRes.requiresSignIn,
                            isResolvingActiveStream = false
                        )
                    }
                } else {
                    state
                }
            }
        }
    }

    fun watchSavedEntity(item: MediaItemEntity) {
        val durCheck = if (item.id.startsWith("local_") || item.id.startsWith("cut_")) 1L else item.durationSeconds
        val rawVideoFile = item.localVideoPath?.let(::File)
        val videoExists = isValidLocalMediaFile(rawVideoFile, expectedDurationSeconds = durCheck, isAudioOnly = false)
        if (videoExists) {
            playbackController.playItem(item, audioOnly = false, openFullPlayer = true)
            return
        }
        val audioExists = item.localAudioPath?.let(::File)?.let {
            isValidLocalMediaFile(it, expectedDurationSeconds = durCheck, isAudioOnly = true)
        } == true
        if (audioExists) {
            playbackController.playItem(item, audioOnly = true, openFullPlayer = true)
            return
        }
        if (rawVideoFile != null && rawVideoFile.exists()) {
            _snackbarEvents.tryEmit(
                "Saved file appears incomplete (${rawVideoFile.length() / 1024} KB). Tap Repeat Download to fix it."
            )
            return
        }
        val cleanDirectUrl = if (!item.youtubeVideoId.isNullOrBlank()) null else item.directStreamUrl
        val clip = YouTubeFeedClip(
            id = item.id,
            title = item.title,
            channelName = item.channelName,
            sourceUrl = item.sourceUrl,
            directStreamUrl = cleanDirectUrl,
            embedUrl = item.embedUrl,
            platformName = item.platformName,
            youtubeVideoId = item.youtubeVideoId,
            thumbnailUrl = item.thumbnailUrl,
            durationSeconds = item.durationSeconds,
            isDirectDownloadable = !cleanDirectUrl.isNullOrBlank()
        )
        watchClip(clip)
    }

    fun notifyMessage(message: String) {
        _snackbarEvents.tryEmit(message)
    }

    fun setCachedSearchQuery(query: String) {
        _cachedSearchQuery.value = query
    }

    fun toggleWatchBatchMode() {
        val next = !_watchBatchMode.value
        _watchBatchMode.value = next
        if (!next) {
            _selectedWatchBatchIds.value = emptySet()
        }
    }

    fun toggleWatchBatchSelection(clipId: String) {
        _selectedWatchBatchIds.update { current ->
            if (clipId in current) current - clipId else current + clipId
        }
    }

    fun selectAllWatchBatchClips(clipIds: List<String>) {
        _selectedWatchBatchIds.value = clipIds.toSet()
    }

    fun clearWatchBatchSelection() {
        _selectedWatchBatchIds.value = emptySet()
    }

    private fun triggerCacheLimitAlert(
        attemptedTitle: String,
        usedBytes: Long = AppCache.getTotalCacheBytes(getApplication()),
        limitBytes: Long = maxCacheBytesForGb(userSettings.value.maxCacheSizeGb)
    ) {
        val alreadyOfflineCount = cachedClips.value.count {
            it.savedEntity?.isOfflineVideoAvailable == true
        }
        _cacheLimitAlert.value = CacheLimitAlertState(
            attemptedClipTitle = attemptedTitle,
            usedBytes = usedBytes,
            limitBytes = limitBytes,
            maxCacheSizeGb = userSettings.value.maxCacheSizeGb,
            alreadyOfflineCachedCount = alreadyOfflineCount
        )
    }

    fun dismissCacheLimitAlert() {
        _cacheLimitAlert.value = null
    }

    private fun isClipAlreadyOffline(clip: YouTubeFeedClip): Boolean {
        val saved = allMedia.value.firstOrNull { it.id == clip.id } ?: return false
        val file = saved.localVideoPath?.let(::File)
        return saved.isOfflineVideoAvailable &&
            isValidLocalMediaFile(file, expectedDurationSeconds = clip.durationSeconds, isAudioOnly = false)
    }

    fun repeatDownloadMediaItem(item: MediaItemEntity) {
        repeatDownloadClip(item.toFeedClip())
    }

    private fun resolveClipById(clipId: String): YouTubeFeedClip? {
        return batchCacheManager.getClipForJob(clipId)
            ?: _watchState.value.activeClip?.takeIf { it.id == clipId }
            ?: _watchState.value.searchResults.firstOrNull { it.id == clipId }
            ?: cachedClips.value.firstOrNull { it.clip.id == clipId }?.clip
            ?: allMedia.value.firstOrNull { it.id == clipId }?.toFeedClip()
    }

    fun repeatDownloadById(clipId: String) {
        val clip = resolveClipById(clipId)
        if (clip != null) {
            repeatDownloadClip(clip)
        } else {
            _snackbarEvents.tryEmit("Clip metadata unavailable for repeat download.")
        }
    }

    fun saveFromCacheById(clipId: String) {
        val clip = resolveClipById(clipId)
        if (clip != null) {
            requestSaveClipFromCache(clip)
        } else {
            _snackbarEvents.tryEmit("Clip metadata unavailable to export from cache.")
        }
    }

    fun repeatDownloadClip(clip: YouTubeFeedClip) {
        if (clip.id.startsWith("local_") || clip.id.startsWith("cut_")) {
            _snackbarEvents.tryEmit("Local/trimmed files cannot be re-downloaded from online.")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val appContext = getApplication<Application>()
            if (playbackController.state.value.currentItem?.id == clip.id) {
                withContext(Dispatchers.Main) {
                    playbackController.stopAndClear()
                }
            }
            batchCacheManager.cancelClip(clip.id)
            val existing = repository.getMediaById(clip.id)
            existing?.localVideoPath?.let(::File)?.takeIf { it.exists() }?.let {
                runCatching { it.delete() }
            }
            val wasAudioOnlyDownload = existing?.downloadType == DownloadMediaType.AUDIO_ONLY &&
                existing.localVideoPath.isNullOrBlank()
            if (wasAudioOnlyDownload) {
                existing?.localAudioPath?.let(::File)?.takeIf { it.exists() }?.let {
                    runCatching { it.delete() }
                }
            }
            if (AppCache.hasWebPlayerCapturedStream(appContext, clip.id, clip.youtubeVideoId ?: existing?.youtubeVideoId)) {
                AppCache.clearBufferedCacheOnly(
                    context = appContext,
                    clipId = clip.id,
                    directStreamUrl = clip.directStreamUrl ?: existing?.directStreamUrl,
                    youtubeVideoId = clip.youtubeVideoId ?: existing?.youtubeVideoId
                )
            } else {
                AppCache.removeClipFromCache(
                    context = appContext,
                    clipId = clip.id,
                    directStreamUrl = clip.directStreamUrl ?: existing?.directStreamUrl,
                    youtubeVideoId = clip.youtubeVideoId ?: existing?.youtubeVideoId
                )
            }

            val freshClip = clip.copy(
                directStreamUrl = if (!clip.youtubeVideoId.isNullOrBlank()) null else clip.directStreamUrl
            )
            val entity = repository.prepareForDownload(
                clip = freshClip,
                downloadType = if (wasAudioOnlyDownload) DownloadMediaType.AUDIO_ONLY else DownloadMediaType.VIDEO,
                scheduledTimeMillis = null
            )
            database.mediaDao().updateDownloadProgress(
                id = entity.id,
                status = DownloadStatus.QUEUED,
                progress = 0,
                downloadedBytes = 0L,
                totalBytes = 0L,
                localVideoPath = null,
                localAudioPath = if (wasAudioOnlyDownload) null else existing?.localAudioPath,
                errorMessage = null
            )

            val maxGb = userSettings.value.maxCacheSizeGb
            if (AppCache.isCacheLimitReached(appContext, maxGb)) {
                triggerCacheLimitAlert(clip.title)
                return@launch
            }

            val started = batchCacheManager.enqueueClips(
                clips = listOf(freshClip),
                autoSaveToStorage = true,
                autoExtractAudio = userSettings.value.autoExtractAudioOnDownload,
                forceRedownload = true
            )
            if (started > 0) {
                _snackbarEvents.tryEmit("Repeating download for \"${clip.title}\"...")
            } else {
                _snackbarEvents.tryEmit("\"${clip.title}\" is already downloading")
            }
        }
    }

    fun cacheClip(
        clip: YouTubeFeedClip,
        autoSaveToStorage: Boolean = true,
        autoExtractAudio: Boolean = userSettings.value.autoExtractAudioOnDownload,
        preferAudioOnly: Boolean = false,
        bypassDuplicateCheck: Boolean = false
    ) {
        val appContext = getApplication<Application>()
        if (!bypassDuplicateCheck) {
            val existingMatch = findExistingOfflineMatchForClip(clip, allMedia.value)
            if (existingMatch != null) {
                viewModelScope.launch {
                    repository.reconcileRestoredLinksForMediaId(existingMatch.id)
                }
                val needsOnlyAudioExtract = (autoExtractAudio || preferAudioOnly) &&
                    existingMatch.id == clip.id &&
                    existingMatch.isOfflineVideoAvailable &&
                    !existingMatch.isOfflineAudioAvailable
                if (needsOnlyAudioExtract) {
                    extractAudioFromItem(existingMatch)
                    return
                }
                val alreadyHasRequestedFormat = if (preferAudioOnly) {
                    existingMatch.isOfflineAudioAvailable || existingMatch.isOfflineVideoAvailable
                } else {
                    existingMatch.isOfflineVideoAvailable || existingMatch.isOfflineAudioAvailable
                }
                if (alreadyHasRequestedFormat) {
                    _duplicateDownloadPrompt.value = DuplicateDownloadPromptState(
                        clip = clip,
                        existingItem = existingMatch,
                        autoSaveToStorage = autoSaveToStorage,
                        autoExtractAudio = autoExtractAudio,
                        preferAudioOnly = preferAudioOnly
                    )
                    return
                }
            }
        } else if (isClipAlreadyOffline(clip)) {
            viewModelScope.launch {
                repository.reconcileRestoredLinksForMediaId(clip.id)
            }
        }

        val currentStatus = AppCache.getClipCacheStatus(
            context = appContext,
            clipId = clip.id,
            directStreamUrl = clip.directStreamUrl,
            youtubeVideoId = clip.youtubeVideoId
        )
        val maxGb = userSettings.value.maxCacheSizeGb
        if (!currentStatus.isFullyCached && AppCache.isCacheLimitReached(appContext, maxGb)) {
            triggerCacheLimitAlert(clip.title)
            return
        }

        val started = batchCacheManager.enqueueClips(
            clips = listOf(clip),
            autoSaveToStorage = autoSaveToStorage,
            autoExtractAudio = autoExtractAudio || preferAudioOnly,
            forceRedownload = bypassDuplicateCheck,
            preferAudioOnly = preferAudioOnly
        )
        if (started > 0) {
            val label = if (preferAudioOnly) "audio-only (no video clip)" else "in background"
            _snackbarEvents.tryEmit("Caching \"${clip.title}\" $label...")
        }
    }

    fun confirmDownloadDuplicateClip() {
        val prompt = _duplicateDownloadPrompt.value ?: return
        _duplicateDownloadPrompt.value = null
        cacheClip(
            clip = prompt.clip,
            autoSaveToStorage = prompt.autoSaveToStorage,
            autoExtractAudio = prompt.autoExtractAudio,
            preferAudioOnly = prompt.preferAudioOnly,
            bypassDuplicateCheck = true
        )
    }

    fun dismissDuplicateDownloadPrompt() {
        _duplicateDownloadPrompt.value = null
    }

    fun openExistingDuplicateItem(item: MediaItemEntity) {
        _duplicateDownloadPrompt.value = null
        val playAudio = !item.isOfflineVideoAvailable && item.isOfflineAudioAvailable
        playbackController.playItem(item, audioOnly = playAudio, openFullPlayer = true)
    }

    fun cacheClipsBatch(
        clips: List<YouTubeFeedClip>,
        autoSaveToStorage: Boolean = true,
        autoExtractAudio: Boolean = userSettings.value.autoExtractAudioOnDownload
    ) {
        if (clips.isEmpty()) return
        val appContext = getApplication<Application>()
        val snapshot = allMedia.value
        val alreadyOfflineMatches = clips.mapNotNull { clip ->
            findExistingOfflineMatchForClip(clip, snapshot)?.let { clip to it }
        }
        if (alreadyOfflineMatches.isNotEmpty()) {
            viewModelScope.launch {
                alreadyOfflineMatches.forEach { (_, match) ->
                    repository.reconcileRestoredLinksForMediaId(match.id)
                }
            }
        }
        val matchByClipId = alreadyOfflineMatches.associate { it.first.id to it.second }
        val pendingClips = clips.filterNot { clip ->
            val match = matchByClipId[clip.id] ?: return@filterNot false
            match.hasValidLocalMedia() && (!autoExtractAudio || match.isOfflineAudioAvailable)
        }
        val skippedOfflineCount = clips.size - pendingClips.size
        if (pendingClips.isEmpty()) {
            _selectedWatchBatchIds.value = emptySet()
            _watchBatchMode.value = false
            _snackbarEvents.tryEmit("All selected clips are already available offline")
            return
        }

        val maxGb = userSettings.value.maxCacheSizeGb
        if (AppCache.isCacheLimitReached(appContext, maxGb)) {
            triggerCacheLimitAlert(pendingClips.first().title)
            return
        }

        val started = batchCacheManager.enqueueClips(
            clips = pendingClips,
            autoSaveToStorage = autoSaveToStorage,
            autoExtractAudio = autoExtractAudio
        )
        _selectedWatchBatchIds.value = emptySet()
        _watchBatchMode.value = false
        if (started > 0) {
            val suffix = when {
                autoSaveToStorage && autoExtractAudio -> " (auto-save + audio)"
                autoSaveToStorage -> " (auto-save to storage)"
                else -> ""
            }
            val skippedSuffix = if (skippedOfflineCount > 0) " • skipped $skippedOfflineCount already offline" else ""
            _snackbarEvents.tryEmit("Simultaneous caching started for $started clips$suffix$skippedSuffix")
        } else {
            _snackbarEvents.tryEmit("Selected clips are already caching")
        }
    }

    fun cancelCacheJob(clipId: String) {
        batchCacheManager.cancelClip(clipId)
        _snackbarEvents.tryEmit("Cancelled caching")
    }

    fun cancelAllCacheJobs() {
        batchCacheManager.cancelAllActive()
        _snackbarEvents.tryEmit("Cancelled active cache jobs")
    }

    fun downloadAudioOnlyFallback(clip: YouTubeFeedClip) {
        if (clip.id.startsWith("local_") || clip.id.startsWith("cut_")) {
            _snackbarEvents.tryEmit("Local/trimmed files cannot be downloaded as audio-only.")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val appContext = getApplication<Application>()
            batchCacheManager.cancelClip(clip.id)
            retryQueueManager.removeEntry(clip.id)
            AppCache.clearBufferedCacheOnly(
                context = appContext,
                clipId = clip.id,
                directStreamUrl = clip.directStreamUrl,
                youtubeVideoId = clip.youtubeVideoId
            )
            val maxGb = userSettings.value.maxCacheSizeGb
            if (AppCache.isCacheLimitReached(appContext, maxGb)) {
                triggerCacheLimitAlert(clip.title)
                return@launch
            }
            val started = batchCacheManager.enqueueClips(
                clips = listOf(clip.copy(directStreamUrl = if (!clip.youtubeVideoId.isNullOrBlank()) null else clip.directStreamUrl)),
                autoSaveToStorage = true,
                autoExtractAudio = false,
                forceRedownload = true,
                preferAudioOnly = true
            )
            if (started > 0) {
                _snackbarEvents.tryEmit("Downloading audio-only fallback for \"${clip.title}\"...")
            }
        }
    }

    fun downloadAudioOnlyFallbackMediaItem(item: MediaItemEntity) {
        downloadAudioOnlyFallback(item.toFeedClip())
    }

    fun retryQueuedEntry(clipId: String) {
        val entry = retryQueueEntries.value.firstOrNull { it.clipId == clipId } ?: return
        val maxGb = userSettings.value.maxCacheSizeGb
        if (AppCache.isCacheLimitReached(getApplication(), maxGb)) {
            triggerCacheLimitAlert(entry.title)
            return
        }
        val started = batchCacheManager.enqueueClips(
            clips = listOf(entry.toFeedClip()),
            autoSaveToStorage = entry.autoSaveToStorage,
            autoExtractAudio = entry.autoExtractAudio,
            forceRedownload = false,
            preferAudioOnly = entry.preferAudioOnly
        )
        if (started > 0) {
            _snackbarEvents.tryEmit("Retrying \"${entry.title}\"...")
        }
    }

    fun retryAllQueuedDownloads() {
        val pending = retryQueueEntries.value
        if (pending.isEmpty()) return
        val maxGb = userSettings.value.maxCacheSizeGb
        if (AppCache.isCacheLimitReached(getApplication(), maxGb)) {
            triggerCacheLimitAlert(pending.first().title)
            return
        }
        var startedTotal = 0
        pending.forEach { entry ->
            startedTotal += batchCacheManager.enqueueClips(
                clips = listOf(entry.toFeedClip()),
                autoSaveToStorage = entry.autoSaveToStorage,
                autoExtractAudio = entry.autoExtractAudio,
                forceRedownload = false,
                preferAudioOnly = entry.preferAudioOnly
            )
        }
        if (startedTotal > 0) {
            _snackbarEvents.tryEmit("Retrying $startedTotal queued download${if (startedTotal == 1) "" else "s"}...")
        } else {
            _snackbarEvents.tryEmit("Queued downloads are already active")
        }
    }

    fun removeQueuedRetry(clipId: String) {
        retryQueueManager.removeEntry(clipId)
    }

    fun clearRetryQueue() {
        retryQueueManager.clearAll()
        _snackbarEvents.tryEmit("Cleared retry queue")
    }

    fun setRetryAutoResumeEnabled(enabled: Boolean) {
        retryQueueManager.setAutoResumeEnabled(enabled)
        _snackbarEvents.tryEmit(
            if (enabled) "Auto-resume on better network enabled" else "Auto-resume paused"
        )
    }

    fun requestSaveClipFromCache(clip: YouTubeFeedClip, extractAudioAfter: Boolean = false) {
        if (userSettings.value.askStorageLocationBeforeDownload) {
            _storageLocationPromptClip.value = clip
        } else {
            saveClipFromCacheToDestination(
                clip = clip,
                destination = userSettings.value.defaultStorageDestination,
                extractAudioAfter = extractAudioAfter
            )
        }
    }

    fun dismissStorageLocationPrompt() {
        _storageLocationPromptClip.value = null
    }

    fun clearPendingCustomPickerClip() {
        _pendingCustomPickerClip.value = null
    }

    fun onStorageDestinationChosen(
        clip: YouTubeFeedClip,
        destination: StorageDestination,
        rememberChoice: Boolean = false,
        extractAudioAfter: Boolean = false
    ) {
        _storageLocationPromptClip.value = null
        if (rememberChoice) {
            viewModelScope.launch {
                prefsRepository.setDefaultStorageDestination(destination)
                prefsRepository.setAskStorageLocationBeforeDownload(false)
            }
        }
        if (destination == StorageDestination.CUSTOM_PICKER && userSettings.value.customStorageTreeUri.isNullOrBlank()) {
            _pendingCustomPickerClip.value = clip
        } else {
            saveClipFromCacheToDestination(
                clip = clip,
                destination = destination,
                extractAudioAfter = extractAudioAfter
            )
        }
    }

    fun saveClipToCustomUri(clip: YouTubeFeedClip, uri: Uri, extractAudioAfter: Boolean = false) {
        _pendingCustomPickerClip.value = null
        saveClipFromCacheToDestination(
            clip = clip,
            destination = StorageDestination.CUSTOM_PICKER,
            customUri = uri,
            extractAudioAfter = extractAudioAfter
        )
    }

    fun saveClipFromCache(clip: YouTubeFeedClip, extractAudioAfter: Boolean = false) {
        requestSaveClipFromCache(clip, extractAudioAfter)
    }

    fun saveClipFromCacheToDestination(
        clip: YouTubeFeedClip,
        destination: StorageDestination = StorageDestination.APP_STORAGE,
        customUri: Uri? = null,
        extractAudioAfter: Boolean = false
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val context = getApplication<Application>()
            val existing = repository.getMediaById(clip.id)
            val streamHint = clip.directStreamUrl ?: existing?.directStreamUrl
                ?: AppCache.getRegisteredStreamUrl(context, clip.id)
            val rawExt = resolveStreamMediaExtension(
                streamUrl = streamHint,
                fallbackSourceUrl = clip.sourceUrl,
                isAudioHint = clip.platformName.contains("Audio", ignoreCase = true)
            )
            val cachedHeader = AppCache.readCachedClipHeader(
                context = context,
                clipId = clip.id,
                directStreamUrl = streamHint,
                youtubeVideoId = clip.youtubeVideoId ?: existing?.youtubeVideoId,
                maxBytes = 16
            )
            val isEbmlWebm = cachedHeader.size >= 4 &&
                (cachedHeader[0].toInt() and 0xFF) == 0x1A &&
                (cachedHeader[1].toInt() and 0xFF) == 0x45 &&
                (cachedHeader[2].toInt() and 0xFF) == 0xDF &&
                (cachedHeader[3].toInt() and 0xFF) == 0xA3
            val ext = when {
                isEbmlWebm -> "webm"
                cachedHeader.size >= 8 && String(cachedHeader, 4, 4, Charsets.ISO_8859_1) == "ftyp" ->
                    if (isAudioMediaExtension(rawExt)) rawExt else "mp4"
                else -> rawExt
            }
            val isAudioOnly = isAudioMediaExtension(ext)

            val existingFile = if (isAudioOnly) {
                existing?.localAudioPath?.let(::File)
            } else {
                existing?.localVideoPath?.let(::File)
            }
            if (existing != null && isValidLocalMediaFile(existingFile, clip.durationSeconds, isAudioOnly)) {
                if (extractAudioAfter && !isAudioOnly) {
                    extractAudioFromItem(existing)
                } else {
                    _snackbarEvents.tryEmit("Already downloaded from cache: \"${clip.title}\"")
                }
                return@launch
            } else if (existingFile != null && existingFile.exists()) {
                runCatching { existingFile.delete() }
            }

            val status = AppCache.getClipCacheStatus(
                context = context,
                clipId = clip.id,
                directStreamUrl = streamHint,
                youtubeVideoId = clip.youtubeVideoId ?: existing?.youtubeVideoId
            )

            if (!status.isInCache) {
                val msg = "Clip is not cached yet. Tap Cache or Watch to cache it."
                batchCacheManager.recordDiagnostic(
                    CacheDownloadDiagnosticEntry(
                        clipId = clip.id,
                        title = clip.title,
                        stage = CacheDownloadStage.FAILED,
                        statusHeadline = "Save from cache failed",
                        sourceLabel = "Save from Cache",
                        cacheOk = false,
                        downloadOk = false,
                        errorMessage = msg
                    )
                )
                _snackbarEvents.tryEmit(msg)
                return@launch
            }
            if (!status.isFullyCached) {
                val msg = "Clip is ${status.progressPercent}% cached. Finish caching before exporting."
                batchCacheManager.recordDiagnostic(
                    CacheDownloadDiagnosticEntry(
                        clipId = clip.id,
                        title = clip.title,
                        stage = CacheDownloadStage.FAILED,
                        statusHeadline = "Cache incomplete (${status.progressPercent}%)",
                        sourceLabel = "Save from Cache",
                        cacheOk = false,
                        cachedBytes = status.cachedBytes,
                        totalBytes = status.contentLength,
                        downloadOk = false,
                        errorMessage = msg
                    )
                )
                _snackbarEvents.tryEmit(msg)
                return@launch
            }

            val cacheValidationErr = AppCache.validateCachedClip(
                context = context,
                clipId = clip.id,
                expectedDurationSeconds = clip.durationSeconds,
                isAudioOnly = isAudioOnly,
                directStreamUrl = streamHint,
                youtubeVideoId = clip.youtubeVideoId ?: existing?.youtubeVideoId
            )
            if (cacheValidationErr != null) {
                AppCache.removeClipFromCache(
                    context = context,
                    clipId = clip.id,
                    directStreamUrl = streamHint,
                    youtubeVideoId = clip.youtubeVideoId ?: existing?.youtubeVideoId
                )
                batchCacheManager.recordDiagnostic(
                    CacheDownloadDiagnosticEntry(
                        clipId = clip.id,
                        title = clip.title,
                        stage = CacheDownloadStage.FAILED,
                        statusHeadline = "Cached file validation failed",
                        sourceLabel = "Save from Cache",
                        cacheOk = false,
                        cachedBytes = status.cachedBytes,
                        totalBytes = status.contentLength,
                        downloadOk = false,
                        errorMessage = cacheValidationErr
                    )
                )
                _snackbarEvents.tryEmit("$cacheValidationErr Cleared broken cache — tap Repeat Download or Cache again.")
                return@launch
            }

            val targetDir = File(
                context.filesDir,
                if (isAudioOnly) "offline_audio" else "offline_videos"
            ).apply { mkdirs() }
            val outFile = resolveUniqueLocalFile(targetDir, clip.title, ext, clip.id)
            val exported = AppCache.exportCachedClipToFile(
                context = context,
                clipId = clip.id,
                outFile = outFile,
                directStreamUrl = streamHint,
                youtubeVideoId = clip.youtubeVideoId ?: existing?.youtubeVideoId
            )

            val exportValidationErr = if (exported && outFile.exists()) {
                validateExportedMediaFile(outFile, clip.durationSeconds, isAudioOnly)
            } else {
                "Export failed."
            }

            if (exported && exportValidationErr == null) {
                val entity = repository.prepareForDownload(
                    clip = clip.copy(directStreamUrl = streamHint ?: clip.directStreamUrl),
                    downloadType = if (isAudioOnly) DownloadMediaType.AUDIO_ONLY else DownloadMediaType.VIDEO,
                    scheduledTimeMillis = null
                )
                database.mediaDao().updateDownloadProgress(
                    id = entity.id,
                    status = DownloadStatus.COMPLETED,
                    progress = 100,
                    downloadedBytes = outFile.length(),
                    totalBytes = outFile.length(),
                    localVideoPath = if (isAudioOnly) entity.localVideoPath else outFile.absolutePath,
                    localAudioPath = if (isAudioOnly) outFile.absolutePath else entity.localAudioPath,
                    errorMessage = null
                )
                if (isAudioOnly) {
                    repository.updateAudioExtraction(
                        id = entity.id,
                        status = ExtractionStatus.COMPLETED,
                        progress = 100,
                        localAudioPath = outFile.absolutePath,
                        bitrateKbps = userSettings.value.audioQualityKbps
                    )
                }
                repository.reconcileRestoredLinksForMediaId(entity.id)

                var resolvedLocationLabel = "App Offline Storage (${if (isAudioOnly) "offline_audio" else "offline_videos"}/${outFile.name})"
                when (destination) {
                    StorageDestination.APP_STORAGE -> {
                        _snackbarEvents.tryEmit("Downloaded to App Storage: \"${clip.title}\"")
                    }
                    StorageDestination.DEVICE_MEDIA -> {
                        if (isAudioOnly) {
                            MediaExportHelper.exportAudioToDeviceMusic(
                                context = context,
                                sourceAudioPath = outFile.absolutePath,
                                displayTitle = clip.title,
                                artist = clip.channelName,
                                sourcePlatform = clip.platformName
                            )
                                .onSuccess {
                                    resolvedLocationLabel = "Music/OfflineVideoTube/${outFile.nameWithoutExtension}.${outFile.extension}"
                                    _snackbarEvents.tryEmit("Saved audio to Music/OfflineVideoTube: \"${clip.title}\"")
                                }
                                .onFailure {
                                    AppErrorLogger.recordError(
                                        category = AppErrorCategory.STORAGE,
                                        title = "Save to Music folder failed",
                                        error = it,
                                        contextDetails = "Clip: ${clip.title} (${clip.id}) | File: ${outFile.absolutePath}"
                                    )
                                    _snackbarEvents.tryEmit("Export to Music folder failed: ${it.localizedMessage}")
                                }
                        } else {
                            MediaExportHelper.exportVideoToDeviceMovies(
                                context = context,
                                sourceVideoPath = outFile.absolutePath,
                                displayTitle = clip.title,
                                artist = clip.channelName,
                                sourcePlatform = clip.platformName
                            )
                                .onSuccess {
                                    resolvedLocationLabel = "Movies/OfflineVideoTube/${outFile.nameWithoutExtension}.${outFile.extension}"
                                    _snackbarEvents.tryEmit("Saved video to Movies/OfflineVideoTube: \"${clip.title}\"")
                                }
                                .onFailure {
                                    AppErrorLogger.recordError(
                                        category = AppErrorCategory.STORAGE,
                                        title = "Save to Movies folder failed",
                                        error = it,
                                        contextDetails = "Clip: ${clip.title} (${clip.id}) | File: ${outFile.absolutePath}"
                                    )
                                    _snackbarEvents.tryEmit("Export to Movies folder failed: ${it.localizedMessage}")
                                }
                        }
                    }
                    StorageDestination.DEVICE_DOWNLOADS -> {
                        MediaExportHelper.exportMediaToDeviceDownloads(
                            context = context,
                            sourcePath = outFile.absolutePath,
                            displayTitle = clip.title,
                            isAudio = isAudioOnly
                        )
                            .onSuccess {
                                resolvedLocationLabel = "Downloads/OfflineVideoTube/${outFile.nameWithoutExtension}.${outFile.extension}"
                                _snackbarEvents.tryEmit("Saved to Downloads/OfflineVideoTube: \"${clip.title}\"")
                            }
                            .onFailure {
                                AppErrorLogger.recordError(
                                    category = AppErrorCategory.STORAGE,
                                    title = "Save to Downloads folder failed",
                                    error = it,
                                    contextDetails = "Clip: ${clip.title} (${clip.id}) | AudioOnly: $isAudioOnly | File: ${outFile.absolutePath}"
                                )
                                _snackbarEvents.tryEmit("Export to Downloads failed: ${it.localizedMessage}")
                            }
                    }
                    StorageDestination.CUSTOM_PICKER -> {
                        val savedTreeUriStr = userSettings.value.customStorageTreeUri?.takeIf { it.isNotBlank() }
                        if (customUri != null) {
                            MediaExportHelper.exportMediaToUri(context, outFile.absolutePath, customUri)
                                .onSuccess {
                                    val pickedName = customUri.lastPathSegment?.substringAfterLast('/') ?: outFile.name
                                    resolvedLocationLabel = "Custom Location ($pickedName)"
                                    _snackbarEvents.tryEmit("Saved to selected custom location: \"${clip.title}\"")
                                }
                                .onFailure {
                                    AppErrorLogger.recordError(
                                        category = AppErrorCategory.STORAGE,
                                        title = "Save to custom URI failed",
                                        error = it,
                                        contextDetails = "Clip: ${clip.title} (${clip.id}) | Uri: $customUri"
                                    )
                                    _snackbarEvents.tryEmit("Saving to custom location failed: ${it.localizedMessage}")
                                }
                        } else if (savedTreeUriStr != null) {
                            val treeUri = Uri.parse(savedTreeUriStr)
                            val folderLabel = userSettings.value.customStorageFolderLabel?.takeIf { it.isNotBlank() }
                                ?: "Custom Folder"
                            MediaExportHelper.copyPermanentMediaToTreeUri(
                                context = context,
                                treeUri = treeUri,
                                sourcePath = outFile.absolutePath,
                                targetFileName = outFile.name,
                                isAudio = isAudioOnly
                            )
                                .onSuccess { ref ->
                                    resolvedLocationLabel = ref.relativePath
                                    _snackbarEvents.tryEmit("Saved to $folderLabel: \"${clip.title}\"")
                                }
                                .onFailure {
                                    AppErrorLogger.recordError(
                                        category = AppErrorCategory.STORAGE,
                                        title = "Save to custom folder failed",
                                        error = it,
                                        contextDetails = "Clip: ${clip.title} (${clip.id}) | Folder: $folderLabel | TreeUri: $savedTreeUriStr"
                                    )
                                    _snackbarEvents.tryEmit("Saved in app storage; export to $folderLabel failed: ${it.localizedMessage}")
                                }
                        } else {
                            _snackbarEvents.tryEmit("Downloaded to App Storage: \"${clip.title}\"")
                        }
                    }
                }
                repository.updateSavedLocationLabel(entity.id, resolvedLocationLabel)

                if (!isAudioOnly && (extractAudioAfter || userSettings.value.autoExtractAudioOnDownload)) {
                    val updated = repository.getMediaById(entity.id)
                    if (updated != null && !updated.isOfflineAudioAvailable) {
                        extractAudioFromItem(updated)
                    }
                }

                if (userSettings.value.removeFromCacheAfterDownload) {
                    AppCache.removeClipFromCache(
                        context = context,
                        clipId = clip.id,
                        directStreamUrl = streamHint,
                        youtubeVideoId = clip.youtubeVideoId ?: existing?.youtubeVideoId
                    )
                }
                val keptInCache = !userSettings.value.removeFromCacheAfterDownload
                batchCacheManager.recordDiagnostic(
                    CacheDownloadDiagnosticEntry(
                        clipId = clip.id,
                        title = clip.title,
                        stage = CacheDownloadStage.SUCCESS,
                        statusHeadline = if (keptInCache) "Saved offline & kept in cache" else "Saved offline & cleaned cache",
                        sourceLabel = "Save from Cache",
                        cacheOk = keptInCache,
                        cachedBytes = status.cachedBytes,
                        totalBytes = status.contentLength,
                        downloadOk = true,
                        savedLocation = resolvedLocationLabel,
                        downloadedBytes = outFile.length()
                    )
                )
            } else {
                if (outFile.exists()) {
                    runCatching { outFile.delete() }
                }
                AppCache.removeClipFromCache(
                    context = context,
                    clipId = clip.id,
                    directStreamUrl = streamHint,
                    youtubeVideoId = clip.youtubeVideoId ?: existing?.youtubeVideoId
                )
                val failMsg = exportValidationErr ?: "Could not export cached media. Re-cache the clip and try again."
                batchCacheManager.recordDiagnostic(
                    CacheDownloadDiagnosticEntry(
                        clipId = clip.id,
                        title = clip.title,
                        stage = CacheDownloadStage.FAILED,
                        statusHeadline = "Export from cache failed",
                        sourceLabel = "Save from Cache",
                        cacheOk = false,
                        cachedBytes = status.cachedBytes,
                        totalBytes = status.contentLength,
                        downloadOk = false,
                        errorMessage = failMsg
                    )
                )
                _snackbarEvents.tryEmit(
                    exportValidationErr?.let { "$it Broken cache cleared — please repeat download." }
                        ?: "Could not export cached media. Re-cache the clip and try again."
                )
            }
        }
    }

    fun extractAudioFromClip(clip: YouTubeFeedClip) {
        viewModelScope.launch {
            val existing = repository.getMediaById(clip.id)
            val audioFileOk = existing?.localAudioPath?.let { File(it).let { f -> f.exists() && f.length() > 0L } } == true
            val videoFileOk = existing?.localVideoPath?.let { File(it).let { f -> f.exists() && f.length() > 0L } } == true
            when {
                audioFileOk && existing != null -> {
                    playbackController.playItem(existing, audioOnly = true)
                }
                videoFileOk && existing != null -> {
                    extractAudioFromItem(existing)
                }
                clip.platformName.equals("YouTube Music", ignoreCase = true) -> {
                    cacheClip(
                        clip = clip,
                        autoSaveToStorage = false,
                        autoExtractAudio = true,
                        preferAudioOnly = true
                    )
                }
                else -> {
                    saveClipFromCache(clip, extractAudioAfter = true)
                }
            }
        }
    }

    fun togglePinCachedClip(clip: YouTubeFeedClip) {
        val appContext = getApplication<Application>()
        val nextPinned = !AppCache.isClipPinned(appContext, clip.id)
        AppCache.setClipPinned(appContext, clip.id, nextPinned)
        _snackbarEvents.tryEmit(
            if (nextPinned) "Pinned \"${clip.title}\" — protected from auto-cleanup"
            else "Unpinned \"${clip.title}\""
        )
    }

    fun removeAlreadyOfflineFromCache() {
        viewModelScope.launch(Dispatchers.IO) {
            val appContext = getApplication<Application>()
            val offlineItems = repository.getAllMediaSnapshot().filter { item ->
                item.isOfflineVideoAvailable &&
                    isValidLocalMediaFile(
                        file = item.localVideoPath?.let(::File),
                        expectedDurationSeconds = item.durationSeconds,
                        isAudioOnly = false
                    )
            }
            var removed = 0
            offlineItems.forEach { item ->
                val status = AppCache.getClipCacheStatus(
                    context = appContext,
                    clipId = item.id,
                    directStreamUrl = item.directStreamUrl,
                    youtubeVideoId = item.youtubeVideoId
                )
                if (status.isInCache) {
                    AppCache.removeClipFromCache(
                        context = appContext,
                        clipId = item.id,
                        directStreamUrl = item.directStreamUrl,
                        youtubeVideoId = item.youtubeVideoId
                    )
                    removed++
                }
            }
            _cacheLimitAlert.value = null
            _snackbarEvents.tryEmit(
                if (removed > 0) "Cleaned $removed already-saved clip${if (removed == 1) "" else "s"} from cache"
                else "No duplicate offline clips found in cache"
            )
        }
    }

    fun removeClipFromCache(clip: YouTubeFeedClip) {
        viewModelScope.launch(Dispatchers.IO) {
            batchCacheManager.cancelClip(clip.id)
            val context = getApplication<Application>()
            val existing = repository.getMediaById(clip.id)
            AppCache.removeClipFromCache(
                context = context,
                clipId = clip.id,
                directStreamUrl = clip.directStreamUrl ?: existing?.directStreamUrl,
                youtubeVideoId = clip.youtubeVideoId ?: existing?.youtubeVideoId
            )
            _snackbarEvents.tryEmit("Removed \"${clip.title}\" from stream cache")
        }
    }

    fun clearAllCache() {
        viewModelScope.launch(Dispatchers.IO) {
            batchCacheManager.cancelAllActive()
            batchCacheManager.clearFinishedJobs()
            AppCache.clearAllCache(getApplication<Application>())
            _cacheLimitAlert.value = null
            _snackbarEvents.tryEmit("Cleared stream cache")
        }
    }

    fun extractAudioFromItem(item: MediaItemEntity) {
        viewModelScope.launch {
            val appContext = getApplication<Application>()
            var videoPath = item.localVideoPath
            var videoFile = videoPath?.let(::File)

            if (videoFile == null || !videoFile.exists() || videoFile.length() == 0L) {
                val status = AppCache.getClipCacheStatus(
                    context = appContext,
                    clipId = item.id,
                    directStreamUrl = item.directStreamUrl,
                    youtubeVideoId = item.youtubeVideoId
                )
                if (status.isFullyCached) {
                    val videosDir = File(appContext.filesDir, "offline_videos").apply { mkdirs() }
                    val restored = resolveUniqueLocalFile(videosDir, item.title, "mp4", item.id)
                    val ok = kotlinx.coroutines.withContext(Dispatchers.IO) {
                        AppCache.exportCachedClipToFile(
                            context = appContext,
                            clipId = item.id,
                            outFile = restored,
                            directStreamUrl = item.directStreamUrl,
                            youtubeVideoId = item.youtubeVideoId
                        )
                    }
                    if (ok && restored.exists() && restored.length() > 0L) {
                        videoPath = restored.absolutePath
                        videoFile = restored
                        database.mediaDao().updateDownloadProgress(
                            id = item.id,
                            status = DownloadStatus.COMPLETED,
                            progress = 100,
                            downloadedBytes = restored.length(),
                            totalBytes = restored.length(),
                            localVideoPath = restored.absolutePath,
                            localAudioPath = item.localAudioPath,
                            errorMessage = null
                        )
                        repository.reconcileRestoredLinksForMediaId(item.id)
                    }
                }
            }

            if (videoPath.isNullOrBlank() || videoFile == null || !videoFile.exists() || videoFile.length() == 0L) {
                _snackbarEvents.tryEmit("Download the video from cache first to convert to audio")
                return@launch
            }
            val bitrate = userSettings.value.audioQualityKbps
            repository.updateAudioExtraction(
                id = item.id,
                status = ExtractionStatus.EXTRACTING,
                progress = 5,
                localAudioPath = null,
                bitrateKbps = bitrate
            )
            var lastReportedPct = 5
            when (
                val res = audioExtractor.extractHighQualityAudio(
                    inputVideoPath = videoPath,
                    outputFileName = sanitizeMediaFileName(item.title, item.id),
                    bitrateKbps = bitrate,
                    title = item.title,
                    artist = item.channelName,
                    onProgress = { pct ->
                        if (pct != lastReportedPct) {
                            lastReportedPct = pct
                            viewModelScope.launch {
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
                    val mp3Name = File(res.outputPath).name
                    val updatedLabel = if (item.savedLocationLabel.isNullOrBlank()) {
                        "App Offline Storage (offline_audio/$mp3Name)"
                    } else if (!item.savedLocationLabel.contains(mp3Name)) {
                        "${item.savedLocationLabel} • MP3: offline_audio/$mp3Name"
                    } else {
                        item.savedLocationLabel
                    }
                    repository.updateSavedLocationLabel(item.id, updatedLabel)
                    _snackbarEvents.tryEmit("Extracted $bitrate kbps MP3 for \"${item.title}\"")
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
                    _snackbarEvents.tryEmit("Audio extraction failed: ${res.reason}")
                }
            }
        }
    }

    fun exportAudioToDeviceMusic(item: MediaItemEntity) {
        val audioPath = item.localAudioPath ?: return
        viewModelScope.launch {
            audioExtractor.exportAudioToDeviceMusic(
                sourceAudioPath = audioPath,
                displayTitle = item.title,
                artist = item.channelName,
                sourcePlatform = item.platformName
            )
                .onSuccess {
                    val name = File(audioPath).name
                    repository.updateSavedLocationLabel(item.id, "Music/OfflineVideoTube/$name")
                    _snackbarEvents.tryEmit("Saved audio to Music/OfflineVideoTube")
                }
                .onFailure { err ->
                    AppErrorLogger.recordError(
                        category = AppErrorCategory.STORAGE,
                        title = "Export audio to Music failed",
                        error = err,
                        contextDetails = "Item: ${item.title} (${item.id}) | Path: $audioPath"
                    )
                    _snackbarEvents.tryEmit("Export failed: ${err.localizedMessage}")
                }
        }
    }

    fun exportVideoToDeviceMovies(item: MediaItemEntity) {
        val videoPath = item.localVideoPath ?: return
        viewModelScope.launch {
            MediaExportHelper.exportVideoToDeviceMovies(
                context = getApplication(),
                sourceVideoPath = videoPath,
                displayTitle = item.title,
                artist = item.channelName,
                sourcePlatform = item.platformName
            )
                .onSuccess {
                    val name = File(videoPath).name
                    repository.updateSavedLocationLabel(item.id, "Movies/OfflineVideoTube/$name")
                    _snackbarEvents.tryEmit("Saved video to Movies/OfflineVideoTube")
                }
                .onFailure { err ->
                    AppErrorLogger.recordError(
                        category = AppErrorCategory.STORAGE,
                        title = "Export video to Movies failed",
                        error = err,
                        contextDetails = "Item: ${item.title} (${item.id}) | Path: $videoPath"
                    )
                    _snackbarEvents.tryEmit("Export failed: ${err.localizedMessage}")
                }
        }
    }

    fun exportMediaToDeviceDownloads(item: MediaItemEntity, isAudio: Boolean) {
        val path = if (isAudio) item.localAudioPath else item.localVideoPath
        if (path.isNullOrBlank()) return
        viewModelScope.launch {
            MediaExportHelper.exportMediaToDeviceDownloads(getApplication(), path, item.title, isAudio)
                .onSuccess {
                    val name = File(path).name
                    repository.updateSavedLocationLabel(item.id, "Downloads/OfflineVideoTube/$name")
                    _snackbarEvents.tryEmit("Saved to Downloads/OfflineVideoTube")
                }
                .onFailure { err ->
                    AppErrorLogger.recordError(
                        category = AppErrorCategory.STORAGE,
                        title = "Export media to Downloads failed",
                        error = err,
                        contextDetails = "Item: ${item.title} (${item.id}) | IsAudio: $isAudio | Path: $path"
                    )
                    _snackbarEvents.tryEmit("Export failed: ${err.localizedMessage}")
                }
        }
    }

    fun shareMediaItem(item: MediaItemEntity, audioOnly: Boolean) {
        val path = if (audioOnly) item.localAudioPath else item.localVideoPath
        if (path.isNullOrBlank()) {
            _snackbarEvents.tryEmit(
                if (audioOnly) "Extract audio first before sharing." else "Download video first before sharing."
            )
            return
        }
        MediaExportHelper.shareOfflineMedia(
            context = getApplication(),
            filePath = path,
            title = item.title,
            isAudio = audioOnly
        ).onFailure { err ->
            AppErrorLogger.recordError(
                category = AppErrorCategory.STORAGE,
                title = "Share offline media failed",
                error = err,
                contextDetails = "Item: ${item.title} (${item.id}) | AudioOnly: $audioOnly | Path: $path"
            )
            _snackbarEvents.tryEmit("Share failed: ${err.localizedMessage}")
        }
    }

    fun importLocalMedia(uri: Uri) {
        viewModelScope.launch {
            runCatching { repository.importLocalMediaUri(uri) }
                .onSuccess { imported ->
                    _snackbarEvents.tryEmit("Imported \"${imported.title}\" to offline library")
                }
                .onFailure { err ->
                    AppErrorLogger.recordError(
                        category = AppErrorCategory.STORAGE,
                        title = "Local media import failed",
                        error = err,
                        contextDetails = "Uri: $uri"
                    )
                    _snackbarEvents.tryEmit("Import failed: ${err.localizedMessage}")
                }
        }
    }

    fun importLocalMediaList(uris: List<Uri>) {
        if (uris.isEmpty()) return
        if (uris.size == 1) {
            importLocalMedia(uris.first())
            return
        }
        viewModelScope.launch {
            var importedCount = 0
            var failedCount = 0
            uris.forEach { uri ->
                runCatching { repository.importLocalMediaUri(uri) }
                    .onSuccess { importedCount++ }
                    .onFailure { err ->
                        failedCount++
                        AppErrorLogger.recordError(
                            category = AppErrorCategory.STORAGE,
                            title = "Batch local media import item failed",
                            error = err,
                            contextDetails = "Uri: $uri | BatchSize: ${uris.size}"
                        )
                    }
            }
            val msg = buildString {
                append("Imported $importedCount device file${if (importedCount == 1) "" else "s"} to Library")
                if (failedCount > 0) append(" ($failedCount skipped)")
            }
            _snackbarEvents.tryEmit(msg)
        }
    }

    fun playNextInQueue(item: MediaItemEntity, audioOnly: Boolean) {
        val added = playbackController.playNext(item, audioOnly)
        if (added) {
            _snackbarEvents.tryEmit("Playing next: \"${item.title}\"")
        }
    }

    fun addItemToQueue(item: MediaItemEntity, audioOnly: Boolean) {
        val added = playbackController.addToQueue(item, audioOnly)
        if (added) {
            _snackbarEvents.tryEmit("Added \"${item.title}\" to Up Next queue")
        }
    }

    fun scanDeviceFoldersForOfflineMedia(treeUri: Uri? = null) {
        if (_isScanningDeviceFolders.value) return
        viewModelScope.launch {
            _isScanningDeviceFolders.value = true
            runCatching {
                val appContext = getApplication<Application>()
                if (treeUri != null) {
                    runCatching {
                        appContext.contentResolver.takePersistableUriPermission(
                            treeUri,
                            android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    }
                    backupStateStore.setSavedBackupTreeUri(treeUri.toString())
                }
                val discovered = if (treeUri != null) {
                    MediaExportHelper.scanTreeUriForMedia(appContext, treeUri)
                } else {
                    collectAllAccessiblePermanentMedia(appContext)
                }
                val savedHints = backupStateStore.getSavedBackupHints()
                val counts = if (savedHints.isNotEmpty()) {
                    repository.relinkBackupClipsFromPermanentStorage(savedHints, discovered)
                } else {
                    repository.relinkOrImportDiscoveredMedia(discovered)
                }
                // Remove any pending restored clips that now have valid local offline files
                val latestSnapshot = repository.getAllMediaSnapshot()
                val nowOfflineIds = latestSnapshot
                    .filter { it.hasValidLocalMedia() }
                    .map { it.id }
                    .toSet()
                val nowOfflineYtIds = latestSnapshot
                    .filter { it.hasValidLocalMedia() }
                    .mapNotNull { extractCanonicalYouTubeId(it.youtubeVideoId, it.id, it.sourceUrl) }
                    .toSet()
                if (nowOfflineIds.isNotEmpty() || nowOfflineYtIds.isNotEmpty()) {
                    _pendingRestoredClipsToDownload.update { pending ->
                        pending.filterNot { clip ->
                            clip.id in nowOfflineIds ||
                                extractCanonicalYouTubeId(clip.youtubeVideoId, clip.id, clip.sourceUrl)
                                    ?.let { it in nowOfflineYtIds } == true
                        }
                    }
                }
                counts to discovered.size
            }.onSuccess { (counts, totalFound) ->
                val (relinked, imported) = counts
                val message = when {
                    relinked > 0 || imported > 0 -> buildString {
                        append("Loaded permanent files: ")
                        val parts = buildList {
                            if (relinked > 0) add("$relinked restored (already downloaded)")
                            if (imported > 0) add("$imported imported")
                        }
                        append(parts.joinToString(", "))
                    }
                    totalFound == 0 && treeUri == null ->
                        "No OfflineVideoTube files found automatically. After reinstall, use Pick Folder to grant access to Movies/Music/OfflineVideoTube or your backup folder."
                    else ->
                        "All $totalFound discovered files are already in your Library"
                }
                _snackbarEvents.tryEmit(message)
            }.onFailure { err ->
                AppErrorLogger.recordError(
                    category = AppErrorCategory.STORAGE,
                    title = "Device folder scan failed",
                    error = err,
                    contextDetails = "TreeUri: ${treeUri ?: "public_folders"}"
                )
                _snackbarEvents.tryEmit("Folder scan failed: ${err.localizedMessage}")
            }
            _isScanningDeviceFolders.value = false
        }
    }

    private suspend fun collectAllAccessiblePermanentMedia(appContext: Application): List<DiscoveredOfflineMedia> {
        val combined = mutableListOf<DiscoveredOfflineMedia>()
        val seenKeys = mutableSetOf<String>()
        fun addUnique(items: List<DiscoveredOfflineMedia>) {
            for (item in items) {
                val key = item.localFilePath?.let { "file:$it" }
                    ?: item.contentUri?.let { "uri:$it" }
                    ?: "name:${item.displayName}:${item.sizeBytes}"
                if (seenKeys.add(key)) {
                    combined.add(item)
                }
            }
        }
        addUnique(MediaExportHelper.scanPublicOfflineFoldersForMedia(appContext))
        val savedTree = backupStateStore.getSavedBackupTreeUri()
        if (!savedTree.isNullOrBlank()) {
            val treeItems = runCatching {
                MediaExportHelper.scanTreeUriForMedia(appContext, Uri.parse(savedTree))
            }.getOrDefault(emptyList())
            addUnique(treeItems)
        }
        return combined
    }

    fun confirmDownloadPendingRestoredClips() {
        val clips = _pendingRestoredClipsToDownload.value
        _pendingRestoredClipsToDownload.value = emptyList()
        if (clips.isEmpty()) return
        val existingSnapshot = allMedia.value
        val trulyMissing = clips.filter { findExistingOfflineMatchForClip(it, existingSnapshot) == null }
        val skipped = clips.size - trulyMissing.size
        if (trulyMissing.isEmpty()) {
            _snackbarEvents.tryEmit("All restored clips already exist offline — no duplicate downloads started")
            return
        }
        val started = batchCacheManager.enqueueClips(
            clips = trulyMissing,
            autoSaveToStorage = true,
            autoExtractAudio = userSettings.value.autoExtractAudioOnDownload
        )
        if (started > 0) {
            val extra = if (skipped > 0) " (skipped $skipped already offline)" else ""
            _snackbarEvents.tryEmit("Started caching & downloading $started restored clips$extra")
        } else {
            _snackbarEvents.tryEmit("Restored clips are already queued")
        }
    }

    fun dismissPendingRestoredClips() {
        _pendingRestoredClipsToDownload.value = emptyList()
    }

    // Library Filter & Batch Selection
    fun setLibraryFilter(filter: LibraryFilter) {
        _libraryFilter.value = filter
        if (filter == LibraryFilter.PLAYLISTS) {
            clearBatchSelection()
        }
    }

    fun setLibrarySearch(query: String) {
        _librarySearch.value = query
    }

    fun toggleBatchItemSelection(id: String) {
        _selectedBatchIds.update { current ->
            if (id in current) current - id else current + id
        }
    }

    fun selectAllBatchItems(ids: List<String>) {
        _selectedBatchIds.value = ids.toSet()
    }

    fun clearBatchSelection() {
        _selectedBatchIds.value = emptySet()
    }


    fun batchExtractAudioSelected() {
        val ids = _selectedBatchIds.value.toList()
        if (ids.isEmpty()) return
        clearBatchSelection()
        viewModelScope.launch {
            var started = 0
            ids.forEach { id ->
                val item = repository.getMediaById(id)
                if (item != null && item.isOfflineVideoAvailable && !item.isOfflineAudioAvailable) {
                    started++
                    extractAudioFromItem(item)
                }
            }
            if (started == 0) {
                _snackbarEvents.tryEmit("Select downloaded videos without audio yet")
            }
        }
    }

    fun batchExtractAudioMissingFromVideos() {
        viewModelScope.launch {
            val missing = offlineVideos.value.filter {
                it.isOfflineVideoAvailable &&
                    !it.isOfflineAudioAvailable &&
                    it.audioExtractionStatus != ExtractionStatus.EXTRACTING
            }
            if (missing.isEmpty()) {
                _snackbarEvents.tryEmit("All offline videos already have MP3 audio")
                return@launch
            }
            _snackbarEvents.tryEmit("Converting ${missing.size} ${if (missing.size == 1) "video" else "videos"} to MP3...")
            missing.forEach { item ->
                extractAudioFromItem(item)
            }
        }
    }

    fun batchDeleteSelected() {
        val ids = _selectedBatchIds.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            ids.forEach { repository.deleteOfflineMedia(it) }
            clearBatchSelection()
            _snackbarEvents.tryEmit("Removed ${ids.size} items from offline library")
        }
    }

    fun deleteMediaItem(id: String) {
        viewModelScope.launch {
            if (playerState.value.currentItem?.id == id) {
                playbackController.stopAndClear()
            }
            repository.deleteOfflineMedia(id)
            _snackbarEvents.tryEmit("Deleted from offline storage")
        }
    }

    fun openFullPlayerFromWidget(autoPlayLastIfIdle: Boolean) {
        val current = playerState.value.currentItem
        if (current != null) {
            playbackController.setFullPlayerOpen(true)
            if (autoPlayLastIfIdle && !playerState.value.isPlaying) {
                playbackController.togglePlayPause()
            }
            return
        }
        if (autoPlayLastIfIdle) {
            viewModelScope.launch {
                val candidate = allMedia.value
                    .filter { it.isOfflineAudioAvailable || it.isOfflineVideoAvailable }
                    .maxByOrNull { maxOf(it.watchedAt, it.createdAt) }
                    ?: repository.getAllMediaSnapshot()
                        .filter { it.isOfflineAudioAvailable || it.isOfflineVideoAvailable }
                        .maxByOrNull { maxOf(it.watchedAt, it.createdAt) }
                if (candidate != null) {
                    playbackController.playItem(
                        item = candidate,
                        audioOnly = !candidate.isOfflineVideoAvailable,
                        openFullPlayer = true
                    )
                }
            }
        }
    }

    fun cleanupLibraryItems(mediaIds: Set<String>) {
        if (mediaIds.isEmpty()) return
        viewModelScope.launch {
            val currentId = playerState.value.currentItem?.id
            if (currentId != null && currentId in mediaIds) {
                playbackController.stopAndClear()
            }
            mediaIds.forEach { id ->
                repository.deleteOfflineMedia(id)
            }
            clearBatchSelection()
            _snackbarEvents.tryEmit("Cleaned up ${mediaIds.size} item${if (mediaIds.size == 1) "" else "s"} from library")
        }
    }

    // Folders & Playlists
    fun openFolderDetail(folderId: Long?) {
        _openedFolderId.value = folderId
        if (folderId != null) {
            _openedPlaylistId.value = null
        }
    }

    fun createFolder(
        name: String,
        description: String = "",
        iconKey: String = "folder",
        assignMediaIds: List<String> = emptyList()
    ) {
        if (name.isBlank()) return
        viewModelScope.launch {
            val folderId = repository.createFolder(name, description, iconKey)
            assignMediaIds.forEach { repository.addMediaToFolder(folderId, it) }
            _playlistPickerMediaIds.value = null
            clearBatchSelection()
            _snackbarEvents.tryEmit("Created folder \"$name\"")
        }
    }

    fun renameFolder(folderId: Long, name: String, description: String = "", iconKey: String = "folder") {
        if (name.isBlank()) return
        viewModelScope.launch {
            repository.renameFolder(folderId, name, description, iconKey)
            _snackbarEvents.tryEmit("Folder updated")
        }
    }

    fun deleteFolder(folderId: Long) {
        viewModelScope.launch {
            if (_openedFolderId.value == folderId) {
                _openedFolderId.value = null
            }
            repository.deleteFolder(folderId)
            _snackbarEvents.tryEmit("Folder deleted (clips kept in library)")
        }
    }

    fun assignMediaToFolder(folderId: Long, mediaIds: List<String>) {
        if (mediaIds.isEmpty()) return
        viewModelScope.launch {
            mediaIds.forEach { repository.addMediaToFolder(folderId, it) }
            _playlistPickerMediaIds.value = null
            clearBatchSelection()
            _snackbarEvents.tryEmit(
                if (mediaIds.size == 1) "Filed clip into folder" else "Filed ${mediaIds.size} clips into folder"
            )
        }
    }

    fun removeMediaFromFolder(folderId: Long, mediaId: String) {
        viewModelScope.launch {
            repository.removeMediaFromFolder(folderId, mediaId)
        }
    }

    fun moveFolderTrackOrder(folderId: Long, mediaId: String, moveUp: Boolean) {
        viewModelScope.launch {
            repository.moveMediaOrderInFolder(folderId, mediaId, moveUp)
        }
    }

    fun moveFolderTrackToPosition(folderId: Long, mediaId: String, targetPosition: Int) {
        viewModelScope.launch {
            repository.moveMediaToPositionInFolder(folderId, mediaId, targetPosition)
            _snackbarEvents.tryEmit("Moved clip to position #$targetPosition")
        }
    }

    fun openPlaylistDetail(playlistId: Long?) {
        _openedPlaylistId.value = playlistId
    }

    fun showPlaylistPickerForClip(clip: YouTubeFeedClip) {
        viewModelScope.launch {
            repository.saveOrMarkWatched(clip)
            _playlistPickerMediaIds.value = listOf(clip.id)
        }
    }

    fun showPlaylistPickerForIds(ids: List<String>) {
        if (ids.isNotEmpty()) {
            _playlistPickerMediaIds.value = ids
        }
    }

    fun dismissPlaylistPicker() {
        _playlistPickerMediaIds.value = null
    }

    fun createPlaylist(
        name: String,
        description: String = "",
        folderId: Long? = null,
        assignMediaIds: List<String> = emptyList()
    ) {
        if (name.isBlank()) return
        viewModelScope.launch {
            val playlistId = repository.createPlaylist(name, description, folderId)
            assignMediaIds.forEach { repository.addMediaToPlaylist(playlistId, it) }
            _playlistPickerMediaIds.value = null
            clearBatchSelection()
            _snackbarEvents.tryEmit("Created playlist \"$name\"")
        }
    }

    fun assignMediaToPlaylist(playlistId: Long, mediaIds: List<String>) {
        if (mediaIds.isEmpty()) return
        viewModelScope.launch {
            val existingIds = repository.getPlaylistMediaIds(playlistId)
            val distinctIds = mediaIds.distinct()
            val toAdd = distinctIds.filter { it !in existingIds }
            val duplicateCount = distinctIds.size - toAdd.size
            toAdd.forEach { repository.addMediaToPlaylist(playlistId, it) }
            _playlistPickerMediaIds.value = null
            clearBatchSelection()
            val message = when {
                toAdd.isEmpty() -> "Already in playlist"
                duplicateCount > 0 -> "Added ${toAdd.size} (${duplicateCount} already in playlist)"
                toAdd.size == 1 -> "Added to playlist"
                else -> "Added ${toAdd.size} clips to playlist"
            }
            _snackbarEvents.tryEmit(message)
        }
    }

    fun assignClipsOrCachedToPlaylist(
        playlistId: Long,
        mediaIds: List<String>,
        cachedClipsToAdd: List<YouTubeFeedClip> = emptyList()
    ) {
        viewModelScope.launch {
            val existingIds = repository.getPlaylistMediaIds(playlistId)
            val allIds = mediaIds.toMutableList()
            for (clip in cachedClipsToAdd) {
                repository.saveOrMarkWatched(clip)
                if (clip.id !in allIds) {
                    allIds.add(clip.id)
                }
            }
            val distinctIds = allIds.distinct()
            val toAdd = distinctIds.filter { it !in existingIds }
            val duplicateCount = distinctIds.size - toAdd.size
            toAdd.forEach { repository.addMediaToPlaylist(playlistId, it) }
            _playlistPickerMediaIds.value = null
            clearBatchSelection()
            val message = when {
                toAdd.isEmpty() -> "Already in playlist"
                duplicateCount > 0 -> "Added ${toAdd.size} (${duplicateCount} already in playlist)"
                toAdd.size == 1 -> "Added to playlist"
                else -> "Added ${toAdd.size} clips to playlist"
            }
            _snackbarEvents.tryEmit(message)
        }
    }

    fun renamePlaylist(playlistId: Long, name: String, description: String = "", folderId: Long? = null) {
        if (name.isBlank()) return
        viewModelScope.launch {
            repository.renamePlaylist(playlistId, name, description, folderId)
            _snackbarEvents.tryEmit("Playlist updated")
        }
    }

    fun movePlaylistToFolder(playlistId: Long, folderId: Long?) {
        viewModelScope.launch {
            repository.movePlaylistToFolder(playlistId, folderId)
            _snackbarEvents.tryEmit(
                if (folderId == null) "Moved playlist to root" else "Moved playlist into folder"
            )
        }
    }

    fun deletePlaylist(playlistId: Long) {
        viewModelScope.launch {
            if (_openedPlaylistId.value == playlistId) {
                _openedPlaylistId.value = null
            }
            repository.deletePlaylist(playlistId)
            _snackbarEvents.tryEmit("Playlist deleted")
        }
    }

    fun removeMediaFromPlaylist(playlistId: Long, mediaId: String) {
        viewModelScope.launch {
            repository.removeMediaFromPlaylist(playlistId, mediaId)
        }
    }

    fun movePlaylistTrackOrder(playlistId: Long, mediaId: String, moveUp: Boolean) {
        viewModelScope.launch {
            repository.moveMediaOrderInPlaylist(playlistId, mediaId, moveUp)
        }
    }

    fun movePlaylistTrackToPosition(playlistId: Long, mediaId: String, targetPosition: Int) {
        viewModelScope.launch {
            repository.moveMediaToPositionInPlaylist(playlistId, mediaId, targetPosition)
            _snackbarEvents.tryEmit("Moved track to position #$targetPosition")
        }
    }

    // ==================== MP3 Cutter ====================

    fun selectMediaForMp3Cutter(item: MediaItemEntity) {
        mp3PrepareJob?.cancel()
        mp3PrepareJob = viewModelScope.launch {
            val latest = repository.getMediaById(item.id) ?: item
            _mp3CutterState.value = Mp3CutterUiState(
                selectedItem = latest,
                isPreparingMp3 = true,
                prepareProgress = 5,
                prepareStatus = "Checking MP3 audio..."
            )

            val existingAudioFile = latest.localAudioPath?.let(::File)
            var mp3Path: String? = if (
                existingAudioFile != null &&
                existingAudioFile.exists() &&
                existingAudioFile.length() > 0L &&
                existingAudioFile.extension.equals("mp3", ignoreCase = true)
            ) {
                existingAudioFile.absolutePath
            } else {
                null
            }

            if (mp3Path == null) {
                val sourceForConvert = listOfNotNull(latest.localAudioPath, latest.localVideoPath)
                    .map(::File)
                    .firstOrNull { it.exists() && it.length() > 0L }

                if (sourceForConvert == null) {
                    _mp3CutterState.update {
                        it.copy(
                            isPreparingMp3 = false,
                            errorMessage = "Download or save the clip offline first before cutting in MP3 Cutter."
                        )
                    }
                    return@launch
                }

                val bitrate = userSettings.value.audioQualityKbps
                _mp3CutterState.update {
                    it.copy(
                        prepareProgress = 10,
                        prepareStatus = "Converting to $bitrate kbps MP3..."
                    )
                }
                when (
                    val res = audioExtractor.extractHighQualityAudio(
                        inputVideoPath = sourceForConvert.absolutePath,
                        outputFileName = sanitizeMediaFileName(latest.title, latest.id),
                        bitrateKbps = bitrate,
                        title = latest.title,
                        artist = latest.channelName,
                        onProgress = { pct ->
                            _mp3CutterState.update { state ->
                                state.copy(
                                    prepareProgress = pct.coerceIn(10, 90),
                                    prepareStatus = "Converting to MP3 ($pct%)..."
                                )
                            }
                        }
                    )
                ) {
                    is AudioExtractionResult.Success -> {
                        mp3Path = res.outputPath
                        repository.updateAudioExtraction(
                            id = latest.id,
                            status = ExtractionStatus.COMPLETED,
                            progress = 100,
                            localAudioPath = res.outputPath,
                            bitrateKbps = bitrate
                        )
                    }
                    is AudioExtractionResult.Failure -> {
                        AppErrorLogger.recordMessage(
                            category = AppErrorCategory.MP3_CUTTER,
                            title = "MP3 Cutter preparation conversion failed",
                            message = res.reason,
                            contextDetails = "Item: ${latest.title} (${latest.id}) | Source: ${sourceForConvert.absolutePath} | Bitrate: ${bitrate}kbps"
                        )
                        _mp3CutterState.update {
                            it.copy(
                                isPreparingMp3 = false,
                                errorMessage = "MP3 conversion failed: ${res.reason}"
                            )
                        }
                        return@launch
                    }
                }
            }

            val resolvedPath = mp3Path ?: return@launch
            _mp3CutterState.update {
                it.copy(
                    prepareProgress = 92,
                    prepareStatus = "Analyzing waveform..."
                )
            }
            val durationMs = mp3CutterEngine.readAudioDurationMs(resolvedPath)
                .takeIf { it > 0L }
                ?: (latest.durationSeconds * 1000L).coerceAtLeast(1000L)
            val peaks = mp3CutterEngine.extractWaveformPeaks(resolvedPath, bucketCount = 72)
            val embeddedTags = Mp3Id3TagHelper.readMp3Id3Tags(resolvedPath)

            val refreshedItem = repository.getMediaById(latest.id) ?: latest
            _mp3CutterState.value = Mp3CutterUiState(
                selectedItem = refreshedItem,
                mp3FilePath = resolvedPath,
                durationMs = durationMs,
                waveformPeaks = peaks,
                isPreparingMp3 = false,
                prepareProgress = 100,
                prepareStatus = "Ready to cut",
                tagTitle = embeddedTags.title.ifBlank { refreshedItem.title },
                tagArtist = embeddedTags.artist.ifBlank { refreshedItem.channelName },
                tagAlbum = embeddedTags.album.ifBlank { "Offline Video Tube" }
            )
        }
    }

    fun importLocalFileForMp3Cutter(uri: Uri) {
        viewModelScope.launch {
            runCatching { repository.importLocalMediaUri(uri) }
                .onSuccess { imported ->
                    _snackbarEvents.tryEmit("Imported \"${imported.title}\" into MP3 Cutter")
                    selectMediaForMp3Cutter(imported)
                }
                .onFailure { err ->
                    AppErrorLogger.recordError(
                        category = AppErrorCategory.MP3_CUTTER,
                        title = "MP3 Cutter local import failed",
                        error = err,
                        contextDetails = "Uri: $uri"
                    )
                    _snackbarEvents.tryEmit("Import failed: ${err.localizedMessage}")
                }
        }
    }

    suspend fun loadMp3Id3TagsForItem(item: MediaItemEntity): Mp3Id3Tags {
        val path = item.localAudioPath
        val tags = if (!path.isNullOrBlank() && File(path).exists()) {
            Mp3Id3TagHelper.readMp3Id3Tags(path)
        } else {
            Mp3Id3Tags()
        }
        return Mp3Id3Tags(
            title = tags.title.ifBlank { item.title },
            artist = tags.artist.ifBlank { item.channelName },
            album = tags.album.ifBlank { "Offline Video Tube" }
        )
    }

    fun saveMp3Id3Tags(
        itemId: String?,
        mp3FilePath: String?,
        title: String,
        artist: String,
        album: String
    ) {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) {
            _snackbarEvents.tryEmit("Track title cannot be empty")
            return
        }
        val cleanArtist = artist.trim()
        val cleanAlbum = album.trim().ifBlank { "Offline Video Tube" }

        viewModelScope.launch {
            _mp3CutterState.update { it.copy(isSavingTags = true, errorMessage = null) }
            repository.updateMp3Id3Metadata(
                itemId = itemId,
                mp3FilePath = mp3FilePath,
                title = cleanTitle,
                artist = cleanArtist,
                album = cleanAlbum
            ).onSuccess { updatedEntity ->
                if (updatedEntity != null) {
                    playbackController.updateMediaItemSnapshot(updatedEntity)
                }
                _mp3CutterState.update { state ->
                    val matchesSelected = state.selectedItem?.id == itemId || state.mp3FilePath == mp3FilePath
                    val matchesLastCut = state.lastCutEntity?.id == itemId
                    state.copy(
                        isSavingTags = false,
                        selectedItem = if (matchesSelected && updatedEntity != null) updatedEntity else state.selectedItem,
                        lastCutEntity = if (matchesLastCut && updatedEntity != null) updatedEntity else state.lastCutEntity,
                        tagTitle = if (matchesSelected) cleanTitle else state.tagTitle,
                        tagArtist = if (matchesSelected) cleanArtist else state.tagArtist,
                        tagAlbum = if (matchesSelected) cleanAlbum else state.tagAlbum
                    )
                }
                _snackbarEvents.tryEmit("Updated ID3 tags for \"$cleanTitle\"")
            }.onFailure { err ->
                AppErrorLogger.recordError(
                    category = AppErrorCategory.MP3_CUTTER,
                    title = "ID3 tag update failed",
                    error = err,
                    contextDetails = "ItemId: $itemId | Path: $mp3FilePath | Title: $cleanTitle"
                )
                _mp3CutterState.update { it.copy(isSavingTags = false) }
                _snackbarEvents.tryEmit("Failed to update ID3 tags: ${err.localizedMessage}")
            }
        }
    }

    fun exportMp3ToSystemTone(
        mp3FilePath: String?,
        title: String,
        artist: String,
        toneType: SystemToneType
    ) {
        val path = mp3FilePath?.takeIf { it.isNotBlank() && File(it).exists() }
        if (path == null) {
            _snackbarEvents.tryEmit("Load or cut an MP3 first before saving as ${toneType.label}.")
            return
        }
        val cleanTitle = title.trim().ifBlank { File(path).nameWithoutExtension }
        val cleanArtist = artist.trim()
        viewModelScope.launch {
            _mp3CutterState.update { it.copy(isExportingTone = true, errorMessage = null) }
            MediaExportHelper.exportAudioToSystemTones(
                context = getApplication(),
                sourceAudioPath = path,
                displayTitle = cleanTitle,
                artist = cleanArtist,
                toneType = toneType
            ).onSuccess { (_, pathLabel) ->
                _mp3CutterState.update {
                    it.copy(
                        isExportingTone = false,
                        lastSavedSummary = "Saved \"$cleanTitle\" to $pathLabel — available in Android Sound settings",
                        lastSavedToneType = toneType
                    )
                }
                _snackbarEvents.tryEmit("Saved ${toneType.label.lowercase()}: $pathLabel")
            }.onFailure { err ->
                AppErrorLogger.recordError(
                    category = AppErrorCategory.MP3_CUTTER,
                    title = "System tone export failed",
                    error = err,
                    contextDetails = "ToneType: ${toneType.label} | Title: $cleanTitle | Path: $path"
                )
                _mp3CutterState.update { it.copy(isExportingTone = false) }
                _snackbarEvents.tryEmit("Could not save ${toneType.label.lowercase()}: ${err.localizedMessage}")
            }
        }
    }

    fun openSystemSoundSettings() {
        val opened = MediaExportHelper.openSystemSoundSettings(getApplication())
        if (!opened) {
            _snackbarEvents.tryEmit("Open Android Settings > Sound & vibration to select your ringtone or alarm.")
        }
    }

    fun cutAndSaveMp3(
        startMs: Long,
        endMs: Long,
        outputTitle: String,
        artist: String = "",
        album: String = "Offline Video Tube",
        destination: Mp3CutDestination,
        customTargetUri: Uri? = null,
        fadeInMs: Long = 0L,
        fadeOutMs: Long = 0L
    ) {
        val current = _mp3CutterState.value
        val sourceItem = current.selectedItem ?: return
        val sourceMp3Path = current.mp3FilePath ?: return
        if (current.isCutting) return

        val cleanTitle = outputTitle.trim().ifBlank { "${sourceItem.title} (Cut)" }
        val cleanArtist = artist.trim().ifBlank { sourceItem.channelName }
        val cleanAlbum = album.trim().ifBlank { "Offline Video Tube" }
        val bitrate = userSettings.value.audioQualityKbps

        viewModelScope.launch {
            _mp3CutterState.update {
                it.copy(
                    isCutting = true,
                    cutProgress = 5,
                    errorMessage = null,
                    lastSavedSummary = null,
                    lastSavedToneType = null
                )
            }

            when (
                val cutRes = mp3CutterEngine.cutAudioToMp3(
                    inputAudioPath = sourceMp3Path,
                    startMs = startMs,
                    endMs = endMs,
                    outputTitle = cleanTitle,
                    bitrateKbps = bitrate,
                    artist = cleanArtist,
                    album = cleanAlbum,
                    fadeInMs = fadeInMs,
                    fadeOutMs = fadeOutMs,
                    onProgress = { pct ->
                        _mp3CutterState.update { it.copy(cutProgress = pct) }
                    }
                )
            ) {
                is Mp3CutResult.Failure -> {
                    AppErrorLogger.recordMessage(
                        category = AppErrorCategory.MP3_CUTTER,
                        title = "MP3 cut failed",
                        message = cutRes.reason,
                        contextDetails = "Title: $cleanTitle | Range: ${startMs}ms-${endMs}ms | Source: $sourceMp3Path | Destination: $destination"
                    )
                    _mp3CutterState.update {
                        it.copy(
                            isCutting = false,
                            errorMessage = cutRes.reason
                        )
                    }
                    _snackbarEvents.tryEmit("MP3 cut failed: ${cutRes.reason}")
                }
                is Mp3CutResult.Success -> {
                    val appContext = getApplication<Application>()
                    val cutFile = File(cutRes.outputPath)
                    var savedLabel = "App Offline Storage (offline_audio/mp3Cut/${cutFile.name})"
                    var savedTone: SystemToneType? = null

                    when (destination) {
                        Mp3CutDestination.MUSIC_MP3_CUT -> {
                            MediaExportHelper.exportCutMp3ToDedicatedFolder(
                                context = appContext,
                                sourceAudioPath = cutRes.outputPath,
                                displayTitle = cleanTitle,
                                toDownloads = false
                            ).onSuccess { (_, pathLabel) ->
                                savedLabel = pathLabel
                            }.onFailure { err ->
                                AppErrorLogger.recordError(
                                    category = AppErrorCategory.MP3_CUTTER,
                                    title = "Cut MP3 export to Music failed",
                                    error = err,
                                    contextDetails = "Title: $cleanTitle | Path: ${cutRes.outputPath}"
                                )
                                _snackbarEvents.tryEmit("Saved in App mp3Cut; Music export notice: ${err.localizedMessage}")
                            }
                        }
                        Mp3CutDestination.DOWNLOADS_MP3_CUT -> {
                            MediaExportHelper.exportCutMp3ToDedicatedFolder(
                                context = appContext,
                                sourceAudioPath = cutRes.outputPath,
                                displayTitle = cleanTitle,
                                toDownloads = true
                            ).onSuccess { (_, pathLabel) ->
                                savedLabel = pathLabel
                            }.onFailure { err ->
                                AppErrorLogger.recordError(
                                    category = AppErrorCategory.MP3_CUTTER,
                                    title = "Cut MP3 export to Downloads failed",
                                    error = err,
                                    contextDetails = "Title: $cleanTitle | Path: ${cutRes.outputPath}"
                                )
                                _snackbarEvents.tryEmit("Saved in App mp3Cut; Downloads export notice: ${err.localizedMessage}")
                            }
                        }
                        Mp3CutDestination.APP_MP3_CUT -> {
                            // Already stored safely in filesDir/offline_audio/mp3Cut
                        }
                        Mp3CutDestination.RINGTONES -> {
                            MediaExportHelper.exportAudioToSystemTones(
                                context = appContext,
                                sourceAudioPath = cutRes.outputPath,
                                displayTitle = cleanTitle,
                                artist = cleanArtist,
                                toneType = SystemToneType.RINGTONE
                            ).onSuccess { (_, pathLabel) ->
                                savedLabel = pathLabel
                                savedTone = SystemToneType.RINGTONE
                            }.onFailure { err ->
                                AppErrorLogger.recordError(
                                    category = AppErrorCategory.MP3_CUTTER,
                                    title = "Cut MP3 export to Ringtones failed",
                                    error = err,
                                    contextDetails = "Title: $cleanTitle | Path: ${cutRes.outputPath}"
                                )
                                _snackbarEvents.tryEmit("Saved in App mp3Cut; Ringtone export notice: ${err.localizedMessage}")
                            }
                        }
                        Mp3CutDestination.ALARMS -> {
                            MediaExportHelper.exportAudioToSystemTones(
                                context = appContext,
                                sourceAudioPath = cutRes.outputPath,
                                displayTitle = cleanTitle,
                                artist = cleanArtist,
                                toneType = SystemToneType.ALARM
                            ).onSuccess { (_, pathLabel) ->
                                savedLabel = pathLabel
                                savedTone = SystemToneType.ALARM
                            }.onFailure { err ->
                                AppErrorLogger.recordError(
                                    category = AppErrorCategory.MP3_CUTTER,
                                    title = "Cut MP3 export to Alarms failed",
                                    error = err,
                                    contextDetails = "Title: $cleanTitle | Path: ${cutRes.outputPath}"
                                )
                                _snackbarEvents.tryEmit("Saved in App mp3Cut; Alarm export notice: ${err.localizedMessage}")
                            }
                        }
                        Mp3CutDestination.CUSTOM_PICKER -> {
                            if (customTargetUri != null) {
                                MediaExportHelper.exportMediaToUri(appContext, cutRes.outputPath, customTargetUri)
                                    .onSuccess {
                                        val picked = customTargetUri.lastPathSegment?.substringAfterLast('/') ?: cutFile.name
                                        savedLabel = "Custom Location ($picked)"
                                    }
                                    .onFailure { err ->
                                        AppErrorLogger.recordError(
                                            category = AppErrorCategory.MP3_CUTTER,
                                            title = "Cut MP3 export to custom URI failed",
                                            error = err,
                                            contextDetails = "Title: $cleanTitle | Uri: $customTargetUri"
                                        )
                                        _snackbarEvents.tryEmit("Custom save notice: ${err.localizedMessage}")
                                    }
                            }
                        }
                    }

                    val cutEntity = MediaItemEntity(
                        id = "cut_${java.util.UUID.randomUUID().toString().take(8)}",
                        title = cleanTitle,
                        channelName = cleanArtist,
                        sourceUrl = sourceItem.sourceUrl,
                        platformName = "MP3 Cut",
                        youtubeVideoId = sourceItem.youtubeVideoId,
                        thumbnailUrl = sourceItem.thumbnailUrl,
                        durationSeconds = (cutRes.durationMs / 1000L).coerceAtLeast(1L),
                        watchedAt = System.currentTimeMillis(),
                        downloadStatus = DownloadStatus.COMPLETED,
                        downloadType = DownloadMediaType.AUDIO_ONLY,
                        downloadProgress = 100,
                        downloadedBytes = cutRes.sizeBytes,
                        totalBytes = cutRes.sizeBytes,
                        localVideoPath = null,
                        localAudioPath = cutRes.outputPath,
                        audioBitrateKbps = bitrate,
                        audioExtractionStatus = ExtractionStatus.COMPLETED,
                        audioExtractionProgress = 100,
                        savedLocationLabel = savedLabel
                    )
                    repository.saveCutMedia(cutEntity)

                    _mp3CutterState.update {
                        it.copy(
                            isCutting = false,
                            cutProgress = 100,
                            lastSavedSummary = if (savedTone != null) {
                                "Saved \"$cleanTitle\" to $savedLabel — ready in Android Sound settings"
                            } else {
                                "Saved \"$cleanTitle\" to $savedLabel (original kept intact)"
                            },
                            lastSavedToneType = savedTone,
                            lastCutEntity = cutEntity
                        )
                    }
                    _snackbarEvents.tryEmit("Saved cut MP3 to $savedLabel")
                }
            }
        }
    }

    fun clearMp3CutterMessages() {
        _mp3CutterState.update { it.copy(errorMessage = null, lastSavedSummary = null, lastSavedToneType = null) }
    }

    // ==================== Offline Watch Suggested Songs (5-Item Pagination) ====================

    fun loadOfflinePlayerSuggestions(item: MediaItemEntity, sameArtistOnly: Boolean) {
        suggestionsJob?.cancel()
        suggestionsJob = viewModelScope.launch {
            _offlineSuggestionsState.value = OfflineSuggestionsState(
                sourceMediaId = item.id,
                sameArtistOnly = sameArtistOnly,
                isLoading = true,
                pageSize = 5
            )
            val res = feedService.fetchYouTubeRelatedClips(
                videoId = item.youtubeVideoId,
                artistName = item.channelName,
                title = item.title,
                sameArtistOnly = sameArtistOnly
            )
            _offlineSuggestionsState.update { state ->
                if (state.sourceMediaId == item.id && state.sameArtistOnly == sameArtistOnly) {
                    state.copy(
                        items = res.clips,
                        currentPage = 1,
                        continuationToken = res.continuationToken,
                        usesNextEndpoint = res.usesNextEndpoint,
                        isLoading = false,
                        errorMessage = if (res.clips.isEmpty()) {
                            "No YouTube suggestions found for \"${item.channelName}\". Check your connection or switch mode."
                        } else null
                    )
                } else state
            }
        }
    }

    fun nextOfflineSuggestionsPage() {
        val current = _offlineSuggestionsState.value
        val pageSize = current.pageSize
        val totalCachedPages = maxOf(1, (current.items.size + pageSize - 1) / pageSize)
        if (current.currentPage < totalCachedPages) {
            _offlineSuggestionsState.update { it.copy(currentPage = it.currentPage + 1) }
            return
        }
        val token = current.continuationToken
        if (!token.isNullOrBlank() && !current.isLoadingMore) {
            viewModelScope.launch {
                _offlineSuggestionsState.update { it.copy(isLoadingMore = true) }
                val more = feedService.fetchRelatedContinuation(token, current.usesNextEndpoint)
                _offlineSuggestionsState.update { state ->
                    val merged = (state.items + more.clips).distinctBy { it.id }
                    val newMaxPages = maxOf(1, (merged.size + state.pageSize - 1) / state.pageSize)
                    val nextPage = if (merged.size > state.items.size) {
                        minOf(state.currentPage + 1, newMaxPages)
                    } else {
                        state.currentPage
                    }
                    state.copy(
                        items = merged,
                        continuationToken = more.continuationToken,
                        usesNextEndpoint = more.usesNextEndpoint,
                        isLoadingMore = false,
                        currentPage = nextPage
                    )
                }
            }
        }
    }

    fun prevOfflineSuggestionsPage() {
        _offlineSuggestionsState.update { state ->
            if (state.currentPage > 1) state.copy(currentPage = state.currentPage - 1) else state
        }
    }

    fun goToOfflineSuggestionsPage(page: Int) {
        val current = _offlineSuggestionsState.value
        val totalCachedPages = maxOf(1, (current.items.size + current.pageSize - 1) / current.pageSize)
        if (page in 1..totalCachedPages) {
            _offlineSuggestionsState.update { it.copy(currentPage = page) }
        } else if (page > totalCachedPages) {
            nextOfflineSuggestionsPage()
        }
    }

    // Theme & Settings
    fun cycleThemePreference() {
        viewModelScope.launch {
            val entries = ThemePreference.entries
            val currentIdx = entries.indexOf(userSettings.value.themePreference).coerceAtLeast(0)
            val next = entries[(currentIdx + 1) % entries.size]
            prefsRepository.setThemePreference(next)
        }
    }

    fun setThemePreference(theme: ThemePreference) {
        viewModelScope.launch { prefsRepository.setThemePreference(theme) }
    }

    fun setAudioQualityKbps(kbps: Int) {
        viewModelScope.launch { prefsRepository.setAudioQualityKbps(kbps) }
    }

    fun setPreferredDownloadQuality(quality: DownloadQuality) {
        feedService.setPreferredMaxVideoHeight(quality.maxHeight)
        viewModelScope.launch {
            prefsRepository.setPreferredDownloadQuality(quality)
            _snackbarEvents.tryEmit("Download quality set to ${quality.label}")
        }
    }

    fun setPreferredMirrorOrigin(origin: String?) {
        val cleaned = origin?.trim()?.ifBlank { null }
        feedService.setCustomMirrorUrl(cleaned)
        viewModelScope.launch {
            prefsRepository.setPreferredMirrorOrigin(cleaned)
            val label = cleaned?.removePrefix("https://")?.removePrefix("http://") ?: "Auto (Fastest)"
            _snackbarEvents.tryEmit("Preferred mirror: $label")
        }
    }

    fun addCustomMirror(rawUrl: String, kind: String): String? {
        val normalizedOrigin = normalizeCustomMirrorUrl(rawUrl)
            ?: return "Enter a valid http:// or https:// URL (e.g. https://invidious.example.com)"
        val normalizedKind = normalizeCustomMirrorKind(kind)
        val entry = CustomMirrorEntry(origin = normalizedOrigin, kind = normalizedKind)
        val updated = mergeCustomMirror(userSettings.value.customMirrors, normalizedOrigin, normalizedKind)
            ?: return "Enter a valid mirror URL"
        feedService.setCustomMirrors(updated)
        viewModelScope.launch {
            prefsRepository.addCustomMirror(entry)
            val hostLabel = runCatching { java.net.URI(normalizedOrigin).host ?: normalizedOrigin }
                .getOrDefault(normalizedOrigin)
            _snackbarEvents.tryEmit("Added $normalizedKind mirror: $hostLabel")
        }
        return null
    }

    fun removeCustomMirror(origin: String) {
        val target = origin.trim().trimEnd('/')
        val updated = userSettings.value.customMirrors.filterNot {
            it.origin.trimEnd('/').equals(target, ignoreCase = true)
        }
        feedService.setCustomMirrors(updated)
        if (userSettings.value.preferredMirrorOrigin?.trimEnd('/')?.equals(target, ignoreCase = true) == true) {
            feedService.setCustomMirrorUrl(null)
        }
        _mirrorHealthResults.update { list ->
            list.filterNot { it.origin.trimEnd('/').equals(target, ignoreCase = true) }
        }
        viewModelScope.launch {
            prefsRepository.removeCustomMirror(target)
            _snackbarEvents.tryEmit("Removed custom mirror")
        }
    }

    fun runMirrorHealthCheck() {
        if (_isProbingMirrors.value) return
        viewModelScope.launch {
            _isProbingMirrors.value = true
            try {
                val results = feedService.probeMirrorHealth()
                _mirrorHealthResults.value = results
                val onlineCount = results.count { it.isOnline }
                _snackbarEvents.tryEmit("Mirror check done: $onlineCount/${results.size} online")
            } catch (e: Exception) {
                AppErrorLogger.recordError(
                    category = AppErrorCategory.SEARCH,
                    title = "Mirror health check failed",
                    error = e,
                    dedupeKey = "mirror_health_check_failed"
                )
                _snackbarEvents.tryEmit("Mirror check failed: ${e.message ?: "unknown error"}")
            } finally {
                _isProbingMirrors.value = false
            }
        }
    }

    fun setAutoExtractAudio(enabled: Boolean) {
        viewModelScope.launch { prefsRepository.setAutoExtractAudio(enabled) }
    }

    fun setAudioAnimationMode(mode: AudioAnimationMode) {
        viewModelScope.launch { prefsRepository.setAudioAnimationMode(mode) }
    }

    fun setAudioVisualizerStyle(style: String) {
        viewModelScope.launch { prefsRepository.setAudioVisualizerStyle(style) }
    }

    fun setBackgroundPlaybackEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepository.setBackgroundPlaybackEnabled(enabled) }
    }

    fun setKeepScreenAwakeDuringPlayback(keepAwake: Boolean) {
        viewModelScope.launch { prefsRepository.setKeepScreenAwakeDuringPlayback(keepAwake) }
    }

    fun setVinylTurntableTheme(themeId: String) {
        viewModelScope.launch { prefsRepository.setVinylTurntableTheme(themeId) }
    }

    fun setSleepTimerFadeOut(fadeOut: Boolean) {
        viewModelScope.launch { prefsRepository.setSleepTimerFadeOut(fadeOut) }
    }

    fun setDefaultStorageDestination(destination: StorageDestination) {
        viewModelScope.launch { prefsRepository.setDefaultStorageDestination(destination) }
    }

    fun setCustomDefaultStorageFolder(treeUri: Uri) {
        val appContext = getApplication<Application>()
        val permissionFlags = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
            android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching {
            appContext.contentResolver.takePersistableUriPermission(treeUri, permissionFlags)
        }
        val docId = runCatching {
            android.provider.DocumentsContract.getTreeDocumentId(treeUri)
        }.getOrNull()
        val label = when {
            docId.isNullOrBlank() -> treeUri.lastPathSegment?.substringAfterLast(':')?.ifBlank { "Custom Folder" } ?: "Custom Folder"
            docId.endsWith(":") && docId.startsWith("primary", ignoreCase = true) -> "Internal Storage"
            else -> docId.substringAfter(':').ifBlank { docId }
        }
        viewModelScope.launch {
            prefsRepository.setCustomStorageFolder(treeUri.toString(), label)
            prefsRepository.setDefaultStorageDestination(StorageDestination.CUSTOM_PICKER)
            _snackbarEvents.tryEmit("Default download folder set to \"$label\"")
        }
    }

    fun clearCustomDefaultStorageFolder() {
        viewModelScope.launch {
            prefsRepository.setCustomStorageFolder(null, null)
            if (userSettings.value.defaultStorageDestination == StorageDestination.CUSTOM_PICKER) {
                prefsRepository.setDefaultStorageDestination(StorageDestination.APP_STORAGE)
            }
            _snackbarEvents.tryEmit("Custom download folder cleared")
        }
    }

    fun setAskStorageLocationBeforeDownload(ask: Boolean) {
        viewModelScope.launch { prefsRepository.setAskStorageLocationBeforeDownload(ask) }
    }

    fun setCrossfadeSeconds(seconds: Int) {
        viewModelScope.launch { prefsRepository.setCrossfadeSeconds(seconds) }
    }

    fun setLoudnessNormalizationEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepository.setLoudnessNormalizationEnabled(enabled) }
    }

    fun setMaxCacheSizeGb(gb: Int) {
        viewModelScope.launch {
            prefsRepository.setMaxCacheSizeGb(gb)
            _snackbarEvents.tryEmit(
                if (gb <= 0) "Cache limit set to Unlimited"
                else "Max cache limit set to $gb GB"
            )
        }
    }

    fun setCacheAutoCleanupDays(days: Int) {
        viewModelScope.launch {
            prefsRepository.setCacheAutoCleanupDays(days)
            if (days > 0) {
                val removed = kotlinx.coroutines.withContext(Dispatchers.IO) {
                    AppCache.pruneExpiredUnpinnedCache(getApplication(), days)
                }
                if (removed > 0) {
                    _snackbarEvents.tryEmit("Auto-cleaned $removed unpinned cached stream${if (removed == 1) "" else "s"} older than $days days")
                } else {
                    _snackbarEvents.tryEmit("Auto-cleanup enabled for unpinned cache older than $days days")
                }
            }
        }
    }

    fun setRemoveFromCacheAfterDownload(enabled: Boolean) {
        viewModelScope.launch { prefsRepository.setRemoveFromCacheAfterDownload(enabled) }
    }

    fun setSmartStoragePolicyEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepository.setSmartStoragePolicyEnabled(enabled)
            if (enabled) {
                runSmartStoragePolicyInternal(emitSummarySnackbar = true)
            } else {
                _snackbarEvents.tryEmit("Smart Storage Policy paused")
            }
        }
    }

    fun setEqualizerEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepository.setEqualizerEnabled(enabled) }
    }

    fun applyEqualizerPreset(presetName: String) {
        val preset = EqualizerPresets.getByName(presetName)
        viewModelScope.launch {
            prefsRepository.setEqualizerPreset(preset.name)
            prefsRepository.setEqualizerBands(preset.bandLevels)
            prefsRepository.setBassBoostStrength(preset.bassBoost)
            prefsRepository.setVirtualizerStrength(preset.virtualizer)
            if (!userSettings.value.equalizerEnabled && preset.name != "Flat") {
                prefsRepository.setEqualizerEnabled(true)
            }
        }
    }

    fun setEqualizerBandLevel(bandIndex: Int, levelDb: Int) {
        viewModelScope.launch {
            val current = userSettings.value.equalizerBands.toMutableList()
            while (current.size < 5) current.add(0)
            if (bandIndex in current.indices) {
                current[bandIndex] = levelDb.coerceIn(-12, 12)
                prefsRepository.setEqualizerPreset("Custom")
                prefsRepository.setEqualizerBands(current)
            }
        }
    }

    fun setBassBoostStrength(strength: Int) {
        viewModelScope.launch {
            prefsRepository.setEqualizerPreset("Custom")
            prefsRepository.setBassBoostStrength(strength)
        }
    }

    fun setVirtualizerStrength(strength: Int) {
        viewModelScope.launch {
            prefsRepository.setEqualizerPreset("Custom")
            prefsRepository.setVirtualizerStrength(strength)
        }
    }

    fun startSleepTimer(minutes: Int) {
        val safeMinutes = minutes.coerceIn(1, 360)
        sleepTimerJob?.cancel()
        playbackController.setPlayerVolume(1.0f)
        val totalSeconds = safeMinutes * 60L
        _sleepTimerState.value = SleepTimerState(
            isActive = true,
            remainingSeconds = totalSeconds,
            durationMinutes = safeMinutes
        )
        _snackbarEvents.tryEmit("Sleep Timer set for $safeMinutes min")

        sleepTimerJob = viewModelScope.launch {
            var remaining = totalSeconds
            while (remaining > 0L) {
                delay(1000L)
                remaining--
                _sleepTimerState.update { it.copy(remainingSeconds = remaining) }
                if (userSettings.value.sleepTimerFadeOut && remaining in 1L..10L) {
                    playbackController.setPlayerVolume(remaining / 10f)
                }
            }
            playbackController.pauseIfPlaying()
            playbackController.setPlayerVolume(1.0f)
            _watchState.update {
                it.copy(
                    pauseMainPlayerNonce = it.pauseMainPlayerNonce + 1L,
                    autoPlayRequestNonce = 0L
                )
            }
            _sleepTimerState.value = SleepTimerState()
            _snackbarEvents.tryEmit("Sleep Timer finished — playback paused")
        }
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        playbackController.setPlayerVolume(1.0f)
        _sleepTimerState.value = SleepTimerState()
        _snackbarEvents.tryEmit("Sleep Timer cancelled")
    }

    fun onAppBackgrounded() {
        if (!userSettings.value.backgroundPlaybackEnabled) {
            playbackController.pauseIfPlaying()
            _watchState.update {
                it.copy(
                    pauseMainPlayerNonce = it.pauseMainPlayerNonce + 1L,
                    autoPlayRequestNonce = 0L
                )
            }
        }
    }

    fun onAppExiting() {
        if (!userSettings.value.backgroundPlaybackEnabled) {
            playbackController.stopAndClear()
            _watchState.update {
                it.copy(
                    pauseMainPlayerNonce = it.pauseMainPlayerNonce + 1L,
                    autoPlayRequestNonce = 0L
                )
            }
        }
    }

    private suspend fun buildFullBackupJsonFromDatabase(
        permanentVideoRefs: Map<String, PermanentMediaRef> = emptyMap(),
        permanentAudioRefs: Map<String, PermanentMediaRef> = emptyMap()
    ): String {
        val mediaById = linkedMapOf<String, MediaClipBackup>()
        repository.getAllMediaSnapshot().forEach { entity ->
            mediaById[entity.id] = entity.toBackupRecord(
                permanentVideo = permanentVideoRefs[entity.id],
                permanentAudio = permanentAudioRefs[entity.id]
            )
        }
        cachedClips.value.forEach { cached ->
            if (cached.clip.id !in mediaById) {
                mediaById[cached.clip.id] = cached.clip.toBackupRecord()
            }
        }
        val allFolders = repository.getAllFoldersSnapshot()
        val folderNameById = allFolders.associate { it.id to it.name }
        val folderBackups = allFolders.map { folder ->
            val refs = repository.getFolderCrossRefs(folder.id)
            FolderBackup(
                name = folder.name,
                description = folder.description,
                iconKey = folder.iconKey,
                mediaIds = refs.map { it.mediaId },
                trackRefs = refs.map { ref ->
                    val record = mediaById[ref.mediaId]
                    ContainerTrackTarget(
                        mediaId = ref.mediaId,
                        title = record?.title.orEmpty(),
                        channelName = record?.channelName.orEmpty(),
                        sourceUrl = record?.sourceUrl.orEmpty(),
                        youtubeVideoId = record?.youtubeVideoId
                            ?: extractCanonicalYouTubeId(mediaId = ref.mediaId, sourceUrl = record?.sourceUrl)
                    )
                }
            )
        }
        val playlistBackups = repository.getAllPlaylistsSnapshot().map { playlist ->
            val refs = repository.getPlaylistCrossRefs(playlist.id)
            PlaylistBackup(
                name = playlist.name,
                description = playlist.description,
                folderName = playlist.folderId?.let { folderNameById[it] },
                mediaIds = refs.map { it.mediaId },
                trackRefs = refs.map { ref ->
                    val record = mediaById[ref.mediaId]
                    ContainerTrackTarget(
                        mediaId = ref.mediaId,
                        title = record?.title.orEmpty(),
                        channelName = record?.channelName.orEmpty(),
                        sourceUrl = record?.sourceUrl.orEmpty(),
                        youtubeVideoId = record?.youtubeVideoId
                            ?: extractCanonicalYouTubeId(mediaId = ref.mediaId, sourceUrl = record?.sourceUrl)
                    )
                }
            )
        }
        return encodeBackupObject(
            clips = mediaById.values.toList(),
            folders = folderBackups,
            playlists = playlistBackups
        )
    }

    private fun encodeBackupObject(
        clips: List<MediaClipBackup>,
        folders: List<FolderBackup>,
        playlists: List<PlaylistBackup>
    ): String {
        val settings = userSettings.value
        val cookieHeader = feedService.getYouTubeCookieHeader()
        val backup = AppSettingsBackup(
            themePreference = settings.themePreference.name,
            audioQualityKbps = settings.audioQualityKbps,
            autoExtractAudioOnDownload = settings.autoExtractAudioOnDownload,
            audioAnimationMode = settings.audioAnimationMode.name,
            backgroundPlaybackEnabled = settings.backgroundPlaybackEnabled,
            keepScreenAwakeDuringPlayback = settings.keepScreenAwakeDuringPlayback,
            audioVisualizerStyle = settings.audioVisualizerStyle,
            vinylTurntableTheme = settings.vinylTurntableTheme,
            sleepTimerFadeOut = settings.sleepTimerFadeOut,
            defaultStorageDestination = settings.defaultStorageDestination.id,
            askStorageLocationBeforeDownload = settings.askStorageLocationBeforeDownload,
            equalizerEnabled = settings.equalizerEnabled,
            equalizerPreset = settings.equalizerPreset,
            equalizerBands = settings.equalizerBands,
            bassBoostStrength = settings.bassBoostStrength,
            virtualizerStrength = settings.virtualizerStrength,
            crossfadeSeconds = settings.crossfadeSeconds,
            loudnessNormalizationEnabled = settings.loudnessNormalizationEnabled,
            maxCacheSizeGb = settings.maxCacheSizeGb,
            cacheAutoCleanupDays = settings.cacheAutoCleanupDays,
            removeFromCacheAfterDownload = settings.removeFromCacheAfterDownload,
            smartStoragePolicyEnabled = settings.smartStoragePolicyEnabled,
            customMirrors = settings.customMirrors,
            githubUpdateRepo = settings.githubUpdateRepo,
            recentSearches = settings.recentSearches,
            youtubeCookieHeader = cookieHeader,
            clips = clips,
            folders = folders,
            playlists = playlists
        )
        return kotlinx.serialization.json.Json { prettyPrint = true }.encodeToString(backup)
    }

    private suspend fun exportAllDownloadedClipsToPermanentStorage(
        appContext: Application,
        targetTreeUri: Uri? = null
    ): Pair<Map<String, PermanentMediaRef>, Map<String, PermanentMediaRef>> {
        val videoRefs = linkedMapOf<String, PermanentMediaRef>()
        val audioRefs = linkedMapOf<String, PermanentMediaRef>()
        val allItems = repository.getAllMediaSnapshot()
        val mediaWithFiles = allItems.filter { item ->
            val hasVid = item.localVideoPath?.let { File(it).let { f -> f.exists() && f.length() > 0L } } == true
            val hasAud = item.localAudioPath?.let { File(it).let { f -> f.exists() && f.length() > 0L } } == true
            hasVid || hasAud
        }
        val total = mediaWithFiles.size
        mediaWithFiles.forEachIndexed { index, item ->
            _backupStatusText.value = "Saving clip ${index + 1}/$total to permanent storage..."
            val videoFile = item.localVideoPath?.let(::File)?.takeIf { it.exists() && it.length() > 0L }
            val audioFile = item.localAudioPath?.let(::File)?.takeIf { it.exists() && it.length() > 0L }

            var videoRef: PermanentMediaRef? = null
            var audioRef: PermanentMediaRef? = null

            if (videoFile != null) {
                val ext = videoFile.extension.lowercase().ifBlank { "mp4" }
                val fileName = buildPermanentBackupFileName(item.title, item.id, ext)
                videoRef = if (targetTreeUri != null) {
                    MediaExportHelper.copyPermanentMediaToTreeUri(
                        context = appContext,
                        treeUri = targetTreeUri,
                        sourcePath = videoFile.absolutePath,
                        targetFileName = fileName,
                        isAudio = false
                    ).getOrNull()
                } else null
                val mediaStoreRef = MediaExportHelper.ensureVideoInPermanentStorage(
                    context = appContext,
                    sourceVideoPath = videoFile.absolutePath,
                    displayTitle = item.title,
                    mediaId = item.id,
                    artist = item.channelName,
                    sourcePlatform = item.platformName
                ).getOrNull()
                val chosen = videoRef ?: mediaStoreRef
                if (chosen != null) {
                    videoRefs[item.id] = chosen
                }
            }

            if (audioFile != null) {
                val ext = audioFile.extension.lowercase().ifBlank { "mp3" }
                val fileName = buildPermanentBackupFileName(item.title, item.id, ext)
                audioRef = if (targetTreeUri != null) {
                    MediaExportHelper.copyPermanentMediaToTreeUri(
                        context = appContext,
                        treeUri = targetTreeUri,
                        sourcePath = audioFile.absolutePath,
                        targetFileName = fileName,
                        isAudio = true
                    ).getOrNull()
                } else null
                val mediaStoreRef = MediaExportHelper.ensureAudioInPermanentStorage(
                    context = appContext,
                    sourceAudioPath = audioFile.absolutePath,
                    displayTitle = item.title,
                    mediaId = item.id,
                    isMp3Cut = item.id.startsWith("cut_"),
                    artist = item.channelName,
                    sourcePlatform = item.platformName
                ).getOrNull()
                val chosen = audioRef ?: mediaStoreRef
                if (chosen != null) {
                    audioRefs[item.id] = chosen
                }
            }

            val labelParts = listOfNotNull(videoRefs[item.id]?.relativePath, audioRefs[item.id]?.relativePath)
            if (labelParts.isNotEmpty()) {
                repository.updateMediaSavedLocationLabel(item.id, labelParts.joinToString(" • "))
            }
        }
        return videoRefs to audioRefs
    }

    fun saveAppSettingsBackupToUri(uri: Uri) {
        if (_isBackupBusy.value) return
        viewModelScope.launch(Dispatchers.IO) {
            _isBackupBusy.value = true
            _backupStatusText.value = "Preparing permanent media backup..."
            runCatching {
                val appContext = getApplication<Application>()
                val (videoRefs, audioRefs) = exportAllDownloadedClipsToPermanentStorage(appContext, targetTreeUri = null)
                _backupStatusText.value = "Writing backup file..."
                val json = buildFullBackupJsonFromDatabase(videoRefs, audioRefs)
                appContext.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                } ?: error("Unable to open backup file for writing")
                videoRefs.size to audioRefs.size
            }.onSuccess { (videoCount, audioCount) ->
                val mediaSummary = buildList {
                    if (videoCount > 0) add("$videoCount video${if (videoCount == 1) "" else "s"}")
                    if (audioCount > 0) add("$audioCount audio")
                }.joinToString(" & ")
                if (mediaSummary.isNotEmpty()) {
                    _snackbarEvents.tryEmit("Backup saved + $mediaSummary stored permanently in OfflineVideoTube folders")
                } else {
                    _snackbarEvents.tryEmit("Saved full backup (settings, clip URLs & playlists) to file")
                }
            }.onFailure { err ->
                AppErrorLogger.recordError(
                    category = AppErrorCategory.BACKUP,
                    title = "Backup export failed",
                    error = err,
                    contextDetails = "Target URI: $uri"
                )
                _snackbarEvents.tryEmit("Failed to save backup file: ${err.localizedMessage}")
            }
            _backupStatusText.value = null
            _isBackupBusy.value = false
        }
    }

    fun saveFullBackupWithMediaToFolder(treeUri: Uri) {
        if (_isBackupBusy.value) return
        viewModelScope.launch(Dispatchers.IO) {
            _isBackupBusy.value = true
            _backupStatusText.value = "Preparing backup folder..."
            runCatching {
                val appContext = getApplication<Application>()
                runCatching {
                    appContext.contentResolver.takePersistableUriPermission(
                        treeUri,
                        android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    )
                }
                backupStateStore.setSavedBackupTreeUri(treeUri.toString())
                val (videoRefs, audioRefs) = exportAllDownloadedClipsToPermanentStorage(appContext, targetTreeUri = treeUri)
                _backupStatusText.value = "Writing backup JSON to folder..."
                val json = buildFullBackupJsonFromDatabase(videoRefs, audioRefs)
                val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmm", java.util.Locale.US).format(java.util.Date())
                val fileName = "OfflineVideoTube_Backup_$stamp.json"
                MediaExportHelper.writeTextToTreeUri(
                    context = appContext,
                    treeUri = treeUri,
                    fileName = fileName,
                    mimeType = "application/json",
                    text = json
                ).getOrThrow()
                Triple(fileName, videoRefs.size, audioRefs.size)
            }.onSuccess { (fileName, videoCount, audioCount) ->
                _snackbarEvents.tryEmit(
                    "Saved $fileName + $videoCount video & $audioCount audio files to permanent folder"
                )
            }.onFailure { err ->
                AppErrorLogger.recordError(
                    category = AppErrorCategory.BACKUP,
                    title = "Folder backup export failed",
                    error = err,
                    contextDetails = "Target folder URI: $treeUri"
                )
                _snackbarEvents.tryEmit("Failed to save backup folder: ${err.localizedMessage}")
            }
            _backupStatusText.value = null
            _isBackupBusy.value = false
        }
    }

    fun setGithubUpdateRepo(rawInput: String) {
        viewModelScope.launch {
            val trimmed = rawInput.trim()
            if (trimmed.isEmpty()) {
                prefsRepository.setGithubUpdateRepo("")
                _snackbarEvents.tryEmit("GitHub update repository cleared")
                return@launch
            }
            val normalized = normalizeGitHubRepoSlug(trimmed)
            if (normalized == null) {
                _snackbarEvents.tryEmit("Enter a valid GitHub repo (owner/repo or URL)")
                return@launch
            }
            prefsRepository.setGithubUpdateRepo(normalized)
            _snackbarEvents.tryEmit("Saved update repository: $normalized")
        }
    }

    fun checkForGitHubUpdate(repoOverride: String? = null) {
        val raw = (repoOverride ?: userSettings.value.githubUpdateRepo).trim()
        val normalized = normalizeGitHubRepoSlug(raw)
        if (normalized == null) {
            _appUpdateState.value = AppUpdateState.Error(
                "Enter a valid GitHub repository (for example: owner/repo or https://github.com/owner/repo)."
            )
            return
        }
        viewModelScope.launch {
            if (normalized != userSettings.value.githubUpdateRepo) {
                prefsRepository.setGithubUpdateRepo(normalized)
            }
            _appUpdateState.value = AppUpdateState.Checking
            AppUpdateManager.checkGitHubLatestRelease(normalized)
                .onSuccess { release ->
                    val cmp = compareVersionNames(release.versionName, BuildConfig.VERSION_NAME)
                    _appUpdateState.value = if (cmp > 0) {
                        AppUpdateState.UpdateAvailable(release)
                    } else {
                        AppUpdateState.UpToDate(
                            currentVersion = BuildConfig.VERSION_NAME,
                            checkedTag = release.tagName
                        )
                    }
                }
                .onFailure { err ->
                    AppErrorLogger.recordError(
                        category = AppErrorCategory.UPDATE,
                        title = "GitHub release update check failed",
                        error = err,
                        contextDetails = "Repo: $normalized | CurrentVersion: ${BuildConfig.VERSION_NAME}"
                    )
                    _appUpdateState.value = AppUpdateState.Error(
                        message = err.localizedMessage ?: "Failed to check GitHub Releases",
                        releaseUrl = "https://github.com/$normalized/releases"
                    )
                }
        }
    }

    fun downloadGitHubUpdate(release: GitHubReleaseInfo) {
        apkDownloadJob?.cancel()
        apkDownloadJob = viewModelScope.launch {
            val appContext = getApplication<Application>()
            _appUpdateState.value = AppUpdateState.Downloading(
                fileName = release.apkName,
                downloadedBytes = 0L,
                totalBytes = release.apkSizeBytes,
                progressPercent = 0,
                releaseUrl = release.htmlUrl
            )
            AppUpdateManager.downloadApkWithProgress(
                context = appContext,
                downloadUrl = release.apkDownloadUrl,
                fileName = release.apkName,
                expectedSha256 = release.apkSha256,
                onProgress = { downloaded, total, percent ->
                    _appUpdateState.value = AppUpdateState.Downloading(
                        fileName = release.apkName,
                        downloadedBytes = downloaded,
                        totalBytes = total,
                        progressPercent = percent,
                        releaseUrl = release.htmlUrl
                    )
                }
            ).onSuccess { (apkFile, digestVerified) ->
                val inspection = AppUpdateManager.inspectApkFile(
                    context = appContext,
                    apkFile = apkFile,
                    sourceLabel = "GitHub Release (${release.tagName})"
                )
                _localApkUpdates.update { existing ->
                    listOf(inspection) + existing.filterNot { it.filePath == inspection.filePath }
                }
                _appUpdateState.value = AppUpdateState.ReadyToInstall(
                    inspection = inspection,
                    releaseUrl = release.htmlUrl,
                    digestVerified = digestVerified
                )
                val msg = if (digestVerified == false) {
                    AppErrorLogger.recordMessage(
                        category = AppErrorCategory.UPDATE,
                        title = "Update APK SHA-256 mismatch",
                        message = "Downloaded APK SHA-256 did not match GitHub release metadata.",
                        contextDetails = "Tag: ${release.tagName} | File: ${release.apkName} | ExpectedSha256: ${release.apkSha256}"
                    )
                    "Warning: APK SHA-256 did not match GitHub release metadata"
                } else {
                    "Update APK downloaded and saved to Downloads/OfflineVideoTube"
                }
                _snackbarEvents.tryEmit(msg)
            }.onFailure { err ->
                if (err is kotlinx.coroutines.CancellationException) {
                    _appUpdateState.value = AppUpdateState.Idle
                    return@onFailure
                }
                AppErrorLogger.recordError(
                    category = AppErrorCategory.UPDATE,
                    title = "Update APK download failed",
                    error = err,
                    contextDetails = "Tag: ${release.tagName} | Url: ${release.apkDownloadUrl} | File: ${release.apkName}"
                )
                _appUpdateState.value = AppUpdateState.Error(
                    message = err.localizedMessage ?: "APK download failed",
                    releaseUrl = release.htmlUrl
                )
            }
        }
    }

    fun cancelApkDownload() {
        apkDownloadJob?.cancel()
        apkDownloadJob = null
        _appUpdateState.value = AppUpdateState.Idle
        _snackbarEvents.tryEmit("APK download cancelled")
    }

    fun scanLocalApkUpdates() {
        viewModelScope.launch {
            val appContext = getApplication<Application>()
            val found = AppUpdateManager.scanInternalAndDownloadsApks(appContext)
            _localApkUpdates.value = found
            _snackbarEvents.tryEmit(
                if (found.isEmpty()) {
                    "No compatible APK files found in Downloads or app updates folder"
                } else {
                    "Found ${found.size} APK file${if (found.size == 1) "" else "s"} ready to inspect"
                }
            )
        }
    }

    fun importApkFromDeviceUri(uri: Uri) {
        viewModelScope.launch {
            val appContext = getApplication<Application>()
            val displayName = runCatching {
                appContext.contentResolver.query(
                    uri,
                    arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
            }.getOrNull()

            AppUpdateManager.copyApkUriToInternalUpdates(appContext, uri, displayName)
                .onSuccess { copiedFile ->
                    val inspection = AppUpdateManager.inspectApkFile(
                        context = appContext,
                        apkFile = copiedFile,
                        sourceLabel = "Selected from storage"
                    )
                    _localApkUpdates.update { existing ->
                        listOf(inspection) + existing.filterNot { it.filePath == inspection.filePath }
                    }
                    _appUpdateState.value = AppUpdateState.ReadyToInstall(inspection = inspection)
                    val verdict = when {
                        !inspection.matchesAppPackage -> "Warning: selected APK has a different package ID"
                        inspection.signatureMatchesInstalled == false -> "Warning: signing key differs — back up before reinstalling"
                        inspection.isNewerThanInstalled -> "Update v${inspection.versionName ?: "?"} is ready to install"
                        else -> "APK inspected and ready"
                    }
                    _snackbarEvents.tryEmit(verdict)
                }
                .onFailure { err ->
                    AppErrorLogger.recordError(
                        category = AppErrorCategory.UPDATE,
                        title = "APK import from device storage failed",
                        error = err,
                        contextDetails = "Uri: $uri | DisplayName: ${displayName ?: "unknown"}"
                    )
                    _appUpdateState.value = AppUpdateState.Error(
                        err.localizedMessage ?: "Failed to read selected APK file"
                    )
                }
        }
    }

    fun installReadyApk(apkFilePath: String, fallbackReleaseUrl: String? = null) {
        val appContext = getApplication<Application>()
        val file = File(apkFilePath)
        if (!file.exists() || file.length() <= 0L) {
            AppErrorLogger.recordMessage(
                category = AppErrorCategory.UPDATE,
                title = "APK file missing before install",
                message = "Selected APK file does not exist or is empty.",
                contextDetails = "File: ${file.absolutePath}"
            )
            _snackbarEvents.tryEmit("APK file is missing. Download or pick it again.")
            return
        }
        val launched = runCatching {
            val intent = AppUpdateManager.buildInstallIntent(appContext, file)
            appContext.startActivity(intent)
        }.onFailure { err ->
            AppErrorLogger.recordError(
                category = AppErrorCategory.UPDATE,
                title = "APK installer handoff failed",
                error = err,
                contextDetails = "File: ${file.absolutePath}"
            )
        }.isSuccess
        if (!launched) {
            val openedBrowser = !fallbackReleaseUrl.isNullOrBlank() &&
                AppUpdateManager.openExternalUrl(appContext, fallbackReleaseUrl)
            _snackbarEvents.tryEmit(
                if (openedBrowser) {
                    "Opened release page in browser to install manually"
                } else {
                    "Open Downloads/OfflineVideoTube in your Files app to install the APK"
                }
            )
        }
    }

    fun openUpdateReleasePage(url: String) {
        val opened = AppUpdateManager.openExternalUrl(getApplication(), url)
        if (!opened) {
            _snackbarEvents.tryEmit("Could not open release page URL")
        }
    }

    fun dismissUpdateStatus() {
        _appUpdateState.value = AppUpdateState.Idle
    }

    fun importAppSettingsBackupFromUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val content = runCatching {
                getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
                    input.bufferedReader(Charsets.UTF_8).readText()
                }
            }.onFailure { err ->
                AppErrorLogger.recordError(
                    category = AppErrorCategory.BACKUP,
                    title = "Backup file read failed",
                    error = err,
                    contextDetails = "Source URI: $uri"
                )
            }.getOrNull()
            if (content.isNullOrBlank()) {
                _snackbarEvents.tryEmit("Selected backup file is empty or unreadable")
                return@launch
            }
            val ok = importAppSettingsJson(content, emitSuccessSnackbar = true)
            if (!ok) {
                AppErrorLogger.recordMessage(
                    category = AppErrorCategory.BACKUP,
                    title = "Invalid backup format",
                    message = "Backup JSON could not be parsed",
                    contextDetails = "Source URI: $uri\nLength: ${content.length} chars"
                )
                _snackbarEvents.tryEmit("Invalid backup file format")
            }
        }
    }

    fun importAppSettingsJson(jsonString: String, emitSuccessSnackbar: Boolean = false): Boolean {
        val backup = runCatching {
            kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
                .decodeFromString<AppSettingsBackup>(jsonString)
        }.getOrNull() ?: return false

        viewModelScope.launch {
            runCatching {
                runCatching { ThemePreference.valueOf(backup.themePreference) }.getOrNull()?.let {
                    setThemePreference(it)
                }
                setAudioQualityKbps(backup.audioQualityKbps)
                setAutoExtractAudio(backup.autoExtractAudioOnDownload)
                runCatching { AudioAnimationMode.valueOf(backup.audioAnimationMode) }.getOrNull()?.let {
                    setAudioAnimationMode(it)
                }
                setAudioVisualizerStyle(backup.audioVisualizerStyle)
                setVinylTurntableTheme(backup.vinylTurntableTheme)
                setBackgroundPlaybackEnabled(backup.backgroundPlaybackEnabled)
                setKeepScreenAwakeDuringPlayback(backup.keepScreenAwakeDuringPlayback)
                setSleepTimerFadeOut(backup.sleepTimerFadeOut)
                setDefaultStorageDestination(StorageDestination.fromId(backup.defaultStorageDestination))
                setAskStorageLocationBeforeDownload(backup.askStorageLocationBeforeDownload)
                prefsRepository.setEqualizerEnabled(backup.equalizerEnabled)
                prefsRepository.setEqualizerPreset(backup.equalizerPreset)
                prefsRepository.setEqualizerBands(backup.equalizerBands)
                prefsRepository.setBassBoostStrength(backup.bassBoostStrength)
                prefsRepository.setVirtualizerStrength(backup.virtualizerStrength)
                setCrossfadeSeconds(backup.crossfadeSeconds)
                setLoudnessNormalizationEnabled(backup.loudnessNormalizationEnabled)
                prefsRepository.setMaxCacheSizeGb(backup.maxCacheSizeGb)
                prefsRepository.setCacheAutoCleanupDays(backup.cacheAutoCleanupDays)
                prefsRepository.setRemoveFromCacheAfterDownload(backup.removeFromCacheAfterDownload)
                prefsRepository.setSmartStoragePolicyEnabled(backup.smartStoragePolicyEnabled)
                if (backup.customMirrors.isNotEmpty()) {
                    var mergedMirrors = userSettings.value.customMirrors
                    backup.customMirrors.forEach { mirror ->
                        mergeCustomMirror(mergedMirrors, mirror.origin, mirror.kind)?.let {
                            mergedMirrors = it
                        }
                    }
                    feedService.setCustomMirrors(mergedMirrors)
                    prefsRepository.setCustomMirrors(mergedMirrors)
                }
                normalizeGitHubRepoSlug(backup.githubUpdateRepo)?.let { normalizedRepo ->
                    prefsRepository.setGithubUpdateRepo(normalizedRepo)
                }
                backup.recentSearches.reversed().forEach { prefsRepository.addRecentSearch(it) }

                if (!backup.youtubeCookieHeader.isNullOrBlank()) {
                    val manager = android.webkit.CookieManager.getInstance()
                    manager.setAcceptCookie(true)
                    backup.youtubeCookieHeader.split(";").forEach { cookiePart ->
                        manager.setCookie("https://www.youtube.com", cookiePart.trim())
                        manager.setCookie("https://m.youtube.com", cookiePart.trim())
                        manager.setCookie("https://youtube.com", cookiePart.trim())
                    }
                    manager.flush()
                    refreshYouTubeSignInStatus()
                }

                val backupClipById = backup.clips.associateBy { it.id }
                fun mergeOrderedTargets(
                    trackRefs: List<ContainerTrackTarget>,
                    mediaIds: List<String>
                ): List<ContainerTrackTarget> {
                    val merged = linkedMapOf<String, ContainerTrackTarget>()
                    trackRefs.forEach { target ->
                        if (target.mediaId.isNotBlank()) {
                            val clip = backupClipById[target.mediaId]
                            val ytId = extractCanonicalYouTubeId(
                                youtubeVideoId = target.youtubeVideoId ?: clip?.youtubeVideoId,
                                mediaId = target.mediaId,
                                sourceUrl = target.sourceUrl.ifBlank { clip?.sourceUrl }
                            )
                            val fallbackUrl = target.sourceUrl
                                .ifBlank { clip?.sourceUrl.orEmpty() }
                                .ifBlank { ytId?.let { "https://www.youtube.com/watch?v=$it" }.orEmpty() }
                            merged[target.mediaId] = target.copy(
                                title = target.title.ifBlank { clip?.title.orEmpty() },
                                channelName = target.channelName.ifBlank { clip?.channelName.orEmpty() },
                                sourceUrl = fallbackUrl,
                                youtubeVideoId = ytId
                            )
                        }
                    }
                    mediaIds.forEach { id ->
                        if (id.isNotBlank() && id !in merged) {
                            val clip = backupClipById[id]
                            val ytId = extractCanonicalYouTubeId(
                                youtubeVideoId = clip?.youtubeVideoId,
                                mediaId = id,
                                sourceUrl = clip?.sourceUrl
                            )
                            val fallbackUrl = clip?.sourceUrl.orEmpty().ifBlank {
                                ytId?.let { "https://www.youtube.com/watch?v=$it" }.orEmpty()
                            }
                            merged[id] = ContainerTrackTarget(
                                mediaId = id,
                                title = clip?.title.orEmpty(),
                                channelName = clip?.channelName.orEmpty(),
                                sourceUrl = fallbackUrl,
                                youtubeVideoId = ytId
                            )
                        }
                    }
                    return merged.values.toList()
                }

                val restoredStats = if (
                    backup.clips.isNotEmpty() ||
                    backup.folders.isNotEmpty() ||
                    backup.playlists.isNotEmpty()
                ) {
                    val clipEntities = backup.clips.map { it.toEntity() }
                    val folderSpecs = backup.folders.map { folder ->
                        RestoredFolderRestoreSpec(
                            folder = FolderEntity(
                                name = folder.name,
                                description = folder.description,
                                iconKey = folder.iconKey
                            ),
                            orderedTargets = mergeOrderedTargets(folder.trackRefs, folder.mediaIds)
                        )
                    }
                    val playlistSpecs = backup.playlists.map { playlist ->
                        RestoredPlaylistRestoreSpec(
                            playlist = PlaylistEntity(
                                name = playlist.name,
                                description = playlist.description
                            ),
                            parentFolderName = playlist.folderName,
                            orderedTargets = mergeOrderedTargets(playlist.trackRefs, playlist.mediaIds)
                        )
                    }
                    repository.restoreLibraryFromBackupWithTargets(clipEntities, folderSpecs, playlistSpecs)
                } else {
                    Triple(0, 0, 0)
                }

                // Persist permanent file hints & previously-downloaded flags from the backup
                val backupHints = backup.clips.map { clip ->
                    BackupPermanentMediaHint(
                        mediaId = clip.id,
                        title = clip.title,
                        youtubeVideoId = extractCanonicalYouTubeId(clip.youtubeVideoId, clip.id, clip.sourceUrl),
                        videoFileName = clip.permanentVideoFileName,
                        audioFileName = clip.permanentAudioFileName,
                        videoUri = clip.permanentVideoUri,
                        audioUri = clip.permanentAudioUri,
                        savedLocationLabel = clip.savedLocationLabel
                    )
                }
                val prevDownloadedFromBackup = backup.clips
                    .filter {
                        it.wasPreviouslyDownloaded ||
                            it.downloadStatus == DownloadStatus.COMPLETED.name ||
                            !it.permanentVideoFileName.isNullOrBlank() ||
                            !it.permanentAudioFileName.isNullOrBlank()
                    }
                    .map { it.id }
                backupStateStore.mergeBackupHints(backupHints)
                if (prevDownloadedFromBackup.isNotEmpty()) {
                    backupStateStore.addPreviouslyDownloadedIds(prevDownloadedFromBackup)
                    _previouslyDownloadedBackupIds.value = backupStateStore.getPreviouslyDownloadedIds()
                }

                // Auto-scan device OfflineVideoTube folders, direct permanent URIs, and saved SAF backup folder
                val appContext = getApplication<Application>()
                val discovered = collectAllAccessiblePermanentMedia(appContext).toMutableList()
                val existingUris = discovered.mapNotNull { it.contentUri?.toString() }.toMutableSet()
                backup.clips.forEach { clip ->
                    listOf(
                        Triple(clip.permanentVideoUri, clip.permanentVideoFileName, false),
                        Triple(clip.permanentAudioUri, clip.permanentAudioFileName, true)
                    ).forEach { (uriStr, fileName, isAudio) ->
                        if (!uriStr.isNullOrBlank() && uriStr !in existingUris && MediaExportHelper.isUriReadable(appContext, uriStr)) {
                            val name = fileName?.takeIf { it.isNotBlank() }
                                ?: buildPermanentBackupFileName(clip.title, clip.id, if (isAudio) "mp3" else "mp4")
                            val ext = name.substringAfterLast('.', if (isAudio) "mp3" else "mp4").lowercase()
                            discovered.add(
                                DiscoveredOfflineMedia(
                                    displayName = name,
                                    extension = ext,
                                    isAudio = isAudio,
                                    sizeBytes = maxOf(clip.downloadedBytes, 1L),
                                    locationLabel = clip.savedLocationLabel ?: "Permanent Backup/$name",
                                    contentUri = Uri.parse(uriStr)
                                )
                            )
                            existingUris.add(uriStr)
                        }
                    }
                }
                val (relinkedCount, importedCount) = repository.relinkBackupClipsFromPermanentStorage(
                    hints = backupStateStore.getSavedBackupHints(),
                    discovered = discovered
                )
                repository.reconcileAllRestoredContainerLinks()

                // Collect missing remote clips from backup.clips AND from playlist/folder track targets
                val allSnapshot = repository.getAllMediaSnapshot()
                val latestById = allSnapshot.associateBy { it.id }
                val offlineYtIds = allSnapshot
                    .filter { it.hasValidLocalMedia() }
                    .mapNotNull { extractCanonicalYouTubeId(it.youtubeVideoId, it.id, it.sourceUrl) }
                    .toSet()
                val offlineLooseTitles = allSnapshot
                    .filter { it.hasValidLocalMedia() }
                    .map { normalizeLooseSongTitleKey(it.title) }
                    .filter { it.length >= 4 }
                    .toSet()

                val candidateBackupClips = linkedMapOf<String, MediaClipBackup>()
                backup.clips.forEach { clip ->
                    if (clip.id.isNotBlank()) candidateBackupClips[clip.id] = clip
                }
                (backup.playlists.flatMap { it.trackRefs } + backup.folders.flatMap { it.trackRefs }).forEach { target ->
                    if (target.mediaId.isNotBlank() && target.mediaId !in candidateBackupClips) {
                        val ytId = extractCanonicalYouTubeId(target.youtubeVideoId, target.mediaId, target.sourceUrl)
                        val url = target.sourceUrl.ifBlank {
                            ytId?.let { "https://www.youtube.com/watch?v=$it" }.orEmpty()
                        }
                        if (!ytId.isNullOrBlank() || url.startsWith("http", ignoreCase = true)) {
                            candidateBackupClips[target.mediaId] = MediaClipBackup(
                                id = target.mediaId,
                                title = target.title.ifBlank { ytId?.let { "YouTube Video ($it)" } ?: target.mediaId },
                                channelName = target.channelName.ifBlank { "YouTube" },
                                sourceUrl = url,
                                platformName = if (!ytId.isNullOrBlank()) "YouTube" else "Clip",
                                youtubeVideoId = ytId,
                                thumbnailUrl = ytId?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }
                            )
                        }
                    }
                }

                val missingDownloadableClips = candidateBackupClips.values.mapNotNull { clip ->
                    if (clip.id.startsWith("local_") || clip.id.startsWith("cut_")) return@mapNotNull null
                    val current = latestById[clip.id]
                    if (current?.hasValidLocalMedia() == true) return@mapNotNull null
                    val ytId = extractCanonicalYouTubeId(clip.youtubeVideoId, clip.id, clip.sourceUrl)
                    if (ytId != null && ytId in offlineYtIds) return@mapNotNull null
                    val looseTitle = normalizeLooseSongTitleKey(clip.title)
                    if (looseTitle.length >= 4 && looseTitle in offlineLooseTitles) return@mapNotNull null
                    val resolvedUrl = clip.sourceUrl.ifBlank {
                        ytId?.let { "https://www.youtube.com/watch?v=$it" }.orEmpty()
                    }
                    if (resolvedUrl.isBlank()) return@mapNotNull null
                    YouTubeFeedClip(
                        id = clip.id,
                        title = clip.title.ifBlank { ytId?.let { "YouTube Video ($it)" } ?: clip.id },
                        channelName = clip.channelName,
                        sourceUrl = resolvedUrl,
                        directStreamUrl = if (ytId.isNullOrBlank()) clip.directStreamUrl else null,
                        embedUrl = clip.embedUrl,
                        platformName = clip.platformName,
                        youtubeVideoId = ytId,
                        thumbnailUrl = clip.thumbnailUrl ?: ytId?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" },
                        durationSeconds = clip.durationSeconds,
                        isDirectDownloadable = !clip.directStreamUrl.isNullOrBlank()
                    )
                }
                _pendingRestoredClipsToDownload.value = missingDownloadableClips

                if (emitSuccessSnackbar) {
                    val (clipsAdded, foldersAdded, playlistsAdded) = restoredStats
                    val summary = buildList {
                        if (relinkedCount > 0) add("$relinkedCount loaded from permanent storage (already downloaded)")
                        if (importedCount > 0) add("$importedCount imported")
                        if (clipsAdded > 0) add("$clipsAdded clip records")
                        if (playlistsAdded > 0) add("$playlistsAdded playlists")
                        if (foldersAdded > 0) add("$foldersAdded folders")
                    }
                    if (summary.isNotEmpty()) {
                        _snackbarEvents.tryEmit("Restored ${summary.joinToString(", ")}")
                    } else {
                        _snackbarEvents.tryEmit("Restored settings & profile from backup file")
                    }
                }
            }.onFailure { err ->
                AppErrorLogger.recordError(
                    category = AppErrorCategory.BACKUP,
                    title = "Backup restore failed",
                    error = err
                )
                _snackbarEvents.tryEmit("Backup restore failed: ${err.localizedMessage ?: "invalid backup"}")
            }
        }
        return true
    }

    override fun onCleared() {
        super.onCleared()
        smartHearMonitorJob?.cancel()
        smartHearAnalysisJob?.cancel()
        smartHearRecorder.cancel()
        retryQueueManager.unregister()
        sleepTimerJob?.cancel()
        playbackController.release()
    }
}

private fun MediaItemEntity.toBackupRecord(
    permanentVideo: PermanentMediaRef? = null,
    permanentAudio: PermanentMediaRef? = null
): MediaClipBackup {
    val resolvedYtId = extractCanonicalYouTubeId(youtubeVideoId, id, sourceUrl)
    val resolvedSourceUrl = sourceUrl.ifBlank {
        resolvedYtId?.let { "https://www.youtube.com/watch?v=$it" }.orEmpty()
    }
    val hasLocalVideo = !localVideoPath.isNullOrBlank() && File(localVideoPath).let { it.exists() && it.length() > 0L }
    val hasLocalAudio = !localAudioPath.isNullOrBlank() && File(localAudioPath).let { it.exists() && it.length() > 0L }
    val wasDownloaded = hasLocalVideo || hasLocalAudio ||
        permanentVideo != null || permanentAudio != null ||
        downloadStatus == DownloadStatus.COMPLETED
    val combinedLocationLabel = listOfNotNull(
        permanentVideo?.relativePath,
        permanentAudio?.relativePath
    ).joinToString(" • ").ifBlank { savedLocationLabel.orEmpty() }.takeIf { it.isNotBlank() }
    val fallbackVideoFileName = if (hasLocalVideo) {
        val ext = File(localVideoPath!!).extension.lowercase().ifBlank { "mp4" }
        buildPermanentBackupFileName(title, id, ext)
    } else null
    val fallbackAudioFileName = if (hasLocalAudio) {
        val ext = File(localAudioPath!!).extension.lowercase().ifBlank { "mp3" }
        buildPermanentBackupFileName(title, id, ext)
    } else null
    return MediaClipBackup(
        id = id,
        title = title,
        channelName = channelName,
        sourceUrl = resolvedSourceUrl,
        directStreamUrl = if (resolvedYtId.isNullOrBlank()) directStreamUrl else null,
        embedUrl = embedUrl,
        platformName = platformName,
        youtubeVideoId = resolvedYtId,
        thumbnailUrl = thumbnailUrl,
        durationSeconds = durationSeconds,
        watchedAt = watchedAt,
        createdAt = createdAt,
        lastPlaybackPositionMs = lastPlaybackPositionMs,
        isBookmarkedForDownload = isBookmarkedForDownload,
        wasPreviouslyDownloaded = wasDownloaded,
        downloadStatus = if (wasDownloaded) DownloadStatus.COMPLETED.name else downloadStatus.name,
        downloadType = downloadType.name,
        audioExtractionStatus = if (hasLocalAudio || permanentAudio != null) ExtractionStatus.COMPLETED.name else audioExtractionStatus.name,
        downloadedBytes = maxOf(downloadedBytes, permanentVideo?.sizeBytes ?: 0L, permanentAudio?.sizeBytes ?: 0L),
        totalBytes = maxOf(totalBytes, permanentVideo?.sizeBytes ?: 0L, permanentAudio?.sizeBytes ?: 0L),
        permanentVideoFileName = permanentVideo?.displayName ?: fallbackVideoFileName,
        permanentAudioFileName = permanentAudio?.displayName ?: fallbackAudioFileName,
        permanentVideoUri = permanentVideo?.contentUri,
        permanentAudioUri = permanentAudio?.contentUri,
        savedLocationLabel = combinedLocationLabel
    )
}

private fun YouTubeFeedClip.toBackupRecord(): MediaClipBackup {
    val resolvedYtId = extractCanonicalYouTubeId(youtubeVideoId, id, sourceUrl)
    val resolvedSourceUrl = sourceUrl.ifBlank {
        resolvedYtId?.let { "https://www.youtube.com/watch?v=$it" }.orEmpty()
    }
    return MediaClipBackup(
        id = id,
        title = title,
        channelName = channelName,
        sourceUrl = resolvedSourceUrl,
        directStreamUrl = if (resolvedYtId.isNullOrBlank()) directStreamUrl else null,
        embedUrl = embedUrl,
        platformName = platformName,
        youtubeVideoId = resolvedYtId,
        thumbnailUrl = thumbnailUrl,
        durationSeconds = durationSeconds
    )
}

private fun MediaClipBackup.toEntity(): MediaItemEntity {
    val resolvedYtId = extractCanonicalYouTubeId(youtubeVideoId, id, sourceUrl)
    val resolvedSourceUrl = sourceUrl.ifBlank {
        resolvedYtId?.let { "https://www.youtube.com/watch?v=$it" }.orEmpty()
    }
    val parsedType = runCatching { DownloadMediaType.valueOf(downloadType) }.getOrDefault(DownloadMediaType.VIDEO)
    val markedPrevious = wasPreviouslyDownloaded ||
        downloadStatus == DownloadStatus.COMPLETED.name ||
        !permanentVideoFileName.isNullOrBlank() ||
        !permanentAudioFileName.isNullOrBlank()
    val locationHint = when {
        !savedLocationLabel.isNullOrBlank() && markedPrevious ->
            "Previously downloaded • $savedLocationLabel"
        !savedLocationLabel.isNullOrBlank() -> savedLocationLabel
        !permanentVideoFileName.isNullOrBlank() ->
            "Previously downloaded • Movies/OfflineVideoTube/$permanentVideoFileName"
        !permanentAudioFileName.isNullOrBlank() ->
            "Previously downloaded • Music/OfflineVideoTube/$permanentAudioFileName"
        markedPrevious -> "Previously downloaded (backup)"
        else -> null
    }
    return MediaItemEntity(
        id = id,
        title = title,
        channelName = channelName,
        sourceUrl = resolvedSourceUrl,
        directStreamUrl = if (resolvedYtId.isNullOrBlank()) directStreamUrl else null,
        embedUrl = embedUrl,
        platformName = platformName,
        youtubeVideoId = resolvedYtId,
        thumbnailUrl = thumbnailUrl ?: resolvedYtId?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" },
        durationSeconds = durationSeconds,
        watchedAt = if (watchedAt > 0L) watchedAt else System.currentTimeMillis(),
        lastPlaybackPositionMs = lastPlaybackPositionMs,
        isBookmarkedForDownload = isBookmarkedForDownload || markedPrevious,
        downloadStatus = DownloadStatus.NONE,
        downloadType = parsedType,
        downloadedBytes = downloadedBytes,
        totalBytes = totalBytes,
        createdAt = if (createdAt > 0L) createdAt else System.currentTimeMillis(),
        savedLocationLabel = locationHint
    )
}

@kotlinx.serialization.Serializable
data class MediaClipBackup(
    val id: String,
    val title: String,
    val channelName: String = "",
    val sourceUrl: String = "",
    val directStreamUrl: String? = null,
    val embedUrl: String? = null,
    val platformName: String = "YouTube",
    val youtubeVideoId: String? = null,
    val thumbnailUrl: String? = null,
    val durationSeconds: Long = 0L,
    val watchedAt: Long = 0L,
    val createdAt: Long = 0L,
    val lastPlaybackPositionMs: Long = 0L,
    val isBookmarkedForDownload: Boolean = false,
    val wasPreviouslyDownloaded: Boolean = false,
    val downloadStatus: String = DownloadStatus.NONE.name,
    val downloadType: String = DownloadMediaType.VIDEO.name,
    val audioExtractionStatus: String = ExtractionStatus.NONE.name,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val permanentVideoFileName: String? = null,
    val permanentAudioFileName: String? = null,
    val permanentVideoUri: String? = null,
    val permanentAudioUri: String? = null,
    val savedLocationLabel: String? = null
)

@kotlinx.serialization.Serializable
data class FolderBackup(
    val name: String,
    val description: String = "",
    val iconKey: String = "folder",
    val mediaIds: List<String> = emptyList(),
    val trackRefs: List<ContainerTrackTarget> = emptyList()
)

@kotlinx.serialization.Serializable
data class PlaylistBackup(
    val name: String,
    val description: String = "",
    val folderName: String? = null,
    val mediaIds: List<String> = emptyList(),
    val trackRefs: List<ContainerTrackTarget> = emptyList()
)

@kotlinx.serialization.Serializable
data class AppSettingsBackup(
    val themePreference: String,
    val audioQualityKbps: Int,
    val autoExtractAudioOnDownload: Boolean,
    val audioAnimationMode: String,
    val backgroundPlaybackEnabled: Boolean,
    val keepScreenAwakeDuringPlayback: Boolean = true,
    val audioVisualizerStyle: String,
    val vinylTurntableTheme: String = "classic_obsidian",
    val sleepTimerFadeOut: Boolean = true,
    val defaultStorageDestination: String = "app_storage",
    val askStorageLocationBeforeDownload: Boolean = true,
    val equalizerEnabled: Boolean = false,
    val equalizerPreset: String = "Flat",
    val equalizerBands: List<Int> = listOf(0, 0, 0, 0, 0),
    val bassBoostStrength: Int = 0,
    val virtualizerStrength: Int = 0,
    val crossfadeSeconds: Int = 0,
    val loudnessNormalizationEnabled: Boolean = false,
    val maxCacheSizeGb: Int = 10,
    val cacheAutoCleanupDays: Int = 0,
    val removeFromCacheAfterDownload: Boolean = true,
    val smartStoragePolicyEnabled: Boolean = true,
    val customMirrors: List<CustomMirrorEntry> = emptyList(),
    val githubUpdateRepo: String = "",
    val recentSearches: List<String>,
    val youtubeCookieHeader: String?,
    val clips: List<MediaClipBackup> = emptyList(),
    val folders: List<FolderBackup> = emptyList(),
    val playlists: List<PlaylistBackup> = emptyList()
)
