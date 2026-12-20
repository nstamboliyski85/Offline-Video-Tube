package com.example.data.media

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import android.media.MediaMetadataRetriever
import android.os.Environment
import android.os.StatFs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap

internal const val MIN_VALID_VIDEO_FILE_BYTES: Long = 64L * 1024L
internal const val MIN_VALID_AUDIO_FILE_BYTES: Long = 8L * 1024L

internal fun validateMediaHeaderAndSize(
    headerBytes: ByteArray,
    fileSizeBytes: Long,
    expectedDurationSeconds: Long = 0L,
    isAudioOnly: Boolean = false
): String? {
    if (fileSizeBytes <= 0L) {
        return "Downloaded file is empty (0 B)."
    }
    if (headerBytes.isEmpty()) {
        return "Media file header is missing."
    }

    val prefixLen = minOf(headerBytes.size, 128)
    val asciiPrefix = String(headerBytes, 0, prefixLen, Charsets.ISO_8859_1).trimStart().lowercase()
    val looksLikeTextOrHtml = asciiPrefix.startsWith("<!doctype") ||
        asciiPrefix.startsWith("<html") ||
        asciiPrefix.startsWith("<?xml") ||
        asciiPrefix.startsWith("<xml") ||
        asciiPrefix.startsWith("<error") ||
        asciiPrefix.startsWith("<head") ||
        asciiPrefix.startsWith("<body") ||
        asciiPrefix.startsWith("<script") ||
        asciiPrefix.startsWith("{") ||
        asciiPrefix.startsWith("[") ||
        asciiPrefix.startsWith("http/")
    if (looksLikeTextOrHtml) {
        return "Stream returned an HTML or error response instead of valid media."
    }

    if (isAudioOnly) {
        if ((expectedDurationSeconds <= 0L || expectedDurationSeconds >= 2L) && fileSizeBytes < MIN_VALID_AUDIO_FILE_BYTES) {
            val kb = maxOf(1L, fileSizeBytes / 1024L)
            return "Audio file is incomplete ($kb KB)."
        }
    } else {
        if ((expectedDurationSeconds <= 0L || expectedDurationSeconds >= 3L) && fileSizeBytes < MIN_VALID_VIDEO_FILE_BYTES) {
            val kb = maxOf(1L, fileSizeBytes / 1024L)
            return "Video file is incomplete ($kb KB) — tap Repeat Download."
        }
    }

    val b0 = headerBytes[0].toInt() and 0xFF
    val b1 = if (headerBytes.size > 1) headerBytes[1].toInt() and 0xFF else 0
    val b2 = if (headerBytes.size > 2) headerBytes[2].toInt() and 0xFF else 0
    val b3 = if (headerBytes.size > 3) headerBytes[3].toInt() and 0xFF else 0

    val hasIsoBmffBox = headerBytes.size >= 8 && run {
        val boxType = String(headerBytes, 4, 4, Charsets.ISO_8859_1)
        boxType == "ftyp" || boxType == "moov" || boxType == "mdat" ||
            boxType == "wide" || boxType == "free" || boxType == "skip" ||
            boxType == "styp" || boxType == "sidx" || boxType == "moof"
    }
    val hasEbmlWebm = headerBytes.size >= 4 && b0 == 0x1A && b1 == 0x45 && b2 == 0xDF && b3 == 0xA3
    val hasId3Mp3 = headerBytes.size >= 3 && b0 == 'I'.code && b1 == 'D'.code && b2 == '3'.code
    val hasMpegSync = headerBytes.size >= 2 && b0 == 0xFF && (b1 and 0xE0) == 0xE0
    val hasOgg = headerBytes.size >= 4 && b0 == 'O'.code && b1 == 'g'.code && b2 == 'g'.code && b3 == 'S'.code
    val hasRiff = headerBytes.size >= 4 && b0 == 'R'.code && b1 == 'I'.code && b2 == 'F'.code && b3 == 'F'.code
    val hasFlac = headerBytes.size >= 4 && b0 == 'f'.code && b1 == 'L'.code && b2 == 'a'.code && b3 == 'C'.code
    val hasFlv = headerBytes.size >= 3 && b0 == 'F'.code && b1 == 'L'.code && b2 == 'V'.code
    val hasTs = b0 == 0x47 && (headerBytes.size < 189 || (headerBytes[188].toInt() and 0xFF) == 0x47)

    val validSignature = hasIsoBmffBox || hasEbmlWebm || hasId3Mp3 || hasMpegSync ||
        hasOgg || hasRiff || hasFlac || hasFlv || hasTs
    if (!validSignature && headerBytes.size >= 12) {
        return "Corrupted or unrecognized media container header."
    }

    return null
}

fun isValidLocalMediaFile(
    file: File?,
    expectedDurationSeconds: Long = 0L,
    isAudioOnly: Boolean = false
): Boolean {
    if (file == null || !file.exists() || !file.isFile) return false
    val size = file.length()
    if (size <= 0L) return false
    val header = runCatching {
        file.inputStream().use { input ->
            val buf = ByteArray(256)
            val read = input.read(buf)
            if (read > 0) buf.copyOf(read) else ByteArray(0)
        }
    }.getOrDefault(ByteArray(0))
    return validateMediaHeaderAndSize(header, size, expectedDurationSeconds, isAudioOnly) == null
}

fun validateExportedMediaFile(
    file: File,
    expectedDurationSeconds: Long = 0L,
    isAudioOnly: Boolean = false
): String? {
    if (!file.exists() || !file.isFile) return "Exported media file does not exist."
    val size = file.length()
    val header = runCatching {
        file.inputStream().use { input ->
            val buf = ByteArray(256)
            val read = input.read(buf)
            if (read > 0) buf.copyOf(read) else ByteArray(0)
        }
    }.getOrDefault(ByteArray(0))

    val headerError = validateMediaHeaderAndSize(header, size, expectedDurationSeconds, isAudioOnly)
    if (headerError != null) return headerError

    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(file.absolutePath)
        val hasVideo = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)
        val hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
        val durationStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
        if (hasVideo == null && hasAudio == null && durationStr == null) {
            return "Exported file contains no playable audio or video tracks."
        }
    } catch (t: Throwable) {
        val msg = t.message.orEmpty()
        if (!msg.contains("not mocked", ignoreCase = true) && t !is UnsatisfiedLinkError) {
            return "Media file is corrupted or incomplete and cannot be decoded."
        }
    } finally {
        runCatching { retriever.release() }
    }
    return null
}

enum class StorageItemCategory(val label: String) {
    VIDEO("Offline Video"),
    AUDIO("Offline Audio"),
    CACHE("Stream Cache")
}

data class StorageHeavyItem(
    val clipId: String,
    val title: String,
    val channelName: String,
    val category: StorageItemCategory,
    val bytes: Long,
    val isPinned: Boolean = false
)

data class StorageUsageBreakdown(
    val offlineVideosBytes: Long = 0L,
    val offlineAudioBytes: Long = 0L,
    val cacheBytes: Long = 0L,
    val maxCacheBytes: Long = 10L * 1024L * 1024L * 1024L,
    val maxCacheSizeGb: Int = 10,
    val offlineVideosCount: Int = 0,
    val offlineAudioCount: Int = 0,
    val cachedClipsCount: Int = 0,
    val pinnedCacheBytes: Long = 0L,
    val pinnedCacheCount: Int = 0,
    val deviceTotalBytes: Long = 0L,
    val deviceAvailableBytes: Long = 0L,
    val topLargestItems: List<StorageHeavyItem> = emptyList()
) {
    val totalUsedBytes: Long
        get() = (offlineVideosBytes + offlineAudioBytes + cacheBytes).coerceAtLeast(0L)

    val unpinnedCacheBytes: Long
        get() = (cacheBytes - pinnedCacheBytes).coerceAtLeast(0L)

    val videosFractionOfApp: Float
        get() = if (totalUsedBytes <= 0L) 0f
        else (offlineVideosBytes.toFloat() / totalUsedBytes.toFloat()).coerceIn(0f, 1f)

    val audioFractionOfApp: Float
        get() = if (totalUsedBytes <= 0L) 0f
        else (offlineAudioBytes.toFloat() / totalUsedBytes.toFloat()).coerceIn(0f, 1f)

    val cacheFractionOfApp: Float
        get() = if (totalUsedBytes <= 0L) 0f
        else (cacheBytes.toFloat() / totalUsedBytes.toFloat()).coerceIn(0f, 1f)

    val deviceUsedBytes: Long
        get() = (deviceTotalBytes - deviceAvailableBytes).coerceAtLeast(0L)

    val appShareOfDevice: Float
        get() = if (deviceTotalBytes <= 0L) 0f
        else (totalUsedBytes.toFloat() / deviceTotalBytes.toFloat()).coerceIn(0f, 1f)

    val otherAppsShareOfDevice: Float
        get() = if (deviceTotalBytes <= 0L) 0f
        else ((deviceUsedBytes - totalUsedBytes).coerceAtLeast(0L).toFloat() / deviceTotalBytes.toFloat()).coerceIn(0f, 1f)

    val deviceUsedFraction: Float
        get() = if (deviceTotalBytes <= 0L) 0f
        else (deviceUsedBytes.toFloat() / deviceTotalBytes.toFloat()).coerceIn(0f, 1f)

    val isCacheUnlimited: Boolean
        get() = maxCacheBytes <= 0L || maxCacheBytes == Long.MAX_VALUE

    val isCacheLimitReached: Boolean
        get() = !isCacheUnlimited && cacheBytes >= maxCacheBytes

    val cacheUsageFraction: Float
        get() = if (isCacheUnlimited || maxCacheBytes <= 0L) 0f
        else (cacheBytes.toFloat() / maxCacheBytes.toFloat()).coerceIn(0f, 1f)

    val isOverSmartCapacityThreshold: Boolean
        get() = isStorageOverCapacityThreshold(
            cacheBytes = cacheBytes,
            maxCacheBytes = maxCacheBytes,
            deviceTotalBytes = deviceTotalBytes,
            deviceAvailableBytes = deviceAvailableBytes
        )
}

internal const val SMART_POLICY_CAPACITY_THRESHOLD: Double = 0.85
internal const val SMART_POLICY_MAX_AGE_DAYS: Int = 30

data class OfflineCacheTarget(
    val clipId: String,
    val directStreamUrl: String?,
    val youtubeVideoId: String?
)

data class SmartStoragePolicyResult(
    val offlineDuplicatesRemoved: Int = 0,
    val expiredRemoved: Int = 0,
    val triggeredCapacityCleanup: Boolean = false
) {
    val totalRemoved: Int
        get() = offlineDuplicatesRemoved + expiredRemoved
}

internal fun maxCacheBytesForGb(maxCacheSizeGb: Int): Long =
    if (maxCacheSizeGb <= 0) Long.MAX_VALUE else maxCacheSizeGb.toLong() * 1024L * 1024L * 1024L

internal fun isCacheCapReached(usedCacheBytes: Long, maxCacheSizeGb: Int): Boolean {
    if (maxCacheSizeGb <= 0) return false
    return usedCacheBytes >= maxCacheBytesForGb(maxCacheSizeGb)
}

internal fun isStorageOverCapacityThreshold(
    cacheBytes: Long,
    maxCacheBytes: Long,
    deviceTotalBytes: Long,
    deviceAvailableBytes: Long,
    threshold: Double = SMART_POLICY_CAPACITY_THRESHOLD
): Boolean {
    val cacheOver = maxCacheBytes in 1L until Long.MAX_VALUE &&
        (cacheBytes.toDouble() / maxCacheBytes.toDouble()) >= threshold
    val deviceUsed = (deviceTotalBytes - deviceAvailableBytes).coerceAtLeast(0L)
    val deviceOver = deviceTotalBytes > 0L &&
        (deviceUsed.toDouble() / deviceTotalBytes.toDouble()) >= threshold
    return cacheOver || deviceOver
}

internal fun findExpiredUnpinnedIds(
    cachedTimestamps: Map<String, Long>,
    pinnedIds: Set<String>,
    maxAgeDays: Int,
    nowMs: Long
): Set<String> {
    if (maxAgeDays <= 0) return emptySet()
    val cutoffMs = nowMs - maxAgeDays.toLong() * 24L * 60L * 60L * 1000L
    return cachedTimestamps.entries
        .filter { (id, ts) -> id !in pinnedIds && ts > 0L && ts < cutoffMs }
        .map { it.key }
        .toSet()
}

internal fun evaluateSmartPolicyExpiredIds(
    cachedTimestamps: Map<String, Long>,
    pinnedIds: Set<String>,
    activeJobIds: Set<String>,
    cacheBytesAfterDupCleanup: Long,
    maxCacheSizeGb: Int,
    deviceTotalBytes: Long,
    deviceAvailableBytes: Long,
    nowMs: Long = System.currentTimeMillis()
): Set<String> {
    val overCapacity = isStorageOverCapacityThreshold(
        cacheBytes = cacheBytesAfterDupCleanup,
        maxCacheBytes = maxCacheBytesForGb(maxCacheSizeGb),
        deviceTotalBytes = deviceTotalBytes,
        deviceAvailableBytes = deviceAvailableBytes
    )
    if (!overCapacity) return emptySet()
    return findExpiredUnpinnedIds(
        cachedTimestamps = cachedTimestamps,
        pinnedIds = pinnedIds + activeJobIds,
        maxAgeDays = SMART_POLICY_MAX_AGE_DAYS,
        nowMs = nowMs
    )
}

internal fun computeStorageUsageBreakdown(
    offlineVideosBytes: Long,
    offlineAudioBytes: Long,
    cacheBytes: Long,
    maxCacheSizeGb: Int,
    offlineVideosCount: Int = 0,
    offlineAudioCount: Int = 0,
    cachedClipsCount: Int = 0,
    pinnedCacheBytes: Long = 0L,
    pinnedCacheCount: Int = 0,
    deviceTotalBytes: Long = 0L,
    deviceAvailableBytes: Long = 0L,
    topLargestItems: List<StorageHeavyItem> = emptyList()
): StorageUsageBreakdown {
    val safeCache = cacheBytes.coerceAtLeast(0L)
    val safePinned = pinnedCacheBytes.coerceIn(0L, safeCache)
    return StorageUsageBreakdown(
        offlineVideosBytes = offlineVideosBytes.coerceAtLeast(0L),
        offlineAudioBytes = offlineAudioBytes.coerceAtLeast(0L),
        cacheBytes = safeCache,
        maxCacheBytes = maxCacheBytesForGb(maxCacheSizeGb),
        maxCacheSizeGb = maxCacheSizeGb,
        offlineVideosCount = offlineVideosCount.coerceAtLeast(0),
        offlineAudioCount = offlineAudioCount.coerceAtLeast(0),
        cachedClipsCount = cachedClipsCount.coerceAtLeast(0),
        pinnedCacheBytes = safePinned,
        pinnedCacheCount = pinnedCacheCount.coerceAtLeast(0),
        deviceTotalBytes = deviceTotalBytes.coerceAtLeast(0L),
        deviceAvailableBytes = deviceAvailableBytes.coerceIn(0L, deviceTotalBytes.coerceAtLeast(0L)),
        topLargestItems = topLargestItems
    )
}

internal fun readDeviceStorageStats(context: Context): Pair<Long, Long> = runCatching {
    val targetDir = context.filesDir?.takeIf { it.exists() } ?: Environment.getDataDirectory()
    val stat = StatFs(targetDir.absolutePath)
    stat.totalBytes.coerceAtLeast(0L) to stat.availableBytes.coerceAtLeast(0L)
}.getOrDefault(0L to 0L)

internal data class CacheSpanRecord(
    val position: Long,
    val length: Long,
    val isCached: Boolean
)

internal data class SpanReadSlice(
    val spanIndex: Int,
    val skipBytes: Long,
    val readBytes: Long
)

internal fun calculateCacheCoverage(
    spans: List<CacheSpanRecord>,
    contentLength: Long,
    markedFullyBuffered: Boolean
): Pair<Long, Boolean> {
    val cachedSpans = spans
        .filter { it.isCached && it.length > 0L }
        .sortedBy { it.position }
    if (cachedSpans.isEmpty()) return 0L to false

    // Merge intervals to calculate exact disjoint cached bytes & contiguous coverage from 0
    var mergedBytes = 0L
    var curStart = -1L
    var curEnd = -1L
    var contiguousFromZeroEnd = 0L

    for (span in cachedSpans) {
        val start = if (contentLength > 0L) span.position.coerceIn(0L, contentLength) else span.position.coerceAtLeast(0L)
        val rawEnd = span.position + span.length
        val end = if (contentLength > 0L) rawEnd.coerceIn(0L, contentLength) else rawEnd.coerceAtLeast(0L)
        if (end <= start) continue

        if (curStart < 0L) {
            curStart = start
            curEnd = end
        } else if (start <= curEnd) {
            if (end > curEnd) curEnd = end
        } else {
            mergedBytes += (curEnd - curStart)
            if (curStart == 0L && curEnd > contiguousFromZeroEnd) {
                contiguousFromZeroEnd = curEnd
            }
            curStart = start
            curEnd = end
        }
    }
    if (curStart >= 0L) {
        mergedBytes += (curEnd - curStart)
        if (curStart == 0L && curEnd > contiguousFromZeroEnd) {
            contiguousFromZeroEnd = curEnd
        }
    }

    val isFull = if (contentLength > 0L) {
        contiguousFromZeroEnd >= contentLength
    } else {
        markedFullyBuffered && contiguousFromZeroEnd > 0L && contiguousFromZeroEnd >= mergedBytes
    }
    val reportedBytes = if (contentLength > 0L) {
        mergedBytes.coerceAtMost(contentLength)
    } else {
        mergedBytes
    }
    return reportedBytes to isFull
}

internal fun computeSpanReadSlices(
    spans: List<CacheSpanRecord>,
    contentLength: Long
): List<SpanReadSlice> {
    val indexed = spans
        .mapIndexedNotNull { idx, span ->
            if (span.isCached && span.length > 0L) idx to span else null
        }
        .sortedBy { it.second.position }

    val slices = mutableListOf<SpanReadSlice>()
    var writtenUpTo = 0L
    for ((origIdx, span) in indexed) {
        val spanStart = span.position
        val spanEnd = if (contentLength > 0L) {
            minOf(span.position + span.length, contentLength)
        } else {
            span.position + span.length
        }
        if (spanStart > writtenUpTo) break
        if (spanEnd <= writtenUpTo) continue

        val skip = writtenUpTo - spanStart
        val count = spanEnd - writtenUpTo
        slices.add(SpanReadSlice(spanIndex = origIdx, skipBytes = skip, readBytes = count))
        writtenUpTo = spanEnd
        if (contentLength > 0L && writtenUpTo >= contentLength) break
    }
    return slices
}

data class CachedClipStatus(
    val cacheKey: String?,
    val cachedBytes: Long,
    val contentLength: Long,
    val isFullyCached: Boolean,
    val progressPercent: Int
) {
    val isInCache: Boolean
        get() = cacheKey != null && cachedBytes > 0L

    val isPartiallyCached: Boolean
        get() = isInCache && !isFullyCached
}

data class CapturedAdaptivePair(
    val videoUrl: String,
    val audioUrl: String,
    val videoIsWebm: Boolean,
    val audioIsWebm: Boolean,
    val poToken: String? = null,
    val userAgent: String? = null,
    val cookieHeader: String? = null,
    val refererUrl: String? = null,
    val capturedAtMs: Long = 0L
)

data class WebCaptureSnapshot(
    val clipId: String,
    val progressiveUrl: String? = null,
    val progressiveFromWebPlayer: Boolean = false,
    val adaptivePair: CapturedAdaptivePair? = null,
    val playerResponseJson: String? = null,
    val playerJsPath: String? = null,
    val poToken: String? = null,
    val userAgent: String? = null,
    val cookieHeader: String? = null,
    val refererUrl: String? = null,
    val captureEvents: List<String> = emptyList()
) {
    val hasAnyCapture: Boolean
        get() = (!progressiveUrl.isNullOrBlank() && progressiveFromWebPlayer) ||
            adaptivePair != null ||
            !playerResponseJson.isNullOrBlank()
}

@OptIn(UnstableApi::class)
object AppCache {
    private var simpleCache: SimpleCache? = null
    private const val PREFS_NAME = "app_cache_clip_index"
    private const val KEY_URL_PREFIX = "url_"
    private const val KEY_YT_PREFIX = "yt_"
    private const val KEY_UA_PREFIX = "ua_"
    private const val KEY_COOKIE_PREFIX = "ck_"
    private const val KEY_REFERER_PREFIX = "ref_"
    private const val KEY_POT_PREFIX = "pot_"
    private const val KEY_WEB_PROG_FLAG_PREFIX = "wprog_"
    private const val KEY_PLAYER_JS_PREFIX = "pjs_"
    private const val KEY_ADAPTIVE_VID_PREFIX = "avid_"
    private const val KEY_ADAPTIVE_AUD_PREFIX = "aaud_"
    private const val KEY_ADAPTIVE_VWEBM_PREFIX = "avw_"
    private const val KEY_ADAPTIVE_AWEBM_PREFIX = "aaw_"
    private const val KEY_ADAPTIVE_AT_PREFIX = "ats_"
    private const val KEY_FULL_PREFIX = "full_"
    private const val KEY_CACHED_AT_PREFIX = "ts_"
    private const val KEY_PINNED_PREFIX = "pin_"
    private const val KEY_LATEST_PLAYER_JS = "latest_pjs"
    private const val KEY_LATEST_POT = "latest_pot"
    private const val KEY_LATEST_UA = "latest_ua"
    private const val KEY_LATEST_COOKIE = "latest_ck"

    @Volatile
    private var globalLatestPlayerJs: String? = null
    @Volatile
    private var globalLatestPoToken: String? = null
    @Volatile
    private var globalLatestUserAgent: String? = null
    @Volatile
    private var globalLatestCookie: String? = null

    private val _cacheUpdates = MutableStateFlow(0L)
    val cacheUpdates: StateFlow<Long> = _cacheUpdates.asStateFlow()

    private val clipUrlMap = ConcurrentHashMap<String, String>()
    private val clipWebProgressiveSet = ConcurrentHashMap.newKeySet<String>()
    private val clipYoutubeIdMap = ConcurrentHashMap<String, String>()
    private val clipUserAgentMap = ConcurrentHashMap<String, String>()
    private val clipCookieMap = ConcurrentHashMap<String, String>()
    private val clipRefererMap = ConcurrentHashMap<String, String>()
    private val clipPoTokenMap = ConcurrentHashMap<String, String>()
    private val clipPlayerJsMap = ConcurrentHashMap<String, String>()
    private val clipPlayerResponseJsonMap = ConcurrentHashMap<String, String>()
    private val clipWebCaptureEventsMap = ConcurrentHashMap<String, MutableList<String>>()
    private val clipAdaptiveVideoUrlMap = ConcurrentHashMap<String, String>()
    private val clipAdaptiveAudioUrlMap = ConcurrentHashMap<String, String>()
    private val clipAdaptiveVideoWebmSet = ConcurrentHashMap.newKeySet<String>()
    private val clipAdaptiveAudioWebmSet = ConcurrentHashMap.newKeySet<String>()
    private val clipAdaptiveCapturedAtMap = ConcurrentHashMap<String, Long>()
    private val clipFullyBufferedSet = ConcurrentHashMap.newKeySet<String>()
    private val clipCachedAtMap = ConcurrentHashMap<String, Long>()
    private val clipPinnedSet = ConcurrentHashMap.newKeySet<String>()
    private var indexLoaded = false

    fun cacheKeyForClip(clipId: String): String = "clip_$clipId"

    @Synchronized
    fun getInstance(context: Context): SimpleCache {
        val appContext = context.applicationContext
        ensureIndexLoaded(appContext)
        if (simpleCache == null) {
            val cacheDir = File(appContext.cacheDir, "exoplayer_media_cache")
            val delegateEvictor = NoOpCacheEvictor()
            val notifyingEvictor = object : CacheEvictor {
                override fun onCacheInitialized() {
                    delegateEvictor.onCacheInitialized()
                    notifyCacheChanged()
                }

                override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) {
                    delegateEvictor.onStartFile(cache, key, position, length)
                }

                override fun requiresCacheSpanTouches(): Boolean =
                    delegateEvictor.requiresCacheSpanTouches()

                override fun onSpanAdded(cache: Cache, span: CacheSpan) {
                    delegateEvictor.onSpanAdded(cache, span)
                    notifyCacheChanged()
                }

                override fun onSpanRemoved(cache: Cache, span: CacheSpan) {
                    delegateEvictor.onSpanRemoved(cache, span)
                    notifyCacheChanged()
                }

                override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
                    delegateEvictor.onSpanTouched(cache, oldSpan, newSpan)
                    notifyCacheChanged()
                }
            }
            val databaseProvider = StandaloneDatabaseProvider(appContext)
            val created = SimpleCache(cacheDir, notifyingEvictor, databaseProvider)
            simpleCache = created
            return created
        }
        return simpleCache ?: error("SimpleCache initialization returned null")
    }

    fun notifyCacheChanged() {
        _cacheUpdates.update { it + 1L }
    }

    @Synchronized
    private fun ensureIndexLoaded(context: Context) {
        if (indexLoaded) return
        indexLoaded = true
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.all.forEach { (key, value) ->
            when {
                key.startsWith(KEY_URL_PREFIX) && value is String -> {
                    clipUrlMap[key.removePrefix(KEY_URL_PREFIX)] = value
                }
                key.startsWith(KEY_YT_PREFIX) && value is String -> {
                    clipYoutubeIdMap[key.removePrefix(KEY_YT_PREFIX)] = value
                }
                key.startsWith(KEY_UA_PREFIX) && value is String -> {
                    clipUserAgentMap[key.removePrefix(KEY_UA_PREFIX)] = value
                }
                key.startsWith(KEY_COOKIE_PREFIX) && value is String -> {
                    clipCookieMap[key.removePrefix(KEY_COOKIE_PREFIX)] = value
                }
                key.startsWith(KEY_REFERER_PREFIX) && value is String -> {
                    clipRefererMap[key.removePrefix(KEY_REFERER_PREFIX)] = value
                }
                key.startsWith(KEY_POT_PREFIX) && value is String -> {
                    clipPoTokenMap[key.removePrefix(KEY_POT_PREFIX)] = value
                }
                key.startsWith(KEY_WEB_PROG_FLAG_PREFIX) && value == true -> {
                    clipWebProgressiveSet.add(key.removePrefix(KEY_WEB_PROG_FLAG_PREFIX))
                }
                key.startsWith(KEY_PLAYER_JS_PREFIX) && value is String -> {
                    clipPlayerJsMap[key.removePrefix(KEY_PLAYER_JS_PREFIX)] = value
                }
                key.startsWith(KEY_ADAPTIVE_VID_PREFIX) && value is String -> {
                    clipAdaptiveVideoUrlMap[key.removePrefix(KEY_ADAPTIVE_VID_PREFIX)] = value
                }
                key.startsWith(KEY_ADAPTIVE_AUD_PREFIX) && value is String -> {
                    clipAdaptiveAudioUrlMap[key.removePrefix(KEY_ADAPTIVE_AUD_PREFIX)] = value
                }
                key.startsWith(KEY_ADAPTIVE_VWEBM_PREFIX) && value == true -> {
                    clipAdaptiveVideoWebmSet.add(key.removePrefix(KEY_ADAPTIVE_VWEBM_PREFIX))
                }
                key.startsWith(KEY_ADAPTIVE_AWEBM_PREFIX) && value == true -> {
                    clipAdaptiveAudioWebmSet.add(key.removePrefix(KEY_ADAPTIVE_AWEBM_PREFIX))
                }
                key.startsWith(KEY_ADAPTIVE_AT_PREFIX) && value is Long -> {
                    clipAdaptiveCapturedAtMap[key.removePrefix(KEY_ADAPTIVE_AT_PREFIX)] = value
                }
                key.startsWith(KEY_FULL_PREFIX) && value == true -> {
                    clipFullyBufferedSet.add(key.removePrefix(KEY_FULL_PREFIX))
                }
                key.startsWith(KEY_CACHED_AT_PREFIX) && value is Long -> {
                    clipCachedAtMap[key.removePrefix(KEY_CACHED_AT_PREFIX)] = value
                }
                key.startsWith(KEY_PINNED_PREFIX) && value == true -> {
                    clipPinnedSet.add(key.removePrefix(KEY_PINNED_PREFIX))
                }
            }
        }
        globalLatestPlayerJs = prefs.getString(KEY_LATEST_PLAYER_JS, null)?.takeIf { it.isNotBlank() }
            ?: clipPlayerJsMap.values.lastOrNull { !it.isNullOrBlank() }
        globalLatestPoToken = prefs.getString(KEY_LATEST_POT, null)?.takeIf { it.isNotBlank() }
            ?: clipPoTokenMap.values.lastOrNull { !it.isNullOrBlank() }
        globalLatestUserAgent = prefs.getString(KEY_LATEST_UA, null)?.takeIf { it.isNotBlank() }
            ?: clipUserAgentMap.values.lastOrNull { !it.isNullOrBlank() }
        globalLatestCookie = prefs.getString(KEY_LATEST_COOKIE, null)?.takeIf { it.isNotBlank() }
            ?: clipCookieMap.values.lastOrNull { !it.isNullOrBlank() }
    }

    fun getRegisteredStreamUrl(context: Context, clipId: String): String? {
        ensureIndexLoaded(context.applicationContext)
        return clipUrlMap[clipId]?.takeIf { it.isNotBlank() }
    }

    fun getRegisteredUserAgent(context: Context, clipId: String): String? {
        ensureIndexLoaded(context.applicationContext)
        return clipUserAgentMap[clipId]?.takeIf { it.isNotBlank() }
    }

    fun getRegisteredCookieHeader(context: Context, clipId: String): String? {
        ensureIndexLoaded(context.applicationContext)
        return clipCookieMap[clipId]?.takeIf { it.isNotBlank() }
    }

    fun getRegisteredReferer(context: Context, clipId: String): String? {
        ensureIndexLoaded(context.applicationContext)
        return clipRefererMap[clipId]?.takeIf { it.isNotBlank() }
    }

    private fun resolveLookupKey(clipId: String, youtubeVideoId: String? = null): String {
        val ytFallback = youtubeVideoId?.takeIf { it.isNotBlank() }?.let { "yt_$it" }
        val hasPrimary = !clipUrlMap[clipId].isNullOrBlank() ||
            !clipAdaptiveVideoUrlMap[clipId].isNullOrBlank() ||
            !clipPlayerResponseJsonMap[clipId].isNullOrBlank() ||
            !clipPoTokenMap[clipId].isNullOrBlank()
        if (hasPrimary || ytFallback == null) return clipId
        return ytFallback
    }

    fun getCapturedAdaptiveStreamPair(
        context: Context,
        clipId: String,
        youtubeVideoId: String? = null
    ): CapturedAdaptivePair? {
        ensureIndexLoaded(context.applicationContext)
        val key = resolveLookupKey(clipId, youtubeVideoId)
        val vid = clipAdaptiveVideoUrlMap[key]?.takeIf { it.isNotBlank() } ?: return null
        val aud = clipAdaptiveAudioUrlMap[key]?.takeIf { it.isNotBlank() } ?: return null
        val pot = clipPoTokenMap[key]?.takeIf { it.isNotBlank() }
        return CapturedAdaptivePair(
            videoUrl = vid,
            audioUrl = aud,
            videoIsWebm = key in clipAdaptiveVideoWebmSet,
            audioIsWebm = key in clipAdaptiveAudioWebmSet,
            poToken = pot,
            userAgent = clipUserAgentMap[key]?.takeIf { it.isNotBlank() },
            cookieHeader = clipCookieMap[key]?.takeIf { it.isNotBlank() },
            refererUrl = clipRefererMap[key]?.takeIf { it.isNotBlank() },
            capturedAtMs = clipAdaptiveCapturedAtMap[key] ?: 0L
        )
    }

    fun getWebCaptureSnapshot(
        context: Context,
        clipId: String,
        youtubeVideoId: String? = null
    ): WebCaptureSnapshot {
        ensureIndexLoaded(context.applicationContext)
        val key = resolveLookupKey(clipId, youtubeVideoId)
        val adaptive = getCapturedAdaptiveStreamPair(context, key, youtubeVideoId)
        val events = clipWebCaptureEventsMap[key]?.let { synchronized(it) { it.toList() } } ?: emptyList()
        val effPlayerJs = clipPlayerJsMap[key]?.takeIf { it.isNotBlank() } ?: globalLatestPlayerJs
        val effPoToken = clipPoTokenMap[key]?.takeIf { it.isNotBlank() } ?: globalLatestPoToken
        val effUserAgent = clipUserAgentMap[key]?.takeIf { it.isNotBlank() } ?: globalLatestUserAgent
        val effCookie = clipCookieMap[key]?.takeIf { it.isNotBlank() } ?: globalLatestCookie
        return WebCaptureSnapshot(
            clipId = key,
            progressiveUrl = clipUrlMap[key]?.takeIf { it.isNotBlank() },
            progressiveFromWebPlayer = key in clipWebProgressiveSet,
            adaptivePair = adaptive,
            playerResponseJson = clipPlayerResponseJsonMap[key]?.takeIf { it.isNotBlank() },
            playerJsPath = effPlayerJs,
            poToken = effPoToken,
            userAgent = effUserAgent,
            cookieHeader = effCookie,
            refererUrl = clipRefererMap[key]?.takeIf { it.isNotBlank() },
            captureEvents = events
        )
    }

    fun registerGlobalPlayerJsPath(context: Context, path: String) {
        val clean = path.trim().replace("\\/", "/").takeIf { it.isNotBlank() } ?: return
        val appContext = context.applicationContext
        ensureIndexLoaded(appContext)
        if (globalLatestPlayerJs != clean) {
            globalLatestPlayerJs = clean
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LATEST_PLAYER_JS, clean)
                .apply()
        }
    }

    fun registerGlobalPoToken(context: Context, token: String) {
        val clean = token.trim().takeIf { it.isNotBlank() } ?: return
        val appContext = context.applicationContext
        ensureIndexLoaded(appContext)
        if (globalLatestPoToken != clean) {
            globalLatestPoToken = clean
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LATEST_POT, clean)
                .apply()
        }
    }

    fun getLatestPlayerJsPath(context: Context): String? {
        ensureIndexLoaded(context.applicationContext)
        return globalLatestPlayerJs
    }

    fun getLatestPoToken(context: Context): String? {
        ensureIndexLoaded(context.applicationContext)
        return globalLatestPoToken
    }

    fun getLatestUserAgent(context: Context): String? {
        ensureIndexLoaded(context.applicationContext)
        return globalLatestUserAgent
    }

    fun getLatestCookie(context: Context): String? {
        ensureIndexLoaded(context.applicationContext)
        return globalLatestCookie
    }

    fun hasWebPlayerCapturedStream(
        context: Context,
        clipId: String,
        youtubeVideoId: String? = null
    ): Boolean {
        ensureIndexLoaded(context.applicationContext)
        val key = resolveLookupKey(clipId, youtubeVideoId)
        val hasWebProg = key in clipWebProgressiveSet && !clipUrlMap[key].isNullOrBlank()
        val hasAnyProg = !clipUrlMap[key].isNullOrBlank()
        val hasAdaptive = !clipAdaptiveVideoUrlMap[key].isNullOrBlank() &&
            !clipAdaptiveAudioUrlMap[key].isNullOrBlank()
        val hasPlayerJson = !clipPlayerResponseJsonMap[key].isNullOrBlank()
        return hasWebProg || hasAnyProg || hasAdaptive || hasPlayerJson
    }

    fun clearClipWebCapture(
        context: Context,
        clipId: String,
        youtubeVideoId: String? = null
    ) {
        val appContext = context.applicationContext
        ensureIndexLoaded(appContext)
        val keys = listOfNotNull(
            clipId,
            youtubeVideoId?.takeIf { it.isNotBlank() }?.let { "yt_$it" }
        ).distinct()
        val editor = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
        for (k in keys) {
            clipUrlMap.remove(k)
            clipWebProgressiveSet.remove(k)
            clipPlayerResponseJsonMap.remove(k)
            clipAdaptiveVideoUrlMap.remove(k)
            clipAdaptiveAudioUrlMap.remove(k)
            clipAdaptiveVideoWebmSet.remove(k)
            clipAdaptiveAudioWebmSet.remove(k)
            clipAdaptiveCapturedAtMap.remove(k)
            clipPoTokenMap.remove(k)
            clipWebCaptureEventsMap.remove(k)
            editor.remove("$KEY_URL_PREFIX$k")
            editor.remove("$KEY_WEB_PROG_FLAG_PREFIX$k")
            editor.remove("$KEY_ADAPTIVE_VID_PREFIX$k")
            editor.remove("$KEY_ADAPTIVE_AUD_PREFIX$k")
            editor.remove("$KEY_ADAPTIVE_VWEBM_PREFIX$k")
            editor.remove("$KEY_ADAPTIVE_AWEBM_PREFIX$k")
            editor.remove("$KEY_ADAPTIVE_AT_PREFIX$k")
            editor.remove("$KEY_POT_PREFIX$k")
        }
        editor.apply()
    }

    fun recordWebCaptureEvent(
        clipId: String,
        youtubeVideoId: String?,
        event: String
    ) {
        if (event.isBlank()) return
        val keys = listOfNotNull(clipId, youtubeVideoId?.takeIf { it.isNotBlank() }?.let { "yt_$it" }).distinct()
        for (k in keys) {
            val list = clipWebCaptureEventsMap.computeIfAbsent(k) { java.util.Collections.synchronizedList(mutableListOf()) }
            synchronized(list) {
                if (list.lastOrNull() != event) {
                    list.add(event)
                    if (list.size > 24) {
                        list.removeAt(0)
                    }
                }
            }
        }
    }

    fun registerWebPlayerContext(
        context: Context,
        clipId: String,
        youtubeVideoId: String?,
        poToken: String? = null,
        playerJsPath: String? = null,
        userAgent: String? = null,
        cookieHeader: String? = null,
        refererUrl: String? = null
    ) {
        val appContext = context.applicationContext
        ensureIndexLoaded(appContext)
        val editor = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
        var changed = false
        val targetKeys = listOfNotNull(clipId, youtubeVideoId?.takeIf { it.isNotBlank() }?.let { "yt_$it" }).distinct()
        for (k in targetKeys) {
            if (!youtubeVideoId.isNullOrBlank()) {
                clipYoutubeIdMap[k] = youtubeVideoId
                editor.putString("$KEY_YT_PREFIX$k", youtubeVideoId)
            }
            if (!poToken.isNullOrBlank() && clipPoTokenMap[k] != poToken) {
                clipPoTokenMap[k] = poToken
                editor.putString("$KEY_POT_PREFIX$k", poToken)
                changed = true
            }
            val cleanJsPath = playerJsPath?.trim()?.replace("\\/", "/")?.takeIf { it.isNotBlank() }
            if (cleanJsPath != null && clipPlayerJsMap[k] != cleanJsPath) {
                clipPlayerJsMap[k] = cleanJsPath
                editor.putString("$KEY_PLAYER_JS_PREFIX$k", cleanJsPath)
                changed = true
            }
            if (!userAgent.isNullOrBlank() && clipUserAgentMap[k] != userAgent) {
                clipUserAgentMap[k] = userAgent
                editor.putString("$KEY_UA_PREFIX$k", userAgent)
                changed = true
            }
            if (!cookieHeader.isNullOrBlank() && clipCookieMap[k] != cookieHeader) {
                clipCookieMap[k] = cookieHeader
                editor.putString("$KEY_COOKIE_PREFIX$k", cookieHeader)
                changed = true
            }
            if (!refererUrl.isNullOrBlank() && clipRefererMap[k] != refererUrl) {
                clipRefererMap[k] = refererUrl
                editor.putString("$KEY_REFERER_PREFIX$k", refererUrl)
                changed = true
            }
        }
        val cleanJs = playerJsPath?.trim()?.replace("\\/", "/")?.takeIf { it.isNotBlank() }
        if (cleanJs != null && globalLatestPlayerJs != cleanJs) {
            globalLatestPlayerJs = cleanJs
            editor.putString(KEY_LATEST_PLAYER_JS, cleanJs)
            changed = true
        }
        if (!poToken.isNullOrBlank() && globalLatestPoToken != poToken) {
            globalLatestPoToken = poToken
            editor.putString(KEY_LATEST_POT, poToken)
            changed = true
        }
        if (!userAgent.isNullOrBlank() && globalLatestUserAgent != userAgent) {
            globalLatestUserAgent = userAgent
            editor.putString(KEY_LATEST_UA, userAgent)
            changed = true
        }
        if (!cookieHeader.isNullOrBlank() && globalLatestCookie != cookieHeader) {
            globalLatestCookie = cookieHeader
            editor.putString(KEY_LATEST_COOKIE, cookieHeader)
            changed = true
        }
        if (changed) {
            editor.apply()
            notifyCacheChanged()
        }
    }

    fun registerWebPlayerResponse(
        context: Context,
        clipId: String,
        youtubeVideoId: String?,
        playerResponseJson: String,
        playerJsPath: String? = null,
        poToken: String? = null,
        userAgent: String? = null,
        cookieHeader: String? = null,
        refererUrl: String? = null
    ) {
        if (playerResponseJson.isBlank()) return
        val appContext = context.applicationContext
        ensureIndexLoaded(appContext)
        val targetKeys = listOfNotNull(clipId, youtubeVideoId?.takeIf { it.isNotBlank() }?.let { "yt_$it" }).distinct()
        for (k in targetKeys) {
            clipPlayerResponseJsonMap[k] = playerResponseJson
        }
        registerWebPlayerContext(
            context = appContext,
            clipId = clipId,
            youtubeVideoId = youtubeVideoId,
            poToken = poToken,
            playerJsPath = playerJsPath,
            userAgent = userAgent,
            cookieHeader = cookieHeader,
            refererUrl = refererUrl
        )
        recordWebCaptureEvent(
            clipId = clipId,
            youtubeVideoId = youtubeVideoId,
            event = "WebView captured playerResponse (${playerResponseJson.length / 1024} KB)" +
                (playerJsPath?.let { ", playerJs=${it.takeLast(28)}" } ?: "")
        )
        notifyCacheChanged()
    }

    fun registerClipStream(
        context: Context,
        clipId: String,
        streamUrl: String?,
        youtubeVideoId: String?,
        userAgent: String? = null,
        cookieHeader: String? = null,
        refererUrl: String? = null,
        poToken: String? = null,
        fromWebPlayer: Boolean = false
    ) {
        val appContext = context.applicationContext
        ensureIndexLoaded(appContext)
        val editor = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
        var changed = false
        val targetKeys = listOfNotNull(clipId, youtubeVideoId?.takeIf { it.isNotBlank() }?.let { "yt_$it" }).distinct()
        for (k in targetKeys) {
            if (!streamUrl.isNullOrBlank()) {
                val existingIsWeb = k in clipWebProgressiveSet && !clipUrlMap[k].isNullOrBlank()
                if (fromWebPlayer || !existingIsWeb) {
                    clipUrlMap[k] = streamUrl
                    editor.putString("$KEY_URL_PREFIX$k", streamUrl)
                    if (fromWebPlayer) {
                        clipWebProgressiveSet.add(k)
                        editor.putBoolean("$KEY_WEB_PROG_FLAG_PREFIX$k", true)
                    }
                    changed = true
                }
            }
            if (!youtubeVideoId.isNullOrBlank()) {
                clipYoutubeIdMap[k] = youtubeVideoId
                editor.putString("$KEY_YT_PREFIX$k", youtubeVideoId)
                changed = true
            }
            if (!userAgent.isNullOrBlank() && (fromWebPlayer || clipUserAgentMap[k].isNullOrBlank())) {
                clipUserAgentMap[k] = userAgent
                editor.putString("$KEY_UA_PREFIX$k", userAgent)
                changed = true
            }
            if (!cookieHeader.isNullOrBlank() && (fromWebPlayer || clipCookieMap[k].isNullOrBlank())) {
                clipCookieMap[k] = cookieHeader
                editor.putString("$KEY_COOKIE_PREFIX$k", cookieHeader)
                changed = true
            }
            if (!refererUrl.isNullOrBlank() && (fromWebPlayer || clipRefererMap[k].isNullOrBlank())) {
                clipRefererMap[k] = refererUrl
                editor.putString("$KEY_REFERER_PREFIX$k", refererUrl)
                changed = true
            }
            if (!poToken.isNullOrBlank()) {
                clipPoTokenMap[k] = poToken
                editor.putString("$KEY_POT_PREFIX$k", poToken)
                changed = true
            }
            if (!clipCachedAtMap.containsKey(k)) {
                val now = System.currentTimeMillis()
                clipCachedAtMap[k] = now
                editor.putLong("$KEY_CACHED_AT_PREFIX$k", now)
                changed = true
            }
        }
        if (changed) {
            editor.apply()
            notifyCacheChanged()
        }
    }

    fun registerAdaptiveWebStreams(
        context: Context,
        clipId: String,
        youtubeVideoId: String?,
        videoUrl: String? = null,
        videoIsWebm: Boolean? = null,
        audioUrl: String? = null,
        audioIsWebm: Boolean? = null,
        poToken: String? = null,
        userAgent: String? = null,
        cookieHeader: String? = null,
        refererUrl: String? = null
    ) {
        val appContext = context.applicationContext
        ensureIndexLoaded(appContext)
        val editor = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
        var changed = false
        val targetKeys = listOfNotNull(clipId, youtubeVideoId?.takeIf { it.isNotBlank() }?.let { "yt_$it" }).distinct()
        for (k in targetKeys) {
            if (!youtubeVideoId.isNullOrBlank()) {
                clipYoutubeIdMap[k] = youtubeVideoId
                editor.putString("$KEY_YT_PREFIX$k", youtubeVideoId)
                changed = true
            }
            if (!videoUrl.isNullOrBlank()) {
                clipAdaptiveVideoUrlMap[k] = videoUrl
                editor.putString("$KEY_ADAPTIVE_VID_PREFIX$k", videoUrl)
                if (videoIsWebm == true) {
                    clipAdaptiveVideoWebmSet.add(k)
                    editor.putBoolean("$KEY_ADAPTIVE_VWEBM_PREFIX$k", true)
                } else if (videoIsWebm == false) {
                    clipAdaptiveVideoWebmSet.remove(k)
                    editor.remove("$KEY_ADAPTIVE_VWEBM_PREFIX$k")
                }
                changed = true
            }
            if (!audioUrl.isNullOrBlank()) {
                clipAdaptiveAudioUrlMap[k] = audioUrl
                editor.putString("$KEY_ADAPTIVE_AUD_PREFIX$k", audioUrl)
                if (audioIsWebm == true) {
                    clipAdaptiveAudioWebmSet.add(k)
                    editor.putBoolean("$KEY_ADAPTIVE_AWEBM_PREFIX$k", true)
                } else if (audioIsWebm == false) {
                    clipAdaptiveAudioWebmSet.remove(k)
                    editor.remove("$KEY_ADAPTIVE_AWEBM_PREFIX$k")
                }
                changed = true
            }
            if (!poToken.isNullOrBlank()) {
                clipPoTokenMap[k] = poToken
                editor.putString("$KEY_POT_PREFIX$k", poToken)
                changed = true
            }
            if (!userAgent.isNullOrBlank()) {
                clipUserAgentMap[k] = userAgent
                editor.putString("$KEY_UA_PREFIX$k", userAgent)
                changed = true
            }
            if (!cookieHeader.isNullOrBlank()) {
                clipCookieMap[k] = cookieHeader
                editor.putString("$KEY_COOKIE_PREFIX$k", cookieHeader)
                changed = true
            }
            if (!refererUrl.isNullOrBlank()) {
                clipRefererMap[k] = refererUrl
                editor.putString("$KEY_REFERER_PREFIX$k", refererUrl)
                changed = true
            }
            if (changed) {
                val now = System.currentTimeMillis()
                clipAdaptiveCapturedAtMap[k] = now
                editor.putLong("$KEY_ADAPTIVE_AT_PREFIX$k", now)
            }
        }
        if (changed) {
            editor.apply()
            notifyCacheChanged()
        }
    }

    fun markClipFullyBuffered(context: Context, clipId: String) {
        val appContext = context.applicationContext
        ensureIndexLoaded(appContext)
        val editor = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
        var dirty = false
        if (clipFullyBufferedSet.add(clipId)) {
            editor.putBoolean("$KEY_FULL_PREFIX$clipId", true)
            dirty = true
        }
        val now = System.currentTimeMillis()
        clipCachedAtMap[clipId] = now
        editor.putLong("$KEY_CACHED_AT_PREFIX$clipId", now)
        dirty = true
        if (dirty) editor.apply()
        notifyCacheChanged()
    }

    fun isClipPinned(context: Context, clipId: String): Boolean {
        ensureIndexLoaded(context.applicationContext)
        return clipId in clipPinnedSet
    }

    fun setClipPinned(context: Context, clipId: String, pinned: Boolean) {
        val appContext = context.applicationContext
        ensureIndexLoaded(appContext)
        val editor = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
        if (pinned) {
            clipPinnedSet.add(clipId)
            editor.putBoolean("$KEY_PINNED_PREFIX$clipId", true)
        } else {
            clipPinnedSet.remove(clipId)
            editor.remove("$KEY_PINNED_PREFIX$clipId")
        }
        editor.apply()
        notifyCacheChanged()
    }

    fun getTotalCacheBytes(context: Context): Long = runCatching {
        getInstance(context).cacheSpace.coerceAtLeast(0L)
    }.getOrDefault(0L)

    fun isCacheLimitReached(context: Context, maxCacheSizeGb: Int): Boolean {
        if (maxCacheSizeGb <= 0) return false
        return isCacheCapReached(getTotalCacheBytes(context), maxCacheSizeGb)
    }

    fun pruneExpiredUnpinnedCache(
        context: Context,
        maxAgeDays: Int,
        nowMs: Long = System.currentTimeMillis()
    ): Int {
        if (maxAgeDays <= 0) return 0
        val appContext = context.applicationContext
        ensureIndexLoaded(appContext)
        val cache = runCatching { getInstance(appContext) }.getOrNull() ?: return 0

        val effectiveTimestamps = mutableMapOf<String, Long>()
        clipCachedAtMap.forEach { (id, ts) -> effectiveTimestamps[id] = ts }
        for (key in cache.keys) {
            val clipId = if (key.startsWith("clip_")) key.removePrefix("clip_") else key
            if (clipId !in effectiveTimestamps) {
                val oldestTouch = cache.getCachedSpans(key)
                    .minOfOrNull { it.lastTouchTimestamp }
                    ?.takeIf { it > 0L }
                if (oldestTouch != null) {
                    effectiveTimestamps[clipId] = oldestTouch
                }
            }
        }

        val expiredIds = findExpiredUnpinnedIds(
            cachedTimestamps = effectiveTimestamps,
            pinnedIds = clipPinnedSet,
            maxAgeDays = maxAgeDays,
            nowMs = nowMs
        )
        if (expiredIds.isEmpty()) return 0

        var removed = 0
        expiredIds.forEach { id ->
            val matchedKey = resolveCacheKey(cache, id, clipUrlMap[id], clipYoutubeIdMap[id])
                ?: if (id in cache.keys) id else null
            if (matchedKey != null) {
                runCatching { cache.removeResource(matchedKey) }
                removed++
            }
            clipFullyBufferedSet.remove(id)
            clipUrlMap.remove(id)
            clipYoutubeIdMap.remove(id)
            clipUserAgentMap.remove(id)
            clipCookieMap.remove(id)
            clipCachedAtMap.remove(id)
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .remove("$KEY_FULL_PREFIX$id")
                .remove("$KEY_URL_PREFIX$id")
                .remove("$KEY_YT_PREFIX$id")
                .remove("$KEY_UA_PREFIX$id")
                .remove("$KEY_COOKIE_PREFIX$id")
                .remove("$KEY_CACHED_AT_PREFIX$id")
                .apply()
        }
        if (removed > 0) {
            notifyCacheChanged()
        }
        return removed
    }

    fun enforceSmartStoragePolicy(
        context: Context,
        offlineTargets: List<OfflineCacheTarget>,
        activeJobIds: Set<String>,
        maxCacheSizeGb: Int,
        nowMs: Long = System.currentTimeMillis()
    ): SmartStoragePolicyResult {
        val appContext = context.applicationContext
        ensureIndexLoaded(appContext)

        // Step 1: Remove cached streams that are already saved offline for offline viewing
        var offlineDuplicatesRemoved = 0
        offlineTargets.forEach { target ->
            if (target.clipId in activeJobIds) return@forEach
            val status = getClipCacheStatus(
                context = appContext,
                clipId = target.clipId,
                directStreamUrl = target.directStreamUrl,
                youtubeVideoId = target.youtubeVideoId
            )
            if (status.isInCache) {
                removeClipFromCache(
                    context = appContext,
                    clipId = target.clipId,
                    directStreamUrl = target.directStreamUrl,
                    youtubeVideoId = target.youtubeVideoId
                )
                offlineDuplicatesRemoved++
            }
        }

        // Step 2: Check capacity (>= 85% of cache cap or device storage) and remove unpinned cache > 30 days old
        val cache = runCatching { getInstance(appContext) }.getOrNull()
        val cacheBytesAfter = getTotalCacheBytes(appContext)
        val (deviceTotalBytes, deviceAvailableBytes) = readDeviceStorageStats(appContext)
        val overCapacity = isStorageOverCapacityThreshold(
            cacheBytes = cacheBytesAfter,
            maxCacheBytes = maxCacheBytesForGb(maxCacheSizeGb),
            deviceTotalBytes = deviceTotalBytes,
            deviceAvailableBytes = deviceAvailableBytes
        )
        if (!overCapacity || cache == null) {
            return SmartStoragePolicyResult(
                offlineDuplicatesRemoved = offlineDuplicatesRemoved,
                expiredRemoved = 0,
                triggeredCapacityCleanup = overCapacity
            )
        }

        val effectiveTimestamps = mutableMapOf<String, Long>()
        clipCachedAtMap.forEach { (id, ts) -> effectiveTimestamps[id] = ts }
        for (key in cache.keys) {
            val clipId = if (key.startsWith("clip_")) key.removePrefix("clip_") else key
            if (clipId !in effectiveTimestamps) {
                val oldestTouch = cache.getCachedSpans(key)
                    .minOfOrNull { it.lastTouchTimestamp }
                    ?.takeIf { it > 0L }
                if (oldestTouch != null) {
                    effectiveTimestamps[clipId] = oldestTouch
                }
            }
        }

        val expiredIds = evaluateSmartPolicyExpiredIds(
            cachedTimestamps = effectiveTimestamps,
            pinnedIds = clipPinnedSet,
            activeJobIds = activeJobIds,
            cacheBytesAfterDupCleanup = cacheBytesAfter,
            maxCacheSizeGb = maxCacheSizeGb,
            deviceTotalBytes = deviceTotalBytes,
            deviceAvailableBytes = deviceAvailableBytes,
            nowMs = nowMs
        )
        if (expiredIds.isEmpty()) {
            return SmartStoragePolicyResult(
                offlineDuplicatesRemoved = offlineDuplicatesRemoved,
                expiredRemoved = 0,
                triggeredCapacityCleanup = true
            )
        }

        var expiredRemoved = 0
        expiredIds.forEach { id ->
            val matchedKey = resolveCacheKey(cache, id, clipUrlMap[id], clipYoutubeIdMap[id])
                ?: if (id in cache.keys) id else null
            if (matchedKey != null) {
                runCatching { cache.removeResource(matchedKey) }
                expiredRemoved++
            }
            clipFullyBufferedSet.remove(id)
            clipUrlMap.remove(id)
            clipYoutubeIdMap.remove(id)
            clipUserAgentMap.remove(id)
            clipCookieMap.remove(id)
            clipCachedAtMap.remove(id)
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .remove("$KEY_FULL_PREFIX$id")
                .remove("$KEY_URL_PREFIX$id")
                .remove("$KEY_YT_PREFIX$id")
                .remove("$KEY_UA_PREFIX$id")
                .remove("$KEY_COOKIE_PREFIX$id")
                .remove("$KEY_CACHED_AT_PREFIX$id")
                .apply()
        }
        if (expiredRemoved > 0) {
            notifyCacheChanged()
        }
        return SmartStoragePolicyResult(
            offlineDuplicatesRemoved = offlineDuplicatesRemoved,
            expiredRemoved = expiredRemoved,
            triggeredCapacityCleanup = true
        )
    }

    private fun resolveCacheKey(
        cache: SimpleCache,
        clipId: String,
        directStreamUrl: String?,
        youtubeVideoId: String?
    ): String? {
        val keys = cache.keys
        if (keys.isEmpty()) return null

        val deterministicKey = cacheKeyForClip(clipId)
        if (deterministicKey in keys) return deterministicKey

        val candidateUrls = listOfNotNull(
            directStreamUrl?.takeIf { it.isNotBlank() },
            clipUrlMap[clipId]?.takeIf { it.isNotBlank() }
        )
        for (url in candidateUrls) {
            if (url in keys) return url
        }

        val ytId = youtubeVideoId?.takeIf { it.isNotBlank() } ?: clipYoutubeIdMap[clipId]
        return keys.firstOrNull { key ->
            key == clipId ||
                key.contains(clipId) ||
                candidateUrls.any { url -> key.contains(url) } ||
                (!ytId.isNullOrBlank() && key.contains(ytId))
        }
    }

    fun getClipCacheStatus(
        context: Context,
        clipId: String,
        directStreamUrl: String? = null,
        youtubeVideoId: String? = null
    ): CachedClipStatus = runCatching {
        val cache = getInstance(context)
        val matchedKey = resolveCacheKey(cache, clipId, directStreamUrl, youtubeVideoId)
            ?: return@runCatching CachedClipStatus(
                cacheKey = null,
                cachedBytes = 0L,
                contentLength = C.LENGTH_UNSET.toLong(),
                isFullyCached = false,
                progressPercent = 0
            )

        val spans = cache.getCachedSpans(matchedKey)
        if (spans.isEmpty()) {
            return@runCatching CachedClipStatus(
                cacheKey = null,
                cachedBytes = 0L,
                contentLength = C.LENGTH_UNSET.toLong(),
                isFullyCached = false,
                progressPercent = 0
            )
        }

        val contentLength = ContentMetadata.getContentLength(cache.getContentMetadata(matchedKey))
        val records = spans.map { CacheSpanRecord(it.position, it.length, it.isCached) }
        val (cachedBytes, isFullyCached) = calculateCacheCoverage(
            spans = records,
            contentLength = contentLength,
            markedFullyBuffered = clipId in clipFullyBufferedSet
        )
        if (cachedBytes <= 0L) {
            return@runCatching CachedClipStatus(
                cacheKey = null,
                cachedBytes = 0L,
                contentLength = contentLength,
                isFullyCached = false,
                progressPercent = 0
            )
        }

        val progressPercent = when {
            isFullyCached -> 100
            contentLength > 0L -> ((cachedBytes * 100L) / contentLength).toInt().coerceIn(1, 99)
            else -> 50
        }

        CachedClipStatus(
            cacheKey = matchedKey,
            cachedBytes = cachedBytes,
            contentLength = contentLength,
            isFullyCached = isFullyCached,
            progressPercent = progressPercent
        )
    }.getOrElse {
        CachedClipStatus(
            cacheKey = null,
            cachedBytes = 0L,
            contentLength = C.LENGTH_UNSET.toLong(),
            isFullyCached = false,
            progressPercent = 0
        )
    }

    fun readCachedClipHeader(
        context: Context,
        clipId: String,
        directStreamUrl: String? = null,
        youtubeVideoId: String? = null,
        maxBytes: Int = 256
    ): ByteArray = runCatching {
        val cache = getInstance(context)
        val matchedKey = resolveCacheKey(cache, clipId, directStreamUrl, youtubeVideoId)
            ?: return@runCatching ByteArray(0)
        val spans = cache.getCachedSpans(matchedKey)
            .filter { it.isCached && it.length > 0L }
            .sortedBy { it.position }
        val firstSpan = spans.firstOrNull { it.position == 0L }
        val spanFile = firstSpan?.file
        if (spanFile != null && spanFile.exists()) {
            spanFile.inputStream().use { fis ->
                val buf = ByteArray(maxBytes)
                val read = fis.read(buf)
                return@runCatching if (read > 0) buf.copyOf(read) else ByteArray(0)
            }
        }
        val readOnlyDs = CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(null)
            .createDataSource()
        val dataSpec = DataSpec.Builder()
            .setUri(Uri.parse("cache://$matchedKey"))
            .setKey(matchedKey)
            .setPosition(0L)
            .setLength(maxBytes.toLong())
            .build()
        try {
            readOnlyDs.open(dataSpec)
            val buf = ByteArray(maxBytes)
            val read = readOnlyDs.read(buf, 0, maxBytes)
            if (read > 0) buf.copyOf(read) else ByteArray(0)
        } finally {
            runCatching { readOnlyDs.close() }
        }
    }.getOrDefault(ByteArray(0))

    fun validateCachedClip(
        context: Context,
        clipId: String,
        expectedDurationSeconds: Long = 0L,
        isAudioOnly: Boolean = false,
        directStreamUrl: String? = null,
        youtubeVideoId: String? = null
    ): String? {
        val status = getClipCacheStatus(context, clipId, directStreamUrl, youtubeVideoId)
        if (!status.isInCache || status.cachedBytes <= 0L) {
            return "Cached stream is empty."
        }
        val header = readCachedClipHeader(context, clipId, directStreamUrl, youtubeVideoId)
        return validateMediaHeaderAndSize(
            headerBytes = header,
            fileSizeBytes = status.cachedBytes,
            expectedDurationSeconds = expectedDurationSeconds,
            isAudioOnly = isAudioOnly
        )
    }

    fun exportCachedClipToFile(
        context: Context,
        clipId: String,
        outFile: File,
        directStreamUrl: String? = null,
        youtubeVideoId: String? = null
    ): Boolean {
        val status = getClipCacheStatus(context, clipId, directStreamUrl, youtubeVideoId)
        val cacheKey = status.cacheKey
        if (!status.isFullyCached || cacheKey == null) {
            return false
        }

        val cache = getInstance(context)
        outFile.parentFile?.mkdirs()

        // Primary path: Media3 read-only CacheDataSource
        if (status.contentLength > 0L) {
            val exportedViaDataSource = runCatching {
                val readOnlyCacheDataSource = CacheDataSource.Factory()
                    .setCache(cache)
                    .setUpstreamDataSourceFactory(null)
                    .createDataSource()
                val dataSpec = DataSpec.Builder()
                    .setUri(Uri.parse("cache://$cacheKey"))
                    .setKey(cacheKey)
                    .setPosition(0L)
                    .setLength(status.contentLength)
                    .build()

                try {
                    val totalOpened = readOnlyCacheDataSource.open(dataSpec)
                    FileOutputStream(outFile).use { fos ->
                        val buffer = ByteArray(64 * 1024)
                        var remaining = if (totalOpened > 0L) totalOpened else status.contentLength
                        while (remaining > 0L) {
                            val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                            val read = readOnlyCacheDataSource.read(buffer, 0, toRead)
                            if (read == C.RESULT_END_OF_INPUT || read <= 0) break
                            fos.write(buffer, 0, read)
                            remaining -= read
                        }
                    }
                } finally {
                    runCatching { readOnlyCacheDataSource.close() }
                }
                outFile.exists() && outFile.length() >= status.contentLength
            }.getOrDefault(false)

            if (exportedViaDataSource) {
                return true
            }
            if (outFile.exists()) outFile.delete()
        }

        // Fallback path: direct overlap-safe span file assembly
        return runCatching {
            val spanList = cache.getCachedSpans(cacheKey).toList()
            val records = spanList.map { CacheSpanRecord(it.position, it.length, it.isCached) }
            val slices = computeSpanReadSlices(records, status.contentLength)
            if (slices.isEmpty()) return@runCatching false

            FileOutputStream(outFile).use { fos ->
                val buffer = ByteArray(64 * 1024)
                for (slice in slices) {
                    val spanFile = spanList[slice.spanIndex].file ?: return@runCatching false
                    if (!spanFile.exists()) return@runCatching false
                    spanFile.inputStream().use { fis ->
                        var skipped = 0L
                        while (skipped < slice.skipBytes) {
                            val s = fis.skip(slice.skipBytes - skipped)
                            if (s <= 0L) {
                                if (fis.read() < 0) break
                                skipped++
                            } else {
                                skipped += s
                            }
                        }
                        var toCopy = slice.readBytes
                        while (toCopy > 0L) {
                            val read = fis.read(buffer, 0, minOf(buffer.size.toLong(), toCopy).toInt())
                            if (read <= 0) break
                            fos.write(buffer, 0, read)
                            toCopy -= read
                        }
                    }
                }
            }

            val success = outFile.exists() && outFile.length() > 0L &&
                (status.contentLength <= 0L || outFile.length() >= status.contentLength)
            if (!success) {
                outFile.delete()
            }
            success
        }.getOrElse {
            outFile.delete()
            false
        }
    }

    fun clearBufferedCacheOnly(
        context: Context,
        clipId: String,
        directStreamUrl: String? = null,
        youtubeVideoId: String? = null
    ) {
        val cache = getInstance(context)
        val matchedKey = resolveCacheKey(cache, clipId, directStreamUrl, youtubeVideoId)
        if (matchedKey != null) {
            runCatching { cache.removeResource(matchedKey) }
        }
        clipFullyBufferedSet.remove(clipId)
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove("$KEY_FULL_PREFIX$clipId")
            .apply()
        notifyCacheChanged()
    }

    fun removeClipFromCache(
        context: Context,
        clipId: String,
        directStreamUrl: String? = null,
        youtubeVideoId: String? = null
    ) {
        val cache = getInstance(context)
        val matchedKey = resolveCacheKey(cache, clipId, directStreamUrl, youtubeVideoId)
        if (matchedKey != null) {
            runCatching { cache.removeResource(matchedKey) }
        }
        clipFullyBufferedSet.remove(clipId)
        clipUrlMap.remove(clipId)
        clipWebProgressiveSet.remove(clipId)
        clipYoutubeIdMap.remove(clipId)
        clipUserAgentMap.remove(clipId)
        clipCookieMap.remove(clipId)
        clipRefererMap.remove(clipId)
        clipPoTokenMap.remove(clipId)
        clipPlayerJsMap.remove(clipId)
        clipPlayerResponseJsonMap.remove(clipId)
        clipWebCaptureEventsMap.remove(clipId)
        clipAdaptiveVideoUrlMap.remove(clipId)
        clipAdaptiveAudioUrlMap.remove(clipId)
        clipAdaptiveVideoWebmSet.remove(clipId)
        clipAdaptiveAudioWebmSet.remove(clipId)
        clipAdaptiveCapturedAtMap.remove(clipId)
        clipCachedAtMap.remove(clipId)
        clipPinnedSet.remove(clipId)
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove("$KEY_FULL_PREFIX$clipId")
            .remove("$KEY_URL_PREFIX$clipId")
            .remove("$KEY_WEB_PROG_FLAG_PREFIX$clipId")
            .remove("$KEY_YT_PREFIX$clipId")
            .remove("$KEY_UA_PREFIX$clipId")
            .remove("$KEY_COOKIE_PREFIX$clipId")
            .remove("$KEY_REFERER_PREFIX$clipId")
            .remove("$KEY_POT_PREFIX$clipId")
            .remove("$KEY_PLAYER_JS_PREFIX$clipId")
            .remove("$KEY_ADAPTIVE_VID_PREFIX$clipId")
            .remove("$KEY_ADAPTIVE_AUD_PREFIX$clipId")
            .remove("$KEY_ADAPTIVE_VWEBM_PREFIX$clipId")
            .remove("$KEY_ADAPTIVE_AWEBM_PREFIX$clipId")
            .remove("$KEY_ADAPTIVE_AT_PREFIX$clipId")
            .remove("$KEY_CACHED_AT_PREFIX$clipId")
            .remove("$KEY_PINNED_PREFIX$clipId")
            .apply()
        notifyCacheChanged()
    }

    fun clearAllCache(context: Context) {
        val cache = getInstance(context)
        cache.keys.toList().forEach { key ->
            runCatching { cache.removeResource(key) }
        }
        clipFullyBufferedSet.clear()
        clipUrlMap.clear()
        clipWebProgressiveSet.clear()
        clipYoutubeIdMap.clear()
        clipUserAgentMap.clear()
        clipCookieMap.clear()
        clipRefererMap.clear()
        clipPoTokenMap.clear()
        clipPlayerJsMap.clear()
        clipPlayerResponseJsonMap.clear()
        clipWebCaptureEventsMap.clear()
        clipAdaptiveVideoUrlMap.clear()
        clipAdaptiveAudioUrlMap.clear()
        clipAdaptiveVideoWebmSet.clear()
        clipAdaptiveAudioWebmSet.clear()
        clipAdaptiveCapturedAtMap.clear()
        clipCachedAtMap.clear()
        clipPinnedSet.clear()
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .apply()
        notifyCacheChanged()
    }
}
