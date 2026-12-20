package com.example.data.media

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

object MediaMuxerHelper {

    data class MuxResult(
        val outputFile: File,
        val outputExtension: String
    )

    fun isWebmMime(mime: String?): Boolean {
        val m = mime?.lowercase().orEmpty()
        return m.contains("webm") || m.contains("vp8") || m.contains("vp9") || m.contains("opus") || m.contains("vorbis")
    }

    fun muxVideoAndAudio(
        videoFile: File,
        audioFile: File,
        outputMp4File: File,
        outputWebmFile: File,
        onProgress: (Int) -> Unit = {}
    ): MuxResult {
        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null

        try {
            videoExtractor.setDataSource(videoFile.absolutePath)
            audioExtractor.setDataSource(audioFile.absolutePath)

            var videoTrackIndex = -1
            var videoFormat: MediaFormat? = null
            for (i in 0 until videoExtractor.trackCount) {
                val fmt = videoExtractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/", ignoreCase = true)) {
                    videoTrackIndex = i
                    videoFormat = fmt
                    break
                }
            }

            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until audioExtractor.trackCount) {
                val fmt = audioExtractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/", ignoreCase = true)) {
                    audioTrackIndex = i
                    audioFormat = fmt
                    break
                }
            }

            if (videoTrackIndex < 0 || videoFormat == null) {
                throw IllegalStateException("Captured video stream contains no video track.")
            }
            if (audioTrackIndex < 0 || audioFormat == null) {
                throw IllegalStateException("Captured audio stream contains no audio track.")
            }

            videoExtractor.selectTrack(videoTrackIndex)
            audioExtractor.selectTrack(audioTrackIndex)

            val vMime = videoFormat.getString(MediaFormat.KEY_MIME).orEmpty()
            val aMime = audioFormat.getString(MediaFormat.KEY_MIME).orEmpty()
            val preferWebm = isWebmMime(vMime) && isWebmMime(aMime)

            val targetFile: File
            val targetExt: String
            val containerFormat: Int
            if (preferWebm) {
                targetFile = outputWebmFile
                targetExt = "webm"
                containerFormat = MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM
            } else {
                targetFile = outputMp4File
                targetExt = "mp4"
                containerFormat = MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
            }

            targetFile.parentFile?.mkdirs()
            if (targetFile.exists()) targetFile.delete()

            muxer = MediaMuxer(targetFile.absolutePath, containerFormat)
            val muxVideoTrack = muxer.addTrack(videoFormat)
            val muxAudioTrack = muxer.addTrack(audioFormat)
            muxer.start()

            val videoDurationUs = runCatching {
                videoFormat.getLong(MediaFormat.KEY_DURATION)
            }.getOrDefault(0L)
            val maxVideoBuf = runCatching {
                videoFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
            }.getOrDefault(0).coerceAtLeast(1024 * 1024)
            val maxAudioBuf = runCatching {
                audioFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
            }.getOrDefault(0).coerceAtLeast(256 * 1024)

            val bufSize = maxOf(maxVideoBuf, maxAudioBuf)
            val buffer = ByteBuffer.allocateDirect(bufSize)
            val bufferInfo = MediaCodec.BufferInfo()
            var lastReportedPct = -1

            // Copy video samples
            while (true) {
                buffer.clear()
                val sampleSize = videoExtractor.readSampleData(buffer, 0)
                if (sampleSize < 0) break
                val pts = videoExtractor.sampleTime
                val rawFlags = videoExtractor.sampleFlags
                var codecFlags = 0
                if ((rawFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                    codecFlags = codecFlags or MediaCodec.BUFFER_FLAG_KEY_FRAME
                }
                if ((rawFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0) {
                    codecFlags = codecFlags or MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
                }
                bufferInfo.offset = 0
                bufferInfo.size = sampleSize
                bufferInfo.presentationTimeUs = maxOf(0L, pts)
                bufferInfo.flags = codecFlags
                muxer.writeSampleData(muxVideoTrack, buffer, bufferInfo)
                videoExtractor.advance()

                if (videoDurationUs > 0L && pts >= 0L) {
                    val pct = ((pts * 50L) / videoDurationUs).toInt().coerceIn(0, 50)
                    if (pct != lastReportedPct) {
                        lastReportedPct = pct
                        onProgress(pct)
                    }
                }
            }

            // Copy audio samples
            val audioDurationUs = runCatching {
                audioFormat.getLong(MediaFormat.KEY_DURATION)
            }.getOrDefault(videoDurationUs)
            while (true) {
                buffer.clear()
                val sampleSize = audioExtractor.readSampleData(buffer, 0)
                if (sampleSize < 0) break
                val pts = audioExtractor.sampleTime
                val rawFlags = audioExtractor.sampleFlags
                var codecFlags = 0
                if ((rawFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                    codecFlags = codecFlags or MediaCodec.BUFFER_FLAG_KEY_FRAME
                }
                bufferInfo.offset = 0
                bufferInfo.size = sampleSize
                bufferInfo.presentationTimeUs = maxOf(0L, pts)
                bufferInfo.flags = codecFlags
                muxer.writeSampleData(muxAudioTrack, buffer, bufferInfo)
                audioExtractor.advance()

                if (audioDurationUs > 0L && pts >= 0L) {
                    val pct = 50 + ((pts * 50L) / audioDurationUs).toInt().coerceIn(0, 50)
                    if (pct != lastReportedPct) {
                        lastReportedPct = pct
                        onProgress(pct)
                    }
                }
            }

            muxer.stop()
            muxer.release()
            muxer = null
            onProgress(100)

            return MuxResult(
                outputFile = targetFile,
                outputExtension = targetExt
            )
        } catch (t: Throwable) {
            if (t !is kotlinx.coroutines.CancellationException) {
                AppErrorLogger.recordError(
                    category = AppErrorCategory.MUXING,
                    title = outputMp4File.nameWithoutExtension.ifBlank { "Adaptive muxing error" },
                    error = t,
                    contextDetails = "Video: ${videoFile.name} (${videoFile.length()}B)\nAudio: ${audioFile.name} (${audioFile.length()}B)"
                )
            }
            runCatching { outputMp4File.delete() }
            runCatching { outputWebmFile.delete() }
            throw t
        } finally {
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor.release() }
            runCatching { muxer?.release() }
        }
    }
}
