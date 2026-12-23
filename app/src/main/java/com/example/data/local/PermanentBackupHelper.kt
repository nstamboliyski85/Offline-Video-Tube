package com.example.data.local

import android.content.Context
import com.example.data.media.DiscoveredOfflineMedia
import com.example.data.media.extractEmbeddedBackupId
import com.example.data.media.normalizeMediaMatchKey
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

data class BackupPermanentMediaHint(
    val mediaId: String,
    val title: String,
    val youtubeVideoId: String? = null,
    val videoFileName: String? = null,
    val audioFileName: String? = null,
    val videoUri: String? = null,
    val audioUri: String? = null,
    val savedLocationLabel: String? = null
)

fun findBestDiscoveredMatchForBackupClip(
    hint: BackupPermanentMediaHint,
    discovered: List<DiscoveredOfflineMedia>,
    isAudio: Boolean
): DiscoveredOfflineMedia? {
    val targetFileName = if (isAudio) hint.audioFileName else hint.videoFileName
    val targetUri = if (isAudio) hint.audioUri else hint.videoUri
    val normTitle = normalizeMediaMatchKey(hint.title)
    val canonicalYtId = extractCanonicalYouTubeId(hint.youtubeVideoId, hint.mediaId, null)

    var bestItem: DiscoveredOfflineMedia? = null
    var bestScore = 0

    for (candidate in discovered) {
        if (candidate.isAudio != isAudio) continue
        if (candidate.sizeBytes <= 0L) continue

        var score = 0
        val candidateUriStr = candidate.contentUri?.toString()
        if (!targetUri.isNullOrBlank() && candidateUriStr == targetUri) {
            score = maxOf(score, 1000)
        }
        if (!targetFileName.isNullOrBlank() &&
            candidate.displayName.equals(targetFileName, ignoreCase = true)
        ) {
            score = maxOf(score, 900)
        }
        val embeddedId = extractEmbeddedBackupId(candidate.displayName)
        if (!embeddedId.isNullOrBlank() && embeddedId.equals(hint.mediaId, ignoreCase = true)) {
            score = maxOf(score, 850)
        }
        if (!canonicalYtId.isNullOrBlank() &&
            candidate.displayName.contains(canonicalYtId, ignoreCase = false)
        ) {
            score = maxOf(score, 700)
        }
        if (normTitle.length >= 4) {
            val candidateNorm = normalizeMediaMatchKey(candidate.displayName)
            if (candidateNorm == normTitle) {
                score = maxOf(score, 500)
            }
        }

        if (score > bestScore) {
            bestScore = score
            bestItem = candidate
        }
    }

    return if (bestScore >= 500) bestItem else null
}

class PreviouslyDownloadedBackupStore(
    private val loadRaw: (String) -> String?,
    private val saveRaw: (String, String?) -> Unit
) {
    private val jsonCodec = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Synchronized
    fun getPreviouslyDownloadedIds(): Set<String> {
        val raw = loadRaw(KEY_PREV_DOWNLOADED_IDS)?.takeIf { it.isNotBlank() } ?: return emptySet()
        return runCatching {
            jsonCodec.decodeFromString<Set<String>>(raw)
        }.getOrDefault(emptySet())
    }

    @Synchronized
    fun addPreviouslyDownloadedIds(ids: Collection<String>) {
        val cleaned = ids.map { it.trim() }.filter { it.isNotBlank() }
        if (cleaned.isEmpty()) return
        val merged = getPreviouslyDownloadedIds() + cleaned
        saveRaw(KEY_PREV_DOWNLOADED_IDS, jsonCodec.encodeToString(merged))
    }

    @Synchronized
    fun getSavedBackupHints(): List<BackupPermanentMediaHint> {
        val raw = loadRaw(KEY_SAVED_HINTS)?.takeIf { it.isNotBlank() } ?: return emptyList()
        return runCatching {
            jsonCodec.decodeFromString<List<SerializedHint>>(raw).map { it.toHint() }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun mergeBackupHints(hints: List<BackupPermanentMediaHint>) {
        if (hints.isEmpty()) return
        val merged = linkedMapOf<String, BackupPermanentMediaHint>()
        getSavedBackupHints().forEach { merged[it.mediaId] = it }
        hints.forEach { hint ->
            if (hint.mediaId.isBlank()) return@forEach
            val prev = merged[hint.mediaId]
            merged[hint.mediaId] = if (prev != null) {
                hint.copy(
                    title = hint.title.ifBlank { prev.title },
                    youtubeVideoId = hint.youtubeVideoId ?: prev.youtubeVideoId,
                    videoFileName = hint.videoFileName ?: prev.videoFileName,
                    audioFileName = hint.audioFileName ?: prev.audioFileName,
                    videoUri = hint.videoUri ?: prev.videoUri,
                    audioUri = hint.audioUri ?: prev.audioUri,
                    savedLocationLabel = hint.savedLocationLabel ?: prev.savedLocationLabel
                )
            } else {
                hint
            }
        }
        saveRaw(KEY_SAVED_HINTS, jsonCodec.encodeToString(merged.values.map { SerializedHint.fromHint(it) }))
    }

    @Synchronized
    fun getSavedBackupTreeUri(): String? =
        loadRaw(KEY_BACKUP_TREE_URI)?.takeIf { it.isNotBlank() }

    @Synchronized
    fun setSavedBackupTreeUri(uriString: String?) {
        saveRaw(KEY_BACKUP_TREE_URI, uriString?.takeIf { it.isNotBlank() })
    }

    @kotlinx.serialization.Serializable
    private data class SerializedHint(
        val mediaId: String,
        val title: String = "",
        val youtubeVideoId: String? = null,
        val videoFileName: String? = null,
        val audioFileName: String? = null,
        val videoUri: String? = null,
        val audioUri: String? = null,
        val savedLocationLabel: String? = null
    ) {
        fun toHint() = BackupPermanentMediaHint(
            mediaId = mediaId,
            title = title,
            youtubeVideoId = youtubeVideoId,
            videoFileName = videoFileName,
            audioFileName = audioFileName,
            videoUri = videoUri,
            audioUri = audioUri,
            savedLocationLabel = savedLocationLabel
        )

        companion object {
            fun fromHint(h: BackupPermanentMediaHint) = SerializedHint(
                mediaId = h.mediaId,
                title = h.title,
                youtubeVideoId = h.youtubeVideoId,
                videoFileName = h.videoFileName,
                audioFileName = h.audioFileName,
                videoUri = h.videoUri,
                audioUri = h.audioUri,
                savedLocationLabel = h.savedLocationLabel
            )
        }
    }

    companion object {
        private const val PREFS_NAME = "permanent_backup_state_prefs"
        private const val KEY_PREV_DOWNLOADED_IDS = "prev_downloaded_ids_json"
        private const val KEY_SAVED_HINTS = "backup_media_hints_json"
        private const val KEY_BACKUP_TREE_URI = "saved_backup_tree_uri"

        fun fromContext(context: Context): PreviouslyDownloadedBackupStore {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return PreviouslyDownloadedBackupStore(
                loadRaw = { key -> prefs.getString(key, null) },
                saveRaw = { key, value ->
                    if (value == null) prefs.edit().remove(key).apply()
                    else prefs.edit().putString(key, value).apply()
                }
            )
        }
    }
}
