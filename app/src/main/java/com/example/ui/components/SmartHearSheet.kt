package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.media.SmartHearMatch
import com.example.ui.SmartHearPhase
import com.example.ui.SmartHearState
import com.example.ui.theme.LocalExtendedColors
import kotlin.math.sin

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartHearSheet(
    state: SmartHearState,
    onDismiss: () -> Unit,
    onStartListening: () -> Unit,
    onStopAndAnalyze: () -> Unit,
    onDescriptionChange: (String) -> Unit,
    onSubmitDescription: () -> Unit,
    onSelectMatch: (match: SmartHearMatch, audioOnly: Boolean) -> Unit
) {
    val context = LocalContext.current
    val extendedColors = LocalExtendedColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionDeniedOnce by remember { mutableStateOf(false) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
        if (granted) {
            permissionDeniedOnce = false
            onStartListening()
        } else {
            permissionDeniedOnce = true
        }
    }

    val startListeningWithPermission: () -> Unit = {
        val grantedNow = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        hasMicPermission = grantedNow
        if (grantedNow) {
            onStartListening()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.testTag("smart_hear_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Hearing,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            text = stringResource(R.string.smart_hear_title),
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = stringResource(R.string.smart_hear_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = extendedColors.mutedText
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("smart_hear_close_button")
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close Smart Ear")
                }
            }

            Spacer(Modifier.height(18.dp))

            // Pulsing Smart Hear Orb & Live Amplitude Waveform
            SmartHearOrb(
                phase = state.phase,
                amplitude = state.amplitude,
                onClick = {
                    when (state.phase) {
                        SmartHearPhase.LISTENING -> onStopAndAnalyze()
                        SmartHearPhase.ANALYZING -> Unit
                        else -> startListeningWithPermission()
                    }
                }
            )

            Spacer(Modifier.height(14.dp))

            when (state.phase) {
                SmartHearPhase.IDLE -> {
                    Text(
                        text = stringResource(R.string.smart_hear_listen_start),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Works for music playing nearby, humming, voice search, or spoken lyrics.",
                        style = MaterialTheme.typography.bodySmall,
                        color = extendedColors.mutedText,
                        textAlign = TextAlign.Center
                    )
                    if (!hasMicPermission && permissionDeniedOnce) {
                        Spacer(Modifier.height(10.dp))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = stringResource(R.string.smart_hear_permission_needed),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    textAlign = TextAlign.Center
                                )
                                OutlinedButton(
                                    onClick = { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("smart_hear_grant_permission_button")
                                ) {
                                    Text(stringResource(R.string.smart_hear_grant_permission))
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = startListeningWithPermission,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("smart_hear_start_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Mic,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.smart_hear_listen_start))
                    }
                }

                SmartHearPhase.LISTENING -> {
                    Text(
                        text = "Listening… 0:%02d / 0:%02d".format(state.elapsedSeconds, state.maxSeconds),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(10.dp))
                    SmartHearWaveformBars(amplitude = state.amplitude)
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = onStopAndAnalyze,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("smart_hear_stop_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.smart_hear_listen_stop))
                    }
                }

                SmartHearPhase.ANALYZING -> {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.smart_hear_analyzing),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Matching audio, lyrics, or voice query with YouTube…",
                        style = MaterialTheme.typography.bodySmall,
                        color = extendedColors.mutedText,
                        textAlign = TextAlign.Center
                    )
                }

                SmartHearPhase.SUCCESS -> {
                    if (state.heardSummary.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, extendedColors.subtleBorder, RoundedCornerShape(12.dp))
                        ) {
                            Text(
                                text = state.heardSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                    }

                    if (state.matches.isEmpty()) {
                        Text(
                            text = "No confident song match found. Try holding the mic closer or describe the lyrics below.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = extendedColors.mutedText,
                            textAlign = TextAlign.Center
                        )
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            state.matches.forEachIndexed { index, match ->
                                SmartHearMatchCard(
                                    match = match,
                                    index = index,
                                    onSearch = { onSelectMatch(match, false) },
                                    onSearchAudio = { onSelectMatch(match, true) }
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = startListeningWithPermission,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("smart_hear_listen_again_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.smart_hear_try_again))
                    }
                }

                SmartHearPhase.ERROR -> {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = state.errorMessage ?: "Unable to identify audio.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(14.dp),
                            textAlign = TextAlign.Center
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = startListeningWithPermission,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("smart_hear_retry_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.smart_hear_try_again))
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            HorizontalDivider(color = extendedColors.subtleBorder)
            Spacer(Modifier.height(14.dp))

            // Typed lyrics / description fallback
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = state.descriptionInput,
                    onValueChange = onDescriptionChange,
                    placeholder = { Text(stringResource(R.string.smart_hear_lyrics_hint)) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            if (state.descriptionInput.isNotBlank() && state.phase != SmartHearPhase.ANALYZING) {
                                onSubmitDescription()
                            }
                        }
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("smart_hear_description_input")
                )
                FilledTonalButton(
                    onClick = onSubmitDescription,
                    enabled = state.descriptionInput.isNotBlank() && state.phase != SmartHearPhase.ANALYZING,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("smart_hear_description_submit")
                ) {
                    Text(
                        text = stringResource(R.string.smart_hear_lyrics_search),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun SmartHearOrb(
    phase: SmartHearPhase,
    amplitude: Float,
    onClick: () -> Unit
) {
    val isActive = phase == SmartHearPhase.LISTENING || phase == SmartHearPhase.ANALYZING
    val infiniteTransition = rememberInfiniteTransition(label = "smart_hear_pulse")
    val pulse by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.18f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )
    val smoothAmp by animateFloatAsState(
        targetValue = amplitude.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 120),
        label = "amp_scale"
    )
    val outerScale = when (phase) {
        SmartHearPhase.LISTENING -> 1f + (pulse - 1f) * 0.7f + smoothAmp * 0.25f
        SmartHearPhase.ANALYZING -> 1f + (pulse - 1f) * 0.5f
        else -> 1f
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(124.dp)
    ) {
        Box(
            modifier = Modifier
                .size(110.dp)
                .scale(outerScale)
                .clip(CircleShape)
                .background(
                    MaterialTheme.colorScheme.primary.copy(
                        alpha = if (isActive) 0.20f else 0.10f
                    )
                )
        )
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = if (phase == SmartHearPhase.LISTENING) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.primaryContainer
            },
            tonalElevation = 4.dp,
            modifier = Modifier
                .size(78.dp)
                .testTag("smart_hear_mic_orb_button")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = when (phase) {
                        SmartHearPhase.LISTENING -> Icons.Rounded.Stop
                        SmartHearPhase.ANALYZING -> Icons.Rounded.Hearing
                        else -> Icons.Rounded.Hearing
                    },
                    contentDescription = if (phase == SmartHearPhase.LISTENING) {
                        "Stop listening"
                    } else {
                        "Start Smart Ear listening"
                    },
                    tint = if (phase == SmartHearPhase.LISTENING) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    modifier = Modifier.size(36.dp)
                )
            }
        }
    }
}

@Composable
private fun SmartHearWaveformBars(amplitude: Float) {
    val infiniteTransition = rememberInfiniteTransition(label = "wave_bars")
    val tick by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (Math.PI * 2).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave_tick"
    )
    Row(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.height(34.dp)
    ) {
        val barCount = 11
        repeat(barCount) { idx ->
            val phaseOffset = idx * 0.55f
            val wave = ((sin(tick + phaseOffset) + 1f) / 2f)
            val energy = (0.28f + amplitude * 0.72f) * (0.45f + wave * 0.55f)
            val heightDp = (8f + energy * 24f).dp
            Box(
                modifier = Modifier
                    .width(5.dp)
                    .height(heightDp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(MaterialTheme.colorScheme.primary)
            )
        }
    }
}

@Composable
private fun SmartHearMatchCard(
    match: SmartHearMatch,
    index: Int,
    onSearch: () -> Unit,
    onSearchAudio: () -> Unit
) {
    val extendedColors = LocalExtendedColors.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, extendedColors.subtleBorder, RoundedCornerShape(14.dp))
            .testTag("smart_hear_match_card_$index")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = match.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = match.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                ) {
                    Text(
                        text = match.confidenceLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
            if (match.reason.isNotBlank()) {
                Text(
                    text = match.reason,
                    style = MaterialTheme.typography.bodySmall,
                    color = extendedColors.mutedText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onSearch,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("smart_hear_search_match_$index")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.smart_hear_search_action),
                        maxLines = 1,
                        softWrap = false
                    )
                }
                OutlinedButton(
                    onClick = onSearchAudio,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("smart_hear_audio_match_$index")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Headphones,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.smart_hear_audio_action),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}
