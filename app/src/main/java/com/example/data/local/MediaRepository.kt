package com.example.data.local

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.media.DiscoveredOfflineMedia
import com.example.data.media.MediaExportHelper
import com.example.data.media.Mp3Id3TagHelper
import com.example.data.media.extractEmbeddedBackupId
import com.example.data.media.normalizeMediaMatchKey
import com.example.data.media.resolveUniqueLocalFile
import com.example.data.media.sanitizeMediaFileName
import com.example.data.media.stripEmbeddedBackupId
import com.example.data.model.DownloadMediaType
import com.example.data.model.DownloadStatus
import com.example.data.model.ExtractionStatus
import com.example.data.model.FolderEntity
import com.example.data.model.FolderMediaCrossRef
import com.example.data.model.FolderWithContent
import com.example.data.model.MediaItemEntity
import com.example.data.model.PlaylistEntity
import com.example.data.model.PlaylistMediaCrossRef
import com.example.data.model.PlaylistWithItems
import com.example.data.model.YouTubeFeedClip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

class MediaRepository(
    private val context: Context,
    private val dao: MediaDao,
    private val restoredRuleStore: RestoredContainerRuleStore = RestoredContainerRuleStore.fromContext(context)
) {
    private val restoredReconciler = RestoredContainerReconciler(dao, restoredRuleStore)

    val allMedia: Flow<List<MediaItemEntity>> = dao.observeAllMedia()
    val watchedClips: Flow<List<MediaItemEntity>> = dao.observeWatchedClips()
    val offlineVideos: Flow<List<MediaItemEntity>> = dao.observeOfflineVideos()
    val offlineAudio: Flow<List<MediaItemEntity>> = dao.observeOfflineAudio()
    val queueAndBookmarks: Flow<List<MediaItemEntity>> = dao.observeQueueAndBookmarks()
    val playlistsWithItems: Flow<List<PlaylistWithItems>> = dao.observePlaylistsWithItems()
    val foldersWithContent: Flow<List<FolderWithContent>> = dao.observeFoldersWithContent()

    fun observeOrderedPlaylistItems(playlistId: Long): Flow<List<MediaItemEntity>> =
        dao.observePlaylistItemsOrdered(playlistId)

    fun observeOrderedFolderItems(folderId: Long): Flow<List<MediaItemEntity>> =
        dao.observeFolderItemsOrdered(folderId)

    suspend fun reconcileRestoredLinksForMediaId(mediaId: String) {
        val entity = dao.getMediaById(mediaId) ?: return
        restoredReconciler.reconcileForMedia(entity)
    }

    suspend fun reconcileAllRestoredContainerLinks() {
        restoredReconciler.reconcileAllRules()
    }

    suspend fun saveCutMedia(entity: MediaItemEntity): MediaItemEntity {
        dao.upsertMedia(entity)
        restoredReconciler.reconcileForMedia(entity)
        return entity
    }

    suspend fun saveOrMarkWatched(clip: YouTubeFeedClip): MediaItemEntity {
        val existing = dao.getMediaById(clip.id)
        val now = System.currentTimeMillis()
        val resolvedYoutubeId = extractCanonicalYouTubeId(
            youtubeVideoId = clip.youtubeVideoId ?: existing?.youtubeVideoId,
            mediaId = clip.id,
            sourceUrl = clip.sourceUrl.ifBlank { existing?.sourceUrl }
        )
        val resolvedTitle = when {
            existing != null && !isPlaceholderYouTubeTitle(existing.title) && isPlaceholderYouTubeTitle(clip.title) ->
                existing.title
            else -> clip.title.ifBlank { existing?.title.orEmpty() }
        }
        val persistedDirectUrl = if (!resolvedYoutubeId.isNullOrBlank()) {
            null
        } else {
            clip.directStreamUrl ?: existing?.directStreamUrl
        }
        val updated = existing?.copy(
            title = resolvedTitle,
            channelName = clip.channelName.ifBlank { existing.channelName },
            sourceUrl = clip.sourceUrl.ifBlank { existing.sourceUrl },
            directStreamUrl = persistedDirectUrl,
            embedUrl = clip.embedUrl ?: existing.embedUrl,
            platformName = clip.platformName.ifBlank { existing.platformName },
            youtubeVideoId = resolvedYoutubeId ?: existing.youtubeVideoId,
            thumbnailUrl = clip.thumbnailUrl ?: existing.thumbnailUrl,
            durationSeconds = if (clip.durationSeconds > 0L) clip.durationSeconds else existing.durationSeconds,
            watchedAt = now
        ) ?: MediaItemEntity(
            id = clip.id,
            title = resolvedTitle.ifBlank { clip.id },
            channelName = clip.channelName,
            sourceUrl = clip.sourceUrl,
            directStreamUrl = persistedDirectUrl,
            embedUrl = clip.embedUrl,
            platformName = clip.platformName,
            youtubeVideoId = resolvedYoutubeId,
            thumbnailUrl = clip.thumbnailUrl,
            durationSeconds = clip.durationSeconds,
            watchedAt = now
        )
        dao.upsertMedia(updated)
        restoredReconciler.reconcileForMedia(updated)
        return updated
    }

    suspend fun toggleBookmark(clip: YouTubeFeedClip): Boolean {
        val existing = dao.getMediaById(clip.id)
        if (existing == null) {
            dao.upsertMedia(
                MediaItemEntity(
                    id = clip.id,
                    title = clip.title,
                    channelName = clip.channelName,
                    sourceUrl = clip.sourceUrl,
                    directStreamUrl = clip.directStreamUrl,
                    embedUrl = clip.embedUrl,
                    platformName = clip.platformName,
                    youtubeVideoId = clip.youtubeVideoId,
                    thumbnailUrl = clip.thumbnailUrl,
                    durationSeconds = clip.durationSeconds,
                    isBookmarkedForDownload = true
                )
            )
            return true
        }
        val next = !existing.isBookmarkedForDownload
        dao.setBookmarked(existing.id, next)
        return next
    }

    suspend fun toggleBookmarkById(id: String) {
        val existing = dao.getMediaById(id) ?: return
        dao.setBookmarked(id, !existing.isBookmarkedForDownload)
    }

    suspend fun updateCapturedStreamUrl(id: String, streamUrl: String) {
        dao.updateDirectStreamUrl(id, streamUrl)
    }

    suspend fun prepareForDownload(
        clip: YouTubeFeedClip,
        downloadType: DownloadMediaType,
        scheduledTimeMillis: Long?
    ): MediaItemEntity {
        val existing = dao.getMediaById(clip.id)
        val status = if (scheduledTimeMillis != null) DownloadStatus.SCHEDULED else DownloadStatus.QUEUED
        val resolvedYoutubeId = extractCanonicalYouTubeId(
            youtubeVideoId = clip.youtubeVideoId ?: existing?.youtubeVideoId,
            mediaId = clip.id,
            sourceUrl = clip.sourceUrl.ifBlank { existing?.sourceUrl }
        )
        val resolvedTitle = when {
            existing != null && !isPlaceholderYouTubeTitle(existing.title) && isPlaceholderYouTubeTitle(clip.title) ->
                existing.title
            else -> clip.title.ifBlank { existing?.title.orEmpty() }
        }
        val persistedDirectUrl = if (!resolvedYoutubeId.isNullOrBlank()) {
            null
        } else {
            clip.directStreamUrl ?: existing?.directStreamUrl
        }
        val entity = (existing ?: MediaItemEntity(
            id = clip.id,
            title = resolvedTitle.ifBlank { clip.id },
            channelName = clip.channelName,
            sourceUrl = clip.sourceUrl,
            directStreamUrl = persistedDirectUrl,
            embedUrl = clip.embedUrl,
            platformName = clip.platformName,
            youtubeVideoId = resolvedYoutubeId,
            thumbnailUrl = clip.thumbnailUrl,
            durationSeconds = clip.durationSeconds
        )).copy(
            title = resolvedTitle.ifBlank { existing?.title ?: clip.id },
            youtubeVideoId = resolvedYoutubeId ?: existing?.youtubeVideoId,
            directStreamUrl = persistedDirectUrl,
            embedUrl = clip.embedUrl ?: existing?.embedUrl,
            downloadStatus = status,
            downloadType = downloadType,
            scheduledTimeMillis = scheduledTimeMillis,
            isBookmarkedForDownload = if (scheduledTimeMillis != null) true else (existing?.isBookmarkedForDownload ?: false),
            errorMessage = null
        )
        dao.upsertMedia(entity)
        restoredReconciler.reconcileForMedia(entity)
        return entity
    }

    suspend fun updateDownloadQueueState(
        id: String,
        status: DownloadStatus,
        downloadType: DownloadMediaType,
        scheduledTimeMillis: Long?
    ) {
        dao.updateDownloadQueueState(
            id = id,
            status = status,
            downloadType = downloadType,
            scheduledTimeMillis = scheduledTimeMillis,
            errorMessage = null
        )
    }

    suspend fun updateAudioExtraction(
        id: String,
        status: ExtractionStatus,
        progress: Int,
        localAudioPath: String?,
        bitrateKbps: Int,
        errorMessage: String? = null
    ) {
        dao.updateAudioExtraction(id, status, progress, localAudioPath, bitrateKbps, errorMessage)
    }

    suspend fun updatePlaybackPosition(id: String, positionMs: Long) {
        dao.updatePlaybackPosition(id, positionMs)
    }

    suspend fun updateSavedLocationLabel(id: String, locationLabel: String?) {
        dao.updateSavedLocationLabel(id, locationLabel)
    }

    suspend fun getMediaById(id: String): MediaItemEntity? = dao.getMediaById(id)

    suspend fun getMediaByIds(ids: List<String>): List<MediaItemEntity> =
        if (ids.isEmpty()) emptyList() else dao.getMediaByIds(ids)

    suspend fun getAllMediaSnapshot(): List<MediaItemEntity> = dao.getAllMediaSnapshot()

    suspend fun deleteOfflineMedia(id: String) = withContext(Dispatchers.IO) {
        val item = dao.getMediaById(id) ?: return@withContext
        item.localVideoPath?.let { File(it).takeIf(File::exists)?.delete() }
        item.localAudioPath?.let { File(it).takeIf(File::exists)?.delete() }
        dao.deleteMediaById(id)
    }

    suspend fun importLocalMediaUri(uri: Uri): MediaItemEntity = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri).orEmpty()
        var displayName = "Imported Clip"
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    displayName = cursor.getString(idx) ?: displayName
                }
            }
        }

        val isAudio = mime.startsWith("audio/") ||
            displayName.endsWith(".mp3", true) ||
            displayName.endsWith(".m4a", true)
        val ext = displayName.substringAfterLast('.', if (isAudio) "m4a" else "mp4")
        val id = "local_${UUID.randomUUID().toString().take(8)}"
        val targetDir = File(context.filesDir, if (isAudio) "offline_audio" else "offline_videos").apply { mkdirs() }
        val targetFile = File(targetDir, "$id.$ext")

        resolver.openInputStream(uri)?.use { input ->
            FileOutputStream(targetFile).use { output ->
                input.copyTo(output)
            }
        } ?: error("Cannot read selected file")

        val entity = MediaItemEntity(
            id = id,
            title = displayName.substringBeforeLast('.').ifBlank { displayName },
            channelName = "Imported Device Media",
            sourceUrl = uri.toString(),
            watchedAt = System.currentTimeMillis(),
            downloadStatus = DownloadStatus.COMPLETED,
            downloadType = if (isAudio) DownloadMediaType.AUDIO_ONLY else DownloadMediaType.VIDEO,
            downloadProgress = 100,
            downloadedBytes = targetFile.length(),
            totalBytes = targetFile.length(),
            localVideoPath = if (!isAudio) targetFile.absolutePath else null,
            localAudioPath = if (isAudio) targetFile.absolutePath else null,
            audioExtractionStatus = if (isAudio) ExtractionStatus.COMPLETED else ExtractionStatus.NONE,
            savedLocationLabel = "App Offline Storage (${if (isAudio) "offline_audio" else "offline_videos"}/${targetFile.name})"
        )
        dao.upsertMedia(entity)
        restoredReconciler.reconcileForMedia(entity)
        entity
    }

    // Custom Folders
    suspend fun createFolder(
        name: String,
        description: String = "",
        iconKey: String = "folder"
    ): Long {
        return dao.insertFolder(
            FolderEntity(
                name = name.trim(),
                description = description.trim(),
                iconKey = iconKey.ifBlank { "folder" }
            )
        )
    }

    suspend fun renameFolder(
        folderId: Long,
        name: String,
        description: String = "",
        iconKey: String = "folder"
    ) {
        dao.updateFolder(
            folderId = folderId,
            name = name.trim(),
            description = description.trim(),
            iconKey = iconKey.ifBlank { "folder" }
        )
    }

    suspend fun deleteFolder(folderId: Long) {
        dao.deleteFolder(folderId)
    }

    suspend fun addMediaToFolder(folderId: Long, mediaId: String) {
        val nextSortOrder = dao.getMaxFolderSortOrder(folderId) + 1
        dao.addMediaToFolder(
            FolderMediaCrossRef(
                folderId = folderId,
                mediaId = mediaId,
                sortOrder = nextSortOrder
            )
        )
    }

    suspend fun removeMediaFromFolder(folderId: Long, mediaId: String) {
        dao.removeMediaFromFolder(folderId, mediaId)
    }

    suspend fun moveMediaOrderInFolder(folderId: Long, mediaId: String, moveUp: Boolean) {
        val refs = dao.getFolderCrossRefs(folderId).toMutableList()
        val index = refs.indexOfFirst { it.mediaId == mediaId }
        if (index < 0) return
        val targetIndex = if (moveUp) index - 1 else index + 1
        if (targetIndex !in refs.indices) return
        val moved = refs.removeAt(index)
        refs.add(targetIndex, moved)
        refs.forEachIndexed { idx, ref ->
            dao.updateFolderItemSortOrder(folderId, ref.mediaId, idx)
        }
    }

    suspend fun moveMediaToPositionInFolder(folderId: Long, mediaId: String, targetPositionOneBased: Int) {
        val refs = dao.getFolderCrossRefs(folderId).toMutableList()
        val currentIndex = refs.indexOfFirst { it.mediaId == mediaId }
        if (currentIndex < 0 || refs.size <= 1) return
        val targetIndex = (targetPositionOneBased - 1).coerceIn(0, refs.lastIndex)
        if (targetIndex == currentIndex) return
        val moved = refs.removeAt(currentIndex)
        refs.add(targetIndex, moved)
        refs.forEachIndexed { idx, ref ->
            dao.updateFolderItemSortOrder(folderId, ref.mediaId, idx)
        }
    }

    // Playlists
    suspend fun createPlaylist(
        name: String,
        description: String = "",
        folderId: Long? = null
    ): Long {
        return dao.insertPlaylist(
            PlaylistEntity(
                name = name.trim(),
                description = description.trim(),
                folderId = folderId
            )
        )
    }

    suspend fun renamePlaylist(
        playlistId: Long,
        name: String,
        description: String = "",
        folderId: Long? = null
    ) {
        dao.updatePlaylist(playlistId, name.trim(), description.trim(), folderId)
    }

    suspend fun movePlaylistToFolder(playlistId: Long, folderId: Long?) {
        dao.movePlaylistToFolder(playlistId, folderId)
    }

    suspend fun deletePlaylist(playlistId: Long) {
        dao.deletePlaylist(playlistId)
    }

    suspend fun getPlaylistMediaIds(playlistId: Long): Set<String> =
        dao.getPlaylistCrossRefs(playlistId).map { it.mediaId }.toSet()

    suspend fun addMediaToPlaylist(playlistId: Long, mediaId: String) {
        val nextSortOrder = dao.getMaxPlaylistSortOrder(playlistId) + 1
        dao.addMediaToPlaylist(
            PlaylistMediaCrossRef(
                playlistId = playlistId,
                mediaId = mediaId,
                sortOrder = nextSortOrder
            )
        )
    }

    suspend fun removeMediaFromPlaylist(playlistId: Long, mediaId: String) {
        dao.removeMediaFromPlaylist(playlistId, mediaId)
    }

    suspend fun moveMediaOrderInPlaylist(playlistId: Long, mediaId: String, moveUp: Boolean) {
        val refs = dao.getPlaylistCrossRefs(playlistId).toMutableList()
        val index = refs.indexOfFirst { it.mediaId == mediaId }
        if (index < 0) return
        val targetIndex = if (moveUp) index - 1 else index + 1
        if (targetIndex !in refs.indices) return
        val moved = refs.removeAt(index)
        refs.add(targetIndex, moved)
        refs.forEachIndexed { idx, ref ->
            dao.updatePlaylistItemSortOrder(playlistId, ref.mediaId, idx)
        }
    }

    suspend fun moveMediaToPositionInPlaylist(playlistId: Long, mediaId: String, targetPositionOneBased: Int) {
        val refs = dao.getPlaylistCrossRefs(playlistId).toMutableList()
        val currentIndex = refs.indexOfFirst { it.mediaId == mediaId }
        if (currentIndex < 0 || refs.size <= 1) return
        val targetIndex = (targetPositionOneBased - 1).coerceIn(0, refs.lastIndex)
        if (targetIndex == currentIndex) return
        val moved = refs.removeAt(currentIndex)
        refs.add(targetIndex, moved)
        refs.forEachIndexed { idx, ref ->
            dao.updatePlaylistItemSortOrder(playlistId, ref.mediaId, idx)
        }
    }

    suspend fun getAllFoldersSnapshot(): List<FolderEntity> = dao.getAllFoldersSnapshot()

    suspend fun getFolderCrossRefs(folderId: Long): List<FolderMediaCrossRef> = dao.getFolderCrossRefs(folderId)

    suspend fun getAllPlaylistsSnapshot(): List<PlaylistEntity> = dao.getAllPlaylistsSnapshot()

    suspend fun getPlaylistCrossRefs(playlistId: Long): List<PlaylistMediaCrossRef> = dao.getPlaylistCrossRefs(playlistId)

    suspend fun restoreLibraryFromBackup(
        clips: List<MediaItemEntity>,
        folders: List<Triple<FolderEntity, List<String>, Unit>>,
        playlists: List<Triple<PlaylistEntity, String?, List<String>>>
    ): Triple<Int, Int, Int> {
        val clipById = clips.associateBy { it.id }
        val folderSpecs = folders.map { (folderMeta, ids, _) ->
            RestoredFolderRestoreSpec(
                folder = folderMeta,
                orderedTargets = ids.map { id ->
                    val clip = clipById[id]
                    ContainerTrackTarget(
                        mediaId = id,
                        title = clip?.title.orEmpty(),
                        channelName = clip?.channelName.orEmpty(),
                        sourceUrl = clip?.sourceUrl.orEmpty(),
                        youtubeVideoId = clip?.youtubeVideoId
                    )
                }
            )
        }
        val playlistSpecs = playlists.map { (playlistMeta, parentFolderName, ids) ->
            RestoredPlaylistRestoreSpec(
                playlist = playlistMeta,
                parentFolderName = parentFolderName,
                orderedTargets = ids.map { id ->
                    val clip = clipById[id]
                    ContainerTrackTarget(
                        mediaId = id,
                        title = clip?.title.orEmpty(),
                        channelName = clip?.channelName.orEmpty(),
                        sourceUrl = clip?.sourceUrl.orEmpty(),
                        youtubeVideoId = clip?.youtubeVideoId
                    )
                }
            )
        }
        return restoreLibraryFromBackupWithTargets(clips, folderSpecs, playlistSpecs)
    }

    suspend fun restoreLibraryFromBackupWithTargets(
        clips: List<MediaItemEntity>,
        folders: List<RestoredFolderRestoreSpec>,
        playlists: List<RestoredPlaylistRestoreSpec>
    ): Triple<Int, Int, Int> = withContext(Dispatchers.IO) {
        var clipsRestored = 0
        val clipById = linkedMapOf<String, MediaItemEntity>()
        clips.forEach { rawClip ->
            if (rawClip.id.isBlank()) return@forEach
            val resolvedYtId = extractCanonicalYouTubeId(
                youtubeVideoId = rawClip.youtubeVideoId,
                mediaId = rawClip.id,
                sourceUrl = rawClip.sourceUrl
            )
            val normalizedSourceUrl = rawClip.sourceUrl.ifBlank {
                if (!resolvedYtId.isNullOrBlank()) "https://www.youtube.com/watch?v=$resolvedYtId" else ""
            }
            val clip = rawClip.copy(
                sourceUrl = normalizedSourceUrl,
                youtubeVideoId = resolvedYtId,
                thumbnailUrl = rawClip.thumbnailUrl ?: resolvedYtId?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }
            )
            clipById[clip.id] = clip
            val existing = dao.getMediaById(clip.id)
            if (existing == null) {
                dao.insertMediaIfMissing(clip)
                clipsRestored++
            } else {
                val resolvedVideoPath = clip.localVideoPath?.takeIf { File(it).exists() } ?: existing.localVideoPath
                val resolvedAudioPath = clip.localAudioPath?.takeIf { File(it).exists() } ?: existing.localAudioPath
                val betterTitle = when {
                    !isPlaceholderYouTubeTitle(clip.title) -> clip.title
                    existing.title.isNotBlank() -> existing.title
                    else -> clip.title
                }
                val merged = existing.copy(
                    title = betterTitle,
                    channelName = clip.channelName.ifBlank { existing.channelName },
                    sourceUrl = clip.sourceUrl.ifBlank { existing.sourceUrl },
                    youtubeVideoId = clip.youtubeVideoId ?: existing.youtubeVideoId,
                    thumbnailUrl = clip.thumbnailUrl ?: existing.thumbnailUrl,
                    localVideoPath = resolvedVideoPath,
                    localAudioPath = resolvedAudioPath,
                    downloadStatus = if (resolvedVideoPath != null || resolvedAudioPath != null) DownloadStatus.COMPLETED else existing.downloadStatus,
                    downloadProgress = if (resolvedVideoPath != null || resolvedAudioPath != null) 100 else existing.downloadProgress,
                    downloadedBytes = maxOf(existing.downloadedBytes, clip.downloadedBytes),
                    totalBytes = maxOf(existing.totalBytes, clip.totalBytes),
                    audioExtractionStatus = if (resolvedAudioPath != null) ExtractionStatus.COMPLETED else existing.audioExtractionStatus,
                    audioExtractionProgress = if (resolvedAudioPath != null) 100 else existing.audioExtractionProgress,
                    savedLocationLabel = clip.savedLocationLabel?.takeIf { it.isNotBlank() } ?: existing.savedLocationLabel
                )
                dao.upsertMedia(merged)
            }
        }

        // Synthesize missing entities referenced by folders/playlists when clips list omitted them
        val allTargets = folders.flatMap { it.orderedTargets } + playlists.flatMap { it.orderedTargets }
        allTargets.forEach { target ->
            if (target.mediaId.isBlank()) return@forEach
            if (dao.getMediaById(target.mediaId) != null) return@forEach
            val fromClips = clipById[target.mediaId]
            if (fromClips != null) {
                dao.insertMediaIfMissing(fromClips)
                return@forEach
            }
            val ytId = extractCanonicalYouTubeId(target.youtubeVideoId, target.mediaId, target.sourceUrl)
            val fallbackSourceUrl = target.sourceUrl.ifBlank {
                if (!ytId.isNullOrBlank()) "https://www.youtube.com/watch?v=$ytId" else ""
            }
            val hasUsefulInfo = target.title.isNotBlank() || !ytId.isNullOrBlank() || fallbackSourceUrl.isNotBlank()
            if (hasUsefulInfo) {
                val stubTitle = target.title.ifBlank {
                    if (!ytId.isNullOrBlank()) "YouTube Video ($ytId)" else "Restored Track (${target.mediaId})"
                }
                dao.insertMediaIfMissing(
                    MediaItemEntity(
                        id = target.mediaId,
                        title = stubTitle,
                        channelName = target.channelName.ifBlank { if (!ytId.isNullOrBlank()) "YouTube" else "Restored" },
                        sourceUrl = fallbackSourceUrl,
                        platformName = if (!ytId.isNullOrBlank()) "YouTube" else "Restored",
                        youtubeVideoId = ytId,
                        thumbnailUrl = ytId?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" },
                        watchedAt = System.currentTimeMillis(),
                        downloadStatus = DownloadStatus.NONE
                    )
                )
                clipsRestored++
            }
        }

        val generatedRules = mutableListOf<RestoredContainerRule>()

        val folderByName = dao.getAllFoldersSnapshot()
            .associateBy { it.name.trim().lowercase() }
            .toMutableMap()
        var foldersRestored = 0
        folders.forEach { spec ->
            val folderMeta = spec.folder
            val key = folderMeta.name.trim().lowercase()
            if (key.isBlank()) return@forEach
            val existingFolder = folderByName[key]
            if (existingFolder == null) {
                val newId = dao.insertFolder(
                    FolderEntity(
                        name = folderMeta.name.trim(),
                        description = folderMeta.description.trim(),
                        iconKey = folderMeta.iconKey.ifBlank { "folder" }
                    )
                )
                folderByName[key] = FolderEntity(
                    id = newId,
                    name = folderMeta.name.trim(),
                    description = folderMeta.description.trim(),
                    iconKey = folderMeta.iconKey.ifBlank { "folder" }
                )
                foldersRestored++
            }
            spec.orderedTargets.forEachIndexed { index, target ->
                val enrichedTarget = enrichTargetFromClips(target, clipById[target.mediaId])
                generatedRules += buildRuleFromTarget(
                    containerType = RestoredContainerType.FOLDER,
                    containerDisplayName = folderMeta.name.trim(),
                    target = enrichedTarget,
                    sortIndex = index
                )
            }
        }

        val playlistByName = dao.getAllPlaylistsSnapshot()
            .associateBy { it.name.trim().lowercase() }
            .toMutableMap()
        var playlistsRestored = 0
        playlists.forEach { spec ->
            val playlistMeta = spec.playlist
            val key = playlistMeta.name.trim().lowercase()
            if (key.isBlank()) return@forEach
            val resolvedFolderId = spec.parentFolderName
                ?.trim()
                ?.lowercase()
                ?.takeIf { it.isNotBlank() }
                ?.let { folderByName[it]?.id }
            val existingPlaylist = playlistByName[key]
            if (existingPlaylist == null) {
                val newId = dao.insertPlaylist(
                    PlaylistEntity(
                        name = playlistMeta.name.trim(),
                        description = playlistMeta.description.trim(),
                        folderId = resolvedFolderId
                    )
                )
                playlistByName[key] = PlaylistEntity(
                    id = newId,
                    name = playlistMeta.name.trim(),
                    description = playlistMeta.description.trim(),
                    folderId = resolvedFolderId
                )
                playlistsRestored++
            }
            spec.orderedTargets.forEachIndexed { index, target ->
                val enrichedTarget = enrichTargetFromClips(target, clipById[target.mediaId])
                generatedRules += buildRuleFromTarget(
                    containerType = RestoredContainerType.PLAYLIST,
                    containerDisplayName = playlistMeta.name.trim(),
                    target = enrichedTarget,
                    sortIndex = index
                )
            }
        }

        restoredReconciler.recordRules(generatedRules)
        restoredReconciler.reconcileAllRules()

        Triple(clipsRestored, foldersRestored, playlistsRestored)
    }

    private fun enrichTargetFromClips(
        target: ContainerTrackTarget,
        clip: MediaItemEntity?
    ): ContainerTrackTarget {
        if (clip == null) return target
        return target.copy(
            title = target.title.takeUnless { isPlaceholderYouTubeTitle(it) } ?: clip.title,
            channelName = target.channelName.ifBlank { clip.channelName },
            sourceUrl = target.sourceUrl.ifBlank { clip.sourceUrl },
            youtubeVideoId = target.youtubeVideoId ?: clip.youtubeVideoId
        )
    }

    suspend fun relinkOrImportDiscoveredMedia(
        discovered: List<DiscoveredOfflineMedia>
    ): Pair<Int, Int> = withContext(Dispatchers.IO) {
        if (discovered.isEmpty()) return@withContext 0 to 0

        val currentEntities = dao.getAllMediaSnapshot().toMutableList()
        val existingVideoPaths = currentEntities.mapNotNull { path ->
            path.localVideoPath?.takeIf { File(it).exists() }?.let { File(it).absolutePath }
        }.toMutableSet()
        val existingAudioPaths = currentEntities.mapNotNull { path ->
            path.localAudioPath?.takeIf { File(it).exists() }?.let { File(it).absolutePath }
        }.toMutableSet()

        val byId = linkedMapOf<String, MediaItemEntity>()
        val byYtId = linkedMapOf<String, MutableList<MediaItemEntity>>()
        val byNormKey = linkedMapOf<String, MutableList<MediaItemEntity>>()
        val byLooseKey = linkedMapOf<String, MutableList<MediaItemEntity>>()
        fun indexEntity(entity: MediaItemEntity) {
            byId[entity.id] = entity
            extractCanonicalYouTubeId(entity.youtubeVideoId, entity.id, entity.sourceUrl)?.let { yt ->
                byYtId.getOrPut(yt) { mutableListOf() }.add(entity)
            }
            val cleanTitle = stripEmbeddedBackupId(entity.title)
            val keys = buildSet {
                add(normalizeMediaMatchKey(cleanTitle))
                add(normalizeMediaMatchKey(sanitizeMediaFileName(cleanTitle, entity.id)))
            }
            keys.filter { it.isNotBlank() }.forEach { key ->
                byNormKey.getOrPut(key) { mutableListOf() }.add(entity)
            }
            val loose = normalizeLooseSongTitleKey(cleanTitle)
            if (loose.length >= 6) {
                byLooseKey.getOrPut(loose) { mutableListOf() }.add(entity)
            }
        }
        currentEntities.forEach(::indexEntity)

        var relinkedCount = 0
        var importedCount = 0

        for (item in discovered) {
            val directLocal = item.localFilePath?.let(::File)?.takeIf { it.exists() && it.length() > 0L }
            if (directLocal != null) {
                val abs = directLocal.absolutePath
                if ((!item.isAudio && abs in existingVideoPaths) || (item.isAudio && abs in existingAudioPaths)) {
                    continue
                }
            }

            val embeddedId = extractEmbeddedBackupId(item.displayName)
            val embeddedYtId = embeddedId?.let { extractCanonicalYouTubeId(null, it, null) }
            val cleanDisplayName = stripEmbeddedBackupId(item.displayName)
            val matchKey = normalizeMediaMatchKey(cleanDisplayName)
            val looseKey = normalizeLooseSongTitleKey(cleanDisplayName)

            val candidateList = buildList {
                embeddedId?.let { id -> byId[id]?.let(::add) }
                embeddedYtId?.let { yt -> addAll(byYtId[yt].orEmpty()) }
                if (matchKey.isNotBlank()) addAll(byNormKey[matchKey].orEmpty())
                if (looseKey.length >= 6) addAll(byLooseKey[looseKey].orEmpty())
            }.distinctBy { it.id }

            val matchedEntity = candidateList.firstOrNull { candidate ->
                if (item.isAudio) {
                    candidate.localAudioPath.isNullOrBlank() || !File(candidate.localAudioPath).exists()
                } else {
                    candidate.localVideoPath.isNullOrBlank() || !File(candidate.localVideoPath).exists()
                }
            }

            // Skip standalone re-import if an active offline entity for the same ID, YouTube ID, or clean title & format already exists
            val alreadyHasSameFormatEntity = candidateList.any { candidate ->
                if (item.isAudio) {
                    !candidate.localAudioPath.isNullOrBlank() && File(candidate.localAudioPath).exists()
                } else {
                    !candidate.localVideoPath.isNullOrBlank() && File(candidate.localVideoPath).exists()
                }
            }
            if (matchedEntity == null && alreadyHasSameFormatEntity) {
                continue
            }

            val targetId = matchedEntity?.id
                ?: embeddedId?.takeIf { it.isNotBlank() && byId[it] == null }
                ?: "local_${UUID.randomUUID().toString().take(8)}"
            val resolvedFile: File? = if (directLocal != null) {
                directLocal
            } else if (item.contentUri != null) {
                val subDirName = when {
                    item.isAudio && item.locationLabel.contains("mp3Cut", ignoreCase = true) -> "offline_audio/mp3Cut"
                    item.isAudio -> "offline_audio"
                    else -> "offline_videos"
                }
                val targetDir = File(context.filesDir, subDirName).apply { mkdirs() }
                val baseTitle = cleanDisplayName.ifBlank { targetId }
                val outFile = resolveUniqueLocalFile(targetDir, baseTitle, item.extension, targetId)
                val copied = MediaExportHelper.copyContentUriToAppStorage(context, item.contentUri, outFile)
                if (copied) outFile else null
            } else {
                null
            }

            if (resolvedFile == null || !resolvedFile.exists() || resolvedFile.length() <= 0L) {
                continue
            }

            if (matchedEntity != null) {
                val updated = if (item.isAudio) {
                    matchedEntity.copy(
                        localAudioPath = resolvedFile.absolutePath,
                        downloadStatus = DownloadStatus.COMPLETED,
                        downloadProgress = 100,
                        downloadedBytes = maxOf(matchedEntity.downloadedBytes, resolvedFile.length()),
                        totalBytes = maxOf(matchedEntity.totalBytes, resolvedFile.length()),
                        audioExtractionStatus = ExtractionStatus.COMPLETED,
                        audioExtractionProgress = 100,
                        savedLocationLabel = item.locationLabel
                    )
                } else {
                    matchedEntity.copy(
                        localVideoPath = resolvedFile.absolutePath,
                        downloadStatus = DownloadStatus.COMPLETED,
                        downloadType = if (!matchedEntity.localAudioPath.isNullOrBlank()) {
                            DownloadMediaType.VIDEO_AND_AUDIO
                        } else {
                            DownloadMediaType.VIDEO
                        },
                        downloadProgress = 100,
                        downloadedBytes = maxOf(matchedEntity.downloadedBytes, resolvedFile.length()),
                        totalBytes = maxOf(matchedEntity.totalBytes, resolvedFile.length()),
                        savedLocationLabel = item.locationLabel
                    )
                }
                dao.upsertMedia(updated)
                val idx = currentEntities.indexOfFirst { it.id == updated.id }
                if (idx >= 0) currentEntities[idx] = updated
                byId[updated.id] = updated
                if (item.isAudio) existingAudioPaths.add(resolvedFile.absolutePath)
                else existingVideoPaths.add(resolvedFile.absolutePath)
                relinkedCount++
            } else {
                val cleanTitle = cleanDisplayName.ifBlank { item.displayName.substringBeforeLast('.') }
                val recoveredYtId = embeddedYtId ?: extractCanonicalYouTubeId(null, targetId, null)
                val recoveredSourceUrl = recoveredYtId?.let { "https://www.youtube.com/watch?v=$it" }
                    ?: item.contentUri?.toString()
                    ?: resolvedFile.toURI().toString()
                val recoveredThumb = recoveredYtId?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }
                val newEntity = MediaItemEntity(
                    id = targetId,
                    title = cleanTitle,
                    channelName = when {
                        item.locationLabel.contains("mp3Cut", ignoreCase = true) -> "Restored MP3 Cut"
                        !recoveredYtId.isNullOrBlank() -> "YouTube"
                        else -> "Device OfflineVideoTube"
                    },
                    sourceUrl = recoveredSourceUrl,
                    youtubeVideoId = recoveredYtId,
                    thumbnailUrl = recoveredThumb,
                    platformName = when {
                        item.locationLabel.contains("mp3Cut", ignoreCase = true) -> "MP3 Cut"
                        !recoveredYtId.isNullOrBlank() -> "YouTube (Restored)"
                        item.isAudio -> "Device Audio"
                        else -> "Device Video"
                    },
                    watchedAt = System.currentTimeMillis(),
                    downloadStatus = DownloadStatus.COMPLETED,
                    downloadType = if (item.isAudio) DownloadMediaType.AUDIO_ONLY else DownloadMediaType.VIDEO,
                    downloadProgress = 100,
                    downloadedBytes = resolvedFile.length(),
                    totalBytes = resolvedFile.length(),
                    localVideoPath = if (!item.isAudio) resolvedFile.absolutePath else null,
                    localAudioPath = if (item.isAudio) resolvedFile.absolutePath else null,
                    audioExtractionStatus = if (item.isAudio) ExtractionStatus.COMPLETED else ExtractionStatus.NONE,
                    audioExtractionProgress = if (item.isAudio) 100 else 0,
                    savedLocationLabel = item.locationLabel
                )
                dao.upsertMedia(newEntity)
                currentEntities.add(newEntity)
                indexEntity(newEntity)
                if (item.isAudio) existingAudioPaths.add(resolvedFile.absolutePath)
                else existingVideoPaths.add(resolvedFile.absolutePath)
                importedCount++
            }
        }

        reconcileAllRestoredContainerLinks()
        relinkedCount to importedCount
    }

    suspend fun updateMediaSavedLocationLabel(mediaId: String, label: String) = withContext(Dispatchers.IO) {
        val existing = dao.getMediaById(mediaId) ?: return@withContext
        if (existing.savedLocationLabel != label && label.isNotBlank()) {
            dao.upsertMedia(existing.copy(savedLocationLabel = label))
        }
    }

    suspend fun relinkBackupClipsFromPermanentStorage(
        hints: List<BackupPermanentMediaHint>,
        discovered: List<DiscoveredOfflineMedia>
    ): Pair<Int, Int> = withContext(Dispatchers.IO) {
        if (discovered.isEmpty()) return@withContext 0 to 0

        fun discoveredKey(item: DiscoveredOfflineMedia): String =
            item.localFilePath?.let { "file:$it" }
                ?: item.contentUri?.let { "uri:$it" }
                ?: "name:${item.displayName}:${item.sizeBytes}"

        val usedKeys = mutableSetOf<String>()
        var exactRelinked = 0

        suspend fun materializeDiscovered(item: DiscoveredOfflineMedia, targetId: String): File? {
            val directLocal = item.localFilePath?.let(::File)?.takeIf { it.exists() && it.length() > 0L }
            if (directLocal != null) return directLocal
            val uri = item.contentUri ?: return null
            val subDirName = when {
                item.isAudio && item.locationLabel.contains("mp3Cut", ignoreCase = true) -> "offline_audio/mp3Cut"
                item.isAudio -> "offline_audio"
                else -> "offline_videos"
            }
            val targetDir = File(context.filesDir, subDirName).apply { mkdirs() }
            val baseTitle = item.displayName.substringBeforeLast('.').ifBlank { targetId }
            val outFile = resolveUniqueLocalFile(targetDir, baseTitle, item.extension, targetId)
            val copied = MediaExportHelper.copyContentUriToAppStorage(context, uri, outFile)
            return if (copied && outFile.exists() && outFile.length() > 0L) outFile else null
        }

        for (hint in hints) {
            val current = dao.getMediaById(hint.mediaId) ?: continue
            var updated = current
            var changed = false

            val needsVideo = updated.localVideoPath.isNullOrBlank() || !File(updated.localVideoPath!!).let { it.exists() && it.length() > 0L }
            if (needsVideo) {
                val available = discovered.filter { discoveredKey(it) !in usedKeys }
                val matchedVideo = findBestDiscoveredMatchForBackupClip(hint, available, isAudio = false)
                if (matchedVideo != null) {
                    val file = materializeDiscovered(matchedVideo, updated.id)
                    if (file != null) {
                        val restoredLabel = "${matchedVideo.locationLabel} • Restored"
                        updated = updated.copy(
                            localVideoPath = file.absolutePath,
                            downloadStatus = DownloadStatus.COMPLETED,
                            downloadType = if (!updated.localAudioPath.isNullOrBlank()) {
                                DownloadMediaType.VIDEO_AND_AUDIO
                            } else {
                                DownloadMediaType.VIDEO
                            },
                            downloadProgress = 100,
                            downloadedBytes = maxOf(updated.downloadedBytes, file.length()),
                            totalBytes = maxOf(updated.totalBytes, file.length()),
                            savedLocationLabel = restoredLabel
                        )
                        usedKeys.add(discoveredKey(matchedVideo))
                        changed = true
                    }
                }
            }

            val needsAudio = updated.localAudioPath.isNullOrBlank() || !File(updated.localAudioPath!!).let { it.exists() && it.length() > 0L }
            if (needsAudio) {
                val available = discovered.filter { discoveredKey(it) !in usedKeys }
                val matchedAudio = findBestDiscoveredMatchForBackupClip(hint, available, isAudio = true)
                if (matchedAudio != null) {
                    val file = materializeDiscovered(matchedAudio, updated.id)
                    if (file != null) {
                        val audioLabel = "${matchedAudio.locationLabel} • Restored"
                        val combinedLabel = when {
                            updated.savedLocationLabel.isNullOrBlank() -> audioLabel
                            updated.savedLocationLabel!!.contains(matchedAudio.displayName) -> updated.savedLocationLabel
                            updated.savedLocationLabel!!.startsWith("Previously downloaded", ignoreCase = true) -> audioLabel
                            else -> "${updated.savedLocationLabel} • $audioLabel"
                        }
                        updated = updated.copy(
                            localAudioPath = file.absolutePath,
                            downloadStatus = DownloadStatus.COMPLETED,
                            downloadType = if (!updated.localVideoPath.isNullOrBlank()) {
                                DownloadMediaType.VIDEO_AND_AUDIO
                            } else {
                                DownloadMediaType.AUDIO_ONLY
                            },
                            downloadProgress = 100,
                            downloadedBytes = maxOf(updated.downloadedBytes, file.length()),
                            totalBytes = maxOf(updated.totalBytes, file.length()),
                            audioExtractionStatus = ExtractionStatus.COMPLETED,
                            audioExtractionProgress = 100,
                            savedLocationLabel = combinedLabel
                        )
                        usedKeys.add(discoveredKey(matchedAudio))
                        changed = true
                    }
                }
            }

            if (changed) {
                dao.upsertMedia(updated)
                exactRelinked++
            }
        }

        val remaining = discovered.filter { discoveredKey(it) !in usedKeys }
        val (extraRelinked, imported) = relinkOrImportDiscoveredMedia(remaining)
        reconcileAllRestoredContainerLinks()
        (exactRelinked + extraRelinked) to imported
    }

    suspend fun updateMp3Id3Metadata(
        itemId: String?,
        mp3FilePath: String?,
        title: String,
        artist: String,
        album: String
    ): Result<MediaItemEntity?> {
        val cleanTitle = title.trim()
        val cleanArtist = artist.trim()
        val cleanAlbum = album.trim().ifBlank { "Offline Video Tube" }
        require(cleanTitle.isNotEmpty()) { "Title cannot be empty" }

        val targetPath = mp3FilePath?.takeIf { it.isNotBlank() }
            ?: itemId?.let { dao.getMediaById(it)?.localAudioPath }
        if (!targetPath.isNullOrBlank() && File(targetPath).let { it.exists() && it.extension.equals("mp3", ignoreCase = true) }) {
            Mp3Id3TagHelper.writeMp3Id3Tags(
                filePath = targetPath,
                title = cleanTitle,
                artist = cleanArtist,
                album = cleanAlbum
            ).getOrElse { return Result.failure(it) }
        }

        if (!itemId.isNullOrBlank()) {
            val existing = dao.getMediaById(itemId)
            val resolvedArtist = cleanArtist.ifBlank { existing?.channelName ?: "Offline Media" }
            dao.updateTitleAndArtist(itemId, cleanTitle, resolvedArtist)
            return Result.success(dao.getMediaById(itemId))
        }
        return Result.success(null)
    }
}
