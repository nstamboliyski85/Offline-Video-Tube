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
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap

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
    private const val MAX_CACHE_BYTES = 500L * 1024L * 1024L // 500 MB
    private const val PREFS_NAME = "app_cache_clip_index"
    private const val KEY_URL_PREFIX = "url_"
    private const val KEY_YT_PREFIX = "yt_"
    private const val KEY_FULL_PREFIX = "full_"

    private val _cacheUpdates = MutableStateFlow(0L)
    val cacheUpdates: StateFlow<Long> = _cacheUpdates.asStateFlow()

    private val clipUrlMap = ConcurrentHashMap<String, String>()
    private val clipYoutubeIdMap = ConcurrentHashMap<String, String>()
    private val clipFullyBufferedSet = ConcurrentHashMap.newKeySet<String>()
    private var indexLoaded = false

    fun cacheKeyForClip(clipId: String): String = "clip_$clipId"

    @Synchronized
    fun getInstance(context: Context): SimpleCache {
        val appContext = context.applicationContext
        ensureIndexLoaded(appContext)
        if (simpleCache == null) {
            val cacheDir = File(appContext.cacheDir, "exoplayer_media_cache")
            val delegateEvictor = LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES)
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
                key.startsWith(KEY_FULL_PREFIX) && value == true -> {
                    clipFullyBufferedSet.add(key.removePrefix(KEY_FULL_PREFIX))
                }
            }
        }
    }

    fun registerClipStream(
        context: Context,
        clipId: String,
        streamUrl: String?,
        youtubeVideoId: String?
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
        if (changed) {
            editor.apply()
            notifyCacheChanged()
        }
    }

    fun markClipFullyBuffered(context: Context, clipId: String) {
        val appContext = context.applicationContext
        ensureIndexLoaded(appContext)
        if (clipFullyBufferedSet.add(clipId)) {
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean("$KEY_FULL_PREFIX$clipId", true)
                .apply()
        }
        notifyCacheChanged()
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
    ): CachedClipStatus {
        val cache = getInstance(context)
        val matchedKey = resolveCacheKey(cache, clipId, directStreamUrl, youtubeVideoId)
            ?: return CachedClipStatus(
                cacheKey = null,
                cachedBytes = 0L,
                contentLength = C.LENGTH_UNSET.toLong(),
                isFullyCached = false,
                progressPercent = 0
            )

        val spans = cache.getCachedSpans(matchedKey)
        if (spans.isEmpty()) {
            return CachedClipStatus(
                cacheKey = null,
                cachedBytes = 0L,
                contentLength = C.LENGTH_UNSET.toLong(),
                isFullyCached = false,
                progressPercent = 0
            )
        }

        val contentLength = ContentMetadata.getContentLength(cache.getContentMetadata(matchedKey))
        val totalSpanBytes = spans.filter { it.isCached }.sumOf { it.length }
        if (totalSpanBytes <= 0L) {
            return CachedClipStatus(
                cacheKey = null,
                cachedBytes = 0L,
                contentLength = contentLength,
                isFullyCached = false,
                progressPercent = 0
            )
        }

        val contiguousFromZero = if (contentLength > 0L) {
            cache.getCachedBytes(matchedKey, 0L, contentLength)
        } else {
            totalSpanBytes
        }

        val isFullyCached = if (contentLength > 0L) {
            contiguousFromZero >= contentLength
        } else {
            clipId in clipFullyBufferedSet && areSpansContiguousFromZero(spans)
        }

        val progressPercent = when {
            isFullyCached -> 100
            contentLength > 0L -> ((contiguousFromZero * 100L) / contentLength).toInt().coerceIn(1, 99)
            else -> 50
        }

        return CachedClipStatus(
            cacheKey = matchedKey,
            cachedBytes = if (contentLength > 0L) contiguousFromZero.coerceAtLeast(totalSpanBytes) else totalSpanBytes,
            contentLength = contentLength,
            isFullyCached = isFullyCached,
            progressPercent = progressPercent
        )
    }

    private fun areSpansContiguousFromZero(spans: Iterable<CacheSpan>): Boolean {
        var expectedPos = 0L
        var anyCached = false
        for (span in spans) {
            if (!span.isCached) continue
            if (span.position > expectedPos) return false
            val spanEnd = span.position + span.length
            if (spanEnd > expectedPos) {
                expectedPos = spanEnd
                anyCached = true
            }
        }
        return anyCached && expectedPos > 0L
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

        return runCatching {
            if (status.contentLength > 0L) {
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
            } else {
                val spans = cache.getCachedSpans(cacheKey)
                FileOutputStream(outFile).use { fos ->
                    for (span in spans) {
                        val spanFile = span.file
                        if (span.isCached && spanFile != null && spanFile.exists()) {
                            spanFile.inputStream().use { fis ->
                                fis.copyTo(fos)
                            }
                        }
                    }
                }
            }
            val success = outFile.exists() && outFile.length() > 0L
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
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove("$KEY_FULL_PREFIX$clipId")
            .remove("$KEY_URL_PREFIX$clipId")
            .remove("$KEY_YT_PREFIX$clipId")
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
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .apply()
        notifyCacheChanged()
    }
}
