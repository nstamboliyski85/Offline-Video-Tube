package com.example.ui.screens

import android.app.TimePickerDialog
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.BookmarkRemove
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.UserSettings
import com.example.data.model.DownloadMediaType
import com.example.data.model.DownloadStatus
import com.example.data.model.MediaItemEntity
import com.example.ui.theme.LocalExtendedColors
import com.example.ui.util.formatBytes
import com.example.ui.util.formatScheduledTimestamp
import com.example.ui.util.formatTimeOfDay

@Composable
fun QueueScreen(
    settings: UserSettings,
    queueItems: List<MediaItemEntity>,
    onToggleOvernight: (Boolean) -> Unit,
    onUpdateOvernightTime: (Int, Int) -> Unit,
    onSetWifiOnly: (Boolean) -> Unit,
    onSetChargingOnly: (Boolean) -> Unit,
    onBatchDownloadAll: (DownloadMediaType) -> Unit,
    onCancelActive: () -> Unit,
    onStartOrRetryItem: (MediaItemEntity, DownloadMediaType) -> Unit,
    onToggleBookmark: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val extendedColors = LocalExtendedColors.current

    val activeItems = queueItems.filter {
        it.downloadStatus == DownloadStatus.DOWNLOADING || it.downloadStatus == DownloadStatus.QUEUED
    }
    val scheduledItems = queueItems.filter { it.downloadStatus == DownloadStatus.SCHEDULED }
    val bookmarkedItems = queueItems.filter {
        it.isBookmarkedForDownload &&
            it.downloadStatus != DownloadStatus.DOWNLOADING &&
            it.downloadStatus != DownloadStatus.QUEUED &&
            it.downloadStatus != DownloadStatus.SCHEDULED
    }
    val failedItems = queueItems.filter {
        it.downloadStatus == DownloadStatus.FAILED || it.downloadStatus == DownloadStatus.PAUSED
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("queue_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Overnight Scheduler Hero Card
        item {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, extendedColors.subtleBorder, MaterialTheme.shapes.large),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface
            ) {
                Column {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                            .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_overnight_banner_1795626991324),
                            contentDescription = "Overnight scheduler backdrop",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        listOf(
                                            Color.Black.copy(alpha = 0.25f),
                                            Color.Black.copy(alpha = 0.80f)
                                        )
                                    )
                                )
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Rounded.Bedtime,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "Overnight Batch",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = Color.White
                                    )
                                }
                                Text(
                                    text = if (settings.overnightEnabled) {
                                        "Armed for ${formatTimeOfDay(settings.overnightHour, settings.overnightMinute)}"
                                    } else {
                                        "Queue clips now, download automatically while asleep"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.85f)
                                )
                            }
                            Switch(
                                checked = settings.overnightEnabled,
                                onCheckedChange = onToggleOvernight,
                                modifier = Modifier.testTag("overnight_master_switch")
                            )
                        }
                    }

                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "Schedule Window",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Spacer(Modifier.height(8.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val presets = listOf(23 to 0, 0 to 30, 2 to 0, 3 to 30)
                            presets.forEach { (h, m) ->
                                val selected = settings.overnightHour == h && settings.overnightMinute == m
                                FilterChip(
                                    selected = selected,
                                    onClick = { onUpdateOvernightTime(h, m) },
                                    label = { Text(formatTimeOfDay(h, m)) },
                                    modifier = Modifier.testTag("overnight_preset_${h}_$m")
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    TimePickerDialog(
                                        context,
                                        { _, hourOfDay, minute ->
                                            onUpdateOvernightTime(hourOfDay, minute)
                                        },
                                        settings.overnightHour,
                                        settings.overnightMinute,
                                        false
                                    ).show()
                                },
                                modifier = Modifier.testTag("overnight_custom_time")
                            ) {
                                Icon(Icons.Rounded.Schedule, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Custom")
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Rounded.Wifi,
                                    contentDescription = null,
                                    tint = extendedColors.mutedText,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Wi-Fi Only (Save Data)", style = MaterialTheme.typography.bodyMedium)
                            }
                            Switch(
                                checked = settings.wifiOnlyDownload,
                                onCheckedChange = onSetWifiOnly,
                                modifier = Modifier.testTag("queue_wifi_only_switch")
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Require Charging Overnight", style = MaterialTheme.typography.bodyMedium)
                            Switch(
                                checked = settings.chargingOnlyOvernight,
                                onCheckedChange = onSetChargingOnly,
                                modifier = Modifier.testTag("queue_charging_only_switch")
                            )
                        }

                        Spacer(Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { onBatchDownloadAll(DownloadMediaType.VIDEO) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("batch_download_all_now")
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Run Batch Now")
                            }
                            FilledTonalButton(
                                onClick = { onBatchDownloadAll(DownloadMediaType.AUDIO_ONLY) },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("batch_download_audio_now")
                            ) {
                                Icon(Icons.Rounded.Headphones, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Audio")
                            }
                        }
                    }
                }
            }
        }

        // Active & Queued Downloads
        if (activeItems.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Active Batch (${activeItems.size})", style = MaterialTheme.typography.titleLarge)
                    OutlinedButton(
                        onClick = onCancelActive,
                        modifier = Modifier.testTag("cancel_active_downloads")
                    ) {
                        Icon(Icons.Rounded.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Cancel")
                    }
                }
            }
            items(activeItems, key = { "active_${it.id}" }) { item ->
                QueueItemCard(
                    item = item,
                    onDownloadVideo = { onStartOrRetryItem(item, DownloadMediaType.VIDEO) },
                    onDownloadAudio = { onStartOrRetryItem(item, DownloadMediaType.AUDIO_ONLY) },
                    onRemoveBookmark = { onToggleBookmark(item.id) }
                )
            }
        }

        // Scheduled Overnight Items
        if (scheduledItems.isNotEmpty()) {
            item {
                Text(
                    text = "Scheduled Overnight (${scheduledItems.size})",
                    style = MaterialTheme.typography.titleLarge
                )
            }
            items(scheduledItems, key = { "sched_${it.id}" }) { item ->
                QueueItemCard(
                    item = item,
                    onDownloadVideo = { onStartOrRetryItem(item, DownloadMediaType.VIDEO) },
                    onDownloadAudio = { onStartOrRetryItem(item, DownloadMediaType.AUDIO_ONLY) },
                    onRemoveBookmark = { onToggleBookmark(item.id) }
                )
            }
        }

        // Bookmarked for Download
        item {
            Text(
                text = "Bookmarked for Download (${bookmarkedItems.size})",
                style = MaterialTheme.typography.titleLarge
            )
        }
        if (bookmarkedItems.isEmpty()) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, extendedColors.subtleBorder, MaterialTheme.shapes.medium)
                ) {
                    Text(
                        text = "Tap the Bookmark icon on any video in the Watch tab to stage clips here for batch or overnight download.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = extendedColors.mutedText,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(bookmarkedItems, key = { "bm_${it.id}" }) { item ->
                QueueItemCard(
                    item = item,
                    onDownloadVideo = { onStartOrRetryItem(item, DownloadMediaType.VIDEO) },
                    onDownloadAudio = { onStartOrRetryItem(item, DownloadMediaType.AUDIO_ONLY) },
                    onRemoveBookmark = { onToggleBookmark(item.id) }
                )
            }
        }

        // Failed / Paused
        if (failedItems.isNotEmpty()) {
            item {
                Text(
                    text = "Needs Attention (${failedItems.size})",
                    style = MaterialTheme.typography.titleLarge
                )
            }
            items(failedItems, key = { "fail_${it.id}" }) { item ->
                QueueItemCard(
                    item = item,
                    onDownloadVideo = { onStartOrRetryItem(item, DownloadMediaType.VIDEO) },
                    onDownloadAudio = { onStartOrRetryItem(item, DownloadMediaType.AUDIO_ONLY) },
                    onRemoveBookmark = { onToggleBookmark(item.id) }
                )
            }
        }

        item { Spacer(Modifier.height(72.dp)) }
    }
}

@Composable
private fun QueueItemCard(
    item: MediaItemEntity,
    onDownloadVideo: () -> Unit,
    onDownloadAudio: () -> Unit,
    onRemoveBookmark: () -> Unit
) {
    val extendedColors = LocalExtendedColors.current

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, extendedColors.subtleBorder, MaterialTheme.shapes.medium)
            .testTag("queue_item_${item.id}"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(3.dp))
                    val statusLine = when (item.downloadStatus) {
                        DownloadStatus.DOWNLOADING -> "Downloading ${item.downloadProgress}% • ${formatBytes(item.downloadedBytes)} / ${formatBytes(item.totalBytes)}"
                        DownloadStatus.QUEUED -> "Waiting in batch queue (${item.downloadType.name})"
                        DownloadStatus.SCHEDULED -> "Scheduled • ${formatScheduledTimestamp(item.scheduledTimeMillis)}"
                        DownloadStatus.FAILED -> item.errorMessage ?: "Download failed"
                        DownloadStatus.PAUSED -> "Paused"
                        else -> "Bookmarked • ${item.channelName}"
                    }
                    Text(
                        text = statusLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = when (item.downloadStatus) {
                            DownloadStatus.FAILED -> MaterialTheme.colorScheme.error
                            DownloadStatus.SCHEDULED -> extendedColors.scheduledAmber
                            DownloadStatus.DOWNLOADING -> MaterialTheme.colorScheme.primary
                            else -> extendedColors.mutedText
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (item.downloadStatus != DownloadStatus.DOWNLOADING) {
                    Row {
                        IconButton(
                            onClick = onDownloadVideo,
                            modifier = Modifier.testTag("queue_start_video_${item.id}")
                        ) {
                            Icon(
                                imageVector = if (item.downloadStatus == DownloadStatus.FAILED) Icons.Rounded.Refresh else Icons.Rounded.Download,
                                contentDescription = "Download video"
                            )
                        }
                        IconButton(
                            onClick = onDownloadAudio,
                            modifier = Modifier.testTag("queue_start_audio_${item.id}")
                        ) {
                            Icon(Icons.Rounded.Headphones, contentDescription = "Download audio")
                        }
                        if (item.isBookmarkedForDownload) {
                            IconButton(
                                onClick = onRemoveBookmark,
                                modifier = Modifier.testTag("queue_unbookmark_${item.id}")
                            ) {
                                Icon(Icons.Rounded.BookmarkRemove, contentDescription = "Remove bookmark")
                            }
                        }
                    }
                }
            }

            if (item.downloadStatus == DownloadStatus.DOWNLOADING) {
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { (item.downloadProgress / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
