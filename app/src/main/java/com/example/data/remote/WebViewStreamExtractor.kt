package com.example.data.remote

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.URLDecoder
import java.net.URLEncoder
import com.example.data.media.AppCache

private val PROGRESSIVE_ITAGS = setOf("18", "22", "37", "59", "78")
private val ADAPTIVE_MP4_VIDEO_ITAGS = mapOf(
    "136" to 720,
    "298" to 710,
    "135" to 480,
    "134" to 360,
    "137" to 350, // Prefer 720p/480p first for faster reliable mobile caching, 1080p still supported
    "299" to 340,
    "133" to 240,
    "160" to 144
)
private val ADAPTIVE_WEBM_VIDEO_ITAGS = mapOf(
    "247" to 720,
    "302" to 710,
    "244" to 480,
    "243" to 360,
    "248" to 350,
    "303" to 340,
    "242" to 240,
    "278" to 144
)
private val ADAPTIVE_MP4_AUDIO_ITAGS = mapOf(
    "140" to 256,
    "141" to 320,
    "139" to 128
)
private val ADAPTIVE_WEBM_AUDIO_ITAGS = mapOf(
    "251" to 256,
    "250" to 160,
    "249" to 128
)
private val VOLATILE_PLAYBACK_PARAMS = setOf("range", "rn", "rbuf", "ump", "srfvp")
private val DIRECT_MEDIA_EXTENSIONS = setOf(
    ".mp4", ".m4a", ".mp3", ".webm", ".mov", ".m4v", ".mkv", ".aac", ".ogg", ".opus", ".wav", ".flac"
)

internal enum class CapturedStreamKind {
    PROGRESSIVE_VIDEO,
    ADAPTIVE_MP4_VIDEO,
    ADAPTIVE_WEBM_VIDEO,
    ADAPTIVE_MP4_AUDIO,
    ADAPTIVE_WEBM_AUDIO
}

internal data class CapturedPlaybackCandidate(
    val cleanUrl: String,
    val kind: CapturedStreamKind,
    val itag: String? = null,
    val qualityScore: Int = 0,
    val poToken: String? = null,
    val hasUmpParam: Boolean = false
)

internal object UmpDemuxer {
    private const val PART_MEDIA_HEADER = 20
    private const val PART_MEDIA = 21

    fun looksLikeRawContainer(prefix: ByteArray): Boolean {
        if (prefix.size >= 8) {
            val box = String(prefix, 4, 4, Charsets.ISO_8859_1)
            if (box == "ftyp" || box == "styp" || box == "sidx" || box == "moov" || box == "moof") {
                return true
            }
        }
        if (prefix.size >= 4) {
            val b0 = prefix[0].toInt() and 0xFF
            val b1 = prefix[1].toInt() and 0xFF
            val b2 = prefix[2].toInt() and 0xFF
            val b3 = prefix[3].toInt() and 0xFF
            if (b0 == 0x1A && b1 == 0x45 && b2 == 0xDF && b3 == 0xA3) {
                return true
            }
        }
        return false
    }

    internal fun readVarInt(input: InputStream): Int? {
        val b0 = input.read()
        if (b0 < 0) return null
        return when {
            b0 < 0x80 -> b0
            b0 < 0xC0 -> {
                val b1 = input.read().also { if (it < 0) throw EOFException("Truncated UMP varint") }
                (b0 and 0x3F) or (b1 shl 6)
            }
            b0 < 0xE0 -> {
                val b1 = input.read().also { if (it < 0) throw EOFException("Truncated UMP varint") }
                val b2 = input.read().also { if (it < 0) throw EOFException("Truncated UMP varint") }
                (b0 and 0x1F) or (b1 shl 5) or (b2 shl 13)
            }
            b0 < 0xF0 -> {
                val b1 = input.read().also { if (it < 0) throw EOFException("Truncated UMP varint") }
                val b2 = input.read().also { if (it < 0) throw EOFException("Truncated UMP varint") }
                val b3 = input.read().also { if (it < 0) throw EOFException("Truncated UMP varint") }
                (b0 and 0x0F) or (b1 shl 4) or (b2 shl 12) or (b3 shl 20)
            }
            else -> {
                val b1 = input.read().also { if (it < 0) throw EOFException("Truncated UMP varint") }
                val b2 = input.read().also { if (it < 0) throw EOFException("Truncated UMP varint") }
                val b3 = input.read().also { if (it < 0) throw EOFException("Truncated UMP varint") }
                val b4 = input.read().also { if (it < 0) throw EOFException("Truncated UMP varint") }
                b1 or (b2 shl 8) or (b3 shl 16) or (b4 shl 24)
            }
        }
    }

    /**
     * Reads a UMP-framed stream, extracts raw media payload bytes (part type 21 = MEDIA),
     * and writes them cleanly to [output]. Returns total written media bytes.
     */
    fun demuxStream(
        input: InputStream,
        output: OutputStream,
        onBytesWritten: (Long) -> Unit = {}
    ): Long {
        var totalWritten = 0L
        var targetHeaderId: Int? = null
        val skipBuf = ByteArray(16 * 1024)
        var packetBuf = ByteArray(64 * 1024)

        while (true) {
            val partType = readVarInt(input) ?: break
            val partSize = readVarInt(input) ?: break
            if (partSize < 0) break

            if (partType == PART_MEDIA && partSize > 1) {
                val headerId = input.read()
                if (headerId < 0) break
                val payloadLen = partSize - 1
                if (targetHeaderId == null) {
                    val sample = readExactBytes(input, payloadLen)
                    if (sample.isNotEmpty() && (looksLikeRawContainer(sample) || payloadLen > 0)) {
                        targetHeaderId = headerId
                        output.write(sample)
                        totalWritten += sample.size
                        onBytesWritten(totalWritten)
                    }
                } else if (headerId == targetHeaderId) {
                    var remaining = payloadLen
                    while (remaining > 0) {
                        val toRead = minOf(packetBuf.size, remaining)
                        val read = input.read(packetBuf, 0, toRead)
                        if (read < 0) break
                        output.write(packetBuf, 0, read)
                        totalWritten += read
                        remaining -= read
                    }
                    onBytesWritten(totalWritten)
                } else {
                    skipExact(input, payloadLen.toLong(), skipBuf)
                }
            } else {
                skipExact(input, partSize.toLong(), skipBuf)
            }
        }
        return totalWritten
    }

    private fun readExactBytes(input: InputStream, length: Int): ByteArray {
        val out = ByteArrayOutputStream(minOf(length, 256 * 1024))
        val buf = ByteArray(16 * 1024)
        var remaining = length
        while (remaining > 0) {
            val read = input.read(buf, 0, minOf(buf.size, remaining))
            if (read < 0) break
            out.write(buf, 0, read)
            remaining -= read
        }
        return out.toByteArray()
    }

    private fun skipExact(input: InputStream, count: Long, scratch: ByteArray) {
        var remaining = count
        while (remaining > 0L) {
            val toRead = minOf(scratch.size.toLong(), remaining).toInt()
            val read = input.read(scratch, 0, toRead)
            if (read < 0) break
            remaining -= read
        }
    }
}

private fun splitRawQueryPairs(url: String): Pair<String, List<Pair<String, String>>>? {
    val qIndex = url.indexOf('?')
    if (qIndex < 0) return url.substringBefore('#') to emptyList()
    val base = url.substring(0, qIndex)
    val queryPart = url.substring(qIndex + 1).substringBefore('#')
    if (queryPart.isBlank()) return base to emptyList()
    val pairs = queryPart.split('&').mapNotNull { segment ->
        if (segment.isBlank()) return@mapNotNull null
        val eqIdx = segment.indexOf('=')
        if (eqIdx <= 0) {
            segment to ""
        } else {
            segment.substring(0, eqIdx) to segment.substring(eqIdx + 1)
        }
    }
    return base to pairs
}

private fun stripVolatilePlaybackParams(url: String): String? {
    val (base, pairs) = splitRawQueryPairs(url) ?: return null
    val signedParams = pairs.firstOrNull { it.first.equals("sparams", ignoreCase = true) }
        ?.second
        ?.let { encoded ->
            runCatching { URLDecoder.decode(encoded, "UTF-8") }.getOrDefault(encoded)
        }
        ?.split(',')
        ?.map { it.trim().lowercase() }
        ?.filter { it.isNotEmpty() }
        ?.toSet()
        ?: emptySet()

    val kept = pairs.filter { (key, _) ->
        val keyLower = key.lowercase()
        keyLower !in VOLATILE_PLAYBACK_PARAMS || keyLower in signedParams
    }
    return if (kept.isEmpty()) {
        base
    } else {
        val query = kept.joinToString("&") { (k, v) ->
            if (v.isEmpty()) k else "$k=$v"
        }
        "$base?$query"
    }
}

internal fun normalizePoToken(rawToken: String?): String? {
    val trimmed = rawToken?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val decoded = if (trimmed.contains('%')) {
        runCatching { URLDecoder.decode(trimmed, "UTF-8") }.getOrDefault(trimmed).trim()
    } else {
        trimmed
    }
    return decoded.takeIf { it.isNotBlank() }
}

internal fun extractPoTokenFromUrl(rawUrl: String): String? {
    val (_, pairs) = splitRawQueryPairs(rawUrl.trim()) ?: return null
    val raw = pairs.firstOrNull { it.first.equals("pot", ignoreCase = true) }?.second
    return normalizePoToken(raw)
}

internal fun appendPoTokenIfMissing(url: String, poToken: String?): String {
    val cleanPot = normalizePoToken(poToken) ?: return url
    if (!url.contains("googlevideo.com", ignoreCase = true)) return url
    if (url.contains("&pot=", ignoreCase = true) || url.contains("?pot=", ignoreCase = true)) return url
    val sep = if (url.contains('?')) '&' else '?'
    val encoded = runCatching { URLEncoder.encode(cleanPot, "UTF-8") }.getOrDefault(cleanPot)
    return "$url${sep}pot=$encoded"
}

internal fun isNonMediaUiAssetUrl(rawUrl: String): Boolean {
    val trimmed = rawUrl.trim()
    if (trimmed.isBlank()) return true
    val lower = trimmed.lowercase()
    val cleanNoQuery = lower.substringBefore('?').substringBefore('#')
    // YouTube static UI sound effects (e.g. voice search /s/search/audio/failure.mp3) and static assets
    if (cleanNoQuery.contains("/s/search/audio/") ||
        cleanNoQuery.contains("/search/audio/") ||
        cleanNoQuery.endsWith("/failure.mp3") ||
        cleanNoQuery.endsWith("/success.mp3") ||
        cleanNoQuery.endsWith("/no_input.mp3") ||
        cleanNoQuery.contains("/s/player/") ||
        cleanNoQuery.contains("/s/desktop/") ||
        cleanNoQuery.contains("/s/mobile/") ||
        cleanNoQuery.contains("/youtubei/") ||
        cleanNoQuery.contains("/pagead/") ||
        cleanNoQuery.contains("/ptracking") ||
        cleanNoQuery.contains("/log_event")
    ) {
        return true
    }
    val host = runCatching { java.net.URI(trimmed).host.orEmpty().lowercase() }.getOrDefault("")
    val isYouTubeStaticHost = host == "youtube.com" || host.endsWith(".youtube.com") ||
        host == "gstatic.com" || host.endsWith(".gstatic.com") ||
        host == "ytimg.com" || host.endsWith(".ytimg.com") ||
        host == "doubleclick.net" || host.endsWith(".doubleclick.net") ||
        host == "googlesyndication.com" || host.endsWith(".googlesyndication.com")
    val path = runCatching { java.net.URI(trimmed).rawPath.orEmpty().lowercase() }.getOrDefault(cleanNoQuery)
    // Never treat YouTube's own /s/ static files or plain audio assets on youtube.com as video streams
    if (isYouTubeStaticHost && (path.startsWith("/s/") || path.endsWith(".mp3") || path.endsWith(".wav") || path.endsWith(".ogg"))) {
        return true
    }
    return false
}

internal fun classifyCapturedStreamCandidate(rawUrl: String): CapturedPlaybackCandidate? {
    val trimmed = rawUrl.trim()
    if (trimmed.isBlank()) return null
    val lower = trimmed.lowercase()
    if (!lower.startsWith("http://") && !lower.startsWith("https://")) return null
    if (lower.startsWith("blob:") ||
        lower.startsWith("data:") ||
        lower.contains(".m3u8") ||
        lower.contains("hls_playlist") ||
        lower.contains("source=yt_otf") ||
        lower.contains("otf=1") ||
        lower.contains("sabr=1") ||
        isNonMediaUiAssetUrl(trimmed)
    ) {
        return null
    }

    if (lower.contains("googlevideo.com") || lower.contains("/videoplayback")) {
        val (_, pairs) = splitRawQueryPairs(trimmed) ?: return null
        val itag = pairs.firstOrNull { it.first.equals("itag", ignoreCase = true) }?.second?.trim()
        val mime = pairs.firstOrNull { it.first.equals("mime", ignoreCase = true) }
            ?.second
            ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
            ?.lowercase()
            .orEmpty()
        val poToken = normalizePoToken(
            pairs.firstOrNull { it.first.equals("pot", ignoreCase = true) }?.second
        )

        val cleanUrl = if (lower.contains("googlevideo.com")) {
            stripVolatilePlaybackParams(trimmed) ?: return null
        } else {
            trimmed
        }
        val cleanLower = cleanUrl.lowercase()
        val hasUmp = cleanLower.contains("ump=1")
        // Slightly prefer non-UMP clean streams over UMP-signed streams of equal resolution
        val umpPenalty = if (hasUmp) -50 else 0

        if (itag != null) {
            when {
                itag in PROGRESSIVE_ITAGS -> return CapturedPlaybackCandidate(
                    cleanUrl = cleanUrl,
                    kind = CapturedStreamKind.PROGRESSIVE_VIDEO,
                    itag = itag,
                    qualityScore = (if (itag == "22") 720 else 360) + umpPenalty,
                    poToken = poToken,
                    hasUmpParam = hasUmp
                )
                itag in ADAPTIVE_MP4_VIDEO_ITAGS -> return CapturedPlaybackCandidate(
                    cleanUrl = cleanUrl,
                    kind = CapturedStreamKind.ADAPTIVE_MP4_VIDEO,
                    itag = itag,
                    qualityScore = (ADAPTIVE_MP4_VIDEO_ITAGS[itag] ?: 360) + umpPenalty,
                    poToken = poToken,
                    hasUmpParam = hasUmp
                )
                itag in ADAPTIVE_WEBM_VIDEO_ITAGS -> return CapturedPlaybackCandidate(
                    cleanUrl = cleanUrl,
                    kind = CapturedStreamKind.ADAPTIVE_WEBM_VIDEO,
                    itag = itag,
                    qualityScore = (ADAPTIVE_WEBM_VIDEO_ITAGS[itag] ?: 360) + umpPenalty,
                    poToken = poToken,
                    hasUmpParam = hasUmp
                )
                itag in ADAPTIVE_MP4_AUDIO_ITAGS -> return CapturedPlaybackCandidate(
                    cleanUrl = cleanUrl,
                    kind = CapturedStreamKind.ADAPTIVE_MP4_AUDIO,
                    itag = itag,
                    qualityScore = (ADAPTIVE_MP4_AUDIO_ITAGS[itag] ?: 128) + umpPenalty,
                    poToken = poToken,
                    hasUmpParam = hasUmp
                )
                itag in ADAPTIVE_WEBM_AUDIO_ITAGS -> return CapturedPlaybackCandidate(
                    cleanUrl = cleanUrl,
                    kind = CapturedStreamKind.ADAPTIVE_WEBM_AUDIO,
                    itag = itag,
                    qualityScore = (ADAPTIVE_WEBM_AUDIO_ITAGS[itag] ?: 160) + umpPenalty,
                    poToken = poToken,
                    hasUmpParam = hasUmp
                )
            }
        }

        if (mime.isNotBlank()) {
            when {
                mime.startsWith("video/mp4") -> return CapturedPlaybackCandidate(
                    cleanUrl = cleanUrl,
                    kind = CapturedStreamKind.ADAPTIVE_MP4_VIDEO,
                    itag = itag,
                    qualityScore = 300 + umpPenalty,
                    poToken = poToken,
                    hasUmpParam = hasUmp
                )
                mime.startsWith("video/webm") -> return CapturedPlaybackCandidate(
                    cleanUrl = cleanUrl,
                    kind = CapturedStreamKind.ADAPTIVE_WEBM_VIDEO,
                    itag = itag,
                    qualityScore = 300 + umpPenalty,
                    poToken = poToken,
                    hasUmpParam = hasUmp
                )
                mime.startsWith("audio/mp4") -> return CapturedPlaybackCandidate(
                    cleanUrl = cleanUrl,
                    kind = CapturedStreamKind.ADAPTIVE_MP4_AUDIO,
                    itag = itag,
                    qualityScore = 128 + umpPenalty,
                    poToken = poToken,
                    hasUmpParam = hasUmp
                )
                mime.startsWith("audio/webm") -> return CapturedPlaybackCandidate(
                    cleanUrl = cleanUrl,
                    kind = CapturedStreamKind.ADAPTIVE_WEBM_AUDIO,
                    itag = itag,
                    qualityScore = 128 + umpPenalty,
                    poToken = poToken,
                    hasUmpParam = hasUmp
                )
            }
        }

        if (!lower.contains("googlevideo.com") && !lower.contains("videoonly=true")) {
            return CapturedPlaybackCandidate(
                cleanUrl = cleanUrl,
                kind = CapturedStreamKind.PROGRESSIVE_VIDEO,
                itag = itag,
                qualityScore = 500,
                poToken = poToken,
                hasUmpParam = false
            )
        }
        return null
    }

    sanitizeCapturedStreamUrl(trimmed)?.let { directClean ->
        return CapturedPlaybackCandidate(
            cleanUrl = directClean,
            kind = CapturedStreamKind.PROGRESSIVE_VIDEO,
            qualityScore = 500
        )
    }
    return null
}

internal fun isProgressiveVideoPlaybackUrl(url: String): Boolean {
    val trimmed = url.trim()
    if (!trimmed.startsWith("http://", ignoreCase = true) &&
        !trimmed.startsWith("https://", ignoreCase = true)
    ) {
        return false
    }
    val lower = trimmed.lowercase()
    if (lower.contains(".m3u8") ||
        lower.contains("hls_playlist") ||
        lower.contains("source=yt_otf") ||
        lower.contains("otf=1")
    ) {
        return false
    }

    // Invidious local proxy (/latest_version?id=...&itag=18&local=true) or Cobalt tunnel (/tunnel?...)
    if (lower.contains("/latest_version") && lower.contains("id=")) {
        val (_, pairs) = splitRawQueryPairs(trimmed) ?: return true
        val itag = pairs.firstOrNull { it.first.equals("itag", ignoreCase = true) }?.second
        return itag == null || itag in PROGRESSIVE_ITAGS || itag in setOf("139", "140", "141", "251")
    }
    if (lower.contains("/tunnel?") || lower.contains("/api/v1/streams/")) {
        return true
    }

    if (!lower.contains("/videoplayback")) return false
    val (_, pairs) = splitRawQueryPairs(trimmed) ?: return false
    val itag = pairs.firstOrNull { it.first.equals("itag", ignoreCase = true) }?.second
    if (itag != null) {
        return itag in PROGRESSIVE_ITAGS ||
            (!lower.contains("googlevideo.com") && itag in setOf("139", "140", "141"))
    }
    // Non-googlevideo proxy /videoplayback URLs without explicit itag (e.g. Piped proxied streams)
    return !lower.contains("googlevideo.com") && !lower.contains("videoonly=true")
}

internal fun isStreamUrlUnexpired(
    url: String,
    nowEpochSeconds: Long = System.currentTimeMillis() / 1000L
): Boolean {
    if (!url.contains("googlevideo.com", ignoreCase = true)) return true
    val (_, pairs) = splitRawQueryPairs(url) ?: return true
    val expireRaw = pairs.firstOrNull { it.first.equals("expire", ignoreCase = true) }?.second
        ?: return true
    val expireEpoch = expireRaw.toLongOrNull() ?: return true
    return expireEpoch > (nowEpochSeconds + 60L)
}

internal fun sanitizeCapturedStreamUrl(rawUrl: String): String? {
    val trimmed = rawUrl.trim()
    if (trimmed.isBlank()) return null
    val lower = trimmed.lowercase()
    if (lower.startsWith("blob:") ||
        lower.startsWith("data:") ||
        lower.contains(".m3u8") ||
        lower.contains("hls_playlist") ||
        isNonMediaUiAssetUrl(trimmed)
    ) {
        return null
    }
    if (lower.contains("googlevideo.com") || lower.contains("/videoplayback")) {
        if (!isProgressiveVideoPlaybackUrl(trimmed)) return null
        if (!lower.contains("googlevideo.com")) {
            return trimmed
        }
        return stripVolatilePlaybackParams(trimmed)
    }

    if ((lower.startsWith("http://") || lower.startsWith("https://")) &&
        ((lower.contains("/latest_version") && lower.contains("id=")) ||
            lower.contains("/tunnel?"))
    ) {
        return trimmed
    }

    val cleanPath = lower.substringBefore('?').substringBefore('#')
    val isDirectMedia = DIRECT_MEDIA_EXTENSIONS.any { cleanPath.endsWith(it) }
    return if (isDirectMedia && (lower.startsWith("http://") || lower.startsWith("https://"))) {
        trimmed
    } else {
        null
    }
}

class WebViewStreamExtractor(
    private val context: Context,
    private val feedService: YouTubeFeedService
) {
    private val extractionMutex = Mutex()

    suspend fun extractStream(
        videoId: String,
        timeoutMs: Long = 16_000L
    ): YouTubeFeedService.PlaybackResolutionResult = extractionMutex.withLock {
        // Fast, safe resolution via AppCache and YouTubeFeedService HTTP streams.
        // Avoids headless WebViews which lack Activity windows and crash Chromium renderers on virtualized platforms.
        val cachedUrl = AppCache.getRegisteredStreamUrl(context, "yt_$videoId")
        if (!cachedUrl.isNullOrBlank() && isProgressiveVideoPlaybackUrl(cachedUrl) && isStreamUrlUnexpired(cachedUrl)) {
            return@withLock YouTubeFeedService.PlaybackResolutionResult.Stream(
                url = cachedUrl,
                isHls = false,
                userAgent = AppCache.getRegisteredUserAgent(context, "yt_$videoId") ?: YouTubeFeedService.MOBILE_USER_AGENT,
                cookieHeader = AppCache.getRegisteredCookieHeader(context, "yt_$videoId") ?: feedService.getYouTubeCookieHeader()
            )
        }
        feedService.resolveYouTubePlaybackUrl(videoId)
    }

    suspend fun extractStreamFromUrl(
        targetUrl: String,
        refererUrl: String? = null,
        timeoutMs: Long = 16_000L
    ): YouTubeFeedService.PlaybackResolutionResult = extractionMutex.withLock {
        val sanitizedDirect = sanitizeCapturedStreamUrl(targetUrl)
        if (sanitizedDirect != null) {
            return@withLock YouTubeFeedService.PlaybackResolutionResult.Stream(
                url = sanitizedDirect,
                isHls = false,
                userAgent = YouTubeFeedService.MOBILE_USER_AGENT,
                cookieHeader = runCatching { CookieManager.getInstance().getCookie(targetUrl) }.getOrNull()
            )
        }
        val clip = feedService.resolveInputUrl(targetUrl)
        val directMedia = clip?.directStreamUrl?.let { sanitizeCapturedStreamUrl(it) }
        if (directMedia != null) {
            YouTubeFeedService.PlaybackResolutionResult.Stream(
                url = directMedia,
                isHls = false,
                userAgent = YouTubeFeedService.MOBILE_USER_AGENT,
                cookieHeader = runCatching { CookieManager.getInstance().getCookie(targetUrl) }.getOrNull()
            )
        } else {
            YouTubeFeedService.PlaybackResolutionResult.Blocked(
                reason = "Could not extract direct stream URL. Watch in Web Player to play and capture stream.",
                requiresSignIn = false
            )
        }
    }
}
