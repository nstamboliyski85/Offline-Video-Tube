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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap

data class StorageUsageBreakdown(
    val offlineVideosBytes: Long = 0L,
    val offlineAudioBytes: Long = 0L,
    val cacheBytes: Long = 0L,
    val maxCacheBytes: Long = 10L * 1024L * 1024L * 1024L,
    val maxCacheSizeGb: Int = 10
) {
    val totalUsedBytes: Long
        get() = (offlineVideosBytes + offlineAudioBytes + cacheBytes).coerceAtLeast(0L)

    val isCacheUnlimited: Boolean
        get() = maxCacheBytes <= 0L || maxCacheBytes == Long.MAX_VALUE

    val isCacheLimitReached: Boolean
        get() = !isCacheUnlimited && cacheBytes >= maxCacheBytes

    val cacheUsageFraction: Float
        get() = if (isCacheUnlimited || maxCacheBytes <= 0L) 0f
        else (cacheBytes.toFloat() / maxCacheBytes.toFloat()).coerceIn(0f, 1f)
}

internal fun maxCacheBytesForGb(maxCacheSizeGb: Int): Long =
    if (maxCacheSizeGb <= 0) Long.MAX_VALUE else maxCacheSizeGb.toLong() * 1024L * 1024L * 1024L

internal fun isCacheCapReached(usedCacheBytes: Long, maxCacheSizeGb: Int): Boolean {
    if (maxCacheSizeGb <= 0) return false
    return usedCacheBytes >= maxCacheBytesForGb(maxCacheSizeGb)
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

internal fun computeStorageUsageBreakdown(
    offlineVideosBytes: Long,
    offlineAudioBytes: Long,
    cacheBytes: Long,
    maxCacheSizeGb: Int
): StorageUsageBreakdown = StorageUsageBreakdown(
    offlineVideosBytes = offlineVideosBytes.coerceAtLeast(0L),
    offlineAudioBytes = offlineAudioBytes.coerceAtLeast(0L),
    cacheBytes = cacheBytes.coerceAtLeast(0L),
    maxCacheBytes = maxCacheBytesForGb(maxCacheSizeGb),
    maxCacheSizeGb = maxCacheSizeGb
)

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

@OptIn(UnstableApi::class)
object AppCache {
    private var simpleCache: SimpleCache? = null
    private const val PREFS_NAME = "app_cache_clip_index"
    private const val KEY_URL_PREFIX = "url_"
    private const val KEY_YT_PREFIX = "yt_"
    private const val KEY_UA_PREFIX = "ua_"
    private const val KEY_COOKIE_PREFIX = "ck_"
    private const val KEY_FULL_PREFIX = "full_"
    private const val KEY_CACHED_AT_PREFIX = "ts_"
    private const val KEY_PINNED_PREFIX = "pin_"

    private val _cacheUpdates = MutableStateFlow(0L)
    val cacheUpdates: StateFlow<Long> = _cacheUpdates.asStateFlow()

    private val clipUrlMap = ConcurrentHashMap<String, String>()
    private val clipYoutubeIdMap = ConcurrentHashMap<String, String>()
    private val clipUserAgentMap = ConcurrentHashMap<String, String>()
    private val clipCookieMap = ConcurrentHashMap<String, String>()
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
            simpleCache = SimpleCache(cacheDir, notifyingEvictor, databaseProvider)
        }
        return simpleCache!!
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

    fun registerClipStream(
        context: Context,
        clipId: String,
        streamUrl: String?,
        youtubeVideoId: String?,
        userAgent: String? = null,
        cookieHeader: String? = null
    ) {
        val appContext = context.applicationContext
        ensureIndexLoaded(appContext)
        val editor = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
        var changed = false
        if (!streamUrl.isNullOrBlank()) {
            clipUrlMap[clipId] = streamUrl
            editor.putString("$KEY_URL_PREFIX$clipId", streamUrl)
            changed = true
        }
        if (!youtubeVideoId.isNullOrBlank()) {
            clipYoutubeIdMap[clipId] = youtubeVideoId
            editor.putString("$KEY_YT_PREFIX$clipId", youtubeVideoId)
            changed = true
        }
        if (!userAgent.isNullOrBlank()) {
            clipUserAgentMap[clipId] = userAgent
            editor.putString("$KEY_UA_PREFIX$clipId", userAgent)
            changed = true
        }
        if (!cookieHeader.isNullOrBlank()) {
            clipCookieMap[clipId] = cookieHeader
            editor.putString("$KEY_COOKIE_PREFIX$clipId", cookieHeader)
            changed = true
        }
        if (!clipCachedAtMap.containsKey(clipId)) {
            val now = System.currentTimeMillis()
            clipCachedAtMap[clipId] = now
            editor.putLong("$KEY_CACHED_AT_PREFIX$clipId", now)
            changed = true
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
        clipYoutubeIdMap.remove(clipId)
        clipUserAgentMap.remove(clipId)
        clipCookieMap.remove(clipId)
        clipCachedAtMap.remove(clipId)
        clipPinnedSet.remove(clipId)
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove("$KEY_FULL_PREFIX$clipId")
            .remove("$KEY_URL_PREFIX$clipId")
            .remove("$KEY_YT_PREFIX$clipId")
            .remove("$KEY_UA_PREFIX$clipId")
            .remove("$KEY_COOKIE_PREFIX$clipId")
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
        clipYoutubeIdMap.clear()
        clipUserAgentMap.clear()
        clipCookieMap.clear()
        clipCachedAtMap.clear()
        clipPinnedSet.clear()
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .apply()
        notifyCacheChanged()
    }
}
