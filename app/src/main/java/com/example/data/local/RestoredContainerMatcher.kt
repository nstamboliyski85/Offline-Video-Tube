package com.example.data.local

import android.content.Context
import com.example.data.media.normalizeMediaMatchKey
import com.example.data.media.sanitizeMediaFileName
import com.example.data.model.FolderEntity
import com.example.data.model.FolderMediaCrossRef
import com.example.data.model.MediaItemEntity
import com.example.data.model.PlaylistEntity
import com.example.data.model.PlaylistMediaCrossRef
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale
import java.util.regex.Pattern

@Serializable
data class ContainerTrackTarget(
    val mediaId: String,
    val title: String = "",
    val channelName: String = "",
    val sourceUrl: String = "",
    val youtubeVideoId: String? = null
)

@Serializable
enum class RestoredContainerType {
    PLAYLIST,
    FOLDER
}

@Serializable
data class RestoredContainerRule(
    val containerType: RestoredContainerType,
    val containerNameKey: String,
    val containerDisplayName: String,
    val mediaId: String,
    val youtubeVideoId: String? = null,
    val canonicalSourceUrl: String = "",
    val exactTitleKey: String = "",
    val looseTitleKey: String = "",
    val channelKey: String = "",
    val sortIndex: Int = 0
)

data class RestoredFolderRestoreSpec(
    val folder: FolderEntity,
    val orderedTargets: List<ContainerTrackTarget>
)

data class RestoredPlaylistRestoreSpec(
    val playlist: PlaylistEntity,
    val parentFolderName: String?,
    val orderedTargets: List<ContainerTrackTarget>
)

private val YOUTUBE_URL_PATTERNS: List<Pattern> = listOf(
    Pattern.compile("""[?&]v=([A-Za-z0-9_-]{11})"""),
    Pattern.compile("""youtu\.be/([A-Za-z0-9_-]{11})"""),
    Pattern.compile("""youtube\.com/(?:shorts|embed|live)/([A-Za-z0-9_-]{11})""")
)

private val NOISE_TITLE_TAG_REGEX = Regex(
    """(?i)[\(\[]\s*(?:official(?:\s+(?:4k|hd|uhd|music|lyric|lyrics|audio|visuali[sz]er))*\s*(?:video|audio|mv|visualizer)?|lyric(?:s)?(?:\s+video)?|4k(?:\s+uhd)?|hd|hq|remaster(?:ed)?(?:\s+\d{4})?|full\s+hd|explicit|clean|audio\s+only)\s*[\)\]]"""
)

private val STRIP_MEDIA_EXT_REGEX = Regex(
    """\.(mp4|webm|mkv|mov|m4v|mp3|m4a|ogg|opus|wav|aac|flac)$""",
    RegexOption.IGNORE_CASE
)

fun extractCanonicalYouTubeId(
    youtubeVideoId: String? = null,
    mediaId: String? = null,
    sourceUrl: String? = null
): String? {
    val explicit = youtubeVideoId?.trim()?.takeIf { it.isNotBlank() }
    if (explicit != null) return explicit

    val fromId = mediaId?.trim()?.takeIf { it.startsWith("yt_") && it.length > 3 }
        ?.removePrefix("yt_")
        ?.trim()
        ?.takeIf { it.isNotBlank() }
    if (fromId != null) return fromId

    val rawUrl = sourceUrl?.trim()?.takeIf { it.isNotBlank() } ?: return null
    for (pattern in YOUTUBE_URL_PATTERNS) {
        val m = pattern.matcher(rawUrl)
        if (m.find()) {
            val group = m.group(1)?.trim()
            if (!group.isNullOrBlank()) return group
        }
    }
    return null
}

fun canonicalizeTrackSourceUrl(
    sourceUrl: String? = null,
    youtubeVideoId: String? = null,
    mediaId: String? = null
): String {
    val ytId = extractCanonicalYouTubeId(youtubeVideoId, mediaId, sourceUrl)
    if (ytId != null) return "yt:$ytId"
    val raw = sourceUrl?.trim().orEmpty()
    if (raw.isBlank() || raw.startsWith("content://") || raw.startsWith("file://")) {
        return ""
    }
    return raw
        .removePrefix("https://")
        .removePrefix("http://")
        .removePrefix("www.")
        .trimEnd('/')
        .lowercase(Locale.ROOT)
}

fun normalizeLooseSongTitleKey(rawTitle: String): String {
    val noExt = rawTitle.trim().replace(STRIP_MEDIA_EXT_REGEX, "")
    val noSuffix = noExt
        .replace(Regex("_[0-9a-fA-F]{4}$"), "")
        .replace(Regex("_\\d{1,4}$"), "")
    val noNoiseTags = noSuffix.replace(NOISE_TITLE_TAG_REGEX, " ")
    val strippedKey = noNoiseTags
        .lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}]+"), "")
    return strippedKey.ifBlank { normalizeMediaMatchKey(rawTitle) }
}

fun isPlaceholderYouTubeTitle(title: String): Boolean {
    val t = title.trim()
    return t.isBlank() ||
        t.startsWith("YouTube Video (", ignoreCase = true) ||
        t.startsWith("Restored Track (", ignoreCase = true)
}

fun MediaItemEntity.hasValidLocalMedia(): Boolean {
    val hasVideo = localVideoPath?.takeIf { it.isNotBlank() }?.let(::File)?.let { it.exists() && it.length() > 0L } == true
    val hasAudio = localAudioPath?.takeIf { it.isNotBlank() }?.let(::File)?.let { it.exists() && it.length() > 0L } == true
    return hasVideo || hasAudio
}

fun buildRuleFromTarget(
    containerType: RestoredContainerType,
    containerDisplayName: String,
    target: ContainerTrackTarget,
    sortIndex: Int
): RestoredContainerRule {
    val ytId = extractCanonicalYouTubeId(target.youtubeVideoId, target.mediaId, target.sourceUrl)
    val cleanTitle = target.title.takeUnless { isPlaceholderYouTubeTitle(it) }.orEmpty()
    val exactTitle = normalizeMediaMatchKey(cleanTitle)
    val looseTitle = normalizeLooseSongTitleKey(cleanTitle)
    return RestoredContainerRule(
        containerType = containerType,
        containerNameKey = containerDisplayName.trim().lowercase(Locale.ROOT),
        containerDisplayName = containerDisplayName.trim(),
        mediaId = target.mediaId,
        youtubeVideoId = ytId,
        canonicalSourceUrl = canonicalizeTrackSourceUrl(target.sourceUrl, ytId, target.mediaId),
        exactTitleKey = exactTitle,
        looseTitleKey = looseTitle,
        channelKey = normalizeMediaMatchKey(target.channelName),
        sortIndex = sortIndex
    )
}

fun scoreEntityMatchForRule(entity: MediaItemEntity, rule: RestoredContainerRule): Int {
    val entityYtId = extractCanonicalYouTubeId(entity.youtubeVideoId, entity.id, entity.sourceUrl)
    val entityUrl = canonicalizeTrackSourceUrl(entity.sourceUrl, entityYtId, entity.id)
    val entityRealTitle = entity.title.takeUnless { isPlaceholderYouTubeTitle(it) }.orEmpty()
    val entityExact = normalizeMediaMatchKey(entityRealTitle)
    val entitySanitized = normalizeMediaMatchKey(sanitizeMediaFileName(entityRealTitle, entity.id))
    val entityLoose = normalizeLooseSongTitleKey(entityRealTitle)
    val entityChannel = normalizeMediaMatchKey(entity.channelName)

    val baseScore = when {
        entity.id == rule.mediaId -> 1000
        !rule.youtubeVideoId.isNullOrBlank() && rule.youtubeVideoId == entityYtId -> 900
        rule.canonicalSourceUrl.isNotBlank() && rule.canonicalSourceUrl == entityUrl -> 800
        rule.exactTitleKey.isNotBlank() && (
            entityExact == rule.exactTitleKey ||
                entitySanitized == rule.exactTitleKey
            ) && (rule.exactTitleKey.length >= 4 || (rule.channelKey.isNotBlank() && entityChannel == rule.channelKey)) -> 600
        rule.looseTitleKey.length >= 4 && (
            entityLoose == rule.looseTitleKey ||
                entityExact == rule.looseTitleKey ||
                (rule.exactTitleKey.length >= 4 && entityLoose == rule.exactTitleKey)
            ) -> 400
        else -> 0
    }
    if (baseScore == 0) return 0

    var bonus = 0
    if (entity.hasValidLocalMedia()) {
        bonus += 2000
    } else if (entity.isOfflineVideoAvailable || entity.isOfflineAudioAvailable) {
        bonus += 600
    } else if (entityUrl.isNotBlank()) {
        bonus += 50
    }
    if (rule.channelKey.isNotBlank() && entityChannel == rule.channelKey) {
        bonus += 20
    }
    if (!entity.id.startsWith("local_") && !entity.id.startsWith("cut_")) {
        bonus += 10
    }
    return baseScore + bonus
}

class RestoredContainerRuleStore(
    private val loadRaw: () -> String?,
    private val saveRaw: (String) -> Unit
) {
    private val jsonCodec = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Synchronized
    fun getRules(): List<RestoredContainerRule> {
        val raw = loadRaw()?.takeIf { it.isNotBlank() } ?: return emptyList()
        return runCatching {
            jsonCodec.decodeFromString<List<RestoredContainerRule>>(raw)
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun mergeRules(newRules: List<RestoredContainerRule>) {
        if (newRules.isEmpty()) return
        val merged = linkedMapOf<String, RestoredContainerRule>()
        fun ruleKey(r: RestoredContainerRule): String {
            val identityKey = r.youtubeVideoId?.let { "yt:$it" }
                ?: r.canonicalSourceUrl.takeIf { it.isNotBlank() }
                ?: r.exactTitleKey.takeIf { it.isNotBlank() }?.let { "title:$it" }
                ?: "id:${r.mediaId}"
            return "${r.containerType.name}|${r.containerNameKey}|$identityKey"
        }
        getRules().forEach { r ->
            merged[ruleKey(r)] = r
        }
        newRules.forEach { r ->
            val key = ruleKey(r)
            val prev = merged[key]
            merged[key] = if (prev != null) {
                r.copy(
                    exactTitleKey = r.exactTitleKey.ifBlank { prev.exactTitleKey },
                    looseTitleKey = r.looseTitleKey.ifBlank { prev.looseTitleKey },
                    channelKey = r.channelKey.ifBlank { prev.channelKey },
                    youtubeVideoId = r.youtubeVideoId ?: prev.youtubeVideoId,
                    canonicalSourceUrl = r.canonicalSourceUrl.ifBlank { prev.canonicalSourceUrl }
                )
            } else {
                r
            }
        }
        saveRaw(jsonCodec.encodeToString(merged.values.toList()))
    }

    companion object {
        private const val PREFS_NAME = "restored_container_rules_prefs"
        private const val KEY_RULES = "rules_json"

        fun fromContext(context: Context): RestoredContainerRuleStore {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return RestoredContainerRuleStore(
                loadRaw = { prefs.getString(KEY_RULES, null) },
                saveRaw = { encoded -> prefs.edit().putString(KEY_RULES, encoded).apply() }
            )
        }

        fun inMemory(initial: List<RestoredContainerRule> = emptyList()): RestoredContainerRuleStore {
            val codec = Json { ignoreUnknownKeys = true }
            var store: String? = if (initial.isEmpty()) null else codec.encodeToString(initial)
            return RestoredContainerRuleStore(
                loadRaw = { store },
                saveRaw = { store = it }
            )
        }
    }
}

class RestoredContainerReconciler(
    private val dao: MediaDao,
    private val ruleStore: RestoredContainerRuleStore
) {
    suspend fun recordRules(rules: List<RestoredContainerRule>) {
        ruleStore.mergeRules(rules)
    }

    suspend fun reconcileAllRules() {
        val rules = ruleStore.getRules()
        if (rules.isEmpty()) return
        val allMedia = dao.getAllMediaSnapshot()
        if (allMedia.isEmpty()) return
        reconcileRulesWithSnapshot(rules, allMedia)
    }

    suspend fun reconcileForMedia(entity: MediaItemEntity) {
        val rules = ruleStore.getRules()
        if (rules.isEmpty()) return
        val matchingRules = rules.filter { scoreEntityMatchForRule(entity, it) > 0 }
        if (matchingRules.isEmpty()) return
        val allMedia = dao.getAllMediaSnapshot()
        reconcileRulesWithSnapshot(matchingRules, allMedia)
    }

    private suspend fun reconcileRulesWithSnapshot(
        rules: List<RestoredContainerRule>,
        allMedia: List<MediaItemEntity>
    ) {
        val mediaById = allMedia.associateBy { it.id }
        val playlistByName = dao.getAllPlaylistsSnapshot().associateBy { it.name.trim().lowercase(Locale.ROOT) }
        val folderByName = dao.getAllFoldersSnapshot().associateBy { it.name.trim().lowercase(Locale.ROOT) }

        val playlistRules = rules.filter { it.containerType == RestoredContainerType.PLAYLIST }
        for ((containerKey, containerRules) in playlistRules.groupBy { it.containerNameKey }) {
            val playlist = playlistByName[containerKey] ?: continue
            val currentRefs = dao.getPlaylistCrossRefs(playlist.id).toMutableList()
            for (rule in containerRules.sortedBy { it.sortIndex }) {
                val bestCandidate = allMedia
                    .mapNotNull { candidate ->
                        val s = scoreEntityMatchForRule(candidate, rule)
                        if (s > 0) candidate to s else null
                    }
                    .maxByOrNull { it.second }
                    ?.first ?: continue

                val existingMatchingRefs = currentRefs.mapNotNull { ref ->
                    val existingEntity = mediaById[ref.mediaId] ?: return@mapNotNull null
                    val s = scoreEntityMatchForRule(existingEntity, rule)
                    if (s > 0) Triple(ref, existingEntity, s) else null
                }

                if (existingMatchingRefs.any { it.first.mediaId == bestCandidate.id }) {
                    continue
                }

                val bestScore = scoreEntityMatchForRule(bestCandidate, rule)
                val replaceableStub = existingMatchingRefs.firstOrNull { (_, existingEntity, existingScore) ->
                    !existingEntity.hasValidLocalMedia() &&
                        !existingEntity.isOfflineVideoAvailable &&
                        !existingEntity.isOfflineAudioAvailable &&
                        bestScore > existingScore
                }

                if (replaceableStub != null) {
                    val stubRef = replaceableStub.first
                    dao.removeMediaFromPlaylist(playlist.id, stubRef.mediaId)
                    dao.addMediaToPlaylist(
                        PlaylistMediaCrossRef(
                            playlistId = playlist.id,
                            mediaId = bestCandidate.id,
                            sortOrder = stubRef.sortOrder,
                            addedAt = stubRef.addedAt
                        )
                    )
                    currentRefs.removeAll { it.mediaId == stubRef.mediaId }
                    currentRefs.add(
                        PlaylistMediaCrossRef(
                            playlistId = playlist.id,
                            mediaId = bestCandidate.id,
                            sortOrder = stubRef.sortOrder,
                            addedAt = stubRef.addedAt
                        )
                    )
                } else if (existingMatchingRefs.none { it.second.hasValidLocalMedia() }) {
                    val nextOrder = (currentRefs.maxOfOrNull { it.sortOrder } ?: -1) + 1
                    val newRef = PlaylistMediaCrossRef(
                        playlistId = playlist.id,
                        mediaId = bestCandidate.id,
                        sortOrder = nextOrder
                    )
                    dao.addMediaToPlaylist(newRef)
                    currentRefs.add(newRef)
                }
            }
        }

        val folderRules = rules.filter { it.containerType == RestoredContainerType.FOLDER }
        for ((containerKey, containerRules) in folderRules.groupBy { it.containerNameKey }) {
            val folder = folderByName[containerKey] ?: continue
            val currentRefs = dao.getFolderCrossRefs(folder.id).toMutableList()
            for (rule in containerRules.sortedBy { it.sortIndex }) {
                val bestCandidate = allMedia
                    .mapNotNull { candidate ->
                        val s = scoreEntityMatchForRule(candidate, rule)
                        if (s > 0) candidate to s else null
                    }
                    .maxByOrNull { it.second }
                    ?.first ?: continue

                val existingMatchingRefs = currentRefs.mapNotNull { ref ->
                    val existingEntity = mediaById[ref.mediaId] ?: return@mapNotNull null
                    val s = scoreEntityMatchForRule(existingEntity, rule)
                    if (s > 0) Triple(ref, existingEntity, s) else null
                }

                if (existingMatchingRefs.any { it.first.mediaId == bestCandidate.id }) {
                    continue
                }

                val bestScore = scoreEntityMatchForRule(bestCandidate, rule)
                val replaceableStub = existingMatchingRefs.firstOrNull { (_, existingEntity, existingScore) ->
                    !existingEntity.hasValidLocalMedia() &&
                        !existingEntity.isOfflineVideoAvailable &&
                        !existingEntity.isOfflineAudioAvailable &&
                        bestScore > existingScore
                }

                if (replaceableStub != null) {
                    val stubRef = replaceableStub.first
                    dao.removeMediaFromFolder(folder.id, stubRef.mediaId)
                    dao.addMediaToFolder(
                        FolderMediaCrossRef(
                            folderId = folder.id,
                            mediaId = bestCandidate.id,
                            sortOrder = stubRef.sortOrder,
                            addedAt = stubRef.addedAt
                        )
                    )
                    currentRefs.removeAll { it.mediaId == stubRef.mediaId }
                    currentRefs.add(
                        FolderMediaCrossRef(
                            folderId = folder.id,
                            mediaId = bestCandidate.id,
                            sortOrder = stubRef.sortOrder,
                            addedAt = stubRef.addedAt
                        )
                    )
                } else if (existingMatchingRefs.none { it.second.hasValidLocalMedia() }) {
                    val nextOrder = (currentRefs.maxOfOrNull { it.sortOrder } ?: -1) + 1
                    val newRef = FolderMediaCrossRef(
                        folderId = folder.id,
                        mediaId = bestCandidate.id,
                        sortOrder = nextOrder
                    )
                    dao.addMediaToFolder(newRef)
                    currentRefs.add(newRef)
                }
            }
        }
    }
}
