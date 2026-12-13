package com.example.data.remote

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayInputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock
import java.util.regex.Pattern
import kotlin.concurrent.withLock

internal data class InstrumentedPlayerJs(
    val jsCode: String,
    val sigExpr: String?,
    val nExpr: String?
)

/**
 * Hidden Chromium V8 JS runner attached to MainActivity so YouTube's modern `base.js`
 * (including `es6-tcl` lookup tables, ES6 classes/arrows, and `n`-challenge transforms)
 * executes natively inside Android WebView's V8 engine without external JS dependencies.
 */
object JsCipherEngine {
    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }
    private val engineLock = ReentrantLock()
    private val webViewRef = AtomicReference<WebView?>(null)
    private val hostAttached = AtomicBoolean(false)
    private val loadGeneration = AtomicLong(0L)

    @Volatile
    private var loadedPlayerJsPath: String? = null

    @Volatile
    private var hasSigFn: Boolean = false

    @Volatile
    private var hasNFn: Boolean = false

    @Volatile
    private var pendingScriptBytes: ByteArray = ByteArray(0)

    @Volatile
    private var pendingPageLatch: CountDownLatch? = null

    private val solvedSigCache = ConcurrentHashMap<String, String>()
    private val solvedNCache = ConcurrentHashMap<String, String>()

    fun isAvailable(): Boolean = hostAttached.get() && webViewRef.get() != null

    @SuppressLint("SetJavaScriptEnabled")
    fun createAndAttachWebView(context: android.content.Context): WebView? {
        return runCatching {
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(1, 1)
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = false
                    databaseEnabled = false
                    loadsImagesAutomatically = false
                    blockNetworkImage = true
                    blockNetworkLoads = false
                    cacheMode = WebSettings.LOAD_NO_CACHE
                    userAgentString = YouTubeFeedService.MOBILE_USER_AGENT
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): WebResourceResponse? {
                        val url = request?.url?.toString().orEmpty()
                        if (url.contains("__offline_vt_player.js")) {
                            return WebResourceResponse(
                                "application/javascript",
                                "utf-8",
                                ByteArrayInputStream(pendingScriptBytes)
                            )
                        }
                        if (url.startsWith("https://www.youtube.com/robots.txt")) {
                            return null
                        }
                        return WebResourceResponse(
                            "text/plain",
                            "utf-8",
                            ByteArrayInputStream(ByteArray(0))
                        )
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        pendingPageLatch?.countDown()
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
            loadedPlayerJsPath = null
            hasSigFn = false
            hasNFn = false
            pendingPageLatch?.countDown()
        }
        runCatching {
            webView?.stopLoading()
            (webView?.parent as? ViewGroup)?.removeView(webView)
            webView?.removeAllViews()
            webView?.destroy()
        }
    }

    internal fun findSigExpression(jsCode: String): String? {
        val patterns = listOf(
            Pattern.compile("""encodeURIComponent\(\s*([a-zA-Z0-9_$.]+)\s*\(\s*decodeURIComponent\("""),
            Pattern.compile("""encodeURIComponent\(\s*\(\s*0\s*,\s*([a-zA-Z0-9_$.]+)\s*\)\s*\(\s*decodeURIComponent\("""),
            Pattern.compile("""\b[cs]\s*&&\s*[a-zA-Z0-9_$]+\.set\([^,]+\s*,\s*encodeURIComponent\(\s*([a-zA-Z0-9_$.]+)\s*\("""),
            Pattern.compile("""\b[a-zA-Z0-9_$]+\s*&&\s*[a-zA-Z0-9_$]+\.set\([^,]+\s*,\s*encodeURIComponent\(\s*([a-zA-Z0-9_$.]+)\s*\("""),
            Pattern.compile("""\(\s*0\s*,\s*([a-zA-Z0-9_$.]+)\s*\)\(\s*decodeURIComponent\("""),
            Pattern.compile("""\b([a-zA-Z0-9_$]+)\(\s*decodeURIComponent\("""),
            Pattern.compile("""(?:var\s+|let\s+|const\s+)?([a-zA-Z0-9_$]+)\s*=\s*(?:function)?\s*\(\s*([a-zA-Z0-9_$]+)\s*\)\s*(?:=>)?\s*\{\s*\2\s*=\s*\2\.split\(\s*["']{2}\s*\)"""),
            Pattern.compile("""function\s+([a-zA-Z0-9_$]+)\(\s*([a-zA-Z0-9_$]+)\s*\)\s*\{\s*\2\s*=\s*\2\.split\(\s*["']{2}\s*\)""")
        )
        for (p in patterns) {
            val m = p.matcher(jsCode)
            if (m.find()) {
                val candidate = m.group(1)?.trim()?.takeIf { it.isNotBlank() && it != "decodeURIComponent" && it != "encodeURIComponent" }
                if (candidate != null) return candidate
            }
        }
        return null
    }

    internal fun findNExpression(jsCode: String): String? {
        val getNPatterns = listOf(
            Pattern.compile("""\.get\(["']n["']\)\)\s*&&\s*\(\s*[a-zA-Z0-9_$]+\s*=\s*([a-zA-Z0-9_$.]+(?:\[\d+\])?)\s*\("""),
            Pattern.compile("""([a-zA-Z0-9_$]+)\s*=\s*[a-zA-Z0-9_$]+\.get\(["']n["']\)\)\s*&&\s*\(\s*\1\s*=\s*([a-zA-Z0-9_$.]+(?:\[\d+\])?)\s*\(""", Pattern.DOTALL),
            Pattern.compile("""\.get\(["']n["']\)\)\s*&&\s*\(\s*[a-zA-Z0-9_$]+\s*=\s*([a-zA-Z0-9_$.]+)\[\d+\]\([^)]*\)\s*,\s*[a-zA-Z0-9_$]+\.set\(["']n["']""")
        )
        for ((idx, p) in getNPatterns.withIndex()) {
            val m = p.matcher(jsCode)
            if (m.find()) {
                val groupIdx = if (idx == 1) 2 else 1
                val expr = m.group(groupIdx)?.trim()?.takeIf { it.isNotBlank() }
                if (expr != null) return expr
            }
        }

        // Fallback: locate "enhanced_except_" marker inside the n-challenge function
        val enhancedIdx = jsCode.indexOf("enhanced_except_")
        if (enhancedIdx > 0) {
            val lookbackStart = (enhancedIdx - 12_000).coerceAtLeast(0)
            val slice = jsCode.substring(lookbackStart, enhancedIdx)
            val arrayHolder = Pattern.compile("""([a-zA-Z0-9_$]+)\s*=\s*\[\s*([a-zA-Z0-9_$]+)\s*\]""").matcher(jsCode.substring(enhancedIdx, minOf(jsCode.length, enhancedIdx + 4000)))
            // Look backwards for enclosing function assignment: `NAME = function(a)` or `function NAME(a)` or `NAME = [function(a)`
            val fnAssign = Pattern.compile("""([a-zA-Z0-9_$]+)\s*=\s*(\[)?\s*(?:function\s*\(\s*[a-zA-Z0-9_$]+\s*\)|\(\s*[a-zA-Z0-9_$]+\s*\)\s*=>|[a-zA-Z0-9_$]+\s*=>)\s*\{""")
            val m = fnAssign.matcher(slice)
            var lastMatchName: String? = null
            var isArrayBracket = false
            while (m.find()) {
                lastMatchName = m.group(1)
                isArrayBracket = !m.group(2).isNullOrBlank()
            }
            if (!lastMatchName.isNullOrBlank()) {
                return if (isArrayBracket) "${lastMatchName}[0]" else lastMatchName
            }
            if (arrayHolder.find()) {
                return "${arrayHolder.group(1)}[0]"
            }
        }
        return null
    }

    internal fun instrumentPlayerJs(jsCode: String): InstrumentedPlayerJs {
        val sigExpr = findSigExpression(jsCode)
        val nExpr = findNExpression(jsCode)
        if (sigExpr == null && nExpr == null) {
            return InstrumentedPlayerJs(jsCode, null, null)
        }

        val exportSnippet = buildString {
            append(";try{")
            if (sigExpr != null) {
                val baseSig = sigExpr.substringBefore('.').substringBefore('[')
                append("if(!window.__ytSigFn&&typeof $baseSig!=='undefined'){var _sf=$sigExpr;if(typeof _sf==='function')window.__ytSigFn=_sf;}")
            }
            if (nExpr != null) {
                val baseN = nExpr.substringBefore('.').substringBefore('[')
                append("if(!window.__ytNFn&&typeof $baseN!=='undefined'){var _nf=$nExpr;if(typeof _nf==='function')window.__ytNFn=_nf;}")
            }
            append("}catch(__ovt_e){}")
        }

        val iifeClosing = Pattern.compile("""\}\s*\)\s*\(\s*_yt_player\s*\)|\}\s*\(\s*_yt_player\s*\)\s*\)""")
        val m = iifeClosing.matcher(jsCode)
        var lastIifeStart = -1
        while (m.find()) {
            lastIifeStart = m.start()
        }

        val patched = if (lastIifeStart > 0) {
            StringBuilder(jsCode.length + exportSnippet.length + 16)
                .append(jsCode, 0, lastIifeStart)
                .append(exportSnippet)
                .append(jsCode, lastIifeStart, jsCode.length)
                .toString()
        } else {
            jsCode + "\n" + exportSnippet
        }

        return InstrumentedPlayerJs(
            jsCode = patched,
            sigExpr = sigExpr,
            nExpr = nExpr
        )
    }

    fun ensureLoaded(playerJsPath: String, rawJsCode: String): Boolean {
        if (Looper.myLooper() == Looper.getMainLooper()) return false
        val wv = webViewRef.get() ?: return false
        if (!hostAttached.get()) return false

        engineLock.withLock {
            if (loadedPlayerJsPath == playerJsPath && (hasSigFn || hasNFn)) {
                return true
            }
            val instrumented = instrumentPlayerJs(rawJsCode)
            if (instrumented.sigExpr == null && instrumented.nExpr == null) {
                return false
            }

            pendingScriptBytes = instrumented.jsCode.toByteArray(Charsets.UTF_8)
            val latch = CountDownLatch(1)
            pendingPageLatch = latch
            val gen = loadGeneration.incrementAndGet()

            val html = """
                <!DOCTYPE html>
                <html>
                  <head>
                    <meta charset="utf-8">
                    <script>
                      window.__ytLoadError = null;
                      window.__ytSigFn = null;
                      window.__ytNFn = null;
                      window.yt = window.yt || {};
                      window.ytcfg = window.ytcfg || {
                        data_: {},
                        get: function(k, d) { return (k in this.data_) ? this.data_[k] : d; },
                        set: function(k, v) {
                          if (typeof k === 'object' && k) {
                            for (var p in k) { if (Object.prototype.hasOwnProperty.call(k, p)) this.data_[p] = k[p]; }
                          } else {
                            this.data_[k] = v;
                          }
                        }
                      };
                      window.ytcsi = window.ytcsi || { tick: function(){}, info: function(){}, setSpan: function(){} };
                      window.ytplayer = window.ytplayer || {};
                      window._yt_player = window._yt_player || {};
                      window.addEventListener('error', function(e) {
                        if (!window.__ytLoadError) window.__ytLoadError = (e && e.message) ? String(e.message) : 'script error';
                      });
                    </script>
                    <script src="https://www.youtube.com/__offline_vt_player.js?g=$gen"></script>
                  </head>
                  <body></body>
                </html>
            """.trimIndent()

            mainHandler.post {
                runCatching {
                    wv.loadDataWithBaseURL(
                        "https://www.youtube.com/robots.txt",
                        html,
                        "text/html",
                        "utf-8",
                        null
                    )
                }.onFailure {
                    latch.countDown()
                }
            }

            val loaded = runCatching { latch.await(4500L, TimeUnit.MILLISECONDS) }.getOrDefault(false)
            pendingScriptBytes = ByteArray(0)
            if (!loaded) {
                return false
            }

            val statusRaw = evalJsLocked(
                wv,
                """JSON.stringify({sig: typeof window.__ytSigFn === 'function', n: typeof window.__ytNFn === 'function'})""",
                timeoutMs = 1500L
            )
            val statusJson = statusRaw?.let { runCatching { JSONObject(it) }.getOrNull() }
            hasSigFn = statusJson?.optBoolean("sig", false) == true
            hasNFn = statusJson?.optBoolean("n", false) == true
            loadedPlayerJsPath = if (hasSigFn || hasNFn) playerJsPath else null
            return hasSigFn || hasNFn
        }
    }

    fun decipherSignature(playerJsPath: String, rawJsCode: String?, signature: String): String? {
        if (Looper.myLooper() == Looper.getMainLooper()) return null
        val cacheKey = "$playerJsPath|$signature"
        solvedSigCache[cacheKey]?.let { return it }

        val wv = webViewRef.get() ?: return null
        engineLock.withLock {
            solvedSigCache[cacheKey]?.let { return it }
            if (loadedPlayerJsPath != playerJsPath || !hasSigFn) {
                val js = rawJsCode ?: return null
                if (!ensureLoaded(playerJsPath, js) || !hasSigFn) return null
            }
            val result = evalJsLocked(
                wv,
                "(function(){try{return window.__ytSigFn ? String(window.__ytSigFn(${JSONObject.quote(signature)})) : null;}catch(e){return null;}})()",
                timeoutMs = 1500L
            )?.takeIf { it.isNotBlank() && it != "null" && it != "undefined" }
            if (result != null) {
                solvedSigCache[cacheKey] = result
            }
            return result
        }
    }

    fun decipherBatch(playerJsPath: String, rawJsCode: String?, signatures: List<String>): Map<String, String> {
        if (signatures.isEmpty() || Looper.myLooper() == Looper.getMainLooper()) return emptyMap()
        val out = LinkedHashMap<String, String>(signatures.size)
        val missing = mutableListOf<String>()
        for (s in signatures.distinct()) {
            val cached = solvedSigCache["$playerJsPath|$s"]
            if (cached != null) out[s] = cached else missing += s
        }
        if (missing.isEmpty()) return out

        val wv = webViewRef.get() ?: return out
        engineLock.withLock {
            val stillMissing = missing.filter { sig ->
                val cached = solvedSigCache["$playerJsPath|$sig"]
                if (cached != null) {
                    out[sig] = cached
                    false
                } else {
                    true
                }
            }
            if (stillMissing.isEmpty()) return out
            if (loadedPlayerJsPath != playerJsPath || !hasSigFn) {
                val js = rawJsCode ?: return out
                if (!ensureLoaded(playerJsPath, js) || !hasSigFn) return out
            }
            val arrJson = JSONArray(stillMissing).toString()
            val resultJson = evalJsLocked(
                wv,
                "(function(list){try{if(!window.__ytSigFn)return null;var r=[];for(var i=0;i<list.length;i++){try{r.push(String(window.__ytSigFn(list[i])));}catch(e){r.push(null);}}return JSON.stringify(r);}catch(e){return null;}})($arrJson)",
                timeoutMs = 2000L
            ) ?: return out
            val parsed = runCatching { JSONArray(resultJson) }.getOrNull() ?: return out
            for (i in 0 until minOf(stillMissing.size, parsed.length())) {
                val solved = parsed.optString(i).takeIf { !parsed.isNull(i) && it.isNotBlank() } ?: continue
                val orig = stillMissing[i]
                solvedSigCache["$playerJsPath|$orig"] = solved
                out[orig] = solved
            }
            return out
        }
    }

    fun transformNParam(playerJsPath: String, rawJsCode: String?, nValue: String): String? {
        if (nValue.isBlank() || Looper.myLooper() == Looper.getMainLooper()) return null
        val cacheKey = "$playerJsPath|$nValue"
        solvedNCache[cacheKey]?.let { return it }

        val wv = webViewRef.get() ?: return null
        engineLock.withLock {
            solvedNCache[cacheKey]?.let { return it }
            if (loadedPlayerJsPath != playerJsPath || !hasNFn) {
                val js = rawJsCode ?: return null
                if (!ensureLoaded(playerJsPath, js) || !hasNFn) return null
            }
            val result = evalJsLocked(
                wv,
                "(function(){try{return window.__ytNFn ? String(window.__ytNFn(${JSONObject.quote(nValue)})) : null;}catch(e){return null;}})()",
                timeoutMs = 2000L
            )?.takeIf {
                it.isNotBlank() &&
                    it != "null" &&
                    it != "undefined" &&
                    !it.startsWith("enhanced_except_")
            }
            if (result != null) {
                solvedNCache[cacheKey] = result
            }
            return result
        }
    }

    private fun evalJsLocked(webView: WebView, script: String, timeoutMs: Long): String? {
        val latch = CountDownLatch(1)
        val resultRef = AtomicReference<String?>(null)
        mainHandler.post {
            runCatching {
                webView.evaluateJavascript(script) { raw ->
                    resultRef.set(decodeEvalResult(raw))
                    latch.countDown()
                }
            }.onFailure {
                latch.countDown()
            }
        }
        if (!runCatching { latch.await(timeoutMs, TimeUnit.MILLISECONDS) }.getOrDefault(false)) {
            return null
        }
        return resultRef.get()
    }

    internal fun decodeEvalResult(raw: String?): String? {
        if (raw == null || raw == "null" || raw == "undefined") return null
        return runCatching {
            val value = JSONTokener(raw).nextValue()
            if (value == null || value == JSONObject.NULL) null else value.toString()
        }.getOrNull()
    }
}
