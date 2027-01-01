package com.example.ui.screens

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Cached
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.DownloadQuality
import com.example.data.local.filterSearchSuggestions
import com.example.data.media.AppCache
import com.example.data.media.CacheJobState
import com.example.data.media.ClipCacheJob
import com.example.data.media.isValidLocalMediaFile
import com.example.data.model.MediaItemEntity
import com.example.data.model.PlaylistWithItems
import com.example.data.model.YouTubeFeedClip
import java.io.File
import com.example.ui.WatchUiState
import com.example.ui.components.WatchPlayerCard
import com.example.ui.theme.LocalExtendedColors
import com.example.ui.util.formatDurationSeconds

private enum class WatchFeedTab {
    ALL,
    WATCHED
}

@Composable
fun WatchScreen(
    watchState: WatchUiState,
    allMediaMap: Map<String, MediaItemEntity>,
    watchedClips: List<MediaItemEntity>,
    cacheJobs: Map<String, ClipCacheJob>,
    isBatchMode: Boolean,
    selectedBatchIds: Set<String>,
    onSearchOrUrlChange: (String) -> Unit,
    onSubmitSearchOrUrl: () -> Unit,
    onClearSearch: () -> Unit,
    onRefreshFeeds: () -> Unit,
    onWatchClip: (YouTubeFeedClip) -> Unit,
    onWatchSavedEntity: (MediaItemEntity) -> Unit,
    onAddToPlaylist: (YouTubeFeedClip) -> Unit,
    onPlayOffline: (MediaItemEntity) -> Unit,
    onPlayOfflineAudio: (MediaItemEntity) -> Unit,
    onExtractOfflineAudio: (MediaItemEntity) -> Unit,
    onExtractAudioFromClip: (YouTubeFeedClip) -> Unit,
    onStreamCaptured: (String, String, String?, String?) -> Unit,
    onRequestResolveStream: (YouTubeFeedClip) -> Unit,
    onOpenYouTubeSignIn: () -> Unit,
    onImportLocalMedia: () -> Unit,
    onSaveFromCache: (YouTubeFeedClip) -> Unit,
    onToggleBatchMode: () -> Unit,
    onToggleBatchClip: (String) -> Unit,
    onSelectAllBatch: (List<String>) -> Unit,
    onClearBatchSelection: () -> Unit,
    onCacheClip: (YouTubeFeedClip) -> Unit,
    onCacheBatch: (clips: List<YouTubeFeedClip>, autoSaveToStorage: Boolean, autoExtractAudio: Boolean) -> Unit,
    onCancelCacheJob: (String) -> Unit,
    onCancelAllCacheJobs: () -> Unit,
    onShareOffline: (MediaItemEntity, Boolean) -> Unit,
    onOpenPasteUrlSheet: () -> Unit = {},
    onCacheOnlyClip: (YouTubeFeedClip) -> Unit = {},
    onNextSearchPage: () -> Unit = {},
    onPreviousSearchPage: () -> Unit = {},
    onGoToSearchPage: (Int) -> Unit = {},
    onMainPlayerStartedPlaying: () -> Unit = {},
    onRemoveRecentSearch: (String) -> Unit = {},
    onClearRecentSearches: () -> Unit = {},
    onRepeatDownload: (YouTubeFeedClip) -> Unit = {},
    onOpenCacheInfo: (String?) -> Unit = {},
    playlists: List<PlaylistWithItems> = emptyList(),
    keepScreenAwake: Boolean = true,
    preferredDownloadQuality: DownloadQuality = DownloadQuality.AUTO,
    onDownloadQualityChange: (DownloadQuality) -> Unit = {},
    preferredMirrorOrigin: String? = null,
    onOpenMirrorHealthSheet: () -> Unit = {},
    onToggleSearchAudioOnly: (Boolean) -> Unit = {},
    onSearchYouTubeMusicAlternative: () -> Unit = {},
    ytMusicProposals: Map<String, YouTubeFeedClip> = emptyMap(),
    onFindYtMusicForClip: (YouTubeFeedClip) -> Unit = {},
    onCacheYtMusicProposal: (String, YouTubeFeedClip) -> Unit = { _, _ -> },
    previouslyDownloadedIds: Set<String> = emptySet(),
    onOpenSmartHear: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val extendedColors = LocalExtendedColors.current
    val listState = rememberLazyListState()
    var selectedTab by remember { mutableStateOf(WatchFeedTab.ALL) }
    var batchAutoSave by remember { mutableStateOf(true) }
    var batchExtractAudio by remember { mutableStateOf(false) }
    var showSearchSuggestions by remember { mutableStateOf(false) }
    var showQualityMenu by remember { mutableStateOf(false) }
    val searchInteractionSource = remember { MutableInteractionSource() }
    val cacheTick by AppCache.cacheUpdates.collectAsStateWithLifecycle()

    LaunchedEffect(searchInteractionSource) {
        searchInteractionSource.interactions.collect { interaction ->
            if (interaction is PressInteraction.Release) {
                showSearchSuggestions = true
            }
        }
    }

    LaunchedEffect(watchState.activeSearchQuery, watchState.isSearchingYouTube) {
        if (watchState.activeSearchQuery.isNotBlank() || watchState.isSearchingYouTube) {
            selectedTab = WatchFeedTab.ALL
            showSearchSuggestions = false
        }
    }

    LaunchedEffect(watchState.autoPlayRequestNonce) {
        if (watchState.autoPlayRequestNonce > 0L) {
            listState.animateScrollToItem(0)
        }
    }

    val query = watchState.searchOrUrlInput.trim()
    val hasActiveYouTubeSearch = watchState.activeSearchQuery.isNotBlank() || watchState.isSearchingYouTube
    val searchSuggestions = remember(watchState.recentSearches, watchState.searchOrUrlInput) {
        filterSearchSuggestions(watchState.recentSearches, watchState.searchOrUrlInput)
    }

    val recentAndCachedClips = remember(allMediaMap, watchedClips, query, cacheTick) {
        val mergedEntities = (allMediaMap.values + watchedClips)
            .distinctBy { it.id }
            .sortedByDescending { maxOf(it.watchedAt, it.createdAt) }
        val filtered = if (query.isBlank() || query.startsWith("http", ignoreCase = true)) {
            mergedEntities
        } else {
            mergedEntities.filter {
                it.title.contains(query, true) || it.channelName.contains(query, true)
            }
        }
        filtered.map { entity ->
            YouTubeFeedClip(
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
        }
    }

    val uniqueSearchResults = remember(watchState.searchResults) {
        watchState.searchResults.distinctBy { it.id }
    }
    val searchPageSize = 10
    val searchCurrentPage = watchState.searchCurrentPage
    val searchTotalPages = maxOf(1, (uniqueSearchResults.size + searchPageSize - 1) / searchPageSize)
    val searchStartIndex = (searchCurrentPage - 1) * searchPageSize
    val pagedSearchResults = remember(uniqueSearchResults, searchCurrentPage, searchPageSize) {
        uniqueSearchResults.drop(searchStartIndex).take(searchPageSize)
    }
    val uniqueWatchedClips = remember(watchedClips) {
        watchedClips.distinctBy { it.id }
    }
    val visibleBatchCandidates = remember(
        selectedTab,
        hasActiveYouTubeSearch,
        pagedSearchResults,
        recentAndCachedClips,
        watchedClips
    ) {
        when (selectedTab) {
            WatchFeedTab.WATCHED -> watchedClips.map { entity ->
                YouTubeFeedClip(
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
            }
            WatchFeedTab.ALL -> buildList {
                if (hasActiveYouTubeSearch) addAll(pagedSearchResults)
                addAll(recentAndCachedClips)
            }.distinctBy { it.id }
        }
    }
    val activeCacheJobsCount = remember(cacheJobs) { cacheJobs.values.count { it.isActive } }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .testTag("watch_screen_list"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // URL / Search Bar + Recent Search Suggestions
        item {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = watchState.searchOrUrlInput,
                        onValueChange = { value ->
                            showSearchSuggestions = true
                            onSearchOrUrlChange(value)
                        },
                        interactionSource = searchInteractionSource,
                        placeholder = { Text("Search videos or paste any video link") },
                        leadingIcon = {
                            Icon(Icons.Rounded.Search, contentDescription = null)
                        },
                        trailingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (watchState.searchOrUrlInput.isNotEmpty()) {
                                    IconButton(
                                        onClick = {
                                            showSearchSuggestions = false
                                            onClearSearch()
                                        },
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
                                            showSearchSuggestions = false
                                            focusManager.clearFocus()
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
                                        onClick = {
                                            showSearchSuggestions = false
                                            focusManager.clearFocus()
                                            onSubmitSearchOrUrl()
                                        },
                                        modifier = Modifier.testTag("submit_url_button")
                                    ) {
                                        Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Search or load link")
                                    }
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
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                showSearchSuggestions = false
                                focusManager.clearFocus()
                                onSubmitSearchOrUrl()
                            }
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .onFocusChanged { focusState ->
                                if (focusState.isFocused) {
                                    showSearchSuggestions = true
                                }
                            }
                            .testTag("watch_url_input")
                    )
                    Surface(
                        onClick = {
                            showSearchSuggestions = false
                            focusManager.clearFocus()
                            onOpenSmartHear()
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        tonalElevation = 1.dp,
                        modifier = Modifier
                            .size(52.dp)
                            .border(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                                shape = RoundedCornerShape(14.dp)
                            )
                            .testTag("smart_hear_search_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Hearing,
                                contentDescription = stringResource(R.string.smart_hear_button_desc),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = !watchState.searchYouTubeAudioOnly,
                        onClick = { onToggleSearchAudioOnly(false) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.VideoLibrary,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        label = { Text("All YouTube") },
                        modifier = Modifier.testTag("search_filter_all_chip")
                    )
                    FilterChip(
                        selected = watchState.searchYouTubeAudioOnly,
                        onClick = { onToggleSearchAudioOnly(true) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Headphones,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        label = { Text("YouTube Audio") },
                        modifier = Modifier.testTag("search_filter_audio_chip")
                    )
                }

                if (showSearchSuggestions && searchSuggestions.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        tonalElevation = 2.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, extendedColors.subtleBorder, RoundedCornerShape(14.dp))
                            .testTag("search_suggestions_card")
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, end = 6.dp, top = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (watchState.searchOrUrlInput.isBlank()) "Latest searches" else "Suggestions",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = extendedColors.mutedText
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(
                                        onClick = {
                                            onClearRecentSearches()
                                            showSearchSuggestions = false
                                        },
                                        modifier = Modifier.testTag("clear_recent_searches_button")
                                    ) {
                                        Text("Clear")
                                    }
                                    IconButton(
                                        onClick = {
                                            showSearchSuggestions = false
                                            focusManager.clearFocus()
                                        },
                                        modifier = Modifier.testTag("dismiss_search_suggestions_button")
                                    ) {
                                        Icon(
                                            Icons.Rounded.Close,
                                            contentDescription = "Hide suggestions",
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                            searchSuggestions.forEachIndexed { index, suggestion ->
                                if (index > 0) {
                                    HorizontalDivider(color = extendedColors.subtleBorder.copy(alpha = 0.55f))
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            showSearchSuggestions = false
                                            focusManager.clearFocus()
                                            onSearchOrUrlChange(suggestion)
                                            onSubmitSearchOrUrl()
                                        }
                                        .padding(start = 14.dp, end = 4.dp, top = 2.dp, bottom = 2.dp)
                                        .testTag("search_suggestion_$index"),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.History,
                                        contentDescription = null,
                                        tint = extendedColors.mutedText,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        text = suggestion,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = { onRemoveRecentSearch(suggestion) },
                                        modifier = Modifier.testTag("remove_suggestion_$index")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Remove search suggestion",
                                            tint = extendedColors.mutedText,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Active Video Player Card or Empty State Prompt
        val activeClip = watchState.activeClip
        if (activeClip != null) {
            item(key = "active_player_${activeClip.id}") {
                val activeSaved = allMediaMap[activeClip.id]
                WatchPlayerCard(
                    clip = activeClip,
                    savedEntity = activeSaved,
                    onDownloadAudio = {
                        when {
                            activeSaved?.isOfflineAudioAvailable == true -> onPlayOfflineAudio(activeSaved)
                            activeSaved?.isOfflineVideoAvailable == true -> onExtractOfflineAudio(activeSaved)
                            else -> onExtractAudioFromClip(activeClip)
                        }
                    },
                    onAddToPlaylist = { onAddToPlaylist(activeClip) },
                    onPlayOffline = onPlayOffline,
                    onStreamCaptured = onStreamCaptured,
                    isResolvingStream = watchState.isResolvingActiveStream,
                    streamUserAgent = watchState.activeStreamUserAgent,
                    streamCookieHeader = watchState.activeStreamCookieHeader,
                    streamBlockReason = watchState.activeStreamBlockReason,
                    streamRequiresSignIn = watchState.activeStreamRequiresSignIn,
                    isYouTubeSignedIn = watchState.isYouTubeSignedIn,
                    autoPlayNonce = watchState.autoPlayRequestNonce,
                    onRequestResolveStream = { onRequestResolveStream(activeClip) },
                    onOpenYouTubeSignIn = onOpenYouTubeSignIn,
                    onSaveFromCache = { onSaveFromCache(activeClip) },
                    activeCacheJob = cacheJobs[activeClip.id],
                    onCacheOnly = { onCacheOnlyClip(activeClip) },
                    onCacheNow = { onCacheClip(activeClip) },
                    onCancelCache = { onCancelCacheJob(activeClip.id) },
                    onShareOffline = onShareOffline,
                    onRepeatDownload = { onRepeatDownload(activeClip) },
                    pauseExternalNonce = watchState.pauseMainPlayerNonce,
                    onMainPlayerStartedPlaying = onMainPlayerStartedPlaying,
                    onOpenCacheInfo = { onOpenCacheInfo(activeClip.id) },
                    playlists = playlists,
                    keepScreenAwake = keepScreenAwake
                )
            }
        } else if (!watchState.isSearchingYouTube) {
            item(key = "watch_empty_prompt") {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(0.5.dp, extendedColors.subtleBorder, RoundedCornerShape(16.dp))
                        .testTag("watch_empty_prompt")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.ic_vinyl_offline_fg_1797983264784),
                                contentDescription = "Offline Video Tube emblem",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = "Ready to play",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Search above or paste any link to save offline videos, MP3s, and ringtones.",
                                style = MaterialTheme.typography.bodySmall,
                                color = extendedColors.mutedText
                            )
                        }
                    }
                }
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
                    label = { Text("All (${recentAndCachedClips.size})") },
                    modifier = Modifier.testTag("watch_filter_all")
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
                    selected = isBatchMode,
                    onClick = onToggleBatchMode,
                    leadingIcon = {
                        Icon(
                            if (isBatchMode) Icons.Rounded.Close else Icons.Rounded.SelectAll,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = {
                        Text(
                            if (activeCacheJobsCount > 0) {
                                "Batch Cache ($activeCacheJobsCount)"
                            } else {
                                "Batch Cache"
                            }
                        )
                    },
                    modifier = Modifier.testTag("watch_batch_cache_chip")
                )
                Box {
                    FilterChip(
                        selected = preferredDownloadQuality != DownloadQuality.AUTO,
                        onClick = { showQualityMenu = true },
                        leadingIcon = {
                            Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = { Text("Quality: ${preferredDownloadQuality.shortLabel}") },
                        modifier = Modifier.testTag("watch_quality_chip")
                    )
                    DropdownMenu(
                        expanded = showQualityMenu,
                        onDismissRequest = { showQualityMenu = false }
                    ) {
                        DownloadQuality.entries.forEach { quality ->
                            DropdownMenuItem(
                                text = { Text(quality.label) },
                                leadingIcon = if (quality == preferredDownloadQuality) {
                                    {
                                        Icon(
                                            Icons.Rounded.CheckCircle,
                                            contentDescription = "Selected quality",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                } else null,
                                onClick = {
                                    showQualityMenu = false
                                    onDownloadQualityChange(quality)
                                },
                                modifier = Modifier.testTag("watch_quality_option_${quality.id}")
                            )
                        }
                    }
                }
                FilterChip(
                    selected = !preferredMirrorOrigin.isNullOrBlank(),
                    onClick = onOpenMirrorHealthSheet,
                    leadingIcon = {
                        Icon(Icons.Rounded.Dns, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = {
                        Text(
                            if (!preferredMirrorOrigin.isNullOrBlank()) {
                                "Mirror: Pinned"
                            } else {
                                "Mirrors"
                            }
                        )
                    },
                    modifier = Modifier.testTag("watch_mirrors_chip")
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
                        Text(if (watchState.isYouTubeSignedIn) "Signed In" else "Account Sign-In")
                    },
                    modifier = Modifier.testTag("watch_youtube_signin_chip")
                )
                IconButton(
                    onClick = onRefreshFeeds,
                    modifier = Modifier.testTag("watch_refresh_feeds")
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh feeds")
                }
            }
        }

        // Simultaneous Batch Caching Controls
        if (isBatchMode) {
            item(key = "watch_batch_controls") {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f), MaterialTheme.shapes.medium)
                        .testTag("watch_batch_panel")
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${selectedBatchIds.size} selected for simultaneous cache",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Caches up to 3 clips in parallel, then auto-saves locally",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = extendedColors.mutedText
                                )
                            }
                            Row {
                                TextButton(
                                    onClick = { onSelectAllBatch(visibleBatchCandidates.map { it.id }) },
                                    modifier = Modifier.testTag("watch_batch_select_all")
                                ) {
                                    Text("All")
                                }
                                TextButton(
                                    onClick = onClearBatchSelection,
                                    modifier = Modifier.testTag("watch_batch_clear")
                                ) {
                                    Text("Clear")
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = batchAutoSave,
                                onClick = { batchAutoSave = !batchAutoSave },
                                label = { Text("Auto-save MP4") }
                            )
                            FilterChip(
                                selected = batchExtractAudio,
                                onClick = {
                                    batchExtractAudio = !batchExtractAudio
                                    if (batchExtractAudio) batchAutoSave = true
                                },
                                label = { Text("Auto-extract Audio") }
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = {
                                val selectedClips = visibleBatchCandidates.filter { it.id in selectedBatchIds }
                                onCacheBatch(selectedClips, batchAutoSave, batchExtractAudio)
                            },
                            enabled = selectedBatchIds.isNotEmpty(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("watch_batch_start_button")
                        ) {
                            Icon(Icons.Rounded.Cached, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (batchExtractAudio) {
                                    "Cache, Save & Extract Audio (${selectedBatchIds.size})"
                                } else if (batchAutoSave) {
                                    "Cache & Save Offline (${selectedBatchIds.size})"
                                } else {
                                    "Cache Selected (${selectedBatchIds.size})"
                                }
                            )
                        }
                    }
                }
            }
        }

        if (activeCacheJobsCount > 0) {
            item(key = "watch_active_cache_banner") {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = extendedColors.scheduledAmber.copy(alpha = 0.14f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, extendedColors.scheduledAmber.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = extendedColors.scheduledAmber
                            )
                            Text(
                                text = "Simultaneously caching $activeCacheJobsCount clip(s) — check Cached tab for progress",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        TextButton(onClick = onCancelAllCacheJobs) {
                            Text("Stop")
                        }
                    }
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
                            text = "Search Results",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = if (watchState.isSearchingYouTube) {
                                if (watchState.searchYouTubeAudioOnly) {
                                    "Searching YouTube Music audio for \"${watchState.activeSearchQuery}\"..."
                                } else {
                                    "Searching videos for \"${watchState.activeSearchQuery}\"..."
                                }
                            } else {
                                val unitLabel = if (watchState.searchYouTubeAudioOnly) "audio tracks" else "videos"
                                "Page $searchCurrentPage of $searchTotalPages • Showing ${if (uniqueSearchResults.isEmpty()) 0 else searchStartIndex + 1}–${minOf(searchStartIndex + searchPageSize, uniqueSearchResults.size)} of ${uniqueSearchResults.size} $unitLabel"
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
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = watchState.searchError,
                                style = MaterialTheme.typography.bodySmall,
                                color = extendedColors.mutedText
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = onSubmitSearchOrUrl,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Retry")
                                }
                                Button(
                                    onClick = onSearchYouTubeMusicAlternative,
                                    modifier = Modifier.weight(1.3f)
                                ) {
                                    Icon(Icons.Rounded.Headphones, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Propose YT Music")
                                }
                            }
                        }
                    }
                }
            } else {
                // Top 10-per-page Pagination Controls
                item(key = "search_pagination_bar_top") {
                    SearchPaginationPanel(
                        searchCurrentPage = searchCurrentPage,
                        searchTotalPages = searchTotalPages,
                        hasContinuation = !watchState.searchContinuationToken.isNullOrBlank(),
                        isLoadingMore = watchState.isLoadingMoreSearch,
                        onPreviousPage = onPreviousSearchPage,
                        onNextPage = onNextSearchPage,
                        onGoToPage = onGoToSearchPage,
                        tagSuffix = "_top"
                    )
                }

                items(pagedSearchResults, key = { "search_${it.id}" }) { clip ->
                    val saved = allMediaMap[clip.id]
                    FeedClipRowCard(
                        clip = clip,
                        savedEntity = saved,
                        cacheTick = cacheTick,
                        cacheJob = cacheJobs[clip.id],
                        isBatchMode = isBatchMode,
                        isSelected = clip.id in selectedBatchIds,
                        onToggleBatchSelect = { onToggleBatchClip(clip.id) },
                        onWatch = { onWatchClip(clip) },
                        onPlayOffline = { saved?.let(onPlayOffline) },
                        onExtractAudio = {
                            when {
                                saved?.isOfflineAudioAvailable == true -> onPlayOfflineAudio(saved)
                                saved?.isOfflineVideoAvailable == true -> onExtractOfflineAudio(saved)
                                else -> onExtractAudioFromClip(clip)
                            }
                        },
                        onAddToPlaylist = { onAddToPlaylist(clip) },
                        onSaveFromCache = { onSaveFromCache(clip) },
                        onCacheClip = { onCacheClip(clip) },
                        onCancelCache = { onCancelCacheJob(clip.id) },
                        onShareOffline = { saved?.let { onShareOffline(it, false) } },
                        onRepeatDownload = { onRepeatDownload(clip) },
                        ytMusicProposal = ytMusicProposals[clip.id],
                        onFindYtMusic = { onFindYtMusicForClip(clip) },
                        onCacheYtMusicProposal = { proposal -> onCacheYtMusicProposal(clip.id, proposal) },
                        wasPreviouslyDownloadedInBackup = clip.id in previouslyDownloadedIds
                    )
                }

                // Bottom 10-per-page Pagination Controls
                item(key = "search_pagination_bar") {
                    SearchPaginationPanel(
                        searchCurrentPage = searchCurrentPage,
                        searchTotalPages = searchTotalPages,
                        hasContinuation = !watchState.searchContinuationToken.isNullOrBlank(),
                        isLoadingMore = watchState.isLoadingMoreSearch,
                        onPreviousPage = onPreviousSearchPage,
                        onNextPage = onNextSearchPage,
                        onGoToPage = onGoToSearchPage,
                        tagSuffix = ""
                    )
                }
            }
        }

        // Watched Clips Section
        if (selectedTab == WatchFeedTab.WATCHED) {
            if (uniqueWatchedClips.isEmpty()) {
                item {
                    Text(
                        text = "Clips you watch appear here and cache locally so you can save them offline anytime.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = extendedColors.mutedText,
                        modifier = Modifier.padding(vertical = 24.dp)
                    )
                }
            } else {
                items(uniqueWatchedClips, key = { "watched_${it.id}" }) { entity ->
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
                        cacheTick = cacheTick,
                        cacheJob = cacheJobs[asClip.id],
                        isBatchMode = isBatchMode,
                        isSelected = asClip.id in selectedBatchIds,
                        onToggleBatchSelect = { onToggleBatchClip(asClip.id) },
                        onWatch = { onWatchSavedEntity(entity) },
                        onPlayOffline = { onPlayOffline(entity) },
                        onExtractAudio = {
                            when {
                                entity.isOfflineAudioAvailable -> onPlayOfflineAudio(entity)
                                entity.isOfflineVideoAvailable -> onExtractOfflineAudio(entity)
                                else -> onExtractAudioFromClip(asClip)
                            }
                        },
                        onAddToPlaylist = { onAddToPlaylist(asClip) },
                        onSaveFromCache = { onSaveFromCache(asClip) },
                        onCacheClip = { onCacheClip(asClip) },
                        onCancelCache = { onCancelCacheJob(asClip.id) },
                        onShareOffline = { onShareOffline(entity, false) },
                        onRepeatDownload = { onRepeatDownload(asClip) },
                        ytMusicProposal = ytMusicProposals[asClip.id],
                        onFindYtMusic = { onFindYtMusicForClip(asClip) },
                        onCacheYtMusicProposal = { proposal -> onCacheYtMusicProposal(asClip.id, proposal) },
                        wasPreviouslyDownloadedInBackup = asClip.id in previouslyDownloadedIds
                    )
                }
            }
        }

        // Latest Cached & Recent Clips (replaces hardcoded default feeds)
        if (selectedTab == WatchFeedTab.ALL && !hasActiveYouTubeSearch && recentAndCachedClips.isNotEmpty()) {
            item {
                SectionHeaderRow(
                    title = "Latest Cached & Recent",
                    subtitle = "Your recently watched, cached, and searched clips ready for offline playback"
                )
            }
            items(recentAndCachedClips, key = { "recent_${it.id}" }) { clip ->
                val saved = allMediaMap[clip.id]
                FeedClipRowCard(
                    clip = clip,
                    savedEntity = saved,
                    cacheTick = cacheTick,
                    cacheJob = cacheJobs[clip.id],
                    isBatchMode = isBatchMode,
                    isSelected = clip.id in selectedBatchIds,
                    onToggleBatchSelect = { onToggleBatchClip(clip.id) },
                    onWatch = {
                        showSearchSuggestions = false
                        focusManager.clearFocus()
                        onWatchClip(clip)
                    },
                    onPlayOffline = { saved?.let(onPlayOffline) },
                    onExtractAudio = {
                        when {
                            saved?.isOfflineAudioAvailable == true -> onPlayOfflineAudio(saved)
                            saved?.isOfflineVideoAvailable == true -> onExtractOfflineAudio(saved)
                            else -> onExtractAudioFromClip(clip)
                        }
                    },
                    onAddToPlaylist = { onAddToPlaylist(clip) },
                    onSaveFromCache = { onSaveFromCache(clip) },
                    onCacheClip = { onCacheClip(clip) },
                    onCancelCache = { onCancelCacheJob(clip.id) },
                    onShareOffline = { saved?.let { onShareOffline(it, false) } },
                    onRepeatDownload = { onRepeatDownload(clip) },
                    ytMusicProposal = ytMusicProposals[clip.id],
                    onFindYtMusic = { onFindYtMusicForClip(clip) },
                    onCacheYtMusicProposal = { proposal -> onCacheYtMusicProposal(clip.id, proposal) },
                    wasPreviouslyDownloadedInBackup = clip.id in previouslyDownloadedIds
                )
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
    cacheTick: Long,
    cacheJob: ClipCacheJob?,
    isBatchMode: Boolean,
    isSelected: Boolean,
    onToggleBatchSelect: () -> Unit,
    onWatch: () -> Unit,
    onPlayOffline: () -> Unit,
    onExtractAudio: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onSaveFromCache: () -> Unit,
    onCacheClip: () -> Unit,
    onCancelCache: () -> Unit,
    onShareOffline: () -> Unit,
    onRepeatDownload: () -> Unit = {},
    ytMusicProposal: YouTubeFeedClip? = null,
    onFindYtMusic: () -> Unit = {},
    onCacheYtMusicProposal: (YouTubeFeedClip) -> Unit = {},
    wasPreviouslyDownloadedInBackup: Boolean = false
) {
    val isYtMusic = clip.platformName.equals("YouTube Music", ignoreCase = true)
    val context = LocalContext.current
    val extendedColors = LocalExtendedColors.current
    val rawVideoFile = remember(savedEntity?.localVideoPath) {
        savedEntity?.localVideoPath?.let(::File)?.takeIf { it.exists() && it.length() > 0L }
    }
    val isVideoHealthy = remember(savedEntity?.localVideoPath, savedEntity?.durationSeconds, savedEntity?.id) {
        val minDur = if (savedEntity?.id?.startsWith("local_") == true || savedEntity?.id?.startsWith("cut_") == true) 1L else (savedEntity?.durationSeconds ?: 0L)
        isValidLocalMediaFile(rawVideoFile, expectedDurationSeconds = minDur, isAudioOnly = false)
    }
    val isOffline = savedEntity?.isOfflineVideoAvailable == true && isVideoHealthy
    val isOfflineBroken = savedEntity?.isOfflineVideoAvailable == true && !isVideoHealthy &&
        !clip.id.startsWith("local_") && !clip.id.startsWith("cut_")
    val isAudioOffline = savedEntity?.isOfflineAudioAvailable == true
    val isJobActive = cacheJob?.isActive == true
    val cacheStatus = remember(
        clip.id,
        clip.directStreamUrl,
        savedEntity?.directStreamUrl,
        cacheTick
    ) {
        AppCache.getClipCacheStatus(
            context = context,
            clipId = clip.id,
            directStreamUrl = clip.directStreamUrl ?: savedEntity?.directStreamUrl,
            youtubeVideoId = clip.youtubeVideoId ?: savedEntity?.youtubeVideoId
        )
    }
    val isFullyCached = cacheStatus.isFullyCached
    val isPartiallyCached = cacheStatus.isPartiallyCached

    val cardBorderColor = when {
        isSelected -> MaterialTheme.colorScheme.primary
        isOfflineBroken -> MaterialTheme.colorScheme.error
        isOffline -> extendedColors.offlineReady
        isJobActive -> extendedColors.scheduledAmber
        isFullyCached -> extendedColors.offlineReady.copy(alpha = 0.45f)
        else -> extendedColors.subtleBorder
    }
    val cardContainerColor = when {
        isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
        isOfflineBroken -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.14f)
        isOffline -> extendedColors.offlineReady.copy(alpha = 0.08f)
        else -> MaterialTheme.colorScheme.surface
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (isOffline || isSelected) 1.5.dp else 1.dp,
                color = cardBorderColor,
                shape = MaterialTheme.shapes.medium
            )
            .clickable(onClick = {
                when {
                    isBatchMode -> onToggleBatchSelect()
                    isOffline -> onPlayOffline()
                    else -> onWatch()
                }
            })
            .testTag("feed_clip_${clip.id}"),
        shape = MaterialTheme.shapes.medium,
        color = cardContainerColor
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isBatchMode) {
                    Checkbox(
                        checked = isSelected,
                        onCheckedChange = { onToggleBatchSelect() },
                        modifier = Modifier.testTag("batch_checkbox_${clip.id}")
                    )
                }

                Box(
                    modifier = Modifier
                        .width(if (isYtMusic) 78.dp else 124.dp)
                        .aspectRatio(if (isYtMusic) 1f else 16f / 9f)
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
                    if (isOffline || isOfflineBroken || isFullyCached || isPartiallyCached || isJobActive) {
                        val badgeBg = when {
                            isOfflineBroken -> MaterialTheme.colorScheme.error.copy(alpha = 0.92f)
                            (isPartiallyCached || isJobActive) && !isOffline && !isFullyCached -> extendedColors.scheduledAmber.copy(alpha = 0.92f)
                            else -> extendedColors.offlineReady.copy(alpha = 0.92f)
                        }
                        Surface(
                            color = badgeBg,
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Icon(
                                    imageVector = if (isOfflineBroken) Icons.Rounded.Refresh else Icons.Rounded.CheckCircle,
                                    contentDescription = "Cache status",
                                    tint = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = when {
                                        isOfflineBroken -> "BROKEN"
                                        isOffline -> "SAVED"
                                        isJobActive -> "${cacheJob?.progressPercent ?: 0}%"
                                        isFullyCached -> "CACHED"
                                        else -> "${cacheStatus.progressPercent}%"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.surface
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
                        fontWeight = if (isOffline) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = if (isOffline) extendedColors.offlineReady else MaterialTheme.colorScheme.onSurface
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
                    if (isYtMusic) {
                        Spacer(Modifier.height(4.dp))
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = extendedColors.audioIndigo.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = "YT MUSIC",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = extendedColors.audioIndigo,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (isOffline || isOfflineBroken || isFullyCached || isPartiallyCached || isJobActive || cacheJob?.state == CacheJobState.FAILED || wasPreviouslyDownloadedInBackup) {
                        Spacer(Modifier.height(4.dp))
                        val statusColor = when {
                            isOfflineBroken || cacheJob?.state == CacheJobState.FAILED -> MaterialTheme.colorScheme.error
                            (isPartiallyCached || isJobActive) && !isOffline && !isFullyCached -> extendedColors.scheduledAmber
                            else -> extendedColors.offlineReady
                        }
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = statusColor.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = when {
                                    isOfflineBroken -> "INCOMPLETE FILE — TAP REPEAT DOWNLOAD"
                                    isOffline -> "✓ ALREADY DOWNLOADED • OFFLINE"
                                    cacheJob?.state == CacheJobState.QUEUED -> "QUEUED FOR CACHE"
                                    cacheJob?.state == CacheJobState.RESOLVING -> "RESOLVING STREAM..."
                                    cacheJob?.state == CacheJobState.CACHING -> "CACHING ${cacheJob.progressPercent}%"
                                    cacheJob?.state == CacheJobState.EXPORTING -> "SAVING TO STORAGE..."
                                    cacheJob?.state == CacheJobState.EXTRACTING_AUDIO -> "EXTRACTING AUDIO ${cacheJob.progressPercent}%"
                                    cacheJob?.state == CacheJobState.FAILED -> "CACHE FAILED — TAP TO RETRY"
                                    isFullyCached -> "✓ CACHED 100% — READY"
                                    isPartiallyCached -> "CACHING ${cacheStatus.progressPercent}%"
                                    else -> "✓ PREVIOUSLY DOWNLOADED (BACKUP)"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = statusColor,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }

            if (isJobActive && cacheJob != null) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { (cacheJob.progressPercent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                )
            }

            if (cacheJob?.state == CacheJobState.FAILED && !clip.id.startsWith("local_") && !clip.id.startsWith("cut_")) {
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = extendedColors.audioIndigo.copy(alpha = 0.1f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, extendedColors.audioIndigo.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                ) {
                    if (ytMusicProposal != null) {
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
                            TextButton(
                                onClick = { onCacheYtMusicProposal(ytMusicProposal) },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("clip_cache_ytm_proposal_${clip.id}")
                            ) {
                                Text("Cache Audio")
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Unavailable here — try audio track?",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = onFindYtMusic,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("clip_find_ytm_${clip.id}")
                            ) {
                                Text("Find YT Music")
                            }
                        }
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
                    onClick = {
                        when {
                            isOfflineBroken -> onRepeatDownload()
                            isOffline -> onPlayOffline()
                            isJobActive -> onCancelCache()
                            isFullyCached -> onSaveFromCache()
                            else -> onCacheClip()
                        }
                    },
                    modifier = Modifier.testTag("clip_download_${clip.id}")
                ) {
                    Icon(
                        imageVector = when {
                            isOfflineBroken -> Icons.Rounded.Refresh
                            isOffline -> Icons.Rounded.CheckCircle
                            isJobActive -> Icons.Rounded.Close
                            isFullyCached -> Icons.Rounded.Download
                            else -> Icons.Rounded.Cached
                        },
                        contentDescription = when {
                            isOfflineBroken -> "Repeat download"
                            isOffline -> "Downloaded from cache"
                            isJobActive -> "Cancel caching"
                            isFullyCached -> "Download from cache"
                            else -> "Cache clip in background"
                        },
                        tint = when {
                            isOfflineBroken -> MaterialTheme.colorScheme.error
                            isOffline -> extendedColors.offlineReady
                            isJobActive -> extendedColors.scheduledAmber
                            isFullyCached -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.primary
                        }
                    )
                }
                IconButton(
                    onClick = onExtractAudio,
                    enabled = isOffline || isAudioOffline || isFullyCached || isYtMusic,
                    modifier = Modifier
                        .alpha(if (isOffline || isAudioOffline || isFullyCached || isYtMusic) 1f else 0.4f)
                        .testTag("clip_audio_${clip.id}")
                ) {
                    Icon(
                        Icons.Rounded.Headphones,
                        contentDescription = if (isYtMusic && !isAudioOffline) "Cache YouTube Music audio only" else "Extract or play audio",
                        tint = if (isAudioOffline || isYtMusic) extendedColors.audioIndigo else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if ((isOffline || isOfflineBroken) && !clip.id.startsWith("local_") && !clip.id.startsWith("cut_")) {
                    IconButton(
                        onClick = onRepeatDownload,
                        modifier = Modifier.testTag("clip_repeat_download_${clip.id}")
                    ) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = "Repeat download",
                            tint = if (isOfflineBroken) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (isOffline) {
                    IconButton(
                        onClick = onShareOffline,
                        modifier = Modifier.testTag("clip_share_${clip.id}")
                    ) {
                        Icon(
                            Icons.Rounded.Share,
                            contentDescription = "Share offline video",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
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

@Composable
private fun SearchPaginationPanel(
    searchCurrentPage: Int,
    searchTotalPages: Int,
    hasContinuation: Boolean,
    isLoadingMore: Boolean,
    onPreviousPage: () -> Unit,
    onNextPage: () -> Unit,
    onGoToPage: (Int) -> Unit,
    tagSuffix: String = ""
) {
    val extendedColors = LocalExtendedColors.current
    val hasNext = searchCurrentPage < searchTotalPages || hasContinuation
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .border(1.dp, extendedColors.subtleBorder, RoundedCornerShape(14.dp))
            .testTag("search_pagination_panel$tagSuffix")
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onPreviousPage,
                    enabled = searchCurrentPage > 1,
                    modifier = Modifier.testTag("search_prev_page$tagSuffix")
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Previous")
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Page $searchCurrentPage of $searchTotalPages",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (isLoadingMore) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                    }
                }

                Button(
                    onClick = onNextPage,
                    enabled = hasNext && !isLoadingMore,
                    modifier = Modifier.testTag("search_next_page$tagSuffix")
                ) {
                    Text("Next")
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            if (searchTotalPages > 1) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    (1..searchTotalPages).forEach { pageNum ->
                        FilterChip(
                            selected = pageNum == searchCurrentPage,
                            onClick = { onGoToPage(pageNum) },
                            label = { Text("$pageNum") },
                            modifier = Modifier
                                .padding(horizontal = 2.dp)
                                .testTag("search_page_chip_${pageNum}$tagSuffix")
                        )
                    }
                }
            }
        }
    }
}
