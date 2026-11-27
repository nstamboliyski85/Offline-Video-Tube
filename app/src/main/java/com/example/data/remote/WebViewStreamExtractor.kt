package com.example.data.remote

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.CookieManager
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
import java.net.URLDecoder

private val PROGRESSIVE_ITAGS = setOf("18", "22", "37", "59", "78")
private val VOLATILE_PLAYBACK_PARAMS = setOf("range", "rn", "rbuf", "ump", "srfvp")
private val DIRECT_MEDIA_EXTENSIONS = setOf(
    ".mp4", ".m4a", ".mp3", ".webm", ".mov", ".m4v", ".mkv", ".aac", ".ogg", ".opus", ".wav", ".flac"
)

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

internal fun isProgressiveVideoPlaybackUrl(url: String): Boolean {
    val trimmed = url.trim()
    if (!trimmed.startsWith("http://", ignoreCase = true) &&
        !trimmed.startsWith("https://", ignoreCase = true)
    ) {
        return false
    }
    val lower = trimmed.lowercase()
    if (!lower.contains("googlevideo.com/videoplayback")) return false
    if (lower.contains(".m3u8") ||
        lower.contains("hls_playlist") ||
        lower.contains("source=yt_otf") ||
        lower.contains("otf=1")
    ) {
        return false
    }
    val (_, pairs) = splitRawQueryPairs(trimmed) ?: return false
    val itag = pairs.firstOrNull { it.first.equals("itag", ignoreCase = true) }?.second
    return itag != null && itag in PROGRESSIVE_ITAGS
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
        lower.contains("hls_playlist")
    ) {
        return null
    }
    if (lower.contains("googlevideo.com")) {
        if (!isProgressiveVideoPlaybackUrl(trimmed)) return null
        val (base, pairs) = splitRawQueryPairs(trimmed) ?: return null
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

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun extractStream(
        videoId: String,
        timeoutMs: Long = 16_000L
    ): YouTubeFeedService.PlaybackResolutionResult = extractionMutex.withLock {
        val appContext = context.applicationContext
        val watchUrl = "https://m.youtube.com/watch?v=$videoId&bpctr=9999999999&has_verified=1"

        withContext(Dispatchers.Main) {
            val resultDeferred = CompletableDeferred<YouTubeFeedService.PlaybackResolutionResult>()
            var webView: WebView? = null
            var pageFinishedAt = 0L

            fun completeWithUrl(rawUrl: String) {
                if (resultDeferred.isCompleted) return
                val cleanUrl = sanitizeCapturedStreamUrl(rawUrl) ?: return
                val targetView = webView
                val finishBlock = {
                    if (!resultDeferred.isCompleted) {
                        runCatching { CookieManager.getInstance().flush() }
                        resultDeferred.complete(
                            YouTubeFeedService.PlaybackResolutionResult.Stream(
                                url = cleanUrl,
                                isHls = false,
                                userAgent = YouTubeFeedService.MOBILE_USER_AGENT,
                                cookieHeader = feedService.getYouTubeCookieHeader()
                            )
                        )
                    }
                }
                if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
                    finishBlock()
                } else if (targetView != null) {
                    targetView.post { finishBlock() }
                } else {
                    finishBlock()
                }
            }

            try {
                webView = runCatching {
                    WebView(appContext).apply {
                        val cookieManager = CookieManager.getInstance()
                        cookieManager.setAcceptCookie(true)
                        cookieManager.setAcceptThirdPartyCookies(this, true)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.mediaPlaybackRequiresUserGesture = false
                        settings.cacheMode = WebSettings.LOAD_DEFAULT
                        settings.userAgentString = YouTubeFeedService.MOBILE_USER_AGENT
                        webChromeClient = WebChromeClient()

                        val disableMseJs = """
                            (function() {
                              try {
                                Object.defineProperty(window, 'MediaSource', {
                                  get: function() { return undefined; },
                                  configurable: true
                                });
                              } catch (e) {
                                try { window.MediaSource = undefined; } catch (e2) {}
                              }
                              try { window.ManagedMediaSource = undefined; } catch (e) {}
                            })();
                        """.trimIndent()

                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(
                                view: WebView?,
                                url: String?,
                                favicon: android.graphics.Bitmap?
                            ) {
                                super.onPageStarted(view, url, favicon)
                                view?.evaluateJavascript(disableMseJs, null)
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                if (pageFinishedAt == 0L) {
                                    pageFinishedAt = System.currentTimeMillis()
                                }
                                view?.evaluateJavascript(disableMseJs, null)
                            }

                            override fun onLoadResource(view: WebView?, url: String?) {
                                super.onLoadResource(view, url)
                                if (!url.isNullOrBlank()) {
                                    completeWithUrl(url)
                                }
                            }

                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                val reqUrl = request?.url?.toString()
                                if (!reqUrl.isNullOrBlank()) {
                                    completeWithUrl(reqUrl)
                                }
                                return super.shouldInterceptRequest(view, request)
                            }
                        }

                        loadUrl(watchUrl)
                    }
                }.getOrNull()

                if (webView == null) {
                    return@withContext YouTubeFeedService.PlaybackResolutionResult.Blocked(
                        reason = "WebView stream extractor is unavailable on this device.",
                        requiresSignIn = false
                    )
                }

                val pollJob = launch(Dispatchers.Main) {
                    val inspectJs = """
                        (function() {
                          try {
                            var v = document.querySelector('video');
                            if (v) {
                              v.muted = true;
                              var src = v.currentSrc || v.src || '';
                              if (src.indexOf('googlevideo.com/videoplayback') !== -1) {
                                return 'SRC:' + src;
                              }
                              if (typeof v.play === 'function') {
                                try { var p = v.play(); if (p && p.catch) p.catch(function(){}); } catch(e) {}
                              }
                            }
                            var pr = window.ytInitialPlayerResponse;
                            if (pr && pr.playabilityStatus && pr.playabilityStatus.status &&
                                pr.playabilityStatus.status !== 'OK') {
                              return 'BLOCKED:' + pr.playabilityStatus.status + '|' +
                                (pr.playabilityStatus.reason || '');
                            }
                          } catch (e) {}
                          return 'WAIT';
                        })();
                    """.trimIndent()

                    while (!resultDeferred.isCompleted) {
                        webView.evaluateJavascript(inspectJs) { rawValue ->
                            val decoded = rawValue?.trim()
                                ?.removeSurrounding("\"")
                                ?.replace("\\u0026", "&")
                                ?.replace("\\/", "/")
                                .orEmpty()
                            when {
                                decoded.startsWith("SRC:") -> {
                                    completeWithUrl(decoded.removePrefix("SRC:"))
                                }
                                decoded.startsWith("BLOCKED:") &&
                                    pageFinishedAt > 0L &&
                                    (System.currentTimeMillis() - pageFinishedAt) > 2_000L -> {
                                    val payload = decoded.removePrefix("BLOCKED:")
                                    val status = payload.substringBefore('|')
                                    val reason = payload.substringAfter('|', "")
                                    val signedIn = feedService.isYouTubeSignedIn()
                                    val needsSignIn = !signedIn && (
                                        status.equals("LOGIN_REQUIRED", ignoreCase = true) ||
                                            reason.contains("sign in", ignoreCase = true) ||
                                            reason.contains("bot", ignoreCase = true)
                                        )
                                    if (!resultDeferred.isCompleted) {
                                        resultDeferred.complete(
                                            YouTubeFeedService.PlaybackResolutionResult.Blocked(
                                                reason = reason.ifBlank {
                                                    if (signedIn) {
                                                        "YouTube requested browser verification for this clip."
                                                    } else {
                                                        "Sign in to YouTube to play and cache this clip."
                                                    }
                                                },
                                                requiresSignIn = needsSignIn
                                            )
                                        )
                                    }
                                }
                            }
                        }
                        delay(450L)
                    }
                }

                val extracted = withTimeoutOrNull(timeoutMs) {
                    resultDeferred.await()
                }
                pollJob.cancel()

                extracted ?: run {
                    val signedIn = feedService.isYouTubeSignedIn()
                    YouTubeFeedService.PlaybackResolutionResult.Blocked(
                        reason = if (signedIn) {
                            "Timed out capturing stream. Open Web Player and tap Play once, then Cache."
                        } else {
                            "Stream requires verification. Sign in to YouTube or open Web Player."
                        },
                        requiresSignIn = !signedIn
                    )
                }
            } finally {
                runCatching { CookieManager.getInstance().flush() }
                runCatching {
                    webView?.stopLoading()
                    webView?.onPause()
                    webView?.loadUrl("about:blank")
                    webView?.removeAllViews()
                    webView?.destroy()
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun extractStreamFromUrl(
        targetUrl: String,
        refererUrl: String? = null,
        timeoutMs: Long = 16_000L
    ): YouTubeFeedService.PlaybackResolutionResult = extractionMutex.withLock {
        val appContext = context.applicationContext
        val sanitizedDirect = sanitizeCapturedStreamUrl(targetUrl)
        if (sanitizedDirect != null) {
            return@withLock YouTubeFeedService.PlaybackResolutionResult.Stream(
                url = sanitizedDirect,
                isHls = false,
                userAgent = YouTubeFeedService.MOBILE_USER_AGENT,
                cookieHeader = runCatching { CookieManager.getInstance().getCookie(targetUrl) }.getOrNull()
            )
        }

        withContext(Dispatchers.Main) {
            val resultDeferred = CompletableDeferred<YouTubeFeedService.PlaybackResolutionResult>()
            var webView: WebView? = null

            fun completeWithUrl(rawUrl: String) {
                if (resultDeferred.isCompleted) return
                val cleanUrl = sanitizeCapturedStreamUrl(rawUrl) ?: return
                val targetView = webView
                val finishBlock = {
                    if (!resultDeferred.isCompleted) {
                        runCatching { CookieManager.getInstance().flush() }
                        val cookies = runCatching {
                            CookieManager.getInstance().getCookie(targetUrl)
                                ?: CookieManager.getInstance().getCookie(cleanUrl)
                        }.getOrNull()?.takeIf { it.isNotBlank() }
                        resultDeferred.complete(
                            YouTubeFeedService.PlaybackResolutionResult.Stream(
                                url = cleanUrl,
                                isHls = false,
                                userAgent = YouTubeFeedService.MOBILE_USER_AGENT,
                                cookieHeader = cookies
                            )
                        )
                    }
                }
                if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
                    finishBlock()
                } else if (targetView != null) {
                    targetView.post { finishBlock() }
                } else {
                    finishBlock()
                }
            }

            try {
                webView = runCatching {
                    WebView(appContext).apply {
                        val cookieManager = CookieManager.getInstance()
                        cookieManager.setAcceptCookie(true)
                        cookieManager.setAcceptThirdPartyCookies(this, true)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.mediaPlaybackRequiresUserGesture = false
                        settings.cacheMode = WebSettings.LOAD_DEFAULT
                        settings.userAgentString = YouTubeFeedService.MOBILE_USER_AGENT
                        webChromeClient = WebChromeClient()

                        webViewClient = object : WebViewClient() {
                            override fun onLoadResource(view: WebView?, url: String?) {
                                super.onLoadResource(view, url)
                                if (!url.isNullOrBlank()) {
                                    completeWithUrl(url)
                                }
                            }

                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                val reqUrl = request?.url?.toString()
                                if (!reqUrl.isNullOrBlank()) {
                                    completeWithUrl(reqUrl)
                                }
                                return super.shouldInterceptRequest(view, request)
                            }
                        }

                        if (!refererUrl.isNullOrBlank()) {
                            loadUrl(targetUrl, mapOf("Referer" to refererUrl))
                        } else {
                            loadUrl(targetUrl)
                        }
                    }
                }.getOrNull()

                if (webView == null) {
                    return@withContext YouTubeFeedService.PlaybackResolutionResult.Blocked(
                        reason = "WebView stream extractor is unavailable on this device.",
                        requiresSignIn = false
                    )
                }

                val pollJob = launch(Dispatchers.Main) {
                    val inspectJs = """
                        (function() {
                          try {
                            var nodes = document.querySelectorAll('video, audio, source');
                            for (var i = 0; i < nodes.length; i++) {
                              var el = nodes[i];
                              if (el.tagName === 'VIDEO' || el.tagName === 'AUDIO') {
                                el.muted = true;
                                if (typeof el.play === 'function') {
                                  try { var p = el.play(); if (p && p.catch) p.catch(function(){}); } catch(e) {}
                                }
                              }
                              var src = el.currentSrc || el.src || el.getAttribute('src') || '';
                              if (src && src.indexOf('http') === 0 && src.indexOf('.m3u8') === -1) {
                                return 'SRC:' + src;
                              }
                            }
                          } catch (e) {}
                          return 'WAIT';
                        })();
                    """.trimIndent()

                    while (!resultDeferred.isCompleted) {
                        webView.evaluateJavascript(inspectJs) { rawValue ->
                            val decoded = rawValue?.trim()
                                ?.removeSurrounding("\"")
                                ?.replace("\\u0026", "&")
                                ?.replace("\\/", "/")
                                .orEmpty()
                            if (decoded.startsWith("SRC:")) {
                                completeWithUrl(decoded.removePrefix("SRC:"))
                            }
                        }
                        delay(450L)
                    }
                }

                val extracted = withTimeoutOrNull(timeoutMs) {
                    resultDeferred.await()
                }
                pollJob.cancel()

                extracted ?: YouTubeFeedService.PlaybackResolutionResult.Blocked(
                    reason = "Could not detect a direct downloadable video/audio stream on this page. Try opening it in Watch Player first.",
                    requiresSignIn = false
                )
            } finally {
                runCatching { CookieManager.getInstance().flush() }
                runCatching {
                    webView?.stopLoading()
                    webView?.onPause()
                    webView?.loadUrl("about:blank")
                    webView?.removeAllViews()
                    webView?.destroy()
                }
            }
        }
    }
}
