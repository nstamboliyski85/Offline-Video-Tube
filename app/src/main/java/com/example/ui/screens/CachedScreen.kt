package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Cached
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueuePlayNext
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.horizontalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.media.CacheJobState
import com.example.data.media.formatSavedLocationSummary
import com.example.data.model.MediaItemEntity
import com.example.data.model.YouTubeFeedClip
import com.example.ui.CachedClipUiItem
import com.example.ui.theme.LocalExtendedColors
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.PushPin
import com.example.data.media.RetryQueueEntry
import com.example.data.media.StorageHeavyItem
import com.example.data.media.StorageUsageBreakdown
import com.example.data.media.isValidLocalMediaFile
import com.example.ui.components.StorageGaugeDashboard
import com.example.ui.util.formatBytes
import com.example.ui.util.formatDurationSeconds
import java.io.File

@Composable
fun CachedScreen(
    cachedClips: List<CachedClipUiItem>,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    onWatchClip: (YouTubeFeedClip) -> Unit,
    onPlayOffline: (MediaItemEntity, Boolean) -> Unit,
    onDownloadFromCache: (YouTubeFeedClip) -> Unit,
    onExtractAudioFromClip: (YouTubeFeedClip) -> Unit,
    onRemoveFromCache: (YouTubeFeedClip) -> Unit,
    onClearAllCache: () -> Unit,
    onCacheClip: (YouTubeFeedClip) -> Unit,
    onCancelCacheJob: (String) -> Unit,
    onCancelAllCacheJobs: () -> Unit,
    onShareOffline: (MediaItemEntity, Boolean) -> Unit,
    onExportVideoToMovies: (MediaItemEntity) -> Unit,
    onPlayNext: (MediaItemEntity) -> Unit = {},
    onAddToQueue: (MediaItemEntity) -> Unit = {},
    storageUsageBreakdown: StorageUsageBreakdown = StorageUsageBreakdown(),
    onTogglePin: (YouTubeFeedClip) -> Unit = {},
    onCleanOfflineDuplicates: () -> Unit = {},
    onRepeatDownload: (YouTubeFeedClip) -> Unit = {},
    onOpenCacheInfo: (String?) -> Unit = {},
    onHeavyItemClick: (StorageHeavyItem) -> Unit = {},
    smartStoragePolicyEnabled: Boolean = true,
    onAudioOnlyFallback: (YouTubeFeedClip) -> Unit = {},
    onAddToPlaylist: (YouTubeFeedClip) -> Unit = {},
    retryQueueEntries: List<RetryQueueEntry> = emptyList(),
    retryAutoResumeEnabled: Boolean = true,
    onToggleRetryAutoResume: (Boolean) -> Unit = {},
    onRetryAllQueued: () -> Unit = {},
    onRetryQueuedEntry: (String) -> Unit = {},
    onRemoveQueuedRetry: (String) -> Unit = {},
    onClearRetryQueue: () -> Unit = {},
    ytMusicProposals: Map<String, YouTubeFeedClip> = emptyMap(),
    onFindYtMusicForClip: (YouTubeFeedClip) -> Unit = {},
    onCacheYtMusicProposal: (String, YouTubeFeedClip) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val extendedColors = LocalExtendedColors.current
    var showClearConfirm by remember { mutableStateOf(false) }

    val filteredClips = remember(cachedClips, searchQuery) {
        val q = searchQuery.trim()
        if (q.isBlank()) cachedClips
        else cachedClips.filter { item ->
            item.clip.title.contains(q, ignoreCase = true) ||
                item.clip.channelName.contains(q, ignoreCase = true) ||
                item.clip.platformName.contains(q, ignoreCase = true)
        }
    }

    val totalCachedBytes = remember(cachedClips) {
        cachedClips.sumOf { it.cacheStatus.cachedBytes }
    }
    val downloadedCount = remember(cachedClips) {
        cachedClips.count { it.savedEntity?.isOfflineVideoAvailable == true }
    }
    val readyCount = remember(cachedClips) {
        cachedClips.count { it.cacheStatus.isFullyCached && it.savedEntity?.isOfflineVideoAvailable != true }
    }
    val pinnedCount = remember(cachedClips) {
        cachedClips.count { it.isPinned }
    }
    val activeJobsCount = remember(cachedClips) {
        cachedClips.count { it.cacheJob?.isActive == true }
    }

    var selectedTab by remember { mutableIntStateOf(0) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("cached_screen")
    ) {
        TabRow(
            selectedTabIndex = selectedTab,
            containerColor = Color.Transparent
        ) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text("Clips & Progress (${cachedClips.size})") },
                modifier = Modifier.testTag("cached_tab_clips")
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text("Storage Dashboard") },
                modifier = Modifier.testTag("cached_tab_storage")
            )
        }

        if (selectedTab == 1) {
            // Storage Gauge & Breakdown Dashboard Tab Content
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp)
            ) {
                StorageGaugeDashboard(
                    breakdown = storageUsageBreakdown,
                    cachedClipsCount = cachedClips.size,
                    downloadedCount = downloadedCount,
                    pinnedCount = pinnedCount,
                    activeJobsCount = activeJobsCount,
                    onCancelAllCacheJobs = onCancelAllCacheJobs,
                    onRequestClearCache = { showClearConfirm = true },
                    onCleanOfflineDuplicates = onCleanOfflineDuplicates,
                    onOpenCacheInfo = { onOpenCacheInfo(null) },
                    onHeavyItemClick = onHeavyItemClick,
                    smartStoragePolicyEnabled = smartStoragePolicyEnabled
                )
            }
        } else {
            // Clips & Progress Tab Content
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text("Search cached clips by title or channel...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { onSearchChange("") },
                            modifier = Modifier.testTag("clear_cached_search_button")
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = extendedColors.subtleBorder
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag("cached_search_input")
            )

            if (retryQueueEntries.isNotEmpty()) {
                RetryQueueBanner(
                    entries = retryQueueEntries,
                    autoResumeEnabled = retryAutoResumeEnabled,
                    onToggleAutoResume = onToggleRetryAutoResume,
                    onRetryAll = onRetryAllQueued,
                    onRetrySingle = onRetryQueuedEntry,
                    onAudioOnlyFallback = { entry -> onAudioOnlyFallback(entry.toFeedClip()) },
                    onRemoveSingle = onRemoveQueuedRetry,
                    onClearAll = onClearRetryQueue,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }

            if (filteredClips.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Rounded.Cached,
                            contentDescription = null,
                            tint = extendedColors.mutedText,
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = if (cachedClips.isEmpty()) "No cached clips yet" else "No matching cached clips",
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (cachedClips.isEmpty()) {
                                "Watch any clip in the Watch tab to cache it locally, then download it offline directly from cache here."
                            } else {
                                "Try clearing or changing your search filter."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = extendedColors.mutedText,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("cached_clips_list"),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(filteredClips, key = { it.clip.id }) { item ->
                        CachedClipCard(
                            item = item,
                            onWatchClip = { onWatchClip(item.clip) },
                            onPlayOffline = { audioOnly ->
                                item.savedEntity?.let { onPlayOffline(it, audioOnly) }
                            },
                            onDownloadFromCache = { onDownloadFromCache(item.clip) },
                            onExtractAudio = { onExtractAudioFromClip(item.clip) },
                            onRemoveFromCache = { onRemoveFromCache(item.clip) },
                            onRetryCache = { onCacheClip(item.clip) },
                            onCancelJob = { onCancelCacheJob(item.clip.id) },
                            onShareOffline = { audioOnly ->
                                item.savedEntity?.let { onShareOffline(it, audioOnly) }
                            },
                            onExportVideoToMovies = {
                                item.savedEntity?.let(onExportVideoToMovies)
                            },
                            onPlayNext = {
                                item.savedEntity?.let(onPlayNext)
                            },
                            onAddToQueue = {
                                item.savedEntity?.let(onAddToQueue)
                            },
                            onTogglePin = {
                                onTogglePin(item.clip)
                            },
                            onRepeatDownload = {
                                onRepeatDownload(item.clip)
                            },
                            onAudioOnlyFallback = {
                                onAudioOnlyFallback(item.clip)
                            },
                            onAddToPlaylist = {
                                onAddToPlaylist(item.clip)
                            },
                            onShowInfo = {
                                onOpenCacheInfo(item.clip.id)
                            },
                            ytMusicProposal = ytMusicProposals[item.clip.id],
                            onFindYtMusic = { onFindYtMusicForClip(item.clip) },
                            onCacheYtMusicProposal = { proposal -> onCacheYtMusicProposal(item.clip.id, proposal) }
                        )
                    }
                    item { Spacer(Modifier.height(72.dp)) }
                }
            }
        }

    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Clear Stream Cache?") },
            text = {
                Text(
                    "This frees temporary cached streams (${formatBytes(totalCachedBytes)}). Videos already downloaded to your Library remain safe offline."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onClearAllCache()
                        showClearConfirm = false
                    },
                    modifier = Modifier.testTag("confirm_clear_cache_button")
                ) {
                    Text("Clear Cache")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun CachedClipCard(
    item: CachedClipUiItem,
    onWatchClip: () -> Unit,
    onPlayOffline: (Boolean) -> Unit,
    onDownloadFromCache: () -> Unit,
    onExtractAudio: () -> Unit,
    onRemoveFromCache: () -> Unit,
    onRetryCache: () -> Unit,
    onCancelJob: () -> Unit,
    onShareOffline: (Boolean) -> Unit,
    onExportVideoToMovies: () -> Unit,
    onPlayNext: () -> Unit = {},
    onAddToQueue: () -> Unit = {},
    onTogglePin: () -> Unit = {},
    onRepeatDownload: () -> Unit = {},
    onAudioOnlyFallback: () -> Unit = {},
    onAddToPlaylist: () -> Unit = {},
    onShowInfo: () -> Unit = {},
    ytMusicProposal: YouTubeFeedClip? = null,
    onFindYtMusic: () -> Unit = {},
    onCacheYtMusicProposal: (YouTubeFeedClip) -> Unit = {}
) {
    val extendedColors = LocalExtendedColors.current
    var queueMenuExpanded by remember { mutableStateOf(false) }
    val clip = item.clip
    val saved = item.savedEntity
    val status = item.cacheStatus
    val job = item.cacheJob
    val isJobActive = job?.isActive == true
    val isJobFailed = job?.state == CacheJobState.FAILED
    val localVideoFile = remember(saved?.id, saved?.localVideoPath) {
        saved?.localVideoPath?.let(::File)
    }
    val durCheck = if (clip.id.startsWith("local_") || clip.id.startsWith("cut_")) 1L else clip.durationSeconds
    val isDownloadedFromCache = saved?.isOfflineVideoAvailable == true &&
        isValidLocalMediaFile(localVideoFile, expectedDurationSeconds = durCheck, isAudioOnly = false)
    val isDownloadedBroken = saved?.isOfflineVideoAvailable == true && !isDownloadedFromCache
    val isAudioAvailable = saved?.isOfflineAudioAvailable == true
    val canRepeatDownload = !clip.id.startsWith("local_") && !clip.id.startsWith("cut_")
    val effectivePercent = when {
        isJobActive -> job?.progressPercent ?: status.progressPercent
        status.isFullyCached -> 100
        else -> status.progressPercent
    }
    val effectiveBytes = maxOf(status.cachedBytes, job?.cachedBytes ?: 0L)

    val cardBorderColor = when {
        isDownloadedBroken || isJobFailed -> MaterialTheme.colorScheme.error
        isDownloadedFromCache -> extendedColors.offlineReady
        isJobActive -> extendedColors.scheduledAmber
        status.isFullyCached -> extendedColors.offlineReady.copy(alpha = 0.45f)
        else -> extendedColors.subtleBorder
    }
    val cardBackground = if (isDownloadedFromCache) {
        extendedColors.offlineReady.copy(alpha = 0.08f)
    } else {
        MaterialTheme.colorScheme.surface
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (isDownloadedFromCache || isJobActive || isDownloadedBroken) 1.5.dp else 1.dp,
                color = cardBorderColor,
                shape = MaterialTheme.shapes.medium
            )
            .clickable {
                if (isDownloadedFromCache && saved != null) {
                    onPlayOffline(false)
                } else {
                    onWatchClip()
                }
            }
            .testTag("cached_clip_${clip.id}"),
        shape = MaterialTheme.shapes.medium,
        color = cardBackground
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .width(120.dp)
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    AsyncImage(
                        model = clip.thumbnailUrl,
                        contentDescription = clip.title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                    Surface(
                        color = when {
                            isDownloadedBroken || isJobFailed -> MaterialTheme.colorScheme.error
                            isDownloadedFromCache -> extendedColors.offlineReady
                            status.isFullyCached && !isJobActive -> extendedColors.offlineReady.copy(alpha = 0.92f)
                            else -> extendedColors.scheduledAmber.copy(alpha = 0.92f)
                        },
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "Cache status",
                                tint = MaterialTheme.colorScheme.surface,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = when {
                                    isDownloadedBroken -> "INCOMPLETE"
                                    isDownloadedFromCache -> "SAVED"
                                    isJobFailed -> "FAILED"
                                    isJobActive -> "$effectivePercent%"
                                    status.isFullyCached -> "100% CACHED"
                                    else -> "${status.progressPercent}%"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.surface
                            )
                        }
                    }
                    if (item.isPinned) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PushPin,
                                    contentDescription = "Pinned",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(10.dp)
                                )
                                Text(
                                    text = "PIN",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                    }
                    if (clip.durationSeconds > 0L) {
                        Surface(
                            color = MaterialTheme.colorScheme.background.copy(alpha = 0.8f),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(4.dp)
                        ) {
                            Text(
                                text = formatDurationSeconds(clip.durationSeconds),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = clip.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (isDownloadedFromCache) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (isDownloadedFromCache) extendedColors.offlineReady else MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = "${clip.channelName} • ${formatBytes(effectiveBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = extendedColors.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(6.dp))

                    val badgeColor = when {
                        isDownloadedBroken || isJobFailed -> MaterialTheme.colorScheme.error
                        (isDownloadedFromCache || status.isFullyCached) && !isJobActive -> extendedColors.offlineReady
                        else -> extendedColors.scheduledAmber
                    }
                    Surface(
                        onClick = onShowInfo,
                        shape = RoundedCornerShape(8.dp),
                        color = badgeColor.copy(alpha = 0.16f),
                        modifier = Modifier.testTag("cached_status_badge_${clip.id}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = badgeColor,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = when {
                                    job?.state == CacheJobState.QUEUED -> "QUEUED FOR BATCH CACHE"
                                    job?.state == CacheJobState.RESOLVING -> "RESOLVING STREAM..."
                                    job?.state == CacheJobState.CACHING -> "CACHING ${job.progressPercent}%"
                                    job?.state == CacheJobState.EXPORTING -> "SAVING TO LOCAL STORAGE..."
                                    job?.state == CacheJobState.EXTRACTING_AUDIO -> "EXTRACTING AUDIO ${job.progressPercent}%"
                                    isDownloadedBroken -> "FILE INCOMPLETE — TAP REPEAT DOWNLOAD"
                                    isJobFailed -> job?.errorMessage ?: "CACHE FAILED"
                                    isDownloadedFromCache -> "DOWNLOADED FROM CACHE"
                                    status.isFullyCached -> "FULLY CACHED • READY TO SAVE"
                                    else -> "CACHING ${status.progressPercent}%"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = badgeColor,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    val storageDesc = when {
                        isDownloadedFromCache -> {
                            val label = saved?.savedLocationLabel?.takeIf { it.isNotBlank() }
                                ?: "Device folder (${if (isAudioAvailable) "Audio" else "Video"})"
                            "Saved in device folder: $label"
                        }
                        status.isFullyCached -> "Fully cached on device (stream cache only)"
                        isJobActive -> when (job?.state) {
                            CacheJobState.QUEUED -> "Queued for batch cache..."
                            CacheJobState.RESOLVING -> "Resolving stream url..."
                            CacheJobState.CACHING -> "Caching stream data (${job.progressPercent}%)..."
                            CacheJobState.EXPORTING -> "Saving to device storage folder..."
                            CacheJobState.EXTRACTING_AUDIO -> "Extracting MP3 audio..."
                            else -> "Caching in progress..."
                        }
                        isJobFailed -> "Download failed — tap diagnostics for info"
                        else -> "Not yet cached or saved on device"
                    }

                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = storageDesc,
                        style = MaterialTheme.typography.labelSmall,
                        color = extendedColors.mutedText,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("cached_storage_desc_${clip.id}")
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onTogglePin,
                        modifier = Modifier.testTag("cached_pin_${clip.id}")
                    ) {
                        Icon(
                            imageVector = if (item.isPinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin,
                            contentDescription = if (item.isPinned) "Unpin stream" else "Pin stream (keep forever)",
                            tint = if (item.isPinned) MaterialTheme.colorScheme.primary else extendedColors.mutedText
                        )
                    }
                    IconButton(
                        onClick = onRemoveFromCache,
                        modifier = Modifier.testTag("cached_remove_${clip.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Remove from cache",
                            tint = extendedColors.mutedText
                        )
                    }
                }
            }

            if (isJobActive || (status.isPartiallyCached && !isDownloadedFromCache)) {
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { (effectivePercent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                )
            }

            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when {
                    isJobActive -> {
                        OutlinedButton(
                            onClick = onCancelJob,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("cached_cancel_${clip.id}")
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Cancel (${effectivePercent}%)")
                        }
                    }
                    isDownloadedBroken -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = onRepeatDownload,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("cached_repeat_download_${clip.id}")
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Repeat")
                            }
                            if (canRepeatDownload) {
                                FilledTonalButton(
                                    onClick = onAudioOnlyFallback,
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("cached_audio_fallback_${clip.id}")
                                ) {
                                    Icon(Icons.Rounded.Headphones, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Audio Only")
                                }
                            }
                            OutlinedButton(
                                onClick = onWatchClip,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("cached_resume_watch_${clip.id}")
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Watch")
                            }
                        }
                    }
                    isDownloadedFromCache -> {
                        Button(
                            onClick = { onPlayOffline(false) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = extendedColors.offlineReady,
                                contentColor = MaterialTheme.colorScheme.surface
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("cached_watch_offline_${clip.id}")
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Watch Offline")
                        }
                        FilledTonalButton(
                            onClick = {
                                if (isAudioAvailable) onPlayOffline(true) else onExtractAudio()
                            },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("cached_audio_${clip.id}")
                        ) {
                            Icon(
                                imageVector = if (isAudioAvailable) Icons.Rounded.Headphones else Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (isAudioAvailable) "Audio" else "MP3")
                        }
                        IconButton(
                            onClick = onAddToPlaylist,
                            modifier = Modifier.testTag("cached_add_playlist_${clip.id}")
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.PlaylistAdd,
                                contentDescription = "Add to playlist",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(
                            onClick = { onShareOffline(false) },
                            modifier = Modifier.testTag("cached_share_${clip.id}")
                        ) {
                            Icon(
                                Icons.Rounded.Share,
                                contentDescription = "Share offline video",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        Box {
                            IconButton(
                                onClick = { queueMenuExpanded = true },
                                modifier = Modifier.testTag("cached_queue_menu_${clip.id}")
                            ) {
                                Icon(
                                    Icons.Rounded.MoreVert,
                                    contentDescription = "Queue & Export options",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            DropdownMenu(
                                expanded = queueMenuExpanded,
                                onDismissRequest = { queueMenuExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Play Next") },
                                    leadingIcon = { Icon(Icons.Rounded.QueuePlayNext, null) },
                                    onClick = {
                                        queueMenuExpanded = false
                                        onPlayNext()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Add to Queue") },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, null) },
                                    onClick = {
                                        queueMenuExpanded = false
                                        onAddToQueue()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Save to Movies Folder") },
                                    leadingIcon = { Icon(Icons.Rounded.FileDownload, null) },
                                    onClick = {
                                        queueMenuExpanded = false
                                        onExportVideoToMovies()
                                    }
                                )
                                if (canRepeatDownload) {
                                    DropdownMenuItem(
                                        text = { Text("Repeat Download") },
                                        leadingIcon = { Icon(Icons.Rounded.Refresh, null) },
                                        modifier = Modifier.testTag("cached_menu_repeat_download_${clip.id}"),
                                        onClick = {
                                            queueMenuExpanded = false
                                            onRepeatDownload()
                                        }
                                    )
                                }
                            }
                        }
                    }
                    status.isFullyCached -> {
                        Button(
                            onClick = onDownloadFromCache,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("cached_download_${clip.id}")
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save from Cache")
                        }
                        if (canRepeatDownload) {
                            IconButton(
                                onClick = onRepeatDownload,
                                modifier = Modifier.testTag("cached_repeat_download_${clip.id}")
                            ) {
                                Icon(
                                    Icons.Rounded.Refresh,
                                    contentDescription = "Repeat download cleanly",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        FilledTonalButton(
                            onClick = onExtractAudio,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("cached_audio_${clip.id}")
                        ) {
                            Icon(Icons.Rounded.Headphones, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("MP3")
                        }
                    }
                    else -> {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (isJobFailed && canRepeatDownload && ytMusicProposal != null) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = extendedColors.audioIndigo.copy(alpha = 0.1f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .border(1.dp, extendedColors.audioIndigo.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Headphones,
                                            contentDescription = null,
                                            tint = extendedColors.audioIndigo,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "YT Music alternative",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = extendedColors.audioIndigo,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = "${ytMusicProposal.title} • ${ytMusicProposal.channelName}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        FilledTonalButton(
                                            onClick = { onCacheYtMusicProposal(ytMusicProposal) },
                                            modifier = Modifier
                                                .height(48.dp)
                                                .testTag("cached_cache_ytm_proposal_${clip.id}")
                                        ) {
                                            Text("Cache Audio")
                                        }
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Button(
                                    onClick = onRetryCache,
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("cached_retry_${clip.id}")
                                ) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (isJobFailed) "Retry" else "Cache Now")
                                }
                                if (isJobFailed && canRepeatDownload) {
                                    FilledTonalButton(
                                        onClick = onAudioOnlyFallback,
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("cached_audio_fallback_${clip.id}")
                                    ) {
                                        Icon(Icons.Rounded.Headphones, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Audio Only")
                                    }
                                    OutlinedButton(
                                        onClick = onFindYtMusic,
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("cached_find_ytm_${clip.id}")
                                    ) {
                                        Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Find YT Music")
                                    }
                                }
                                OutlinedButton(
                                    onClick = onWatchClip,
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("cached_resume_watch_${clip.id}")
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Watch")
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
private fun RetryQueueBanner(
    entries: List<RetryQueueEntry>,
    autoResumeEnabled: Boolean,
    onToggleAutoResume: (Boolean) -> Unit,
    onRetryAll: () -> Unit,
    onRetrySingle: (String) -> Unit,
    onAudioOnlyFallback: (RetryQueueEntry) -> Unit,
    onRemoveSingle: (String) -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    val extendedColors = LocalExtendedColors.current
    var expanded by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
        modifier = modifier
            .fillMaxWidth()
            .border(
                1.dp,
                MaterialTheme.colorScheme.primary.copy(alpha = 0.3f),
                RoundedCornerShape(14.dp)
            )
            .testTag("retry_queue_banner")
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Wifi,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Column {
                        Text(
                            text = "Retry Queue (${entries.size})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (autoResumeEnabled) {
                                "Auto-resumes when network improves or switches"
                            } else {
                                "Auto-resume paused — tap Retry All anytime"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = extendedColors.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                TextButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.testTag("retry_queue_expand_btn")
                ) {
                    Text(if (expanded) "Hide" else "View")
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onRetryAll,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("retry_queue_retry_all_btn")
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Retry All")
                }
                FilterChip(
                    selected = autoResumeEnabled,
                    onClick = { onToggleAutoResume(!autoResumeEnabled) },
                    leadingIcon = {
                        Icon(Icons.Rounded.Wifi, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = { Text(if (autoResumeEnabled) "Auto On" else "Auto Off") },
                    modifier = Modifier.testTag("retry_queue_auto_toggle")
                )
                TextButton(
                    onClick = onClearAll,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("retry_queue_clear_btn")
                ) {
                    Text("Clear")
                }
            }

            if (expanded) {
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    entries.forEach { entry ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.title,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "Attempts: ${entry.retryCount}${if (entry.preferAudioOnly) " • Audio-only" else ""} • ${entry.lastError}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = extendedColors.mutedText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = { onAudioOnlyFallback(entry) },
                                    modifier = Modifier.testTag("retry_entry_audio_${entry.clipId}")
                                ) {
                                    Icon(
                                        Icons.Rounded.Headphones,
                                        contentDescription = "Try audio-only fallback",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                                IconButton(
                                    onClick = { onRetrySingle(entry.clipId) },
                                    modifier = Modifier.testTag("retry_entry_run_${entry.clipId}")
                                ) {
                                    Icon(
                                        Icons.Rounded.Refresh,
                                        contentDescription = "Retry clip",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                                IconButton(
                                    onClick = { onRemoveSingle(entry.clipId) },
                                    modifier = Modifier.testTag("retry_entry_remove_${entry.clipId}")
                                ) {
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = "Remove from retry queue",
                                        tint = extendedColors.mutedText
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

