package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Cached
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.MediaItemEntity
import com.example.data.model.PlaylistWithItems
import com.example.data.model.YouTubeFeedClip
import com.example.ui.CachedClipUiItem
import com.example.ui.components.MoveTrackPositionDialog
import com.example.ui.theme.LocalExtendedColors
import com.example.ui.util.formatDurationSeconds

private enum class AddTrackSourceTab {
    ALL_LOCAL,
    OFFLINE_VIDEOS,
    OFFLINE_AUDIO,
    STREAM_CACHE
}

@Composable
fun PlaylistsScreen(
    playlists: List<PlaylistWithItems>,
    openedPlaylist: PlaylistWithItems?,
    openedPlaylistOrderedItems: List<MediaItemEntity>,
    offlineVideos: List<MediaItemEntity>,
    offlineAudio: List<MediaItemEntity>,
    cachedClips: List<CachedClipUiItem>,
    allMedia: List<MediaItemEntity>,
    onOpenPlaylist: (Long?) -> Unit,
    onCreatePlaylist: (name: String, description: String) -> Unit,
    onRenamePlaylist: (playlistId: Long, name: String, description: String) -> Unit,
    onDeletePlaylist: (Long) -> Unit,
    onAddMediaToPlaylist: (playlistId: Long, mediaIds: List<String>, cachedClips: List<YouTubeFeedClip>) -> Unit,
    onRemoveFromPlaylist: (playlistId: Long, mediaId: String) -> Unit,
    onMoveTrackOrder: (playlistId: Long, mediaId: String, moveUp: Boolean) -> Unit,
    onMoveTrackToPosition: (playlistId: Long, mediaId: String, targetPosition: Int) -> Unit = { _, _, _ -> },
    onPlayItemsQueue: (items: List<MediaItemEntity>, audioOnly: Boolean, startIndex: Int, title: String) -> Unit,
    modifier: Modifier = Modifier
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    var editingPlaylist by remember { mutableStateOf<PlaylistWithItems?>(null) }
    var showAddTracksSheetForPlaylistId by remember { mutableStateOf<Long?>(null) }
    var searchQuery by remember { mutableStateOf("") }

    if (openedPlaylist != null) {
        val tracks = openedPlaylistOrderedItems.ifEmpty { openedPlaylist.items }
        PlaylistDetailContent(
            playlist = openedPlaylist,
            tracks = tracks,
            onBack = { onOpenPlaylist(null) },
            onPlayAll = { audioOnly ->
                onPlayItemsQueue(tracks, audioOnly, 0, openedPlaylist.playlist.name)
            },
            onPlayTrack = { idx, audioOnly ->
                onPlayItemsQueue(tracks, audioOnly, idx, openedPlaylist.playlist.name)
            },
            onMoveTrack = { mediaId, moveUp ->
                onMoveTrackOrder(openedPlaylist.playlist.id, mediaId, moveUp)
            },
            onMoveTrackToPosition = { mediaId, targetPos ->
                onMoveTrackToPosition(openedPlaylist.playlist.id, mediaId, targetPos)
            },
            onRemoveTrack = { mediaId ->
                onRemoveFromPlaylist(openedPlaylist.playlist.id, mediaId)
            },
            onOpenAddTracks = {
                showAddTracksSheetForPlaylistId = openedPlaylist.playlist.id
            },
            onRename = { editingPlaylist = openedPlaylist },
            onDelete = {
                onDeletePlaylist(openedPlaylist.playlist.id)
                onOpenPlaylist(null)
            },
            modifier = modifier
        )
    } else {
        PlaylistsOverviewContent(
            playlists = playlists,
            searchQuery = searchQuery,
            onSearchQueryChange = { searchQuery = it },
            onOpenPlaylist = onOpenPlaylist,
            onOpenCreate = { showCreateDialog = true },
            onRenamePlaylist = { editingPlaylist = it },
            onDeletePlaylist = { onDeletePlaylist(it.playlist.id) },
            onPlayPlaylist = { pl, audioOnly ->
                val plTracks = pl.items
                if (plTracks.isNotEmpty()) {
                    onPlayItemsQueue(plTracks, audioOnly, 0, pl.playlist.name)
                }
            },
            modifier = modifier
        )
    }

    if (showCreateDialog) {
        PlaylistFormDialog(
            title = "New Playlist",
            initialName = "",
            initialDescription = "",
            confirmLabel = "Create",
            onDismiss = { showCreateDialog = false },
            onConfirm = { name, desc ->
                onCreatePlaylist(name, desc)
                showCreateDialog = false
            }
        )
    }

    editingPlaylist?.let { pl ->
        PlaylistFormDialog(
            title = "Rename Playlist",
            initialName = pl.playlist.name,
            initialDescription = pl.playlist.description,
            confirmLabel = "Save",
            onDismiss = { editingPlaylist = null },
            onConfirm = { name, desc ->
                onRenamePlaylist(pl.playlist.id, name, desc)
                editingPlaylist = null
            }
        )
    }

    showAddTracksSheetForPlaylistId?.let { targetPlaylistId ->
        AddTracksToPlaylistSheet(
            allMedia = allMedia,
            offlineVideos = offlineVideos,
            offlineAudio = offlineAudio,
            cachedClips = cachedClips,
            existingTrackIds = playlists.find { it.playlist.id == targetPlaylistId }
                ?.items?.map { it.id }?.toSet().orEmpty(),
            onDismiss = { showAddTracksSheetForPlaylistId = null },
            onConfirm = { mediaIds, cachedClipsToAdd ->
                onAddMediaToPlaylist(targetPlaylistId, mediaIds, cachedClipsToAdd)
                showAddTracksSheetForPlaylistId = null
            }
        )
    }
}

@Composable
private fun PlaylistsOverviewContent(
    playlists: List<PlaylistWithItems>,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onOpenPlaylist: (Long) -> Unit,
    onOpenCreate: () -> Unit,
    onRenamePlaylist: (PlaylistWithItems) -> Unit,
    onDeletePlaylist: (PlaylistWithItems) -> Unit,
    onPlayPlaylist: (PlaylistWithItems, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val extendedColors = LocalExtendedColors.current
    val filteredPlaylists = remember(playlists, searchQuery) {
        val q = searchQuery.trim()
        if (q.isBlank()) playlists
        else playlists.filter {
            it.playlist.name.contains(q, ignoreCase = true) ||
                it.playlist.description.contains(q, ignoreCase = true)
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("playlists_overview_list"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Playlists",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Organize offline videos, MP3s & stream cache",
                        style = MaterialTheme.typography.bodySmall,
                        color = extendedColors.mutedText
                    )
                }
                Button(
                    onClick = onOpenCreate,
                    modifier = Modifier.testTag("create_playlist_button")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("New Playlist")
                }
            }
        }

        if (playlists.isNotEmpty()) {
            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    placeholder = { Text("Filter playlists...") },
                    leadingIcon = {
                        Icon(Icons.Rounded.Search, contentDescription = null)
                    },
                    trailingIcon = {
                        if (searchQuery.isNotBlank()) {
                            IconButton(onClick = { onSearchQueryChange("") }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("playlists_search_input")
                )
            }
        }

        if (filteredPlaylists.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.QueueMusic,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(52.dp)
                        )
                        Text(
                            text = if (searchQuery.isNotBlank()) "No matching playlists" else "No playlists created yet",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (searchQuery.isNotBlank()) {
                                "Try searching for a different name."
                            } else {
                                "Create playlists to group your downloaded MP4 videos, extracted MP3 audio files, or cached clips."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = extendedColors.mutedText,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                        if (searchQuery.isBlank()) {
                            Spacer(Modifier.height(4.dp))
                            FilledTonalButton(
                                onClick = onOpenCreate,
                                modifier = Modifier.testTag("empty_state_create_playlist")
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Create Your First Playlist")
                            }
                        }
                    }
                }
            }
        } else {
            items(filteredPlaylists, key = { it.playlist.id }) { pl ->
                PlaylistSummaryCard(
                    playlist = pl,
                    onOpen = { onOpenPlaylist(pl.playlist.id) },
                    onPlayVideo = { onPlayPlaylist(pl, false) },
                    onPlayAudio = { onPlayPlaylist(pl, true) },
                    onRename = { onRenamePlaylist(pl) },
                    onDelete = { onDeletePlaylist(pl) }
                )
            }
        }
    }
}

@Composable
private fun PlaylistSummaryCard(
    playlist: PlaylistWithItems,
    onOpen: () -> Unit,
    onPlayVideo: () -> Unit,
    onPlayAudio: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val extendedColors = LocalExtendedColors.current
    var showMenu by remember { mutableStateOf(false) }

    val trackCount = playlist.items.size
    val offlineVideoCount = playlist.items.count { it.isOfflineVideoAvailable }
    val offlineAudioCount = playlist.items.count { it.isOfflineAudioAvailable }
    val totalSeconds = playlist.items.sumOf { it.durationSeconds }

    Card(
        onClick = onOpen,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, extendedColors.subtleBorder, RoundedCornerShape(16.dp))
            .testTag("playlist_card_${playlist.playlist.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Collage or thumbnail placeholder
                PlaylistCoverArt(
                    items = playlist.items.take(4),
                    modifier = Modifier
                        .size(68.dp)
                        .clip(RoundedCornerShape(12.dp))
                )

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = playlist.playlist.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Box {
                            IconButton(
                                onClick = { showMenu = true },
                                modifier = Modifier
                                    .size(36.dp)
                                    .testTag("playlist_menu_${playlist.playlist.id}")
                            ) {
                                Icon(Icons.Rounded.MoreVert, contentDescription = "Playlist actions")
                            }
                            DropdownMenu(
                                expanded = showMenu,
                                onDismissRequest = { showMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Rename") },
                                    leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                                    onClick = {
                                        showMenu = false
                                        onRename()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Delete") },
                                    leadingIcon = {
                                        Icon(Icons.Rounded.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                                    },
                                    onClick = {
                                        showMenu = false
                                        onDelete()
                                    }
                                )
                            }
                        }
                    }

                    if (playlist.playlist.description.isNotBlank()) {
                        Text(
                            text = playlist.playlist.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = extendedColors.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = buildString {
                            append("$trackCount track${if (trackCount == 1) "" else "s"}")
                            if (totalSeconds > 0) append(" • ${formatDurationSeconds(totalSeconds)}")
                            if (offlineVideoCount > 0 || offlineAudioCount > 0) {
                                append(" • ${offlineVideoCount + offlineAudioCount} offline ready")
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = extendedColors.mutedText
                    )
                }
            }

            if (trackCount > 0) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = onPlayVideo,
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                            .testTag("playlist_play_video_${playlist.playlist.id}")
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Play Video", style = MaterialTheme.typography.labelMedium)
                    }

                    OutlinedButton(
                        onClick = onPlayAudio,
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                            .testTag("playlist_play_audio_${playlist.playlist.id}")
                    ) {
                        Icon(Icons.Rounded.Headphones, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Play Audio", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistCoverArt(
    items: List<MediaItemEntity>,
    modifier: Modifier = Modifier
) {
    val extendedColors = LocalExtendedColors.current
    if (items.isEmpty()) {
        Box(
            modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Rounded.QueueMusic,
                contentDescription = null,
                tint = extendedColors.mutedText,
                modifier = Modifier.size(28.dp)
            )
        }
    } else {
        val firstThumb = items.firstNotNullOfOrNull { it.thumbnailUrl?.takeIf(String::isNotBlank) }
        if (firstThumb != null) {
            AsyncImage(
                model = firstThumb,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = modifier
            )
        } else {
            Box(
                modifier = modifier.background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.PlaylistPlay,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    }
}

@Composable
private fun PlaylistDetailContent(
    playlist: PlaylistWithItems,
    tracks: List<MediaItemEntity>,
    onBack: () -> Unit,
    onPlayAll: (Boolean) -> Unit,
    onPlayTrack: (Int, Boolean) -> Unit,
    onMoveTrack: (String, Boolean) -> Unit,
    onMoveTrackToPosition: (String, Int) -> Unit,
    onRemoveTrack: (String) -> Unit,
    onOpenAddTracks: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }
    val extendedColors = LocalExtendedColors.current
    var showMenu by remember { mutableStateOf(false) }
    var reorderTarget by remember { mutableStateOf<Pair<MediaItemEntity, Int>?>(null) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("playlist_detail_list"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("playlist_back_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to playlists")
                }
                Text(
                    text = playlist.playlist.name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp)
                )
                Box {
                    IconButton(
                        onClick = { showMenu = true },
                        modifier = Modifier.testTag("playlist_detail_menu")
                    ) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = "More")
                    }
                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Rename") },
                            leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                            onClick = {
                                showMenu = false
                                onRename()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Delete Playlist") },
                            leadingIcon = {
                                Icon(Icons.Rounded.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            },
                            onClick = {
                                showMenu = false
                                onDelete()
                            }
                        )
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, extendedColors.subtleBorder, RoundedCornerShape(16.dp))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    if (playlist.playlist.description.isNotBlank()) {
                        Text(
                            text = playlist.playlist.description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = extendedColors.mutedText
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    val totalDuration = tracks.sumOf { it.durationSeconds }
                    val offlineCount = tracks.count { it.isOfflineVideoAvailable || it.isOfflineAudioAvailable }
                    Text(
                        text = "${tracks.size} tracks • ${if (totalDuration > 0) formatDurationSeconds(totalDuration) else "0:00"} • $offlineCount offline ready",
                        style = MaterialTheme.typography.labelMedium,
                        color = extendedColors.mutedText
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onPlayAll(false) },
                            enabled = tracks.isNotEmpty(),
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .testTag("playlist_detail_play_video")
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Video")
                        }
                        FilledTonalButton(
                            onClick = { onPlayAll(true) },
                            enabled = tracks.isNotEmpty(),
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .testTag("playlist_detail_play_audio")
                        ) {
                            Icon(Icons.Rounded.Headphones, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Audio")
                        }
                        OutlinedButton(
                            onClick = onOpenAddTracks,
                            modifier = Modifier
                                .height(44.dp)
                                .testTag("playlist_detail_add_tracks_btn")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add")
                        }
                    }
                }
            }
        }

        if (tracks.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.PlaylistAdd,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(40.dp)
                        )
                        Text(
                            text = "This playlist is empty",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Add downloaded clips, offline audio tracks, or cached videos to start listening.",
                            style = MaterialTheme.typography.bodySmall,
                            color = extendedColors.mutedText,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                        Spacer(Modifier.height(4.dp))
                        Button(
                            onClick = onOpenAddTracks,
                            modifier = Modifier.testTag("empty_playlist_add_button")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Add Tracks Now")
                        }
                    }
                }
            }
        } else {
            itemsIndexed(tracks, key = { _, track -> "track_${track.id}" }) { idx, track ->
                PlaylistItemRow(
                    index = idx + 1,
                    totalCount = tracks.size,
                    track = track,
                    isFirst = idx == 0,
                    isLast = idx == tracks.lastIndex,
                    onPlay = { onPlayTrack(idx, false) },
                    onMoveUp = { onMoveTrack(track.id, true) },
                    onMoveDown = { onMoveTrack(track.id, false) },
                    onMoveToPositionClick = { reorderTarget = track to (idx + 1) },
                    onRemove = { onRemoveTrack(track.id) }
                )
            }
        }
    }

    reorderTarget?.let { (track, currentPos) ->
        MoveTrackPositionDialog(
            trackTitle = track.title,
            currentPositionOneBased = currentPos,
            totalCount = tracks.size,
            onDismiss = { reorderTarget = null },
            onConfirmPosition = { targetPos ->
                onMoveTrackToPosition(track.id, targetPos)
                reorderTarget = null
            }
        )
    }
}

@Composable
private fun PlaylistItemRow(
    index: Int,
    totalCount: Int,
    track: MediaItemEntity,
    isFirst: Boolean,
    isLast: Boolean,
    onPlay: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onMoveToPositionClick: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier
) {
    val extendedColors = LocalExtendedColors.current

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, extendedColors.subtleBorder, RoundedCornerShape(12.dp))
            .clickable(onClick = onPlay)
            .testTag("playlist_track_row_${track.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                onClick = onMoveToPositionClick,
                enabled = totalCount > 1,
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.testTag("playlist_pos_badge_${track.id}")
            ) {
                Text(
                    text = "#$index",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                )
            }

            // Thumbnail
            Box(
                modifier = Modifier
                    .size(width = 64.dp, height = 44.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                if (!track.thumbnailUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = track.thumbnailUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = if (track.isOfflineAudioAvailable) Icons.Rounded.MusicNote else Icons.Rounded.VideoLibrary,
                        contentDescription = null,
                        tint = extendedColors.mutedText,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(22.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = track.channelName,
                        style = MaterialTheme.typography.bodySmall,
                        color = extendedColors.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (track.isOfflineVideoAvailable) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = extendedColors.offlineReady.copy(alpha = 0.15f)
                        ) {
                            Text(
                                text = "MP4",
                                style = MaterialTheme.typography.labelSmall,
                                color = extendedColors.offlineReady,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (track.isOfflineAudioAvailable) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                        ) {
                            Text(
                                text = "MP3",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }

            // Ordering & Removal Controls
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (totalCount > 1) {
                    IconButton(
                        onClick = onMoveToPositionClick,
                        modifier = Modifier
                            .size(32.dp)
                            .testTag("move_pos_${track.id}")
                    ) {
                        Icon(
                            Icons.Rounded.SwapVert,
                            contentDescription = "Set track position",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                IconButton(
                    onClick = onMoveUp,
                    enabled = !isFirst,
                    modifier = Modifier
                        .size(32.dp)
                        .testTag("move_up_${track.id}")
                ) {
                    Icon(
                        Icons.Rounded.KeyboardArrowUp,
                        contentDescription = "Move up",
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = onMoveDown,
                    enabled = !isLast,
                    modifier = Modifier
                        .size(32.dp)
                        .testTag("move_down_${track.id}")
                ) {
                    Icon(
                        Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Move down",
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = onRemove,
                    modifier = Modifier
                        .size(32.dp)
                        .testTag("remove_track_${track.id}")
                ) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = "Remove track",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddTracksToPlaylistSheet(
    allMedia: List<MediaItemEntity>,
    offlineVideos: List<MediaItemEntity>,
    offlineAudio: List<MediaItemEntity>,
    cachedClips: List<CachedClipUiItem>,
    existingTrackIds: Set<String>,
    onDismiss: () -> Unit,
    onConfirm: (List<String>, List<YouTubeFeedClip>) -> Unit
) {
    val extendedColors = LocalExtendedColors.current
    var selectedTab by remember { mutableStateOf(AddTrackSourceTab.ALL_LOCAL) }
    var searchFilter by remember { mutableStateOf("") }
    var selectedMediaIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedCachedClips by remember { mutableStateOf<Map<String, YouTubeFeedClip>>(emptyMap()) }

    val localAndCachedCandidates = remember(allMedia, cachedClips, existingTrackIds) {
        val localItems = allMedia
            .filter { (it.isOfflineVideoAvailable || it.isOfflineAudioAvailable) && it.id !in existingTrackIds }
        val localIds = localItems.map { it.id }.toSet()
        val extraCached = cachedClips
            .filter { it.clip.id !in existingTrackIds && it.clip.id !in localIds }
        buildList<Pair<String, Any>> {
            localItems.forEach { add(it.id to it) }
            extraCached.forEach { add(it.clip.id to it) }
        }
    }

    val rawCandidates: List<Pair<String, Any>> = remember(
        selectedTab,
        localAndCachedCandidates,
        offlineVideos,
        offlineAudio,
        cachedClips,
        existingTrackIds
    ) {
        when (selectedTab) {
            AddTrackSourceTab.ALL_LOCAL -> localAndCachedCandidates
            AddTrackSourceTab.OFFLINE_VIDEOS -> offlineVideos.filter { it.id !in existingTrackIds }.map { it.id to it }
            AddTrackSourceTab.OFFLINE_AUDIO -> offlineAudio.filter { it.id !in existingTrackIds }.map { it.id to it }
            AddTrackSourceTab.STREAM_CACHE -> cachedClips.filter { it.clip.id !in existingTrackIds }.map { it.clip.id to it }
        }
    }

    val filteredCandidates = remember(rawCandidates, searchFilter) {
        val q = searchFilter.trim()
        if (q.isBlank()) rawCandidates
        else rawCandidates.filter { (_, item) ->
            when (item) {
                is MediaItemEntity -> item.title.contains(q, ignoreCase = true) || item.channelName.contains(q, ignoreCase = true)
                is CachedClipUiItem -> item.clip.title.contains(q, ignoreCase = true) || item.clip.channelName.contains(q, ignoreCase = true)
                else -> false
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Add to Playlist",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                TextButton(
                    onClick = {
                        val allFilteredIds = filteredCandidates.map { it.first }.toSet()
                        if (allFilteredIds.isNotEmpty() && (selectedMediaIds + selectedCachedClips.keys).containsAll(allFilteredIds)) {
                            selectedMediaIds = emptySet()
                            selectedCachedClips = emptyMap()
                        } else {
                            val newMediaIds = mutableSetOf<String>()
                            val newCached = mutableMapOf<String, YouTubeFeedClip>()
                            filteredCandidates.forEach { (id, item) ->
                                if (item is MediaItemEntity) newMediaIds.add(id)
                                else if (item is CachedClipUiItem) newCached[id] = item.clip
                            }
                            selectedMediaIds = newMediaIds
                            selectedCachedClips = newCached
                        }
                    }
                ) {
                    Text(if (selectedMediaIds.isNotEmpty() || selectedCachedClips.isNotEmpty()) "Clear" else "Select All")
                }
            }

            Spacer(Modifier.height(8.dp))

            // Source Filter Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedTab == AddTrackSourceTab.ALL_LOCAL,
                    onClick = { selectedTab = AddTrackSourceTab.ALL_LOCAL },
                    label = { Text("Offline & Cached (${localAndCachedCandidates.size})") }
                )
                FilterChip(
                    selected = selectedTab == AddTrackSourceTab.OFFLINE_VIDEOS,
                    onClick = { selectedTab = AddTrackSourceTab.OFFLINE_VIDEOS },
                    label = { Text("Videos (${offlineVideos.size})") }
                )
                FilterChip(
                    selected = selectedTab == AddTrackSourceTab.OFFLINE_AUDIO,
                    onClick = { selectedTab = AddTrackSourceTab.OFFLINE_AUDIO },
                    label = { Text("Audio (${offlineAudio.size})") }
                )
                FilterChip(
                    selected = selectedTab == AddTrackSourceTab.STREAM_CACHE,
                    onClick = { selectedTab = AddTrackSourceTab.STREAM_CACHE },
                    label = { Text("Cached (${cachedClips.size})") }
                )
            }

            Spacer(Modifier.height(8.dp))

            OutlinedTextField(
                value = searchFilter,
                onValueChange = { searchFilter = it },
                placeholder = { Text("Search clips...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(10.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 340.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (filteredCandidates.isEmpty()) {
                    item {
                        Text(
                            text = "No clips available in this category.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = extendedColors.mutedText,
                            modifier = Modifier.padding(vertical = 20.dp)
                        )
                    }
                } else {
                    items(filteredCandidates, key = { it.first }) { (id, item) ->
                        val isChecked = id in selectedMediaIds || id in selectedCachedClips
                        val title: String
                        val channel: String
                        val thumb: String?
                        val isVideo: Boolean
                        val isAudio: Boolean
                        val isCached: Boolean

                        when (item) {
                            is MediaItemEntity -> {
                                title = item.title
                                channel = item.channelName
                                thumb = item.thumbnailUrl
                                isVideo = item.isOfflineVideoAvailable
                                isAudio = item.isOfflineAudioAvailable
                                isCached = false
                            }
                            is CachedClipUiItem -> {
                                title = item.clip.title
                                channel = item.clip.channelName
                                thumb = item.clip.thumbnailUrl
                                isVideo = item.savedEntity?.isOfflineVideoAvailable == true
                                isAudio = item.savedEntity?.isOfflineAudioAvailable == true
                                isCached = true
                            }
                            else -> return@items
                        }

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isChecked) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                            else MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, extendedColors.subtleBorder, RoundedCornerShape(10.dp))
                                .clickable {
                                    if (item is MediaItemEntity) {
                                        selectedMediaIds = if (id in selectedMediaIds) selectedMediaIds - id else selectedMediaIds + id
                                    } else if (item is CachedClipUiItem) {
                                        selectedCachedClips = if (id in selectedCachedClips) selectedCachedClips - id else selectedCachedClips + (id to item.clip)
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = { checked ->
                                        if (item is MediaItemEntity) {
                                            selectedMediaIds = if (checked) selectedMediaIds + id else selectedMediaIds - id
                                        } else if (item is CachedClipUiItem) {
                                            selectedCachedClips = if (checked) selectedCachedClips + (id to item.clip) else selectedCachedClips - id
                                        }
                                    }
                                )
                                Box(
                                    modifier = Modifier
                                        .size(width = 54.dp, height = 36.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                ) {
                                    if (!thumb.isNullOrBlank()) {
                                        AsyncImage(
                                            model = thumb,
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = title,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = buildString {
                                            append(channel)
                                            if (isVideo) append(" • Offline MP4")
                                            if (isAudio) append(" • Offline MP3")
                                            if (isCached && !isVideo && !isAudio) append(" • Cached Stream")
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = extendedColors.mutedText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            val totalSelected = selectedMediaIds.size + selectedCachedClips.size
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = {
                    onConfirm(selectedMediaIds.toList(), selectedCachedClips.values.toList())
                },
                enabled = totalSelected > 0,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("confirm_add_tracks_to_playlist")
            ) {
                Text("Add $totalSelected Track${if (totalSelected == 1) "" else "s"} to Playlist")
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
fun PlaylistFormDialog(
    title: String,
    initialName: String = "",
    initialDescription: String = "",
    confirmLabel: String = "Save",
    onDismiss: () -> Unit,
    onConfirm: (name: String, description: String) -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    var description by remember { mutableStateOf(initialDescription) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Playlist name") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dialog_playlist_name")
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description / notes (optional)") },
                    maxLines = 3,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dialog_playlist_desc")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name, description) },
                enabled = name.isNotBlank(),
                modifier = Modifier.testTag("dialog_playlist_confirm")
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
