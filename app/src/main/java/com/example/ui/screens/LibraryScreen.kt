package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueuePlayNext
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.media.CleanupCandidate
import com.example.data.media.CleanupCandidateKind
import com.example.data.media.Mp3Id3Tags
import com.example.data.media.formatSavedLocationSummary
import com.example.data.media.isValidLocalMediaFile
import com.example.data.model.ExtractionStatus
import com.example.data.model.FolderWithContent
import com.example.data.model.MediaItemEntity
import com.example.data.model.PlaylistWithItems
import com.example.ui.LibraryFilter
import com.example.ui.components.AddClipsToContainerSheet
import com.example.ui.components.EditId3TagsDialog
import com.example.ui.components.FolderDialog
import com.example.ui.components.MovePlaylistToFolderDialog
import com.example.ui.components.MoveTrackPositionDialog
import com.example.ui.components.PlaylistNameDialog
import com.example.ui.components.folderIconForKey
import com.example.ui.theme.LocalExtendedColors
import com.example.ui.util.formatBytes
import kotlinx.coroutines.launch
import java.io.File

private enum class LibrarySortOrder(val label: String) {
    RECENT("Recent"),
    TITLE_AZ("A–Z"),
    SIZE_DESC("Largest"),
    DURATION_DESC("Longest")
}

@Composable
fun LibraryScreen(
    allMedia: List<MediaItemEntity>,
    offlineVideos: List<MediaItemEntity>,
    offlineAudio: List<MediaItemEntity>,
    folders: List<FolderWithContent>,
    openedFolder: FolderWithContent?,
    openedFolderOrderedItems: List<MediaItemEntity>,
    playlists: List<PlaylistWithItems>,
    filter: LibraryFilter,
    searchQuery: String,
    selectedBatchIds: Set<String>,
    onFilterChange: (LibraryFilter) -> Unit,
    onSearchChange: (String) -> Unit,
    onToggleBatchSelect: (String) -> Unit,
    onSelectAllBatch: (List<String>) -> Unit,
    onClearBatch: () -> Unit,
    onBatchExtractAudio: () -> Unit,
    onBatchAddToPlaylist: () -> Unit,
    onBatchDelete: () -> Unit,
    onPlayOffline: (MediaItemEntity, Boolean) -> Unit,
    onExtractAudio: (MediaItemEntity) -> Unit,
    onExportAudio: (MediaItemEntity) -> Unit,
    onExportVideo: (MediaItemEntity) -> Unit,
    onShareItem: (MediaItemEntity, Boolean) -> Unit,
    onDeleteItem: (String) -> Unit,
    onOpenFolder: (Long?) -> Unit,
    onPlayItemsQueue: (items: List<MediaItemEntity>, audioOnly: Boolean, startIndex: Int, title: String) -> Unit,
    onCreateFolder: (name: String, description: String, iconKey: String) -> Unit,
    onRenameFolder: (folderId: Long, name: String, description: String, iconKey: String) -> Unit,
    onDeleteFolder: (folderId: Long) -> Unit,
    onAssignMediaToFolder: (folderId: Long, mediaIds: List<String>) -> Unit,
    onRemoveFromFolder: (folderId: Long, mediaId: String) -> Unit,
    onMoveFolderTrackOrder: (folderId: Long, mediaId: String, moveUp: Boolean) -> Unit,
    onMoveFolderTrackToPosition: (folderId: Long, mediaId: String, targetPosition: Int) -> Unit = { _, _, _ -> },
    onOpenPlaylistInTab: (Long) -> Unit,
    onCreatePlaylist: (name: String, description: String, folderId: Long?) -> Unit,
    onRenamePlaylist: (playlistId: Long, name: String, description: String, folderId: Long?) -> Unit,
    onMovePlaylistToFolder: (playlistId: Long, folderId: Long?) -> Unit,
    onDeletePlaylist: (Long) -> Unit,
    onShowPlaylistPickerForSingle: (String) -> Unit,
    onImportLocalMedia: () -> Unit,
    onOpenInMp3Cutter: (MediaItemEntity) -> Unit = {},
    onLoadId3TagsForItem: suspend (MediaItemEntity) -> Mp3Id3Tags = {
        Mp3Id3Tags(title = it.title, artist = it.channelName, album = "Offline Video Tube")
    },
    onSaveId3Tags: (itemId: String?, mp3FilePath: String?, title: String, artist: String, album: String) -> Unit = { _, _, _, _, _ -> },
    onPlayNext: (MediaItemEntity) -> Unit = {},
    onAddToQueue: (MediaItemEntity) -> Unit = {},
    onRepeatDownload: (MediaItemEntity) -> Unit = {},
    onAudioOnlyFallback: (MediaItemEntity) -> Unit = {},
    onScanDeviceFolders: () -> Unit = {},
    isScanningFolders: Boolean = false,
    cleanupCandidates: List<CleanupCandidate> = emptyList(),
    onCleanupItems: (Set<String>) -> Unit = {},
    onBatchConvertMissingAudio: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val uiScope = rememberCoroutineScope()
    var editingId3Item by remember { mutableStateOf<MediaItemEntity?>(null) }
    var editingId3Initial by remember { mutableStateOf<Mp3Id3Tags?>(null) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var editingFolder by remember { mutableStateOf<FolderWithContent?>(null) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var defaultPlaylistFolderId by remember { mutableStateOf<Long?>(null) }
    var editingPlaylist by remember { mutableStateOf<PlaylistWithItems?>(null) }
    var movingPlaylist by remember { mutableStateOf<PlaylistWithItems?>(null) }
    var showAddClipsToFolderId by remember { mutableStateOf<Long?>(null) }
    var showCleanupDialog by remember { mutableStateOf(false) }
    var sortOrder by remember { mutableStateOf(LibrarySortOrder.RECENT) }

    val folderEntities = remember(folders) { folders.map { it.folder } }

    if (openedFolder != null) {
        val folderPlaylists = remember(playlists, openedFolder.folder.id) {
            playlists.filter { it.playlist.folderId == openedFolder.folder.id }
        }
        val directClips = openedFolderOrderedItems.ifEmpty { openedFolder.items }
        val playableFolderQueue = remember(directClips, folderPlaylists) {
            if (directClips.isNotEmpty()) directClips
            else folderPlaylists.flatMap { it.items }.distinctBy { it.id }
        }
        FolderDetailScreen(
            folder = openedFolder,
            nestedPlaylists = folderPlaylists,
            orderedClips = directClips,
            playableQueue = playableFolderQueue,
            onBack = { onOpenFolder(null) },
            onPlayAll = { audioOnly ->
                onPlayItemsQueue(playableFolderQueue, audioOnly, 0, openedFolder.folder.name)
            },
            onPlayTrack = { idx, audioOnly ->
                onPlayItemsQueue(directClips, audioOnly, idx, openedFolder.folder.name)
            },
            onMoveTrack = { mediaId, moveUp ->
                onMoveFolderTrackOrder(openedFolder.folder.id, mediaId, moveUp)
            },
            onMoveTrackToPosition = { mediaId, targetPos ->
                onMoveFolderTrackToPosition(openedFolder.folder.id, mediaId, targetPos)
            },
            onRemoveTrack = { mediaId ->
                onRemoveFromFolder(openedFolder.folder.id, mediaId)
            },
            onAddClips = { showAddClipsToFolderId = openedFolder.folder.id },
            onCreatePlaylistInFolder = {
                defaultPlaylistFolderId = openedFolder.folder.id
                showCreatePlaylistDialog = true
            },
            onOpenPlaylist = { playlistId -> onOpenPlaylistInTab(playlistId) },
            onPlayPlaylist = { pl, audioOnly, idx ->
                onPlayItemsQueue(pl.items, audioOnly, idx, pl.playlist.name)
            },
            onRenameFolder = { editingFolder = openedFolder },
            onRenamePlaylist = { editingPlaylist = it },
            onMovePlaylist = { movingPlaylist = it },
            onDeletePlaylist = onDeletePlaylist,
            onOrganizeSingle = onShowPlaylistPickerForSingle,
            modifier = modifier
        )
    } else {
        val totalOfflineBytes = remember(allMedia) {
            allMedia.sumOf { item ->
                if (item.isOfflineVideoAvailable || item.isOfflineAudioAvailable) item.downloadedBytes else 0L
            }
        }

        val visibleItems = remember(allMedia, offlineVideos, offlineAudio, filter, searchQuery, sortOrder) {
            val base = when (filter) {
                LibraryFilter.ALL -> allMedia
                LibraryFilter.VIDEOS -> offlineVideos
                LibraryFilter.AUDIO -> offlineAudio
                LibraryFilter.PLAYLISTS -> emptyList()
            }
            val q = searchQuery.trim()
            val searched = if (q.isBlank()) base
            else base.filter {
                it.title.contains(q, true) || it.channelName.contains(q, true)
            }
            when (sortOrder) {
                LibrarySortOrder.RECENT -> searched.sortedByDescending { maxOf(it.watchedAt, it.createdAt) }
                LibrarySortOrder.TITLE_AZ -> searched.sortedBy { it.title.lowercase() }
                LibrarySortOrder.SIZE_DESC -> searched.sortedByDescending { it.downloadedBytes }
                LibrarySortOrder.DURATION_DESC -> searched.sortedByDescending { it.durationSeconds }
            }
        }

        val visibleFolders = remember(folders, playlists, searchQuery) {
            val q = searchQuery.trim()
            if (q.isBlank()) folders
            else folders.filter { entry ->
                entry.folder.name.contains(q, true) ||
                    entry.folder.description.contains(q, true) ||
                    entry.items.any { it.title.contains(q, true) || it.channelName.contains(q, true) } ||
                    playlists.any { pl ->
                        pl.playlist.folderId == entry.folder.id &&
                            (pl.playlist.name.contains(q, true) ||
                                pl.items.any { it.title.contains(q, true) })
                    }
            }
        }

        Column(
            modifier = modifier
                .fillMaxSize()
                .testTag("library_screen")
        ) {
            // Storage & Action Summary Bar
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
                        modifier = Modifier.weight(1f, fill = false)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                            Text(
                                text = "${offlineVideos.size} videos • ${offlineAudio.size} audio • ${formatBytes(totalOfflineBytes)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { showCleanupDialog = true },
                            modifier = Modifier.testTag("library_cleanup_button")
                        ) {
                            if (cleanupCandidates.isNotEmpty()) {
                                BadgedBox(
                                    badge = {
                                        Badge {
                                            Text(
                                                text = if (cleanupCandidates.size > 99) "99+" else cleanupCandidates.size.toString()
                                            )
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CleaningServices,
                                        contentDescription = "Clean up broken or duplicate items"
                                    )
                                }
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.CleaningServices,
                                    contentDescription = "Clean up broken or duplicate items"
                                )
                            }
                        }
                        if (filter != LibraryFilter.PLAYLISTS && visibleItems.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    if (selectedBatchIds.isNotEmpty()) onClearBatch()
                                    else onSelectAllBatch(visibleItems.map { it.id })
                                },
                                modifier = Modifier.testTag("library_batch_toggle")
                            ) {
                                Icon(
                                    imageVector = if (selectedBatchIds.isNotEmpty()) Icons.Rounded.Close else Icons.Rounded.SelectAll,
                                    contentDescription = "Batch select"
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalButton(
                        onClick = onImportLocalMedia,
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("library_import_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Import",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = onScanDeviceFolders,
                        enabled = !isScanningFolders,
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("library_scan_folders_button")
                    ) {
                        if (isScanningFolders) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (isScanningFolders) "Scanning..." else "Scan Folders",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Filter Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = filter == LibraryFilter.ALL,
                    onClick = { onFilterChange(LibraryFilter.ALL) },
                    label = { Text("All (${allMedia.size})") },
                    modifier = Modifier.testTag("lib_filter_all")
                )
                FilterChip(
                    selected = filter == LibraryFilter.VIDEOS,
                    onClick = { onFilterChange(LibraryFilter.VIDEOS) },
                    label = { Text("Videos (${offlineVideos.size})") },
                    modifier = Modifier.testTag("lib_filter_videos")
                )
                FilterChip(
                    selected = filter == LibraryFilter.AUDIO,
                    onClick = { onFilterChange(LibraryFilter.AUDIO) },
                    leadingIcon = {
                        Icon(Icons.Rounded.Headphones, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = { Text("Audio (${offlineAudio.size})") },
                    modifier = Modifier.testTag("lib_filter_audio")
                )
                FilterChip(
                    selected = filter == LibraryFilter.PLAYLISTS,
                    onClick = { onFilterChange(LibraryFilter.PLAYLISTS) },
                    leadingIcon = {
                        Icon(Icons.Rounded.Folder, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = { Text("Folders (${folders.size})") },
                    modifier = Modifier.testTag("lib_filter_playlists")
                )
            }

            // One-tap Batch MP3 Conversion banner
            val missingMp3Videos = remember(offlineVideos) {
                offlineVideos.filter {
                    it.isOfflineVideoAvailable &&
                        !it.isOfflineAudioAvailable &&
                        it.audioExtractionStatus != ExtractionStatus.EXTRACTING
                }
            }
            val activelyExtracting = remember(offlineVideos) {
                offlineVideos.filter { it.audioExtractionStatus == ExtractionStatus.EXTRACTING }
            }
            AnimatedVisibility(
                visible = filter != LibraryFilter.PLAYLISTS &&
                    selectedBatchIds.isEmpty() &&
                    (missingMp3Videos.isNotEmpty() || activelyExtracting.isNotEmpty())
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f),
                            RoundedCornerShape(16.dp)
                        )
                        .testTag("library_batch_mp3_banner"),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (activelyExtracting.isNotEmpty()) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.GraphicEq,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (activelyExtracting.isNotEmpty()) {
                                        "Converting ${activelyExtracting.size} to MP3..."
                                    } else {
                                        "${missingMp3Videos.size} ${if (missingMp3Videos.size == 1) "video" else "videos"} ready for MP3"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (activelyExtracting.isNotEmpty() && missingMp3Videos.isNotEmpty()) {
                                        "${missingMp3Videos.size} more queued without MP3 audio"
                                    } else if (activelyExtracting.isNotEmpty()) {
                                        val avgProgress = activelyExtracting.map { it.audioExtractionProgress }.average().toInt().coerceIn(0, 100)
                                        "Extracting offline audio ($avgProgress%)"
                                    } else {
                                        "Extract MP3 audio from all in one tap"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = LocalExtendedColors.current.mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (missingMp3Videos.isNotEmpty()) {
                                FilledTonalButton(
                                    onClick = onBatchConvertMissingAudio,
                                    contentPadding = PaddingValues(horizontal = 12.dp),
                                    modifier = Modifier.testTag("library_batch_convert_mp3_btn")
                                ) {
                                    Text(
                                        text = "Convert (${missingMp3Videos.size})",
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                        if (activelyExtracting.isNotEmpty()) {
                            val avgProgress = activelyExtracting.map { it.audioExtractionProgress }.average().toFloat() / 100f
                            LinearProgressIndicator(
                                progress = { avgProgress.coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp)),
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                }
            }

            // Batch Selection Contextual Action Bar
            AnimatedVisibility(visible = selectedBatchIds.isNotEmpty()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f), RoundedCornerShape(14.dp)),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${selectedBatchIds.size} selected",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Row {
                                TextButton(onClick = { onSelectAllBatch(visibleItems.map { it.id }) }) {
                                    Text("All")
                                }
                                TextButton(onClick = onClearBatch) {
                                    Text("Done")
                                }
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = onBatchExtractAudio,
                                modifier = Modifier.testTag("batch_extract_audio_btn")
                            ) {
                                Icon(Icons.Rounded.GraphicEq, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("To Audio")
                            }
                            FilledTonalButton(
                                onClick = onBatchAddToPlaylist,
                                modifier = Modifier.testTag("batch_playlist_btn")
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Organize")
                            }
                            OutlinedButton(
                                onClick = onBatchDelete,
                                modifier = Modifier.testTag("batch_delete_btn")
                            ) {
                                Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Delete")
                            }
                        }
                    }
                }
            }

            if (filter == LibraryFilter.PLAYLISTS) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchChange,
                    placeholder = { Text("Search folders & contained clips...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { onSearchChange("") },
                                modifier = Modifier.testTag("clear_library_search_button")
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .testTag("library_folder_search_input")
                )
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Button(
                            onClick = { showCreateFolderDialog = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("create_folder_button")
                        ) {
                            Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("New Folder")
                        }
                    }

                    if (visibleFolders.isEmpty()) {
                        item {
                            EmptyLibraryState(
                                title = if (searchQuery.isNotBlank()) "No matching folders" else "Organize with custom folders",
                                subtitle = if (searchQuery.isNotBlank()) {
                                    "Try clearing or changing your search filter."
                                } else {
                                    "Create folders for travel, study, or music and group your saved offline videos, audio tracks, and playlists."
                                }
                            )
                        }
                    } else {
                        item {
                            Text(
                                text = "Custom Folders (${visibleFolders.size})",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                        items(visibleFolders, key = { "folder_${it.folder.id}" }) { folderEntry ->
                            val nested = playlists.filter { it.playlist.folderId == folderEntry.folder.id }
                            val folderPlayable = remember(folderEntry.items, nested) {
                                if (folderEntry.items.isNotEmpty()) folderEntry.items
                                else nested.flatMap { it.items }.distinctBy { it.id }
                            }
                            FolderCard(
                                folder = folderEntry,
                                nestedPlaylistCount = nested.size,
                                playableItems = folderPlayable,
                                onOpen = { onOpenFolder(folderEntry.folder.id) },
                                onPlayVideo = {
                                    onPlayItemsQueue(folderPlayable, false, 0, folderEntry.folder.name)
                                },
                                onPlayAudio = {
                                    onPlayItemsQueue(folderPlayable, true, 0, folderEntry.folder.name)
                                },
                                onRename = { editingFolder = folderEntry },
                                onDelete = { onDeleteFolder(folderEntry.folder.id) }
                            )
                        }
                    }
                    item { Spacer(Modifier.height(72.dp)) }
                }
            } else {
                // Search Library
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchChange,
                    placeholder = { Text("Filter saved clips & audio...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { onSearchChange("") },
                                modifier = Modifier.testTag("clear_library_search_button")
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .testTag("library_search_input")
                )

                // Sort Chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Sort:",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LibrarySortOrder.entries.forEach { order ->
                        FilterChip(
                            selected = sortOrder == order,
                            onClick = { sortOrder = order },
                            label = { Text(order.label) },
                            modifier = Modifier.testTag("lib_sort_${order.name.lowercase()}")
                        )
                    }
                }

                if (visibleItems.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        EmptyLibraryState(
                            title = if (searchQuery.isNotBlank()) "No matching clips" else "Your offline library is empty",
                            subtitle = if (searchQuery.isNotBlank()) {
                                "Try a different search term or clear your filter."
                            } else {
                                "Watch a clip, paste a link, or import a local video to save videos and extract high-quality audio."
                            }
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(visibleItems, key = { it.id }) { item ->
                            LibraryMediaCard(
                                item = item,
                                isBatchMode = selectedBatchIds.isNotEmpty(),
                                isSelected = item.id in selectedBatchIds,
                                onToggleSelect = { onToggleBatchSelect(item.id) },
                                onPlayVideo = { onPlayOffline(item, false) },
                                onPlayAudio = { onPlayOffline(item, true) },
                                onExtractAudio = { onExtractAudio(item) },
                                onExportAudio = { onExportAudio(item) },
                                onExportVideo = { onExportVideo(item) },
                                onShareItem = { audioOnly -> onShareItem(item, audioOnly) },
                                onAddToPlaylist = { onShowPlaylistPickerForSingle(item.id) },
                                onCutMp3 = { onOpenInMp3Cutter(item) },
                                onEditId3Tags = {
                                    uiScope.launch {
                                        editingId3Initial = onLoadId3TagsForItem(item)
                                        editingId3Item = item
                                    }
                                },
                                onPlayNext = { onPlayNext(item) },
                                onAddToQueue = { onAddToQueue(item) },
                                onRepeatDownload = { onRepeatDownload(item) },
                                onAudioOnlyFallback = { onAudioOnlyFallback(item) },
                                onDelete = { onDeleteItem(item.id) }
                            )
                        }
                        item { Spacer(Modifier.height(72.dp)) }
                    }
                }
            }
        }
    }

    if (showCleanupDialog) {
        LibraryCleanupDialog(
            candidates = cleanupCandidates,
            onConfirmClean = { ids ->
                showCleanupDialog = false
                onCleanupItems(ids)
            },
            onDismiss = { showCleanupDialog = false }
        )
    }

    if (showCreateFolderDialog) {
        FolderDialog(
            title = "New Custom Folder",
            confirmLabel = "Create",
            onDismiss = { showCreateFolderDialog = false },
            onConfirm = { name, desc, iconKey ->
                onCreateFolder(name, desc, iconKey)
                showCreateFolderDialog = false
            }
        )
    }

    editingFolder?.let { target ->
        FolderDialog(
            title = "Edit Folder",
            initialName = target.folder.name,
            initialDescription = target.folder.description,
            initialIconKey = target.folder.iconKey,
            confirmLabel = "Update",
            onDismiss = { editingFolder = null },
            onConfirm = { name, desc, iconKey ->
                onRenameFolder(target.folder.id, name, desc, iconKey)
                editingFolder = null
            }
        )
    }

    if (showCreatePlaylistDialog) {
        PlaylistNameDialog(
            title = "New Custom Playlist",
            initialFolderId = defaultPlaylistFolderId,
            folders = folderEntities,
            confirmLabel = "Create",
            onDismiss = { showCreatePlaylistDialog = false },
            onConfirm = { name, desc, folderId ->
                onCreatePlaylist(name, desc, folderId)
                showCreatePlaylistDialog = false
            }
        )
    }

    editingPlaylist?.let { target ->
        PlaylistNameDialog(
            title = "Edit Playlist",
            initialName = target.playlist.name,
            initialDescription = target.playlist.description,
            initialFolderId = target.playlist.folderId,
            folders = folderEntities,
            confirmLabel = "Update",
            onDismiss = { editingPlaylist = null },
            onConfirm = { name, desc, folderId ->
                onRenamePlaylist(target.playlist.id, name, desc, folderId)
                editingPlaylist = null
            }
        )
    }

    movingPlaylist?.let { target ->
        MovePlaylistToFolderDialog(
            playlistName = target.playlist.name,
            currentFolderId = target.playlist.folderId,
            folders = folderEntities,
            onDismiss = { movingPlaylist = null },
            onSelectFolder = { folderId ->
                onMovePlaylistToFolder(target.playlist.id, folderId)
                movingPlaylist = null
            }
        )
    }

    showAddClipsToFolderId?.let { folderId ->
        val folderEntry = folders.find { it.folder.id == folderId }
        if (folderEntry != null) {
            AddClipsToContainerSheet(
                containerTitle = folderEntry.folder.name,
                allMedia = allMedia,
                existingMediaIds = folderEntry.items.map { it.id }.toSet(),
                onDismiss = { showAddClipsToFolderId = null },
                onConfirmAdd = { selectedIds ->
                    onAssignMediaToFolder(folderId, selectedIds)
                    showAddClipsToFolderId = null
                }
            )
        } else {
            showAddClipsToFolderId = null
        }
    }

    val tagItem = editingId3Item
    val tagInitial = editingId3Initial
    if (tagItem != null && tagInitial != null) {
        EditId3TagsDialog(
            initialTitle = tagInitial.title,
            initialArtist = tagInitial.artist,
            initialAlbum = tagInitial.album,
            onDismiss = {
                editingId3Item = null
                editingId3Initial = null
            },
            onSave = { newTitle, newArtist, newAlbum ->
                onSaveId3Tags(
                    tagItem.id,
                    tagItem.localAudioPath,
                    newTitle,
                    newArtist,
                    newAlbum
                )
                editingId3Item = null
                editingId3Initial = null
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryMediaCard(
    item: MediaItemEntity,
    isBatchMode: Boolean,
    isSelected: Boolean,
    onToggleSelect: () -> Unit,
    onPlayVideo: () -> Unit,
    onPlayAudio: () -> Unit,
    onExtractAudio: () -> Unit,
    onExportAudio: () -> Unit,
    onExportVideo: () -> Unit,
    onShareItem: (Boolean) -> Unit,
    onAddToPlaylist: () -> Unit,
    onCutMp3: () -> Unit,
    onEditId3Tags: () -> Unit = {},
    onPlayNext: () -> Unit = {},
    onAddToQueue: () -> Unit = {},
    onRepeatDownload: () -> Unit = {},
    onAudioOnlyFallback: () -> Unit = {},
    onDelete: () -> Unit
) {
    val extendedColors = LocalExtendedColors.current
    var menuExpanded by remember { mutableStateOf(false) }

    val durCheck = if (item.id.startsWith("local_") || item.id.startsWith("cut_")) 1L else item.durationSeconds
    val videoFile = remember(item.id, item.localVideoPath) {
        item.localVideoPath?.let(::File)
    }
    val isVideoFileHealthy = !item.isOfflineVideoAvailable ||
        isValidLocalMediaFile(videoFile, expectedDurationSeconds = durCheck, isAudioOnly = false)
    val canRepeatDownload = !item.id.startsWith("local_") &&
        !item.id.startsWith("cut_") &&
        (item.sourceUrl.isNotBlank() || !item.youtubeVideoId.isNullOrBlank())

    val isFromCache = item.isOfflineVideoAvailable && !item.id.startsWith("local_")
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (isSelected || isFromCache || !isVideoFileHealthy) 1.5.dp else 1.dp,
                color = when {
                    isSelected -> MaterialTheme.colorScheme.primary
                    !isVideoFileHealthy -> MaterialTheme.colorScheme.error
                    isFromCache -> extendedColors.offlineReady.copy(alpha = 0.6f)
                    else -> extendedColors.subtleBorder
                },
                shape = MaterialTheme.shapes.medium
            )
            .combinedClickable(
                onClick = {
                    when {
                        isBatchMode -> onToggleSelect()
                        item.isOfflineVideoAvailable -> onPlayVideo()
                        item.isOfflineAudioAvailable -> onPlayAudio()
                        else -> onToggleSelect()
                    }
                },
                onLongClick = onToggleSelect
            )
            .testTag("lib_item_${item.id}"),
        shape = MaterialTheme.shapes.medium,
        color = if (isFromCache) extendedColors.offlineReady.copy(alpha = 0.06f) else MaterialTheme.colorScheme.surface
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isBatchMode) {
                    Checkbox(
                        checked = isSelected,
                        onCheckedChange = { onToggleSelect() }
                    )
                }

                Box(
                    modifier = Modifier
                        .width(104.dp)
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    if (!item.thumbnailUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = item.thumbnailUrl,
                            contentDescription = item.title,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Icon(
                            imageVector = if (item.isOfflineAudioAvailable && !item.isOfflineVideoAvailable) {
                                Icons.Rounded.GraphicEq
                            } else {
                                Icons.Rounded.PlayArrow
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Spacer(Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = item.channelName,
                        style = MaterialTheme.typography.bodySmall,
                        color = extendedColors.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (item.isOfflineVideoAvailable) {
                            if (!isVideoFileHealthy) {
                                val actualBytes = videoFile?.takeIf { it.exists() }?.length() ?: item.downloadedBytes
                                StatusBadge(
                                    text = "INCOMPLETE FILE (${formatBytes(actualBytes)})",
                                    color = MaterialTheme.colorScheme.error
                                )
                            } else {
                                StatusBadge(
                                    text = if (isFromCache) {
                                        "DOWNLOADED FROM CACHE • ${formatBytes(item.downloadedBytes)}"
                                    } else {
                                        "VIDEO • ${formatBytes(item.downloadedBytes)}"
                                    },
                                    color = extendedColors.offlineReady
                                )
                            }
                        }
                        if (item.isOfflineAudioAvailable) {
                            StatusBadge(
                                text = "AUDIO ${item.audioBitrateKbps}k",
                                color = extendedColors.audioIndigo
                            )
                        }
                        val sourceTagText = remember(item.platformName, item.id) {
                            when {
                                item.id.startsWith("cut_") -> "MP3 CUT"
                                item.platformName.contains("Music", ignoreCase = true) -> "YT MUSIC"
                                item.platformName.contains("Restored", ignoreCase = true) -> "RESTORED"
                                item.platformName.contains("YouTube", ignoreCase = true) -> "YOUTUBE"
                                item.platformName.contains("Device", ignoreCase = true) -> "DEVICE"
                                item.platformName.isNotBlank() -> item.platformName.uppercase().take(14)
                                else -> "SAVED"
                            }
                        }
                        StatusBadge(
                            text = sourceTagText,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    if (item.isOfflineVideoAvailable || item.isOfflineAudioAvailable) {
                        val locationSummary = remember(
                            item.savedLocationLabel,
                            item.localVideoPath,
                            item.localAudioPath
                        ) {
                            formatSavedLocationSummary(
                                savedLocationLabel = item.savedLocationLabel,
                                localVideoPath = item.localVideoPath,
                                localAudioPath = item.localAudioPath
                            )
                        }
                        if (!locationSummary.isNullOrBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Saved: $locationSummary",
                                style = MaterialTheme.typography.labelSmall,
                                color = extendedColors.mutedText,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("lib_saved_location_${item.id}")
                            )
                        }
                    }
                }

                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.testTag("lib_item_menu_${item.id}")
                    ) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = "More options")
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        if (item.isOfflineVideoAvailable) {
                            DropdownMenuItem(
                                text = { Text("Watch Offline Video") },
                                leadingIcon = { Icon(Icons.Rounded.PlayArrow, null) },
                                onClick = {
                                    menuExpanded = false
                                    onPlayVideo()
                                }
                            )
                        }
                        if (item.isOfflineAudioAvailable || item.isOfflineVideoAvailable) {
                            DropdownMenuItem(
                                text = { Text("Listen Audio Only") },
                                leadingIcon = { Icon(Icons.Rounded.Headphones, null) },
                                onClick = {
                                    menuExpanded = false
                                    onPlayAudio()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Play Next") },
                                leadingIcon = { Icon(Icons.Rounded.QueuePlayNext, null) },
                                onClick = {
                                    menuExpanded = false
                                    onPlayNext()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Add to Queue") },
                                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, null) },
                                onClick = {
                                    menuExpanded = false
                                    onAddToQueue()
                                }
                            )
                        }
                        val needsMp3 = !item.isOfflineAudioAvailable ||
                            !item.localAudioPath.orEmpty().endsWith(".mp3", ignoreCase = true)
                        if (item.isOfflineVideoAvailable && needsMp3) {
                            DropdownMenuItem(
                                text = { Text("Extract High-Quality MP3") },
                                leadingIcon = { Icon(Icons.Rounded.GraphicEq, null) },
                                onClick = {
                                    menuExpanded = false
                                    onExtractAudio()
                                }
                            )
                        }
                        if (item.isOfflineVideoAvailable) {
                            DropdownMenuItem(
                                text = { Text("Share Offline Video") },
                                leadingIcon = { Icon(Icons.Rounded.Share, null) },
                                onClick = {
                                    menuExpanded = false
                                    onShareItem(false)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Save Video to Movies Folder") },
                                leadingIcon = { Icon(Icons.Rounded.FileDownload, null) },
                                onClick = {
                                    menuExpanded = false
                                    onExportVideo()
                                }
                            )
                        }
                        if (item.isOfflineAudioAvailable) {
                            DropdownMenuItem(
                                text = { Text("Share Audio") },
                                leadingIcon = { Icon(Icons.Rounded.Share, null) },
                                onClick = {
                                    menuExpanded = false
                                    onShareItem(true)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Save Audio to Music Folder") },
                                leadingIcon = { Icon(Icons.Rounded.FileDownload, null) },
                                onClick = {
                                    menuExpanded = false
                                    onExportAudio()
                                }
                            )
                        }
                        if (item.isOfflineVideoAvailable || item.isOfflineAudioAvailable) {
                            DropdownMenuItem(
                                text = { Text("Cut / Trim in MP3 Cutter") },
                                leadingIcon = { Icon(Icons.Rounded.ContentCut, null) },
                                onClick = {
                                    menuExpanded = false
                                    onCutMp3()
                                }
                            )
                        }
                        if (item.isOfflineAudioAvailable && item.localAudioPath.orEmpty().endsWith(".mp3", ignoreCase = true)) {
                            DropdownMenuItem(
                                text = { Text("Edit MP3 ID3 Tags") },
                                leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                                onClick = {
                                    menuExpanded = false
                                    onEditId3Tags()
                                }
                            )
                        }
                        if (canRepeatDownload) {
                            DropdownMenuItem(
                                text = { Text("Repeat Download") },
                                leadingIcon = { Icon(Icons.Rounded.Refresh, null) },
                                modifier = Modifier.testTag("lib_repeat_download_${item.id}"),
                                onClick = {
                                    menuExpanded = false
                                    onRepeatDownload()
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Add to Folder / Playlist") },
                            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null) },
                            onClick = {
                                menuExpanded = false
                                onAddToPlaylist()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Delete") },
                            leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                            onClick = {
                                menuExpanded = false
                                onDelete()
                            }
                        )
                    }
                }
            }

            if (item.audioExtractionStatus == ExtractionStatus.EXTRACTING) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Encoding ${item.audioBitrateKbps} kbps MP3...",
                        style = MaterialTheme.typography.labelSmall,
                        color = extendedColors.audioIndigo
                    )
                    Text(
                        text = "${item.audioExtractionProgress}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = extendedColors.audioIndigo
                    )
                }
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { (item.audioExtractionProgress / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
            } else if (item.isOfflineVideoAvailable || item.isOfflineAudioAvailable) {
                Spacer(Modifier.height(8.dp))
                val needsMp3 = !item.isOfflineAudioAvailable ||
                    !item.localAudioPath.orEmpty().endsWith(".mp3", ignoreCase = true)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!isVideoFileHealthy && canRepeatDownload) {
                        Button(
                            onClick = onRepeatDownload,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("lib_repeat_download_button_${item.id}")
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Repeat")
                        }
                        FilledTonalButton(
                            onClick = onAudioOnlyFallback,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("lib_audio_fallback_${item.id}")
                        ) {
                            Icon(Icons.Rounded.Headphones, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Audio Only")
                        }
                    }
                    if (item.isOfflineVideoAvailable && isVideoFileHealthy && needsMp3) {
                        FilledTonalButton(
                            onClick = onExtractAudio,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("extract_audio_${item.id}")
                        ) {
                            Icon(Icons.Rounded.GraphicEq, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (item.isOfflineAudioAvailable) "Upgrade MP3" else "MP3")
                        }
                    }
                    FilledTonalButton(
                        onClick = onAddToPlaylist,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("lib_quick_playlist_${item.id}")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Playlist")
                    }
                    if (isVideoFileHealthy || item.isOfflineAudioAvailable) {
                        FilledTonalButton(
                            onClick = {
                                if (item.isOfflineVideoAvailable && isVideoFileHealthy) onShareItem(false) else onShareItem(true)
                            },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("lib_share_${item.id}")
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (item.isOfflineVideoAvailable && isVideoFileHealthy) "Share" else "Share Audio")
                        }
                    }
                }
            } else if (canRepeatDownload) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onRepeatDownload,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("lib_repeat_download_button_${item.id}")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Download")
                    }
                    FilledTonalButton(
                        onClick = onAudioOnlyFallback,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("lib_audio_fallback_${item.id}")
                    ) {
                        Icon(Icons.Rounded.Headphones, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Audio Only")
                    }
                    FilledTonalButton(
                        onClick = onAddToPlaylist,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("lib_quick_playlist_${item.id}")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Playlist")
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderCard(
    folder: FolderWithContent,
    nestedPlaylistCount: Int,
    playableItems: List<MediaItemEntity>,
    onOpen: () -> Unit,
    onPlayVideo: () -> Unit,
    onPlayAudio: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val extendedColors = LocalExtendedColors.current
    val offlineCount = playableItems.count { it.isOfflineVideoAvailable || it.isOfflineAudioAvailable }

    Surface(
        onClick = onOpen,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, extendedColors.subtleBorder, MaterialTheme.shapes.medium)
            .testTag("folder_card_${folder.folder.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                folderIconForKey(folder.folder.iconKey),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = folder.folder.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "$nestedPlaylistCount playlists • ${folder.items.size} clips • $offlineCount offline",
                            style = MaterialTheme.typography.bodySmall,
                            color = extendedColors.mutedText
                        )
                        if (folder.folder.description.isNotBlank()) {
                            Text(
                                text = folder.folder.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = extendedColors.mutedText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                Row {
                    IconButton(
                        onClick = onRename,
                        modifier = Modifier.testTag("rename_folder_${folder.folder.id}")
                    ) {
                        Icon(Icons.Rounded.Edit, contentDescription = "Rename folder")
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.testTag("delete_folder_${folder.folder.id}")
                    ) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Delete folder")
                    }
                }
            }

            if (offlineCount > 0) {
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = onPlayVideo) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Play All")
                    }
                    OutlinedButton(onClick = onPlayAudio) {
                        Icon(Icons.Rounded.Headphones, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Audio Mode")
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistCard(
    playlist: PlaylistWithItems,
    parentFolderName: String?,
    showMoveFolderAction: Boolean,
    onOpen: () -> Unit,
    onPlayVideo: () -> Unit,
    onPlayAudio: () -> Unit,
    onMoveToFolder: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val extendedColors = LocalExtendedColors.current
    val offlineCount = playlist.items.count { it.isOfflineVideoAvailable || it.isOfflineAudioAvailable }

    Surface(
        onClick = onOpen,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, extendedColors.subtleBorder, MaterialTheme.shapes.medium)
            .testTag("playlist_card_${playlist.playlist.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.AutoMirrored.Rounded.PlaylistPlay,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = playlist.playlist.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${playlist.items.size} clips • $offlineCount offline",
                            style = MaterialTheme.typography.bodySmall,
                            color = extendedColors.mutedText
                        )
                        if (!parentFolderName.isNullOrBlank()) {
                            Spacer(Modifier.height(4.dp))
                            StatusBadge(
                                text = "Folder: $parentFolderName",
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
                Row {
                    if (showMoveFolderAction) {
                        IconButton(
                            onClick = onMoveToFolder,
                            modifier = Modifier.testTag("move_playlist_${playlist.playlist.id}")
                        ) {
                            Icon(Icons.Rounded.DriveFileMove, contentDescription = "Move to folder")
                        }
                    }
                    IconButton(
                        onClick = onRename,
                        modifier = Modifier.testTag("rename_playlist_${playlist.playlist.id}")
                    ) {
                        Icon(Icons.Rounded.Edit, contentDescription = "Rename playlist")
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.testTag("delete_playlist_${playlist.playlist.id}")
                    ) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Delete playlist")
                    }
                }
            }

            if (offlineCount > 0) {
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = onPlayVideo) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Play All")
                    }
                    OutlinedButton(onClick = onPlayAudio) {
                        Icon(Icons.Rounded.Headphones, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Audio Mode")
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderDetailScreen(
    folder: FolderWithContent,
    nestedPlaylists: List<PlaylistWithItems>,
    orderedClips: List<MediaItemEntity>,
    playableQueue: List<MediaItemEntity>,
    onBack: () -> Unit,
    onPlayAll: (Boolean) -> Unit,
    onPlayTrack: (Int, Boolean) -> Unit,
    onMoveTrack: (String, Boolean) -> Unit,
    onMoveTrackToPosition: (String, Int) -> Unit,
    onRemoveTrack: (String) -> Unit,
    onAddClips: () -> Unit,
    onCreatePlaylistInFolder: () -> Unit,
    onOpenPlaylist: (Long) -> Unit,
    onPlayPlaylist: (PlaylistWithItems, Boolean, Int) -> Unit,
    onRenameFolder: () -> Unit,
    onRenamePlaylist: (PlaylistWithItems) -> Unit,
    onMovePlaylist: (PlaylistWithItems) -> Unit,
    onDeletePlaylist: (Long) -> Unit,
    onOrganizeSingle: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val extendedColors = LocalExtendedColors.current
    var reorderTarget by remember { mutableStateOf<Pair<MediaItemEntity, Int>?>(null) }
    BackHandler(onBack = onBack)

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("folder_detail_screen")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("folder_detail_back")
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to folders")
            }
            Icon(
                folderIconForKey(folder.folder.iconKey),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(end = 8.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = folder.folder.name,
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (folder.folder.description.isNotBlank()) {
                    Text(
                        text = folder.folder.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = extendedColors.mutedText
                    )
                }
            }
            IconButton(
                onClick = onRenameFolder,
                modifier = Modifier.testTag("folder_detail_edit")
            ) {
                Icon(Icons.Rounded.Edit, contentDescription = "Edit folder")
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onAddClips,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("folder_add_clips_btn")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Add Clips")
            }
            FilledTonalButton(
                onClick = onCreatePlaylistInFolder,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("folder_new_playlist_btn")
            ) {
                Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("New Playlist")
            }
        }

        val hasOfflineInQueue = remember(playableQueue) {
            playableQueue.any { it.isOfflineVideoAvailable || it.isOfflineAudioAvailable }
        }
        if (hasOfflineInQueue) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = { onPlayAll(false) },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Play Video")
                }
                OutlinedButton(
                    onClick = { onPlayAll(true) },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Headphones, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Play Audio")
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (nestedPlaylists.isNotEmpty()) {
                item {
                    Text(
                        text = "Playlists (${nestedPlaylists.size})",
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                items(nestedPlaylists, key = { "folder_pl_${it.playlist.id}" }) { pl ->
                    PlaylistCard(
                        playlist = pl,
                        parentFolderName = null,
                        showMoveFolderAction = true,
                        onOpen = { onOpenPlaylist(pl.playlist.id) },
                        onPlayVideo = { onPlayPlaylist(pl, false, 0) },
                        onPlayAudio = { onPlayPlaylist(pl, true, 0) },
                        onMoveToFolder = { onMovePlaylist(pl) },
                        onRename = { onRenamePlaylist(pl) },
                        onDelete = { onDeletePlaylist(pl.playlist.id) }
                    )
                }
            }

            if (orderedClips.isNotEmpty()) {
                item {
                    Text(
                        text = "Saved Clips (${orderedClips.size})",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(top = if (nestedPlaylists.isNotEmpty()) 6.dp else 0.dp)
                    )
                }
                itemsIndexed(orderedClips, key = { _, item -> "folder_clip_${item.id}" }) { index, item ->
                    OrderedContainerTrackRow(
                        index = index,
                        totalCount = orderedClips.size,
                        item = item,
                        onPlay = { onPlayTrack(index, !item.isOfflineVideoAvailable) },
                        onMoveUp = { onMoveTrack(item.id, true) },
                        onMoveDown = { onMoveTrack(item.id, false) },
                        onMoveToPositionClick = { reorderTarget = item to (index + 1) },
                        onOrganize = { onOrganizeSingle(item.id) },
                        onRemove = { onRemoveTrack(item.id) }
                    )
                }
            }

            if (nestedPlaylists.isEmpty() && orderedClips.isEmpty()) {
                item {
                    EmptyLibraryState(
                        title = "Folder is empty",
                        subtitle = "Tap Add Clips to file offline videos or audio here, or create a playlist inside this folder."
                    )
                }
            }
            item { Spacer(Modifier.height(72.dp)) }
        }
    }

    reorderTarget?.let { (track, currentPos) ->
        MoveTrackPositionDialog(
            trackTitle = track.title,
            currentPositionOneBased = currentPos,
            totalCount = orderedClips.size,
            onDismiss = { reorderTarget = null },
            onConfirmPosition = { targetPos ->
                onMoveTrackToPosition(track.id, targetPos)
                reorderTarget = null
            }
        )
    }
}

@Composable
private fun OrderedContainerTrackRow(
    index: Int,
    totalCount: Int,
    item: MediaItemEntity,
    onPlay: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onMoveToPositionClick: () -> Unit,
    onOrganize: (() -> Unit)?,
    onRemove: () -> Unit
) {
    val extendedColors = LocalExtendedColors.current
    Surface(
        onClick = onPlay,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, extendedColors.subtleBorder, MaterialTheme.shapes.medium)
            .testTag("container_track_${item.id}")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                onClick = onMoveToPositionClick,
                enabled = totalCount > 1,
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.testTag("container_pos_badge_${item.id}")
            ) {
                Text(
                    text = "#${index + 1}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                )
            }
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = item.channelName,
                    style = MaterialTheme.typography.bodySmall,
                    color = extendedColors.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (item.isOfflineVideoAvailable || item.isOfflineAudioAvailable) {
                Icon(
                    Icons.Rounded.CheckCircle,
                    contentDescription = "Offline ready",
                    tint = extendedColors.offlineReady,
                    modifier = Modifier
                        .padding(end = 2.dp)
                        .size(16.dp)
                )
            }
            if (totalCount > 1) {
                IconButton(
                    onClick = onMoveUp,
                    enabled = index > 0
                ) {
                    Icon(
                        Icons.Rounded.KeyboardArrowUp,
                        contentDescription = "Move up",
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = onMoveDown,
                    enabled = index < totalCount - 1
                ) {
                    Icon(
                        Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Move down",
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            if (onOrganize != null) {
                IconButton(onClick = onOrganize) {
                    Icon(
                        Icons.AutoMirrored.Rounded.PlaylistAdd,
                        contentDescription = "Copy to playlist or folder",
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            IconButton(onClick = onRemove) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = "Remove",
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun StatusBadge(
    text: String,
    color: androidx.compose.ui.graphics.Color
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = color.copy(alpha = 0.14f)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun EmptyLibraryState(
    title: String,
    subtitle: String
) {
    val extendedColors = LocalExtendedColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_empty_retro_shelf_1797978439417),
            contentDescription = title,
            modifier = Modifier
                .fillMaxWidth(0.75f)
                .aspectRatio(4f / 3f)
                .clip(MaterialTheme.shapes.large),
            contentScale = ContentScale.Crop
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = extendedColors.mutedText,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 24.dp)
        )
    }
}

@Composable
private fun LibraryCleanupDialog(
    candidates: List<CleanupCandidate>,
    onConfirmClean: (Set<String>) -> Unit,
    onDismiss: () -> Unit
) {
    val extendedColors = LocalExtendedColors.current
    var selectedIds by remember(candidates) {
        mutableStateOf(candidates.map { it.mediaId }.toSet())
    }
    val brokenCount = remember(candidates) {
        candidates.count { it.kind == CleanupCandidateKind.BROKEN_FILE }
    }
    val duplicateCount = remember(candidates) {
        candidates.count { it.kind == CleanupCandidateKind.DUPLICATE_ENTRY }
    }
    val selectedBytes = remember(candidates, selectedIds) {
        candidates.filter { it.mediaId in selectedIds }.sumOf { it.sizeBytes }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Library Cleanup") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (candidates.isEmpty()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = extendedColors.offlineReady
                        )
                        Text(
                            text = "Your library looks clean! No missing, corrupted, or duplicate clips were found.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                } else {
                    Text(
                        text = buildString {
                            append("Found ${candidates.size} item${if (candidates.size == 1) "" else "s"} ")
                            append("($brokenCount broken, $duplicateCount duplicate")
                            if (duplicateCount != 1) append("s")
                            append("). The healthiest copy of each clip is kept.")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = extendedColors.mutedText
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = {
                                selectedIds = if (selectedIds.size == candidates.size) {
                                    emptySet()
                                } else {
                                    candidates.map { it.mediaId }.toSet()
                                }
                            },
                            modifier = Modifier.testTag("library_cleanup_select_toggle")
                        ) {
                            Text(if (selectedIds.size == candidates.size) "Select None" else "Select All")
                        }
                        Text(
                            text = "Reclaim ~${formatBytes(selectedBytes)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(280.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(candidates, key = { it.mediaId }) { candidate ->
                            val isChecked = candidate.mediaId in selectedIds
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("library_cleanup_row_${candidate.mediaId}")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = isChecked,
                                        onCheckedChange = { checked ->
                                            selectedIds = if (checked) {
                                                selectedIds + candidate.mediaId
                                            } else {
                                                selectedIds - candidate.mediaId
                                            }
                                        }
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = candidate.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = candidate.reason,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (candidate.kind == CleanupCandidateKind.BROKEN_FILE) {
                                                MaterialTheme.colorScheme.error
                                            } else {
                                                extendedColors.mutedText
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (candidate.sizeBytes > 0L) {
                                            Text(
                                                text = formatBytes(candidate.sizeBytes),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = extendedColors.mutedText
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (candidates.isNotEmpty()) {
                Button(
                    onClick = { onConfirmClean(selectedIds) },
                    enabled = selectedIds.isNotEmpty(),
                    modifier = Modifier.testTag("library_cleanup_confirm_button")
                ) {
                    Text("Clean (${selectedIds.size})")
                }
            } else {
                TextButton(onClick = onDismiss) {
                    Text("Done")
                }
            }
        },
        dismissButton = {
            if (candidates.isNotEmpty()) {
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            }
        }
    )
}

