package com.example.data.media

import android.content.ContentValues
import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import kotlin.coroutines.coroutineContext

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

    companion object {
        private const val ENCODING_PCM_32BIT_COMPAT = 22
        private const val CODEC_TIMEOUT_US = 10_000L
    }

    suspend fun extractHighQualityAudio(
        inputVideoPath: String,
        outputFileName: String,
        bitrateKbps: Int = 320,
        title: String? = null,
        artist: String? = null,
        onProgress: (Int) -> Unit
    ): AudioExtractionResult = withContext(Dispatchers.IO) {
        val inputFile = File(inputVideoPath)
        if (!inputFile.exists() || inputFile.length() == 0L) {
            return@withContext AudioExtractionResult.Failure("Source media file is missing.")
        }

        val audioDir = File(context.filesDir, "offline_audio").apply { mkdirs() }
        val sanitized = sanitizeMediaFileName(outputFileName, "offline_audio")
        val outputFile = File(audioDir, "${sanitized}.mp3")
        val legacyM4a = File(audioDir, "${sanitized}.m4a")
        if (outputFile.exists()) outputFile.delete()
        if (legacyM4a.exists()) legacyM4a.delete()

        if (inputVideoPath.endsWith(".mp3", ignoreCase = true)) {
            inputFile.copyTo(outputFile, overwrite = true)
            onProgress(100)
            return@withContext AudioExtractionResult.Success(outputFile.absolutePath, outputFile.length())
        }

        val tempFile = File(audioDir, "${sanitized}.mp3.tmp")
        if (tempFile.exists()) tempFile.delete()

        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var decoderStarted = false
        var encoder: Mp3LameEncoder? = null

        try {
            extractor.setDataSource(inputFile.absolutePath)
            val trackMimes = (0 until extractor.trackCount).map { idx ->
                runCatching { extractor.getTrackFormat(idx).getString(MediaFormat.KEY_MIME) }.getOrNull()
            }
            val audioTrackIndex = findFirstAudioTrackIndex(trackMimes)
            if (audioTrackIndex < 0) {
                return@withContext AudioExtractionResult.Failure("This video has no audio track.")
            }

            extractor.selectTrack(audioTrackIndex)
            extractor.seekTo(0L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)

            val trackFormat = extractor.getTrackFormat(audioTrackIndex)
            val mime = trackFormat.getString(MediaFormat.KEY_MIME)
                ?: return@withContext AudioExtractionResult.Failure("Unsupported audio track format.")

            val initialSampleRate = if (trackFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                trackFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else {
                44100
            }
            val initialChannels = if (trackFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                trackFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else {
                2
            }
            val initialPcmEncoding = if (trackFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                trackFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else {
                AudioFormat.ENCODING_PCM_16BIT
            }
            val durationUs = if (trackFormat.containsKey(MediaFormat.KEY_DURATION)) {
                trackFormat.getLong(MediaFormat.KEY_DURATION)
            } else {
                -1L
            }

            val resolvedQuality = if (bitrateKbps >= 320) {
                Mp3LameEncoder.QUALITY_HIGHEST
            } else {
                Mp3LameEncoder.QUALITY_HIGH
            }

            var lastPct = 5
            onProgress(lastPct)

            BufferedOutputStream(FileOutputStream(tempFile), 64 * 1024).use { mp3Out ->
                if (mime.equals(MediaFormat.MIMETYPE_AUDIO_RAW, ignoreCase = true)) {
                    val rawEncoder = Mp3LameEncoder(
                        inputSampleRate = initialSampleRate,
                        inputChannels = initialChannels,
                        requestedBitrateKbps = bitrateKbps,
                        qualityLevel = resolvedQuality,
                        title = title,
                        artist = artist
                    ).also { encoder = it }

                    val maxInput = if (trackFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        trackFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(32 * 1024)
                    } else {
                        64 * 1024
                    }
                    val buffer = ByteBuffer.allocate(maxInput)
                    val byteScratch = ByteArray(maxInput)

                    while (true) {
                        coroutineContext.ensureActive()
                        val sampleSize = extractor.readSampleData(buffer, 0)
                        if (sampleSize < 0) break

                        buffer.position(0)
                        buffer.limit(sampleSize)
                        val chunk = if (sampleSize <= byteScratch.size) byteScratch else ByteArray(sampleSize)
                        buffer.get(chunk, 0, sampleSize)
                        encodeChunkByFormat(rawEncoder, initialPcmEncoding, chunk, sampleSize, mp3Out)

                        if (durationUs > 0L) {
                            val pct = ((extractor.sampleTime.coerceAtLeast(0L) * 94L) / durationUs)
                                .toInt()
                                .coerceIn(5, 99)
                            if (pct > lastPct + 3) {
                                lastPct = pct
                                onProgress(pct)
                            }
                        }
                        if (!extractor.advance()) break
                    }
                    rawEncoder.finish(mp3Out)
                } else {
                    val codec = MediaCodec.createDecoderByType(mime).also { decoder = it }
                    codec.configure(trackFormat, null, null, 0)
                    codec.start()
                    decoderStarted = true

                    var activeSampleRate = initialSampleRate
                    var activeChannels = initialChannels
                    var activePcmEncoding = initialPcmEncoding
                    var extractorExhausted = false
                    var inputDone = false
                    var outputDone = false
                    val bufferInfo = MediaCodec.BufferInfo()
                    var pcmScratch = ByteArray(64 * 1024)

                    while (!outputDone) {
                        coroutineContext.ensureActive()

                        if (!inputDone) {
                            val inIndex = codec.dequeueInputBuffer(CODEC_TIMEOUT_US)
                            if (inIndex >= 0) {
                                if (extractorExhausted) {
                                    codec.queueInputBuffer(
                                        inIndex,
                                        0,
                                        0,
                                        0L,
                                        MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                    )
                                    inputDone = true
                                } else {
                                    val inBuffer = codec.getInputBuffer(inIndex)
                                    if (inBuffer != null) {
                                        inBuffer.clear()
                                        val sampleSize = extractor.readSampleData(inBuffer, 0)
                                        if (sampleSize < 0) {
                                            codec.queueInputBuffer(
                                                inIndex,
                                                0,
                                                0,
                                                0L,
                                                MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                            )
                                            inputDone = true
                                        } else {
                                            val pts = extractor.sampleTime.coerceAtLeast(0L)
                                            codec.queueInputBuffer(inIndex, 0, sampleSize, pts, 0)
                                            if (!extractor.advance()) {
                                                extractorExhausted = true
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        val outIndex = codec.dequeueOutputBuffer(bufferInfo, CODEC_TIMEOUT_US)
                        when {
                            outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                                val outFormat = codec.outputFormat
                                if (outFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                    activeSampleRate = outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                                }
                                if (outFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                    activeChannels = outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                                }
                                if (outFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                                    activePcmEncoding = outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                                }
                            }

                            outIndex >= 0 -> {
                                val size = bufferInfo.size
                                if (size > 0) {
                                    val outBuffer = codec.getOutputBuffer(outIndex)
                                    if (outBuffer != null) {
                                        val activeEncoder = encoder ?: Mp3LameEncoder(
                                            inputSampleRate = activeSampleRate,
                                            inputChannels = activeChannels,
                                            requestedBitrateKbps = bitrateKbps,
                                            qualityLevel = resolvedQuality,
                                            title = title,
                                            artist = artist
                                        ).also { encoder = it }

                                        if (pcmScratch.size < size) {
                                            pcmScratch = ByteArray(size)
                                        }
                                        outBuffer.position(bufferInfo.offset)
                                        outBuffer.limit(bufferInfo.offset + size)
                                        outBuffer.get(pcmScratch, 0, size)

                                        encodeChunkByFormat(
                                            encoder = activeEncoder,
                                            pcmEncoding = activePcmEncoding,
                                            pcmBytes = pcmScratch,
                                            sizeBytes = size,
                                            mp3Out = mp3Out
                                        )
                                    }
                                }

                                if (durationUs > 0L && bufferInfo.presentationTimeUs > 0L) {
                                    val pct = ((bufferInfo.presentationTimeUs * 94L) / durationUs)
                                        .toInt()
                                        .coerceIn(5, 99)
                                    if (pct > lastPct + 3) {
                                        lastPct = pct
                                        onProgress(pct)
                                    }
                                }

                                codec.releaseOutputBuffer(outIndex, false)
                                if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                    outputDone = true
                                }
                            }
                        }
                    }
                    encoder?.finish(mp3Out)
                }
                mp3Out.flush()
            }

            if (!tempFile.exists() || tempFile.length() == 0L) {
                tempFile.delete()
                return@withContext AudioExtractionResult.Failure("Encoded MP3 file was empty.")
            }

            if (!tempFile.renameTo(outputFile)) {
                tempFile.copyTo(outputFile, overwrite = true)
                tempFile.delete()
            }

            if (!outputFile.exists() || outputFile.length() == 0L) {
                return@withContext AudioExtractionResult.Failure("Failed to finalize MP3 output.")
            }

            if (!title.isNullOrBlank() || !artist.isNullOrBlank()) {
                Mp3Id3TagHelper.writeMp3Id3Tags(
                    filePath = outputFile.absolutePath,
                    title = title?.trim().orEmpty().ifBlank { outputFile.nameWithoutExtension },
                    artist = artist?.trim().orEmpty(),
                    album = "Offline Video Tube"
                )
            }

            onProgress(100)
            AudioExtractionResult.Success(
                outputPath = outputFile.absolutePath,
                sizeBytes = outputFile.length()
            )
        } catch (e: Exception) {
            if (tempFile.exists()) tempFile.delete()
            if (outputFile.exists()) outputFile.delete()
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppErrorLogger.recordError(
                category = AppErrorCategory.AUDIO_EXPORT,
                title = title?.takeIf { it.isNotBlank() } ?: outputFile.nameWithoutExtension,
                error = e,
                contextDetails = "Source: ${inputFile.absolutePath}\nOutput: ${outputFile.absolutePath}\nBitrate: ${bitrateKbps}kbps"
            )
            AudioExtractionResult.Failure(e.localizedMessage ?: "MP3 extraction failed")
        } finally {
            runCatching { encoder?.close() }
            if (decoderStarted) {
                runCatching { decoder?.stop() }
            }
            runCatching { decoder?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun encodeChunkByFormat(
        encoder: Mp3LameEncoder,
        pcmEncoding: Int,
        pcmBytes: ByteArray,
        sizeBytes: Int,
        mp3Out: BufferedOutputStream
    ) {
        when (pcmEncoding) {
            AudioFormat.ENCODING_PCM_FLOAT -> encoder.encodePcmFloatLe(pcmBytes, sizeBytes, mp3Out)
            AudioFormat.ENCODING_PCM_8BIT -> encoder.encodePcm8Bit(pcmBytes, sizeBytes, mp3Out)
            ENCODING_PCM_32BIT_COMPAT -> encoder.encodePcm32Le(pcmBytes, sizeBytes, mp3Out)
            else -> encoder.encodePcm16Le(pcmBytes, sizeBytes, mp3Out)
        }
    }

    suspend fun exportAudioToDeviceMusic(
        sourceAudioPath: String,
        displayTitle: String,
        artist: String? = null,
        sourcePlatform: String? = null
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val source = File(sourceAudioPath)
            require(source.exists()) { "Audio file not found" }
            val isMp3 = source.extension.equals("mp3", ignoreCase = true)
            val mimeType = if (isMp3) "audio/mpeg" else "audio/mp4"
            val ext = if (isMp3) "mp3" else "m4a"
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
