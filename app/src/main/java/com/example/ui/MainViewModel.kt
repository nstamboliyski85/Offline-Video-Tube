package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppDatabase
import com.example.data.local.MediaRepository
import com.example.data.local.UserPreferencesRepository
import com.example.data.local.UserSettings
import com.example.data.media.AudioExtractionResult
import com.example.data.media.AudioExtractor
import com.example.data.media.DownloadScheduler
import com.example.data.media.OfflinePlaybackController
import com.example.data.media.OfflinePlayerState
import com.example.data.model.DownloadMediaType
import com.example.data.model.DownloadStatus
import com.example.data.model.ExtractionStatus
import com.example.data.model.FolderWithContent
import com.example.data.model.MediaItemEntity
import com.example.data.model.PlaylistWithItems
import com.example.data.model.YouTubeFeedClip
import com.example.data.remote.YouTubeFeedService
import com.example.ui.theme.ThemePreference
import com.example.ui.util.formatTimeOfDay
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
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class LibraryFilter {
    ALL,
    VIDEOS,
    AUDIO,
    PLAYLISTS
}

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
    private val downloadScheduler = DownloadScheduler(application)
    private val audioExtractor = AudioExtractor(application)

    val playbackController = OfflinePlaybackController(
        context = application,
        scope = viewModelScope,
        onPersistPosition = { id, pos -> repository.updatePlaybackPosition(id, pos) }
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

    val queueAndBookmarks: StateFlow<List<MediaItemEntity>> = repository.queueAndBookmarks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val playlistsWithItems: StateFlow<List<PlaylistWithItems>> = repository.playlistsWithItems
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val foldersWithContent: StateFlow<List<FolderWithContent>> = repository.foldersWithContent
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _watchState = MutableStateFlow(
        WatchUiState(openAccessClips = feedService.getOpenAccessDirectClips())
    )
    val watchState: StateFlow<WatchUiState> = _watchState.asStateFlow()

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

    fun onStreamCaptured(clipId: String, streamUrl: String) {
        if (streamUrl.contains("googlevideo.com", ignoreCase = true)) return
        _watchState.update { state ->
            val active = state.activeClip
            if (active != null && active.id == clipId && active.directStreamUrl.isNullOrBlank()) {
                state.copy(
                    activeClip = active.copy(
                        directStreamUrl = streamUrl,
                        isDirectDownloadable = true
                    )
                )
            } else {
                state
            }
        }
        viewModelScope.launch {
            repository.updateCapturedStreamUrl(clipId, streamUrl)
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
            val result = feedService.resolveYouTubePlaybackUrl(videoId)
            _watchState.update { state ->
                val current = state.activeClip
                if (current != null && current.id == clip.id) {
                    when (result) {
                        is YouTubeFeedService.PlaybackResolutionResult.Stream -> state.copy(
                            activeClip = current.copy(
                                directStreamUrl = result.url,
                                isDirectDownloadable = !result.isHls
                            ),
                            activeStreamUserAgent = result.userAgent,
                            activeStreamCookieHeader = result.cookieHeader,
                            activeStreamBlockReason = null,
                            activeStreamRequiresSignIn = false,
                            isResolvingActiveStream = false
                        )
                        is YouTubeFeedService.PlaybackResolutionResult.Blocked -> state.copy(
                            activeStreamBlockReason = result.reason,
                            activeStreamRequiresSignIn = result.requiresSignIn,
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
        if (item.isOfflineVideoAvailable) {
            playbackController.playItem(item, audioOnly = false, openFullPlayer = true)
            return
        }
        if (item.isOfflineAudioAvailable) {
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

    fun toggleBookmark(clip: YouTubeFeedClip) {
        viewModelScope.launch {
            val bookmarked = repository.toggleBookmark(clip)
            _snackbarEvents.tryEmit(
                if (bookmarked) "Bookmarked for download" else "Removed from download bookmarks"
            )
        }
    }

    fun toggleBookmarkById(id: String) {
        viewModelScope.launch {
            repository.toggleBookmarkById(id)
        }
    }

    fun downloadClipNow(clip: YouTubeFeedClip, downloadType: DownloadMediaType) {
        viewModelScope.launch {
            val entity = repository.prepareForDownload(
                clip = clip,
                downloadType = downloadType,
                scheduledTimeMillis = null
            )
            val wifiOnly = userSettings.value.wifiOnlyDownload
            downloadScheduler.enqueueImmediateBatch(listOf(entity.id), wifiOnly = wifiOnly)
            val label = if (downloadType == DownloadMediaType.AUDIO_ONLY) "audio" else "video"
            _snackbarEvents.tryEmit(
                if (wifiOnly) "Queued $label download (Wi-Fi saver active)" else "Downloading $label now"
            )
        }
    }

    fun scheduleClipOvernight(clip: YouTubeFeedClip, downloadType: DownloadMediaType) {
        viewModelScope.launch {
            val settings = userSettings.value
            val nextRun = downloadScheduler.computeNextRunMillis(settings.overnightHour, settings.overnightMinute)
            repository.prepareForDownload(
                clip = clip,
                downloadType = downloadType,
                scheduledTimeMillis = nextRun
            )
            prefsRepository.setOvernightSchedule(true, settings.overnightHour, settings.overnightMinute)
            downloadScheduler.scheduleOvernightBatch(
                hour = settings.overnightHour,
                minute = settings.overnightMinute,
                wifiOnly = settings.wifiOnlyDownload,
                chargingOnly = settings.chargingOnlyOvernight
            )
            val timeLabel = formatTimeOfDay(settings.overnightHour, settings.overnightMinute)
            _snackbarEvents.tryEmit("Scheduled for overnight download at $timeLabel")
        }
    }

    fun retryOrStartDownload(item: MediaItemEntity, downloadType: DownloadMediaType = item.downloadType) {
        viewModelScope.launch {
            repository.updateDownloadQueueState(
                id = item.id,
                status = DownloadStatus.QUEUED,
                downloadType = downloadType,
                scheduledTimeMillis = null
            )
            downloadScheduler.enqueueImmediateBatch(
                mediaIds = listOf(item.id),
                wifiOnly = userSettings.value.wifiOnlyDownload
            )
            _snackbarEvents.tryEmit("Queued: ${item.title}")
        }
    }

    fun batchDownloadAllBookmarks(downloadType: DownloadMediaType = DownloadMediaType.VIDEO) {
        viewModelScope.launch {
            val pending = queueAndBookmarks.value.filter {
                it.downloadStatus != DownloadStatus.COMPLETED && it.downloadStatus != DownloadStatus.DOWNLOADING
            }
            if (pending.isEmpty()) {
                _snackbarEvents.tryEmit("No bookmarked or pending clips in queue")
                return@launch
            }
            pending.forEach { item ->
                repository.updateDownloadQueueState(
                    id = item.id,
                    status = DownloadStatus.QUEUED,
                    downloadType = downloadType,
                    scheduledTimeMillis = null
                )
            }
            downloadScheduler.enqueueImmediateBatch(
                mediaIds = pending.map { it.id },
                wifiOnly = userSettings.value.wifiOnlyDownload
            )
            _snackbarEvents.tryEmit("Batch download started for ${pending.size} clips")
        }
    }

    fun setOvernightScheduleEnabled(enabled: Boolean) {
        viewModelScope.launch {
            val s = userSettings.value
            prefsRepository.setOvernightSchedule(enabled, s.overnightHour, s.overnightMinute)
            if (enabled) {
                downloadScheduler.scheduleOvernightBatch(
                    hour = s.overnightHour,
                    minute = s.overnightMinute,
                    wifiOnly = s.wifiOnlyDownload,
                    chargingOnly = s.chargingOnlyOvernight
                )
                val timeLabel = formatTimeOfDay(s.overnightHour, s.overnightMinute)
                _snackbarEvents.tryEmit("Overnight batch armed for $timeLabel")
            } else {
                downloadScheduler.cancelOvernightSchedule()
                _snackbarEvents.tryEmit("Overnight schedule paused")
            }
        }
    }

    fun updateOvernightTime(hour: Int, minute: Int) {
        viewModelScope.launch {
            val s = userSettings.value
            prefsRepository.setOvernightSchedule(true, hour, minute)
            downloadScheduler.scheduleOvernightBatch(
                hour = hour,
                minute = minute,
                wifiOnly = s.wifiOnlyDownload,
                chargingOnly = s.chargingOnlyOvernight
            )
            _snackbarEvents.tryEmit("Overnight download time set to ${formatTimeOfDay(hour, minute)}")
        }
    }

    fun setWifiOnly(wifiOnly: Boolean) {
        viewModelScope.launch {
            prefsRepository.setWifiOnlyDownload(wifiOnly)
            val s = userSettings.value
            if (s.overnightEnabled) {
                downloadScheduler.scheduleOvernightBatch(s.overnightHour, s.overnightMinute, wifiOnly, s.chargingOnlyOvernight)
            }
        }
    }

    fun setChargingOnly(chargingOnly: Boolean) {
        viewModelScope.launch {
            prefsRepository.setChargingOnlyOvernight(chargingOnly)
            val s = userSettings.value
            if (s.overnightEnabled) {
                downloadScheduler.scheduleOvernightBatch(s.overnightHour, s.overnightMinute, s.wifiOnlyDownload, chargingOnly)
            }
        }
    }

    fun cancelActiveDownloads() {
        downloadScheduler.cancelAllActiveDownloads()
        _snackbarEvents.tryEmit("Cancelled active download batch")
    }

    fun extractAudioFromItem(item: MediaItemEntity) {
        val videoPath = item.localVideoPath
        if (videoPath.isNullOrBlank()) {
            _snackbarEvents.tryEmit("Download the video first to extract high-quality audio")
            return
        }
        viewModelScope.launch {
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
                    _snackbarEvents.tryEmit("Extracted high-quality audio for \"${item.title}\"")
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

    fun batchDownloadSelected(downloadType: DownloadMediaType = DownloadMediaType.VIDEO) {
        val ids = _selectedBatchIds.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            ids.forEach { id ->
                repository.updateDownloadQueueState(
                    id = id,
                    status = DownloadStatus.QUEUED,
                    downloadType = downloadType,
                    scheduledTimeMillis = null
                )
            }
            downloadScheduler.enqueueImmediateBatch(ids, wifiOnly = userSettings.value.wifiOnlyDownload)
            clearBatchSelection()
            _snackbarEvents.tryEmit("Batch download queued for ${ids.size} items")
        }
    }

    fun batchScheduleOvernightSelected() {
        val ids = _selectedBatchIds.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val s = userSettings.value
            val nextRun = downloadScheduler.computeNextRunMillis(s.overnightHour, s.overnightMinute)
            ids.forEach { id ->
                repository.updateDownloadQueueState(
                    id = id,
                    status = DownloadStatus.SCHEDULED,
                    downloadType = DownloadMediaType.VIDEO,
                    scheduledTimeMillis = nextRun
                )
            }
            prefsRepository.setOvernightSchedule(true, s.overnightHour, s.overnightMinute)
            downloadScheduler.scheduleOvernightBatch(s.overnightHour, s.overnightMinute, s.wifiOnlyDownload, s.chargingOnlyOvernight)
            clearBatchSelection()
            _snackbarEvents.tryEmit("Scheduled ${ids.size} items for ${formatTimeOfDay(s.overnightHour, s.overnightMinute)}")
        }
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
