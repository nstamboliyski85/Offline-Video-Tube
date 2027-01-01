package com.example

import android.Manifest
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import androidx.core.content.ContextCompat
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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.Image
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.remote.BackgroundWebCaptureEngine
import com.example.data.remote.JsCipherEngine
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.FolderCopy
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.OfflinePin
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.OfflinePin
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ui.MainViewModel
import com.example.ui.components.AtmosphericBackground
import com.example.ui.components.EqualizerSheet
import com.example.ui.components.FullOfflinePlayerScreen
import com.example.ui.components.MiniPlayerBar
import com.example.ui.components.OrganizeMediaSheet
import com.example.ui.components.PasteExternalUrlSheet
import com.example.data.media.AppCache
import com.example.data.media.AppErrorCategory
import com.example.data.media.AppErrorLogger
import com.example.data.media.CacheDownloadStage
import com.example.data.media.StorageItemCategory
import com.example.data.media.sanitizeMediaFileName
import com.example.ui.Mp3CutDestination
import com.example.ui.components.CacheDownloadDiagnosticsDialog
import com.example.ui.components.MirrorHealthSheet
import com.example.ui.components.QueueSheet
import com.example.ui.components.SettingsSheet
import com.example.data.media.configureAppCheck
import com.example.ui.components.SleepTimerSheet
import com.example.ui.components.SmartHearSheet
import com.example.ui.components.StorageLocationSheet
import com.example.ui.components.YouTubeSignInDialog
import com.example.widget.MiniPlayerWidgetProvider
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import com.example.ui.screens.PlaylistsScreen
import com.example.ui.screens.CachedScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.Mp3CutterScreen
import com.example.ui.screens.WatchScreen
import com.example.ui.theme.OfflineVideoTubeTheme
import com.example.ui.theme.ThemePreference
import com.example.ui.util.formatBytes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.Serializable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Serializable
data object WatchRoute

@Serializable
data object PlaylistsRoute

@Serializable
data object LibraryRoute

@Serializable
data object Mp3CutterRoute

@Serializable
data object CachedRoute

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()
    private val isInPipModeFlow = MutableStateFlow(false)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Media3 gracefully handles granted or denied state */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppErrorLogger.init(applicationContext)
        // Configure Firebase App Check with launch intent before any UI, ViewModels, or Firebase calls.
        configureAppCheck(this, intent)
        enableEdgeToEdge()
        handleIncomingShareIntent(intent)
        requestNotificationPermissionIfNeeded()

        setContent {
            val settings by viewModel.userSettings.collectAsStateWithLifecycle()
            val isInPipMode by isInPipModeFlow.collectAsStateWithLifecycle()

            OfflineVideoTubeTheme(themePreference = settings.themePreference) {
                OfflineYouTubeApp(
                    viewModel = viewModel,
                    isInPipMode = isInPipMode,
                    onEnterPipMode = ::enterVideoPipMode
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingShareIntent(intent)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (canEnterVideoPip()) {
            enterVideoPipMode()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipModeFlow.value = isInPictureInPictureMode
    }

    private fun canEnterVideoPip(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        val pState = viewModel.playerState.value
        return pState.isFullPlayerOpen &&
            pState.currentItem?.isOfflineVideoAvailable == true &&
            !pState.isAudioOnlyMode &&
            pState.isPlaying
    }

    private fun enterVideoPipMode() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val pState = viewModel.playerState.value
        if (pState.currentItem?.isOfflineVideoAvailable == true && !pState.isAudioOnlyMode) {
            runCatching {
                val params = PictureInPictureParams.Builder()
                    .setAspectRatio(Rational(16, 9))
                    .build()
                enterPictureInPictureMode(params)
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            viewModel.onAppBackgrounded()
        }
    }

    override fun onDestroy() {
        if (isFinishing && !isChangingConfigurations) {
            viewModel.onAppExiting()
        }
        super.onDestroy()
    }

    private fun handleIncomingShareIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(MiniPlayerWidgetProvider.EXTRA_OPEN_FULL_PLAYER, false) ||
            intent.getBooleanExtra(MiniPlayerWidgetProvider.EXTRA_WIDGET_PLAY_LAST, false)
        ) {
            val playLast = intent.getBooleanExtra(MiniPlayerWidgetProvider.EXTRA_WIDGET_PLAY_LAST, false)
            viewModel.openFullPlayerFromWidget(autoPlayLastIfIdle = playLast)
            intent.removeExtra(MiniPlayerWidgetProvider.EXTRA_OPEN_FULL_PLAYER)
            intent.removeExtra(MiniPlayerWidgetProvider.EXTRA_WIDGET_PLAY_LAST)
            return
        }
        if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (!sharedText.isNullOrBlank()) {
                viewModel.updateSearchOrUrlInput(sharedText)
                viewModel.resolveAndWatchUrl(sharedText)
            }
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val alreadyGranted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!alreadyGranted) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineYouTubeApp(
    viewModel: MainViewModel,
    isInPipMode: Boolean = false,
    onEnterPipMode: () -> Unit = {}
) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showSleepTimerSheet by remember { mutableStateOf(false) }
    var showEqualizerSheet by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showYouTubeSignInDialog by remember { mutableStateOf(false) }
    var showCacheDiagnosticsDialog by remember { mutableStateOf(false) }
    var showMirrorHealthSheet by remember { mutableStateOf(false) }
    var focusedDiagnosticClipId by remember { mutableStateOf<String?>(null) }

    val settings by viewModel.userSettings.collectAsStateWithLifecycle()
    val sleepTimerState by viewModel.sleepTimerState.collectAsStateWithLifecycle()
    val watchState by viewModel.watchState.collectAsStateWithLifecycle()
    val ytMusicProposals by viewModel.ytMusicProposals.collectAsStateWithLifecycle()
    val externalUrlSheetState by viewModel.externalUrlSheetState.collectAsStateWithLifecycle()
    val smartHearState by viewModel.smartHearState.collectAsStateWithLifecycle()
    val allMedia by viewModel.allMedia.collectAsStateWithLifecycle()
    val watchedClips by viewModel.watchedClips.collectAsStateWithLifecycle()
    val offlineVideos by viewModel.offlineVideos.collectAsStateWithLifecycle()
    val offlineAudio by viewModel.offlineAudio.collectAsStateWithLifecycle()
    val cachedClips by viewModel.cachedClips.collectAsStateWithLifecycle()
    val cachedSearchQuery by viewModel.cachedSearchQuery.collectAsStateWithLifecycle()
    val cacheJobs by viewModel.cacheJobs.collectAsStateWithLifecycle()
    val retryQueueEntries by viewModel.retryQueueEntries.collectAsStateWithLifecycle()
    val retryAutoResumeEnabled by viewModel.retryAutoResumeEnabled.collectAsStateWithLifecycle()
    val watchBatchMode by viewModel.watchBatchMode.collectAsStateWithLifecycle()
    val selectedWatchBatchIds by viewModel.selectedWatchBatchIds.collectAsStateWithLifecycle()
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
    val mp3CutterState by viewModel.mp3CutterState.collectAsStateWithLifecycle()
    val offlineSuggestionsState by viewModel.offlineSuggestionsState.collectAsStateWithLifecycle()
    val isScanningFolders by viewModel.isScanningDeviceFolders.collectAsStateWithLifecycle()
    val isBackupBusy by viewModel.isBackupBusy.collectAsStateWithLifecycle()
    val backupStatusText by viewModel.backupStatusText.collectAsStateWithLifecycle()
    val previouslyDownloadedBackupIds by viewModel.previouslyDownloadedBackupIds.collectAsStateWithLifecycle()
    val pendingRestoredClips by viewModel.pendingRestoredClipsToDownload.collectAsStateWithLifecycle()
    val duplicateDownloadPrompt by viewModel.duplicateDownloadPrompt.collectAsStateWithLifecycle()
    val appUpdateState by viewModel.appUpdateState.collectAsStateWithLifecycle()
    val localApkUpdates by viewModel.localApkUpdates.collectAsStateWithLifecycle()
    val storageUsageBreakdown by viewModel.storageUsageBreakdown.collectAsStateWithLifecycle()
    val cacheLimitAlert by viewModel.cacheLimitAlert.collectAsStateWithLifecycle()
    val cacheDiagnostics by viewModel.cacheDownloadDiagnostics.collectAsStateWithLifecycle()
    val appErrorLogs by viewModel.appErrorLogs.collectAsStateWithLifecycle()
    val mirrorHealthResults by viewModel.mirrorHealthResults.collectAsStateWithLifecycle()
    val isProbingMirrors by viewModel.isProbingMirrors.collectAsStateWithLifecycle()
    val cleanupCandidates by viewModel.cleanupCandidates.collectAsStateWithLifecycle()
    val failedDiagnosticCount = remember(cacheDiagnostics) {
        cacheDiagnostics.count { it.stage == CacheDownloadStage.FAILED }
    }
    val nonDownloadErrorCount = remember(appErrorLogs) {
        appErrorLogs.count { it.category != AppErrorCategory.DOWNLOAD }
    }
    val totalDiagnosticAlertCount = failedDiagnosticCount + nonDownloadErrorCount

    val allMediaMap = remember(allMedia) { allMedia.associateBy { it.id } }
    val cachedBadgeCount = remember(cachedClips) { cachedClips.size }

    val pickScanFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        treeUri?.let { viewModel.scanDeviceFoldersForOfflineMedia(it) }
    }

    // Zero-permission SAF media importer (supports multi-selection for video & audio)
    val importMediaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importLocalMediaList(uris)
        }
    }

    val importCutterMediaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { viewModel.importLocalFileForMp3Cutter(it) }
    }

    var pendingCustomCutParams by remember {
        mutableStateOf<PendingCutSaveRequest?>(null)
    }
    val createCutMp3Launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("audio/mpeg")
    ) { uri ->
        val req = pendingCustomCutParams
        pendingCustomCutParams = null
        if (uri != null && req != null) {
            viewModel.cutAndSaveMp3(
                startMs = req.startMs,
                endMs = req.endMs,
                outputTitle = req.outputTitle,
                artist = req.artist,
                album = req.album,
                destination = Mp3CutDestination.CUSTOM_PICKER,
                customTargetUri = uri,
                fadeInMs = req.fadeInMs,
                fadeOutMs = req.fadeOutMs
            )
        }
    }

    val storageLocationPromptClip by viewModel.storageLocationPromptClip.collectAsStateWithLifecycle()
    val pendingCustomPickerClip by viewModel.pendingCustomPickerClip.collectAsStateWithLifecycle()

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("video/*")
    ) { uri ->
        val clip = pendingCustomPickerClip
        if (uri != null && clip != null) {
            viewModel.saveClipToCustomUri(clip, uri)
        } else {
            viewModel.clearPendingCustomPickerClip()
        }
    }

    LaunchedEffect(pendingCustomPickerClip) {
        val clip = pendingCustomPickerClip ?: return@LaunchedEffect
        val isAudio = clip.platformName.contains("Audio", ignoreCase = true)
        val ext = if (isAudio) "mp3" else "mp4"
        val filename = "${sanitizeMediaFileName(clip.title, clip.id)}.$ext"
        createDocumentLauncher.launch(filename)
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        uri?.let(viewModel::saveAppSettingsBackupToUri)
    }

    val exportBackupFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        uri?.let(viewModel::saveFullBackupWithMediaToFolder)
    }

    val pickDefaultStorageFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        uri?.let(viewModel::setCustomDefaultStorageFolder)
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let(viewModel::importAppSettingsBackupFromUri)
    }

    val pickApkLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let(viewModel::importApkFromDeviceUri)
    }

    val view = LocalView.current
    val activity = LocalContext.current as? ComponentActivity
    val shouldKeepAwake = settings.keepScreenAwakeDuringPlayback
    DisposableEffect(shouldKeepAwake) {
        view.keepScreenOn = shouldKeepAwake
        if (shouldKeepAwake) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            view.keepScreenOn = false
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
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

        val appContextForJs = LocalContext.current
        val jsCipherWebView = remember(appContextForJs) {
            JsCipherEngine.createAndAttachWebView(appContextForJs)
        }
        if (jsCipherWebView != null) {
            DisposableEffect(jsCipherWebView) {
                onDispose {
                    JsCipherEngine.detachWebView(jsCipherWebView)
                }
            }
            AndroidView(
                factory = { jsCipherWebView },
                modifier = Modifier
                    .size(1.dp)
                    .alpha(0f)
            )
        }
        val bgCaptureWebView = remember(appContextForJs) {
            BackgroundWebCaptureEngine.createAndAttachWebView(appContextForJs)
        }
        if (bgCaptureWebView != null) {
            DisposableEffect(bgCaptureWebView) {
                onDispose {
                    BackgroundWebCaptureEngine.detachWebView(bgCaptureWebView)
                }
            }
            AndroidView(
                factory = { bgCaptureWebView },
                modifier = Modifier
                    .size(1.dp)
                    .alpha(0f)
            )
        }

        val isDarkVisual = when (settings.themePreference) {
            ThemePreference.SYSTEM -> isSystemInDarkTheme()
            else -> settings.themePreference.isDark
        }
        AtmosphericBackground(isDark = isDarkVisual) {
        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                Column {
                TopAppBar(
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(10.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.ic_vinyl_offline_fg_1797983264784),
                                    contentDescription = "App icon",
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                            }
                            Column {
                                Text(
                                    text = "Offline Video Tube",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    maxLines = 1
                                )
                                Text(
                                    text = "Local Player • ${settings.themePreference.displayName}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                        scrolledContainerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onBackground
                    ),
                    actions = {
                        IconButton(
                            onClick = {
                                focusedDiagnosticClipId = watchState.activeClip?.id
                                showCacheDiagnosticsDialog = true
                            },
                            modifier = Modifier.testTag("top_cache_info_button")
                        ) {
                            BadgedBox(
                                badge = {
                                    if (totalDiagnosticAlertCount > 0) {
                                        Badge(containerColor = MaterialTheme.colorScheme.error) {
                                            Text("$totalDiagnosticAlertCount")
                                        }
                                    } else if (cacheDiagnostics.isNotEmpty() || appErrorLogs.isNotEmpty()) {
                                        Badge(containerColor = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Info,
                                    contentDescription = "Cache, download & error diagnostics",
                                    tint = if (totalDiagnosticAlertCount > 0) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(21.dp)
                                )
                            }
                        }
                        IconButton(
                            onClick = { viewModel.openPasteExternalUrlSheet() },
                            modifier = Modifier.testTag("top_paste_url_button")
                        ) {
                            Icon(
                                Icons.Rounded.Link,
                                contentDescription = "Paste clip URL",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                        IconButton(
                            onClick = { viewModel.cycleThemePreference() },
                            modifier = Modifier.testTag("top_theme_toggle")
                        ) {
                            Icon(
                                imageVector = when {
                                    settings.themePreference == ThemePreference.SYSTEM -> Icons.Rounded.BrightnessAuto
                                    settings.themePreference.isDark -> Icons.Rounded.DarkMode
                                    else -> Icons.Rounded.LightMode
                                },
                                contentDescription = "Toggle theme mode (${settings.themePreference.displayName})",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                        IconButton(
                            onClick = { showSettingsSheet = true },
                            modifier = Modifier.testTag("top_settings_button")
                        ) {
                            Icon(
                                Icons.Rounded.Settings,
                                contentDescription = "Settings",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                )
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
                )
                }
            },
            bottomBar = {
                if (!isWideScreen) {
                    val navItemColors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.primary,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Column {
                        if (playerState.currentItem != null && !playerState.isFullPlayerOpen) {
                            MiniPlayerBar(
                                playerState = playerState,
                                onExpand = { viewModel.playbackController.setFullPlayerOpen(true) },
                                onTogglePlayPause = { viewModel.playbackController.togglePlayPause() },
                                onNext = { viewModel.playbackController.skipNext() },
                                onClose = { viewModel.playbackController.stopAndClear() },
                                audioAnimationMode = settings.audioAnimationMode
                            )
                        }
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 0.dp,
                            shadowElevation = 0.dp
                        ) {
                            Column {
                                HorizontalDivider(
                                    thickness = 0.5.dp,
                                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
                                )
                                NavigationBar(
                                    containerColor = Color.Transparent,
                                    tonalElevation = 0.dp,
                                    windowInsets = WindowInsets(0, 0, 0, 0)
                                ) {
                                    val isWatch = currentDestination?.hasRoute<WatchRoute>() == true
                                    val isPlaylists = currentDestination?.hasRoute<PlaylistsRoute>() == true
                                    val isLibrary = currentDestination?.hasRoute<LibraryRoute>() == true
                                    val isCutter = currentDestination?.hasRoute<Mp3CutterRoute>() == true
                                    val isCached = currentDestination?.hasRoute<CachedRoute>() == true

                                    NavigationBarItem(
                                        selected = isWatch,
                                        onClick = { navigateTab(WatchRoute) },
                                        colors = navItemColors,
                                        icon = {
                                            Icon(
                                                if (isWatch) Icons.Rounded.Explore else Icons.Outlined.Explore,
                                                contentDescription = "Watch"
                                            )
                                        },
                                        label = { Text("Watch", style = MaterialTheme.typography.labelSmall) },
                                        modifier = Modifier.testTag("nav_watch")
                                    )
                                    NavigationBarItem(
                                        selected = isPlaylists,
                                        onClick = { navigateTab(PlaylistsRoute) },
                                        colors = navItemColors,
                                        icon = {
                                            Icon(
                                                if (isPlaylists) Icons.AutoMirrored.Rounded.PlaylistPlay else Icons.AutoMirrored.Outlined.PlaylistPlay,
                                                contentDescription = "Playlists"
                                            )
                                        },
                                        label = { Text("Playlists", style = MaterialTheme.typography.labelSmall) },
                                        modifier = Modifier.testTag("nav_playlists")
                                    )
                                    NavigationBarItem(
                                        selected = isLibrary,
                                        onClick = { navigateTab(LibraryRoute) },
                                        colors = navItemColors,
                                        icon = {
                                            Icon(
                                                if (isLibrary) Icons.Rounded.FolderCopy else Icons.Outlined.FolderCopy,
                                                contentDescription = "Library"
                                            )
                                        },
                                        label = { Text("Library", style = MaterialTheme.typography.labelSmall) },
                                        modifier = Modifier.testTag("nav_library")
                                    )
                                    NavigationBarItem(
                                        selected = isCutter,
                                        onClick = { navigateTab(Mp3CutterRoute) },
                                        colors = navItemColors,
                                        icon = {
                                            Icon(
                                                if (isCutter) Icons.Rounded.ContentCut else Icons.Outlined.ContentCut,
                                                contentDescription = "MP3 Cutter"
                                            )
                                        },
                                        label = { Text("Cutter", style = MaterialTheme.typography.labelSmall) },
                                        modifier = Modifier.testTag("nav_cutter")
                                    )
                                    NavigationBarItem(
                                        selected = isCached,
                                        onClick = { navigateTab(CachedRoute) },
                                        colors = navItemColors,
                                        icon = {
                                            BadgedBox(
                                                badge = {
                                                    if (cachedBadgeCount > 0) {
                                                        Badge(containerColor = MaterialTheme.colorScheme.primary) {
                                                            Text(
                                                                "$cachedBadgeCount",
                                                                color = MaterialTheme.colorScheme.onPrimary
                                                            )
                                                        }
                                                    }
                                                }
                                            ) {
                                                Icon(
                                                    if (isCached) Icons.Rounded.OfflinePin else Icons.Outlined.OfflinePin,
                                                    contentDescription = "Cached"
                                                )
                                            }
                                        },
                                        label = { Text("Cached", style = MaterialTheme.typography.labelSmall) },
                                        modifier = Modifier.testTag("nav_cached")
                                    )
                                }
                            }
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
                    val isPlaylists = currentDestination?.hasRoute<PlaylistsRoute>() == true
                    val isLibrary = currentDestination?.hasRoute<LibraryRoute>() == true
                    val isCutter = currentDestination?.hasRoute<Mp3CutterRoute>() == true
                    val isCached = currentDestination?.hasRoute<CachedRoute>() == true

                    val railColors = NavigationRailItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.primary,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    NavigationRail(
                        modifier = Modifier.fillMaxHeight(),
                        containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f)
                    ) {
                        NavigationRailItem(
                            selected = isWatch,
                            onClick = { navigateTab(WatchRoute) },
                            colors = railColors,
                            icon = {
                                Icon(
                                    if (isWatch) Icons.Rounded.Explore else Icons.Outlined.Explore,
                                    contentDescription = "Watch"
                                )
                            },
                            label = { Text("Watch") }
                        )
                        NavigationRailItem(
                            selected = isPlaylists,
                            onClick = { navigateTab(PlaylistsRoute) },
                            colors = railColors,
                            icon = {
                                Icon(
                                    if (isPlaylists) Icons.AutoMirrored.Rounded.PlaylistPlay else Icons.AutoMirrored.Outlined.PlaylistPlay,
                                    contentDescription = "Playlists"
                                )
                            },
                            label = { Text("Playlists") }
                        )
                        NavigationRailItem(
                            selected = isLibrary,
                            onClick = { navigateTab(LibraryRoute) },
                            colors = railColors,
                            icon = {
                                Icon(
                                    if (isLibrary) Icons.Rounded.FolderCopy else Icons.Outlined.FolderCopy,
                                    contentDescription = "Library"
                                )
                            },
                            label = { Text("Library") }
                        )
                        NavigationRailItem(
                            selected = isCutter,
                            onClick = { navigateTab(Mp3CutterRoute) },
                            colors = railColors,
                            icon = {
                                Icon(
                                    if (isCutter) Icons.Rounded.ContentCut else Icons.Outlined.ContentCut,
                                    contentDescription = "MP3 Cutter"
                                )
                            },
                            label = { Text("Cutter") }
                        )
                        NavigationRailItem(
                            selected = isCached,
                            onClick = { navigateTab(CachedRoute) },
                            colors = railColors,
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (cachedBadgeCount > 0) {
                                            Badge(containerColor = MaterialTheme.colorScheme.tertiary) {
                                                Text(
                                                    "$cachedBadgeCount",
                                                    color = MaterialTheme.colorScheme.onTertiary
                                                )
                                            }
                                        }
                                    }
                                ) {
                                    Icon(
                                        if (isCached) Icons.Rounded.OfflinePin else Icons.Outlined.OfflinePin,
                                        contentDescription = "Cached"
                                    )
                                }
                            },
                            label = { Text("Cached") }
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
                                    onSaveFromCache = viewModel::saveClipFromCache,
                                    onOpenSmartHear = viewModel::openSmartHearSheet,
                                    onToggleSearchAudioOnly = viewModel::setSearchYouTubeAudioOnly,
                                    onSearchYouTubeMusicAlternative = { viewModel.searchYouTubeMusicAlternative() },
                                    ytMusicProposals = ytMusicProposals,
                                    onFindYtMusicForClip = viewModel::proposeAndSearchYouTubeMusic,
                                    onCacheYtMusicProposal = viewModel::cacheProposedYouTubeMusicTrack,
                                    previouslyDownloadedIds = previouslyDownloadedBackupIds,
                                    watchState = watchState,
                                    allMediaMap = allMediaMap,
                                    watchedClips = watchedClips,
                                    cacheJobs = cacheJobs,
                                    isBatchMode = watchBatchMode,
                                    selectedBatchIds = selectedWatchBatchIds,
                                    onSearchOrUrlChange = viewModel::updateSearchOrUrlInput,
                                    onSubmitSearchOrUrl = viewModel::submitSearchOrUrl,
                                    onClearSearch = viewModel::clearYouTubeSearch,
                                    onRefreshFeeds = viewModel::refreshFeeds,
                                    onWatchClip = viewModel::watchClip,
                                    onWatchSavedEntity = viewModel::watchSavedEntity,
                                    onAddToPlaylist = viewModel::showPlaylistPickerForClip,
                                    onPlayOffline = { item ->
                                        viewModel.playbackController.playItem(item, audioOnly = false)
                                    },
                                    onPlayOfflineAudio = { item ->
                                        viewModel.playbackController.playItem(item, audioOnly = true)
                                    },
                                    onExtractOfflineAudio = viewModel::extractAudioFromItem,
                                    onExtractAudioFromClip = viewModel::extractAudioFromClip,
                                    onStreamCaptured = viewModel::onStreamCaptured,
                                    onRequestResolveStream = viewModel::ensureActiveStreamResolved,
                                    onOpenYouTubeSignIn = { showYouTubeSignInDialog = true },
                                    onImportLocalMedia = {
                                        importMediaLauncher.launch(arrayOf("video/*", "audio/*"))
                                    },
                                    onToggleBatchMode = viewModel::toggleWatchBatchMode,
                                    onToggleBatchClip = viewModel::toggleWatchBatchSelection,
                                    onSelectAllBatch = viewModel::selectAllWatchBatchClips,
                                    onClearBatchSelection = viewModel::clearWatchBatchSelection,
                                    onCacheClip = { clip -> viewModel.cacheClip(clip) },
                                    onCacheBatch = viewModel::cacheClipsBatch,
                                    onCancelCacheJob = viewModel::cancelCacheJob,
                                    onCancelAllCacheJobs = viewModel::cancelAllCacheJobs,
                                    onShareOffline = viewModel::shareMediaItem,
                                    onOpenPasteUrlSheet = { viewModel.openPasteExternalUrlSheet() },
                                    onCacheOnlyClip = { clip ->
                                        viewModel.cacheClip(
                                            clip = clip,
                                            autoSaveToStorage = false,
                                            autoExtractAudio = false
                                        )
                                    },
                                    onNextSearchPage = viewModel::nextSearchPage,
                                    onPreviousSearchPage = viewModel::previousSearchPage,
                                    onGoToSearchPage = viewModel::goToSearchPage,
                                    onMainPlayerStartedPlaying = viewModel::onMainPlayerStartedPlaying,
                                    onRemoveRecentSearch = viewModel::removeRecentSearch,
                                    onClearRecentSearches = viewModel::clearRecentSearches,
                                    onRepeatDownload = viewModel::repeatDownloadClip,
                                    onOpenCacheInfo = { clipId ->
                                        focusedDiagnosticClipId = clipId
                                        showCacheDiagnosticsDialog = true
                                    },
                                    playlists = playlists,
                                    keepScreenAwake = settings.keepScreenAwakeDuringPlayback,
                                    preferredDownloadQuality = settings.preferredDownloadQuality,
                                    onDownloadQualityChange = viewModel::setPreferredDownloadQuality,
                                    preferredMirrorOrigin = settings.preferredMirrorOrigin,
                                    onOpenMirrorHealthSheet = {
                                        showMirrorHealthSheet = true
                                        if (mirrorHealthResults.isEmpty() && !isProbingMirrors) {
                                            viewModel.runMirrorHealthCheck()
                                        }
                                    }
                                )
                            }

                            composable<PlaylistsRoute> {
                                PlaylistsScreen(
                                    playlists = playlists,
                                    openedPlaylist = openedPlaylist,
                                    openedPlaylistOrderedItems = openedPlaylistOrderedItems,
                                    offlineVideos = offlineVideos,
                                    offlineAudio = offlineAudio,
                                    cachedClips = cachedClips,
                                    allMedia = allMedia,
                                    onOpenPlaylist = viewModel::openPlaylistDetail,
                                    onCreatePlaylist = { name, desc ->
                                        viewModel.createPlaylist(name, desc)
                                    },
                                    onRenamePlaylist = { id, name, desc ->
                                        viewModel.renamePlaylist(id, name, desc)
                                    },
                                    onDeletePlaylist = viewModel::deletePlaylist,
                                    onAddMediaToPlaylist = { id, mediaIds, cachedClipsToAdd ->
                                        viewModel.assignClipsOrCachedToPlaylist(id, mediaIds, cachedClipsToAdd)
                                    },
                                    onRemoveFromPlaylist = viewModel::removeMediaFromPlaylist,
                                    onMoveTrackOrder = viewModel::movePlaylistTrackOrder,
                                    onMoveTrackToPosition = viewModel::movePlaylistTrackToPosition,
                                    onPlayItemsQueue = { items, audioOnly, idx, title ->
                                        val started = viewModel.playbackController.playQueue(
                                            items = items,
                                            audioOnly = audioOnly,
                                            startIndex = idx,
                                            playlistTitle = title
                                        )
                                        if (!started) {
                                            viewModel.notifyMessage("Download clips first or verify stream cache for offline playback")
                                        }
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
                                    filter = libraryFilter,
                                    searchQuery = librarySearch,
                                    selectedBatchIds = selectedBatchIds,
                                    onFilterChange = viewModel::setLibraryFilter,
                                    onSearchChange = viewModel::setLibrarySearch,
                                    onToggleBatchSelect = viewModel::toggleBatchItemSelection,
                                    onSelectAllBatch = viewModel::selectAllBatchItems,
                                    onClearBatch = viewModel::clearBatchSelection,
                                    onBatchExtractAudio = viewModel::batchExtractAudioSelected,
                                    onBatchAddToPlaylist = {
                                        viewModel.showPlaylistPickerForIds(selectedBatchIds.toList())
                                    },
                                    onBatchDelete = viewModel::batchDeleteSelected,
                                    onPlayOffline = { item, audioOnly ->
                                        viewModel.playbackController.playItem(item, audioOnly = audioOnly)
                                    },
                                    onExtractAudio = viewModel::extractAudioFromItem,
                                    onExportAudio = viewModel::exportAudioToDeviceMusic,
                                    onExportVideo = viewModel::exportVideoToDeviceMovies,
                                    onShareItem = viewModel::shareMediaItem,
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
                                    onMoveFolderTrackToPosition = viewModel::moveFolderTrackToPosition,
                                    onOpenPlaylistInTab = { playlistId ->
                                        viewModel.openPlaylistDetail(playlistId)
                                        navigateTab(PlaylistsRoute)
                                    },
                                    onCreatePlaylist = { name, desc, folderId ->
                                        viewModel.createPlaylist(name, desc, folderId = folderId)
                                    },
                                    onRenamePlaylist = viewModel::renamePlaylist,
                                    onMovePlaylistToFolder = viewModel::movePlaylistToFolder,
                                    onDeletePlaylist = viewModel::deletePlaylist,
                                    onShowPlaylistPickerForSingle = { id ->
                                        viewModel.showPlaylistPickerForIds(listOf(id))
                                    },
                                    onImportLocalMedia = {
                                        importMediaLauncher.launch(arrayOf("video/*", "audio/*"))
                                    },
                                    onOpenInMp3Cutter = { item ->
                                        viewModel.selectMediaForMp3Cutter(item)
                                        navigateTab(Mp3CutterRoute)
                                    },
                                    onLoadId3TagsForItem = viewModel::loadMp3Id3TagsForItem,
                                    onSaveId3Tags = viewModel::saveMp3Id3Tags,
                                    onPlayNext = { item ->
                                        viewModel.playNextInQueue(item, audioOnly = !item.isOfflineVideoAvailable)
                                    },
                                    onAddToQueue = { item ->
                                        viewModel.addItemToQueue(item, audioOnly = !item.isOfflineVideoAvailable)
                                    },
                                    onScanDeviceFolders = {
                                        viewModel.scanDeviceFoldersForOfflineMedia(treeUri = null)
                                    },
                                    isScanningFolders = isScanningFolders,
                                    onRepeatDownload = viewModel::repeatDownloadMediaItem,
                                    onAudioOnlyFallback = viewModel::downloadAudioOnlyFallbackMediaItem,
                                    cleanupCandidates = cleanupCandidates,
                                    onCleanupItems = viewModel::cleanupLibraryItems,
                                    onBatchConvertMissingAudio = viewModel::batchExtractAudioMissingFromVideos
                                )
                            }

                            composable<Mp3CutterRoute> {
                                Mp3CutterScreen(
                                    cutterState = mp3CutterState,
                                    allMedia = allMedia,
                                    onSelectSourceItem = viewModel::selectMediaForMp3Cutter,
                                    onImportDeviceFile = {
                                        importCutterMediaLauncher.launch(arrayOf("audio/*", "video/*"))
                                    },
                                    onCutAndSave = { startMs, endMs, outputTitle, artist, album, dest, fadeInMs, fadeOutMs ->
                                        viewModel.cutAndSaveMp3(
                                            startMs = startMs,
                                            endMs = endMs,
                                            outputTitle = outputTitle,
                                            artist = artist,
                                            album = album,
                                            destination = dest,
                                            fadeInMs = fadeInMs,
                                            fadeOutMs = fadeOutMs
                                        )
                                    },
                                    onRequestCustomSaveLocation = { startMs, endMs, outputTitle, artist, album, fadeInMs, fadeOutMs ->
                                        pendingCustomCutParams = PendingCutSaveRequest(
                                            startMs = startMs,
                                            endMs = endMs,
                                            outputTitle = outputTitle,
                                            artist = artist,
                                            album = album,
                                            fadeInMs = fadeInMs,
                                            fadeOutMs = fadeOutMs
                                        )
                                        val suggested = "${sanitizeMediaFileName(outputTitle.ifBlank { "Audio_Cut" }, "mp3_cut")}.mp3"
                                        createCutMp3Launcher.launch(suggested)
                                    },
                                    onSaveId3Tags = viewModel::saveMp3Id3Tags,
                                    onLoadId3TagsForItem = viewModel::loadMp3Id3TagsForItem,
                                    onExportToSystemTone = viewModel::exportMp3ToSystemTone,
                                    onOpenSoundSettings = viewModel::openSystemSoundSettings,
                                    onPlayOfflineAudio = { item ->
                                        viewModel.playbackController.playItem(item, audioOnly = true)
                                    },
                                    onShareAudio = { item ->
                                        viewModel.shareMediaItem(item, audioOnly = true)
                                    },
                                    onPauseMainPlayer = {
                                        viewModel.playbackController.pauseIfPlaying()
                                    }
                                )
                            }

                            composable<CachedRoute> {
                                CachedScreen(
                                    cachedClips = cachedClips,
                                    searchQuery = cachedSearchQuery,
                                    onSearchChange = viewModel::setCachedSearchQuery,
                                    onWatchClip = { clip ->
                                        viewModel.watchClip(clip)
                                        navigateTab(WatchRoute)
                                    },
                                    onPlayOffline = { item, audioOnly ->
                                        viewModel.playbackController.playItem(item, audioOnly = audioOnly)
                                    },
                                    onDownloadFromCache = { clip ->
                                        viewModel.saveClipFromCache(clip)
                                    },
                                    onExtractAudioFromClip = viewModel::extractAudioFromClip,
                                    onRemoveFromCache = viewModel::removeClipFromCache,
                                    onClearAllCache = viewModel::clearAllCache,
                                    onCacheClip = { clip -> viewModel.cacheClip(clip) },
                                    onCancelCacheJob = viewModel::cancelCacheJob,
                                    onCancelAllCacheJobs = viewModel::cancelAllCacheJobs,
                                    onShareOffline = viewModel::shareMediaItem,
                                    onExportVideoToMovies = viewModel::exportVideoToDeviceMovies,
                                    onPlayNext = { item ->
                                        viewModel.playNextInQueue(item, audioOnly = !item.isOfflineVideoAvailable)
                                    },
                                    onAddToQueue = { item ->
                                        viewModel.addItemToQueue(item, audioOnly = !item.isOfflineVideoAvailable)
                                    },
                                    storageUsageBreakdown = storageUsageBreakdown,
                                    onTogglePin = viewModel::togglePinCachedClip,
                                    onCleanOfflineDuplicates = viewModel::removeAlreadyOfflineFromCache,
                                    onRepeatDownload = viewModel::repeatDownloadClip,
                                    onAudioOnlyFallback = viewModel::downloadAudioOnlyFallback,
                                    ytMusicProposals = ytMusicProposals,
                                    onFindYtMusicForClip = { clip ->
                                        viewModel.proposeAndSearchYouTubeMusic(clip)
                                        navigateTab(WatchRoute)
                                    },
                                    onCacheYtMusicProposal = viewModel::cacheProposedYouTubeMusicTrack,
                                    onAddToPlaylist = { clip ->
                                        viewModel.showPlaylistPickerForIds(listOf(clip.id))
                                    },
                                    retryQueueEntries = retryQueueEntries,
                                    retryAutoResumeEnabled = retryAutoResumeEnabled,
                                    onToggleRetryAutoResume = viewModel::setRetryAutoResumeEnabled,
                                    onRetryAllQueued = viewModel::retryAllQueuedDownloads,
                                    onRetryQueuedEntry = viewModel::retryQueuedEntry,
                                    onRemoveQueuedRetry = viewModel::removeQueuedRetry,
                                    onClearRetryQueue = viewModel::clearRetryQueue,
                                    onOpenCacheInfo = { clipId ->
                                        focusedDiagnosticClipId = clipId
                                        showCacheDiagnosticsDialog = true
                                    },
                                    onHeavyItemClick = { heavy ->
                                        val media = allMediaMap[heavy.clipId]
                                        when (heavy.category) {
                                            StorageItemCategory.VIDEO -> if (media != null && media.isOfflineVideoAvailable) {
                                                viewModel.playbackController.playItem(media, audioOnly = false)
                                            } else {
                                                focusedDiagnosticClipId = heavy.clipId
                                                showCacheDiagnosticsDialog = true
                                            }
                                            StorageItemCategory.AUDIO -> if (media != null && media.isOfflineAudioAvailable) {
                                                viewModel.playbackController.playItem(media, audioOnly = true)
                                            } else {
                                                focusedDiagnosticClipId = heavy.clipId
                                                showCacheDiagnosticsDialog = true
                                            }
                                            StorageItemCategory.CACHE -> {
                                                focusedDiagnosticClipId = heavy.clipId
                                                showCacheDiagnosticsDialog = true
                                            }
                                        }
                                    },
                                    smartStoragePolicyEnabled = settings.smartStoragePolicyEnabled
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
                            audioAnimationMode = settings.audioAnimationMode,
                            modifier = Modifier.widthIn(max = 840.dp)
                        )
                    }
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
                    viewModel.playbackController.setAudioOnlyMode(audioOnly)
                },
                onCycleSpeed = {
                    val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
                    val idx = speeds.indexOf(playerState.playbackSpeed)
                    val next = speeds[(idx + 1) % speeds.size]
                    viewModel.playbackController.setPlaybackSpeed(next)
                },
                onToggleRepeat = { viewModel.playbackController.toggleRepeat() },
                onToggleShuffle = { viewModel.playbackController.toggleShuffle() },
                onOpenQueue = { showQueueSheet = true },
                isInPipMode = isInPipMode,
                onEnterPipMode = onEnterPipMode,
                onExportAudio = viewModel::exportAudioToDeviceMusic,
                onExportVideo = viewModel::exportVideoToDeviceMovies,
                onShareItem = viewModel::shareMediaItem,
                onConvertToMp3 = viewModel::extractAudioFromItem,
                audioQualityKbps = settings.audioQualityKbps,
                onStop = { viewModel.playbackController.stopAndClear() },
                audioAnimationMode = settings.audioAnimationMode,
                onAudioAnimationModeChange = viewModel::setAudioAnimationMode,
                audioVisualizerStyle = settings.audioVisualizerStyle,
                onAudioVisualizerStyleChange = viewModel::setAudioVisualizerStyle,
                turntableThemeId = settings.vinylTurntableTheme,
                onTurntableThemeChange = viewModel::setVinylTurntableTheme,
                sleepTimerState = sleepTimerState,
                equalizerEnabled = settings.equalizerEnabled,
                onOpenSleepTimer = { showSleepTimerSheet = true },
                onOpenEqualizer = { showEqualizerSheet = true },
                suggestionsState = offlineSuggestionsState,
                cacheJobs = cacheJobs,
                allMediaMap = allMediaMap,
                onToggleSuggestionsMode = { sameArtistOnly ->
                    playerState.currentItem?.let { current ->
                        viewModel.loadOfflinePlayerSuggestions(current, sameArtistOnly)
                    }
                },
                onRefreshSuggestions = {
                    playerState.currentItem?.let { current ->
                        viewModel.loadOfflinePlayerSuggestions(current, offlineSuggestionsState.sameArtistOnly)
                    }
                },
                onPrevSuggestionsPage = viewModel::prevOfflineSuggestionsPage,
                onNextSuggestionsPage = viewModel::nextOfflineSuggestionsPage,
                onWatchSuggestedClip = { clip ->
                    viewModel.playbackController.setFullPlayerOpen(false)
                    viewModel.watchClip(clip)
                    navigateTab(WatchRoute)
                },
                onCacheSuggestedClip = { clip ->
                    viewModel.cacheClip(
                        clip = clip,
                        autoSaveToStorage = false,
                        autoExtractAudio = false
                    )
                },
                onDownloadSuggestedClip = { clip ->
                    val status = AppCache.getClipCacheStatus(
                        context = view.context,
                        clipId = clip.id,
                        directStreamUrl = clip.directStreamUrl,
                        youtubeVideoId = clip.youtubeVideoId
                    )
                    if (status.isFullyCached) {
                        viewModel.requestSaveClipFromCache(clip)
                    } else {
                        viewModel.cacheClip(
                            clip = clip,
                            autoSaveToStorage = true,
                            autoExtractAudio = settings.autoExtractAudioOnDownload
                        )
                    }
                },
                onRepeatDownload = viewModel::repeatDownloadMediaItem,
                onAddToPlaylist = { mediaItem -> viewModel.showPlaylistPickerForIds(listOf(mediaItem.id)) }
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
            sleepTimerState = sleepTimerState,
            onDismiss = { showSettingsSheet = false },
            onThemeSelect = viewModel::setThemePreference,
            onAudioBitrateSelect = viewModel::setAudioQualityKbps,
            onAutoExtractAudioChange = viewModel::setAutoExtractAudio,
            onAudioAnimationModeSelect = viewModel::setAudioAnimationMode,
            onBackgroundPlaybackChange = viewModel::setBackgroundPlaybackEnabled,
            onKeepScreenAwakeChange = viewModel::setKeepScreenAwakeDuringPlayback,
            onAudioVisualizerStyleSelect = viewModel::setAudioVisualizerStyle,
            onVinylTurntableThemeSelect = viewModel::setVinylTurntableTheme,
            onDefaultStorageDestinationSelect = viewModel::setDefaultStorageDestination,
            onPickCustomStorageFolder = { pickDefaultStorageFolderLauncher.launch(null) },
            onClearCustomStorageFolder = viewModel::clearCustomDefaultStorageFolder,
            onAskStorageLocationBeforeDownloadChange = viewModel::setAskStorageLocationBeforeDownload,
            onOpenSleepTimer = {
                showSettingsSheet = false
                showSleepTimerSheet = true
            },
            onOpenEqualizer = {
                showSettingsSheet = false
                showEqualizerSheet = true
            },
            onCrossfadeSecondsSelect = viewModel::setCrossfadeSeconds,
            onPickFolderToScan = { pickScanFolderLauncher.launch(null) },
            isScanningFolders = isScanningFolders,
            onExportBackupToFile = {
                val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                exportBackupLauncher.launch("OfflineVideoTube_Backup_$stamp.json")
            },
            onExportBackupFolder = {
                exportBackupFolderLauncher.launch(null)
            },
            onImportBackupFromFile = {
                importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
            },
            isBackupBusy = isBackupBusy,
            backupStatusText = backupStatusText,
            onMaxCacheSizeGbSelect = viewModel::setMaxCacheSizeGb,
            onCacheAutoCleanupDaysSelect = viewModel::setCacheAutoCleanupDays,
            onRemoveFromCacheAfterDownloadChange = viewModel::setRemoveFromCacheAfterDownload,
            onSmartStoragePolicyChange = viewModel::setSmartStoragePolicyEnabled,
            storageUsageBreakdown = storageUsageBreakdown,
            githubUpdateRepo = settings.githubUpdateRepo,
            appUpdateState = appUpdateState,
            localApkUpdates = localApkUpdates,
            installedVersionName = BuildConfig.VERSION_NAME,
            installedVersionCode = BuildConfig.VERSION_CODE.toLong(),
            installedPackageName = BuildConfig.APPLICATION_ID,
            onSaveGithubRepo = viewModel::setGithubUpdateRepo,
            onCheckForUpdate = { repo -> viewModel.checkForGitHubUpdate(repo) },
            onDownloadUpdate = viewModel::downloadGitHubUpdate,
            onCancelUpdateDownload = viewModel::cancelApkDownload,
            onScanLocalApks = viewModel::scanLocalApkUpdates,
            onPickApkFile = {
                pickApkLauncher.launch(
                    arrayOf("application/vnd.android.package-archive", "application/octet-stream", "*/*")
                )
            },
            onInstallApk = viewModel::installReadyApk,
            onOpenReleasePage = viewModel::openUpdateReleasePage,
            onDismissUpdateStatus = viewModel::dismissUpdateStatus
        )
    }

    if (showSleepTimerSheet) {
        SleepTimerSheet(
            sleepTimerState = sleepTimerState,
            fadeOutEnabled = settings.sleepTimerFadeOut,
            onFadeOutChange = viewModel::setSleepTimerFadeOut,
            onStartTimer = viewModel::startSleepTimer,
            onCancelTimer = viewModel::cancelSleepTimer,
            onDismiss = { showSleepTimerSheet = false }
        )
    }

    if (showEqualizerSheet) {
        EqualizerSheet(
            settings = settings,
            onToggleEnabled = viewModel::setEqualizerEnabled,
            onSelectPreset = viewModel::applyEqualizerPreset,
            onBandChange = viewModel::setEqualizerBandLevel,
            onBassBoostChange = viewModel::setBassBoostStrength,
            onVirtualizerChange = viewModel::setVirtualizerStrength,
            onToggleLoudnessNormalization = viewModel::setLoudnessNormalizationEnabled,
            onDismiss = { showEqualizerSheet = false }
        )
    }

    if (showQueueSheet) {
        QueueSheet(
            playerState = playerState,
            onJumpToTrack = { idx -> viewModel.playbackController.jumpToQueueIndex(idx) },
            onMoveQueueItem = { from, to -> viewModel.playbackController.moveQueueItem(from, to) },
            onRemoveFromQueue = { idx -> viewModel.playbackController.removeFromQueue(idx) },
            onToggleShuffle = { viewModel.playbackController.toggleShuffle() },
            onToggleRepeat = { viewModel.playbackController.toggleRepeat() },
            onDismiss = { showQueueSheet = false }
        )
    }

    if (showMirrorHealthSheet) {
        MirrorHealthSheet(
            results = mirrorHealthResults,
            isProbing = isProbingMirrors,
            preferredMirrorOrigin = settings.preferredMirrorOrigin,
            customMirrors = settings.customMirrors,
            onRunCheck = viewModel::runMirrorHealthCheck,
            onSelectMirror = viewModel::setPreferredMirrorOrigin,
            onAddCustomMirror = viewModel::addCustomMirror,
            onRemoveCustomMirror = viewModel::removeCustomMirror,
            onDismiss = { showMirrorHealthSheet = false }
        )
    }

    if (pendingRestoredClips.isNotEmpty()) {
        val previouslyDownloadedCount = pendingRestoredClips.count { it.id in previouslyDownloadedBackupIds }
        AlertDialog(
            onDismissRequest = viewModel::dismissPendingRestoredClips,
            title = { Text("Load Permanent Files or Re-download?") },
            text = {
                Text(
                    buildString {
                        append("${pendingRestoredClips.size} restored clip${if (pendingRestoredClips.size == 1) "" else "s"} from your backup don't have linked offline files yet")
                        if (previouslyDownloadedCount > 0) {
                            append(" ($previouslyDownloadedCount marked as previously downloaded)")
                        }
                        append(". Choose your permanent OfflineVideoTube or backup folder to load them without re-downloading, or download them again.")
                    }
                )
            },
            confirmButton = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { pickScanFolderLauncher.launch(null) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("load_permanent_folder_restored_button")
                    ) {
                        Text("Load From Permanent Folder")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = viewModel::dismissPendingRestoredClips,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("keep_links_only_restored_button")
                        ) {
                            Text("Keep Links", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = viewModel::confirmDownloadPendingRestoredClips,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("confirm_redownload_restored_button")
                        ) {
                            Text("Download (${pendingRestoredClips.size})", maxLines = 1)
                        }
                    }
                }
            }
        )
    }

    duplicateDownloadPrompt?.let { prompt ->
        val existing = prompt.existingItem
        val savedFormats = buildList {
            if (existing.isOfflineVideoAvailable) add("Video")
            if (existing.isOfflineAudioAvailable) add("Audio")
        }.joinToString(" + ").ifBlank { "Saved" }
        val sourceLabel = existing.platformName.ifBlank { "Offline Library" }
        AlertDialog(
            onDismissRequest = viewModel::dismissDuplicateDownloadPrompt,
            title = { Text("Already Downloaded?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "This looks like a duplicate of a clip already saved in your library:",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = existing.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2
                            )
                            Text(
                                text = "${existing.channelName} • $sourceLabel • $savedFormats",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Text(
                        text = "Do you want to open the existing copy, cancel, or download it anyway?",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { viewModel.openExistingDuplicateItem(existing) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("duplicate_open_existing_button")
                    ) {
                        Text("Open Existing")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = viewModel::dismissDuplicateDownloadPrompt,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("duplicate_cancel_button")
                        ) {
                            Text("Cancel", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = viewModel::confirmDownloadDuplicateClip,
                            modifier = Modifier
                                .weight(1.2f)
                                .height(48.dp)
                                .testTag("duplicate_download_anyway_button")
                        ) {
                            Text("Download Anyway", maxLines = 1)
                        }
                    }
                }
            }
        )
    }

    storageLocationPromptClip?.let { clip ->
        StorageLocationSheet(
            clip = clip,
            defaultDestination = settings.defaultStorageDestination,
            customFolderLabel = settings.customStorageFolderLabel,
            onDismiss = viewModel::dismissStorageLocationPrompt,
            onConfirm = { destination, rememberChoice ->
                viewModel.onStorageDestinationChosen(clip, destination, rememberChoice)
            }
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

    if (externalUrlSheetState.isOpen) {
        PasteExternalUrlSheet(
            state = externalUrlSheetState,
            onUrlChange = viewModel::updatePasteExternalUrlInput,
            onLoadPreview = { viewModel.resolveExternalUrlPreview() },
            onWatch = {
                viewModel.watchResolvedExternalClip()
                navigateTab(WatchRoute)
            },
            onCache = { viewModel.cacheResolvedExternalClip() },
            onCacheAudioOnly = { viewModel.cacheAudioOnlyResolvedExternalClip() },
            onDownload = { viewModel.downloadResolvedExternalClip() },
            onDismiss = viewModel::dismissPasteExternalUrlSheet
        )
    }

    if (smartHearState.isSheetOpen) {
        SmartHearSheet(
            state = smartHearState,
            onDismiss = viewModel::dismissSmartHearSheet,
            onStartListening = viewModel::startSmartHearListening,
            onStopAndAnalyze = viewModel::stopSmartHearListeningAndAnalyze,
            onDescriptionChange = viewModel::updateSmartHearDescriptionInput,
            onSubmitDescription = viewModel::submitSmartHearDescription,
            onSelectMatch = { match, audioOnly ->
                viewModel.applySmartHearMatch(match, audioOnly)
                navigateTab(WatchRoute)
            }
        )
    }

    cacheLimitAlert?.let { alert ->
        AlertDialog(
            onDismissRequest = viewModel::dismissCacheLimitAlert,
            title = { Text("Cache Limit Reached (${alert.maxCacheSizeGb} GB)") },
            text = {
                Column {
                    Text(
                        "You have reached your ${alert.maxCacheSizeGb} GB stream cache limit (${formatBytes(alert.usedBytes)} currently cached)."
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (alert.alreadyOfflineCachedCount > 0) {
                            "To cache \"${alert.attemptedClipTitle}\", you must free cache space. You currently have ${alert.alreadyOfflineCachedCount} clip${if (alert.alreadyOfflineCachedCount == 1) "" else "s"} already saved offline in your Library that can be safely cleaned from the stream cache."
                        } else {
                            "To cache \"${alert.attemptedClipTitle}\", clean your temporary stream cache or download clips to your Library first."
                        }
                    )
                }
            },
            confirmButton = {
                if (alert.alreadyOfflineCachedCount > 0) {
                    Button(
                        onClick = {
                            viewModel.removeAlreadyOfflineFromCache()
                        },
                        modifier = Modifier.testTag("clean_offline_duplicates_alert_button")
                    ) {
                        Text("Clean ${alert.alreadyOfflineCachedCount} Saved")
                    }
                } else {
                    Button(
                        onClick = {
                            viewModel.dismissCacheLimitAlert()
                            navigateTab(CachedRoute)
                        },
                        modifier = Modifier.testTag("open_cache_from_alert_button")
                    ) {
                        Text("Manage Cache")
                    }
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            viewModel.clearAllCache()
                        },
                        modifier = Modifier.testTag("clear_all_cache_from_alert_button")
                    ) {
                        Text("Clear All")
                    }
                    TextButton(onClick = viewModel::dismissCacheLimitAlert) {
                        Text("Cancel")
                    }
                }
            }
        )
    }

    if (showCacheDiagnosticsDialog) {
        val diagContext = LocalContext.current
        val environmentHeader = remember(showCacheDiagnosticsDialog, diagContext) {
            AppErrorLogger.buildEnvironmentHeader(diagContext)
        }
        CacheDownloadDiagnosticsDialog(
            entries = cacheDiagnostics,
            appErrors = appErrorLogs,
            environmentHeader = environmentHeader,
            focusedClipId = focusedDiagnosticClipId,
            onRepeatDownload = { clipId ->
                viewModel.repeatDownloadById(clipId)
            },
            onSaveFromCache = { clipId ->
                viewModel.saveFromCacheById(clipId)
            },
            onClearLog = viewModel::clearCacheDiagnostics,
            onClearAppErrors = viewModel::clearAppErrorLogs,
            onDismiss = { showCacheDiagnosticsDialog = false }
        )
    }
}

private data class PendingCutSaveRequest(
    val startMs: Long,
    val endMs: Long,
    val outputTitle: String,
    val artist: String,
    val album: String,
    val fadeInMs: Long,
    val fadeOutMs: Long
)

