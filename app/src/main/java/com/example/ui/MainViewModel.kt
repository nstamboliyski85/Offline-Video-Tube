package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppDatabase
import com.example.data.local.MediaRepository
import com.example.data.local.UserPreferencesRepository
import com.example.data.local.UserSettings
import com.example.data.media.AppCache
import com.example.data.media.AudioExtractionResult
import com.example.data.media.AudioExtractor
import com.example.data.media.BatchCacheManager
import com.example.data.media.CacheJobState
import com.example.data.media.CachedClipStatus
import com.example.data.media.ClipCacheJob
import com.example.data.media.MediaExportHelper
import com.example.data.media.OfflinePlaybackController
import com.example.data.media.OfflinePlayerState
import com.example.data.model.DownloadMediaType
import com.example.data.model.DownloadStatus
import com.example.data.model.ExtractionStatus
import com.example.data.model.FolderWithContent
import com.example.data.model.MediaItemEntity
import com.example.data.model.PlaylistWithItems
import com.example.data.model.YouTubeFeedClip
import com.example.data.remote.WebViewStreamExtractor
import com.example.data.remote.YouTubeFeedService
import com.example.data.remote.isProgressiveVideoPlaybackUrl
import com.example.data.remote.isStreamUrlUnexpired
import com.example.data.remote.sanitizeCapturedStreamUrl
import com.example.ui.theme.ThemePreference
import kotlinx.coroutines.Dispatchers
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class LibraryFilter {
    ALL,
    VIDEOS,
    AUDIO,
    PLAYLISTS
}

data class CachedClipUiItem(
    val clip: YouTubeFeedClip,
    val savedEntity: MediaItemEntity?,
    val cacheStatus: CachedClipStatus,
    val cacheJob: ClipCacheJob? = null
)

private fun MediaItemEntity.toFeedClip(): YouTubeFeedClip = YouTubeFeedClip(
    id = id,
    title = title,
    channelName = channelName,
    sourceUrl = sourceUrl,
    directStreamUrl = directStreamUrl,
    embedUrl = embedUrl,
    platformName = platformName,
    youtubeVideoId = youtubeVideoId,
    thumbnailUrl = thumbnailUrl,
    durationSeconds = durationSeconds,
    isDirectDownloadable = !directStreamUrl.isNullOrBlank()
)

data class WatchUiState(
    val searchOrUrlInput: String = "",
    val activeSearchQuery: String = "",
    val isLoadingFeed: Boolean = false,
    val isResolvingUrl: Boolean = false,
    val isSearchingYouTube: Boolean = false,
    val isResolvingActiveStream: Boolean = false,
    val activeStreamUserAgent: String? = null,
    val activeStreamCookieHeader: String? = null,
    val activeStreamBlockReason: String? = null,
    val activeStreamRequiresSignIn: Boolean = false,
    val isYouTubeSignedIn: Boolean = false,
    val autoPlayRequestNonce: Long = 0L,
    val searchResults: List<YouTubeFeedClip> = emptyList(),
    val searchError: String? = null,
    val feedClips: List<YouTubeFeedClip> = emptyList(),
    val openAccessClips: List<YouTubeFeedClip> = emptyList(),
    val activeClip: YouTubeFeedClip? = null,
    val feedError: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private var searchJob: Job? = null
    private var streamResolveJob: Job? = null

    private val database = AppDatabase.getInstance(application)
    private val repository = MediaRepository(application, database.mediaDao())
    private val prefsRepository = UserPreferencesRepository(application)
    private val feedService = YouTubeFeedService()
    private val webViewExtractor = WebViewStreamExtractor(application, feedService)
    private val audioExtractor = AudioExtractor(application)

    private val batchCacheManager = BatchCacheManager(
        context = application,
        repository = repository,
        mediaDao = database.mediaDao(),
        feedService = feedService,
        webViewExtractor = webViewExtractor,
        audioExtractor = audioExtractor,
        scope = viewModelScope,
        onNotify = { message -> _snackbarEvents.tryEmit(message) },
        getAudioQualityKbps = { userSettings.value.audioQualityKbps },
        maxConcurrent = 3
    )

    val cacheJobs: StateFlow<Map<String, ClipCacheJob>> = batchCacheManager.jobs

    val playbackController = OfflinePlaybackController(
        context = application,
        scope = viewModelScope,
        onPersistPosition = { id, pos -> repository.updatePlaybackPosition(id, pos) },
        onPlaybackError = { message -> _snackbarEvents.tryEmit(message) }
    )

    val playerState: StateFlow<OfflinePlayerState> = playbackController.state

    val userSettings: StateFlow<UserSettings> = prefsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())

    val allMedia: StateFlow<List<MediaItemEntity>> = repository.allMedia
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val watchedClips: StateFlow<List<MediaItemEntity>> = repository.watchedClips
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val offlineVideos: StateFlow<List<MediaItemEntity>> = repository.offlineVideos
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val offlineAudio: StateFlow<List<MediaItemEntity>> = repository.offlineAudio
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val playlistsWithItems: StateFlow<List<PlaylistWithItems>> = repository.playlistsWithItems
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val foldersWithContent: StateFlow<List<FolderWithContent>> = repository.foldersWithContent
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _watchState = MutableStateFlow(
        WatchUiState(openAccessClips = feedService.getOpenAccessDirectClips())
    )
    val watchState: StateFlow<WatchUiState> = _watchState.asStateFlow()

    private val _cachedSearchQuery = MutableStateFlow("")
    val cachedSearchQuery: StateFlow<String> = _cachedSearchQuery.asStateFlow()

    val cachedClips: StateFlow<List<CachedClipUiItem>> = combine(
        AppCache.cacheUpdates,
        allMedia,
        _watchState,
        batchCacheManager.jobs
    ) { _, mediaList, watch, activeJobMap ->
        val appContext = getApplication<Application>()
        val savedById = mediaList.associateBy { it.id }
        val candidates = linkedMapOf<String, YouTubeFeedClip>()
        watch.activeClip?.let { candidates[it.id] = it }
        watch.searchResults.forEach { candidates.putIfAbsent(it.id, it) }
        watch.openAccessClips.forEach { candidates.putIfAbsent(it.id, it) }
        watch.feedClips.forEach { candidates.putIfAbsent(it.id, it) }
        activeJobMap.keys.forEach { jobId ->
            batchCacheManager.getClipForJob(jobId)?.let { candidates.putIfAbsent(jobId, it) }
        }
        mediaList.forEach { entity ->
            candidates.putIfAbsent(entity.id, entity.toFeedClip())
        }

        candidates.values.mapNotNull { clip ->
            val saved = savedById[clip.id]
            val job = activeJobMap[clip.id]
            val streamHint = clip.directStreamUrl ?: saved?.directStreamUrl
            val status = AppCache.getClipCacheStatus(
                context = appContext,
                clipId = clip.id,
                directStreamUrl = streamHint,
                youtubeVideoId = clip.youtubeVideoId ?: saved?.youtubeVideoId
            )
            if (status.isInCache || job != null) {
                CachedClipUiItem(
                    clip = clip,
                    savedEntity = saved,
                    cacheStatus = status,
                    cacheJob = job
                )
            } else {
                null
            }
        }.sortedWith(
            compareByDescending<CachedClipUiItem> { it.cacheJob?.isActive == true }
                .thenByDescending { it.cacheStatus.isFullyCached }
                .thenByDescending { it.savedEntity?.isOfflineVideoAvailable == true }
                .thenByDescending { it.cacheStatus.cachedBytes }
        )
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _watchBatchMode = MutableStateFlow(false)
    val watchBatchMode: StateFlow<Boolean> = _watchBatchMode.asStateFlow()

    private val _selectedWatchBatchIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedWatchBatchIds: StateFlow<Set<String>> = _selectedWatchBatchIds.asStateFlow()

    private val _libraryFilter = MutableStateFlow(LibraryFilter.ALL)
    val libraryFilter: StateFlow<LibraryFilter> = _libraryFilter.asStateFlow()

    private val _librarySearch = MutableStateFlow("")
    val librarySearch: StateFlow<String> = _librarySearch.asStateFlow()

    private val _selectedBatchIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedBatchIds: StateFlow<Set<String>> = _selectedBatchIds.asStateFlow()

    private val _openedFolderId = MutableStateFlow<Long?>(null)
    val openedFolder: StateFlow<FolderWithContent?> = combine(
        foldersWithContent,
        _openedFolderId
    ) { folders, id ->
        if (id == null) null else folders.find { it.folder.id == id }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val openedFolderOrderedItems: StateFlow<List<MediaItemEntity>> = _openedFolderId
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList()) else repository.observeOrderedFolderItems(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _openedPlaylistId = MutableStateFlow<Long?>(null)
    val openedPlaylist: StateFlow<PlaylistWithItems?> = combine(
        playlistsWithItems,
        _openedPlaylistId
    ) { playlists, id ->
        if (id == null) null else playlists.find { it.playlist.id == id }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val openedPlaylistOrderedItems: StateFlow<List<MediaItemEntity>> = _openedPlaylistId
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList()) else repository.observeOrderedPlaylistItems(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _playlistPickerMediaIds = MutableStateFlow<List<String>?>(null)
    val playlistPickerMediaIds: StateFlow<List<String>?> = _playlistPickerMediaIds.asStateFlow()

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    init {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { AppCache.getInstance(getApplication()) }
        }
        refreshFeeds()
    }

    fun refreshFeeds() {
        viewModelScope.launch {
            val signedIn = feedService.isYouTubeSignedIn()
            _watchState.update { it.copy(isLoadingFeed = true, feedError = null, isYouTubeSignedIn = signedIn) }
            val rssClips = feedService.fetchCuratedYouTubeFeeds()
            val openAccess = feedService.getOpenAccessDirectClips()
            _watchState.update { state ->
                val defaultActive = state.activeClip ?: rssClips.firstOrNull() ?: openAccess.firstOrNull()
                state.copy(
                    isLoadingFeed = false,
                    feedClips = rssClips,
                    openAccessClips = openAccess,
                    activeClip = defaultActive,
                    feedError = if (rssClips.isEmpty()) "Offline or unable to reach YouTube feeds. Open-access offline streams & your library remain ready." else null
                )
            }
        }
    }

    fun updateSearchOrUrlInput(value: String) {
        _watchState.update { state ->
            if (value.isBlank()) {
                searchJob?.cancel()
                state.copy(
                    searchOrUrlInput = value,
                    activeSearchQuery = "",
                    isSearchingYouTube = false,
                    searchResults = emptyList(),
                    searchError = null
                )
            } else {
                state.copy(searchOrUrlInput = value)
            }
        }
    }

    fun clearYouTubeSearch() {
        searchJob?.cancel()
        _watchState.update {
            it.copy(
                searchOrUrlInput = "",
                activeSearchQuery = "",
                isSearchingYouTube = false,
                searchResults = emptyList(),
                searchError = null
            )
        }
    }

    fun submitSearchOrUrl() {
        val raw = _watchState.value.searchOrUrlInput.trim()
        if (raw.isBlank()) {
            clearYouTubeSearch()
            return
        }

        val looksLikeUrlOrId = feedService.looksLikeUrl(raw) ||
            feedService.extractYouTubeId(raw) != null

        if (looksLikeUrlOrId) {
            resolveAndWatchUrl(raw)
        } else {
            searchYouTube(raw)
        }
    }

    fun searchYouTube(query: String = _watchState.value.searchOrUrlInput.trim()) {
        val cleaned = query.trim()
        if (cleaned.isBlank()) return
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _watchState.update {
                it.copy(
                    searchOrUrlInput = cleaned,
                    activeSearchQuery = cleaned,
                    isSearchingYouTube = true,
                    searchError = null
                )
            }
            val results = feedService.searchYouTube(cleaned)
            _watchState.update {
                it.copy(
                    isSearchingYouTube = false,
                    searchResults = results,
                    searchError = if (results.isEmpty()) {
                        "No YouTube results found for \"$cleaned\". Check your internet connection or try different keywords."
                    } else null
                )
            }
        }
    }

    fun resolveAndWatchUrl(url: String) {
        viewModelScope.launch {
            _watchState.update { it.copy(isResolvingUrl = true) }
            val resolved = feedService.resolveInputUrl(url)
            _watchState.update { it.copy(isResolvingUrl = false) }
            if (resolved != null) {
                watchClip(resolved)
                val statusHint = if (resolved.directStreamUrl != null) {
                    "Loaded ${resolved.platformName}: ready to watch & download"
                } else {
                    "Loaded ${resolved.platformName}: ${resolved.title}"
                }
                _snackbarEvents.tryEmit(statusHint)
            } else {
                _snackbarEvents.tryEmit("Enter a valid video link (YouTube, Vimeo, Streamable, Archive.org, MP4/MP3, or web URL)")
            }
        }
    }

    fun onStreamCaptured(
        clipId: String,
        streamUrl: String,
        userAgent: String? = null,
        cookieHeader: String? = null
    ) {
        val sanitized = sanitizeCapturedStreamUrl(streamUrl) ?: return
        val appContext = getApplication<Application>()
        val isGoogleVideo = sanitized.contains("googlevideo.com", ignoreCase = true)
        val effectiveUa = userAgent ?: if (isGoogleVideo) YouTubeFeedService.MOBILE_USER_AGENT else null
        val effectiveCookie = cookieHeader ?: if (isGoogleVideo) feedService.getYouTubeCookieHeader() else null
        val activeBefore = _watchState.value.activeClip
        val youtubeId = if (activeBefore?.id == clipId) activeBefore.youtubeVideoId else null

        AppCache.registerClipStream(
            context = appContext,
            clipId = clipId,
            streamUrl = sanitized,
            youtubeVideoId = youtubeId,
            userAgent = effectiveUa,
            cookieHeader = effectiveCookie
        )

        _watchState.update { state ->
            val active = state.activeClip
            if (active != null && active.id == clipId && active.directStreamUrl.isNullOrBlank()) {
                state.copy(
                    activeClip = active.copy(
                        directStreamUrl = sanitized,
                        isDirectDownloadable = true
                    ),
                    activeStreamUserAgent = effectiveUa ?: state.activeStreamUserAgent,
                    activeStreamCookieHeader = effectiveCookie ?: state.activeStreamCookieHeader,
                    activeStreamBlockReason = null,
                    activeStreamRequiresSignIn = false,
                    isResolvingActiveStream = false
                )
            } else {
                state
            }
        }
        if (!isGoogleVideo) {
            viewModelScope.launch {
                repository.updateCapturedStreamUrl(clipId, sanitized)
            }
        }
    }

    fun watchClip(clip: YouTubeFeedClip) {
        streamResolveJob?.cancel()
        val sanitizedClip = if (!clip.youtubeVideoId.isNullOrBlank() &&
            clip.directStreamUrl?.contains("googlevideo.com", ignoreCase = true) == true
        ) {
            clip.copy(directStreamUrl = null)
        } else {
            clip
        }
        val needsResolve = !sanitizedClip.youtubeVideoId.isNullOrBlank() && sanitizedClip.directStreamUrl.isNullOrBlank()
        _watchState.update {
            it.copy(
                activeClip = sanitizedClip,
                activeStreamUserAgent = null,
                activeStreamCookieHeader = null,
                activeStreamBlockReason = null,
                activeStreamRequiresSignIn = false,
                isResolvingActiveStream = needsResolve,
                autoPlayRequestNonce = it.autoPlayRequestNonce + 1L
            )
        }
        viewModelScope.launch {
            repository.saveOrMarkWatched(sanitizedClip)
        }
        if (needsResolve) {
            resolveActiveYouTubeStream(sanitizedClip)
        }
    }

    fun ensureActiveStreamResolved(clip: YouTubeFeedClip) {
        val videoId = clip.youtubeVideoId ?: return
        if (!clip.directStreamUrl.isNullOrBlank() || _watchState.value.isResolvingActiveStream) return
        streamResolveJob?.cancel()
        _watchState.update {
            it.copy(
                isResolvingActiveStream = true,
                activeStreamBlockReason = null,
                activeStreamRequiresSignIn = false
            )
        }
        resolveActiveYouTubeStream(clip.copy(youtubeVideoId = videoId))
    }

    fun refreshYouTubeSignInStatus() {
        val signedIn = feedService.isYouTubeSignedIn()
        val currentClip = _watchState.value.activeClip
        _watchState.update {
            it.copy(
                isYouTubeSignedIn = signedIn,
                activeStreamBlockReason = null,
                activeStreamRequiresSignIn = false
            )
        }
        if (signedIn && currentClip != null && !currentClip.youtubeVideoId.isNullOrBlank()) {
            val cleared = currentClip.copy(directStreamUrl = null)
            _watchState.update {
                it.copy(
                    activeClip = cleared,
                    isResolvingActiveStream = true,
                    autoPlayRequestNonce = it.autoPlayRequestNonce + 1L
                )
            }
            resolveActiveYouTubeStream(cleared)
            _snackbarEvents.tryEmit("Signed in to YouTube — reloading video stream")
        }
    }

    fun signOutYouTube() {
        feedService.signOutYouTube()
        _watchState.update {
            it.copy(
                isYouTubeSignedIn = false,
                activeStreamCookieHeader = null
            )
        }
        _snackbarEvents.tryEmit("Signed out of YouTube session")
    }

    private fun resolveActiveYouTubeStream(clip: YouTubeFeedClip) {
        val videoId = clip.youtubeVideoId ?: return
        streamResolveJob = viewModelScope.launch {
            val appContext = getApplication<Application>()
            val cacheStatus = AppCache.getClipCacheStatus(
                context = appContext,
                clipId = clip.id,
                directStreamUrl = clip.directStreamUrl,
                youtubeVideoId = videoId
            )
            val cachedUrl = AppCache.getRegisteredStreamUrl(appContext, clip.id)

            var resolvedResult: YouTubeFeedService.PlaybackResolutionResult =
                if (!cachedUrl.isNullOrBlank() &&
                    isProgressiveVideoPlaybackUrl(cachedUrl) &&
                    isStreamUrlUnexpired(cachedUrl)
                ) {
                    YouTubeFeedService.PlaybackResolutionResult.Stream(
                        url = cachedUrl,
                        isHls = false,
                        userAgent = AppCache.getRegisteredUserAgent(appContext, clip.id)
                            ?: YouTubeFeedService.MOBILE_USER_AGENT,
                        cookieHeader = AppCache.getRegisteredCookieHeader(appContext, clip.id)
                            ?: feedService.getYouTubeCookieHeader()
                    )
                } else {
                    feedService.resolveYouTubePlaybackUrl(videoId)
                }

            if (resolvedResult is YouTubeFeedService.PlaybackResolutionResult.Blocked) {
                val webResult = webViewExtractor.extractStream(videoId)
                if (webResult is YouTubeFeedService.PlaybackResolutionResult.Stream) {
                    resolvedResult = webResult
                } else if (cacheStatus.isFullyCached && !cachedUrl.isNullOrBlank()) {
                    resolvedResult = YouTubeFeedService.PlaybackResolutionResult.Stream(
                        url = cachedUrl,
                        isHls = false,
                        userAgent = AppCache.getRegisteredUserAgent(appContext, clip.id),
                        cookieHeader = AppCache.getRegisteredCookieHeader(appContext, clip.id)
                    )
                } else if (webResult is YouTubeFeedService.PlaybackResolutionResult.Blocked) {
                    resolvedResult = webResult
                }
            }

            if (resolvedResult is YouTubeFeedService.PlaybackResolutionResult.Stream &&
                !resolvedResult.isHls
            ) {
                AppCache.registerClipStream(
                    context = appContext,
                    clipId = clip.id,
                    streamUrl = resolvedResult.url,
                    youtubeVideoId = videoId,
                    userAgent = resolvedResult.userAgent,
                    cookieHeader = resolvedResult.cookieHeader ?: feedService.getYouTubeCookieHeader()
                )
            }

            _watchState.update { state ->
                val current = state.activeClip
                if (current != null && current.id == clip.id) {
                    when (val finalRes = resolvedResult) {
                        is YouTubeFeedService.PlaybackResolutionResult.Stream -> state.copy(
                            activeClip = current.copy(
                                directStreamUrl = finalRes.url,
                                isDirectDownloadable = !finalRes.isHls
                            ),
                            activeStreamUserAgent = finalRes.userAgent,
                            activeStreamCookieHeader = finalRes.cookieHeader,
                            activeStreamBlockReason = null,
                            activeStreamRequiresSignIn = false,
                            isResolvingActiveStream = false
                        )
                        is YouTubeFeedService.PlaybackResolutionResult.Blocked -> state.copy(
                            activeStreamBlockReason = finalRes.reason,
                            activeStreamRequiresSignIn = finalRes.requiresSignIn,
                            isResolvingActiveStream = false
                        )
                    }
                } else {
                    state
                }
            }
        }
    }

    fun watchSavedEntity(item: MediaItemEntity) {
        val videoExists = item.localVideoPath?.let { File(it).let { f -> f.exists() && f.length() > 0L } } == true
        if (videoExists) {
            playbackController.playItem(item, audioOnly = false, openFullPlayer = true)
            return
        }
        val audioExists = item.localAudioPath?.let { File(it).let { f -> f.exists() && f.length() > 0L } } == true
        if (audioExists) {
            playbackController.playItem(item, audioOnly = true, openFullPlayer = true)
            return
        }
        val cleanDirectUrl = if (!item.youtubeVideoId.isNullOrBlank()) null else item.directStreamUrl
        val clip = YouTubeFeedClip(
            id = item.id,
            title = item.title,
            channelName = item.channelName,
            sourceUrl = item.sourceUrl,
            directStreamUrl = cleanDirectUrl,
            embedUrl = item.embedUrl,
            platformName = item.platformName,
            youtubeVideoId = item.youtubeVideoId,
            thumbnailUrl = item.thumbnailUrl,
            durationSeconds = item.durationSeconds,
            isDirectDownloadable = !cleanDirectUrl.isNullOrBlank()
        )
        watchClip(clip)
    }

    fun notifyMessage(message: String) {
        _snackbarEvents.tryEmit(message)
    }

    fun setCachedSearchQuery(query: String) {
        _cachedSearchQuery.value = query
    }

    fun toggleWatchBatchMode() {
        val next = !_watchBatchMode.value
        _watchBatchMode.value = next
        if (!next) {
            _selectedWatchBatchIds.value = emptySet()
        }
    }

    fun toggleWatchBatchSelection(clipId: String) {
        _selectedWatchBatchIds.update { current ->
            if (clipId in current) current - clipId else current + clipId
        }
    }

    fun selectAllWatchBatchClips(clipIds: List<String>) {
        _selectedWatchBatchIds.value = clipIds.toSet()
    }

    fun clearWatchBatchSelection() {
        _selectedWatchBatchIds.value = emptySet()
    }

    fun cacheClip(
        clip: YouTubeFeedClip,
        autoSaveToStorage: Boolean = true,
        autoExtractAudio: Boolean = userSettings.value.autoExtractAudioOnDownload
    ) {
        val started = batchCacheManager.enqueueClips(
            clips = listOf(clip),
            autoSaveToStorage = autoSaveToStorage,
            autoExtractAudio = autoExtractAudio
        )
        if (started > 0) {
            _snackbarEvents.tryEmit("Caching \"${clip.title}\" in background...")
        }
    }

    fun cacheClipsBatch(
        clips: List<YouTubeFeedClip>,
        autoSaveToStorage: Boolean = true,
        autoExtractAudio: Boolean = userSettings.value.autoExtractAudioOnDownload
    ) {
        if (clips.isEmpty()) return
        val started = batchCacheManager.enqueueClips(
            clips = clips,
            autoSaveToStorage = autoSaveToStorage,
            autoExtractAudio = autoExtractAudio
        )
        _selectedWatchBatchIds.value = emptySet()
        _watchBatchMode.value = false
        if (started > 0) {
            val suffix = when {
                autoSaveToStorage && autoExtractAudio -> " (auto-save + audio)"
                autoSaveToStorage -> " (auto-save to storage)"
                else -> ""
            }
            _snackbarEvents.tryEmit("Simultaneous caching started for $started clips$suffix")
        } else {
            _snackbarEvents.tryEmit("Selected clips are already caching")
        }
    }

    fun cancelCacheJob(clipId: String) {
        batchCacheManager.cancelClip(clipId)
        _snackbarEvents.tryEmit("Cancelled caching")
    }

    fun cancelAllCacheJobs() {
        batchCacheManager.cancelAllActive()
        _snackbarEvents.tryEmit("Cancelled active cache jobs")
    }

    fun saveClipFromCache(clip: YouTubeFeedClip, extractAudioAfter: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            val context = getApplication<Application>()
            val existing = repository.getMediaById(clip.id)
            val existingVideoFile = existing?.localVideoPath?.let(::File)
            if (existingVideoFile != null && existingVideoFile.exists() && existingVideoFile.length() > 0L) {
                if (extractAudioAfter) {
                    extractAudioFromItem(existing)
                } else {
                    _snackbarEvents.tryEmit("Already downloaded from cache: \"${clip.title}\"")
                }
                return@launch
            }

            val streamHint = clip.directStreamUrl ?: existing?.directStreamUrl
            val status = AppCache.getClipCacheStatus(
                context = context,
                clipId = clip.id,
                directStreamUrl = streamHint,
                youtubeVideoId = clip.youtubeVideoId ?: existing?.youtubeVideoId
            )

            if (!status.isInCache) {
                _snackbarEvents.tryEmit("Clip is not cached yet. Tap Cache or Watch to cache it.")
                return@launch
            }
            if (!status.isFullyCached) {
                _snackbarEvents.tryEmit("Clip is ${status.progressPercent}% cached. Finish caching before exporting.")
                return@launch
            }

            val videosDir = File(context.filesDir, "offline_videos").apply { mkdirs() }
            val outFile = File(videosDir, "offline_video_${clip.id}.mp4")
            val exported = AppCache.exportCachedClipToFile(
                context = context,
                clipId = clip.id,
                outFile = outFile,
                directStreamUrl = streamHint,
                youtubeVideoId = clip.youtubeVideoId ?: existing?.youtubeVideoId
            )

            if (exported && outFile.exists() && outFile.length() > 0L) {
                val entity = repository.prepareForDownload(
                    clip = clip,
                    downloadType = DownloadMediaType.VIDEO,
                    scheduledTimeMillis = null
                )
                database.mediaDao().updateDownloadProgress(
                    id = entity.id,
                    status = DownloadStatus.COMPLETED,
                    progress = 100,
                    downloadedBytes = outFile.length(),
                    totalBytes = outFile.length(),
                    localVideoPath = outFile.absolutePath,
                    localAudioPath = entity.localAudioPath,
                    errorMessage = null
                )
                _snackbarEvents.tryEmit("Downloaded from cache: \"${clip.title}\"")
                if (extractAudioAfter || userSettings.value.autoExtractAudioOnDownload) {
                    val updated = repository.getMediaById(entity.id)
                    if (updated != null && !updated.isOfflineAudioAvailable) {
                        extractAudioFromItem(updated)
                    }
                }
            } else {
                _snackbarEvents.tryEmit("Could not export cached video. Re-cache the clip and try again.")
            }
        }
    }

    fun extractAudioFromClip(clip: YouTubeFeedClip) {
        viewModelScope.launch {
            val existing = repository.getMediaById(clip.id)
            val audioFileOk = existing?.localAudioPath?.let { File(it).let { f -> f.exists() && f.length() > 0L } } == true
            val videoFileOk = existing?.localVideoPath?.let { File(it).let { f -> f.exists() && f.length() > 0L } } == true
            when {
                audioFileOk && existing != null -> {
                    playbackController.playItem(existing, audioOnly = true)
                }
                videoFileOk && existing != null -> {
                    extractAudioFromItem(existing)
                }
                else -> {
                    saveClipFromCache(clip, extractAudioAfter = true)
                }
            }
        }
    }

    fun removeClipFromCache(clip: YouTubeFeedClip) {
        viewModelScope.launch(Dispatchers.IO) {
            batchCacheManager.cancelClip(clip.id)
            val context = getApplication<Application>()
            val existing = repository.getMediaById(clip.id)
            AppCache.removeClipFromCache(
                context = context,
                clipId = clip.id,
                directStreamUrl = clip.directStreamUrl ?: existing?.directStreamUrl,
                youtubeVideoId = clip.youtubeVideoId ?: existing?.youtubeVideoId
            )
            _snackbarEvents.tryEmit("Removed \"${clip.title}\" from stream cache")
        }
    }

    fun clearAllCache() {
        viewModelScope.launch(Dispatchers.IO) {
            batchCacheManager.cancelAllActive()
            batchCacheManager.clearFinishedJobs()
            AppCache.clearAllCache(getApplication<Application>())
            _snackbarEvents.tryEmit("Cleared stream cache")
        }
    }

    fun extractAudioFromItem(item: MediaItemEntity) {
        viewModelScope.launch {
            val appContext = getApplication<Application>()
            var videoPath = item.localVideoPath
            var videoFile = videoPath?.let(::File)

            if (videoFile == null || !videoFile.exists() || videoFile.length() == 0L) {
                val status = AppCache.getClipCacheStatus(
                    context = appContext,
                    clipId = item.id,
                    directStreamUrl = item.directStreamUrl,
                    youtubeVideoId = item.youtubeVideoId
                )
                if (status.isFullyCached) {
                    val videosDir = File(appContext.filesDir, "offline_videos").apply { mkdirs() }
                    val restored = File(videosDir, "offline_video_${item.id}.mp4")
                    val ok = kotlinx.coroutines.withContext(Dispatchers.IO) {
                        AppCache.exportCachedClipToFile(
                            context = appContext,
                            clipId = item.id,
                            outFile = restored,
                            directStreamUrl = item.directStreamUrl,
                            youtubeVideoId = item.youtubeVideoId
                        )
                    }
                    if (ok && restored.exists() && restored.length() > 0L) {
                        videoPath = restored.absolutePath
                        videoFile = restored
                        database.mediaDao().updateDownloadProgress(
                            id = item.id,
                            status = DownloadStatus.COMPLETED,
                            progress = 100,
                            downloadedBytes = restored.length(),
                            totalBytes = restored.length(),
                            localVideoPath = restored.absolutePath,
                            localAudioPath = item.localAudioPath,
                            errorMessage = null
                        )
                    }
                }
            }

            if (videoPath.isNullOrBlank() || videoFile == null || !videoFile.exists() || videoFile.length() == 0L) {
                _snackbarEvents.tryEmit("Download the video from cache first to convert to audio")
                return@launch
            }
            val bitrate = userSettings.value.audioQualityKbps
            repository.updateAudioExtraction(
                id = item.id,
                status = ExtractionStatus.EXTRACTING,
                progress = 5,
                localAudioPath = null,
                bitrateKbps = bitrate
            )
            var lastReportedPct = 5
            when (
                val res = audioExtractor.extractHighQualityAudio(
                    inputVideoPath = videoPath,
                    outputFileName = item.id,
                    bitrateKbps = bitrate,
                    title = item.title,
                    artist = item.channelName,
                    onProgress = { pct ->
                        if (pct != lastReportedPct) {
                            lastReportedPct = pct
                            viewModelScope.launch {
                                repository.updateAudioExtraction(
                                    id = item.id,
                                    status = ExtractionStatus.EXTRACTING,
                                    progress = pct,
                                    localAudioPath = null,
                                    bitrateKbps = bitrate
                                )
                            }
                        }
                    }
                )
            ) {
                is AudioExtractionResult.Success -> {
                    repository.updateAudioExtraction(
                        id = item.id,
                        status = ExtractionStatus.COMPLETED,
                        progress = 100,
                        localAudioPath = res.outputPath,
                        bitrateKbps = bitrate
                    )
                    _snackbarEvents.tryEmit("Extracted $bitrate kbps MP3 for \"${item.title}\"")
                }
                is AudioExtractionResult.Failure -> {
                    repository.updateAudioExtraction(
                        id = item.id,
                        status = ExtractionStatus.FAILED,
                        progress = 0,
                        localAudioPath = null,
                        bitrateKbps = bitrate,
                        errorMessage = res.reason
                    )
                    _snackbarEvents.tryEmit("Audio extraction failed: ${res.reason}")
                }
            }
        }
    }

    fun exportAudioToDeviceMusic(item: MediaItemEntity) {
        val audioPath = item.localAudioPath ?: return
        viewModelScope.launch {
            audioExtractor.exportAudioToDeviceMusic(audioPath, item.title)
                .onSuccess {
                    _snackbarEvents.tryEmit("Saved audio to Music/OfflineYouTube")
                }
                .onFailure { err ->
                    _snackbarEvents.tryEmit("Export failed: ${err.localizedMessage}")
                }
        }
    }

    fun exportVideoToDeviceMovies(item: MediaItemEntity) {
        val videoPath = item.localVideoPath ?: return
        viewModelScope.launch {
            MediaExportHelper.exportVideoToDeviceMovies(getApplication(), videoPath, item.title)
                .onSuccess {
                    _snackbarEvents.tryEmit("Saved video to Movies/OfflineYouTube")
                }
                .onFailure { err ->
                    _snackbarEvents.tryEmit("Export failed: ${err.localizedMessage}")
                }
        }
    }

    fun shareMediaItem(item: MediaItemEntity, audioOnly: Boolean) {
        val path = if (audioOnly) item.localAudioPath else item.localVideoPath
        if (path.isNullOrBlank()) {
            _snackbarEvents.tryEmit(
                if (audioOnly) "Extract audio first before sharing." else "Download video first before sharing."
            )
            return
        }
        MediaExportHelper.shareOfflineMedia(
            context = getApplication(),
            filePath = path,
            title = item.title,
            isAudio = audioOnly
        ).onFailure { err ->
            _snackbarEvents.tryEmit("Share failed: ${err.localizedMessage}")
        }
    }

    fun importLocalMedia(uri: Uri) {
        viewModelScope.launch {
            runCatching { repository.importLocalMediaUri(uri) }
                .onSuccess { imported ->
                    _snackbarEvents.tryEmit("Imported \"${imported.title}\" to offline library")
                }
                .onFailure { err ->
                    _snackbarEvents.tryEmit("Import failed: ${err.localizedMessage}")
                }
        }
    }

    // Library Filter & Batch Selection
    fun setLibraryFilter(filter: LibraryFilter) {
        _libraryFilter.value = filter
        if (filter == LibraryFilter.PLAYLISTS) {
            clearBatchSelection()
        }
    }

    fun setLibrarySearch(query: String) {
        _librarySearch.value = query
    }

    fun toggleBatchItemSelection(id: String) {
        _selectedBatchIds.update { current ->
            if (id in current) current - id else current + id
        }
    }

    fun selectAllBatchItems(ids: List<String>) {
        _selectedBatchIds.value = ids.toSet()
    }

    fun clearBatchSelection() {
        _selectedBatchIds.value = emptySet()
    }


    fun batchExtractAudioSelected() {
        val ids = _selectedBatchIds.value.toList()
        if (ids.isEmpty()) return
        clearBatchSelection()
        viewModelScope.launch {
            var started = 0
            ids.forEach { id ->
                val item = repository.getMediaById(id)
                if (item != null && item.isOfflineVideoAvailable && !item.isOfflineAudioAvailable) {
                    started++
                    extractAudioFromItem(item)
                }
            }
            if (started == 0) {
                _snackbarEvents.tryEmit("Select downloaded videos without audio yet")
            }
        }
    }

    fun batchDeleteSelected() {
        val ids = _selectedBatchIds.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            ids.forEach { repository.deleteOfflineMedia(it) }
            clearBatchSelection()
            _snackbarEvents.tryEmit("Removed ${ids.size} items from offline library")
        }
    }

    fun deleteMediaItem(id: String) {
        viewModelScope.launch {
            if (playerState.value.currentItem?.id == id) {
                playbackController.stopAndClear()
            }
            repository.deleteOfflineMedia(id)
            _snackbarEvents.tryEmit("Deleted from offline storage")
        }
    }

    // Folders & Playlists
    fun openFolderDetail(folderId: Long?) {
        _openedFolderId.value = folderId
        if (folderId != null) {
            _openedPlaylistId.value = null
        }
    }

    fun createFolder(
        name: String,
        description: String = "",
        iconKey: String = "folder",
        assignMediaIds: List<String> = emptyList()
    ) {
        if (name.isBlank()) return
        viewModelScope.launch {
            val folderId = repository.createFolder(name, description, iconKey)
            assignMediaIds.forEach { repository.addMediaToFolder(folderId, it) }
            _playlistPickerMediaIds.value = null
            clearBatchSelection()
            _snackbarEvents.tryEmit("Created folder \"$name\"")
        }
    }

    fun renameFolder(folderId: Long, name: String, description: String = "", iconKey: String = "folder") {
        if (name.isBlank()) return
        viewModelScope.launch {
            repository.renameFolder(folderId, name, description, iconKey)
            _snackbarEvents.tryEmit("Folder updated")
        }
    }

    fun deleteFolder(folderId: Long) {
        viewModelScope.launch {
            if (_openedFolderId.value == folderId) {
                _openedFolderId.value = null
            }
            repository.deleteFolder(folderId)
            _snackbarEvents.tryEmit("Folder deleted (clips kept in library)")
        }
    }

    fun assignMediaToFolder(folderId: Long, mediaIds: List<String>) {
        if (mediaIds.isEmpty()) return
        viewModelScope.launch {
            mediaIds.forEach { repository.addMediaToFolder(folderId, it) }
            _playlistPickerMediaIds.value = null
            clearBatchSelection()
            _snackbarEvents.tryEmit(
                if (mediaIds.size == 1) "Filed clip into folder" else "Filed ${mediaIds.size} clips into folder"
            )
        }
    }

    fun removeMediaFromFolder(folderId: Long, mediaId: String) {
        viewModelScope.launch {
            repository.removeMediaFromFolder(folderId, mediaId)
        }
    }

    fun moveFolderTrackOrder(folderId: Long, mediaId: String, moveUp: Boolean) {
        viewModelScope.launch {
            repository.moveMediaOrderInFolder(folderId, mediaId, moveUp)
        }
    }

    fun openPlaylistDetail(playlistId: Long?) {
        _openedPlaylistId.value = playlistId
    }

    fun showPlaylistPickerForClip(clip: YouTubeFeedClip) {
        viewModelScope.launch {
            repository.saveOrMarkWatched(clip)
            _playlistPickerMediaIds.value = listOf(clip.id)
        }
    }

    fun showPlaylistPickerForIds(ids: List<String>) {
        if (ids.isNotEmpty()) {
            _playlistPickerMediaIds.value = ids
        }
    }

    fun dismissPlaylistPicker() {
        _playlistPickerMediaIds.value = null
    }

    fun createPlaylist(
        name: String,
        description: String = "",
        folderId: Long? = null,
        assignMediaIds: List<String> = emptyList()
    ) {
        if (name.isBlank()) return
        viewModelScope.launch {
            val playlistId = repository.createPlaylist(name, description, folderId)
            assignMediaIds.forEach { repository.addMediaToPlaylist(playlistId, it) }
            _playlistPickerMediaIds.value = null
            clearBatchSelection()
            _snackbarEvents.tryEmit("Created playlist \"$name\"")
        }
    }

    fun assignMediaToPlaylist(playlistId: Long, mediaIds: List<String>) {
        if (mediaIds.isEmpty()) return
        viewModelScope.launch {
            mediaIds.forEach { repository.addMediaToPlaylist(playlistId, it) }
            _playlistPickerMediaIds.value = null
            clearBatchSelection()
            _snackbarEvents.tryEmit(
                if (mediaIds.size == 1) "Added to playlist" else "Added ${mediaIds.size} clips to playlist"
            )
        }
    }

    fun renamePlaylist(playlistId: Long, name: String, description: String = "", folderId: Long? = null) {
        if (name.isBlank()) return
        viewModelScope.launch {
            repository.renamePlaylist(playlistId, name, description, folderId)
            _snackbarEvents.tryEmit("Playlist updated")
        }
    }

    fun movePlaylistToFolder(playlistId: Long, folderId: Long?) {
        viewModelScope.launch {
            repository.movePlaylistToFolder(playlistId, folderId)
            _snackbarEvents.tryEmit(
                if (folderId == null) "Moved playlist to root" else "Moved playlist into folder"
            )
        }
    }

    fun deletePlaylist(playlistId: Long) {
        viewModelScope.launch {
            if (_openedPlaylistId.value == playlistId) {
                _openedPlaylistId.value = null
            }
            repository.deletePlaylist(playlistId)
            _snackbarEvents.tryEmit("Playlist deleted")
        }
    }

    fun removeMediaFromPlaylist(playlistId: Long, mediaId: String) {
        viewModelScope.launch {
            repository.removeMediaFromPlaylist(playlistId, mediaId)
        }
    }

    fun movePlaylistTrackOrder(playlistId: Long, mediaId: String, moveUp: Boolean) {
        viewModelScope.launch {
            repository.moveMediaOrderInPlaylist(playlistId, mediaId, moveUp)
        }
    }

    // Theme & Settings
    fun cycleThemePreference() {
        viewModelScope.launch {
            val next = when (userSettings.value.themePreference) {
                ThemePreference.SYSTEM -> ThemePreference.DARK
                ThemePreference.DARK -> ThemePreference.LIGHT
                ThemePreference.LIGHT -> ThemePreference.SYSTEM
            }
            prefsRepository.setThemePreference(next)
        }
    }

    fun setThemePreference(theme: ThemePreference) {
        viewModelScope.launch { prefsRepository.setThemePreference(theme) }
    }

    fun setAudioQualityKbps(kbps: Int) {
        viewModelScope.launch { prefsRepository.setAudioQualityKbps(kbps) }
    }

    fun setAutoExtractAudio(enabled: Boolean) {
        viewModelScope.launch { prefsRepository.setAutoExtractAudio(enabled) }
    }

    override fun onCleared() {
        super.onCleared()
        playbackController.release()
    }
}
