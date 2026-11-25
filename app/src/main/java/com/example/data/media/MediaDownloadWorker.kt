package com.example.data.media

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.example.R
import com.example.data.local.AppDatabase
import com.example.data.local.UserPreferencesRepository
import com.example.data.model.DownloadMediaType
import com.example.data.model.DownloadStatus
import com.example.data.model.ExtractionStatus
import com.example.data.remote.StreamResolutionResult
import com.example.data.remote.YouTubeFeedService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

class MediaDownloadWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    private val database = AppDatabase.getInstance(appContext)
    private val dao = database.mediaDao()
    private val feedService = YouTubeFeedService()
    private val prefsRepo = UserPreferencesRepository(appContext)
    private val audioExtractor = AudioExtractor(appContext)

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        ensureNotificationChannel()
        val settings = prefsRepo.settingsFlow.first()

        val requestedIds = inputData.getStringArray(KEY_MEDIA_IDS)?.toList()
        val includeBookmarked = inputData.getBoolean(KEY_INCLUDE_BOOKMARKED, false)

        val queueItems = buildList {
            if (!requestedIds.isNullOrEmpty()) {
                requestedIds.forEach { id ->
                    dao.getMediaById(id)?.let { add(it) }
                }
            } else {
                addAll(dao.getPendingDownloadItems())
                if (includeBookmarked) {
                    val existingIds = map { it.id }.toSet()
                    dao.getBookmarkedNotCompleted()
                        .filter { it.id !in existingIds }
                        .forEach { add(it) }
                }
            }
        }.distinctBy { it.id }

        if (queueItems.isEmpty()) {
            return@withContext Result.success()
        }

        val totalCount = queueItems.size
        var anyFailed = false

        queueItems.forEachIndexed { index, item ->
            if (isStopped) return@withContext Result.retry()

            setForeground(
                createForegroundInfo(
                    title = "Downloading (${index + 1}/$totalCount)",
                    subtitle = item.title,
                    progress = 0,
                    indeterminate = true
                )
            )

            dao.updateDownloadProgress(
                id = item.id,
                status = DownloadStatus.DOWNLOADING,
                progress = 0,
                downloadedBytes = 0L,
                totalBytes = item.totalBytes,
                localVideoPath = item.localVideoPath,
                localAudioPath = item.localAudioPath,
                errorMessage = null
            )

            val preferAudio = item.downloadType == DownloadMediaType.AUDIO_ONLY
            when (val resolved = feedService.resolveStreamForDownload(item, preferAudio)) {
                is StreamResolutionResult.Unavailable -> {
                    anyFailed = true
                    dao.updateDownloadProgress(
                        id = item.id,
                        status = DownloadStatus.FAILED,
                        progress = 0,
                        downloadedBytes = 0L,
                        totalBytes = 0L,
                        localVideoPath = item.localVideoPath,
                        localAudioPath = item.localAudioPath,
                        errorMessage = resolved.reason
                    )
                }

                is StreamResolutionResult.DirectUrl -> {
                    val downloadResult = downloadFile(
                        mediaId = item.id,
                        title = item.title,
                        url = resolved.url,
                        userAgent = resolved.userAgent,
                        isAudioTarget = resolved.isAudioOnly || item.downloadType == DownloadMediaType.AUDIO_ONLY,
                        itemIndex = index + 1,
                        totalCount = totalCount,
                        existingVideoPath = item.localVideoPath,
                        existingAudioPath = item.localAudioPath
                    )
                    if (downloadResult != null) {
                        val (savedVideoPath, savedAudioPath) = downloadResult
                        val shouldExtract = savedVideoPath != null &&
                            (item.downloadType == DownloadMediaType.AUDIO_ONLY ||
                                item.downloadType == DownloadMediaType.VIDEO_AND_AUDIO ||
                                settings.autoExtractAudioOnDownload)

                        if (shouldExtract && savedAudioPath == null && savedVideoPath != null) {
                            dao.updateAudioExtraction(
                                id = item.id,
                                status = ExtractionStatus.EXTRACTING,
                                progress = 0,
                                localAudioPath = null,
                                bitrateKbps = settings.audioQualityKbps
                            )
                            when (
                                val extractRes = audioExtractor.extractHighQualityAudio(
                                    inputVideoPath = savedVideoPath,
                                    outputFileName = item.id,
                                    onProgress = { pct ->
                                        // Progress tracked cleanly via Room on completion
                                    }
                                )
                            ) {
                                is AudioExtractionResult.Success -> {
                                    dao.updateAudioExtraction(
                                        id = item.id,
                                        status = ExtractionStatus.COMPLETED,
                                        progress = 100,
                                        localAudioPath = extractRes.outputPath,
                                        bitrateKbps = settings.audioQualityKbps
                                    )
                                }
                                is AudioExtractionResult.Failure -> {
                                    dao.updateAudioExtraction(
                                        id = item.id,
                                        status = ExtractionStatus.FAILED,
                                        progress = 0,
                                        localAudioPath = null,
                                        bitrateKbps = settings.audioQualityKbps,
                                        errorMessage = extractRes.reason
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        return@withContext Result.success()
    }

    private suspend fun downloadFile(
        mediaId: String,
        title: String,
        url: String,
        userAgent: String?,
        isAudioTarget: Boolean,
        itemIndex: Int,
        totalCount: Int,
        existingVideoPath: String?,
        existingAudioPath: String?
    ): Pair<String?, String?>? {
        return runCatching {
            val videoDir = File(applicationContext.filesDir, "offline_videos").apply { mkdirs() }
            val audioDir = File(applicationContext.filesDir, "offline_audio").apply { mkdirs() }

            val isYouTubeCdn = url.contains("googlevideo.com", ignoreCase = true) ||
                url.contains("youtube.com", ignoreCase = true)
            val requestBuilder = Request.Builder()
                .url(url)
                .header(
                    "User-Agent",
                    userAgent?.takeIf { it.isNotBlank() }
                        ?: "Mozilla/5.0 (Linux; Android 15; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                )
            if (isYouTubeCdn) {
                requestBuilder.header("Referer", "https://www.youtube.com/")
                requestBuilder.header("Origin", "https://www.youtube.com")
                feedService.getYouTubeCookieHeader()?.let { cookie ->
                    requestBuilder.header("Cookie", cookie)
                }
            }
            val request = requestBuilder.build()

            feedService.httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    error("HTTP ${response.code} downloading media")
                }
                val contentType = response.header("Content-Type").orEmpty().lowercase()
                val cleanUrl = url.lowercase().substringBefore('?').substringBefore('#')
                val extension = when {
                    cleanUrl.endsWith(".mp3") || contentType.contains("audio/mpeg") -> "mp3"
                    cleanUrl.endsWith(".m4a") || contentType.contains("audio/mp4") || contentType.contains("audio/aac") -> "m4a"
                    cleanUrl.endsWith(".ogg") || contentType.contains("audio/ogg") -> "ogg"
                    cleanUrl.endsWith(".wav") || contentType.contains("audio/wav") -> "wav"
                    cleanUrl.endsWith(".flac") || contentType.contains("audio/flac") -> "flac"
                    cleanUrl.endsWith(".webm") || contentType.contains("video/webm") -> "webm"
                    cleanUrl.endsWith(".mkv") -> "mkv"
                    cleanUrl.endsWith(".mov") -> "mov"
                    else -> "mp4"
                }

                val isDirectAudioFile = extension in setOf("mp3", "m4a", "ogg", "wav", "flac", "aac")
                val targetFile = if (isDirectAudioFile) {
                    File(audioDir, "${mediaId}.$extension")
                } else {
                    File(videoDir, "${mediaId}.$extension")
                }

                val body = response.body ?: error("Empty response body")
                val totalBytes = body.contentLength().coerceAtLeast(0L)
                val buffer = ByteArray(16 * 1024)
                var downloaded = 0L
                var lastUpdateMs = 0L

                body.byteStream().use { input ->
                    FileOutputStream(targetFile).use { output ->
                        while (true) {
                            if (isStopped) error("Download paused")
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read

                            val now = System.currentTimeMillis()
                            if (now - lastUpdateMs >= 350L) {
                                lastUpdateMs = now
                                val progress = if (totalBytes > 0L) {
                                    ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 99)
                                } else {
                                    0
                                }
                                dao.updateDownloadProgress(
                                    id = mediaId,
                                    status = DownloadStatus.DOWNLOADING,
                                    progress = progress,
                                    downloadedBytes = downloaded,
                                    totalBytes = totalBytes,
                                    localVideoPath = existingVideoPath,
                                    localAudioPath = existingAudioPath,
                                    errorMessage = null
                                )
                                setForeground(
                                    createForegroundInfo(
                                        title = "Downloading ($itemIndex/$totalCount)",
                                        subtitle = title,
                                        progress = progress,
                                        indeterminate = totalBytes <= 0L
                                    )
                                )
                            }
                        }
                    }
                }

                val finalVideoPath = if (!isDirectAudioFile) targetFile.absolutePath else existingVideoPath
                val finalAudioPath = if (isDirectAudioFile) targetFile.absolutePath else existingAudioPath

                dao.updateDownloadProgress(
                    id = mediaId,
                    status = DownloadStatus.COMPLETED,
                    progress = 100,
                    downloadedBytes = targetFile.length(),
                    totalBytes = if (totalBytes > 0L) totalBytes else targetFile.length(),
                    localVideoPath = finalVideoPath,
                    localAudioPath = finalAudioPath,
                    errorMessage = null
                )
                dao.setBookmarked(mediaId, false)

                finalVideoPath to finalAudioPath
            }
        }.getOrElse { ex ->
            dao.updateDownloadProgress(
                id = mediaId,
                status = if (isStopped) DownloadStatus.PAUSED else DownloadStatus.FAILED,
                progress = 0,
                downloadedBytes = 0L,
                totalBytes = 0L,
                localVideoPath = existingVideoPath,
                localAudioPath = existingAudioPath,
                errorMessage = ex.localizedMessage ?: "Download failed"
            )
            null
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Offline Media Downloads",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Shows progress for offline video and audio batch downloads"
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    private fun createForegroundInfo(
        title: String,
        subtitle: String,
        progress: Int,
        indeterminate: Boolean
    ): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progress, indeterminate)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val CHANNEL_ID = "offline_downloads"
        const val NOTIFICATION_ID = 4102
        const val KEY_MEDIA_IDS = "media_ids"
        const val KEY_INCLUDE_BOOKMARKED = "include_bookmarked"
    }
}
