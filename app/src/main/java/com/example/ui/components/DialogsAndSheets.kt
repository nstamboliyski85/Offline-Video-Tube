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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.Cached
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import com.example.data.local.AudioAnimationMode
import com.example.data.local.CustomMirrorEntry
import com.example.data.local.SUPPORTED_MIRROR_KINDS
import com.example.data.local.StorageDestination
import com.example.data.local.UserSettings
import com.example.data.media.AppErrorCategory
import com.example.data.media.AppErrorLogEntry
import com.example.data.media.AppUpdateState
import com.example.data.media.ApkInspectionResult
import com.example.data.media.CacheDownloadDiagnosticEntry
import com.example.data.media.CacheDownloadStage
import com.example.data.media.EqualizerPresets
import com.example.data.media.GitHubReleaseInfo
import com.example.data.media.OfflinePlayerState
import com.example.data.media.StorageUsageBreakdown
import com.example.data.media.buildDiagnosticSummaryCounts
import com.example.data.media.formatAllAppErrorsReport
import com.example.data.media.formatAllDiagnosticsReport
import com.example.data.media.formatAppErrorEntryReport
import com.example.data.media.formatCacheStatusLine
import com.example.data.media.formatCombinedDiagnosticsReport
import com.example.data.media.formatDiagnosticReport
import com.example.data.media.formatDiagnosticTimestamp
import com.example.data.media.formatDownloadStatusLine
import com.example.data.model.FolderEntity
import com.example.data.model.FolderWithContent
import com.example.data.model.MediaItemEntity
import com.example.data.model.PlaylistWithItems
import com.example.data.model.YouTubeFeedClip
import com.example.data.remote.MirrorHealthResult
import com.example.ui.ExternalUrlSheetState
import com.example.ui.SleepTimerState
import com.example.ui.theme.LocalExtendedColors
import com.example.ui.theme.ThemePreference
import com.example.ui.util.formatBytes
import com.example.ui.util.formatDurationSeconds
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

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
    sleepTimerState: SleepTimerState = SleepTimerState(),
    onDismiss: () -> Unit,
    onThemeSelect: (ThemePreference) -> Unit,
    onAudioBitrateSelect: (Int) -> Unit,
    onAutoExtractAudioChange: (Boolean) -> Unit,
    onAudioAnimationModeSelect: (AudioAnimationMode) -> Unit,
    onBackgroundPlaybackChange: (Boolean) -> Unit,
    onKeepScreenAwakeChange: (Boolean) -> Unit = {},
    onAudioVisualizerStyleSelect: (String) -> Unit = {},
    onVinylTurntableThemeSelect: (String) -> Unit = {},
    onDefaultStorageDestinationSelect: (StorageDestination) -> Unit = {},
    onPickCustomStorageFolder: () -> Unit = {},
    onClearCustomStorageFolder: () -> Unit = {},
    onAskStorageLocationBeforeDownloadChange: (Boolean) -> Unit = {},
    onOpenSleepTimer: () -> Unit = {},
    onOpenEqualizer: () -> Unit = {},
    onCrossfadeSecondsSelect: (Int) -> Unit = {},
    onPickFolderToScan: () -> Unit = {},
    isScanningFolders: Boolean = false,
    onExportBackupToFile: () -> Unit = {},
    onExportBackupFolder: () -> Unit = {},
    onImportBackupFromFile: () -> Unit = {},
    isBackupBusy: Boolean = false,
    backupStatusText: String? = null,
    onMaxCacheSizeGbSelect: (Int) -> Unit = {},
    onCacheAutoCleanupDaysSelect: (Int) -> Unit = {},
    onRemoveFromCacheAfterDownloadChange: (Boolean) -> Unit = {},
    onSmartStoragePolicyChange: (Boolean) -> Unit = {},
    storageUsageBreakdown: StorageUsageBreakdown = StorageUsageBreakdown(),
    githubUpdateRepo: String = "",
    appUpdateState: AppUpdateState = AppUpdateState.Idle,
    localApkUpdates: List<ApkInspectionResult> = emptyList(),
    installedVersionName: String = "",
    installedVersionCode: Long = 0L,
    installedPackageName: String = "",
    onSaveGithubRepo: (String) -> Unit = {},
    onCheckForUpdate: (String) -> Unit = {},
    onDownloadUpdate: (GitHubReleaseInfo) -> Unit = {},
    onCancelUpdateDownload: () -> Unit = {},
    onScanLocalApks: () -> Unit = {},
    onPickApkFile: () -> Unit = {},
    onInstallApk: (String, String?) -> Unit = { _, _ -> },
    onOpenReleasePage: (String) -> Unit = {},
    onDismissUpdateStatus: () -> Unit = {}
) {
    val extendedColors = LocalExtendedColors.current
    var selectedTabIndex by remember { mutableIntStateOf(0) }
    val tabScrollState = rememberScrollState()
    LaunchedEffect(selectedTabIndex) {
        tabScrollState.scrollTo(0)
    }

    val categoryTabs = remember {
        listOf(
            "Appearance" to Icons.Rounded.Palette,
            "Audio & Play" to Icons.Rounded.Headphones,
            "Storage & Cache" to Icons.Rounded.Storage,
            "Backup & Restore" to Icons.Rounded.Save,
            "Updates" to Icons.Rounded.Download
        )
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.headlineSmall
                )
                Text(
                    text = "Organized by category for quick access",
                    style = MaterialTheme.typography.bodySmall,
                    color = extendedColors.mutedText
                )
            }
            Spacer(Modifier.height(8.dp))
            ScrollableTabRow(
                selectedTabIndex = selectedTabIndex,
                edgePadding = 16.dp,
                containerColor = Color.Transparent,
                divider = { HorizontalDivider(color = extendedColors.subtleBorder) }
            ) {
                categoryTabs.forEachIndexed { idx, (label, icon) ->
                    Tab(
                        selected = selectedTabIndex == idx,
                        onClick = { selectedTabIndex = idx },
                        modifier = Modifier.testTag("settings_tab_$idx"),
                        text = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(text = label, maxLines = 1)
                            }
                        }
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .heightIn(max = 520.dp)
                    .verticalScroll(tabScrollState)
                    .padding(horizontal = 20.dp, vertical = 14.dp)
            ) {
                when (selectedTabIndex) {
                    0 -> {
                        // Appearance Tab
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Theme", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "${ThemePreference.entries.size} curated dark & light palettes",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = extendedColors.mutedText
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = settings.themePreference.displayName,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            ThemePreference.entries.chunked(3).forEach { rowPrefs ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    rowPrefs.forEach { pref ->
                                        val isSelected = settings.themePreference == pref
                                        val cardTextColor = if (pref.isDark) Color(0xFFF6F7FB) else Color(0xFF14161B)
                                        val cardSubColor = if (pref.isDark) Color(0xFFB5BAC9) else Color(0xFF525866)
                                        val borderColor = if (isSelected) {
                                            pref.swatchPrimary
                                        } else {
                                            (if (pref.isDark) Color.White else Color.Black).copy(alpha = 0.14f)
                                        }
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 66.dp)
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(pref.swatchSurface)
                                                .border(
                                                    width = if (isSelected) 2.dp else 1.dp,
                                                    color = borderColor,
                                                    shape = RoundedCornerShape(14.dp)
                                                )
                                                .clickable { onThemeSelect(pref) }
                                                .testTag("settings_theme_${pref.name.lowercase()}")
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(6.dp)
                                                    .background(
                                                        Brush.horizontalGradient(
                                                            colors = listOf(
                                                                pref.swatchPrimary,
                                                                pref.swatchSecondary,
                                                                pref.swatchTertiary
                                                            )
                                                        )
                                                    )
                                            )
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 9.dp, vertical = 8.dp),
                                                verticalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                        Box(
                                                            modifier = Modifier
                                                                .size(10.dp)
                                                                .clip(CircleShape)
                                                                .background(pref.swatchPrimary)
                                                        )
                                                        Box(
                                                            modifier = Modifier
                                                                .size(10.dp)
                                                                .clip(CircleShape)
                                                                .background(pref.swatchSecondary)
                                                        )
                                                        Box(
                                                            modifier = Modifier
                                                                .size(10.dp)
                                                                .clip(CircleShape)
                                                                .background(pref.swatchTertiary)
                                                        )
                                                    }
                                                    if (isSelected) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.CheckCircle,
                                                            contentDescription = "${pref.displayName} selected",
                                                            tint = pref.swatchPrimary,
                                                            modifier = Modifier.size(15.dp)
                                                        )
                                                    }
                                                }
                                                Text(
                                                    text = pref.displayName,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                                    color = cardTextColor,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = when (pref) {
                                                        ThemePreference.SYSTEM -> "Auto"
                                                        else -> if (pref.isDark) "Dark" else "Light"
                                                    },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = cardSubColor,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                    repeat(3 - rowPrefs.size) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(16.dp))
                        HorizontalDivider(color = extendedColors.subtleBorder)
                        Spacer(Modifier.height(12.dp))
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
                        Text("Vinyl Turntable Theme", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Customize the rotating disc finish and accent glow",
                            style = MaterialTheme.typography.bodySmall,
                            color = extendedColors.mutedText
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState())
                        ) {
                            VinylTurntableTheme.entries.forEach { discTheme ->
                                FilterChip(
                                    selected = settings.vinylTurntableTheme.equals(discTheme.id, ignoreCase = true),
                                    onClick = { onVinylTurntableThemeSelect(discTheme.id) },
                                    label = { Text(discTheme.displayName) },
                                    modifier = Modifier.testTag("settings_turntable_${discTheme.id}")
                                )
                            }
                        }
                    }

                    1 -> {
                        // Audio & Play Tab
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
                        Text("Audio Tools", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = onOpenEqualizer,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("settings_open_equalizer")
                            ) {
                                Icon(Icons.Rounded.Equalizer, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (settings.equalizerEnabled) "EQ: ${settings.equalizerPreset}" else "Equalizer")
                            }
                            OutlinedButton(
                                onClick = onOpenSleepTimer,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("settings_open_sleep_timer")
                            ) {
                                Icon(Icons.Rounded.Bedtime, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (sleepTimerState.isActive) {
                                        val mins = (sleepTimerState.remainingSeconds / 60).coerceAtLeast(1)
                                        "Timer: ${mins}m"
                                    } else {
                                        "Sleep Timer"
                                    }
                                )
                            }
                        }

                        Spacer(Modifier.height(16.dp))
                        HorizontalDivider(color = extendedColors.subtleBorder)
                        Spacer(Modifier.height(12.dp))

                        SettingSwitchRow(
                            title = "Keep Screen Awake During Playback",
                            subtitle = "Prevent the phone display from turning off while playing video or audio",
                            checked = settings.keepScreenAwakeDuringPlayback,
                            onCheckedChange = onKeepScreenAwakeChange,
                            testTag = "settings_keep_screen_awake"
                        )

                        SettingSwitchRow(
                            title = "Background Playback",
                            subtitle = if (settings.backgroundPlaybackEnabled) {
                                "Keep audio and offline media playing after leaving the app or locking screen"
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

                        Spacer(Modifier.height(12.dp))
                        Text("Crossfade Transitions", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Smoothly fade volume between consecutive tracks in your playback queue",
                            style = MaterialTheme.typography.bodySmall,
                            color = extendedColors.mutedText
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(0, 2, 4, 6).forEach { seconds ->
                                FilterChip(
                                    selected = settings.crossfadeSeconds == seconds,
                                    onClick = { onCrossfadeSecondsSelect(seconds) },
                                    label = { Text(if (seconds == 0) "Off" else "${seconds}s") },
                                    modifier = Modifier.testTag("settings_crossfade_$seconds")
                                )
                            }
                        }
                    }

                    2 -> {
                        // Storage & Cache Tab
                        Text("Download Storage Destination", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Default device storage path for offline videos and extracted audio",
                            style = MaterialTheme.typography.bodySmall,
                            color = extendedColors.mutedText
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState())
                        ) {
                            StorageDestination.entries.forEach { dest ->
                                FilterChip(
                                    selected = settings.defaultStorageDestination == dest,
                                    onClick = { onDefaultStorageDestinationSelect(dest) },
                                    label = { Text(dest.label) },
                                    modifier = Modifier.testTag("settings_storage_${dest.id}")
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        val hasCustomFolder = !settings.customStorageTreeUri.isNullOrBlank()
                        val isCustomActive = settings.defaultStorageDestination == StorageDestination.CUSTOM_PICKER
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = if (isCustomActive && hasCustomFolder) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    width = if (isCustomActive && hasCustomFolder) 1.5.dp else 1.dp,
                                    color = if (isCustomActive && hasCustomFolder) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        extendedColors.subtleBorder
                                    },
                                    shape = MaterialTheme.shapes.medium
                                )
                                .testTag("settings_custom_storage_folder_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.FolderOpen,
                                        contentDescription = null,
                                        tint = if (isCustomActive && hasCustomFolder) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            extendedColors.mutedText
                                        },
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Default Custom Folder",
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                        Text(
                                            text = if (hasCustomFolder) {
                                                val name = settings.customStorageFolderLabel ?: "Selected folder"
                                                "$name (saves into /videos & /audio)"
                                            } else {
                                                "No custom folder selected yet"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (hasCustomFolder) {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            } else {
                                                extendedColors.mutedText
                                            },
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    FilledTonalButton(
                                        onClick = onPickCustomStorageFolder,
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("settings_pick_custom_storage_folder")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Folder,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = if (hasCustomFolder) "Change Folder" else "Choose Folder",
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                    if (hasCustomFolder) {
                                        TextButton(
                                            onClick = onClearCustomStorageFolder,
                                            modifier = Modifier
                                                .height(48.dp)
                                                .testTag("settings_clear_custom_storage_folder")
                                        ) {
                                            Text("Clear", maxLines = 1, softWrap = false)
                                        }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        SettingSwitchRow(
                            title = "Ask Storage Path Before Download",
                            subtitle = "Prompt to select destination folder whenever saving a cached clip",
                            checked = settings.askStorageLocationBeforeDownload,
                            onCheckedChange = onAskStorageLocationBeforeDownloadChange,
                            testTag = "settings_ask_storage_location"
                        )

                        Spacer(Modifier.height(12.dp))
                        HorizontalDivider(color = extendedColors.subtleBorder)
                        Spacer(Modifier.height(12.dp))

                        Text("Stream Cache Cap & Auto-Cleanup", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Control storage bounds for temporary stream buffering and auto-purge unpinned clips",
                            style = MaterialTheme.typography.bodySmall,
                            color = extendedColors.mutedText
                        )
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, extendedColors.subtleBorder, MaterialTheme.shapes.medium)
                                .testTag("settings_storage_summary_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "Occupied Space",
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                    Text(
                                        text = formatBytes(storageUsageBreakdown.totalUsedBytes),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Text(
                                    text = "Videos: ${formatBytes(storageUsageBreakdown.offlineVideosBytes)} • Audio: ${formatBytes(storageUsageBreakdown.offlineAudioBytes)} • Cache: ${formatBytes(storageUsageBreakdown.cacheBytes)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = extendedColors.mutedText
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))

                        Text("Maximum Cache Limit", style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.height(4.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState())
                        ) {
                            listOf(2, 5, 10, 15, 20).forEach { gb ->
                                FilterChip(
                                    selected = settings.maxCacheSizeGb == gb,
                                    onClick = { onMaxCacheSizeGbSelect(gb) },
                                    label = { Text(if (gb == 10) "10 GB (Default)" else "$gb GB") },
                                    modifier = Modifier.testTag("settings_cache_cap_${gb}gb")
                                )
                            }
                        }

                        Spacer(Modifier.height(8.dp))

                        Text("Auto-Cleanup Unpinned Streams", style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.height(4.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState())
                        ) {
                            listOf(
                                0 to "Off (Keep All)",
                                7 to "7 Days",
                                14 to "14 Days",
                                30 to "30 Days"
                            ).forEach { (days, label) ->
                                FilterChip(
                                    selected = settings.cacheAutoCleanupDays == days,
                                    onClick = { onCacheAutoCleanupDaysSelect(days) },
                                    label = { Text(label) },
                                    modifier = Modifier.testTag("settings_cache_cleanup_${days}d")
                                )
                            }
                        }

                        Spacer(Modifier.height(8.dp))

                        SettingSwitchRow(
                            title = "Remove from Cache After Saving",
                            subtitle = "Immediately delete temporary stream cache once a clip is safely stored offline in your library",
                            checked = settings.removeFromCacheAfterDownload,
                            onCheckedChange = onRemoveFromCacheAfterDownloadChange,
                            testTag = "settings_remove_from_cache_after_download"
                        )

                        SettingSwitchRow(
                            title = "Smart Storage Policy (>85% Full / Offline Copies)",
                            subtitle = "Automatically remove unpinned cache older than 30 days whenever storage exceeds 85% capacity, and clear cached copies already saved offline",
                            checked = settings.smartStoragePolicyEnabled,
                            onCheckedChange = onSmartStoragePolicyChange,
                            testTag = "settings_smart_storage_policy"
                        )

                        Spacer(Modifier.height(12.dp))
                        HorizontalDivider(color = extendedColors.subtleBorder)
                        Spacer(Modifier.height(12.dp))

                        Text("Device Storage Recovery", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Pick a custom device folder to scan and relink surviving media files after reinstalling (use Scan in Library for standard media folders).",
                            style = MaterialTheme.typography.bodySmall,
                            color = extendedColors.mutedText
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = onPickFolderToScan,
                            enabled = !isScanningFolders,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("settings_pick_folder_button")
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (isScanningFolders) "Scanning..." else "Pick Folder", maxLines = 1)
                        }
                    }

                    3 -> {
                        // Backup & Restore Tab
                        Text("Backup & Restore (Settings, Media & Playlists)", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Saves your settings, playlists, folders, and copies downloaded videos and audio into permanent OfflineVideoTube folders. Restoring loads those permanent files automatically without re-downloading them.",
                            style = MaterialTheme.typography.bodySmall,
                            color = extendedColors.mutedText
                        )
                        if (isBackupBusy) {
                            Spacer(Modifier.height(10.dp))
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            if (!backupStatusText.isNullOrBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = backupStatusText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onExportBackupToFile,
                                enabled = !isBackupBusy,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("settings_export_backup")
                            ) {
                                Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Save Backup File", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = onImportBackupFromFile,
                                enabled = !isBackupBusy,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("settings_import_backup")
                            ) {
                                Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Load Backup File", maxLines = 1)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = onExportBackupFolder,
                            enabled = !isBackupBusy,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("settings_export_backup_folder")
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save Backup + Media to Folder", maxLines = 1)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Tip: Choose a permanent folder (like Downloads or an SD card) for one-tap restore after reinstalling.",
                            style = MaterialTheme.typography.labelSmall,
                            color = extendedColors.mutedText
                        )
                    }

                    4 -> {
                        // Updates Tab (GitHub Releases + Internal Storage APK)
                        var repoInput by remember(githubUpdateRepo) { mutableStateOf(githubUpdateRepo) }

                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, extendedColors.subtleBorder, RoundedCornerShape(16.dp))
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text("Installed Version", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "v${installedVersionName.ifBlank { "1.2" }} • build $installedVersionCode",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                if (installedPackageName.isNotBlank()) {
                                    Text(
                                        text = installedPackageName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = extendedColors.mutedText,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                                Text(
                                    text = "Updates signed with the same key install in place and keep your data.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = extendedColors.mutedText
                                )
                            }
                        }

                        Spacer(Modifier.height(14.dp))

                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, extendedColors.subtleBorder, RoundedCornerShape(16.dp))
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Download,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text("GitHub Releases", style = MaterialTheme.typography.titleSmall)
                                }
                                Text(
                                    text = "Enter a public GitHub repository (owner/repo or URL) that publishes .apk files in Releases.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = extendedColors.mutedText
                                )
                                OutlinedTextField(
                                    value = repoInput,
                                    onValueChange = { repoInput = it },
                                    singleLine = true,
                                    label = { Text("GitHub Repository") },
                                    placeholder = { Text("owner/repo") },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("updates_repo_input")
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { onSaveGithubRepo(repoInput) },
                                        modifier = Modifier
                                            .weight(0.9f)
                                            .height(48.dp)
                                            .testTag("updates_save_repo_button")
                                    ) {
                                        Text("Save", maxLines = 1)
                                    }
                                    Button(
                                        onClick = { onCheckForUpdate(repoInput) },
                                        enabled = appUpdateState !is AppUpdateState.Checking &&
                                            appUpdateState !is AppUpdateState.Downloading,
                                        modifier = Modifier
                                            .weight(1.4f)
                                            .height(48.dp)
                                            .testTag("updates_check_github_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text("Check Updates", maxLines = 1)
                                    }
                                }

                                when (val state = appUpdateState) {
                                    AppUpdateState.Idle -> Unit
                                    AppUpdateState.Checking -> {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            modifier = Modifier.padding(top = 4.dp)
                                        ) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                strokeWidth = 2.dp
                                            )
                                            Text(
                                                text = "Checking latest GitHub release...",
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        }
                                    }

                                    is AppUpdateState.UpToDate -> {
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("updates_status_uptodate")
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(12.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.CheckCircle,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Text(
                                                    text = "Up to date (v${state.currentVersion}${state.checkedTag?.let { " • latest $it" }.orEmpty()})",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                        }
                                    }

                                    is AppUpdateState.UpdateAvailable -> {
                                        val release = state.release
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("updates_status_available")
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(12.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Text(
                                                    text = "Update Available: ${release.tagName}",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                                )
                                                Text(
                                                    text = "${release.apkName} • ${formatBytes(release.apkSizeBytes)}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                                                )
                                                if (release.releaseNotes.isNotBlank()) {
                                                    Text(
                                                        text = release.releaseNotes.take(400),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                        maxLines = 6,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Button(
                                                        onClick = { onDownloadUpdate(release) },
                                                        modifier = Modifier
                                                            .weight(1.2f)
                                                            .height(48.dp)
                                                            .testTag("updates_download_apk_button")
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.Download,
                                                            contentDescription = null,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                        Spacer(Modifier.width(6.dp))
                                                        Text("Download APK", maxLines = 1)
                                                    }
                                                    if (release.htmlUrl.isNotBlank()) {
                                                        OutlinedButton(
                                                            onClick = { onOpenReleasePage(release.htmlUrl) },
                                                            modifier = Modifier
                                                                .weight(0.9f)
                                                                .height(48.dp)
                                                                .testTag("updates_open_release_button")
                                                        ) {
                                                            Text("Release", maxLines = 1)
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    is AppUpdateState.Downloading -> {
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = MaterialTheme.colorScheme.surface,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("updates_status_downloading")
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(12.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Text(
                                                    text = "Downloading ${state.fileName}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                if (state.totalBytes > 0L) {
                                                    LinearProgressIndicator(
                                                        progress = { (state.progressPercent / 100f).coerceIn(0f, 1f) },
                                                        modifier = Modifier.fillMaxWidth()
                                                    )
                                                    Text(
                                                        text = "${state.progressPercent}% • ${formatBytes(state.downloadedBytes)} / ${formatBytes(state.totalBytes)}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = extendedColors.mutedText
                                                    )
                                                } else {
                                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                                    Text(
                                                        text = formatBytes(state.downloadedBytes),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = extendedColors.mutedText
                                                    )
                                                }
                                                OutlinedButton(
                                                    onClick = onCancelUpdateDownload,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(48.dp)
                                                        .testTag("updates_cancel_download_button")
                                                ) {
                                                    Text("Cancel Download")
                                                }
                                            }
                                        }
                                    }

                                    is AppUpdateState.ReadyToInstall -> {
                                        val info = state.inspection
                                        val hasSignerMismatch = info.signatureMatchesInstalled == false
                                        val hasPkgMismatch = !info.matchesAppPackage
                                        val showWarning = hasSignerMismatch || hasPkgMismatch || state.digestVerified == false
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = if (showWarning) {
                                                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
                                            } else {
                                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                                            },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("updates_status_ready")
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(12.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Text(
                                                    text = "Ready: ${info.fileName}",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = buildString {
                                                        append("v${info.versionName ?: "?"} (build ${info.versionCode})")
                                                        append(" • ${formatBytes(info.fileSizeBytes)}")
                                                        when (state.digestVerified) {
                                                            true -> append(" • SHA-256 verified")
                                                            false -> append(" • SHA-256 mismatch!")
                                                            null -> Unit
                                                        }
                                                    },
                                                    style = MaterialTheme.typography.labelSmall
                                                )
                                                when {
                                                    hasPkgMismatch -> Text(
                                                        text = "Warning: Package ID (${info.packageName}) does not match this app.",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.error
                                                    )
                                                    hasSignerMismatch -> Text(
                                                        text = "Warning: Signing key differs from the installed app. Back up your library first before replacing it.",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onErrorContainer
                                                    )
                                                    info.signatureMatchesInstalled == true -> Text(
                                                        text = "Signing key matches — safe to update in place without uninstalling.",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                                    )
                                                }
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Button(
                                                        onClick = { onInstallApk(info.filePath, state.releaseUrl) },
                                                        modifier = Modifier
                                                            .weight(1.3f)
                                                            .height(48.dp)
                                                            .testTag("updates_install_ready_button")
                                                    ) {
                                                        Text("Open APK to Install", maxLines = 1)
                                                    }
                                                    if (hasSignerMismatch) {
                                                        OutlinedButton(
                                                            onClick = { selectedTabIndex = 3 },
                                                            modifier = Modifier
                                                                .weight(0.9f)
                                                                .height(48.dp)
                                                                .testTag("updates_go_to_backup_button")
                                                        ) {
                                                            Text("Backup", maxLines = 1)
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    is AppUpdateState.Error -> {
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("updates_status_error")
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(12.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Text(
                                                    text = state.message,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onErrorContainer
                                                )
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    if (!state.releaseUrl.isNullOrBlank()) {
                                                        OutlinedButton(
                                                            onClick = { onOpenReleasePage(state.releaseUrl) },
                                                            modifier = Modifier
                                                                .weight(1f)
                                                                .height(48.dp)
                                                        ) {
                                                            Text("Open Releases", maxLines = 1)
                                                        }
                                                    }
                                                    TextButton(
                                                        onClick = onDismissUpdateStatus,
                                                        modifier = Modifier.height(48.dp)
                                                    ) {
                                                        Text("Dismiss")
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(14.dp))

                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, extendedColors.subtleBorder, RoundedCornerShape(16.dp))
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.FolderOpen,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text("Internal Storage APK", style = MaterialTheme.typography.titleSmall)
                                }
                                Text(
                                    text = "Scan Downloads/OfflineVideoTube or pick any downloaded .apk file to inspect its version and signing key before installing.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = extendedColors.mutedText
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = onScanLocalApks,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("updates_scan_local_apks_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Search,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text("Scan APKs", maxLines = 1)
                                    }
                                    FilledTonalButton(
                                        onClick = onPickApkFile,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("updates_pick_apk_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.UploadFile,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text("Pick APK", maxLines = 1)
                                    }
                                }

                                if (localApkUpdates.isNotEmpty()) {
                                    HorizontalDivider(color = extendedColors.subtleBorder)
                                    localApkUpdates.forEach { apk ->
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .border(1.dp, extendedColors.subtleBorder, RoundedCornerShape(12.dp))
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(12.dp),
                                                verticalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = apk.fileName,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "v${apk.versionName ?: "?"} (build ${apk.versionCode}) • ${formatBytes(apk.fileSizeBytes)} • ${apk.sourceLabel}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = extendedColors.mutedText,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                val statusLine = when {
                                                    !apk.matchesAppPackage -> "Different package ID"
                                                    apk.signatureMatchesInstalled == false -> "Signing key differs — backup recommended"
                                                    apk.isNewerThanInstalled -> "Newer version • same signing key"
                                                    apk.isSameVersionAsInstalled -> "Same version as installed"
                                                    else -> "Ready to inspect/install"
                                                }
                                                Text(
                                                    text = statusLine,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (!apk.matchesAppPackage || apk.signatureMatchesInstalled == false) {
                                                        MaterialTheme.colorScheme.error
                                                    } else {
                                                        MaterialTheme.colorScheme.primary
                                                    }
                                                )
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Button(
                                                        onClick = { onInstallApk(apk.filePath, null) },
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .height(48.dp)
                                                    ) {
                                                        Text("Install APK", maxLines = 1)
                                                    }
                                                    if (apk.signatureMatchesInstalled == false) {
                                                        OutlinedButton(
                                                            onClick = { selectedTabIndex = 3 },
                                                            modifier = Modifier.height(48.dp)
                                                        ) {
                                                            Text("Backup", maxLines = 1)
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SleepTimerSheet(
    sleepTimerState: SleepTimerState,
    fadeOutEnabled: Boolean,
    onFadeOutChange: (Boolean) -> Unit,
    onStartTimer: (Int) -> Unit,
    onCancelTimer: () -> Unit,
    onDismiss: () -> Unit
) {
    val extendedColors = LocalExtendedColors.current

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp)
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
                            imageVector = Icons.Rounded.Bedtime,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Sleep Timer",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = if (sleepTimerState.isActive) {
                            val mins = sleepTimerState.remainingSeconds / 60
                            val secs = sleepTimerState.remainingSeconds % 60
                            String.format("Pausing playback in %02d:%02d", mins, secs)
                        } else {
                            "Automatically pause playback after a set duration"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (sleepTimerState.isActive) MaterialTheme.colorScheme.primary else extendedColors.mutedText
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            Text("Quick Duration", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))

            val presets = listOf(10, 15, 30, 45, 60, 90)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                presets.chunked(3).forEach { rowMins ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowMins.forEach { mins ->
                            val selected = sleepTimerState.isActive && sleepTimerState.durationMinutes == mins
                            FilledTonalButton(
                                onClick = {
                                    onStartTimer(mins)
                                    onDismiss()
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("sleep_timer_preset_$mins")
                            ) {
                                Text(
                                    text = "$mins min",
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            SettingSwitchRow(
                title = "Gentle Volume Fade-Out",
                subtitle = "Smoothly fade audio volume down over the final 10 seconds",
                checked = fadeOutEnabled,
                onCheckedChange = onFadeOutChange,
                testTag = "sleep_timer_fade_out_switch"
            )

            if (sleepTimerState.isActive) {
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = {
                        onCancelTimer()
                        onDismiss()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("sleep_timer_cancel_button")
                ) {
                    Text("Cancel Active Sleep Timer", color = MaterialTheme.colorScheme.error)
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EqualizerSheet(
    settings: UserSettings,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectPreset: (String) -> Unit,
    onBandChange: (bandIndex: Int, levelDb: Int) -> Unit,
    onBassBoostChange: (Int) -> Unit,
    onVirtualizerChange: (Int) -> Unit,
    onToggleLoudnessNormalization: (Boolean) -> Unit = {},
    onDismiss: () -> Unit
) {
    val extendedColors = LocalExtendedColors.current
    val bandLabels = listOf("60Hz", "230Hz", "910Hz", "3.6kHz", "14kHz")

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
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
                                imageVector = Icons.Rounded.Equalizer,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    Column {
                        Text(
                            text = "5-Band Equalizer",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = if (settings.equalizerEnabled) "Active • ${settings.equalizerPreset}" else "Bypassed (Flat)",
                            style = MaterialTheme.typography.bodySmall,
                            color = extendedColors.mutedText
                        )
                    }
                }
                Switch(
                    checked = settings.equalizerEnabled,
                    onCheckedChange = onToggleEnabled,
                    modifier = Modifier.testTag("equalizer_enabled_switch")
                )
            }

            Spacer(Modifier.height(14.dp))
            Text("Sound Presets", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                EqualizerPresets.PRESETS.forEach { preset ->
                    FilterChip(
                        selected = settings.equalizerPreset.equals(preset.name, ignoreCase = true),
                        onClick = { onSelectPreset(preset.name) },
                        label = { Text(preset.name) },
                        modifier = Modifier.testTag("eq_preset_${preset.name.lowercase().replace(' ', '_')}")
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            Text("Frequency Bands (-12 dB to +12 dB)", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            bandLabels.forEachIndexed { idx, freqLabel ->
                val bandValue = settings.equalizerBands.getOrElse(idx) { 0 }.coerceIn(-12, 12)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = freqLabel,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.width(56.dp)
                    )
                    Slider(
                        value = bandValue.toFloat(),
                        onValueChange = { onBandChange(idx, it.roundToInt()) },
                        valueRange = -12f..12f,
                        enabled = settings.equalizerEnabled,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("eq_band_slider_$idx")
                    )
                    Text(
                        text = if (bandValue > 0) "+${bandValue}dB" else "${bandValue}dB",
                        style = MaterialTheme.typography.labelSmall,
                        color = extendedColors.mutedText,
                        modifier = Modifier.width(46.dp)
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = extendedColors.subtleBorder)
            Spacer(Modifier.height(12.dp))

            Text("Bass Boost (${(settings.bassBoostStrength / 10)}%)", style = MaterialTheme.typography.titleSmall)
            Slider(
                value = settings.bassBoostStrength.toFloat(),
                onValueChange = { onBassBoostChange(it.roundToInt()) },
                valueRange = 0f..1000f,
                enabled = settings.equalizerEnabled,
                modifier = Modifier.testTag("eq_bass_boost_slider")
            )

            Spacer(Modifier.height(6.dp))
            Text("3D Surround Virtualizer (${(settings.virtualizerStrength / 10)}%)", style = MaterialTheme.typography.titleSmall)
            Slider(
                value = settings.virtualizerStrength.toFloat(),
                onValueChange = { onVirtualizerChange(it.roundToInt()) },
                valueRange = 0f..1000f,
                enabled = settings.equalizerEnabled,
                modifier = Modifier.testTag("eq_virtualizer_slider")
            )

            Spacer(Modifier.height(10.dp))
            SettingSwitchRow(
                title = "Loudness Normalization",
                subtitle = "Boost quiet tracks and even out playback volume across clips",
                checked = settings.loudnessNormalizationEnabled,
                onCheckedChange = onToggleLoudnessNormalization,
                testTag = "eq_loudness_norm_switch"
            )

            Spacer(Modifier.height(20.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StorageLocationSheet(
    clip: YouTubeFeedClip,
    defaultDestination: StorageDestination,
    customFolderLabel: String? = null,
    onDismiss: () -> Unit,
    onConfirm: (destination: StorageDestination, rememberChoice: Boolean) -> Unit
) {
    val extendedColors = LocalExtendedColors.current
    var selectedDestination by remember { mutableStateOf(defaultDestination) }
    var rememberChoice by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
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
                            imageVector = Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Choose Storage Destination",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = clip.title,
                        style = MaterialTheme.typography.bodySmall,
                        color = extendedColors.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            Text(
                text = "Select where to download and store this media file on your device:",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(12.dp))

            StorageDestination.entries.forEach { destination ->
                val isSelected = selectedDestination == destination
                Surface(
                    onClick = { selectedDestination = destination },
                    shape = RoundedCornerShape(14.dp),
                    color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f) else MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .border(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else extendedColors.subtleBorder,
                            shape = RoundedCornerShape(14.dp)
                        )
                        .testTag("storage_dest_option_${destination.id}")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = isSelected,
                            onClick = { selectedDestination = destination }
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = destination.label,
                                style = MaterialTheme.typography.titleSmall,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = if (destination == StorageDestination.CUSTOM_PICKER && !customFolderLabel.isNullOrBlank()) {
                                    "Save directly to $customFolderLabel (videos/ & audio/)"
                                } else {
                                    destination.subtitle
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = extendedColors.mutedText
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { rememberChoice = !rememberChoice }
                    .padding(vertical = 4.dp)
            ) {
                Checkbox(
                    checked = rememberChoice,
                    onCheckedChange = { rememberChoice = it },
                    modifier = Modifier.testTag("remember_storage_choice_checkbox")
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Always use this destination (don't ask again)",
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("storage_dest_cancel_button")
                ) {
                    Text("Cancel")
                }
                Button(
                    onClick = { onConfirm(selectedDestination, rememberChoice) },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("storage_dest_confirm_button")
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save Media")
                }
            }
            Spacer(Modifier.height(20.dp))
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

                    override fun onRenderProcessGone(
                        view: WebView?,
                        detail: android.webkit.RenderProcessGoneDetail?
                    ): Boolean {
                        isLoadingPage = false
                        runCatching {
                            (view?.parent as? ViewGroup)?.removeView(view)
                            view?.destroy()
                        }
                        return true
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
    onCacheAudioOnly: () -> Unit,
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
                        text = "Paste a YouTube Music, YouTube, Vimeo, Dailymotion, Streamable, Archive.org, or direct audio/video link",
                        style = MaterialTheme.typography.bodySmall,
                        color = extendedColors.mutedText
                    )
                }
            }

            OutlinedTextField(
                value = state.urlInput,
                onValueChange = onUrlChange,
                label = { Text("Clip or YouTube Music URL") },
                placeholder = { Text("https://music.youtube.com/watch?v=... or https://...") },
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

            Button(
                onClick = onLoadPreview,
                enabled = state.urlInput.isNotBlank() && !state.isResolving,
                modifier = Modifier
                    .fillMaxWidth()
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
                                            "Web player + audio cache ready"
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
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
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
                        onClick = onCacheAudioOnly,
                        enabled = actionsEnabled,
                        modifier = Modifier
                            .weight(1.2f)
                            .height(48.dp)
                            .testTag("external_url_cache_audio_button")
                    ) {
                        Icon(Icons.Rounded.Headphones, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Cache Audio", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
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
                        Text("Cache Full", maxLines = 1, overflow = TextOverflow.Ellipsis)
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
            }

            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
fun MoveTrackPositionDialog(
    trackTitle: String,
    currentPositionOneBased: Int,
    totalCount: Int,
    onDismiss: () -> Unit,
    onConfirmPosition: (Int) -> Unit
) {
    var positionInput by remember(currentPositionOneBased) {
        mutableStateOf(currentPositionOneBased.toString())
    }
    val parsed = positionInput.trim().toIntOrNull()
    val validPosition = parsed != null && parsed in 1..totalCount

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Move to Position") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = trackTitle,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Currently #$currentPositionOneBased of $totalCount. Enter a number from 1 to $totalCount:",
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalExtendedColors.current.mutedText
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            val next = ((parsed ?: currentPositionOneBased) - 1).coerceIn(1, totalCount)
                            positionInput = next.toString()
                        },
                        enabled = (parsed ?: currentPositionOneBased) > 1
                    ) {
                        Text("-")
                    }
                    OutlinedTextField(
                        value = positionInput,
                        onValueChange = { raw ->
                            positionInput = raw.filter { it.isDigit() }.take(4)
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        label = { Text("Position #") },
                        isError = positionInput.isNotBlank() && !validPosition,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("move_track_position_input")
                    )
                    OutlinedButton(
                        onClick = {
                            val next = ((parsed ?: currentPositionOneBased) + 1).coerceIn(1, totalCount)
                            positionInput = next.toString()
                        },
                        enabled = (parsed ?: currentPositionOneBased) < totalCount
                    ) {
                        Text("+")
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = parsed == 1,
                        onClick = { positionInput = "1" },
                        label = { Text("Top (#1)") },
                        modifier = Modifier.testTag("move_track_top_chip")
                    )
                    FilterChip(
                        selected = parsed == totalCount,
                        onClick = { positionInput = totalCount.toString() },
                        label = { Text("Bottom (#$totalCount)") },
                        modifier = Modifier.testTag("move_track_bottom_chip")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val target = parsed?.coerceIn(1, totalCount) ?: currentPositionOneBased
                    onConfirmPosition(target)
                },
                enabled = validPosition,
                modifier = Modifier.testTag("move_track_confirm_button")
            ) {
                Text("Move")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueSheet(
    playerState: OfflinePlayerState,
    onJumpToTrack: (Int) -> Unit,
    onMoveQueueItem: (fromIndex: Int, toIndex: Int) -> Unit,
    onRemoveFromQueue: (Int) -> Unit,
    onToggleShuffle: () -> Unit,
    onToggleRepeat: () -> Unit,
    onDismiss: () -> Unit
) {
    val extendedColors = LocalExtendedColors.current

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Up Next Queue",
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        text = buildString {
                            append("${playerState.queue.size} track${if (playerState.queue.size == 1) "" else "s"}")
                            if (!playerState.playlistTitle.isNullOrBlank()) {
                                append(" • ${playerState.playlistTitle}")
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = extendedColors.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = playerState.isShuffleEnabled,
                        onClick = onToggleShuffle,
                        leadingIcon = {
                            Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = { Text("Shuffle") },
                        modifier = Modifier.testTag("queue_sheet_shuffle")
                    )
                    FilterChip(
                        selected = playerState.repeatAll,
                        onClick = onToggleRepeat,
                        leadingIcon = {
                            Icon(Icons.Rounded.Repeat, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = { Text("Repeat") },
                        modifier = Modifier.testTag("queue_sheet_repeat")
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            if (playerState.queue.isEmpty()) {
                Text(
                    text = "Your playback queue is empty. Play a clip or tap Add to Queue from your Library.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = extendedColors.mutedText,
                    modifier = Modifier.padding(vertical = 24.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp)
                        .testTag("queue_sheet_list"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(
                        items = playerState.queue,
                        key = { idx, item -> "${idx}_${item.id}" }
                    ) { index, item ->
                        val isCurrent = index == playerState.currentIndex
                        Surface(
                            onClick = { onJumpToTrack(index) },
                            shape = RoundedCornerShape(14.dp),
                            color = if (isCurrent) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    width = if (isCurrent) 1.5.dp else 1.dp,
                                    color = if (isCurrent) MaterialTheme.colorScheme.primary else extendedColors.subtleBorder,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .testTag("queue_item_${index}_${item.id}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (isCurrent) {
                                    Icon(
                                        imageVector = Icons.Rounded.GraphicEq,
                                        contentDescription = "Now playing",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                } else {
                                    Text(
                                        text = "${index + 1}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = extendedColors.mutedText,
                                        modifier = Modifier.width(20.dp)
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = buildString {
                                            append(item.channelName)
                                            if (item.durationSeconds > 0L) {
                                                append(" • ${formatDurationSeconds(item.durationSeconds)}")
                                            }
                                            if (item.isOfflineVideoAvailable) append(" • MP4")
                                            else if (item.isOfflineAudioAvailable) append(" • MP3")
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = extendedColors.mutedText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (playerState.queue.size > 1) {
                                    IconButton(
                                        onClick = { onMoveQueueItem(index, index - 1) },
                                        enabled = index > 0,
                                        modifier = Modifier
                                            .size(36.dp)
                                            .testTag("queue_move_up_$index")
                                    ) {
                                        Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Move up")
                                    }
                                    IconButton(
                                        onClick = { onMoveQueueItem(index, index + 1) },
                                        enabled = index < playerState.queue.lastIndex,
                                        modifier = Modifier
                                            .size(36.dp)
                                            .testTag("queue_move_down_$index")
                                    ) {
                                        Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Move down")
                                    }
                                }
                                IconButton(
                                    onClick = { onRemoveFromQueue(index) },
                                    modifier = Modifier
                                        .size(36.dp)
                                        .testTag("queue_remove_$index")
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Remove from queue")
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
fun EditId3TagsDialog(
    initialTitle: String,
    initialArtist: String,
    initialAlbum: String = "Offline Video Tube",
    isSaving: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (title: String, artist: String, album: String) -> Unit
) {
    var title by remember(initialTitle) { mutableStateOf(initialTitle) }
    var artist by remember(initialArtist) { mutableStateOf(initialArtist) }
    var album by remember(initialAlbum) { mutableStateOf(initialAlbum) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit MP3 ID3 Tags") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Updates embedded ID3v2.3 & ID3v1 Title, Artist, and Album metadata directly inside the MP3 file.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Track Title (TIT2)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("id3_dialog_title_input")
                )
                OutlinedTextField(
                    value = artist,
                    onValueChange = { artist = it },
                    label = { Text("Artist (TPE1)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("id3_dialog_artist_input")
                )
                OutlinedTextField(
                    value = album,
                    onValueChange = { album = it },
                    label = { Text("Album (TALB)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("id3_dialog_album_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(title.trim(), artist.trim(), album.trim()) },
                enabled = title.isNotBlank() && !isSaving,
                modifier = Modifier.testTag("id3_dialog_save_button")
            ) {
                Text(if (isSaving) "Saving..." else "Save Tags")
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
fun CacheDownloadDiagnosticsDialog(
    entries: List<CacheDownloadDiagnosticEntry>,
    appErrors: List<AppErrorLogEntry> = emptyList(),
    environmentHeader: String = "",
    focusedClipId: String? = null,
    onRepeatDownload: (String) -> Unit,
    onSaveFromCache: (String) -> Unit,
    onClearLog: () -> Unit,
    onClearAppErrors: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboardManager = remember(context) {
        context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    }
    val extendedColors = LocalExtendedColors.current
    val counts = remember(entries) { buildDiagnosticSummaryCounts(entries) }
    val crashCount = remember(appErrors) { appErrors.count { it.category == AppErrorCategory.CRASH } }
    var selectedTab by remember {
        mutableIntStateOf(if (entries.isEmpty() && appErrors.isNotEmpty()) 1 else 0)
    }
    var copiedAll by remember { mutableStateOf(false) }
    LaunchedEffect(copiedAll) {
        if (copiedAll) {
            delay(1800L)
            copiedAll = false
        }
    }
    val orderedEntries = remember(entries, focusedClipId) {
        if (focusedClipId.isNullOrBlank()) {
            entries
        } else {
            val focused = entries.filter { it.clipId == focusedClipId }
            val others = entries.filterNot { it.clipId == focusedClipId }
            focused + others
        }
    }
    val hasAnyLogs = entries.isNotEmpty() || appErrors.isNotEmpty()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .heightIn(max = 720.dp)
                .padding(vertical = 16.dp)
                .testTag("cache_download_diagnostics_dialog"),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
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
                                    imageVector = Icons.Outlined.Info,
                                    contentDescription = "Diagnostics and error logs",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Diagnostics & Error Logs",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Downloads, crashes, playback & export stack traces",
                                style = MaterialTheme.typography.bodySmall,
                                color = extendedColors.mutedText
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("diagnostics_close_icon")
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close diagnostics")
                    }
                }

                // Tab Switcher: Downloads vs App Errors & Crashes
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        label = { Text("Downloads (${entries.size})") },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("diagnostics_tab_downloads")
                    )
                    FilterChip(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        label = {
                            val crashTag = if (crashCount > 0) " • $crashCount crash" else ""
                            Text("App Errors (${appErrors.size})$crashTag")
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("diagnostics_tab_app_errors")
                    )
                }

                if (selectedTab == 0) {
                    // Summary Pills
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DiagnosticCountBadge(
                            label = "${counts.successCount} Saved",
                            color = extendedColors.offlineReady
                        )
                        DiagnosticCountBadge(
                            label = "${counts.cachedOnlyCount} Cached Only",
                            color = MaterialTheme.colorScheme.primary
                        )
                        DiagnosticCountBadge(
                            label = "${counts.failedCount} Failed",
                            color = MaterialTheme.colorScheme.error
                        )
                        if (counts.activeCount > 0) {
                            DiagnosticCountBadge(
                                label = "${counts.activeCount} Active",
                                color = extendedColors.scheduledAmber
                            )
                        }
                    }

                    if (orderedEntries.isEmpty()) {
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, extendedColors.subtleBorder, MaterialTheme.shapes.large)
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Info,
                                    contentDescription = null,
                                    tint = extendedColors.mutedText,
                                    modifier = Modifier.size(32.dp)
                                )
                                Text(
                                    text = "No cache or download events yet",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Watch, cache, or download any video to inspect whether stream caching and offline saving succeeded or view & copy full error diagnostics.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = extendedColors.mutedText
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false)
                                .heightIn(max = 420.dp)
                                .testTag("diagnostics_entries_list"),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(orderedEntries, key = { it.clipId }) { entry ->
                                DiagnosticEntryCard(
                                    entry = entry,
                                    environmentHeader = environmentHeader,
                                    isFocused = focusedClipId != null && entry.clipId == focusedClipId,
                                    clipboardManager = clipboardManager,
                                    onRepeatDownload = { onRepeatDownload(entry.clipId) },
                                    onSaveFromCache = { onSaveFromCache(entry.clipId) }
                                )
                            }
                        }
                    }
                } else {
                    if (appErrors.isEmpty()) {
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, extendedColors.subtleBorder, MaterialTheme.shapes.large)
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = extendedColors.offlineReady,
                                    modifier = Modifier.size(32.dp)
                                )
                                Text(
                                    text = "No app errors or crashes logged",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Uncaught crashes, playback errors, MP3 extraction, muxing, backup, and download failures are saved here across app restarts (last 50).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = extendedColors.mutedText
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false)
                                .heightIn(max = 440.dp)
                                .testTag("diagnostics_app_errors_list"),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(appErrors, key = { it.id }) { err ->
                                AppErrorLogCard(
                                    entry = err,
                                    environmentHeader = environmentHeader,
                                    clipboardManager = clipboardManager
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val canClear = if (selectedTab == 0) entries.isNotEmpty() else appErrors.isNotEmpty()
                    TextButton(
                        onClick = {
                            if (selectedTab == 0) onClearLog() else onClearAppErrors()
                        },
                        enabled = canClear,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("diagnostics_clear_button")
                    ) {
                        Text("Clear")
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = {
                                val report = if (entries.isNotEmpty() && appErrors.isNotEmpty()) {
                                    formatCombinedDiagnosticsReport(orderedEntries, appErrors, environmentHeader)
                                } else if (selectedTab == 1 && appErrors.isNotEmpty()) {
                                    formatAllAppErrorsReport(appErrors, environmentHeader)
                                } else if (orderedEntries.isNotEmpty()) {
                                    formatAllDiagnosticsReport(orderedEntries, environmentHeader)
                                } else {
                                    formatAllAppErrorsReport(appErrors, environmentHeader)
                                }
                                clipboardManager.setPrimaryClip(
                                    ClipData.newPlainText("OfflineVideoTube Diagnostics", report)
                                )
                                copiedAll = true
                            },
                            enabled = hasAnyLogs,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("diagnostics_copy_all_button")
                        ) {
                            Icon(
                                imageVector = if (copiedAll) Icons.Rounded.CheckCircle else Icons.Rounded.ContentCopy,
                                contentDescription = "Copy all diagnostics and error logs",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (copiedAll) "Copied!" else "Copy All")
                        }
                        Button(
                            onClick = onDismiss,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("diagnostics_close_button")
                        ) {
                            Text("Close")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticCountBadge(
    label: String,
    color: Color
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = color.copy(alpha = 0.14f)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = color,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
}

@Composable
private fun DiagnosticEntryCard(
    entry: CacheDownloadDiagnosticEntry,
    environmentHeader: String,
    isFocused: Boolean,
    clipboardManager: ClipboardManager,
    onRepeatDownload: () -> Unit,
    onSaveFromCache: () -> Unit
) {
    val extendedColors = LocalExtendedColors.current
    var showTrace by remember(entry.clipId, entry.attemptDetails) { mutableStateOf(false) }
    var showStackTrace by remember(entry.clipId, entry.stackTrace) { mutableStateOf(false) }
    var copiedEntry by remember(entry.clipId) { mutableStateOf(false) }
    LaunchedEffect(copiedEntry) {
        if (copiedEntry) {
            delay(1800L)
            copiedEntry = false
        }
    }

    val stageColor = when (entry.stage) {
        CacheDownloadStage.SUCCESS -> extendedColors.offlineReady
        CacheDownloadStage.CACHED_ONLY -> MaterialTheme.colorScheme.primary
        CacheDownloadStage.IN_PROGRESS -> extendedColors.scheduledAmber
        CacheDownloadStage.FAILED -> MaterialTheme.colorScheme.error
    }
    val stageIcon = when (entry.stage) {
        CacheDownloadStage.SUCCESS -> Icons.Rounded.CheckCircle
        CacheDownloadStage.CACHED_ONLY -> Icons.Rounded.Cached
        CacheDownloadStage.IN_PROGRESS -> Icons.Rounded.Refresh
        CacheDownloadStage.FAILED -> Icons.Rounded.ErrorOutline
    }
    val stageLabel = when (entry.stage) {
        CacheDownloadStage.SUCCESS -> "SUCCESS"
        CacheDownloadStage.CACHED_ONLY -> "CACHED"
        CacheDownloadStage.IN_PROGRESS -> "ACTIVE"
        CacheDownloadStage.FAILED -> "FAILED"
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (isFocused) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (isFocused || entry.stage == CacheDownloadStage.FAILED) 1.5.dp else 1.dp,
                color = if (isFocused) {
                    MaterialTheme.colorScheme.primary
                } else if (entry.stage == CacheDownloadStage.FAILED) {
                    MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
                } else {
                    extendedColors.subtleBorder
                },
                shape = MaterialTheme.shapes.medium
            )
            .testTag("diagnostic_card_${entry.clipId}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = stageIcon,
                        contentDescription = stageLabel,
                        tint = stageColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = entry.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = stageColor.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = stageLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = stageColor,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    val ts = formatDiagnosticTimestamp(entry.timestampMs)
                    if (ts.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = ts,
                            style = MaterialTheme.typography.labelSmall,
                            color = extendedColors.mutedText
                        )
                    }
                }
            }

            if (!entry.sourceLabel.isNullOrBlank()) {
                Text(
                    text = "Source: ${entry.sourceLabel}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Text(
                text = formatCacheStatusLine(entry),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = formatDownloadStatusLine(entry),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )

            if (!entry.streamDebugSummary.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = entry.streamDebugSummary,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = extendedColors.mutedText,
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    )
                }
            }

            if (!entry.errorMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Error: ${entry.errorMessage}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.testTag("diagnostic_error_${entry.clipId}")
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (!entry.attemptDetails.isNullOrBlank()) {
                                TextButton(
                                    onClick = { showTrace = !showTrace },
                                    modifier = Modifier.testTag("diagnostic_toggle_trace_${entry.clipId}")
                                ) {
                                    Text(if (showTrace) "Hide Trace" else "Show Trace")
                                }
                            }
                            if (!entry.stackTrace.isNullOrBlank()) {
                                TextButton(
                                    onClick = { showStackTrace = !showStackTrace },
                                    modifier = Modifier.testTag("diagnostic_toggle_stack_${entry.clipId}")
                                ) {
                                    Text(if (showStackTrace) "Hide Stack Trace" else "Show Stack Trace")
                                }
                            }
                        }
                        if (showTrace && !entry.attemptDetails.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = Color.Black.copy(alpha = 0.12f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = entry.attemptDetails,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier
                                        .horizontalScroll(rememberScrollState())
                                        .padding(8.dp)
                                        .testTag("diagnostic_trace_body_${entry.clipId}")
                                )
                            }
                        }
                        if (showStackTrace && !entry.stackTrace.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = Color.Black.copy(alpha = 0.16f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = entry.stackTrace,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier
                                        .horizontalScroll(rememberScrollState())
                                        .padding(8.dp)
                                        .testTag("diagnostic_stack_body_${entry.clipId}")
                                )
                            }
                        }
                    }
                }
            } else if (!entry.attemptDetails.isNullOrBlank()) {
                TextButton(
                    onClick = { showTrace = !showTrace },
                    modifier = Modifier.testTag("diagnostic_toggle_trace_${entry.clipId}")
                ) {
                    Text(if (showTrace) "Hide Resolution Trace" else "Show Resolution Trace")
                }
                if (showTrace) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = entry.attemptDetails,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = extendedColors.mutedText,
                            modifier = Modifier
                                .horizontalScroll(rememberScrollState())
                                .padding(8.dp)
                                .testTag("diagnostic_trace_body_${entry.clipId}")
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = {
                        val report = formatDiagnosticReport(entry, environmentHeader)
                        clipboardManager.setPrimaryClip(
                            ClipData.newPlainText("Diagnostic Log - ${entry.title}", report)
                        )
                        copiedEntry = true
                    },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("diagnostic_copy_${entry.clipId}")
                ) {
                    Icon(
                        imageVector = if (copiedEntry) Icons.Rounded.CheckCircle else Icons.Rounded.ContentCopy,
                        contentDescription = "Copy full error and trace log",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (copiedEntry) "Copied!" else "Copy Log")
                }

                val canRetry = !entry.clipId.startsWith("local_") && !entry.clipId.startsWith("cut_")
                if (entry.stage == CacheDownloadStage.FAILED && canRetry) {
                    Button(
                        onClick = onRepeatDownload,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("diagnostics_repeat_${entry.clipId}")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Repeat Download")
                    }
                } else if (entry.stage == CacheDownloadStage.CACHED_ONLY) {
                    FilledTonalButton(
                        onClick = onSaveFromCache,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("diagnostics_save_${entry.clipId}")
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save Offline from Cache")
                    }
                }
            }
        }
    }
}

@Composable
private fun AppErrorLogCard(
    entry: AppErrorLogEntry,
    environmentHeader: String,
    clipboardManager: ClipboardManager
) {
    val extendedColors = LocalExtendedColors.current
    val isCrash = entry.category == AppErrorCategory.CRASH
    var showContext by remember(entry.id, entry.contextDetails) { mutableStateOf(false) }
    var showStack by remember(entry.id, entry.stackTrace) { mutableStateOf(isCrash) }
    var copied by remember(entry.id) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1800L)
            copied = false
        }
    }
    val accentColor = if (isCrash) MaterialTheme.colorScheme.error else extendedColors.scheduledAmber
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (isCrash) 1.5.dp else 1.dp,
                color = if (isCrash) MaterialTheme.colorScheme.error.copy(alpha = 0.6f) else extendedColors.subtleBorder,
                shape = MaterialTheme.shapes.large
            )
            .testTag("app_error_card_${entry.id}")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = accentColor.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = entry.category.displayLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = accentColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                val ts = formatDiagnosticTimestamp(entry.timestampMs)
                if (ts.isNotBlank()) {
                    Text(
                        text = ts,
                        style = MaterialTheme.typography.labelSmall,
                        color = extendedColors.mutedText
                    )
                }
            }
            Text(
                text = entry.title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = entry.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(8.dp)
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!entry.contextDetails.isNullOrBlank()) {
                    TextButton(
                        onClick = { showContext = !showContext },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("app_error_toggle_context_${entry.id}")
                    ) {
                        Text(if (showContext) "Hide Context" else "Show Context")
                    }
                }
                if (entry.stackTrace.isNotBlank()) {
                    TextButton(
                        onClick = { showStack = !showStack },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("app_error_toggle_stack_${entry.id}")
                    ) {
                        Text(if (showStack) "Hide Stack Trace" else "Show Stack Trace")
                    }
                }
            }
            if (showContext && !entry.contextDetails.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = entry.contextDetails,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(8.dp)
                    )
                }
            }
            if (showStack && entry.stackTrace.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = entry.stackTrace,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(8.dp)
                    )
                }
            }
            OutlinedButton(
                onClick = {
                    val report = formatAppErrorEntryReport(entry, environmentHeader)
                    clipboardManager.setPrimaryClip(
                        ClipData.newPlainText("App Error - ${entry.title}", report)
                    )
                    copied = true
                },
                modifier = Modifier
                    .height(48.dp)
                    .testTag("app_error_copy_${entry.id}")
            ) {
                Icon(
                    imageVector = if (copied) Icons.Rounded.CheckCircle else Icons.Rounded.ContentCopy,
                    contentDescription = "Copy error log and stack trace",
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(if (copied) "Copied!" else "Copy Error")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MirrorHealthSheet(
    results: List<MirrorHealthResult>,
    isProbing: Boolean,
    preferredMirrorOrigin: String?,
    customMirrors: List<CustomMirrorEntry> = emptyList(),
    onRunCheck: () -> Unit,
    onSelectMirror: (String?) -> Unit,
    onAddCustomMirror: (rawUrl: String, kind: String) -> String? = { _, _ -> null },
    onRemoveCustomMirror: (String) -> Unit = {},
    onDismiss: () -> Unit
) {
    val extendedColors = LocalExtendedColors.current
    val onlineCount = remember(results) { results.count { it.isOnline } }
    val activeLabel = remember(preferredMirrorOrigin) {
        preferredMirrorOrigin
            ?.removePrefix("https://")
            ?.removePrefix("http://")
            ?.trimEnd('/')
            ?: "Auto (Fastest)"
    }
    var showAddForm by remember { mutableStateOf(false) }
    var customUrlInput by remember { mutableStateOf("") }
    var selectedKind by remember { mutableStateOf("Invidious") }
    var urlError by remember { mutableStateOf<String?>(null) }

    val probedOrigins = remember(results) {
        results.map { it.origin.trimEnd('/').lowercase() }.toHashSet()
    }
    val uncheckedCustomMirrors = remember(customMirrors, probedOrigins) {
        customMirrors.filter { it.origin.trimEnd('/').lowercase() !in probedOrigins }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .testTag("mirror_health_sheet")
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Mirror Health & Picker",
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        text = "Active: $activeLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = extendedColors.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                FilledTonalButton(
                    onClick = onRunCheck,
                    enabled = !isProbing,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("mirror_health_run_check_button")
                ) {
                    if (isProbing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Checking...")
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Check")
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item(key = "auto_option") {
                    val isAutoSelected = preferredMirrorOrigin.isNullOrBlank()
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isAutoSelected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                width = if (isAutoSelected) 1.5.dp else 1.dp,
                                color = if (isAutoSelected) MaterialTheme.colorScheme.primary else extendedColors.subtleBorder,
                                shape = RoundedCornerShape(14.dp)
                            )
                            .clickable { onSelectMirror(null) }
                            .testTag("mirror_option_auto")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                RadioButton(
                                    selected = isAutoSelected,
                                    onClick = { onSelectMirror(null) }
                                )
                                Column {
                                    Text(
                                        text = "Auto (Fastest Healthy)",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (isAutoSelected) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        }
                                    )
                                    Text(
                                        text = "Automatically rotates across live mirrors",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = extendedColors.mutedText
                                    )
                                }
                            }
                            if (results.isNotEmpty()) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (onlineCount > 0) {
                                        extendedColors.offlineReady.copy(alpha = 0.16f)
                                    } else {
                                        MaterialTheme.colorScheme.errorContainer
                                    }
                                ) {
                                    Text(
                                        text = "$onlineCount/${results.size} online",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (onlineCount > 0) {
                                            extendedColors.offlineReady
                                        } else {
                                            MaterialTheme.colorScheme.onErrorContainer
                                        },
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                item(key = "add_custom_mirror_card") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                width = 1.dp,
                                color = extendedColors.subtleBorder,
                                shape = RoundedCornerShape(14.dp)
                            )
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable {
                                        showAddForm = !showAddForm
                                        if (!showAddForm) urlError = null
                                    }
                                    .padding(horizontal = 14.dp, vertical = 10.dp)
                                    .testTag("custom_mirror_toggle_button"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column {
                                        Text(
                                            text = "Add Custom Mirror",
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                        Text(
                                            text = if (customMirrors.isEmpty()) {
                                                "Add your own Invidious, Piped, or Cobalt URL"
                                            } else {
                                                "${customMirrors.size} custom mirror${if (customMirrors.size == 1) "" else "s"} configured"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = extendedColors.mutedText
                                        )
                                    }
                                }
                                Icon(
                                    imageVector = if (showAddForm) {
                                        Icons.Rounded.KeyboardArrowUp
                                    } else {
                                        Icons.Rounded.KeyboardArrowDown
                                    },
                                    contentDescription = if (showAddForm) "Hide add mirror form" else "Show add mirror form",
                                    tint = extendedColors.mutedText
                                )
                            }

                            if (showAddForm) {
                                HorizontalDivider(color = extendedColors.subtleBorder)
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    OutlinedTextField(
                                        value = customUrlInput,
                                        onValueChange = {
                                            customUrlInput = it
                                            if (urlError != null) urlError = null
                                        },
                                        label = { Text("Mirror URL") },
                                        placeholder = { Text("https://invidious.example.com") },
                                        singleLine = true,
                                        isError = urlError != null,
                                        supportingText = urlError?.let { msg ->
                                            {
                                                Text(
                                                    text = msg,
                                                    modifier = Modifier.testTag("custom_mirror_error_text")
                                                )
                                            }
                                        },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("custom_mirror_url_input")
                                    )

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        SUPPORTED_MIRROR_KINDS.forEach { kind ->
                                            FilterChip(
                                                selected = selectedKind == kind,
                                                onClick = { selectedKind = kind },
                                                label = { Text(kind) },
                                                modifier = Modifier.testTag("custom_mirror_kind_${kind.lowercase()}")
                                            )
                                        }
                                    }

                                    Button(
                                        onClick = {
                                            val err = onAddCustomMirror(customUrlInput, selectedKind)
                                            if (err == null) {
                                                customUrlInput = ""
                                                urlError = null
                                            } else {
                                                urlError = err
                                            }
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("custom_mirror_add_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Add,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text("Save Mirror")
                                    }
                                }
                            }
                        }
                    }
                }

                if (uncheckedCustomMirrors.isNotEmpty()) {
                    item(key = "saved_custom_header") {
                        Text(
                            text = "Saved Custom Mirrors",
                            style = MaterialTheme.typography.labelLarge,
                            color = extendedColors.mutedText,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    items(uncheckedCustomMirrors, key = { "custom_${it.origin.lowercase()}" }) { custom ->
                        val hostLabel = remember(custom.origin) {
                            runCatching { java.net.URI(custom.origin).host ?: custom.origin }
                                .getOrDefault(custom.origin)
                        }
                        val isSelected = !preferredMirrorOrigin.isNullOrBlank() &&
                            preferredMirrorOrigin.trimEnd('/').equals(custom.origin.trimEnd('/'), ignoreCase = true)
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else extendedColors.subtleBorder,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable { onSelectMirror(custom.origin) }
                                .testTag("mirror_option_$hostLabel")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(extendedColors.mutedText.copy(alpha = 0.55f))
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = hostLabel,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = MaterialTheme.colorScheme.tertiaryContainer
                                        ) {
                                            Text(
                                                text = "Custom",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = MaterialTheme.colorScheme.surfaceContainerHighest
                                        ) {
                                            Text(
                                                text = custom.kind,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = "Not checked yet • Tap Check to test",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = extendedColors.mutedText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = "Selected mirror",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { onRemoveCustomMirror(custom.origin) },
                                    modifier = Modifier.testTag("remove_custom_mirror_$hostLabel")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Remove custom mirror $hostLabel",
                                        tint = extendedColors.mutedText
                                    )
                                }
                            }
                        }
                    }
                }

                if (isProbing && results.isEmpty()) {
                    item(key = "probing_loader") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 28.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator()
                                Text(
                                    text = "Probing Piped, Invidious & Cobalt mirrors...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = extendedColors.mutedText
                                )
                            }
                        }
                    }
                } else if (results.isEmpty() && uncheckedCustomMirrors.isEmpty()) {
                    item(key = "empty_prompt") {
                        Text(
                            text = "Tap Check to test mirror latency and availability.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = extendedColors.mutedText,
                            modifier = Modifier.padding(vertical = 18.dp)
                        )
                    }
                } else if (results.isNotEmpty()) {
                    item(key = "probe_results_header") {
                        Text(
                            text = "Checked Mirrors",
                            style = MaterialTheme.typography.labelLarge,
                            color = extendedColors.mutedText,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    items(results, key = { "${it.kind}_${it.origin}" }) { entry ->
                        val isSelected = !preferredMirrorOrigin.isNullOrBlank() &&
                            preferredMirrorOrigin.trimEnd('/').equals(entry.origin.trimEnd('/'), ignoreCase = true)
                        val isSavedCustom = entry.isCustom && customMirrors.any {
                            it.origin.trimEnd('/').equals(entry.origin.trimEnd('/'), ignoreCase = true)
                        }
                        val statusColor = if (entry.isOnline) {
                            extendedColors.offlineReady
                        } else {
                            MaterialTheme.colorScheme.error
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else extendedColors.subtleBorder,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable { onSelectMirror(entry.origin) }
                                .testTag("mirror_option_${entry.hostLabel}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        start = 12.dp,
                                        top = if (isSavedCustom) 6.dp else 12.dp,
                                        bottom = if (isSavedCustom) 6.dp else 12.dp,
                                        end = if (isSavedCustom) 4.dp else 12.dp
                                    ),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(statusColor)
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = entry.hostLabel,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (entry.isCustom) {
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = MaterialTheme.colorScheme.tertiaryContainer
                                            ) {
                                                Text(
                                                    text = "Custom",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = MaterialTheme.colorScheme.surfaceContainerHighest
                                        ) {
                                            Text(
                                                text = entry.kind,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = if (entry.isOnline) {
                                            "Online • ${entry.latencyMs} ms" + if (entry.httpCode > 0) " • HTTP ${entry.httpCode}" else ""
                                        } else {
                                            val err = entry.error?.ifBlank { null } ?: "Offline"
                                            "Offline • $err" + if (entry.httpCode > 0) " (HTTP ${entry.httpCode})" else ""
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (entry.isOnline) extendedColors.mutedText else MaterialTheme.colorScheme.error,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = "Selected mirror",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                if (isSavedCustom) {
                                    IconButton(
                                        onClick = { onRemoveCustomMirror(entry.origin) },
                                        modifier = Modifier.testTag("remove_custom_mirror_${entry.hostLabel}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = "Remove custom mirror ${entry.hostLabel}",
                                            tint = extendedColors.mutedText
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}





