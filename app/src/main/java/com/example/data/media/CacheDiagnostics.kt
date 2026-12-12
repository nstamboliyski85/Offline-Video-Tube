package com.example.data.media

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
