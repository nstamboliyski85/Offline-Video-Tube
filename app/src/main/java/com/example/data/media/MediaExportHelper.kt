package com.example.data.media

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

internal fun resolveMediaShareMimeType(filePath: String, isAudio: Boolean): String {
    val ext = filePath.substringAfterLast('.', "").lowercase()
    return when {
        isAudio -> when (ext) {
            "mp3" -> "audio/mpeg"
            "ogg", "opus" -> "audio/ogg"
            "wav" -> "audio/wav"
            "flac" -> "audio/flac"
            else -> "audio/mp4"
        }
        else -> when (ext) {
            "webm" -> "video/webm"
            "mkv" -> "video/x-matroska"
            else -> "video/mp4"
        }
    }
}

internal fun sanitizeMediaDisplayTitle(rawTitle: String, fallback: String): String {
    return rawTitle.replace(Regex("[^A-Za-z0-9 ._-]"), "")
        .trim()
        .take(80)
        .ifBlank { fallback }
}

object MediaExportHelper {

    fun shareOfflineMedia(
        context: Context,
        filePath: String,
        title: String,
        isAudio: Boolean
    ): Result<Unit> = runCatching {
        val file = File(filePath)
        require(file.exists() && file.length() > 0L) {
            if (isAudio) "Audio file not found on device" else "Video file not found on device"
        }
        val authority = "${context.packageName}.fileprovider"
        val contentUri = FileProvider.getUriForFile(context, authority, file)
        val mimeType = resolveMediaShareMimeType(filePath, isAudio)

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, contentUri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TITLE, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(
            shareIntent,
            if (isAudio) "Share Audio" else "Share Offline Video"
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(chooser)
    }

    suspend fun exportVideoToDeviceMovies(
        context: Context,
        sourceVideoPath: String,
        displayTitle: String
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val source = File(sourceVideoPath)
            require(source.exists() && source.length() > 0L) { "Video file not found" }
            val ext = source.extension.lowercase().ifBlank { "mp4" }
            val mimeType = resolveMediaShareMimeType(sourceVideoPath, isAudio = false)
            val cleanTitle = sanitizeMediaDisplayTitle(displayTitle, "Offline_Video")

            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, "$cleanTitle.$ext")
                put(MediaStore.Video.Media.MIME_TYPE, mimeType)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/OfflineYouTube")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }

            val resolver = context.contentResolver
            val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            }
            val itemUri = resolver.insert(collection, values)
                ?: error("Could not create MediaStore video entry")

            resolver.openOutputStream(itemUri)?.use { out ->
                source.inputStream().use { input ->
                    input.copyTo(out)
                }
            } ?: error("Failed to open video output stream")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(itemUri, values, null, null)
            }
            itemUri
        }
    }
}
