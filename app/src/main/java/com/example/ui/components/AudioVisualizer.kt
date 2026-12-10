package com.example.ui.components

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.AudioAnimationMode
import com.example.ui.theme.LocalExtendedColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class AudioVisualizerStyle(val label: String) {
    VINYL_VIDEO("Vinyl Video"),
    VINYL_SPECTRUM("Vinyl Pulse"),
    AURORA_WAVE("Aurora Waves");

    companion object {
        fun fromLabel(label: String?): AudioVisualizerStyle =
            entries.firstOrNull { it.label.equals(label, ignoreCase = true) } ?: VINYL_VIDEO
    }
}

enum class VinylTurntableTheme(
    val id: String,
    val displayName: String,
    val outerRimColors: List<Color>,
    val discBaseColor: Color,
    val grooveColor: Color,
    val sheenColor: Color,
    val accentGlow: Color
) {
    CLASSIC_OBSIDIAN(
        id = "classic_obsidian",
        displayName = "Classic Obsidian",
        outerRimColors = listOf(Color(0xFF888888), Color(0xFFDCDCDC), Color(0xFF333333), Color(0xFFB0B0B0), Color(0xFF888888)),
        discBaseColor = Color(0xFF141418),
        grooveColor = Color(0xFFFFFFFF).copy(alpha = 0.14f),
        sheenColor = Color(0xFFFFFFFF).copy(alpha = 0.28f),
        accentGlow = Color(0xFF90A4AE)
    ),
    RETRO_GOLD(
        id = "retro_gold",
        displayName = "Retro Gold",
        outerRimColors = listOf(Color(0xFFFFD700), Color(0xFFFFA000), Color(0xFFFFECB3), Color(0xFFFF8F00), Color(0xFFFFD700)),
        discBaseColor = Color(0xFF241B04),
        grooveColor = Color(0xFFFFD54F).copy(alpha = 0.22f),
        sheenColor = Color(0xFFFFE082).copy(alpha = 0.35f),
        accentGlow = Color(0xFFFFC107)
    ),
    CYBERPUNK_NEON(
        id = "cyberpunk_neon",
        displayName = "Cyberpunk Neon",
        outerRimColors = listOf(Color(0xFF00E5FF), Color(0xFFFF007F), Color(0xFF76FF03), Color(0xFFD500F9), Color(0xFF00E5FF)),
        discBaseColor = Color(0xFF0C091A),
        grooveColor = Color(0xFF00E5FF).copy(alpha = 0.24f),
        sheenColor = Color(0xFFFF4081).copy(alpha = 0.32f),
        accentGlow = Color(0xFF00E5FF)
    ),
    RUBY_CHERRY(
        id = "ruby_cherry",
        displayName = "Ruby Cherry",
        outerRimColors = listOf(Color(0xFFFF1744), Color(0xFFD50000), Color(0xFFFF8A80), Color(0xFFB71C1C), Color(0xFFFF1744)),
        discBaseColor = Color(0xFF28070D),
        grooveColor = Color(0xFFFF5252).copy(alpha = 0.22f),
        sheenColor = Color(0xFFFF8A80).copy(alpha = 0.32f),
        accentGlow = Color(0xFFFF1744)
    ),
    PASTEL_AURORA(
        id = "pastel_aurora",
        displayName = "Pastel Aurora",
        outerRimColors = listOf(Color(0xFFB388FF), Color(0xFF80DEEA), Color(0xFFF48FB1), Color(0xFFB388FF)),
        discBaseColor = Color(0xFF130E22),
        grooveColor = Color(0xFF80CBC4).copy(alpha = 0.20f),
        sheenColor = Color(0xFFCE93D8).copy(alpha = 0.30f),
        accentGlow = Color(0xFFB388FF)
    );

    companion object {
        fun fromId(id: String?): VinylTurntableTheme =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: CLASSIC_OBSIDIAN
    }
}

internal fun computeSpectrumBarAmplitude(
    barIndex: Int,
    totalBars: Int,
    phaseRadians: Float,
    energy: Float
): Float {
    val safeTotal = totalBars.coerceAtLeast(1)
    val safeEnergy = energy.coerceIn(0f, 1f)
    val norm = barIndex.toFloat() / safeTotal.toFloat()
    val angle = norm * (2f * PI.toFloat())
    val wave1 = 0.5f + 0.5f * sin(angle * 3f + phaseRadians * 2.1f)
    val wave2 = 0.5f + 0.5f * cos(angle * 5f - phaseRadians * 3.4f + 0.8f)
    val wave3 = 0.5f + 0.5f * sin(angle * 8f + phaseRadians * 5.2f + norm * 4f)
    val beatPulse = 0.82f + 0.18f * sin(phaseRadians * 2.8f)
    val raw = (wave1 * 0.45f + wave2 * 0.35f + wave3 * 0.20f) * beatPulse
    val idleFloor = 0.10f
    return (idleFloor + (raw * (1f - idleFloor) * safeEnergy)).coerceIn(0.08f, 1.0f)
}

@Composable
fun FullAudioVisualizerStage(
    title: String,
    thumbnailUrl: String?,
    bitrateKbps: Int,
    isPlaying: Boolean,
    playbackSpeed: Float,
    onTogglePlayPause: () -> Unit,
    animationMode: AudioAnimationMode = AudioAnimationMode.ANIMATED,
    onAnimationModeChange: (AudioAnimationMode) -> Unit = {},
    exoPlayer: Player? = null,
    isVideoAvailable: Boolean = false,
    isAudioExtracted: Boolean = true,
    onRequestConvertToMp3: (() -> Unit)? = null,
    initialStyle: String = AudioVisualizerStyle.VINYL_VIDEO.label,
    onStyleChange: (String) -> Unit = {},
    turntableThemeId: String = "classic_obsidian",
    onTurntableThemeChange: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val extendedColors = LocalExtendedColors.current
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val audioIndigo = extendedColors.audioIndigo
    val surfaceColor = MaterialTheme.colorScheme.surface
    val surfaceVariant = MaterialTheme.colorScheme.surfaceVariant
    val onSurface = MaterialTheme.colorScheme.onSurface

    val currentTheme = remember(turntableThemeId) { VinylTurntableTheme.fromId(turntableThemeId) }

    val isVisualizerOff = animationMode == AudioAnimationMode.OFF
    val isAnimationPaused = animationMode == AudioAnimationMode.PAUSED
    val isActivelyAnimating = isPlaying && animationMode == AudioAnimationMode.ANIMATED

    var style by remember(initialStyle) {
        mutableStateOf(AudioVisualizerStyle.fromLabel(initialStyle))
    }
    val isVinylMode = style == AudioVisualizerStyle.VINYL_VIDEO || style == AudioVisualizerStyle.VINYL_SPECTRUM
    var phase by remember { mutableFloatStateOf(0.8f) }
    var discRotationDeg by remember { mutableFloatStateOf(0f) }
    var videoSlowRotationDeg by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(isActivelyAnimating, playbackSpeed) {
        if (!isActivelyAnimating) return@LaunchedEffect
        var lastFrameMs = -1L
        val speedFactor = playbackSpeed.coerceIn(0.5f, 2.5f)
        while (true) {
            withInfiniteAnimationFrameMillis { frameMs ->
                if (lastFrameMs >= 0L) {
                    val dtSec = ((frameMs - lastFrameMs).coerceIn(0L, 64L)) / 1000f
                    phase = (phase + dtSec * 2.4f * speedFactor) % (200f * PI.toFloat())
                    discRotationDeg = (discRotationDeg + dtSec * 28f * speedFactor) % 360f
                    videoSlowRotationDeg = (videoSlowRotationDeg + dtSec * 9f * speedFactor) % 360f
                }
                lastFrameMs = frameMs
            }
        }
    }

    val energy by animateFloatAsState(
        targetValue = when {
            isVisualizerOff -> 0f
            !isPlaying -> 0.16f
            isAnimationPaused -> 0.62f
            else -> 1f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "visualizer_energy"
    )

    val discScale by animateFloatAsState(
        targetValue = if (isPlaying) 1.0f else 0.94f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "disc_scale"
    )

    val centerBeatScale = if (isActivelyAnimating) {
        1f + 0.028f * sin(phase * 3.1f) * energy
    } else {
        1f
    }

    Surface(
        modifier = modifier
            .fillMaxWidth(0.88f)
            .aspectRatio(1f)
            .border(
                width = 1.2.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        primary.copy(alpha = 0.55f * energy + 0.2f),
                        audioIndigo.copy(alpha = 0.55f * energy + 0.2f),
                        tertiary.copy(alpha = 0.4f * energy + 0.15f)
                    )
                ),
                shape = MaterialTheme.shapes.extraLarge
            )
            .testTag("audio_visualizer_stage"),
        shape = MaterialTheme.shapes.extraLarge,
        color = surfaceVariant,
        tonalElevation = 6.dp
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .clip(MaterialTheme.shapes.extraLarge)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onTogglePlayPause
                ),
            contentAlignment = Alignment.Center
        ) {
            val discFraction = 0.48f
            val discSize = maxWidth * discFraction

            if (isVisualizerOff) {
                if (!thumbnailUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = thumbnailUrl,
                        contentDescription = title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(surfaceColor.copy(alpha = 0.42f))
                    )
                }

                Surface(
                    shape = CircleShape,
                    color = surfaceColor.copy(alpha = 0.90f),
                    modifier = Modifier
                        .size(86.dp)
                        .border(1.5.dp, primary.copy(alpha = 0.45f), CircleShape)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Headphones else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Audio playing" else "Play audio",
                            tint = primary,
                            modifier = Modifier.size(40.dp)
                        )
                    }
                }
            } else {
                // Soft backdrop thumbnail tint
                if (!thumbnailUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = thumbnailUrl,
                        contentDescription = title,
                        modifier = Modifier
                            .fillMaxSize()
                            .alpha(0.20f + 0.08f * energy),
                        contentScale = ContentScale.Crop
                    )
                }

                // Ambient gradient wash + drifting aurora glows + reactive Canvas
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val center = Offset(w / 2f, h / 2f)
                val minDim = minOf(w, h)

                // Deep atmospheric gradient overlay
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            surfaceColor.copy(alpha = 0.45f),
                            surfaceVariant.copy(alpha = 0.78f),
                            surfaceColor.copy(alpha = 0.92f)
                        ),
                        center = center,
                        radius = minDim * 0.78f
                    )
                )

                // Drifting aurora glow orbs
                val orb1Center = Offset(
                    x = center.x + cos(phase * 0.55f) * w * 0.22f,
                    y = center.y + sin(phase * 0.70f) * h * 0.20f
                )
                val orb2Center = Offset(
                    x = center.x + sin(phase * 0.48f + 1.7f) * w * 0.24f,
                    y = center.y + cos(phase * 0.62f + 1.1f) * h * 0.22f
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            primary.copy(alpha = 0.30f * energy),
                            Color.Transparent
                        ),
                        center = orb1Center,
                        radius = minDim * 0.46f
                    ),
                    center = orb1Center,
                    radius = minDim * 0.46f
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            audioIndigo.copy(alpha = 0.28f * energy),
                            Color.Transparent
                        ),
                        center = orb2Center,
                        radius = minDim * 0.44f
                    ),
                    center = orb2Center,
                    radius = minDim * 0.44f
                )

                if (isVinylMode) {
                    val discRadius = (minDim * discFraction) / 2f

                    // 3 expanding sonar pulse rings
                    for (ringIdx in 0 until 3) {
                        val ringCycle = ((phase * 0.32f + ringIdx * 0.333f) % 1f)
                        val ringRadius = discRadius + ringCycle * (minDim * 0.26f)
                        val ringAlpha = ((1f - ringCycle) * 0.38f * energy).coerceIn(0f, 1f)
                        val ringColor = when (ringIdx) {
                            0 -> primary
                            1 -> audioIndigo
                            else -> tertiary
                        }
                        drawCircle(
                            color = ringColor.copy(alpha = ringAlpha),
                            radius = ringRadius,
                            center = center,
                            style = Stroke(width = (2.5.dp.toPx()) * (1.2f - ringCycle * 0.5f))
                        )
                    }

                    // 48-bar radial circular spectrum around the vinyl disc
                    val totalBars = 48
                    val innerSpectrumRadius = discRadius + 10.dp.toPx()
                    val maxBarLength = (minDim * 0.17f).coerceAtLeast(18.dp.toPx())
                    val sweepBrush = Brush.sweepGradient(
                        colors = listOf(primary, audioIndigo, tertiary, secondary, primary),
                        center = center
                    )

                    for (i in 0 until totalBars) {
                        val amp = computeSpectrumBarAmplitude(i, totalBars, phase, energy)
                        val angleRad = (i.toFloat() / totalBars.toFloat()) * (2f * PI.toFloat()) - (PI.toFloat() / 2f)
                        val barLen = maxBarLength * amp
                        val start = Offset(
                            x = center.x + cos(angleRad) * innerSpectrumRadius,
                            y = center.y + sin(angleRad) * innerSpectrumRadius
                        )
                        val end = Offset(
                            x = center.x + cos(angleRad) * (innerSpectrumRadius + barLen),
                            y = center.y + sin(angleRad) * (innerSpectrumRadius + barLen)
                        )
                        drawLine(
                            brush = sweepBrush,
                            start = start,
                            end = end,
                            strokeWidth = 3.2.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }

                    // Floating sparkle motes orbiting gently
                    val moteCount = 12
                    for (m in 0 until moteCount) {
                        val t = ((phase * 0.20f + m * (1f / moteCount)) % 1f)
                        val theta = m * 1.15f + phase * 0.35f
                        val dist = discRadius + t * (minDim * 0.28f)
                        val pos = Offset(
                            x = center.x + cos(theta) * dist,
                            y = center.y + sin(theta) * dist
                        )
                        val moteAlpha = sin(t * PI.toFloat()).coerceIn(0f, 1f) * 0.65f * energy
                        val moteColor = if (m % 2 == 0) primary else tertiary
                        drawCircle(
                            color = moteColor.copy(alpha = moteAlpha),
                            radius = (1.8f + (m % 3) * 0.8f).dp.toPx(),
                            center = pos
                        )
                    }

                    // Bottom dual harmonic ribbon waves
                    for (layer in 0 until 2) {
                        val wavePath = Path()
                        val baseY = h * (0.90f + layer * 0.03f)
                        val waveAmp = (10.dp.toPx() - layer * 2.5.dp.toPx()) * energy
                        val steps = 40
                        for (s in 0..steps) {
                            val x = (s.toFloat() / steps) * w
                            val nx = (s.toFloat() / steps) * (2f * PI.toFloat())
                            val y = baseY + sin(nx * (2f + layer) + phase * (1.8f + layer * 0.6f)) * waveAmp
                            if (s == 0) wavePath.moveTo(x, y) else wavePath.lineTo(x, y)
                        }
                        wavePath.lineTo(w, h)
                        wavePath.lineTo(0f, h)
                        wavePath.close()
                        drawPath(
                            path = wavePath,
                            brush = Brush.horizontalGradient(
                                colors = if (layer == 0) {
                                    listOf(primary.copy(alpha = 0.22f), audioIndigo.copy(alpha = 0.22f))
                                } else {
                                    listOf(audioIndigo.copy(alpha = 0.16f), tertiary.copy(alpha = 0.18f))
                                }
                            )
                        )
                    }
                } else {
                    // AURORA_WAVE mode: 3 flowing harmonic ribbons + centered mirror equalizer
                    val ribbonColors = listOf(
                        listOf(primary.copy(alpha = 0.32f), audioIndigo.copy(alpha = 0.26f)),
                        listOf(audioIndigo.copy(alpha = 0.26f), tertiary.copy(alpha = 0.24f)),
                        listOf(tertiary.copy(alpha = 0.20f), primary.copy(alpha = 0.22f))
                    )
                    for (layer in 0 until 3) {
                        val wavePath = Path()
                        val midY = h * (0.60f + layer * 0.07f)
                        val waveAmp = (24.dp.toPx() - layer * 4.dp.toPx()) * energy
                        val steps = 48
                        for (s in 0..steps) {
                            val x = (s.toFloat() / steps) * w
                            val nx = (s.toFloat() / steps) * (2f * PI.toFloat())
                            val y = midY +
                                sin(nx * (1.5f + layer * 0.7f) + phase * (1.6f + layer * 0.45f)) * waveAmp +
                                cos(nx * 3f - phase * 1.2f) * (waveAmp * 0.35f)
                            if (s == 0) wavePath.moveTo(x, y) else wavePath.lineTo(x, y)
                        }
                        wavePath.lineTo(w, h)
                        wavePath.lineTo(0f, h)
                        wavePath.close()
                        drawPath(
                            path = wavePath,
                            brush = Brush.horizontalGradient(ribbonColors[layer])
                        )
                    }

                    // 28-bar symmetrical mirror equalizer across the lower-center band
                    val barCount = 28
                    val horizontalPadding = w * 0.10f
                    val usableWidth = (w - horizontalPadding * 2f).coerceAtLeast(1f)
                    val slotWidth = usableWidth / barCount
                    val barWidth = (slotWidth * 0.56f).coerceAtLeast(2.dp.toPx())
                    val eqCenterY = h * 0.76f
                    val maxHalfHeight = h * 0.14f
                    val barBrush = Brush.horizontalGradient(listOf(primary, audioIndigo, tertiary))

                    for (b in 0 until barCount) {
                        val amp = computeSpectrumBarAmplitude(b, barCount, phase * 1.15f, energy)
                        val halfH = maxHalfHeight * amp
                        val left = horizontalPadding + b * slotWidth + (slotWidth - barWidth) / 2f
                        drawRoundRect(
                            brush = barBrush,
                            topLeft = Offset(left, eqCenterY - halfH),
                            size = Size(barWidth, halfH * 2f),
                            cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
                        )
                    }
                }
            }

                // Center Vinyl Disc (VINYL_VIDEO / VINYL_SPECTRUM) or Floating Medallion (AURORA_WAVE)
                val medallionModifier = if (isVinylMode) {
                    Modifier
                        .size(discSize)
                        .scale(discScale * centerBeatScale)
                } else {
                    Modifier
                        .size(discSize * 0.88f)
                        .scale(discScale * centerBeatScale)
                        .graphicsLayer { translationY = -18.dp.toPx() }
                }

                Box(
                    modifier = medallionModifier,
                    contentAlignment = Alignment.Center
                ) {
                    // Vinyl grooves & luminous outer ring
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                if (isVinylMode) {
                                    rotationZ = discRotationDeg
                                }
                            }
                    ) {
                        val r = size.minDimension / 2f
                        drawCircle(
                            brush = Brush.sweepGradient(colors = currentTheme.outerRimColors),
                            radius = r,
                            style = Stroke(width = 3.dp.toPx())
                        )
                        if (isVinylMode) {
                            drawCircle(
                                color = currentTheme.discBaseColor,
                                radius = r - 2.dp.toPx()
                            )
                            // Subtle vinyl grooves
                            for (g in 1..4) {
                                val grooveR = r * (0.94f - g * 0.055f)
                                drawCircle(
                                    color = currentTheme.grooveColor,
                                    radius = grooveR,
                                    style = Stroke(width = 1.dp.toPx())
                                )
                            }
                            // Light sheen reflex across the rotating vinyl disc
                            drawArc(
                                brush = Brush.radialGradient(
                                    colors = listOf(currentTheme.sheenColor, Color.Transparent),
                                    center = Offset(r * 1.35f, r * 0.55f),
                                    radius = r * 0.75f
                                ),
                                startAngle = 35f,
                                sweepAngle = 55f,
                                useCenter = true
                            )
                        }
                    }

                    // Inner circle: Video (VINYL_VIDEO) or Artwork (VINYL_SPECTRUM / AURORA_WAVE)
                    // VINYL_VIDEO rotates slowly so the video is watchable and hypnotic!
                    // VINYL_SPECTRUM rotates with the vinyl disc rotation.
                    val innerCircleModifier = Modifier
                        .fillMaxSize(if (isVinylMode) 0.76f else 0.90f)
                        .graphicsLayer {
                            if (style == AudioVisualizerStyle.VINYL_VIDEO) {
                                rotationZ = videoSlowRotationDeg
                            } else if (style == AudioVisualizerStyle.VINYL_SPECTRUM) {
                                rotationZ = discRotationDeg
                            }
                        }
                        .clip(CircleShape)
                        .background(Color.Black)

                    Box(
                        modifier = innerCircleModifier,
                        contentAlignment = Alignment.Center
                    ) {
                        val canPlayVideo = style == AudioVisualizerStyle.VINYL_VIDEO && isVideoAvailable && exoPlayer != null
                        if (canPlayVideo) {
                            // Real-time video inside the vinyl circle, rotating slowly and clearly visible without center button!
                            AndroidView(
                                factory = { ctx ->
                                    (LayoutInflater.from(ctx).inflate(R.layout.player_view_texture, null, false) as PlayerView).apply {
                                        layoutParams = ViewGroup.LayoutParams(
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                            ViewGroup.LayoutParams.MATCH_PARENT
                                        )
                                        player = exoPlayer
                                        useController = false
                                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                        setOnClickListener { onTogglePlayPause() }
                                    }
                                },
                                update = { pv ->
                                    if (pv.player !== exoPlayer) {
                                        pv.player = exoPlayer
                                    }
                                    pv.useController = false
                                    pv.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                    pv.setOnClickListener { onTogglePlayPause() }
                                },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("vinyl_video_surface")
                            )

                            // Clean edge ring overlay tinted with the active turntable theme accent
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .border(3.dp, currentTheme.accentGlow.copy(alpha = 0.85f), CircleShape)
                            )
                        } else {
                            // Static cover art / thumbnail fallback
                            if (!thumbnailUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = thumbnailUrl,
                                    contentDescription = title,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(surfaceColor.copy(alpha = if (isPlaying) 0.22f else 0.45f))
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.GraphicEq,
                                    contentDescription = "Audio playback",
                                    tint = primary,
                                    modifier = Modifier.size(44.dp)
                                )
                            }

                            // If user selected Vinyl Video but video isn't available/cached, show a subtle pill
                            if (style == AudioVisualizerStyle.VINYL_VIDEO && !isVideoAvailable) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = Color.Black.copy(alpha = 0.72f),
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(bottom = 8.dp)
                                        .border(1.dp, extendedColors.subtleBorder, RoundedCornerShape(999.dp))
                                ) {
                                    Text(
                                        text = "Audio Only",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.85f),
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }

                            // Subtle authentic vinyl center spindle hole (clean, no play/pause button)
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .background(currentTheme.discBaseColor.copy(alpha = 0.95f), CircleShape)
                                    .border(1.dp, currentTheme.accentGlow.copy(alpha = 0.6f), CircleShape)
                            )
                        }
                    }
                }
            }

            // Top Overlay Badges (Live Bitrate indicator + Style switcher / Enable FX)
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val canConvertFromBadge = !isAudioExtracted && onRequestConvertToMp3 != null
                Surface(
                    onClick = { onRequestConvertToMp3?.invoke() },
                    enabled = canConvertFromBadge,
                    shape = RoundedCornerShape(999.dp),
                    color = surfaceColor.copy(alpha = 0.78f),
                    modifier = Modifier
                        .border(
                            1.dp,
                            if (canConvertFromBadge) primary.copy(alpha = 0.55f) else extendedColors.subtleBorder,
                            RoundedCornerShape(999.dp)
                        )
                        .testTag("audio_visualizer_format_badge")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        !isAudioExtracted -> extendedColors.scheduledAmber
                                        isPlaying -> extendedColors.offlineReady
                                        else -> extendedColors.scheduledAmber
                                    }
                                )
                                .scale(if (isActivelyAnimating) 0.9f + 0.25f * sin(phase * 3f) else 1f)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = when {
                                isAudioExtracted && isPlaying -> "MP3 • $bitrateKbps kbps"
                                isAudioExtracted -> "PAUSED • MP3 $bitrateKbps kbps"
                                canConvertFromBadge -> "VIDEO AUDIO • Convert MP3"
                                else -> "VIDEO AUDIO • NO MP3"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = onSurface
                        )
                    }
                }

                if (isVisualizerOff) {
                    Surface(
                        onClick = { onAnimationModeChange(AudioAnimationMode.ANIMATED) },
                        shape = RoundedCornerShape(999.dp),
                        color = surfaceColor.copy(alpha = 0.82f),
                        modifier = Modifier
                            .border(1.dp, primary.copy(alpha = 0.35f), RoundedCornerShape(999.dp))
                            .testTag("audio_visualizer_enable_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = "Enable visualizer",
                                tint = primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "Enable FX",
                                style = MaterialTheme.typography.labelSmall,
                                color = onSurface
                            )
                        }
                    }
                } else {
                    Surface(
                        onClick = {
                            val nextStyle = when (style) {
                                AudioVisualizerStyle.VINYL_VIDEO -> AudioVisualizerStyle.VINYL_SPECTRUM
                                AudioVisualizerStyle.VINYL_SPECTRUM -> AudioVisualizerStyle.AURORA_WAVE
                                AudioVisualizerStyle.AURORA_WAVE -> AudioVisualizerStyle.VINYL_VIDEO
                            }
                            style = nextStyle
                            onStyleChange(nextStyle.label)
                        },
                        shape = RoundedCornerShape(999.dp),
                        color = surfaceColor.copy(alpha = 0.80f),
                        modifier = Modifier
                            .border(1.dp, primary.copy(alpha = 0.35f), RoundedCornerShape(999.dp))
                            .testTag("audio_visualizer_style_toggle")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val styleIcon = when (style) {
                                AudioVisualizerStyle.VINYL_VIDEO -> Icons.Rounded.Videocam
                                AudioVisualizerStyle.VINYL_SPECTRUM -> Icons.Rounded.GraphicEq
                                AudioVisualizerStyle.AURORA_WAVE -> Icons.Rounded.AutoAwesome
                            }
                            Icon(
                                imageVector = styleIcon,
                                contentDescription = "Switch visualizer style",
                                tint = primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = style.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = onSurface
                            )
                        }
                    }
                }
            }

            // Bottom Overlay Animation Controls (Pause/Resume Animation & Turn Off)
            if (!isVisualizerOff) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = {
                            onAnimationModeChange(
                                if (isAnimationPaused) AudioAnimationMode.ANIMATED else AudioAnimationMode.PAUSED
                            )
                        },
                        shape = RoundedCornerShape(999.dp),
                        color = surfaceColor.copy(alpha = 0.82f),
                        modifier = Modifier
                            .border(1.dp, extendedColors.subtleBorder, RoundedCornerShape(999.dp))
                            .testTag("audio_visualizer_pause_toggle")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (isAnimationPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                contentDescription = if (isAnimationPaused) "Resume animation" else "Pause animation",
                                tint = primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (isAnimationPaused) "Resume FX" else "Pause FX",
                                style = MaterialTheme.typography.labelSmall,
                                color = onSurface
                            )
                        }
                    }

                    Surface(
                        onClick = { onAnimationModeChange(AudioAnimationMode.OFF) },
                        shape = RoundedCornerShape(999.dp),
                        color = surfaceColor.copy(alpha = 0.82f),
                        modifier = Modifier
                            .border(1.dp, extendedColors.subtleBorder, RoundedCornerShape(999.dp))
                            .testTag("audio_visualizer_off_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VisibilityOff,
                                contentDescription = "Turn off animation",
                                tint = extendedColors.mutedText,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "Off",
                                style = MaterialTheme.typography.labelSmall,
                                color = onSurface
                            )
                        }
                    }
                }

                // Bottom Start: Turntable Theme switcher (only shown in Vinyl modes where a turntable is rendered)
                if (isVinylMode) {
                    Surface(
                        onClick = {
                            val allThemes = VinylTurntableTheme.entries
                            val currentIndex = allThemes.indexOf(currentTheme).coerceAtLeast(0)
                            val nextTheme = allThemes[(currentIndex + 1) % allThemes.size]
                            onTurntableThemeChange(nextTheme.id)
                        },
                        shape = RoundedCornerShape(999.dp),
                        color = surfaceColor.copy(alpha = 0.82f),
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(12.dp)
                            .border(1.dp, currentTheme.accentGlow.copy(alpha = 0.5f), RoundedCornerShape(999.dp))
                            .testTag("audio_visualizer_turntable_theme_toggle")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Palette,
                                contentDescription = "Switch vinyl turntable theme",
                                tint = currentTheme.accentGlow,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "Vinyl: ${currentTheme.displayName}",
                                style = MaterialTheme.typography.labelSmall,
                                color = onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MiniAudioEqualizer(
    isPlaying: Boolean,
    modifier: Modifier = Modifier
) {
    val extendedColors = LocalExtendedColors.current
    val primary = MaterialTheme.colorScheme.primary
    val audioIndigo = extendedColors.audioIndigo
    var phase by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(isPlaying) {
        if (!isPlaying) return@LaunchedEffect
        var lastMs = -1L
        while (true) {
            withInfiniteAnimationFrameMillis { frameMs ->
                if (lastMs >= 0L) {
                    val dtSec = ((frameMs - lastMs).coerceIn(0L, 64L)) / 1000f
                    phase = (phase + dtSec * 3.0f) % (200f * PI.toFloat())
                }
                lastMs = frameMs
            }
        }
    }

    val energy by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0.22f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "mini_eq_energy"
    )

    Canvas(
        modifier = modifier
            .size(26.dp)
            .testTag("mini_audio_equalizer")
    ) {
        val bars = 5
        val gap = 2.dp.toPx()
        val barWidth = ((size.width - gap * (bars - 1)) / bars).coerceAtLeast(1.5.dp.toPx())
        val maxH = size.height
        val brush = Brush.verticalGradient(listOf(primary, audioIndigo))

        for (i in 0 until bars) {
            val amp = computeSpectrumBarAmplitude(i * 2, bars * 2, phase, energy)
            val barH = (maxH * amp).coerceAtLeast(3.dp.toPx())
            val left = i * (barWidth + gap)
            drawRoundRect(
                brush = brush,
                topLeft = Offset(left, maxH - barH),
                size = Size(barWidth, barH),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}
