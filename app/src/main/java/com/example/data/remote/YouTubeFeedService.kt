package com.example.data.remote

import android.net.Uri
import android.util.Xml
import android.webkit.CookieManager
import com.example.data.local.CustomMirrorEntry
import com.example.data.local.normalizeCustomMirrorKind
import com.example.data.local.normalizeCustomMirrorUrl
import com.example.data.media.WebCaptureSnapshot
import com.example.data.media.summarizeStreamUrlForLog
import com.example.data.model.MediaItemEntity
import com.example.data.model.YouTubeFeedClip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

sealed class StreamResolutionResult {
    data class DirectUrl(
        val url: String,
        val isAudioOnly: Boolean = false,
        val userAgent: String? = null
    ) : StreamResolutionResult()

    data class Unavailable(val reason: String) : StreamResolutionResult()
}

data class YouTubeSearchResult(
    val clips: List<YouTubeFeedClip>,
    val continuationToken: String? = null,
    val isYtMusic: Boolean = false
)

data class MirrorHostEntry(
    val origin: String,
    val hostLabel: String,
    val kind: String,
    val isWorking: Boolean,
    val isInCooldown: Boolean,
    val isCustom: Boolean,
    val isRotatedOut: Boolean,
    val embedUrl: String?
)

data class MirrorDirectorySnapshot(
    val invidiousCount: Int,
    val pipedCount: Int,
    val cobaltCount: Int,
    val totalEmbedCount: Int,
    val lastRefreshedAtMs: Long,
    val entries: List<MirrorHostEntry>
)

data class MirrorHealthResult(
    val origin: String,
    val hostLabel: String,
    val kind: String,
    val isOnline: Boolean,
    val latencyMs: Long = -1L,
    val httpCode: Int = 0,
    val error: String? = null,
    val isCustom: Boolean = false
)

internal fun scoreAdaptiveVideoHeight(height: Int, maxPreferredHeight: Int): Int {
    if (height <= 0) return 1000
    if (maxPreferredHeight <= 0) {
        return when {
            height in 360..720 -> 5000 + height
            height in 144..359 -> 2000 + height
            height > 720 -> 3000 + height
            else -> 1000
        }
    }
    return if (height <= maxPreferredHeight) {
        8000 + height
    } else {
        // Above cap: penalize larger overshoots so closer lower/next options win
        (4000 - (height - maxPreferredHeight)).coerceAtLeast(100)
    }
}

class YouTubeFeedService {

    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val cipherCache = ConcurrentHashMap<String, List<CipherOp>>()
    private val playerJsRawCache = ConcurrentHashMap<String, String>()
    @Volatile
    private var lastPlayerJsFetchDiag: String = "not-fetched"
    @Volatile
    private var customMirrorUrl: String? = null
    @Volatile
    private var preferredMaxVideoHeight: Int = 0
    @Volatile
    private var lastDiscoveredPlayerJsPath: String? = null
    @Volatile
    private var lastCapturedPoToken: String? = null

    fun setLastDiscoveredPlayerJsPath(path: String?) {
        val clean = normalizePlayerJsPath(path) ?: return
        lastDiscoveredPlayerJsPath = clean
    }

    fun getLastDiscoveredPlayerJsPath(): String? = lastDiscoveredPlayerJsPath

    fun setLastCapturedPoToken(token: String?) {
        val clean = normalizePoToken(token) ?: return
        lastCapturedPoToken = clean
    }

    fun getLastCapturedPoToken(): String? = lastCapturedPoToken

    fun discoverPlayerJsPathFallback(videoId: String?, cookieHeader: String? = null): String? {
        lastDiscoveredPlayerJsPath?.let { return it }
        if (!videoId.isNullOrBlank()) {
            runCatching {
                val req = Request.Builder()
                    .url("https://www.youtube.com/embed/$videoId")
                    .header("User-Agent", DESKTOP_USER_AGENT)
                    .header("Referer", "https://www.youtube.com/")
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val html = resp.body?.string().orEmpty()
                        normalizePlayerJsPath(
                            extractFirstGroup(html, "\"jsUrl\"\\s*:\\s*\"([^\"]+)\"")
                                ?: extractFirstGroup(html, "\"PLAYER_JS_URL\"\\s*:\\s*\"([^\"]+)\"")
                                ?: extractFirstGroup(html, "(/s/player/[a-zA-Z0-9_-]+/[^\"'\\\\\\s]+\\.js)")
                        )?.let { path ->
                            lastDiscoveredPlayerJsPath = path
                            return path
                        }
                    }
                }
            }
        }
        runCatching {
            val req = Request.Builder()
                .url("https://www.youtube.com/iframe_api")
                .header("User-Agent", DESKTOP_USER_AGENT)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val js = resp.body?.string().orEmpty()
                    normalizePlayerJsPath(
                        extractFirstGroup(js, "(/s/player/[a-zA-Z0-9_-]+/[^\"'\\\\\\s]+\\.js)")
                    )?.let { path ->
                        lastDiscoveredPlayerJsPath = path
                        return path
                    }
                }
            }
        }
        return null
    }

    fun setCustomMirrorUrl(rawUrl: String?) {
        val cleaned = rawUrl?.let { normalizeCustomMirrorUrl(it) }
            ?: rawUrl?.trim()?.trimEnd('/')?.takeIf {
                it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
            }
        customMirrorUrl = cleaned
        customMirrorHost = cleaned
    }

    fun getCustomMirrorUrl(): String? = customMirrorUrl

    fun setCustomMirrors(entries: List<CustomMirrorEntry>) {
        val normalized = entries.mapNotNull { entry ->
            normalizeCustomMirrorUrl(entry.origin)?.let { origin ->
                CustomMirrorEntry(origin = origin, kind = normalizeCustomMirrorKind(entry.kind))
            }
        }.distinctBy { it.origin.lowercase() }
        customMirrorEntries = normalized
    }

    fun getCustomMirrors(): List<CustomMirrorEntry> = customMirrorEntries

    fun setPreferredMaxVideoHeight(maxHeight: Int) {
        preferredMaxVideoHeight = maxHeight.coerceAtLeast(0)
    }

    suspend fun probeMirrorHealth(maxHostsPerGroup: Int = 5): List<MirrorHealthResult> = withContext(Dispatchers.IO) {
        runCatching { refreshLiveMirrorHostsIfNeeded() }
        val probeClient = httpClient.newBuilder()
            .connectTimeout(3500, TimeUnit.MILLISECONDS)
            .readTimeout(3500, TimeUnit.MILLISECONDS)
            .callTimeout(4500, TimeUnit.MILLISECONDS)
            .build()

        val customOriginKinds = linkedMapOf<String, String>()
        customMirrorEntries.forEach { entry ->
            val clean = extractOrigin(entry.origin) ?: entry.origin.trimEnd('/')
            customOriginKinds[clean.lowercase()] = normalizeCustomMirrorKind(entry.kind)
        }
        val activeCustomOrigin = customMirrorUrl?.trimEnd('/')?.lowercase()

        val targets = linkedMapOf<String, String>()
        // Always include every user-configured custom mirror regardless of maxHostsPerGroup.
        customMirrorEntries.forEach { entry ->
            val clean = entry.origin.trimEnd('/')
            targets.putIfAbsent(clean, normalizeCustomMirrorKind(entry.kind))
        }
        customMirrorUrl?.trimEnd('/')?.let { active ->
            val resolvedKind = customOriginKinds[active.lowercase()] ?: "Custom"
            targets.putIfAbsent(active, resolvedKind)
        }
        (cachedPipedHosts + DEFAULT_PIPED_API_HOSTS).distinct().take(maxHostsPerGroup).forEach {
            targets.putIfAbsent(it.trimEnd('/'), "Piped")
        }
        (cachedInvidiousHosts + DEFAULT_INVIDIOUS_HOSTS).distinct().take(maxHostsPerGroup).forEach {
            targets.putIfAbsent(it.trimEnd('/'), "Invidious")
        }
        (cachedCobaltHosts + DEFAULT_COBALT_API_HOSTS).distinct().take(maxHostsPerGroup.coerceAtMost(3)).forEach {
            targets.putIfAbsent(it.trimEnd('/'), "Cobalt")
        }

        val results = supervisorScope {
            targets.entries.map { (origin, kind) ->
                async {
                    val hostLabel = runCatching { java.net.URI(origin).host ?: origin }.getOrDefault(origin)
                    val isCustomEntry = origin.trimEnd('/').lowercase() in customOriginKinds ||
                        (activeCustomOrigin != null && origin.trimEnd('/').lowercase() == activeCustomOrigin)
                    val probeUrl = when (kind) {
                        "Invidious" -> "$origin/api/v1/stats"
                        "Piped" -> "$origin/streams/dQw4w9WgXcQ"
                        else -> origin
                    }
                    val startMs = System.nanoTime()
                    try {
                        val req = Request.Builder()
                            .url(probeUrl)
                            .get()
                            .header("User-Agent", DESKTOP_USER_AGENT)
                            .header("Accept", "application/json,text/html,*/*")
                            .build()
                        probeClient.newCall(req).execute().use { resp ->
                            val latency = ((System.nanoTime() - startMs) / 1_000_000L).coerceAtLeast(1L)
                            val online = when (kind) {
                                "Cobalt" -> resp.code in 200..405
                                else -> resp.isSuccessful
                            }
                            if (online) markMirrorHostSucceeded(origin)
                            MirrorHealthResult(
                                origin = origin,
                                hostLabel = hostLabel,
                                kind = kind,
                                isOnline = online,
                                latencyMs = latency,
                                httpCode = resp.code,
                                error = if (online) null else "HTTP ${resp.code}",
                                isCustom = isCustomEntry
                            )
                        }
                    } catch (e: Exception) {
                        MirrorHealthResult(
                            origin = origin,
                            hostLabel = hostLabel,
                            kind = kind,
                            isOnline = false,
                            latencyMs = -1L,
                            httpCode = 0,
                            error = (e.localizedMessage ?: e::class.java.simpleName).take(60),
                            isCustom = isCustomEntry
                        )
                    }
                }
            }.awaitAll()
        }

        results.sortedWith(
            compareByDescending<MirrorHealthResult> { it.isOnline }
                .thenBy { if (it.latencyMs > 0) it.latencyMs else Long.MAX_VALUE }
                .thenBy { it.kind }
        )
    }

    private val youtubeUrlPatterns = listOf(
        Pattern.compile("(?:(?:music\\.)?youtube\\.com/(?:watch\\?v=|shorts/|embed/|live/|track/)|youtu\\.be/)([A-Za-z0-9_-]{11})"),
        Pattern.compile("(?:(?:music\\.)?youtube\\.com|youtu\\.be).*?[?&]v=([A-Za-z0-9_-]{11})")
    )
    private val rawYoutubeIdPattern = Pattern.compile("^([A-Za-z0-9_-]{11})$")

    private val vimeoPattern = Pattern.compile("(?:player\\.)?vimeo\\.com/(?:channels/[^/]+/|groups/[^/]+/videos/|video/)?(\\d+)")
    private val dailymotionPattern = Pattern.compile("(?:dailymotion\\.com/(?:embed/)?video/|dai\\.ly/)([A-Za-z0-9]+)")
    private val streamablePattern = Pattern.compile("streamable\\.com/(?:e/)?([A-Za-z0-9]+)")
    private val archivePattern = Pattern.compile("archive\\.org/(?:details|embed)/([^/?#]+)")
    private val urlInTextPattern = Pattern.compile("(https?://[^\\s<>\"']+)", Pattern.CASE_INSENSITIVE)

    fun extractYouTubeId(input: String): String? {
        val trimmed = input.trim()
        for (pattern in youtubeUrlPatterns) {
            val matcher = pattern.matcher(trimmed)
            if (matcher.find()) {
                return matcher.group(1)
            }
        }
        val rawMatcher = rawYoutubeIdPattern.matcher(trimmed)
        if (rawMatcher.matches()) {
            val candidate = rawMatcher.group(1) ?: return null
            val hasDigit = candidate.any { it.isDigit() }
            val hasSymbol = candidate.any { it == '-' || it == '_' }
            val hasMixedCase = candidate.any { it.isUpperCase() } && candidate.any { it.isLowerCase() }
            if (hasDigit || hasSymbol || hasMixedCase) {
                return candidate
            }
        }
        return null
    }

    fun extractFirstUrl(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.isBlank()) return null
        val matcher = urlInTextPattern.matcher(trimmed)
        if (matcher.find()) {
            return matcher.group(1)?.trimEnd('.', ',', ';', ')', ']', '!')
        }
        if (looksLikeUrl(trimmed)) {
            return normalizeUrl(trimmed)
        }
        return null
    }

    fun isDirectMediaUrl(url: String): Boolean {
        val clean = url.trim().lowercase().substringBefore('?').substringBefore('#')
        return (clean.startsWith("http://") || clean.startsWith("https://")) &&
            (clean.endsWith(".mp4") ||
                clean.endsWith(".m4a") ||
                clean.endsWith(".mp3") ||
                clean.endsWith(".webm") ||
                clean.endsWith(".mkv") ||
                clean.endsWith(".mov") ||
                clean.endsWith(".m4v") ||
                clean.endsWith(".aac") ||
                clean.endsWith(".ogg") ||
                clean.endsWith(".opus") ||
                clean.endsWith(".wav") ||
                clean.endsWith(".flac") ||
                clean.endsWith(".m3u8"))
    }

    fun looksLikeUrl(input: String): Boolean {
        val trimmed = input.trim()
        if (trimmed.isBlank()) return false
        if (urlInTextPattern.matcher(trimmed).find()) return true
        if (trimmed.contains(' ')) return false
        if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) return true
        return trimmed.contains('.') && !trimmed.startsWith('.') && trimmed.substringAfter('.').length >= 2
    }

    fun normalizeUrl(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    suspend fun resolveInputUrl(rawInput: String): YouTubeFeedClip? = withContext(Dispatchers.IO) {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank()) return@withContext null

        // 1. Check YouTube ID or URL
        val videoId = extractYouTubeId(trimmed)
        if (videoId != null) {
            val isMusic = trimmed.contains("music.youtube.com", ignoreCase = true)
            val watchUrl = if (isMusic) "https://music.youtube.com/watch?v=$videoId" else "https://www.youtube.com/watch?v=$videoId"
            val oEmbed = fetchJsonOEmbed("https://www.youtube.com/oembed?url=${URLEncoder.encode(watchUrl, "UTF-8")}&format=json")
                ?: fetchJsonOEmbed("https://www.youtube.com/oembed?url=${URLEncoder.encode("https://www.youtube.com/watch?v=$videoId", "UTF-8")}&format=json")
            return@withContext YouTubeFeedClip(
                id = "yt_$videoId",
                title = oEmbed?.title ?: "YouTube Video ($videoId)",
                channelName = oEmbed?.author ?: "YouTube Channel",
                sourceUrl = watchUrl,
                directStreamUrl = null,
                embedUrl = "https://www.youtube.com/embed/$videoId?rel=0&modestbranding=1&playsinline=1",
                platformName = if (isMusic) "YouTube Music" else "YouTube",
                youtubeVideoId = videoId,
                thumbnailUrl = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
                isDirectDownloadable = false
            )
        }

        val url = extractFirstUrl(trimmed) ?: return@withContext null

        // 2. Direct media extension check
        if (isDirectMediaUrl(url)) {
            val probed = probeMediaHeaders(url)
            return@withContext buildDirectClip(
                url = url,
                mimeType = probed?.contentType,
                dispositionFileName = probed?.dispositionFileName
            )
        }

        // 3. Probe Content-Type header in case it's a direct CDN stream without file extension
        val probed = probeMediaHeaders(url)
        val probedMime = probed?.contentType
        if (probedMime != null && (probedMime.startsWith("video/") || probedMime.startsWith("audio/"))) {
            return@withContext buildDirectClip(
                url = url,
                mimeType = probedMime,
                dispositionFileName = probed.dispositionFileName
            )
        }

        // 4. Platform-specific resolvers (Vimeo, Dailymotion, Streamable, Internet Archive)
        resolveVimeo(url)?.let { return@withContext it }
        resolveDailymotion(url)?.let { return@withContext it }
        resolveStreamable(url)?.let { return@withContext it }
        resolveInternetArchive(url)?.let { return@withContext it }

        // 5. Generic Web Page / OpenGraph / HTML5 <video>/<audio> Extractor (TikTok, Reddit, SoundCloud, blogs, etc.)
        resolveGenericWebPage(url)
    }

    private fun buildDirectClip(
        url: String,
        mimeType: String? = null,
        dispositionFileName: String? = null
    ): YouTubeFeedClip {
        val cleanPath = url.substringBefore('?').substringBefore('#')
        val rawName = dispositionFileName?.takeIf { it.isNotBlank() }
            ?: runCatching { URLDecoder.decode(cleanPath.substringAfterLast('/'), "UTF-8") }
                .getOrDefault(cleanPath.substringAfterLast('/'))
                .ifBlank { "Media Stream" }
        val cleanTitle = rawName.substringBeforeLast('.')
            .replace('_', ' ')
            .replace('-', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { "Direct Stream" }
        val isAudio = cleanPath.endsWith(".mp3", true) ||
            cleanPath.endsWith(".m4a", true) ||
            cleanPath.endsWith(".aac", true) ||
            cleanPath.endsWith(".ogg", true) ||
            cleanPath.endsWith(".opus", true) ||
            cleanPath.endsWith(".wav", true) ||
            cleanPath.endsWith(".flac", true) ||
            dispositionFileName?.let {
                it.endsWith(".mp3", true) || it.endsWith(".m4a", true) || it.endsWith(".ogg", true)
            } == true ||
            mimeType?.startsWith("audio/") == true

        val host = runCatching { Uri.parse(url).host?.removePrefix("www.") }.getOrNull() ?: "Direct URL"
        return YouTubeFeedClip(
            id = "direct_${url.hashCode().toUInt()}",
            title = cleanTitle,
            channelName = host,
            sourceUrl = url,
            directStreamUrl = url,
            embedUrl = null,
            platformName = if (isAudio) "Direct Audio" else "Direct Video",
            youtubeVideoId = null,
            thumbnailUrl = null,
            publishedLabel = if (isAudio) "Audio Stream" else "Direct Stream",
            isDirectDownloadable = !cleanPath.endsWith(".m3u8", true)
        )
    }

    private data class ProbedMediaHeaders(
        val contentType: String?,
        val dispositionFileName: String?
    )

    private fun parseContentDispositionFileName(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val utf8Match = Pattern.compile("""filename\*=UTF-8''([^;]+)""", Pattern.CASE_INSENSITIVE).matcher(header)
        if (utf8Match.find()) {
            return runCatching { URLDecoder.decode(utf8Match.group(1), "UTF-8") }.getOrNull()?.trim('"', ' ')
        }
        val plainMatch = Pattern.compile("""filename=["']?([^"';]+)["']?""", Pattern.CASE_INSENSITIVE).matcher(header)
        return if (plainMatch.find()) plainMatch.group(1)?.trim('"', ' ') else null
    }

    private fun probeMediaHeaders(url: String): ProbedMediaHeaders? {
        val headResult = runCatching {
            val headReq = Request.Builder()
                .url(url)
                .head()
                .header("User-Agent", MOBILE_USER_AGENT)
                .build()
            httpClient.newCall(headReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    ProbedMediaHeaders(
                        contentType = resp.header("Content-Type")?.lowercase(),
                        dispositionFileName = parseContentDispositionFileName(resp.header("Content-Disposition"))
                    )
                } else null
            }
        }.getOrNull()
        if (headResult?.contentType != null &&
            (headResult.contentType.startsWith("video/") || headResult.contentType.startsWith("audio/"))
        ) {
            return headResult
        }

        // Fallback Range GET (1 byte) for CDNs that block HEAD with 403/405
        return runCatching {
            val rangeReq = Request.Builder()
                .url(url)
                .get()
                .header("Range", "bytes=0-0")
                .header("User-Agent", MOBILE_USER_AGENT)
                .build()
            httpClient.newCall(rangeReq).execute().use { resp ->
                if (resp.isSuccessful || resp.code == 206) {
                    ProbedMediaHeaders(
                        contentType = resp.header("Content-Type")?.lowercase() ?: headResult?.contentType,
                        dispositionFileName = parseContentDispositionFileName(resp.header("Content-Disposition"))
                            ?: headResult?.dispositionFileName
                    )
                } else headResult
            }
        }.getOrNull() ?: headResult
    }

    private fun resolveVimeo(url: String): YouTubeFeedClip? {
        val matcher = vimeoPattern.matcher(url)
        if (!matcher.find()) return null
        val vimeoId = matcher.group(1) ?: return null

        var configTitle: String? = null
        var configOwner: String? = null
        var configThumb: String? = null
        var configDuration = 0L
        var progressiveMp4: String? = null

        runCatching {
            val req = Request.Builder()
                .url("https://player.vimeo.com/video/$vimeoId/config")
                .header("User-Agent", MOBILE_USER_AGENT)
                .header("Referer", "https://vimeo.com/")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val json = JSONObject(resp.body?.string() ?: return@use)
                val videoObj = json.optJSONObject("video")
                configTitle = videoObj?.optString("title")?.takeIf { it.isNotBlank() }
                configOwner = videoObj?.optJSONObject("owner")?.optString("name")?.takeIf { it.isNotBlank() }
                configDuration = videoObj?.optLong("duration", 0L) ?: 0L
                val thumbs = videoObj?.optJSONObject("thumbs")
                configThumb = thumbs?.optString("1280")?.takeIf { it.isNotBlank() }
                    ?: thumbs?.optString("640")?.takeIf { it.isNotBlank() }
                    ?: thumbs?.optString("base")?.takeIf { it.isNotBlank() }

                val progressive = json.optJSONObject("request")
                    ?.optJSONObject("files")
                    ?.optJSONArray("progressive")
                if (progressive != null && progressive.length() > 0) {
                    var bestHeight = -1
                    for (i in 0 until progressive.length()) {
                        val item = progressive.optJSONObject(i) ?: continue
                        val mp4 = item.optString("url").takeIf { it.startsWith("http") } ?: continue
                        val h = item.optInt("height", 0)
                        // Prefer up to 1080p progressive MP4
                        if (progressiveMp4 == null || (h in 1..1080 && h > bestHeight)) {
                            progressiveMp4 = mp4
                            bestHeight = h
                        }
                    }
                }
            }
        }

        val encoded = URLEncoder.encode(url, "UTF-8")
        val oEmbed = if (configTitle == null || configThumb == null) {
            fetchJsonOEmbed("https://vimeo.com/api/oembed.json?url=$encoded")
        } else null

        return YouTubeFeedClip(
            id = "vimeo_$vimeoId",
            title = configTitle ?: oEmbed?.title ?: "Vimeo Clip #$vimeoId",
            channelName = configOwner ?: oEmbed?.author ?: "Vimeo",
            sourceUrl = url,
            directStreamUrl = progressiveMp4,
            embedUrl = "https://player.vimeo.com/video/$vimeoId?playsinline=1",
            platformName = "Vimeo",
            thumbnailUrl = configThumb ?: oEmbed?.thumbnailUrl,
            durationSeconds = if (configDuration > 0L) configDuration else (oEmbed?.durationSeconds ?: 0L),
            publishedLabel = if (progressiveMp4 != null) "Vimeo MP4 Ready" else "Vimeo",
            isDirectDownloadable = progressiveMp4 != null
        )
    }

    private fun resolveDailymotion(url: String): YouTubeFeedClip? {
        val matcher = dailymotionPattern.matcher(url)
        if (!matcher.find()) return null
        val dmId = matcher.group(1) ?: return null

        var metaTitle: String? = null
        var metaAuthor: String? = null
        var metaThumb: String? = null
        var metaDuration = 0L
        var metaDirectUrl: String? = null

        runCatching {
            val req = Request.Builder()
                .url("https://www.dailymotion.com/player/metadata/video/$dmId")
                .header("User-Agent", MOBILE_USER_AGENT)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val json = JSONObject(resp.body?.string() ?: return@use)
                metaTitle = json.optString("title").takeIf { it.isNotBlank() }
                metaAuthor = json.optJSONObject("owner")?.optString("screenname")?.takeIf { it.isNotBlank() }
                metaDuration = json.optLong("duration", 0L)
                val posters = json.optJSONObject("posters")
                metaThumb = posters?.optString("720")?.takeIf { it.isNotBlank() }
                    ?: posters?.optString("480")?.takeIf { it.isNotBlank() }
                val qualities = json.optJSONObject("qualities")
                val preferredKeys = listOf("720", "480", "380", "1080", "240")
                for (q in preferredKeys) {
                    val arr = qualities?.optJSONArray(q) ?: continue
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val type = obj.optString("type").lowercase()
                        val mediaUrl = obj.optString("url").takeIf { it.startsWith("http") } ?: continue
                        if (type.contains("mp4") || mediaUrl.contains(".mp4", ignoreCase = true)) {
                            metaDirectUrl = mediaUrl
                            break
                        }
                    }
                    if (metaDirectUrl != null) break
                }
            }
        }

        val encoded = URLEncoder.encode(url, "UTF-8")
        val oEmbed = if (metaTitle == null || metaThumb == null) {
            fetchJsonOEmbed("https://www.dailymotion.com/services/oembed?url=$encoded")
        } else null

        return YouTubeFeedClip(
            id = "dm_$dmId",
            title = metaTitle ?: oEmbed?.title ?: "Dailymotion Video ($dmId)",
            channelName = metaAuthor ?: oEmbed?.author ?: "Dailymotion",
            sourceUrl = url,
            directStreamUrl = metaDirectUrl,
            embedUrl = "https://www.dailymotion.com/embed/video/$dmId",
            platformName = "Dailymotion",
            thumbnailUrl = metaThumb ?: oEmbed?.thumbnailUrl,
            durationSeconds = metaDuration,
            publishedLabel = if (metaDirectUrl != null) "Dailymotion MP4 Ready" else "Dailymotion",
            isDirectDownloadable = metaDirectUrl != null
        )
    }

    private fun resolveStreamable(url: String): YouTubeFeedClip? {
        val matcher = streamablePattern.matcher(url)
        if (!matcher.find()) return null
        val code = matcher.group(1) ?: return null
        return runCatching {
            val req = Request.Builder()
                .url("https://api.streamable.com/videos/$code")
                .header("User-Agent", MOBILE_USER_AGENT)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val json = JSONObject(resp.body?.string() ?: return@use null)
                val title = json.optString("title").ifBlank { "Streamable Clip ($code)" }
                val thumb = json.optString("thumbnail_url").let {
                    if (it.startsWith("//")) "https:$it" else it
                }.takeIf { it.isNotBlank() }
                val files = json.optJSONObject("files")
                val mp4Url = files?.optJSONObject("mp4")?.optString("url")
                    ?.takeIf { it.isNotBlank() }
                    ?: files?.optJSONObject("mp4-mobile")?.optString("url")?.takeIf { it.isNotBlank() }

                YouTubeFeedClip(
                    id = "streamable_$code",
                    title = title,
                    channelName = "Streamable",
                    sourceUrl = url,
                    directStreamUrl = mp4Url,
                    embedUrl = "https://streamable.com/e/$code",
                    platformName = "Streamable",
                    thumbnailUrl = thumb,
                    publishedLabel = if (mp4Url != null) "MP4 Ready" else "Streamable",
                    isDirectDownloadable = mp4Url != null
                )
            }
        }.getOrNull()
    }

    private fun resolveInternetArchive(url: String): YouTubeFeedClip? {
        val matcher = archivePattern.matcher(url)
        if (!matcher.find()) return null
        val identifier = matcher.group(1) ?: return null
        return runCatching {
            val req = Request.Builder()
                .url("https://archive.org/metadata/$identifier")
                .header("User-Agent", MOBILE_USER_AGENT)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val json = JSONObject(resp.body?.string() ?: return@use null)
                val meta = json.optJSONObject("metadata")
                val title = meta?.optString("title")?.ifBlank { null } ?: identifier
                val creator = meta?.optString("creator")?.ifBlank { null } ?: "Internet Archive"
                val files = json.optJSONArray("files") ?: JSONArray()

                var mp4File: String? = null
                var mp3File: String? = null
                for (i in 0 until files.length()) {
                    val f = files.optJSONObject(i) ?: continue
                    val name = f.optString("name")
                    if (mp4File == null && name.endsWith(".mp4", ignoreCase = true)) {
                        mp4File = name
                    }
                    if (mp3File == null && name.endsWith(".mp3", ignoreCase = true)) {
                        mp3File = name
                    }
                }
                val chosenFile = mp4File ?: mp3File
                val directUrl = chosenFile?.let {
                    val encodedName = URLEncoder.encode(it, "UTF-8").replace("+", "%20")
                    "https://archive.org/download/$identifier/$encodedName"
                }

                YouTubeFeedClip(
                    id = "archive_${identifier.hashCode().toUInt()}",
                    title = title,
                    channelName = creator,
                    sourceUrl = url,
                    directStreamUrl = directUrl,
                    embedUrl = if (directUrl == null) "https://archive.org/embed/$identifier" else null,
                    platformName = "Archive.org",
                    thumbnailUrl = "https://archive.org/services/img/$identifier",
                    publishedLabel = if (mp4File != null) "MP4 Ready" else if (mp3File != null) "MP3 Ready" else "Archive",
                    isDirectDownloadable = directUrl != null
                )
            }
        }.getOrNull()
    }

    private fun resolveGenericWebPage(url: String): YouTubeFeedClip {
        val host = runCatching { Uri.parse(url).host?.removePrefix("www.") }.getOrNull() ?: "Web Link"
        val platformLabel = host.substringBefore('.').replaceFirstChar { it.uppercase() }

        val scraped = scrapeHtmlMediaMetadata(url)
        val oEmbedUrl = scraped?.oEmbedEndpoint ?: buildPlatformOEmbedFallback(url, host)
        val oEmbed = oEmbedUrl?.let { fetchJsonOEmbed(it) }

        val title = scraped?.title?.takeIf { it.isNotBlank() }
            ?: oEmbed?.title?.takeIf { it.isNotBlank() }
            ?: "$platformLabel Clip"
        val author = scraped?.siteName?.takeIf { it.isNotBlank() }
            ?: oEmbed?.author?.takeIf { it.isNotBlank() }
            ?: host
        val thumb = scraped?.thumbnailUrl ?: oEmbed?.thumbnailUrl
        val directMedia = scraped?.directMediaUrl
        val embedIframe = oEmbed?.iframeSrc ?: scraped?.embedIframeUrl

        return YouTubeFeedClip(
            id = "web_${url.hashCode().toUInt()}",
            title = title,
            channelName = author,
            sourceUrl = url,
            directStreamUrl = directMedia,
            embedUrl = embedIframe,
            platformName = platformLabel,
            thumbnailUrl = thumb,
            durationSeconds = oEmbed?.durationSeconds ?: 0L,
            publishedLabel = if (directMedia != null) "Direct Media" else platformLabel,
            isDirectDownloadable = directMedia != null
        )
    }

    private fun buildPlatformOEmbedFallback(url: String, host: String): String? {
        val encoded = URLEncoder.encode(url, "UTF-8")
        return when {
            host.contains("soundcloud.com") -> "https://soundcloud.com/oembed?format=json&url=$encoded"
            host.contains("tiktok.com") -> "https://www.tiktok.com/oembed?url=$encoded"
            host.contains("reddit.com") -> "https://www.reddit.com/oembed?url=$encoded"
            else -> null
        }
    }

    private data class OEmbedMeta(
        val title: String?,
        val author: String?,
        val thumbnailUrl: String?,
        val durationSeconds: Long = 0L,
        val iframeSrc: String? = null
    )

    private fun fetchJsonOEmbed(endpoint: String): OEmbedMeta? {
        return runCatching {
            val request = Request.Builder()
                .url(endpoint)
                .header("User-Agent", MOBILE_USER_AGENT)
                .build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val body = response.body?.string() ?: return@use null
                val json = JSONObject(body)
                val html = json.optString("html")
                val iframeSrc = if (html.isNotBlank()) {
                    val m = Pattern.compile("""src=["']([^"']+)["']""").matcher(html)
                    if (m.find()) m.group(1) else null
                } else null

                OEmbedMeta(
                    title = json.optString("title").takeIf { it.isNotBlank() },
                    author = json.optString("author_name").takeIf { it.isNotBlank() },
                    thumbnailUrl = json.optString("thumbnail_url").takeIf { it.isNotBlank() },
                    durationSeconds = json.optLong("duration", 0L),
                    iframeSrc = iframeSrc
                )
            }
        }.getOrNull()
    }

    private data class ScrapedPageMedia(
        val title: String?,
        val siteName: String?,
        val thumbnailUrl: String?,
        val directMediaUrl: String?,
        val oEmbedEndpoint: String?,
        val embedIframeUrl: String? = null
    )

    private fun scrapeHtmlMediaMetadata(pageUrl: String): ScrapedPageMedia? {
        return runCatching {
            val request = Request.Builder()
                .url(pageUrl)
                .header("User-Agent", MOBILE_USER_AGENT)
                .build()
            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                if (contentType.startsWith("video/") || contentType.startsWith("audio/")) {
                    return@use ScrapedPageMedia(null, null, null, pageUrl, null)
                }
                if (!contentType.contains("html") && contentType.isNotBlank()) return@use null
                val html = resp.body?.string()?.take(350_000) ?: return@use null

                val ogTitle = extractMetaContent(html, "og:title")
                    ?: extractHtmlTitle(html)
                val siteName = extractMetaContent(html, "og:site_name")
                val ogImage = extractMetaContent(html, "og:image")
                    ?: extractMetaContent(html, "twitter:image")
                val ogVideo = extractMetaContent(html, "og:video:secure_url")
                    ?: extractMetaContent(html, "og:video:url")
                    ?: extractMetaContent(html, "og:video")
                    ?: extractMetaContent(html, "twitter:player:stream")
                    ?: extractMetaContent(html, "og:audio:secure_url")
                    ?: extractMetaContent(html, "og:audio")

                val mediaTagUrl = extractVideoOrAudioTagSrc(html)
                val jsonLdUrl = extractJsonLdContentUrl(html)
                val regexMediaUrl = extractDirectMediaRegex(html)

                val candidateDirect = listOfNotNull(ogVideo, mediaTagUrl, jsonLdUrl, regexMediaUrl)
                    .map { resolveRelativeUrl(pageUrl, it) }
                    .firstOrNull {
                        isDirectMediaUrl(it) ||
                            it.contains(".mp4", true) ||
                            it.contains(".mp3", true) ||
                            it.contains(".m4a", true) ||
                            it.contains(".webm", true)
                    }

                val oEmbedEndpoint = extractOEmbedLink(html)
                val embedIframe = extractMetaContent(html, "twitter:player")
                    ?: extractPlayerIframeSrc(html)

                ScrapedPageMedia(
                    title = ogTitle?.let(::decodeHtmlEntities),
                    siteName = siteName?.let(::decodeHtmlEntities),
                    thumbnailUrl = ogImage?.let { resolveRelativeUrl(pageUrl, it) },
                    directMediaUrl = candidateDirect,
                    oEmbedEndpoint = oEmbedEndpoint?.let { resolveRelativeUrl(pageUrl, it) },
                    embedIframeUrl = embedIframe?.let { resolveRelativeUrl(pageUrl, it) }
                )
            }
        }.getOrNull()
    }

    private fun extractMetaContent(html: String, propertyName: String): String? {
        val escaped = Pattern.quote(propertyName)
        val p1 = Pattern.compile("""<meta[^>]+(?:property|name)=["']$escaped["'][^>]+content=["']([^"']+)["']""", Pattern.CASE_INSENSITIVE)
        val m1 = p1.matcher(html)
        if (m1.find()) return m1.group(1)

        val p2 = Pattern.compile("""<meta[^>]+content=["']([^"']+)["'][^>]+(?:property|name)=["']$escaped["']""", Pattern.CASE_INSENSITIVE)
        val m2 = p2.matcher(html)
        if (m2.find()) return m2.group(1)
        return null
    }

    private fun extractHtmlTitle(html: String): String? {
        val m = Pattern.compile("""<title[^>]*>(.*?)</title>""", Pattern.CASE_INSENSITIVE or Pattern.DOTALL).matcher(html)
        return if (m.find()) m.group(1)?.trim() else null
    }

    private fun extractVideoOrAudioTagSrc(html: String): String? {
        val patterns = listOf(
            Pattern.compile("""<(?:video|audio|source)[^>]+src=["']([^"']+)["']""", Pattern.CASE_INSENSITIVE)
        )
        for (p in patterns) {
            val m = p.matcher(html)
            if (m.find()) return m.group(1)
        }
        return null
    }

    private fun extractJsonLdContentUrl(html: String): String? {
        val p = Pattern.compile(""""contentUrl"\s*:\s*"([^"]+)"""", Pattern.CASE_INSENSITIVE)
        val m = p.matcher(html)
        return if (m.find()) m.group(1)?.replace("\\/", "/") else null
    }

    private fun extractPlayerIframeSrc(html: String): String? {
        val p = Pattern.compile("""<iframe[^>]+src=["']([^"']+(?:vimeo|dailymotion|streamable|embed|player)[^"']*)["']""", Pattern.CASE_INSENSITIVE)
        val m = p.matcher(html)
        return if (m.find()) m.group(1) else null
    }

    private fun extractDirectMediaRegex(html: String): String? {
        val normalized = html.replace("\\/", "/")
        val p = Pattern.compile("""https?://[^"'\s<>\\]+\.(?:mp4|m4a|mp3|webm|mkv|mov)(?:\?[^"'\s<>\\]*)?""", Pattern.CASE_INSENSITIVE)
        val m = p.matcher(normalized)
        return if (m.find()) m.group(0) else null
    }

    private fun extractOEmbedLink(html: String): String? {
        val p = Pattern.compile("""<link[^>]+type=["']application/json\+oembed["'][^>]+href=["']([^"']+)["']""", Pattern.CASE_INSENSITIVE)
        val m = p.matcher(html)
        return if (m.find()) m.group(1) else null
    }

    private fun resolveRelativeUrl(baseUrl: String, target: String): String {
        val trimmed = target.trim()
        return when {
            trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true) -> trimmed
            trimmed.startsWith("//") -> "https:$trimmed"
            else -> runCatching { java.net.URI(baseUrl).resolve(trimmed).toString() }.getOrDefault(trimmed)
        }
    }

    private fun decodeHtmlEntities(input: String): String {
        return input
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&#x27;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .trim()
    }

    suspend fun fetchCuratedYouTubeFeeds(): List<YouTubeFeedClip> = withContext(Dispatchers.IO) {
        val channelIds = listOf(
            "UCSMOQeBJ2RAnuFungnQOxLg", // Blender Studio
            "UCLA_DiR1FfKNvjuUpBHmylQ", // NASA
            "UCsooa4yRKGN_zEE8iknghZA", // TED-Ed
            "UC4eYXhJI4-7wSWc8UNRwD4A"  // NPR Music
        )
        coroutineScope {
            channelIds.map { channelId ->
                async { fetchChannelRss(channelId) }
            }.awaitAll().flatten().take(24)
        }
    }

    private fun fetchChannelRss(channelId: String): List<YouTubeFeedClip> {
        return runCatching {
            val request = Request.Builder()
                .url("https://www.youtube.com/feeds/videos.xml?channel_id=$channelId")
                .header("User-Agent", MOBILE_USER_AGENT)
                .build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return emptyList()
                val xml = response.body?.string() ?: return emptyList()
                parseYouTubeRss(xml)
            }
        }.getOrElse { emptyList() }
    }

    private fun parseYouTubeRss(xml: String): List<YouTubeFeedClip> {
        val results = mutableListOf<YouTubeFeedClip>()
        val parser = Xml.newPullParser()
        parser.setInput(StringReader(xml))
        var eventType = parser.eventType
        var inEntry = false
        var currentTag = ""
        var videoId = ""
        var title = ""
        var author = ""
        var published = ""

        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    currentTag = parser.name
                    if (currentTag == "entry") {
                        inEntry = true
                        videoId = ""
                        title = ""
                        author = ""
                        published = ""
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inEntry) {
                        val text = parser.text.orEmpty().trim()
                        if (text.isNotEmpty()) {
                            when (currentTag) {
                                "yt:videoId", "videoId" -> videoId = text
                                "title" -> if (title.isEmpty()) title = text
                                "name" -> if (author.isEmpty()) author = text
                                "published" -> if (published.isEmpty()) published = text.take(10)
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "entry" && inEntry) {
                        if (videoId.isNotBlank() && title.isNotBlank()) {
                            results.add(
                                YouTubeFeedClip(
                                    id = "yt_$videoId",
                                    title = title,
                                    channelName = author.ifBlank { "YouTube" },
                                    sourceUrl = "https://www.youtube.com/watch?v=$videoId",
                                    embedUrl = "https://www.youtube.com/embed/$videoId?rel=0&modestbranding=1&playsinline=1",
                                    platformName = "YouTube",
                                    youtubeVideoId = videoId,
                                    thumbnailUrl = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
                                    publishedLabel = published
                                )
                            )
                        }
                        inEntry = false
                    }
                    currentTag = ""
                }
            }
            eventType = parser.next()
        }
        return results.take(6)
    }

    suspend fun searchYouTube(query: String): List<YouTubeFeedClip> = withContext(Dispatchers.IO) {
        searchYouTubeExtended(query).clips
    }

    suspend fun searchYouTubeExtended(query: String): YouTubeSearchResult = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return@withContext YouTubeSearchResult(emptyList(), null)

        var result = searchYouTubeInnerTubeExtended(trimmed)
        if (result.clips.isEmpty()) {
            result = searchYouTubeHtmlFallbackExtended(trimmed)
        }
        // Pre-fetch one continuation page so artist queries return 30-40+ results immediately
        val token = result.continuationToken
        if (result.clips.isNotEmpty() && result.clips.size < 30 && !token.isNullOrBlank()) {
            val page2 = fetchSearchContinuation(token)
            if (page2.clips.isNotEmpty()) {
                val combined = (result.clips + page2.clips).distinctBy { it.id }
                result = YouTubeSearchResult(
                    clips = combined,
                    continuationToken = page2.continuationToken
                )
            }
        }
        result
    }

    suspend fun searchYouTubeMusicSongsExtended(query: String): YouTubeSearchResult = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return@withContext YouTubeSearchResult(emptyList(), null, isYtMusic = true)

        // 1. Primary: real YouTube Music InnerTube (WEB_REMIX) with Songs filter
        val ytMusicResult = searchYouTubeMusicInnerTubeExtended(trimmed, YTM_SONGS_FILTER_PARAMS)
        if (ytMusicResult.clips.isNotEmpty()) {
            val ordered = partitionAudioBeforeVideoClips(ytMusicResult.clips, trimmed)
            return@withContext ytMusicResult.copy(clips = ordered, isYtMusic = true)
        }

        // 2. Secondary fallback: Piped /search?filter=music_songs across custom + cached + default hosts
        val pipedSongs = searchPipedMusicSongs(trimmed)
        if (pipedSongs.isNotEmpty()) {
            val ordered = partitionAudioBeforeVideoClips(pipedSongs, trimmed)
            return@withContext YouTubeSearchResult(clips = ordered, continuationToken = null, isYtMusic = true)
        }

        // 3. Tertiary fallback: YouTube WEB search re-ranked strictly for audio tracks over video clips
        val audioQuery = if (hasAudioHint(trimmed)) trimmed else "$trimmed official audio"
        val primaryWeb = searchYouTubeInnerTubeExtended(audioQuery)
        val combinedClips = if (primaryWeb.clips.size < 12 && audioQuery != trimmed) {
            val plainWeb = searchYouTubeInnerTubeExtended(trimmed)
            (primaryWeb.clips + plainWeb.clips).distinctBy { it.id }
        } else {
            primaryWeb.clips
        }
        val finalFallbackClips = if (combinedClips.isEmpty()) {
            searchYouTubeHtmlFallbackExtended(audioQuery).clips
        } else {
            combinedClips
        }
        YouTubeSearchResult(
            clips = rankYouTubeAudioResults(finalFallbackClips, trimmed),
            continuationToken = primaryWeb.continuationToken,
            isYtMusic = false
        )
    }

    suspend fun fetchYouTubeMusicContinuation(token: String): YouTubeSearchResult = withContext(Dispatchers.IO) {
        val trimmedToken = token.trim()
        if (trimmedToken.isBlank()) return@withContext YouTubeSearchResult(emptyList(), null, isYtMusic = true)
        runCatching {
            val payload = JSONObject().apply {
                put("continuation", trimmedToken)
                put(
                    "context",
                    JSONObject().apply {
                        put(
                            "client",
                            JSONObject().apply {
                                put("clientName", "WEB_REMIX")
                                put("clientVersion", WEB_REMIX_CLIENT_VERSION)
                                put("hl", "en")
                                put("gl", "US")
                            }
                        )
                    }
                )
            }.toString()

            val requestBuilder = Request.Builder()
                .url("https://music.youtube.com/youtubei/v1/search?prettyPrint=false")
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("User-Agent", DESKTOP_USER_AGENT)
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Origin", "https://music.youtube.com")
                .header("Referer", "https://music.youtube.com/")
                .header("X-YouTube-Client-Name", "67")
                .header("X-YouTube-Client-Version", WEB_REMIX_CLIENT_VERSION)

            val cookie = getYouTubeCookieHeader()
            if (!cookie.isNullOrBlank()) {
                requestBuilder.header("Cookie", cookie)
            }

            httpClient.newCall(requestBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) return@use YouTubeSearchResult(emptyList(), null, isYtMusic = true)
                val body = response.body?.string() ?: return@use YouTubeSearchResult(emptyList(), null, isYtMusic = true)
                parseYouTubeMusicSearchJsonExtended(body)
            }
        }.getOrElse { YouTubeSearchResult(emptyList(), null, isYtMusic = true) }
    }

    suspend fun findYouTubeMusicAlternative(
        title: String,
        channelName: String = "",
        excludeVideoId: String? = null
    ): YouTubeFeedClip? = withContext(Dispatchers.IO) {
        val cleanedTitle = cleanTitleForAudioLookup(title)
        if (cleanedTitle.isBlank()) return@withContext null
        val cleanedArtist = channelName.trim()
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
        val result = searchYouTubeMusicSongsExtended(query)
        if (result.clips.isEmpty()) return@withContext null
        val ranked = rankYouTubeAudioResults(result.clips, query)
        if (!excludeVideoId.isNullOrBlank()) {
            ranked.firstOrNull {
                !it.youtubeVideoId.equals(excludeVideoId, ignoreCase = true)
            } ?: ranked.firstOrNull()
        } else {
            ranked.firstOrNull()
        }
    }

    private fun searchYouTubeMusicInnerTubeExtended(query: String, params: String?): YouTubeSearchResult {
        return runCatching {
            val payload = JSONObject().apply {
                put("query", query)
                if (!params.isNullOrBlank()) {
                    put("params", URLDecoder.decode(params, "UTF-8"))
                }
                put(
                    "context",
                    JSONObject().apply {
                        put(
                            "client",
                            JSONObject().apply {
                                put("clientName", "WEB_REMIX")
                                put("clientVersion", WEB_REMIX_CLIENT_VERSION)
                                put("hl", "en")
                                put("gl", "US")
                            }
                        )
                    }
                )
            }.toString()

            val requestBuilder = Request.Builder()
                .url("https://music.youtube.com/youtubei/v1/search?prettyPrint=false")
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("User-Agent", DESKTOP_USER_AGENT)
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Origin", "https://music.youtube.com")
                .header("Referer", "https://music.youtube.com/")
                .header("X-YouTube-Client-Name", "67")
                .header("X-YouTube-Client-Version", WEB_REMIX_CLIENT_VERSION)

            val cookie = getYouTubeCookieHeader()
            if (!cookie.isNullOrBlank()) {
                requestBuilder.header("Cookie", cookie)
            }

            httpClient.newCall(requestBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) return@use YouTubeSearchResult(emptyList(), null, isYtMusic = true)
                val body = response.body?.string() ?: return@use YouTubeSearchResult(emptyList(), null, isYtMusic = true)
                parseYouTubeMusicSearchJsonExtended(body)
            }
        }.getOrElse { YouTubeSearchResult(emptyList(), null, isYtMusic = true) }
    }

    private fun searchPipedMusicSongs(query: String): List<YouTubeFeedClip> {
        val hosts = (customHostsByKind("Piped") + cachedPipedHosts + DEFAULT_PIPED_API_HOSTS)
            .map { it.trim().trimEnd('/') }
            .filter { it.startsWith("http") }
            .distinct()
            .take(5)
        if (hosts.isEmpty()) return emptyList()
        val encoded = URLEncoder.encode(query, "UTF-8")
        val fastClient = httpClient.newBuilder()
            .connectTimeout(3500, TimeUnit.MILLISECONDS)
            .readTimeout(4500, TimeUnit.MILLISECONDS)
            .callTimeout(5500, TimeUnit.MILLISECONDS)
            .build()
        for (host in hosts) {
            val parsed = runCatching {
                val request = Request.Builder()
                    .url("$host/search?q=$encoded&filter=music_songs")
                    .header("User-Agent", DESKTOP_USER_AGENT)
                    .header("Accept", "application/json")
                    .build()
                fastClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use emptyList()
                    val body = response.body?.string() ?: return@use emptyList()
                    parsePipedMusicSearchJson(body)
                }
            }.getOrDefault(emptyList())
            if (parsed.isNotEmpty()) return parsed
        }
        return emptyList()
    }

    internal fun parseYouTubeMusicSearchJsonExtended(jsonText: String): YouTubeSearchResult {
        return runCatching {
            val root = Json.parseToJsonElement(jsonText) as? JsonObject
                ?: return@runCatching YouTubeSearchResult(emptyList(), null, isYtMusic = true)
            val results = mutableListOf<YouTubeFeedClip>()
            val seenIds = HashSet<String>()
            collectYtMusicRenderers(root, results, seenIds, maxItems = 60)
            val continuation = extractYtMusicContinuationToken(root)
            YouTubeSearchResult(results, continuation, isYtMusic = true)
        }.getOrElse { YouTubeSearchResult(emptyList(), null, isYtMusic = true) }
    }

    private fun collectYtMusicRenderers(
        node: JsonElement?,
        out: MutableList<YouTubeFeedClip>,
        seenIds: MutableSet<String>,
        maxItems: Int
    ) {
        if (out.size >= maxItems || node == null) return
        when (node) {
            is JsonObject -> {
                val renderer = node["musicResponsiveListItemRenderer"] as? JsonObject
                if (renderer != null) {
                    parseMusicResponsiveListItemRenderer(renderer)?.let { clip ->
                        if (seenIds.add(clip.id)) {
                            out.add(clip)
                        }
                    }
                    if (out.size >= maxItems) return
                }
                for ((key, value) in node) {
                    if (out.size >= maxItems) break
                    if (key == "musicResponsiveListItemRenderer") continue
                    collectYtMusicRenderers(value, out, seenIds, maxItems)
                }
            }
            is JsonArray -> {
                for (item in node) {
                    if (out.size >= maxItems) break
                    collectYtMusicRenderers(item, out, seenIds, maxItems)
                }
            }
            else -> Unit
        }
    }

    private fun parseMusicResponsiveListItemRenderer(renderer: JsonObject): YouTubeFeedClip? {
        val playlistVideoId = ((renderer["playlistItemData"] as? JsonObject)
            ?.get("videoId") as? JsonPrimitive)?.contentOrNull?.trim()
        val overlayVideoId = (((((renderer["overlay"] as? JsonObject)
            ?.get("musicItemThumbnailOverlayRenderer") as? JsonObject)
            ?.get("content") as? JsonObject)
            ?.get("musicPlayButtonRenderer") as? JsonObject)
            ?.get("playNavigationEndpoint") as? JsonObject)
            ?.get("watchEndpoint")
            ?.let { (it as? JsonObject)?.get("videoId") as? JsonPrimitive }
            ?.contentOrNull?.trim()
        val flexColumns = renderer["flexColumns"] as? JsonArray ?: return null
        val col0Text = ((flexColumns.getOrNull(0) as? JsonObject)
            ?.get("musicResponsiveListItemFlexColumnRenderer") as? JsonObject)
            ?.get("text") as? JsonObject
        val col0NavVideoId = (((((col0Text?.get("runs") as? JsonArray)
            ?.getOrNull(0) as? JsonObject)
            ?.get("navigationEndpoint") as? JsonObject)
            ?.get("watchEndpoint") as? JsonObject)
            ?.get("videoId") as? JsonPrimitive)
            ?.contentOrNull?.trim()

        val videoId = listOfNotNull(playlistVideoId, overlayVideoId, col0NavVideoId)
            .firstOrNull { it.length == 11 }
            ?: return null

        val title = extractRunsText(col0Text).ifBlank { return null }

        val metaParts = mutableListOf<String>()
        for (idx in 1 until flexColumns.size) {
            val textObj = ((flexColumns.getOrNull(idx) as? JsonObject)
                ?.get("musicResponsiveListItemFlexColumnRenderer") as? JsonObject)
                ?.get("text") as? JsonObject
            val raw = extractRunsText(textObj)
            if (raw.isNotBlank()) {
                raw.split("•", "·")
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .forEach { metaParts.add(it) }
            }
        }

        val durationRegex = Regex("^\\d{1,2}:\\d{2}(:\\d{2})?$")
        val typeLabels = setOf("song", "video", "single", "ep", "album", "podcast", "episode")
        var durationSeconds = 0L
        var artistName = ""
        val extraLabels = mutableListOf<String>()
        for (part in metaParts) {
            val lower = part.lowercase()
            when {
                durationSeconds == 0L && durationRegex.matches(part) -> {
                    durationSeconds = parseDurationText(part)
                }
                lower in typeLabels -> continue
                artistName.isBlank() -> artistName = part
                else -> extraLabels.add(part)
            }
        }

        val thumbnails = (((renderer["thumbnail"] as? JsonObject)
            ?.get("musicThumbnailRenderer") as? JsonObject)
            ?.get("thumbnail") as? JsonObject)
            ?.get("thumbnails") as? JsonArray
        val rawThumb = if (!thumbnails.isNullOrEmpty()) {
            ((thumbnails.lastOrNull() as? JsonObject)?.get("url") as? JsonPrimitive)?.contentOrNull.orEmpty()
        } else ""
        val thumbUrl = when {
            rawThumb.startsWith("//") -> "https:$rawThumb"
            rawThumb.startsWith("http") -> rawThumb
            else -> "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        }

        return YouTubeFeedClip(
            id = "yt_$videoId",
            title = title,
            channelName = artistName.ifBlank { "YouTube Music" },
            sourceUrl = "https://music.youtube.com/watch?v=$videoId",
            embedUrl = "https://www.youtube.com/embed/$videoId?rel=0&modestbranding=1&playsinline=1",
            platformName = "YouTube Music",
            youtubeVideoId = videoId,
            thumbnailUrl = thumbUrl,
            durationSeconds = durationSeconds,
            publishedLabel = extraLabels.joinToString(" • ")
        )
    }

    private fun extractYtMusicContinuationToken(node: JsonElement?): String? {
        if (node == null) return null
        when (node) {
            is JsonObject -> {
                val nextCont = (node["nextContinuationData"] as? JsonObject)
                    ?.get("continuation") as? JsonPrimitive
                val nextToken = nextCont?.contentOrNull?.takeIf { it.isNotBlank() }
                if (nextToken != null) return nextToken
                val contItem = node["continuationItemRenderer"] as? JsonObject
                if (contItem != null) {
                    val token = (((contItem["continuationEndpoint"] as? JsonObject)
                        ?.get("continuationCommand") as? JsonObject)
                        ?.get("token") as? JsonPrimitive)
                        ?.contentOrNull?.takeIf { it.isNotBlank() }
                    if (token != null) return token
                }
                for ((key, value) in node) {
                    if (key == "nextContinuationData" || key == "continuationItemRenderer") continue
                    val token = extractYtMusicContinuationToken(value)
                    if (token != null) return token
                }
            }
            is JsonArray -> {
                for (item in node) {
                    val token = extractYtMusicContinuationToken(item)
                    if (token != null) return token
                }
            }
            else -> Unit
        }
        return null
    }

    internal fun parsePipedMusicSearchJson(jsonText: String): List<YouTubeFeedClip> {
        return runCatching {
            val root = Json.parseToJsonElement(jsonText) as? JsonObject ?: return@runCatching emptyList()
            val items = root["items"] as? JsonArray ?: return@runCatching emptyList()
            val results = mutableListOf<YouTubeFeedClip>()
            val seenIds = HashSet<String>()
            for (elem in items) {
                val obj = elem as? JsonObject ?: continue
                val url = (obj["url"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                val videoId = extractVideoIdFromPipedUrl(url) ?: continue
                if (videoId.length != 11) continue
                val title = (obj["title"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                if (title.isBlank()) continue
                val artist = (obj["uploaderName"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                    .ifBlank { "YouTube Music" }
                val rawThumb = (obj["thumbnail"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                val thumbUrl = when {
                    rawThumb.startsWith("//") -> "https:$rawThumb"
                    rawThumb.startsWith("http") -> rawThumb
                    else -> "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
                }
                val duration = (obj["duration"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                val id = "yt_$videoId"
                if (seenIds.add(id)) {
                    results.add(
                        YouTubeFeedClip(
                            id = id,
                            title = title,
                            channelName = artist,
                            sourceUrl = "https://music.youtube.com/watch?v=$videoId",
                            embedUrl = "https://www.youtube.com/embed/$videoId?rel=0&modestbranding=1&playsinline=1",
                            platformName = "YouTube Music",
                            youtubeVideoId = videoId,
                            thumbnailUrl = thumbUrl,
                            durationSeconds = duration,
                            publishedLabel = ""
                        )
                    )
                }
            }
            results
        }.getOrDefault(emptyList())
    }

    private fun extractVideoIdFromPipedUrl(url: String): String? {
        if (url.isBlank()) return null
        val match = Regex("[?&]v=([A-Za-z0-9_-]{11})").find(url)
        if (match != null) return match.groupValues[1]
        val shortMatch = Regex("youtu\\.be/([A-Za-z0-9_-]{11})").find(url)
        return shortMatch?.groupValues?.get(1)
    }

    private fun searchYouTubeInnerTube(query: String): List<YouTubeFeedClip> {
        return searchYouTubeInnerTubeExtended(query).clips
    }

    private fun searchYouTubeInnerTubeExtended(query: String): YouTubeSearchResult {
        return runCatching {
            val payload = JSONObject().apply {
                put("query", query)
                put(
                    "context",
                    JSONObject().apply {
                        put(
                            "client",
                            JSONObject().apply {
                                put("clientName", "WEB")
                                put("clientVersion", WEB_CLIENT_VERSION)
                                put("hl", "en")
                                put("gl", "US")
                            }
                        )
                    }
                )
            }.toString()

            val cookie = getYouTubeCookieHeader()
            val sapisidAuth = cookie?.let { buildSapisidAuthHeader(it) }
            val requestBuilder = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/search?prettyPrint=false")
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("User-Agent", DESKTOP_USER_AGENT)
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Origin", "https://www.youtube.com")
            if (!cookie.isNullOrBlank()) {
                requestBuilder.header("Cookie", cookie)
            }
            if (!sapisidAuth.isNullOrBlank()) {
                requestBuilder.header("Authorization", sapisidAuth)
                requestBuilder.header("X-Origin", "https://www.youtube.com")
                requestBuilder.header("X-Goog-AuthUser", "0")
            }

            httpClient.newCall(requestBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) return@use YouTubeSearchResult(emptyList(), null)
                val body = response.body?.string() ?: return@use YouTubeSearchResult(emptyList(), null)
                parseYouTubeSearchJsonExtended(body)
            }
        }.getOrElse { YouTubeSearchResult(emptyList(), null) }
    }

    suspend fun fetchSearchContinuation(token: String): YouTubeSearchResult = withContext(Dispatchers.IO) {
        val trimmedToken = token.trim()
        if (trimmedToken.isBlank()) return@withContext YouTubeSearchResult(emptyList(), null)
        runCatching {
            val payload = JSONObject().apply {
                put("continuation", trimmedToken)
                put(
                    "context",
                    JSONObject().apply {
                        put(
                            "client",
                            JSONObject().apply {
                                put("clientName", "WEB")
                                put("clientVersion", WEB_CLIENT_VERSION)
                                put("hl", "en")
                                put("gl", "US")
                            }
                        )
                    }
                )
            }.toString()

            val cookie = getYouTubeCookieHeader()
            val sapisidAuth = cookie?.let { buildSapisidAuthHeader(it) }
            val requestBuilder = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/search?prettyPrint=false")
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("User-Agent", DESKTOP_USER_AGENT)
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Origin", "https://www.youtube.com")
            if (!cookie.isNullOrBlank()) {
                requestBuilder.header("Cookie", cookie)
            }
            if (!sapisidAuth.isNullOrBlank()) {
                requestBuilder.header("Authorization", sapisidAuth)
                requestBuilder.header("X-Origin", "https://www.youtube.com")
                requestBuilder.header("X-Goog-AuthUser", "0")
            }

            httpClient.newCall(requestBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) return@use YouTubeSearchResult(emptyList(), null)
                val body = response.body?.string() ?: return@use YouTubeSearchResult(emptyList(), null)
                parseYouTubeSearchJsonExtended(body)
            }
        }.getOrElse { YouTubeSearchResult(emptyList(), null) }
    }

    data class RelatedClipsResult(
        val clips: List<YouTubeFeedClip>,
        val continuationToken: String?,
        val usesNextEndpoint: Boolean
    )

    suspend fun fetchYouTubeRelatedClips(
        videoId: String?,
        artistName: String,
        title: String,
        sameArtistOnly: Boolean
    ): RelatedClipsResult = withContext(Dispatchers.IO) {
        val cleanArtist = artistName.trim().takeIf {
            it.isNotBlank() &&
                !it.equals("YouTube", ignoreCase = true) &&
                !it.equals("Imported Device Media", ignoreCase = true)
        }
        if (sameArtistOnly || videoId.isNullOrBlank()) {
            val query = when {
                cleanArtist != null && sameArtistOnly -> cleanArtist
                cleanArtist != null -> "$cleanArtist $title".take(80)
                else -> title.take(80)
            }.trim()
            if (query.isBlank()) return@withContext RelatedClipsResult(emptyList(), null, false)
            val searchRes = searchYouTubeExtended(query)
            val filtered = searchRes.clips.filter { it.youtubeVideoId != videoId }
            return@withContext RelatedClipsResult(
                clips = filtered,
                continuationToken = searchRes.continuationToken,
                usesNextEndpoint = false
            )
        }

        val nextRes = fetchYouTubeNextRecommendations(videoId)
        val filteredNext = nextRes.clips.filter { it.youtubeVideoId != videoId }
        if (filteredNext.isNotEmpty()) {
            return@withContext RelatedClipsResult(
                clips = filteredNext,
                continuationToken = nextRes.continuationToken,
                usesNextEndpoint = true
            )
        }

        val fallbackQuery = cleanArtist ?: title.take(80)
        if (fallbackQuery.isBlank()) return@withContext RelatedClipsResult(emptyList(), null, false)
        val fallbackSearch = searchYouTubeExtended(fallbackQuery)
        RelatedClipsResult(
            clips = fallbackSearch.clips.filter { it.youtubeVideoId != videoId },
            continuationToken = fallbackSearch.continuationToken,
            usesNextEndpoint = false
        )
    }

    suspend fun fetchRelatedContinuation(
        token: String,
        usesNextEndpoint: Boolean
    ): RelatedClipsResult = withContext(Dispatchers.IO) {
        val trimmedToken = token.trim()
        if (trimmedToken.isBlank()) return@withContext RelatedClipsResult(emptyList(), null, usesNextEndpoint)
        if (!usesNextEndpoint) {
            val res = fetchSearchContinuation(trimmedToken)
            return@withContext RelatedClipsResult(res.clips, res.continuationToken, false)
        }
        val nextRes = fetchYouTubeNextContinuation(trimmedToken)
        RelatedClipsResult(nextRes.clips, nextRes.continuationToken, true)
    }

    private fun fetchYouTubeNextRecommendations(videoId: String): YouTubeSearchResult {
        return runCatching {
            val payload = JSONObject().apply {
                put("videoId", videoId)
                put(
                    "context",
                    JSONObject().apply {
                        put(
                            "client",
                            JSONObject().apply {
                                put("clientName", "WEB")
                                put("clientVersion", WEB_CLIENT_VERSION)
                                put("hl", "en")
                                put("gl", "US")
                            }
                        )
                    }
                )
            }.toString()

            val cookie = getYouTubeCookieHeader()
            val sapisidAuth = cookie?.let { buildSapisidAuthHeader(it) }
            val requestBuilder = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/next?prettyPrint=false")
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("User-Agent", DESKTOP_USER_AGENT)
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Origin", "https://www.youtube.com")
            if (!cookie.isNullOrBlank()) {
                requestBuilder.header("Cookie", cookie)
            }
            if (!sapisidAuth.isNullOrBlank()) {
                requestBuilder.header("Authorization", sapisidAuth)
                requestBuilder.header("X-Origin", "https://www.youtube.com")
                requestBuilder.header("X-Goog-AuthUser", "0")
            }

            httpClient.newCall(requestBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) return@use YouTubeSearchResult(emptyList(), null)
                val body = response.body?.string() ?: return@use YouTubeSearchResult(emptyList(), null)
                parseYouTubeSearchJsonExtended(body)
            }
        }.getOrElse { YouTubeSearchResult(emptyList(), null) }
    }

    private fun fetchYouTubeNextContinuation(token: String): YouTubeSearchResult {
        return runCatching {
            val payload = JSONObject().apply {
                put("continuation", token)
                put(
                    "context",
                    JSONObject().apply {
                        put(
                            "client",
                            JSONObject().apply {
                                put("clientName", "WEB")
                                put("clientVersion", WEB_CLIENT_VERSION)
                                put("hl", "en")
                                put("gl", "US")
                            }
                        )
                    }
                )
            }.toString()

            val cookie = getYouTubeCookieHeader()
            val sapisidAuth = cookie?.let { buildSapisidAuthHeader(it) }
            val requestBuilder = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/next?prettyPrint=false")
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("User-Agent", DESKTOP_USER_AGENT)
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Origin", "https://www.youtube.com")
            if (!cookie.isNullOrBlank()) {
                requestBuilder.header("Cookie", cookie)
            }
            if (!sapisidAuth.isNullOrBlank()) {
                requestBuilder.header("Authorization", sapisidAuth)
                requestBuilder.header("X-Origin", "https://www.youtube.com")
                requestBuilder.header("X-Goog-AuthUser", "0")
            }

            httpClient.newCall(requestBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) return@use YouTubeSearchResult(emptyList(), null)
                val body = response.body?.string() ?: return@use YouTubeSearchResult(emptyList(), null)
                parseYouTubeSearchJsonExtended(body)
            }
        }.getOrElse { YouTubeSearchResult(emptyList(), null) }
    }

    private fun searchYouTubeHtmlFallback(query: String): List<YouTubeFeedClip> {
        return searchYouTubeHtmlFallbackExtended(query).clips
    }

    private fun searchYouTubeHtmlFallbackExtended(query: String): YouTubeSearchResult {
        return runCatching {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val cookie = getYouTubeCookieHeader()
            val request = Request.Builder()
                .url("https://www.youtube.com/results?search_query=$encoded&hl=en")
                .header("User-Agent", DESKTOP_USER_AGENT)
                .header("Accept-Language", "en-US,en;q=0.9")
                .header(
                    "Cookie",
                    cookie?.takeIf { it.isNotBlank() } ?: "CONSENT=YES+cb.20210328-17-p0.en+FX+667"
                )
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use YouTubeSearchResult(emptyList(), null)
                val html = response.body?.string() ?: return@use YouTubeSearchResult(emptyList(), null)
                val jsonText = extractYtInitialDataJson(html) ?: return@use YouTubeSearchResult(emptyList(), null)
                parseYouTubeSearchJsonExtended(jsonText)
            }
        }.getOrElse { YouTubeSearchResult(emptyList(), null) }
    }

    internal fun extractYtInitialDataJson(html: String): String? =
        extractBalancedJsonAfter(
            html,
            listOf("var ytInitialData = ", "window[\"ytInitialData\"] = ")
        )

    internal fun extractBalancedJsonAfter(text: String, markers: List<String>): String? {
        val markerIdx = markers
            .mapNotNull { m -> text.indexOf(m).takeIf { it >= 0 }?.let { it + m.length } }
            .minOrNull()
            ?: return null
        val startIndex = text.indexOf('{', markerIdx)
        if (startIndex < 0) return null

        var depth = 0
        var inString = false
        var escaped = false
        for (i in startIndex until text.length) {
            val ch = text[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (ch == '\\' && inString) {
                escaped = true
                continue
            }
            if (ch == '"') {
                inString = !inString
                continue
            }
            if (!inString) {
                if (ch == '{') depth++
                else if (ch == '}') {
                    depth--
                    if (depth == 0) {
                        return text.substring(startIndex, i + 1)
                    }
                }
            }
        }
        return null
    }

    internal fun parseYouTubeSearchJson(jsonText: String): List<YouTubeFeedClip> {
        return parseYouTubeSearchJsonExtended(jsonText).clips
    }

    internal fun parseYouTubeSearchJsonExtended(jsonText: String): YouTubeSearchResult {
        return runCatching {
            val root = Json.parseToJsonElement(jsonText) as? JsonObject
                ?: return@runCatching YouTubeSearchResult(emptyList(), null)
            val results = mutableListOf<YouTubeFeedClip>()
            val seenIds = HashSet<String>()
            collectVideoRenderers(root, results, seenIds, maxItems = 100)
            val continuationToken = extractContinuationToken(root)
            YouTubeSearchResult(results, continuationToken)
        }.getOrElse { YouTubeSearchResult(emptyList(), null) }
    }

    private fun extractContinuationToken(node: JsonElement?): String? {
        if (node == null) return null
        when (node) {
            is JsonObject -> {
                val contRenderer = node["continuationItemRenderer"] as? JsonObject
                if (contRenderer != null) {
                    val endpoint = contRenderer["continuationEndpoint"] as? JsonObject
                    val command = endpoint?.get("continuationCommand") as? JsonObject
                    val token = (command?.get("token") as? JsonPrimitive)
                        ?.contentOrNull
                        ?.takeIf { it.isNotBlank() }
                    if (token != null) return token
                }
                for ((key, value) in node) {
                    if (key == "continuationItemRenderer") continue
                    val token = extractContinuationToken(value)
                    if (token != null) return token
                }
            }
            is JsonArray -> {
                for (item in node) {
                    val token = extractContinuationToken(item)
                    if (token != null) return token
                }
            }
            else -> Unit
        }
        return null
    }

    private fun collectVideoRenderers(
        node: JsonElement?,
        out: MutableList<YouTubeFeedClip>,
        seenIds: MutableSet<String>,
        maxItems: Int
    ) {
        if (out.size >= maxItems || node == null) return
        when (node) {
            is JsonObject -> {
                val videoRenderer = (node["videoRenderer"] as? JsonObject)
                    ?: (node["compactVideoRenderer"] as? JsonObject)
                    ?: (node["videoWithContextRenderer"] as? JsonObject)
                    ?: (((node["richItemRenderer"] as? JsonObject)?.get("content") as? JsonObject)?.get("videoRenderer") as? JsonObject)

                if (videoRenderer != null) {
                    parseVideoRenderer(videoRenderer)?.let { clip ->
                        if (seenIds.add(clip.id)) {
                            out.add(clip)
                        }
                    }
                    if (out.size >= maxItems) return
                }
                for ((key, value) in node) {
                    if (out.size >= maxItems) break
                    if (key == "videoRenderer" || key == "compactVideoRenderer" || key == "videoWithContextRenderer") continue
                    collectVideoRenderers(value, out, seenIds, maxItems)
                }
            }
            is JsonArray -> {
                for (item in node) {
                    if (out.size >= maxItems) break
                    collectVideoRenderers(item, out, seenIds, maxItems)
                }
            }
            else -> Unit
        }
    }

    private fun parseVideoRenderer(renderer: JsonObject): YouTubeFeedClip? {
        val videoId = (renderer["videoId"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        if (videoId.length != 11) return null

        val title = extractRunsText(renderer["title"] as? JsonObject)
            .ifBlank { extractRunsText(renderer["headline"] as? JsonObject) }
            .ifBlank { return null }
        val channel = extractRunsText(renderer["ownerText"] as? JsonObject)
            .ifBlank { extractRunsText(renderer["longBylineText"] as? JsonObject) }
            .ifBlank { extractRunsText(renderer["shortBylineText"] as? JsonObject) }
            .ifBlank { "YouTube" }

        val lengthText = extractRunsText(renderer["lengthText"] as? JsonObject)
        val durationSeconds = parseDurationText(lengthText)

        val views = extractRunsText(renderer["shortViewCountText"] as? JsonObject)
        val published = extractRunsText(renderer["publishedTimeText"] as? JsonObject)
        val metaLabel = listOf(views, published).filter { it.isNotBlank() }.joinToString(" • ")

        val thumbnails = (renderer["thumbnail"] as? JsonObject)?.get("thumbnails") as? JsonArray
        val rawThumb = if (!thumbnails.isNullOrEmpty()) {
            ((thumbnails.lastOrNull() as? JsonObject)?.get("url") as? JsonPrimitive)?.contentOrNull.orEmpty()
        } else ""
        val thumbUrl = when {
            rawThumb.startsWith("//") -> "https:$rawThumb"
            rawThumb.startsWith("http") -> rawThumb
            else -> "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        }

        return YouTubeFeedClip(
            id = "yt_$videoId",
            title = title,
            channelName = channel,
            sourceUrl = "https://www.youtube.com/watch?v=$videoId",
            embedUrl = "https://www.youtube.com/embed/$videoId?rel=0&modestbranding=1&playsinline=1",
            platformName = "YouTube",
            youtubeVideoId = videoId,
            thumbnailUrl = thumbUrl,
            durationSeconds = durationSeconds,
            publishedLabel = metaLabel
        )
    }

    private fun extractRunsText(obj: JsonObject?): String {
        if (obj == null) return ""
        val simple = (obj["simpleText"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        if (simple.isNotEmpty()) return simple
        val runs = obj["runs"] as? JsonArray ?: return ""
        val sb = StringBuilder()
        for (item in runs) {
            val text = ((item as? JsonObject)?.get("text") as? JsonPrimitive)?.contentOrNull.orEmpty()
            sb.append(text)
        }
        return sb.toString().trim()
    }

    internal fun parseDurationText(raw: String): Long {
        val cleaned = raw.trim()
        if (cleaned.isBlank()) return 0L
        val parts = cleaned.split(':').mapNotNull { it.trim().toLongOrNull() }
        return when (parts.size) {
            2 -> parts[0] * 60L + parts[1]
            3 -> parts[0] * 3600L + parts[1] * 60L + parts[2]
            else -> 0L
        }
    }

    fun getOpenAccessDirectClips(): List<YouTubeFeedClip> = listOf(
        YouTubeFeedClip(
            id = "open_for_bigger_blazes",
            title = "For Bigger Blazes (HD Demo Clip)",
            channelName = "Google Sample Media",
            sourceUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerBlazes.mp4",
            directStreamUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerBlazes.mp4",
            platformName = "Direct MP4",
            thumbnailUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/images/ForBiggerBlazes.jpg",
            durationSeconds = 15,
            publishedLabel = "CC-BY MP4",
            isDirectDownloadable = true
        ),
        YouTubeFeedClip(
            id = "open_for_bigger_escapes",
            title = "For Bigger Escapes (HD Clip)",
            channelName = "Google Sample Media",
            sourceUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerEscapes.mp4",
            directStreamUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerEscapes.mp4",
            platformName = "Direct MP4",
            thumbnailUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/images/ForBiggerEscapes.jpg",
            durationSeconds = 15,
            publishedLabel = "CC-BY MP4",
            isDirectDownloadable = true
        ),
        YouTubeFeedClip(
            id = "open_for_bigger_fun",
            title = "For Bigger Fun (HD Audio & Video)",
            channelName = "Google Sample Media",
            sourceUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerFun.mp4",
            directStreamUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerFun.mp4",
            platformName = "Direct MP4",
            thumbnailUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/images/ForBiggerFun.jpg",
            durationSeconds = 60,
            publishedLabel = "CC-BY MP4",
            isDirectDownloadable = true
        ),
        YouTubeFeedClip(
            id = "open_we_are_going_on_bullrun",
            title = "Subaru Outback On Street And Dirt",
            channelName = "Open Media Archive",
            sourceUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/SubaruOutbackOnStreetAndDirt.mp4",
            directStreamUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/SubaruOutbackOnStreetAndDirt.mp4",
            platformName = "Direct MP4",
            thumbnailUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/images/SubaruOutbackOnStreetAndDirt.jpg",
            durationSeconds = 594,
            publishedLabel = "Open MP4",
            isDirectDownloadable = true
        ),
        YouTubeFeedClip(
            id = "open_big_buck_bunny",
            title = "Big Buck Bunny — Blender Open Movie",
            channelName = "Blender Foundation",
            sourceUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4",
            directStreamUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4",
            platformName = "Direct MP4",
            thumbnailUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/images/BigBuckBunny.jpg",
            durationSeconds = 596,
            publishedLabel = "CC-BY MP4",
            isDirectDownloadable = true
        )
    )

    sealed class CacheStreamResolutionResult {
        data class DirectStream(
            val url: String,
            val isAudioOnly: Boolean,
            val userAgent: String? = null,
            val cookieHeader: String? = null,
            val refererUrl: String? = null,
            val sourceLabel: String,
            val attemptTrace: List<String> = emptyList()
        ) : CacheStreamResolutionResult()

        data class AdaptivePair(
            val videoUrl: String,
            val audioUrl: String,
            val videoIsWebm: Boolean = false,
            val audioIsWebm: Boolean = false,
            val userAgent: String? = null,
            val cookieHeader: String? = null,
            val refererUrl: String? = null,
            val sourceLabel: String,
            val attemptTrace: List<String> = emptyList()
        ) : CacheStreamResolutionResult()

        data class Unavailable(
            val reason: String,
            val attemptTrace: List<String> = emptyList(),
            val sawHlsOnly: Boolean = false
        ) : CacheStreamResolutionResult()
    }

    suspend fun resolveStreamForDownload(
        item: MediaItemEntity,
        preferAudioOnly: Boolean
    ): StreamResolutionResult = withContext(Dispatchers.IO) {
        val videoId = item.youtubeVideoId
        if (!videoId.isNullOrBlank()) {
            when (val cacheRes = resolveProgressiveStreamForCache(videoId, preferAudioOnly)) {
                is CacheStreamResolutionResult.DirectStream -> {
                    return@withContext StreamResolutionResult.DirectUrl(
                        url = cacheRes.url,
                        isAudioOnly = cacheRes.isAudioOnly,
                        userAgent = cacheRes.userAgent
                    )
                }
                is CacheStreamResolutionResult.AdaptivePair -> {
                    if (preferAudioOnly) {
                        return@withContext StreamResolutionResult.DirectUrl(
                            url = cacheRes.audioUrl,
                            isAudioOnly = true,
                            userAgent = cacheRes.userAgent
                        )
                    }
                    return@withContext StreamResolutionResult.Unavailable(
                        "Adaptive video+audio streams are available via Cache & Save Offline."
                    )
                }
                is CacheStreamResolutionResult.Unavailable -> {
                    if (!item.directStreamUrl.isNullOrBlank() && !item.directStreamUrl.contains(".m3u8", true)) {
                        val isAudio = item.directStreamUrl.endsWith(".mp3", true) || item.directStreamUrl.endsWith(".m4a", true)
                        return@withContext StreamResolutionResult.DirectUrl(
                            url = item.directStreamUrl,
                            isAudioOnly = isAudio,
                            userAgent = DESKTOP_USER_AGENT
                        )
                    }
                    return@withContext StreamResolutionResult.Unavailable(cacheRes.reason)
                }
            }
        }

        if (!item.directStreamUrl.isNullOrBlank()) {
            val isAudio = item.directStreamUrl.endsWith(".mp3", true) ||
                item.directStreamUrl.endsWith(".m4a", true)
            if (item.directStreamUrl.contains(".m3u8", true)) {
                return@withContext StreamResolutionResult.Unavailable(
                    "This clip uses adaptive HLS (.m3u8) streaming. You can watch it online or import a local MP4."
                )
            }
            return@withContext StreamResolutionResult.DirectUrl(item.directStreamUrl, isAudioOnly = isAudio)
        }

        // Try resolving stream from non-YouTube sourceUrl (Streamable, Archive.org, HTML5 <video>/og:video)
        if (item.sourceUrl.startsWith("http", ignoreCase = true)) {
            val refreshed = resolveInputUrl(item.sourceUrl)
            val resolvedDirect = refreshed?.directStreamUrl
            if (!resolvedDirect.isNullOrBlank() && !resolvedDirect.contains(".m3u8", true)) {
                val isAudio = resolvedDirect.endsWith(".mp3", true) || resolvedDirect.endsWith(".m4a", true)
                return@withContext StreamResolutionResult.DirectUrl(resolvedDirect, isAudioOnly = isAudio)
            }
        }

        StreamResolutionResult.Unavailable(
            "Play the clip in Watch first so the stream can be captured, or paste a direct MP4/MP3 media link."
        )
    }

    sealed class PlaybackResolutionResult {
        data class Stream(
            val url: String,
            val isHls: Boolean = false,
            val userAgent: String? = null,
            val cookieHeader: String? = null,
            val sourceLabel: String? = null
        ) : PlaybackResolutionResult()

        data class Blocked(
            val reason: String,
            val requiresSignIn: Boolean
        ) : PlaybackResolutionResult()
    }

    fun isYouTubeSignedIn(): Boolean {
        val cookie = getYouTubeCookieHeader().orEmpty()
        return cookie.contains("SAPISID=") ||
            cookie.contains("__Secure-3PAPISID=") ||
            cookie.contains("__Secure-1PAPISID=") ||
            cookie.contains("LOGIN_INFO=") ||
            (cookie.contains("SID=") && cookie.contains("HSID="))
    }

    fun signOutYouTube() {
        runCatching {
            val manager = CookieManager.getInstance()
            manager.removeAllCookies(null)
            manager.flush()
        }
    }

    internal fun getYouTubeCookieHeader(): String? {
        return runCatching {
            val manager = CookieManager.getInstance()
            val merged = linkedMapOf<String, String>()
            listOf(
                "https://www.youtube.com",
                "https://m.youtube.com",
                "https://youtube.com"
            ).forEach { url ->
                val raw = manager.getCookie(url).orEmpty()
                raw.split(';').forEach { part ->
                    val idx = part.indexOf('=')
                    if (idx > 0) {
                        val name = part.substring(0, idx).trim()
                        val value = part.substring(idx + 1).trim()
                        if (name.isNotBlank()) {
                            merged[name] = value
                        }
                    }
                }
            }
            if (merged.isEmpty()) null
            else merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
        }.getOrNull()
    }

    internal fun buildSapisidAuthHeader(cookieHeader: String, origin: String = "https://www.youtube.com"): String? {
        val cookies = cookieHeader.split(';')
            .mapNotNull { part ->
                val idx = part.indexOf('=')
                if (idx <= 0) null
                else part.substring(0, idx).trim() to part.substring(idx + 1).trim()
            }
            .toMap()
        val sapisid = cookies["SAPISID"]
        val p1 = cookies["__Secure-1PAPISID"]
        val p3 = cookies["__Secure-3PAPISID"]
        if (sapisid.isNullOrBlank() && p1.isNullOrBlank() && p3.isNullOrBlank()) {
            return null
        }

        val timestamp = (System.currentTimeMillis() / 1000L).toString()
        fun computeHash(scheme: String, secret: String): String {
            val raw = "$timestamp $secret $origin"
            val digest = MessageDigest.getInstance("SHA-1").digest(raw.toByteArray(Charsets.UTF_8))
            val hex = digest.joinToString("") { "%02x".format(it) }
            return "$scheme ${timestamp}_${hex}"
        }

        val parts = buildList {
            if (!sapisid.isNullOrBlank()) add(computeHash("SAPISIDHASH", sapisid))
            if (!p1.isNullOrBlank()) add(computeHash("SAPISID1PHASH", p1))
            if (!p3.isNullOrBlank()) add(computeHash("SAPISID3PHASH", p3))
        }
        return parts.joinToString(" ").ifBlank { null }
    }

    suspend fun resolveYouTubePlaybackUrl(videoId: String): PlaybackResolutionResult = withContext(Dispatchers.IO) {
        val cookieHeader = getYouTubeCookieHeader()
        val hasSapisidAuth = cookieHeader?.let { buildSapisidAuthHeader(it) } != null
        val signedIn = hasSapisidAuth || isYouTubeSignedIn()

        var lastBlock: PlaybackResolutionResult.Blocked? = null
        var hlsFallback: PlaybackResolutionResult.Stream? = null

        if (!signedIn) {
            // Fast path when not signed in: try native progressive InnerTube clients first (ANDROID / ANDROID_VR etc.)
            val fastAnonymousClients = buildInnerTubeClientList(signedIn = false)
                .filter { !it.sendAuth && it.youtubeClientId == null }
            for (client in fastAnonymousClients) {
                when (
                    val result = fetchInnerTubeStream(
                        videoId = videoId,
                        client = client,
                        preferAudioOnly = false,
                        allowHls = true,
                        cookieHeader = null,
                        sapisidAuth = null,
                        watchContext = null
                    )
                ) {
                    is PlaybackResolutionResult.Stream -> {
                        if (!result.isHls && !result.url.contains(".m3u8", ignoreCase = true)) {
                            return@withContext result.copy(sourceLabel = "InnerTube (${client.clientName})")
                        } else if (hlsFallback == null) {
                            hlsFallback = result.copy(sourceLabel = "InnerTube HLS (${client.clientName})")
                        }
                    }
                    is PlaybackResolutionResult.Blocked -> {
                        if (lastBlock == null) lastBlock = result
                    }
                }
            }

            // Race public privacy mirrors for PROGRESSIVE MP4/WebM only (never let an .m3u8 mirror short-circuit Watch/Auto-Cache!)
            fetchPublicMirrorStream(
                videoId = videoId,
                preferAudioOnly = false,
                allowHls = false,
                timeoutMs = 5000L
            )?.let { mirrorRes ->
                if (!mirrorRes.isHls && !mirrorRes.url.contains(".m3u8", ignoreCase = true)) {
                    return@withContext mirrorRes
                }
            }
        }

        val watchContext = fetchWatchPageContext(videoId, cookieHeader)
        val clients = buildInnerTubeClientList(signedIn = signedIn)
            .let { list ->
                if (!signedIn) list.filterNot { !it.sendAuth && it.youtubeClientId == null } else list
            }

        for (client in clients) {
            val clientSapisidAuth = if (client.sendAuth && !cookieHeader.isNullOrBlank()) {
                buildSapisidAuthHeader(cookieHeader, client.origin)
            } else {
                null
            }
            when (
                val result = fetchInnerTubeStream(
                    videoId = videoId,
                    client = client,
                    preferAudioOnly = false,
                    allowHls = true,
                    cookieHeader = cookieHeader,
                    sapisidAuth = clientSapisidAuth,
                    watchContext = watchContext
                )
            ) {
                is PlaybackResolutionResult.Stream -> {
                    if (!result.isHls && !result.url.contains(".m3u8", ignoreCase = true)) {
                        return@withContext result.copy(sourceLabel = "InnerTube (${client.clientName})")
                    } else if (hlsFallback == null) {
                        hlsFallback = result.copy(sourceLabel = "InnerTube HLS (${client.clientName})")
                    }
                }
                is PlaybackResolutionResult.Blocked -> {
                    val sanitizedBlock = if (signedIn && !client.sendAuth && result.requiresSignIn) {
                        result.copy(requiresSignIn = false)
                    } else {
                        result
                    }
                    if (lastBlock == null || (sanitizedBlock.requiresSignIn && (client.sendAuth || !signedIn))) {
                        lastBlock = sanitizedBlock
                    }
                }
            }
        }

        // Direct HTML ytInitialPlayerResponse progressive fallback
        watchContext?.playerResponse?.let { playerJson ->
            extractPlayableFromPlayerJson(
                json = playerJson,
                preferAudioOnly = false,
                allowHls = true,
                userAgent = watchContext.userAgent ?: DESKTOP_USER_AGENT,
                playerJsPath = watchContext.playerJsPath,
                cookieHeader = cookieHeader
            ).let { htmlResult ->
                if (htmlResult is PlaybackResolutionResult.Stream) {
                    if (!htmlResult.isHls && !htmlResult.url.contains(".m3u8", ignoreCase = true)) {
                        return@withContext htmlResult.copy(sourceLabel = "YouTube Watch HTML")
                    } else if (hlsFallback == null) {
                        hlsFallback = htmlResult.copy(sourceLabel = "YouTube Watch HTML HLS")
                    }
                }
            }
        }

        // YouTube Embed page progressive fallback — often playable without sign-in or consent gate
        fetchEmbedPageStream(videoId, cookieHeader, allowHls = false)?.let {
            if (!it.isHls && !it.url.contains(".m3u8", ignoreCase = true)) {
                return@withContext it.copy(sourceLabel = "YouTube Embed")
            }
        }

        // Progressive mirror fallback if signed-in session was throttled/expired
        if (signedIn) {
            fetchPublicMirrorStream(
                videoId = videoId,
                preferAudioOnly = false,
                allowHls = false,
                timeoutMs = 5000L
            )?.let { mirrorRes ->
                if (!mirrorRes.isHls && !mirrorRes.url.contains(".m3u8", ignoreCase = true)) {
                    return@withContext mirrorRes
                }
            }
        }

        // All progressive MP4 options exhausted -> allow HLS fallbacks for online Watch playback
        if (hlsFallback != null) {
            return@withContext hlsFallback
        }

        fetchPublicMirrorStream(
            videoId = videoId,
            preferAudioOnly = false,
            allowHls = true,
            timeoutMs = 4500L
        )?.let { return@withContext it }

        // iOS Safari mobile web fallback — frequently provides un-ciphered hlsManifestUrl
        fetchSafariMobileHlsStream(videoId, cookieHeader)?.let {
            return@withContext it.copy(sourceLabel = "YouTube Mobile Safari HLS")
        }

        fetchEmbedPageStream(videoId, cookieHeader, allowHls = true)?.let {
            return@withContext it.copy(sourceLabel = "YouTube Embed HLS")
        }

        if (signedIn && lastBlock?.requiresSignIn == true) {
            return@withContext PlaybackResolutionResult.Blocked(
                reason = "YouTube requested browser verification for this session.",
                requiresSignIn = false
            )
        }

        lastBlock ?: PlaybackResolutionResult.Blocked(
            reason = if (signedIn) {
                "Direct stream could not be extracted. Try Web Player below."
            } else {
                "YouTube requires sign-in or verification for this clip. Sign in to YouTube below, or try Web Player."
            },
            requiresSignIn = !signedIn
        )
    }

    private fun buildInnerTubeClientList(signedIn: Boolean): List<InnerTubeClientConfig> = buildList {
        val webClients = listOf(
            InnerTubeClientConfig(
                clientName = "WEB",
                clientVersion = WEB_CLIENT_VERSION,
                youtubeClientId = "1",
                userAgent = DESKTOP_USER_AGENT,
                origin = "https://www.youtube.com",
                sendAuth = signedIn
            ),
            InnerTubeClientConfig(
                clientName = "WEB",
                clientVersion = WEB_CLIENT_VERSION,
                youtubeClientId = "1",
                userAgent = MAC_SAFARI_USER_AGENT,
                origin = "https://www.youtube.com",
                sendAuth = signedIn,
                label = "WEB_SAFARI"
            ),
            InnerTubeClientConfig(
                clientName = "MWEB",
                clientVersion = "2.20260708.05.00",
                youtubeClientId = "2",
                userAgent = MOBILE_USER_AGENT,
                origin = "https://m.youtube.com",
                sendAuth = signedIn
            ),
            InnerTubeClientConfig(
                clientName = "TVHTML5",
                clientVersion = "7.20260707.07.00",
                youtubeClientId = "7",
                userAgent = TV_USER_AGENT,
                origin = "https://www.youtube.com",
                refererPath = "/tv",
                sendAuth = signedIn
            ),
            InnerTubeClientConfig(
                clientName = "WEB_EMBEDDED_PLAYER",
                clientVersion = "1.20260708.00.00",
                youtubeClientId = "56",
                userAgent = DESKTOP_USER_AGENT,
                origin = "https://www.youtube.com",
                embedUrl = "https://www.youtube.com/",
                sendAuth = signedIn
            )
        )
        val anonymousFriendlyClients = listOf(
            // Native / embedded clients prioritized for progressive MP4 streams
            InnerTubeClientConfig(
                clientName = "ANDROID_VR",
                clientVersion = "1.61.48",
                userAgent = "com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 14)",
                androidSdkVersion = 34,
                sendAuth = false
            ),
            InnerTubeClientConfig(
                clientName = "ANDROID",
                clientVersion = "20.10.38",
                userAgent = "com.google.android.youtube/20.10.38 (Linux; U; Android 15) gzip",
                androidSdkVersion = 35,
                sendAuth = false
            ),
            InnerTubeClientConfig(
                clientName = "ANDROID_MUSIC",
                clientVersion = "7.29.52",
                userAgent = "com.google.android.apps.youtube.music/7.29.52 (Linux; U; Android 14) gzip",
                androidSdkVersion = 34,
                sendAuth = false
            ),
            InnerTubeClientConfig(
                clientName = "ANDROID_TESTSUITE",
                clientVersion = "1.9",
                userAgent = "com.google.android.youtube/1.9 (Linux; U; Android 14) gzip",
                androidSdkVersion = 34,
                sendAuth = false
            ),
            InnerTubeClientConfig(
                clientName = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
                clientVersion = "2.0",
                youtubeClientId = "85",
                userAgent = DESKTOP_USER_AGENT,
                origin = "https://www.youtube.com",
                embedUrl = "https://www.youtube.com/",
                sendAuth = false
            ),
            // iOS typically returns HLS manifests; keep after progressive-MP4 clients
            InnerTubeClientConfig(
                clientName = "IOS",
                clientVersion = "20.10.4",
                userAgent = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X)",
                deviceMake = "Apple",
                deviceModel = "iPhone16,2",
                osName = "iPhone",
                osVersion = "18.3.2.22D82",
                sendAuth = false
            )
        )

        if (signedIn) {
            addAll(webClients)
            addAll(anonymousFriendlyClients)
        } else {
            addAll(anonymousFriendlyClients)
            addAll(webClients)
        }
    }

    private data class InnerTubeClientConfig(
        val clientName: String,
        val clientVersion: String,
        val userAgent: String,
        val youtubeClientId: String? = null,
        val origin: String = "https://www.youtube.com",
        val refererPath: String = "/",
        val androidSdkVersion: Int? = null,
        val deviceMake: String? = null,
        val deviceModel: String? = null,
        val osName: String? = null,
        val osVersion: String? = null,
        val embedUrl: String? = null,
        val sendAuth: Boolean = false,
        val label: String = clientName
    ) {
        val refererUrl: String get() = "$origin$refererPath"
    }

    private data class WatchPageContext(
        val visitorData: String? = null,
        val sts: Int? = null,
        val apiKey: String? = null,
        val playerJsPath: String? = null,
        val playerResponse: JSONObject? = null,
        val userAgent: String? = null
    )

    private fun fetchWatchPageContext(videoId: String, cookieHeader: String?): WatchPageContext? {
        val desktop = fetchWatchPageHtml(
            url = "https://www.youtube.com/watch?v=$videoId&bpctr=9999999999&has_verified=1",
            userAgent = DESKTOP_USER_AGENT,
            cookieHeader = cookieHeader
        )
        val hasStreamingData = desktop?.playerResponse?.optJSONObject("streamingData") != null
        if (desktop != null && hasStreamingData) {
            return desktop
        }
        val mobile = fetchWatchPageHtml(
            url = "https://m.youtube.com/watch?v=$videoId&bpctr=9999999999&has_verified=1",
            userAgent = MOBILE_USER_AGENT,
            cookieHeader = cookieHeader
        )
        return when {
            mobile?.playerResponse?.optJSONObject("streamingData") != null -> mobile
            desktop != null -> desktop.copy(
                playerResponse = desktop.playerResponse ?: mobile?.playerResponse,
                playerJsPath = desktop.playerJsPath ?: mobile?.playerJsPath,
                visitorData = desktop.visitorData ?: mobile?.visitorData,
                sts = desktop.sts ?: mobile?.sts,
                apiKey = desktop.apiKey ?: mobile?.apiKey
            )
            else -> mobile
        }
    }

    private fun fetchWatchPageHtml(
        url: String,
        userAgent: String,
        cookieHeader: String?
    ): WatchPageContext? {
        return runCatching {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .header("Accept-Language", "en-US,en;q=0.9")
                .header(
                    "Cookie",
                    cookieHeader?.takeIf { it.isNotBlank() } ?: "CONSENT=YES+cb.20210328-17-p0.en+FX+999; SOCS=CAI"
                )
                .build()
            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val html = resp.body?.string() ?: return@use null
                val visitorData = extractFirstGroup(html, "\"VISITOR_DATA\"\\s*:\\s*\"([^\"]+)\"")
                val sts = extractFirstGroup(html, "\"STS\"\\s*:\\s*(\\d+)")?.toIntOrNull()
                val apiKey = extractFirstGroup(html, "\"INNERTUBE_API_KEY\"\\s*:\\s*\"([^\"]+)\"")
                val playerJsPath = normalizePlayerJsPath(
                    extractFirstGroup(html, "\"jsUrl\"\\s*:\\s*\"([^\"]+)\"")
                        ?: extractFirstGroup(html, "\"PLAYER_JS_URL\"\\s*:\\s*\"([^\"]+)\"")
                        ?: extractFirstGroup(html, "(/s/player/[a-zA-Z0-9_-]+/[^\"'\\\\\\s]+\\.js)")
                        ?: extractFirstGroup(html, "(?:https?:)?//[a-zA-Z0-9_.-]*youtube\\.com(/s/player/[^\"'\\\\\\s]+\\.js)")
                        ?: extractFirstGroup(html, "<script[^>]+src=[\"']([^\"']*/s/player/[^\"']+\\.js)[\"']")
                )
                playerJsPath?.let { lastDiscoveredPlayerJsPath = it }
                val playerJsonStr = extractBalancedJsonAfter(
                    html,
                    listOf("var ytInitialPlayerResponse = ", "window[\"ytInitialPlayerResponse\"] = ")
                )
                val playerJson = playerJsonStr?.let { runCatching { JSONObject(it) }.getOrNull() }
                WatchPageContext(
                    visitorData = visitorData,
                    sts = sts,
                    apiKey = apiKey,
                    playerJsPath = playerJsPath,
                    playerResponse = playerJson,
                    userAgent = userAgent
                )
            }
        }.getOrNull()
    }

    private fun fetchSafariMobileHlsStream(
        videoId: String,
        cookieHeader: String?
    ): PlaybackResolutionResult.Stream? {
        return runCatching {
            val request = Request.Builder()
                .url("https://m.youtube.com/watch?v=$videoId&bpctr=9999999999&has_verified=1")
                .header("User-Agent", IOS_SAFARI_USER_AGENT)
                .header("Accept-Language", "en-US,en;q=0.9")
                .header(
                    "Cookie",
                    cookieHeader?.takeIf { it.isNotBlank() } ?: "CONSENT=YES+cb.20210328-17-p0.en+FX+999; SOCS=CAI"
                )
                .build()
            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val html = resp.body?.string() ?: return@use null
                val playerJsonStr = extractBalancedJsonAfter(
                    html,
                    listOf("var ytInitialPlayerResponse = ", "window[\"ytInitialPlayerResponse\"] = ")
                ) ?: return@use null
                val playerJson = JSONObject(playerJsonStr)
                val playerJsPath = normalizePlayerJsPath(extractFirstGroup(html, "\"jsUrl\"\\s*:\\s*\"([^\"]+)\""))
                val result = extractPlayableFromPlayerJson(
                    json = playerJson,
                    preferAudioOnly = false,
                    allowHls = true,
                    userAgent = IOS_SAFARI_USER_AGENT,
                    playerJsPath = playerJsPath,
                    cookieHeader = cookieHeader
                )
                result as? PlaybackResolutionResult.Stream
            }
        }.getOrNull()
    }

    private fun fetchEmbedPageStream(
        videoId: String,
        cookieHeader: String?,
        allowHls: Boolean = true,
        poToken: String? = null,
        diagOut: StringBuilder? = null
    ): PlaybackResolutionResult.Stream? {
        return runCatching {
            val request = Request.Builder()
                .url("https://www.youtube.com/embed/$videoId")
                .header("User-Agent", DESKTOP_USER_AGENT)
                .header("Referer", "https://www.youtube.com/")
                .header("Accept-Language", "en-US,en;q=0.9")
                .header(
                    "Cookie",
                    cookieHeader?.takeIf { it.isNotBlank() } ?: "CONSENT=YES+cb.20210328-17-p0.en+FX+999; SOCS=CAI"
                )
                .build()
            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    diagOut?.append("HTTP ${resp.code}")
                    return@use null
                }
                val html = resp.body?.string() ?: run {
                    diagOut?.append("empty body")
                    return@use null
                }
                val playerJsPath = normalizePlayerJsPath(
                    extractFirstGroup(html, "\"jsUrl\"\\s*:\\s*\"([^\"]+)\"")
                        ?: extractFirstGroup(html, "\"PLAYER_JS_URL\"\\s*:\\s*\"([^\"]+)\"")
                        ?: extractFirstGroup(html, "(/s/player/[a-zA-Z0-9_-]+/[^\"'\\\\\\s]+\\.js)")
                )
                playerJsPath?.let { if (lastDiscoveredPlayerJsPath == null) lastDiscoveredPlayerJsPath = it }
                val configStr = extractBalancedJsonAfter(
                    html,
                    listOf("yt.setConfig(", "ytcfg.set(", "\"PLAYER_CONFIG\":")
                ) ?: run {
                    diagOut?.append("no PLAYER_CONFIG")
                    return@use null
                }
                val configJson = JSONObject(configStr)
                val embeddedRespStr = configJson
                    .optJSONObject("ARGS")
                    ?.optString("embedded_player_response")
                    ?.takeIf { it.isNotBlank() }
                    ?: run {
                        diagOut?.append("no embedded_player_response")
                        return@use null
                    }
                val embeddedJson = JSONObject(embeddedRespStr)
                val preview = embeddedJson
                    .optJSONObject("previewPlayabilityStatus")
                if (preview?.optString("status").equals("UNPLAYABLE", ignoreCase = true)) {
                    val pReason = preview?.optString("reason").orEmpty().take(60)
                    diagOut?.append("UNPLAYABLE${if (pReason.isNotBlank()) " ($pReason)" else ""}")
                    return@use null
                }
                val playerJson = embeddedJson.optJSONObject("playerResponse") ?: run {
                    diagOut?.append("no playerResponse")
                    return@use null
                }
                when (
                    val res = extractPlayableFromPlayerJson(
                        json = playerJson,
                        preferAudioOnly = false,
                        allowHls = allowHls,
                        userAgent = DESKTOP_USER_AGENT,
                        playerJsPath = playerJsPath,
                        cookieHeader = cookieHeader,
                        poToken = poToken,
                        diagOut = diagOut
                    )
                ) {
                    is PlaybackResolutionResult.Stream -> res
                    is PlaybackResolutionResult.Blocked -> {
                        if (diagOut != null && diagOut.isEmpty()) diagOut.append(res.reason)
                        null
                    }
                }
            }
        }.getOrElse { err ->
            diagOut?.append(err::class.java.simpleName)
            null
        }
    }

    private suspend fun refreshLiveMirrorHostsIfNeeded() {
        Companion.refreshLiveMirrorHostsIfNeeded(httpClient)
    }

    private fun verifyStreamReachable(
        client: OkHttpClient,
        streamUrl: String,
        allowHls: Boolean = true,
        userAgent: String? = null,
        cookieHeader: String? = null,
        refererUrl: String? = null
    ): Boolean {
        return Companion.verifyStreamReachable(
            client = client,
            streamUrl = streamUrl,
            allowHls = allowHls,
            userAgent = userAgent,
            cookieHeader = cookieHeader,
            refererUrl = refererUrl
        )
    }

    suspend fun resolveAudioFallbackForCache(videoId: String): StreamResolutionResult.DirectUrl? {
        tryFetchInnerTubeProgressiveUrl(videoId, preferAudioOnly = true)?.let { verified ->
            return StreamResolutionResult.DirectUrl(
                url = verified.url,
                isAudioOnly = verified.isAudioOnly,
                userAgent = verified.userAgent
            )
        }
        val stream = fetchPublicMirrorStream(
            videoId = videoId,
            preferAudioOnly = true,
            allowHls = false
        ) ?: return null
        return StreamResolutionResult.DirectUrl(
            url = stream.url,
            isAudioOnly = true,
            userAgent = stream.userAgent
        )
    }

    internal suspend fun fetchPublicMirrorStream(
        videoId: String,
        preferAudioOnly: Boolean,
        allowHls: Boolean,
        timeoutMs: Long = 8000L
    ): PlaybackResolutionResult.Stream? = withContext(Dispatchers.IO) {
        refreshLiveMirrorHostsIfNeeded()

        val fastClient = httpClient.newBuilder()
            .callTimeout(5500, TimeUnit.MILLISECONDS)
            .readTimeout(5500, TimeUnit.MILLISECONDS)
            .build()

        val custom = customMirrorUrl
        if (!custom.isNullOrBlank()) {
            // Try user's custom mirror across Piped / Invidious / Cobalt first
            val customWin = withTimeoutOrNull(minOf(5500L, timeoutMs)) {
                supervisorScope {
                    val ch = Channel<PlaybackResolutionResult.Stream?>(Channel.UNLIMITED)
                    val jobs = listOf(
                        launch { ch.trySend(querySinglePipedHost(fastClient, custom, videoId, preferAudioOnly, allowHls)) },
                        launch { ch.trySend(querySingleInvidiousHost(fastClient, custom, videoId, preferAudioOnly, allowHls)) },
                        launch { ch.trySend(querySingleCobaltHost(fastClient, custom, videoId, preferAudioOnly)) }
                    )
                    var hit: PlaybackResolutionResult.Stream? = null
                    repeat(jobs.size) {
                        val c = ch.receive()
                        if (c != null && hit == null) {
                            hit = c
                            jobs.forEach { it.cancel() }
                            return@supervisorScope hit
                        }
                    }
                    hit
                }
            }
            if (customWin != null) return@withContext customWin
        }

        val nowMs = System.currentTimeMillis()
        val customPiped = customHostsByKind("Piped")
        val customInvidious = customHostsByKind("Invidious")
        val customCobalt = customHostsByKind("Cobalt")
        val pipedHosts = (customPiped + (workingMirrorHosts.filter { it.contains("piped", ignoreCase = true) } +
            cachedPipedHosts + DEFAULT_PIPED_API_HOSTS)
            .distinct()
            .filterNot { isHostInCooldown(it, nowMs) }
            .ifEmpty { (cachedPipedHosts + DEFAULT_PIPED_API_HOSTS).distinct() })
            .distinct()
            .take(16 + customPiped.size)
        val invidiousHosts = (customInvidious + (workingMirrorHosts.filterNot { it.contains("piped", ignoreCase = true) } +
            cachedInvidiousHosts + DEFAULT_INVIDIOUS_HOSTS)
            .distinct()
            .filterNot { isHostInCooldown(it, nowMs) }
            .ifEmpty { (cachedInvidiousHosts + DEFAULT_INVIDIOUS_HOSTS).distinct() })
            .distinct()
            .take(16 + customInvidious.size)
        val cobaltHosts = (customCobalt + cachedCobaltHosts + DEFAULT_COBALT_API_HOSTS)
            .distinct()
            .take(8 + customCobalt.size)

        withTimeoutOrNull(timeoutMs) {
            supervisorScope {
                val results = Channel<PlaybackResolutionResult.Stream?>(Channel.UNLIMITED)
                val jobs = mutableListOf<kotlinx.coroutines.Job>()

                for (host in pipedHosts) {
                    jobs += launch {
                        val found = querySinglePipedHost(fastClient, host, videoId, preferAudioOnly, allowHls)
                        if (found != null) markMirrorHostSucceeded(host)
                        results.trySend(found)
                    }
                }
                for (host in invidiousHosts) {
                    jobs += launch {
                        val found = querySingleInvidiousHost(fastClient, host, videoId, preferAudioOnly, allowHls)
                        if (found != null) markMirrorHostSucceeded(host)
                        results.trySend(found)
                    }
                }
                for (host in cobaltHosts) {
                    jobs += launch {
                        val found = querySingleCobaltHost(fastClient, host, videoId, preferAudioOnly)
                        if (found != null) markMirrorHostSucceeded(host)
                        results.trySend(found)
                    }
                }

                var winner: PlaybackResolutionResult.Stream? = null
                repeat(jobs.size) {
                    val candidate = results.receive()
                    if (candidate != null && winner == null) {
                        winner = candidate
                        jobs.forEach { it.cancel() }
                        return@supervisorScope winner
                    }
                }
                winner
            }
        }
    }

    private fun querySingleCobaltHost(
        fastClient: OkHttpClient,
        host: String,
        videoId: String,
        preferAudioOnly: Boolean
    ): PlaybackResolutionResult.Stream? {
        return runCatching {
            val watchUrl = "https://www.youtube.com/watch?v=$videoId"
            val cobaltQuality = when {
                preferredMaxVideoHeight in 1..360 -> "360"
                preferredMaxVideoHeight in 361..480 -> "480"
                else -> "720"
            }
            val v10Payload = JSONObject().apply {
                put("url", watchUrl)
                put("videoQuality", cobaltQuality)
                put("filenameStyle", "basic")
                if (preferAudioOnly) {
                    put("downloadMode", "audio")
                    put("audioFormat", "mp3")
                }
            }.toString()

            val endpoints = listOf(host, "$host/api/json")
            for (endpoint in endpoints) {
                val bodyStr = if (endpoint.endsWith("/api/json")) {
                    JSONObject().apply {
                        put("url", watchUrl)
                        put("vQuality", cobaltQuality)
                        if (preferAudioOnly) {
                            put("isAudioOnly", true)
                            put("aFormat", "mp3")
                        }
                    }.toString()
                } else {
                    v10Payload
                }
                val req = Request.Builder()
                    .url(endpoint)
                    .post(bodyStr.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .header("Accept", "application/json")
                    .header("User-Agent", DESKTOP_USER_AGENT)
                    .build()
                val res = fastClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val raw = resp.body?.string() ?: return@use null
                    val json = JSONObject(raw)
                    val status = json.optString("status").lowercase()
                    val url = json.optString("url").trim()
                    if ((status == "tunnel" || status == "redirect" || status == "stream") &&
                        url.startsWith("http") &&
                        !url.contains(".m3u8", ignoreCase = true) &&
                        verifyStreamReachable(fastClient, url, allowHls = false)
                    ) {
                        PlaybackResolutionResult.Stream(
                            url = url,
                            isHls = false,
                            userAgent = DESKTOP_USER_AGENT,
                            cookieHeader = null,
                            sourceLabel = "Mirror (Cobalt)"
                        )
                    } else null
                }
                if (res != null) return@runCatching res
            }
            null
        }.getOrNull()
    }

    private fun querySinglePipedHost(
        fastClient: OkHttpClient,
        host: String,
        videoId: String,
        preferAudioOnly: Boolean,
        allowHls: Boolean
    ): PlaybackResolutionResult.Stream? {
        return runCatching {
            val req = Request.Builder()
                .url("$host/streams/$videoId")
                .header("User-Agent", DESKTOP_USER_AGENT)
                .build()
            fastClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string() ?: return@use null
                val json = JSONObject(body)
                if (preferAudioOnly) {
                    val audioArr = json.optJSONArray("audioStreams") ?: JSONArray()
                    val candidates = mutableListOf<Pair<Int, String>>()
                    for (i in 0 until audioArr.length()) {
                        val item = audioArr.optJSONObject(i) ?: continue
                        val url = item.optString("url")
                        if (!url.startsWith("http") || url.contains(".m3u8", ignoreCase = true)) continue
                        val bitrate = item.optInt("bitrate", 0)
                        val isM4a = item.optString("mimeType").contains("mp4", ignoreCase = true) ||
                            item.optString("format").contains("M4A", ignoreCase = true)
                        candidates += ((if (isM4a) 1_000_000 else 0) + bitrate) to url
                    }
                    for ((_, url) in candidates.sortedByDescending { it.first }) {
                        if (verifyStreamReachable(fastClient, url, allowHls = false)) {
                            return@use PlaybackResolutionResult.Stream(
                                url = url,
                                isHls = false,
                                userAgent = DESKTOP_USER_AGENT,
                                cookieHeader = null,
                                sourceLabel = "Mirror (Piped Audio)"
                            )
                        }
                    }
                }
                val videoArr = json.optJSONArray("videoStreams") ?: JSONArray()
                val candidates = mutableListOf<Pair<Int, String>>()
                for (i in 0 until videoArr.length()) {
                    val item = videoArr.optJSONObject(i) ?: continue
                    if (item.optBoolean("videoOnly", true)) continue
                    val format = item.optString("format")
                    val mime = item.optString("mimeType")
                    if (!format.equals("MPEG_4", ignoreCase = true) &&
                        !format.equals("MP4", ignoreCase = true) &&
                        !mime.contains("video/mp4", ignoreCase = true) &&
                        !mime.contains("video/webm", ignoreCase = true)
                    ) continue
                    val url = item.optString("url")
                    if (!url.startsWith("http") || url.contains(".m3u8", ignoreCase = true)) continue
                    val qualityNum = item.optString("quality").filter { it.isDigit() }.toIntOrNull() ?: 0
                    val mp4Bonus = if (mime.contains("mp4", true) || format.contains("MPEG_4", true)) 10_000 else 0
                    candidates += (mp4Bonus + qualityNum) to url
                }
                for ((_, url) in candidates.sortedByDescending { it.first }) {
                    if (verifyStreamReachable(fastClient, url, allowHls = false)) {
                        return@use PlaybackResolutionResult.Stream(
                            url = url,
                            isHls = false,
                            userAgent = DESKTOP_USER_AGENT,
                            cookieHeader = null,
                            sourceLabel = "Mirror (Piped MP4)"
                        )
                    }
                }
                if (allowHls) {
                    val hls = json.optString("hls").trim()
                    if (hls.startsWith("http") && verifyStreamReachable(fastClient, hls, allowHls = true)) {
                        return@use PlaybackResolutionResult.Stream(
                            url = hls,
                            isHls = true,
                            userAgent = DESKTOP_USER_AGENT,
                            cookieHeader = null,
                            sourceLabel = "Mirror (Piped HLS)"
                        )
                    }
                }
                null
            }
        }.getOrNull()
    }

    private fun querySingleInvidiousHost(
        fastClient: OkHttpClient,
        host: String,
        videoId: String,
        preferAudioOnly: Boolean,
        allowHls: Boolean
    ): PlaybackResolutionResult.Stream? {
        return runCatching {
            val req = Request.Builder()
                .url("$host/api/v1/videos/$videoId")
                .header("User-Agent", DESKTOP_USER_AGENT)
                .build()
            fastClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string() ?: return@use null
                val json = JSONObject(body)

                if (preferAudioOnly) {
                    val adaptive = json.optJSONArray("adaptiveFormats") ?: JSONArray()
                    var audioItag: String? = null
                    var bestBitrate = 0
                    for (i in 0 until adaptive.length()) {
                        val item = adaptive.optJSONObject(i) ?: continue
                        val type = item.optString("type").lowercase()
                        if (!type.contains("audio/mp4")) continue
                        val itag = item.optString("itag").takeIf { it.isNotBlank() } ?: continue
                        val bitrate = item.optString("bitrate").toIntOrNull() ?: 0
                        if (bitrate >= bestBitrate) {
                            bestBitrate = bitrate
                            audioItag = itag
                        }
                    }
                    if (audioItag != null) {
                        val proxiedAudio = "$host/latest_version?id=$videoId&itag=$audioItag&local=true"
                        if (verifyStreamReachable(fastClient, proxiedAudio, allowHls = false)) {
                            return@use PlaybackResolutionResult.Stream(
                                url = proxiedAudio,
                                isHls = false,
                                userAgent = DESKTOP_USER_AGENT,
                                cookieHeader = null,
                                sourceLabel = "Mirror (Invidious Audio)"
                            )
                        }
                    }
                }

                val streams = json.optJSONArray("formatStreams") ?: JSONArray()
                var bestItag: String? = null
                var bestDirectUrl: String? = null
                var bestRes = 0
                for (i in 0 until streams.length()) {
                    val item = streams.optJSONObject(i) ?: continue
                    val container = item.optString("container")
                    if (!container.equals("mp4", ignoreCase = true)) continue
                    val itag = item.optString("itag").takeIf { it.isNotBlank() }
                    val url = item.optString("url")
                    val resNum = item.optString("qualityLabel").filter { it.isDigit() }.toIntOrNull() ?: 0
                    if (resNum >= bestRes) {
                        bestRes = resNum
                        bestItag = itag
                        bestDirectUrl = url.takeIf { it.startsWith("http") && !it.contains(".m3u8", true) }
                    }
                }

                // Prefer local=true proxied URL so playback isn't IP-locked to the Invidious server
                val targetItag = bestItag ?: "18"
                val proxiedVideo = "$host/latest_version?id=$videoId&itag=$targetItag&local=true"
                if (verifyStreamReachable(fastClient, proxiedVideo, allowHls = false)) {
                    return@use PlaybackResolutionResult.Stream(
                        url = proxiedVideo,
                        isHls = false,
                        userAgent = DESKTOP_USER_AGENT,
                        cookieHeader = null,
                        sourceLabel = "Mirror (Invidious Proxy)"
                    )
                }

                if (bestDirectUrl != null && verifyStreamReachable(fastClient, bestDirectUrl, allowHls = false)) {
                    return@use PlaybackResolutionResult.Stream(
                        url = bestDirectUrl,
                        isHls = false,
                        userAgent = DESKTOP_USER_AGENT,
                        cookieHeader = null,
                        sourceLabel = "Mirror (Invidious Direct)"
                    )
                }

                if (allowHls) {
                    val hlsUrl = json.optString("hlsUrl").trim()
                    if (hlsUrl.startsWith("http")) {
                        val proxiedHls = if (hlsUrl.contains("local=true")) hlsUrl else {
                            val sep = if (hlsUrl.contains('?')) '&' else '?'
                            "$hlsUrl${sep}local=true"
                        }
                        if (verifyStreamReachable(fastClient, proxiedHls, allowHls = true)) {
                            return@use PlaybackResolutionResult.Stream(
                                url = proxiedHls,
                                isHls = true,
                                userAgent = DESKTOP_USER_AGENT,
                                cookieHeader = null,
                                sourceLabel = "Mirror (Invidious HLS)"
                            )
                        }
                    }
                }
                null
            }
        }.getOrNull()
    }

    private fun extractFirstGroup(input: String, regex: String): String? {
        val m = Pattern.compile(regex).matcher(input)
        return if (m.find()) m.group(1) else null
    }

    private data class VerifiedInnerTubeStream(
        val url: String,
        val isAudioOnly: Boolean,
        val userAgent: String,
        val cookieHeader: String?,
        val sourceLabel: String
    )

    fun resolveFromWebViewCapture(
        capture: WebCaptureSnapshot,
        preferAudioOnly: Boolean = false,
        excludeSourceLabels: Set<String> = emptySet()
    ): CacheStreamResolutionResult {
        fun isSourceExcluded(label: String): Boolean {
            if (excludeSourceLabels.isEmpty()) return false
            val base = label.removePrefix("Silent ")
            return excludeSourceLabels.any { ex ->
                ex == label || ex == base || ex.removePrefix("Silent ") == base
            }
        }

        val trace = mutableListOf<String>()
        val effUa = capture.userAgent?.takeIf { it.isNotBlank() } ?: MOBILE_USER_AGENT
        val effCookie = capture.cookieHeader?.takeIf { it.isNotBlank() } ?: getYouTubeCookieHeader()
        val effReferer = capture.refererUrl?.takeIf { it.isNotBlank() } ?: "https://m.youtube.com/"
        val effPot = capture.poToken?.takeIf { it.isNotBlank() }

        trace += "WebView context: pot=${if (effPot != null) "yes(${effPot.length} chars)" else "no"}, " +
            "cookies=${if (!effCookie.isNullOrBlank()) "yes" else "no"}, " +
            "playerJson=${capture.playerResponseJson?.let { "${it.length / 1024}KB" } ?: "no"}, " +
            "playerJs=${capture.playerJsPath?.takeLast(30) ?: "no"}"
        if (capture.captureEvents.isNotEmpty()) {
            trace.addAll(capture.captureEvents.takeLast(8))
        }

        // 1. Live WebView progressive URL (captured directly from <video> or non-adaptive /videoplayback)
        val rawProg = capture.progressiveUrl
            ?.takeIf { capture.progressiveFromWebPlayer && it.isNotBlank() && !isNonMediaUiAssetUrl(it) }
        if (rawProg != null && !isSourceExcluded("Web Player Progressive")) {
            val progUrl = appendPoTokenIfMissing(rawProg, effPot)
            if (isStreamUrlUnexpired(progUrl)) {
                val (ok, detail) = Companion.verifyStreamWithDiagnostics(
                    client = httpClient,
                    streamUrl = progUrl,
                    allowHls = false,
                    allowUmp = true,
                    userAgent = effUa,
                    cookieHeader = effCookie,
                    refererUrl = effReferer
                )
                trace += "WebView progressive (${summarizeStreamUrlForLog(progUrl)}): $detail"
                if (ok) {
                    val isAudio = preferAudioOnly || progUrl.contains("mime=audio", ignoreCase = true)
                    return CacheStreamResolutionResult.DirectStream(
                        url = progUrl,
                        isAudioOnly = isAudio,
                        userAgent = effUa,
                        cookieHeader = effCookie,
                        refererUrl = effReferer,
                        sourceLabel = "Web Player Progressive",
                        attemptTrace = trace
                    )
                }
            } else {
                trace += "WebView progressive skipped (expired)"
            }
        }

        // 2. Live WebView playerResponse JSON (supports deciphering signatureCipher + PO token)
        val rawPlayerJson = capture.playerResponseJson?.takeIf { it.isNotBlank() }
        if (rawPlayerJson != null) {
            val jsonObj = runCatching { JSONObject(rawPlayerJson) }.getOrNull()
            if (jsonObj != null) {
                val sd = jsonObj.optJSONObject("streamingData")
                val fmtCount = sd?.optJSONArray("formats")?.length() ?: 0
                val adaptiveCount = sd?.optJSONArray("adaptiveFormats")?.length() ?: 0
                trace += "WebView playerResponse parsed: formats=$fmtCount, adaptive=$adaptiveCount"
                preWarmPlayerJsForJson(jsonObj, capture.playerJsPath)?.let { diag ->
                    trace += diag
                }

                if (fmtCount > 0 && !isSourceExcluded("Web Player JSON Progressive")) {
                    when (
                        val progRes = extractPlayableFromPlayerJson(
                            json = jsonObj,
                            preferAudioOnly = preferAudioOnly,
                            allowHls = false,
                            userAgent = effUa,
                            playerJsPath = capture.playerJsPath,
                            cookieHeader = effCookie
                        )
                    ) {
                        is PlaybackResolutionResult.Stream -> {
                            val finalProgUrl = appendPoTokenIfMissing(progRes.url, effPot)
                            val (ok, detail) = Companion.verifyStreamWithDiagnostics(
                                client = httpClient,
                                streamUrl = finalProgUrl,
                                allowHls = false,
                                allowUmp = true,
                                userAgent = effUa,
                                cookieHeader = effCookie,
                                refererUrl = effReferer
                            )
                            trace += "WebView JSON progressive (${summarizeStreamUrlForLog(finalProgUrl)}): $detail"
                            if (ok) {
                                val isAudio = preferAudioOnly || finalProgUrl.contains("mime=audio", ignoreCase = true)
                                return CacheStreamResolutionResult.DirectStream(
                                    url = finalProgUrl,
                                    isAudioOnly = isAudio,
                                    userAgent = effUa,
                                    cookieHeader = effCookie,
                                    refererUrl = effReferer,
                                    sourceLabel = "Web Player JSON Progressive",
                                    attemptTrace = trace
                                )
                            }
                        }
                        is PlaybackResolutionResult.Blocked -> {
                            trace += "WebView JSON progressive extract failed: ${progRes.reason}"
                        }
                    }
                }

                if (!preferAudioOnly && adaptiveCount > 0 && !isSourceExcluded("Web Player JSON Adaptive")) {
                    extractAdaptivePairFromPlayerJson(
                        json = jsonObj,
                        userAgent = effUa,
                        playerJsPath = capture.playerJsPath,
                        cookieHeader = effCookie,
                        sourceLabel = "Web Player JSON Adaptive",
                        poToken = effPot,
                        refererUrl = effReferer,
                        traceOut = trace
                    )?.let { pair ->
                        return pair.copy(attemptTrace = trace)
                    }
                }
            } else {
                trace += "WebView playerResponse JSON parse failed"
            }
        }

        // 3. Live WebView network-intercepted adaptive pair (H.264/WebM + M4A/WebM)
        val pair = capture.adaptivePair
        val networkAdaptiveLabel = pair?.let {
            "Web Player Adaptive (${if (it.videoIsWebm) "WebM" else "MP4"})"
        }
        if (pair != null && !preferAudioOnly && networkAdaptiveLabel != null && !isSourceExcluded(networkAdaptiveLabel)) {
            val vUrl = appendPoTokenIfMissing(pair.videoUrl, pair.poToken ?: effPot)
            val aUrl = appendPoTokenIfMissing(pair.audioUrl, pair.poToken ?: effPot)
            if (isStreamUrlUnexpired(vUrl) && isStreamUrlUnexpired(aUrl)) {
                val (vOk, vDetail) = Companion.verifyStreamWithDiagnostics(
                    client = httpClient,
                    streamUrl = vUrl,
                    allowHls = false,
                    allowUmp = true,
                    userAgent = pair.userAgent ?: effUa,
                    cookieHeader = pair.cookieHeader ?: effCookie,
                    refererUrl = pair.refererUrl ?: effReferer
                )
                val (aOk, aDetail) = if (vOk) {
                    Companion.verifyStreamWithDiagnostics(
                        client = httpClient,
                        streamUrl = aUrl,
                        allowHls = false,
                        allowUmp = true,
                        userAgent = pair.userAgent ?: effUa,
                        cookieHeader = pair.cookieHeader ?: effCookie,
                        refererUrl = pair.refererUrl ?: effReferer
                    )
                } else {
                    false to "skipped (video failed)"
                }
                trace += "WebView network adaptive video (${summarizeStreamUrlForLog(vUrl)}): $vDetail"
                trace += "WebView network adaptive audio (${summarizeStreamUrlForLog(aUrl)}): $aDetail"
                if (vOk && aOk) {
                    return CacheStreamResolutionResult.AdaptivePair(
                        videoUrl = vUrl,
                        audioUrl = aUrl,
                        videoIsWebm = pair.videoIsWebm,
                        audioIsWebm = pair.audioIsWebm,
                        userAgent = pair.userAgent ?: effUa,
                        cookieHeader = pair.cookieHeader ?: effCookie,
                        refererUrl = pair.refererUrl ?: effReferer,
                        sourceLabel = "Web Player Adaptive (${if (pair.videoIsWebm) "WebM" else "MP4"})",
                        attemptTrace = trace
                    )
                }
            } else {
                trace += "WebView network adaptive pair skipped (expired)"
            }
        }

        return CacheStreamResolutionResult.Unavailable(
            reason = "WebView capture did not yield a reachable media stream yet.",
            attemptTrace = trace
        )
    }

    internal enum class FormatUrlFailReason {
        NONE,
        NO_URL_OR_CIPHER,
        MISSING_CIPHER_BASE_URL,
        MISSING_PLAYER_JS_PATH,
        DECIPHER_RETURNED_NULL
    }

    internal enum class NTransformOutcome {
        NO_N_PARAM,
        TRANSFORMED,
        UNCHANGED,
        SKIPPED_NO_JS_OR_ENGINE
    }

    internal data class AdaptiveScanCipherBreakdown(
        val noUrlOrCipher: Int = 0,
        val missingBaseUrl: Int = 0,
        val missingJsPath: Int = 0,
        val decipherNull: Int = 0,
        val nTransformed: Int = 0,
        val nUnchanged: Int = 0,
        val nSkipped: Int = 0,
        val sampleMissingKeys: String? = null,
        val sampleCipherKeys: String? = null,
        val sampleDecipherMeta: String? = null
    ) {
        val totalFailed: Int
            get() = noUrlOrCipher + missingBaseUrl + missingJsPath + decipherNull

        fun formatFailureSummary(): String? {
            if (totalFailed <= 0) return null
            val parts = buildList {
                if (noUrlOrCipher > 0) {
                    add("noUrlOrCipher=$noUrlOrCipher${sampleMissingKeys?.let { "[$it]" } ?: ""}")
                }
                if (missingBaseUrl > 0) {
                    add("missingBaseUrl=$missingBaseUrl${sampleCipherKeys?.let { "[$it]" } ?: ""}")
                }
                if (missingJsPath > 0) add("missingJsPath=$missingJsPath")
                if (decipherNull > 0) {
                    add("decipherNull=$decipherNull${sampleDecipherMeta?.let { "[$it]" } ?: ""}")
                }
            }
            return parts.joinToString(", ")
        }

        fun formatNTransformSummary(): String? {
            if (nTransformed == 0 && nUnchanged == 0 && nSkipped == 0) return null
            return buildString {
                append("nTx=${nTransformed}ok/${nUnchanged}unchanged")
                if (nSkipped > 0) append("/${nSkipped}skip")
            }
        }
    }

    private data class FormatUrlResolutionDetail(
        val url: String? = null,
        val failReason: FormatUrlFailReason = FormatUrlFailReason.NONE,
        val nOutcome: NTransformOutcome = NTransformOutcome.NO_N_PARAM,
        val sampleKeys: String? = null,
        val sampleDecipherMeta: String? = null
    )

    private data class RawPlayerJsonFetchResult(
        val json: JSONObject? = null,
        val effectiveCookie: String? = null,
        val errorDetail: String? = null
    )

    internal fun shouldExcludeMobileAdaptiveVideoWithoutPot(
        sourceLabel: String,
        mimeType: String,
        hasPoToken: Boolean
    ): Boolean {
        val isMobileClient = sourceLabel.contains("ANDROID", ignoreCase = true) ||
            sourceLabel.contains("IOS", ignoreCase = true)
        return isMobileClient && !hasPoToken && mimeType.lowercase().startsWith("video/")
    }

    private fun extractAdaptivePairFromPlayerJson(
        json: JSONObject,
        userAgent: String,
        playerJsPath: String?,
        cookieHeader: String?,
        sourceLabel: String,
        poToken: String? = null,
        refererUrl: String? = null,
        traceOut: MutableList<String>? = null
    ): CacheStreamResolutionResult.AdaptivePair? {
        val playability = json.optJSONObject("playabilityStatus")
        val pStatus = playability?.optString("status").orEmpty().ifBlank { "unknown" }
        val pReason = playability?.optString("reason").orEmpty().take(90)
        val streamingData = json.optJSONObject("streamingData")
        if (streamingData == null) {
            traceOut?.add("$sourceLabel: no streamingData (playability=$pStatus${if (pReason.isNotBlank()) ": $pReason" else ""})")
            return null
        }
        val adaptive = streamingData.optJSONArray("adaptiveFormats")
        if (adaptive == null || adaptive.length() == 0) {
            val fmtsCount = streamingData.optJSONArray("formats")?.length() ?: 0
            val hasHls = streamingData.optString("hlsManifestUrl").startsWith("http")
            traceOut?.add("$sourceLabel: no adaptiveFormats (playability=$pStatus, formats=$fmtsCount, hls=$hasHls)")
            return null
        }

        val isMobileClient = sourceLabel.contains("ANDROID", ignoreCase = true) ||
            sourceLabel.contains("IOS", ignoreCase = true)
        val effPlayerJsPath = normalizePlayerJsPath(playerJsPath) ?: lastDiscoveredPlayerJsPath
        val effPoToken = normalizePoToken(poToken) ?: if (!isMobileClient) {
            normalizePoToken(lastCapturedPoToken)
        } else {
            null
        }
        val preWarmDiag = preWarmAdaptiveSignatures(adaptive, effPlayerJsPath, sourceLabel)
        if (preWarmDiag != null && traceOut != null) {
            val currentBody = preWarmDiag.substringAfter("]: ", preWarmDiag)
            val prevBody = traceOut.lastOrNull { it.startsWith("JsCipher") }?.substringAfter("]: ", "")
            if (currentBody != prevBody) {
                traceOut.add(preWarmDiag)
            }
        }

        val mp4Videos = mutableListOf<Pair<Int, String>>()
        val webmVideos = mutableListOf<Pair<Int, String>>()
        val deferredMobileMp4Videos = mutableListOf<Pair<Int, String>>()
        val deferredMobileWebmVideos = mutableListOf<Pair<Int, String>>()
        val mp4Audios = mutableListOf<Pair<Int, String>>()
        val webmAudios = mutableListOf<Pair<Int, String>>()
        var noUrlOrCipher = 0
        var missingBaseUrl = 0
        var missingJsPath = 0
        var decipherNull = 0
        var nTransformed = 0
        var nUnchanged = 0
        var nSkipped = 0
        var sampleMissingKeys: String? = null
        var sampleCipherKeys: String? = null
        var sampleDecipherMeta: String? = null

        for (i in 0 until adaptive.length()) {
            val fmt = adaptive.optJSONObject(i) ?: continue
            val mime = fmt.optString("mimeType").lowercase()
            if (mime.isBlank()) continue
            val detail = resolveFormatUrlWithDiag(fmt, effPlayerJsPath)
            val rawUrl = detail.url
            if (rawUrl == null) {
                when (detail.failReason) {
                    FormatUrlFailReason.NO_URL_OR_CIPHER -> {
                        noUrlOrCipher++
                        if (sampleMissingKeys == null) sampleMissingKeys = detail.sampleKeys
                    }
                    FormatUrlFailReason.MISSING_CIPHER_BASE_URL -> {
                        missingBaseUrl++
                        if (sampleCipherKeys == null) sampleCipherKeys = detail.sampleKeys
                    }
                    FormatUrlFailReason.MISSING_PLAYER_JS_PATH -> missingJsPath++
                    FormatUrlFailReason.DECIPHER_RETURNED_NULL -> {
                        decipherNull++
                        if (sampleDecipherMeta == null) sampleDecipherMeta = detail.sampleDecipherMeta
                    }
                    FormatUrlFailReason.NONE -> noUrlOrCipher++
                }
                continue
            }
            when (detail.nOutcome) {
                NTransformOutcome.TRANSFORMED -> nTransformed++
                NTransformOutcome.UNCHANGED -> nUnchanged++
                NTransformOutcome.SKIPPED_NO_JS_OR_ENGINE -> nSkipped++
                NTransformOutcome.NO_N_PARAM -> {}
            }

            val url = appendPoTokenIfMissing(rawUrl, effPoToken)
            if (url.contains(".m3u8", ignoreCase = true) ||
                url.contains("source=yt_otf", ignoreCase = true) ||
                url.contains("otf=1", ignoreCase = true)
            ) continue

            val hasPot = !url.contains(".m3u8", ignoreCase = true) && !extractPoTokenFromUrl(url).isNullOrBlank()
            val isDeferredMobileVideo = shouldExcludeMobileAdaptiveVideoWithoutPot(sourceLabel, mime, hasPot)

            when {
                mime.startsWith("video/mp4") -> {
                    val height = fmt.optInt("height", 0)
                    val isAvc = mime.contains("avc1")
                    // Prefer H.264 honoring user's quality cap for fast reliable Android MediaMuxer output
                    val baseScore = scoreAdaptiveVideoHeight(height, preferredMaxVideoHeight)
                    val codecBonus = if (isAvc) 10_000 else if (mime.contains("av01")) 0 else 4_000
                    val entry = (codecBonus + baseScore) to url
                    if (isDeferredMobileVideo) {
                        deferredMobileMp4Videos += entry
                    } else {
                        mp4Videos += entry
                    }
                }
                mime.startsWith("video/webm") -> {
                    val height = fmt.optInt("height", 0)
                    val baseScore = scoreAdaptiveVideoHeight(height, preferredMaxVideoHeight)
                    val entry = baseScore to url
                    if (isDeferredMobileVideo) {
                        deferredMobileWebmVideos += entry
                    } else {
                        webmVideos += entry
                    }
                }
                mime.startsWith("audio/mp4") -> {
                    val bitrate = fmt.optInt("bitrate", 0)
                    mp4Audios += bitrate to url
                }
                mime.startsWith("audio/webm") -> {
                    val bitrate = fmt.optInt("bitrate", 0)
                    webmAudios += bitrate to url
                }
            }
        }

        val breakdown = AdaptiveScanCipherBreakdown(
            noUrlOrCipher = noUrlOrCipher,
            missingBaseUrl = missingBaseUrl,
            missingJsPath = missingJsPath,
            decipherNull = decipherNull,
            nTransformed = nTransformed,
            nUnchanged = nUnchanged,
            nSkipped = nSkipped,
            sampleMissingKeys = sampleMissingKeys,
            sampleCipherKeys = sampleCipherKeys,
            sampleDecipherMeta = sampleDecipherMeta
        )
        val failSummary = breakdown.formatFailureSummary()
        val nSummary = breakdown.formatNTransformSummary()
        traceOut?.add(
            buildString {
                append("$sourceLabel scan: mp4V=${mp4Videos.size}, mp4A=${mp4Audios.size}, ")
                append("webmV=${webmVideos.size}, webmA=${webmAudios.size}, unresolvedCipher=${breakdown.totalFailed}")
                if (failSummary != null) append(" ($failSummary)")
                if (nSummary != null) append(", $nSummary")
                if (deferredMobileMp4Videos.isNotEmpty() || deferredMobileWebmVideos.isNotEmpty()) {
                    append(" (deferredMobile mp4V=${deferredMobileMp4Videos.size}, webmV=${deferredMobileWebmVideos.size} pending deep probe)")
                }
            }
        )

        val effectiveMp4Candidates = mp4Videos.sortedByDescending { it.first }.take(3) +
            deferredMobileMp4Videos.sortedByDescending { it.first }.take(2)
        val effectiveWebmCandidates = webmVideos.sortedByDescending { it.first }.take(2) +
            deferredMobileWebmVideos.sortedByDescending { it.first }.take(2)

        // First try matching MP4 H.264/MP4 + M4A pair
        val topMp4A = mp4Audios.sortedByDescending { it.first }.take(2)
        if (effectiveMp4Candidates.isNotEmpty() && topMp4A.isEmpty()) {
            traceOut?.add("$sourceLabel: skipped ${effectiveMp4Candidates.size} mp4V (0 mp4A available)")
        } else {
            for ((_, vUrl) in effectiveMp4Candidates) {
                val (vOk, vDetail) = Companion.verifyStreamWithDiagnostics(
                    client = httpClient,
                    streamUrl = vUrl,
                    allowHls = false,
                    allowUmp = true,
                    userAgent = userAgent,
                    cookieHeader = cookieHeader,
                    refererUrl = refererUrl
                )
                traceOut?.add("$sourceLabel mp4V (${summarizeStreamUrlForLog(vUrl)}): $vDetail")
                if (!vOk) continue
                for ((_, aUrl) in topMp4A) {
                    val (aOk, aDetail) = Companion.verifyStreamWithDiagnostics(
                        client = httpClient,
                        streamUrl = aUrl,
                        allowHls = false,
                        allowUmp = true,
                        userAgent = userAgent,
                        cookieHeader = cookieHeader,
                        refererUrl = refererUrl
                    )
                    traceOut?.add("$sourceLabel mp4A (${summarizeStreamUrlForLog(aUrl)}): $aDetail")
                    if (aOk) {
                        return CacheStreamResolutionResult.AdaptivePair(
                            videoUrl = vUrl,
                            audioUrl = aUrl,
                            videoIsWebm = false,
                            audioIsWebm = false,
                            userAgent = userAgent,
                            cookieHeader = cookieHeader,
                            refererUrl = refererUrl,
                            sourceLabel = sourceLabel
                        )
                    }
                }
            }
        }

        // Next try matching WebM + WebM Opus/Vorbis pair
        val topWebmA = webmAudios.sortedByDescending { it.first }.take(2)
        if (effectiveWebmCandidates.isNotEmpty() && topWebmA.isEmpty()) {
            traceOut?.add("$sourceLabel: skipped ${effectiveWebmCandidates.size} webmV (0 webmA available)")
        } else {
            for ((_, vUrl) in effectiveWebmCandidates) {
                val (vOk, vDetail) = Companion.verifyStreamWithDiagnostics(
                    client = httpClient,
                    streamUrl = vUrl,
                    allowHls = false,
                    allowUmp = true,
                    userAgent = userAgent,
                    cookieHeader = cookieHeader,
                    refererUrl = refererUrl
                )
                traceOut?.add("$sourceLabel webmV (${summarizeStreamUrlForLog(vUrl)}): $vDetail")
                if (!vOk) continue
                for ((_, aUrl) in topWebmA) {
                    val (aOk, aDetail) = Companion.verifyStreamWithDiagnostics(
                        client = httpClient,
                        streamUrl = aUrl,
                        allowHls = false,
                        allowUmp = true,
                        userAgent = userAgent,
                        cookieHeader = cookieHeader,
                        refererUrl = refererUrl
                    )
                    traceOut?.add("$sourceLabel webmA (${summarizeStreamUrlForLog(aUrl)}): $aDetail")
                    if (aOk) {
                        return CacheStreamResolutionResult.AdaptivePair(
                            videoUrl = vUrl,
                            audioUrl = aUrl,
                            videoIsWebm = true,
                            audioIsWebm = true,
                            userAgent = userAgent,
                            cookieHeader = cookieHeader,
                            refererUrl = refererUrl,
                            sourceLabel = "$sourceLabel (WebM)"
                        )
                    }
                }
            }
        }
        return null
    }

    private fun parseInnerTubeHttpError(code: Int, rawBody: String?): String {
        val body = rawBody?.trim().orEmpty()
        if (body.isNotBlank()) {
            val parsed = runCatching {
                val err = JSONObject(body).optJSONObject("error")
                val status = err?.optString("status").orEmpty().trim()
                val msg = err?.optString("message").orEmpty().trim()
                buildString {
                    if (status.isNotBlank()) append(status)
                    if (msg.isNotBlank()) {
                        if (isNotEmpty()) append(": ")
                        append(msg.take(90))
                    }
                }.takeIf { it.isNotBlank() }
            }.getOrNull()
            if (!parsed.isNullOrBlank()) {
                return "HTTP $code ($parsed)"
            }
        }
        return "HTTP $code"
    }

    private fun executeInnerTubePlayerPost(
        videoId: String,
        client: InnerTubeClientConfig,
        cookieHeader: String?,
        sapisidAuth: String?,
        visitorData: String?,
        sts: Int?,
        apiKey: String?,
        poToken: String?
    ): RawPlayerJsonFetchResult {
        return runCatching {
            val isWebOrTvClient = client.youtubeClientId != null
            val clientObj = JSONObject().apply {
                put("clientName", client.clientName)
                put("clientVersion", client.clientVersion)
                put("hl", "en")
                put("gl", "US")
                if (isWebOrTvClient) {
                    visitorData?.takeIf { it.isNotBlank() }?.let { put("visitorData", it) }
                }
                client.androidSdkVersion?.let { put("androidSdkVersion", it) }
                client.deviceMake?.let { put("deviceMake", it) }
                client.deviceModel?.let { put("deviceModel", it) }
                client.osName?.let { put("osName", it) }
                client.osVersion?.let { put("osVersion", it) }
            }
            val contextObj = JSONObject().apply {
                put("client", clientObj)
                if (client.embedUrl != null) {
                    put("thirdParty", JSONObject().apply {
                        put("embedUrl", client.embedUrl)
                    })
                }
            }
            val effPot = normalizePoToken(poToken)
            val payload = JSONObject().apply {
                put("videoId", videoId)
                put("context", contextObj)
                put("contentCheckOk", true)
                put("racyCheckOk", true)
                if (isWebOrTvClient && effPot != null) {
                    put(
                        "serviceIntegrityDimensions",
                        JSONObject().apply {
                            put("poToken", effPot)
                        }
                    )
                }
                if (isWebOrTvClient && sts != null) {
                    put(
                        "playbackContext",
                        JSONObject().apply {
                            put(
                                "contentPlaybackContext",
                                JSONObject().apply {
                                    put("signatureTimestamp", sts)
                                }
                            )
                        }
                    )
                }
            }.toString()

            val cleanApiKey = apiKey?.takeIf { it.isNotBlank() }
            val apiUrl = if (isWebOrTvClient && cleanApiKey != null) {
                "${client.origin}/youtubei/v1/player?key=$cleanApiKey&prettyPrint=false"
            } else {
                "${client.origin}/youtubei/v1/player?prettyPrint=false"
            }

            val requestBuilder = Request.Builder()
                .url(apiUrl)
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("User-Agent", client.userAgent)
                .header("Accept-Language", "en-US,en;q=0.9")

            client.youtubeClientId?.let {
                requestBuilder.header("X-Youtube-Client-Name", it)
                requestBuilder.header("X-Youtube-Client-Version", client.clientVersion)
            }
            if (isWebOrTvClient) {
                visitorData?.takeIf { it.isNotBlank() }?.let {
                    requestBuilder.header("X-Goog-Visitor-Id", it)
                }
            }

            val effectiveCookie = if (client.sendAuth && !cookieHeader.isNullOrBlank()) cookieHeader else null
            if (effectiveCookie != null) {
                requestBuilder.header("Cookie", effectiveCookie)
                requestBuilder.header("Origin", client.origin)
                requestBuilder.header("X-Origin", client.origin)
                requestBuilder.header("Referer", client.refererUrl)
                requestBuilder.header("X-Goog-AuthUser", "0")
                requestBuilder.header("X-Youtube-Bootstrap-Logged-In", "true")
                if (!sapisidAuth.isNullOrBlank()) {
                    requestBuilder.header("Authorization", sapisidAuth)
                }
            }

            httpClient.newCall(requestBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    val errBody = runCatching { response.body?.string() }.getOrNull()
                    return@use RawPlayerJsonFetchResult(
                        effectiveCookie = effectiveCookie,
                        errorDetail = parseInnerTubeHttpError(response.code, errBody)
                    )
                }
                val body = response.body?.string() ?: return@use RawPlayerJsonFetchResult(
                    effectiveCookie = effectiveCookie,
                    errorDetail = "empty body"
                )
                RawPlayerJsonFetchResult(json = JSONObject(body), effectiveCookie = effectiveCookie)
            }
        }.getOrElse { err ->
            RawPlayerJsonFetchResult(errorDetail = "${err::class.java.simpleName}: ${err.message?.take(60) ?: "error"}")
        }
    }

    private fun fetchInnerTubeRawPlayerJson(
        videoId: String,
        client: InnerTubeClientConfig,
        cookieHeader: String?,
        sapisidAuth: String?,
        watchContext: WatchPageContext?,
        poToken: String? = null
    ): RawPlayerJsonFetchResult {
        val isWebOrTvClient = client.youtubeClientId != null
        val cleanPot = normalizePoToken(poToken)
        var res = executeInnerTubePlayerPost(
            videoId = videoId,
            client = client,
            cookieHeader = cookieHeader,
            sapisidAuth = sapisidAuth,
            visitorData = watchContext?.visitorData,
            sts = watchContext?.sts,
            apiKey = watchContext?.apiKey,
            poToken = cleanPot
        )
        if (res.json == null && isWebOrTvClient && res.errorDetail?.startsWith("HTTP 400") == true) {
            if (cleanPot != null) {
                res = executeInnerTubePlayerPost(
                    videoId = videoId,
                    client = client,
                    cookieHeader = cookieHeader,
                    sapisidAuth = sapisidAuth,
                    visitorData = watchContext?.visitorData,
                    sts = watchContext?.sts,
                    apiKey = watchContext?.apiKey,
                    poToken = null
                )
            }
            if (res.json == null && res.errorDetail?.startsWith("HTTP 400") == true &&
                (watchContext?.sts != null || !watchContext?.visitorData.isNullOrBlank() || !watchContext?.apiKey.isNullOrBlank())
            ) {
                res = executeInnerTubePlayerPost(
                    videoId = videoId,
                    client = client,
                    cookieHeader = cookieHeader,
                    sapisidAuth = sapisidAuth,
                    visitorData = null,
                    sts = null,
                    apiKey = null,
                    poToken = null
                )
            }
        }
        return res
    }

    suspend fun resolveProgressiveStreamForCache(
        videoId: String,
        preferAudioOnly: Boolean = false,
        excludeSourceLabels: Set<String> = emptySet(),
        poTokenOverride: String? = null,
        playerJsPathOverride: String? = null
    ): CacheStreamResolutionResult = withContext(Dispatchers.IO) {
        val cookieHeader = getYouTubeCookieHeader()
        val hasSapisidAuth = cookieHeader?.let { buildSapisidAuthHeader(it) } != null
        val signedIn = hasSapisidAuth || isYouTubeSignedIn()
        val trace = mutableListOf<String>()
        var lastBlockReason: String? = null
        var sawHlsOnly = false

        fun isSourceExcluded(label: String): Boolean {
            if (excludeSourceLabels.isEmpty()) return false
            return excludeSourceLabels.any { excluded ->
                label.equals(excluded, ignoreCase = true) ||
                    (excluded.endsWith(" (WebM)", ignoreCase = true) &&
                        label.equals(excluded.removeSuffix(" (WebM)"), ignoreCase = true)) ||
                    label.equals("$excluded (WebM)", ignoreCase = true)
            }
        }

        val allClients = buildInnerTubeClientList(signedIn = signedIn)
        val fastClients = if (!signedIn) allClients.filter { !it.sendAuth && it.youtubeClientId == null } else emptyList()
        val otherClients = if (!signedIn) allClients.filterNot { !it.sendAuth && it.youtubeClientId == null } else allClients
        trace += "Resolver context: signedIn=$signedIn (cookie=${!cookieHeader.isNullOrBlank()}, sapisid=$hasSapisidAuth), fastClients=${fastClients.size}, mainClients=${otherClients.size}" +
            if (excludeSourceLabels.isNotEmpty()) ", excluded=${excludeSourceLabels.joinToString(",")}" else ""

        // 1. Public privacy mirrors (Piped / Invidious / Cobalt) first for instant unblocked MP4/Audio
        if (!isSourceExcluded("Public Mirror Progressive")) {
            fetchPublicMirrorStream(
                videoId = videoId,
                preferAudioOnly = preferAudioOnly,
                allowHls = false,
                timeoutMs = 7000L
            )?.let { mirrorRes ->
                val mirrorLabel = mirrorRes.sourceLabel ?: "Public Mirror Progressive"
                if (!mirrorRes.isHls && !mirrorRes.url.contains(".m3u8", ignoreCase = true) && !isSourceExcluded(mirrorLabel)) {
                    val isAudio = preferAudioOnly || mirrorRes.url.contains("mime=audio", ignoreCase = true)
                    return@withContext CacheStreamResolutionResult.DirectStream(
                        url = mirrorRes.url,
                        isAudioOnly = isAudio,
                        userAgent = mirrorRes.userAgent,
                        cookieHeader = null,
                        sourceLabel = mirrorLabel,
                        attemptTrace = trace
                    )
                }
            }
        }
        trace += "Public mirrors: no progressive stream on initial check"

        val cachedPlayerJsons = HashMap<String, RawPlayerJsonFetchResult>()

        // 2. Fast native progressive InnerTube clients (ANDROID_VR, ANDROID, ANDROID_MUSIC, ANDROID_TESTSUITE, etc.)
        for (client in fastClients) {
            val clientLabel = "InnerTube (${client.label})"
            val adaptiveLabel = "InnerTube Adaptive (${client.label})"
            if (isSourceExcluded(clientLabel) && isSourceExcluded(adaptiveLabel)) {
                trace += "$clientLabel: skipped (excluded from retry)"
                continue
            }
            val fetchRes = fetchInnerTubeRawPlayerJson(
                videoId = videoId,
                client = client,
                cookieHeader = null,
                sapisidAuth = null,
                watchContext = null,
                poToken = null
            )
            cachedPlayerJsons[client.label] = fetchRes
            if (isSourceExcluded(clientLabel)) {
                trace += "$clientLabel: skipped (excluded from retry)"
                continue
            }
            val json = fetchRes.json
            val res = if (json == null) {
                PlaybackResolutionResult.Blocked(
                    reason = "YouTube returned ${fetchRes.errorDetail ?: "error"}",
                    requiresSignIn = false
                )
            } else {
                extractPlayableFromPlayerJson(
                    json = json,
                    preferAudioOnly = preferAudioOnly,
                    allowHls = false,
                    userAgent = client.userAgent,
                    playerJsPath = null,
                    cookieHeader = null
                )
            }
            when (res) {
                is PlaybackResolutionResult.Stream -> {
                    if (!res.isHls && !res.url.contains(".m3u8", ignoreCase = true)) {
                        val (ok, detail) = Companion.verifyStreamWithDiagnostics(
                            client = httpClient,
                            streamUrl = res.url,
                            allowHls = false,
                            allowUmp = false,
                            userAgent = res.userAgent,
                            cookieHeader = null
                        )
                        if (ok) {
                            val isAudio = preferAudioOnly || res.url.contains("mime=audio", ignoreCase = true)
                            return@withContext CacheStreamResolutionResult.DirectStream(
                                url = res.url,
                                isAudioOnly = isAudio,
                                userAgent = res.userAgent,
                                cookieHeader = null,
                                sourceLabel = clientLabel,
                                attemptTrace = trace
                            )
                        }
                        trace += "${client.clientName}: stream rejected ($detail) [${summarizeStreamUrlForLog(res.url)}]"
                    } else {
                        trace += "${client.clientName}: skipped HLS progressive stream"
                    }
                }
                is PlaybackResolutionResult.Blocked -> {
                    lastBlockReason = lastBlockReason ?: res.reason
                    trace += "${client.clientName}: ${res.reason}"
                }
            }
        }

        // 2. Watch page HTML + Web/Embedded InnerTube clients with signature deciphering (progressive only)
        val rawWatchContext = fetchWatchPageContext(videoId, cookieHeader)
        val effectivePlayerJsPath = normalizePlayerJsPath(playerJsPathOverride)
            ?: rawWatchContext?.playerJsPath
            ?: lastDiscoveredPlayerJsPath
            ?: discoverPlayerJsPathFallback(videoId, cookieHeader)
        val effectivePoToken = normalizePoToken(poTokenOverride) ?: normalizePoToken(lastCapturedPoToken)
        trace += "Watch context: html=${rawWatchContext != null}, resp=${rawWatchContext?.playerResponse != null}, " +
            "sts=${rawWatchContext?.sts ?: -1}, visitor=${!rawWatchContext?.visitorData.isNullOrBlank()}, " +
            "apiKey=${!rawWatchContext?.apiKey.isNullOrBlank()}, " +
            "playerJs=${effectivePlayerJsPath?.takeLast(32) ?: "none"}, " +
            "pot=${if (effectivePoToken.isNullOrBlank()) "no" else "yes(${effectivePoToken.length})"}"
        val watchContext = rawWatchContext?.let {
            if (it.playerJsPath == null && effectivePlayerJsPath != null) it.copy(playerJsPath = effectivePlayerJsPath) else it
        } ?: effectivePlayerJsPath?.let { WatchPageContext(playerJsPath = it) }

        for (client in otherClients) {
            val clientLabel = "InnerTube (${client.label})"
            val adaptiveLabel = "InnerTube Adaptive (${client.label})"
            if (isSourceExcluded(clientLabel) && isSourceExcluded(adaptiveLabel)) {
                trace += "$clientLabel: skipped (excluded from retry)"
                continue
            }
            val clientSapisidAuth = if (client.sendAuth && !cookieHeader.isNullOrBlank()) {
                buildSapisidAuthHeader(cookieHeader, client.origin)
            } else {
                null
            }
            val clientPoToken = if (client.youtubeClientId != null) effectivePoToken else null
            val clientReferer = if (client.youtubeClientId != null) client.refererUrl else null
            val fetchRes = cachedPlayerJsons[client.label] ?: fetchInnerTubeRawPlayerJson(
                videoId = videoId,
                client = client,
                cookieHeader = cookieHeader,
                sapisidAuth = clientSapisidAuth,
                watchContext = watchContext,
                poToken = clientPoToken
            ).also { cachedPlayerJsons[client.label] = it }

            if (isSourceExcluded(clientLabel)) {
                trace += "$clientLabel: skipped (excluded from retry)"
                continue
            }

            fun tryVerifyVariant(
                url: String,
                userAgent: String?,
                cookie: String?,
                variantTag: String
            ): CacheStreamResolutionResult.DirectStream? {
                val (ok, detail) = Companion.verifyStreamWithDiagnostics(
                    client = httpClient,
                    streamUrl = url,
                    allowHls = false,
                    allowUmp = false,
                    userAgent = userAgent,
                    cookieHeader = cookie,
                    refererUrl = clientReferer
                )
                if (ok) {
                    val isAudio = preferAudioOnly || url.contains("mime=audio", ignoreCase = true)
                    return CacheStreamResolutionResult.DirectStream(
                        url = url,
                        isAudioOnly = isAudio,
                        userAgent = userAgent,
                        cookieHeader = cookie,
                        refererUrl = clientReferer,
                        sourceLabel = clientLabel,
                        attemptTrace = trace
                    )
                }
                trace += "$variantTag: stream rejected ($detail)"
                return null
            }

            val progDiag = StringBuilder()
            val json = fetchRes.json
            val res = if (json == null) {
                PlaybackResolutionResult.Blocked(
                    reason = "YouTube returned ${fetchRes.errorDetail ?: "error"}",
                    requiresSignIn = false
                )
            } else {
                extractPlayableFromPlayerJson(
                    json = json,
                    preferAudioOnly = preferAudioOnly,
                    allowHls = false,
                    userAgent = client.userAgent,
                    playerJsPath = watchContext?.playerJsPath,
                    cookieHeader = fetchRes.effectiveCookie,
                    poToken = clientPoToken,
                    diagOut = progDiag
                )
            }
            when (res) {
                is PlaybackResolutionResult.Stream -> {
                    if (!res.isHls && !res.url.contains(".m3u8", ignoreCase = true)) {
                        val (ok, detail) = Companion.verifyStreamWithDiagnostics(
                            client = httpClient,
                            streamUrl = res.url,
                            allowHls = false,
                            allowUmp = false,
                            userAgent = res.userAgent,
                            cookieHeader = res.cookieHeader,
                            refererUrl = clientReferer
                        )
                        if (ok) {
                            val isAudio = preferAudioOnly || res.url.contains("mime=audio", ignoreCase = true)
                            return@withContext CacheStreamResolutionResult.DirectStream(
                                url = res.url,
                                isAudioOnly = isAudio,
                                userAgent = res.userAgent,
                                cookieHeader = res.cookieHeader,
                                refererUrl = clientReferer,
                                sourceLabel = clientLabel,
                                attemptTrace = trace
                            )
                        }
                        trace += "${client.label}: stream rejected ($detail) [${summarizeStreamUrlForLog(res.url)}]"

                        val strippedPotUrl = stripUrlQueryParam(res.url, "pot")
                        if (strippedPotUrl != res.url) {
                            tryVerifyVariant(strippedPotUrl, res.userAgent, res.cookieHeader, "${client.label} (strip-pot)")
                                ?.let { return@withContext it }
                        }
                        if (!res.cookieHeader.isNullOrBlank()) {
                            tryVerifyVariant(res.url, res.userAgent, null, "${client.label} (no-cookie)")
                                ?.let { return@withContext it }
                            if (strippedPotUrl != res.url) {
                                tryVerifyVariant(strippedPotUrl, res.userAgent, null, "${client.label} (strip-pot,no-cookie)")
                                    ?.let { return@withContext it }
                            }
                        }

                        if (!clientPoToken.isNullOrBlank() && client.youtubeClientId != null) {
                            val noPotFetch = fetchInnerTubeRawPlayerJson(
                                videoId = videoId,
                                client = client,
                                cookieHeader = cookieHeader,
                                sapisidAuth = clientSapisidAuth,
                                watchContext = watchContext,
                                poToken = null
                            )
                            val noPotDiag = StringBuilder()
                            val noPotRes = noPotFetch.json?.let { noPotJson ->
                                extractPlayableFromPlayerJson(
                                    json = noPotJson,
                                    preferAudioOnly = preferAudioOnly,
                                    allowHls = false,
                                    userAgent = client.userAgent,
                                    playerJsPath = watchContext?.playerJsPath,
                                    cookieHeader = noPotFetch.effectiveCookie,
                                    poToken = null,
                                    diagOut = noPotDiag
                                )
                            }
                            if (noPotRes is PlaybackResolutionResult.Stream && !noPotRes.isHls && !noPotRes.url.contains(".m3u8", true)) {
                                tryVerifyVariant(noPotRes.url, noPotRes.userAgent, noPotRes.cookieHeader, "${client.label} (no-pot retry)")
                                    ?.let { return@withContext it }
                                if (!noPotRes.cookieHeader.isNullOrBlank()) {
                                    tryVerifyVariant(noPotRes.url, noPotRes.userAgent, null, "${client.label} (no-pot,no-cookie)")
                                        ?.let { return@withContext it }
                                }
                            } else {
                                val reason = (noPotRes as? PlaybackResolutionResult.Blocked)?.reason
                                    ?: noPotFetch.errorDetail
                                    ?: "no progressive stream"
                                val extra = noPotDiag.toString().takeIf { it.isNotBlank() }?.let { " [$it]" } ?: ""
                                trace += "${client.label} (no-pot retry): $reason$extra"
                            }
                        }
                    } else {
                        trace += "${client.label}: skipped HLS progressive stream"
                    }
                }
                is PlaybackResolutionResult.Blocked -> {
                    lastBlockReason = lastBlockReason ?: res.reason
                    val extra = progDiag.toString().takeIf { it.isNotBlank() }?.let { " [$it]" } ?: ""
                    trace += "${client.label}: ${res.reason}$extra"
                }
            }

            // Per-account SABR/403 workaround: retry MWEB / TVHTML5 / WEB_SAFARI anonymously
            if (client.sendAuth && !cookieHeader.isNullOrBlank() &&
                client.label in setOf("MWEB", "TVHTML5", "WEB_SAFARI")
            ) {
                val anonClient = client.copy(sendAuth = false)
                val anonFetch = fetchInnerTubeRawPlayerJson(
                    videoId = videoId,
                    client = anonClient,
                    cookieHeader = null,
                    sapisidAuth = null,
                    watchContext = watchContext?.copy(visitorData = null),
                    poToken = null
                )
                val anonDiag = StringBuilder()
                val anonRes = anonFetch.json?.let { anonJson ->
                    extractPlayableFromPlayerJson(
                        json = anonJson,
                        preferAudioOnly = preferAudioOnly,
                        allowHls = false,
                        userAgent = anonClient.userAgent,
                        playerJsPath = watchContext?.playerJsPath,
                        cookieHeader = null,
                        poToken = null,
                        diagOut = anonDiag
                    )
                }
                if (anonRes is PlaybackResolutionResult.Stream && !anonRes.isHls && !anonRes.url.contains(".m3u8", true)) {
                    tryVerifyVariant(anonRes.url, anonRes.userAgent, null, "${client.label} (anon retry)")
                        ?.let { return@withContext it }
                } else {
                    val reason = (anonRes as? PlaybackResolutionResult.Blocked)?.reason
                        ?: anonFetch.errorDetail
                        ?: "no progressive stream"
                    val extra = anonDiag.toString().takeIf { it.isNotBlank() }?.let { " [$it]" } ?: ""
                    trace += "${client.label} (anon retry): $reason$extra"
                }
            }
        }

        // 3. Direct HTML ytInitialPlayerResponse progressive formats
        if (!isSourceExcluded("YouTube Watch HTML")) {
            watchContext?.playerResponse?.let { playerJson ->
                val hlsUrl = playerJson.optJSONObject("streamingData")?.optString("hlsManifestUrl").orEmpty()
                if (hlsUrl.startsWith("http")) sawHlsOnly = true
                val htmlDiag = StringBuilder()
                val htmlRes = extractPlayableFromPlayerJson(
                    json = playerJson,
                    preferAudioOnly = preferAudioOnly,
                    allowHls = false,
                    userAgent = watchContext.userAgent ?: DESKTOP_USER_AGENT,
                    playerJsPath = effectivePlayerJsPath,
                    cookieHeader = cookieHeader,
                    poToken = effectivePoToken,
                    diagOut = htmlDiag
                )
                if (htmlRes is PlaybackResolutionResult.Stream && !htmlRes.isHls && !htmlRes.url.contains(".m3u8", true)) {
                    val watchRef = if (watchContext.userAgent?.contains("Mobile", ignoreCase = true) == true) {
                        "https://m.youtube.com/"
                    } else {
                        "https://www.youtube.com/"
                    }
                    val (ok, detail) = Companion.verifyStreamWithDiagnostics(
                        client = httpClient,
                        streamUrl = htmlRes.url,
                        allowHls = false,
                        allowUmp = false,
                        userAgent = htmlRes.userAgent,
                        cookieHeader = htmlRes.cookieHeader,
                        refererUrl = watchRef
                    )
                    if (ok) {
                        val isAudio = preferAudioOnly || htmlRes.url.contains("mime=audio", ignoreCase = true)
                        return@withContext CacheStreamResolutionResult.DirectStream(
                            url = htmlRes.url,
                            isAudioOnly = isAudio,
                            userAgent = htmlRes.userAgent,
                            cookieHeader = htmlRes.cookieHeader,
                            refererUrl = watchRef,
                            sourceLabel = "YouTube Watch HTML",
                            attemptTrace = trace
                        )
                    }
                    trace += "Watch HTML: stream rejected ($detail) [${summarizeStreamUrlForLog(htmlRes.url)}]"
                } else if (htmlRes is PlaybackResolutionResult.Blocked) {
                    val extra = htmlDiag.toString().takeIf { it.isNotBlank() }?.let { " [$it]" } ?: ""
                    trace += "Watch HTML: ${htmlRes.reason}$extra"
                } else {
                    trace += "Watch HTML: skipped HLS progressive stream"
                }
            } ?: run {
                trace += "Watch HTML: unavailable"
            }
        } else {
            trace += "YouTube Watch HTML: skipped (excluded from retry)"
        }

        // 4. YouTube Embed page progressive formats
        if (!isSourceExcluded("YouTube Embed HTML")) {
            val embedDiag = StringBuilder()
            val embedRes = fetchEmbedPageStream(
                videoId = videoId,
                cookieHeader = cookieHeader,
                allowHls = false,
                poToken = effectivePoToken,
                diagOut = embedDiag
            )
            if (embedRes != null && !embedRes.isHls && !embedRes.url.contains(".m3u8", ignoreCase = true)) {
                val (ok, detail) = Companion.verifyStreamWithDiagnostics(
                    client = httpClient,
                    streamUrl = embedRes.url,
                    allowHls = false,
                    allowUmp = false,
                    userAgent = embedRes.userAgent,
                    cookieHeader = embedRes.cookieHeader,
                    refererUrl = "https://www.youtube.com/"
                )
                if (ok) {
                    val isAudio = preferAudioOnly || embedRes.url.contains("mime=audio", ignoreCase = true)
                    return@withContext CacheStreamResolutionResult.DirectStream(
                        url = embedRes.url,
                        isAudioOnly = isAudio,
                        userAgent = embedRes.userAgent,
                        cookieHeader = embedRes.cookieHeader,
                        refererUrl = "https://www.youtube.com/",
                        sourceLabel = "YouTube Embed HTML",
                        attemptTrace = trace
                    )
                }
                trace += "Embed HTML: stream rejected ($detail) [${summarizeStreamUrlForLog(embedRes.url)}]"
            } else {
                val reasonText = embedDiag.toString().ifBlank { "no progressive format" }
                trace += "Embed HTML: $reasonText"
            }
        } else {
            trace += "YouTube Embed HTML: skipped (excluded from retry)"
        }

        // 5. Public privacy mirrors (progressive MP4/WebM or Cobalt only; allowHls = false)
        if (!isSourceExcluded("Public Mirror Progressive")) {
            fetchPublicMirrorStream(
                videoId = videoId,
                preferAudioOnly = preferAudioOnly,
                allowHls = false,
                timeoutMs = 8500L
            )?.let { mirrorRes ->
                val mirrorLabel = mirrorRes.sourceLabel ?: "Public Mirror Progressive"
                if (!mirrorRes.isHls && !mirrorRes.url.contains(".m3u8", ignoreCase = true) && !isSourceExcluded(mirrorLabel)) {
                    val isAudio = preferAudioOnly || mirrorRes.url.contains("mime=audio", ignoreCase = true)
                    return@withContext CacheStreamResolutionResult.DirectStream(
                        url = mirrorRes.url,
                        isAudioOnly = isAudio,
                        userAgent = mirrorRes.userAgent,
                        cookieHeader = null,
                        sourceLabel = mirrorLabel,
                        attemptTrace = trace
                    )
                }
            }
        }
        trace += "Public mirrors: no progressive ${if (preferAudioOnly) "audio" else "MP4"} stream"

        // 6. Adaptive Video + Audio pair from Watch HTML or InnerTube (muxed locally into MP4/WebM)
        if (!preferAudioOnly) {
            if (!isSourceExcluded("Watch HTML Adaptive Pair")) {
                watchContext?.playerResponse?.let { playerJson ->
                    extractAdaptivePairFromPlayerJson(
                        json = playerJson,
                        userAgent = watchContext.userAgent ?: DESKTOP_USER_AGENT,
                        playerJsPath = effectivePlayerJsPath,
                        cookieHeader = cookieHeader,
                        sourceLabel = "Watch HTML Adaptive Pair",
                        poToken = effectivePoToken,
                        refererUrl = if (watchContext.userAgent?.contains("Mobile", true) == true) "https://m.youtube.com/" else "https://www.youtube.com/",
                        traceOut = trace
                    )?.let { pair ->
                        return@withContext pair.copy(attemptTrace = trace)
                    }
                }
            } else {
                trace += "Watch HTML Adaptive Pair: skipped (excluded from retry)"
            }
            for (client in allClients) {
                val adaptiveLabel = "InnerTube Adaptive (${client.label})"
                if (isSourceExcluded(adaptiveLabel)) {
                    trace += "$adaptiveLabel: skipped (excluded from retry)"
                    continue
                }
                val clientSapisidAuth = if (client.sendAuth && !cookieHeader.isNullOrBlank()) {
                    buildSapisidAuthHeader(cookieHeader, client.origin)
                } else {
                    null
                }
                val clientPoToken = if (client.youtubeClientId != null) effectivePoToken else null
                val fetchRes = cachedPlayerJsons[client.label] ?: fetchInnerTubeRawPlayerJson(
                    videoId = videoId,
                    client = client,
                    cookieHeader = cookieHeader,
                    sapisidAuth = clientSapisidAuth,
                    watchContext = watchContext,
                    poToken = clientPoToken
                )
                val rawJson = fetchRes.json
                if (rawJson == null) {
                    trace += "$adaptiveLabel: player JSON failed (${fetchRes.errorDetail ?: "unknown"})"
                    continue
                }
                extractAdaptivePairFromPlayerJson(
                    json = rawJson,
                    userAgent = client.userAgent,
                    playerJsPath = effectivePlayerJsPath,
                    cookieHeader = fetchRes.effectiveCookie,
                    sourceLabel = adaptiveLabel,
                    poToken = clientPoToken,
                    refererUrl = if (client.youtubeClientId != null) client.refererUrl else null,
                    traceOut = trace
                )?.let { pair ->
                    return@withContext pair.copy(attemptTrace = trace)
                }
            }
            trace += "Adaptive video+audio: no verified unblocked pair"
        }

        val finalReason = when {
            sawHlsOnly -> "YouTube provided only adaptive streams without direct API access. Play the clip in Web Player (signed in) so the app can capture and cache it."
            !lastBlockReason.isNullOrBlank() -> "Direct stream blocked ($lastBlockReason). Play the clip in Web Player (signed in) to capture & cache it."
            else -> "Could not resolve a direct downloadable stream. Play the clip in Web Player (signed in) to capture & cache it."
        }
        CacheStreamResolutionResult.Unavailable(
            reason = finalReason,
            attemptTrace = trace,
            sawHlsOnly = sawHlsOnly
        )
    }

    private suspend fun tryFetchInnerTubeProgressiveUrl(
        videoId: String,
        preferAudioOnly: Boolean,
        preloadedWatchContext: WatchPageContext? = null
    ): VerifiedInnerTubeStream? {
        val cookieHeader = getYouTubeCookieHeader()
        val hasSapisidAuth = cookieHeader?.let { buildSapisidAuthHeader(it) } != null
        val signedIn = hasSapisidAuth || isYouTubeSignedIn()

        if (!signedIn) {
            val fastAnonymousClients = buildInnerTubeClientList(signedIn = false)
                .filter { !it.sendAuth && it.youtubeClientId == null }
            for (client in fastAnonymousClients) {
                val resolved = fetchInnerTubeStream(
                    videoId = videoId,
                    client = client,
                    preferAudioOnly = preferAudioOnly,
                    allowHls = false,
                    cookieHeader = null,
                    sapisidAuth = null,
                    watchContext = null
                )
                if (resolved is PlaybackResolutionResult.Stream &&
                    !resolved.isHls &&
                    !resolved.url.contains(".m3u8", true) &&
                    verifyStreamReachable(httpClient, resolved.url, allowHls = false, userAgent = resolved.userAgent, cookieHeader = null)
                ) {
                    return VerifiedInnerTubeStream(
                        url = resolved.url,
                        isAudioOnly = preferAudioOnly || resolved.url.contains("mime=audio", ignoreCase = true),
                        userAgent = resolved.userAgent ?: client.userAgent,
                        cookieHeader = null,
                        sourceLabel = "InnerTube Audio (${client.clientName})"
                    )
                }
            }
        }

        val watchContext = preloadedWatchContext ?: fetchWatchPageContext(videoId, cookieHeader)
        val clients = buildInnerTubeClientList(signedIn = signedIn)
            .let { list ->
                if (!signedIn) list.filterNot { !it.sendAuth && it.youtubeClientId == null } else list
            }
        for (client in clients) {
            val clientSapisidAuth = if (client.sendAuth && !cookieHeader.isNullOrBlank()) {
                buildSapisidAuthHeader(cookieHeader, client.origin)
            } else {
                null
            }
            val resolved = fetchInnerTubeStream(
                videoId = videoId,
                client = client,
                preferAudioOnly = preferAudioOnly,
                allowHls = false,
                cookieHeader = cookieHeader,
                sapisidAuth = clientSapisidAuth,
                watchContext = watchContext
            )
            if (resolved is PlaybackResolutionResult.Stream &&
                !resolved.isHls &&
                !resolved.url.contains(".m3u8", true) &&
                verifyStreamReachable(httpClient, resolved.url, allowHls = false, userAgent = resolved.userAgent, cookieHeader = resolved.cookieHeader)
            ) {
                return VerifiedInnerTubeStream(
                    url = resolved.url,
                    isAudioOnly = preferAudioOnly || resolved.url.contains("mime=audio", ignoreCase = true),
                    userAgent = resolved.userAgent ?: client.userAgent,
                    cookieHeader = resolved.cookieHeader,
                    sourceLabel = "InnerTube Audio (${client.clientName})"
                )
            }
        }
        watchContext?.playerResponse?.let { playerJson ->
            val htmlRes = extractPlayableFromPlayerJson(
                json = playerJson,
                preferAudioOnly = preferAudioOnly,
                allowHls = false,
                userAgent = watchContext.userAgent ?: DESKTOP_USER_AGENT,
                playerJsPath = watchContext.playerJsPath,
                cookieHeader = cookieHeader
            )
            if (htmlRes is PlaybackResolutionResult.Stream &&
                !htmlRes.isHls &&
                !htmlRes.url.contains(".m3u8", true) &&
                verifyStreamReachable(httpClient, htmlRes.url, allowHls = false, userAgent = htmlRes.userAgent, cookieHeader = htmlRes.cookieHeader)
            ) {
                return VerifiedInnerTubeStream(
                    url = htmlRes.url,
                    isAudioOnly = preferAudioOnly || htmlRes.url.contains("mime=audio", ignoreCase = true),
                    userAgent = htmlRes.userAgent ?: DESKTOP_USER_AGENT,
                    cookieHeader = htmlRes.cookieHeader,
                    sourceLabel = "Watch HTML Audio (M4A)"
                )
            }
        }
        fetchEmbedPageStream(videoId, cookieHeader, allowHls = false)?.takeIf { !it.isHls }?.let { embedRes ->
            if (verifyStreamReachable(httpClient, embedRes.url, allowHls = false, userAgent = embedRes.userAgent, cookieHeader = embedRes.cookieHeader)) {
                return VerifiedInnerTubeStream(
                    url = embedRes.url,
                    isAudioOnly = preferAudioOnly || embedRes.url.contains("mime=audio", ignoreCase = true),
                    userAgent = embedRes.userAgent ?: DESKTOP_USER_AGENT,
                    cookieHeader = embedRes.cookieHeader,
                    sourceLabel = "Embed HTML Audio (M4A)"
                )
            }
        }
        return null
    }

    private fun fetchInnerTubeStream(
        videoId: String,
        client: InnerTubeClientConfig,
        preferAudioOnly: Boolean,
        allowHls: Boolean,
        cookieHeader: String?,
        sapisidAuth: String?,
        watchContext: WatchPageContext?,
        poToken: String? = null,
        diagOut: StringBuilder? = null
    ): PlaybackResolutionResult {
        val isWebOrTvClient = client.youtubeClientId != null
        val fetchRes = fetchInnerTubeRawPlayerJson(
            videoId = videoId,
            client = client,
            cookieHeader = cookieHeader,
            sapisidAuth = sapisidAuth,
            watchContext = watchContext,
            poToken = if (isWebOrTvClient) poToken else null
        )
        val json = fetchRes.json ?: return PlaybackResolutionResult.Blocked(
            reason = "YouTube returned ${fetchRes.errorDetail ?: "error"}",
            requiresSignIn = false
        )
        return extractPlayableFromPlayerJson(
            json = json,
            preferAudioOnly = preferAudioOnly,
            allowHls = allowHls,
            userAgent = client.userAgent,
            playerJsPath = watchContext?.playerJsPath,
            cookieHeader = fetchRes.effectiveCookie,
            poToken = if (isWebOrTvClient) poToken else null,
            diagOut = diagOut
        )
    }

    private fun extractPlayableFromPlayerJson(
        json: JSONObject,
        preferAudioOnly: Boolean,
        allowHls: Boolean,
        userAgent: String,
        playerJsPath: String?,
        cookieHeader: String? = null,
        poToken: String? = null,
        diagOut: StringBuilder? = null
    ): PlaybackResolutionResult {
        val playability = json.optJSONObject("playabilityStatus")
        val status = playability?.optString("status").orEmpty()
        val reason = playability?.optString("reason").orEmpty()

        val streamingData = json.optJSONObject("streamingData")
        if (streamingData == null) {
            diagOut?.append("no streamingData, status=${status.ifBlank { "none" }}")
            val needsSignIn = status.equals("LOGIN_REQUIRED", ignoreCase = true) ||
                reason.contains("sign in", ignoreCase = true) ||
                reason.contains("bot", ignoreCase = true)
            return PlaybackResolutionResult.Blocked(
                reason = reason.ifBlank { "Video stream restricted by YouTube ($status)" },
                requiresSignIn = needsSignIn
            )
        }

        val adaptive = streamingData.optJSONArray("adaptiveFormats") ?: JSONArray()
        var audioCipherFails = 0
        if (preferAudioOnly) {
            var bestAudioUrl: String? = null
            var bestBitrate = 0
            for (i in 0 until adaptive.length()) {
                val fmt = adaptive.optJSONObject(i) ?: continue
                val mime = fmt.optString("mimeType")
                if (!mime.startsWith("audio/mp4")) continue
                val url = resolveFormatUrl(fmt, playerJsPath)
                if (url == null) {
                    audioCipherFails++
                    continue
                }
                if (url.contains(".m3u8", ignoreCase = true)) continue
                val bitrate = fmt.optInt("bitrate", 0)
                if (bitrate > bestBitrate) {
                    bestBitrate = bitrate
                    bestAudioUrl = url
                }
            }
            if (bestAudioUrl != null) {
                return PlaybackResolutionResult.Stream(
                    url = appendPoTokenIfMissing(bestAudioUrl, poToken),
                    isHls = false,
                    userAgent = userAgent,
                    cookieHeader = cookieHeader
                )
            }
        }

        val formats = streamingData.optJSONArray("formats") ?: JSONArray()
        var bestVideoUrl: String? = null
        var bestHeight = 0
        var progCipherFails = 0
        var progNonMp4Count = 0
        for (i in 0 until formats.length()) {
            val fmt = formats.optJSONObject(i) ?: continue
            val mime = fmt.optString("mimeType")
            if (!mime.startsWith("video/mp4")) {
                progNonMp4Count++
                continue
            }
            val url = resolveFormatUrl(fmt, playerJsPath)
            if (url == null) {
                progCipherFails++
                continue
            }
            if (url.contains(".m3u8", ignoreCase = true)) continue
            val height = fmt.optInt("height", 0)
            if (height >= bestHeight) {
                bestHeight = height
                bestVideoUrl = url
            }
        }
        if (bestVideoUrl != null) {
            return PlaybackResolutionResult.Stream(
                url = appendPoTokenIfMissing(bestVideoUrl, poToken),
                isHls = false,
                userAgent = userAgent,
                cookieHeader = cookieHeader
            )
        }

        val hlsUrl = streamingData.optString("hlsManifestUrl").trim()
        if (allowHls && hlsUrl.startsWith("http")) {
            return PlaybackResolutionResult.Stream(
                url = hlsUrl,
                isHls = true,
                userAgent = userAgent,
                cookieHeader = cookieHeader
            )
        }

        diagOut?.append(
            "status=${status.ifBlank { "none" }}, fmts=${formats.length()}" +
                (if (progCipherFails > 0) "(cipherFail=$progCipherFails)" else "") +
                (if (progNonMp4Count > 0) "(nonMp4=$progNonMp4Count)" else "") +
                ", adapt=${adaptive.length()}" +
                (if (audioCipherFails > 0) "(audioCipherFail=$audioCipherFails)" else "") +
                ", hls=${hlsUrl.startsWith("http")}"
        )
        return PlaybackResolutionResult.Blocked(
            reason = reason.ifBlank { "No playable format available for this stream." },
            requiresSignIn = false
        )
    }

    private fun normalizePlayerJsPath(raw: String?): String? {
        return raw?.trim()
            ?.replace("\\/", "/")
            ?.takeIf { it.isNotBlank() }
    }

    private fun collectJsonKeysSummary(obj: JSONObject, maxKeys: Int = 6): String {
        val keys = mutableListOf<String>()
        val it = obj.keys()
        while (it.hasNext() && keys.size < maxKeys) {
            keys += it.next()
        }
        val base = keys.sorted().joinToString(",")
        return if (it.hasNext()) "$base,..." else base
    }

    private fun resolveFormatUrlWithDiag(fmt: JSONObject, playerJsPath: String?): FormatUrlResolutionDetail {
        val normPath = normalizePlayerJsPath(playerJsPath) ?: lastDiscoveredPlayerJsPath
        val direct = fmt.optString("url").trim()
        if (direct.startsWith("http")) {
            val (txUrl, nOut) = maybeTransformNParamWithOutcome(direct, normPath)
            return FormatUrlResolutionDetail(url = txUrl, nOutcome = nOut)
        }

        val cipherRaw = fmt.optString("signatureCipher")
            .ifBlank { fmt.optString("cipher") }
            .trim()
        if (cipherRaw.isBlank()) {
            return FormatUrlResolutionDetail(
                failReason = FormatUrlFailReason.NO_URL_OR_CIPHER,
                sampleKeys = collectJsonKeysSummary(fmt)
            )
        }

        val params = parseQueryParams(cipherRaw)
        val baseUrl = params["url"] ?: return FormatUrlResolutionDetail(
            failReason = FormatUrlFailReason.MISSING_CIPHER_BASE_URL,
            sampleKeys = params.keys.sorted().joinToString(",")
        )
        val sParam = params["s"]
        if (sParam == null) {
            val (txUrl, nOut) = maybeTransformNParamWithOutcome(baseUrl, normPath)
            return FormatUrlResolutionDetail(url = txUrl, nOutcome = nOut)
        }
        val spParam = params["sp"]?.ifBlank { "sig" } ?: "sig"
        val path = normPath ?: return FormatUrlResolutionDetail(
            failReason = FormatUrlFailReason.MISSING_PLAYER_JS_PATH
        )

        var regexOpsCount = -1
        val deciphered = if (JsCipherEngine.isAvailable()) {
            val rawJs = fetchPlayerJsCode(path)
            JsCipherEngine.decipherSignature(path, rawJs, sParam)
                ?: getOrFetchCipherOps(path).also { regexOpsCount = it?.size ?: 0 }
                    ?.takeIf { it.isNotEmpty() }?.let { applyCipherOps(sParam, it) }
        } else {
            getOrFetchCipherOps(path).also { regexOpsCount = it?.size ?: 0 }
                ?.takeIf { it.isNotEmpty() }?.let { applyCipherOps(sParam, it) }
        }
        if (deciphered == null) {
            return FormatUrlResolutionDetail(
                failReason = FormatUrlFailReason.DECIPHER_RETURNED_NULL,
                sampleDecipherMeta = "sLen=${sParam.length}, sp=$spParam, jsAvail=${JsCipherEngine.isAvailable()}, ops=$regexOpsCount"
            )
        }

        val sep = if (baseUrl.contains('?')) '&' else '?'
        val signedUrl = "$baseUrl$sep$spParam=${URLEncoder.encode(deciphered, "UTF-8")}"
        val (txUrl, nOut) = maybeTransformNParamWithOutcome(signedUrl, path)
        return FormatUrlResolutionDetail(url = txUrl, nOutcome = nOut)
    }

    private fun resolveFormatUrl(fmt: JSONObject, playerJsPath: String?): String? =
        resolveFormatUrlWithDiag(fmt, playerJsPath).url

    private fun preWarmPlayerJsForJson(json: JSONObject, playerJsPath: String?): String? {
        val normPath = normalizePlayerJsPath(playerJsPath) ?: lastDiscoveredPlayerJsPath ?: return "JsCipher: no playerJsPath"
        val rawJs = fetchPlayerJsCode(normPath)
            ?: return "JsCipher[${normPath.takeLast(28)}]: $lastPlayerJsFetchDiag"
        val engineAvail = JsCipherEngine.isAvailable()
        val engineOk = if (engineAvail) JsCipherEngine.ensureLoaded(normPath, rawJs) else false
        val regexOpsCount = getOrFetchCipherOps(normPath)?.size ?: 0
        val sd = json.optJSONObject("streamingData")
        var sampleNDiag = ""
        if (engineOk && sd != null) {
            val sList = mutableListOf<String>()
            var sampleDirectUrl: String? = null
            listOf(sd.optJSONArray("formats"), sd.optJSONArray("adaptiveFormats")).forEach { arr ->
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val fmt = arr.optJSONObject(i) ?: continue
                        val cipherRaw = fmt.optString("signatureCipher").ifBlank { fmt.optString("cipher") }.trim()
                        if (cipherRaw.isNotBlank()) {
                            parseQueryParams(cipherRaw)["s"]?.let { sList += it }
                        } else if (sampleDirectUrl == null) {
                            val u = fmt.optString("url").trim()
                            if (u.startsWith("http") && u.contains("n=")) sampleDirectUrl = u
                        }
                    }
                }
            }
            if (sList.isNotEmpty()) {
                JsCipherEngine.decipherBatch(normPath, rawJs, sList)
            }
            sampleDirectUrl?.let { u ->
                val (_, nOut) = maybeTransformNParamWithOutcome(u, normPath)
                sampleNDiag = ", nTx=${nOut.name.lowercase()}"
            }
        }
        return "JsCipher[${normPath.takeLast(28)}]: fetch=$lastPlayerJsFetchDiag, avail=$engineAvail, " +
            "engine={${JsCipherEngine.getDiagnosticStatus()}}$sampleNDiag, regexOps=$regexOpsCount"
    }

    private fun preWarmAdaptiveSignatures(
        adaptive: JSONArray,
        playerJsPath: String?,
        sourceLabel: String = "Adaptive"
    ): String? {
        val normPath = normalizePlayerJsPath(playerJsPath) ?: lastDiscoveredPlayerJsPath
            ?: return "JsCipher[$sourceLabel]: no playerJsPath (adaptive=${adaptive.length()})"
        val rawJs = fetchPlayerJsCode(normPath)
            ?: return "JsCipher[$sourceLabel|${normPath.takeLast(28)}]: fetch=$lastPlayerJsFetchDiag"
        val avail = JsCipherEngine.isAvailable()
        if (!avail) {
            return "JsCipher[$sourceLabel|${normPath.takeLast(28)}]: fetch=$lastPlayerJsFetchDiag, avail=false(${JsCipherEngine.getDiagnosticStatus()})"
        }
        val sList = mutableListOf<String>()
        var directUrlCount = 0
        var noCipherOrUrlCount = 0
        for (i in 0 until adaptive.length()) {
            val fmt = adaptive.optJSONObject(i) ?: continue
            val direct = fmt.optString("url").trim()
            if (direct.startsWith("http")) {
                directUrlCount++
                continue
            }
            val cipherRaw = fmt.optString("signatureCipher").ifBlank { fmt.optString("cipher") }.trim()
            if (cipherRaw.isNotBlank()) {
                parseQueryParams(cipherRaw)["s"]?.let { sList += it }
            } else {
                noCipherOrUrlCount++
            }
        }
        val engineOk = JsCipherEngine.ensureLoaded(normPath, rawJs)
        if (engineOk && sList.isNotEmpty()) {
            JsCipherEngine.decipherBatch(normPath, rawJs, sList)
        }
        return "JsCipher[$sourceLabel|${normPath.takeLast(28)}]: fetch=$lastPlayerJsFetchDiag, avail=true, " +
            "urls=$directUrlCount, sCands=${sList.size}, emptyFmt=$noCipherOrUrlCount, " +
            "engine={${JsCipherEngine.getDiagnosticStatus()}}"
    }

    private fun maybeTransformNParamWithOutcome(streamUrl: String, playerJsPath: String?): Pair<String, NTransformOutcome> {
        val nMatcher = Pattern.compile("""([?&]n=)([^&]+)""").matcher(streamUrl)
        if (!nMatcher.find()) return streamUrl to NTransformOutcome.NO_N_PARAM
        val path = normalizePlayerJsPath(playerJsPath) ?: lastDiscoveredPlayerJsPath
            ?: return streamUrl to NTransformOutcome.SKIPPED_NO_JS_OR_ENGINE
        if (!JsCipherEngine.isAvailable()) return streamUrl to NTransformOutcome.SKIPPED_NO_JS_OR_ENGINE
        val rawN = nMatcher.group(2) ?: return streamUrl to NTransformOutcome.NO_N_PARAM
        val decodedN = runCatching { URLDecoder.decode(rawN, "UTF-8") }.getOrDefault(rawN)
        if (decodedN.isBlank()) return streamUrl to NTransformOutcome.NO_N_PARAM

        val rawJs = fetchPlayerJsCode(path) ?: return streamUrl to NTransformOutcome.SKIPPED_NO_JS_OR_ENGINE
        val transformedN = JsCipherEngine.transformNParam(path, rawJs, decodedN)
            ?: return streamUrl to NTransformOutcome.UNCHANGED
        if (transformedN == decodedN) return streamUrl to NTransformOutcome.UNCHANGED

        val encodedNew = URLEncoder.encode(transformedN, "UTF-8")
        val updated = buildString(streamUrl.length + 16) {
            append(streamUrl, 0, nMatcher.start(2))
            append(encodedNew)
            append(streamUrl, nMatcher.end(2), streamUrl.length)
        }
        return updated to NTransformOutcome.TRANSFORMED
    }

    private fun maybeTransformNParam(streamUrl: String, playerJsPath: String?): String =
        maybeTransformNParamWithOutcome(streamUrl, playerJsPath).first

    internal fun parseQueryParams(rawQuery: String): Map<String, String> {
        val map = linkedMapOf<String, String>()
        rawQuery.split('&').forEach { pair ->
            val idx = pair.indexOf('=')
            if (idx > 0) {
                val key = runCatching { URLDecoder.decode(pair.substring(0, idx), "UTF-8") }.getOrDefault(pair.substring(0, idx))
                val value = runCatching { URLDecoder.decode(pair.substring(idx + 1), "UTF-8") }.getOrDefault(pair.substring(idx + 1))
                map[key] = value
            }
        }
        return map
    }

    internal sealed class CipherOp {
        data object Reverse : CipherOp()
        data class Splice(val count: Int) : CipherOp()
        data class Swap(val index: Int) : CipherOp()
    }

    private fun fetchPlayerJsCode(playerJsPath: String): String? {
        val normPath = normalizePlayerJsPath(playerJsPath) ?: return null
        playerJsRawCache[normPath]?.let { cached ->
            lastPlayerJsFetchDiag = "cached(${cached.length / 1024}KB)"
            return cached
        }
        val candidateUrls = when {
            normPath.startsWith("http://", ignoreCase = true) || normPath.startsWith("https://", ignoreCase = true) -> listOf(normPath)
            normPath.startsWith("//") -> listOf("https:$normPath")
            normPath.startsWith("/") -> listOf("https://www.youtube.com$normPath", "https://m.youtube.com$normPath")
            else -> listOf("https://www.youtube.com/$normPath", "https://m.youtube.com/$normPath")
        }
        val cookie = getYouTubeCookieHeader()
        var jsCode: String? = null
        var lastAttemptDiag = "no-attempt"
        for (jsUrl in candidateUrls) {
            val res = runCatching {
                val origin = if (jsUrl.contains("m.youtube.com", true)) "https://m.youtube.com" else "https://www.youtube.com"
                val reqBuilder = Request.Builder()
                    .url(jsUrl)
                    .header("User-Agent", DESKTOP_USER_AGENT)
                    .header("Referer", "$origin/")
                    .header("Origin", origin)
                if (!cookie.isNullOrBlank()) {
                    reqBuilder.header("Cookie", cookie)
                }
                httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val body = resp.body?.string()
                        if (!body.isNullOrBlank()) {
                            lastAttemptDiag = "ok(${body.length / 1024}KB)"
                            body
                        } else {
                            lastAttemptDiag = "empty(${resp.code})"
                            null
                        }
                    } else {
                        lastAttemptDiag = "HTTP_${resp.code}"
                        null
                    }
                }
            }.getOrElse { err ->
                lastAttemptDiag = err::class.java.simpleName
                null
            }
            if (res != null) {
                jsCode = res
                break
            }
        }
        lastPlayerJsFetchDiag = lastAttemptDiag
        val finalJs = jsCode ?: return null

        if (playerJsRawCache.size >= 4) {
            playerJsRawCache.keys.firstOrNull()?.let { playerJsRawCache.remove(it) }
        }
        playerJsRawCache[normPath] = finalJs
        return finalJs
    }

    private fun getOrFetchCipherOps(playerJsPath: String): List<CipherOp>? {
        val normPath = normalizePlayerJsPath(playerJsPath) ?: return null
        cipherCache[normPath]?.let { return it }
        val jsCode = fetchPlayerJsCode(normPath) ?: return null

        val ops = parsePlayerCipherOps(jsCode)
        if (!ops.isNullOrEmpty()) {
            cipherCache[normPath] = ops
        }
        return ops
    }

    private fun resolveStringTableReferences(fragment: String, fullJsCode: String): String {
        val refMatcher = Pattern.compile("""\b([a-zA-Z_$][a-zA-Z0-9_$]*)\[(\d+)\]""").matcher(fragment)
        val tableNames = linkedSetOf<String>()
        while (refMatcher.find()) {
            val tbl = refMatcher.group(1) ?: continue
            if (tbl.length <= 4) tableNames += tbl
        }
        if (tableNames.isEmpty()) return fragment

        val resolvedTables = mutableMapOf<String, List<String>>()
        val parsedSplitTables = JsCipherEngine.extractStringTables(fullJsCode, minEntries = 2)
        for (tbl in tableNames) {
            parsedSplitTables.firstOrNull { it.varName == tbl }?.let {
                resolvedTables[tbl] = it.entries
                continue
            }
            val qTbl = Pattern.quote(tbl)
            val arrMatcher = Pattern.compile("""(?:var\s+|let\s+|const\s+)?$qTbl\s*=\s*\[([^\]]{8,24000})\]""").matcher(fullJsCode)
            if (arrMatcher.find()) {
                val inner = arrMatcher.group(1).orEmpty()
                val itemM = Pattern.compile(""""([^"\\]*)"|'([^'\\]*)'""").matcher(inner)
                val list = mutableListOf<String>()
                while (itemM.find()) {
                    list += itemM.group(1) ?: itemM.group(2) ?: ""
                }
                if (list.isNotEmpty()) resolvedTables[tbl] = list
            }
        }
        if (resolvedTables.isEmpty()) return fragment

        val sb = StringBuffer()
        val m2 = Pattern.compile("""\b([a-zA-Z_$][a-zA-Z0-9_$]*)\[(\d+)\]""").matcher(fragment)
        while (m2.find()) {
            val tbl = m2.group(1)
            val idx = m2.group(2)?.toIntOrNull()
            val table = tbl?.let { resolvedTables[it] }
            val value = if (table != null && idx != null && idx in table.indices) table[idx] else null
            if (value != null) {
                val safe = value.replace("\\", "\\\\").replace("\"", "\\\"")
                m2.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement("\"$safe\""))
            }
        }
        m2.appendTail(sb)
        return sb.toString()
            .replace("""["split"]""", ".split")
            .replace("""['split']""", ".split")
            .replace("""["reverse"]""", ".reverse")
            .replace("""['reverse']""", ".reverse")
            .replace("""["splice"]""", ".splice")
            .replace("""['splice']""", ".splice")
            .replace("""["join"]""", ".join")
            .replace("""['join']""", ".join")
    }

    internal fun parsePlayerCipherOps(jsCode: String): List<CipherOp>? {
        val fnNamePatterns = listOf(
            Pattern.compile("""\b[cs]\s*&&\s*[adf]\.set\([^,]+\s*,\s*encodeURIComponent\(([a-zA-Z0-9_$]+)\("""),
            Pattern.compile("""\b[a-zA-Z0-9_$]+\s*&&\s*[a-zA-Z0-9_$]+\.set\([^,]+\s*,\s*encodeURIComponent\(([a-zA-Z0-9_$]+)\("""),
            Pattern.compile("""encodeURIComponent\(\s*(?:\(\s*0\s*,\s*)?([a-zA-Z0-9_$]+)\s*\)?\s*\(\s*decodeURIComponent\("""),
            Pattern.compile("""([a-zA-Z0-9_$]+)\s*=\s*(?:function\s*)?\(\s*([a-zA-Z0-9_$]+)\s*\)\s*(?:=>)?\s*\{\s*\2\s*=\s*\2(?:\.split|\[\s*[a-zA-Z0-9_$]+\[\d+\]\s*\]|\["split"])"""),
            Pattern.compile("""function\s+([a-zA-Z0-9_$]+)\(\s*([a-zA-Z0-9_$]+)\s*\)\s*\{\s*\2\s*=\s*\2(?:\.split|\[\s*[a-zA-Z0-9_$]+\[\d+\]\s*\]|\["split"])""")
        )
        var fnName: String? = null
        for (p in fnNamePatterns) {
            val m = p.matcher(jsCode)
            if (m.find()) {
                fnName = m.group(1)
                break
            }
        }
        if (fnName.isNullOrBlank()) return null

        val escapedFn = Pattern.quote(fnName)
        val bodyMatcher = Pattern.compile(
            """(?:(?:var\s+|let\s+|const\s+)?$escapedFn\s*=\s*(?:function\s*\(\s*([a-zA-Z0-9_$]+)\s*\)|\(\s*([a-zA-Z0-9_$]+)\s*\)\s*=>|([a-zA-Z0-9_$]+)\s*=>)|function\s+$escapedFn\s*\(\s*([a-zA-Z0-9_$]+)\s*\))\s*\{([^}]+)\}"""
        ).matcher(jsCode)
        var paramName: String? = null
        var rawFnBody: String? = null
        while (bodyMatcher.find()) {
            val p = bodyMatcher.group(1) ?: bodyMatcher.group(2) ?: bodyMatcher.group(3) ?: bodyMatcher.group(4)
            val body = bodyMatcher.group(5)
            if (p != null && body != null && (body.contains(".split") || body.contains("split\"") || body.contains("["))) {
                paramName = p
                rawFnBody = body
                break
            }
        }
        if (paramName.isNullOrBlank() || rawFnBody.isNullOrBlank()) return null

        val fnBody = resolveStringTableReferences(rawFnBody, jsCode)
        val qParam = Pattern.quote(paramName)

        val helperMatcher = Pattern.compile(
            """([a-zA-Z0-9_$]+)(?:\.[a-zA-Z0-9_$]+|\["[^"]+"]|\['[^']+'])\(\s*$qParam\s*(?:,\s*\d+\s*)?\)"""
        ).matcher(fnBody)
        var helperName: String? = null
        while (helperMatcher.find()) {
            val cand = helperMatcher.group(1)
            if (cand != null && cand != paramName) {
                helperName = cand
                break
            }
        }

        val ops = mutableListOf<CipherOp>()
        if (helperName != null) {
            val escapedHelper = Pattern.quote(helperName)
            val helperDefMatcher = Pattern.compile("""(?:var\s+|let\s+|const\s+|,|;|\n|^)$escapedHelper\s*=\s*\{""").matcher(jsCode)
            val rawHelperBlock = if (helperDefMatcher.find()) {
                val startBrace = jsCode.indexOf('{', helperDefMatcher.start())
                if (startBrace >= 0) extractBalancedJsonAfter(jsCode, listOf(jsCode.substring(helperDefMatcher.start(), startBrace))) else null
            } else {
                extractBalancedJsonAfter(jsCode, listOf("var $helperName=", "$helperName="))
            } ?: return null

            val helperBlock = resolveStringTableReferences(rawHelperBlock, jsCode)
            val methodTypes = mutableMapOf<String, String>()
            val methodPatterns = listOf(
                // Classic `name: function(a, b) { ... }` or `["name"]: function(...) { ... }`
                Pattern.compile("""(?:([a-zA-Z0-9_$]+)|\["([^"]+)"]|\['([^']+)'])\s*:\s*(?:function\s*\([^)]*\)|(?:\([^)]*\)|[a-zA-Z0-9_$]+)\s*=>)\s*\{([^}]*)\}"""),
                // ES6 shorthand `name(a, b) { ... }` or `["name"](a, b) { ... }`
                Pattern.compile("""(?:^|[,{;\s])(?:([a-zA-Z0-9_$]+)|\["([^"]+)"]|\['([^']+)'])\s*\([^)]*\)\s*\{([^}]*)\}""")
            )
            for (mp in methodPatterns) {
                val methodMatcher = mp.matcher(helperBlock)
                while (methodMatcher.find()) {
                    val mName = methodMatcher.group(1) ?: methodMatcher.group(2) ?: methodMatcher.group(3) ?: continue
                    if (mName == "if" || mName == "for" || mName == "while" || mName == "switch" || mName == "catch" || mName == "function") {
                        continue
                    }
                    val mBody = methodMatcher.group(4) ?: continue
                    if (methodTypes.containsKey(mName)) continue
                    when {
                        mBody.contains("reverse()") -> methodTypes[mName] = "reverse"
                        mBody.contains("splice(") -> methodTypes[mName] = "splice"
                        mBody.contains("%") || mBody.contains("[0]=") -> methodTypes[mName] = "swap"
                    }
                }
            }
            if (methodTypes.isEmpty()) return null

            val callMatcher = Pattern.compile(
                """$escapedHelper(?:\.([a-zA-Z0-9_$]+)|\["([^"]+)"]|\['([^']+)'])\(\s*$qParam\s*(?:,\s*(\d+)\s*)?\)"""
            ).matcher(fnBody)
            while (callMatcher.find()) {
                val mName = callMatcher.group(1) ?: callMatcher.group(2) ?: callMatcher.group(3) ?: continue
                val arg = callMatcher.group(4)?.toIntOrNull() ?: 0
                when (methodTypes[mName]) {
                    "reverse" -> ops.add(CipherOp.Reverse)
                    "splice" -> ops.add(CipherOp.Splice(arg))
                    "swap" -> ops.add(CipherOp.Swap(arg))
                }
            }
        }
        return ops.takeIf { it.isNotEmpty() }
    }

    internal fun applyCipherOps(signature: String, ops: List<CipherOp>): String {
        val chars = signature.toCharArray().toMutableList()
        for (op in ops) {
            when (op) {
                CipherOp.Reverse -> chars.reverse()
                is CipherOp.Splice -> {
                    val count = op.count.coerceIn(0, chars.size)
                    repeat(count) { if (chars.isNotEmpty()) chars.removeAt(0) }
                }
                is CipherOp.Swap -> {
                    if (chars.isNotEmpty()) {
                        val idx = op.index % chars.size
                        val tmp = chars[0]
                        chars[0] = chars[idx]
                        chars[idx] = tmp
                    }
                }
            }
        }
        return chars.joinToString("")
    }

    companion object {
        private const val WEB_CLIENT_VERSION = "2.20260708.00.00"
        private const val WEB_REMIX_CLIENT_VERSION = "1.20250303.01.00"
        private const val YTM_SONGS_FILTER_PARAMS = "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"

        private val VIDEO_CLIP_MARKERS = listOf(
            "official video",
            "official music video",
            "music video",
            "m/v",
            "(mv)",
            "[mv]",
            "live at",
            "live performance",
            "live from",
            "concert",
            "full video",
            "4k video",
            "hd video",
            "behind the scenes",
            "reaction",
            "trailer",
            "teaser",
            "#shorts",
            "shorts",
            "premiere"
        )

        private val AUDIO_HINT_KEYWORDS = listOf("audio", "music", "song", "track", "album", "ost", "soundtrack")
        private val VIDEO_INTENT_KEYWORDS = listOf("video", "live", "concert", "mv", "m/v", "clip", "trailer", "reaction")

        private fun hasAudioHint(query: String): Boolean {
            val lower = query.lowercase()
            return AUDIO_HINT_KEYWORDS.any { lower.contains(it) }
        }

        private fun queryWantsVideo(query: String): Boolean {
            val tokens = query.lowercase().split(Regex("[^a-z0-9/]+")).filter { it.isNotBlank() }.toSet()
            return VIDEO_INTENT_KEYWORDS.any { it in tokens }
        }

        internal fun cleanTitleForAudioLookup(title: String): String {
            return title
                .replace(Regex("\\s*[\\[(][^\\])]{0,40}(official|video|music video|lyric|audio|mv|m/v|4k|hd|remaster|live|visualizer)[^\\])]{0,40}[\\])]", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
                .ifBlank { title.trim() }
        }

        internal fun isLikelyMusicVideoClip(clip: YouTubeFeedClip): Boolean {
            val titleLower = clip.title.lowercase()
            if (VIDEO_CLIP_MARKERS.any { titleLower.contains(it) }) return true
            if (Regex("\\bmv\\b").containsMatchIn(titleLower) && !titleLower.contains("audio")) return true
            return false
        }

        internal fun scoreAudioTrackCandidate(clip: YouTubeFeedClip, query: String): Int {
            val titleLower = clip.title.lowercase()
            val channelLower = clip.channelName.lowercase()
            val wantsVideo = queryWantsVideo(query)
            var score = 0

            if (clip.platformName.equals("YouTube Music", ignoreCase = true)) {
                score += 1000
            }
            if (channelLower.endsWith(" - topic")) {
                score += 600
            }
            when {
                titleLower.contains("official audio") -> score += 350
                titleLower.contains("album version") || titleLower.contains("studio version") ||
                    titleLower.contains("soundtrack") || Regex("\\baudio\\b").containsMatchIn(titleLower) -> score += 220
                titleLower.contains("lyrics") || titleLower.contains("lyric video") -> score += 80
            }

            if (!wantsVideo && isLikelyMusicVideoClip(clip)) {
                score -= 450
            }

            if (clip.durationSeconds in 1L..44L) {
                score -= 300
            } else if (clip.durationSeconds > 1200L) {
                score -= 250
            }

            val queryTokens = query.lowercase()
                .split(Regex("[^a-z0-9]+"))
                .filter { it.length >= 2 }
                .distinct()
            val haystack = "$titleLower $channelLower"
            queryTokens.forEach { token ->
                if (haystack.contains(token)) score += 40
            }
            return score
        }

        private fun partitionAudioBeforeVideoClips(
            clips: List<YouTubeFeedClip>,
            query: String
        ): List<YouTubeFeedClip> {
            if (clips.size <= 1 || queryWantsVideo(query)) return clips
            val (videoClips, audioClips) = clips.partition { isLikelyMusicVideoClip(it) }
            return if (audioClips.isNotEmpty()) audioClips + videoClips else clips
        }

        internal fun rankYouTubeAudioResults(
            clips: List<YouTubeFeedClip>,
            query: String
        ): List<YouTubeFeedClip> {
            if (clips.size <= 1) return clips
            val wantsVideo = queryWantsVideo(query)
            if (wantsVideo) {
                return clips.sortedByDescending { scoreAudioTrackCandidate(it, query) }
            }
            val (videoClips, audioClips) = clips.partition { isLikelyMusicVideoClip(it) }
            val rankedAudio = audioClips.sortedByDescending { scoreAudioTrackCandidate(it, query) }
            val rankedVideo = videoClips.sortedByDescending { scoreAudioTrackCandidate(it, query) }
            return if (rankedAudio.isNotEmpty()) rankedAudio + rankedVideo else rankedVideo
        }

        internal const val MOBILE_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 15; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        internal const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private const val TV_USER_AGENT =
            "Mozilla/5.0 (SMART-TV; LINUX; Tizen 6.5) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/108.0.5359.125 TV Safari/537.36"
        private const val MAC_SAFARI_USER_AGENT =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Safari/605.1.15"
        private const val IOS_SAFARI_USER_AGENT =
            "Mozilla/5.0 (iPhone; CPU iPhone OS 17_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Mobile/15E148 Safari/604.1"

        internal fun stripUrlQueryParam(url: String, paramName: String): String {
            val qIdx = url.indexOf('?')
            if (qIdx < 0) return url
            val hashIdx = url.indexOf('#', startIndex = qIdx + 1)
            val base = url.substring(0, qIdx)
            val query = if (hashIdx >= 0) url.substring(qIdx + 1, hashIdx) else url.substring(qIdx + 1)
            val fragment = if (hashIdx >= 0) url.substring(hashIdx) else ""
            val parts = query.split('&').filter { part ->
                if (part.isBlank()) return@filter false
                val eqIdx = part.indexOf('=')
                val key = if (eqIdx >= 0) part.substring(0, eqIdx) else part
                !key.equals(paramName, ignoreCase = true)
            }
            if (parts.isEmpty()) return "$base$fragment"
            return "$base?${parts.joinToString("&")}$fragment"
        }

        private val DEFAULT_INVIDIOUS_HOSTS = listOf(
            "https://inv.nadeko.net",
            "https://yewtu.be",
            "https://invidious.nerdvpn.de",
            "https://invidious.tiekoetter.com",
            "https://inv.thepixora.com",
            "https://invidious.protokolla.fi",
            "https://invidious.f5.si",
            "https://iv.datura.network",
            "https://invidious.perennialte.ch",
            "https://inv.tux.pizza",
            "https://invidious.fdn.fr",
            "https://iv.ggtyler.dev",
            "https://invidious.privacyredirect.com",
            "https://invidious.jing.rocks"
        )

        private val DEFAULT_PIPED_API_HOSTS = listOf(
            "https://pipedapi.kavin.rocks",
            "https://pipedapi-libre.kavin.rocks",
            "https://pipedapi.adminforge.de",
            "https://api.piped.private.coffee",
            "https://pipedapi.leptons.xyz",
            "https://api.piped.yt",
            "https://pipedapi.ducks.party",
            "https://pipedapi.ngn.tf",
            "https://pipedapi.nosebs.ru",
            "https://piped-api.privacy.com.de"
        )

        private val DEFAULT_COBALT_API_HOSTS = listOf(
            "https://cobalt-api.kwiatekmiki.com",
            "https://cobalt-backend.canine.tools",
            "https://api.cobalt.tools"
        )

        private val DEFAULT_PIPED_FRONTEND_HOSTS = listOf(
            "https://piped.video",
            "https://piped.adminforge.de",
            "https://piped.private.coffee",
            "https://piped.ducks.party",
            "https://piped.smnz.de",
            "https://piped.yt",
            "https://piped.kavin.rocks",
            "https://piped.privacydev.net",
            "https://piped.mha.fi",
            "https://piped.garudalinux.org",
            "https://piped.projectsegfau.lt",
            "https://piped.ngn.tf"
        )

        private val DEFAULT_ALT_FRONTEND_HOSTS = listOf(
            "https://poketube.fun",
            "https://viewtube.io"
        )

        @Volatile
        var cachedInvidiousHosts: List<String> = emptyList()

        @Volatile
        var cachedPipedHosts: List<String> = emptyList()

        @Volatile
        var cachedCobaltHosts: List<String> = emptyList()

        @Volatile
        private var mirrorHostsFetchedAtMs: Long = 0L

        @Volatile
        var liveInvidiousHosts: List<String> = emptyList()

        @Volatile
        var liveInvidiousEmbedHosts: List<String> = emptyList()

        @Volatile
        var livePipedFrontendHosts: List<String> = emptyList()

        @Volatile
        var customMirrorHost: String? = null

        @Volatile
        var customMirrorEntries: List<CustomMirrorEntry> = emptyList()

        internal fun customHostsByKind(kind: String): List<String> {
            return customMirrorEntries
                .filter { normalizeCustomMirrorKind(it.kind).equals(kind, ignoreCase = true) }
                .mapNotNull { extractOrigin(it.origin) }
                .distinct()
        }

        private val sharedProbeHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(4, TimeUnit.SECONDS)
                .readTimeout(4, TimeUnit.SECONDS)
                .callTimeout(4, TimeUnit.SECONDS)
                .followRedirects(true)
                .build()
        }

        private const val MIRROR_FAILURE_COOLDOWN_MS = 4 * 60_000L
        private val workingMirrorHosts = java.util.concurrent.CopyOnWriteArrayList<String>()
        private val failedMirrorCooldowns = ConcurrentHashMap<String, Long>()
        private val rotatedDeprioritizedOrigins = ConcurrentHashMap.newKeySet<String>()

        internal suspend fun refreshLiveMirrorHostsIfNeeded(
            baseClient: OkHttpClient = sharedProbeHttpClient,
            force: Boolean = false
        ) {
            val now = System.currentTimeMillis()
            val hasAnyCached = cachedInvidiousHosts.isNotEmpty() ||
                cachedPipedHosts.isNotEmpty() ||
                cachedCobaltHosts.isNotEmpty() ||
                liveInvidiousEmbedHosts.isNotEmpty() ||
                livePipedFrontendHosts.isNotEmpty()
            val ttlMs = if (hasAnyCached) 15 * 60_000L else 30_000L
            if (!force && now - mirrorHostsFetchedAtMs < ttlMs) {
                return
            }
            val discoveryClient = baseClient.newBuilder()
                .callTimeout(if (force) 3800 else 2400, TimeUnit.MILLISECONDS)
                .readTimeout(if (force) 3800 else 2400, TimeUnit.MILLISECONDS)
                .build()

            withTimeoutOrNull(if (force) 4500L else 2800L) {
                supervisorScope {
                    val invJob = launch {
                        runCatching {
                            val req = Request.Builder()
                                .url("https://api.invidious.io/instances.json?sort_by=health")
                                .header("User-Agent", DESKTOP_USER_AGENT)
                                .build()
                            discoveryClient.newCall(req).execute().use { resp ->
                                if (!resp.isSuccessful) return@use
                                val body = resp.body?.string() ?: return@use
                                val arr = JSONArray(body)
                                val apiDiscovered = mutableListOf<String>()
                                val embedDiscovered = mutableListOf<String>()
                                for (i in 0 until arr.length()) {
                                    val pair = arr.optJSONArray(i) ?: continue
                                    val info = pair.optJSONObject(1) ?: continue
                                    val monitor = info.optJSONObject("monitor")
                                    val isDown = monitor?.optBoolean("down", false) == true
                                    if (!isDown && info.optString("type").equals("https", true)) {
                                        val uri = info.optString("uri").trim().trimEnd('/')
                                        if (uri.startsWith("https://")) {
                                            if (embedDiscovered.size < 40 && uri !in embedDiscovered) {
                                                embedDiscovered.add(uri)
                                            }
                                            if (info.optBoolean("api", false) && apiDiscovered.size < 24 && uri !in apiDiscovered) {
                                                apiDiscovered.add(uri)
                                            }
                                        }
                                    }
                                    if (embedDiscovered.size >= 40 && apiDiscovered.size >= 24) break
                                }
                                if (embedDiscovered.isNotEmpty()) {
                                    liveInvidiousEmbedHosts = (embedDiscovered + liveInvidiousEmbedHosts).distinct()
                                }
                                if (apiDiscovered.isNotEmpty()) {
                                    cachedInvidiousHosts = (apiDiscovered + cachedInvidiousHosts).distinct()
                                    liveInvidiousHosts = (apiDiscovered + liveInvidiousHosts).distinct()
                                }
                            }
                        }
                    }

                    val invDocsJob = launch {
                        runCatching {
                            val req = Request.Builder()
                                .url("https://raw.githubusercontent.com/iv-org/documentation/master/docs/instances.md")
                                .header("User-Agent", DESKTOP_USER_AGENT)
                                .build()
                            discoveryClient.newCall(req).execute().use { resp ->
                                if (!resp.isSuccessful) return@use
                                val md = resp.body?.string() ?: return@use
                                val m = Pattern.compile("""https://[A-Za-z0-9.\-]+\.[A-Za-z]{2,}""").matcher(md)
                                val discovered = mutableListOf<String>()
                                while (m.find() && discovered.size < 30) {
                                    val host = m.group(0)?.trimEnd('/') ?: continue
                                    val lower = host.lowercase()
                                    if (!lower.contains("github.com") &&
                                        !lower.contains("invidious.io") &&
                                        !lower.contains("shields.io") &&
                                        !lower.contains("youtube.com") &&
                                        !lower.contains("youtu.be") &&
                                        !lower.contains("tor") &&
                                        !lower.endsWith(".onion") &&
                                        !lower.endsWith(".i2p") &&
                                        host !in discovered
                                    ) {
                                        discovered.add(host)
                                    }
                                }
                                if (discovered.isNotEmpty()) {
                                    liveInvidiousEmbedHosts = (liveInvidiousEmbedHosts + discovered).distinct()
                                }
                            }
                        }
                    }

                    val pipedJsonJob = launch {
                        runCatching {
                            val req = Request.Builder()
                                .url("https://piped-instances.kavin.rocks/")
                                .header("User-Agent", DESKTOP_USER_AGENT)
                                .build()
                            discoveryClient.newCall(req).execute().use { resp ->
                                if (!resp.isSuccessful) return@use
                                val body = resp.body?.string() ?: return@use
                                val arr = JSONArray(body)
                                val discovered = mutableListOf<String>()
                                val frontends = mutableListOf<String>()
                                for (i in 0 until arr.length()) {
                                    val obj = arr.optJSONObject(i) ?: continue
                                    val apiUrl = obj.optString("api_url").trim().trimEnd('/')
                                    if (apiUrl.startsWith("https://") && discovered.size < 25) {
                                        if (apiUrl !in discovered) discovered.add(apiUrl)
                                        val explicitFrontend = obj.optString("frontend_url")
                                            .ifBlank { obj.optString("frontend") }
                                            .trim()
                                            .trimEnd('/')
                                        if (explicitFrontend.startsWith("https://") && explicitFrontend !in frontends) {
                                            frontends.add(explicitFrontend)
                                        }
                                        val derivedFrontend = apiUrl
                                            .replace("://pipedapi.", "://piped.")
                                            .replace("://piped-api.", "://piped.")
                                            .replace("://api.piped.", "://piped.")
                                            .replace("://api.", "://")
                                        if (derivedFrontend != apiUrl && derivedFrontend.startsWith("https://") && derivedFrontend !in frontends) {
                                            frontends.add(derivedFrontend)
                                        }
                                    }
                                }
                                if (discovered.isNotEmpty()) {
                                    cachedPipedHosts = (discovered + cachedPipedHosts).distinct()
                                }
                                if (frontends.isNotEmpty()) {
                                    livePipedFrontendHosts = (frontends + livePipedFrontendHosts).distinct()
                                }
                            }
                        }
                    }

                    val pipedDocsJob = launch {
                        runCatching {
                            val req = Request.Builder()
                                .url("https://raw.githubusercontent.com/TeamPiped/documentation/main/content/docs/public-instances/index.md")
                                .header("User-Agent", DESKTOP_USER_AGENT)
                                .build()
                            discoveryClient.newCall(req).execute().use { resp ->
                                if (!resp.isSuccessful) return@use
                                val md = resp.body?.string() ?: return@use
                                val m = Pattern.compile("""https://(?:pipedapi|api\.piped)[A-Za-z0-9.\-]*\.[A-Za-z]{2,}""").matcher(md)
                                val discovered = mutableListOf<String>()
                                while (m.find() && discovered.size < 25) {
                                    val host = m.group(0)?.trimEnd('/') ?: continue
                                    if (host !in discovered) discovered.add(host)
                                }
                                if (discovered.isNotEmpty()) {
                                    cachedPipedHosts = (cachedPipedHosts + discovered).distinct()
                                }
                                val frontendMatcher = Pattern.compile("""https://piped[A-Za-z0-9.\-]*\.[A-Za-z]{2,}""").matcher(md)
                                val frontends = mutableListOf<String>()
                                while (frontendMatcher.find() && frontends.size < 25) {
                                    val host = frontendMatcher.group(0)?.trimEnd('/') ?: continue
                                    val lower = host.lowercase()
                                    if (!lower.contains("pipedapi") &&
                                        !lower.contains("piped-api") &&
                                        !lower.contains("pipedproxy") &&
                                        !lower.contains("piped-instances") &&
                                        host !in frontends
                                    ) {
                                        frontends.add(host)
                                    }
                                }
                                if (frontends.isNotEmpty()) {
                                    livePipedFrontendHosts = (livePipedFrontendHosts + frontends).distinct()
                                }
                            }
                        }
                    }

                    val cobaltTrackerJob = launch {
                        runCatching {
                            val req = Request.Builder()
                                .url("https://instances.cobalt.best/")
                                .header("User-Agent", DESKTOP_USER_AGENT)
                                .build()
                            discoveryClient.newCall(req).execute().use { resp ->
                                if (!resp.isSuccessful) return@use
                                val html = resp.body?.string()?.take(200_000) ?: return@use
                                val m = Pattern.compile("""https://[a-zA-Z0-9.\-]*cobalt[a-zA-Z0-9.\-]*\.[a-zA-Z]{2,}""").matcher(html)
                                val discovered = mutableListOf<String>()
                                while (m.find() && discovered.size < 12) {
                                    val host = m.group(0)?.trimEnd('/') ?: continue
                                    if (!host.contains("instances.cobalt.best") &&
                                        !host.contains("github.com") &&
                                        host !in discovered
                                    ) {
                                        discovered.add(host)
                                    }
                                }
                                if (discovered.isNotEmpty()) {
                                    cachedCobaltHosts = (discovered + cachedCobaltHosts).distinct()
                                }
                            }
                        }
                    }

                    listOf(invJob, invDocsJob, pipedJsonJob, pipedDocsJob, cobaltTrackerJob).forEach { it.join() }
                }
            }
            mirrorHostsFetchedAtMs = System.currentTimeMillis()
        }

        suspend fun forceRefreshMirrorDirectory(
            clearCooldowns: Boolean = true,
            rotateOthers: Boolean = false,
            deprioritizeUrls: Collection<String> = emptyList(),
            videoId: String? = null
        ): MirrorDirectorySnapshot = withContext(Dispatchers.IO) {
            if (clearCooldowns) {
                failedMirrorCooldowns.clear()
            }
            if (rotateOthers) {
                rotateToOtherMirrors(deprioritizeUrls)
            } else if (deprioritizeUrls.isEmpty()) {
                rotatedDeprioritizedOrigins.clear()
            }
            refreshLiveMirrorHostsIfNeeded(sharedProbeHttpClient, force = true)
            getMirrorDirectorySnapshot(videoId)
        }

        fun rotateToOtherMirrors(triedUrls: Collection<String> = emptyList()) {
            val origins = triedUrls.mapNotNull { extractOrigin(it) }
            if (origins.isEmpty()) {
                // Rotate current top working / default mirrors to the back so fresh ones appear first
                val currentPool = allEmbedHostOrigins()
                val batchToShift = currentPool.filter { it !in rotatedDeprioritizedOrigins }.take(8)
                if (batchToShift.isEmpty()) {
                    rotatedDeprioritizedOrigins.clear()
                } else {
                    rotatedDeprioritizedOrigins.addAll(batchToShift)
                }
            } else {
                rotatedDeprioritizedOrigins.addAll(origins)
                val allOrigins = allEmbedHostOrigins()
                if (allOrigins.isNotEmpty() && rotatedDeprioritizedOrigins.size >= allOrigins.size) {
                    rotatedDeprioritizedOrigins.clear()
                    rotatedDeprioritizedOrigins.addAll(origins)
                }
            }
            // Also move rotated-out working hosts to the end rather than dropping them
            origins.forEach { origin ->
                if (workingMirrorHosts.removeAll { it.equals(origin, ignoreCase = true) }) {
                    workingMirrorHosts.add(origin)
                }
            }
        }

        private fun allPipedFrontendOrigins(): List<String> {
            return (customHostsByKind("Piped") + livePipedFrontendHosts + DEFAULT_PIPED_FRONTEND_HOSTS)
                .mapNotNull { extractOrigin(it) }
                .distinct()
        }

        private fun allInvidiousEmbedOrigins(): List<String> {
            return (customHostsByKind("Invidious") + liveInvidiousEmbedHosts + liveInvidiousHosts + DEFAULT_INVIDIOUS_HOSTS)
                .mapNotNull { extractOrigin(it) }
                .distinct()
        }

        private fun allAltFrontendOrigins(): List<String> {
            return DEFAULT_ALT_FRONTEND_HOSTS
                .mapNotNull { extractOrigin(it) }
                .distinct()
        }

        private fun allEmbedHostOrigins(): List<String> {
            return (allInvidiousEmbedOrigins() + allPipedFrontendOrigins() + allAltFrontendOrigins()).distinct()
        }

        fun getMirrorDirectorySnapshot(videoId: String? = null): MirrorDirectorySnapshot {
            val nowMs = System.currentTimeMillis()
            val pipedOrigins = allPipedFrontendOrigins()
            val pipedSet = pipedOrigins.toHashSet()
            val invOrigins = allInvidiousEmbedOrigins()
            val altOrigins = allAltFrontendOrigins()
            val altSet = altOrigins.toHashSet()
            val customOriginKinds = customMirrorEntries.associate {
                (extractOrigin(it.origin) ?: it.origin.trimEnd('/')).lowercase() to normalizeCustomMirrorKind(it.kind)
            }
            val customOrigin = customMirrorHost?.let { extractOrigin(it) }
            val workingSet = workingMirrorHosts.toHashSet()

            val orderedOrigins = buildList {
                if (customOrigin != null) add(customOrigin)
                addAll(customHostsByKind("Invidious"))
                addAll(customHostsByKind("Piped"))
                addAll(workingMirrorHosts)
                addAll(invOrigins)
                addAll(pipedOrigins)
                addAll(altOrigins)
            }.distinct()

            val entries = orderedOrigins.map { origin ->
                val hostLabel = runCatching { java.net.URI(origin).host ?: origin }.getOrDefault(origin)
                val isUserCustom = origin.lowercase() in customOriginKinds ||
                    (customOrigin != null && origin.equals(customOrigin, ignoreCase = true))
                val kind = when {
                    origin.lowercase() in customOriginKinds -> customOriginKinds.getValue(origin.lowercase())
                    customOrigin != null && origin.equals(customOrigin, ignoreCase = true) -> "Custom"
                    origin in pipedSet || origin.contains("piped", ignoreCase = true) -> "Piped"
                    origin in altSet -> "Alt"
                    else -> "Invidious"
                }
                val embedUrl = videoId?.takeIf { it.isNotBlank() }?.let { vid ->
                    when (kind) {
                        "Piped", "Alt" -> "$origin/embed/$vid?autoplay=1"
                        "Cobalt" -> null
                        else -> "$origin/embed/$vid?autoplay=1&local=true"
                    }
                }
                MirrorHostEntry(
                    origin = origin,
                    hostLabel = hostLabel,
                    kind = kind,
                    isWorking = origin in workingSet,
                    isInCooldown = isHostInCooldown(origin, nowMs),
                    isCustom = isUserCustom,
                    isRotatedOut = origin in rotatedDeprioritizedOrigins,
                    embedUrl = embedUrl
                )
            }

            return MirrorDirectorySnapshot(
                invidiousCount = invOrigins.size,
                pipedCount = pipedOrigins.size,
                cobaltCount = (customHostsByKind("Cobalt") + cachedCobaltHosts + DEFAULT_COBALT_API_HOSTS).distinct().size,
                totalEmbedCount = entries.size,
                lastRefreshedAtMs = mirrorHostsFetchedAtMs,
                entries = entries
            )
        }

        internal fun verifyStreamReachable(
            client: OkHttpClient,
            streamUrl: String,
            allowHls: Boolean = true,
            userAgent: String? = null,
            cookieHeader: String? = null,
            refererUrl: String? = null
        ): Boolean = verifyStreamWithDiagnostics(
            client = client,
            streamUrl = streamUrl,
            allowHls = allowHls,
            allowUmp = false,
            userAgent = userAgent,
            cookieHeader = cookieHeader,
            refererUrl = refererUrl
        ).first

        internal fun verifyStreamWithDiagnostics(
            client: OkHttpClient,
            streamUrl: String,
            allowHls: Boolean = true,
            allowUmp: Boolean = false,
            userAgent: String? = null,
            cookieHeader: String? = null,
            refererUrl: String? = null
        ): Pair<Boolean, String> {
            if (!allowHls && (streamUrl.contains(".m3u8", ignoreCase = true) || streamUrl.contains("hls_playlist", ignoreCase = true))) {
                return false to "rejected (HLS playlist disabled)"
            }
            return runCatching {
                val effectiveUa = userAgent?.takeIf { it.isNotBlank() } ?: DESKTOP_USER_AGENT
                val isYouTubeRelated = streamUrl.contains("googlevideo.com", ignoreCase = true) ||
                    streamUrl.contains("youtube.com", ignoreCase = true)
                val isBrowserUa = effectiveUa.contains("Mozilla/5.0", ignoreCase = true) ||
                    effectiveUa.contains("AppleWebKit/", ignoreCase = true)
                val origin = refererUrl?.takeIf { it.isNotBlank() }?.let { ref ->
                    extractOrigin(ref)
                } ?: if (effectiveUa.contains("Mobile", ignoreCase = true)) {
                    "https://m.youtube.com"
                } else {
                    "https://www.youtube.com"
                }
                val reqBuilder = Request.Builder()
                    .url(streamUrl)
                    .header("User-Agent", effectiveUa)
                    .header("Accept", "*/*")
                if (isYouTubeRelated && isBrowserUa) {
                    reqBuilder.header("Origin", origin)
                    reqBuilder.header("Referer", refererUrl?.takeIf { it.isNotBlank() } ?: "$origin/")
                }
                if (!cookieHeader.isNullOrBlank() && (isBrowserUa || !isYouTubeRelated)) {
                    reqBuilder.header("Cookie", cookieHeader)
                }
                if (!streamUrl.contains(".m3u8", ignoreCase = true)) {
                    reqBuilder.header("Range", "bytes=0-65535")
                }
                client.newCall(reqBuilder.build()).execute().use { resp ->
                    val contentType = resp.header("Content-Type").orEmpty().lowercase()
                    if (resp.code == 403 || resp.code == 401 || resp.code == 404 || resp.code == 410) {
                        val errSnippet = if (contentType.contains("text/plain") || contentType.contains("json")) {
                            runCatching {
                                resp.body?.source()?.let { src ->
                                    val peek = src.peek()
                                    val buf = ByteArray(140)
                                    val read = peek.read(buf, 0, buf.size)
                                    if (read > 0) {
                                        String(buf, 0, read, Charsets.UTF_8)
                                            .replace(Regex("\\s+"), " ")
                                            .trim()
                                            .take(96)
                                    } else {
                                        ""
                                    }
                                }.orEmpty()
                            }.getOrDefault("")
                        } else {
                            ""
                        }
                        val bodyPart = if (errSnippet.isNotBlank()) ", body=$errSnippet" else ""
                        return@use false to "HTTP ${resp.code} (ct=${contentType.ifBlank { "none" }}$bodyPart)"
                    }
                    if (contentType.contains("text/html") ||
                        contentType.contains("application/xhtml") ||
                        contentType.contains("application/json") ||
                        contentType.contains("text/plain")
                    ) {
                        return@use false to "rejected non-media Content-Type=$contentType (HTTP ${resp.code})"
                    }
                    if (!allowHls && (contentType.contains("mpegurl") || contentType.contains("m3u8"))) {
                        return@use false to "rejected HLS Content-Type=$contentType"
                    }
                    val peekRaw = resp.body?.source()?.let { source ->
                        val peek = source.peek()
                        val buf = ByteArray(128)
                        val read = peek.read(buf, 0, buf.size)
                        if (read > 0) buf.copyOf(read) else ByteArray(0)
                    } ?: ByteArray(0)
                    val peekStr = if (peekRaw.isNotEmpty()) {
                        String(peekRaw, 0, peekRaw.size, Charsets.ISO_8859_1).trimStart().lowercase()
                    } else {
                        ""
                    }
                    if (peekStr.startsWith("<!doctype") ||
                        peekStr.startsWith("<html") ||
                        peekStr.startsWith("{")
                    ) {
                        return@use false to "rejected HTML/JSON body (${peekStr.take(40)})"
                    }
                    if (!allowHls && peekStr.startsWith("#extm3u")) {
                        return@use false to "rejected M3U playlist body"
                    }
                    val isUmpPayload = contentType.contains("yt-ump", ignoreCase = true) ||
                        streamUrl.contains("ump=1", ignoreCase = true)
                    if (!allowUmp && !UmpDemuxer.looksLikeRawContainer(peekRaw) && isUmpPayload) {
                        return@use false to "rejected UMP payload (allowUmp=false)"
                    }
                    if (resp.isSuccessful || resp.code == 405 || resp.code == 416 || resp.code == 206) {
                        // Guard against 2MB/4MB-capped googlevideo streams (e.g. unauthenticated or non-browser ANDROID/IOS)
                        val shouldProbeDeepOffsets = streamUrl.contains("googlevideo.com", ignoreCase = true) &&
                            !streamUrl.contains(".m3u8", ignoreCase = true) &&
                            (extractPoTokenFromUrl(streamUrl).isNullOrBlank() || !isBrowserUa)
                        if (shouldProbeDeepOffsets) {
                            for (offset in selectDeepProbeOffsets(streamUrl)) {
                                val deepReqBuilder = Request.Builder()
                                    .url(streamUrl)
                                    .header("User-Agent", effectiveUa)
                                    .header("Accept", "*/*")
                                    .header("Accept-Encoding", "identity")
                                    .header("Range", "bytes=$offset-${offset + 1023L}")
                                if (isYouTubeRelated && isBrowserUa) {
                                    deepReqBuilder.header("Origin", origin)
                                    deepReqBuilder.header("Referer", refererUrl?.takeIf { it.isNotBlank() } ?: "$origin/")
                                }
                                if (!cookieHeader.isNullOrBlank() && (isBrowserUa || !isYouTubeRelated)) {
                                    deepReqBuilder.header("Cookie", cookieHeader)
                                }
                                var stopProbingOffsets = false
                                var deepFailReason: String? = null
                                val deepResult = runCatching {
                                    client.newCall(deepReqBuilder.build()).execute().use { deepResp ->
                                        when {
                                            deepResp.code == 416 -> {
                                                stopProbingOffsets = true
                                                null
                                            }
                                            deepResp.code == 403 || deepResp.code == 401 -> {
                                                "HTTP ${deepResp.code}"
                                            }
                                            deepResp.code == 206 || deepResp.isSuccessful -> {
                                                val sample = deepResp.body?.byteStream()?.use { ins ->
                                                    val buf = ByteArray(1024)
                                                    val n = ins.read(buf)
                                                    n
                                                } ?: 0
                                                if (sample <= 0) "empty 0B read" else null
                                            }
                                            else -> null
                                        }
                                    }
                                }
                                deepFailReason = deepResult.getOrNull() ?: deepResult.exceptionOrNull()?.let { err ->
                                    "${err::class.java.simpleName}: ${err.message?.take(80) ?: "read failed"}"
                                }
                                if (deepFailReason != null) {
                                    val mbLabel = String.format(java.util.Locale.US, "%.1fMB", offset / 1_000_000.0)
                                    return@use false to "$deepFailReason at $mbLabel offset (range-capped or truncated stream)"
                                }
                                if (stopProbingOffsets) break
                            }
                        }
                        val containerTag = when {
                            UmpDemuxer.looksLikeRawContainer(peekRaw) -> "raw-media"
                            isUmpPayload -> "ump-stream"
                            else -> "binary"
                        }
                        return@use true to "OK HTTP ${resp.code} ($containerTag, ct=${contentType.ifBlank { "none" }})"
                    }
                    false to "HTTP ${resp.code} (ct=${contentType.ifBlank { "none" }})"
                }
            }.getOrElse { err ->
                false to "exception: ${err::class.java.simpleName}: ${err.message ?: "unknown"}"
            }
        }

        internal fun selectDeepProbeOffsets(streamUrl: String): List<Long> {
            val clen = Pattern.compile("""[?&]clen=(\d+)""").matcher(streamUrl).let { m ->
                if (m.find()) m.group(1)?.toLongOrNull() else null
            }
            if (clen != null) {
                if (clen <= 65_536L) return emptyList()
                val candidates = mutableListOf<Long>()
                if (clen > 2_201_024L) {
                    candidates += 2_200_000L
                }
                if (clen > 4_501_024L) {
                    candidates += 4_500_000L
                } else if (clen > 2_300_000L) {
                    val tailProbe = (clen - 1024L).coerceAtLeast(2_200_000L)
                    if (tailProbe !in candidates) candidates += tailProbe
                }
                if (clen > 10_601_024L) {
                    candidates += 10_600_000L
                } else if (clen > 4_600_000L) {
                    val tailProbe = (clen - 1024L).coerceAtLeast(4_500_000L)
                    if (tailProbe !in candidates) candidates += tailProbe
                }
                return candidates
            }
            return listOf(2_200_000L, 4_500_000L, 10_600_000L)
        }

        suspend fun probeHealthyMirrorEmbedUrls(
            videoId: String,
            forceRefresh: Boolean = false,
            rotateToOthers: Boolean = false,
            deprioritizeUrls: Collection<String> = emptyList()
        ): List<String> = withContext(Dispatchers.IO) {
            if (forceRefresh) {
                forceRefreshMirrorDirectory(
                    clearCooldowns = true,
                    rotateOthers = rotateToOthers,
                    deprioritizeUrls = deprioritizeUrls,
                    videoId = videoId
                )
            } else {
                if (rotateToOthers) {
                    rotateToOtherMirrors(deprioritizeUrls)
                }
                withTimeoutOrNull(2200L) {
                    refreshLiveMirrorHostsIfNeeded(sharedProbeHttpClient, force = false)
                }
            }
            val allCandidates = buildMirrorEmbedUrls(videoId)
            if (allCandidates.isEmpty()) return@withContext emptyList()

            val custom = customMirrorHost?.takeIf { it.isNotBlank() }
            val customPinned = if (custom != null) {
                allCandidates.filter { it.startsWith(custom, ignoreCase = true) }
            } else {
                emptyList()
            }
            val toProbe = allCandidates.filterNot { it in customPinned }.take(16)
            if (toProbe.isEmpty()) return@withContext allCandidates

            val probeClient = sharedProbeHttpClient.newBuilder()
                .callTimeout(2600, TimeUnit.MILLISECONDS)
                .readTimeout(2600, TimeUnit.MILLISECONDS)
                .build()

            val ranked = withTimeoutOrNull(3100L) {
                supervisorScope {
                    toProbe.mapIndexed { idx, embedUrl ->
                        async {
                            val origin = extractOrigin(embedUrl) ?: return@async (9 to idx) to embedUrl
                            val tier = probeSingleEmbedMirror(probeClient, origin, embedUrl, videoId)
                            if (tier <= 1) {
                                markMirrorHostSucceeded(origin)
                            } else if (tier >= 4) {
                                markMirrorHostFailed(origin)
                            }
                            (tier to idx) to embedUrl
                        }
                    }.awaitAll()
                }
            }

            if (ranked.isNullOrEmpty()) {
                return@withContext allCandidates
            }
            val verifiedAndOrdered = ranked
                .sortedWith(compareBy({ it.first.first }, { it.first.second }))
                .map { it.second }
            (customPinned + verifiedAndOrdered + allCandidates).distinct()
        }

        private fun probeSingleEmbedMirror(
            client: OkHttpClient,
            origin: String,
            embedUrl: String,
            videoId: String
        ): Int {
            return runCatching {
                val req = Request.Builder()
                    .url(embedUrl)
                    .header("User-Agent", MOBILE_USER_AGENT)
                    .header("Accept", "text/html,application/xhtml+xml")
                    .build()
                val htmlLower = client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching 5
                    val contentType = resp.header("Content-Type").orEmpty().lowercase()
                    if (!contentType.contains("html")) return@runCatching 4
                    resp.body?.string()?.take(32_000)?.lowercase().orEmpty()
                }
                if (htmlLower.isBlank()) return@runCatching 5
                val blockedMarkers = listOf(
                    "making sure you",
                    "not a bot",
                    "why am i seeing this",
                    "verify you are human",
                    "checking your browser",
                    "just a moment",
                    "cf-browser-verification",
                    "anubis",
                    "bad gateway",
                    "502 bad gateway",
                    "503 service",
                    "error 500",
                    "error 403",
                    "this video is not available",
                    "could not extract"
                )
                if (blockedMarkers.any { htmlLower.contains(it) }) {
                    return@runCatching 5
                }

                val isInvidious = embedUrl.contains("local=true", ignoreCase = true) ||
                    htmlLower.contains("videojs") ||
                    htmlLower.contains("latest_version")
                if (isInvidious) {
                    val hasPlayer = htmlLower.contains("<video") ||
                        htmlLower.contains("video-js") ||
                        htmlLower.contains("latest_version")
                    if (!hasPlayer) return@runCatching 4
                    val streamOk = verifyStreamReachable(
                        client,
                        "$origin/latest_version?id=$videoId&itag=18&local=true"
                    )
                    return@runCatching if (streamOk) 0 else 4
                }

                if (htmlLower.contains("<div id=\"app\"") || htmlLower.contains("<video") || htmlLower.contains("piped")) {
                    1
                } else {
                    2
                }
            }.getOrDefault(5)
        }

        internal fun extractOrigin(rawUrl: String): String? {
            val trimmed = rawUrl.trim().trimEnd('/')
            if (trimmed.isBlank()) return null
            return runCatching {
                val uri = java.net.URI(trimmed)
                val scheme = uri.scheme?.lowercase() ?: return@runCatching null
                val host = uri.host?.lowercase() ?: return@runCatching null
                val portPart = if (uri.port > 0) ":${uri.port}" else ""
                "$scheme://$host$portPart"
            }.getOrNull()
        }

        fun markMirrorHostSucceeded(urlOrHost: String) {
            val origin = extractOrigin(urlOrHost) ?: return
            failedMirrorCooldowns.remove(origin)
            rotatedDeprioritizedOrigins.remove(origin)
            workingMirrorHosts.removeAll { it.equals(origin, ignoreCase = true) }
            workingMirrorHosts.add(0, origin)
            while (workingMirrorHosts.size > 12) {
                workingMirrorHosts.removeAt(workingMirrorHosts.lastIndex)
            }
        }

        fun markMirrorHostFailed(urlOrHost: String) {
            val origin = extractOrigin(urlOrHost) ?: return
            workingMirrorHosts.removeAll { it.equals(origin, ignoreCase = true) }
            failedMirrorCooldowns[origin] = System.currentTimeMillis()
        }

        fun isHostInCooldown(origin: String, nowMs: Long = System.currentTimeMillis()): Boolean {
            val failedAt = failedMirrorCooldowns[origin] ?: return false
            if (nowMs - failedAt > MIRROR_FAILURE_COOLDOWN_MS) {
                failedMirrorCooldowns.remove(origin)
                return false
            }
            return true
        }

        fun buildMirrorEmbedUrls(videoId: String): List<String> {
            val nowMs = System.currentTimeMillis()
            val custom = customMirrorHost?.takeIf { it.isNotBlank() }
            val customList = if (custom != null) {
                listOf("$custom/embed/$videoId?autoplay=1&local=true", "$custom/embed/$videoId?autoplay=1")
            } else {
                emptyList()
            }

            val allPipedFrontends = allPipedFrontendOrigins()
            val pipedFrontendSet = allPipedFrontends.toHashSet()
            val allInvidiousFrontends = allInvidiousEmbedOrigins()
            val allAltFrontends = allAltFrontendOrigins()
            val altSet = allAltFrontends.toHashSet()

            fun embedUrlForHost(origin: String): String {
                val isPipedOrAlt = origin in pipedFrontendSet ||
                    origin in altSet ||
                    origin.contains("piped", ignoreCase = true)
                return if (isPipedOrAlt) {
                    "$origin/embed/$videoId?autoplay=1"
                } else {
                    "$origin/embed/$videoId?autoplay=1&local=true"
                }
            }

            val prioritizedWorking = workingMirrorHosts
                .filter { !isHostInCooldown(it, nowMs) && it !in rotatedDeprioritizedOrigins }
                .map(::embedUrlForHost)

            val freshInvidious = allInvidiousFrontends
                .filter { !isHostInCooldown(it, nowMs) && it !in rotatedDeprioritizedOrigins }
                .map(::embedUrlForHost)

            val freshPiped = allPipedFrontends
                .filter { !isHostInCooldown(it, nowMs) && it !in rotatedDeprioritizedOrigins }
                .map(::embedUrlForHost)

            val freshAlt = allAltFrontends
                .filter { !isHostInCooldown(it, nowMs) && it !in rotatedDeprioritizedOrigins }
                .map(::embedUrlForHost)

            val rotatedLater = (allInvidiousFrontends + allPipedFrontends + allAltFrontends)
                .filter { it in rotatedDeprioritizedOrigins && !isHostInCooldown(it, nowMs) }
                .map(::embedUrlForHost)

            val cooldownFallbacks = (allInvidiousFrontends + allPipedFrontends + allAltFrontends)
                .filter { isHostInCooldown(it, nowMs) }
                .map(::embedUrlForHost)

            return (customList + prioritizedWorking + freshInvidious + freshPiped + freshAlt + rotatedLater + cooldownFallbacks).distinct()
        }
    }
}
