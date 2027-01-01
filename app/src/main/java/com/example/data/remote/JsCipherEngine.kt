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
import com.example.data.media.AppErrorCategory
import com.example.data.media.AppErrorLogger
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
    val nExpr: String?,
    val sigCandidateCount: Int = 0,
    val nCandidateCount: Int = 0,
    val iifeInjected: Boolean = false
)

/**
 * Hidden Chromium V8 JS runner attached to MainActivity so YouTube's modern `base.js`
 * (including `es6-tcl` split/array lookup tables, ES6 classes/arrows, and `n`-challenge transforms)
 * executes natively inside Android WebView's V8 engine without external JS dependencies.
 */
object JsCipherEngine {
    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }
    private val engineLock = ReentrantLock()
    private val appContextRef = AtomicReference<android.content.Context?>(null)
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

    @Volatile
    private var lastRuntimeDiag: String = ""

    @Volatile
    private var lastNRuntimeDiag: String = ""

    private val solvedSigCache = ConcurrentHashMap<String, String>()
    private val solvedNCache = ConcurrentHashMap<String, String>()

    fun isAvailable(): Boolean = hostAttached.get() && webViewRef.get() != null

    fun ensureInitialized(context: android.content.Context): Boolean {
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

    fun getDiagnosticStatus(): String = buildList {
        add(lastDiagStatus)
        if (lastRuntimeDiag.isNotBlank()) add(lastRuntimeDiag)
        if (lastNRuntimeDiag.isNotBlank()) add(lastNRuntimeDiag)
    }.joinToString(", ")

    @SuppressLint("SetJavaScriptEnabled")
    fun createAndAttachWebView(context: android.content.Context): WebView? {
        val appCtx = context.applicationContext
        appContextRef.set(appCtx)
        return runCatching {
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(1, 1)
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    @Suppress("DEPRECATION")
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
                                200,
                                "OK",
                                mapOf("Access-Control-Allow-Origin" to "*"),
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

                    override fun onRenderProcessGone(
                        view: WebView?,
                        detail: android.webkit.RenderProcessGoneDetail?
                    ): Boolean {
                        val crashTag = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O && detail != null) {
                            "crash=${detail.didCrash()}"
                        } else {
                            "gone"
                        }
                        lastDiagStatus = "renderProcessGone($crashTag)"
                        val current = webViewRef.get()
                        if (view == null || current === view) {
                            webViewRef.set(null)
                            hostAttached.set(false)
                            loadedPlayerJsPath = null
                            hasSigFn = false
                            hasNFn = false
                            lastRuntimeDiag = ""
                            lastNRuntimeDiag = ""
                            pendingPageLatch?.countDown()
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
                loadedPlayerJsPath = null
                hasSigFn = false
                hasNFn = false
                lastRuntimeDiag = ""
                lastNRuntimeDiag = ""
                lastDiagStatus = "webview_ready"
                webViewRef.set(this)
                hostAttached.set(true)
            }
        }.onFailure { err ->
            lastDiagStatus = "webview_init_err=${err::class.java.simpleName}"
            AppErrorLogger.recordError(
                category = AppErrorCategory.DOWNLOAD,
                title = "Cipher WebView init failed",
                error = err,
                dedupeKey = "cipher_webview_init_failed"
            )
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
            lastRuntimeDiag = ""
            lastNRuntimeDiag = ""
            lastDiagStatus = "detached"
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

    private val lhsVarAssignPattern: Pattern = Pattern.compile(
        """(?:var\s+|let\s+|const\s+|,|;|\n|\{|\(|&&|\|\||:|^)\s*([a-zA-Z_$][a-zA-Z0-9_$]*(?:\.[a-zA-Z_$][a-zA-Z0-9_$]*)*)\s*=\s*$"""
    )

    private val strictMemberRegex = Regex(
        """^[a-zA-Z_$][a-zA-Z0-9_$]*(?:\.[a-zA-Z_$][a-zA-Z0-9_$]*|\[\d+\])*$"""
    )

    private val strictMemberTailPattern: Pattern = Pattern.compile(
        """(?:^|[^a-zA-Z0-9_$.\]])([a-zA-Z_$][a-zA-Z0-9_$]*(?:\.[a-zA-Z_$][a-zA-Z0-9_$]*|\[\d+\])*)$"""
    )

    private fun isValidJsCandidateExpr(expr: String): Boolean {
        val t = expr.trim()
        if (t.isEmpty()) return false
        if (strictMemberRegex.matches(t)) return true
        if (t.startsWith("(0,") && t.endsWith(")")) {
            val inner = t.substring(3, t.length - 1).trim()
            return strictMemberRegex.matches(inner)
        }
        if (t.startsWith("function(__s){") && t.endsWith("}")) return true
        if (t.startsWith("(function(){") && t.endsWith("})()")) return true
        return false
    }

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

        // 1. Scan `.split(...)` declarations safely without regex backtracking on huge strings
        var splitSearchIdx = 0
        while (tables.size < 12) {
            val splitPos = jsCode.indexOf(".split(", splitSearchIdx)
            if (splitPos < 0) break
            splitSearchIdx = splitPos + 7
            var closeQuoteIdx = splitPos - 1
            while (closeQuoteIdx > 0 && jsCode[closeQuoteIdx].isWhitespace()) closeQuoteIdx--
            if (closeQuoteIdx < 10) continue
            val q = jsCode[closeQuoteIdx]
            if (q != '"' && q != '\'') continue

            // Walk backwards from closeQuoteIdx to find unescaped opening quote (bounded to 250 KB)
            val minStart = (closeQuoteIdx - 250_000).coerceAtLeast(0)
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

            val headerStart = (openQuoteIdx - 48).coerceAtLeast(0)
            val headerSlice = jsCode.substring(headerStart, openQuoteIdx)
            val lhsMatcher = lhsVarAssignPattern.matcher(headerSlice)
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
                    startOffset = headerStart,
                    endOffset = afterDelim
                )
            }
        }

        // 2. Scan JS array-literal string tables (`var W = ["a", "b", ...];`) used by newer es6-tcl builds
        var arrSearchIdx = 0
        while (tables.size < 16 && arrSearchIdx < jsCode.length) {
            val openBracket = jsCode.indexOf('[', arrSearchIdx)
            if (openBracket < 0) break
            arrSearchIdx = openBracket + 1
            if (openBracket < 2) continue

            var p = openBracket - 1
            while (p >= 0 && jsCode[p].isWhitespace()) p--
            if (p < 0 || jsCode[p] != '=') continue

            var qIdx = openBracket + 1
            while (qIdx < jsCode.length && jsCode[qIdx].isWhitespace()) qIdx++
            if (qIdx >= jsCode.length || (jsCode[qIdx] != '"' && jsCode[qIdx] != '\'')) continue

            val headerStart = (openBracket - 48).coerceAtLeast(0)
            val headerSlice = jsCode.substring(headerStart, openBracket)
            val lhsMatcher = lhsVarAssignPattern.matcher(headerSlice)
            if (!lhsMatcher.find()) continue
            val varName = lhsMatcher.group(1) ?: continue

            val entries = mutableListOf<String>()
            val curEndLimit = (openBracket + 250_000).coerceAtMost(jsCode.length)
            var cur = qIdx
            val maxEnd = curEndLimit
            var validTable = true
            while (cur < maxEnd && entries.size < 5000) {
                while (cur < maxEnd && jsCode[cur].isWhitespace()) cur++
                if (cur >= maxEnd) {
                    validTable = false
                    break
                }
                if (jsCode[cur] == ']') break
                val parsed = scanJsQuotedString(jsCode, cur)
                if (parsed == null) {
                    validTable = false
                    break
                }
                entries += parsed.first
                cur = parsed.second
                while (cur < maxEnd && jsCode[cur].isWhitespace()) cur++
                if (cur >= maxEnd) {
                    validTable = false
                    break
                }
                if (jsCode[cur] == ',') {
                    cur++
                    continue
                }
                if (jsCode[cur] == ']') break
                validTable = false
                break
            }
            if (validTable && cur < maxEnd && jsCode[cur] == ']' && entries.size >= minEntries) {
                if (tables.none { it.varName == varName && it.startOffset == headerStart }) {
                    tables += ParsedStringTable(
                        varName = varName,
                        entries = entries,
                        startOffset = headerStart,
                        endOffset = cur + 1
                    )
                }
                arrSearchIdx = cur + 1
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
        val tail = name.substringAfterLast('.')
        return name in setOf(
            "decodeURIComponent", "encodeURIComponent", "decodeURI", "encodeURI",
            "String", "Array", "Number", "Boolean", "Object", "JSON", "parseInt",
            "parseFloat", "Math", "RegExp", "Error", "TypeError", "Promise",
            "Boolean", "Date", "Function", "Symbol", "Map", "Set", "URL", "URLSearchParams",
            "return", "if", "for", "while", "switch", "catch", "typeof", "void", "new", "throw"
        ) || tail in setOf("get", "set", "has", "push", "pop", "join", "split", "splice", "reverse", "slice", "replace", "match", "test", "toString", "valueOf", "charCodeAt", "fromCharCode", "apply", "call", "bind")
    }

    private fun findMatchingParen(s: String, openParenIdx: Int, maxSpan: Int = 4000): Int {
        if (openParenIdx !in s.indices || s[openParenIdx] != '(') return -1
        var depth = 0
        var inQuote = '\u0000'
        var escaped = false
        val limit = (openParenIdx + maxSpan).coerceAtMost(s.length)
        for (i in openParenIdx until limit) {
            val c = s[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (inQuote != '\u0000') {
                if (c == '\\') {
                    escaped = true
                } else if (c == inQuote) {
                    inQuote = '\u0000'
                }
                continue
            }
            when (c) {
                '"', '\'', '`' -> inQuote = c
                '(' -> depth++
                ')' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        return -1
    }

    private fun isIdentOrMemberChar(c: Char): Boolean =
        c.isLetterOrDigit() || c == '_' || c == '$' || c == '.' || c == '[' || c == ']'

    private fun extractCallableBeforeOpenParen(js: String, openParenIdx: Int): String? {
        var end = openParenIdx - 1
        while (end >= 0 && js[end].isWhitespace()) end--
        if (end < 0) return null
        if (js[end] == ')') {
            var depth = 1
            var i = end - 1
            val minIdx = (end - 120).coerceAtLeast(0)
            while (i >= minIdx && depth > 0) {
                when (js[i]) {
                    ')' -> depth++
                    '(' -> depth--
                }
                if (depth == 0) break
                i--
            }
            if (depth != 0) return null
            val group = js.substring(i, end + 1)
            val commaM = Pattern.compile(
                """^\(\s*0\s*,\s*([a-zA-Z_$][a-zA-Z0-9_$]*(?:\.[a-zA-Z_$][a-zA-Z0-9_$]*|\[\d+\])*)\s*\)$"""
            ).matcher(group)
            if (commaM.find()) {
                val target = commaM.group(1)?.trim().orEmpty()
                if (target.isNotBlank() && !isIgnoredGlobalCallable(target)) {
                    return "(0,$target)"
                }
            }
            return null
        }
        val sliceStart = (end - 140).coerceAtLeast(0)
        val slice = js.substring(sliceStart, end + 1)
        val tailM = strictMemberTailPattern.matcher(slice)
        if (!tailM.find()) return null
        val raw = tailM.group(1)?.trim().orEmpty()
        if (raw.isBlank() || isIgnoredGlobalCallable(raw)) {
            return null
        }
        return raw
    }

    private fun parseOptionalCallArgs(argsText: String): Triple<String?, String?, Boolean>? {
        val trimmed = argsText.trim()
        if (trimmed.isEmpty()) return null
        // Split top-level arguments cleanly
        val parts = mutableListOf<String>()
        var depth = 0
        var inQuote = '\u0000'
        var escaped = false
        var lastStart = 0
        for (i in trimmed.indices) {
            val c = trimmed[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (inQuote != '\u0000') {
                if (c == '\\') escaped = true else if (c == inQuote) inQuote = '\u0000'
                continue
            }
            when (c) {
                '"', '\'', '`' -> inQuote = c
                '(', '[', '{' -> depth++
                ')', ']', '}' -> if (depth > 0) depth--
                ',' -> if (depth == 0) {
                    parts += trimmed.substring(lastStart, i).trim()
                    lastStart = i + 1
                }
            }
        }
        parts += trimmed.substring(lastStart).trim()

        return when (parts.size) {
            1 -> {
                val a0 = parts[0]
                if (a0.isEmpty() || a0.startsWith("\"") || a0.startsWith("'")) null
                else Triple(null, null, true)
            }
            2 -> {
                val p0 = parts[0]
                val p1 = parts[1]
                when {
                    p0.all { it.isDigit() } && p0.isNotEmpty() && p1.isNotEmpty() && !p1.startsWith("\"") && !p1.startsWith("'") ->
                        Triple(p0, null, true)
                    p1.all { it.isDigit() } && p1.isNotEmpty() && p0.isNotEmpty() && !p0.startsWith("\"") && !p0.startsWith("'") ->
                        Triple(null, p1, true)
                    else -> null
                }
            }
            else -> null
        }
    }

    private fun buildSigXorProbeExpr(fnName: String, xorVal: Int): String =
        "(function(){var __fn=$fnName,__x=$xorVal,__a=-1;return function(__s){" +
            "if(__a>=0)return __fn(__a,__a^__x,__s);" +
            "for(var __k=0;__k<128;__k++){try{" +
            "var __r=__fn(__k,__k^__x,__s);" +
            "if(typeof __r==='string'&&__r.length>=40&&__r.length<=__s.length&&__r!==__s){" +
            "var __ok=true;for(var __j=0;__j<__r.length;__j++){if(__s.indexOf(__r.charAt(__j))===-1){__ok=false;break;}}" +
            "if(__ok){__a=__k;return __r;}}" +
            "}catch(__e){}}return null;};})()"

    private fun buildNXorProbeExpr(fnName: String, xorVal: Int): String =
        "(function(){var __fn=$fnName,__x=$xorVal,__a=-1;return function(__s){" +
            "if(__a>=0)return __fn(__a,__a^__x,__s);" +
            "for(var __k=0;__k<128;__k++){try{" +
            "var __r=__fn(__k,__k^__x,__s);" +
            "if(typeof __r==='string'&&__r.length>=6&&__r.length<=48&&__r!==__s&&" +
            "__r.indexOf('enhanced_except_')===-1&&(__r.length<=__s.length||__r.slice(-__s.length)!==__s)&&" +
            "/^[A-Za-z0-9_.-]+$/.test(__r)){__a=__k;return __r;}" +
            "}catch(__e){}}return null;};})()"

    private fun findEnclosingDispatcherFnBefore(jsCode: String, markerPos: Int, maxLookback: Int = 6500): String? {
        val start = (markerPos - maxLookback).coerceAtLeast(0)
        val before = jsCode.substring(start, markerPos)
        val fnPat = Pattern.compile(
            """(?:^|[;\n,])\s*([a-zA-Z_$][a-zA-Z0-9_$]*(?:\.[a-zA-Z_$][a-zA-Z0-9_$]*)*)\s*=\s*function\s*\(\s*[a-zA-Z0-9_$]+\s*,\s*[a-zA-Z0-9_$]+\s*,\s*[a-zA-Z0-9_$]+(?:\s*,\s*[a-zA-Z0-9_$]+)*\s*\)\s*\{"""
        )
        val m = fnPat.matcher(before)
        var lastFn: String? = null
        while (m.find()) {
            val candidate = m.group(1)?.trim().orEmpty()
            if (candidate.isNotBlank() && !isIgnoredGlobalCallable(candidate)) {
                lastFn = candidate
            }
        }
        return lastFn
    }

    internal fun findSigCandidates(jsCode: String, tables: List<ParsedStringTable> = extractStringTables(jsCode)): List<String> {
        val tier0 = LinkedHashSet<String>() // Modern es6-tcl XOR dispatcher via cipher helper (`a[0]=a[b%a...]` + split/empty)
        val tier1 = LinkedHashSet<String>() // Explicit sig .set("sig", encodeURIComponent(...)) & high-confidence decodeURIComponent
        val tier2 = LinkedHashSet<String>() // General .set(..., encodeURIComponent(...))
        val tier3 = LinkedHashSet<String>() // Standalone encodeURIComponent(...) & remaining decodeURIComponent(...)
        val tier4 = LinkedHashSet<String>() // Cipher body definitions (1-arg or 2-arg split/reverse/splice/join)

        // 0. Modern es6-tcl XOR sig dispatcher (`var jX={lL:function(a,b){var c=a[0];a[0]=a[b%a...];a[b%a...]=c}...}`)
        val swapHelperM = Pattern.compile("""a\[0\]\s*=\s*a\[b\s*%\s*a(?:\.|\[)""").matcher(jsCode)
        val sigHelperNames = LinkedHashSet<String>()
        while (swapHelperM.find() && sigHelperNames.size < 8) {
            val preStart = (swapHelperM.start() - 240).coerceAtLeast(0)
            val preSlice = jsCode.substring(preStart, swapHelperM.start())
            val declM = Pattern.compile("""\bvar\s+([a-zA-Z_$][a-zA-Z0-9_$]*)\s*=\s*\{""").matcher(preSlice)
            var lastDecl: String? = null
            while (declM.find()) {
                lastDecl = declM.group(1)
            }
            if (!lastDecl.isNullOrBlank()) sigHelperNames += lastDecl
        }
        for (hName in sigHelperNames) {
            val qH = Pattern.quote(hName)
            for (tbl in tables) {
                val splitIdx = tbl.entries.indexOf("split")
                val emptyIdx = tbl.entries.indexOf("")
                if (splitIdx < 0 || emptyIdx < 0) continue
                val qTbl = Pattern.quote(tbl.varName)
                val hUseM = Pattern.compile("""\b$qH\[\s*$qTbl\[\s*([a-zA-Z0-9_$]+)\s*\^\s*(\d+)\s*\]\s*\]""").matcher(jsCode)
                while (hUseM.find() && tier0.size < 8) {
                    val xorVar = hUseM.group(1) ?: continue
                    val qVar = Pattern.quote(xorVar)
                    val wStart = (hUseM.start() - 260).coerceAtLeast(0)
                    val wEnd = (hUseM.end() + 260).coerceAtMost(jsCode.length)
                    val win = jsCode.substring(wStart, wEnd)
                    val splitM = Pattern.compile("""\[\s*$qTbl\[\s*$qVar\s*\^\s*(\d+)\s*\]\s*\]\(\s*$qTbl\[\s*$qVar\s*\^\s*(\d+)\s*\]\s*\)""").matcher(win)
                    if (splitM.find()) {
                        val n1 = splitM.group(1)?.toIntOrNull() ?: continue
                        val n2 = splitM.group(2)?.toIntOrNull() ?: continue
                        val xorVal = splitIdx xor n1
                        if (xorVal == (emptyIdx xor n2)) {
                            val fnName = findEnclosingDispatcherFnBefore(jsCode, hUseM.start()) ?: continue
                            tier0 += buildSigXorProbeExpr(fnName, xorVal)
                        }
                    }
                }
            }
        }

        val sigKeyTokens = mutableListOf("\"sig\"", "'sig'", "\"signature\"", "'signature'")
        val sigKeyRefs = mutableListOf("""["']sig["']""", """["']signature["']""")
        for (tbl in tables) {
            val qTbl = Pattern.quote(tbl.varName)
            tbl.entries.forEachIndexed { i, entry ->
                if (entry == "sig" || entry == "signature") {
                    sigKeyTokens += "${tbl.varName}[$i]"
                    sigKeyRefs += """$qTbl\[$i\]"""
                }
            }
        }

        // 1. Scan all `encodeURIComponent(...)` sites using balanced-paren matching
        var encIdx = 0
        while (encIdx < jsCode.length && (tier1.size + tier2.size + tier3.size) < 32) {
            val found = jsCode.indexOf("encodeURIComponent(", encIdx)
            if (found < 0) break
            encIdx = found + 19
            if (found > 0 && isIdentOrMemberChar(jsCode[found - 1]) && jsCode[found - 1] != '.') continue
            val encOpen = found + "encodeURIComponent".length
            val encClose = findMatchingParen(jsCode, encOpen, maxSpan = 1200)
            if (encClose <= encOpen + 2) continue

            val inside = jsCode.substring(encOpen + 1, encClose).trim()
            val innerOpen = inside.indexOf('(')
            val callOpenInInside = if (inside.startsWith("(")) {
                val gClose = findMatchingParen(inside, 0, maxSpan = 160)
                if (gClose > 0) inside.indexOf('(', gClose + 1) else -1
            } else {
                innerOpen
            }
            if (callOpenInInside in 1 until inside.length - 1) {
                val callClose = findMatchingParen(inside, callOpenInInside, maxSpan = 1000)
                if (callClose == inside.length - 1) {
                    val callable = extractCallableBeforeOpenParen(inside, callOpenInInside)
                    val argsText = inside.substring(callOpenInInside + 1, callClose)
                    val parsedArgs = parseOptionalCallArgs(argsText)
                    if (callable != null && parsedArgs != null) {
                        val candidate = wrapWithOptionalArg(callable, parsedArgs.first, parsedArgs.second)
                        val preSlice = jsCode.substring((found - 120).coerceAtLeast(0), found)
                        val hasSet = preSlice.contains(".set(")
                        val hasSigKey = sigKeyTokens.any { preSlice.contains(it) }
                        when {
                            hasSet && hasSigKey -> tier1 += candidate
                            hasSet -> tier2 += candidate
                            else -> tier3 += candidate
                        }
                    }
                }
            }
        }

        // 2. Scan all `decodeURIComponent(...)` sites using balanced-paren matching (handles nested parens like `a.get("s")||""`)
        var decIdx = 0
        while (decIdx < jsCode.length && (tier1.size + tier2.size + tier3.size) < 40) {
            val found = jsCode.indexOf("decodeURIComponent(", decIdx)
            if (found < 0) break
            decIdx = found + 19
            if (found > 0 && (jsCode[found - 1].isLetterOrDigit() || jsCode[found - 1] == '_' || jsCode[found - 1] == '$')) continue
            val decOpen = found + "decodeURIComponent".length
            val decClose = findMatchingParen(jsCode, decOpen, maxSpan = 600)
            if (decClose < 0) continue

            // Look backwards from `found` for `outerOpen`
            var p = found - 1
            while (p >= 0 && jsCode[p].isWhitespace()) p--
            if (p < 0) continue
            var preArg: String? = null
            val outerOpen: Int
            if (jsCode[p] == ',') {
                p--
                while (p >= 0 && jsCode[p].isWhitespace()) p--
                val dEnd = p
                while (p >= 0 && jsCode[p].isDigit()) p--
                val dStart = p + 1
                if (dStart > dEnd) continue
                preArg = jsCode.substring(dStart, dEnd + 1)
                while (p >= 0 && jsCode[p].isWhitespace()) p--
                if (p < 0 || jsCode[p] != '(') continue
                outerOpen = p
            } else if (jsCode[p] == '(') {
                outerOpen = p
            } else {
                continue
            }

            // Look forwards from `decClose + 1` for closing `)` (with optional `, 42`)
            var q = decClose + 1
            while (q < jsCode.length && jsCode[q].isWhitespace()) q++
            if (q >= jsCode.length) continue
            var postArg: String? = null
            if (jsCode[q] == ',') {
                q++
                while (q < jsCode.length && jsCode[q].isWhitespace()) q++
                val dStart = q
                while (q < jsCode.length && jsCode[q].isDigit()) q++
                if (q == dStart) continue
                postArg = jsCode.substring(dStart, q)
                while (q < jsCode.length && jsCode[q].isWhitespace()) q++
            }
            if (q >= jsCode.length || jsCode[q] != ')') continue

            val callable = extractCallableBeforeOpenParen(jsCode, outerOpen) ?: continue
            val candidate = wrapWithOptionalArg(callable, preArg, postArg)
            val ctxSlice = jsCode.substring(
                (outerOpen - 160).coerceAtLeast(0),
                (q + 160).coerceAtMost(jsCode.length)
            )
            val isSigContext = ctxSlice.contains("encodeURIComponent") ||
                ctxSlice.contains(".set(") ||
                sigKeyTokens.any { ctxSlice.contains(it) }
            if (isSigContext) {
                tier1 += candidate
            } else {
                tier3 += candidate
            }
        }

        // 3. Cipher function bodies (`a = a.split("")` OR `W[split](W[empty])`) supporting 1-arg or 2-arg defs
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
        val bodyPatterns = listOf(
            // 1-arg: fn = (a) => { a = a.split("") ... } or function fn(a) { a = a.split("") ... }
            Pattern.compile("""(?:var\s+|let\s+|const\s+)?([a-zA-Z0-9_$.]+)\s*=\s*(?:function\s*)?\(\s*([a-zA-Z0-9_$]+)\s*\)\s*(?:=>)?\s*\{\s*(?:return\s+)?\2\s*(?:=\s*\2)?(?:$splitUnion)"""),
            Pattern.compile("""function\s+([a-zA-Z0-9_$]+)\(\s*([a-zA-Z0-9_$]+)\s*\)\s*\{\s*(?:return\s+)?\2\s*(?:=\s*\2)?(?:$splitUnion)""")
        )
        for (p in bodyPatterns) {
            val m = p.matcher(jsCode)
            while (m.find() && tier4.size < 8) {
                val candidate = m.group(1)?.trim()?.takeIf { it.isNotBlank() && !isIgnoredGlobalCallable(it) }
                if (candidate != null) tier4 += candidate
            }
        }
        // 2-arg cipher body where 2nd arg is split: `(k, a) => { a = a.split("")... }`
        val twoArgBody = Pattern.compile(
            """(?:var\s+|let\s+|const\s+)?([a-zA-Z0-9_$.]+)\s*=\s*(?:function\s*)?\(\s*[a-zA-Z0-9_$]+\s*,\s*([a-zA-Z0-9_$]+)\s*\)\s*(?:=>)?\s*\{\s*\2\s*=\s*\2(?:$splitUnion)"""
        ).matcher(jsCode)
        while (twoArgBody.find() && tier4.size < 12) {
            val fnName = twoArgBody.group(1)?.trim()?.takeIf { it.isNotBlank() && !isIgnoredGlobalCallable(it) }
            if (fnName != null) {
                tier4 += "function(__s){return $fnName(0,__s);}"
            }
        }

        val combined = LinkedHashSet<String>(28)
        for (set in listOf(tier0, tier1, tier2, tier3, tier4)) {
            for (item in set) {
                if (combined.size >= 28) break
                if (isValidJsCandidateExpr(item)) {
                    combined += item
                }
            }
        }
        return combined.toList()
    }

    internal fun findSigExpression(jsCode: String, tables: List<ParsedStringTable> = extractStringTables(jsCode)): String? =
        findSigCandidates(jsCode, tables).firstOrNull()

    private fun extractEnclosingFunctionsForMarkers(
        jsCode: String,
        markerPositions: List<Int>,
        out: MutableSet<String>,
        maxOut: Int = 16
    ) {
        val fnAssign = Pattern.compile(
            """([a-zA-Z0-9_$.]+)\s*=\s*(\[)?\s*(?:function\s*\(\s*[a-zA-Z0-9_$]+(?:\s*,\s*[a-zA-Z0-9_$]+)?\s*\)|\(\s*[a-zA-Z0-9_$]+(?:\s*,\s*[a-zA-Z0-9_$]+)?\s*\)\s*=>|[a-zA-Z0-9_$]+\s*=>)\s*\{"""
        )
        val fnDecl = Pattern.compile(
            """\bfunction\s+([a-zA-Z0-9_$]+)\s*\(\s*[a-zA-Z0-9_$]+(?:\s*,\s*[a-zA-Z0-9_$]+)?\s*\)\s*\{"""
        )
        val arrayHolderPat = Pattern.compile("""([a-zA-Z0-9_$.]+)\s*=\s*\[\s*([a-zA-Z0-9_$]+)\s*\]""")

        for (markerIdx in markerPositions) {
            if (out.size >= maxOut) break
            val lookbackStart = (markerIdx - 24_000).coerceAtLeast(0)
            val slice = jsCode.substring(lookbackStart, markerIdx)

            // Record `(offsetInSlice, expr, rawName)` for both assignments & declarations
            val foundDefs = mutableListOf<Triple<Int, String, String>>()
            val m1 = fnAssign.matcher(slice)
            while (m1.find()) {
                val name = m1.group(1)?.trim().orEmpty()
                if (name.isBlank() || isIgnoredGlobalCallable(name)) continue
                val isArr = !m1.group(2).isNullOrBlank()
                val expr = if (isArr) "${name}[0]" else name
                foundDefs += Triple(m1.start(), expr, name)
            }
            val m2 = fnDecl.matcher(slice)
            while (m2.find()) {
                val name = m2.group(1)?.trim().orEmpty()
                if (name.isBlank() || isIgnoredGlobalCallable(name)) continue
                foundDefs += Triple(m2.start(), name, name)
            }
            if (foundDefs.isEmpty()) continue

            val lookAheadEnd = (markerIdx + 8000).coerceAtMost(jsCode.length)
            val aheadSlice = jsCode.substring(markerIdx, lookAheadEnd)
            val holderMap = mutableMapOf<String, String>()
            val hm = arrayHolderPat.matcher(aheadSlice)
            while (hm.find()) {
                val holder = hm.group(1)?.trim().orEmpty()
                val inner = hm.group(2)?.trim().orEmpty()
                if (holder.isNotBlank() && inner.isNotBlank()) {
                    holderMap[inner] = "${holder}[0]"
                }
            }

            // Walk nearest-first (and try arrayHolder wrapper + direct fn expression, up to 8 enclosing defs per marker)
            val sortedNearest = foundDefs.sortedByDescending { it.first }.take(8)
            for ((_, expr, rawName) in sortedNearest) {
                holderMap[rawName]?.let { if (out.size < maxOut) out += it }
                if (out.size < maxOut) out += expr
            }
        }
    }

    internal fun findNCandidates(jsCode: String, tables: List<ParsedStringTable> = extractStringTables(jsCode)): List<String> {
        val tier0 = LinkedHashSet<String>() // Modern es6-tcl XOR n-challenge via `new Date(tbl[v^NUM])` 1969/1970 ISO timestamps
        val tier1 = LinkedHashSet<String>() // Explicit .get("n") / .set("n", ...) patterns
        val tier2 = LinkedHashSet<String>() // Window calls around .get(nKey) / .set(nKey, ...) / String.fromCharCode(110)
        val tier3 = LinkedHashSet<String>() // Enclosing functions around `enhanced_except_` (direct or string table)
        val tier4 = LinkedHashSet<String>() // Window around `alr` & structural `catch(e){return ... + a}` fallback

        // 0a. Modern es6-tcl outer VM n-challenge dispatcher:
        // e.g. `var k=c[g.d[f^6733]](g.d[f^7020]); ... try{l=g.pp(2,f^4569,l)}catch(m){h=g.d[f^4679]+c;break a}`
        val vmCatchPat = Pattern.compile(
            """catch\s*\(\s*[a-zA-Z0-9_$]+\s*\)\s*\{\s*[a-zA-Z0-9_$]+\s*=\s*([a-zA-Z0-9_$.]+)\[\s*[a-zA-Z0-9_$]+\s*\^\s*\d+\s*\]\s*\+\s*[a-zA-Z0-9_$]+\s*;\s*break\b"""
        )
        val vmCatchM = vmCatchPat.matcher(jsCode)
        while (vmCatchM.find() && tier0.size < 8) {
            val tblName = vmCatchM.group(1)?.trim() ?: continue
            val tbl = tables.firstOrNull { it.varName == tblName } ?: continue
            val splitIdx = tbl.entries.indexOf("split")
            val emptyIdx = tbl.entries.indexOf("")
            if (splitIdx < 0 || emptyIdx < 0) continue

            val lookbackStart = (vmCatchM.start() - 4200).coerceAtLeast(0)
            val slice = jsCode.substring(lookbackStart, vmCatchM.start())
            val qTbl = Pattern.quote(tblName)
            val splitXorM = Pattern.compile(
                """\[\s*$qTbl\[\s*([a-zA-Z0-9_$]+)\s*\^\s*(\d+)\s*\]\s*\]\(\s*$qTbl\[\s*\1\s*\^\s*(\d+)\s*\]\s*\)"""
            ).matcher(slice)
            var matchedXor: Int? = null
            var matchedPosInSlice = -1
            while (splitXorM.find()) {
                val n1 = splitXorM.group(2)?.toIntOrNull() ?: continue
                val n2 = splitXorM.group(3)?.toIntOrNull() ?: continue
                val candidateXor = splitIdx xor n1
                if (candidateXor == (emptyIdx xor n2)) {
                    matchedXor = candidateXor
                    matchedPosInSlice = splitXorM.start()
                    break
                }
            }
            if (matchedXor != null) {
                val markerPos = lookbackStart + matchedPosInSlice
                val fnName = findEnclosingDispatcherFnBefore(jsCode, markerPos)
                if (fnName != null) {
                    tier0 += buildNXorProbeExpr(fnName, matchedXor)
                }
            }
        }

        // 0b. Modern es6-tcl `new Date(g.d[v^NUM])` ISO 1969/1970 timestamp table lookup
        val isoDateRegex = Regex("""^(?:1969|1970)-\d\d-\d\dT""")
        for (tbl in tables) {
            val dateIndices = tbl.entries.mapIndexedNotNull { idx, entry ->
                if (isoDateRegex.containsMatchIn(entry)) idx else null
            }
            if (dateIndices.isEmpty()) continue
            val qTbl = Pattern.quote(tbl.varName)
            val dateCallM = Pattern.compile("""new\s+Date\(\s*$qTbl\[\s*([a-zA-Z0-9_$]+)\s*\^\s*(\d+)\s*\]\s*\)""").matcher(jsCode)
            val seenBuckets = HashSet<Int>()
            while (dateCallM.find() && tier0.size < 8) {
                val bucket = dateCallM.start() / 4000
                if (!seenBuckets.add(bucket)) continue
                val varName = dateCallM.group(1) ?: continue
                val firstNum = dateCallM.group(2)?.toIntOrNull() ?: continue
                val qVar = Pattern.quote(varName)
                val wStart = (dateCallM.start() - 1600).coerceAtLeast(0)
                val wEnd = (dateCallM.end() + 1600).coerceAtMost(jsCode.length)
                val win = jsCode.substring(wStart, wEnd)
                val allNums = mutableListOf<Int>()
                val allDateM = Pattern.compile("""new\s+Date\(\s*$qTbl\[\s*$qVar\s*\^\s*(\d+)\s*\]\s*\)""").matcher(win)
                while (allDateM.find()) {
                    allDateM.group(1)?.toIntOrNull()?.let { allNums += it }
                }
                var solvedXor: Int? = null
                for (dIdx in dateIndices) {
                    val candXor = dIdx xor firstNum
                    val allValid = allNums.all { c2 ->
                        val resolvedIdx = candXor xor c2
                        resolvedIdx in tbl.entries.indices && isoDateRegex.containsMatchIn(tbl.entries[resolvedIdx])
                    }
                    if (allValid) {
                        solvedXor = candXor
                        break
                    }
                }
                if (solvedXor != null) {
                    val fnName = findEnclosingDispatcherFnBefore(jsCode, dateCallM.start()) ?: continue
                    tier0 += buildNXorProbeExpr(fnName, solvedXor)
                }
            }
        }

        val nKeyRefs = mutableListOf(
            """["']n["']""",
            """["']\\x6e["']""",
            """["']\\u006e["']""",
            """String\.fromCharCode\(\s*110\s*\)"""
        )
        for (tbl in tables) {
            val qTbl = Pattern.quote(tbl.varName)
            tbl.entries.forEachIndexed { i, entry ->
                if (entry == "n") {
                    nKeyRefs += """$qTbl\[$i\]"""
                }
            }
        }
        val nKeyUnion = nKeyRefs.joinToString("|")

        // 1. Classic & modern `.get("n")` / `.set("n", ...)` patterns
        val getNPatterns = listOf(
            Pattern.compile("""\.get\(\s*(?:$nKeyUnion)\s*\)\s*\)\s*&&\s*\(\s*([a-zA-Z0-9_$]+)\s*=\s*(?:\(\s*0\s*,\s*([a-zA-Z0-9_$.]+)\s*\)|([a-zA-Z0-9_$.]+(?:\[\d+\])?))\s*\(\s*(?:(\d+)\s*,\s*)?\1(?:\s*,\s*(\d+))?\s*\)"""),
            Pattern.compile("""([a-zA-Z0-9_$]+)\s*=\s*[a-zA-Z0-9_$]+\.get\(\s*(?:$nKeyUnion)\s*\)\s*\)\s*&&\s*\(\s*\1\s*=\s*(?:\(\s*0\s*,\s*([a-zA-Z0-9_$.]+)\s*\)|([a-zA-Z0-9_$.]+(?:\[\d+\])?))\s*\(\s*(?:(\d+)\s*,\s*)?\1(?:\s*,\s*(\d+))?\s*\)""", Pattern.DOTALL),
            Pattern.compile("""([a-zA-Z0-9_$]+)\s*=\s*[a-zA-Z0-9_$]+\.get\(\s*(?:$nKeyUnion)\s*\)[\s\S]{0,120}?\1\s*=\s*(?:\(\s*0\s*,\s*([a-zA-Z0-9_$.]+)\s*\)|([a-zA-Z0-9_$.]+(?:\[\d+\])?))\s*\(\s*(?:(\d+)\s*,\s*)?\1(?:\s*,\s*(\d+))?\s*\)[\s\S]{0,80}?\.set\(\s*(?:$nKeyUnion)\s*,\s*\1"""),
            // Direct `.set("n", FN(b))` or `.set("n", (0,g.FN)(42, b))`
            Pattern.compile("""\.set\(\s*(?:$nKeyUnion)\s*,\s*(?:\(\s*0\s*,\s*([a-zA-Z0-9_$.]+)\s*\)|([a-zA-Z0-9_$.]+(?:\[\d+\])?))\s*\(\s*(?:(\d+)\s*,\s*)?[a-zA-Z0-9_$]+(?:\s*,\s*(\d+))?\s*\)\s*\)""")
        )
        for ((idx, p) in getNPatterns.withIndex()) {
            val m = p.matcher(jsCode)
            while (m.find() && tier1.size < 8) {
                val (gComma, gDirect, preArg, postArg) = if (idx == 3) {
                    listOf(m.group(1), m.group(2), m.group(3), m.group(4))
                } else {
                    listOf(m.group(2), m.group(3), m.group(4), m.group(5))
                }
                val rawFn = gComma?.trim()?.takeIf { it.isNotBlank() }
                    ?: gDirect?.trim()?.takeIf { it.isNotBlank() }
                    ?: continue
                if (isIgnoredGlobalCallable(rawFn)) continue
                val callable = if (!gComma.isNullOrBlank()) "(0,$rawFn)" else rawFn
                tier1 += wrapWithOptionalArg(callable, preArg, postArg)
            }
        }

        // 2. Window scan around `.get(nKey)` and `.set(nKey,` for arbitrary call forms (e.g. `a.set(nKey, FN(a.get(nKey)))` or `FN(42, b)`)
        val nSiteMatcher = Pattern.compile("""\.(?:get|set)\(\s*(?:$nKeyUnion)\b""").matcher(jsCode)
        while (nSiteMatcher.find() && tier2.size < 12) {
            val wStart = (nSiteMatcher.start() - 60).coerceAtLeast(0)
            val wEnd = (nSiteMatcher.end() + 340).coerceAtMost(jsCode.length)
            val slice = jsCode.substring(wStart, wEnd)
            val callMatcher = Pattern.compile("""(?:\(\s*0\s*,\s*([a-zA-Z0-9_$.]+(?:\[\d+\])?)\s*\)|([a-zA-Z0-9_$.]+(?:\[\d+\])?))\s*\(""").matcher(slice)
            while (callMatcher.find() && tier2.size < 12) {
                val gComma = callMatcher.group(1)?.trim()
                val gDirect = callMatcher.group(2)?.trim()
                val rawFn = gComma?.takeIf { it.isNotBlank() } ?: gDirect?.takeIf { it.isNotBlank() } ?: continue
                if (isIgnoredGlobalCallable(rawFn)) continue
                val openIdx = callMatcher.end() - 1
                val closeIdx = findMatchingParen(slice, openIdx, maxSpan = 220)
                if (closeIdx <= openIdx) continue
                val argsText = slice.substring(openIdx + 1, closeIdx)
                val parsedArgs = parseOptionalCallArgs(argsText) ?: continue
                val callable = if (!gComma.isNullOrBlank()) "(0,$rawFn)" else rawFn
                tier2 += wrapWithOptionalArg(callable, parsedArgs.first, parsedArgs.second)
            }
        }

        // 3. `enhanced_except_` marker scan (outside string tables + array/split table references)
        val enhPositions = mutableListOf<Int>()
        var searchFrom = 0
        while (searchFrom < jsCode.length) {
            val idx = jsCode.indexOf("enhanced_except_", searchFrom)
            if (idx < 0) break
            val insideStringTable = tables.any { idx in it.startOffset..it.endOffset }
            if (!insideStringTable) {
                enhPositions += idx
            }
            searchFrom = idx + 16
        }
        for (tbl in tables) {
            val qTbl = Pattern.quote(tbl.varName)
            tbl.entries.forEachIndexed { idx, entry ->
                if (entry.contains("enhanced_except_")) {
                    val refM = Pattern.compile("""$qTbl\[$idx\]""").matcher(jsCode)
                    while (refM.find() && enhPositions.size < 8) {
                        enhPositions += refM.start()
                    }
                }
            }
        }
        if (enhPositions.isNotEmpty()) {
            extractEnclosingFunctionsForMarkers(jsCode, enhPositions, tier3, maxOut = 16)
        }

        // 4. `alr` URL-builder window & structural `catch(e){return ... + param}` fallback
        val alrKeys = mutableListOf("""["']alr["']""")
        for (tbl in tables) {
            val qTbl = Pattern.quote(tbl.varName)
            tbl.entries.forEachIndexed { i, entry ->
                if (entry == "alr") alrKeys += """$qTbl\[$i\]"""
            }
        }
        val alrM = Pattern.compile("""\.set\(\s*(?:${alrKeys.joinToString("|")})\s*,""").matcher(jsCode)
        while (alrM.find() && tier4.size < 10) {
            val wStart = (alrM.start() - 500).coerceAtLeast(0)
            val wEnd = (alrM.end() + 500).coerceAtMost(jsCode.length)
            val slice = jsCode.substring(wStart, wEnd)
            val getAssign = Pattern.compile("""([a-zA-Z0-9_$]+)\s*=\s*[a-zA-Z0-9_$]+\.get\([^)]+\)[\s\S]{0,120}?\1\s*=\s*(?:\(\s*0\s*,\s*([a-zA-Z0-9_$.]+)\s*\)|([a-zA-Z0-9_$.]+(?:\[\d+\])?))\s*\(\s*(?:(\d+)\s*,\s*)?\1(?:\s*,\s*(\d+))?\s*\)""")
                .matcher(slice)
            while (getAssign.find() && tier4.size < 10) {
                val gComma = getAssign.group(2)?.trim()
                val gDirect = getAssign.group(3)?.trim()
                val rawFn = gComma?.takeIf { it.isNotBlank() } ?: gDirect?.takeIf { it.isNotBlank() } ?: continue
                if (isIgnoredGlobalCallable(rawFn)) continue
                val callable = if (!gComma.isNullOrBlank()) "(0,$rawFn)" else rawFn
                tier4 += wrapWithOptionalArg(callable, getAssign.group(4), getAssign.group(5))
            }
        }

        val catchPositions = mutableListOf<Int>()
        val catchM = Pattern.compile("""\}\s*catch\s*\(\s*[a-zA-Z0-9_$]+\s*\)\s*\{\s*return\s+[^;}{]{1,90}\+\s*[a-zA-Z0-9_$]+\s*[;\}]""")
            .matcher(jsCode)
        while (catchM.find() && catchPositions.size < 6) {
            catchPositions += catchM.start()
        }
        if (catchPositions.isNotEmpty()) {
            extractEnclosingFunctionsForMarkers(jsCode, catchPositions, tier4, maxOut = 14)
        }

        val combined = LinkedHashSet<String>(28)
        for (set in listOf(tier0, tier1, tier2, tier3, tier4)) {
            for (item in set) {
                if (combined.size >= 28) break
                if (isValidJsCandidateExpr(item)) {
                    combined += item
                }
            }
        }
        return combined.toList()
    }

    internal fun findNExpression(jsCode: String, tables: List<ParsedStringTable> = extractStringTables(jsCode)): String? =
        findNCandidates(jsCode, tables).firstOrNull()

    private fun summarizeCandidateLabel(expr: String): String {
        val xorMatch = Regex("""^\(function\(\)\{var __fn=([^,]+),__x=(\d+),""").find(expr)
        if (xorMatch != null) {
            return "${xorMatch.groupValues[1]}^${xorMatch.groupValues[2]}"
        }
        return if (expr.length <= 72) expr else expr.take(69) + "..."
    }

    private fun quoteJsString(s: String): String = buildString(s.length + 8) {
        append('"')
        for (c in s) {
            when (c) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '<' -> append("\\u003C")
                '>' -> append("\\u003E")
                else -> append(c)
            }
        }
        append('"')
    }

    internal fun instrumentPlayerJs(jsCode: String): InstrumentedPlayerJs {
        val tables = extractStringTables(jsCode)
        val sigCandidates = findSigCandidates(jsCode, tables)
        val nCandidates = findNCandidates(jsCode, tables)
        val sigExpr = sigCandidates.firstOrNull()
        val nExpr = nCandidates.firstOrNull()
        if (sigExpr == null && nExpr == null) {
            return InstrumentedPlayerJs(jsCode, null, null, 0, 0, false)
        }

        val exportSnippet = buildString {
            if (sigCandidates.isNotEmpty()) {
                val thunks = sigCandidates.joinToString(",") { expr -> "function(){return $expr;}" }
                val names = sigCandidates.joinToString(",") { expr -> quoteJsString(summarizeCandidateLabel(expr)) }
                append(";try{(function(){")
                append("var __ts=\"A1b2C3d4E5f6G7h8I9j0K_L-M.N1O2P3Q4R5S6T7U8V9W0X_Y-Z.a1b2c3d4e5f6g7h8i9j0k_l-m.n1o\";")
                append("var __c=[$thunks];")
                append("var __n=[$names];")
                append("var __fb=null,__fbn=null,__fe=null;")
                append("for(var __i=0;__i<__c.length;__i++){try{")
                append("var __f=__c[__i]();if(typeof __f!=='function')continue;")
                append("var __o=__f(__ts);")
                append("if(!__fb&&typeof __o==='string'&&__o.length>0){__fb=__f;__fbn=__n[__i];}")
                append("if(typeof __o==='string'&&__o.length>=40&&__o.length<=__ts.length&&__o!==__ts){")
                append("var __ok=true;for(var __k=0;__k<__o.length;__k++){if(__ts.indexOf(__o.charAt(__k))===-1){__ok=false;break;}}")
                append("if(__ok){window.__ytSigFn=__f;window.__ytSigExprUsed=__n[__i];return;}")
                append("}")
                append("}catch(__e){if(!__fe)__fe=__n[__i]+':'+String(__e);}}")
                append("if(__fb){window.__ytSigFn=__fb;window.__ytSigExprUsed=__fbn+'(unverified)';}")
                append("else if(__fe){window.__ytSigFail=__fe;}")
                append("})();}catch(__ovt_e1){window.__ytExportErr=(window.__ytExportErr?window.__ytExportErr+';':'')+String(__ovt_e1);}")
            }
            if (nCandidates.isNotEmpty()) {
                val thunks = nCandidates.joinToString(",") { expr -> "function(){return $expr;}" }
                val names = nCandidates.joinToString(",") { expr -> quoteJsString(summarizeCandidateLabel(expr)) }
                append(";try{(function(){")
                append("var __tn=\"aBcDeFgHiJkLmNoP\";")
                append("var __c=[$thunks];")
                append("var __n=[$names];")
                append("var __fb=null,__fbn=null,__fe=null;")
                append("for(var __i=0;__i<__c.length;__i++){try{")
                append("var __f=__c[__i]();if(typeof __f!=='function')continue;")
                append("var __o=__f(__tn);")
                append("var __isFbErr=typeof __o==='string'&&(__o.indexOf('enhanced_except_')!==-1||(__o.length>__tn.length&&__o.slice(-__tn.length)===__tn));")
                append("if(!__fb&&typeof __o==='string'&&__o.length>0&&!__isFbErr){__fb=__f;__fbn=__n[__i];}")
                append("if(typeof __o==='string'&&__o.length>=6&&__o.length<=48&&__o!==__tn&&!__isFbErr&&/^[A-Za-z0-9_.-]+$/.test(__o)){")
                append("window.__ytNFn=__f;window.__ytNExprUsed=__n[__i];return;")
                append("}")
                append("}catch(__e){if(!__fe)__fe=__n[__i]+':'+String(__e);}}")
                append("if(__fb){window.__ytNFn=__fb;window.__ytNExprUsed=__fbn+'(unverified)';}")
                append("else if(__fe){window.__ytNFail=__fe;}")
                append("})();}catch(__ovt_e2){window.__ytExportErr=(window.__ytExportErr?window.__ytExportErr+';':'')+String(__ovt_e2);}")
            }
        }

        val iifeClosing = Pattern.compile(
            """\}\s*\)\s*\(\s*(?:this\.)?(?:window\.)?_yt_player(?:\s*\|\|\s*\{\s*\})?\s*\)|\}\s*\(\s*(?:this\.)?(?:window\.)?_yt_player(?:\s*\|\|\s*\{\s*\})?\s*\)\s*\)|\}\s*\.(?:call|apply)\(\s*this\s*,\s*(?:\[\s*)?(?:this\.)?(?:window\.)?_yt_player(?:\s*\|\|\s*\{\s*\})?(?:\s*\])?\s*\)\s*\)?"""
        )
        val tailStart = (jsCode.length - 8192).coerceAtLeast(0)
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

        val iifeFound = lastIifeStart > 0
        val patched = if (iifeFound) {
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
            nExpr = nExpr,
            sigCandidateCount = sigCandidates.size,
            nCandidateCount = nCandidates.size,
            iifeInjected = iifeFound
        )
    }

    private fun resolveActiveWebView(): WebView? {
        webViewRef.get()?.takeIf { hostAttached.get() }?.let { return it }
        val ctx = appContextRef.get() ?: return null
        ensureInitialized(ctx)
        return webViewRef.get()?.takeIf { hostAttached.get() }
    }

    fun ensureLoaded(playerJsPath: String, rawJsCode: String): Boolean {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            lastDiagStatus = "skipped (called on main thread)"
            return false
        }
        val wv = resolveActiveWebView() ?: run {
            lastDiagStatus = "unavailable (webViewRef=${webViewRef.get() != null}, hostAttached=${hostAttached.get()})"
            return false
        }

        engineLock.withLock {
            val lockedWv = resolveActiveWebView() ?: wv
            if (loadedPlayerJsPath == playerJsPath && (hasSigFn || hasNFn)) {
                return true
            }
            lastRuntimeDiag = ""
            lastNRuntimeDiag = ""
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
                      window.__ytSigExprUsed = null;
                      window.__ytNExprUsed = null;
                      window.__ytSigFail = null;
                      window.__ytNFail = null;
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
                    lockedWv.loadDataWithBaseURL(
                        "https://www.youtube.com/robots.txt",
                        html,
                        "text/html",
                        "utf-8",
                        null
                    )
                }.onFailure { err ->
                    lastDiagStatus = "loadDataErr=${err::class.java.simpleName}"
                    AppErrorLogger.recordError(
                        category = AppErrorCategory.DOWNLOAD,
                        title = "Cipher WebView loadData failed",
                        error = err,
                        dedupeKey = "cipher_webview_load_failed"
                    )
                    latch.countDown()
                }
            }

            val loaded = runCatching { latch.await(12_000L, TimeUnit.MILLISECONDS) }.getOrDefault(false)
            pendingScriptBytes = ByteArray(0)
            if (!loaded) {
                lastDiagStatus = "page load timeout (sigCands=${instrumented.sigCandidateCount}, nCands=${instrumented.nCandidateCount})"
                return false
            }

            var statusRes = evalJsWithStatus(
                lockedWv,
                """JSON.stringify({sig: typeof window.__ytSigFn === 'function', n: typeof window.__ytNFn === 'function', sigUsed: window.__ytSigExprUsed || null, nUsed: window.__ytNExprUsed || null, sigFail: window.__ytSigFail || null, nFail: window.__ytNFail || null, err: window.__ytLoadError || null, expErr: window.__ytExportErr || null})""",
                timeoutMs = 8000L
            )
            if (statusRes.status == EvalStatus.TIMEOUT) {
                runCatching { Thread.sleep(180L) }
                statusRes = evalJsWithStatus(
                    lockedWv,
                    """JSON.stringify({sig: typeof window.__ytSigFn === 'function', n: typeof window.__ytNFn === 'function', sigUsed: window.__ytSigExprUsed || null, nUsed: window.__ytNExprUsed || null, sigFail: window.__ytSigFail || null, nFail: window.__ytNFail || null, err: window.__ytLoadError || null, expErr: window.__ytExportErr || null})""",
                    timeoutMs = 8000L
                )
            }
            if (statusRes.status != EvalStatus.OK || statusRes.value.isNullOrBlank()) {
                loadedPlayerJsPath = null
                hasSigFn = false
                hasNFn = false
                lastDiagStatus = "statusProbe=${statusRes.status.name.lowercase()}${statusRes.errorDetail?.let { "($it)" } ?: ""}"
                return false
            }
            val statusJson = runCatching { JSONObject(statusRes.value) }.getOrNull()
            hasSigFn = statusJson?.optBoolean("sig", false) == true
            hasNFn = statusJson?.optBoolean("n", false) == true
            val sigUsed = statusJson?.optString("sigUsed").orEmpty().takeIf { it.isNotBlank() && it != "null" }
                ?: instrumented.sigExpr
                ?: "none"
            val nUsed = statusJson?.optString("nUsed").orEmpty().takeIf { it.isNotBlank() && it != "null" }
                ?: instrumented.nExpr
                ?: "none"
            val sigFail = statusJson?.optString("sigFail").orEmpty().takeIf { it.isNotBlank() && it != "null" }
            val nFail = statusJson?.optString("nFail").orEmpty().takeIf { it.isNotBlank() && it != "null" }
            val loadErr = statusJson?.optString("err").orEmpty().takeIf { it.isNotBlank() && it != "null" }
            val expErr = statusJson?.optString("expErr").orEmpty().takeIf { it.isNotBlank() && it != "null" }
            loadedPlayerJsPath = if (hasSigFn || hasNFn) playerJsPath else null
            lastDiagStatus = "sig=$hasSigFn(expr=$sigUsed/${instrumented.sigCandidateCount}), " +
                "n=$hasNFn(expr=$nUsed/${instrumented.nCandidateCount}), iife=${instrumented.iifeInjected}" +
                (sigFail?.let { ", sigFail=${it.take(80)}" } ?: "") +
                (nFail?.let { ", nFail=${it.take(80)}" } ?: "") +
                (loadErr?.let { ", loadErr=$it" } ?: "") +
                (expErr?.let { ", expErr=$it" } ?: "")
            return hasSigFn || hasNFn
        }
    }

    private fun invalidateLoadedStateLocked() {
        loadedPlayerJsPath = null
        hasSigFn = false
        hasNFn = false
    }

    fun decipherSignature(playerJsPath: String, rawJsCode: String?, signature: String): String? {
        if (Looper.myLooper() == Looper.getMainLooper()) return null
        val cacheKey = "$playerJsPath|$signature"
        solvedSigCache[cacheKey]?.let { return it }

        if (resolveActiveWebView() == null) {
            lastRuntimeDiag = "sigUnavailable"
            return null
        }
        engineLock.withLock {
            solvedSigCache[cacheKey]?.let { return it }
            if (loadedPlayerJsPath != playerJsPath || !hasSigFn) {
                val js = rawJsCode ?: run {
                    lastRuntimeDiag = "sigNoJs"
                    return null
                }
                if (!ensureLoaded(playerJsPath, js) || !hasSigFn) return null
            }
            val script = "(function(){try{if(!window.__ytSigFn)return 'ERR:NO_SIG_FN';var r=window.__ytSigFn(${JSONObject.quote(signature)});return (r===null||r===undefined)?null:String(r);}catch(e){return 'ERR:'+String(e);}})()"
            var activeWv = resolveActiveWebView() ?: return null
            var evalRes = evalJsWithStatus(activeWv, script, timeoutMs = 3500L)
            if (evalRes.value == "ERR:NO_SIG_FN" && rawJsCode != null) {
                invalidateLoadedStateLocked()
                val reloaded = ensureLoaded(playerJsPath, rawJsCode) && hasSigFn
                if (!reloaded) {
                    lastRuntimeDiag = "sigNoFn(reload=false)"
                    return null
                }
                activeWv = resolveActiveWebView() ?: return null
                evalRes = evalJsWithStatus(activeWv, script, timeoutMs = 3500L)
            }
            if (evalRes.status != EvalStatus.OK) {
                lastRuntimeDiag = "sigEval=${evalRes.status.name.lowercase()}${evalRes.errorDetail?.let { "($it)" } ?: ""}"
                return null
            }
            val result = evalRes.value
            if (result != null && result.startsWith("ERR:")) {
                lastRuntimeDiag = "sigCallErr=${result.removePrefix("ERR:")}"
                return null
            }
            val clean = result?.takeIf { it.isNotBlank() && it != "null" && it != "undefined" }
            if (clean != null) {
                solvedSigCache[cacheKey] = clean
            } else {
                lastRuntimeDiag = "sigEval=blank"
            }
            return clean
        }
    }

    fun decipherBatch(playerJsPath: String, rawJsCode: String?, signatures: List<String>): Map<String, String> {
        if (signatures.isEmpty() || Looper.myLooper() == Looper.getMainLooper()) return emptyMap()
        val distinctSigs = signatures.distinct()
        val out = LinkedHashMap<String, String>(distinctSigs.size)
        val missing = mutableListOf<String>()
        for (s in distinctSigs) {
            val cached = solvedSigCache["$playerJsPath|$s"]
            if (cached != null) out[s] = cached else missing += s
        }
        if (missing.isEmpty()) {
            lastRuntimeDiag = "batch=cached(${out.size}/${distinctSigs.size})"
            return out
        }

        if (resolveActiveWebView() == null) {
            lastRuntimeDiag = "batchUnavailable"
            return out
        }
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
            if (stillMissing.isEmpty()) {
                lastRuntimeDiag = "batch=cached(${out.size}/${distinctSigs.size})"
                return out
            }
            if (loadedPlayerJsPath != playerJsPath || !hasSigFn) {
                val js = rawJsCode ?: run {
                    lastRuntimeDiag = "batchNoJs(miss=${stillMissing.size})"
                    return out
                }
                if (!ensureLoaded(playerJsPath, js) || !hasSigFn) {
                    lastRuntimeDiag = "batchSkip(hasSig=$hasSigFn, miss=${stillMissing.size})"
                    return out
                }
            }
            val arrJson = JSONArray(stillMissing).toString()
            val script = "(function(list){try{if(!window.__ytSigFn)return JSON.stringify({noFn:true,r:[],err:'NO_SIG_FN'});var r=[],err=null;for(var i=0;i<list.length;i++){try{var v=window.__ytSigFn(list[i]);r.push((v===null||v===undefined)?null:String(v));}catch(e){err=String(e);r.push(null);}}return JSON.stringify({r:r,err:err});}catch(e){return JSON.stringify({r:[],err:String(e)});}})($arrJson)"
            var activeWv = resolveActiveWebView() ?: return out
            var evalRes = evalJsWithStatus(activeWv, script, timeoutMs = 4500L)
            var reloadedOnMissingFn = false
            val initialObj = evalRes.value?.let { runCatching { JSONObject(it) }.getOrNull() }
            if (initialObj?.optBoolean("noFn", false) == true && rawJsCode != null) {
                reloadedOnMissingFn = true
                invalidateLoadedStateLocked()
                if (ensureLoaded(playerJsPath, rawJsCode) && hasSigFn) {
                    activeWv = resolveActiveWebView() ?: return out
                    evalRes = evalJsWithStatus(activeWv, script, timeoutMs = 4500L)
                }
            }
            if (evalRes.status != EvalStatus.OK) {
                lastRuntimeDiag = "batchEval=${evalRes.status.name.lowercase()}${evalRes.errorDetail?.let { "($it)" } ?: ""}"
                return out
            }
            val resultJson = evalRes.value
            val obj = resultJson?.let { runCatching { JSONObject(it) }.getOrNull() }
            if (obj == null) {
                lastRuntimeDiag = "batchEval=invalidJson(len=${resultJson?.length ?: 0})"
                return out
            }
            val parsed = obj.optJSONArray("r")
            val errMsg = obj.optString("err").orEmpty().takeIf { it.isNotBlank() && it != "null" }
            var solvedInBatch = 0
            if (parsed != null) {
                for (i in 0 until minOf(stillMissing.size, parsed.length())) {
                    val solved = parsed.optString(i).takeIf { !parsed.isNull(i) && it.isNotBlank() } ?: continue
                    val orig = stillMissing[i]
                    solvedSigCache["$playerJsPath|$orig"] = solved
                    out[orig] = solved
                    solvedInBatch++
                }
            }
            val cacheHits = out.size - solvedInBatch
            lastRuntimeDiag = buildString {
                append("batch=$solvedInBatch/${stillMissing.size}")
                if (cacheHits > 0) append("+cached($cacheHits)")
                if (reloadedOnMissingFn) append("[reloaded]")
                if (errMsg != null) append("(err=$errMsg)")
            }
            return out
        }
    }

    fun transformNParam(playerJsPath: String, rawJsCode: String?, nValue: String): String? {
        if (nValue.isBlank() || Looper.myLooper() == Looper.getMainLooper()) return null
        val cacheKey = "$playerJsPath|$nValue"
        solvedNCache[cacheKey]?.let { return it }

        if (resolveActiveWebView() == null) {
            lastNRuntimeDiag = "nUnavailable"
            return null
        }
        engineLock.withLock {
            solvedNCache[cacheKey]?.let { return it }
            if (loadedPlayerJsPath != playerJsPath || !hasNFn) {
                val js = rawJsCode ?: run {
                    lastNRuntimeDiag = "nNoJs"
                    return null
                }
                if (!ensureLoaded(playerJsPath, js) || !hasNFn) return null
            }
            val script = "(function(){try{if(!window.__ytNFn)return 'ERR:NO_N_FN';var r=window.__ytNFn(${JSONObject.quote(nValue)});return (r===null||r===undefined)?null:String(r);}catch(e){return 'ERR:'+String(e);}})()"
            var activeWv = resolveActiveWebView() ?: return null
            var evalRes = evalJsWithStatus(activeWv, script, timeoutMs = 3500L)
            if (evalRes.value == "ERR:NO_N_FN" && rawJsCode != null) {
                invalidateLoadedStateLocked()
                val reloaded = ensureLoaded(playerJsPath, rawJsCode) && hasNFn
                if (!reloaded) {
                    lastNRuntimeDiag = "nNoFn(reload=false)"
                    return null
                }
                activeWv = resolveActiveWebView() ?: return null
                evalRes = evalJsWithStatus(activeWv, script, timeoutMs = 3500L)
            }
            if (evalRes.status != EvalStatus.OK) {
                lastNRuntimeDiag = "nEval=${evalRes.status.name.lowercase()}${evalRes.errorDetail?.let { "($it)" } ?: ""}"
                return null
            }
            val result = evalRes.value
            if (result != null && result.startsWith("ERR:")) {
                lastNRuntimeDiag = "nErr=${result.removePrefix("ERR:")}"
                return null
            }
            if (result.isNullOrBlank() || result == "null" || result == "undefined") {
                lastNRuntimeDiag = "n=blank"
                return null
            }
            if (result.startsWith("enhanced_except_") || (result.length > nValue.length && result.endsWith(nValue))) {
                lastNRuntimeDiag = "n=rejected(${result.take(28)})"
                return null
            }
            lastNRuntimeDiag = if (result == nValue) "n=unchanged" else "n=ok"
            solvedNCache[cacheKey] = result
            return result
        }
    }

    internal enum class EvalStatus { OK, JS_NULL, TIMEOUT, DISPATCH_ERROR }

    internal data class EvalResult(
        val status: EvalStatus,
        val value: String?,
        val errorDetail: String? = null
    )

    private fun evalJsWithStatus(webView: WebView, script: String, timeoutMs: Long): EvalResult {
        val latch = CountDownLatch(1)
        val resultRef = AtomicReference<EvalResult?>(null)
        mainHandler.post {
            runCatching {
                webView.evaluateJavascript(script) { raw ->
                    val decoded = decodeEvalResult(raw)
                    if (decoded == null) {
                        resultRef.set(EvalResult(EvalStatus.JS_NULL, null, raw?.take(32)))
                    } else {
                        resultRef.set(EvalResult(EvalStatus.OK, decoded))
                    }
                    latch.countDown()
                }
            }.onFailure { err ->
                resultRef.set(EvalResult(EvalStatus.DISPATCH_ERROR, null, err::class.java.simpleName))
                AppErrorLogger.recordError(
                    category = AppErrorCategory.DOWNLOAD,
                    title = "Cipher WebView JS eval dispatch failed",
                    error = err,
                    dedupeKey = "cipher_webview_eval_failed"
                )
                latch.countDown()
            }
        }
        val completed = runCatching { latch.await(timeoutMs, TimeUnit.MILLISECONDS) }.getOrDefault(false)
        if (!completed) {
            return EvalResult(EvalStatus.TIMEOUT, null, "${timeoutMs}ms")
        }
        return resultRef.get() ?: EvalResult(EvalStatus.JS_NULL, null)
    }

    internal fun decodeEvalResult(raw: String?): String? {
        if (raw == null || raw == "null" || raw == "undefined") return null
        return runCatching {
            val value = JSONTokener(raw).nextValue()
            if (value == null || value == JSONObject.NULL) null else value.toString()
        }.getOrNull()
    }
}
