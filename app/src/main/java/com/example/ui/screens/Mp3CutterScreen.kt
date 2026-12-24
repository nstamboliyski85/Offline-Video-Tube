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
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.rememberCoroutineScope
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
import com.example.data.media.Mp3Id3Tags
import com.example.data.media.SmartRingtonePreset
import com.example.data.media.SystemToneType
import com.example.data.media.buildSmartRingtoneSuggestion
import com.example.data.media.formatSavedLocationSummary
import com.example.data.model.MediaItemEntity
import com.example.ui.Mp3CutDestination
import com.example.ui.Mp3CutterUiState
import com.example.ui.components.EditId3TagsDialog
import com.example.ui.theme.LocalExtendedColors
import com.example.ui.util.formatBytes
import com.example.ui.util.formatMillis
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
        artist: String,
        album: String,
        destination: Mp3CutDestination,
        fadeInMs: Long,
        fadeOutMs: Long
    ) -> Unit,
    onRequestCustomSaveLocation: (
        startMs: Long,
        endMs: Long,
        outputTitle: String,
        artist: String,
        album: String,
        fadeInMs: Long,
        fadeOutMs: Long
    ) -> Unit,
    onSaveId3Tags: (itemId: String?, mp3FilePath: String?, title: String, artist: String, album: String) -> Unit = { _, _, _, _, _ -> },
    onLoadId3TagsForItem: suspend (MediaItemEntity) -> Mp3Id3Tags = {
        Mp3Id3Tags(title = it.title, artist = it.channelName, album = "Offline Video Tube")
    },
    onExportToSystemTone: (mp3FilePath: String?, title: String, artist: String, toneType: SystemToneType) -> Unit = { _, _, _, _ -> },
    onOpenSoundSettings: () -> Unit = {},
    onPlayOfflineAudio: (MediaItemEntity) -> Unit,
    onShareAudio: (MediaItemEntity) -> Unit,
    onPauseMainPlayer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val extendedColors = LocalExtendedColors.current
    val uiScope = rememberCoroutineScope()

    var showSourcePickerSheet by remember { mutableStateOf(false) }
    var editingTagsItem by remember { mutableStateOf<MediaItemEntity?>(null) }
    var editingTagsInitial by remember { mutableStateOf<Mp3Id3Tags?>(null) }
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
    var tagTitle by remember(cutterState.selectedItem?.id, cutterState.mp3FilePath, cutterState.tagTitle) {
        mutableStateOf(cutterState.tagTitle.ifBlank { cutterState.selectedItem?.title.orEmpty() })
    }
    var tagArtist by remember(cutterState.selectedItem?.id, cutterState.mp3FilePath, cutterState.tagArtist) {
        mutableStateOf(cutterState.tagArtist.ifBlank { cutterState.selectedItem?.channelName.orEmpty() })
    }
    var tagAlbum by remember(cutterState.selectedItem?.id, cutterState.mp3FilePath, cutterState.tagAlbum) {
        mutableStateOf(cutterState.tagAlbum.ifBlank { "Offline Video Tube" })
    }
    var selectedDestination by remember { mutableStateOf(Mp3CutDestination.MUSIC_MP3_CUT) }
    var fadeInEnabled by remember { mutableStateOf(false) }
    var fadeOutEnabled by remember { mutableStateOf(false) }
    var activeSmartPreset by remember(cutterState.mp3FilePath, cutterState.durationMs) {
        mutableStateOf<SmartRingtonePreset?>(null)
    }
    var customFadeInMs by remember(cutterState.mp3FilePath, cutterState.durationMs) {
        mutableLongStateOf(2000L)
    }
    var customFadeOutMs by remember(cutterState.mp3FilePath, cutterState.durationMs) {
        mutableLongStateOf(2000L)
    }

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

            // Smart Ringtone Maker Card
            val smartSuggestions = remember(cutterState.waveformPeaks, totalDurationMs) {
                SmartRingtonePreset.entries.associateWith { preset ->
                    buildSmartRingtoneSuggestion(
                        peaks = cutterState.waveformPeaks,
                        durationMs = totalDurationMs,
                        preset = preset
                    )
                }
            }
            val selectedSuggestion = activeSmartPreset?.let { smartSuggestions[it] }

            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                        MaterialTheme.shapes.large
                    )
                    .testTag("smart_ringtone_card")
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Smart Ringtone Maker",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (cutterState.waveformPeaks.isNotEmpty()) {
                                    "Finds the loudest, catchiest hook from the waveform automatically."
                                } else {
                                    "Picks an ideal segment skipping quiet intros, ready for one-tap export."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = extendedColors.mutedText
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SmartRingtonePreset.entries.forEach { preset ->
                            FilterChip(
                                selected = activeSmartPreset == preset,
                                onClick = {
                                    val suggestion = smartSuggestions[preset] ?: return@FilterChip
                                    activeSmartPreset = preset
                                    startMs = suggestion.startMs
                                    endMs = suggestion.endMs
                                    fadeInEnabled = true
                                    fadeOutEnabled = true
                                    customFadeInMs = preset.fadeInMs
                                    customFadeOutMs = preset.fadeOutMs
                                    selectedDestination = if (preset.toneType == SystemToneType.ALARM) {
                                        Mp3CutDestination.ALARMS
                                    } else {
                                        Mp3CutDestination.RINGTONES
                                    }
                                    val baseTitle = tagTitle.trim().ifBlank { selectedItem.title }
                                    outputTitle = "$baseTitle (${preset.label})"
                                    previewPlayer.pause()
                                    previewPlayer.seekTo(suggestion.startMs)
                                    previewPositionMs = suggestion.startMs
                                    isPreviewPlaying = false
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (preset.toneType == SystemToneType.ALARM) {
                                            Icons.Rounded.Alarm
                                        } else {
                                            Icons.Rounded.NotificationsActive
                                        },
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = { Text(preset.label) },
                                modifier = Modifier.testTag("smart_ringtone_preset_${preset.id}")
                            )
                        }
                    }

                    if (selectedSuggestion != null) {
                        val energyPercent = (selectedSuggestion.averageEnergy * 100f).toInt().coerceIn(0, 100)
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Peak segment: ${formatMillis(startMs)} – ${formatMillis(endMs)}",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = buildString {
                                            append(selectedSuggestion.preset.shortDescription)
                                            if (energyPercent > 0) append(" • Energy $energyPercent%")
                                            append(" • Smart fade applied")
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = extendedColors.mutedText
                                    )
                                }
                            }
                        }

                        Button(
                            onClick = {
                                val resolvedArtist = tagArtist.trim().ifBlank { selectedItem.channelName }
                                val resolvedAlbum = tagAlbum.trim().ifBlank { "Offline Video Tube" }
                                val dest = if (selectedSuggestion.preset.toneType == SystemToneType.ALARM) {
                                    Mp3CutDestination.ALARMS
                                } else {
                                    Mp3CutDestination.RINGTONES
                                }
                                val resolvedTitle = outputTitle.trim()
                                    .ifBlank { "${selectedItem.title} (${selectedSuggestion.preset.label})" }
                                onCutAndSave(
                                    startMs,
                                    endMs,
                                    resolvedTitle,
                                    resolvedArtist,
                                    resolvedAlbum,
                                    dest,
                                    customFadeInMs,
                                    customFadeOutMs
                                )
                            },
                            enabled = !cutterState.isCutting && (endMs - startMs) >= 300L,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("smart_ringtone_save_btn")
                        ) {
                            Icon(
                                imageVector = if (selectedSuggestion.preset.toneType == SystemToneType.ALARM) {
                                    Icons.Rounded.Alarm
                                } else {
                                    Icons.Rounded.NotificationsActive
                                },
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Save as ${selectedSuggestion.preset.toneType.label}")
                        }
                    }
                }
            }

            // ID3 Tag Editor Card (Edit Title / Artist / Album on Loaded MP3)
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, extendedColors.subtleBorder, MaterialTheme.shapes.large)
                    .testTag("cutter_id3_card")
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Edit,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "ID3 Tag Metadata",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Embedded into the loaded MP3 or automatically written to new cuts.",
                                style = MaterialTheme.typography.bodySmall,
                                color = extendedColors.mutedText
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    OutlinedTextField(
                        value = tagTitle,
                        onValueChange = { tagTitle = it },
                        label = { Text("Track Title (ID3)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cutter_id3_title_input")
                    )

                    Spacer(Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = tagArtist,
                            onValueChange = { tagArtist = it },
                            label = { Text("Artist (ID3)") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("cutter_id3_artist_input")
                        )
                        OutlinedTextField(
                            value = tagAlbum,
                            onValueChange = { tagAlbum = it },
                            label = { Text("Album") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("cutter_id3_album_input")
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = {
                                onSaveId3Tags(
                                    selectedItem.id,
                                    cutterState.mp3FilePath,
                                    tagTitle,
                                    tagArtist,
                                    tagAlbum
                                )
                            },
                            enabled = tagTitle.isNotBlank() && !cutterState.isSavingTags,
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .testTag("cutter_save_id3_button")
                        ) {
                            if (cutterState.isSavingTags) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(8.dp))
                            } else {
                                Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(if (cutterState.isSavingTags) "Saving..." else "Save Tags to Loaded MP3")
                        }
                    }
                }
            }

            // Output Settings, Cut & One-Tap Ringtone/Alarm Export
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
                            val fadeIn = if (fadeInEnabled) customFadeInMs else 0L
                            val fadeOut = if (fadeOutEnabled) customFadeOutMs else 0L
                            val resolvedArtist = tagArtist.trim().ifBlank { selectedItem.channelName }
                            val resolvedAlbum = tagAlbum.trim().ifBlank { "Offline Video Tube" }
                            if (selectedDestination == Mp3CutDestination.CUSTOM_PICKER) {
                                onRequestCustomSaveLocation(
                                    startMs,
                                    endMs,
                                    outputTitle,
                                    resolvedArtist,
                                    resolvedAlbum,
                                    fadeIn,
                                    fadeOut
                                )
                            } else {
                                onCutAndSave(
                                    startMs,
                                    endMs,
                                    outputTitle,
                                    resolvedArtist,
                                    resolvedAlbum,
                                    selectedDestination,
                                    fadeIn,
                                    fadeOut
                                )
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

                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(color = extendedColors.subtleBorder)
                    Spacer(Modifier.height(10.dp))

                    Text(
                        text = "One-Tap Ringtone & Alarm Export",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Export the loaded or latest cut MP3 directly into Android Ringtones or Alarms.",
                        style = MaterialTheme.typography.bodySmall,
                        color = extendedColors.mutedText
                    )
                    Spacer(Modifier.height(8.dp))

                    val toneSourcePath = cutterState.lastCutEntity?.localAudioPath
                        ?.takeIf { File(it).exists() }
                        ?: cutterState.mp3FilePath
                    val toneTitle = cutterState.lastCutEntity?.title
                        ?.takeIf { cutterState.lastCutEntity.localAudioPath == toneSourcePath }
                        ?: tagTitle.ifBlank { selectedItem.title }
                    val toneArtist = tagArtist.trim().ifBlank { selectedItem.channelName }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                onExportToSystemTone(
                                    toneSourcePath,
                                    toneTitle,
                                    toneArtist,
                                    SystemToneType.RINGTONE
                                )
                            },
                            enabled = !cutterState.isExportingTone && !toneSourcePath.isNullOrBlank(),
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .testTag("cutter_export_ringtone_button")
                        ) {
                            Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save to Ringtones", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = {
                                onExportToSystemTone(
                                    toneSourcePath,
                                    toneTitle,
                                    toneArtist,
                                    SystemToneType.ALARM
                                )
                            },
                            enabled = !cutterState.isExportingTone && !toneSourcePath.isNullOrBlank(),
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .testTag("cutter_export_alarm_button")
                        ) {
                            Icon(Icons.Rounded.Alarm, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save to Alarms", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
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
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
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
                    if (cutterState.lastSavedToneType != null || cutterState.lastCutEntity != null) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            cutterState.lastCutEntity?.let { cutEntity ->
                                if (cutterState.lastSavedToneType != SystemToneType.RINGTONE) {
                                    OutlinedButton(
                                        onClick = {
                                            onExportToSystemTone(
                                                cutEntity.localAudioPath,
                                                cutEntity.title,
                                                cutEntity.channelName,
                                                SystemToneType.RINGTONE
                                            )
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Ringtone")
                                    }
                                }
                                if (cutterState.lastSavedToneType != SystemToneType.ALARM) {
                                    OutlinedButton(
                                        onClick = {
                                            onExportToSystemTone(
                                                cutEntity.localAudioPath,
                                                cutEntity.title,
                                                cutEntity.channelName,
                                                SystemToneType.ALARM
                                            )
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Icon(Icons.Rounded.Alarm, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Alarm")
                                    }
                                }
                            }
                            if (cutterState.lastSavedToneType != null) {
                                OutlinedButton(
                                    onClick = onOpenSoundSettings,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.testTag("cutter_sound_settings_button")
                                ) {
                                    Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Sound Settings")
                                }
                            }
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
                var cutMenuExpanded by remember { mutableStateOf(false) }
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
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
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
                                text = "${cutItem.channelName} • ${formatBytes(cutItem.downloadedBytes)}${if (!loc.isNullOrBlank()) " • $loc" else ""}",
                                style = MaterialTheme.typography.bodySmall,
                                color = extendedColors.mutedText,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { onPlayOfflineAudio(cutItem) }) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = "Play cut MP3")
                        }
                        Box {
                            IconButton(
                                onClick = { cutMenuExpanded = true },
                                modifier = Modifier.testTag("recent_cut_menu_${cutItem.id}")
                            ) {
                                Icon(Icons.Rounded.MoreVert, contentDescription = "Cut options")
                            }
                            DropdownMenu(
                                expanded = cutMenuExpanded,
                                onDismissRequest = { cutMenuExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Edit ID3 Tags") },
                                    leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                                    onClick = {
                                        cutMenuExpanded = false
                                        uiScope.launch {
                                            editingTagsInitial = onLoadId3TagsForItem(cutItem)
                                            editingTagsItem = cutItem
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Save to Ringtones") },
                                    leadingIcon = { Icon(Icons.Rounded.NotificationsActive, null) },
                                    onClick = {
                                        cutMenuExpanded = false
                                        onExportToSystemTone(
                                            cutItem.localAudioPath,
                                            cutItem.title,
                                            cutItem.channelName,
                                            SystemToneType.RINGTONE
                                        )
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Save to Alarms") },
                                    leadingIcon = { Icon(Icons.Rounded.Alarm, null) },
                                    onClick = {
                                        cutMenuExpanded = false
                                        onExportToSystemTone(
                                            cutItem.localAudioPath,
                                            cutItem.title,
                                            cutItem.channelName,
                                            SystemToneType.ALARM
                                        )
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Share MP3") },
                                    leadingIcon = { Icon(Icons.Rounded.Share, null) },
                                    onClick = {
                                        cutMenuExpanded = false
                                        onShareAudio(cutItem)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(72.dp))
    }

    val tagDialogItem = editingTagsItem
    val tagDialogInitial = editingTagsInitial
    if (tagDialogItem != null && tagDialogInitial != null) {
        EditId3TagsDialog(
            initialTitle = tagDialogInitial.title,
            initialArtist = tagDialogInitial.artist,
            initialAlbum = tagDialogInitial.album,
            isSaving = cutterState.isSavingTags,
            onDismiss = {
                editingTagsItem = null
                editingTagsInitial = null
            },
            onSave = { newTitle, newArtist, newAlbum ->
                onSaveId3Tags(
                    tagDialogItem.id,
                    tagDialogItem.localAudioPath,
                    newTitle,
                    newArtist,
                    newAlbum
                )
                editingTagsItem = null
                editingTagsInitial = null
            }
        )
    }

    if (showSourcePickerSheet) {
        var sourceSearchQuery by remember { mutableStateOf("") }
        var sourceFilterMode by remember { mutableStateOf(0) } // 0 = All, 1 = MP3 Ready, 2 = Needs Convert
        val filteredSources = remember(eligibleSources, sourceSearchQuery, sourceFilterMode) {
            val q = sourceSearchQuery.trim()
            eligibleSources.filter { item ->
                val hasMp3 = item.localAudioPath.orEmpty().endsWith(".mp3", ignoreCase = true)
                val matchesMode = when (sourceFilterMode) {
                    1 -> hasMp3
                    2 -> !hasMp3
                    else -> true
                }
                val matchesQuery = q.isEmpty() ||
                    item.title.contains(q, ignoreCase = true) ||
                    item.channelName.contains(q, ignoreCase = true) ||
                    item.platformName.contains(q, ignoreCase = true)
                matchesMode && matchesQuery
            }
        }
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

                if (eligibleSources.isNotEmpty()) {
                    OutlinedTextField(
                        value = sourceSearchQuery,
                        onValueChange = { sourceSearchQuery = it },
                        placeholder = { Text("Search songs, artists, or source...") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = {
                            if (sourceSearchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { sourceSearchQuery = "" },
                                    modifier = Modifier.testTag("clear_cutter_search_button")
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cutter_source_search_input")
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = sourceFilterMode == 0,
                            onClick = { sourceFilterMode = 0 },
                            label = { Text("All (${eligibleSources.size})") },
                            modifier = Modifier.testTag("cutter_filter_all")
                        )
                        FilterChip(
                            selected = sourceFilterMode == 1,
                            onClick = { sourceFilterMode = 1 },
                            label = { Text("MP3 Ready") },
                            modifier = Modifier.testTag("cutter_filter_mp3")
                        )
                        FilterChip(
                            selected = sourceFilterMode == 2,
                            onClick = { sourceFilterMode = 2 },
                            label = { Text("Needs Convert") },
                            modifier = Modifier.testTag("cutter_filter_convert")
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                }

                if (eligibleSources.isEmpty()) {
                    Text(
                        text = "No downloaded videos or audio files yet. Download a clip from cache or import a file from your device.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = extendedColors.mutedText,
                        modifier = Modifier.padding(vertical = 24.dp)
                    )
                } else if (filteredSources.isEmpty()) {
                    Text(
                        text = "No songs match your search.",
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
                        items(filteredSources, key = { it.id }) { item ->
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
                                                if (item.platformName.isNotBlank()) {
                                                    append(" • ")
                                                    append(item.platformName)
                                                }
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
