package com.example.data.media

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Log
import com.example.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.util.UUID

const val MAX_ERROR_LOG_ENTRIES = 100
const val MAX_ERROR_STACK_TRACE_CHARS = 6000

@Serializable
enum class AppErrorCategory(val displayLabel: String) {
    CRASH("Crash"),
    SMART_EAR("Smart Ear"),
    PLAYBACK("Playback"),
    DOWNLOAD("Download"),
    MUXING("Muxing"),
    AUDIO_EXPORT("Audio Export"),
    MP3_CUTTER("MP3 Cutter"),
    EQUALIZER("Equalizer"),
    SEARCH("Search"),
    STORAGE("Storage"),
    UPDATE("Update"),
    BACKUP("Backup"),
    GENERAL("General")
}

@Serializable
data class AppErrorLogEntry(
    val id: String,
    val category: AppErrorCategory,
    val title: String,
    val message: String,
    val stackTrace: String = "",
    val contextDetails: String? = null,
    val timestampMs: Long = System.currentTimeMillis()
)

private val errorLogJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

fun truncateStackTrace(raw: String, maxChars: Int = MAX_ERROR_STACK_TRACE_CHARS): String {
    val trimmed = raw.trim()
    if (trimmed.length <= maxChars) return trimmed
    val suffix = "\n... [truncated ${trimmed.length - maxChars} chars]"
    val keep = (maxChars - suffix.length).coerceAtLeast(120)
    return trimmed.take(keep) + suffix
}

fun throwableToStackTrace(error: Throwable, maxChars: Int = MAX_ERROR_STACK_TRACE_CHARS): String {
    val sw = StringWriter()
    PrintWriter(sw).use { pw ->
        error.printStackTrace(pw)
    }
    return truncateStackTrace(sw.toString(), maxChars)
}

fun appendErrorLogEntry(
    existing: List<AppErrorLogEntry>,
    entry: AppErrorLogEntry,
    maxEntries: Int = MAX_ERROR_LOG_ENTRIES,
    maxStackChars: Int = MAX_ERROR_STACK_TRACE_CHARS
): List<AppErrorLogEntry> {
    val normalized = entry.copy(
        title = entry.title.trim().ifBlank { entry.category.displayLabel },
        message = entry.message.trim().ifBlank { "Unknown error" },
        stackTrace = truncateStackTrace(entry.stackTrace, maxStackChars),
        contextDetails = entry.contextDetails?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { truncateStackTrace(it, maxStackChars) }
    )
    val withoutSameId = existing.filterNot { it.id == normalized.id }
    return (listOf(normalized) + withoutSameId).take(maxEntries.coerceAtLeast(1))
}

fun encodeErrorLogEntries(entries: List<AppErrorLogEntry>): String {
    return errorLogJson.encodeToString(entries)
}

fun decodeErrorLogEntries(rawJson: String): List<AppErrorLogEntry> {
    if (rawJson.isBlank()) return emptyList()
    return runCatching {
        errorLogJson.decodeFromString<List<AppErrorLogEntry>>(rawJson)
    }.getOrDefault(emptyList())
}

fun formatAppErrorEntryReport(
    entry: AppErrorLogEntry,
    environmentHeader: String? = null
): String = buildString {
    if (!environmentHeader.isNullOrBlank()) {
        appendLine(environmentHeader.trim())
        appendLine("---")
    }
    appendLine("Category: ${entry.category.displayLabel}")
    appendLine("Title: ${entry.title}")
    val dt = formatDiagnosticDateTime(entry.timestampMs)
    if (dt.isNotBlank()) appendLine("Time: $dt")
    appendLine("Message: ${entry.message}")
    if (!entry.contextDetails.isNullOrBlank()) {
        appendLine("--- Context / Trace ---")
        appendLine(entry.contextDetails.trim())
    }
    if (entry.stackTrace.isNotBlank()) {
        appendLine("--- Stack Trace ---")
        appendLine(entry.stackTrace.trim())
    }
}.trimEnd()

fun formatAllAppErrorsReport(
    entries: List<AppErrorLogEntry>,
    environmentHeader: String? = null
): String {
    if (entries.isEmpty()) {
        return buildString {
            if (!environmentHeader.isNullOrBlank()) {
                appendLine(environmentHeader.trim())
                appendLine()
            }
            append("No app errors or crashes recorded.")
        }
    }
    return buildString {
        appendLine("=== OfflineVideoTube App Error & Crash Log ===")
        if (!environmentHeader.isNullOrBlank()) {
            appendLine(environmentHeader.trim())
        }
        appendLine("Entries: ${entries.size}")
        val crashCount = entries.count { it.category == AppErrorCategory.CRASH }
        if (crashCount > 0) {
            appendLine("Crashes: $crashCount")
        }
        entries.forEachIndexed { index, entry ->
            appendLine()
            appendLine("========== Error ${index + 1}/${entries.size} ==========")
            appendLine(formatAppErrorEntryReport(entry, environmentHeader = null))
        }
    }.trimEnd()
}

fun formatCombinedDiagnosticsReport(
    downloadEntries: List<CacheDownloadDiagnosticEntry>,
    appErrors: List<AppErrorLogEntry>,
    environmentHeader: String? = null
): String = buildString {
    appendLine("=== OfflineVideoTube Full Diagnostic Report ===")
    if (!environmentHeader.isNullOrBlank()) {
        appendLine(environmentHeader.trim())
    }
    if (appErrors.isNotEmpty()) {
        appendLine()
        appendLine(formatAllAppErrorsReport(appErrors, environmentHeader = null))
    }
    if (downloadEntries.isNotEmpty()) {
        appendLine()
        appendLine(formatAllDiagnosticsReport(downloadEntries, environmentHeader = null))
    }
    if (appErrors.isEmpty() && downloadEntries.isEmpty()) {
        appendLine("No diagnostic events or errors recorded.")
    }
}.trimEnd()

object AppErrorLogger {
    private const val DIAGNOSTICS_DIR = "diagnostics"
    private const val ERROR_LOG_FILE = "error_log.json"

    private val lock = Any()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var initialized: Boolean = false

    @Volatile
    private var isHandlingCrash: Boolean = false

    private var previousUncaughtHandler: Thread.UncaughtExceptionHandler? = null

    private val _entries = MutableStateFlow<List<AppErrorLogEntry>>(emptyList())
    val entries: StateFlow<List<AppErrorLogEntry>> = _entries.asStateFlow()

    fun init(context: Context) {
        synchronized(lock) {
            appContext = context.applicationContext
            if (initialized) return
            initialized = true

            val loaded = readEntriesFromDisk(context.applicationContext)
            _entries.value = loaded

            val currentHandler = Thread.getDefaultUncaughtExceptionHandler()
            previousUncaughtHandler = currentHandler
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                if (!isHandlingCrash) {
                    isHandlingCrash = true
                    runCatching {
                        val tid = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                            thread.threadId()
                        } else {
                            @Suppress("DEPRECATION")
                            thread.id
                        }
                        recordError(
                            category = AppErrorCategory.CRASH,
                            title = "Uncaught crash on ${thread.name}",
                            error = throwable,
                            contextDetails = "Thread: ${thread.name} (id=$tid)",
                            sync = true
                        )
                    }
                }
                previousUncaughtHandler?.uncaughtException(thread, throwable)
            }
        }
    }

    fun recordError(
        category: AppErrorCategory,
        title: String,
        error: Throwable,
        contextDetails: String? = null,
        dedupeKey: String? = null,
        sync: Boolean = false
    ) {
        val message = buildString {
            append(error::class.java.simpleName)
            val detail = error.message?.takeIf { it.isNotBlank() }
            if (detail != null) {
                append(": ")
                append(detail)
            }
        }
        recordMessage(
            category = category,
            title = title,
            message = message,
            stackTrace = throwableToStackTrace(error),
            contextDetails = contextDetails,
            dedupeKey = dedupeKey,
            sync = sync
        )
    }

    fun recordMessage(
        category: AppErrorCategory,
        title: String,
        message: String,
        stackTrace: String = "",
        contextDetails: String? = null,
        dedupeKey: String? = null,
        sync: Boolean = false
    ) {
        val entry = AppErrorLogEntry(
            id = dedupeKey?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
            category = category,
            title = title,
            message = message,
            stackTrace = stackTrace,
            contextDetails = contextDetails,
            timestampMs = System.currentTimeMillis()
        )
        runCatching {
            val summary = buildString {
                append("[${category.displayLabel}] ${entry.title} — ${entry.message}")
                val ctxDetail = entry.contextDetails?.takeIf { it.isNotBlank() }
                if (ctxDetail != null) {
                    append(" | ")
                    append(ctxDetail.replace('\n', ' '))
                }
            }
            Log.e("AppErrorLogger", summary)
        }
        val snapshot: List<AppErrorLogEntry>
        synchronized(lock) {
            snapshot = appendErrorLogEntry(_entries.value, entry)
            _entries.value = snapshot
        }
        val ctx = appContext ?: return
        if (sync) {
            writeEntriesToDisk(ctx, snapshot)
        } else {
            ioScope.launch {
                writeEntriesToDisk(ctx, snapshot)
            }
        }
    }

    fun clear() {
        val ctx: Context?
        synchronized(lock) {
            _entries.value = emptyList()
            ctx = appContext
        }
        if (ctx != null) {
            ioScope.launch {
                runCatching {
                    val file = logFile(ctx)
                    if (file.exists()) file.delete()
                }
            }
        }
    }

    fun buildEnvironmentHeader(context: Context): String {
        val versionName = runCatching { BuildConfig.VERSION_NAME }.getOrDefault("?")
        val versionCode = runCatching { BuildConfig.VERSION_CODE }.getOrDefault(0)
        val device = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
        val androidVer = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
        val network = detectNetworkTypeLabel(context)
        return "App: OfflineVideoTube $versionName ($versionCode) | Device: $device | $androidVer | Network: $network"
    }

    private fun detectNetworkTypeLabel(context: Context): String {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return "Unknown"
            val active = cm.activeNetwork ?: return "Offline"
            val caps = cm.getNetworkCapabilities(active) ?: return "Offline"
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> "Connected"
                else -> "Offline"
            }
        }.getOrDefault("Unknown")
    }

    private fun logFile(context: Context): File {
        val dir = File(context.filesDir, DIAGNOSTICS_DIR)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return File(dir, ERROR_LOG_FILE)
    }

    private fun readEntriesFromDisk(context: Context): List<AppErrorLogEntry> {
        return runCatching {
            val file = logFile(context)
            if (!file.exists()) return emptyList()
            decodeErrorLogEntries(file.readText(Charsets.UTF_8))
                .take(MAX_ERROR_LOG_ENTRIES)
        }.getOrDefault(emptyList())
    }

    private fun writeEntriesToDisk(context: Context, entries: List<AppErrorLogEntry>) {
        synchronized(lock) {
            runCatching {
                val target = logFile(context)
                val temp = File(target.parentFile, "${ERROR_LOG_FILE}.tmp")
                temp.writeText(encodeErrorLogEntries(entries), Charsets.UTF_8)
                if (temp.exists()) {
                    if (target.exists() && !temp.renameTo(target)) {
                        target.writeText(temp.readText(Charsets.UTF_8), Charsets.UTF_8)
                        temp.delete()
                    } else if (!target.exists()) {
                        temp.renameTo(target)
                    }
                }
            }
        }
    }
}
