package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Cached
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.media.StorageHeavyItem
import com.example.data.media.StorageItemCategory
import com.example.data.media.StorageUsageBreakdown
import com.example.ui.theme.LocalExtendedColors
import com.example.ui.util.formatBytes
import java.util.Locale

@Composable
fun StorageGaugeDashboard(
    breakdown: StorageUsageBreakdown,
    cachedClipsCount: Int,
    downloadedCount: Int,
    pinnedCount: Int,
    activeJobsCount: Int,
    onCancelAllCacheJobs: () -> Unit,
    onRequestClearCache: () -> Unit,
    onCleanOfflineDuplicates: () -> Unit,
    onOpenCacheInfo: () -> Unit,
    onHeavyItemClick: (StorageHeavyItem) -> Unit,
    smartStoragePolicyEnabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val extendedColors = LocalExtendedColors.current
    val videoColor = MaterialTheme.colorScheme.primary
    val audioColor = extendedColors.audioIndigo
    val cacheColor = extendedColors.scheduledAmber
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val errorColor = MaterialTheme.colorScheme.error

    val animVideosFrac by animateFloatAsState(
        targetValue = breakdown.videosFractionOfApp,
        animationSpec = tween(durationMillis = 600, easing = FastOutSlowInEasing),
        label = "gauge_videos"
    )
    val animAudioFrac by animateFloatAsState(
        targetValue = breakdown.audioFractionOfApp,
        animationSpec = tween(durationMillis = 600, easing = FastOutSlowInEasing),
        label = "gauge_audio"
    )
    val animCacheFrac by animateFloatAsState(
        targetValue = breakdown.cacheFractionOfApp,
        animationSpec = tween(durationMillis = 600, easing = FastOutSlowInEasing),
        label = "gauge_cache"
    )
    val animCacheCapFrac by animateFloatAsState(
        targetValue = breakdown.cacheUsageFraction,
        animationSpec = tween(durationMillis = 600, easing = FastOutSlowInEasing),
        label = "gauge_cache_cap"
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Hero Circular Storage & Cache Cap Gauge Card
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, extendedColors.subtleBorder, MaterialTheme.shapes.large)
                .testTag("storage_gauge_card"),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f),
                                MaterialTheme.colorScheme.surface
                            )
                        )
                    )
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(38.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Storage,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Device Storage Gauge",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${breakdown.offlineVideosCount + breakdown.offlineAudioCount} offline files • $cachedClipsCount cached ($pinnedCount pinned)",
                                style = MaterialTheme.typography.bodySmall,
                                color = extendedColors.mutedText
                            )
                        }
                    }
                    IconButton(
                        onClick = onOpenCacheInfo,
                        modifier = Modifier.testTag("cached_info_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = "Cache and download diagnostics",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                // Dual-Ring 240-degree Radial Gauge
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier.size(212.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(modifier = Modifier.size(212.dp)) {
                            val outerStroke = 18.dp.toPx()
                            val innerStroke = 7.dp.toPx()
                            val outerInset = outerStroke / 2f + 4.dp.toPx()
                            val outerArcSize = Size(
                                width = size.width - outerInset * 2f,
                                height = size.height - outerInset * 2f
                            )
                            val outerTopLeft = Offset(outerInset, outerInset)

                            val innerInset = outerInset + outerStroke / 2f + 12.dp.toPx()
                            val innerArcSize = Size(
                                width = size.width - innerInset * 2f,
                                height = size.height - innerInset * 2f
                            )
                            val innerTopLeft = Offset(innerInset, innerInset)

                            val startAngle = 150f
                            val totalSweep = 240f

                            // Outer background track
                            drawArc(
                                color = trackColor,
                                startAngle = startAngle,
                                sweepAngle = totalSweep,
                                useCenter = false,
                                topLeft = outerTopLeft,
                                size = outerArcSize,
                                style = Stroke(width = outerStroke, cap = StrokeCap.Round)
                            )

                            // Outer breakdown segments (Videos, Audio, Cache)
                            val segments = listOf(
                                animVideosFrac to videoColor,
                                animAudioFrac to audioColor,
                                animCacheFrac to cacheColor
                            ).filter { it.first > 0.002f }

                            if (segments.isNotEmpty()) {
                                val gapDegrees = if (segments.size > 1) 4f else 0f
                                val usableSweep = (totalSweep - gapDegrees * (segments.size - 1)).coerceAtLeast(1f)
                                var currentAngle = startAngle
                                segments.forEach { (fraction, segColor) ->
                                    val segSweep = (usableSweep * fraction).coerceAtLeast(3f)
                                    drawArc(
                                        color = segColor,
                                        startAngle = currentAngle,
                                        sweepAngle = segSweep,
                                        useCenter = false,
                                        topLeft = outerTopLeft,
                                        size = outerArcSize,
                                        style = Stroke(width = outerStroke, cap = StrokeCap.Round)
                                    )
                                    currentAngle += segSweep + gapDegrees
                                }
                            }

                            // Inner track (Cache cap usage)
                            drawArc(
                                color = trackColor.copy(alpha = 0.65f),
                                startAngle = startAngle,
                                sweepAngle = totalSweep,
                                useCenter = false,
                                topLeft = innerTopLeft,
                                size = innerArcSize,
                                style = Stroke(width = innerStroke, cap = StrokeCap.Round)
                            )

                            if (animCacheCapFrac > 0.002f) {
                                val capColor = if (animCacheCapFrac > 0.9f) errorColor else cacheColor
                                drawArc(
                                    color = capColor,
                                    startAngle = startAngle,
                                    sweepAngle = (totalSweep * animCacheCapFrac).coerceAtLeast(4f),
                                    useCenter = false,
                                    topLeft = innerTopLeft,
                                    size = innerArcSize,
                                    style = Stroke(width = innerStroke, cap = StrokeCap.Round)
                                )
                            }
                        }

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(horizontal = 24.dp)
                        ) {
                            Text(
                                text = "MEDIA & CACHE",
                                style = MaterialTheme.typography.labelSmall,
                                color = extendedColors.mutedText,
                                fontWeight = FontWeight.Medium
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = formatBytes(breakdown.totalUsedBytes),
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(Modifier.height(4.dp))
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                            ) {
                                val capText = if (breakdown.isCacheUnlimited) {
                                    "Unlimited cap"
                                } else {
                                    "Cache ${(breakdown.cacheUsageFraction * 100).toInt()}% of ${breakdown.maxCacheSizeGb} GB"
                                }
                                Text(
                                    text = capText,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (breakdown.cacheUsageFraction > 0.9f) {
                                        errorColor
                                    } else {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    },
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                }

                // Legend pills under the gauge
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    GaugeLegendDot(
                        label = "Videos",
                        percent = (breakdown.videosFractionOfApp * 100).toInt(),
                        color = videoColor
                    )
                    GaugeLegendDot(
                        label = "Audio",
                        percent = (breakdown.audioFractionOfApp * 100).toInt(),
                        color = audioColor
                    )
                    GaugeLegendDot(
                        label = "Cache",
                        percent = (breakdown.cacheFractionOfApp * 100).toInt(),
                        color = cacheColor
                    )
                }

                // Device Total Storage Context Strip
                if (breakdown.deviceTotalBytes > 0L) {
                    HorizontalDivider(color = extendedColors.subtleBorder)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("device_storage_bar_section"),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Device Internal Storage",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${formatBytes(breakdown.deviceAvailableBytes)} free of ${formatBytes(breakdown.deviceTotalBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = extendedColors.offlineReady
                            )
                        }
                        DeviceStorageProportionBar(
                            appShare = breakdown.appShareOfDevice,
                            otherShare = breakdown.otherAppsShareOfDevice,
                            appColor = videoColor,
                            otherColor = MaterialTheme.colorScheme.outlineVariant,
                            freeColor = trackColor
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            val appPct = String.format(Locale.US, "%.1f%%", breakdown.appShareOfDevice * 100f)
                            Text(
                                text = "This app: ${formatBytes(breakdown.totalUsedBytes)} ($appPct)",
                                style = MaterialTheme.typography.labelSmall,
                                color = extendedColors.mutedText
                            )
                            Text(
                                text = "Other apps: ${formatBytes((breakdown.deviceUsedBytes - breakdown.totalUsedBytes).coerceAtLeast(0L))}",
                                style = MaterialTheme.typography.labelSmall,
                                color = extendedColors.mutedText
                            )
                        }
                    }
                }
            }
        }

        // 2. Category Breakdown Card
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, extendedColors.subtleBorder, MaterialTheme.shapes.large)
                .testTag("storage_breakdown_card"),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Space Breakdown",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = formatBytes(breakdown.totalUsedBytes),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                // Stacked proportion bar
                StackedMediaProportionBar(
                    videosFraction = animVideosFrac,
                    audioFraction = animAudioFrac,
                    cacheFraction = animCacheFrac,
                    videoColor = videoColor,
                    audioColor = audioColor,
                    cacheColor = cacheColor,
                    emptyTrackColor = trackColor
                )

                StorageCategoryRow(
                    icon = Icons.Rounded.VideoLibrary,
                    title = "Offline Videos",
                    subtitle = "${breakdown.offlineVideosCount} file${if (breakdown.offlineVideosCount == 1) "" else "s"} • ${(breakdown.videosFractionOfApp * 100).toInt()}% of app space",
                    bytes = breakdown.offlineVideosBytes,
                    accentColor = videoColor,
                    testTag = "storage_row_videos"
                )

                StorageCategoryRow(
                    icon = Icons.Rounded.Headphones,
                    title = "Offline Audio & MP3s",
                    subtitle = "${breakdown.offlineAudioCount} track${if (breakdown.offlineAudioCount == 1) "" else "s"} • ${(breakdown.audioFractionOfApp * 100).toInt()}% of app space",
                    bytes = breakdown.offlineAudioBytes,
                    accentColor = audioColor,
                    testTag = "storage_row_audio"
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    StorageCategoryRow(
                        icon = Icons.Rounded.Cached,
                        title = "Stream Cache (Temporary)",
                        subtitle = "${breakdown.cachedClipsCount} clip${if (breakdown.cachedClipsCount == 1) "" else "s"} • ${breakdown.pinnedCacheCount} pinned (${formatBytes(breakdown.pinnedCacheBytes)})",
                        bytes = breakdown.cacheBytes,
                        accentColor = cacheColor,
                        testTag = "storage_row_cache"
                    )

                    if (!breakdown.isCacheUnlimited) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            LinearProgressIndicator(
                                progress = { animCacheCapFrac },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                                color = if (animCacheCapFrac > 0.9f) errorColor else cacheColor,
                                trackColor = trackColor
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Cache limit usage (${formatBytes(breakdown.unpinnedCacheBytes)} cleanable)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = extendedColors.mutedText
                                )
                                Text(
                                    text = "${formatBytes(breakdown.cacheBytes)} / ${breakdown.maxCacheSizeGb} GB",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (animCacheCapFrac > 0.9f) errorColor else extendedColors.offlineReady
                                )
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = when {
                            !smartStoragePolicyEnabled -> MaterialTheme.colorScheme.surfaceContainerLow
                            breakdown.isOverSmartCapacityThreshold -> errorColor.copy(alpha = 0.12f)
                            else -> extendedColors.offlineReady.copy(alpha = 0.10f)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("storage_smart_policy_badge")
                    ) {
                        Text(
                            text = when {
                                !smartStoragePolicyEnabled ->
                                    "Smart Storage Policy: Off (enable in Settings)"
                                breakdown.isOverSmartCapacityThreshold ->
                                    "Smart Policy Active (>85% capacity): Auto-cleaning >30d cache & offline duplicates"
                                else ->
                                    "Smart Policy Active: Auto-cleans offline copies & >30d cache above 85% capacity"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = when {
                                !smartStoragePolicyEnabled -> extendedColors.mutedText
                                breakdown.isOverSmartCapacityThreshold -> errorColor
                                else -> extendedColors.offlineReady
                            },
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                        )
                    }
                }

                // Cleanup Controls
                if (activeJobsCount > 0 || cachedClipsCount > 0 || downloadedCount > 0) {
                    HorizontalDivider(color = extendedColors.subtleBorder)
                    if (activeJobsCount > 0 || cachedClipsCount > 0) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (activeJobsCount > 0) {
                                OutlinedButton(
                                    onClick = onCancelAllCacheJobs,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("cancel_active_cache_button")
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Stop Active ($activeJobsCount)")
                                }
                            }
                            if (cachedClipsCount > 0) {
                                OutlinedButton(
                                    onClick = onRequestClearCache,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("clear_cache_button")
                                ) {
                                    Icon(
                                        Icons.Rounded.DeleteSweep,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Clear Cache")
                                }
                            }
                        }
                    }

                    if (downloadedCount > 0) {
                        OutlinedButton(
                            onClick = onCleanOfflineDuplicates,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("clean_offline_duplicates_button")
                        ) {
                            Icon(
                                Icons.Rounded.CleaningServices,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Clean $downloadedCount Saved Clip${if (downloadedCount == 1) "" else "s"} from Cache")
                        }
                    }
                }
            }
        }

        // 3. Top Space Consumers Card
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, extendedColors.subtleBorder, MaterialTheme.shapes.large)
                .testTag("storage_largest_items_card"),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Largest Stored Files",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                if (breakdown.topLargestItems.isEmpty()) {
                    Text(
                        text = "No cached streams or offline videos yet. Watch or save clips to see which files occupy the most storage.",
                        style = MaterialTheme.typography.bodySmall,
                        color = extendedColors.mutedText
                    )
                } else {
                    val maxItemBytes = breakdown.topLargestItems.maxOf { it.bytes }.coerceAtLeast(1L)
                    breakdown.topLargestItems.forEachIndexed { index, item ->
                        val catColor = when (item.category) {
                            StorageItemCategory.VIDEO -> videoColor
                            StorageItemCategory.AUDIO -> audioColor
                            StorageItemCategory.CACHE -> cacheColor
                        }
                        val barFraction = (item.bytes.toFloat() / maxItemBytes.toFloat()).coerceIn(0.06f, 1f)
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.medium)
                                .clickable { onHeavyItemClick(item) }
                                .testTag("storage_heavy_item_${index}")
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .clip(CircleShape)
                                                .background(catColor)
                                        )
                                        Text(
                                            text = item.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (item.isPinned) {
                                            Icon(
                                                imageVector = Icons.Rounded.PushPin,
                                                contentDescription = "Pinned",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = formatBytes(item.bytes),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = catColor
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = item.category.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = extendedColors.mutedText
                                    )
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(5.dp)
                                            .clip(RoundedCornerShape(3.dp))
                                            .background(trackColor)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(barFraction)
                                                .height(5.dp)
                                                .clip(RoundedCornerShape(3.dp))
                                                .background(catColor)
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

@Composable
private fun GaugeLegendDot(
    label: String,
    percent: Int,
    color: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = "$label $percent%",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun StackedMediaProportionBar(
    videosFraction: Float,
    audioFraction: Float,
    cacheFraction: Float,
    videoColor: Color,
    audioColor: Color,
    cacheColor: Color,
    emptyTrackColor: Color
) {
    val total = videosFraction + audioFraction + cacheFraction
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(12.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(emptyTrackColor)
    ) {
        if (total > 0.001f) {
            Row(modifier = Modifier.fillMaxWidth().height(12.dp)) {
                if (videosFraction > 0.001f) {
                    Box(
                        modifier = Modifier
                            .weight(videosFraction)
                            .height(12.dp)
                            .background(videoColor)
                    )
                }
                if (audioFraction > 0.001f) {
                    Box(
                        modifier = Modifier
                            .weight(audioFraction)
                            .height(12.dp)
                            .background(audioColor)
                    )
                }
                if (cacheFraction > 0.001f) {
                    Box(
                        modifier = Modifier
                            .weight(cacheFraction)
                            .height(12.dp)
                            .background(cacheColor)
                    )
                }
            }
        }
    }
}

@Composable
private fun DeviceStorageProportionBar(
    appShare: Float,
    otherShare: Float,
    appColor: Color,
    otherColor: Color,
    freeColor: Color
) {
    val clampedApp = appShare.coerceIn(0f, 1f)
    val clampedOther = otherShare.coerceIn(0f, (1f - clampedApp).coerceAtLeast(0f))
    val freeShare = (1f - clampedApp - clampedOther).coerceAtLeast(0f)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(10.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(freeColor)
    ) {
        if (clampedApp > 0f) {
            Box(
                modifier = Modifier
                    .weight(clampedApp.coerceAtLeast(0.015f))
                    .height(10.dp)
                    .background(appColor)
            )
        }
        if (clampedOther > 0f) {
            Box(
                modifier = Modifier
                    .weight(clampedOther)
                    .height(10.dp)
                    .background(otherColor)
            )
        }
        if (freeShare > 0f) {
            Box(
                modifier = Modifier
                    .weight(freeShare)
                    .height(10.dp)
                    .background(freeColor)
            )
        }
    }
}

@Composable
private fun StorageCategoryRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    bytes: Long,
    accentColor: Color,
    testTag: String
) {
    val extendedColors = LocalExtendedColors.current
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = accentColor.copy(alpha = 0.16f),
                modifier = Modifier.size(38.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = extendedColors.mutedText
                )
            }
            Text(
                text = formatBytes(bytes),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = accentColor
            )
        }
    }
}
