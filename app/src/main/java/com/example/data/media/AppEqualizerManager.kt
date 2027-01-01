package com.example.data.media

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import android.util.Log

data class EqualizerPreset(
    val name: String,
    val bandLevels: List<Int>, // in dB: -12 to +12
    val bassBoost: Int, // 0 to 1000
    val virtualizer: Int // 0 to 1000
)

object EqualizerPresets {
    val PRESETS = listOf(
        EqualizerPreset("Flat", listOf(0, 0, 0, 0, 0), bassBoost = 0, virtualizer = 0),
        EqualizerPreset("Bass Boost", listOf(7, 4, 0, -1, 1), bassBoost = 700, virtualizer = 200),
        EqualizerPreset("Vocal Clarity", listOf(-2, 1, 5, 4, 1), bassBoost = 0, virtualizer = 300),
        EqualizerPreset("Acoustic", listOf(4, 3, 1, 3, 4), bassBoost = 250, virtualizer = 350),
        EqualizerPreset("Dance", listOf(6, 3, -1, 3, 5), bassBoost = 600, virtualizer = 400),
        EqualizerPreset("Rock", listOf(5, 3, -1, 3, 6), bassBoost = 400, virtualizer = 300)
    )

    fun getByName(name: String): EqualizerPreset =
        PRESETS.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: PRESETS.first()
}

class AppEqualizerManager {
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var currentSessionId: Int = 0

    fun attachSession(
        sessionId: Int,
        enabled: Boolean,
        bands: List<Int>,
        bassBoostStrength: Int,
        virtualizerStrength: Int,
        loudnessNormalized: Boolean = false
    ) {
        if (sessionId <= 0) return
        if (sessionId == currentSessionId && (equalizer != null || loudnessEnhancer != null)) {
            updateSettings(enabled, bands, bassBoostStrength, virtualizerStrength, loudnessNormalized)
            return
        }
        release()
        currentSessionId = sessionId
        try {
            equalizer = Equalizer(0, sessionId).apply {
                this.enabled = enabled
            }
            bassBoost = BassBoost(0, sessionId).apply {
                this.enabled = enabled
            }
            virtualizer = Virtualizer(0, sessionId).apply {
                this.enabled = enabled
            }
            if (enabled) {
                applyBands(bands)
                applyBassBoost(bassBoostStrength)
                applyVirtualizer(virtualizerStrength)
            }
        } catch (e: Exception) {
            Log.w("AppEqualizerManager", "Audiofx EQ not supported on this session: ${e.message}")
            AppErrorLogger.recordError(
                category = AppErrorCategory.EQUALIZER,
                title = "Equalizer AudioFX attach failed",
                error = e,
                contextDetails = "AudioSessionId: $sessionId | Enabled: $enabled",
                dedupeKey = "eq_attach_session"
            )
        }
        try {
            loudnessEnhancer = LoudnessEnhancer(sessionId).apply {
                setTargetGain(if (loudnessNormalized) 650 else 0)
                this.enabled = loudnessNormalized
            }
        } catch (e: Exception) {
            Log.w("AppEqualizerManager", "LoudnessEnhancer not supported on this session: ${e.message}")
            AppErrorLogger.recordError(
                category = AppErrorCategory.EQUALIZER,
                title = "LoudnessEnhancer attach failed",
                error = e,
                contextDetails = "AudioSessionId: $sessionId | Normalized: $loudnessNormalized",
                dedupeKey = "eq_loudness_attach"
            )
        }
    }

    fun updateSettings(
        enabled: Boolean,
        bands: List<Int>,
        bassBoostStrength: Int,
        virtualizerStrength: Int,
        loudnessNormalized: Boolean = false
    ) {
        try {
            equalizer?.enabled = enabled
            bassBoost?.enabled = enabled
            virtualizer?.enabled = enabled
            if (enabled) {
                applyBands(bands)
                applyBassBoost(bassBoostStrength)
                applyVirtualizer(virtualizerStrength)
            }
        } catch (e: Exception) {
            Log.w("AppEqualizerManager", "Error updating equalizer: ${e.message}")
            AppErrorLogger.recordError(
                category = AppErrorCategory.EQUALIZER,
                title = "Equalizer settings update failed",
                error = e,
                contextDetails = "AudioSessionId: $currentSessionId | Enabled: $enabled",
                dedupeKey = "eq_update_settings"
            )
        }
        try {
            loudnessEnhancer?.let { enhancer ->
                enhancer.setTargetGain(if (loudnessNormalized) 650 else 0)
                enhancer.enabled = loudnessNormalized
            }
        } catch (e: Exception) {
            Log.w("AppEqualizerManager", "Error updating loudness enhancer: ${e.message}")
            AppErrorLogger.recordError(
                category = AppErrorCategory.EQUALIZER,
                title = "LoudnessEnhancer update failed",
                error = e,
                contextDetails = "AudioSessionId: $currentSessionId | Normalized: $loudnessNormalized",
                dedupeKey = "eq_loudness_update"
            )
        }
    }

    private fun applyBands(bands: List<Int>) {
        val eq = equalizer ?: return
        try {
            val numBands = eq.numberOfBands.toInt()
            val minLevel = eq.bandLevelRange?.getOrNull(0) ?: -1500
            val maxLevel = eq.bandLevelRange?.getOrNull(1) ?: 1500
            for (i in 0 until minOf(numBands, bands.size)) {
                val mB = (bands[i] * 100).toShort().coerceIn(minLevel, maxLevel)
                eq.setBandLevel(i.toShort(), mB)
            }
        } catch (e: Exception) {
            Log.w("AppEqualizerManager", "Error applying bands: ${e.message}")
            AppErrorLogger.recordError(
                category = AppErrorCategory.EQUALIZER,
                title = "Equalizer band apply failed",
                error = e,
                contextDetails = "AudioSessionId: $currentSessionId | Bands: $bands",
                dedupeKey = "eq_apply_bands"
            )
        }
    }

    private fun applyBassBoost(strength: Int) {
        try {
            bassBoost?.let {
                if (it.strengthSupported) {
                    it.setStrength(strength.toShort().coerceIn(0, 1000))
                }
            }
        } catch (e: Exception) {
            Log.w("AppEqualizerManager", "Error applying bass boost: ${e.message}")
            AppErrorLogger.recordError(
                category = AppErrorCategory.EQUALIZER,
                title = "BassBoost apply failed",
                error = e,
                contextDetails = "AudioSessionId: $currentSessionId | Strength: $strength",
                dedupeKey = "eq_apply_bass_boost"
            )
        }
    }

    private fun applyVirtualizer(strength: Int) {
        try {
            virtualizer?.let {
                if (it.strengthSupported) {
                    it.setStrength(strength.toShort().coerceIn(0, 1000))
                }
            }
        } catch (e: Exception) {
            Log.w("AppEqualizerManager", "Error applying virtualizer: ${e.message}")
            AppErrorLogger.recordError(
                category = AppErrorCategory.EQUALIZER,
                title = "Virtualizer apply failed",
                error = e,
                contextDetails = "AudioSessionId: $currentSessionId | Strength: $strength",
                dedupeKey = "eq_apply_virtualizer"
            )
        }
    }

    fun release() {
        try {
            equalizer?.release()
            bassBoost?.release()
            virtualizer?.release()
            loudnessEnhancer?.release()
        } catch (e: Exception) {
            // ignore
        } finally {
            equalizer = null
            bassBoost = null
            virtualizer = null
            loudnessEnhancer = null
            currentSessionId = 0
        }
    }
}
