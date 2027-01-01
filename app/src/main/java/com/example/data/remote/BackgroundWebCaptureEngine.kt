package com.example.data.remote

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.ConsoleMessage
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
import com.example.data.media.AppErrorCategory
import com.example.data.media.AppErrorLogger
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

internal fun shouldBlockBackgroundWebNavigation(url: String?): Boolean {
    val clean = url?.trim()?.lowercase() ?: return false
    if (clean.isBlank()) return false
    if (clean.startsWith("http://") || clean.startsWith("https://") ||
        clean.startsWith("about:") || clean.startsWith("data:") || clean.startsWith("blob:")
    ) {
        return false
    }
    return true
}

internal fun shouldInjectConsentScript(url: String?): Boolean {
    val clean = url?.trim()?.lowercase() ?: return false
    if (!clean.startsWith("http://") && !clean.startsWith("https://")) return false
    return clean.contains("youtube.com") || clean.contains("consent.google.com") ||
        clean.contains("accounts.google.com")
}

internal fun summarizeCaptureUrlForTrace(url: String?): String {
    val clean = url?.trim()?.takeIf { it.isNotBlank() } ?: return "none"
    val schemeEnd = clean.indexOf("://")
    val afterScheme = if (schemeEnd >= 0) clean.substring(schemeEnd + 3) else clean
    val queryIdx = afterScheme.indexOf('?')
    val hashIdx = afterScheme.indexOf('#')
    val endIdx = listOf(queryIdx, hashIdx).filter { it >= 0 }.minOrNull() ?: afterScheme.length
    val hostPath = afterScheme.substring(0, endIdx).take(72)
    return if (queryIdx >= 0 && afterScheme.contains("v=")) {
        val vMatch = Regex("[?&]v=([^&#]+)").find(afterScheme)?.groupValues?.getOrNull(1)
        if (!vMatch.isNullOrBlank()) "$hostPath?v=$vMatch" else hostPath
    } else {
        hostPath
    }
}

internal fun buildBackgroundWebCaptureTargetUrls(videoId: String): List<Pair<String, String>> = listOf(
    "https://m.youtube.com/watch?v=$videoId" to YouTubeFeedService.MOBILE_USER_AGENT,
    "https://www.youtube.com/watch?v=$videoId&bpctr=9999999999&has_verified=1" to YouTubeFeedService.DESKTOP_USER_AGENT
)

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
        val targetUrl: String,
        val skipJsonOnlyEarlyFinish: Boolean = false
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
        val lastNavTrace = AtomicReference<String?>(null)
        val consoleErrorCount = AtomicInteger(0)
        val diagLineCount = AtomicInteger(0)
        val seenDiagKeys: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())
        @Volatile var activePhaseUrl: String = targetUrl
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
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                }

                webChromeClient = object : WebChromeClient() {
                    override fun getDefaultVideoPoster(): Bitmap {
                        return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
                    }

                    override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                        val session = activeSession ?: return super.onConsoleMessage(consoleMessage)
                        if (consoleMessage?.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                            val msg = consoleMessage.message()?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
                            if (msg.isNotBlank() && session.consoleErrorCount.incrementAndGet() <= 3) {
                                session.trace += "BgWebView JS error: ${msg.take(120)}"
                            }
                        }
                        return super.onConsoleMessage(consoleMessage)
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

                        @JavascriptInterface
                        fun onDiagnostics(msg: String?) {
                            val session = activeSession ?: return
                            val clean = msg?.replace(Regex("\\s+"), " ")?.trim()?.take(180) ?: return
                            if (clean.isBlank()) return
                            if (session.seenDiagKeys.add(clean) && session.diagLineCount.incrementAndGet() <= 6) {
                                session.trace += "BgWebView diag: $clean"
                            }
                        }
                    },
                    "AndroidPlaybackBridge"
                )

                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): Boolean {
                        val url = request?.url?.toString()
                        val session = activeSession
                        if (shouldBlockBackgroundWebNavigation(url)) {
                            if (session != null) {
                                val scheme = url?.substringBefore(':').orEmpty().take(16)
                                if (session.seenDiagKeys.add("blocked:$scheme")) {
                                    session.trace += "BgWebView: blocked external redirect ($scheme://)"
                                }
                            }
                            return true
                        }
                        return false
                    }

                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                        super.onPageStarted(view, url, favicon)
                        val session = activeSession ?: return
                        if (!url.isNullOrBlank() && !url.startsWith("about:") && !url.startsWith("data:")) {
                            session.capturedReferer.set(url)
                            val summary = summarizeCaptureUrlForTrace(url)
                            if (session.lastNavTrace.getAndSet("start:$summary") != "start:$summary") {
                                session.trace += "BgWebView: page start ($summary)"
                            }
                        }
                        if (isBackgroundWebCaptureUrlTarget(url, session.videoId)) {
                            view?.evaluateJavascript(buildCaptureAndMuteJs(session.videoId), null)
                        } else if (shouldInjectConsentScript(url)) {
                            view?.evaluateJavascript(AUTO_CONSENT_AND_PLAY_JS, null)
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
                            val summary = summarizeCaptureUrlForTrace(url)
                            if (session.seenDiagKeys.add("fin:$summary")) {
                                session.trace += "BgWebView: page finished ($summary)"
                            }
                        }
                        if (isBackgroundWebCaptureUrlTarget(url, session.videoId)) {
                            view?.evaluateJavascript(buildCaptureAndMuteJs(session.videoId), null)
                            view?.evaluateJavascript(AUTO_CONSENT_AND_PLAY_JS, null)
                        } else if (shouldInjectConsentScript(url)) {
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
        timeoutMs: Long = 24_000L,
        skipJsonOnlyEarlyFinish: Boolean = false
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

        val targets = buildBackgroundWebCaptureTargetUrls(videoId)
        val firstTarget = targets.first()
        val session = CaptureSession(
            id = sessionSeq.incrementAndGet(),
            clipId = clipId,
            videoId = videoId,
            targetUrl = firstTarget.first,
            skipJsonOnlyEarlyFinish = skipJsonOnlyEarlyFinish
        )
        activeSession = session

        fun hasCapturedUsableResult(): Boolean =
            session.hasProgressive.get() ||
                (session.hasAdaptiveVideo.get() && session.hasAdaptiveAudio.get()) ||
                session.hasUsablePlayerJson.get()

        suspend fun runTimeoutProbe(phaseTag: String) {
            val probeDone = CompletableDeferred<String>()
            mainHandler.post {
                val active = activeSession?.id == session.id
                if (!active) {
                    probeDone.complete("")
                    return@post
                }
                runCatching {
                    webView.evaluateJavascript(DIAGNOSTIC_PROBE_JS) { raw ->
                        val cleaned = raw?.trim()?.trim('"')
                            ?.replace("\\\"", "\"")
                            ?.replace("\\\\", "\\")
                            .orEmpty()
                            .take(220)
                        probeDone.complete(cleaned)
                    }
                }.onFailure { err ->
                    AppErrorLogger.recordError(
                        category = AppErrorCategory.DOWNLOAD,
                        title = "Background WebView probe failed",
                        error = err,
                        contextDetails = "Phase: $phaseTag",
                        dedupeKey = "bg_webview_probe_failed"
                    )
                    probeDone.complete("probe-err:${err::class.java.simpleName}")
                }
            }
            val summary = withTimeoutOrNull(1200L) { probeDone.await() }.orEmpty()
            if (summary.isNotBlank() && summary != "null") {
                session.trace += "BgWebView probe[$phaseTag]: $summary"
            }
        }

        try {
            var completedInTime = false
            val perHostBudgets = if (targets.size > 1) {
                val firstBudget = (timeoutMs / 2L).coerceAtLeast(8_000L).coerceAtMost(timeoutMs)
                val restBudget = (timeoutMs - firstBudget).coerceAtLeast(6_000L)
                listOf(firstBudget, restBudget)
            } else {
                listOf(timeoutMs)
            }

            for ((idx, target) in targets.withIndex()) {
                val (url, ua) = target
                val hostLabel = if (url.contains("m.youtube.com", true)) "mobile" else "desktop"
                val budgetMs = perHostBudgets.getOrElse(idx) { 8_000L }
                session.activePhaseUrl = url
                session.capturedRequestUa.set(ua)
                session.trace += if (idx == 0) {
                    "BgWebView: loading $url silently (muted)"
                } else {
                    "BgWebView: switching fallback host to $url ($hostLabel UA)"
                }

                mainHandler.post {
                    if (activeSession?.id != session.id) return@post
                    runCatching {
                        val cm = CookieManager.getInstance()
                        cm.setAcceptCookie(true)
                        cm.setAcceptThirdPartyCookies(webView, true)
                        ensureYouTubeConsentCookies(cm)
                        cm.flush()
                    }
                    runCatching { webView.settings.userAgentString = ua }
                    runCatching { webView.stopLoading() }
                    runCatching { webView.resumeTimers() }
                    runCatching { webView.onResume() }
                    webView.loadUrl(url)
                }

                completedInTime = withTimeoutOrNull(budgetMs) {
                    session.completion.await()
                } ?: false

                if (completedInTime || hasCapturedUsableResult()) {
                    break
                }
                runTimeoutProbe(hostLabel)
                // Re-check in case the probe triggered or a late callback landed while probing
                if (hasCapturedUsableResult()) {
                    break
                }
            }

            val hasResult = hasCapturedUsableResult()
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
                        webView.settings.userAgentString = YouTubeFeedService.MOBILE_USER_AGENT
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
            val existing = cookieManager.getCookie(domain).orEmpty()
            if (!existing.contains("CONSENT=", ignoreCase = true)) {
                cookieManager.setCookie(domain, "CONSENT=YES+cb.20210328-17-p0.en+FX+999; path=/")
            }
            if (!existing.contains("SOCS=", ignoreCase = true)) {
                cookieManager.setCookie(domain, "SOCS=CAI; path=/")
            }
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
        if (!session.skipJsonOnlyEarlyFinish &&
            session.hasUsablePlayerJson.get() &&
            session.jsonOnlyFinishScheduled.compareAndSet(false, true)
        ) {
            val delayMs = if (session.capturedPoToken.get().isNullOrBlank()) 5000L else 1800L
            val r = Runnable {
                if (activeSession?.id == session.id) {
                    session.completion.complete(true)
                }
            }
            session.pendingFinishRunnable.set(r)
            mainHandler.postDelayed(r, delayMs)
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
                  if (!pr) return;
                  var vd = pr.videoDetails || {};
                  if (expectedVideoId && vd.videoId && vd.videoId !== expectedVideoId) return;
                  if (pr.serviceIntegrityDimensions && pr.serviceIntegrityDimensions.poToken) {
                    reportPoToken(String(pr.serviceIntegrityDimensions.poToken));
                  }
                  var ps = pr.playabilityStatus || {};
                  var psStatus = ps.status || '';
                  var psReason = (ps.reason || '').toString().slice(0, 80);
                  if (!pr.streamingData) {
                    if (psStatus || psReason) {
                      AndroidPlaybackBridge.onDiagnostics('pr-no-sd status=' + psStatus + (psReason ? ' reason=' + psReason : ''));
                    }
                    return;
                  }
                  scanStreamingData(pr.streamingData);
                  var sd = pr.streamingData;
                  var fmtLen = (sd.formats && sd.formats.length) ? sd.formats.length : 0;
                  var adLen = (sd.adaptiveFormats && sd.adaptiveFormats.length) ? sd.adaptiveFormats.length : 0;
                  if (fmtLen === 0 && adLen === 0) {
                    AndroidPlaybackBridge.onDiagnostics('pr-empty status=' + psStatus + (psReason ? ' reason=' + psReason : ''));
                    return;
                  }
                  var pjs = getPlayerJsUrl();
                  var sigKey = (vd.videoId || '') + '_' + fmtLen + '_' + adLen + '_' + pjs;
                  if (sigKey === lastPrSignature) return;
                  lastPrSignature = sigKey;
                  var payload = JSON.stringify({ videoDetails: vd, streamingData: sd });
                  AndroidPlaybackBridge.onPlayerResponseJson(payload, pjs);
                } catch (e) {}
              }
              function scanInlineScriptsForPlayerResponse() {
                try {
                  if (window.__offlineBgScriptScannedFor === expectedVideoId) return;
                  var scripts = document.getElementsByTagName('script');
                  var markers = ['ytInitialPlayerResponse = {', 'var ytInitialPlayerResponse={', 'var ytInitialPlayerResponse = {'];
                  for (var i = 0; i < scripts.length; i++) {
                    var txt = scripts[i].textContent || '';
                    if (!txt || txt.indexOf('ytInitialPlayerResponse') === -1) continue;
                    var start = -1;
                    for (var m = 0; m < markers.length; m++) {
                      var idx = txt.indexOf(markers[m]);
                      if (idx !== -1) {
                        start = txt.indexOf('{', idx);
                        break;
                      }
                    }
                    if (start === -1) {
                      var reIdx = txt.indexOf('ytInitialPlayerResponse');
                      var eqIdx = txt.indexOf('=', reIdx);
                      if (eqIdx !== -1 && eqIdx - reIdx < 40) {
                        var brace = txt.indexOf('{', eqIdx);
                        if (brace !== -1 && brace - eqIdx < 16) start = brace;
                      }
                    }
                    if (start === -1) continue;
                    var depth = 0, inStr = false, esc = false, end = -1;
                    for (var k = start; k < txt.length && k - start < 600000; k++) {
                      var ch = txt.charCodeAt(k);
                      if (inStr) {
                        if (esc) esc = false;
                        else if (ch === 92) esc = true;
                        else if (ch === 34) inStr = false;
                      } else {
                        if (ch === 34) inStr = true;
                        else if (ch === 123) depth++;
                        else if (ch === 125) {
                          depth--;
                          if (depth === 0) { end = k + 1; break; }
                        }
                      }
                    }
                    if (end > start) {
                      var parsed = JSON.parse(txt.slice(start, end));
                      if (parsed) {
                        window.__offlineBgScriptScannedFor = expectedVideoId;
                        emitPlayerResponse(parsed);
                        return;
                      }
                    }
                  }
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
                  if (window.ytInitialPlayerResponse) {
                    emitPlayerResponse(window.ytInitialPlayerResponse);
                  } else {
                    scanInlineScriptsForPlayerResponse();
                  }
                  if (window.ytplayer && window.ytplayer.config && window.ytplayer.config.args && window.ytplayer.config.args.raw_player_response) {
                    emitPlayerResponse(window.ytplayer.config.args.raw_player_response);
                  }
                  var mp = document.getElementById('movie_player');
                  if (mp && typeof mp.getPlayerResponse === 'function') {
                    var pr = mp.getPlayerResponse();
                    if (pr) emitPlayerResponse(pr);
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

    private const val DIAGNOSTIC_PROBE_JS = """
        (function() {
          try {
            var pr = window.ytInitialPlayerResponse || null;
            var mp = document.getElementById('movie_player');
            if (!pr && mp && typeof mp.getPlayerResponse === 'function') pr = mp.getPlayerResponse();
            var sd = pr && pr.streamingData;
            var ps = pr && pr.playabilityStatus;
            var v = document.querySelector('video');
            var scripts = document.getElementsByTagName('script').length;
            return 'url=' + (location.hostname + location.pathname) +
              ', title=' + (document.title || '').slice(0, 32) +
              ', hasPr=' + !!pr +
              ', ps=' + (ps && ps.status || 'none') +
              ', fmt=' + (sd && sd.formats ? sd.formats.length : 0) +
              ', adapt=' + (sd && sd.adaptiveFormats ? sd.adaptiveFormats.length : 0) +
              ', vReady=' + (v ? v.readyState : -1) +
              ', vErr=' + (v && v.error ? v.error.code : 0) +
              ', scripts=' + scripts;
          } catch (e) {
            return 'probe-err=' + (e && e.message || e);
          }
        })();
    """

    private const val AUTO_CONSENT_AND_PLAY_JS = """
        (function() {
          try {
            var btns = document.querySelectorAll('button, input[type="submit"], a[role="button"]');
            for (var i = 0; i < btns.length; i++) {
              var txt = (btns[i].innerText || btns[i].value || btns[i].getAttribute('aria-label') || '').toLowerCase().trim();
              if (
                txt === 'accept all' || txt === 'i agree' || txt === 'reject all' ||
                txt.indexOf('accept all') !== -1 || txt.indexOf('i agree') !== -1 ||
                txt.indexOf('i understand and wish to proceed') !== -1 ||
                txt === 'stay on web' || txt === 'continue to youtube' || txt === 'confirm'
              ) {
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
