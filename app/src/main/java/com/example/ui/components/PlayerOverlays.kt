package com.example.ui.components

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.example.R
import com.example.data.media.AppCache
import com.example.data.local.AudioAnimationMode
import com.example.data.media.OfflinePlayerState
import com.example.data.model.MediaItemEntity
import com.example.ui.SleepTimerState
import com.example.ui.theme.LocalExtendedColors
import com.example.ui.util.formatMillis
import java.io.File

@Composable
fun MiniPlayerBar(
    playerState: OfflinePlayerState,
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit,
    audioAnimationMode: AudioAnimationMode = AudioAnimationMode.ANIMATED,
    modifier: Modifier = Modifier
) {
    val item = playerState.currentItem ?: return
    val extendedColors = LocalExtendedColors.current
    val progress = if (playerState.durationMs > 0L) {
        (playerState.positionMs.toFloat() / playerState.durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .border(1.dp, extendedColors.subtleBorder, MaterialTheme.shapes.medium)
            .clickable(onClick = onExpand)
            .testTag("mini_player_bar"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 4.dp
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    if (playerState.isAudioOnlyMode) {
                        if (audioAnimationMode == AudioAnimationMode.OFF) {
                            Icon(
                                imageVector = Icons.Rounded.Headphones,
                                contentDescription = "Audio playback",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        } else {
                            MiniAudioEqualizer(
                                isPlaying = playerState.isPlaying && audioAnimationMode == AudioAnimationMode.ANIMATED
                            )
                        }
                    } else if (!item.thumbnailUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = item.thumbnailUrl,
                            contentDescription = item.title,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Videocam,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }

                Spacer(Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = buildString {
                            append(if (playerState.isAudioOnlyMode) "Audio • " else "Offline Video • ")
                            append(item.channelName)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = extendedColors.mutedText
                    )
                }

                IconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier.testTag("mini_player_play_pause")
                ) {
                    Icon(
                        imageVector = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (playerState.isPlaying) "Pause" else "Play"
                    )
                }

                if (playerState.queue.size > 1) {
                    IconButton(
                        onClick = onNext,
                        modifier = Modifier.testTag("mini_player_next")
                    ) {
                        Icon(Icons.Rounded.SkipNext, contentDescription = "Next track")
                    }
                }

                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("mini_player_close")
                ) {
                    Icon(Icons.Rounded.Stop, contentDescription = "Stop playback")
                }
            }

            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        }
    }
}

@Composable
fun FullOfflinePlayerScreen(
    playerState: OfflinePlayerState,
    exoPlayer: Player?,
    onCollapse: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onToggleMode: (Boolean) -> Unit,
    onCycleSpeed: () -> Unit,
    onToggleRepeat: () -> Unit,
    onExportAudio: (MediaItemEntity) -> Unit,
    onExportVideo: (MediaItemEntity) -> Unit = {},
    onShareItem: (MediaItemEntity, Boolean) -> Unit = { _, _ -> },
    onStop: () -> Unit = {},
    audioAnimationMode: AudioAnimationMode = AudioAnimationMode.ANIMATED,
    onAudioAnimationModeChange: (AudioAnimationMode) -> Unit = {},
    audioVisualizerStyle: String = "Vinyl Video",
    onAudioVisualizerStyleChange: (String) -> Unit = {},
    turntableThemeId: String = "classic_obsidian",
    onTurntableThemeChange: (String) -> Unit = {},
    sleepTimerState: SleepTimerState = SleepTimerState(),
    equalizerEnabled: Boolean = false,
    onOpenSleepTimer: () -> Unit = {},
    onOpenEqualizer: () -> Unit = {}
) {
    val item = playerState.currentItem ?: return
    val extendedColors = LocalExtendedColors.current
    val context = LocalContext.current

    val isVideoAvailable = remember(item.id, item.localVideoPath, item.directStreamUrl) {
        val fileExists = item.localVideoPath?.let { File(it).exists() && File(it).length() > 0L } == true
        if (fileExists) true
        else {
            val stream = item.directStreamUrl ?: AppCache.getRegisteredStreamUrl(context, item.id)
            if (!stream.isNullOrBlank()) {
                AppCache.getClipCacheStatus(context, item.id, stream, item.youtubeVideoId).isInCache
            } else false
        }
    }

    BackHandler(onBack = onCollapse)

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .testTag("full_offline_player"),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onCollapse,
                    modifier = Modifier.testTag("full_player_collapse")
                ) {
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Minimize player")
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (playerState.isAudioOnlyMode) "AUDIO MODE" else "OFFLINE VIDEO",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (sleepTimerState.isActive) {
                        val mins = sleepTimerState.remainingSeconds / 60
                        val secs = sleepTimerState.remainingSeconds % 60
                        Text(
                            text = String.format("Sleep in %02d:%02d", mins, secs),
                            style = MaterialTheme.typography.labelSmall,
                            color = extendedColors.scheduledAmber
                        )
                    } else if (!playerState.playlistTitle.isNullOrBlank()) {
                        Text(
                            text = playerState.playlistTitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = extendedColors.mutedText
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onOpenEqualizer,
                        modifier = Modifier.testTag("full_player_equalizer")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Equalizer,
                            contentDescription = "Equalizer",
                            tint = if (equalizerEnabled) MaterialTheme.colorScheme.primary else extendedColors.mutedText
                        )
                    }
                    IconButton(
                        onClick = onOpenSleepTimer,
                        modifier = Modifier.testTag("full_player_sleep_timer")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bedtime,
                            contentDescription = "Sleep Timer",
                            tint = if (sleepTimerState.isActive) extendedColors.scheduledAmber else extendedColors.mutedText
                        )
                    }
                    // Switch between Video & Audio-only if video exists
                    if (item.isOfflineVideoAvailable) {
                        IconButton(
                            onClick = { onToggleMode(!playerState.isAudioOnlyMode) },
                            modifier = Modifier.testTag("full_player_mode_toggle")
                        ) {
                            Icon(
                                imageVector = if (playerState.isAudioOnlyMode) Icons.Rounded.Videocam else Icons.Rounded.Headphones,
                                contentDescription = if (playerState.isAudioOnlyMode) "Switch to Video" else "Switch to Audio Only"
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            // Media Surface or Minimalist Audio Card
            if (!playerState.isAudioOnlyMode && item.isOfflineVideoAvailable) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(MaterialTheme.shapes.large)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    AndroidView(
                        factory = { ctx ->
                            (LayoutInflater.from(ctx).inflate(R.layout.player_view_texture, null) as PlayerView).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                player = exoPlayer
                                useController = true
                            }
                        },
                        update = { view ->
                            if (view.player !== exoPlayer) {
                                view.player = exoPlayer
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            } else {
                FullAudioVisualizerStage(
                    title = item.title,
                    thumbnailUrl = item.thumbnailUrl,
                    bitrateKbps = item.audioBitrateKbps,
                    isPlaying = playerState.isPlaying,
                    playbackSpeed = playerState.playbackSpeed,
                    onTogglePlayPause = onTogglePlayPause,
                    animationMode = audioAnimationMode,
                    onAnimationModeChange = onAudioAnimationModeChange,
                    exoPlayer = exoPlayer,
                    isVideoAvailable = isVideoAvailable,
                    initialStyle = audioVisualizerStyle,
                    onStyleChange = onAudioVisualizerStyleChange,
                    turntableThemeId = turntableThemeId,
                    onTurntableThemeChange = onTurntableThemeChange
                )
            }

            Spacer(Modifier.height(24.dp))

            Text(
                text = item.title,
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "${item.channelName} • ${item.audioBitrateKbps} kbps HQ",
                style = MaterialTheme.typography.bodyMedium,
                color = extendedColors.mutedText
            )

            Spacer(Modifier.weight(1f))

            // Seekbar
            val duration = playerState.durationMs.coerceAtLeast(1L).toFloat()
            val position = playerState.positionMs.coerceIn(0L, playerState.durationMs.coerceAtLeast(0L)).toFloat()
            Slider(
                value = position,
                onValueChange = { onSeekTo(it.toLong()) },
                valueRange = 0f..duration,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("full_player_seekbar")
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = formatMillis(playerState.positionMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = extendedColors.mutedText
                )
                Text(
                    text = formatMillis(playerState.durationMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = extendedColors.mutedText
                )
            }

            Spacer(Modifier.height(16.dp))

            // Primary Playback Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onPrevious) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous", modifier = Modifier.size(30.dp))
                }
                IconButton(onClick = { onSeekBy(-10_000L) }) {
                    Icon(Icons.Rounded.Replay10, contentDescription = "Rewind 10 seconds", modifier = Modifier.size(30.dp))
                }
                FilledIconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier
                        .size(68.dp)
                        .testTag("full_player_play_pause"),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Icon(
                        imageVector = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (playerState.isPlaying) "Pause" else "Play",
                        modifier = Modifier.size(34.dp)
                    )
                }
                IconButton(onClick = { onSeekBy(10_000L) }) {
                    Icon(Icons.Rounded.Forward10, contentDescription = "Forward 10 seconds", modifier = Modifier.size(30.dp))
                }
                IconButton(onClick = onNext) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = "Next", modifier = Modifier.size(30.dp))
                }
            }

            Spacer(Modifier.height(20.dp))

            // Utility Row: Speed, Repeat, Share, Export
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = onCycleSpeed,
                    modifier = Modifier.testTag("full_player_speed")
                ) {
                    Text(
                        text = "${playerState.playbackSpeed}x",
                        style = MaterialTheme.typography.labelMedium
                    )
                }

                IconButton(
                    onClick = onToggleRepeat,
                    modifier = Modifier.testTag("full_player_repeat")
                ) {
                    Icon(
                        Icons.Rounded.Repeat,
                        contentDescription = "Toggle repeat",
                        tint = if (playerState.repeatAll) MaterialTheme.colorScheme.primary else extendedColors.mutedText
                    )
                }

                IconButton(
                    onClick = onStop,
                    modifier = Modifier.testTag("full_player_stop")
                ) {
                    Icon(
                        Icons.Rounded.Stop,
                        contentDescription = "Stop playback",
                        tint = MaterialTheme.colorScheme.error
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val canShareAudio = playerState.isAudioOnlyMode && item.isOfflineAudioAvailable
                    val canShareVideo = !playerState.isAudioOnlyMode && item.isOfflineVideoAvailable
                    if (canShareAudio || canShareVideo) {
                        FilledTonalButton(
                            onClick = { onShareItem(item, canShareAudio) },
                            modifier = Modifier.testTag("full_player_share")
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Share")
                        }
                    }
                    if (playerState.isAudioOnlyMode && item.isOfflineAudioAvailable) {
                        FilledTonalButton(
                            onClick = { onExportAudio(item) },
                            modifier = Modifier.testTag("full_player_export_audio")
                        ) {
                            Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Music")
                        }
                    } else if (!playerState.isAudioOnlyMode && item.isOfflineVideoAvailable) {
                        FilledTonalButton(
                            onClick = { onExportVideo(item) },
                            modifier = Modifier.testTag("full_player_export_video")
                        ) {
                            Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Movies")
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
        }
    }
}
