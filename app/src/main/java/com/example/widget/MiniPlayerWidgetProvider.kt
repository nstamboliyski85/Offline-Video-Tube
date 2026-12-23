package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.data.media.PlaybackService
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

data class MiniPlayerWidgetSnapshot(
    val mediaId: String? = null,
    val title: String? = null,
    val artist: String? = null,
    val artworkUri: String? = null,
    val isPlaying: Boolean = false
) {
    val hasTrack: Boolean
        get() = !title.isNullOrBlank()
}

internal fun resolveWidgetDisplayText(
    snapshot: MiniPlayerWidgetSnapshot,
    emptyTitle: String,
    emptySubtitle: String
): Pair<String, String> {
    val displayTitle = snapshot.title?.trim()?.takeIf { it.isNotBlank() } ?: emptyTitle
    val displayArtist = if (!snapshot.title.isNullOrBlank()) {
        snapshot.artist?.trim()?.takeIf { it.isNotBlank() } ?: "Offline Video Tube"
    } else {
        emptySubtitle
    }
    return displayTitle to displayArtist
}

class MiniPlayerWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val snapshot = loadSnapshot(context)
        pushSnapshot(context, appWidgetManager, appWidgetIds, snapshot)
        if (!snapshot.artworkUri.isNullOrBlank()) {
            loadArtworkAsync(context.applicationContext, snapshot)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_PLAY_PAUSE, ACTION_PREVIOUS, ACTION_NEXT -> {
                val handled = PlaybackService.handleWidgetAction(intent.action ?: return)
                if (!handled && intent.action == ACTION_PLAY_PAUSE) {
                    val launchIntent = Intent(context, MainActivity::class.java).apply {
                        action = ACTION_OPEN_FROM_WIDGET
                        putExtra(EXTRA_OPEN_FULL_PLAYER, true)
                        putExtra(EXTRA_WIDGET_PLAY_LAST, true)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP
                    }
                    runCatching { context.startActivity(launchIntent) }
                }
            }
        }
    }

    companion object {
        const val ACTION_PLAY_PAUSE = "com.example.widget.ACTION_MINI_PLAY_PAUSE"
        const val ACTION_PREVIOUS = "com.example.widget.ACTION_MINI_PREVIOUS"
        const val ACTION_NEXT = "com.example.widget.ACTION_MINI_NEXT"
        const val ACTION_OPEN_FROM_WIDGET = "com.example.widget.ACTION_OPEN_FROM_WIDGET"
        const val EXTRA_OPEN_FULL_PLAYER = "extra_open_full_player"
        const val EXTRA_WIDGET_PLAY_LAST = "extra_widget_play_last"

        private const val PREFS_NAME = "mini_player_widget_prefs"
        private const val KEY_MEDIA_ID = "media_id"
        private const val KEY_TITLE = "title"
        private const val KEY_ARTIST = "artist"
        private const val KEY_ARTWORK_URI = "artwork_uri"
        private const val KEY_IS_PLAYING = "is_playing"

        private val artworkExecutor = Executors.newSingleThreadExecutor()

        @Volatile
        private var cachedArtworkUri: String? = null

        @Volatile
        private var cachedArtworkBitmap: Bitmap? = null

        fun updateFromPlayback(
            context: Context,
            mediaId: String?,
            title: String?,
            artist: String?,
            artworkUri: String?,
            isPlaying: Boolean
        ) {
            val appCtx = context.applicationContext
            val snapshot = MiniPlayerWidgetSnapshot(
                mediaId = mediaId?.takeIf { it.isNotBlank() },
                title = title?.takeIf { it.isNotBlank() },
                artist = artist?.takeIf { it.isNotBlank() },
                artworkUri = artworkUri?.takeIf { it.isNotBlank() },
                isPlaying = isPlaying
            )
            saveSnapshot(appCtx, snapshot)
            val manager = AppWidgetManager.getInstance(appCtx)
            val ids = getWidgetIds(appCtx, manager)
            if (ids.isEmpty()) return

            pushSnapshot(appCtx, manager, ids, snapshot)
            if (!snapshot.artworkUri.isNullOrBlank() && snapshot.artworkUri != cachedArtworkUri) {
                loadArtworkAsync(appCtx, snapshot)
            }
        }

        fun updatePlayStateOnly(context: Context, isPlaying: Boolean) {
            val appCtx = context.applicationContext
            val current = loadSnapshot(appCtx).copy(isPlaying = isPlaying)
            saveSnapshot(appCtx, current)
            val manager = AppWidgetManager.getInstance(appCtx)
            val ids = getWidgetIds(appCtx, manager)
            if (ids.isEmpty()) return
            pushSnapshot(appCtx, manager, ids, current)
        }

        fun refreshAll(context: Context) {
            val appCtx = context.applicationContext
            val manager = AppWidgetManager.getInstance(appCtx)
            val ids = getWidgetIds(appCtx, manager)
            if (ids.isEmpty()) return
            val snapshot = loadSnapshot(appCtx)
            pushSnapshot(appCtx, manager, ids, snapshot)
            if (!snapshot.artworkUri.isNullOrBlank() && snapshot.artworkUri != cachedArtworkUri) {
                loadArtworkAsync(appCtx, snapshot)
            }
        }

        private fun getWidgetIds(context: Context, manager: AppWidgetManager): IntArray {
            val component = ComponentName(context, MiniPlayerWidgetProvider::class.java)
            return manager.getAppWidgetIds(component)
        }

        private fun saveSnapshot(context: Context, snapshot: MiniPlayerWidgetSnapshot) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().apply {
                putString(KEY_MEDIA_ID, snapshot.mediaId)
                putString(KEY_TITLE, snapshot.title)
                putString(KEY_ARTIST, snapshot.artist)
                putString(KEY_ARTWORK_URI, snapshot.artworkUri)
                putBoolean(KEY_IS_PLAYING, snapshot.isPlaying)
                apply()
            }
        }

        private fun loadSnapshot(context: Context): MiniPlayerWidgetSnapshot {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return MiniPlayerWidgetSnapshot(
                mediaId = prefs.getString(KEY_MEDIA_ID, null),
                title = prefs.getString(KEY_TITLE, null),
                artist = prefs.getString(KEY_ARTIST, null),
                artworkUri = prefs.getString(KEY_ARTWORK_URI, null),
                isPlaying = prefs.getBoolean(KEY_IS_PLAYING, false)
            )
        }

        private fun pushSnapshot(
            context: Context,
            manager: AppWidgetManager,
            appWidgetIds: IntArray,
            snapshot: MiniPlayerWidgetSnapshot
        ) {
            val (titleText, artistText) = resolveWidgetDisplayText(
                snapshot = snapshot,
                emptyTitle = context.getString(R.string.widget_empty_title),
                emptySubtitle = context.getString(R.string.widget_empty_subtitle)
            )

            val openIntent = Intent(context, MainActivity::class.java).apply {
                action = ACTION_OPEN_FROM_WIDGET
                putExtra(EXTRA_OPEN_FULL_PLAYER, snapshot.hasTrack)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openPendingIntent = PendingIntent.getActivity(
                context,
                100,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val prevPendingIntent = buildActionPendingIntent(context, ACTION_PREVIOUS, 101)
            val playPausePendingIntent = buildActionPendingIntent(context, ACTION_PLAY_PAUSE, 102)
            val nextPendingIntent = buildActionPendingIntent(context, ACTION_NEXT, 103)

            val artBitmap = if (!snapshot.artworkUri.isNullOrBlank() &&
                snapshot.artworkUri == cachedArtworkUri
            ) {
                cachedArtworkBitmap
            } else {
                null
            }

            for (appWidgetId in appWidgetIds) {
                val views = RemoteViews(context.packageName, R.layout.widget_mini_player).apply {
                    setTextViewText(R.id.widget_mini_title, titleText)
                    setTextViewText(R.id.widget_mini_artist, artistText)
                    setImageViewResource(
                        R.id.widget_mini_play_pause,
                        if (snapshot.isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play
                    )
                    if (artBitmap != null) {
                        setViewPadding(R.id.widget_mini_artwork, 0, 0, 0, 0)
                        setImageViewBitmap(R.id.widget_mini_artwork, artBitmap)
                    } else {
                        val padPx = (10f * context.resources.displayMetrics.density).toInt()
                        setViewPadding(R.id.widget_mini_artwork, padPx, padPx, padPx, padPx)
                        setImageViewResource(R.id.widget_mini_artwork, R.drawable.ic_widget_note)
                    }
                    setOnClickPendingIntent(R.id.widget_mini_open_area, openPendingIntent)
                    setOnClickPendingIntent(R.id.widget_mini_prev, prevPendingIntent)
                    setOnClickPendingIntent(R.id.widget_mini_play_pause, playPausePendingIntent)
                    setOnClickPendingIntent(R.id.widget_mini_next, nextPendingIntent)
                }
                manager.updateAppWidget(appWidgetId, views)
            }
        }

        private fun buildActionPendingIntent(
            context: Context,
            action: String,
            requestCode: Int
        ): PendingIntent {
            val intent = Intent(context, MiniPlayerWidgetProvider::class.java).apply {
                this.action = action
            }
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun loadArtworkAsync(context: Context, snapshot: MiniPlayerWidgetSnapshot) {
            val uriString = snapshot.artworkUri ?: return
            artworkExecutor.execute {
                val decoded = runCatching { decodeArtwork(context, uriString) }.getOrNull()
                if (decoded != null) {
                    val rounded = roundBitmap(decoded, cornerRadiusPx = 18f)
                    if (rounded !== decoded) {
                        decoded.recycle()
                    }
                    cachedArtworkUri = uriString
                    cachedArtworkBitmap = rounded
                    val latest = loadSnapshot(context)
                    if (latest.artworkUri == uriString) {
                        val manager = AppWidgetManager.getInstance(context)
                        val ids = getWidgetIds(context, manager)
                        if (ids.isNotEmpty()) {
                            pushSnapshot(context, manager, ids, latest)
                        }
                    }
                }
            }
        }

        private fun decodeArtwork(context: Context, uriString: String): Bitmap? {
            val targetSize = 144
            val rawBytes: ByteArray? = when {
                uriString.startsWith("http://", true) || uriString.startsWith("https://", true) -> {
                    var conn: HttpURLConnection? = null
                    try {
                        conn = (URL(uriString).openConnection() as HttpURLConnection).apply {
                            connectTimeout = 4000
                            readTimeout = 4000
                            instanceFollowRedirects = true
                        }
                        if (conn.responseCode in 200..299) conn.inputStream.use { it.readBytes() } else null
                    } finally {
                        conn?.disconnect()
                    }
                }
                uriString.startsWith("content://", true) || uriString.startsWith("file://", true) -> {
                    context.contentResolver.openInputStream(Uri.parse(uriString))?.use { it.readBytes() }
                }
                else -> {
                    val file = File(uriString)
                    if (file.exists() && file.canRead()) file.readBytes() else null
                }
            }
            if (rawBytes == null || rawBytes.isEmpty()) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
            var sampleSize = 1
            while (bounds.outWidth / sampleSize > targetSize * 2 ||
                bounds.outHeight / sampleSize > targetSize * 2
            ) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, opts) ?: return null
            return cropCenterSquare(bmp, targetSize)
        }

        private fun cropCenterSquare(source: Bitmap, size: Int): Bitmap {
            val edge = minOf(source.width, source.height)
            val x = (source.width - edge) / 2
            val y = (source.height - edge) / 2
            val squared = Bitmap.createBitmap(source, x, y, edge, edge)
            if (squared !== source) source.recycle()
            val scaled = Bitmap.createScaledBitmap(squared, size, size, true)
            if (scaled !== squared) squared.recycle()
            return scaled
        }

        private fun roundBitmap(source: Bitmap, cornerRadiusPx: Float): Bitmap {
            val output = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(output)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            }
            val rect = RectF(0f, 0f, source.width.toFloat(), source.height.toFloat())
            canvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, paint)
            return output
        }
    }
}
