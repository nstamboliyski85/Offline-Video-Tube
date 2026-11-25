package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.model.DownloadStatus
import com.example.ui.MainViewModel
import com.example.ui.components.FullOfflinePlayerScreen
import com.example.ui.components.MiniPlayerBar
import com.example.ui.components.OrganizeMediaSheet
import com.example.ui.components.SettingsSheet
import com.example.ui.components.YouTubeSignInDialog
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.QueueScreen
import com.example.ui.screens.WatchScreen
import com.example.ui.theme.OfflineYouTubeTheme
import com.example.ui.theme.ThemePreference
import kotlinx.serialization.Serializable

@Serializable
data object WatchRoute

@Serializable
data object LibraryRoute

@Serializable
data object QueueRoute

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingShareIntent(intent)

        setContent {
            val settings by viewModel.userSettings.collectAsStateWithLifecycle()

            OfflineYouTubeTheme(themePreference = settings.themePreference) {
                OfflineYouTubeApp(viewModel = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingShareIntent(intent)
    }

    private fun handleIncomingShareIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (!sharedText.isNullOrBlank()) {
                viewModel.updateSearchOrUrlInput(sharedText)
                viewModel.resolveAndWatchUrl(sharedText)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineYouTubeApp(viewModel: MainViewModel) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showYouTubeSignInDialog by remember { mutableStateOf(false) }

    val settings by viewModel.userSettings.collectAsStateWithLifecycle()
    val watchState by viewModel.watchState.collectAsStateWithLifecycle()
    val allMedia by viewModel.allMedia.collectAsStateWithLifecycle()
    val watchedClips by viewModel.watchedClips.collectAsStateWithLifecycle()
    val offlineVideos by viewModel.offlineVideos.collectAsStateWithLifecycle()
    val offlineAudio by viewModel.offlineAudio.collectAsStateWithLifecycle()
    val queueAndBookmarks by viewModel.queueAndBookmarks.collectAsStateWithLifecycle()
    val folders by viewModel.foldersWithContent.collectAsStateWithLifecycle()
    val openedFolder by viewModel.openedFolder.collectAsStateWithLifecycle()
    val openedFolderOrderedItems by viewModel.openedFolderOrderedItems.collectAsStateWithLifecycle()
    val playlists by viewModel.playlistsWithItems.collectAsStateWithLifecycle()
    val openedPlaylist by viewModel.openedPlaylist.collectAsStateWithLifecycle()
    val openedPlaylistOrderedItems by viewModel.openedPlaylistOrderedItems.collectAsStateWithLifecycle()
    val libraryFilter by viewModel.libraryFilter.collectAsStateWithLifecycle()
    val librarySearch by viewModel.librarySearch.collectAsStateWithLifecycle()
    val selectedBatchIds by viewModel.selectedBatchIds.collectAsStateWithLifecycle()
    val playlistPickerIds by viewModel.playlistPickerMediaIds.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val activePlayer by viewModel.playbackController.activePlayer.collectAsStateWithLifecycle()

    val allMediaMap = remember(allMedia) { allMedia.associateBy { it.id } }
    val pendingQueueCount = remember(queueAndBookmarks) {
        queueAndBookmarks.count { it.downloadStatus != DownloadStatus.COMPLETED }
    }

    // Zero-permission SAF media importer (supports video & audio)
    val importMediaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { viewModel.importLocalMedia(it) }
    }

    // Runtime notification permission for Android 13+ background download progress
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* Gracefully continue regardless of grant/deny */ }

    fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.snackbarEvents.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    val navigateTab: (Any) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWideScreen = maxWidth >= 700.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = "Offline YouTube",
                            style = MaterialTheme.typography.titleLarge
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground
                    ),
                    actions = {
                        IconButton(
                            onClick = { viewModel.cycleThemePreference() },
                            modifier = Modifier.testTag("top_theme_toggle")
                        ) {
                            Icon(
                                imageVector = when (settings.themePreference) {
                                    ThemePreference.SYSTEM -> Icons.Rounded.BrightnessAuto
                                    ThemePreference.DARK -> Icons.Rounded.DarkMode
                                    ThemePreference.LIGHT -> Icons.Rounded.LightMode
                                },
                                contentDescription = "Toggle theme mode"
                            )
                        }
                        IconButton(
                            onClick = { showSettingsSheet = true },
                            modifier = Modifier.testTag("top_settings_button")
                        ) {
                            Icon(Icons.Rounded.Settings, contentDescription = "Settings")
                        }
                    }
                )
            },
            bottomBar = {
                if (!isWideScreen) {
                    Column {
                        if (playerState.currentItem != null && !playerState.isFullPlayerOpen) {
                            MiniPlayerBar(
                                playerState = playerState,
                                onExpand = { viewModel.playbackController.setFullPlayerOpen(true) },
                                onTogglePlayPause = { viewModel.playbackController.togglePlayPause() },
                                onNext = { viewModel.playbackController.skipNext() },
                                onClose = { viewModel.playbackController.stopAndClear() }
                            )
                        }
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            val isWatch = currentDestination?.hasRoute<WatchRoute>() == true
                            val isLibrary = currentDestination?.hasRoute<LibraryRoute>() == true
                            val isQueue = currentDestination?.hasRoute<QueueRoute>() == true

                            NavigationBarItem(
                                selected = isWatch,
                                onClick = { navigateTab(WatchRoute) },
                                icon = {
                                    Icon(
                                        if (isWatch) Icons.Rounded.PlayCircle else Icons.Outlined.PlayCircle,
                                        contentDescription = "Watch"
                                    )
                                },
                                label = { Text("Watch") },
                                modifier = Modifier.testTag("nav_watch")
                            )
                            NavigationBarItem(
                                selected = isLibrary,
                                onClick = { navigateTab(LibraryRoute) },
                                icon = {
                                    Icon(
                                        if (isLibrary) Icons.Rounded.VideoLibrary else Icons.Outlined.VideoLibrary,
                                        contentDescription = "Library"
                                    )
                                },
                                label = { Text("Library") },
                                modifier = Modifier.testTag("nav_library")
                            )
                            NavigationBarItem(
                                selected = isQueue,
                                onClick = { navigateTab(QueueRoute) },
                                icon = {
                                    BadgedBox(
                                        badge = {
                                            if (pendingQueueCount > 0) {
                                                Badge { Text("$pendingQueueCount") }
                                            }
                                        }
                                    ) {
                                        Icon(
                                            if (isQueue) Icons.Rounded.DownloadForOffline else Icons.Outlined.DownloadForOffline,
                                            contentDescription = "Queue"
                                        )
                                    }
                                },
                                label = { Text("Queue") },
                                modifier = Modifier.testTag("nav_queue")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (isWideScreen) {
                    val isWatch = currentDestination?.hasRoute<WatchRoute>() == true
                    val isLibrary = currentDestination?.hasRoute<LibraryRoute>() == true
                    val isQueue = currentDestination?.hasRoute<QueueRoute>() == true

                    NavigationRail(
                        modifier = Modifier.fillMaxHeight(),
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        NavigationRailItem(
                            selected = isWatch,
                            onClick = { navigateTab(WatchRoute) },
                            icon = {
                                Icon(
                                    if (isWatch) Icons.Rounded.PlayCircle else Icons.Outlined.PlayCircle,
                                    contentDescription = "Watch"
                                )
                            },
                            label = { Text("Watch") }
                        )
                        NavigationRailItem(
                            selected = isLibrary,
                            onClick = { navigateTab(LibraryRoute) },
                            icon = {
                                Icon(
                                    if (isLibrary) Icons.Rounded.VideoLibrary else Icons.Outlined.VideoLibrary,
                                    contentDescription = "Library"
                                )
                            },
                            label = { Text("Library") }
                        )
                        NavigationRailItem(
                            selected = isQueue,
                            onClick = { navigateTab(QueueRoute) },
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (pendingQueueCount > 0) {
                                            Badge { Text("$pendingQueueCount") }
                                        }
                                    }
                                ) {
                                    Icon(
                                        if (isQueue) Icons.Rounded.DownloadForOffline else Icons.Outlined.DownloadForOffline,
                                        contentDescription = "Queue"
                                    )
                                }
                            },
                            label = { Text("Queue") }
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .widthIn(max = 840.dp)
                            .fillMaxWidth()
                    ) {
                        NavHost(
                            navController = navController,
                            startDestination = WatchRoute
                        ) {
                            composable<WatchRoute> {
                                WatchScreen(
                                    watchState = watchState,
                                    allMediaMap = allMediaMap,
                                    watchedClips = watchedClips,
                                    onSearchOrUrlChange = viewModel::updateSearchOrUrlInput,
                                    onSubmitSearchOrUrl = viewModel::submitSearchOrUrl,
                                    onClearSearch = viewModel::clearYouTubeSearch,
                                    onRefreshFeeds = viewModel::refreshFeeds,
                                    onWatchClip = viewModel::watchClip,
                                    onWatchSavedEntity = viewModel::watchSavedEntity,
                                    onToggleBookmark = viewModel::toggleBookmark,
                                    onDownloadClip = { clip, type ->
                                        ensureNotificationPermission()
                                        viewModel.downloadClipNow(clip, type)
                                    },
                                    onScheduleOvernight = { clip ->
                                        ensureNotificationPermission()
                                        viewModel.scheduleClipOvernight(clip, com.example.data.model.DownloadMediaType.VIDEO)
                                    },
                                    onAddToPlaylist = viewModel::showPlaylistPickerForClip,
                                    onPlayOffline = { item ->
                                        viewModel.playbackController.playItem(item, audioOnly = false)
                                    },
                                    onPlayOfflineAudio = { item ->
                                        viewModel.playbackController.playItem(item, audioOnly = true)
                                    },
                                    onExtractOfflineAudio = viewModel::extractAudioFromItem,
                                    onStreamCaptured = viewModel::onStreamCaptured,
                                    onRequestResolveStream = viewModel::ensureActiveStreamResolved,
                                    onOpenYouTubeSignIn = { showYouTubeSignInDialog = true },
                                    onImportLocalMedia = {
                                        importMediaLauncher.launch(arrayOf("video/*", "audio/*"))
                                    }
                                )
                            }

                            composable<LibraryRoute> {
                                LibraryScreen(
                                    allMedia = allMedia,
                                    offlineVideos = offlineVideos,
                                    offlineAudio = offlineAudio,
                                    folders = folders,
                                    openedFolder = openedFolder,
                                    openedFolderOrderedItems = openedFolderOrderedItems,
                                    playlists = playlists,
                                    openedPlaylist = openedPlaylist,
                                    openedPlaylistOrderedItems = openedPlaylistOrderedItems,
                                    filter = libraryFilter,
                                    searchQuery = librarySearch,
                                    selectedBatchIds = selectedBatchIds,
                                    onFilterChange = viewModel::setLibraryFilter,
                                    onSearchChange = viewModel::setLibrarySearch,
                                    onToggleBatchSelect = viewModel::toggleBatchItemSelection,
                                    onSelectAllBatch = viewModel::selectAllBatchItems,
                                    onClearBatch = viewModel::clearBatchSelection,
                                    onBatchDownload = { type ->
                                        ensureNotificationPermission()
                                        viewModel.batchDownloadSelected(type)
                                    },
                                    onBatchExtractAudio = viewModel::batchExtractAudioSelected,
                                    onBatchScheduleOvernight = {
                                        ensureNotificationPermission()
                                        viewModel.batchScheduleOvernightSelected()
                                    },
                                    onBatchAddToPlaylist = {
                                        viewModel.showPlaylistPickerForIds(selectedBatchIds.toList())
                                    },
                                    onBatchDelete = viewModel::batchDeleteSelected,
                                    onPlayOffline = { item, audioOnly ->
                                        viewModel.playbackController.playItem(item, audioOnly = audioOnly)
                                    },
                                    onExtractAudio = viewModel::extractAudioFromItem,
                                    onExportAudio = viewModel::exportAudioToDeviceMusic,
                                    onDeleteItem = viewModel::deleteMediaItem,
                                    onOpenFolder = viewModel::openFolderDetail,
                                    onPlayItemsQueue = { items, audioOnly, idx, title ->
                                        val target = items.getOrNull(idx)
                                        if (target != null && !target.isOfflineVideoAvailable && !target.isOfflineAudioAvailable) {
                                            viewModel.notifyMessage("Download \"${target.title}\" first for offline playback")
                                        } else {
                                            val started = viewModel.playbackController.playQueue(
                                                items = items,
                                                audioOnly = audioOnly,
                                                startIndex = idx,
                                                playlistTitle = title
                                            )
                                            if (!started) {
                                                viewModel.notifyMessage("Download clips first for offline playback")
                                            }
                                        }
                                    },
                                    onCreateFolder = { name, desc, iconKey ->
                                        viewModel.createFolder(name, desc, iconKey)
                                    },
                                    onRenameFolder = viewModel::renameFolder,
                                    onDeleteFolder = viewModel::deleteFolder,
                                    onAssignMediaToFolder = viewModel::assignMediaToFolder,
                                    onRemoveFromFolder = viewModel::removeMediaFromFolder,
                                    onMoveFolderTrackOrder = viewModel::moveFolderTrackOrder,
                                    onOpenPlaylist = viewModel::openPlaylistDetail,
                                    onCreatePlaylist = { name, desc, folderId ->
                                        viewModel.createPlaylist(name, desc, folderId = folderId)
                                    },
                                    onRenamePlaylist = viewModel::renamePlaylist,
                                    onMovePlaylistToFolder = viewModel::movePlaylistToFolder,
                                    onDeletePlaylist = viewModel::deletePlaylist,
                                    onAssignMediaToPlaylist = viewModel::assignMediaToPlaylist,
                                    onRemoveFromPlaylist = viewModel::removeMediaFromPlaylist,
                                    onMovePlaylistTrackOrder = viewModel::movePlaylistTrackOrder,
                                    onShowPlaylistPickerForSingle = { id ->
                                        viewModel.showPlaylistPickerForIds(listOf(id))
                                    },
                                    onImportLocalMedia = {
                                        importMediaLauncher.launch(arrayOf("video/*", "audio/*"))
                                    }
                                )
                            }

                            composable<QueueRoute> {
                                QueueScreen(
                                    settings = settings,
                                    queueItems = queueAndBookmarks,
                                    onToggleOvernight = { enabled ->
                                        if (enabled) ensureNotificationPermission()
                                        viewModel.setOvernightScheduleEnabled(enabled)
                                    },
                                    onUpdateOvernightTime = { h, m ->
                                        ensureNotificationPermission()
                                        viewModel.updateOvernightTime(h, m)
                                    },
                                    onSetWifiOnly = viewModel::setWifiOnly,
                                    onSetChargingOnly = viewModel::setChargingOnly,
                                    onBatchDownloadAll = { type ->
                                        ensureNotificationPermission()
                                        viewModel.batchDownloadAllBookmarks(type)
                                    },
                                    onCancelActive = viewModel::cancelActiveDownloads,
                                    onStartOrRetryItem = { item, type ->
                                        ensureNotificationPermission()
                                        viewModel.retryOrStartDownload(item, type)
                                    },
                                    onToggleBookmark = viewModel::toggleBookmarkById
                                )
                            }
                        }
                    }

                    if (isWideScreen && playerState.currentItem != null && !playerState.isFullPlayerOpen) {
                        MiniPlayerBar(
                            playerState = playerState,
                            onExpand = { viewModel.playbackController.setFullPlayerOpen(true) },
                            onTogglePlayPause = { viewModel.playbackController.togglePlayPause() },
                            onNext = { viewModel.playbackController.skipNext() },
                            onClose = { viewModel.playbackController.stopAndClear() },
                            modifier = Modifier.widthIn(max = 840.dp)
                        )
                    }
                }
            }
        }

        // Fullscreen Offline Video / Audio Player Overlay
        AnimatedVisibility(
            visible = playerState.currentItem != null && playerState.isFullPlayerOpen,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut()
        ) {
            FullOfflinePlayerScreen(
                playerState = playerState,
                exoPlayer = activePlayer,
                onCollapse = { viewModel.playbackController.setFullPlayerOpen(false) },
                onTogglePlayPause = { viewModel.playbackController.togglePlayPause() },
                onSeekTo = { viewModel.playbackController.seekTo(it) },
                onSeekBy = { viewModel.playbackController.seekBy(it) },
                onNext = { viewModel.playbackController.skipNext() },
                onPrevious = { viewModel.playbackController.skipPrevious() },
                onToggleMode = { audioOnly ->
                    playerState.currentItem?.let { current ->
                        viewModel.playbackController.playQueue(
                            items = playerState.queue.ifEmpty { listOf(current) },
                            audioOnly = audioOnly,
                            startIndex = playerState.currentIndex,
                            playlistTitle = playerState.playlistTitle,
                            openFullPlayer = true
                        )
                    }
                },
                onCycleSpeed = {
                    val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
                    val idx = speeds.indexOf(playerState.playbackSpeed)
                    val next = speeds[(idx + 1) % speeds.size]
                    viewModel.playbackController.setPlaybackSpeed(next)
                },
                onToggleRepeat = { viewModel.playbackController.toggleRepeat() },
                onExportAudio = viewModel::exportAudioToDeviceMusic
            )
        }
    }

    // Organize Media Modal Bottom Sheet (Folders & Playlists)
    playlistPickerIds?.let { targetIds ->
        OrganizeMediaSheet(
            folders = folders,
            playlists = playlists,
            itemCount = targetIds.size,
            onDismiss = viewModel::dismissPlaylistPicker,
            onSelectFolder = { folderId ->
                viewModel.assignMediaToFolder(folderId, targetIds)
            },
            onCreateFolder = { name, desc, iconKey ->
                viewModel.createFolder(name, desc, iconKey, assignMediaIds = targetIds)
            },
            onSelectPlaylist = { playlistId ->
                viewModel.assignMediaToPlaylist(playlistId, targetIds)
            },
            onCreatePlaylist = { name, desc, folderId ->
                viewModel.createPlaylist(name, desc, folderId = folderId, assignMediaIds = targetIds)
            }
        )
    }

    // Settings Modal Bottom Sheet
    if (showSettingsSheet) {
        SettingsSheet(
            settings = settings,
            onDismiss = { showSettingsSheet = false },
            onThemeSelect = viewModel::setThemePreference,
            onAudioBitrateSelect = viewModel::setAudioQualityKbps,
            onWifiOnlyChange = viewModel::setWifiOnly,
            onChargingOnlyChange = viewModel::setChargingOnly,
            onAutoExtractAudioChange = viewModel::setAutoExtractAudio
        )
    }

    if (showYouTubeSignInDialog) {
        YouTubeSignInDialog(
            isAlreadySignedIn = watchState.isYouTubeSignedIn,
            onAuthUpdated = viewModel::refreshYouTubeSignInStatus,
            onSignOut = viewModel::signOutYouTube,
            onDismiss = { showYouTubeSignInDialog = false }
        )
    }
}
