package com.example.data.remote

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.example.data.media.AppCache
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.json.JSONObject
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

internal fun playerResponseJsonHasDirectOrCipherFormats(jsonStr: String?): Boolean {
    val clean = jsonStr?.trim()?.takeIf { it.isNotBlank() } ?: return false
    return runCatching {
        val root = Json.parseToJsonElement(clean) as? JsonObject ?: return false
        val sd = root["streamingData"] as? JsonObject ?: return false
        val arrays = listOfNotNull(sd["formats"] as? JsonArray, sd["adaptiveFormats"] as? JsonArray)
        for (arr in arrays) {
            for (elem in arr) {
                val fmt = elem as? JsonObject ?: continue
                val url = fmt["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val cipher = fmt["signatureCipher"]?.jsonPrimitive?.contentOrNull
                    ?: fmt["cipher"]?.jsonPrimitive?.contentOrNull
                    ?: ""
                if (url.startsWith("http") || cipher.isNotBlank()) {
                    return true
                }
            }
        }
        false
    }.getOrDefault(false)
}

internal fun isBackgroundWebCaptureUrlTarget(url: String?, targetVideoId: String): Boolean {
    if (url.isNullOrBlank()) return false
    if (url.startsWith("about:", ignoreCase = true) || url.startsWith("data:", ignoreCase = true)) {
        return false
    }
    return url.contains(targetVideoId, ignoreCase = false)
}

/**
 * Hidden, strictly muted Chromium WebView attached in MainActivity so batch caching
 * gets the exact same BotGuard PO token, cookie session, and live stream interception
 * as interactive Web Player mode when direct InnerTube/HTML resolution is blocked or SABR-only.
 */
object BackgroundWebCaptureEngine {
    data class CaptureOutcome(
        val succeeded: Boolean,
        val traceLines: List<String>
    )

    private class CaptureSession(
        val id: Long,
        val clipId: String,
        val videoId: String,
        val targetUrl: String
    ) {
        val trace: MutableList<String> = Collections.synchronizedList(mutableListOf())
        val completion = CompletableDeferred<Boolean>()
        val capturedPoToken = AtomicReference<String?>(null)
        val capturedRequestUa = AtomicReference<String?>(YouTubeFeedService.MOBILE_USER_AGENT)
        val capturedReferer = AtomicReference<String?>("https://m.youtube.com/")
        val bestProgScore = AtomicInteger(-1)
        val bestAdaptiveVideoScore = AtomicInteger(-1)
        val bestAdaptiveAudioScore = AtomicInteger(-1)
        val hasProgressive = AtomicBoolean(false)
        val hasAdaptiveVideo = AtomicBoolean(false)
        val hasAdaptiveAudio = AtomicBoolean(false)
        val hasUsablePlayerJson = AtomicBoolean(false)
        val contextSynced = AtomicBoolean(false)
        val earlyFinishScheduled = AtomicBoolean(false)
        val jsonOnlyFinishScheduled = AtomicBoolean(false)
        val pendingFinishRunnable = AtomicReference<Runnable?>(null)
    }

    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }
    private val appContextRef = AtomicReference<Context?>(null)
    private val webViewRef = AtomicReference<WebView?>(null)
    private val hostAttached = AtomicBoolean(false)
    private val captureMutex = Mutex()
    private val sessionSeq = AtomicLong(0L)

    @Volatile
    private var activeSession: CaptureSession? = null

    fun isAvailable(): Boolean = hostAttached.get() && webViewRef.get() != null

    fun ensureInitialized(context: Context): Boolean {
        val appCtx = context.applicationContext
        appContextRef.set(appCtx)
        if (hostAttached.get() && webViewRef.get() != null) return true
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return createAndAttachWebView(appCtx) != null
        }
        val latch = CountDownLatch(1)
        var ok = false
        mainHandler.post {
            ok = createAndAttachWebView(appCtx) != null
            latch.countDown()
        }
        runCatching { latch.await(2500L, TimeUnit.MILLISECONDS) }
        return ok || (hostAttached.get() && webViewRef.get() != null)
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun createAndAttachWebView(context: Context): WebView? {
        val appCtx = context.applicationContext
        appContextRef.set(appCtx)
        return runCatching {
            val existing = webViewRef.get()
            if (existing != null && hostAttached.get()) {
                (existing.parent as? ViewGroup)?.removeView(existing)
                return existing
            }
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(1, 1)
                val cookieManager = CookieManager.getInstance()
                cookieManager.setAcceptCookie(true)
                cookieManager.setAcceptThirdPartyCookies(this, true)
                ensureYouTubeConsentCookies(cookieManager)

                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    @Suppress("DEPRECATION")
                    databaseEnabled = true
                    mediaPlaybackRequiresUserGesture = false
                    cacheMode = WebSettings.LOAD_DEFAULT
                    userAgentString = YouTubeFeedService.MOBILE_USER_AGENT
                    setSupportMultipleWindows(false)
                    mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                }

                webChromeClient = object : WebChromeClient() {
                    override fun getDefaultVideoPoster(): Bitmap {
                        return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
                    }
                }

                addJavascriptInterface(
                    object {
                        @JavascriptInterface
                        fun onMediaPlay(verifiedSrc: String?) {
                            val session = activeSession ?: return
                            if (!verifiedSrc.isNullOrBlank()) {
                                processObservedUrl(session, verifiedSrc, null)
                            }
                        }

                        @JavascriptInterface
                        fun onStreamReady(verifiedSrc: String?) {
                            val session = activeSession ?: return
                            if (!verifiedSrc.isNullOrBlank()) {
                                processObservedUrl(session, verifiedSrc, null)
                            }
                        }

                        @JavascriptInterface
                        fun onNetworkUrl(url: String?) {
                            val session = activeSession ?: return
                            processObservedUrl(session, url, null)
                        }

                        @JavascriptInterface
                        fun onPoTokenCaptured(pot: String?) {
                            val session = activeSession ?: return
                            val clean = pot?.trim()?.takeIf { it.length >= 16 } ?: return
                            val changed = session.capturedPoToken.getAndSet(clean) != clean
                            if (!changed) return
                            val ctx = appContextRef.get() ?: return
                            mainHandler.post {
                                if (activeSession?.id != session.id) return@post
                                val cookies = collectYouTubeCookies(session.targetUrl)
                                val effUa = session.capturedRequestUa.get() ?: YouTubeFeedService.MOBILE_USER_AGENT
                                val effRef = session.capturedReferer.get()
                                AppCache.registerWebPlayerContext(
                                    context = ctx,
                                    clipId = session.clipId,
                                    youtubeVideoId = session.videoId,
                                    poToken = clean,
                                    userAgent = effUa,
                                    cookieHeader = cookies,
                                    refererUrl = effRef
                                )
                                AppCache.recordWebCaptureEvent(
                                    clipId = session.clipId,
                                    youtubeVideoId = session.videoId,
                                    event = "BgWebView captured PO token (${clean.length} chars)"
                                )
                                session.trace += "BgWebView: captured PO token (${clean.length} chars)"
                                maybeScheduleEarlyFinish(session)
                            }
                        }

                        @JavascriptInterface
                        fun onPlayerResponseJson(jsonStr: String?, playerJsPath: String?) {
                            val session = activeSession ?: return
                            if (jsonStr.isNullOrBlank()) return
                            val ctx = appContextRef.get() ?: return
                            val usable = playerResponseJsonHasDirectOrCipherFormats(jsonStr)
                            mainHandler.post {
                                if (activeSession?.id != session.id) return@post
                                AppCache.registerWebPlayerResponse(
                                    context = ctx,
                                    clipId = session.clipId,
                                    youtubeVideoId = session.videoId,
                                    playerResponseJson = jsonStr,
                                    playerJsPath = playerJsPath?.takeIf { it.isNotBlank() },
                                    poToken = session.capturedPoToken.get(),
                                    userAgent = session.capturedRequestUa.get() ?: YouTubeFeedService.MOBILE_USER_AGENT,
                                    cookieHeader = collectYouTubeCookies(session.targetUrl),
                                    refererUrl = session.capturedReferer.get()
                                )
                                session.trace += "BgWebView: captured playerResponse (${jsonStr.length / 1024} KB, usableFormats=$usable)"
                                if (usable) {
                                    session.hasUsablePlayerJson.set(true)
                                }
                                maybeScheduleEarlyFinish(session)
                            }
                        }
                    },
                    "AndroidPlaybackBridge"
                )

                webViewClient = object : WebViewClient() {
                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                        super.onPageStarted(view, url, favicon)
                        val session = activeSession ?: return
                        if (!url.isNullOrBlank() && !url.startsWith("about:") && !url.startsWith("data:")) {
                            session.capturedReferer.set(url)
                        }
                        if (isBackgroundWebCaptureUrlTarget(url, session.videoId)) {
                            view?.evaluateJavascript(buildCaptureAndMuteJs(session.videoId), null)
                        }
                    }

                    override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                        super.doUpdateVisitedHistory(view, url, isReload)
                        val session = activeSession ?: return
                        if (!url.isNullOrBlank() && !url.startsWith("about:") && !url.startsWith("data:")) {
                            session.capturedReferer.set(url)
                        }
                        if (isBackgroundWebCaptureUrlTarget(url, session.videoId)) {
                            view?.evaluateJavascript(buildCaptureAndMuteJs(session.videoId), null)
                        }
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        val session = activeSession ?: return
                        if (!url.isNullOrBlank() && !url.startsWith("about:") && !url.startsWith("data:")) {
                            session.capturedReferer.set(url)
                        }
                        if (isBackgroundWebCaptureUrlTarget(url, session.videoId)) {
                            view?.evaluateJavascript(buildCaptureAndMuteJs(session.videoId), null)
                            view?.evaluateJavascript(AUTO_CONSENT_AND_PLAY_JS, null)
                        }
                    }

                    override fun onLoadResource(view: WebView?, url: String?) {
                        super.onLoadResource(view, url)
                        val session = activeSession ?: return
                        processObservedUrl(session, url, null)
                    }

                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): WebResourceResponse? {
                        val session = activeSession
                        if (session != null) {
                            request?.url?.toString()?.let { raw ->
                                processObservedUrl(session, raw, request.requestHeaders)
                            }
                        }
                        return super.shouldInterceptRequest(view, request)
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?
                    ) {
                        val session = activeSession ?: return
                        if (request?.isForMainFrame == true &&
                            isBackgroundWebCaptureUrlTarget(request.url?.toString(), session.videoId)
                        ) {
                            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) error?.errorCode ?: -1 else -1
                            session.trace += "BgWebView: main frame error ($code)"
                        }
                    }

                    override fun onReceivedHttpError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        errorResponse: WebResourceResponse?
                    ) {
                        val session = activeSession ?: return
                        val code = errorResponse?.statusCode ?: 0
                        if (request?.isForMainFrame == true && code >= 400 &&
                            isBackgroundWebCaptureUrlTarget(request.url?.toString(), session.videoId)
                        ) {
                            session.trace += "BgWebView: main frame HTTP $code"
                        }
                    }

                    override fun onRenderProcessGone(
                        view: WebView?,
                        detail: RenderProcessGoneDetail?
                    ): Boolean {
                        val crashTag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && detail != null) {
                            "crash=${detail.didCrash()}"
                        } else {
                            "gone"
                        }
                        activeSession?.let { s ->
                            s.trace += "BgWebView: renderProcessGone($crashTag)"
                            s.completion.complete(false)
                        }
                        val current = webViewRef.get()
                        if (view == null || current === view) {
                            webViewRef.set(null)
                            hostAttached.set(false)
                        }
                        runCatching {
                            view?.stopLoading()
                            (view?.parent as? ViewGroup)?.removeView(view)
                            view?.removeAllViews()
                            view?.destroy()
                        }
                        return true
                    }
                }

                webViewRef.set(this)
                hostAttached.set(true)
            }
        }.getOrNull()
    }

    fun detachWebView(webView: WebView?) {
        val current = webViewRef.get()
        if (webView == null || current === webView) {
            webViewRef.set(null)
            hostAttached.set(false)
            activeSession?.completion?.complete(false)
        }
        runCatching {
            webView?.removeJavascriptInterface("AndroidPlaybackBridge")
            webView?.webChromeClient = null
            webView?.stopLoading()
            webView?.onPause()
            (webView?.parent as? ViewGroup)?.removeView(webView)
            webView?.removeAllViews()
            webView?.destroy()
        }
    }

    suspend fun captureStreamForVideo(
        context: Context,
        clipId: String,
        videoId: String,
        timeoutMs: Long = 18_000L
    ): CaptureOutcome = captureMutex.withLock {
        val appCtx = context.applicationContext
        appContextRef.set(appCtx)

        if (!ensureInitialized(appCtx)) {
            return CaptureOutcome(
                succeeded = false,
                traceLines = listOf("BgWebView: WebView host not attached; cannot run silent fallback")
            )
        }
        val webView = webViewRef.get() ?: return CaptureOutcome(
            succeeded = false,
            traceLines = listOf("BgWebView: WebView instance unavailable")
        )

        val targetUrl = "https://m.youtube.com/watch?v=$videoId"
        val session = CaptureSession(
            id = sessionSeq.incrementAndGet(),
            clipId = clipId,
            videoId = videoId,
            targetUrl = targetUrl
        )
        session.trace += "BgWebView: loading $targetUrl silently (muted)"
        activeSession = session

        try {
            mainHandler.post {
                if (activeSession?.id != session.id) return@post
                runCatching {
                    val cm = CookieManager.getInstance()
                    cm.setAcceptCookie(true)
                    cm.setAcceptThirdPartyCookies(webView, true)
                    ensureYouTubeConsentCookies(cm)
                    cm.flush()
                }
                webView.onResume()
                webView.loadUrl(targetUrl)
            }

            val completedInTime = withTimeoutOrNull(timeoutMs) {
                session.completion.await()
            } ?: false

            val hasResult = session.hasProgressive.get() ||
                (session.hasAdaptiveVideo.get() && session.hasAdaptiveAudio.get()) ||
                session.hasUsablePlayerJson.get()

            session.trace += if (hasResult) {
                "BgWebView: capture finished (early=$completedInTime, prog=${session.hasProgressive.get()}, " +
                    "adaptV=${session.hasAdaptiveVideo.get()}, adaptA=${session.hasAdaptiveAudio.get()}, " +
                    "json=${session.hasUsablePlayerJson.get()}, pot=${!session.capturedPoToken.get().isNullOrBlank()})"
            } else {
                "BgWebView: timed out after ${timeoutMs}ms without direct/adaptive capture " +
                    "(pot=${!session.capturedPoToken.get().isNullOrBlank()})"
            }

            return CaptureOutcome(
                succeeded = hasResult,
                traceLines = synchronized(session.trace) { session.trace.toList() }
            )
        } finally {
            withContext(NonCancellable) {
                session.pendingFinishRunnable.getAndSet(null)?.let { mainHandler.removeCallbacks(it) }
                if (activeSession?.id == session.id) {
                    activeSession = null
                }
                val unloadLatch = CountDownLatch(1)
                mainHandler.post {
                    runCatching {
                        webView.stopLoading()
                        webView.loadUrl("about:blank")
                    }
                    unloadLatch.countDown()
                }
                if (Looper.myLooper() != Looper.getMainLooper()) {
                    runCatching { unloadLatch.await(500L, TimeUnit.MILLISECONDS) }
                }
            }
        }
    }

    private fun ensureYouTubeConsentCookies(cookieManager: CookieManager) {
        listOf(
            "https://www.youtube.com",
            "https://m.youtube.com",
            "https://youtube.com",
            "https://consent.youtube.com",
            "https://consent.google.com",
            "https://www.youtube-nocookie.com"
        ).forEach { domain ->
            cookieManager.setCookie(domain, "CONSENT=YES+cb.20210328-17-p0.en+FX+999; path=/")
            cookieManager.setCookie(domain, "SOCS=CAI; path=/")
        }
    }

    private fun collectYouTubeCookies(fallbackUrl: String? = null): String? {
        return runCatching {
            val cookieManager = CookieManager.getInstance()
            cookieManager.flush()
            listOfNotNull(
                cookieManager.getCookie("https://www.youtube.com"),
                cookieManager.getCookie("https://m.youtube.com"),
                cookieManager.getCookie("https://youtube.com"),
                fallbackUrl?.let { cookieManager.getCookie(it) }
            ).filter { it.isNotBlank() }.distinct().joinToString("; ").ifBlank { null }
        }.getOrNull()
    }

    private fun maybeScheduleEarlyFinish(session: CaptureSession) {
        if (activeSession?.id != session.id || session.completion.isCompleted) return
        val hasStreamReady = session.hasProgressive.get() ||
            (session.hasAdaptiveVideo.get() && session.hasAdaptiveAudio.get())
        if (hasStreamReady) {
            if (session.earlyFinishScheduled.compareAndSet(false, true)) {
                session.pendingFinishRunnable.getAndSet(null)?.let { mainHandler.removeCallbacks(it) }
                val delayMs = if (session.hasProgressive.get()) 600L else 750L
                val r = Runnable {
                    if (activeSession?.id == session.id) {
                        session.completion.complete(true)
                    }
                }
                session.pendingFinishRunnable.set(r)
                mainHandler.postDelayed(r, delayMs)
            }
            return
        }
        if (session.hasUsablePlayerJson.get() &&
            session.jsonOnlyFinishScheduled.compareAndSet(false, true)
        ) {
            val r = Runnable {
                if (activeSession?.id == session.id) {
                    session.completion.complete(true)
                }
            }
            session.pendingFinishRunnable.set(r)
            mainHandler.postDelayed(r, 1800L)
        }
    }

    private fun processObservedUrl(
        session: CaptureSession,
        rawUrl: String?,
        requestHeaders: Map<String, String>?
    ) {
        if (rawUrl.isNullOrBlank() || activeSession?.id != session.id) return
        val ctx = appContextRef.get() ?: return

        val foundPot = extractPoTokenFromUrl(rawUrl)
        var potUpdated = false
        if (!foundPot.isNullOrBlank() && session.capturedPoToken.get() != foundPot) {
            session.capturedPoToken.set(foundPot)
            potUpdated = true
        }
        requestHeaders?.forEach { (k, v) ->
            if (k.equals("User-Agent", ignoreCase = true) && v.isNotBlank()) {
                session.capturedRequestUa.set(v)
            } else if (k.equals("Referer", ignoreCase = true) && v.isNotBlank()) {
                session.capturedReferer.set(v)
            }
        }

        val lower = rawUrl.lowercase()
        val isVideoPlayback = lower.contains("googlevideo.com") || lower.contains("/videoplayback")
        val effPot = foundPot ?: session.capturedPoToken.get()
        val effUa = session.capturedRequestUa.get() ?: YouTubeFeedService.MOBILE_USER_AGENT
        val effRef = session.capturedReferer.get()

        if (potUpdated || (isVideoPlayback && session.contextSynced.compareAndSet(false, true))) {
            mainHandler.post {
                if (activeSession?.id != session.id) return@post
                val cookies = collectYouTubeCookies(rawUrl)
                AppCache.registerWebPlayerContext(
                    context = ctx,
                    clipId = session.clipId,
                    youtubeVideoId = session.videoId,
                    poToken = effPot,
                    userAgent = effUa,
                    cookieHeader = cookies,
                    refererUrl = effRef
                )
                if (potUpdated) {
                    AppCache.recordWebCaptureEvent(
                        clipId = session.clipId,
                        youtubeVideoId = session.videoId,
                        event = "BgWebView captured PO token (${effPot?.length ?: 0} chars)"
                    )
                }
            }
        }

        val candidate = classifyCapturedStreamCandidate(rawUrl) ?: return
        val urlWithPot = appendPoTokenIfMissing(candidate.cleanUrl, candidate.poToken ?: effPot)

        mainHandler.post {
            if (activeSession?.id != session.id) return@post
            val cookies = collectYouTubeCookies(urlWithPot)
            when (candidate.kind) {
                CapturedStreamKind.PROGRESSIVE_VIDEO -> {
                    val prevScore = session.bestProgScore.get()
                    if (candidate.qualityScore > prevScore &&
                        session.bestProgScore.compareAndSet(prevScore, candidate.qualityScore)
                    ) {
                        AppCache.registerClipStream(
                            context = ctx,
                            clipId = session.clipId,
                            streamUrl = urlWithPot,
                            youtubeVideoId = session.videoId,
                            userAgent = effUa,
                            cookieHeader = cookies,
                            refererUrl = effRef,
                            poToken = candidate.poToken ?: effPot,
                            fromWebPlayer = true
                        )
                        AppCache.recordWebCaptureEvent(
                            clipId = session.clipId,
                            youtubeVideoId = session.videoId,
                            event = "BgWebView captured progressive (itag=${candidate.itag ?: "?"}, ump=${candidate.hasUmpParam})"
                        )
                        session.trace += "BgWebView: captured progressive itag=${candidate.itag ?: "?"}"
                        session.hasProgressive.set(true)
                        maybeScheduleEarlyFinish(session)
                    }
                }
                CapturedStreamKind.ADAPTIVE_MP4_VIDEO,
                CapturedStreamKind.ADAPTIVE_WEBM_VIDEO -> {
                    val isWebm = candidate.kind == CapturedStreamKind.ADAPTIVE_WEBM_VIDEO
                    val rank = (if (!isWebm) 10_000 else 0) + candidate.qualityScore
                    val prev = session.bestAdaptiveVideoScore.get()
                    if (rank > prev && session.bestAdaptiveVideoScore.compareAndSet(prev, rank)) {
                        AppCache.registerAdaptiveWebStreams(
                            context = ctx,
                            clipId = session.clipId,
                            youtubeVideoId = session.videoId,
                            videoUrl = urlWithPot,
                            videoIsWebm = isWebm,
                            poToken = candidate.poToken ?: effPot,
                            userAgent = effUa,
                            cookieHeader = cookies,
                            refererUrl = effRef
                        )
                        AppCache.recordWebCaptureEvent(
                            clipId = session.clipId,
                            youtubeVideoId = session.videoId,
                            event = "BgWebView captured adaptive video (itag=${candidate.itag ?: "?"}, webm=$isWebm, ump=${candidate.hasUmpParam})"
                        )
                        session.trace += "BgWebView: captured adaptive video itag=${candidate.itag ?: "?"}"
                        session.hasAdaptiveVideo.set(true)
                        maybeScheduleEarlyFinish(session)
                    } else if (!(candidate.poToken ?: effPot).isNullOrBlank()) {
                        AppCache.registerAdaptiveWebStreams(
                            context = ctx,
                            clipId = session.clipId,
                            youtubeVideoId = session.videoId,
                            poToken = candidate.poToken ?: effPot,
                            userAgent = effUa,
                            cookieHeader = cookies,
                            refererUrl = effRef
                        )
                    }
                }
                CapturedStreamKind.ADAPTIVE_MP4_AUDIO,
                CapturedStreamKind.ADAPTIVE_WEBM_AUDIO -> {
                    val isWebm = candidate.kind == CapturedStreamKind.ADAPTIVE_WEBM_AUDIO
                    val rank = (if (!isWebm) 10_000 else 0) + candidate.qualityScore
                    val prev = session.bestAdaptiveAudioScore.get()
                    if (rank > prev && session.bestAdaptiveAudioScore.compareAndSet(prev, rank)) {
                        AppCache.registerAdaptiveWebStreams(
                            context = ctx,
                            clipId = session.clipId,
                            youtubeVideoId = session.videoId,
                            audioUrl = urlWithPot,
                            audioIsWebm = isWebm,
                            poToken = candidate.poToken ?: effPot,
                            userAgent = effUa,
                            cookieHeader = cookies,
                            refererUrl = effRef
                        )
                        AppCache.recordWebCaptureEvent(
                            clipId = session.clipId,
                            youtubeVideoId = session.videoId,
                            event = "BgWebView captured adaptive audio (itag=${candidate.itag ?: "?"}, webm=$isWebm, ump=${candidate.hasUmpParam})"
                        )
                        session.trace += "BgWebView: captured adaptive audio itag=${candidate.itag ?: "?"}"
                        session.hasAdaptiveAudio.set(true)
                        maybeScheduleEarlyFinish(session)
                    } else if (!(candidate.poToken ?: effPot).isNullOrBlank()) {
                        AppCache.registerAdaptiveWebStreams(
                            context = ctx,
                            clipId = session.clipId,
                            youtubeVideoId = session.videoId,
                            poToken = candidate.poToken ?: effPot,
                            userAgent = effUa,
                            cookieHeader = cookies,
                            refererUrl = effRef
                        )
                    }
                }
            }
        }
    }

    private fun buildCaptureAndMuteJs(videoId: String): String {
        val expectedVidJs = JSONObject.quote(videoId)
        return """
            (function() {
              var expectedVideoId = $expectedVidJs;
              function forceMuteAll() {
                try {
                  var media = document.querySelectorAll('video, audio');
                  for (var i = 0; i < media.length; i++) {
                    var m = media[i];
                    if (!m.muted) m.muted = true;
                    if (m.volume !== 0) m.volume = 0;
                  }
                } catch (e) {}
              }
              if (!window.__offlineBgMuteHooked) {
                window.__offlineBgMuteHooked = true;
                try {
                  var origPlay = HTMLMediaElement.prototype.play;
                  HTMLMediaElement.prototype.play = function() {
                    try { this.muted = true; this.volume = 0; } catch (e) {}
                    return origPlay.apply(this, arguments);
                  };
                } catch (e) {}
                try {
                  if (typeof window.Audio === 'function') {
                    var OrigAudio = window.Audio;
                    window.Audio = function(src) {
                      var a = new OrigAudio(src);
                      try { a.muted = true; a.volume = 0; } catch (e) {}
                      return a;
                    };
                  }
                } catch (e) {}
                ['loadstart', 'loadedmetadata', 'canplay', 'play', 'playing', 'volumechange'].forEach(function(evtName) {
                  document.addEventListener(evtName, function(ev) {
                    try {
                      var t = ev.target;
                      if (t && (t.tagName === 'VIDEO' || t.tagName === 'AUDIO')) {
                        t.muted = true;
                        t.volume = 0;
                      }
                    } catch (e) {}
                    forceMuteAll();
                  }, true);
                });
              }
              forceMuteAll();

              if (window.__offlineBgHooked && window.__offlineBgExpectedVid === expectedVideoId) {
                if (typeof window.__offlineBgScan === 'function') window.__offlineBgScan();
                return;
              }
              window.__offlineBgHooked = true;
              window.__offlineBgExpectedVid = expectedVideoId;
              var reportedUrls = {};
              var lastPrSignature = '';
              var lastReportedPot = '';
              function reportUrl(u) {
                try {
                  if (!u || typeof u !== 'string') return;
                  if (u.indexOf('http') !== 0) return;
                  if (reportedUrls[u]) return;
                  reportedUrls[u] = true;
                  AndroidPlaybackBridge.onNetworkUrl(u);
                } catch (e) {}
              }
              function reportPoToken(p) {
                try {
                  if (!p || typeof p !== 'string') return;
                  var clean = p.trim();
                  if (clean.length < 16 || clean === lastReportedPot) return;
                  lastReportedPot = clean;
                  AndroidPlaybackBridge.onPoTokenCaptured(clean);
                } catch (e) {}
              }
              function extractPoTokenFromBody(body) {
                try {
                  if (!body) return;
                  var text = '';
                  if (typeof body === 'string') {
                    text = body;
                  } else if (typeof ArrayBuffer !== 'undefined' && typeof TextDecoder !== 'undefined' && (body instanceof ArrayBuffer || ArrayBuffer.isView(body))) {
                    text = new TextDecoder('utf-8').decode(body);
                  }
                  if (!text) return;
                  var m = text.match(/"(?:poToken|pot)"\s*:\s*"([^"]{24,})"/);
                  if (m && m[1]) reportPoToken(m[1]);
                } catch (e) {}
              }
              function getPlayerJsUrl() {
                try {
                  if (window.ytcfg && typeof window.ytcfg.get === 'function') {
                    var u1 = window.ytcfg.get('PLAYER_JS_URL');
                    if (u1) return String(u1).replace(/\\\//g, '/');
                  }
                  if (window.ytcfg && window.ytcfg.data_ && window.ytcfg.data_.PLAYER_JS_URL) {
                    return String(window.ytcfg.data_.PLAYER_JS_URL).replace(/\\\//g, '/');
                  }
                  var scripts = document.querySelectorAll('script[src*="/s/player/"]');
                  if (scripts && scripts.length > 0) {
                    return (scripts[0].getAttribute('src') || '').replace(/\\\//g, '/');
                  }
                  var baseScripts = document.querySelectorAll('script[src*="base.js"]');
                  if (baseScripts && baseScripts.length > 0) {
                    return (baseScripts[0].getAttribute('src') || '').replace(/\\\//g, '/');
                  }
                } catch (e) {}
                return '';
              }
              function emitPlayerResponse(pr) {
                try {
                  if (!pr || !pr.streamingData) return;
                  var vd = pr.videoDetails || {};
                  if (expectedVideoId && vd.videoId && vd.videoId !== expectedVideoId) return;
                  if (pr.serviceIntegrityDimensions && pr.serviceIntegrityDimensions.poToken) {
                    reportPoToken(String(pr.serviceIntegrityDimensions.poToken));
                  }
                  scanStreamingData(pr.streamingData);
                  var sd = pr.streamingData;
                  var fmtLen = (sd.formats && sd.formats.length) ? sd.formats.length : 0;
                  var adLen = (sd.adaptiveFormats && sd.adaptiveFormats.length) ? sd.adaptiveFormats.length : 0;
                  if (fmtLen === 0 && adLen === 0) return;
                  var pjs = getPlayerJsUrl();
                  var sigKey = (vd.videoId || '') + '_' + fmtLen + '_' + adLen + '_' + pjs;
                  if (sigKey === lastPrSignature) return;
                  lastPrSignature = sigKey;
                  var payload = JSON.stringify({ videoDetails: vd, streamingData: sd });
                  AndroidPlaybackBridge.onPlayerResponseJson(payload, pjs);
                } catch (e) {}
              }
              function scanStreamingData(sd) {
                if (!sd) return;
                try {
                  var lists = [sd.formats, sd.adaptiveFormats];
                  for (var i = 0; i < lists.length; i++) {
                    var arr = lists[i];
                    if (!arr || !arr.length) continue;
                    for (var j = 0; j < arr.length; j++) {
                      var f = arr[j];
                      if (f && typeof f.url === 'string' && f.url.indexOf('http') === 0) {
                        reportUrl(f.url);
                      }
                    }
                  }
                } catch (e) {}
              }
              function readVideoSrc(v) {
                if (!v) return '';
                var s = v.currentSrc || v.src || '';
                if (!s) {
                  var se = v.querySelector('source');
                  if (se) s = se.src || '';
                }
                return s || '';
              }
              function isAdShowing() {
                try {
                  return !!document.querySelector('.ad-showing, .ytp-ad-player-overlay, .ytm-ad-overlay');
                } catch (e) { return false; }
              }
              function nudgeMutedPlay() {
                try {
                  forceMuteAll();
                  var skipBtn = document.querySelector('.ytp-ad-skip-button, .ytp-ad-skip-button-modern, .ytp-skip-ad-button');
                  if (skipBtn) skipBtn.click();
                  var videos = document.querySelectorAll('video');
                  for (var i = 0; i < videos.length; i++) {
                    var v = videos[i];
                    v.muted = true;
                    v.volume = 0;
                    if (v.paused && !v.ended) {
                      var p = v.play();
                      if (p && typeof p.catch === 'function') p.catch(function(){});
                    }
                  }
                  var playBtn = document.querySelector('.ytp-large-play-button, button[aria-label="Play"], .player-controls-content button[aria-label*="Play"]');
                  if (playBtn) playBtn.click();
                } catch (e) {}
              }
              window.__offlineBgScan = function() {
                try {
                  forceMuteAll();
                  if (window.performance && typeof window.performance.getEntriesByType === 'function') {
                    var entries = window.performance.getEntriesByType('resource');
                    for (var i = 0; i < entries.length; i++) {
                      var name = entries[i] && entries[i].name;
                      if (name && (name.indexOf('googlevideo.com') !== -1 || name.indexOf('/videoplayback') !== -1 || name.indexOf('.mp4') !== -1)) {
                        reportUrl(name);
                      }
                    }
                  }
                  if (window.ytInitialPlayerResponse && window.ytInitialPlayerResponse.streamingData) {
                    emitPlayerResponse(window.ytInitialPlayerResponse);
                  }
                  if (window.ytplayer && window.ytplayer.config && window.ytplayer.config.args && window.ytplayer.config.args.raw_player_response) {
                    emitPlayerResponse(window.ytplayer.config.args.raw_player_response);
                  }
                  var mp = document.getElementById('movie_player');
                  if (mp && typeof mp.getPlayerResponse === 'function') {
                    var pr = mp.getPlayerResponse();
                    if (pr && pr.streamingData) emitPlayerResponse(pr);
                  }
                  if (!isAdShowing()) {
                    var v = document.querySelector('video');
                    if (v && !v.error) {
                      var s = readVideoSrc(v);
                      if (s && s.indexOf('http') === 0) reportUrl(s);
                    }
                  }
                } catch (e) {}
              };
              if (typeof window.fetch === 'function' && !window.__offlineBgFetchHooked) {
                window.__offlineBgFetchHooked = true;
                var origFetch = window.fetch;
                window.fetch = function(input, init) {
                  try {
                    var u = (typeof input === 'string') ? input : (input && input.url);
                    if (u && (u.indexOf('googlevideo.com') !== -1 || u.indexOf('/videoplayback') !== -1)) {
                      reportUrl(u);
                    }
                    if (init && init.body) {
                      extractPoTokenFromBody(init.body);
                    } else if (input && typeof input === 'object') {
                      if (typeof input.body === 'string') {
                        extractPoTokenFromBody(input.body);
                      } else if (typeof input.clone === 'function' && (!u || u.indexOf('youtube') !== -1)) {
                        input.clone().text().then(extractPoTokenFromBody).catch(function(){});
                      }
                    }
                  } catch (e) {}
                  return origFetch.apply(this, arguments).then(function(resp) {
                    try {
                      var ru = resp && resp.url ? resp.url : '';
                      if (ru.indexOf('/youtubei/v1/player') !== -1 && resp.clone) {
                        resp.clone().json().then(function(j) {
                          if (j && j.streamingData) emitPlayerResponse(j);
                        }).catch(function(){});
                      } else if (ru.indexOf('/youtubei/v1/att/') !== -1 && resp.clone) {
                        resp.clone().text().then(extractPoTokenFromBody).catch(function(){});
                      }
                    } catch (e) {}
                    return resp;
                  });
                };
              }
              if (window.XMLHttpRequest && !window.__offlineBgXhrHooked) {
                window.__offlineBgXhrHooked = true;
                var origOpen = window.XMLHttpRequest.prototype.open;
                var origSend = window.XMLHttpRequest.prototype.send;
                window.XMLHttpRequest.prototype.open = function(method, url) {
                  try {
                    this.__offlineBgUrl = (typeof url === 'string') ? url : '';
                    if (typeof url === 'string' && (url.indexOf('googlevideo.com') !== -1 || url.indexOf('/videoplayback') !== -1)) {
                      reportUrl(url);
                    }
                  } catch (e) {}
                  return origOpen.apply(this, arguments);
                };
                window.XMLHttpRequest.prototype.send = function(body) {
                  try {
                    var xhr = this;
                    if (body) extractPoTokenFromBody(body);
                    if (xhr.__offlineBgUrl && !xhr.__offlineBgLoadBound) {
                      if (xhr.__offlineBgUrl.indexOf('/youtubei/v1/player') !== -1) {
                        xhr.__offlineBgLoadBound = true;
                        xhr.addEventListener('load', function() {
                          try {
                            if (xhr.responseText) {
                              var j = JSON.parse(xhr.responseText);
                              if (j && j.streamingData) emitPlayerResponse(j);
                            }
                          } catch (e) {}
                        });
                      } else if (xhr.__offlineBgUrl.indexOf('/youtubei/v1/att/') !== -1) {
                        xhr.__offlineBgLoadBound = true;
                        xhr.addEventListener('load', function() {
                          try {
                            if (xhr.responseText) extractPoTokenFromBody(xhr.responseText);
                          } catch (e) {}
                        });
                      }
                    }
                  } catch (e) {}
                  return origSend.apply(this, arguments);
                };
              }
              document.addEventListener('play', function(ev) {
                try {
                  forceMuteAll();
                  var v = ev.target;
                  window.__offlineBgScan();
                  if (!isAdShowing()) {
                    AndroidPlaybackBridge.onMediaPlay(v && v.tagName === 'VIDEO' && !v.error ? readVideoSrc(v) : '');
                  }
                } catch (e) {}
              }, true);
              ['playing', 'canplay', 'loadeddata', 'progress'].forEach(function(evtName) {
                document.addEventListener(evtName, function(ev) {
                  try {
                    forceMuteAll();
                    var v = ev.target;
                    if (v && v.tagName === 'VIDEO' && !v.error && v.readyState >= 1) {
                      window.__offlineBgScan();
                      if (!isAdShowing()) {
                        AndroidPlaybackBridge.onStreamReady(readVideoSrc(v));
                      }
                    }
                  } catch (e) {}
                }, true);
              });
              window.__offlineBgScan();
              nudgeMutedPlay();
              if (!window.__offlineBgMuteTimer) {
                window.__offlineBgMuteTimer = setInterval(forceMuteAll, 150);
              }
              if (!window.__offlineBgPollTimer) {
                window.__offlineBgPollTimer = setInterval(function() {
                  window.__offlineBgScan();
                  nudgeMutedPlay();
                }, 900);
              }
            })();
        """.trimIndent()
    }

    private const val AUTO_CONSENT_AND_PLAY_JS = """
        (function() {
          try {
            var btns = document.querySelectorAll('button, input[type="submit"], a[role="button"]');
            for (var i = 0; i < btns.length; i++) {
              var txt = (btns[i].innerText || btns[i].value || btns[i].getAttribute('aria-label') || '').toLowerCase().trim();
              if (txt === 'accept all' || txt === 'i agree' || txt === 'reject all' || txt.indexOf('accept all') !== -1 || txt.indexOf('i agree') !== -1) {
                btns[i].click();
                break;
              }
            }
            var consentForm = document.querySelector('form[action*="consent"]');
            if (consentForm) {
              var submitBtn = consentForm.querySelector('button, input[type="submit"]');
              if (submitBtn) submitBtn.click();
            }
          } catch (e) {}
        })();
    """
}
