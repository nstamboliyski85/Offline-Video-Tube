package com.example.data.media

import kotlin.math.roundToInt
import kotlin.math.roundToLong

enum class SmartRingtonePreset(
    val id: String,
    val label: String,
    val shortDescription: String,
    val targetDurationMs: Long,
    val fadeInMs: Long,
    val fadeOutMs: Long,
    val toneType: SystemToneType
) {
    RINGTONE_30S(
        id = "ringtone_30s",
        label = "30s Ringtone",
        shortDescription = "Catchiest 30s chorus",
        targetDurationMs = 30_000L,
        fadeInMs = 600L,
        fadeOutMs = 1_200L,
        toneType = SystemToneType.RINGTONE
    ),
    ALERT_15S(
        id = "alert_15s",
        label = "15s Alert",
        shortDescription = "Punchy 15s hook",
        targetDurationMs = 15_000L,
        fadeInMs = 250L,
        fadeOutMs = 600L,
        toneType = SystemToneType.RINGTONE
    ),
    ALARM_45S(
        id = "alarm_45s",
        label = "45s Alarm",
        shortDescription = "Gradual wake-up clip",
        targetDurationMs = 45_000L,
        fadeInMs = 1_500L,
        fadeOutMs = 1_500L,
        toneType = SystemToneType.ALARM
    )
}

data class SmartRingtoneSuggestion(
    val preset: SmartRingtonePreset,
    val startMs: Long,
    val endMs: Long,
    val averageEnergy: Float
)

/**
 * Uses a sliding window over normalized waveform peaks to find the loudest contiguous segment
 * matching [targetDurationMs], clamped strictly within [0, durationMs].
 */
fun findBestRingtoneSegment(
    peaks: List<Float>,
    durationMs: Long,
    targetDurationMs: Long
): Pair<Long, Long> {
    val safeDuration = durationMs.coerceAtLeast(0L)
    if (safeDuration == 0L) return 0L to 0L
    val safeTarget = targetDurationMs.coerceAtLeast(300L)
    if (safeDuration <= safeTarget) return 0L to safeDuration

    if (peaks.isEmpty()) {
        // Fallback when waveform isn't loaded yet: skip quiet intros by starting ~15% in.
        val introSkip = (safeDuration * 0.15).roundToLong()
            .coerceAtMost(safeDuration - safeTarget)
            .coerceAtLeast(0L)
        return introSkip to (introSkip + safeTarget).coerceAtMost(safeDuration)
    }

    val sanitized = peaks.map { if (it.isFinite()) it.coerceIn(0f, 1f) else 0f }
    val n = sanitized.size
    val fraction = (safeTarget.toDouble() / safeDuration.toDouble()).coerceIn(0.0, 1.0)
    val windowBins = (n * fraction).roundToInt().coerceIn(1, n)

    // Prefix sums for O(N) sliding window energy evaluation.
    val prefix = FloatArray(n + 1)
    for (i in 0 until n) {
        prefix[i + 1] = prefix[i] + sanitized[i]
    }

    var bestStartIdx = 0
    var bestScore = -1f
    val maxStart = (n - windowBins).coerceAtLeast(0)
    for (start in 0..maxStart) {
        val avgEnergy = (prefix[start + windowBins] - prefix[start]) / windowBins
        // Slight preference away from the very first/last bin on ties to avoid silent edges.
        val centerRatio = if (maxStart == 0) 0.5f else start.toFloat() / maxStart.toFloat()
        val edgeBonus = if (centerRatio in 0.08f..0.88f) 0.002f else 0f
        val score = avgEnergy + edgeBonus
        if (score > bestScore) {
            bestScore = score
            bestStartIdx = start
        }
    }

    val rawStartMs = ((bestStartIdx.toDouble() / n.toDouble()) * safeDuration).roundToLong()
    val clampedStart = rawStartMs.coerceIn(0L, (safeDuration - safeTarget).coerceAtLeast(0L))
    val clampedEnd = (clampedStart + safeTarget).coerceAtMost(safeDuration)
    return clampedStart to clampedEnd
}

fun buildSmartRingtoneSuggestion(
    peaks: List<Float>,
    durationMs: Long,
    preset: SmartRingtonePreset
): SmartRingtoneSuggestion {
    val (startMs, endMs) = findBestRingtoneSegment(peaks, durationMs, preset.targetDurationMs)
    val avgEnergy = if (peaks.isEmpty() || durationMs <= 0L) {
        0f
    } else {
        val startIdx = ((startMs.toDouble() / durationMs) * peaks.size).roundToInt().coerceIn(0, peaks.lastIndex)
        val endIdx = ((endMs.toDouble() / durationMs) * peaks.size).roundToInt().coerceIn(startIdx + 1, peaks.size)
        val slice = peaks.subList(startIdx, endIdx).map { if (it.isFinite()) it.coerceIn(0f, 1f) else 0f }
        if (slice.isEmpty()) 0f else slice.average().toFloat()
    }
    return SmartRingtoneSuggestion(
        preset = preset,
        startMs = startMs,
        endMs = endMs,
        averageEnergy = avgEnergy
    )
}
