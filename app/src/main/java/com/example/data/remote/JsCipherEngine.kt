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

    @Volatile
    private var lastDiagStatus: String = "uninitialized"

    private val solvedSigCache = ConcurrentHashMap<String, String>()
    private val solvedNCache = ConcurrentHashMap<String, String>()

    fun isAvailable(): Boolean = hostAttached.get() && webViewRef.get() != null

    fun getDiagnosticStatus(): String = lastDiagStatus

    @SuppressLint("SetJavaScriptEnabled")
    fun createAndAttachWebView(context: android.content.Context): WebView? {
        return runCatching {
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(1, 1)
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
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

    internal data class ParsedStringTable(
        val varName: String,
        val entries: List<String>,
        val startOffset: Int,
        val endOffset: Int
    )

    private fun scanJsQuotedString(js: String, quoteIdx: Int): Pair<String, Int>? {
        if (quoteIdx !in js.indices) return null
        val quote = js[quoteIdx]
        if (quote != '"' && quote != '\'') return null
        val sb = StringBuilder()
        var i = quoteIdx + 1
        while (i < js.length) {
            val c = js[i]
            if (c == '\\' && i + 1 < js.length) {
                val next = js[i + 1]
                when (next) {
                    'n' -> { sb.append('\n'); i += 2 }
                    'r' -> { sb.append('\r'); i += 2 }
                    't' -> { sb.append('\t'); i += 2 }
                    '\\' -> { sb.append('\\'); i += 2 }
                    '"' -> { sb.append('"'); i += 2 }
                    '\'' -> { sb.append('\''); i += 2 }
                    'x' -> {
                        val hex = if (i + 3 < js.length) js.substring(i + 2, i + 4).toIntOrNull(16) else null
                        if (hex != null) {
                            sb.append(hex.toChar())
                            i += 4
                        } else {
                            sb.append(next); i += 2
                        }
                    }
                    'u' -> {
                        val hex = if (i + 5 < js.length) js.substring(i + 2, i + 6).toIntOrNull(16) else null
                        if (hex != null) {
                            sb.append(hex.toChar())
                            i += 6
                        } else {
                            sb.append(next); i += 2
                        }
                    }
                    else -> { sb.append(next); i += 2 }
                }
                continue
            }
            if (c == quote) {
                return sb.toString() to (i + 1)
            }
            sb.append(c)
            i++
        }
        return null
    }

    internal fun extractStringTables(jsCode: String, minEntries: Int = 4): List<ParsedStringTable> {
        val tables = mutableListOf<ParsedStringTable>()
        // Scan `.split(...)` declarations safely without regex backtracking on huge strings
        var splitSearchIdx = 0
        while (tables.size < 8) {
            val splitPos = jsCode.indexOf(".split(", splitSearchIdx)
            if (splitPos < 0) break
            splitSearchIdx = splitPos + 7
            val closeQuoteIdx = splitPos - 1
            if (closeQuoteIdx < 10) continue
            val q = jsCode[closeQuoteIdx]
            if (q != '"' && q != '\'') continue

            // Walk backwards from closeQuoteIdx to find unescaped opening quote (bounded to 120 KB)
            val minStart = (closeQuoteIdx - 120_000).coerceAtLeast(0)
            var openQuoteIdx = -1
            var j = closeQuoteIdx - 1
            while (j >= minStart) {
                if (jsCode[j] == q) {
                    var slashCount = 0
                    var k = j - 1
                    while (k >= 0 && jsCode[k] == '\\') {
                        slashCount++
                        k--
                    }
                    if (slashCount % 2 == 0) {
                        openQuoteIdx = j
                        break
                    }
                }
                j--
            }
            if (openQuoteIdx < 1) continue

            // Check `varName = ` just before openQuoteIdx
            val headerSlice = jsCode.substring((openQuoteIdx - 48).coerceAtLeast(0), openQuoteIdx)
            val lhsMatcher = Pattern.compile("""(?:var\s+|let\s+|const\s+|,|;|\n|\{|^)\s*([a-zA-Z_$][a-zA-Z0-9_$]*)\s*=\s*$""")
                .matcher(headerSlice)
            if (!lhsMatcher.find()) continue
            val varName = lhsMatcher.group(1) ?: continue

            var delimStart = splitPos + 7
            while (delimStart < jsCode.length && jsCode[delimStart].isWhitespace()) delimStart++
            val parsedDelim = scanJsQuotedString(jsCode, delimStart) ?: continue
            val delim = parsedDelim.first
            if (delim.isEmpty()) continue
            val afterDelim = parsedDelim.second
            if (afterDelim >= jsCode.length) continue

            val rawLiteral = scanJsQuotedString(jsCode, openQuoteIdx)?.first ?: continue
            val entries = rawLiteral.split(delim)
            if (entries.size >= minEntries) {
                tables += ParsedStringTable(
                    varName = varName,
                    entries = entries,
                    startOffset = (openQuoteIdx - 48).coerceAtLeast(0),
                    endOffset = afterDelim
                )
            }
        }
        return tables
    }

    private fun wrapWithOptionalArg(callable: String, preArg: String?, postArg: String?): String {
        return when {
            !preArg.isNullOrBlank() -> "function(__s){return $callable($preArg,__s);}"
            !postArg.isNullOrBlank() -> "function(__s){return $callable(__s,$postArg);}"
            else -> callable
        }
    }

    private fun isIgnoredGlobalCallable(name: String): Boolean {
        return name in setOf(
            "decodeURIComponent", "encodeURIComponent", "String", "Array",
            "Number", "Boolean", "Object", "JSON", "parseInt", "parseFloat",
            "Math", "RegExp", "Error", "TypeError", "Promise"
        )
    }

    internal fun findSigExpression(jsCode: String, tables: List<ParsedStringTable> = extractStringTables(jsCode)): String? {
        // 1. Direct `decodeURIComponent(...)` wrapped by cipher call (1-arg or 2-arg)
        val decodeWrappedPatterns = listOf(
            // encodeURIComponent((0, g.FN)(42?, decodeURIComponent(...), 42?))
            Pattern.compile("""encodeURIComponent\(\s*\(\s*0\s*,\s*([a-zA-Z0-9_$.]+)\s*\)\s*\(\s*(?:(\d+)\s*,\s*)?decodeURIComponent\([^)]+\)(?:\s*,\s*(\d+))?"""),
            // encodeURIComponent(FN(42?, decodeURIComponent(...), 42?))
            Pattern.compile("""encodeURIComponent\(\s*([a-zA-Z0-9_$.]+)\s*\(\s*(?:(\d+)\s*,\s*)?decodeURIComponent\([^)]+\)(?:\s*,\s*(\d+))?"""),
            // (0, g.FN)(42?, decodeURIComponent(...), 42?)
            Pattern.compile("""\(\s*0\s*,\s*([a-zA-Z0-9_$.]+)\s*\)\s*\(\s*(?:(\d+)\s*,\s*)?decodeURIComponent\([^)]+\)(?:\s*,\s*(\d+))?"""),
            // FN(42?, decodeURIComponent(...), 42?)
            Pattern.compile("""\b([a-zA-Z0-9_$.]+)\s*\(\s*(?:(\d+)\s*,\s*)?decodeURIComponent\([^)]+\)(?:\s*,\s*(\d+))?""")
        )
        for ((idx, p) in decodeWrappedPatterns.withIndex()) {
            val m = p.matcher(jsCode)
            while (m.find()) {
                val rawFn = m.group(1)?.trim().orEmpty()
                if (rawFn.isBlank() || isIgnoredGlobalCallable(rawFn)) continue
                val callable = if (idx == 0 || idx == 2) "(0,$rawFn)" else rawFn
                return wrapWithOptionalArg(callable, m.group(2), m.group(3))
            }
        }

        // 2. `.set("sig"|L[sigIdx]|var, encodeURIComponent(FN(...)))`
        val sigKeyRefs = mutableListOf("""["']sig["']""", """["']signature["']""")
        for (tbl in tables) {
            val qTbl = Pattern.quote(tbl.varName)
            tbl.entries.forEachIndexed { i, entry ->
                if (entry == "sig" || entry == "signature") {
                    sigKeyRefs += """$qTbl\[$i\]"""
                }
            }
        }
        val sigKeyUnion = sigKeyRefs.joinToString("|")
        val setPatterns = listOf(
            Pattern.compile("""\.set\(\s*(?:$sigKeyUnion)\s*,\s*encodeURIComponent\(\s*(?:\(\s*0\s*,\s*([a-zA-Z0-9_$.]+)\s*\)|([a-zA-Z0-9_$.]+))\s*\(\s*(?:(\d+)\s*,\s*)?[a-zA-Z0-9_$]+(?:\s*,\s*(\d+))?\s*\)"""),
            Pattern.compile("""\b[cs]\s*&&\s*[a-zA-Z0-9_$]+\.set\([^,)]+\s*,\s*encodeURIComponent\(\s*(?:\(\s*0\s*,\s*([a-zA-Z0-9_$.]+)\s*\)|([a-zA-Z0-9_$.]+))\s*\(\s*(?:(\d+)\s*,\s*)?[a-zA-Z0-9_$]+(?:\s*,\s*(\d+))?\s*\)"""),
            Pattern.compile("""\b[a-zA-Z0-9_$]+\s*&&\s*[a-zA-Z0-9_$]+\.set\([^,)]+\s*,\s*encodeURIComponent\(\s*(?:\(\s*0\s*,\s*([a-zA-Z0-9_$.]+)\s*\)|([a-zA-Z0-9_$.]+))\s*\(\s*(?:(\d+)\s*,\s*)?[a-zA-Z0-9_$]+(?:\s*,\s*(\d+))?\s*\)""")
        )
        for (p in setPatterns) {
            val m = p.matcher(jsCode)
            while (m.find()) {
                val gComma = m.group(1)?.trim()
                val gDirect = m.group(2)?.trim()
                val rawFn = gComma?.takeIf { it.isNotBlank() } ?: gDirect?.takeIf { it.isNotBlank() } ?: continue
                if (isIgnoredGlobalCallable(rawFn)) continue
                val callable = if (!gComma.isNullOrBlank()) "(0,$rawFn)" else rawFn
                return wrapWithOptionalArg(callable, m.group(3), m.group(4))
            }
        }

        // 3. Cipher function body (`a = a.split("")` OR string-table `a = a[L[splitIdx]](L[emptyIdx])`)
        val splitCalls = mutableListOf("""\.split\(\s*["']{2}\s*\)""", """\[["']split["']\]\(\s*["']{2}\s*\)""")
        for (tbl in tables) {
            val qTbl = Pattern.quote(tbl.varName)
            val splitIdx = tbl.entries.indexOf("split")
            val emptyIdx = tbl.entries.indexOf("")
            if (splitIdx >= 0 && emptyIdx >= 0) {
                splitCalls += """\[$qTbl\[$splitIdx\]\]\(\s*$qTbl\[$emptyIdx\]\s*\)"""
            }
            if (emptyIdx >= 0) {
                splitCalls += """\.split\(\s*$qTbl\[$emptyIdx\]\s*\)"""
            }
        }
        val splitUnion = splitCalls.joinToString("|")
        val bodyDefPatterns = listOf(
            Pattern.compile("""(?:var\s+|let\s+|const\s+)?([a-zA-Z0-9_$]+)\s*=\s*(?:function\s*)?\(\s*([a-zA-Z0-9_$]+)\s*\)\s*(?:=>)?\s*\{\s*\2\s*=\s*\2(?:$splitUnion)"""),
            Pattern.compile("""function\s+([a-zA-Z0-9_$]+)\(\s*([a-zA-Z0-9_$]+)\s*\)\s*\{\s*\2\s*=\s*\2(?:$splitUnion)""")
        )
        for (p in bodyDefPatterns) {
            val m = p.matcher(jsCode)
            if (m.find()) {
                val candidate = m.group(1)?.trim()?.takeIf { it.isNotBlank() && !isIgnoredGlobalCallable(it) }
                if (candidate != null) return candidate
            }
        }
        return null
    }

    internal fun findNExpression(jsCode: String, tables: List<ParsedStringTable> = extractStringTables(jsCode)): String? {
        val nKeyRefs = mutableListOf("""["']n["']""")
        for (tbl in tables) {
            val qTbl = Pattern.quote(tbl.varName)
            tbl.entries.forEachIndexed { i, entry ->
                if (entry == "n") {
                    nKeyRefs += """$qTbl\[$i\]"""
                }
            }
        }
        val nKeyUnion = nKeyRefs.joinToString("|")

        val getNPatterns = listOf(
            // .get("n")) && (b = (0, g.FN)(42?, b, 42?)
            Pattern.compile("""\.get\(\s*(?:$nKeyUnion)\s*\)\s*\)\s*&&\s*\(\s*([a-zA-Z0-9_$]+)\s*=\s*(?:\(\s*0\s*,\s*([a-zA-Z0-9_$.]+)\s*\)|([a-zA-Z0-9_$.]+(?:\[\d+\])?))\s*\(\s*(?:(\d+)\s*,\s*)?\1(?:\s*,\s*(\d+))?\s*\)"""),
            // (b = a.get("n")) && (b = (0, g.FN)(42?, b, 42?)
            Pattern.compile("""([a-zA-Z0-9_$]+)\s*=\s*[a-zA-Z0-9_$]+\.get\(\s*(?:$nKeyUnion)\s*\)\s*\)\s*&&\s*\(\s*\1\s*=\s*(?:\(\s*0\s*,\s*([a-zA-Z0-9_$.]+)\s*\)|([a-zA-Z0-9_$.]+(?:\[\d+\])?))\s*\(\s*(?:(\d+)\s*,\s*)?\1(?:\s*,\s*(\d+))?\s*\)""", Pattern.DOTALL),
            // .get("n") followed within 120 chars by `.set("n", b)`
            Pattern.compile("""([a-zA-Z0-9_$]+)\s*=\s*[a-zA-Z0-9_$]+\.get\(\s*(?:$nKeyUnion)\s*\)[\s\S]{0,80}?\1\s*=\s*(?:\(\s*0\s*,\s*([a-zA-Z0-9_$.]+)\s*\)|([a-zA-Z0-9_$.]+(?:\[\d+\])?))\s*\(\s*(?:(\d+)\s*,\s*)?\1(?:\s*,\s*(\d+))?\s*\)[\s\S]{0,60}?\.set\(\s*(?:$nKeyUnion)\s*,\s*\1""")
        )
        for (p in getNPatterns) {
            val m = p.matcher(jsCode)
            if (m.find()) {
                val gComma = m.group(2)?.trim()
                val gDirect = m.group(3)?.trim()
                val rawFn = gComma?.takeIf { it.isNotBlank() } ?: gDirect?.takeIf { it.isNotBlank() } ?: continue
                if (isIgnoredGlobalCallable(rawFn)) continue
                val callable = if (!gComma.isNullOrBlank()) "(0,$rawFn)" else rawFn
                return wrapWithOptionalArg(callable, m.group(4), m.group(5))
            }
        }

        // Fallback: locate `enhanced_except_` marker inside JS function body (skipping top-level string-table declarations!)
        val candidatePositions = mutableListOf<Int>()
        var searchFrom = 0
        while (searchFrom < jsCode.length) {
            val idx = jsCode.indexOf("enhanced_except_", searchFrom)
            if (idx < 0) break
            val insideStringTable = tables.any { idx in it.startOffset..it.endOffset }
            if (!insideStringTable) {
                candidatePositions += idx
            }
            searchFrom = idx + 16
        }
        // Also search for string-table references L[enhIdx] if "enhanced_except_" was in a string table
        for (tbl in tables) {
            val qTbl = Pattern.quote(tbl.varName)
            tbl.entries.forEachIndexed { idx, entry ->
                if (entry.startsWith("enhanced_except_")) {
                    val refM = Pattern.compile("""$qTbl\[$idx\]""").matcher(jsCode)
                    while (refM.find()) {
                        candidatePositions += refM.start()
                    }
                }
            }
        }

        for (enhancedIdx in candidatePositions) {
            val lookbackStart = (enhancedIdx - 16_000).coerceAtLeast(0)
            val slice = jsCode.substring(lookbackStart, enhancedIdx)
            val fnAssign = Pattern.compile(
                """([a-zA-Z0-9_$]+)\s*=\s*(\[)?\s*(?:function\s*\(\s*[a-zA-Z0-9_$]+(?:\s*,\s*[a-zA-Z0-9_$]+)?\s*\)|\(\s*[a-zA-Z0-9_$]+(?:\s*,\s*[a-zA-Z0-9_$]+)?\s*\)\s*=>|[a-zA-Z0-9_$]+\s*=>)\s*\{"""
            )
            val m = fnAssign.matcher(slice)
            var lastMatchName: String? = null
            var isArrayBracket = false
            while (m.find()) {
                lastMatchName = m.group(1)
                isArrayBracket = !m.group(2).isNullOrBlank()
            }
            val arrayHolder = Pattern.compile("""([a-zA-Z0-9_$]+)\s*=\s*\[\s*([a-zA-Z0-9_$]+)\s*\]""")
                .matcher(jsCode.substring(enhancedIdx, minOf(jsCode.length, enhancedIdx + 4000)))
            if (arrayHolder.find() && arrayHolder.group(2) == lastMatchName) {
                return "${arrayHolder.group(1)}[0]"
            }
            if (!lastMatchName.isNullOrBlank()) {
                return if (isArrayBracket) "${lastMatchName}[0]" else lastMatchName
            }
        }
        return null
    }

    internal fun instrumentPlayerJs(jsCode: String): InstrumentedPlayerJs {
        val tables = extractStringTables(jsCode)
        val sigExpr = findSigExpression(jsCode, tables)
        val nExpr = findNExpression(jsCode, tables)
        if (sigExpr == null && nExpr == null) {
            return InstrumentedPlayerJs(jsCode, null, null)
        }

        val exportSnippet = buildString {
            append(";try{")
            if (sigExpr != null) {
                append("if(!window.__ytSigFn){var _sf=$sigExpr;if(typeof _sf==='function')window.__ytSigFn=_sf;}")
            }
            if (nExpr != null) {
                append("if(!window.__ytNFn){var _nf=$nExpr;if(typeof _nf==='function')window.__ytNFn=_nf;}")
            }
            append("}catch(__ovt_e){window.__ytExportErr=String(__ovt_e);}")
        }

        val iifeClosing = Pattern.compile(
            """\}\s*\)\s*\(\s*(?:this\.)?(?:window\.)?_yt_player\s*\)|\}\s*\(\s*(?:this\.)?(?:window\.)?_yt_player\s*\)\s*\)|\}\s*\.(?:call|apply)\(\s*this\s*,\s*(?:\[\s*)?(?:this\.)?(?:window\.)?_yt_player(?:\s*\])?\s*\)\s*\)?"""
        )
        val tailStart = (jsCode.length - 4096).coerceAtLeast(0)
        val tailMatcher = iifeClosing.matcher(jsCode.substring(tailStart))
        var lastIifeStart = -1
        while (tailMatcher.find()) {
            lastIifeStart = tailStart + tailMatcher.start()
        }
        if (lastIifeStart < 0) {
            val fullMatcher = iifeClosing.matcher(jsCode)
            while (fullMatcher.find()) {
                lastIifeStart = fullMatcher.start()
            }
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
        if (Looper.myLooper() == Looper.getMainLooper()) {
            lastDiagStatus = "skipped (called on main thread)"
            return false
        }
        val wv = webViewRef.get() ?: run {
            lastDiagStatus = "unavailable (webViewRef=null)"
            return false
        }
        if (!hostAttached.get()) {
            lastDiagStatus = "unavailable (hostAttached=false)"
            return false
        }

        engineLock.withLock {
            if (loadedPlayerJsPath == playerJsPath && (hasSigFn || hasNFn)) {
                return true
            }
            val instrumented = instrumentPlayerJs(rawJsCode)
            if (instrumented.sigExpr == null && instrumented.nExpr == null) {
                lastDiagStatus = "instrument failed (sigExpr=null, nExpr=null, jsLen=${rawJsCode.length})"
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
                      window.__ytExportErr = null;
                      window.__ytSigFn = null;
                      window.__ytNFn = null;
                      window.yt = window.yt || {};
                      window.ytglobal = window.ytglobal || {};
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
                      if (!window.matchMedia) {
                        window.matchMedia = function() { return { matches: false, media: '', addListener: function(){}, removeListener: function(){}, addEventListener: function(){}, removeEventListener: function(){} }; };
                      }
                      if (!window.ResizeObserver) {
                        window.ResizeObserver = function() { return { observe: function(){}, unobserve: function(){}, disconnect: function(){} }; };
                      }
                      if (!window.IntersectionObserver) {
                        window.IntersectionObserver = function() { return { observe: function(){}, unobserve: function(){}, disconnect: function(){} }; };
                      }
                      window.addEventListener('error', function(e) {
                        if (!window.__ytLoadError) window.__ytLoadError = (e && e.message) ? String(e.message) : 'script error';
                      });
                    </script>
                  </head>
                  <body>
                    <div id="player"></div>
                    <div id="movie_player"></div>
                    <script src="https://www.youtube.com/__offline_vt_player.js?g=$gen"></script>
                  </body>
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

            val loaded = runCatching { latch.await(5000L, TimeUnit.MILLISECONDS) }.getOrDefault(false)
            pendingScriptBytes = ByteArray(0)
            if (!loaded) {
                lastDiagStatus = "page load timeout (sigExpr=${instrumented.sigExpr}, nExpr=${instrumented.nExpr})"
                return false
            }

            val statusRaw = evalJsLocked(
                wv,
                """JSON.stringify({sig: typeof window.__ytSigFn === 'function', n: typeof window.__ytNFn === 'function', err: window.__ytLoadError || null, expErr: window.__ytExportErr || null})""",
                timeoutMs = 1500L
            )
            val statusJson = statusRaw?.let { runCatching { JSONObject(it) }.getOrNull() }
            hasSigFn = statusJson?.optBoolean("sig", false) == true
            hasNFn = statusJson?.optBoolean("n", false) == true
            val loadErr = statusJson?.optString("err").orEmpty().takeIf { it.isNotBlank() && it != "null" }
            val expErr = statusJson?.optString("expErr").orEmpty().takeIf { it.isNotBlank() && it != "null" }
            loadedPlayerJsPath = if (hasSigFn || hasNFn) playerJsPath else null
            lastDiagStatus = "sig=$hasSigFn(expr=${instrumented.sigExpr ?: "none"}), n=$hasNFn(expr=${instrumented.nExpr ?: "none"})" +
                (loadErr?.let { ", loadErr=$it" } ?: "") +
                (expErr?.let { ", expErr=$it" } ?: "")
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
