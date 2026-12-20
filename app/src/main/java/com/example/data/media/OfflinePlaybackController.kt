package com.example.data.media

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.data.model.DownloadMediaType
import com.example.data.model.DownloadStatus
import com.example.data.model.ExtractionStatus
import com.example.data.model.MediaItemEntity
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal fun resolveInitialStartPositionMs(savedPositionMs: Long, durationSeconds: Long): Long {
    val safePos = savedPositionMs.coerceAtLeast(0L)
    if (durationSeconds <= 0L) return safePos
    val durationMs = durationSeconds * 1000L
    return if (safePos >= (durationMs - 2500L).coerceAtLeast(0L)) 0L else safePos
}

internal fun computeCrossfadeGain(
    positionMs: Long,
    durationMs: Long,
    crossfadeSeconds: Int,
    hasNextTrack: Boolean,
    elapsedSinceTrackStartMs: Long,
    fadeInAfterTransition: Boolean
): Float {
    if (crossfadeSeconds <= 0) return 1f
    val fadeOutWindowMs = crossfadeSeconds * 1000L
    val fadeInWindowMs = (fadeOutWindowMs * 0.65f).toLong().coerceAtLeast(800L)

    val fadeInGain = if (fadeInAfterTransition && elapsedSinceTrackStartMs in 0 until fadeInWindowMs) {
        val ratio = elapsedSinceTrackStartMs.toFloat() / fadeInWindowMs.toFloat()
        (0.15f + 0.85f * ratio).coerceIn(0.15f, 1f)
    } else {
        1f
    }

    val fadeOutGain = if (hasNextTrack && durationMs > (fadeOutWindowMs * 2L + 1000L)) {
        val remainingMs = (durationMs - positionMs).coerceAtLeast(0L)
        if (remainingMs in 0L..fadeOutWindowMs) {
            val ratio = remainingMs.toFloat() / fadeOutWindowMs.toFloat()
            (0.05f + 0.95f * ratio).coerceIn(0.05f, 1f)
        } else {
            1f
        }
    } else {
        1f
    }

    return minOf(fadeInGain, fadeOutGain).coerceIn(0.05f, 1f)
}

internal fun <T> reorderQueueList(list: List<T>, fromIndex: Int, toIndex: Int): List<T> {
    if (fromIndex !in list.indices || toIndex !in list.indices || fromIndex == toIndex) return list
    val mutable = list.toMutableList()
    val item = mutable.removeAt(fromIndex)
    mutable.add(toIndex, item)
    return mutable
}

data class OfflinePlayerState(
    val currentItem: MediaItemEntity? = null,
    val queue: List<MediaItemEntity> = emptyList(),
    val currentIndex: Int = 0,
    val isPlaying: Boolean = false,
    val isAudioOnlyMode: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val repeatAll: Boolean = false,
    val isShuffleEnabled: Boolean = false,
    val isFullPlayerOpen: Boolean = false,
    val playlistTitle: String? = null
)

private data class PendingQueuePlayback(
    val playable: List<MediaItemEntity>,
    val mediaItems: List<MediaItem>,
    val startIndex: Int,
    val startPositionMs: Long,
    val audioOnly: Boolean,
    val playlistTitle: String?,
    val openFullPlayer: Boolean
)

class OfflinePlaybackController(
    context: Context,
    private val scope: CoroutineScope,
    private val onPersistPosition: suspend (String, Long) -> Unit,
    private val onPlaybackError: (String) -> Unit = {},
    private val resolveEntitiesByIds: suspend (List<String>) -> List<MediaItemEntity> = { emptyList() }
) {
    companion object {
        private const val EXTRA_IS_AUDIO_ONLY = "extra_is_audio_only"
        private const val EXTRA_PLAYLIST_TITLE = "extra_playlist_title"
    }
    private val appContext = context.applicationContext
    private var controllerFuture: ListenableFuture<MediaController>? = null

    private val _activePlayer = MutableStateFlow<Player?>(null)
    val activePlayer: StateFlow<Player?> = _activePlayer.asStateFlow()

    private val _state = MutableStateFlow(OfflinePlayerState())
    val state: StateFlow<OfflinePlayerState> = _state.asStateFlow()

    private val _pauseExternalPlayersNonce = MutableStateFlow(0L)
    val pauseExternalPlayersNonce: StateFlow<Long> = _pauseExternalPlayersNonce.asStateFlow()

    private var positionJob: Job? = null
    private var pendingPlayback: PendingQueuePlayback? = null
    private var crossfadeSeconds: Int = 0
    private var sleepVolumeMultiplier: Float = 1f
    private var crossfadeVolumeMultiplier: Float = 1f
    private var fadeInAfterTransition: Boolean = false
    private var trackTransitionStartRealtimeMs: Long = 0L

    private fun requestPauseExternalPlayers() {
        _pauseExternalPlayersNonce.update { it + 1L }
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val wasPlaying = _state.value.isPlaying
            _state.update { it.copy(isPlaying = isPlaying) }
            if (isPlaying) {
                if (!wasPlaying) {
                    requestPauseExternalPlayers()
                }
                startPositionPolling()
            } else {
                persistCurrentPosition()
            }
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            _state.update { it.copy(isShuffleEnabled = shuffleModeEnabled) }
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            _state.update { it.copy(repeatAll = repeatMode == Player.REPEAT_MODE_ALL) }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val player = _activePlayer.value ?: return
            val idx = player.currentMediaItemIndex
            val queue = _state.value.queue
            val nextItem = queue.getOrNull(idx) ?: mediaItem?.let(::mediaItemToFallbackEntity)
            val extras = mediaItem?.mediaMetadata?.extras
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && crossfadeSeconds > 0) {
                fadeInAfterTransition = true
                trackTransitionStartRealtimeMs = SystemClock.elapsedRealtime()
                crossfadeVolumeMultiplier = 0.2f
                applyEffectivePlayerVolume()
            } else {
                fadeInAfterTransition = false
                crossfadeVolumeMultiplier = 1f
                applyEffectivePlayerVolume()
            }
            _state.update {
                val nextAudioOnly = if (extras?.containsKey(EXTRA_IS_AUDIO_ONLY) == true) {
                    extras.getBoolean(EXTRA_IS_AUDIO_ONLY, it.isAudioOnlyMode)
                } else {
                    it.isAudioOnlyMode || nextItem?.localVideoPath.isNullOrBlank()
                }
                it.copy(
                    currentIndex = idx,
                    currentItem = nextItem ?: it.currentItem,
                    isAudioOnlyMode = nextAudioOnly,
                    durationMs = player.duration.coerceAtLeast(0L)
                )
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val player = _activePlayer.value ?: return
            when (playbackState) {
                Player.STATE_READY -> {
                    _state.update { it.copy(durationMs = player.duration.coerceAtLeast(0L)) }
                }
                Player.STATE_ENDED -> {
                    positionJob?.cancel()
                    val finishedId = _state.value.currentItem?.id
                    val totalDur = player.duration.coerceAtLeast(0L)
                    _state.update {
                        it.copy(
                            isPlaying = false,
                            positionMs = totalDur,
                            durationMs = totalDur
                        )
                    }
                    if (finishedId != null) {
                        scope.launch(Dispatchers.IO) { onPersistPosition(finishedId, 0L) }
                    }
                }
                else -> Unit
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            positionJob?.cancel()
            val currentItem = _state.value.currentItem
            AppErrorLogger.recordError(
                category = AppErrorCategory.PLAYBACK,
                title = currentItem?.title ?: "Offline playback error",
                error = error,
                contextDetails = buildString {
                    append("Error code: ${error.errorCodeName} (${error.errorCode})")
                    if (currentItem != null) {
                        append("\nMedia ID: ${currentItem.id}")
                        append("\nAudio-only: ${_state.value.isAudioOnlyMode}")
                        append("\nLocal video exists: ${!currentItem.localVideoPath.isNullOrBlank()}")
                        append("\nLocal audio exists: ${!currentItem.localAudioPath.isNullOrBlank()}")
                    }
                }
            )
            _state.update { it.copy(isPlaying = false) }
            onPlaybackError(error.localizedMessage ?: "Offline playback failed for this media file.")
        }
    }

    private fun isControllerConnected(player: Player?): Boolean {
        if (player == null) return false
        return (player as? MediaController)?.isConnected != false
    }

    init {
        connectToService()
    }

    private fun connectToService() {
        runCatching {
            val sessionToken = SessionToken(
                appContext,
                ComponentName(appContext, PlaybackService::class.java)
            )
            val future = MediaController.Builder(appContext, sessionToken)
                .setListener(object : MediaController.Listener {
                    override fun onDisconnected(controller: MediaController) {
                        if (_activePlayer.value === controller) {
                            _activePlayer.value = null
                        }
                        controllerFuture = null
                        positionJob?.cancel()
                        _state.update { it.copy(isPlaying = false) }
                    }
                })
                .buildAsync()
            controllerFuture = future
            future.addListener(
                {
                    val controller = runCatching { future.get() }.getOrNull()
                    if (controller == null) {
                        controllerFuture = null
                        if (pendingPlayback != null) {
                            pendingPlayback = null
                            onPlaybackError("Unable to connect to media playback service.")
                        }
                        return@addListener
                    }
                    controller.addListener(playerListener)
                    _activePlayer.value = controller
                    pendingPlayback?.let { pending ->
                        pendingPlayback = null
                        applyQueueToPlayer(controller, pending)
                    } ?: syncStateFromConnectedController(controller)
                },
                ContextCompat.getMainExecutor(appContext)
            )
        }.onFailure {
            controllerFuture = null
        }
    }

    private fun syncStateFromConnectedController(player: Player) {
        val count = player.mediaItemCount
        val currentMedia = player.currentMediaItem
        if (count > 0 && currentMedia != null) {
            val fallbackQueue = (0 until count).map { idx ->
                mediaItemToFallbackEntity(player.getMediaItemAt(idx))
            }
            val currentIdx = player.currentMediaItemIndex.coerceIn(0, fallbackQueue.lastIndex)
            val fallbackCurrent = fallbackQueue[currentIdx]
            val extras = currentMedia.mediaMetadata.extras
            val restoredAudioOnly = extras?.getBoolean(
                EXTRA_IS_AUDIO_ONLY,
                fallbackCurrent.localVideoPath.isNullOrBlank()
            ) ?: fallbackCurrent.localVideoPath.isNullOrBlank()
            val restoredPlaylistTitle = extras?.getString(EXTRA_PLAYLIST_TITLE)

            _state.update {
                it.copy(
                    currentItem = fallbackCurrent,
                    queue = fallbackQueue,
                    currentIndex = currentIdx,
                    isAudioOnlyMode = restoredAudioOnly,
                    playlistTitle = restoredPlaylistTitle ?: it.playlistTitle,
                    isPlaying = player.isPlaying,
                    durationMs = player.duration.coerceAtLeast(0L),
                    positionMs = player.currentPosition.coerceAtLeast(0L),
                    playbackSpeed = player.playbackParameters.speed,
                    repeatAll = player.repeatMode == Player.REPEAT_MODE_ALL,
                    isShuffleEnabled = player.shuffleModeEnabled
                )
            }
            if (player.isPlaying) {
                startPositionPolling()
            }

            val ids = fallbackQueue.map { it.id }.distinct()
            scope.launch(Dispatchers.IO) {
                val resolved = runCatching { resolveEntitiesByIds(ids) }.getOrDefault(emptyList())
                if (resolved.isNotEmpty()) {
                    val byId = resolved.associateBy { it.id }
                    withContext(Dispatchers.Main) {
                        _state.update { current ->
                            if (current.currentItem?.id != fallbackCurrent.id && current.queue.isEmpty()) {
                                return@update current
                            }
                            val enrichedQueue = current.queue.map { existing -> byId[existing.id] ?: existing }
                            val enrichedCurrent = current.currentItem?.let { byId[it.id] ?: it }
                            current.copy(
                                currentItem = enrichedCurrent,
                                queue = enrichedQueue
                            )
                        }
                    }
                }
            }
        } else {
            _state.update {
                it.copy(
                    isPlaying = player.isPlaying,
                    durationMs = player.duration.coerceAtLeast(0L),
                    positionMs = player.currentPosition.coerceAtLeast(0L),
                    playbackSpeed = player.playbackParameters.speed,
                    repeatAll = player.repeatMode == Player.REPEAT_MODE_ALL,
                    isShuffleEnabled = player.shuffleModeEnabled
                )
            }
            if (player.isPlaying) {
                startPositionPolling()
            }
        }
    }

    private fun mediaItemToFallbackEntity(mediaItem: MediaItem): MediaItemEntity {
        val mediaId = mediaItem.mediaId.ifBlank {
            mediaItem.localConfiguration?.uri?.toString().orEmpty()
        }
        val metadata = mediaItem.mediaMetadata
        val extras = metadata.extras
        val uri = mediaItem.localConfiguration?.uri
        val localPath = uri?.takeIf { it.scheme == "file" }?.path
        val isAudio = extras?.getBoolean(EXTRA_IS_AUDIO_ONLY, true)
            ?: (localPath?.let {
                it.endsWith(".mp3", true) || it.endsWith(".m4a", true) ||
                    it.endsWith(".aac", true) || it.endsWith(".ogg", true)
            } ?: true)

        return MediaItemEntity(
            id = mediaId,
            title = metadata.title?.toString()?.takeIf { it.isNotBlank() } ?: "Offline Media",
            channelName = metadata.artist?.toString()?.takeIf { it.isNotBlank() } ?: "Offline Library",
            sourceUrl = uri?.toString().orEmpty(),
            thumbnailUrl = metadata.artworkUri?.toString(),
            downloadType = if (isAudio) DownloadMediaType.AUDIO_ONLY else DownloadMediaType.VIDEO,
            downloadStatus = DownloadStatus.COMPLETED,
            localVideoPath = if (!isAudio) localPath else null,
            localAudioPath = if (isAudio) localPath else null,
            audioExtractionStatus = if (isAudio) ExtractionStatus.COMPLETED else ExtractionStatus.NONE
        )
    }

    fun playItem(item: MediaItemEntity, audioOnly: Boolean, openFullPlayer: Boolean = true): Boolean {
        return playQueue(
            items = listOf(item),
            audioOnly = audioOnly,
            startIndex = 0,
            playlistTitle = null,
            openFullPlayer = openFullPlayer
        )
    }

    private fun buildMediaItemForEntity(
        entity: MediaItemEntity,
        audioOnly: Boolean,
        playlistTitle: String?
    ): MediaItem? {
        val durCheck = if (entity.id.startsWith("local_") || entity.id.startsWith("cut_")) 1L else entity.durationSeconds
        val localVideo = entity.localVideoPath?.let { File(it) }?.takeIf {
            isValidLocalMediaFile(it, expectedDurationSeconds = durCheck, isAudioOnly = false)
        }
        val localAudio = entity.localAudioPath?.let { File(it) }?.takeIf {
            isValidLocalMediaFile(it, expectedDurationSeconds = durCheck, isAudioOnly = true)
        }

        val streamUrl = if (localVideo == null && localAudio == null) {
            entity.directStreamUrl?.takeIf { it.isNotBlank() }
                ?: AppCache.getRegisteredStreamUrl(appContext, entity.id)
        } else null

        val cacheStatus = if (streamUrl != null) {
            AppCache.getClipCacheStatus(appContext, entity.id, streamUrl, entity.youtubeVideoId)
        } else null

        val mediaUri = when {
            audioOnly && localAudio != null -> Uri.fromFile(localAudio)
            localVideo != null -> Uri.fromFile(localVideo)
            localAudio != null -> Uri.fromFile(localAudio)
            cacheStatus?.isInCache == true && streamUrl != null -> Uri.parse(streamUrl)
            else -> return null
        }

        val hasVideo = localVideo != null || (cacheStatus?.isInCache == true && streamUrl != null)
        val itemIsAudioOnly = audioOnly || !hasVideo
        val extras = Bundle().apply {
            putBoolean(EXTRA_IS_AUDIO_ONLY, itemIsAudioOnly)
            if (!playlistTitle.isNullOrBlank()) {
                putString(EXTRA_PLAYLIST_TITLE, playlistTitle)
            }
        }

        return MediaItem.Builder()
            .setUri(mediaUri)
            .setMediaId(entity.id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(entity.title)
                    .setArtist(entity.channelName)
                    .apply {
                        entity.thumbnailUrl?.takeIf { it.isNotBlank() }?.let {
                            setArtworkUri(Uri.parse(it))
                        }
                    }
                    .setExtras(extras)
                    .build()
            )
            .build()
    }

    fun playQueue(
        items: List<MediaItemEntity>,
        audioOnly: Boolean,
        startIndex: Int = 0,
        playlistTitle: String? = null,
        openFullPlayer: Boolean = true
    ): Boolean {
        val targetItem = items.getOrNull(startIndex)
        val targetItemId = targetItem?.id
        val pairs = items.mapNotNull { entity ->
            val mediaItem = buildMediaItemForEntity(entity, audioOnly, playlistTitle) ?: return@mapNotNull null
            entity to mediaItem
        }

        if (pairs.isEmpty()) {
            val rawVideoFile = targetItem?.localVideoPath?.let(::File)
            val errMsg = if (rawVideoFile != null && rawVideoFile.exists()) {
                "Offline file appears incomplete (${rawVideoFile.length() / 1024} KB). Tap Repeat Download to fix it."
            } else {
                "Offline media file was not found on device."
            }
            onPlaybackError(errMsg)
            return false
        }

        val playable = pairs.map { it.first }
        val mediaItems = pairs.map { it.second }
        val resolvedIndex = targetItemId?.let { id -> playable.indexOfFirst { it.id == id } }
            ?.takeIf { it >= 0 }
            ?: startIndex.coerceIn(0, playable.lastIndex)

        val startEntity = playable[resolvedIndex]
        val startPos = resolveInitialStartPositionMs(
            savedPositionMs = startEntity.lastPlaybackPositionMs,
            durationSeconds = startEntity.durationSeconds
        )

        val pending = PendingQueuePlayback(
            playable = playable,
            mediaItems = mediaItems,
            startIndex = resolvedIndex,
            startPositionMs = startPos,
            audioOnly = audioOnly,
            playlistTitle = playlistTitle,
            openFullPlayer = openFullPlayer
        )

        requestPauseExternalPlayers()

        val player = _activePlayer.value
        if (isControllerConnected(player) && player != null) {
            applyQueueToPlayer(player, pending)
        } else {
            _activePlayer.value = null
            pendingPlayback = pending
            _state.update {
                it.copy(
                    currentItem = startEntity,
                    queue = playable,
                    currentIndex = resolvedIndex,
                    isAudioOnlyMode = audioOnly || startEntity.localVideoPath.isNullOrBlank(),
                    positionMs = startPos,
                    isFullPlayerOpen = openFullPlayer,
                    playlistTitle = playlistTitle
                )
            }
            if (controllerFuture == null) {
                connectToService()
            }
        }
        return true
    }

    private fun applyQueueToPlayer(player: Player, request: PendingQueuePlayback) {
        val startEntity = request.playable[request.startIndex]
        player.setMediaItems(request.mediaItems, request.startIndex, request.startPositionMs)
        player.prepare()
        player.playWhenReady = true

        _state.update {
            it.copy(
                currentItem = startEntity,
                queue = request.playable,
                currentIndex = request.startIndex,
                isAudioOnlyMode = request.audioOnly || startEntity.localVideoPath.isNullOrBlank(),
                durationMs = player.duration.coerceAtLeast(0L),
                positionMs = request.startPositionMs,
                isFullPlayerOpen = request.openFullPlayer,
                playlistTitle = request.playlistTitle
            )
        }
    }

    fun pauseIfPlaying() {
        pendingPlayback = null
        val player = _activePlayer.value
        if (player != null && (player.isPlaying || player.playWhenReady)) {
            player.pause()
        }
        if (_state.value.isPlaying) {
            persistCurrentPosition()
            positionJob?.cancel()
            _state.update { it.copy(isPlaying = false) }
        }
    }

    fun togglePlayPause() {
        val player = _activePlayer.value
        if (player == null || !isControllerConnected(player)) {
            _activePlayer.value = null
            val currentState = _state.value
            if (currentState.queue.isNotEmpty()) {
                playQueue(
                    items = currentState.queue,
                    audioOnly = currentState.isAudioOnlyMode,
                    startIndex = currentState.currentIndex.coerceIn(0, currentState.queue.lastIndex),
                    playlistTitle = currentState.playlistTitle,
                    openFullPlayer = currentState.isFullPlayerOpen
                )
            } else if (controllerFuture == null) {
                connectToService()
            }
            return
        }
        if (player.isPlaying) {
            player.pause()
        } else {
            requestPauseExternalPlayers()
            if (player.playbackState == Player.STATE_ENDED) {
                player.seekTo(0L)
            } else if (player.playbackState == Player.STATE_IDLE) {
                player.prepare()
            }
            player.play()
        }
    }

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceAtLeast(0L)
        _activePlayer.value?.seekTo(clamped)
        _state.update { it.copy(positionMs = clamped) }
    }

    fun seekBy(deltaMs: Long) {
        val player = _activePlayer.value ?: return
        val target = (player.currentPosition + deltaMs).coerceIn(0L, player.duration.coerceAtLeast(0L))
        seekTo(target)
    }

    fun skipNext() {
        val player = _activePlayer.value ?: return
        if (player.hasNextMediaItem()) {
            player.seekToNextMediaItem()
        }
    }

    fun skipPrevious() {
        val player = _activePlayer.value ?: return
        if (player.hasPreviousMediaItem()) {
            player.seekToPreviousMediaItem()
        } else {
            seekTo(0L)
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        _activePlayer.value?.setPlaybackSpeed(speed)
        _state.update { it.copy(playbackSpeed = speed) }
    }

    fun toggleRepeat() {
        val nextRepeat = !_state.value.repeatAll
        _activePlayer.value?.repeatMode = if (nextRepeat) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF
        _state.update { it.copy(repeatAll = nextRepeat) }
    }

    fun toggleShuffle() {
        val nextShuffle = !_state.value.isShuffleEnabled
        _activePlayer.value?.shuffleModeEnabled = nextShuffle
        _state.update { it.copy(isShuffleEnabled = nextShuffle) }
    }

    fun playNext(item: MediaItemEntity, audioOnly: Boolean = _state.value.isAudioOnlyMode): Boolean {
        val player = _activePlayer.value
        if (player == null || _state.value.queue.isEmpty() || player.mediaItemCount == 0) {
            return playItem(item, audioOnly = audioOnly, openFullPlayer = false)
        }
        val mediaItem = buildMediaItemForEntity(item, audioOnly, _state.value.playlistTitle) ?: run {
            onPlaybackError("Offline media file was not found on device.")
            return false
        }
        val insertIndex = (player.currentMediaItemIndex + 1).coerceIn(0, player.mediaItemCount)
        player.addMediaItem(insertIndex, mediaItem)
        _state.update { current ->
            val nextQueue = current.queue.toMutableList().apply {
                add(insertIndex.coerceIn(0, size), item)
            }
            current.copy(queue = nextQueue)
        }
        return true
    }

    fun addToQueue(item: MediaItemEntity, audioOnly: Boolean = _state.value.isAudioOnlyMode): Boolean {
        val player = _activePlayer.value
        if (player == null || _state.value.queue.isEmpty() || player.mediaItemCount == 0) {
            return playItem(item, audioOnly = audioOnly, openFullPlayer = false)
        }
        val mediaItem = buildMediaItemForEntity(item, audioOnly, _state.value.playlistTitle) ?: run {
            onPlaybackError("Offline media file was not found on device.")
            return false
        }
        player.addMediaItem(mediaItem)
        _state.update { current ->
            current.copy(queue = current.queue + item)
        }
        return true
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val currentQueue = _state.value.queue
        if (fromIndex !in currentQueue.indices || toIndex !in currentQueue.indices || fromIndex == toIndex) return
        val player = _activePlayer.value ?: return
        if (fromIndex < player.mediaItemCount && toIndex < player.mediaItemCount) {
            player.moveMediaItem(fromIndex, toIndex)
        }
        val reordered = reorderQueueList(currentQueue, fromIndex, toIndex)
        val newActiveIndex = player.currentMediaItemIndex.coerceIn(0, reordered.lastIndex)
        _state.update {
            it.copy(
                queue = reordered,
                currentIndex = newActiveIndex,
                currentItem = reordered.getOrNull(newActiveIndex) ?: it.currentItem
            )
        }
    }

    fun removeFromQueue(index: Int) {
        val currentQueue = _state.value.queue
        if (index !in currentQueue.indices) return
        if (currentQueue.size <= 1) {
            stopAndClear()
            return
        }
        val player = _activePlayer.value ?: return
        if (index < player.mediaItemCount) {
            player.removeMediaItem(index)
        }
        val updatedQueue = currentQueue.toMutableList().apply { removeAt(index) }
        val newActiveIndex = player.currentMediaItemIndex.coerceIn(0, updatedQueue.lastIndex)
        _state.update {
            it.copy(
                queue = updatedQueue,
                currentIndex = newActiveIndex,
                currentItem = updatedQueue.getOrNull(newActiveIndex) ?: it.currentItem
            )
        }
    }

    fun jumpToQueueIndex(index: Int) {
        val currentQueue = _state.value.queue
        if (index !in currentQueue.indices) return
        val player = _activePlayer.value ?: return
        fadeInAfterTransition = false
        crossfadeVolumeMultiplier = 1f
        applyEffectivePlayerVolume()
        player.seekToDefaultPosition(index)
        player.play()
        _state.update {
            it.copy(
                currentIndex = index,
                currentItem = currentQueue[index]
            )
        }
    }

    fun setFullPlayerOpen(open: Boolean) {
        _state.update { it.copy(isFullPlayerOpen = open) }
    }

    fun setAudioOnlyMode(audioOnly: Boolean) {
        _state.update { it.copy(isAudioOnlyMode = audioOnly) }
    }

    fun updateMediaItemSnapshot(updated: MediaItemEntity) {
        _state.update { current ->
            val nextCurrent = if (current.currentItem?.id == updated.id) updated else current.currentItem
            val nextQueue = current.queue.map { existing ->
                if (existing.id == updated.id) updated else existing
            }
            if (nextCurrent === current.currentItem && nextQueue == current.queue) {
                current
            } else {
                current.copy(
                    currentItem = nextCurrent,
                    queue = nextQueue
                )
            }
        }
    }

    fun stopAndClear() {
        persistCurrentPosition()
        positionJob?.cancel()
        pendingPlayback = null
        fadeInAfterTransition = false
        crossfadeVolumeMultiplier = 1f
        _activePlayer.value?.run {
            volume = sleepVolumeMultiplier
            stop()
            clearMediaItems()
        }
        _state.value = OfflinePlayerState()
    }

    fun setCrossfadeSeconds(seconds: Int) {
        val safe = seconds.coerceIn(0, 8)
        crossfadeSeconds = safe
        if (safe == 0) {
            fadeInAfterTransition = false
            crossfadeVolumeMultiplier = 1f
            applyEffectivePlayerVolume()
        } else if (_state.value.isPlaying) {
            startPositionPolling()
        }
    }

    private fun startPositionPolling() {
        positionJob?.cancel()
        positionJob = scope.launch(Dispatchers.Main) {
            var tick = 0
            while (isActive) {
                val player = _activePlayer.value
                if (player == null || !player.isPlaying) break
                val pos = player.currentPosition.coerceAtLeast(0L)
                val dur = player.duration.coerceAtLeast(0L)
                val pollStepMs = if (crossfadeSeconds > 0) 150L else 500L

                if (crossfadeSeconds > 0) {
                    val elapsedSinceTransition = if (fadeInAfterTransition) {
                        (SystemClock.elapsedRealtime() - trackTransitionStartRealtimeMs).coerceAtLeast(0L)
                    } else 0L
                    val gain = computeCrossfadeGain(
                        positionMs = pos,
                        durationMs = dur,
                        crossfadeSeconds = crossfadeSeconds,
                        hasNextTrack = player.hasNextMediaItem() || _state.value.repeatAll,
                        elapsedSinceTrackStartMs = elapsedSinceTransition,
                        fadeInAfterTransition = fadeInAfterTransition
                    )
                    if (gain >= 0.99f && elapsedSinceTransition > crossfadeSeconds * 1000L) {
                        fadeInAfterTransition = false
                    }
                    crossfadeVolumeMultiplier = gain
                    applyEffectivePlayerVolume()
                } else if (crossfadeVolumeMultiplier != 1f) {
                    crossfadeVolumeMultiplier = 1f
                    applyEffectivePlayerVolume()
                }

                _state.update { it.copy(positionMs = pos, durationMs = dur) }
                tick++
                val persistEveryTicks = if (crossfadeSeconds > 0) 20 else 6
                if (tick % persistEveryTicks == 0) {
                    val itemId = _state.value.currentItem?.id
                    if (itemId != null) {
                        scope.launch(Dispatchers.IO) { onPersistPosition(itemId, pos) }
                    }
                }
                delay(pollStepMs)
            }
        }
    }

    private fun persistCurrentPosition() {
        val itemId = _state.value.currentItem?.id ?: return
        val pos = _activePlayer.value?.currentPosition?.coerceAtLeast(0L) ?: return
        scope.launch(Dispatchers.IO) { onPersistPosition(itemId, pos) }
    }

    fun setPlayerVolume(volume: Float) {
        sleepVolumeMultiplier = volume.coerceIn(0f, 1f)
        applyEffectivePlayerVolume()
    }

    private fun applyEffectivePlayerVolume() {
        val combined = (sleepVolumeMultiplier * crossfadeVolumeMultiplier).coerceIn(0f, 1f)
        _activePlayer.value?.volume = combined
    }

    fun release() {
        positionJob?.cancel()
        _activePlayer.value?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        _activePlayer.value = null
    }
}
