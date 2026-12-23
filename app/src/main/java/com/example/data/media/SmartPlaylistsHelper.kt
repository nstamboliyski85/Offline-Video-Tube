package com.example.data.media

import com.example.data.model.MediaItemEntity

enum class SmartPlaylistKind(val id: String, val subtitle: String, val preferAudioOnly: Boolean) {
    RECENTLY_ADDED("recently_added", "Latest offline saves", false),
    RECENTLY_PLAYED("recently_played", "Jump back in", false),
    AUDIO_ONLY("audio_only", "Ready for MP3 listening", true),
    OFFLINE_VIDEOS("offline_videos", "Saved video clips", false),
    LONG_PLAYS("long_plays", "10+ min sessions", false),
    QUICK_CLIPS("quick_clips", "Under 3 minutes", false)
}

data class SmartPlaylist(
    val kind: SmartPlaylistKind,
    val title: String,
    val subtitle: String,
    val items: List<MediaItemEntity>,
    val preferAudioOnly: Boolean = kind.preferAudioOnly
) {
    val id: String get() = kind.id
    val totalDurationSeconds: Long get() = items.sumOf { it.durationSeconds.coerceAtLeast(0L) }
}

private const val LONG_PLAY_MIN_SECONDS = 600L // 10 minutes
private const val QUICK_CLIP_MAX_SECONDS = 180L // 3 minutes
private const val SMART_PLAYLIST_MAX_ITEMS = 25

/**
 * Generates dynamic, non-empty offline playlists derived directly from the user's media library.
 * Only offline-playable items (video or audio saved on device) are included so one-tap playback always works.
 */
fun buildSmartPlaylists(allMedia: List<MediaItemEntity>): List<SmartPlaylist> {
    val playable = allMedia.filter { it.isOfflineVideoAvailable || it.isOfflineAudioAvailable }
    if (playable.isEmpty()) return emptyList()

    val result = mutableListOf<SmartPlaylist>()

    val recentlyAdded = playable
        .sortedByDescending { it.createdAt }
        .take(SMART_PLAYLIST_MAX_ITEMS)
    if (recentlyAdded.isNotEmpty()) {
        result += SmartPlaylist(
            kind = SmartPlaylistKind.RECENTLY_ADDED,
            title = "Recently Added",
            subtitle = "Latest offline saves",
            items = recentlyAdded,
            preferAudioOnly = recentlyAdded.first().let { !it.isOfflineVideoAvailable && it.isOfflineAudioAvailable }
        )
    }

    val recentlyPlayed = playable
        .filter { it.watchedAt > 0L }
        .sortedByDescending { it.watchedAt }
        .take(SMART_PLAYLIST_MAX_ITEMS)
    if (recentlyPlayed.isNotEmpty()) {
        result += SmartPlaylist(
            kind = SmartPlaylistKind.RECENTLY_PLAYED,
            title = "Recently Played",
            subtitle = "Jump back in",
            items = recentlyPlayed,
            preferAudioOnly = recentlyPlayed.first().let { !it.isOfflineVideoAvailable && it.isOfflineAudioAvailable }
        )
    }

    val audioOnly = playable
        .filter { it.isOfflineAudioAvailable }
        .sortedByDescending { it.createdAt }
        .take(SMART_PLAYLIST_MAX_ITEMS)
    if (audioOnly.isNotEmpty()) {
        result += SmartPlaylist(
            kind = SmartPlaylistKind.AUDIO_ONLY,
            title = "Audio Only",
            subtitle = "Offline MP3 mix",
            items = audioOnly,
            preferAudioOnly = true
        )
    }

    val offlineVideos = playable
        .filter { it.isOfflineVideoAvailable }
        .sortedByDescending { it.createdAt }
        .take(SMART_PLAYLIST_MAX_ITEMS)
    if (offlineVideos.isNotEmpty()) {
        result += SmartPlaylist(
            kind = SmartPlaylistKind.OFFLINE_VIDEOS,
            title = "Offline Videos",
            subtitle = "Watch without data",
            items = offlineVideos,
            preferAudioOnly = false
        )
    }

    val longPlays = playable
        .filter { it.durationSeconds >= LONG_PLAY_MIN_SECONDS }
        .sortedByDescending { it.durationSeconds }
        .take(SMART_PLAYLIST_MAX_ITEMS)
    if (longPlays.isNotEmpty()) {
        result += SmartPlaylist(
            kind = SmartPlaylistKind.LONG_PLAYS,
            title = "Long Plays",
            subtitle = "10 min & longer",
            items = longPlays,
            preferAudioOnly = longPlays.first().let { !it.isOfflineVideoAvailable && it.isOfflineAudioAvailable }
        )
    }

    val quickClips = playable
        .filter { it.durationSeconds in 1L until QUICK_CLIP_MAX_SECONDS }
        .sortedBy { it.durationSeconds }
        .take(SMART_PLAYLIST_MAX_ITEMS)
    if (quickClips.isNotEmpty()) {
        result += SmartPlaylist(
            kind = SmartPlaylistKind.QUICK_CLIPS,
            title = "Quick Clips",
            subtitle = "Under 3 minutes",
            items = quickClips,
            preferAudioOnly = quickClips.first().let { !it.isOfflineVideoAvailable && it.isOfflineAudioAvailable }
        )
    }

    return result
}
