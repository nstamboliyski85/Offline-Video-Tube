package com.example.data.model

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Junction
import androidx.room.PrimaryKey
import androidx.room.Relation
import kotlinx.serialization.Serializable

enum class DownloadStatus {
    NONE,
    QUEUED,
    SCHEDULED,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED
}

enum class DownloadMediaType {
    VIDEO,
    AUDIO_ONLY,
    VIDEO_AND_AUDIO
}

enum class ExtractionStatus {
    NONE,
    EXTRACTING,
    COMPLETED,
    FAILED
}

@Entity(tableName = "media_items")
data class MediaItemEntity(
    @PrimaryKey val id: String,
    val title: String,
    val channelName: String,
    val sourceUrl: String,
    val directStreamUrl: String? = null,
    val embedUrl: String? = null,
    val platformName: String = "YouTube",
    val youtubeVideoId: String? = null,
    val thumbnailUrl: String? = null,
    val durationSeconds: Long = 0L,
    val watchedAt: Long = 0L,
    val lastPlaybackPositionMs: Long = 0L,
    val isBookmarkedForDownload: Boolean = false,
    val scheduledTimeMillis: Long? = null,
    val downloadStatus: DownloadStatus = DownloadStatus.NONE,
    val downloadType: DownloadMediaType = DownloadMediaType.VIDEO,
    val downloadProgress: Int = 0,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val localVideoPath: String? = null,
    val localAudioPath: String? = null,
    val audioBitrateKbps: Int = 320,
    val audioExtractionStatus: ExtractionStatus = ExtractionStatus.NONE,
    val audioExtractionProgress: Int = 0,
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val savedLocationLabel: String? = null
) {
    val isOfflineVideoAvailable: Boolean
        get() = !localVideoPath.isNullOrBlank()

    val isOfflineAudioAvailable: Boolean
        get() = !localAudioPath.isNullOrBlank()
}

@Entity(tableName = "folders")
data class FolderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val description: String = "",
    val iconKey: String = "folder",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "playlists",
    foreignKeys = [
        ForeignKey(
            entity = FolderEntity::class,
            parentColumns = ["id"],
            childColumns = ["folderId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [Index("folderId")]
)
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val description: String = "",
    val folderId: Long? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "playlist_media_cross_ref",
    primaryKeys = ["playlistId", "mediaId"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = MediaItemEntity::class,
            parentColumns = ["id"],
            childColumns = ["mediaId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("playlistId"), Index("mediaId")]
)
data class PlaylistMediaCrossRef(
    val playlistId: Long,
    val mediaId: String,
    val sortOrder: Int = 0,
    val addedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "folder_media_cross_ref",
    primaryKeys = ["folderId", "mediaId"],
    foreignKeys = [
        ForeignKey(
            entity = FolderEntity::class,
            parentColumns = ["id"],
            childColumns = ["folderId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = MediaItemEntity::class,
            parentColumns = ["id"],
            childColumns = ["mediaId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("folderId"), Index("mediaId")]
)
data class FolderMediaCrossRef(
    val folderId: Long,
    val mediaId: String,
    val sortOrder: Int = 0,
    val addedAt: Long = System.currentTimeMillis()
)

data class PlaylistWithItems(
    @Embedded val playlist: PlaylistEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(
            value = PlaylistMediaCrossRef::class,
            parentColumn = "playlistId",
            entityColumn = "mediaId"
        )
    )
    val items: List<MediaItemEntity>
)

data class FolderWithContent(
    @Embedded val folder: FolderEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "folderId"
    )
    val playlists: List<PlaylistEntity>,
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(
            value = FolderMediaCrossRef::class,
            parentColumn = "folderId",
            entityColumn = "mediaId"
        )
    )
    val items: List<MediaItemEntity>
)

@Serializable
data class YouTubeFeedClip(
    val id: String,
    val title: String,
    val channelName: String,
    val sourceUrl: String,
    val directStreamUrl: String? = null,
    val embedUrl: String? = null,
    val platformName: String = "YouTube",
    val youtubeVideoId: String? = null,
    val thumbnailUrl: String? = null,
    val durationSeconds: Long = 0L,
    val publishedLabel: String = "",
    val isDirectDownloadable: Boolean = false
)
