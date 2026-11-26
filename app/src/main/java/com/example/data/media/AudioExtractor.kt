package com.example.data.media

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import kotlin.coroutines.resume

sealed class AudioExtractionResult {
    data class Success(val outputPath: String, val sizeBytes: Long) : AudioExtractionResult()
    data class Failure(val reason: String) : AudioExtractionResult()
}

internal fun isAacAudioMime(mime: String?): Boolean {
    val normalized = mime?.trim()?.lowercase() ?: return false
    return normalized == MediaFormat.MIMETYPE_AUDIO_AAC.lowercase() ||
        normalized == "audio/aac" ||
        normalized == "audio/mp4a"
}

internal fun findFirstAudioTrackIndex(trackMimes: List<String?>): Int {
    return trackMimes.indexOfFirst { mime ->
        mime?.trim()?.startsWith("audio/", ignoreCase = true) == true
    }
}

class AudioExtractor(private val context: Context) {

    @OptIn(UnstableApi::class)
    suspend fun extractHighQualityAudio(
        inputVideoPath: String,
        outputFileName: String,
        onProgress: (Int) -> Unit
    ): AudioExtractionResult {
        val inputFile = File(inputVideoPath)
        if (!inputFile.exists() || inputFile.length() == 0L) {
            return AudioExtractionResult.Failure("Source video file is missing.")
        }

        val audioDir = File(context.filesDir, "offline_audio").apply { mkdirs() }
        val sanitized = outputFileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val outputFile = File(audioDir, "${sanitized}.m4a")
        if (outputFile.exists()) outputFile.delete()

        val audioExt = listOf("mp3", "m4a", "aac", "ogg", "wav", "flac")
            .firstOrNull { inputVideoPath.endsWith(".$it", ignoreCase = true) }
        if (audioExt != null) {
            return withContext(Dispatchers.IO) {
                val directOut = File(audioDir, "${sanitized}.$audioExt")
                inputFile.copyTo(directOut, overwrite = true)
                onProgress(100)
                AudioExtractionResult.Success(directOut.absolutePath, directOut.length())
            }
        }

        // Inspect tracks first and perform fast lossless MediaExtractor -> MediaMuxer remux for AAC tracks
        // (avoids MediaCodec failures on emulators/devices when the source video already contains AAC audio).
        val probeAndRemux = withContext(Dispatchers.IO) {
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(inputFile.absolutePath)
                val trackMimes = (0 until extractor.trackCount).map { idx ->
                    runCatching { extractor.getTrackFormat(idx).getString(MediaFormat.KEY_MIME) }.getOrNull()
                }
                val audioTrackIndex = findFirstAudioTrackIndex(trackMimes)
                if (audioTrackIndex < 0) {
                    return@withContext AudioExtractionResult.Failure("This video has no audio track.")
                }

                val audioMime = trackMimes[audioTrackIndex]
                if (isAacAudioMime(audioMime)) {
                    val format = extractor.getTrackFormat(audioTrackIndex)
                    val remuxed = remuxAudioTrack(
                        extractor = extractor,
                        audioTrackIndex = audioTrackIndex,
                        format = format,
                        outputFile = outputFile,
                        onProgress = onProgress
                    )
                    if (remuxed && outputFile.exists() && outputFile.length() > 0L) {
                        return@withContext AudioExtractionResult.Success(
                            outputPath = outputFile.absolutePath,
                            sizeBytes = outputFile.length()
                        )
                    }
                    if (outputFile.exists()) outputFile.delete()
                }
                null // Fall back to Media3 Transformer for non-AAC tracks or remux failure
            } catch (_: Exception) {
                if (outputFile.exists()) outputFile.delete()
                null
            } finally {
                runCatching { extractor.release() }
            }
        }

        if (probeAndRemux != null) {
            return probeAndRemux
        }

        return withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { continuation ->
                var completed = false
                val progressHolder = ProgressHolder()

                val transformer = Transformer.Builder(context)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            if (!completed && continuation.isActive) {
                                completed = true
                                if (outputFile.exists() && outputFile.length() > 0L) {
                                    onProgress(100)
                                    continuation.resume(
                                        AudioExtractionResult.Success(
                                            outputPath = outputFile.absolutePath,
                                            sizeBytes = outputFile.length()
                                        )
                                    )
                                } else {
                                    if (outputFile.exists()) outputFile.delete()
                                    continuation.resume(
                                        AudioExtractionResult.Failure("Extracted audio file was empty.")
                                    )
                                }
                            }
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException
                        ) {
                            if (!completed && continuation.isActive) {
                                completed = true
                                if (outputFile.exists()) outputFile.delete()
                                continuation.resume(
                                    AudioExtractionResult.Failure(
                                        exportException.localizedMessage ?: "Audio extraction failed"
                                    )
                                )
                            }
                        }
                    })
                    .build()

                val mediaItem = MediaItem.fromUri(Uri.fromFile(inputFile))
                val editedMediaItem = EditedMediaItem.Builder(mediaItem)
                    .setRemoveVideo(true)
                    .build()

                try {
                    transformer.start(editedMediaItem, outputFile.absolutePath)

                    val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
                    val poller = object : Runnable {
                        override fun run() {
                            if (completed) return
                            val state = transformer.getProgress(progressHolder)
                            if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                                onProgress(progressHolder.progress.coerceIn(0, 99))
                            }
                            if (!completed) {
                                mainHandler.postDelayed(this, 250L)
                            }
                        }
                    }
                    mainHandler.postDelayed(poller, 250L)

                    continuation.invokeOnCancellation {
                        completed = true
                        mainHandler.removeCallbacks(poller)
                        transformer.cancel()
                    }
                } catch (e: Exception) {
                    if (!completed && continuation.isActive) {
                        completed = true
                        continuation.resume(
                            AudioExtractionResult.Failure(e.localizedMessage ?: "Unable to start audio extraction")
                        )
                    }
                }
            }
        }
    }

    private fun remuxAudioTrack(
        extractor: MediaExtractor,
        audioTrackIndex: Int,
        format: MediaFormat,
        outputFile: File,
        onProgress: (Int) -> Unit
    ): Boolean {
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        return try {
            extractor.selectTrack(audioTrackIndex)
            extractor.seekTo(0L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)

            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                format.getLong(MediaFormat.KEY_DURATION)
            } else {
                -1L
            }
            val maxInput = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(256 * 1024)
            } else {
                512 * 1024
            }

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val muxTrackIndex = muxer.addTrack(format)
            muxer.start()
            muxerStarted = true

            val buffer = ByteBuffer.allocate(maxInput)
            val bufferInfo = MediaCodec.BufferInfo()
            var lastPct = 5
            onProgress(lastPct)

            while (true) {
                bufferInfo.offset = 0
                val sampleSize = extractor.readSampleData(buffer, 0)
                if (sampleSize < 0) break

                bufferInfo.size = sampleSize
                bufferInfo.presentationTimeUs = extractor.sampleTime.coerceAtLeast(0L)
                val sampleFlags = extractor.sampleFlags
                var codecFlags = 0
                if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                    codecFlags = codecFlags or MediaCodec.BUFFER_FLAG_KEY_FRAME
                }
                if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0) {
                    codecFlags = codecFlags or MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
                }
                bufferInfo.flags = codecFlags
                muxer.writeSampleData(muxTrackIndex, buffer, bufferInfo)

                if (durationUs > 0L) {
                    val pct = ((bufferInfo.presentationTimeUs * 95L) / durationUs).toInt().coerceIn(5, 99)
                    if (pct > lastPct + 4) {
                        lastPct = pct
                        onProgress(pct)
                    }
                }
                if (!extractor.advance()) break
            }

            onProgress(100)
            true
        } catch (_: Exception) {
            false
        } finally {
            if (muxerStarted) {
                runCatching { muxer?.stop() }
            }
            runCatching { muxer?.release() }
        }
    }

    suspend fun exportAudioToDeviceMusic(
        sourceAudioPath: String,
        displayTitle: String
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val source = File(sourceAudioPath)
            require(source.exists()) { "Audio file not found" }
            val isMp3 = source.extension.equals("mp3", ignoreCase = true)
            val mimeType = if (isMp3) "audio/mpeg" else "audio/mp4"
            val ext = if (isMp3) "mp3" else "m4a"
            val cleanTitle = displayTitle.replace(Regex("[^A-Za-z0-9 ._-]"), "").trim().ifBlank { "Offline_Audio" }

            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, "$cleanTitle.$ext")
                put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/OfflineYouTube")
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
            } ?: error("Failed to open output stream")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Audio.Media.IS_PENDING, 0)
                resolver.update(itemUri, values, null, null)
            }
            itemUri
        }
    }
}
