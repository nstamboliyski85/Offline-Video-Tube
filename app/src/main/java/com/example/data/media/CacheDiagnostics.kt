package com.example.data.media

import java.net.URI
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class CacheDownloadStage {
    IN_PROGRESS,
    CACHED_ONLY,
    SUCCESS,
    FAILED
}

data class CacheDownloadDiagnosticEntry(
    val clipId: String,
    val title: String,
    val stage: CacheDownloadStage,
    val statusHeadline: String,
    val sourceLabel: String? = null,
    val cacheOk: Boolean = false,
    val cachedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val downloadOk: Boolean = false,
    val savedLocation: String? = null,
    val downloadedBytes: Long = 0L,
    val errorMessage: String? = null,
    val attemptDetails: String? = null,
    val stackTrace: String? = null,
    val streamDebugSummary: String? = null,
    val timestampMs: Long = System.currentTimeMillis()
)

data class DiagnosticSummaryCounts(
    val successCount: Int,
    val cachedOnlyCount: Int,
    val failedCount: Int,
    val activeCount: Int
)

fun buildDiagnosticSummaryCounts(entries: List<CacheDownloadDiagnosticEntry>): DiagnosticSummaryCounts {
    var success = 0
    var cachedOnly = 0
    var failed = 0
    var active = 0
    for (entry in entries) {
        when (entry.stage) {
            CacheDownloadStage.SUCCESS -> success++
            CacheDownloadStage.CACHED_ONLY -> cachedOnly++
            CacheDownloadStage.FAILED -> failed++
            CacheDownloadStage.IN_PROGRESS -> active++
        }
    }
    return DiagnosticSummaryCounts(
        successCount = success,
        cachedOnlyCount = cachedOnly,
        failedCount = failed,
        activeCount = active
    )
}

fun formatDiagnosticTimestamp(timestampMs: Long): String {
    if (timestampMs <= 0L) return ""
    return SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(timestampMs))
}

fun formatDiagnosticDateTime(timestampMs: Long): String {
    if (timestampMs <= 0L) return ""
    return SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(timestampMs))
}

fun formatDiagnosticBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    val gb = mb / 1024.0
    return when {
        gb >= 1.0 -> String.format(Locale.US, "%.2f GB", gb)
        mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
        kb >= 1.0 -> String.format(Locale.US, "%.0f KB", kb)
        else -> "$bytes B"
    }
}

fun formatCacheStatusLine(entry: CacheDownloadDiagnosticEntry): String {
    return when {
        entry.cacheOk && entry.cachedBytes > 0L ->
            "Cache: Complete (${formatDiagnosticBytes(entry.cachedBytes)})"
        entry.cacheOk ->
            "Cache: Complete"
        entry.stage == CacheDownloadStage.IN_PROGRESS -> {
            val sizeText = if (entry.cachedBytes > 0L) " (${formatDiagnosticBytes(entry.cachedBytes)})" else ""
            "Cache: ${entry.statusHeadline}$sizeText"
        }
        entry.stage == CacheDownloadStage.SUCCESS && entry.downloadOk ->
            "Cache: Saved offline & cleaned up"
        entry.cachedBytes > 0L ->
            "Cache: Partial (${formatDiagnosticBytes(entry.cachedBytes)})"
        else ->
            "Cache: Failed"
    }
}

fun formatDownloadStatusLine(entry: CacheDownloadDiagnosticEntry): String {
    return when {
        entry.downloadOk && !entry.savedLocation.isNullOrBlank() && entry.downloadedBytes > 0L ->
            "Download: Success (${formatDiagnosticBytes(entry.downloadedBytes)}) -> ${entry.savedLocation}"
        entry.downloadOk && !entry.savedLocation.isNullOrBlank() ->
            "Download: Success -> ${entry.savedLocation}"
        entry.downloadOk ->
            "Download: Saved offline"
        entry.stage == CacheDownloadStage.CACHED_ONLY ->
            "Download: Cached only (tap Save from Cache to export)"
        entry.stage == CacheDownloadStage.IN_PROGRESS ->
            "Download: Waiting / Exporting..."
        else ->
            "Download: Failed"
    }
}

fun summarizeStreamUrlForLog(rawUrl: String?): String {
    if (rawUrl.isNullOrBlank()) return "<none>"
    return runCatching {
        val uri = URI(rawUrl)
        val host = uri.host ?: rawUrl.substringAfter("://").substringBefore('/')
        val path = uri.rawPath?.take(36).orEmpty()
        val queryMap = uri.rawQuery.orEmpty()
            .split('&')
            .mapNotNull { seg ->
                val idx = seg.indexOf('=')
                if (idx <= 0) null
                else {
                    val k = runCatching { URLDecoder.decode(seg.substring(0, idx), "UTF-8") }.getOrDefault(seg.substring(0, idx))
                    val v = runCatching { URLDecoder.decode(seg.substring(idx + 1), "UTF-8") }.getOrDefault(seg.substring(idx + 1))
                    k to v
                }
            }
            .toMap()
        val itag = queryMap["itag"]
        val mime = queryMap["mime"]
        val hasPot = !queryMap["pot"].isNullOrBlank()
        val hasUmp = queryMap["ump"] == "1"
        val hasSabr = queryMap["sabr"] == "1"
        val sparams = queryMap["sparams"]
        val expire = queryMap["expire"]?.toLongOrNull()
        val flags = buildList {
            if (!itag.isNullOrBlank()) add("itag=$itag")
            if (!mime.isNullOrBlank()) add("mime=$mime")
            if (hasPot) add("pot=yes")
            if (hasUmp) add("ump=1")
            if (hasSabr) add("sabr=1")
            if (!sparams.isNullOrBlank() && sparams.contains("ump", ignoreCase = true)) {
                add("sparams_has_ump=true")
            }
            if (expire != null) {
                val remain = expire - (System.currentTimeMillis() / 1000L)
                add("ttl=${remain}s")
            }
        }.joinToString(", ")
        if (flags.isNotBlank()) "$host$path [$flags]" else "$host$path"
    }.getOrElse {
        rawUrl.take(120)
    }
}

fun formatDiagnosticReport(
    entry: CacheDownloadDiagnosticEntry,
    environmentHeader: String? = null
): String = buildString {
    if (!environmentHeader.isNullOrBlank()) {
        appendLine(environmentHeader.trim())
        appendLine("---")
    }
    appendLine("Clip: ${entry.title}")
    appendLine("Clip ID: ${entry.clipId}")
    val dt = formatDiagnosticDateTime(entry.timestampMs)
    if (dt.isNotBlank()) appendLine("Time: $dt")
    appendLine("Stage: ${entry.stage.name} (${entry.statusHeadline})")
    if (!entry.sourceLabel.isNullOrBlank()) {
        appendLine("Source: ${entry.sourceLabel}")
    }
    appendLine(formatCacheStatusLine(entry))
    appendLine(formatDownloadStatusLine(entry))
    if (!entry.streamDebugSummary.isNullOrBlank()) {
        appendLine("Stream Context:")
        appendLine(entry.streamDebugSummary.trim())
    }
    if (!entry.errorMessage.isNullOrBlank()) {
        appendLine("Error: ${entry.errorMessage}")
    }
    if (!entry.attemptDetails.isNullOrBlank()) {
        appendLine("--- Resolution & Network Trace ---")
        appendLine(entry.attemptDetails.trim())
    }
    if (!entry.stackTrace.isNullOrBlank()) {
        appendLine("--- Stack Trace ---")
        appendLine(entry.stackTrace.trim())
    }
}.trimEnd()

fun formatAllDiagnosticsReport(
    entries: List<CacheDownloadDiagnosticEntry>,
    environmentHeader: String? = null
): String {
    if (entries.isEmpty()) return "No cache or download diagnostic events recorded."
    return buildString {
        appendLine("=== OfflineVideoTube Cache & Download Diagnostics ===")
        if (!environmentHeader.isNullOrBlank()) {
            appendLine(environmentHeader.trim())
        }
        appendLine("Entries: ${entries.size}")
        val counts = buildDiagnosticSummaryCounts(entries)
        appendLine(
            "Summary: ${counts.successCount} Saved, ${counts.cachedOnlyCount} Cached Only, " +
                "${counts.failedCount} Failed, ${counts.activeCount} Active"
        )
        entries.forEachIndexed { index, entry ->
            appendLine()
            appendLine("========== Entry ${index + 1}/${entries.size} ==========")
            appendLine(formatDiagnosticReport(entry, environmentHeader = null))
        }
    }.trimEnd()
}
