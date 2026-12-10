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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.NavigateBefore
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Cached
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Videocam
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.example.R
import com.example.data.media.AppCache
import com.example.data.media.ClipCacheJob
import com.example.data.local.AudioAnimationMode
import com.example.data.media.OfflinePlayerState
import com.example.data.model.MediaItemEntity
import com.example.data.model.YouTubeFeedClip
import com.example.ui.OfflineSuggestionsState
import com.example.ui.SleepTimerState
import com.example.ui.theme.LocalExtendedColors
import com.example.ui.util.formatDurationSeconds
import com.example.ui.util.formatMillis
import java.io.File

fun <T> sliceSuggestedClipsPage(
    items: List<T>,
    currentPage: Int,
    pageSize: Int = 5
): List<T> {
    if (items.isEmpty() || pageSize <= 0) return emptyList()
    val safePage = currentPage.coerceAtLeast(1)
    return items.drop((safePage - 1) * pageSize).take(pageSize)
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
    onDownloadSuggestedClip: (YouTubeFeedClip) -> Unit = {}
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
                .verticalScroll(rememberScrollState())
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

            Spacer(Modifier.height(16.dp))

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

            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = extendedColors.subtleBorder)
            Spacer(Modifier.height(14.dp))

            OfflineSuggestedClipsSection(
                currentTitle = item.title,
                artistName = item.channelName,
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

            Spacer(Modifier.height(24.dp))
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

                // 5-per-page pagination bar
                val canGoNext = safePage < totalCachedPages || !suggestionsState.continuationToken.isNullOrBlank()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onPrevPage,
                        enabled = safePage > 1 && !suggestionsState.isLoadingMore,
                        modifier = Modifier.testTag("suggestions_prev_page")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.NavigateBefore, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Prev")
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (suggestionsState.isLoadingMore) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        }
                        Text(
                            text = if (!suggestionsState.continuationToken.isNullOrBlank()) {
                                "Page $safePage of $totalCachedPages+"
                            } else {
                                "Page $safePage of $totalCachedPages"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = extendedColors.mutedText
                        )
                    }

                    OutlinedButton(
                        onClick = onNextPage,
                        enabled = canGoNext && !suggestionsState.isLoadingMore,
                        modifier = Modifier.testTag("suggestions_next_page")
                    ) {
                        Text("Next")
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.AutoMirrored.Rounded.NavigateNext, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}
