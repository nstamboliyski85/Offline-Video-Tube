package com.example.ui.components

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.NavigateBefore
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Cached
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.example.R
import com.example.data.media.AppCache
import com.example.data.media.ClipCacheJob
import com.example.data.media.isValidLocalMediaFile
import com.example.data.local.AudioAnimationMode
import com.example.data.media.OfflinePlayerState
import com.example.data.model.ExtractionStatus
import com.example.data.model.MediaItemEntity
import com.example.data.model.YouTubeFeedClip
import com.example.ui.OfflineSuggestionsState
import com.example.ui.SleepTimerState
import com.example.ui.theme.LocalExtendedColors
import com.example.ui.util.formatBytes
import com.example.ui.util.formatDurationSeconds
import com.example.ui.util.formatMillis
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

fun <T> sliceSuggestedClipsPage(
    items: List<T>,
    currentPage: Int,
    pageSize: Int = 5
): List<T> {
    if (items.isEmpty() || pageSize <= 0) return emptyList()
    val safePage = currentPage.coerceAtLeast(1)
    return items.drop((safePage - 1) * pageSize).take(pageSize)
}

fun computeSeekSwipeTargetMs(
    startPositionMs: Long,
    dragDeltaPx: Float,
    surfaceWidthPx: Float,
    durationMs: Long,
    maxSpanMs: Long = 90_000L
): Long {
    if (surfaceWidthPx <= 1f || durationMs <= 0L) return startPositionMs.coerceAtLeast(0L)
    val span = minOf(durationMs, maxSpanMs).toFloat()
    val deltaMs = ((dragDeltaPx / surfaceWidthPx) * span).toLong()
    return (startPositionMs + deltaMs).coerceIn(0L, durationMs)
}

fun computeVerticalGestureFraction(
    startFraction: Float,
    dragDeltaY: Float,
    surfaceHeightPx: Float
): Float {
    if (surfaceHeightPx <= 1f) return startFraction.coerceIn(0f, 1f)
    return (startFraction - (dragDeltaY / (surfaceHeightPx * 0.8f))).coerceIn(0f, 1f)
}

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

    val activeBorderColor = if (playerState.isPlaying) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
    } else {
        extendedColors.subtleBorder.copy(alpha = 0.8f)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .border(0.5.dp, activeBorderColor, RoundedCornerShape(14.dp))
            .clickable(onClick = onExpand)
            .testTag("mini_player_bar"),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 2.dp,
        shadowElevation = 2.dp
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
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
                            append(if (playerState.isAudioOnlyMode) "AUDIO • " else "VIDEO • ")
                            append(item.channelName)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = if (playerState.isPlaying) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            extendedColors.mutedText
                        }
                    )
                }

                IconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier.testTag("mini_player_play_pause")
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (playerState.isPlaying) "Pause" else "Play",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }

                if (playerState.queue.size > 1) {
                    IconButton(
                        onClick = onNext,
                        modifier = Modifier.testTag("mini_player_next")
                    ) {
                        Icon(
                            Icons.Rounded.SkipNext,
                            contentDescription = "Next track",
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("mini_player_close")
                ) {
                    Icon(
                        Icons.Rounded.Stop,
                        contentDescription = "Stop playback",
                        tint = extendedColors.mutedText,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 4.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(999.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        }
    }
}

@OptIn(UnstableApi::class)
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
    onToggleShuffle: () -> Unit = {},
    onOpenQueue: () -> Unit = {},
    isInPipMode: Boolean = false,
    onEnterPipMode: () -> Unit = {},
    onExportAudio: (MediaItemEntity) -> Unit,
    onExportVideo: (MediaItemEntity) -> Unit = {},
    onShareItem: (MediaItemEntity, Boolean) -> Unit = { _, _ -> },
    onConvertToMp3: (MediaItemEntity) -> Unit = {},
    audioQualityKbps: Int = 192,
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
    onOpenEqualizer: () -> Unit = {},
    suggestionsState: OfflineSuggestionsState = OfflineSuggestionsState(),
    cacheJobs: Map<String, ClipCacheJob> = emptyMap(),
    allMediaMap: Map<String, MediaItemEntity> = emptyMap(),
    onToggleSuggestionsMode: (Boolean) -> Unit = {},
    onRefreshSuggestions: () -> Unit = {},
    onPrevSuggestionsPage: () -> Unit = {},
    onNextSuggestionsPage: () -> Unit = {},
    onWatchSuggestedClip: (YouTubeFeedClip) -> Unit = {},
    onCacheSuggestedClip: (YouTubeFeedClip) -> Unit = {},
    onDownloadSuggestedClip: (YouTubeFeedClip) -> Unit = {},
    onRepeatDownload: (MediaItemEntity) -> Unit = {},
    onAddToPlaylist: (MediaItemEntity) -> Unit = {}
) {
    val baseItem = playerState.currentItem ?: return
    val liveItem = allMediaMap[baseItem.id] ?: baseItem
    val extendedColors = LocalExtendedColors.current
    val context = LocalContext.current

    val localVideoFile = remember(liveItem.id, liveItem.localVideoPath) {
        liveItem.localVideoPath?.let(::File)?.takeIf { it.exists() && it.length() > 0L }
    }
    val localAudioFile = remember(liveItem.id, liveItem.localAudioPath) {
        liveItem.localAudioPath?.let(::File)?.takeIf { it.exists() && it.length() > 0L }
    }
    val isVideoHealthy = remember(liveItem.id, liveItem.localVideoPath, liveItem.durationSeconds) {
        val minDur = if (liveItem.id.startsWith("local_") || liveItem.id.startsWith("cut_")) 1L else liveItem.durationSeconds
        isValidLocalMediaFile(localVideoFile, expectedDurationSeconds = minDur, isAudioOnly = false)
    }
    val hasMp4Video = liveItem.isOfflineVideoAvailable && localVideoFile != null && isVideoHealthy
    val isBrokenMp4Video = liveItem.isOfflineVideoAvailable && localVideoFile != null && !isVideoHealthy &&
        !liveItem.id.startsWith("local_") && !liveItem.id.startsWith("cut_")
    val hasMp3Audio = liveItem.isOfflineAudioAvailable && localAudioFile != null
    val isConvertingMp3 = liveItem.audioExtractionStatus == ExtractionStatus.EXTRACTING
    var isDriveMode by rememberSaveable { mutableStateOf(false) }
    var isExpandedVideoFullscreen by remember(liveItem.id) { mutableStateOf(false) }

    if (isDriveMode) {
        val driveView = LocalView.current
        DisposableEffect(driveView) {
            val previousKeepScreenOn = driveView.keepScreenOn
            driveView.keepScreenOn = true
            onDispose {
                driveView.keepScreenOn = previousKeepScreenOn
            }
        }
        BackHandler(enabled = true) { /* Only the X button exits Drive & Workout Mode */ }
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .testTag("drive_workout_mode_screen"),
            color = MaterialTheme.colorScheme.background
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
            ) {
                val isLandscapeDrive = maxWidth > maxHeight
                val driveArtworkSize = if (isLandscapeDrive) {
                    minOf(240.dp, maxHeight * 0.34f).coerceAtLeast(110.dp)
                } else {
                    minOf(190.dp, maxHeight * 0.24f).coerceAtLeast(96.dp)
                }
                val playPauseBtnSize = if (isLandscapeDrive) 96.dp else 84.dp
                val playPauseIconSize = if (isLandscapeDrive) 52.dp else 44.dp
                val skipBtnSize = if (isLandscapeDrive) 72.dp else 62.dp
                val skipIconSize = if (isLandscapeDrive) 38.dp else 32.dp
                val seekBtnSize = if (isLandscapeDrive) 64.dp else 52.dp
                val seekIconSize = if (isLandscapeDrive) 32.dp else 26.dp

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                // Top Exit Bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DirectionsCar,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = "DRIVE MODE",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                        if (hasMp4Video && hasMp3Audio) {
                            FilterChip(
                                selected = playerState.isAudioOnlyMode,
                                onClick = { onToggleMode(!playerState.isAudioOnlyMode) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (playerState.isAudioOnlyMode) Icons.Rounded.Headphones else Icons.Rounded.Videocam,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                label = {
                                    Text(if (playerState.isAudioOnlyMode) "Audio" else "Video")
                                },
                                modifier = Modifier.testTag("drive_mode_audio_video_toggle")
                            )
                        }
                    }
                    FilledIconButton(
                        onClick = { isDriveMode = false },
                        modifier = Modifier
                            .size(56.dp)
                            .testTag("exit_drive_mode_button")
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Exit Drive Mode", modifier = Modifier.size(28.dp))
                    }
                }

                // Center Artwork & Giant Title
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(vertical = 12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(driveArtworkSize)
                            .clip(RoundedCornerShape(18.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        AsyncImage(
                            model = liveItem.thumbnailUrl,
                            contentDescription = liveItem.title,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = liveItem.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = liveItem.channelName,
                        style = MaterialTheme.typography.bodyLarge,
                        color = extendedColors.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Oversized Glanceable Controls
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Position slider
                    val duration = playerState.durationMs.coerceAtLeast(1L).toFloat()
                    val position = playerState.positionMs.coerceIn(0L, playerState.durationMs.coerceAtLeast(0L)).toFloat()
                    Slider(
                        value = position,
                        onValueChange = { onSeekTo(it.toLong()) },
                        valueRange = 0f..duration,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("drive_mode_seekbar")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(formatMillis(playerState.positionMs), style = MaterialTheme.typography.bodyMedium, color = extendedColors.mutedText)
                        Text(formatMillis(playerState.durationMs), style = MaterialTheme.typography.bodyMedium, color = extendedColors.mutedText)
                    }

                    Spacer(Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            FilledIconButton(
                                onClick = { onSeekBy(-15_000L) },
                                modifier = Modifier
                                    .size(seekBtnSize)
                                    .testTag("drive_mode_rewind_15s")
                            ) {
                                Icon(Icons.Rounded.Replay10, contentDescription = "Rewind 15s", modifier = Modifier.size(seekIconSize))
                            }
                            Text(
                                text = "-15s",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = extendedColors.mutedText
                            )
                        }
                        FilledIconButton(
                            onClick = onPrevious,
                            modifier = Modifier
                                .size(skipBtnSize)
                                .testTag("drive_mode_previous")
                        ) {
                            Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous", modifier = Modifier.size(skipIconSize))
                        }
                        FilledIconButton(
                            onClick = onTogglePlayPause,
                            modifier = Modifier
                                .size(playPauseBtnSize)
                                .testTag("drive_mode_play_pause")
                        ) {
                            Icon(
                                imageVector = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (playerState.isPlaying) "Pause" else "Play",
                                modifier = Modifier.size(playPauseIconSize)
                            )
                        }
                        FilledIconButton(
                            onClick = onNext,
                            modifier = Modifier
                                .size(skipBtnSize)
                                .testTag("drive_mode_next")
                        ) {
                            Icon(Icons.Rounded.SkipNext, contentDescription = "Next", modifier = Modifier.size(skipIconSize))
                        }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            FilledIconButton(
                                onClick = { onSeekBy(15_000L) },
                                modifier = Modifier
                                    .size(seekBtnSize)
                                    .testTag("drive_mode_forward_15s")
                            ) {
                                Icon(Icons.Rounded.Forward10, contentDescription = "Forward 15s", modifier = Modifier.size(seekIconSize))
                            }
                            Text(
                                text = "+15s",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = extendedColors.mutedText
                            )
                        }
                    }
                }
            }
            }
        }
        return
    }

    val isVideoAvailable = remember(liveItem.id, liveItem.localVideoPath, liveItem.directStreamUrl) {
        if (localVideoFile != null) true
        else {
            val stream = liveItem.directStreamUrl ?: AppCache.getRegisteredStreamUrl(context, liveItem.id)
            if (!stream.isNullOrBlank()) {
                AppCache.getClipCacheStatus(context, liveItem.id, stream, liveItem.youtubeVideoId).isInCache
            } else false
        }
    }

    if (isInPipMode && !playerState.isAudioOnlyMode && liveItem.isOfflineVideoAvailable) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .testTag("pip_video_container")
        ) {
            AndroidView(
                factory = { ctx ->
                    (LayoutInflater.from(ctx).inflate(R.layout.player_view_texture, null) as PlayerView).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        player = exoPlayer
                        useController = false
                    }
                },
                update = { view ->
                    if (view.player !== exoPlayer) {
                        view.player = exoPlayer
                    }
                    if (view.useController) {
                        view.useController = false
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }
        return
    }

    if (isExpandedVideoFullscreen && !playerState.isAudioOnlyMode && liveItem.isOfflineVideoAvailable) {
        BackHandler { isExpandedVideoFullscreen = false }
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .testTag("full_player_expanded_video"),
            color = Color.Black
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
            ) {
                FullPlayerVideoStage(
                    liveItem = liveItem,
                    playerState = playerState,
                    exoPlayer = exoPlayer,
                    onSeekBy = onSeekBy,
                    onSeekTo = onSeekTo,
                    onToggleExpandedFullscreen = { isExpandedVideoFullscreen = false },
                    modifier = Modifier.fillMaxSize()
                )
                IconButton(
                    onClick = { isExpandedVideoFullscreen = false },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                        .testTag("full_player_expanded_close"),
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = Color.Black.copy(alpha = 0.6f),
                        contentColor = Color.White
                    )
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Exit expanded video")
                }
            }
        }
        return
    }

    BackHandler(onBack = onCollapse)

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .testTag("full_offline_player"),
        color = MaterialTheme.colorScheme.background
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            val isLandscape = maxWidth > maxHeight
            val availableWidth = maxWidth
            val availableHeight = maxHeight

            val renderTopBar: @Composable () -> Unit = {
                FullPlayerTopBar(
                    isAudioOnlyMode = playerState.isAudioOnlyMode,
                    isOfflineVideoAvailable = liveItem.isOfflineVideoAvailable,
                    playlistTitle = playerState.playlistTitle,
                    sleepTimerState = sleepTimerState,
                    equalizerEnabled = equalizerEnabled,
                    onCollapse = onCollapse,
                    onEnterPipMode = onEnterPipMode,
                    onOpenDriveMode = { isDriveMode = true },
                    onOpenEqualizer = onOpenEqualizer,
                    onOpenSleepTimer = onOpenSleepTimer,
                    onToggleMode = onToggleMode
                )
            }

            val renderControlsAndExtras: @Composable (Boolean) -> Unit = { compactControls ->
                Text(
                    text = liveItem.title,
                    style = if (compactControls) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall,
                    fontWeight = if (compactControls) FontWeight.SemiBold else FontWeight.Normal,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(if (compactControls) 4.dp else 6.dp))
                Text(
                    text = buildString {
                        append(liveItem.channelName)
                        if (hasMp3Audio) {
                            append(" • MP3 ${liveItem.audioBitrateKbps} kbps")
                        } else if (hasMp4Video) {
                            append(" • MP4 Video")
                        }
                    },
                    style = if (compactControls) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                    color = extendedColors.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(Modifier.height(if (compactControls) 10.dp else 16.dp))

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

                Spacer(Modifier.height(if (compactControls) 8.dp else 16.dp))

                // Primary Playback Controls
                val canGoPrevious = playerState.queue.size > 1 || playerState.positionMs > 1500L
                val canGoNext = playerState.queue.size > 1
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onPrevious,
                        enabled = canGoPrevious
                    ) {
                        Icon(
                            Icons.Rounded.SkipPrevious,
                            contentDescription = if (playerState.queue.size > 1) "Previous" else "Restart track",
                            modifier = Modifier.size(if (compactControls) 26.dp else 30.dp),
                            tint = if (canGoPrevious) MaterialTheme.colorScheme.onBackground else extendedColors.mutedText.copy(alpha = 0.4f)
                        )
                    }
                    IconButton(onClick = { onSeekBy(-10_000L) }) {
                        Icon(
                            Icons.Rounded.Replay10,
                            contentDescription = "Rewind 10 seconds",
                            modifier = Modifier.size(if (compactControls) 26.dp else 30.dp)
                        )
                    }
                    FilledIconButton(
                        onClick = onTogglePlayPause,
                        modifier = Modifier
                            .size(if (compactControls) 56.dp else 68.dp)
                            .testTag("full_player_play_pause"),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Icon(
                            imageVector = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (playerState.isPlaying) "Pause" else "Play",
                            modifier = Modifier.size(if (compactControls) 30.dp else 34.dp)
                        )
                    }
                    IconButton(
                        onClick = onStop,
                        modifier = Modifier.testTag("full_player_stop")
                    ) {
                        Icon(
                            Icons.Rounded.Stop,
                            contentDescription = "Stop playback",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(if (compactControls) 26.dp else 30.dp)
                        )
                    }
                    IconButton(onClick = { onSeekBy(10_000L) }) {
                        Icon(
                            Icons.Rounded.Forward10,
                            contentDescription = "Forward 10 seconds",
                            modifier = Modifier.size(if (compactControls) 26.dp else 30.dp)
                        )
                    }
                    IconButton(
                        onClick = onNext,
                        enabled = canGoNext
                    ) {
                        Icon(
                            Icons.Rounded.SkipNext,
                            contentDescription = "Next",
                            modifier = Modifier.size(if (compactControls) 26.dp else 30.dp),
                            tint = if (canGoNext) MaterialTheme.colorScheme.onBackground else extendedColors.mutedText.copy(alpha = 0.4f)
                        )
                    }
                }

                Spacer(Modifier.height(if (compactControls) 10.dp else 16.dp))

                // Utility Row: Speed, Shuffle, Repeat, Queue, Stop
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalButton(
                        onClick = onCycleSpeed,
                        modifier = Modifier.testTag("full_player_speed")
                    ) {
                        Icon(Icons.Rounded.Speed, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "${playerState.playbackSpeed}x",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }

                    FilledTonalButton(
                        onClick = onToggleShuffle,
                        modifier = Modifier.testTag("full_player_shuffle")
                    ) {
                        Icon(
                            Icons.Rounded.Shuffle,
                            contentDescription = null,
                            tint = if (playerState.isShuffleEnabled) MaterialTheme.colorScheme.primary else extendedColors.mutedText,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (playerState.isShuffleEnabled) "Shuffle On" else "Shuffle",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }

                    FilledTonalButton(
                        onClick = onToggleRepeat,
                        modifier = Modifier.testTag("full_player_repeat")
                    ) {
                        Icon(
                            Icons.Rounded.Repeat,
                            contentDescription = null,
                            tint = if (playerState.repeatAll) MaterialTheme.colorScheme.primary else extendedColors.mutedText,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (playerState.repeatAll) "Repeat" else "Repeat Off",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }

                    FilledTonalButton(
                        onClick = onOpenQueue,
                        modifier = Modifier.testTag("full_player_queue_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "Queue (${playerState.queue.size})",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

                // Offline Format Availability, MP3 Conversion & Share Card
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, extendedColors.subtleBorder, RoundedCornerShape(16.dp))
                        .testTag("full_player_formats_card")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Offline Files & Sharing",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        // Availability status chips for MP4 Video & MP3 Audio
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val mp4Color = when {
                                isBrokenMp4Video -> MaterialTheme.colorScheme.error
                                hasMp4Video -> extendedColors.offlineReady
                                else -> extendedColors.mutedText
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = mp4Color.copy(alpha = 0.14f),
                                modifier = Modifier
                                    .border(1.dp, mp4Color.copy(alpha = 0.4f), RoundedCornerShape(999.dp))
                                    .testTag("full_player_mp4_status_badge")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = when {
                                            isBrokenMp4Video -> Icons.Rounded.Refresh
                                            hasMp4Video -> Icons.Rounded.CheckCircle
                                            else -> Icons.Rounded.Videocam
                                        },
                                        contentDescription = null,
                                        tint = mp4Color,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = when {
                                            isBrokenMp4Video && localVideoFile != null ->
                                                "Incomplete MP4 (${formatBytes(localVideoFile.length())})"
                                            hasMp4Video && localVideoFile != null ->
                                                "MP4 Ready (${formatBytes(localVideoFile.length())})"
                                            else -> "No MP4 Video"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = mp4Color
                                    )
                                }
                            }

                            val mp3Color = when {
                                hasMp3Audio -> extendedColors.offlineReady
                                isConvertingMp3 -> extendedColors.scheduledAmber
                                else -> extendedColors.scheduledAmber
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = mp3Color.copy(alpha = 0.14f),
                                modifier = Modifier
                                    .border(1.dp, mp3Color.copy(alpha = 0.4f), RoundedCornerShape(999.dp))
                                    .testTag("full_player_mp3_status_badge")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = if (hasMp3Audio) Icons.Rounded.CheckCircle else Icons.Rounded.AudioFile,
                                        contentDescription = null,
                                        tint = mp3Color,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = when {
                                            hasMp3Audio && localAudioFile != null ->
                                                "MP3 Ready (${liveItem.audioBitrateKbps} kbps • ${formatBytes(localAudioFile.length())})"
                                            isConvertingMp3 ->
                                                "Converting MP3 (${liveItem.audioExtractionProgress}%)..."
                                            else ->
                                                "MP3 Not Converted"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = mp3Color
                                    )
                                }
                            }
                        }

                        // Convert Video to MP3 action if video is offline and MP3 hasn't been extracted yet
                        if (hasMp4Video && !hasMp3Audio) {
                            if (isConvertingMp3) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    LinearProgressIndicator(
                                        progress = { (liveItem.audioExtractionProgress / 100f).coerceIn(0f, 1f) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(6.dp))
                                    )
                                    Text(
                                        text = "Converting MP4 video to ${audioQualityKbps} kbps MP3 (${liveItem.audioExtractionProgress}%)...",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = extendedColors.scheduledAmber
                                    )
                                }
                            } else {
                                Button(
                                    onClick = { onConvertToMp3(liveItem) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("full_player_convert_mp3")
                                ) {
                                    Icon(Icons.Rounded.Headphones, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Convert Video to MP3 ($audioQualityKbps kbps)")
                                }
                            }
                        }

                        // Explicit Share & Export Buttons showing MP4 / MP3 choices
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = { onAddToPlaylist(liveItem) },
                                modifier = Modifier.testTag("full_player_add_playlist")
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Add to Playlist")
                            }
                            if (hasMp4Video) {
                                FilledTonalButton(
                                    onClick = { onShareItem(liveItem, false) },
                                    modifier = Modifier.testTag("full_player_share_mp4")
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Share MP4")
                                }
                            }
                            if (hasMp3Audio) {
                                FilledTonalButton(
                                    onClick = { onShareItem(liveItem, true) },
                                    modifier = Modifier.testTag("full_player_share_mp3")
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Share MP3")
                                }
                            }
                            if (hasMp4Video) {
                                OutlinedButton(
                                    onClick = { onExportVideo(liveItem) },
                                    modifier = Modifier.testTag("full_player_export_video")
                                ) {
                                    Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Movies")
                                }
                            }
                            if (hasMp3Audio) {
                                OutlinedButton(
                                    onClick = { onExportAudio(liveItem) },
                                    modifier = Modifier.testTag("full_player_export_audio")
                                ) {
                                    Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Music")
                                }
                            }
                            if (!liveItem.id.startsWith("local_") && !liveItem.id.startsWith("cut_")) {
                                OutlinedButton(
                                    onClick = { onRepeatDownload(liveItem) },
                                    modifier = Modifier.testTag("full_player_repeat_download")
                                ) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Repeat Download")
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
                HorizontalDivider(color = extendedColors.subtleBorder)
                Spacer(Modifier.height(14.dp))

                OfflineSuggestedClipsSection(
                    currentTitle = liveItem.title,
                    artistName = liveItem.channelName,
                    suggestionsState = suggestionsState,
                    cacheJobs = cacheJobs,
                    allMediaMap = allMediaMap,
                    onToggleMode = onToggleSuggestionsMode,
                    onRefresh = onRefreshSuggestions,
                    onPrevPage = onPrevSuggestionsPage,
                    onNextPage = onNextSuggestionsPage,
                    onWatchClip = onWatchSuggestedClip,
                    onCacheClip = onCacheSuggestedClip,
                    onDownloadClip = onDownloadSuggestedClip
                )
            }

            if (isLandscape) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("full_player_landscape_layout"),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Left Pane: Full-height Video or Audio Visualizer Stage (never clipped at bottom)
                    Box(
                        modifier = Modifier
                            .weight(1.8f)
                            .fillMaxHeight()
                            .testTag("full_player_landscape_media_pane"),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!playerState.isAudioOnlyMode && liveItem.isOfflineVideoAvailable) {
                            FullPlayerVideoStage(
                                liveItem = liveItem,
                                playerState = playerState,
                                exoPlayer = exoPlayer,
                                onSeekBy = onSeekBy,
                                onSeekTo = onSeekTo,
                                onToggleExpandedFullscreen = { isExpandedVideoFullscreen = true },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(MaterialTheme.shapes.large)
                            )
                        } else {
                            val stageSize = minOf(availableWidth * 0.50f, availableHeight - 20.dp).coerceAtLeast(160.dp)
                            Box(
                                modifier = Modifier.size(stageSize),
                                contentAlignment = Alignment.Center
                            ) {
                                FullAudioVisualizerStage(
                                    title = liveItem.title,
                                    thumbnailUrl = liveItem.thumbnailUrl,
                                    bitrateKbps = liveItem.audioBitrateKbps,
                                    isPlaying = playerState.isPlaying,
                                    playbackSpeed = playerState.playbackSpeed,
                                    onTogglePlayPause = onTogglePlayPause,
                                    animationMode = audioAnimationMode,
                                    onAnimationModeChange = onAudioAnimationModeChange,
                                    exoPlayer = exoPlayer,
                                    isVideoAvailable = isVideoAvailable,
                                    isAudioExtracted = hasMp3Audio,
                                    onRequestConvertToMp3 = if (hasMp4Video && !hasMp3Audio && !isConvertingMp3) {
                                        { onConvertToMp3(liveItem) }
                                    } else {
                                        null
                                    },
                                    initialStyle = audioVisualizerStyle,
                                    onStyleChange = onAudioVisualizerStyleChange,
                                    turntableThemeId = turntableThemeId,
                                    onTurntableThemeChange = onTurntableThemeChange,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }

                    // Right Pane: Top actions + Scrollable Playback Controls, Sharing & Suggestions
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .testTag("full_player_landscape_controls_pane")
                    ) {
                        renderTopBar()
                        Spacer(Modifier.height(6.dp))
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            renderControlsAndExtras(true)
                            Spacer(Modifier.height(16.dp))
                        }
                    }
                }
            } else {
                // Portrait Layout
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                        .testTag("full_player_portrait_layout"),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    renderTopBar()
                    Spacer(Modifier.height(16.dp))
                    if (!playerState.isAudioOnlyMode && liveItem.isOfflineVideoAvailable) {
                        FullPlayerVideoStage(
                            liveItem = liveItem,
                            playerState = playerState,
                            exoPlayer = exoPlayer,
                            onSeekBy = onSeekBy,
                            onSeekTo = onSeekTo,
                            onToggleExpandedFullscreen = { isExpandedVideoFullscreen = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(16f / 9f)
                                .clip(MaterialTheme.shapes.large)
                        )
                    } else {
                        FullAudioVisualizerStage(
                            title = liveItem.title,
                            thumbnailUrl = liveItem.thumbnailUrl,
                            bitrateKbps = liveItem.audioBitrateKbps,
                            isPlaying = playerState.isPlaying,
                            playbackSpeed = playerState.playbackSpeed,
                            onTogglePlayPause = onTogglePlayPause,
                            animationMode = audioAnimationMode,
                            onAnimationModeChange = onAudioAnimationModeChange,
                            exoPlayer = exoPlayer,
                            isVideoAvailable = isVideoAvailable,
                            isAudioExtracted = hasMp3Audio,
                            onRequestConvertToMp3 = if (hasMp4Video && !hasMp3Audio && !isConvertingMp3) {
                                { onConvertToMp3(liveItem) }
                            } else {
                                null
                            },
                            initialStyle = audioVisualizerStyle,
                            onStyleChange = onAudioVisualizerStyleChange,
                            turntableThemeId = turntableThemeId,
                            onTurntableThemeChange = onTurntableThemeChange
                        )
                    }
                    Spacer(Modifier.height(20.dp))
                    renderControlsAndExtras(false)
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable
private fun FullPlayerTopBar(
    isAudioOnlyMode: Boolean,
    isOfflineVideoAvailable: Boolean,
    playlistTitle: String?,
    sleepTimerState: SleepTimerState,
    equalizerEnabled: Boolean,
    onCollapse: () -> Unit,
    onEnterPipMode: () -> Unit,
    onOpenDriveMode: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onToggleMode: (Boolean) -> Unit
) {
    val extendedColors = LocalExtendedColors.current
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

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 4.dp)
        ) {
            Text(
                text = if (isAudioOnlyMode) "AUDIO MODE" else "OFFLINE VIDEO",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (sleepTimerState.isActive) {
                val mins = sleepTimerState.remainingSeconds / 60
                val secs = sleepTimerState.remainingSeconds % 60
                Text(
                    text = String.format("Sleep in %02d:%02d", mins, secs),
                    style = MaterialTheme.typography.labelSmall,
                    color = extendedColors.scheduledAmber,
                    maxLines = 1
                )
            } else if (!playlistTitle.isNullOrBlank()) {
                Text(
                    text = playlistTitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = extendedColors.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.horizontalScroll(rememberScrollState())
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                !isAudioOnlyMode &&
                isOfflineVideoAvailable
            ) {
                IconButton(
                    onClick = onEnterPipMode,
                    modifier = Modifier.testTag("full_player_pip_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PictureInPictureAlt,
                        contentDescription = "Picture in Picture",
                        tint = extendedColors.mutedText
                    )
                }
            }
            IconButton(
                onClick = onOpenDriveMode,
                modifier = Modifier.testTag("full_player_drive_mode_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.DirectionsCar,
                    contentDescription = "Drive & Workout Mode",
                    tint = extendedColors.mutedText
                )
            }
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
            if (isOfflineVideoAvailable) {
                IconButton(
                    onClick = { onToggleMode(!isAudioOnlyMode) },
                    modifier = Modifier.testTag("full_player_mode_toggle")
                ) {
                    Icon(
                        imageVector = if (isAudioOnlyMode) Icons.Rounded.Videocam else Icons.Rounded.Headphones,
                        contentDescription = if (isAudioOnlyMode) "Switch to Video" else "Switch to Audio Only"
                    )
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun FullPlayerVideoStage(
    liveItem: MediaItemEntity,
    playerState: OfflinePlayerState,
    exoPlayer: Player?,
    onSeekBy: (Long) -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleExpandedFullscreen: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var gestureHudText by remember { mutableStateOf<String?>(null) }
    var hudClearNonce by remember { mutableIntStateOf(0) }
    var activePlayerView by remember { mutableStateOf<PlayerView?>(null) }
    val latestPosMs by rememberUpdatedState(playerState.positionMs)
    val latestDurationMs by rememberUpdatedState(playerState.durationMs)
    val latestToggleFullscreen by rememberUpdatedState(onToggleExpandedFullscreen)

    LaunchedEffect(hudClearNonce) {
        if (hudClearNonce > 0) {
            delay(900L)
            gestureHudText = null
        }
    }

    Box(
        modifier = modifier
            .background(Color.Black)
            .pointerInput(liveItem.id) {
                detectTapGestures(
                    onTap = {
                        activePlayerView?.let { pv ->
                            if (pv.isControllerFullyVisible) pv.hideController() else pv.showController()
                        }
                    },
                    onDoubleTap = { offset ->
                        val isLeftHalf = offset.x < size.width / 2f
                        onSeekBy(if (isLeftHalf) -10_000L else 10_000L)
                        gestureHudText = if (isLeftHalf) "Rewind -10s" else "Forward +10s"
                        hudClearNonce++
                    }
                )
            }
            .pointerInput(liveItem.id) {
                var gestureAxis = 0 // 0=none, 1=horizontal seek, 2=left brightness, 3=right volume
                var startX = 0f
                var startPosMs = 0L
                var totalDragX = 0f
                var totalDragY = 0f
                var startFraction = 0.5f
                var pendingSeekMs: Long? = null

                val activity = context as? Activity
                val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                val maxVol = audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 15

                detectDragGestures(
                    onDragStart = { offset ->
                        gestureAxis = 0
                        startX = offset.x
                        startPosMs = latestPosMs
                        totalDragX = 0f
                        totalDragY = 0f
                        pendingSeekMs = null
                    },
                    onDragEnd = {
                        pendingSeekMs?.let { onSeekTo(it) }
                        pendingSeekMs = null
                        hudClearNonce++
                    },
                    onDragCancel = {
                        pendingSeekMs = null
                        hudClearNonce++
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        totalDragX += dragAmount.x
                        totalDragY += dragAmount.y
                        if (gestureAxis == 0 && (abs(totalDragX) > 14f || abs(totalDragY) > 14f)) {
                            if (abs(totalDragX) > abs(totalDragY)) {
                                gestureAxis = 1
                            } else if (startX < size.width / 2f) {
                                gestureAxis = 2
                                val currentBright = activity?.window?.attributes?.screenBrightness ?: -1f
                                startFraction = if (currentBright < 0f) 0.5f else currentBright.coerceIn(0.05f, 1f)
                            } else {
                                gestureAxis = 3
                                val curVol = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: (maxVol / 2)
                                startFraction = (curVol.toFloat() / maxVol.toFloat()).coerceIn(0f, 1f)
                            }
                        }

                        when (gestureAxis) {
                            1 -> {
                                val target = computeSeekSwipeTargetMs(
                                    startPositionMs = startPosMs,
                                    dragDeltaPx = totalDragX,
                                    surfaceWidthPx = size.width.toFloat(),
                                    durationMs = latestDurationMs
                                )
                                pendingSeekMs = target
                                gestureHudText = "Seek ${formatMillis(target)}"
                            }
                            2 -> {
                                val next = computeVerticalGestureFraction(
                                    startFraction = startFraction,
                                    dragDeltaY = totalDragY,
                                    surfaceHeightPx = size.height.toFloat()
                                ).coerceIn(0.05f, 1f)
                                activity?.window?.let { w ->
                                    val lp = w.attributes
                                    lp.screenBrightness = next
                                    w.attributes = lp
                                }
                                gestureHudText = "Brightness ${(next * 100).roundToInt()}%"
                            }
                            3 -> {
                                val next = computeVerticalGestureFraction(
                                    startFraction = startFraction,
                                    dragDeltaY = totalDragY,
                                    surfaceHeightPx = size.height.toFloat()
                                )
                                val targetVol = (next * maxVol).roundToInt().coerceIn(0, maxVol)
                                audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
                                gestureHudText = "Volume ${(next * 100).roundToInt()}%"
                            }
                        }
                    }
                )
            }
            .testTag("full_player_video_surface")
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
                    setShowPreviousButton(false)
                    setShowNextButton(false)
                    setFullscreenButtonClickListener {
                        latestToggleFullscreen()
                    }
                    activePlayerView = this
                }
            },
            update = { view ->
                activePlayerView = view
                if (view.player !== exoPlayer) {
                    view.player = exoPlayer
                }
                if (!view.useController) {
                    view.useController = true
                }
                view.setShowPreviousButton(false)
                view.setShowNextButton(false)
                view.setFullscreenButtonClickListener {
                    latestToggleFullscreen()
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        gestureHudText?.let { hudText ->
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color.Black.copy(alpha = 0.72f),
                modifier = Modifier
                    .align(Alignment.Center)
                    .testTag("video_gesture_hud")
            ) {
                Text(
                    text = hudText,
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                )
            }
        }
    }
}

@Composable
private fun OfflineSuggestedClipsSection(
    currentTitle: String,
    artistName: String,
    suggestionsState: OfflineSuggestionsState,
    cacheJobs: Map<String, ClipCacheJob>,
    allMediaMap: Map<String, MediaItemEntity>,
    onToggleMode: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
    onWatchClip: (YouTubeFeedClip) -> Unit,
    onCacheClip: (YouTubeFeedClip) -> Unit,
    onDownloadClip: (YouTubeFeedClip) -> Unit
) {
    val extendedColors = LocalExtendedColors.current
    val context = LocalContext.current
    val pageSize = suggestionsState.pageSize.coerceAtLeast(1)
    val totalCachedPages = maxOf(1, (suggestionsState.items.size + pageSize - 1) / pageSize)
    val safePage = suggestionsState.currentPage.coerceIn(1, totalCachedPages)
    val pageItems = remember(suggestionsState.items, safePage, pageSize) {
        sliceSuggestedClipsPage(suggestionsState.items, safePage, pageSize)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("offline_player_suggestions_section"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "More Suggested Songs & Clips",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (suggestionsState.sameArtistOnly) {
                        "By $artistName"
                    } else {
                        "Related to \"$currentTitle\""
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = extendedColors.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = onRefresh,
                modifier = Modifier.testTag("suggestions_refresh_button")
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh suggestions")
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = !suggestionsState.sameArtistOnly,
                onClick = { onToggleMode(false) },
                label = { Text("Related Clips") },
                modifier = Modifier.testTag("suggestions_mode_related")
            )
            FilterChip(
                selected = suggestionsState.sameArtistOnly,
                onClick = { onToggleMode(true) },
                label = { Text("Same Artist") },
                modifier = Modifier.testTag("suggestions_mode_artist")
            )
        }

        when {
            suggestionsState.isLoading -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 20.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "Loading suggestions from YouTube...",
                        style = MaterialTheme.typography.bodySmall,
                        color = extendedColors.mutedText
                    )
                }
            }
            pageItems.isEmpty() -> {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = suggestionsState.errorMessage
                            ?: "No suggestions loaded right now. Tap refresh when online to browse related songs.",
                        style = MaterialTheme.typography.bodySmall,
                        color = extendedColors.mutedText,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
            else -> {
                // Top pagination bar
                SuggestionsPaginationBar(
                    safePage = safePage,
                    totalCachedPages = totalCachedPages,
                    hasContinuation = !suggestionsState.continuationToken.isNullOrBlank(),
                    isLoadingMore = suggestionsState.isLoadingMore,
                    onPrevPage = onPrevPage,
                    onNextPage = onNextPage,
                    tagSuffix = "_top"
                )

                Spacer(Modifier.height(6.dp))

                pageItems.forEach { clip ->
                    val savedEntity = allMediaMap[clip.id]
                    val activeJob = cacheJobs[clip.id]
                    val cacheStatus = remember(clip.id, clip.directStreamUrl, savedEntity?.localVideoPath) {
                        AppCache.getClipCacheStatus(
                            context = context,
                            clipId = clip.id,
                            directStreamUrl = clip.directStreamUrl ?: savedEntity?.directStreamUrl,
                            youtubeVideoId = clip.youtubeVideoId
                        )
                    }
                    val isOffline = savedEntity?.isOfflineVideoAvailable == true
                    val isCaching = activeJob?.isActive == true

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, extendedColors.subtleBorder, RoundedCornerShape(12.dp))
                            .clickable { onWatchClip(clip) }
                            .testTag("offline_suggestion_${clip.id}")
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(100.dp)
                                        .aspectRatio(16f / 9f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                ) {
                                    AsyncImage(
                                        model = clip.thumbnailUrl,
                                        contentDescription = clip.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    if (clip.durationSeconds > 0L) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.background.copy(alpha = 0.82f),
                                            shape = RoundedCornerShape(4.dp),
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(3.dp)
                                        ) {
                                            Text(
                                                text = formatDurationSeconds(clip.durationSeconds),
                                                style = MaterialTheme.typography.labelSmall,
                                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                }

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = clip.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = listOfNotNull(
                                            clip.channelName.takeIf { it.isNotBlank() },
                                            clip.publishedLabel.takeIf { it.isNotBlank() }
                                        ).joinToString(" • "),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = extendedColors.mutedText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Spacer(Modifier.height(8.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { onWatchClip(clip) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(40.dp)
                                        .testTag("suggestion_watch_${clip.id}")
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Watch", maxLines = 1)
                                }

                                OutlinedButton(
                                    onClick = { onCacheClip(clip) },
                                    enabled = !isCaching && !cacheStatus.isFullyCached,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(40.dp)
                                        .testTag("suggestion_cache_${clip.id}")
                                ) {
                                    Icon(
                                        imageVector = if (cacheStatus.isFullyCached) Icons.Rounded.CheckCircle else Icons.Rounded.Cached,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = when {
                                            isCaching -> "${activeJob?.progressPercent ?: 0}%"
                                            cacheStatus.isFullyCached -> "Cached"
                                            else -> "Cache"
                                        },
                                        maxLines = 1
                                    )
                                }

                                FilledTonalButton(
                                    onClick = { onDownloadClip(clip) },
                                    enabled = !isCaching && !isOffline,
                                    modifier = Modifier
                                        .weight(1.1f)
                                        .height(40.dp)
                                        .testTag("suggestion_download_${clip.id}")
                                ) {
                                    Icon(
                                        imageVector = if (isOffline) Icons.Rounded.CheckCircle else Icons.Rounded.Download,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (isOffline) "Saved" else "Download", maxLines = 1)
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))

                // Bottom pagination bar
                SuggestionsPaginationBar(
                    safePage = safePage,
                    totalCachedPages = totalCachedPages,
                    hasContinuation = !suggestionsState.continuationToken.isNullOrBlank(),
                    isLoadingMore = suggestionsState.isLoadingMore,
                    onPrevPage = onPrevPage,
                    onNextPage = onNextPage,
                    tagSuffix = "_bottom"
                )
            }
        }
    }
}

@Composable
private fun SuggestionsPaginationBar(
    safePage: Int,
    totalCachedPages: Int,
    hasContinuation: Boolean,
    isLoadingMore: Boolean,
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
    tagSuffix: String = ""
) {
    val extendedColors = LocalExtendedColors.current
    val canGoNext = safePage < totalCachedPages || hasContinuation
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, extendedColors.subtleBorder, RoundedCornerShape(12.dp))
            .testTag("suggestions_pagination_panel$tagSuffix")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onPrevPage,
                enabled = safePage > 1 && !isLoadingMore,
                modifier = Modifier.testTag("suggestions_prev_page$tagSuffix")
            ) {
                Icon(Icons.AutoMirrored.Rounded.NavigateBefore, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Prev")
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (isLoadingMore) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                }
                Text(
                    text = if (hasContinuation) "Page $safePage of $totalCachedPages+" else "Page $safePage of $totalCachedPages",
                    style = MaterialTheme.typography.labelMedium,
                    color = extendedColors.mutedText
                )
            }

            OutlinedButton(
                onClick = onNextPage,
                enabled = canGoNext && !isLoadingMore,
                modifier = Modifier.testTag("suggestions_next_page$tagSuffix")
            ) {
                Text("Next")
                Spacer(Modifier.width(4.dp))
                Icon(Icons.AutoMirrored.Rounded.NavigateNext, contentDescription = null, modifier = Modifier.size(16.dp))
            }
        }
    }
}
