package com.example.ui.screens

import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.example.data.media.formatSavedLocationSummary
import com.example.data.model.MediaItemEntity
import com.example.ui.Mp3CutDestination
import com.example.ui.Mp3CutterUiState
import com.example.ui.theme.LocalExtendedColors
import com.example.ui.util.formatBytes
import com.example.ui.util.formatMillis
import kotlinx.coroutines.delay
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Mp3CutterScreen(
    cutterState: Mp3CutterUiState,
    allMedia: List<MediaItemEntity>,
    onSelectSourceItem: (MediaItemEntity) -> Unit,
    onImportDeviceFile: () -> Unit,
    onCutAndSave: (
        startMs: Long,
        endMs: Long,
        outputTitle: String,
        destination: Mp3CutDestination,
        fadeInMs: Long,
        fadeOutMs: Long
    ) -> Unit,
    onRequestCustomSaveLocation: (
        startMs: Long,
        endMs: Long,
        outputTitle: String,
        fadeInMs: Long,
        fadeOutMs: Long
    ) -> Unit,
    onPlayOfflineAudio: (MediaItemEntity) -> Unit,
    onShareAudio: (MediaItemEntity) -> Unit,
    onPauseMainPlayer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val extendedColors = LocalExtendedColors.current

    var showSourcePickerSheet by remember { mutableStateOf(false) }
    var startMs by remember(cutterState.mp3FilePath, cutterState.durationMs) {
        mutableLongStateOf(0L)
    }
    var endMs by remember(cutterState.mp3FilePath, cutterState.durationMs) {
        mutableLongStateOf(cutterState.durationMs.coerceAtLeast(1000L))
    }
    var outputTitle by remember(cutterState.selectedItem?.id) {
        mutableStateOf(
            cutterState.selectedItem?.let { "${it.title} (Cut)" } ?: ""
        )
    }
    var selectedDestination by remember { mutableStateOf(Mp3CutDestination.MUSIC_MP3_CUT) }
    var fadeInEnabled by remember { mutableStateOf(false) }
    var fadeOutEnabled by remember { mutableStateOf(false) }

    // Dedicated ExoPlayer for trimming preview
    var isPreviewPlaying by remember { mutableStateOf(false) }
    var previewPositionMs by remember { mutableLongStateOf(0L) }

    val previewPlayer = remember(context) {
        ExoPlayer.Builder(context).build()
    }

    DisposableEffect(previewPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                isPreviewPlaying = isPlaying
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    isPreviewPlaying = false
                }
            }
        }
        previewPlayer.addListener(listener)
        onDispose {
            previewPlayer.removeListener(listener)
            previewPlayer.release()
        }
    }

    LaunchedEffect(cutterState.mp3FilePath) {
        previewPlayer.stop()
        previewPlayer.clearMediaItems()
        isPreviewPlaying = false
        previewPositionMs = 0L
        val path = cutterState.mp3FilePath
        if (!path.isNullOrBlank() && File(path).exists()) {
            previewPlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(path))))
            previewPlayer.prepare()
        }
    }

    LaunchedEffect(isPreviewPlaying, startMs, endMs) {
        while (isPreviewPlaying) {
            val pos = previewPlayer.currentPosition.coerceAtLeast(0L)
            previewPositionMs = pos
            if (pos >= endMs) {
                previewPlayer.pause()
                previewPlayer.seekTo(startMs)
                previewPositionMs = startMs
                isPreviewPlaying = false
            }
            delay(80L)
        }
    }

    val eligibleSources = remember(allMedia) {
        allMedia.filter { item ->
            val hasVideo = item.localVideoPath?.let { File(it).let { f -> f.exists() && f.length() > 0L } } == true
            val hasAudio = item.localAudioPath?.let { File(it).let { f -> f.exists() && f.length() > 0L } } == true
            hasVideo || hasAudio
        }
    }

    val recentCuts = remember(allMedia) {
        allMedia.filter {
            it.id.startsWith("cut_") || it.localAudioPath?.contains("mp3Cut", ignoreCase = true) == true
        }.sortedByDescending { it.createdAt }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("mp3_cutter_screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header + Source Chooser Card
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, extendedColors.subtleBorder, MaterialTheme.shapes.large)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Rounded.ContentCut,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "MP3 Cutter Studio",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Load any downloaded video or MP3, auto-convert to MP3 if needed, trim & save without overwriting the original.",
                            style = MaterialTheme.typography.bodySmall,
                            color = extendedColors.mutedText
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { showSourcePickerSheet = true },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("cutter_pick_clip_button")
                    ) {
                        Icon(Icons.Rounded.LibraryMusic, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (cutterState.selectedItem == null) "Choose Clip / MP3" else "Switch Clip",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    OutlinedButton(
                        onClick = onImportDeviceFile,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("cutter_import_file_button")
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Import")
                    }
                }
            }
        }

        // Loading / Converting Progress
        if (cutterState.isPreparingMp3) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = cutterState.prepareStatus.ifBlank { "Preparing MP3..." },
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "${cutterState.prepareProgress}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { (cutterState.prepareProgress / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                    )
                }
            }
        }

        // Error message
        cutterState.errorMessage?.let { err ->
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        // Trimmer Editor when MP3 is loaded
        val selectedItem = cutterState.selectedItem
        val totalDurationMs = cutterState.durationMs.coerceAtLeast(1000L)
        if (selectedItem != null && !cutterState.mp3FilePath.isNullOrBlank() && !cutterState.isPreparingMp3) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, extendedColors.subtleBorder, MaterialTheme.shapes.large)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = selectedItem.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${selectedItem.channelName} • Total ${formatMillis(totalDurationMs)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = extendedColors.mutedText
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    // Waveform Visualization
                    val primaryColor = MaterialTheme.colorScheme.primary
                    val inactiveBarColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f)
                    val playheadColor = extendedColors.scheduledAmber
                    val trackBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)

                    val startFrac = (startMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)
                    val endFrac = (endMs.toFloat() / totalDurationMs.toFloat()).coerceIn(startFrac, 1f)
                    val playFrac = (previewPositionMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(104.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(trackBg)
                            .padding(horizontal = 8.dp, vertical = 10.dp)
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val peaks = cutterState.waveformPeaks.ifEmpty { List(72) { 0.4f } }
                            val barCount = peaks.size
                            val slotWidth = size.width / barCount.toFloat()
                            val barWidth = (slotWidth * 0.62f).coerceAtLeast(2f)
                            val centerY = size.height / 2f

                            // Selected highlight region background
                            val selLeft = size.width * startFrac
                            val selRight = size.width * endFrac
                            drawRect(
                                color = primaryColor.copy(alpha = 0.14f),
                                topLeft = Offset(selLeft, 0f),
                                size = Size((selRight - selLeft).coerceAtLeast(2f), size.height)
                            )

                            peaks.forEachIndexed { idx, amp ->
                                val barCenterFrac = (idx + 0.5f) / barCount.toFloat()
                                val inRange = barCenterFrac in startFrac..endFrac
                                val barHeight = (size.height * amp.coerceIn(0.10f, 1f)).coerceAtLeast(6f)
                                val x = idx * slotWidth + (slotWidth - barWidth) / 2f
                                drawRoundRect(
                                    color = if (inRange) primaryColor else inactiveBarColor,
                                    topLeft = Offset(x, centerY - barHeight / 2f),
                                    size = Size(barWidth, barHeight),
                                    cornerRadius = CornerRadius(4f, 4f)
                                )
                            }

                            // Start & End handles
                            drawLine(
                                color = primaryColor,
                                start = Offset(selLeft, 0f),
                                end = Offset(selLeft, size.height),
                                strokeWidth = 4f
                            )
                            drawLine(
                                color = primaryColor,
                                start = Offset(selRight, 0f),
                                end = Offset(selRight, size.height),
                                strokeWidth = 4f
                            )

                            // Live preview playhead
                            if (isPreviewPlaying || previewPositionMs in startMs..endMs) {
                                val px = size.width * playFrac
                                drawLine(
                                    color = playheadColor,
                                    start = Offset(px, 0f),
                                    end = Offset(px, size.height),
                                    strokeWidth = 3f
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(6.dp))

                    RangeSlider(
                        value = startMs.toFloat()..endMs.toFloat(),
                        onValueChange = { range ->
                            val minSpan = minOf(500L, totalDurationMs)
                            val newStart = range.start.toLong().coerceIn(0L, (totalDurationMs - minSpan).coerceAtLeast(0L))
                            val newEnd = range.endInclusive.toLong().coerceIn(newStart + minSpan, totalDurationMs)
                            startMs = newStart
                            endMs = newEnd
                        },
                        valueRange = 0f..totalDurationMs.toFloat(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cutter_range_slider")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Start: ${formatMillis(startMs)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Cut: ${formatMillis((endMs - startMs).coerceAtLeast(0L))}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "End: ${formatMillis(endMs)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    // Fine-tuning nudge controls
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(horizontalAlignment = Alignment.Start) {
                            Text("Start Nudge", style = MaterialTheme.typography.labelSmall, color = extendedColors.mutedText)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                OutlinedButton(
                                    onClick = { startMs = (startMs - 1000L).coerceAtLeast(0L) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                ) { Text("-1s") }
                                OutlinedButton(
                                    onClick = { startMs = (startMs + 1000L).coerceAtMost((endMs - 500L).coerceAtLeast(0L)) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                ) { Text("+1s") }
                            }
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            Text("End Nudge", style = MaterialTheme.typography.labelSmall, color = extendedColors.mutedText)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                OutlinedButton(
                                    onClick = { endMs = (endMs - 1000L).coerceAtLeast((startMs + 500L).coerceAtMost(totalDurationMs)) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                ) { Text("-1s") }
                                OutlinedButton(
                                    onClick = { endMs = (endMs + 1000L).coerceAtMost(totalDurationMs) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                ) { Text("+1s") }
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // Preview Play / Stop + Fade options
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalButton(
                            onClick = {
                                if (isPreviewPlaying) {
                                    previewPlayer.pause()
                                } else {
                                    onPauseMainPlayer()
                                    if (previewPlayer.currentPosition !in startMs until endMs) {
                                        previewPlayer.seekTo(startMs)
                                    }
                                    previewPlayer.play()
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("cutter_preview_play_button")
                        ) {
                            Icon(
                                if (isPreviewPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = null
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (isPreviewPlaying) "Pause Preview" else "Play Selection")
                        }

                        OutlinedButton(
                            onClick = {
                                previewPlayer.pause()
                                previewPlayer.seekTo(startMs)
                                previewPositionMs = startMs
                                isPreviewPlaying = false
                            },
                            modifier = Modifier.height(48.dp)
                        ) {
                            Icon(Icons.Rounded.Stop, contentDescription = "Reset preview")
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        FilterChip(
                            selected = fadeInEnabled,
                            onClick = { fadeInEnabled = !fadeInEnabled },
                            label = { Text("Fade In (2s)") }
                        )
                        FilterChip(
                            selected = fadeOutEnabled,
                            onClick = { fadeOutEnabled = !fadeOutEnabled },
                            label = { Text("Fade Out (2s)") }
                        )
                    }
                }
            }

            // Output Settings & Cut Action
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, extendedColors.subtleBorder, MaterialTheme.shapes.large)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Save Cut MP3 (Original Kept Intact)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(8.dp))

                    OutlinedTextField(
                        value = outputTitle,
                        onValueChange = { outputTitle = it },
                        label = { Text("Cut File Title") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cutter_output_title_input")
                    )

                    Spacer(Modifier.height(10.dp))

                    Text(
                        text = "Destination Folder",
                        style = MaterialTheme.typography.labelMedium,
                        color = extendedColors.mutedText
                    )
                    Spacer(Modifier.height(6.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Mp3CutDestination.entries.forEach { dest ->
                            FilterChip(
                                selected = selectedDestination == dest,
                                onClick = { selectedDestination = dest },
                                label = { Text(dest.label) },
                                modifier = Modifier.testTag("cutter_dest_${dest.name.lowercase()}")
                            )
                        }
                    }

                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Saves to: ${selectedDestination.subtitle} (never overwrites original)",
                        style = MaterialTheme.typography.bodySmall,
                        color = extendedColors.mutedText
                    )

                    if (cutterState.isCutting) {
                        Spacer(Modifier.height(10.dp))
                        LinearProgressIndicator(
                            progress = { (cutterState.cutProgress / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Cutting & encoding MP3 (${cutterState.cutProgress}%)...",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Spacer(Modifier.height(12.dp))

                    Button(
                        onClick = {
                            val fadeIn = if (fadeInEnabled) 2000L else 0L
                            val fadeOut = if (fadeOutEnabled) 2000L else 0L
                            if (selectedDestination == Mp3CutDestination.CUSTOM_PICKER) {
                                onRequestCustomSaveLocation(startMs, endMs, outputTitle, fadeIn, fadeOut)
                            } else {
                                onCutAndSave(startMs, endMs, outputTitle, selectedDestination, fadeIn, fadeOut)
                            }
                        },
                        enabled = !cutterState.isCutting && (endMs - startMs) >= 300L,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("cutter_save_button")
                    ) {
                        Icon(Icons.Rounded.ContentCut, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (selectedDestination == Mp3CutDestination.CUSTOM_PICKER) {
                                "Choose Location & Save Cut MP3"
                            } else {
                                "Cut & Save MP3"
                            }
                        )
                    }
                }
            }
        } else if (selectedItem == null && !cutterState.isPreparingMp3) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        Icons.Rounded.AudioFile,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(44.dp)
                    )
                    Text(
                        text = "No audio loaded yet",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Pick a downloaded video or audio clip from your Library above. Videos without an MP3 track will automatically be converted to MP3 before trimming.",
                        style = MaterialTheme.typography.bodySmall,
                        color = extendedColors.mutedText
                    )
                }
            }
        }

        // Last saved banner
        cutterState.lastSavedSummary?.let { summary ->
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = extendedColors.offlineReady.copy(alpha = 0.14f),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, extendedColors.offlineReady.copy(alpha = 0.5f), MaterialTheme.shapes.medium)
                    .testTag("cutter_saved_banner")
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = extendedColors.offlineReady)
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    cutterState.lastCutEntity?.let { cutEntity ->
                        FilledTonalButton(onClick = { onPlayOfflineAudio(cutEntity) }) {
                            Text("Play")
                        }
                    }
                }
            }
        }

        // Recent Cuts List
        if (recentCuts.isNotEmpty()) {
            Text(
                text = "Recent MP3 Cuts (${recentCuts.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 4.dp)
            )
            recentCuts.forEach { cutItem ->
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, extendedColors.subtleBorder, MaterialTheme.shapes.medium)
                        .clickable { onPlayOfflineAudio(cutItem) }
                        .testTag("recent_cut_${cutItem.id}")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            Icons.Rounded.AudioFile,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = cutItem.title,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val loc = formatSavedLocationSummary(
                                cutItem.savedLocationLabel,
                                cutItem.localVideoPath,
                                cutItem.localAudioPath
                            )
                            Text(
                                text = "${formatBytes(cutItem.downloadedBytes)}${if (!loc.isNullOrBlank()) " • $loc" else ""}",
                                style = MaterialTheme.typography.bodySmall,
                                color = extendedColors.mutedText,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { onPlayOfflineAudio(cutItem) }) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = "Play cut MP3")
                        }
                        IconButton(onClick = { onShareAudio(cutItem) }) {
                            Icon(Icons.Rounded.Share, contentDescription = "Share cut MP3")
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(72.dp))
    }

    if (showSourcePickerSheet) {
        ModalBottomSheet(onDismissRequest = { showSourcePickerSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Select Clip to Cut",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    TextButton(onClick = {
                        showSourcePickerSheet = false
                        onImportDeviceFile()
                    }) {
                        Text("Import File")
                    }
                }
                Text(
                    text = "Clips without an MP3 track are automatically converted to MP3 first.",
                    style = MaterialTheme.typography.bodySmall,
                    color = extendedColors.mutedText
                )
                Spacer(Modifier.height(10.dp))

                if (eligibleSources.isEmpty()) {
                    Text(
                        text = "No downloaded videos or audio files yet. Download a clip from cache or import a file from your device.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = extendedColors.mutedText,
                        modifier = Modifier.padding(vertical = 24.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 380.dp),
                        contentPadding = PaddingValues(bottom = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(eligibleSources, key = { it.id }) { item ->
                            val hasMp3 = item.localAudioPath.orEmpty().endsWith(".mp3", ignoreCase = true)
                            Surface(
                                onClick = {
                                    showSourcePickerSheet = false
                                    onSelectSourceItem(item)
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, extendedColors.subtleBorder, RoundedCornerShape(12.dp))
                                    .testTag("cutter_source_${item.id}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = if (hasMp3) Icons.Rounded.AudioFile else Icons.Rounded.GraphicEq,
                                        contentDescription = null,
                                        tint = if (hasMp3) MaterialTheme.colorScheme.primary else extendedColors.scheduledAmber
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = buildString {
                                                append(item.channelName)
                                                append(if (hasMp3) " • MP3 ready" else " • Will convert to MP3")
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = extendedColors.mutedText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
