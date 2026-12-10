package com.example.data.media

import android.app.PendingIntent
import android.content.Intent
import android.webkit.CookieManager
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.example.MainActivity
import com.example.data.local.UserPreferencesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val equalizerManager = AppEqualizerManager()
    @Volatile
    private var backgroundPlaybackEnabled: Boolean = true
    @Volatile
    private var lastEqEnabled: Boolean = false
    @Volatile
    private var lastEqBands: List<Int> = listOf(0, 0, 0, 0, 0)
    @Volatile
    private var lastBassBoost: Int = 0
    @Volatile
    private var lastVirtualizer: Int = 0
    @Volatile
    private var lastLoudnessNormalized: Boolean = false
    @Volatile
    private var activeExoPlayer: ExoPlayer? = null

    override fun onCreate() {
        super.onCreate()
        val cookieHeader = runCatching {
            val manager = CookieManager.getInstance()
            manager.getCookie("https://www.youtube.com") ?: manager.getCookie("https://m.youtube.com")
        }.getOrNull()

        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setUserAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36")
            .apply {
                val headers = mutableMapOf(
                    "Referer" to "https://www.youtube.com/",
                    "Origin" to "https://www.youtube.com"
                )
                if (!cookieHeader.isNullOrBlank()) {
                    headers["Cookie"] = cookieHeader
                }
                setDefaultRequestProperties(headers)
            }

        val simpleCache = AppCache.getInstance(this)
        val cacheDataSourceFactory = CacheDataSource.Factory()
            .setCache(simpleCache)
            .setUpstreamDataSourceFactory(httpFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

        // DefaultDataSource handles local file:// and content:// URIs directly,
        // and delegates http/https URIs to CacheDataSource.
        val mediaDataSourceFactory = DefaultDataSource.Factory(this, cacheDataSourceFactory)

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(mediaDataSourceFactory))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        activeExoPlayer = player

        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                equalizerManager.attachSession(
                    sessionId = audioSessionId,
                    enabled = lastEqEnabled,
                    bands = lastEqBands,
                    bassBoostStrength = lastBassBoost,
                    virtualizerStrength = lastVirtualizer,
                    loudnessNormalized = lastLoudnessNormalized
                )
            }
        })

        serviceScope.launch {
            UserPreferencesRepository(applicationContext).settingsFlow.collect { settings ->
                backgroundPlaybackEnabled = settings.backgroundPlaybackEnabled
                lastEqEnabled = settings.equalizerEnabled
                lastEqBands = settings.equalizerBands
                lastBassBoost = settings.bassBoostStrength
                lastVirtualizer = settings.virtualizerStrength
                lastLoudnessNormalized = settings.loudnessNormalizationEnabled
                val sessionId = activeExoPlayer?.audioSessionId ?: 0
                if (sessionId > 0) {
                    equalizerManager.attachSession(
                        sessionId = sessionId,
                        enabled = settings.equalizerEnabled,
                        bands = settings.equalizerBands,
                        bassBoostStrength = settings.bassBoostStrength,
                        virtualizerStrength = settings.virtualizerStrength,
                        loudnessNormalized = settings.loudnessNormalizationEnabled
                    )
                }
            }
        }

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(sessionActivity)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (!backgroundPlaybackEnabled ||
            player == null ||
            !player.playWhenReady ||
            player.mediaItemCount == 0 ||
            player.playbackState == Player.STATE_ENDED
        ) {
            player?.pause()
            player?.stop()
            stopSelf()
        }
    }

    override fun onDestroy() {
        equalizerManager.release()
        activeExoPlayer = null
        serviceScope.cancel()
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        super.onDestroy()
    }
}
