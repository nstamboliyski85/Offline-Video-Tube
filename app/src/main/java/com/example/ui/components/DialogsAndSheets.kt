package com.example.ui.components

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.Cached
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.data.local.AudioAnimationMode
import com.example.data.local.UserSettings
import com.example.data.model.FolderEntity
import com.example.data.model.FolderWithContent
import com.example.data.model.MediaItemEntity
import com.example.data.model.PlaylistWithItems
import com.example.ui.ExternalUrlSheetState
import com.example.ui.theme.LocalExtendedColors
import com.example.ui.theme.ThemePreference

val FOLDER_ICON_OPTIONS: List<Pair<String, String>> = listOf(
    "folder" to "Folder",
    "music" to "Music",
    "study" to "Study",
    "podcast" to "Podcasts",
    "travel" to "Travel",
    "video" to "Videos"
)

fun folderIconForKey(iconKey: String): ImageVector = when (iconKey) {
    "music" -> Icons.Rounded.MusicNote
    "study" -> Icons.Rounded.School
    "podcast" -> Icons.Rounded.Podcasts
    "travel" -> Icons.Rounded.Flight
    "video" -> Icons.Rounded.VideoLibrary
    else -> Icons.Rounded.Folder
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrganizeMediaSheet(
    folders: List<FolderWithContent>,
    playlists: List<PlaylistWithItems>,
    itemCount: Int,
    onDismiss: () -> Unit,
    onSelectFolder: (Long) -> Unit,
    onCreateFolder: (name: String, description: String, iconKey: String) -> Unit,
    onSelectPlaylist: (Long) -> Unit,
    onCreatePlaylist: (name: String, description: String, folderId: Long?) -> Unit
) {
    var organizeIntoFolders by remember { mutableStateOf(true) }
    var newName by remember { mutableStateOf("") }
    var selectedIconKey by remember { mutableStateOf("folder") }
    var selectedParentFolderId by remember { mutableStateOf<Long?>(null) }
    var showInlineCreate by remember {
        mutableStateOf(folders.isEmpty() && playlists.isEmpty())
    }
    val extendedColors = LocalExtendedColors.current
    val folderNameMap = remember(folders) { folders.associate { it.folder.id to it.folder.name } }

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
                Column {
                    Text(
                        text = "Organize Offline Clips",
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        text = "$itemCount clip${if (itemCount > 1) "s" else ""} selected",
                        style = MaterialTheme.typography.bodySmall,
                        color = extendedColors.mutedText
                    )
                }
                TextButton(
                    onClick = { showInlineCreate = !showInlineCreate },
                    modifier = Modifier.testTag("toggle_new_organize_inline")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (organizeIntoFolders) "New Folder" else "New Playlist")
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = organizeIntoFolders,
                    onClick = {
                        organizeIntoFolders = true
                        newName = ""
                    },
                    leadingIcon = {
                        Icon(Icons.Rounded.Folder, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = { Text("Folders (${folders.size})") },
                    modifier = Modifier.testTag("organize_tab_folders")
                )
                FilterChip(
                    selected = !organizeIntoFolders,
                    onClick = {
                        organizeIntoFolders = false
                        newName = ""
                    },
                    leadingIcon = {
                        Icon(
                            Icons.AutoMirrored.Rounded.PlaylistPlay,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text("Playlists (${playlists.size})") },
                    modifier = Modifier.testTag("organize_tab_playlists")
                )
            }

            if (showInlineCreate) {
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text(if (organizeIntoFolders) "Folder name" else "Playlist name") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("inline_organize_name_input")
                    )
                    Button(
                        onClick = {
                            if (newName.isNotBlank()) {
                                if (organizeIntoFolders) {
                                    onCreateFolder(newName, "", selectedIconKey)
                                } else {
                                    onCreatePlaylist(newName, "", selectedParentFolderId)
                                }
                            }
                        },
                        enabled = newName.isNotBlank(),
                        modifier = Modifier
                            .height(54.dp)
                            .testTag("inline_organize_create_button")
                    ) {
                        Text("Create")
                    }
                }
                if (organizeIntoFolders) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FOLDER_ICON_OPTIONS.forEach { (key, label) ->
                            FilterChip(
                                selected = selectedIconKey == key,
                                onClick = { selectedIconKey = key },
                                leadingIcon = {
                                    Icon(folderIconForKey(key), contentDescription = null, modifier = Modifier.size(15.dp))
                                },
                                label = { Text(label) }
                            )
                        }
                    }
                } else if (folders.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = selectedParentFolderId == null,
                            onClick = { selectedParentFolderId = null },
                            label = { Text("No Folder") }
                        )
                        folders.forEach { entry ->
                            FilterChip(
                                selected = selectedParentFolderId == entry.folder.id,
                                onClick = { selectedParentFolderId = entry.folder.id },
                                leadingIcon = {
                                    Icon(
                                        folderIconForKey(entry.folder.iconKey),
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                },
                                label = { Text(entry.folder.name) }
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            if (organizeIntoFolders) {
                if (folders.isEmpty()) {
                    Text(
                        text = "Create your first custom folder above to organize offline videos, audio, and playlists.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = extendedColors.mutedText,
                        modifier = Modifier.padding(vertical = 16.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(folders, key = { it.folder.id }) { entry ->
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, extendedColors.subtleBorder, RoundedCornerShape(14.dp))
                                    .clickable { onSelectFolder(entry.folder.id) }
                                    .testTag("pick_folder_${entry.folder.id}"),
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        folderIconForKey(entry.folder.iconKey),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = entry.folder.name,
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                        Text(
                                            text = "${entry.items.size} clips • ${entry.playlists.size} playlists",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = extendedColors.mutedText
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                if (playlists.isEmpty()) {
                    Text(
                        text = "Create your first custom playlist above to queue and sequence offline clips.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = extendedColors.mutedText,
                        modifier = Modifier.padding(vertical = 16.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(playlists, key = { it.playlist.id }) { entry ->
                            val parentName = entry.playlist.folderId?.let { folderNameMap[it] }
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, extendedColors.subtleBorder, RoundedCornerShape(14.dp))
                                    .clickable { onSelectPlaylist(entry.playlist.id) }
                                    .testTag("pick_playlist_${entry.playlist.id}"),
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Rounded.PlaylistPlay,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = entry.playlist.name,
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                        Text(
                                            text = buildString {
                                                append("${entry.items.size} tracks")
                                                if (!parentName.isNullOrBlank()) {
                                                    append(" • in $parentName")
                                                }
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = extendedColors.mutedText
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddClipsToContainerSheet(
    containerTitle: String,
    allMedia: List<MediaItemEntity>,
    existingMediaIds: Set<String>,
    onDismiss: () -> Unit,
    onConfirmAdd: (List<String>) -> Unit
) {
    var search by remember { mutableStateOf("") }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    val extendedColors = LocalExtendedColors.current

    val filteredMedia = remember(allMedia, search) {
        if (search.isBlank()) allMedia
        else allMedia.filter {
            it.title.contains(search, ignoreCase = true) ||
                it.channelName.contains(search, ignoreCase = true)
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Text(
                text = "Add Saved Content",
                style = MaterialTheme.typography.headlineSmall
            )
            Text(
                text = "Into \"$containerTitle\"",
                style = MaterialTheme.typography.bodySmall,
                color = extendedColors.mutedText
            )
            Spacer(Modifier.height(12.dp))

            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Search saved videos & audio...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("add_clips_search_input")
            )
            Spacer(Modifier.height(10.dp))

            if (filteredMedia.isEmpty()) {
                Text(
                    text = "No saved clips match your search.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = extendedColors.mutedText,
                    modifier = Modifier.padding(vertical = 20.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filteredMedia, key = { it.id }) { item ->
                        val alreadyInContainer = item.id in existingMediaIds
                        val isChecked = alreadyInContainer || item.id in selectedIds
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, extendedColors.subtleBorder, RoundedCornerShape(12.dp))
                                .clickable(enabled = !alreadyInContainer) {
                                    selectedIds = if (item.id in selectedIds) {
                                        selectedIds - item.id
                                    } else {
                                        selectedIds + item.id
                                    }
                                }
                                .testTag("add_clip_row_${item.id}"),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = isChecked,
                                    enabled = !alreadyInContainer,
                                    onCheckedChange = {
                                        if (!alreadyInContainer) {
                                            selectedIds = if (item.id in selectedIds) {
                                                selectedIds - item.id
                                            } else {
                                                selectedIds + item.id
                                            }
                                        }
                                    }
                                )
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = buildString {
                                            append(item.channelName)
                                            if (alreadyInContainer) append(" • Already added")
                                            else if (item.isOfflineVideoAvailable) append(" • Offline Video")
                                            else if (item.isOfflineAudioAvailable) append(" • Offline Audio")
                                        },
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
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Button(
                onClick = { onConfirmAdd(selectedIds.toList()) },
                enabled = selectedIds.isNotEmpty(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("confirm_add_clips_button")
            ) {
                Text("Add ${selectedIds.size} Clip${if (selectedIds.size == 1) "" else "s"}")
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    settings: UserSettings,
    onDismiss: () -> Unit,
    onThemeSelect: (ThemePreference) -> Unit,
    onAudioBitrateSelect: (Int) -> Unit,
    onAutoExtractAudioChange: (Boolean) -> Unit,
    onAudioAnimationModeSelect: (AudioAnimationMode) -> Unit,
    onBackgroundPlaybackChange: (Boolean) -> Unit,
    onAudioVisualizerStyleSelect: (String) -> Unit = {},
    onExportBackup: () -> Unit = {},
    onImportBackupClick: () -> Unit = {}
) {
    val extendedColors = LocalExtendedColors.current

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Text(
                text = "Appearance & Offline Preferences",
                style = MaterialTheme.typography.headlineSmall
            )
            Spacer(Modifier.height(16.dp))

            Text("Theme", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemePreference.entries.forEach { pref ->
                    FilterChip(
                        selected = settings.themePreference == pref,
                        onClick = { onThemeSelect(pref) },
                        label = {
                            Text(
                                when (pref) {
                                    ThemePreference.SYSTEM -> "System"
                                    ThemePreference.DARK -> "Dark"
                                    ThemePreference.LIGHT -> "Light"
                                }
                            )
                        },
                        modifier = Modifier.testTag("settings_theme_${pref.name.lowercase()}")
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            Text("Audio Playback Animation", style = MaterialTheme.typography.titleSmall)
            Text(
                text = "Show live animated visualizer, freeze it in place, or display clean static artwork",
                style = MaterialTheme.typography.bodySmall,
                color = extendedColors.mutedText
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AudioAnimationMode.entries.forEach { mode ->
                    FilterChip(
                        selected = settings.audioAnimationMode == mode,
                        onClick = { onAudioAnimationModeSelect(mode) },
                        label = { Text(mode.label) },
                        modifier = Modifier.testTag("settings_audio_anim_${mode.name.lowercase()}")
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            Text("Visualizer Style", style = MaterialTheme.typography.titleSmall)
            Text(
                text = "Vinyl Video plays video in the circular center, Vinyl Pulse animates spectrum bars, and Aurora Waves displays harmonic ribbons",
                style = MaterialTheme.typography.bodySmall,
                color = extendedColors.mutedText
            )
            Spacer(Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                listOf("Vinyl Video", "Vinyl Pulse", "Aurora Waves").forEach { styleLabel ->
                    FilterChip(
                        selected = settings.audioVisualizerStyle.equals(styleLabel, ignoreCase = true),
                        onClick = { onAudioVisualizerStyleSelect(styleLabel) },
                        label = { Text(styleLabel) },
                        modifier = Modifier.testTag("settings_visualizer_${styleLabel.lowercase().replace(' ', '_')}")
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            Text("MP3 Audio Quality", style = MaterialTheme.typography.titleSmall)
            Text(
                text = "High-quality MP3 audio (up to 320 kbps) for listening on the go",
                style = MaterialTheme.typography.bodySmall,
                color = extendedColors.mutedText
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(128, 192, 320).forEach { kbps ->
                    FilterChip(
                        selected = settings.audioQualityKbps == kbps,
                        onClick = { onAudioBitrateSelect(kbps) },
                        label = { Text("$kbps kbps") },
                        modifier = Modifier.testTag("settings_bitrate_$kbps")
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = extendedColors.subtleBorder)
            Spacer(Modifier.height(12.dp))

            SettingSwitchRow(
                title = "Background Playback",
                subtitle = if (settings.backgroundPlaybackEnabled) {
                    "Keep audio and offline media playing after leaving the app"
                } else {
                    "Stop playing automatically when you exit or leave the app"
                },
                checked = settings.backgroundPlaybackEnabled,
                onCheckedChange = onBackgroundPlaybackChange,
                testTag = "settings_background_play"
            )

            SettingSwitchRow(
                title = "Auto-Extract MP3 on Save",
                subtitle = "Automatically encode an offline MP3 track after downloading from cache",
                checked = settings.autoExtractAudioOnDownload,
                onCheckedChange = onAutoExtractAudioChange,
                testTag = "settings_auto_extract"
            )

            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = extendedColors.subtleBorder)
            Spacer(Modifier.height(12.dp))
            Text("Backup & Restore (Settings & Profile)", style = MaterialTheme.typography.titleSmall)
            Text(
                text = "Export app settings, preferences, search history, and YouTube sign-in profile cookies to JSON so you can restore them after reinstalling.",
                style = MaterialTheme.typography.bodySmall,
                color = extendedColors.mutedText
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onExportBackup,
                    modifier = Modifier.testTag("settings_export_backup")
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Export Settings & Profile")
                }
                OutlinedButton(
                    onClick = onImportBackupClick,
                    modifier = Modifier.testTag("settings_import_backup")
                ) {
                    Text("Import Backup")
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    val extendedColors = LocalExtendedColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = extendedColors.mutedText
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
fun FolderDialog(
    title: String,
    initialName: String = "",
    initialDescription: String = "",
    initialIconKey: String = "folder",
    confirmLabel: String = "Save",
    onDismiss: () -> Unit,
    onConfirm: (name: String, description: String, iconKey: String) -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    var description by remember { mutableStateOf(initialDescription) }
    var iconKey by remember { mutableStateOf(initialIconKey.ifBlank { "folder" }) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Folder name") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dialog_folder_name")
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Notes (optional)") },
                    maxLines = 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dialog_folder_desc")
                )
                Text("Folder Icon", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FOLDER_ICON_OPTIONS.forEach { (key, label) ->
                        FilterChip(
                            selected = iconKey == key,
                            onClick = { iconKey = key },
                            leadingIcon = {
                                Icon(
                                    folderIconForKey(key),
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = { Text(label) },
                            modifier = Modifier.testTag("dialog_folder_icon_$key")
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name, description, iconKey) },
                enabled = name.isNotBlank(),
                modifier = Modifier.testTag("dialog_folder_confirm")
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

@Composable
fun PlaylistNameDialog(
    title: String,
    initialName: String = "",
    initialDescription: String = "",
    initialFolderId: Long? = null,
    folders: List<FolderEntity> = emptyList(),
    confirmLabel: String = "Save",
    onDismiss: () -> Unit,
    onConfirm: (name: String, description: String, folderId: Long?) -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    var description by remember { mutableStateOf(initialDescription) }
    var selectedFolderId by remember { mutableStateOf(initialFolderId) }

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
                    label = { Text("Notes (optional)") },
                    maxLines = 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dialog_playlist_desc")
                )
                if (folders.isNotEmpty()) {
                    Text("Folder", style = MaterialTheme.typography.labelMedium)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = selectedFolderId == null,
                            onClick = { selectedFolderId = null },
                            label = { Text("Unfiled") }
                        )
                        folders.forEach { folder ->
                            FilterChip(
                                selected = selectedFolderId == folder.id,
                                onClick = { selectedFolderId = folder.id },
                                leadingIcon = {
                                    Icon(
                                        folderIconForKey(folder.iconKey),
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = { Text(folder.name) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name, description, selectedFolderId) },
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

@Composable
fun MovePlaylistToFolderDialog(
    playlistName: String,
    currentFolderId: Long?,
    folders: List<FolderEntity>,
    onDismiss: () -> Unit,
    onSelectFolder: (Long?) -> Unit
) {
    val extendedColors = LocalExtendedColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Move \"$playlistName\"") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Choose a destination folder:",
                    style = MaterialTheme.typography.bodySmall,
                    color = extendedColors.mutedText
                )
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            width = if (currentFolderId == null) 1.5.dp else 1.dp,
                            color = if (currentFolderId == null) MaterialTheme.colorScheme.primary else extendedColors.subtleBorder,
                            shape = RoundedCornerShape(12.dp)
                        )
                        .clickable { onSelectFolder(null) }
                        .testTag("move_playlist_unfiled"),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.PlaylistPlay,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(10.dp))
                        Text("Root (No Folder)", style = MaterialTheme.typography.titleSmall)
                    }
                }
                folders.forEach { folder ->
                    val isCurrent = currentFolderId == folder.id
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                width = if (isCurrent) 1.5.dp else 1.dp,
                                color = if (isCurrent) MaterialTheme.colorScheme.primary else extendedColors.subtleBorder,
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable { onSelectFolder(folder.id) }
                            .testTag("move_playlist_folder_${folder.id}"),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                folderIconForKey(folder.iconKey),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(folder.name, style = MaterialTheme.typography.titleSmall)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YouTubeSignInDialog(
    isAlreadySignedIn: Boolean,
    onAuthUpdated: () -> Unit,
    onSignOut: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val extendedColors = LocalExtendedColors.current
    var isLoadingPage by remember { mutableStateOf(true) }
    var detectedSession by remember(isAlreadySignedIn) { mutableStateOf(isAlreadySignedIn) }

    val startUrl = if (isAlreadySignedIn) {
        "https://m.youtube.com/"
    } else {
        "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fm.youtube.com%2F"
    }

    val webView = remember {
        runCatching {
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                val cookieManager = CookieManager.getInstance()
                cookieManager.setAcceptCookie(true)
                cookieManager.setAcceptThirdPartyCookies(this, true)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.cacheMode = WebSettings.LOAD_DEFAULT
                settings.userAgentString =
                    "Mozilla/5.0 (Linux; Android 15; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                webChromeClient = WebChromeClient()
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        isLoadingPage = false
                        runCatching {
                            cookieManager.flush()
                            val ytCookie = cookieManager.getCookie("https://www.youtube.com").orEmpty()
                            val mCookie = cookieManager.getCookie("https://m.youtube.com").orEmpty()
                            val rootCookie = cookieManager.getCookie("https://youtube.com").orEmpty()
                            val combined = "$ytCookie; $mCookie; $rootCookie"
                            val hasLogin = combined.contains("SAPISID=") ||
                                combined.contains("__Secure-3PAPISID=") ||
                                combined.contains("__Secure-1PAPISID=") ||
                                combined.contains("LOGIN_INFO=") ||
                                (combined.contains("SID=") && combined.contains("HSID="))
                            if (hasLogin) {
                                detectedSession = true
                            }
                        }
                    }
                }
                loadUrl(startUrl)
            }
        }.getOrNull()
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { CookieManager.getInstance().flush() }
            runCatching {
                webView?.stopLoading()
                webView?.onPause()
                (webView?.parent as? ViewGroup)?.removeView(webView)
                webView?.removeAllViews()
                webView?.destroy()
            }
        }
    }

    Dialog(
        onDismissRequest = {
            runCatching { CookieManager.getInstance().flush() }
            onAuthUpdated()
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        IconButton(
                            onClick = {
                                runCatching { CookieManager.getInstance().flush() }
                                onAuthUpdated()
                                onDismiss()
                            },
                            modifier = Modifier.testTag("youtube_signin_close_button")
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close sign in")
                        }
                        Column {
                            Text(
                                text = "Account Sign-In",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = if (detectedSession) {
                                    "Session active — tap Done to watch"
                                } else {
                                    "Sign in with Google, then tap Done"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (detectedSession) extendedColors.offlineReady else extendedColors.mutedText
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (detectedSession) {
                            TextButton(
                                onClick = {
                                    onSignOut()
                                    detectedSession = false
                                    webView?.loadUrl("https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fm.youtube.com%2F")
                                },
                                modifier = Modifier.testTag("youtube_signout_button")
                            ) {
                                Text("Sign Out")
                            }
                        }
                        Button(
                            onClick = {
                                runCatching { CookieManager.getInstance().flush() }
                                onAuthUpdated()
                                onDismiss()
                            },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("youtube_signin_done_button")
                        ) {
                            Text("Done")
                        }
                    }
                }

                if (isLoadingPage) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                if (webView == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "WebView is unavailable on this device.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = extendedColors.mutedText
                        )
                    }
                } else {
                    AndroidView(
                        factory = { webView },
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PasteExternalUrlSheet(
    state: ExternalUrlSheetState,
    onUrlChange: (String) -> Unit,
    onLoadPreview: () -> Unit,
    onWatch: () -> Unit,
    onCache: () -> Unit,
    onDownload: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val extendedColors = LocalExtendedColors.current

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Link,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Open Clip from Any URL",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Paste a Vimeo, Dailymotion, Streamable, Archive.org, direct MP4/WebM/MP3, or web video link",
                        style = MaterialTheme.typography.bodySmall,
                        color = extendedColors.mutedText
                    )
                }
            }

            OutlinedTextField(
                value = state.urlInput,
                onValueChange = onUrlChange,
                label = { Text("Clip URL") },
                placeholder = { Text("https://vimeo.com/... or https://.../video.mp4") },
                leadingIcon = {
                    Icon(Icons.Rounded.Link, contentDescription = null)
                },
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (state.urlInput.isNotEmpty()) {
                            IconButton(
                                onClick = { onUrlChange("") },
                                modifier = Modifier.testTag("external_url_clear_button")
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear link")
                            }
                        }
                        IconButton(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val clipData = clipboard.primaryClip
                                val text = if (clipData != null && clipData.itemCount > 0) {
                                    clipData.getItemAt(0)?.text?.toString().orEmpty()
                                } else ""
                                if (text.isNotBlank()) {
                                    onUrlChange(text)
                                    onLoadPreview()
                                }
                            },
                            modifier = Modifier.testTag("external_url_paste_button")
                        ) {
                            Icon(Icons.Rounded.ContentPaste, contentDescription = "Paste from clipboard")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("external_url_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        val clipData = clipboard.primaryClip
                        val text = if (clipData != null && clipData.itemCount > 0) {
                            clipData.getItemAt(0)?.text?.toString().orEmpty()
                        } else ""
                        if (text.isNotBlank()) {
                            onUrlChange(text)
                            onLoadPreview()
                        }
                    },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("external_url_paste_action")
                ) {
                    Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Paste Link")
                }

                Button(
                    onClick = onLoadPreview,
                    enabled = state.urlInput.isNotBlank() && !state.isResolving,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("external_url_load_button")
                ) {
                    if (state.isResolving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Inspecting...")
                    } else {
                        Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Inspect Clip")
                    }
                }
            }

            if (!state.errorMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = state.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            state.resolvedClip?.let { clip ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, extendedColors.subtleBorder, RoundedCornerShape(16.dp))
                        .testTag("external_url_preview_card")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(96.dp)
                                .height(60.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surface),
                            contentAlignment = Alignment.Center
                        ) {
                            if (!clip.thumbnailUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = clip.thumbnailUrl,
                                    contentDescription = clip.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.VideoLibrary,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            ) {
                                Text(
                                    text = clip.platformName.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = clip.title,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = buildString {
                                    append(clip.channelName)
                                    append(" • ")
                                    append(
                                        if (!clip.directStreamUrl.isNullOrBlank()) {
                                            "Direct stream ready"
                                        } else {
                                            "Web player + auto-capture"
                                        }
                                    )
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

            val actionsEnabled = state.urlInput.isNotBlank() && !state.isResolving
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onWatch,
                    enabled = actionsEnabled,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("external_url_watch_button")
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Watch", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                OutlinedButton(
                    onClick = onCache,
                    enabled = actionsEnabled,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("external_url_cache_button")
                ) {
                    Icon(Icons.Rounded.Cached, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Cache", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                Button(
                    onClick = onDownload,
                    enabled = actionsEnabled,
                    modifier = Modifier
                        .weight(1.1f)
                        .height(48.dp)
                        .testTag("external_url_download_button")
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Download", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            Spacer(Modifier.height(6.dp))
        }
    }
}

