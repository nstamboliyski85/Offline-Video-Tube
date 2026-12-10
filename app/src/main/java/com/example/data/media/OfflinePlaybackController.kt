package com.example.data.media

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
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

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val player = _activePlayer.value ?: return
            val idx = player.currentMediaItemIndex
            val queue = _state.value.queue
            val nextItem = queue.getOrNull(idx) ?: mediaItem?.let(::mediaItemToFallbackEntity)
            val extras = mediaItem?.mediaMetadata?.extras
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
            _state.update { it.copy(isPlaying = false) }
            onPlaybackError(error.localizedMessage ?: "Offline playback failed for this media file.")
        }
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
            val future = MediaController.Builder(appContext, sessionToken).buildAsync()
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
                    repeatAll = player.repeatMode == Player.REPEAT_MODE_ALL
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
                    repeatAll = player.repeatMode == Player.REPEAT_MODE_ALL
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

    fun playQueue(
        items: List<MediaItemEntity>,
        audioOnly: Boolean,
        startIndex: Int = 0,
        playlistTitle: String? = null,
        openFullPlayer: Boolean = true
    ): Boolean {
        val targetItemId = items.getOrNull(startIndex)?.id
        val pairs = items.mapNotNull { entity ->
            val localVideo = entity.localVideoPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
            val localAudio = entity.localAudioPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }

            val streamUrl = if (localVideo == null && localAudio == null) {
                entity.directStreamUrl?.takeIf { it.isNotBlank() }
                    ?: AppCache.getRegisteredStreamUrl(appContext, entity.id)
            } else null

            val cacheStatus = if (streamUrl != null) {
                AppCache.getClipCacheStatus(appContext, entity.id, streamUrl, entity.youtubeVideoId)
            } else null

            val mediaUri = when {
                localVideo != null -> Uri.fromFile(localVideo)
                localAudio != null -> Uri.fromFile(localAudio)
                cacheStatus?.isInCache == true && streamUrl != null -> Uri.parse(streamUrl)
                else -> return@mapNotNull null
            }

            val hasVideo = localVideo != null || (cacheStatus?.isInCache == true && streamUrl != null)
            val itemIsAudioOnly = audioOnly || !hasVideo
            val extras = Bundle().apply {
                putBoolean(EXTRA_IS_AUDIO_ONLY, itemIsAudioOnly)
                if (!playlistTitle.isNullOrBlank()) {
                    putString(EXTRA_PLAYLIST_TITLE, playlistTitle)
                }
            }

            val mediaItem = MediaItem.Builder()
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
            entity to mediaItem
        }

        if (pairs.isEmpty()) {
            onPlaybackError("Offline media file was not found on device.")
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
        if (player != null) {
            applyQueueToPlayer(player, pending)
        } else {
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
        val player = _activePlayer.value ?: return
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
        _activePlayer.value?.run {
            stop()
            clearMediaItems()
        }
        _state.value = OfflinePlayerState()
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
                _state.update { it.copy(positionMs = pos, durationMs = dur) }
                tick++
                if (tick % 6 == 0) {
                    val itemId = _state.value.currentItem?.id
                    if (itemId != null) {
                        scope.launch(Dispatchers.IO) { onPersistPosition(itemId, pos) }
                    }
                }
                delay(500L)
            }
        }
    }

    private fun persistCurrentPosition() {
        val itemId = _state.value.currentItem?.id ?: return
        val pos = _activePlayer.value?.currentPosition?.coerceAtLeast(0L) ?: return
        scope.launch(Dispatchers.IO) { onPersistPosition(itemId, pos) }
    }

    fun setPlayerVolume(volume: Float) {
        val safeVol = volume.coerceIn(0f, 1f)
        _activePlayer.value?.volume = safeVol
    }

    fun release() {
        positionJob?.cancel()
        _activePlayer.value?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        _activePlayer.value = null
    }
}
