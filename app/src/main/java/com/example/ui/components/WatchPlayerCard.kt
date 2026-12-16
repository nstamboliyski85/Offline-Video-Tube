package com.example.ui.components

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Cached
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.MediaItemEntity
import com.example.data.model.PlaylistWithItems
import com.example.data.model.YouTubeFeedClip
import com.example.data.media.AppCache
import com.example.data.media.CacheJobState
import com.example.data.media.ClipCacheJob
import com.example.data.media.isValidLocalMediaFile
import com.example.data.remote.CapturedStreamKind
import com.example.data.remote.YouTubeFeedService
import com.example.data.remote.appendPoTokenIfMissing
import com.example.data.remote.classifyCapturedStreamCandidate
import com.example.data.remote.extractPoTokenFromUrl
import com.example.data.remote.sanitizeCapturedStreamUrl
import com.example.ui.theme.LocalExtendedColors
import java.io.File

enum class WebPlayerMode(val label: String, val shortLabel: String) {
    YOUTUBE_WEB("YouTube Web", "Web"),
    YOUTUBE_EMBED("YouTube Embed", "Embed");

    fun next(): WebPlayerMode = when (this) {
        YOUTUBE_WEB -> YOUTUBE_EMBED
        YOUTUBE_EMBED -> YOUTUBE_WEB
    }
}

@OptIn(UnstableApi::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WatchPlayerCard(
    clip: YouTubeFeedClip,
    savedEntity: MediaItemEntity?,
    onDownloadAudio: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onPlayOffline: (MediaItemEntity) -> Unit,
    onStreamCaptured: (String, String, String?, String?) -> Unit = { _, _, _, _ -> },
    isResolvingStream: Boolean = false,
    streamUserAgent: String? = null,
    streamCookieHeader: String? = null,
    streamBlockReason: String? = null,
    streamRequiresSignIn: Boolean = false,
    isYouTubeSignedIn: Boolean = false,
    autoPlayNonce: Long = 0L,
    onRequestResolveStream: () -> Unit = {},
    onOpenYouTubeSignIn: () -> Unit = {},
    onSaveFromCache: () -> Unit = {},
    activeCacheJob: ClipCacheJob? = null,
    onCacheOnly: () -> Unit = {},
    onCacheNow: () -> Unit = {},
    onCancelCache: () -> Unit = {},
    onRepeatDownload: () -> Unit = {},
    onShareOffline: (MediaItemEntity, Boolean) -> Unit = { _, _ -> },
    pauseExternalNonce: Long = 0L,
    onMainPlayerStartedPlaying: () -> Unit = {},
    onOpenCacheInfo: () -> Unit = {},
    playlists: List<PlaylistWithItems> = emptyList(),
    keepScreenAwake: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val extendedColors = LocalExtendedColors.current
    val localVideoFile = remember(savedEntity?.id, savedEntity?.localVideoPath) {
        savedEntity?.localVideoPath?.let(::File)
    }
    val durCheck = if (clip.id.startsWith("local_") || clip.id.startsWith("cut_")) 1L else clip.durationSeconds
    val isDownloaded = savedEntity?.isOfflineVideoAvailable == true &&
        isValidLocalMediaFile(localVideoFile, expectedDurationSeconds = durCheck, isAudioOnly = false)
    val isDownloadedBroken = savedEntity?.isOfflineVideoAvailable == true && !isDownloaded
    val isAudioDownloaded = savedEntity?.isOfflineAudioAvailable == true
    val activeDirectStream = if (!clip.youtubeVideoId.isNullOrBlank()) {
        clip.directStreamUrl
    } else {
        clip.directStreamUrl ?: savedEntity?.directStreamUrl
    }
    val cacheTick by AppCache.cacheUpdates.collectAsStateWithLifecycle()
    val cacheStatus = remember(clip.id, activeDirectStream, cacheTick) {
        AppCache.getClipCacheStatus(
            context = context,
            clipId = clip.id,
            directStreamUrl = activeDirectStream,
            youtubeVideoId = clip.youtubeVideoId
        )
    }
    val isFullyCached = cacheStatus.isFullyCached
    val isPartiallyCached = cacheStatus.isPartiallyCached
    val hasCapturedWebStream = remember(clip.id, clip.youtubeVideoId, cacheTick) {
        AppCache.hasWebPlayerCapturedStream(context, clip.id, clip.youtubeVideoId)
    }

    var playerStarted by remember(clip.id) { mutableStateOf(autoPlayNonce > 0L) }
    var exoError by remember(clip.id, activeDirectStream, autoPlayNonce) { mutableStateOf(false) }
    var autoRecoveredExoError by remember(clip.id, autoPlayNonce) { mutableStateOf(false) }
    var webError by remember(clip.id, autoPlayNonce) { mutableStateOf(false) }
    var forceWebPlayer by remember(clip.id, autoPlayNonce) { mutableStateOf(!clip.youtubeVideoId.isNullOrBlank()) }
    var pausedByOfflinePlayback by remember(clip.id) { mutableStateOf(false) }
    var isWebViewPausedByOffline by remember(clip.id) { mutableStateOf(false) }
    var lastHandledPauseNonce by remember(clip.id) { mutableLongStateOf(pauseExternalNonce) }
    var activeInlinePlayer by remember(clip.id) { mutableStateOf<ExoPlayer?>(null) }
    var activeWebView by remember(clip.id) { mutableStateOf<WebView?>(null) }
    var isFullscreenOnlinePlayer by remember(clip.id) { mutableStateOf(false) }
    var webPlayerMode by remember(clip.id) { mutableStateOf(WebPlayerMode.YOUTUBE_WEB) }
    var isFullscreenWebPlayer by remember(clip.id) { mutableStateOf(false) }

    LaunchedEffect(exoError, clip.youtubeVideoId, isDownloaded) {
        if (exoError && !isDownloaded && !clip.youtubeVideoId.isNullOrBlank() && !autoRecoveredExoError) {
            autoRecoveredExoError = true
            webError = false
            webPlayerMode = WebPlayerMode.YOUTUBE_WEB
            forceWebPlayer = true
        }
    }

    LaunchedEffect(clip.id, autoPlayNonce) {
        if (autoPlayNonce > 0L && !isDownloaded) {
            pausedByOfflinePlayback = false
            isWebViewPausedByOffline = false
            playerStarted = true
        }
    }

    LaunchedEffect(pauseExternalNonce) {
        if (pauseExternalNonce > lastHandledPauseNonce) {
            lastHandledPauseNonce = pauseExternalNonce
            pausedByOfflinePlayback = true
            activeInlinePlayer?.pause()
            activeWebView?.let { wv ->
                isWebViewPausedByOffline = true
                pauseWebViewMedia(wv)
            }
        }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .border(
                width = if (isDownloaded) 1.5.dp else 1.dp,
                color = if (isDownloaded) extendedColors.offlineReady.copy(alpha = 0.7f) else extendedColors.subtleBorder,
                shape = MaterialTheme.shapes.large
            ),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp
    ) {
        Column {
            // 16:9 Player Frame (Thumbnail preview until Play tapped; then ExoPlayer or WebView)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                if (playerStarted) {
                    IconButton(
                        onClick = {
                            activeInlinePlayer?.pause()
                            activeInlinePlayer?.seekTo(0L)
                            activeWebView?.let { pauseWebViewMedia(it) }
                            playerStarted = false
                        },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .zIndex(10f)
                            .padding(8.dp)
                            .testTag("watch_player_stop_button"),
                        colors = IconButtonDefaults.iconButtonColors(
                            containerColor = Color.Black.copy(alpha = 0.6f),
                            contentColor = Color.White
                        )
                    ) {
                        Icon(Icons.Rounded.Stop, contentDescription = "Stop playback")
                    }
                }

                when {
                    !playerStarted -> {
                        if (!clip.thumbnailUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = clip.thumbnailUrl,
                                contentDescription = clip.title,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.background.copy(alpha = 0.35f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                onClick = {
                                    if (isDownloaded && savedEntity != null) {
                                        onPlayOffline(savedEntity)
                                    } else {
                                        onMainPlayerStartedPlaying()
                                        pausedByOfflinePlayback = false
                                        isWebViewPausedByOffline = false
                                        playerStarted = true
                                        onRequestResolveStream()
                                    }
                                },
                                shape = androidx.compose.foundation.shape.CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .size(60.dp)
                                    .testTag("watch_card_play_trigger")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = if (isDownloaded) "Play offline" else "Watch clip",
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(32.dp)
                                    )
                                }
                            }
                        }
                    }

                    isDownloaded && savedEntity != null && (exoError || webError) -> {
                        AsyncImage(
                            model = clip.thumbnailUrl,
                            contentDescription = clip.title,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                        Button(
                            onClick = { onPlayOffline(savedEntity) },
                            modifier = Modifier.testTag("play_offline_fallback_button")
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Play Offline Copy")
                        }
                    }

                    !forceWebPlayer && isResolvingStream && activeDirectStream.isNullOrBlank() -> {
                        if (!clip.thumbnailUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = clip.thumbnailUrl,
                                contentDescription = clip.title,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.background.copy(alpha = 0.6f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(36.dp)
                                )
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = "Loading video stream...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                            }
                        }
                    }

                    !forceWebPlayer && !activeDirectStream.isNullOrBlank() && !exoError -> {
                        val inlinePlayer = remember(clip.id, activeDirectStream, streamUserAgent, streamCookieHeader) {
                            val streamHost = runCatching { Uri.parse(activeDirectStream).host.orEmpty() }.getOrDefault("")
                            val isYouTubeRelated = streamHost.equals("youtube.com", true) ||
                                streamHost.endsWith(".youtube.com", true) ||
                                streamHost.equals("googlevideo.com", true) ||
                                streamHost.endsWith(".googlevideo.com", true)
                            val isBrowserUa = streamUserAgent.isNullOrBlank() ||
                                streamUserAgent.contains("Mozilla/5.0", ignoreCase = true) ||
                                streamUserAgent.contains("AppleWebKit/", ignoreCase = true)
                            val registeredReferer = AppCache.getRegisteredReferer(context, clip.id)
                            val effectiveOrigin = registeredReferer?.let { ref ->
                                runCatching {
                                    val u = Uri.parse(ref)
                                    if (!u.scheme.isNullOrBlank() && !u.host.isNullOrBlank()) "${u.scheme}://${u.host}" else null
                                }.getOrNull()
                            } ?: if (streamUserAgent?.contains("Mobile", ignoreCase = true) == true) {
                                "https://m.youtube.com"
                            } else {
                                "https://www.youtube.com"
                            }
                            val isHlsStream = activeDirectStream.contains(".m3u8", ignoreCase = true) ||
                                activeDirectStream.contains("hls_playlist", ignoreCase = true)
                            val httpFactory = DefaultHttpDataSource.Factory()
                                .setAllowCrossProtocolRedirects(true)
                                .apply {
                                    if (!streamUserAgent.isNullOrBlank()) {
                                        setUserAgent(streamUserAgent)
                                    }
                                    val headers = mutableMapOf<String, String>()
                                    if (isYouTubeRelated && isBrowserUa) {
                                        headers["Referer"] = registeredReferer ?: "$effectiveOrigin/"
                                        headers["Origin"] = effectiveOrigin
                                    }
                                    if (!streamCookieHeader.isNullOrBlank() && (isBrowserUa || !isYouTubeRelated)) {
                                        headers["Cookie"] = streamCookieHeader
                                    }
                                    if (headers.isNotEmpty()) {
                                        setDefaultRequestProperties(headers)
                                    }
                                }
                            val simpleCache = AppCache.getInstance(context)
                            val cacheWriteSinkFactory = CacheDataSink.Factory()
                                .setCache(simpleCache)
                                .setFragmentSize(512L * 1024L)
                            val cacheDataSourceFactory = CacheDataSource.Factory()
                                .setCache(simpleCache)
                                .setUpstreamDataSourceFactory(httpFactory)
                                .setCacheWriteDataSinkFactory(cacheWriteSinkFactory)
                                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

                            if (!isHlsStream) {
                                AppCache.registerClipStream(
                                    context = context,
                                    clipId = clip.id,
                                    streamUrl = activeDirectStream,
                                    youtubeVideoId = clip.youtubeVideoId,
                                    userAgent = streamUserAgent,
                                    cookieHeader = streamCookieHeader
                                )
                            }

                            val mediaItem = MediaItem.Builder()
                                .setUri(activeDirectStream)
                                .apply {
                                    if (isHlsStream) {
                                        setMimeType(MimeTypes.APPLICATION_M3U8)
                                    } else {
                                        setCustomCacheKey(AppCache.cacheKeyForClip(clip.id))
                                    }
                                }
                                .build()
                            val loadControl = DefaultLoadControl.Builder()
                                .setBufferDurationsMs(15_000, 300_000, 1_500, 3_000)
                                .setPrioritizeTimeOverSizeThresholds(true)
                                .build()
                            ExoPlayer.Builder(context)
                                .setMediaSourceFactory(DefaultMediaSourceFactory(cacheDataSourceFactory))
                                .setLoadControl(loadControl)
                                .setAudioAttributes(
                                    AudioAttributes.Builder()
                                        .setUsage(C.USAGE_MEDIA)
                                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                                        .build(),
                                    true
                                )
                                .setHandleAudioBecomingNoisy(true)
                                .setWakeMode(C.WAKE_MODE_LOCAL)
                                .build()
                                .apply {
                                    addListener(object : Player.Listener {
                                        override fun onIsPlayingChanged(isPlaying: Boolean) {
                                            if (isPlaying) {
                                                pausedByOfflinePlayback = false
                                                onMainPlayerStartedPlaying()
                                            }
                                        }

                                        override fun onPlayerError(error: PlaybackException) {
                                            exoError = true
                                        }

                                        override fun onPlaybackStateChanged(playbackState: Int) {
                                            if (playbackState == Player.STATE_ENDED) {
                                                val err = AppCache.validateCachedClip(
                                                    context = context,
                                                    clipId = clip.id,
                                                    expectedDurationSeconds = clip.durationSeconds,
                                                    isAudioOnly = false,
                                                    directStreamUrl = activeDirectStream,
                                                    youtubeVideoId = clip.youtubeVideoId
                                                )
                                                if (err == null) {
                                                    AppCache.markClipFullyBuffered(context, clip.id)
                                                }
                                            }
                                            AppCache.notifyCacheChanged()
                                        }

                                        override fun onIsLoadingChanged(isLoading: Boolean) {
                                            if (!isLoading && bufferedPercentage >= 100 && duration > 0L) {
                                                val err = AppCache.validateCachedClip(
                                                    context = context,
                                                    clipId = clip.id,
                                                    expectedDurationSeconds = clip.durationSeconds,
                                                    isAudioOnly = false,
                                                    directStreamUrl = activeDirectStream,
                                                    youtubeVideoId = clip.youtubeVideoId
                                                )
                                                if (err == null) {
                                                    AppCache.markClipFullyBuffered(context, clip.id)
                                                }
                                            }
                                            AppCache.notifyCacheChanged()
                                        }
                                    })
                                    setMediaItem(mediaItem)
                                    prepare()
                                    playWhenReady = !pausedByOfflinePlayback
                                }
                        }

                        LaunchedEffect(inlinePlayer, autoPlayNonce) {
                            if (autoPlayNonce > 0L && !pausedByOfflinePlayback) {
                                if (inlinePlayer.playbackState == Player.STATE_ENDED) {
                                    inlinePlayer.seekTo(0L)
                                }
                                if (!inlinePlayer.isPlaying) {
                                    inlinePlayer.play()
                                }
                            }
                        }

                        LaunchedEffect(inlinePlayer, clip.id) {
                            while (true) {
                                delay(800L)
                                if (inlinePlayer.bufferedPercentage >= 100 && inlinePlayer.duration > 0L) {
                                    val err = AppCache.validateCachedClip(
                                        context = context,
                                        clipId = clip.id,
                                        expectedDurationSeconds = clip.durationSeconds,
                                        isAudioOnly = false,
                                        directStreamUrl = activeDirectStream,
                                        youtubeVideoId = clip.youtubeVideoId
                                    )
                                    if (err == null) {
                                        AppCache.markClipFullyBuffered(context, clip.id)
                                    }
                                }
                                AppCache.notifyCacheChanged()
                            }
                        }

                        DisposableEffect(inlinePlayer) {
                            activeInlinePlayer = inlinePlayer
                            onDispose {
                                if (activeInlinePlayer === inlinePlayer) {
                                    activeInlinePlayer = null
                                }
                                AppCache.notifyCacheChanged()
                                inlinePlayer.release()
                            }
                        }

                        AndroidView(
                            factory = { ctx ->
                                (LayoutInflater.from(ctx).inflate(R.layout.player_view_texture, null) as PlayerView).apply {
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                    player = inlinePlayer
                                    useController = true
                                    setShowPreviousButton(false)
                                    setShowNextButton(false)
                                    keepScreenOn = keepScreenAwake
                                    setFullscreenButtonClickListener {
                                        isFullscreenOnlinePlayer = true
                                    }
                                }
                            },
                            update = { view ->
                                if (view.player !== inlinePlayer) {
                                    view.player = inlinePlayer
                                }
                                view.setShowPreviousButton(false)
                                view.setShowNextButton(false)
                                view.keepScreenOn = keepScreenAwake
                                view.setFullscreenButtonClickListener {
                                    isFullscreenOnlinePlayer = true
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )

                        if (isFullscreenOnlinePlayer) {
                            Dialog(
                                onDismissRequest = { isFullscreenOnlinePlayer = false },
                                properties = DialogProperties(usePlatformDefaultWidth = false)
                            ) {
                                val dialogView = LocalView.current
                                DisposableEffect(keepScreenAwake) {
                                    dialogView.keepScreenOn = keepScreenAwake
                                    onDispose { dialogView.keepScreenOn = false }
                                }
                                Surface(
                                    modifier = Modifier.fillMaxSize(),
                                    color = Color.Black
                                ) {
                                    Box(modifier = Modifier.fillMaxSize()) {
                                        AndroidView(
                                            factory = { ctx ->
                                                (LayoutInflater.from(ctx).inflate(R.layout.player_view_texture, null) as PlayerView).apply {
                                                    layoutParams = ViewGroup.LayoutParams(
                                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                                        ViewGroup.LayoutParams.MATCH_PARENT
                                                    )
                                                    player = inlinePlayer
                                                    useController = true
                                                    setShowPreviousButton(false)
                                                    setShowNextButton(false)
                                                    keepScreenOn = keepScreenAwake
                                                    setFullscreenButtonClickListener {
                                                        isFullscreenOnlinePlayer = false
                                                    }
                                                }
                                            },
                                            update = { view ->
                                                if (view.player !== inlinePlayer) {
                                                    view.player = inlinePlayer
                                                }
                                                view.setShowPreviousButton(false)
                                                view.setShowNextButton(false)
                                                view.keepScreenOn = keepScreenAwake
                                                view.setFullscreenButtonClickListener {
                                                    isFullscreenOnlinePlayer = false
                                                }
                                            },
                                            modifier = Modifier.fillMaxSize()
                                        )

                                        IconButton(
                                            onClick = { isFullscreenOnlinePlayer = false },
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .statusBarsPadding()
                                                .padding(16.dp)
                                                .testTag("fullscreen_close_button"),
                                            colors = IconButtonDefaults.iconButtonColors(
                                                containerColor = Color.Black.copy(alpha = 0.6f),
                                                contentColor = Color.White
                                            )
                                        ) {
                                            Icon(Icons.Rounded.Close, contentDescription = "Exit fullscreen")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    streamBlockReason != null && !forceWebPlayer -> {
                        if (!clip.thumbnailUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = clip.thumbnailUrl,
                                contentDescription = clip.title,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.background.copy(alpha = 0.80f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(14.dp)
                            ) {
                                Text(
                                    text = streamBlockReason,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    textAlign = TextAlign.Center,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val isCacheActive = activeCacheJob?.isActive == true
                                    OutlinedButton(
                                        onClick = {
                                            when {
                                                isCacheActive -> onCancelCache()
                                                isFullyCached -> onSaveFromCache()
                                                else -> onCacheOnly()
                                            }
                                        },
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("watch_card_cache_blocked_button")
                                    ) {
                                        Icon(
                                            imageVector = if (isCacheActive) Icons.Rounded.Close else Icons.Rounded.Cached,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            when {
                                                isCacheActive -> "Caching ${activeCacheJob?.progressPercent ?: 0}%"
                                                isFullyCached -> "Save Cached"
                                                else -> "Cache Clip"
                                            }
                                        )
                                    }
                                    if (streamRequiresSignIn || (!clip.youtubeVideoId.isNullOrBlank() && !isYouTubeSignedIn)) {
                                        Button(
                                            onClick = onOpenYouTubeSignIn,
                                            modifier = Modifier
                                                .height(48.dp)
                                                .testTag("watch_card_signin_button")
                                        ) {
                                            Icon(
                                                Icons.Rounded.AccountCircle,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text("Sign in to YouTube")
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            onMainPlayerStartedPlaying()
                                            pausedByOfflinePlayback = false
                                            isWebViewPausedByOffline = false
                                            webError = false
                                            webPlayerMode = WebPlayerMode.YOUTUBE_WEB
                                            forceWebPlayer = true
                                        },
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("watch_card_try_web_button")
                                    ) {
                                        Text("Try Web Player")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            runCatching {
                                                context.startActivity(
                                                    Intent(Intent.ACTION_VIEW, Uri.parse(clip.sourceUrl))
                                                )
                                            }
                                        },
                                        modifier = Modifier.height(48.dp)
                                    ) {
                                        Icon(
                                            Icons.AutoMirrored.Rounded.OpenInNew,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text("Open Link")
                                    }
                                }
                            }
                        }
                    }

                    !webError -> {
                        val ytId = clip.youtubeVideoId
                        val youtubeEmbedUrl = if (!ytId.isNullOrBlank()) {
                            "https://www.youtube-nocookie.com/embed/$ytId?autoplay=1&playsinline=1&rel=0&modestbranding=1"
                        } else {
                            clip.embedUrl
                        }
                        val targetUrl = when {
                            webPlayerMode == WebPlayerMode.YOUTUBE_EMBED && !youtubeEmbedUrl.isNullOrBlank() -> youtubeEmbedUrl
                            webPlayerMode == WebPlayerMode.YOUTUBE_WEB && !ytId.isNullOrBlank() -> "https://m.youtube.com/watch?v=$ytId"
                            !clip.embedUrl.isNullOrBlank() -> clip.embedUrl
                            else -> clip.sourceUrl
                        }
                        val useIframeWrapper = (webPlayerMode == WebPlayerMode.YOUTUBE_EMBED || ytId.isNullOrBlank()) &&
                            !youtubeEmbedUrl.isNullOrBlank() &&
                            targetUrl == youtubeEmbedUrl

                        val mainHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
                        val webViewKey =
                            "${clip.id}_${webPlayerMode.name}_${targetUrl}_auth_${isYouTubeSignedIn}_nonce_${autoPlayNonce}"
                        val capturedOnce = remember(webViewKey) { java.util.concurrent.atomic.AtomicBoolean(false) }
                        val lastInterceptedStream = remember(webViewKey) { java.util.concurrent.atomic.AtomicReference<String?>(null) }
                        val capturedPoToken = remember(webViewKey) { java.util.concurrent.atomic.AtomicReference<String?>(null) }
                        val capturedRequestUa = remember(webViewKey) { java.util.concurrent.atomic.AtomicReference<String?>(YouTubeFeedService.MOBILE_USER_AGENT) }
                        val capturedReferer = remember(webViewKey) {
                            val defaultRef = when {
                                webPlayerMode == WebPlayerMode.YOUTUBE_WEB && !ytId.isNullOrBlank() -> "https://m.youtube.com/"
                                !ytId.isNullOrBlank() -> "https://www.youtube.com/"
                                else -> clip.sourceUrl
                            }
                            java.util.concurrent.atomic.AtomicReference<String?>(defaultRef)
                        }
                        val bestProgScore = remember(webViewKey) { java.util.concurrent.atomic.AtomicInteger(-1) }
                        val bestAdaptiveVideoScore = remember(webViewKey) { java.util.concurrent.atomic.AtomicInteger(-1) }
                        val bestAdaptiveAudioScore = remember(webViewKey) { java.util.concurrent.atomic.AtomicInteger(-1) }

                        val contextSynced = remember(webViewKey) { java.util.concurrent.atomic.AtomicBoolean(false) }

                        val expectedVidJs = org.json.JSONObject.quote(ytId ?: "")
                        val hookPlayEventsJs = remember(ytId) {
                            """
                            (function() {
                              var expectedVideoId = $expectedVidJs;
                              if (window.__offlineYtPlayHooked && window.__offlineYtExpectedVid === expectedVideoId) {
                                if (typeof window.__offlineYtScanStreams === 'function') {
                                  window.__offlineYtScanStreams();
                                }
                                return;
                              }
                              window.__offlineYtPlayHooked = true;
                              window.__offlineYtExpectedVid = expectedVideoId;
                              var reportedUrls = {};
                              var lastPrSignature = '';
                              var lastReportedPot = '';
                              function reportUrl(u) {
                                try {
                                  if (!u || typeof u !== 'string') return;
                                  if (u.indexOf('http') !== 0) return;
                                  if (reportedUrls[u]) return;
                                  reportedUrls[u] = true;
                                  AndroidPlaybackBridge.onNetworkUrl(u);
                                } catch (e) {}
                              }
                              function reportPoToken(p) {
                                try {
                                  if (!p || typeof p !== 'string') return;
                                  var clean = p.trim();
                                  if (clean.length < 16 || clean === lastReportedPot) return;
                                  lastReportedPot = clean;
                                  AndroidPlaybackBridge.onPoTokenCaptured(clean);
                                } catch (e) {}
                              }
                              function extractPoTokenFromBody(body) {
                                try {
                                  if (!body) return;
                                  var text = '';
                                  if (typeof body === 'string') {
                                    text = body;
                                  } else if (typeof ArrayBuffer !== 'undefined' && typeof TextDecoder !== 'undefined' && (body instanceof ArrayBuffer || ArrayBuffer.isView(body))) {
                                    text = new TextDecoder('utf-8').decode(body);
                                  }
                                  if (!text) return;
                                  var m = text.match(/"(?:poToken|pot)"\s*:\s*"([^"]{24,})"/);
                                  if (m && m[1]) {
                                    reportPoToken(m[1]);
                                  }
                                } catch (e) {}
                              }
                              function getPlayerJsUrl() {
                                try {
                                  if (window.ytcfg && typeof window.ytcfg.get === 'function') {
                                    var u1 = window.ytcfg.get('PLAYER_JS_URL');
                                    if (u1) return String(u1).replace(/\\\//g, '/');
                                  }
                                  if (window.ytcfg && window.ytcfg.data_ && window.ytcfg.data_.PLAYER_JS_URL) {
                                    return String(window.ytcfg.data_.PLAYER_JS_URL).replace(/\\\//g, '/');
                                  }
                                  var scripts = document.querySelectorAll('script[src*="/s/player/"]');
                                  if (scripts && scripts.length > 0) {
                                    return (scripts[0].getAttribute('src') || '').replace(/\\\//g, '/');
                                  }
                                  var baseScripts = document.querySelectorAll('script[src*="base.js"]');
                                  if (baseScripts && baseScripts.length > 0) {
                                    return (baseScripts[0].getAttribute('src') || '').replace(/\\\//g, '/');
                                  }
                                } catch (e) {}
                                return '';
                              }
                              function emitPlayerResponse(pr) {
                                try {
                                  if (!pr || !pr.streamingData) return;
                                  var vd = pr.videoDetails || {};
                                  if (expectedVideoId && vd.videoId && vd.videoId !== expectedVideoId) {
                                    return;
                                  }
                                  if (pr.serviceIntegrityDimensions && pr.serviceIntegrityDimensions.poToken) {
                                    reportPoToken(String(pr.serviceIntegrityDimensions.poToken));
                                  }
                                  scanStreamingData(pr.streamingData);
                                  var sd = pr.streamingData;
                                  var fmtLen = (sd.formats && sd.formats.length) ? sd.formats.length : 0;
                                  var adLen = (sd.adaptiveFormats && sd.adaptiveFormats.length) ? sd.adaptiveFormats.length : 0;
                                  if (fmtLen === 0 && adLen === 0) return;
                                  var pjs = getPlayerJsUrl();
                                  var sigKey = (vd.videoId || '') + '_' + fmtLen + '_' + adLen + '_' + pjs;
                                  if (sigKey === lastPrSignature) return;
                                  lastPrSignature = sigKey;
                                  var payload = JSON.stringify({
                                    videoDetails: vd,
                                    streamingData: sd
                                  });
                                  AndroidPlaybackBridge.onPlayerResponseJson(payload, pjs);
                                } catch (e) {}
                              }
                              function readVideoSrc(v) {
                                if (!v) return '';
                                var s = v.currentSrc || v.src || '';
                                if (!s) {
                                  var se = v.querySelector('source');
                                  if (se) s = se.src || '';
                                }
                                return s || '';
                              }
                              function scanStreamingData(sd) {
                                if (!sd) return;
                                try {
                                  var lists = [sd.formats, sd.adaptiveFormats];
                                  for (var i = 0; i < lists.length; i++) {
                                    var arr = lists[i];
                                    if (!arr || !arr.length) continue;
                                    for (var j = 0; j < arr.length; j++) {
                                      var f = arr[j];
                                      if (f && typeof f.url === 'string' && f.url.indexOf('http') === 0) {
                                        reportUrl(f.url);
                                      }
                                    }
                                  }
                                } catch (e) {}
                              }
                              window.__offlineYtScanStreams = function() {
                                try {
                                  if (window.performance && typeof window.performance.getEntriesByType === 'function') {
                                    var entries = window.performance.getEntriesByType('resource');
                                    for (var i = 0; i < entries.length; i++) {
                                      var name = entries[i] && entries[i].name;
                                      if (name && (name.indexOf('googlevideo.com') !== -1 || name.indexOf('/videoplayback') !== -1 || name.indexOf('.mp4') !== -1)) {
                                        reportUrl(name);
                                      }
                                    }
                                  }
                                  if (window.ytInitialPlayerResponse && window.ytInitialPlayerResponse.streamingData) {
                                    emitPlayerResponse(window.ytInitialPlayerResponse);
                                  }
                                  if (window.ytplayer && window.ytplayer.config && window.ytplayer.config.args && window.ytplayer.config.args.raw_player_response) {
                                    emitPlayerResponse(window.ytplayer.config.args.raw_player_response);
                                  }
                                  var mp = document.getElementById('movie_player');
                                  if (mp && typeof mp.getPlayerResponse === 'function') {
                                    var pr = mp.getPlayerResponse();
                                    if (pr && pr.streamingData) emitPlayerResponse(pr);
                                  }
                                } catch (e) {}
                              };
                              if (typeof window.fetch === 'function' && !window.__offlineYtFetchHooked) {
                                window.__offlineYtFetchHooked = true;
                                var origFetch = window.fetch;
                                window.fetch = function(input, init) {
                                  try {
                                    var u = (typeof input === 'string') ? input : (input && input.url);
                                    if (u && (u.indexOf('googlevideo.com') !== -1 || u.indexOf('/videoplayback') !== -1)) {
                                      reportUrl(u);
                                    }
                                    if (init && init.body) {
                                      extractPoTokenFromBody(init.body);
                                    } else if (input && typeof input === 'object') {
                                      if (typeof input.body === 'string') {
                                        extractPoTokenFromBody(input.body);
                                      } else if (typeof input.clone === 'function' && (!u || u.indexOf('youtube') !== -1)) {
                                        input.clone().text().then(extractPoTokenFromBody).catch(function(){});
                                      }
                                    }
                                  } catch (e) {}
                                  return origFetch.apply(this, arguments).then(function(resp) {
                                    try {
                                      var ru = resp && resp.url ? resp.url : '';
                                      if (ru.indexOf('/youtubei/v1/player') !== -1 && resp.clone) {
                                        resp.clone().json().then(function(j) {
                                          if (j && j.streamingData) emitPlayerResponse(j);
                                        }).catch(function(){});
                                      } else if (ru.indexOf('/youtubei/v1/att/') !== -1 && resp.clone) {
                                        resp.clone().text().then(extractPoTokenFromBody).catch(function(){});
                                      }
                                    } catch (e) {}
                                    return resp;
                                  });
                                };
                              }
                              if (window.XMLHttpRequest && !window.__offlineYtXhrHooked) {
                                window.__offlineYtXhrHooked = true;
                                var origOpen = window.XMLHttpRequest.prototype.open;
                                var origSend = window.XMLHttpRequest.prototype.send;
                                window.XMLHttpRequest.prototype.open = function(method, url) {
                                  try {
                                    this.__offlineYtUrl = (typeof url === 'string') ? url : '';
                                    if (typeof url === 'string' && (url.indexOf('googlevideo.com') !== -1 || url.indexOf('/videoplayback') !== -1)) {
                                      reportUrl(url);
                                    }
                                  } catch (e) {}
                                  return origOpen.apply(this, arguments);
                                };
                                window.XMLHttpRequest.prototype.send = function(body) {
                                  try {
                                    var xhr = this;
                                    if (body) {
                                      extractPoTokenFromBody(body);
                                    }
                                    if (xhr.__offlineYtUrl && !xhr.__offlineYtLoadBound) {
                                      if (xhr.__offlineYtUrl.indexOf('/youtubei/v1/player') !== -1) {
                                        xhr.__offlineYtLoadBound = true;
                                        xhr.addEventListener('load', function() {
                                          try {
                                            if (xhr.responseText) {
                                              var j = JSON.parse(xhr.responseText);
                                              if (j && j.streamingData) emitPlayerResponse(j);
                                            }
                                          } catch (e) {}
                                        });
                                      } else if (xhr.__offlineYtUrl.indexOf('/youtubei/v1/att/') !== -1) {
                                        xhr.__offlineYtLoadBound = true;
                                        xhr.addEventListener('load', function() {
                                          try {
                                            if (xhr.responseText) extractPoTokenFromBody(xhr.responseText);
                                          } catch (e) {}
                                        });
                                      }
                                    }
                                  } catch (e) {}
                                  return origSend.apply(this, arguments);
                                };
                              }
                              document.addEventListener('play', function(ev) {
                                try {
                                  var v = ev.target;
                                  window.__offlineYtScanStreams();
                                  AndroidPlaybackBridge.onMediaPlay(v && v.tagName === 'VIDEO' && !v.error ? readVideoSrc(v) : '');
                                } catch (e) {}
                              }, true);
                              ['playing', 'canplay', 'loadeddata', 'progress'].forEach(function(evtName) {
                                document.addEventListener(evtName, function(ev) {
                                  try {
                                    var v = ev.target;
                                    if (v && v.tagName === 'VIDEO' && !v.error && v.readyState >= 1) {
                                      window.__offlineYtScanStreams();
                                      AndroidPlaybackBridge.onStreamReady(readVideoSrc(v));
                                    }
                                  } catch (e) {}
                                }, true);
                              });
                              window.__offlineYtScanStreams();
                              if (!window.__offlineYtPollTimer) {
                                window.__offlineYtPollTimer = setInterval(function() {
                                  window.__offlineYtScanStreams();
                                }, 1500);
                              }
                            })();
                            """.trimIndent()
                        }

                        val webView = remember(webViewKey) {
                            runCatching {
                                WebView(context).apply {
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                    val cookieManager = CookieManager.getInstance()
                                    cookieManager.setAcceptCookie(true)
                                    cookieManager.setAcceptThirdPartyCookies(this, true)
                                    listOf(
                                        "https://www.youtube.com",
                                        "https://m.youtube.com",
                                        "https://youtube.com",
                                        "https://consent.youtube.com",
                                        "https://consent.google.com",
                                        "https://www.youtube-nocookie.com"
                                    ).forEach { domain ->
                                        cookieManager.setCookie(domain, "CONSENT=YES+cb.20210328-17-p0.en+FX+999; path=/")
                                        cookieManager.setCookie(domain, "SOCS=CAI; path=/")
                                    }
                                    cookieManager.flush()

                                    settings.apply {
                                        javaScriptEnabled = true
                                        domStorageEnabled = true
                                        databaseEnabled = true
                                        mediaPlaybackRequiresUserGesture = false
                                        cacheMode = WebSettings.LOAD_DEFAULT
                                        userAgentString = YouTubeFeedService.MOBILE_USER_AGENT
                                        setSupportZoom(true)
                                        builtInZoomControls = true
                                        displayZoomControls = false
                                        setSupportMultipleWindows(false)
                                        mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                                    }
                                    isFocusable = true
                                    isFocusableInTouchMode = true
                                    setOnTouchListener { v, event ->
                                        if (event.action == MotionEvent.ACTION_DOWN || event.action == MotionEvent.ACTION_MOVE) {
                                            v.parent?.requestDisallowInterceptTouchEvent(true)
                                        }
                                        false
                                    }
                                    webChromeClient = object : WebChromeClient() {
                                        override fun getDefaultVideoPoster(): android.graphics.Bitmap? {
                                            return android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)
                                        }
                                    }

                                    fun collectYouTubeCookies(fallbackUrl: String? = null): String? {
                                        return runCatching {
                                            cookieManager.flush()
                                            if (ytId != null) {
                                                listOfNotNull(
                                                    cookieManager.getCookie("https://www.youtube.com"),
                                                    cookieManager.getCookie("https://m.youtube.com"),
                                                    cookieManager.getCookie("https://youtube.com"),
                                                    fallbackUrl?.let { cookieManager.getCookie(it) }
                                                ).filter { it.isNotBlank() }.distinct().joinToString("; ").ifBlank { null }
                                            } else {
                                                listOfNotNull(
                                                    cookieManager.getCookie(clip.sourceUrl),
                                                    fallbackUrl?.let { cookieManager.getCookie(it) }
                                                ).filter { it.isNotBlank() }.distinct().joinToString("; ").ifBlank { null }
                                            }
                                        }.getOrNull()
                                    }

                                    fun processObservedWebUrl(
                                        rawUrl: String?,
                                        requestHeaders: Map<String, String>? = null
                                    ) {
                                        if (rawUrl.isNullOrBlank()) return
                                        val foundPot = extractPoTokenFromUrl(rawUrl)
                                        var potUpdated = false
                                        if (!foundPot.isNullOrBlank() && capturedPoToken.get() != foundPot) {
                                            capturedPoToken.set(foundPot)
                                            potUpdated = true
                                        }
                                        requestHeaders?.forEach { (k, v) ->
                                            if (k.equals("User-Agent", ignoreCase = true) && v.isNotBlank()) {
                                                capturedRequestUa.set(v)
                                            } else if (k.equals("Referer", ignoreCase = true) && v.isNotBlank()) {
                                                capturedReferer.set(v)
                                            }
                                        }

                                        val lower = rawUrl.lowercase()
                                        val isVideoPlayback = lower.contains("googlevideo.com") || lower.contains("/videoplayback")
                                        val effectivePot = foundPot ?: capturedPoToken.get()
                                        val effectiveUa = capturedRequestUa.get() ?: YouTubeFeedService.MOBILE_USER_AGENT
                                        val effectiveRef = capturedReferer.get()

                                        if (potUpdated || (isVideoPlayback && contextSynced.compareAndSet(false, true))) {
                                            mainHandler.post {
                                                val cookies = collectYouTubeCookies(rawUrl)
                                                AppCache.registerWebPlayerContext(
                                                    context = context,
                                                    clipId = clip.id,
                                                    youtubeVideoId = ytId,
                                                    poToken = effectivePot,
                                                    userAgent = effectiveUa,
                                                    cookieHeader = cookies,
                                                    refererUrl = effectiveRef
                                                )
                                                if (potUpdated) {
                                                    AppCache.recordWebCaptureEvent(
                                                        clipId = clip.id,
                                                        youtubeVideoId = ytId,
                                                        event = "WebView captured PO token (${effectivePot?.length ?: 0} chars)"
                                                    )
                                                }
                                            }
                                        }

                                        val candidate = classifyCapturedStreamCandidate(rawUrl) ?: return
                                        val urlWithPot = appendPoTokenIfMissing(candidate.cleanUrl, candidate.poToken ?: effectivePot)
                                        val cookies = collectYouTubeCookies(urlWithPot)

                                        when (candidate.kind) {
                                            CapturedStreamKind.PROGRESSIVE_VIDEO -> {
                                                lastInterceptedStream.set(urlWithPot)
                                                val prevScore = bestProgScore.get()
                                                if (candidate.qualityScore > prevScore &&
                                                    bestProgScore.compareAndSet(prevScore, candidate.qualityScore)
                                                ) {
                                                    mainHandler.post {
                                                        AppCache.registerClipStream(
                                                            context = context,
                                                            clipId = clip.id,
                                                            streamUrl = urlWithPot,
                                                            youtubeVideoId = ytId,
                                                            userAgent = effectiveUa,
                                                            cookieHeader = cookies,
                                                            refererUrl = effectiveRef,
                                                            poToken = candidate.poToken ?: effectivePot,
                                                            fromWebPlayer = true
                                                        )
                                                        AppCache.recordWebCaptureEvent(
                                                            clipId = clip.id,
                                                            youtubeVideoId = ytId,
                                                            event = "WebView captured progressive (itag=${candidate.itag ?: "?"}, ump=${candidate.hasUmpParam})"
                                                        )
                                                        if (capturedOnce.compareAndSet(false, true) || candidate.qualityScore > prevScore) {
                                                            onStreamCaptured(clip.id, urlWithPot, effectiveUa, cookies)
                                                        }
                                                    }
                                                }
                                            }
                                            CapturedStreamKind.ADAPTIVE_MP4_VIDEO,
                                            CapturedStreamKind.ADAPTIVE_WEBM_VIDEO -> {
                                                val isWebm = candidate.kind == CapturedStreamKind.ADAPTIVE_WEBM_VIDEO
                                                val rank = (if (!isWebm) 10_000 else 0) + candidate.qualityScore
                                                val prev = bestAdaptiveVideoScore.get()
                                                if (rank > prev && bestAdaptiveVideoScore.compareAndSet(prev, rank)) {
                                                    mainHandler.post {
                                                        AppCache.registerAdaptiveWebStreams(
                                                            context = context,
                                                            clipId = clip.id,
                                                            youtubeVideoId = ytId,
                                                            videoUrl = urlWithPot,
                                                            videoIsWebm = isWebm,
                                                            poToken = candidate.poToken ?: effectivePot,
                                                            userAgent = effectiveUa,
                                                            cookieHeader = cookies,
                                                            refererUrl = effectiveRef
                                                        )
                                                        AppCache.recordWebCaptureEvent(
                                                            clipId = clip.id,
                                                            youtubeVideoId = ytId,
                                                            event = "WebView captured adaptive video (itag=${candidate.itag ?: "?"}, webm=$isWebm, ump=${candidate.hasUmpParam})"
                                                        )
                                                    }
                                                } else if (!(candidate.poToken ?: effectivePot).isNullOrBlank()) {
                                                    mainHandler.post {
                                                        AppCache.registerAdaptiveWebStreams(
                                                            context = context,
                                                            clipId = clip.id,
                                                            youtubeVideoId = ytId,
                                                            poToken = candidate.poToken ?: effectivePot,
                                                            userAgent = effectiveUa,
                                                            cookieHeader = cookies,
                                                            refererUrl = effectiveRef
                                                        )
                                                    }
                                                }
                                            }
                                            CapturedStreamKind.ADAPTIVE_MP4_AUDIO,
                                            CapturedStreamKind.ADAPTIVE_WEBM_AUDIO -> {
                                                val isWebm = candidate.kind == CapturedStreamKind.ADAPTIVE_WEBM_AUDIO
                                                val rank = (if (!isWebm) 10_000 else 0) + candidate.qualityScore
                                                val prev = bestAdaptiveAudioScore.get()
                                                if (rank > prev && bestAdaptiveAudioScore.compareAndSet(prev, rank)) {
                                                    mainHandler.post {
                                                        AppCache.registerAdaptiveWebStreams(
                                                            context = context,
                                                            clipId = clip.id,
                                                            youtubeVideoId = ytId,
                                                            audioUrl = urlWithPot,
                                                            audioIsWebm = isWebm,
                                                            poToken = candidate.poToken ?: effectivePot,
                                                            userAgent = effectiveUa,
                                                            cookieHeader = cookies,
                                                            refererUrl = effectiveRef
                                                        )
                                                        AppCache.recordWebCaptureEvent(
                                                            clipId = clip.id,
                                                            youtubeVideoId = ytId,
                                                            event = "WebView captured adaptive audio (itag=${candidate.itag ?: "?"}, webm=$isWebm, ump=${candidate.hasUmpParam})"
                                                        )
                                                    }
                                                } else if (!(candidate.poToken ?: effectivePot).isNullOrBlank()) {
                                                    mainHandler.post {
                                                        AppCache.registerAdaptiveWebStreams(
                                                            context = context,
                                                            clipId = clip.id,
                                                            youtubeVideoId = ytId,
                                                            poToken = candidate.poToken ?: effectivePot,
                                                            userAgent = effectiveUa,
                                                            cookieHeader = cookies,
                                                            refererUrl = effectiveRef
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    fun tryCaptureStream(rawUrl: String?) {
                                        processObservedWebUrl(rawUrl, null)
                                    }

                                    addJavascriptInterface(
                                        object {
                                            @JavascriptInterface
                                            fun onMediaPlay(verifiedSrc: String?) {
                                                mainHandler.post {
                                                    forceWebPlayer = true
                                                    val candidate = verifiedSrc?.trim()?.takeIf { it.isNotBlank() }
                                                        ?: lastInterceptedStream.get()
                                                    tryCaptureStream(candidate)
                                                    pausedByOfflinePlayback = false
                                                    isWebViewPausedByOffline = false
                                                    onMainPlayerStartedPlaying()
                                                }
                                            }

                                            @JavascriptInterface
                                            fun onStreamReady(verifiedSrc: String?) {
                                                mainHandler.post {
                                                    val candidate = verifiedSrc?.trim()?.takeIf { it.isNotBlank() }
                                                        ?: lastInterceptedStream.get()
                                                    tryCaptureStream(candidate)
                                                }
                                            }

                                            @JavascriptInterface
                                            fun onNetworkUrl(url: String?) {
                                                processObservedWebUrl(url, null)
                                            }

                                            @JavascriptInterface
                                            fun onPoTokenCaptured(pot: String?) {
                                                val clean = pot?.trim()?.takeIf { it.length >= 16 } ?: return
                                                val changed = capturedPoToken.getAndSet(clean) != clean
                                                if (!changed) return
                                                mainHandler.post {
                                                    val cookies = collectYouTubeCookies(targetUrl)
                                                    val effectiveUa = capturedRequestUa.get() ?: YouTubeFeedService.MOBILE_USER_AGENT
                                                    val effectiveRef = capturedReferer.get()
                                                    AppCache.registerWebPlayerContext(
                                                        context = context,
                                                        clipId = clip.id,
                                                        youtubeVideoId = ytId,
                                                        poToken = clean,
                                                        userAgent = effectiveUa,
                                                        cookieHeader = cookies,
                                                        refererUrl = effectiveRef
                                                    )
                                                    AppCache.recordWebCaptureEvent(
                                                        clipId = clip.id,
                                                        youtubeVideoId = ytId,
                                                        event = "WebView captured PO token (${clean.length} chars)"
                                                    )
                                                }
                                            }

                                            @JavascriptInterface
                                            fun onPlayerResponseJson(jsonStr: String?, playerJsPath: String?) {
                                                if (jsonStr.isNullOrBlank()) return
                                                mainHandler.post {
                                                    AppCache.registerWebPlayerResponse(
                                                        context = context,
                                                        clipId = clip.id,
                                                        youtubeVideoId = ytId,
                                                        playerResponseJson = jsonStr,
                                                        playerJsPath = playerJsPath?.takeIf { it.isNotBlank() },
                                                        poToken = capturedPoToken.get(),
                                                        userAgent = capturedRequestUa.get() ?: YouTubeFeedService.MOBILE_USER_AGENT,
                                                        cookieHeader = collectYouTubeCookies(targetUrl),
                                                        refererUrl = capturedReferer.get()
                                                    )
                                                }
                                            }
                                        },
                                        "AndroidPlaybackBridge"
                                    )

                                    val autoConsentJs = """
                                        (function() {
                                          try {
                                            var btns = document.querySelectorAll('button, input[type="submit"], a[role="button"]');
                                            for (var i = 0; i < btns.length; i++) {
                                              var txt = (btns[i].innerText || btns[i].value || btns[i].getAttribute('aria-label') || '').toLowerCase().trim();
                                              if (txt === 'accept all' || txt === 'i agree' || txt === 'reject all' || txt.indexOf('accept all') !== -1 || txt.indexOf('i agree') !== -1) {
                                                btns[i].click();
                                                break;
                                              }
                                            }
                                            var consentForm = document.querySelector('form[action*="consent"]');
                                            if (consentForm) {
                                              var submitBtn = consentForm.querySelector('button, input[type="submit"]');
                                              if (submitBtn) submitBtn.click();
                                            }
                                          } catch (e) {}
                                        })();
                                    """.trimIndent()

                                    webViewClient = object : WebViewClient() {
                                        override fun onPageStarted(
                                            view: WebView?,
                                            url: String?,
                                            favicon: android.graphics.Bitmap?
                                        ) {
                                            super.onPageStarted(view, url, favicon)
                                            if (!url.isNullOrBlank() && !url.startsWith("about:") && !url.startsWith("data:")) {
                                                capturedReferer.set(url)
                                            }
                                            view?.evaluateJavascript(hookPlayEventsJs, null)
                                        }

                                        override fun doUpdateVisitedHistory(
                                            view: WebView?,
                                            url: String?,
                                            isReload: Boolean
                                        ) {
                                            super.doUpdateVisitedHistory(view, url, isReload)
                                            if (!url.isNullOrBlank() && !url.startsWith("about:") && !url.startsWith("data:")) {
                                                capturedReferer.set(url)
                                            }
                                            view?.evaluateJavascript(hookPlayEventsJs, null)
                                        }

                                        override fun onPageFinished(view: WebView?, url: String?) {
                                            super.onPageFinished(view, url)
                                            if (!url.isNullOrBlank() && !url.startsWith("about:") && !url.startsWith("data:")) {
                                                capturedReferer.set(url)
                                            }
                                            view?.evaluateJavascript(hookPlayEventsJs, null)
                                            view?.evaluateJavascript(autoConsentJs, null)
                                            if (isWebViewPausedByOffline && view != null) {
                                                pauseWebViewMedia(view)
                                            }
                                        }

                                        override fun onLoadResource(view: WebView?, url: String?) {
                                            super.onLoadResource(view, url)
                                            processObservedWebUrl(url, null)
                                        }

                                        override fun shouldInterceptRequest(
                                            view: WebView?,
                                            request: WebResourceRequest?
                                        ): WebResourceResponse? {
                                            request?.url?.toString()?.let { raw ->
                                                processObservedWebUrl(raw, request.requestHeaders)
                                            }
                                            return super.shouldInterceptRequest(view, request)
                                        }

                                        override fun onReceivedError(
                                            view: WebView?,
                                            request: WebResourceRequest?,
                                            error: WebResourceError?
                                        ) {
                                            if (request?.isForMainFrame == true) {
                                                mainHandler.post { webError = true }
                                            }
                                        }

                                        override fun onReceivedHttpError(
                                            view: WebView?,
                                            request: WebResourceRequest?,
                                            errorResponse: WebResourceResponse?
                                        ) {
                                            val code = errorResponse?.statusCode ?: 0
                                            if (request?.isForMainFrame == true && code >= 400) {
                                                mainHandler.post { webError = true }
                                            }
                                        }

                                        override fun onRenderProcessGone(
                                            view: WebView?,
                                            detail: android.webkit.RenderProcessGoneDetail?
                                        ): Boolean {
                                            runCatching {
                                                (view?.parent as? ViewGroup)?.removeView(view)
                                                view?.destroy()
                                            }
                                            mainHandler.post { webError = true }
                                            return true
                                        }
                                    }

                                    if (useIframeWrapper) {
                                        val embedHtml = """
                                            <!DOCTYPE html>
                                            <html>
                                              <body style="margin:0;padding:0;background:#0B0C0E;overflow:hidden;">
                                                <iframe
                                                  width="100%"
                                                  height="100%"
                                                  style="position:fixed;top:0;left:0;width:100%;height:100%;border:0;"
                                                  src="$targetUrl"
                                                  referrerpolicy="strict-origin-when-cross-origin"
                                                  allow="accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture; web-share"
                                                  allowfullscreen>
                                                </iframe>
                                              </body>
                                            </html>
                                        """.trimIndent()
                                        val baseOrigin = when {
                                            targetUrl.contains("vimeo.com") -> "https://player.vimeo.com"
                                            targetUrl.contains("youtube") -> "https://www.youtube.com/"
                                            else -> "https://${context.packageName}/"
                                        }
                                        loadDataWithBaseURL(baseOrigin, embedHtml, "text/html", "utf-8", null)
                                    } else {
                                        loadUrl(targetUrl)
                                    }
                                }
                            }.getOrNull()
                        }

                        if (webView == null) {
                            LaunchedEffect(webViewKey) {
                                webError = true
                            }
                        } else {
                            DisposableEffect(webViewKey) {
                                activeWebView = webView
                                onDispose {
                                    if (activeWebView === webView) {
                                        activeWebView = null
                                    }
                                    runCatching {
                                        webView.removeJavascriptInterface("AndroidPlaybackBridge")
                                        webView.webChromeClient = null
                                        webView.stopLoading()
                                        webView.onPause()
                                        (webView.parent as? ViewGroup)?.removeView(webView)
                                        webView.removeAllViews()
                                        webView.destroy()
                                    }
                                }
                            }

                            Box(modifier = Modifier.fillMaxSize()) {
                                if (!isFullscreenWebPlayer) {
                                    AndroidView(
                                        factory = {
                                            (webView.parent as? ViewGroup)?.removeView(webView)
                                            webView
                                        },
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }

                                // WebPlayer Controls Overlay: Expand + Mode Switcher + YouTube Sign-In
                                Row(
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .zIndex(10f)
                                        .padding(8.dp)
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        onClick = { isFullscreenWebPlayer = true },
                                        shape = RoundedCornerShape(999.dp),
                                        color = Color.Black.copy(alpha = 0.65f),
                                        contentColor = Color.White,
                                        modifier = Modifier.testTag("web_player_fullscreen_button")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(Icons.Rounded.Fullscreen, contentDescription = "Expand Web Player", modifier = Modifier.size(16.dp))
                                            Text("Expand", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                    if (!ytId.isNullOrBlank()) {
                                        Surface(
                                            onClick = { webPlayerMode = webPlayerMode.next() },
                                            shape = RoundedCornerShape(999.dp),
                                            color = Color.Black.copy(alpha = 0.65f),
                                            contentColor = Color.White,
                                            modifier = Modifier.testTag("web_player_mode_switch_button")
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(Icons.Rounded.SwapHoriz, contentDescription = "Switch web player mode", modifier = Modifier.size(16.dp))
                                                Text(
                                                    text = webPlayerMode.shortLabel,
                                                    style = MaterialTheme.typography.labelSmall
                                                )
                                            }
                                        }
                                        if (!isYouTubeSignedIn) {
                                            Surface(
                                                onClick = onOpenYouTubeSignIn,
                                                shape = RoundedCornerShape(999.dp),
                                                color = Color.Black.copy(alpha = 0.65f),
                                                contentColor = Color.White,
                                                modifier = Modifier.testTag("web_player_signin_button")
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Icon(Icons.Rounded.AccountCircle, contentDescription = "Sign in to YouTube", modifier = Modifier.size(16.dp))
                                                    Text("Sign in", style = MaterialTheme.typography.labelSmall)
                                                }
                                            }
                                        }
                                        if (hasCapturedWebStream) {
                                            Surface(
                                                shape = RoundedCornerShape(999.dp),
                                                color = extendedColors.offlineReady.copy(alpha = 0.88f),
                                                contentColor = Color.Black,
                                                modifier = Modifier.testTag("web_player_stream_captured_badge")
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Icon(Icons.Rounded.CheckCircle, contentDescription = "Stream captured", modifier = Modifier.size(14.dp))
                                                    Text("Captured", style = MaterialTheme.typography.labelSmall)
                                                }
                                            }
                                        }
                                    }
                                }

                                if (isWebViewPausedByOffline) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.78f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            modifier = Modifier.padding(16.dp)
                                        ) {
                                            Text(
                                                text = "Paused while offline player is active",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onBackground,
                                                textAlign = TextAlign.Center
                                            )
                                            Spacer(Modifier.height(10.dp))
                                            Button(
                                                onClick = {
                                                    onMainPlayerStartedPlaying()
                                                    pausedByOfflinePlayback = false
                                                    isWebViewPausedByOffline = false
                                                    resumeWebViewMedia(webView)
                                                },
                                                modifier = Modifier
                                                    .height(48.dp)
                                                    .testTag("watch_card_resume_web_button")
                                            ) {
                                                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                                                Spacer(Modifier.width(6.dp))
                                                Text("Resume Here")
                                            }
                                        }
                                    }
                                }
                            }

                            if (isFullscreenWebPlayer) {
                                Dialog(
                                    onDismissRequest = { isFullscreenWebPlayer = false },
                                    properties = DialogProperties(usePlatformDefaultWidth = false)
                                ) {
                                    val dialogView = LocalView.current
                                    DisposableEffect(keepScreenAwake) {
                                        dialogView.keepScreenOn = keepScreenAwake
                                        onDispose { dialogView.keepScreenOn = false }
                                    }
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .statusBarsPadding()
                                            .navigationBarsPadding(),
                                        color = Color.Black
                                    ) {
                                        Column(modifier = Modifier.fillMaxSize()) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .background(Color(0xFF141416))
                                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    modifier = Modifier
                                                        .weight(1f, fill = false)
                                                        .horizontalScroll(rememberScrollState())
                                                ) {
                                                    if (!ytId.isNullOrBlank()) {
                                                        WebPlayerMode.entries.forEach { mode ->
                                                            FilterChip(
                                                                selected = webPlayerMode == mode,
                                                                onClick = { webPlayerMode = mode },
                                                                label = { Text(mode.shortLabel, color = Color.White) },
                                                                colors = FilterChipDefaults.filterChipColors(
                                                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                                                )
                                                            )
                                                        }
                                                    } else {
                                                        Text(
                                                            text = "Web Player",
                                                            style = MaterialTheme.typography.titleSmall,
                                                            color = Color.White,
                                                            modifier = Modifier.padding(start = 6.dp)
                                                        )
                                                    }
                                                }
                                                Row(
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    if (!ytId.isNullOrBlank() && !isYouTubeSignedIn) {
                                                        OutlinedButton(onClick = onOpenYouTubeSignIn) {
                                                            Icon(
                                                                Icons.Rounded.AccountCircle,
                                                                contentDescription = null,
                                                                tint = Color.White,
                                                                modifier = Modifier.size(16.dp)
                                                            )
                                                            Spacer(Modifier.width(4.dp))
                                                            Text("Sign in", color = Color.White)
                                                        }
                                                    }
                                                    IconButton(
                                                        onClick = { isFullscreenWebPlayer = false },
                                                        modifier = Modifier.testTag("web_player_fullscreen_close")
                                                    ) {
                                                        Icon(Icons.Rounded.Close, contentDescription = "Close fullscreen web player", tint = Color.White)
                                                    }
                                                }
                                            }
                                            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                                AndroidView(
                                                    factory = {
                                                        (webView.parent as? ViewGroup)?.removeView(webView)
                                                        webView
                                                    },
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        AsyncImage(
                            model = clip.thumbnailUrl,
                            contentDescription = clip.title,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.background.copy(alpha = 0.72f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(16.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.WifiOff,
                                    contentDescription = "Offline",
                                    tint = MaterialTheme.colorScheme.onBackground,
                                    modifier = Modifier.size(28.dp)
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "Online stream unavailable",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Spacer(Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (savedEntity != null && isDownloaded) {
                                        Button(
                                            onClick = { onPlayOffline(savedEntity) },
                                            modifier = Modifier.height(48.dp)
                                        ) {
                                            Text("Play Offline Copy")
                                        }
                                    }
                                    if (!clip.youtubeVideoId.isNullOrBlank() && !isYouTubeSignedIn) {
                                        Button(
                                            onClick = onOpenYouTubeSignIn,
                                            modifier = Modifier
                                                .height(48.dp)
                                                .testTag("watch_card_signin_button")
                                        ) {
                                            Icon(
                                                Icons.Rounded.AccountCircle,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text("Sign in to YouTube")
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            onMainPlayerStartedPlaying()
                                            pausedByOfflinePlayback = false
                                            isWebViewPausedByOffline = false
                                            exoError = false
                                            webError = false
                                            webPlayerMode = WebPlayerMode.YOUTUBE_WEB
                                            forceWebPlayer = true
                                        },
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("watch_card_embed_mode_button")
                                    ) {
                                        Text("Open Web Player")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            onMainPlayerStartedPlaying()
                                            pausedByOfflinePlayback = false
                                            isWebViewPausedByOffline = false
                                            exoError = false
                                            webError = false
                                            forceWebPlayer = false
                                            onRequestResolveStream()
                                        },
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("watch_card_retry_button")
                                    ) {
                                        Text("Retry")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            runCatching {
                                                context.startActivity(
                                                    Intent(Intent.ACTION_VIEW, Uri.parse(clip.sourceUrl))
                                                )
                                            }
                                        },
                                        modifier = Modifier.height(48.dp)
                                    ) {
                                        Icon(
                                            Icons.AutoMirrored.Rounded.OpenInNew,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text("Open Link")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Metadata + Quick Action Pills
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = clip.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Text(
                                    text = clip.platformName.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = clip.channelName,
                                style = MaterialTheme.typography.bodySmall,
                                color = extendedColors.mutedText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    val isBatchJobActive = activeCacheJob?.isActive == true
                    val isBatchJobFailed = activeCacheJob?.state == CacheJobState.FAILED
                    val hasStatusBadge = isDownloaded || isAudioDownloaded || isFullyCached ||
                        isPartiallyCached || isBatchJobActive || isBatchJobFailed
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (hasStatusBadge) {
                            Spacer(Modifier.width(8.dp))
                            val badgeColor = when {
                                isBatchJobFailed -> MaterialTheme.colorScheme.error
                                (isPartiallyCached || isBatchJobActive) && !isDownloaded && !isFullyCached -> extendedColors.scheduledAmber
                                else -> extendedColors.offlineReady
                            }
                            Surface(
                                onClick = onOpenCacheInfo,
                                shape = RoundedCornerShape(8.dp),
                                color = badgeColor.copy(alpha = 0.16f),
                                modifier = Modifier.testTag("watch_card_cache_info_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Rounded.CheckCircle,
                                        contentDescription = "Cache & download status info",
                                        tint = badgeColor,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = when {
                                            isBatchJobFailed -> "CACHE FAILED"
                                            isDownloaded -> "SAVED FROM CACHE"
                                            isAudioDownloaded -> "MP3/AUDIO"
                                            isBatchJobActive && activeCacheJob?.state == CacheJobState.EXPORTING -> "SAVING MP4"
                                            isBatchJobActive && activeCacheJob?.state == CacheJobState.EXTRACTING_AUDIO -> "EXTRACTING MP3"
                                            isBatchJobActive -> "CACHING ${activeCacheJob?.progressPercent ?: 0}%"
                                            isFullyCached -> "CACHED 100%"
                                            else -> "CACHING ${cacheStatus.progressPercent}%"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = badgeColor
                                    )
                                }
                            }
                        } else {
                            IconButton(
                                onClick = onOpenCacheInfo,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("watch_card_cache_info_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Info,
                                    contentDescription = "Cache & download status info",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }

                if (activeCacheJob?.isActive == true) {
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { (activeCacheJob.progressPercent / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                    )
                }

                Spacer(Modifier.height(14.dp))

                // Quick Access Buttons Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val isBatchJobActive = activeCacheJob?.isActive == true
                    if (!isDownloaded && !isFullyCached && !isBatchJobActive) {
                        QuickActionPill(
                            icon = Icons.Rounded.Cached,
                            label = "Cache",
                            highlighted = isPartiallyCached,
                            enabled = true,
                            onClick = onCacheOnly,
                            testTag = "quick_cache_only_button"
                        )
                    }

                    QuickActionPill(
                        icon = when {
                            isDownloaded -> Icons.Rounded.PlayArrow
                            isBatchJobActive -> Icons.Rounded.Close
                            isDownloadedBroken -> Icons.Rounded.Refresh
                            isFullyCached -> Icons.Rounded.Download
                            else -> Icons.Rounded.Download
                        },
                        label = when {
                            isDownloaded -> "Watch Offline"
                            isBatchJobActive -> "Caching ${activeCacheJob?.progressPercent ?: 0}% (Cancel)"
                            isDownloadedBroken -> "Repeat Download"
                            isFullyCached -> "Download (From Cache)"
                            else -> "Download"
                        },
                        highlighted = isFullyCached || isDownloaded || isBatchJobActive || isDownloadedBroken,
                        enabled = true,
                        onClick = {
                            when {
                                isDownloaded && savedEntity != null -> onPlayOffline(savedEntity)
                                isBatchJobActive -> onCancelCache()
                                isDownloadedBroken -> onRepeatDownload()
                                isFullyCached -> onSaveFromCache()
                                else -> onCacheNow()
                            }
                        },
                        testTag = "quick_save_video_button"
                    )

                    if (isDownloaded && !clip.id.startsWith("local_") && !clip.id.startsWith("cut_") && !isBatchJobActive) {
                        QuickActionPill(
                            icon = Icons.Rounded.Refresh,
                            label = "Re-download",
                            highlighted = false,
                            enabled = true,
                            onClick = onRepeatDownload,
                            testTag = "quick_repeat_download_button"
                        )
                    }

                    QuickActionPill(
                        icon = Icons.Rounded.Headphones,
                        label = if (isAudioDownloaded) "Listen Audio" else "MP3 / Audio",
                        highlighted = isAudioDownloaded,
                        enabled = isAudioDownloaded || isDownloaded || isFullyCached,
                        onClick = onDownloadAudio,
                        testTag = "quick_save_audio_button"
                    )

                    if (isDownloaded && savedEntity != null) {
                        QuickActionPill(
                            icon = Icons.Rounded.Share,
                            label = "Share Video",
                            highlighted = false,
                            onClick = { onShareOffline(savedEntity, false) },
                            testTag = "quick_share_video_button"
                        )
                    } else if (isAudioDownloaded && savedEntity != null) {
                        QuickActionPill(
                            icon = Icons.Rounded.Share,
                            label = "Share Audio",
                            highlighted = false,
                            onClick = { onShareOffline(savedEntity, true) },
                            testTag = "quick_share_audio_button"
                        )
                    }

                    val isInAnyPlaylist = remember(clip.id, playlists) {
                        playlists.any { p -> p.items.any { it.id == clip.id } }
                    }
                    QuickActionPill(
                        icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        label = if (!isInAnyPlaylist) "Add to Playlist" else "Playlist",
                        highlighted = !isInAnyPlaylist,
                        onClick = onAddToPlaylist,
                        testTag = "quick_playlist_button"
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    highlighted: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
    testTag: String
) {
    val containerColor = if (highlighted) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val contentColor = if (highlighted) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        modifier = Modifier
            .height(48.dp)
            .alpha(if (enabled) 1f else 0.5f)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = contentColor,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = contentColor
            )
        }
    }
}

private fun pauseWebViewMedia(webView: WebView) {
    runCatching {
        webView.evaluateJavascript(
            """
            (function(){
              document.querySelectorAll('video,audio').forEach(function(m){ try{ m.pause(); }catch(e){} });
              var iframes=document.querySelectorAll('iframe');
              for(var i=0;i<iframes.length;i++){
                try{
                  iframes[i].contentWindow.postMessage('{"method":"pause"}','*');
                  iframes[i].contentWindow.postMessage('{"event":"command","func":"pauseVideo","args":[]}','*');
                  iframes[i].contentWindow.postMessage('pause','*');
                }catch(e){}
              }
            })();
            """.trimIndent(),
            null
        )
        webView.onPause()
    }
}

private fun resumeWebViewMedia(webView: WebView) {
    runCatching {
        webView.onResume()
        webView.evaluateJavascript(
            """
            (function(){
              document.querySelectorAll('video,audio').forEach(function(m){ try{ m.play(); }catch(e){} });
              var iframes=document.querySelectorAll('iframe');
              for(var i=0;i<iframes.length;i++){
                try{
                  iframes[i].contentWindow.postMessage('{"method":"play"}','*');
                  iframes[i].contentWindow.postMessage('{"event":"command","func":"playVideo","args":[]}','*');
                  iframes[i].contentWindow.postMessage('play','*');
                }catch(e){}
              }
            })();
            """.trimIndent(),
            null
        )
    }
}
