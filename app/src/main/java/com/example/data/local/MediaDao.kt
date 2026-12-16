package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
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
import kotlinx.coroutines.flow.Flow

@Dao
interface MediaDao {
    @Query("SELECT * FROM media_items ORDER BY createdAt DESC")
    fun observeAllMedia(): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items WHERE watchedAt > 0 ORDER BY watchedAt DESC")
    fun observeWatchedClips(): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items WHERE localVideoPath IS NOT NULL AND localVideoPath != '' ORDER BY createdAt DESC")
    fun observeOfflineVideos(): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items WHERE localAudioPath IS NOT NULL AND localAudioPath != '' ORDER BY createdAt DESC")
    fun observeOfflineAudio(): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items WHERE isBookmarkedForDownload = 1 OR downloadStatus IN ('QUEUED', 'SCHEDULED', 'DOWNLOADING', 'PAUSED', 'FAILED') ORDER BY createdAt DESC")
    fun observeQueueAndBookmarks(): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items WHERE id = :id")
    suspend fun getMediaById(id: String): MediaItemEntity?

    @Query("SELECT * FROM media_items WHERE id IN (:ids)")
    suspend fun getMediaByIds(ids: List<String>): List<MediaItemEntity>

    @Query("SELECT * FROM media_items ORDER BY watchedAt DESC, createdAt DESC")
    suspend fun getAllMediaSnapshot(): List<MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE downloadStatus IN ('QUEUED', 'SCHEDULED')")
    suspend fun getPendingDownloadItems(): List<MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE isBookmarkedForDownload = 1 AND downloadStatus != 'COMPLETED'")
    suspend fun getBookmarkedNotCompleted(): List<MediaItemEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMediaIfMissingWithRowId(item: MediaItemEntity): Long

    @Transaction
    suspend fun upsertMedia(item: MediaItemEntity) {
        if (insertMediaIfMissingWithRowId(item) == -1L) {
            updateMedia(item)
        }
    }

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMediaIfMissing(item: MediaItemEntity)

    @Update
    suspend fun updateMedia(item: MediaItemEntity)

    @Query("UPDATE media_items SET watchedAt = :watchedAt WHERE id = :id")
    suspend fun markWatched(id: String, watchedAt: Long)

    @Query("UPDATE media_items SET lastPlaybackPositionMs = :positionMs WHERE id = :id")
    suspend fun updatePlaybackPosition(id: String, positionMs: Long)

    @Query("UPDATE media_items SET isBookmarkedForDownload = :bookmarked WHERE id = :id")
    suspend fun setBookmarked(id: String, bookmarked: Boolean)

    @Query("UPDATE media_items SET directStreamUrl = :streamUrl WHERE id = :id")
    suspend fun updateDirectStreamUrl(id: String, streamUrl: String)

    @Query(
        """
        UPDATE media_items
        SET downloadStatus = :status,
            downloadType = :downloadType,
            scheduledTimeMillis = :scheduledTimeMillis,
            errorMessage = :errorMessage
        WHERE id = :id
        """
    )
    suspend fun updateDownloadQueueState(
        id: String,
        status: DownloadStatus,
        downloadType: DownloadMediaType,
        scheduledTimeMillis: Long?,
        errorMessage: String? = null
    )

    @Query(
        """
        UPDATE media_items
        SET downloadStatus = :status,
            downloadProgress = :progress,
            downloadedBytes = :downloadedBytes,
            totalBytes = :totalBytes,
            localVideoPath = :localVideoPath,
            localAudioPath = :localAudioPath,
            errorMessage = :errorMessage
        WHERE id = :id
        """
    )
    suspend fun updateDownloadProgress(
        id: String,
        status: DownloadStatus,
        progress: Int,
        downloadedBytes: Long,
        totalBytes: Long,
        localVideoPath: String?,
        localAudioPath: String?,
        errorMessage: String?
    )

    @Query(
        """
        UPDATE media_items
        SET audioExtractionStatus = :status,
            audioExtractionProgress = :progress,
            localAudioPath = COALESCE(:localAudioPath, localAudioPath),
            audioBitrateKbps = :bitrateKbps,
            errorMessage = :errorMessage
        WHERE id = :id
        """
    )
    suspend fun updateAudioExtraction(
        id: String,
        status: ExtractionStatus,
        progress: Int,
        localAudioPath: String?,
        bitrateKbps: Int,
        errorMessage: String? = null
    )

    @Query("UPDATE media_items SET savedLocationLabel = :locationLabel WHERE id = :id")
    suspend fun updateSavedLocationLabel(id: String, locationLabel: String?)

    @Query("UPDATE media_items SET title = :title, channelName = :artist WHERE id = :id")
    suspend fun updateTitleAndArtist(id: String, title: String, artist: String)

    @Query("DELETE FROM media_items WHERE id = :id")
    suspend fun deleteMediaById(id: String)

    // Custom Folders
    @Transaction
    @Query("SELECT * FROM folders ORDER BY createdAt DESC")
    fun observeFoldersWithContent(): Flow<List<FolderWithContent>>

    @Query("SELECT * FROM folders ORDER BY createdAt DESC")
    suspend fun getAllFoldersSnapshot(): List<FolderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFolder(folder: FolderEntity): Long

    @Query("UPDATE folders SET name = :name, description = :description, iconKey = :iconKey WHERE id = :folderId")
    suspend fun updateFolder(folderId: Long, name: String, description: String, iconKey: String)

    @Query("DELETE FROM folders WHERE id = :folderId")
    suspend fun deleteFolder(folderId: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addMediaToFolder(crossRef: FolderMediaCrossRef)

    @Query("DELETE FROM folder_media_cross_ref WHERE folderId = :folderId AND mediaId = :mediaId")
    suspend fun removeMediaFromFolder(folderId: Long, mediaId: String)

    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM folder_media_cross_ref WHERE folderId = :folderId")
    suspend fun getMaxFolderSortOrder(folderId: Long): Int

    @Query("SELECT * FROM folder_media_cross_ref WHERE folderId = :folderId ORDER BY sortOrder ASC, addedAt ASC")
    suspend fun getFolderCrossRefs(folderId: Long): List<FolderMediaCrossRef>

    @Query("UPDATE folder_media_cross_ref SET sortOrder = :sortOrder WHERE folderId = :folderId AND mediaId = :mediaId")
    suspend fun updateFolderItemSortOrder(folderId: Long, mediaId: String, sortOrder: Int)

    @Query(
        """
        SELECT media_items.* FROM media_items
        INNER JOIN folder_media_cross_ref ON media_items.id = folder_media_cross_ref.mediaId
        WHERE folder_media_cross_ref.folderId = :folderId
        ORDER BY folder_media_cross_ref.sortOrder ASC, folder_media_cross_ref.addedAt ASC
        """
    )
    fun observeFolderItemsOrdered(folderId: Long): Flow<List<MediaItemEntity>>

    // Playlists
    @Transaction
    @Query("SELECT * FROM playlists ORDER BY createdAt DESC")
    fun observePlaylistsWithItems(): Flow<List<PlaylistWithItems>>

    @Query("SELECT * FROM playlists ORDER BY createdAt DESC")
    suspend fun getAllPlaylistsSnapshot(): List<PlaylistEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Query("UPDATE playlists SET name = :name, description = :description, folderId = :folderId WHERE id = :playlistId")
    suspend fun updatePlaylist(playlistId: Long, name: String, description: String, folderId: Long?)

    @Query("UPDATE playlists SET folderId = :folderId WHERE id = :playlistId")
    suspend fun movePlaylistToFolder(playlistId: Long, folderId: Long?)

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addMediaToPlaylist(crossRef: PlaylistMediaCrossRef)

    @Query("DELETE FROM playlist_media_cross_ref WHERE playlistId = :playlistId AND mediaId = :mediaId")
    suspend fun removeMediaFromPlaylist(playlistId: Long, mediaId: String)

    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM playlist_media_cross_ref WHERE playlistId = :playlistId")
    suspend fun getMaxPlaylistSortOrder(playlistId: Long): Int

    @Query("SELECT * FROM playlist_media_cross_ref WHERE playlistId = :playlistId ORDER BY sortOrder ASC, addedAt ASC")
    suspend fun getPlaylistCrossRefs(playlistId: Long): List<PlaylistMediaCrossRef>

    @Query("UPDATE playlist_media_cross_ref SET sortOrder = :sortOrder WHERE playlistId = :playlistId AND mediaId = :mediaId")
    suspend fun updatePlaylistItemSortOrder(playlistId: Long, mediaId: String, sortOrder: Int)

    @Query(
        """
        SELECT media_items.* FROM media_items
        INNER JOIN playlist_media_cross_ref ON media_items.id = playlist_media_cross_ref.mediaId
        WHERE playlist_media_cross_ref.playlistId = :playlistId
        ORDER BY playlist_media_cross_ref.sortOrder ASC, playlist_media_cross_ref.addedAt ASC
        """
    )
    fun observePlaylistItemsOrdered(playlistId: Long): Flow<List<MediaItemEntity>>
}
