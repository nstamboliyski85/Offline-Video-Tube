package com.example.data.media

import com.example.data.local.extractCanonicalYouTubeId
import com.example.data.local.normalizeLooseSongTitleKey
import com.example.data.model.MediaItemEntity
import java.io.File

enum class CleanupCandidateKind {
    BROKEN_FILE,
    DUPLICATE_ENTRY
}

data class CleanupCandidate(
    val mediaId: String,
    val title: String,
    val channelName: String,
    val kind: CleanupCandidateKind,
    val reason: String,
    val sizeBytes: Long,
    val keptTitle: String? = null
)

/**
 * Pure scanner that detects broken/missing local media references and duplicate
 * library rows while guaranteeing the healthiest copy of each clip is kept.
 */
fun findLibraryCleanupCandidates(
    allMedia: List<MediaItemEntity>,
    fileValidator: (File?, Long, Boolean) -> Boolean = { file, expectedDuration, isAudio ->
        isValidLocalMediaFile(file, expectedDurationSeconds = expectedDuration, isAudioOnly = isAudio)
    }
): List<CleanupCandidate> {
    val results = mutableListOf<CleanupCandidate>()
    val brokenIds = mutableSetOf<String>()

    // 1. Detect broken/missing local video or audio files
    for (item in allMedia) {
        val isLocal = item.id.startsWith("local_") || item.id.startsWith("cut_")
        val durCheck = if (isLocal) 1L else item.durationSeconds
        val videoFile = item.localVideoPath?.takeIf { it.isNotBlank() }?.let(::File)
        val audioFile = item.localAudioPath?.takeIf { it.isNotBlank() }?.let(::File)

        val videoBroken = videoFile != null && (!videoFile.exists() || !fileValidator(videoFile, durCheck, false))
        val audioBroken = audioFile != null && (!audioFile.exists() || !fileValidator(audioFile, durCheck, true))

        val videoHealthy = videoFile != null && !videoBroken
        val audioHealthy = audioFile != null && !audioBroken

        if ((videoBroken && !audioHealthy) || (audioBroken && !videoHealthy)) {
            val missingOrIncomplete = when {
                videoFile != null && !videoFile.exists() -> "Video file missing on disk"
                audioFile != null && !audioFile.exists() -> "Audio file missing on disk"
                videoBroken -> "Incomplete or corrupted video file"
                else -> "Incomplete or corrupted audio file"
            }
            val bytes = maxOf(
                videoFile?.takeIf { it.exists() }?.length() ?: 0L,
                audioFile?.takeIf { it.exists() }?.length() ?: 0L,
                item.downloadedBytes
            )
            brokenIds.add(item.id)
            results.add(
                CleanupCandidate(
                    mediaId = item.id,
                    title = item.title,
                    channelName = item.channelName,
                    kind = CleanupCandidateKind.BROKEN_FILE,
                    reason = missingOrIncomplete,
                    sizeBytes = bytes
                )
            )
        }
    }

    // 2. Detect duplicate clips (same canonical YouTube ID, or same normalized title+channel)
    val groups = mutableMapOf<String, MutableList<MediaItemEntity>>()
    for (item in allMedia) {
        if (item.id in brokenIds) continue
        if (item.id.startsWith("cut_")) continue // User-created trims are intentionally separate
        val ytId = extractCanonicalYouTubeId(item.youtubeVideoId, item.id, item.sourceUrl)
        val key = if (!ytId.isNullOrBlank()) {
            "yt:$ytId"
        } else {
            val titleKey = normalizeLooseSongTitleKey(item.title)
            val channelKey = item.channelName.trim().lowercase()
            if (titleKey.length >= 4) "tc:$titleKey|$channelKey" else continue
        }
        groups.getOrPut(key) { mutableListOf() }.add(item)
    }

    for (group in groups.values) {
        if (group.size < 2) continue
        val ranked = group.sortedWith(
            compareByDescending<MediaItemEntity> { it.isOfflineVideoAvailable && it.isOfflineAudioAvailable }
                .thenByDescending { it.isOfflineVideoAvailable }
                .thenByDescending { it.isOfflineAudioAvailable }
                .thenByDescending { it.downloadedBytes }
                .thenByDescending { maxOf(it.watchedAt, it.createdAt) }
        )
        val keep = ranked.first()
        for (dup in ranked.drop(1)) {
            results.add(
                CleanupCandidate(
                    mediaId = dup.id,
                    title = dup.title,
                    channelName = dup.channelName,
                    kind = CleanupCandidateKind.DUPLICATE_ENTRY,
                    reason = "Duplicate of \"${keep.title.take(40)}\"",
                    sizeBytes = dup.downloadedBytes,
                    keptTitle = keep.title
                )
            )
        }
    }

    return results.sortedWith(
        compareBy<CleanupCandidate> { it.kind.ordinal }
            .thenByDescending { it.sizeBytes }
            .thenBy { it.title.lowercase() }
    )
}
