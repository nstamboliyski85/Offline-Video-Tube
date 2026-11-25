package com.example.ui.screens

import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.model.DownloadMediaType
import com.example.data.model.MediaItemEntity
import com.example.data.model.YouTubeFeedClip
import com.example.ui.WatchUiState
import com.example.ui.components.WatchPlayerCard
import com.example.ui.theme.LocalExtendedColors
import com.example.ui.util.formatDurationSeconds

private enum class WatchFeedTab {
    ALL,
    OPEN_ACCESS,
    WATCHED
}

@Composable
fun WatchScreen(
    watchState: WatchUiState,
    allMediaMap: Map<String, MediaItemEntity>,
    watchedClips: List<MediaItemEntity>,
    onSearchOrUrlChange: (String) -> Unit,
    onSubmitSearchOrUrl: () -> Unit,
    onClearSearch: () -> Unit,
    onRefreshFeeds: () -> Unit,
    onWatchClip: (YouTubeFeedClip) -> Unit,
    onWatchSavedEntity: (MediaItemEntity) -> Unit,
    onToggleBookmark: (YouTubeFeedClip) -> Unit,
    onDownloadClip: (YouTubeFeedClip, DownloadMediaType) -> Unit,
    onScheduleOvernight: (YouTubeFeedClip) -> Unit,
    onAddToPlaylist: (YouTubeFeedClip) -> Unit,
    onPlayOffline: (MediaItemEntity) -> Unit,
    onPlayOfflineAudio: (MediaItemEntity) -> Unit,
    onExtractOfflineAudio: (MediaItemEntity) -> Unit,
    onStreamCaptured: (String, String) -> Unit,
    onRequestResolveStream: (YouTubeFeedClip) -> Unit,
    onOpenYouTubeSignIn: () -> Unit,
    onImportLocalMedia: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val extendedColors = LocalExtendedColors.current
    val listState = rememberLazyListState()
    var selectedTab by remember { mutableStateOf(WatchFeedTab.ALL) }

    LaunchedEffect(watchState.activeSearchQuery, watchState.isSearchingYouTube) {
        if (watchState.activeSearchQuery.isNotBlank() || watchState.isSearchingYouTube) {
            selectedTab = WatchFeedTab.ALL
        }
    }

    LaunchedEffect(watchState.autoPlayRequestNonce) {
        if (watchState.autoPlayRequestNonce > 0L) {
            listState.animateScrollToItem(0)
        }
    }

    val query = watchState.searchOrUrlInput.trim()
    val hasActiveYouTubeSearch = watchState.activeSearchQuery.isNotBlank() || watchState.isSearchingYouTube
    val filteredOpenAccess = remember(watchState.openAccessClips, query) {
        if (query.isBlank() || query.startsWith("http")) watchState.openAccessClips
        else watchState.openAccessClips.filter {
            it.title.contains(query, true) || it.channelName.contains(query, true)
        }
    }
    val filteredFeeds = remember(watchState.feedClips, query) {
        if (query.isBlank() || query.startsWith("http")) watchState.feedClips
        else watchState.feedClips.filter {
            it.title.contains(query, true) || it.channelName.contains(query, true)
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .testTag("watch_screen_list"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // URL / Search Bar
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = watchState.searchOrUrlInput,
                    onValueChange = onSearchOrUrlChange,
                    placeholder = { Text("Search YouTube or paste any video link") },
                    leadingIcon = {
                        Icon(Icons.Rounded.Search, contentDescription = null)
                    },
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (watchState.searchOrUrlInput.isNotEmpty()) {
                                IconButton(
                                    onClick = onClearSearch,
                                    modifier = Modifier.testTag("clear_search_input_button")
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                                }
                            }
                            IconButton(
                                onClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    val clipData = clipboard.primaryClip
                                    val clipText = if (clipData != null && clipData.itemCount > 0) {
                                        clipData.getItemAt(0)?.text?.toString().orEmpty()
                                    } else {
                                        ""
                                    }
                                    if (clipText.isNotBlank()) {
                                        onSearchOrUrlChange(clipText)
                                        onSubmitSearchOrUrl()
                                    }
                                },
                                modifier = Modifier.testTag("paste_url_button")
                            ) {
                                Icon(Icons.Rounded.ContentPaste, contentDescription = "Paste link")
                            }
                            if (watchState.isResolvingUrl || watchState.isSearchingYouTube) {
                                CircularProgressIndicator(
                                    modifier = Modifier
                                        .padding(end = 12.dp)
                                        .size(20.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                IconButton(
                                    onClick = onSubmitSearchOrUrl,
                                    modifier = Modifier.testTag("submit_url_button")
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Search or load link")
                                }
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSubmitSearchOrUrl() }),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("watch_url_input")
                )
            }
        }

        // Active Video Player Card
        watchState.activeClip?.let { active ->
            item(key = "active_player_${active.id}") {
                val activeSaved = allMediaMap[active.id]
                WatchPlayerCard(
                    clip = active,
                    savedEntity = activeSaved,
                    onBookmarkToggle = { onToggleBookmark(active) },
                    onDownloadVideo = { onDownloadClip(active, DownloadMediaType.VIDEO) },
                    onDownloadAudio = {
                        when {
                            activeSaved?.isOfflineAudioAvailable == true -> onPlayOfflineAudio(activeSaved)
                            activeSaved?.isOfflineVideoAvailable == true -> onExtractOfflineAudio(activeSaved)
                            else -> onDownloadClip(active, DownloadMediaType.AUDIO_ONLY)
                        }
                    },
                    onScheduleOvernight = { onScheduleOvernight(active) },
                    onAddToPlaylist = { onAddToPlaylist(active) },
                    onPlayOffline = onPlayOffline,
                    onStreamCaptured = onStreamCaptured,
                    isResolvingStream = watchState.isResolvingActiveStream,
                    streamUserAgent = watchState.activeStreamUserAgent,
                    streamCookieHeader = watchState.activeStreamCookieHeader,
                    streamBlockReason = watchState.activeStreamBlockReason,
                    streamRequiresSignIn = watchState.activeStreamRequiresSignIn,
                    autoPlayNonce = watchState.autoPlayRequestNonce,
                    onRequestResolveStream = { onRequestResolveStream(active) },
                    onOpenYouTubeSignIn = onOpenYouTubeSignIn
                )
            }
        }

        // Quick Access Strip
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = selectedTab == WatchFeedTab.ALL,
                    onClick = { selectedTab = WatchFeedTab.ALL },
                    label = { Text("All Feeds") },
                    modifier = Modifier.testTag("watch_filter_all")
                )
                FilterChip(
                    selected = selectedTab == WatchFeedTab.OPEN_ACCESS,
                    onClick = { selectedTab = WatchFeedTab.OPEN_ACCESS },
                    label = { Text("Direct HD (${filteredOpenAccess.size})") },
                    modifier = Modifier.testTag("watch_filter_direct")
                )
                FilterChip(
                    selected = selectedTab == WatchFeedTab.WATCHED,
                    onClick = { selectedTab = WatchFeedTab.WATCHED },
                    leadingIcon = {
                        Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = { Text("Watched (${watchedClips.size})") },
                    modifier = Modifier.testTag("watch_filter_watched")
                )
                FilterChip(
                    selected = watchState.isYouTubeSignedIn,
                    onClick = onOpenYouTubeSignIn,
                    leadingIcon = {
                        Icon(
                            if (watchState.isYouTubeSignedIn) Icons.Rounded.CheckCircle else Icons.Rounded.AccountCircle,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = {
                        Text(if (watchState.isYouTubeSignedIn) "YT Signed In" else "YouTube Sign-In")
                    },
                    modifier = Modifier.testTag("watch_youtube_signin_chip")
                )
                FilterChip(
                    selected = false,
                    onClick = onImportLocalMedia,
                    leadingIcon = {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = { Text("Import Local") },
                    modifier = Modifier.testTag("watch_import_local")
                )
                IconButton(
                    onClick = onRefreshFeeds,
                    modifier = Modifier.testTag("watch_refresh_feeds")
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh feeds")
                }
            }
        }

        if (watchState.feedError != null && selectedTab == WatchFeedTab.ALL) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, extendedColors.subtleBorder, RoundedCornerShape(14.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = watchState.feedError,
                            style = MaterialTheme.typography.bodySmall,
                            color = extendedColors.mutedText,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onRefreshFeeds) {
                            Text("Retry")
                        }
                    }
                }
            }
        }

        // Direct YouTube Search Results Section
        if (selectedTab == WatchFeedTab.ALL && hasActiveYouTubeSearch) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "YouTube Results",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = if (watchState.isSearchingYouTube) {
                                "Searching YouTube for \"${watchState.activeSearchQuery}\"..."
                            } else {
                                "${watchState.searchResults.size} videos for \"${watchState.activeSearchQuery}\""
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = extendedColors.mutedText
                        )
                    }
                    TextButton(
                        onClick = onClearSearch,
                        modifier = Modifier.testTag("clear_youtube_search")
                    ) {
                        Text("Clear")
                    }
                }
            }

            if (watchState.isSearchingYouTube) {
                item {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                    )
                }
            } else if (watchState.searchError != null) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, extendedColors.subtleBorder, RoundedCornerShape(14.dp))
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = watchState.searchError,
                                style = MaterialTheme.typography.bodySmall,
                                color = extendedColors.mutedText,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onSubmitSearchOrUrl) {
                                Text("Retry")
                            }
                        }
                    }
                }
            } else {
                items(watchState.searchResults, key = { "search_${it.id}" }) { clip ->
                    FeedClipRowCard(
                        clip = clip,
                        savedEntity = allMediaMap[clip.id],
                        onWatch = { onWatchClip(clip) },
                        onToggleBookmark = { onToggleBookmark(clip) },
                        onDownloadVideo = { onDownloadClip(clip, DownloadMediaType.VIDEO) },
                        onDownloadAudio = { onDownloadClip(clip, DownloadMediaType.AUDIO_ONLY) },
                        onScheduleOvernight = { onScheduleOvernight(clip) },
                        onAddToPlaylist = { onAddToPlaylist(clip) }
                    )
                }
            }
        }

        // Watched Clips Section
        if (selectedTab == WatchFeedTab.WATCHED) {
            if (watchedClips.isEmpty()) {
                item {
                    Text(
                        text = "Clips you watch appear here so you can bookmark or save them offline anytime.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = extendedColors.mutedText,
                        modifier = Modifier.padding(vertical = 24.dp)
                    )
                }
            } else {
                items(watchedClips, key = { "watched_${it.id}" }) { entity ->
                    val asClip = YouTubeFeedClip(
                        id = entity.id,
                        title = entity.title,
                        channelName = entity.channelName,
                        sourceUrl = entity.sourceUrl,
                        directStreamUrl = entity.directStreamUrl,
                        embedUrl = entity.embedUrl,
                        platformName = entity.platformName,
                        youtubeVideoId = entity.youtubeVideoId,
                        thumbnailUrl = entity.thumbnailUrl,
                        durationSeconds = entity.durationSeconds,
                        isDirectDownloadable = !entity.directStreamUrl.isNullOrBlank()
                    )
                    FeedClipRowCard(
                        clip = asClip,
                        savedEntity = entity,
                        onWatch = { onWatchSavedEntity(entity) },
                        onToggleBookmark = { onToggleBookmark(asClip) },
                        onDownloadVideo = { onDownloadClip(asClip, DownloadMediaType.VIDEO) },
                        onDownloadAudio = { onDownloadClip(asClip, DownloadMediaType.AUDIO_ONLY) },
                        onScheduleOvernight = { onScheduleOvernight(asClip) },
                        onAddToPlaylist = { onAddToPlaylist(asClip) }
                    )
                }
            }
        }

        // Direct HD Open-Access Section
        if (selectedTab == WatchFeedTab.ALL || selectedTab == WatchFeedTab.OPEN_ACCESS) {
            item {
                SectionHeaderRow(
                    title = "Open-Access HD Streams",
                    subtitle = "Ready for batch download & MP3/M4A audio extraction"
                )
            }
            items(filteredOpenAccess, key = { "open_${it.id}" }) { clip ->
                FeedClipRowCard(
                    clip = clip,
                    savedEntity = allMediaMap[clip.id],
                    onWatch = { onWatchClip(clip) },
                    onToggleBookmark = { onToggleBookmark(clip) },
                    onDownloadVideo = { onDownloadClip(clip, DownloadMediaType.VIDEO) },
                    onDownloadAudio = { onDownloadClip(clip, DownloadMediaType.AUDIO_ONLY) },
                    onScheduleOvernight = { onScheduleOvernight(clip) },
                    onAddToPlaylist = { onAddToPlaylist(clip) }
                )
            }
        }

        // YouTube Channels RSS Feed
        if (selectedTab == WatchFeedTab.ALL) {
            item {
                SectionHeaderRow(
                    title = "YouTube Channels",
                    subtitle = "Watch & bookmark clips for later or overnight"
                )
            }
            if (watchState.isLoadingFeed && filteredFeeds.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }
            } else {
                items(filteredFeeds, key = { "yt_${it.id}" }) { clip ->
                    FeedClipRowCard(
                        clip = clip,
                        savedEntity = allMediaMap[clip.id],
                        onWatch = { onWatchClip(clip) },
                        onToggleBookmark = { onToggleBookmark(clip) },
                        onDownloadVideo = { onDownloadClip(clip, DownloadMediaType.VIDEO) },
                        onDownloadAudio = { onDownloadClip(clip, DownloadMediaType.AUDIO_ONLY) },
                        onScheduleOvernight = { onScheduleOvernight(clip) },
                        onAddToPlaylist = { onAddToPlaylist(clip) }
                    )
                }
            }
        }

        item { Spacer(Modifier.height(72.dp)) }
    }
}

@Composable
private fun SectionHeaderRow(
    title: String,
    subtitle: String
) {
    val extendedColors = LocalExtendedColors.current
    Column(modifier = Modifier.padding(top = 4.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = extendedColors.mutedText
        )
    }
}

@Composable
private fun FeedClipRowCard(
    clip: YouTubeFeedClip,
    savedEntity: MediaItemEntity?,
    onWatch: () -> Unit,
    onToggleBookmark: () -> Unit,
    onDownloadVideo: () -> Unit,
    onDownloadAudio: () -> Unit,
    onScheduleOvernight: () -> Unit,
    onAddToPlaylist: () -> Unit
) {
    val extendedColors = LocalExtendedColors.current
    val isBookmarked = savedEntity?.isBookmarkedForDownload == true
    val isOffline = savedEntity?.isOfflineVideoAvailable == true

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, extendedColors.subtleBorder, MaterialTheme.shapes.medium)
            .clickable(onClick = onWatch)
            .testTag("feed_clip_${clip.id}"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .width(124.dp)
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
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = buildString {
                            append(clip.channelName)
                            if (clip.publishedLabel.isNotBlank()) {
                                append(" • ")
                                append(clip.publishedLabel)
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = extendedColors.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isOffline || isBookmarked) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (isOffline) "SAVED OFFLINE" else "BOOKMARKED",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isOffline) extendedColors.offlineReady else extendedColors.scheduledAmber
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // Quick Action Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onWatch,
                    modifier = Modifier.testTag("clip_play_${clip.id}")
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = "Watch clip")
                }
                IconButton(
                    onClick = onToggleBookmark,
                    modifier = Modifier.testTag("clip_bookmark_${clip.id}")
                ) {
                    Icon(
                        imageVector = if (isBookmarked) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
                        contentDescription = "Bookmark for download",
                        tint = if (isBookmarked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onDownloadVideo,
                    modifier = Modifier.testTag("clip_download_${clip.id}")
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = "Download video")
                }
                IconButton(
                    onClick = onDownloadAudio,
                    modifier = Modifier.testTag("clip_audio_${clip.id}")
                ) {
                    Icon(Icons.Rounded.Headphones, contentDescription = "Download audio")
                }
                IconButton(
                    onClick = onScheduleOvernight,
                    modifier = Modifier.testTag("clip_overnight_${clip.id}")
                ) {
                    Icon(Icons.Rounded.Bedtime, contentDescription = "Schedule overnight")
                }
                IconButton(
                    onClick = onAddToPlaylist,
                    modifier = Modifier.testTag("clip_playlist_${clip.id}")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = "Add to playlist")
                }
            }
        }
    }
}
