package com.example.data.media

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class RecordedSmartHearAudio(
    val bytes: ByteArray,
    val mimeType: String,
    val durationMs: Long
)

/**
 * Lightweight microphone recorder that captures a compact mono AAC (M4A) snippet
 * suitable for inline audio analysis. Works directly via Android MediaRecorder
 * without requiring Google Play Services speech engines.
 */
class SmartHearAudioRecorder(private val context: Context) {

    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    private var startTimeMs: Long = 0L

    @Synchronized
    fun start(): Result<Unit> = runCatching {
        releaseInternal(deleteFile = true)

        val file = File(context.cacheDir, "smart_hear_${System.currentTimeMillis()}.m4a")
        val mediaRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }

        try {
            mediaRecorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioChannels(1)
                setAudioSamplingRate(24_000)
                setAudioEncodingBitRate(48_000)
                setMaxDuration(MAX_RECORDING_DURATION_MS)
                setOutputFile(file.absolutePath)
                prepare()
                start()
            }
            recorder = mediaRecorder
            outputFile = file
            startTimeMs = System.currentTimeMillis()
        } catch (e: Exception) {
            runCatching { mediaRecorder.reset() }
            runCatching { mediaRecorder.release() }
            runCatching { file.delete() }
            Log.e(TAG, "Failed to start Smart Hear recorder", e)
            AppErrorLogger.recordError(
                category = AppErrorCategory.SMART_EAR,
                title = "Smart Ear microphone start failed",
                error = e,
                contextDetails = "Output: ${file.name} | API: ${Build.VERSION.SDK_INT}"
            )
            throw e
        }
    }

    /**
     * Returns normalized mic amplitude in [0f, 1f] for live waveform visualization.
     */
    @Synchronized
    fun pollNormalizedAmplitude(): Float {
        val active = recorder ?: return 0f
        return runCatching {
            val raw = active.maxAmplitude.coerceAtLeast(0)
            (raw / 18_000f).coerceIn(0f, 1f)
        }.getOrDefault(0f)
    }

    fun elapsedMillis(): Long {
        val started = startTimeMs
        return if (started <= 0L) 0L else (System.currentTimeMillis() - started).coerceAtLeast(0L)
    }

    suspend fun stopAndRead(): Result<RecordedSmartHearAudio> = withContext(Dispatchers.IO) {
        val capturedFile: File?
        val elapsedMs: Long
        synchronized(this@SmartHearAudioRecorder) {
            val active = recorder
            capturedFile = outputFile
            elapsedMs = elapsedMillis()
            recorder = null
            outputFile = null
            startTimeMs = 0L

            if (active != null) {
                runCatching { active.stop() }
                    .onFailure {
                        Log.w(TAG, "MediaRecorder stop warning", it)
                        AppErrorLogger.recordError(
                            category = AppErrorCategory.SMART_EAR,
                            title = "Smart Ear recorder stop warning",
                            error = it,
                            contextDetails = "ElapsedMs: $elapsedMs | FileExists: ${capturedFile?.exists() == true} | SizeBytes: ${capturedFile?.length() ?: 0L}",
                            dedupeKey = "smart_ear_recorder_stop_warning"
                        )
                    }
                runCatching { active.reset() }
                runCatching { active.release() }
            }
        }

        runCatching {
            val file = capturedFile
                ?: error("No active recording found.")
            try {
                if (!file.exists() || file.length() < MIN_VALID_AUDIO_BYTES) {
                    val exists = file.exists()
                    val size = if (exists) file.length() else 0L
                    AppErrorLogger.recordMessage(
                        category = AppErrorCategory.SMART_EAR,
                        title = "Smart Ear recording too short or silent",
                        message = "Captured audio file did not meet minimum size threshold ($size bytes).",
                        contextDetails = "ElapsedMs: $elapsedMs | Exists: $exists | SizeBytes: $size | MinRequired: $MIN_VALID_AUDIO_BYTES"
                    )
                    error("The clip was too short or silent. Hold the mic closer and try again.")
                }
                if (file.length() > MAX_INLINE_AUDIO_BYTES) {
                    val size = file.length()
                    AppErrorLogger.recordMessage(
                        category = AppErrorCategory.SMART_EAR,
                        title = "Smart Ear recording too large",
                        message = "Captured audio clip exceeded max inline size ($size bytes).",
                        contextDetails = "ElapsedMs: $elapsedMs | SizeBytes: $size | MaxAllowed: $MAX_INLINE_AUDIO_BYTES"
                    )
                    error("Recorded audio clip is too large to analyze.")
                }
                RecordedSmartHearAudio(
                    bytes = file.readBytes(),
                    mimeType = "audio/mp4",
                    durationMs = elapsedMs
                )
            } finally {
                runCatching { file.delete() }
            }
        }.onFailure { err ->
            if (capturedFile == null) {
                AppErrorLogger.recordError(
                    category = AppErrorCategory.SMART_EAR,
                    title = "Smart Ear recording read failed",
                    error = err,
                    contextDetails = "ElapsedMs: $elapsedMs | Reason: No active recording file"
                )
            }
        }
    }

    @Synchronized
    fun cancel() {
        releaseInternal(deleteFile = true)
    }

    private fun releaseInternal(deleteFile: Boolean) {
        recorder?.let { active ->
            runCatching { active.stop() }
            runCatching { active.reset() }
            runCatching { active.release() }
        }
        recorder = null
        if (deleteFile) {
            outputFile?.let { file -> runCatching { file.delete() } }
        }
        outputFile = null
        startTimeMs = 0L
    }

    companion object {
        private const val TAG = "SmartHearRecorder"
        const val MAX_RECORDING_DURATION_MS = 12_000
        const val MAX_RECORDING_SECONDS = 12
        private const val MIN_VALID_AUDIO_BYTES = 1_024L
        private const val MAX_INLINE_AUDIO_BYTES = 18 * 1024 * 1024L
    }
}
