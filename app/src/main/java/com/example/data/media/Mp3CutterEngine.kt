package com.example.data.media

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

sealed class Mp3CutResult {
    data class Success(
        val outputPath: String,
        val sizeBytes: Long,
        val durationMs: Long
    ) : Mp3CutResult()

    data class Failure(val reason: String) : Mp3CutResult()
}

fun clampCutRangeMs(
    startMs: Long,
    endMs: Long,
    totalDurationMs: Long,
    minSelectionMs: Long = 500L
): Pair<Long, Long> {
    if (totalDurationMs <= 0L) return 0L to 0L
    val safeMinSpan = minOf(minSelectionMs.coerceAtLeast(100L), totalDurationMs)
    val clampedStart = startMs.coerceIn(0L, (totalDurationMs - safeMinSpan).coerceAtLeast(0L))
    val clampedEnd = endMs.coerceIn(clampedStart + safeMinSpan, totalDurationMs)
    return clampedStart to clampedEnd
}

fun computeFadeGain(
    sampleTimeMs: Long,
    startMs: Long,
    endMs: Long,
    fadeInMs: Long,
    fadeOutMs: Long
): Float {
    val spanMs = (endMs - startMs).coerceAtLeast(1L)
    val offsetMs = (sampleTimeMs - startMs).coerceIn(0L, spanMs)
    var gain = 1.0f
    if (fadeInMs > 0L && offsetMs < fadeInMs) {
        val effectiveFadeIn = minOf(fadeInMs, spanMs)
        gain *= (offsetMs.toFloat() / effectiveFadeIn.toFloat()).coerceIn(0f, 1f)
    }
    val remainingMs = (endMs - sampleTimeMs).coerceIn(0L, spanMs)
    if (fadeOutMs > 0L && remainingMs < fadeOutMs) {
        val effectiveFadeOut = minOf(fadeOutMs, spanMs)
        gain *= (remainingMs.toFloat() / effectiveFadeOut.toFloat()).coerceIn(0f, 1f)
    }
    return gain.coerceIn(0f, 1f)
}

fun computeWaveformBuckets(
    samples: List<Float>,
    bucketCount: Int = 80
): List<Float> {
    if (bucketCount <= 0) return emptyList()
    if (samples.isEmpty()) {
        return List(bucketCount) { idx ->
            val wave = 0.28f + 0.42f * abs(sin(idx * 0.43f))
            wave.coerceIn(0.12f, 0.92f)
        }
    }
    val rawBuckets = MutableList(bucketCount) { 0f }
    for (i in 0 until bucketCount) {
        val startIdx = (i.toLong() * samples.size / bucketCount).toInt().coerceIn(0, samples.lastIndex)
        val endIdx = (((i + 1).toLong() * samples.size) / bucketCount).toInt().coerceIn(startIdx + 1, samples.size)
        var peak = 0f
        for (j in startIdx until endIdx) {
            val v = abs(samples[j])
            if (v > peak) peak = v
        }
        rawBuckets[i] = peak
    }
    val maxPeak = rawBuckets.maxOrNull()?.takeIf { it > 0.001f } ?: 1f
    return rawBuckets.map { (it / maxPeak).coerceIn(0.10f, 1.0f) }
}

class Mp3CutterEngine(private val context: Context) {

    companion object {
        private const val ENCODING_PCM_32BIT_COMPAT = 22
        private const val CODEC_TIMEOUT_US = 10_000L
    }

    suspend fun readAudioDurationMs(filePath: String): Long = withContext(Dispatchers.IO) {
        val file = File(filePath)
        if (!file.exists() || file.length() == 0L) return@withContext 0L

        val retriever = MediaMetadataRetriever()
        val retrievedMs = runCatching {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        }.getOrDefault(0L)
        runCatching { retriever.release() }
        if (retrievedMs > 0L) return@withContext retrievedMs

        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            val mimes = (0 until extractor.trackCount).map {
                runCatching { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME) }.getOrNull()
            }
            val idx = findFirstAudioTrackIndex(mimes)
            if (idx >= 0) {
                val format = extractor.getTrackFormat(idx)
                if (format.containsKey(MediaFormat.KEY_DURATION)) {
                    return@withContext (format.getLong(MediaFormat.KEY_DURATION) / 1000L).coerceAtLeast(0L)
                }
            }
            0L
        } catch (_: Exception) {
            0L
        } finally {
            runCatching { extractor.release() }
        }
    }

    suspend fun extractWaveformPeaks(
        filePath: String,
        bucketCount: Int = 72
    ): List<Float> = withContext(Dispatchers.IO) {
        val file = File(filePath)
        if (!file.exists() || file.length() == 0L) {
            return@withContext computeWaveformBuckets(emptyList(), bucketCount)
        }
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var decoderStarted = false
        try {
            extractor.setDataSource(file.absolutePath)
            val mimes = (0 until extractor.trackCount).map {
                runCatching { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME) }.getOrNull()
            }
            val audioTrackIndex = findFirstAudioTrackIndex(mimes)
            if (audioTrackIndex < 0) {
                return@withContext computeWaveformBuckets(emptyList(), bucketCount)
            }
            extractor.selectTrack(audioTrackIndex)
            val trackFormat = extractor.getTrackFormat(audioTrackIndex)
            val mime = trackFormat.getString(MediaFormat.KEY_MIME)
                ?: return@withContext computeWaveformBuckets(emptyList(), bucketCount)
            val durationUs = if (trackFormat.containsKey(MediaFormat.KEY_DURATION)) {
                trackFormat.getLong(MediaFormat.KEY_DURATION)
            } else {
                0L
            }
            if (mime.equals(MediaFormat.MIMETYPE_AUDIO_RAW, ignoreCase = true) || durationUs <= 0L) {
                return@withContext computeWaveformBuckets(emptyList(), bucketCount)
            }

            val codec = MediaCodec.createDecoderByType(mime).also { decoder = it }
            codec.configure(trackFormat, null, null, 0)
            codec.start()
            decoderStarted = true

            var pcmEncoding = if (trackFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                trackFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else {
                AudioFormat.ENCODING_PCM_16BIT
            }

            val peaks = mutableListOf<Float>()
            val bufferInfo = MediaCodec.BufferInfo()
            var scratch = ByteArray(32 * 1024)
            val steps = bucketCount.coerceIn(32, 96)

            for (step in 0 until steps) {
                coroutineContext.ensureActive()
                val seekUs = (durationUs * step) / steps
                extractor.seekTo(seekUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                runCatching { codec.flush() }

                var stepPeak = 0f
                var decodedFrames = 0
                var tries = 0
                while (decodedFrames < 2 && tries < 18) {
                    tries++
                    val inIdx = codec.dequeueInputBuffer(4_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            inBuf.clear()
                            val size = extractor.readSampleData(inBuf, 0)
                            if (size < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            } else {
                                codec.queueInputBuffer(inIdx, 0, size, extractor.sampleTime.coerceAtLeast(0L), 0)
                                extractor.advance()
                            }
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(bufferInfo, 4_000L)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val fmt = codec.outputFormat
                            if (fmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                                pcmEncoding = fmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                            }
                        }
                        outIdx >= 0 -> {
                            val size = bufferInfo.size
                            if (size > 0) {
                                val outBuf = codec.getOutputBuffer(outIdx)
                                if (outBuf != null) {
                                    if (scratch.size < size) scratch = ByteArray(size)
                                    outBuf.position(bufferInfo.offset)
                                    outBuf.limit(bufferInfo.offset + size)
                                    outBuf.get(scratch, 0, size)
                                    stepPeak = max(stepPeak, measurePcmPeak(scratch, size, pcmEncoding))
                                    decodedFrames++
                                }
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        }
                    }
                }
                peaks.add(stepPeak)
            }
            computeWaveformBuckets(peaks, bucketCount)
        } catch (_: Exception) {
            computeWaveformBuckets(emptyList(), bucketCount)
        } finally {
            if (decoderStarted) runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { extractor.release() }
        }
    }

    suspend fun cutAudioToMp3(
        inputAudioPath: String,
        startMs: Long,
        endMs: Long,
        outputTitle: String,
        bitrateKbps: Int = 320,
        artist: String? = null,
        album: String = "Offline Video Tube",
        fadeInMs: Long = 0L,
        fadeOutMs: Long = 0L,
        onProgress: (Int) -> Unit = {}
    ): Mp3CutResult = withContext(Dispatchers.IO) {
        val inputFile = File(inputAudioPath)
        if (!inputFile.exists() || inputFile.length() == 0L) {
            return@withContext Mp3CutResult.Failure("Source audio file could not be found.")
        }

        val mp3CutDir = File(context.filesDir, "offline_audio/mp3Cut").apply { mkdirs() }
        var outputFile = resolveUniqueCutFile(mp3CutDir, outputTitle, "mp3")
        if (outputFile.absolutePath == inputFile.absolutePath) {
            outputFile = resolveUniqueCutFile(mp3CutDir, "${outputTitle}_cut", "mp3")
        }
        val tempFile = File(mp3CutDir, "${outputFile.name}.tmp")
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
                return@withContext Mp3CutResult.Failure("No audio track found in selected file.")
            }

            extractor.selectTrack(audioTrackIndex)
            val trackFormat = extractor.getTrackFormat(audioTrackIndex)
            val mime = trackFormat.getString(MediaFormat.KEY_MIME)
                ?: return@withContext Mp3CutResult.Failure("Unsupported audio format.")

            val initialSampleRate = if (trackFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                trackFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else 44100
            val initialChannels = if (trackFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                trackFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 2
            val initialPcmEncoding = if (trackFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                trackFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else AudioFormat.ENCODING_PCM_16BIT
            val durationMs = if (trackFormat.containsKey(MediaFormat.KEY_DURATION)) {
                (trackFormat.getLong(MediaFormat.KEY_DURATION) / 1000L).coerceAtLeast(1L)
            } else {
                maxOf(endMs, 1L)
            }

            val (safeStartMs, safeEndMs) = clampCutRangeMs(startMs, endMs, durationMs)
            val startUs = safeStartMs * 1000L
            val endUs = safeEndMs * 1000L
            val seekUs = (startUs - 400_000L).coerceAtLeast(0L)
            extractor.seekTo(seekUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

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
                        title = outputTitle,
                        artist = artist
                    ).also { encoder = it }

                    val maxInput = if (trackFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        trackFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(32 * 1024)
                    } else 64 * 1024
                    val buffer = ByteBuffer.allocate(maxInput)
                    var scratch = ByteArray(maxInput)

                    while (true) {
                        coroutineContext.ensureActive()
                        val sampleSize = extractor.readSampleData(buffer, 0)
                        if (sampleSize < 0) break
                        val ptsUs = extractor.sampleTime.coerceAtLeast(0L)
                        if (ptsUs > endUs) break
                        if (ptsUs >= startUs) {
                            buffer.position(0)
                            buffer.limit(sampleSize)
                            if (scratch.size < sampleSize) scratch = ByteArray(sampleSize)
                            buffer.get(scratch, 0, sampleSize)

                            val sampleMs = ptsUs / 1000L
                            val gain = computeFadeGain(sampleMs, safeStartMs, safeEndMs, fadeInMs, fadeOutMs)
                            if (gain < 0.999f) {
                                applyGainToPcm(scratch, sampleSize, initialPcmEncoding, gain)
                            }
                            encodeChunkByFormat(rawEncoder, initialPcmEncoding, scratch, sampleSize, mp3Out)

                            val spanUs = (endUs - startUs).coerceAtLeast(1L)
                            val pct = (((ptsUs - startUs) * 94L) / spanUs).toInt().coerceIn(5, 99)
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
                                        inIndex, 0, 0, 0L,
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
                                                inIndex, 0, 0, 0L,
                                                MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                            )
                                            inputDone = true
                                        } else {
                                            val pts = extractor.sampleTime.coerceAtLeast(0L)
                                            codec.queueInputBuffer(inIndex, 0, sampleSize, pts, 0)
                                            if (pts > endUs + 250_000L || !extractor.advance()) {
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
                                val ptsUs = bufferInfo.presentationTimeUs.coerceAtLeast(0L)
                                if (size > 0 && ptsUs in startUs..endUs) {
                                    val outBuffer = codec.getOutputBuffer(outIndex)
                                    if (outBuffer != null) {
                                        val activeEncoder = encoder ?: Mp3LameEncoder(
                                            inputSampleRate = activeSampleRate,
                                            inputChannels = activeChannels,
                                            requestedBitrateKbps = bitrateKbps,
                                            qualityLevel = resolvedQuality,
                                            title = outputTitle,
                                            artist = artist
                                        ).also { encoder = it }

                                        if (pcmScratch.size < size) {
                                            pcmScratch = ByteArray(size)
                                        }
                                        outBuffer.position(bufferInfo.offset)
                                        outBuffer.limit(bufferInfo.offset + size)
                                        outBuffer.get(pcmScratch, 0, size)

                                        val sampleMs = ptsUs / 1000L
                                        val gain = computeFadeGain(sampleMs, safeStartMs, safeEndMs, fadeInMs, fadeOutMs)
                                        if (gain < 0.999f) {
                                            applyGainToPcm(pcmScratch, size, activePcmEncoding, gain)
                                        }

                                        encodeChunkByFormat(
                                            encoder = activeEncoder,
                                            pcmEncoding = activePcmEncoding,
                                            pcmBytes = pcmScratch,
                                            sizeBytes = size,
                                            mp3Out = mp3Out
                                        )
                                    }
                                }

                                if (ptsUs >= startUs) {
                                    val spanUs = (endUs - startUs).coerceAtLeast(1L)
                                    val pct = (((ptsUs - startUs) * 94L) / spanUs).toInt().coerceIn(5, 99)
                                    if (pct > lastPct + 3) {
                                        lastPct = pct
                                        onProgress(pct)
                                    }
                                }

                                codec.releaseOutputBuffer(outIndex, false)
                                if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0 || ptsUs > endUs) {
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
                return@withContext Mp3CutResult.Failure("Cut MP3 output was empty. Try a slightly wider selection.")
            }
            if (!tempFile.renameTo(outputFile)) {
                tempFile.copyTo(outputFile, overwrite = true)
                tempFile.delete()
            }
            if (!outputFile.exists() || outputFile.length() == 0L) {
                return@withContext Mp3CutResult.Failure("Failed to save cut MP3 file.")
            }

            Mp3Id3TagHelper.writeMp3Id3Tags(
                filePath = outputFile.absolutePath,
                title = outputTitle.trim().ifBlank { outputFile.nameWithoutExtension },
                artist = artist.orEmpty().trim(),
                album = album.trim().ifBlank { "Offline Video Tube" }
            )

            onProgress(100)
            Mp3CutResult.Success(
                outputPath = outputFile.absolutePath,
                sizeBytes = outputFile.length(),
                durationMs = (safeEndMs - safeStartMs).coerceAtLeast(0L)
            )
        } catch (e: Exception) {
            if (tempFile.exists()) tempFile.delete()
            if (outputFile.exists()) outputFile.delete()
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppErrorLogger.recordError(
                category = AppErrorCategory.MP3_CUTTER,
                title = "MP3 Cutter engine exception",
                error = e,
                contextDetails = "Input: $inputAudioPath | Range: ${startMs}ms-${endMs}ms | Bitrate: ${bitrateKbps}kbps"
            )
            Mp3CutResult.Failure(e.localizedMessage ?: "MP3 cutting failed")
        } finally {
            runCatching { encoder?.close() }
            if (decoderStarted) runCatching { decoder?.stop() }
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

    private fun measurePcmPeak(pcmBytes: ByteArray, sizeBytes: Int, pcmEncoding: Int): Float {
        var maxNorm = 0f
        when (pcmEncoding) {
            AudioFormat.ENCODING_PCM_FLOAT -> {
                var i = 0
                while (i + 3 < sizeBytes) {
                    val bits = (pcmBytes[i].toInt() and 0xFF) or
                        ((pcmBytes[i + 1].toInt() and 0xFF) shl 8) or
                        ((pcmBytes[i + 2].toInt() and 0xFF) shl 16) or
                        ((pcmBytes[i + 3].toInt() and 0xFF) shl 24)
                    val v = abs(Float.fromBits(bits))
                    if (!v.isNaN() && v > maxNorm) maxNorm = v
                    i += 8
                }
            }
            AudioFormat.ENCODING_PCM_8BIT -> {
                for (i in 0 until sizeBytes step 2) {
                    val v = abs((pcmBytes[i].toInt() and 0xFF) - 128) / 128f
                    if (v > maxNorm) maxNorm = v
                }
            }
            ENCODING_PCM_32BIT_COMPAT -> {
                var i = 0
                while (i + 3 < sizeBytes) {
                    val sample = (pcmBytes[i].toInt() and 0xFF) or
                        ((pcmBytes[i + 1].toInt() and 0xFF) shl 8) or
                        ((pcmBytes[i + 2].toInt() and 0xFF) shl 16) or
                        ((pcmBytes[i + 3].toInt() and 0xFF) shl 24)
                    val v = abs(sample / 2147483648f)
                    if (v > maxNorm) maxNorm = v
                    i += 8
                }
            }
            else -> {
                var i = 0
                while (i + 1 < sizeBytes) {
                    val sample = ((pcmBytes[i].toInt() and 0xFF) or (pcmBytes[i + 1].toInt() shl 8)).toShort()
                    val v = abs(sample / 32768f)
                    if (v > maxNorm) maxNorm = v
                    i += 4
                }
            }
        }
        return maxNorm.coerceIn(0f, 1f)
    }

    private fun applyGainToPcm(
        pcmBytes: ByteArray,
        sizeBytes: Int,
        pcmEncoding: Int,
        gain: Float
    ) {
        val g = gain.coerceIn(0f, 1f)
        when (pcmEncoding) {
            AudioFormat.ENCODING_PCM_FLOAT -> {
                var i = 0
                while (i + 3 < sizeBytes) {
                    val bits = (pcmBytes[i].toInt() and 0xFF) or
                        ((pcmBytes[i + 1].toInt() and 0xFF) shl 8) or
                        ((pcmBytes[i + 2].toInt() and 0xFF) shl 16) or
                        ((pcmBytes[i + 3].toInt() and 0xFF) shl 24)
                    val scaled = (Float.fromBits(bits) * g).coerceIn(-1f, 1f)
                    val outBits = java.lang.Float.floatToIntBits(scaled)
                    pcmBytes[i] = (outBits and 0xFF).toByte()
                    pcmBytes[i + 1] = ((outBits ushr 8) and 0xFF).toByte()
                    pcmBytes[i + 2] = ((outBits ushr 16) and 0xFF).toByte()
                    pcmBytes[i + 3] = ((outBits ushr 24) and 0xFF).toByte()
                    i += 4
                }
            }
            AudioFormat.ENCODING_PCM_8BIT -> {
                for (i in 0 until sizeBytes) {
                    val centered = (pcmBytes[i].toInt() and 0xFF) - 128
                    val scaled = ((centered * g).roundToInt() + 128).coerceIn(0, 255)
                    pcmBytes[i] = scaled.toByte()
                }
            }
            ENCODING_PCM_32BIT_COMPAT -> {
                var i = 0
                while (i + 3 < sizeBytes) {
                    val sample = (pcmBytes[i].toInt() and 0xFF) or
                        ((pcmBytes[i + 1].toInt() and 0xFF) shl 8) or
                        ((pcmBytes[i + 2].toInt() and 0xFF) shl 16) or
                        ((pcmBytes[i + 3].toInt() and 0xFF) shl 24)
                    val scaled = (sample.toDouble() * g.toDouble()).toInt()
                    pcmBytes[i] = (scaled and 0xFF).toByte()
                    pcmBytes[i + 1] = ((scaled ushr 8) and 0xFF).toByte()
                    pcmBytes[i + 2] = ((scaled ushr 16) and 0xFF).toByte()
                    pcmBytes[i + 3] = ((scaled ushr 24) and 0xFF).toByte()
                    i += 4
                }
            }
            else -> {
                var i = 0
                while (i + 1 < sizeBytes) {
                    val sample = ((pcmBytes[i].toInt() and 0xFF) or (pcmBytes[i + 1].toInt() shl 8)).toShort()
                    val scaled = (sample * g).roundToInt().coerceIn(-32768, 32767)
                    pcmBytes[i] = (scaled and 0xFF).toByte()
                    pcmBytes[i + 1] = ((scaled ushr 8) and 0xFF).toByte()
                    i += 2
                }
            }
        }
    }
}
