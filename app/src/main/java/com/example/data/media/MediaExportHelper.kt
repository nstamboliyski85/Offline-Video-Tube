package com.example.data.media

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

enum class SystemToneType(
    val label: String,
    val folderName: String
) {
    RINGTONE("Ringtone", "Ringtones/OfflineVideoTube"),
    ALARM("Alarm", "Alarms/OfflineVideoTube");

    fun resolveAndroidDirectory(): String = when (this) {
        RINGTONE -> Environment.DIRECTORY_RINGTONES
        ALARM -> Environment.DIRECTORY_ALARMS
    }
}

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
        val lower = url.lowercase()
        if (lower.contains("mime=audio/mp4") || lower.contains("itag=140") || lower.contains("itag=139")) {
            return "m4a"
        }
        if (lower.contains("mime=audio/webm") || lower.contains("itag=251")) {
            return "opus"
        }
    }
    return if (isAudioHint) "m4a" else "mp4"
}

data class DiscoveredOfflineMedia(
    val displayName: String,
    val extension: String,
    val isAudio: Boolean,
    val sizeBytes: Long,
    val locationLabel: String,
    val contentUri: Uri? = null,
    val localFilePath: String? = null
)

private val STRIP_KNOWN_EXT_REGEX = Regex(
    "\\.(mp4|webm|mkv|mov|m4v|mp3|m4a|ogg|opus|wav|aac|flac)$",
    RegexOption.IGNORE_CASE
)

private val EMBEDDED_BACKUP_ID_SUFFIX_REGEX = Regex(
    "__(yt_[A-Za-z0-9_-]{6,16}|local_[A-Za-z0-9_-]{4,24}|cut_[A-Za-z0-9_-]{4,24}|ext_[A-Za-z0-9_-]{4,24}|[A-Za-z0-9_-]{11})$",
    RegexOption.IGNORE_CASE
)

fun stripEmbeddedBackupId(rawNameOrTitle: String): String {
    val withoutExt = rawNameOrTitle.trim().replace(STRIP_KNOWN_EXT_REGEX, "")
    return withoutExt.replace(EMBEDDED_BACKUP_ID_SUFFIX_REGEX, "").trim().ifBlank { withoutExt }
}

fun normalizeMediaMatchKey(rawNameOrTitle: String): String {
    val withoutExt = stripEmbeddedBackupId(rawNameOrTitle)
    val withoutCutSuffix = withoutExt
        .replace(Regex("_[0-9a-fA-F]{4}$"), "")
        .replace(Regex("_\\d{1,4}$"), "")
    return withoutCutSuffix
        .lowercase(java.util.Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}]+"), "")
}

data class PermanentMediaRef(
    val displayName: String,
    val contentUri: String,
    val relativePath: String,
    val sizeBytes: Long,
    val isAudio: Boolean
)

private val EMBEDDED_BACKUP_ID_REGEX = Regex(
    "__([A-Za-z0-9_-]{3,40})\\.(mp4|webm|mkv|mov|m4v|mp3|m4a|ogg|opus|wav|aac|flac)$",
    RegexOption.IGNORE_CASE
)

fun buildPermanentBackupFileName(title: String, mediaId: String, extension: String): String {
    val cleanExt = extension.trim().trimStart('.').lowercase().ifBlank { "mp4" }
    val cleanTitle = sanitizeMediaDisplayTitle(title, "Offline_Media")
        .take(64)
        .trim()
        .ifBlank { "Offline_Media" }
    val cleanId = mediaId.trim()
        .replace(Regex("[^A-Za-z0-9_-]"), "_")
        .take(36)
        .ifBlank { "clip" }
    return "${cleanTitle}__${cleanId}.${cleanExt}"
}

fun extractEmbeddedBackupId(fileName: String): String? {
    val trimmed = fileName.trim()
    EMBEDDED_BACKUP_ID_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }?.let {
        return it
    }
    return EMBEDDED_BACKUP_ID_SUFFIX_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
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
        displayTitle: String,
        artist: String? = null,
        sourcePlatform: String? = null
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val source = File(sourceVideoPath)
            require(source.exists() && source.length() > 0L) { "Video file not found" }
            val ext = source.extension.lowercase().ifBlank { "mp4" }
            val mimeType = resolveMediaShareMimeType(sourceVideoPath, isAudio = false)
            val cleanTitle = sanitizeMediaDisplayTitle(displayTitle, "Offline_Video")
            val cleanArtist = artist?.trim()?.takeIf { it.isNotBlank() }
            val cleanSource = sourcePlatform?.trim()?.takeIf { it.isNotBlank() }

            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, "$cleanTitle.$ext")
                put(MediaStore.Video.Media.TITLE, cleanTitle)
                put(MediaStore.Video.Media.MIME_TYPE, mimeType)
                if (cleanArtist != null) put(MediaStore.Video.Media.ARTIST, cleanArtist)
                if (cleanSource != null) {
                    put(MediaStore.Video.Media.ALBUM, "Offline Video Tube • $cleanSource")
                    put(MediaStore.Video.Media.DESCRIPTION, "Source: $cleanSource" + (cleanArtist?.let { " • $it" } ?: ""))
                }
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
        displayTitle: String,
        artist: String? = null,
        sourcePlatform: String? = null
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val source = File(sourceAudioPath)
            require(source.exists() && source.length() > 0L) { "Audio file not found" }
            val ext = source.extension.lowercase().ifBlank { "mp3" }
            val mimeType = resolveMediaShareMimeType(sourceAudioPath, isAudio = true)
            val cleanTitle = sanitizeMediaDisplayTitle(displayTitle, "Offline_Audio")
            val cleanArtist = artist?.trim()?.takeIf { it.isNotBlank() }
            val cleanSource = sourcePlatform?.trim()?.takeIf { it.isNotBlank() }

            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, "$cleanTitle.$ext")
                put(MediaStore.Audio.Media.TITLE, cleanTitle)
                put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                if (cleanArtist != null) put(MediaStore.Audio.Media.ARTIST, cleanArtist)
                if (cleanSource != null) put(MediaStore.Audio.Media.ALBUM, "Offline Video Tube • $cleanSource")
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
        }.onFailure { err ->
            if (err !is kotlinx.coroutines.CancellationException) {
                AppErrorLogger.recordError(
                    category = AppErrorCategory.AUDIO_EXPORT,
                    title = displayTitle.ifBlank { "Audio export error" },
                    error = err,
                    contextDetails = "Source: $sourceAudioPath"
                )
            }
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

    suspend fun copyContentUriToAppStorage(
        context: Context,
        uri: Uri,
        targetFile: File
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            targetFile.parentFile?.mkdirs()
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(targetFile).use { output ->
                    input.copyTo(output)
                }
            } ?: error("Unable to open input stream")
            targetFile.exists() && targetFile.length() > 0L
        }.getOrDefault(false)
    }

    suspend fun scanPublicOfflineFoldersForMedia(
        context: Context
    ): List<DiscoveredOfflineMedia> = withContext(Dispatchers.IO) {
        val results = mutableListOf<DiscoveredOfflineMedia>()
        val seenKeys = mutableSetOf<String>()

        fun addLocalDir(dir: File, isAudioDir: Boolean, labelPrefix: String) {
            if (!dir.exists() || !dir.isDirectory) return
            dir.listFiles()?.forEach { file ->
                if (file.isFile && file.length() > 0L) {
                    val ext = file.extension.lowercase()
                    val validExt = ext in KNOWN_AUDIO_EXTENSIONS || ext in KNOWN_VIDEO_EXTENSIONS
                    if (!validExt) return@forEach
                    val isAudio = isAudioDir || isAudioMediaExtension(ext)
                    val dedupKey = "file:${file.absolutePath}"
                    if (seenKeys.add(dedupKey)) {
                        results.add(
                            DiscoveredOfflineMedia(
                                displayName = file.name,
                                extension = ext,
                                isAudio = isAudio,
                                sizeBytes = file.length(),
                                locationLabel = "$labelPrefix/${file.name}",
                                localFilePath = file.absolutePath
                            )
                        )
                    }
                }
            }
        }

        addLocalDir(File(context.filesDir, "offline_videos"), false, "App Offline Storage (offline_videos")
        addLocalDir(File(context.filesDir, "offline_audio"), true, "App Offline Storage (offline_audio")
        addLocalDir(File(context.filesDir, "offline_audio/mp3Cut"), true, "App Offline Storage (offline_audio/mp3Cut")

        val resolver = context.contentResolver

        fun queryCollection(
            collectionUri: Uri,
            defaultIsAudio: Boolean,
            folderFallback: String
        ) {
            runCatching {
                val projection = buildList {
                    add(MediaStore.MediaColumns._ID)
                    add(MediaStore.MediaColumns.DISPLAY_NAME)
                    add(MediaStore.MediaColumns.SIZE)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        add(MediaStore.MediaColumns.RELATIVE_PATH)
                    }
                }.toTypedArray()

                val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
                } else {
                    null
                }
                val selectionArgs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    arrayOf("%OfflineVideoTube%")
                } else {
                    null
                }

                resolver.query(collectionUri, projection, selection, selectionArgs, null)?.use { cursor ->
                    val idCol = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                    val nameCol = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                    val sizeCol = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                    val relCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                    } else -1

                    while (cursor.moveToNext()) {
                        val id = if (idCol >= 0) cursor.getLong(idCol) else continue
                        val displayName = if (nameCol >= 0) cursor.getString(nameCol).orEmpty() else continue
                        if (displayName.isBlank()) continue
                        val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                        val relPath = if (relCol >= 0) cursor.getString(relCol).orEmpty() else folderFallback
                        if (!relPath.contains("OfflineVideoTube", ignoreCase = true) && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                            continue
                        }
                        val ext = displayName.substringAfterLast('.', "").lowercase()
                        val validExt = ext in KNOWN_AUDIO_EXTENSIONS || ext in KNOWN_VIDEO_EXTENSIONS
                        if (!validExt) continue
                        val isAudio = defaultIsAudio || isAudioMediaExtension(ext)
                        val contentUri = ContentUris.withAppendedId(collectionUri, id)
                        val cleanRel = relPath.trimEnd('/')
                        val dedupKey = "uri:$contentUri"
                        if (seenKeys.add(dedupKey)) {
                            results.add(
                                DiscoveredOfflineMedia(
                                    displayName = displayName,
                                    extension = ext,
                                    isAudio = isAudio,
                                    sizeBytes = size,
                                    locationLabel = "$cleanRel/$displayName",
                                    contentUri = contentUri
                                )
                            )
                        }
                    }
                }
            }
        }

        val videoCollection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        }
        val audioCollection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }
        queryCollection(videoCollection, defaultIsAudio = false, folderFallback = "Movies/OfflineVideoTube")
        queryCollection(audioCollection, defaultIsAudio = true, folderFallback = "Music/OfflineVideoTube")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            queryCollection(
                MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                defaultIsAudio = false,
                folderFallback = "Downloads/OfflineVideoTube"
            )
        }

        results
    }

    suspend fun scanTreeUriForMedia(
        context: Context,
        treeUri: Uri
    ): List<DiscoveredOfflineMedia> = withContext(Dispatchers.IO) {
        val results = mutableListOf<DiscoveredOfflineMedia>()
        val resolver = context.contentResolver

        fun walkFolder(docId: String, pathPrefix: String, depth: Int) {
            if (depth > 3) return
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE
            )
            runCatching {
                resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)

                    while (cursor.moveToNext()) {
                        val childId = if (idCol >= 0) cursor.getString(idCol) else continue
                        val name = if (nameCol >= 0) cursor.getString(nameCol).orEmpty() else continue
                        val mime = if (mimeCol >= 0) cursor.getString(mimeCol).orEmpty() else ""
                        val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L

                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            walkFolder(childId, "$pathPrefix/$name", depth + 1)
                        } else {
                            val ext = name.substringAfterLast('.', "").lowercase()
                            val validExt = ext in KNOWN_AUDIO_EXTENSIONS || ext in KNOWN_VIDEO_EXTENSIONS
                            if (validExt) {
                                val isAudio = mime.startsWith("audio/") || isAudioMediaExtension(ext)
                                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                                results.add(
                                    DiscoveredOfflineMedia(
                                        displayName = name,
                                        extension = ext,
                                        isAudio = isAudio,
                                        sizeBytes = size,
                                        locationLabel = "$pathPrefix/$name",
                                        contentUri = docUri
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }

        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
        if (!rootDocId.isNullOrBlank()) {
            val rootName = rootDocId.substringAfterLast(':').ifBlank { "Selected Folder" }
            walkFolder(rootDocId, rootName, 0)
        }
        results
    }

    suspend fun exportAudioToSystemTones(
        context: Context,
        sourceAudioPath: String,
        displayTitle: String,
        artist: String = "",
        toneType: SystemToneType
    ): Result<Pair<Uri, String>> = withContext(Dispatchers.IO) {
        runCatching {
            val source = File(sourceAudioPath)
            require(source.exists() && source.length() > 0L) { "MP3 audio file not found" }
            val ext = source.extension.lowercase().ifBlank { "mp3" }
            val mimeType = resolveMediaShareMimeType(sourceAudioPath, isAudio = true)
            val cleanTitle = sanitizeMediaDisplayTitle(displayTitle, "Custom_${toneType.label}")
            val cleanArtist = artist.trim().take(120)
            val resolver = context.contentResolver

            val relativeFolder = "${toneType.resolveAndroidDirectory()}/OfflineVideoTube"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, "$cleanTitle.$ext")
                    put(MediaStore.Audio.Media.TITLE, cleanTitle)
                    if (cleanArtist.isNotEmpty()) {
                        put(MediaStore.Audio.Media.ARTIST, cleanArtist)
                    }
                    put(MediaStore.Audio.Media.ALBUM, "Offline Video Tube")
                    put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                    put(MediaStore.Audio.Media.RELATIVE_PATH, relativeFolder)
                    put(MediaStore.Audio.Media.IS_RINGTONE, if (toneType == SystemToneType.RINGTONE) 1 else 0)
                    put(MediaStore.Audio.Media.IS_ALARM, if (toneType == SystemToneType.ALARM) 1 else 0)
                    put(MediaStore.Audio.Media.IS_NOTIFICATION, 0)
                    put(MediaStore.Audio.Media.IS_MUSIC, 0)
                    put(MediaStore.Audio.Media.IS_PENDING, 1)
                }
                val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val itemUri = resolver.insert(collection, values)
                    ?: error("Could not save to ${toneType.folderName}")
                resolver.openOutputStream(itemUri)?.use { out ->
                    source.inputStream().use { input -> input.copyTo(out) }
                } ?: error("Failed to write ${toneType.label} audio")
                values.clear()
                values.put(MediaStore.Audio.Media.IS_PENDING, 0)
                resolver.update(itemUri, values, null, null)
                itemUri to "${toneType.folderName}/$cleanTitle.$ext"
            } else {
                val values = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, "$cleanTitle.$ext")
                    put(MediaStore.Audio.Media.TITLE, cleanTitle)
                    if (cleanArtist.isNotEmpty()) {
                        put(MediaStore.Audio.Media.ARTIST, cleanArtist)
                    }
                    put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                    put(MediaStore.Audio.Media.IS_RINGTONE, if (toneType == SystemToneType.RINGTONE) 1 else 0)
                    put(MediaStore.Audio.Media.IS_ALARM, if (toneType == SystemToneType.ALARM) 1 else 0)
                    put(MediaStore.Audio.Media.IS_MUSIC, 0)
                }
                val itemUri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                    ?: error("Could not save to ${toneType.label} library")
                resolver.openOutputStream(itemUri)?.use { out ->
                    source.inputStream().use { input -> input.copyTo(out) }
                } ?: error("Failed to write ${toneType.label} audio")
                itemUri to "${toneType.folderName}/$cleanTitle.$ext"
            }
        }
    }

    fun isUriReadable(context: Context, uriString: String?): Boolean {
        val raw = uriString?.trim()?.takeIf { it.isNotBlank() } ?: return false
        return runCatching {
            val uri = Uri.parse(raw)
            context.contentResolver.openInputStream(uri)?.use { stream ->
                stream.read() >= 0
            } ?: false
        }.getOrDefault(false)
    }

    private fun findExistingMediaStoreEntry(
        context: Context,
        collection: Uri,
        displayName: String,
        relativePathPrefix: String,
        minSizeBytes: Long
    ): PermanentMediaRef? {
        return runCatching {
            val resolver = context.contentResolver
            val projection = buildList {
                add(MediaStore.MediaColumns._ID)
                add(MediaStore.MediaColumns.DISPLAY_NAME)
                add(MediaStore.MediaColumns.SIZE)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    add(MediaStore.MediaColumns.RELATIVE_PATH)
                }
            }.toTypedArray()
            val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
            } else {
                "${MediaStore.MediaColumns.DISPLAY_NAME} = ?"
            }
            val args = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                arrayOf(displayName, "%${relativePathPrefix.trim('/')}%")
            } else {
                arrayOf(displayName)
            }
            resolver.query(collection, projection, selection, args, null)?.use { cursor ->
                val idCol = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                val nameCol = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                while (cursor.moveToNext()) {
                    val id = if (idCol >= 0) cursor.getLong(idCol) else continue
                    val name = if (nameCol >= 0) cursor.getString(nameCol).orEmpty() else continue
                    val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                    if (size >= minSizeBytes && size > 0L) {
                        val itemUri = ContentUris.withAppendedId(collection, id)
                        return@runCatching PermanentMediaRef(
                            displayName = name,
                            contentUri = itemUri.toString(),
                            relativePath = "${relativePathPrefix.trimEnd('/')}/$name",
                            sizeBytes = size,
                            isAudio = isAudioMediaExtension(name.substringAfterLast('.', ""))
                        )
                    }
                }
            }
            null
        }.getOrNull()
    }

    suspend fun ensureVideoInPermanentStorage(
        context: Context,
        sourceVideoPath: String,
        displayTitle: String,
        mediaId: String,
        artist: String? = null,
        sourcePlatform: String? = null
    ): Result<PermanentMediaRef> = withContext(Dispatchers.IO) {
        runCatching {
            val source = File(sourceVideoPath)
            require(source.exists() && source.length() > 0L) { "Video file not found" }
            val ext = source.extension.lowercase().ifBlank { "mp4" }
            val fileName = buildPermanentBackupFileName(displayTitle, mediaId, ext)
            val cleanTitle = sanitizeMediaDisplayTitle(stripEmbeddedBackupId(displayTitle), "Offline_Video")
            val cleanArtist = artist?.trim()?.takeIf { it.isNotBlank() }
            val cleanSource = sourcePlatform?.trim()?.takeIf { it.isNotBlank() }
            val relativeFolder = "${Environment.DIRECTORY_MOVIES}/OfflineVideoTube"
            val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            }
            findExistingMediaStoreEntry(
                context = context,
                collection = collection,
                displayName = fileName,
                relativePathPrefix = relativeFolder,
                minSizeBytes = (source.length() * 98L) / 100L
            )?.let { return@runCatching it.copy(isAudio = false) }

            val mimeType = resolveMediaShareMimeType(sourceVideoPath, isAudio = false)
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.TITLE, cleanTitle)
                put(MediaStore.Video.Media.MIME_TYPE, mimeType)
                if (cleanArtist != null) put(MediaStore.Video.Media.ARTIST, cleanArtist)
                if (cleanSource != null) {
                    put(MediaStore.Video.Media.ALBUM, "Offline Video Tube • $cleanSource")
                    put(MediaStore.Video.Media.DESCRIPTION, "Source: $cleanSource" + (cleanArtist?.let { " • $it" } ?: ""))
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Video.Media.RELATIVE_PATH, relativeFolder)
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }
            val resolver = context.contentResolver
            val itemUri = resolver.insert(collection, values)
                ?: error("Could not create permanent video entry")
            resolver.openOutputStream(itemUri)?.use { out ->
                source.inputStream().use { input -> input.copyTo(out) }
            } ?: error("Failed to write permanent video")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(itemUri, values, null, null)
            }
            PermanentMediaRef(
                displayName = fileName,
                contentUri = itemUri.toString(),
                relativePath = "$relativeFolder/$fileName",
                sizeBytes = source.length(),
                isAudio = false
            )
        }
    }

    suspend fun ensureAudioInPermanentStorage(
        context: Context,
        sourceAudioPath: String,
        displayTitle: String,
        mediaId: String,
        isMp3Cut: Boolean = false,
        artist: String? = null,
        sourcePlatform: String? = null
    ): Result<PermanentMediaRef> = withContext(Dispatchers.IO) {
        runCatching {
            val source = File(sourceAudioPath)
            require(source.exists() && source.length() > 0L) { "Audio file not found" }
            val ext = source.extension.lowercase().ifBlank { "mp3" }
            val fileName = buildPermanentBackupFileName(displayTitle, mediaId, ext)
            val cleanTitle = sanitizeMediaDisplayTitle(stripEmbeddedBackupId(displayTitle), "Offline_Audio")
            val cleanArtist = artist?.trim()?.takeIf { it.isNotBlank() }
            val cleanSource = sourcePlatform?.trim()?.takeIf { it.isNotBlank() }
            val relativeFolder = if (isMp3Cut) {
                "${Environment.DIRECTORY_MUSIC}/OfflineVideoTube/mp3Cut"
            } else {
                "${Environment.DIRECTORY_MUSIC}/OfflineVideoTube"
            }
            val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            }
            findExistingMediaStoreEntry(
                context = context,
                collection = collection,
                displayName = fileName,
                relativePathPrefix = relativeFolder,
                minSizeBytes = (source.length() * 98L) / 100L
            )?.let { return@runCatching it.copy(isAudio = true) }

            val mimeType = resolveMediaShareMimeType(sourceAudioPath, isAudio = true)
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Audio.Media.TITLE, cleanTitle)
                put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                if (cleanArtist != null) put(MediaStore.Audio.Media.ARTIST, cleanArtist)
                if (cleanSource != null) put(MediaStore.Audio.Media.ALBUM, "Offline Video Tube • $cleanSource")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Audio.Media.RELATIVE_PATH, relativeFolder)
                    put(MediaStore.Audio.Media.IS_PENDING, 1)
                }
            }
            val resolver = context.contentResolver
            val itemUri = resolver.insert(collection, values)
                ?: error("Could not create permanent audio entry")
            resolver.openOutputStream(itemUri)?.use { out ->
                source.inputStream().use { input -> input.copyTo(out) }
            } ?: error("Failed to write permanent audio")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Audio.Media.IS_PENDING, 0)
                resolver.update(itemUri, values, null, null)
            }
            PermanentMediaRef(
                displayName = fileName,
                contentUri = itemUri.toString(),
                relativePath = "$relativeFolder/$fileName",
                sizeBytes = source.length(),
                isAudio = true
            )
        }
    }

    private fun getOrCreateChildDir(context: Context, treeUri: Uri, parentDocId: String, dirName: String): String? {
        val resolver = context.contentResolver
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        runCatching {
            resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                while (cursor.moveToNext()) {
                    val mime = if (mimeCol >= 0) cursor.getString(mimeCol).orEmpty() else ""
                    val name = if (nameCol >= 0) cursor.getString(nameCol).orEmpty() else ""
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR && name.equals(dirName, ignoreCase = true)) {
                        return if (idCol >= 0) cursor.getString(idCol) else null
                    }
                }
            }
        }
        val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId)
        return runCatching {
            val created = DocumentsContract.createDocument(
                resolver,
                parentUri,
                DocumentsContract.Document.MIME_TYPE_DIR,
                dirName
            )
            created?.let { DocumentsContract.getDocumentId(it) }
        }.getOrNull()
    }

    private fun findChildDocument(
        context: Context,
        treeUri: Uri,
        parentDocId: String,
        fileName: String
    ): Pair<Uri, Long>? {
        val resolver = context.contentResolver
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_SIZE
        )
        return runCatching {
            resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                while (cursor.moveToNext()) {
                    val name = if (nameCol >= 0) cursor.getString(nameCol).orEmpty() else continue
                    if (name.equals(fileName, ignoreCase = true)) {
                        val id = if (idCol >= 0) cursor.getString(idCol) else continue
                        val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                        return@runCatching DocumentsContract.buildDocumentUriUsingTree(treeUri, id) to size
                    }
                }
            }
            null
        }.getOrNull()
    }

    suspend fun copyPermanentMediaToTreeUri(
        context: Context,
        treeUri: Uri,
        sourcePath: String,
        targetFileName: String,
        isAudio: Boolean
    ): Result<PermanentMediaRef> = withContext(Dispatchers.IO) {
        runCatching {
            val source = File(sourcePath)
            require(source.exists() && source.length() > 0L) { "Source media file not found" }
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val subName = if (isAudio) "audio" else "videos"
            val targetDirDocId = getOrCreateChildDir(context, treeUri, rootDocId, subName) ?: rootDocId
            val rootLabel = rootDocId.substringAfterLast(':').ifBlank { "Backup Folder" }
            val existing = findChildDocument(context, treeUri, targetDirDocId, targetFileName)
            if (existing != null && existing.second >= (source.length() * 98L) / 100L) {
                return@runCatching PermanentMediaRef(
                    displayName = targetFileName,
                    contentUri = existing.first.toString(),
                    relativePath = "$rootLabel/$subName/$targetFileName",
                    sizeBytes = existing.second,
                    isAudio = isAudio
                )
            }
            val mimeType = resolveMediaShareMimeType(sourcePath, isAudio = isAudio)
            val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, targetDirDocId)
            val docUri = existing?.first ?: DocumentsContract.createDocument(
                context.contentResolver,
                parentUri,
                mimeType,
                targetFileName
            ) ?: error("Unable to create $targetFileName in backup folder")
            context.contentResolver.openOutputStream(docUri, "wt")?.use { out ->
                source.inputStream().use { input -> input.copyTo(out) }
            } ?: error("Unable to write $targetFileName")
            PermanentMediaRef(
                displayName = targetFileName,
                contentUri = docUri.toString(),
                relativePath = "$rootLabel/$subName/$targetFileName",
                sizeBytes = source.length(),
                isAudio = isAudio
            )
        }
    }

    suspend fun writeTextToTreeUri(
        context: Context,
        treeUri: Uri,
        fileName: String,
        mimeType: String,
        text: String
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
            val existing = findChildDocument(context, treeUri, rootDocId, fileName)?.first
            val docUri = existing ?: DocumentsContract.createDocument(
                context.contentResolver,
                parentUri,
                mimeType,
                fileName
            ) ?: error("Unable to create $fileName in backup folder")
            context.contentResolver.openOutputStream(docUri, "wt")?.use { out ->
                out.write(text.toByteArray(Charsets.UTF_8))
            } ?: error("Unable to write $fileName")
            docUri
        }
    }

    fun openSystemSoundSettings(context: Context): Boolean {
        return runCatching {
            val intent = Intent(Settings.ACTION_SOUND_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.isSuccess
    }
}
