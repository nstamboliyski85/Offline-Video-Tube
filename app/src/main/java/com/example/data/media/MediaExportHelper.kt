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
    return rawTitle
        .replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1F]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
        .take(90)
        .ifBlank { fallback }
}

fun sanitizeMediaFileName(title: String, fallbackId: String): String {
    return title
        .replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1F]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
        .take(90)
        .ifBlank { fallbackId.replace(Regex("[^A-Za-z0-9._-]"), "_") }
}

fun resolveUniqueLocalFile(dir: File, baseName: String, extension: String, clipId: String): File {
    dir.mkdirs()
    val clean = sanitizeMediaFileName(baseName, clipId)
    val candidate = File(dir, "$clean.$extension")
    if (!candidate.exists()) return candidate
    return File(dir, "${clean}_${clipId.takeLast(4)}.$extension")
}

fun resolveUniqueCutFile(dir: File, baseName: String, extension: String = "mp3"): File {
    dir.mkdirs()
    val clean = sanitizeMediaFileName(baseName, "audio_cut")
    val first = File(dir, "$clean.$extension")
    if (!first.exists()) return first
    var counter = 2
    while (true) {
        val numbered = File(dir, "${clean}_$counter.$extension")
        if (!numbered.exists()) return numbered
        counter++
    }
}

fun formatSavedLocationSummary(
    savedLocationLabel: String?,
    localVideoPath: String?,
    localAudioPath: String?
): String? {
    if (!savedLocationLabel.isNullOrBlank()) return savedLocationLabel
    val videoFile = localVideoPath?.takeIf { it.isNotBlank() }?.let(::File)
    val audioFile = localAudioPath?.takeIf { it.isNotBlank() }?.let(::File)
    val parts = buildList {
        if (videoFile != null) {
            val folder = videoFile.parentFile?.name ?: "offline_videos"
            add("App Storage ($folder/${videoFile.name})")
        }
        if (audioFile != null) {
            val folder = audioFile.parentFile?.name ?: "offline_audio"
            val prefix = if (folder == "mp3Cut") "App Storage (offline_audio/mp3Cut" else "App Storage ($folder"
            add("$prefix/${audioFile.name})")
        }
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" • ")
}

private val KNOWN_VIDEO_EXTENSIONS = setOf("mp4", "webm", "mkv", "mov", "m4v")
private val KNOWN_AUDIO_EXTENSIONS = setOf("mp3", "m4a", "ogg", "opus", "wav", "aac", "flac")

fun isAudioMediaExtension(extension: String): Boolean {
    return extension.trim().lowercase() in KNOWN_AUDIO_EXTENSIONS
}

fun resolveStreamMediaExtension(
    streamUrl: String?,
    fallbackSourceUrl: String? = null,
    isAudioHint: Boolean = false
): String {
    val candidates = listOfNotNull(streamUrl, fallbackSourceUrl)
    for (url in candidates) {
        val clean = url.trim().substringBefore('?').substringBefore('#')
        val ext = clean.substringAfterLast('.', "").lowercase()
        when {
            ext in KNOWN_AUDIO_EXTENSIONS -> return ext
            ext == "m4v" -> return "mp4"
            ext in KNOWN_VIDEO_EXTENSIONS -> return ext
        }
    }
    return if (isAudioHint) "mp3" else "mp4"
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
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/OfflineVideoTube")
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

    suspend fun exportAudioToDeviceMusic(
        context: Context,
        sourceAudioPath: String,
        displayTitle: String
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val source = File(sourceAudioPath)
            require(source.exists() && source.length() > 0L) { "Audio file not found" }
            val ext = source.extension.lowercase().ifBlank { "mp3" }
            val mimeType = resolveMediaShareMimeType(sourceAudioPath, isAudio = true)
            val cleanTitle = sanitizeMediaDisplayTitle(displayTitle, "Offline_Audio")

            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, "$cleanTitle.$ext")
                put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/OfflineVideoTube")
                    put(MediaStore.Audio.Media.IS_PENDING, 1)
                }
            }

            val resolver = context.contentResolver
            val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            }
            val itemUri = resolver.insert(collection, values)
                ?: error("Could not create MediaStore audio entry")

            resolver.openOutputStream(itemUri)?.use { out ->
                source.inputStream().use { input ->
                    input.copyTo(out)
                }
            } ?: error("Failed to open audio output stream")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Audio.Media.IS_PENDING, 0)
                resolver.update(itemUri, values, null, null)
            }
            itemUri
        }
    }

    suspend fun exportMediaToDeviceDownloads(
        context: Context,
        sourcePath: String,
        displayTitle: String,
        isAudio: Boolean
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val source = File(sourcePath)
            require(source.exists() && source.length() > 0L) { "Source file not found" }
            val ext = source.extension.lowercase().ifBlank { if (isAudio) "mp3" else "mp4" }
            val mimeType = resolveMediaShareMimeType(sourcePath, isAudio = isAudio)
            val cleanTitle = sanitizeMediaDisplayTitle(displayTitle, if (isAudio) "Offline_Audio" else "Offline_Video")

            val resolver = context.contentResolver
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, "$cleanTitle.$ext")
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/OfflineVideoTube")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val itemUri = resolver.insert(collection, values)
                    ?: error("Could not create Downloads entry")

                resolver.openOutputStream(itemUri)?.use { out ->
                    source.inputStream().use { input -> input.copyTo(out) }
                } ?: error("Failed to write to Downloads")

                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(itemUri, values, null, null)
                itemUri
            } else {
                @Suppress("DEPRECATION")
                val downloadsDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "OfflineVideoTube"
                ).apply { mkdirs() }
                val targetFile = resolveUniqueLocalFile(downloadsDir, cleanTitle, ext, "dl")
                source.inputStream().use { input ->
                    targetFile.outputStream().use { output -> input.copyTo(output) }
                }
                Uri.fromFile(targetFile)
            }
        }
    }

    suspend fun exportCutMp3ToDedicatedFolder(
        context: Context,
        sourceAudioPath: String,
        displayTitle: String,
        toDownloads: Boolean = false
    ): Result<Pair<Uri, String>> = withContext(Dispatchers.IO) {
        runCatching {
            val source = File(sourceAudioPath)
            require(source.exists() && source.length() > 0L) { "Cut MP3 file not found" }
            val cleanTitle = sanitizeMediaDisplayTitle(displayTitle, "Audio_Cut")
            val uniqueDisplayName = "${cleanTitle}_${System.currentTimeMillis() % 10_000}"
            val resolver = context.contentResolver

            if (toDownloads) {
                val relativeFolder = "${Environment.DIRECTORY_DOWNLOADS}/OfflineVideoTube/mp3Cut"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, "$uniqueDisplayName.mp3")
                        put(MediaStore.Downloads.MIME_TYPE, "audio/mpeg")
                        put(MediaStore.Downloads.RELATIVE_PATH, relativeFolder)
                        put(MediaStore.Downloads.IS_PENDING, 1)
                    }
                    val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    val itemUri = resolver.insert(collection, values)
                        ?: error("Could not create Downloads mp3Cut entry")
                    resolver.openOutputStream(itemUri)?.use { out ->
                        source.inputStream().use { input -> input.copyTo(out) }
                    } ?: error("Failed to write cut MP3")
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(itemUri, values, null, null)
                    itemUri to "$relativeFolder/$uniqueDisplayName.mp3"
                } else {
                    @Suppress("DEPRECATION")
                    val dir = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                        "OfflineVideoTube/mp3Cut"
                    ).apply { mkdirs() }
                    val targetFile = resolveUniqueCutFile(dir, cleanTitle, "mp3")
                    source.inputStream().use { input ->
                        targetFile.outputStream().use { out -> input.copyTo(out) }
                    }
                    Uri.fromFile(targetFile) to "Downloads/OfflineVideoTube/mp3Cut/${targetFile.name}"
                }
            } else {
                val relativeFolder = "${Environment.DIRECTORY_MUSIC}/OfflineVideoTube/mp3Cut"
                val values = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, "$uniqueDisplayName.mp3")
                    put(MediaStore.Audio.Media.MIME_TYPE, "audio/mpeg")
                    put(MediaStore.Audio.Media.TITLE, cleanTitle)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(MediaStore.Audio.Media.RELATIVE_PATH, relativeFolder)
                        put(MediaStore.Audio.Media.IS_PENDING, 1)
                    }
                }
                val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                } else {
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                }
                val itemUri = resolver.insert(collection, values)
                    ?: error("Could not create Music/OfflineVideoTube/mp3Cut entry")
                resolver.openOutputStream(itemUri)?.use { out ->
                    source.inputStream().use { input -> input.copyTo(out) }
                } ?: error("Failed to write cut MP3")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear()
                    values.put(MediaStore.Audio.Media.IS_PENDING, 0)
                    resolver.update(itemUri, values, null, null)
                }
                itemUri to "$relativeFolder/$uniqueDisplayName.mp3"
            }
        }
    }

    suspend fun exportMediaToUri(
        context: Context,
        sourcePath: String,
        targetUri: Uri
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val source = File(sourcePath)
            require(source.exists() && source.length() > 0L) { "Source media file not found" }
            context.contentResolver.openOutputStream(targetUri)?.use { out ->
                source.inputStream().use { input -> input.copyTo(out) }
            } ?: error("Failed to open target URI output stream")
            Unit
        }
    }
}
