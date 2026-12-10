package com.example.ui.components

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.view.LayoutInflater
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Cached
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.example.data.model.YouTubeFeedClip
import com.example.data.media.AppCache
import com.example.data.media.CacheJobState
import com.example.data.media.ClipCacheJob
import com.example.data.remote.YouTubeFeedService
import com.example.data.remote.sanitizeCapturedStreamUrl
import com.example.ui.theme.LocalExtendedColors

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
    onShareOffline: (MediaItemEntity, Boolean) -> Unit = { _, _ -> },
    pauseExternalNonce: Long = 0L,
    onMainPlayerStartedPlaying: () -> Unit = {},
    keepScreenAwake: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val extendedColors = LocalExtendedColors.current
    val isDownloaded = savedEntity?.isOfflineVideoAvailable == true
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

    var playerStarted by remember(clip.id) { mutableStateOf(autoPlayNonce > 0L) }
    var exoError by remember(clip.id, activeDirectStream, autoPlayNonce) { mutableStateOf(false) }
    var webError by remember(clip.id, autoPlayNonce) { mutableStateOf(false) }
    var forceWebPlayer by remember(clip.id, autoPlayNonce) { mutableStateOf(false) }
    var pausedByOfflinePlayback by remember(clip.id) { mutableStateOf(false) }
    var isWebViewPausedByOffline by remember(clip.id) { mutableStateOf(false) }
    var lastHandledPauseNonce by remember(clip.id) { mutableLongStateOf(pauseExternalNonce) }
    var activeInlinePlayer by remember(clip.id) { mutableStateOf<ExoPlayer?>(null) }
    var activeWebView by remember(clip.id) { mutableStateOf<WebView?>(null) }
    var isFullscreenOnlinePlayer by remember(clip.id) { mutableStateOf(false) }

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

                    isResolvingStream && activeDirectStream.isNullOrBlank() -> {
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
                            val effectiveOrigin = if (streamUserAgent?.contains("Mobile", ignoreCase = true) == true) {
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
                                    if (isYouTubeRelated) {
                                        headers["Referer"] = "$effectiveOrigin/"
                                        headers["Origin"] = effectiveOrigin
                                    }
                                    if (!streamCookieHeader.isNullOrBlank()) {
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

                            AppCache.registerClipStream(
                                context = context,
                                clipId = clip.id,
                                streamUrl = activeDirectStream,
                                youtubeVideoId = clip.youtubeVideoId,
                                userAgent = streamUserAgent,
                                cookieHeader = streamCookieHeader
                            )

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
                                                AppCache.markClipFullyBuffered(context, clip.id)
                                            }
                                            AppCache.notifyCacheChanged()
                                        }

                                        override fun onIsLoadingChanged(isLoading: Boolean) {
                                            if (!isLoading && bufferedPercentage >= 100 && duration > 0L) {
                                                AppCache.markClipFullyBuffered(context, clip.id)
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
                                    AppCache.markClipFullyBuffered(context, clip.id)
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
                                    if (streamRequiresSignIn) {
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
                        val targetEmbed = clip.embedUrl
                        val youtubeWatchUrl = clip.youtubeVideoId?.let {
                            "https://m.youtube.com/watch?v=$it"
                        }
                        val webViewKey =
                            "${clip.id}_${youtubeWatchUrl ?: targetEmbed ?: clip.sourceUrl}_auth_${isYouTubeSignedIn}_nonce_$autoPlayNonce"
                        val capturedOnce = remember(webViewKey) { java.util.concurrent.atomic.AtomicBoolean(false) }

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
                                    cookieManager.flush()
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    settings.mediaPlaybackRequiresUserGesture = false
                                    settings.cacheMode = WebSettings.LOAD_DEFAULT
                                    settings.userAgentString = YouTubeFeedService.MOBILE_USER_AGENT
                                    webChromeClient = WebChromeClient()
                                    addJavascriptInterface(
                                        object {
                                            @JavascriptInterface
                                            fun onMediaPlay() {
                                                post {
                                                    pausedByOfflinePlayback = false
                                                    isWebViewPausedByOffline = false
                                                    onMainPlayerStartedPlaying()
                                                }
                                            }
                                        },
                                        "AndroidPlaybackBridge"
                                    )

                                    val disableMseJs = """
                                        (function() {
                                          try {
                                            Object.defineProperty(window, 'MediaSource', {
                                              get: function() { return undefined; },
                                              configurable: true
                                            });
                                          } catch (e) {
                                            try { window.MediaSource = undefined; } catch (e2) {}
                                          }
                                          try { window.ManagedMediaSource = undefined; } catch (e) {}
                                        })();
                                    """.trimIndent()

                                    val hookPlayEventsJs = """
                                        (function() {
                                          if (window.__offlineYtPlayHooked) return;
                                          window.__offlineYtPlayHooked = true;
                                          document.addEventListener('play', function() {
                                            try { AndroidPlaybackBridge.onMediaPlay(); } catch (e) {}
                                          }, true);
                                        })();
                                    """.trimIndent()

                                    fun tryCaptureStream(rawUrl: String?) {
                                        if (rawUrl.isNullOrBlank()) return
                                        val cleanUrl = sanitizeCapturedStreamUrl(rawUrl) ?: return
                                        if (!capturedOnce.compareAndSet(false, true)) return
                                        post {
                                            runCatching { cookieManager.flush() }
                                            val cookies = runCatching {
                                                if (youtubeWatchUrl != null) {
                                                    listOfNotNull(
                                                        cookieManager.getCookie("https://www.youtube.com"),
                                                        cookieManager.getCookie("https://m.youtube.com"),
                                                        cookieManager.getCookie("https://youtube.com")
                                                    ).filter { it.isNotBlank() }.joinToString("; ").ifBlank { null }
                                                } else {
                                                    listOfNotNull(
                                                        cookieManager.getCookie(clip.sourceUrl),
                                                        targetEmbed?.let { cookieManager.getCookie(it) },
                                                        cookieManager.getCookie(cleanUrl)
                                                    ).filter { it.isNotBlank() }.distinct().joinToString("; ").ifBlank { null }
                                                }
                                            }.getOrNull()
                                            onStreamCaptured(
                                                clip.id,
                                                cleanUrl,
                                                YouTubeFeedService.MOBILE_USER_AGENT,
                                                cookies
                                            )
                                        }
                                    }

                                    webViewClient = object : WebViewClient() {
                                        override fun onPageStarted(
                                            view: WebView?,
                                            url: String?,
                                            favicon: android.graphics.Bitmap?
                                        ) {
                                            super.onPageStarted(view, url, favicon)
                                            if (youtubeWatchUrl != null) {
                                                view?.evaluateJavascript(disableMseJs, null)
                                            }
                                        }

                                        override fun onPageFinished(view: WebView?, url: String?) {
                                            super.onPageFinished(view, url)
                                            view?.evaluateJavascript(hookPlayEventsJs, null)
                                            if (isWebViewPausedByOffline && view != null) {
                                                pauseWebViewMedia(view)
                                            }
                                            if (youtubeWatchUrl != null) {
                                                view?.evaluateJavascript(disableMseJs, null)
                                                view?.evaluateJavascript(
                                                    "(function(){var v=document.querySelector('video');return v?(v.currentSrc||v.src||''):'';})();"
                                                ) { rawSrc ->
                                                    val decoded = rawSrc?.trim()?.removeSurrounding("\"")
                                                        ?.replace("\\u0026", "&")?.replace("\\/", "/")
                                                    tryCaptureStream(decoded)
                                                }
                                            } else {
                                                view?.evaluateJavascript(
                                                    "(function(){var nodes=document.querySelectorAll('video,audio,source');for(var i=0;i<nodes.length;i++){var n=nodes[i];var s=n.currentSrc||n.src||n.getAttribute('src')||'';if(s&&s.indexOf('http')===0)return s;}return '';})();"
                                                ) { rawSrc ->
                                                    val decoded = rawSrc?.trim()?.removeSurrounding("\"")
                                                        ?.replace("\\u0026", "&")?.replace("\\/", "/")
                                                    tryCaptureStream(decoded)
                                                }
                                            }
                                        }

                                        override fun onLoadResource(view: WebView?, url: String?) {
                                            super.onLoadResource(view, url)
                                            tryCaptureStream(url)
                                        }

                                        override fun shouldInterceptRequest(
                                            view: WebView?,
                                            request: WebResourceRequest?
                                        ): android.webkit.WebResourceResponse? {
                                            tryCaptureStream(request?.url?.toString())
                                            return super.shouldInterceptRequest(view, request)
                                        }

                                        override fun onReceivedError(
                                            view: WebView?,
                                            request: WebResourceRequest?,
                                            error: WebResourceError?
                                        ) {
                                            if (request?.isForMainFrame == true) {
                                                webError = true
                                            }
                                        }

                                        override fun onRenderProcessGone(
                                            view: WebView?,
                                            detail: android.webkit.RenderProcessGoneDetail?
                                        ): Boolean {
                                            webError = true
                                            return true
                                        }
                                    }

                                    when {
                                        youtubeWatchUrl != null -> {
                                            loadUrl(youtubeWatchUrl)
                                        }
                                        !targetEmbed.isNullOrBlank() -> {
                                            val embedHtml = """
                                                <!DOCTYPE html>
                                                <html>
                                                  <body style="margin:0;padding:0;background:#0B0C0E;overflow:hidden;">
                                                    <iframe
                                                      width="100%"
                                                      height="100%"
                                                      style="position:fixed;top:0;left:0;width:100%;height:100%;border:0;"
                                                      src="$targetEmbed"
                                                      referrerpolicy="strict-origin-when-cross-origin"
                                                      allow="accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture; web-share"
                                                      allowfullscreen>
                                                    </iframe>
                                                  </body>
                                                </html>
                                            """.trimIndent()
                                            val baseOrigin = when {
                                                targetEmbed.contains("vimeo.com") -> "https://player.vimeo.com"
                                                else -> "https://${context.packageName}/"
                                            }
                                            loadDataWithBaseURL(baseOrigin, embedHtml, "text/html", "utf-8", null)
                                        }
                                        else -> {
                                            loadUrl(clip.sourceUrl)
                                        }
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
                                        webView.stopLoading()
                                        webView.onPause()
                                        (webView.parent as? ViewGroup)?.removeView(webView)
                                        webView.removeAllViews()
                                        webView.destroy()
                                    }
                                }
                            }

                            Box(modifier = Modifier.fillMaxSize()) {
                                AndroidView(
                                    factory = { webView },
                                    modifier = Modifier.fillMaxSize()
                                )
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
                    if (isDownloaded || isAudioDownloaded || isFullyCached || isPartiallyCached || isBatchJobActive) {
                        Spacer(Modifier.width(8.dp))
                        val badgeColor = if ((isPartiallyCached || isBatchJobActive) && !isDownloaded && !isFullyCached) {
                            extendedColors.scheduledAmber
                        } else {
                            extendedColors.offlineReady
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = badgeColor.copy(alpha = 0.16f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Rounded.CheckCircle,
                                    contentDescription = "Status",
                                    tint = badgeColor,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = when {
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
                            isFullyCached -> Icons.Rounded.Download
                            else -> Icons.Rounded.Download
                        },
                        label = when {
                            isDownloaded -> "Watch Offline"
                            isBatchJobActive -> "Caching ${activeCacheJob?.progressPercent ?: 0}% (Cancel)"
                            isFullyCached -> "Download (From Cache)"
                            else -> "Download"
                        },
                        highlighted = isFullyCached || isDownloaded || isBatchJobActive,
                        enabled = true,
                        onClick = {
                            when {
                                isDownloaded && savedEntity != null -> onPlayOffline(savedEntity)
                                isBatchJobActive -> onCancelCache()
                                isFullyCached -> onSaveFromCache()
                                else -> onCacheNow()
                            }
                        },
                        testTag = "quick_save_video_button"
                    )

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

                    QuickActionPill(
                        icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        label = "Playlist",
                        highlighted = false,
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
