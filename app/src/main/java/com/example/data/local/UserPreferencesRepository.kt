package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.YouTubeFeedClip
import com.example.ui.theme.ThemePreference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "offline_yt_prefs")
private val prefsJson = Json { ignoreUnknownKeys = true }

enum class AudioAnimationMode(val label: String) {
    ANIMATED("Animated"),
    PAUSED("Paused"),
    OFF("Off")
}

internal fun mergeRecentSearchQueries(
    existing: List<String>,
    newQuery: String,
    maxCount: Int = 12
): List<String> {
    val cleaned = newQuery.trim()
    if (cleaned.isBlank()) return existing.take(maxCount)
    val withoutDup = existing.filterNot { it.equals(cleaned, ignoreCase = true) }
    return (listOf(cleaned) + withoutDup).take(maxCount)
}

internal fun filterSearchSuggestions(
    recentSearches: List<String>,
    typedInput: String,
    limit: Int = 8
): List<String> {
    val query = typedInput.trim()
    if (query.isBlank()) return recentSearches.take(limit)
    if (query.startsWith("http://", ignoreCase = true) || query.startsWith("https://", ignoreCase = true)) {
        return emptyList()
    }
    return recentSearches
        .filter { it.contains(query, ignoreCase = true) }
        .sortedBy { !it.startsWith(query, ignoreCase = true) }
        .take(limit)
}

enum class StorageDestination(val id: String, val label: String, val subtitle: String) {
    APP_STORAGE("app_storage", "App Offline Storage", "Internal app folder, fast and integrated with in-app player"),
    DEVICE_MEDIA("device_media", "Device Movies & Music", "Public Movies or Music folder, visible in gallery and media players"),
    DEVICE_DOWNLOADS("device_downloads", "Device Downloads", "Public Downloads folder, easily accessible in Files app"),
    CUSTOM_PICKER("custom_picker", "Custom Folder / Location", "Choose exact folder or file destination via system file picker");

    companion object {
        fun fromId(id: String?): StorageDestination =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: APP_STORAGE
    }
}

data class UserSettings(
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val wifiOnlyDownload: Boolean = true,
    val chargingOnlyOvernight: Boolean = true,
    val overnightEnabled: Boolean = false,
    val overnightHour: Int = 2,
    val overnightMinute: Int = 0,
    val audioQualityKbps: Int = 320,
    val autoExtractAudioOnDownload: Boolean = false,
    val audioAnimationMode: AudioAnimationMode = AudioAnimationMode.ANIMATED,
    val backgroundPlaybackEnabled: Boolean = true,
    val keepScreenAwakeDuringPlayback: Boolean = true,
    val audioVisualizerStyle: String = "Vinyl Video",
    val vinylTurntableTheme: String = "classic_obsidian",
    val sleepTimerFadeOut: Boolean = true,
    val defaultStorageDestination: StorageDestination = StorageDestination.APP_STORAGE,
    val askStorageLocationBeforeDownload: Boolean = true,
    val equalizerEnabled: Boolean = false,
    val equalizerPreset: String = "Flat",
    val equalizerBands: List<Int> = listOf(0, 0, 0, 0, 0),
    val bassBoostStrength: Int = 0,
    val virtualizerStrength: Int = 0,
    val crossfadeSeconds: Int = 0,
    val loudnessNormalizationEnabled: Boolean = false,
    val maxCacheSizeGb: Int = 10,
    val cacheAutoCleanupDays: Int = 0,
    val removeFromCacheAfterDownload: Boolean = true,
    val customMirrorUrl: String = "",
    val recentSearches: List<String> = emptyList(),
    val lastSearchedClip: YouTubeFeedClip? = null
)

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val THEME = stringPreferencesKey("theme_preference")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only_download")
        val CHARGING_ONLY = booleanPreferencesKey("charging_only_overnight")
        val OVERNIGHT_ENABLED = booleanPreferencesKey("overnight_enabled")
        val OVERNIGHT_HOUR = intPreferencesKey("overnight_hour")
        val OVERNIGHT_MINUTE = intPreferencesKey("overnight_minute")
        val AUDIO_QUALITY_KBPS = intPreferencesKey("audio_quality_kbps")
        val AUTO_EXTRACT_AUDIO = booleanPreferencesKey("auto_extract_audio")
        val AUDIO_ANIMATION_MODE = stringPreferencesKey("audio_animation_mode")
        val AUDIO_VISUALIZER_STYLE = stringPreferencesKey("audio_visualizer_style")
        val VINYL_TURNTABLE_THEME = stringPreferencesKey("vinyl_turntable_theme")
        val BACKGROUND_PLAYBACK = booleanPreferencesKey("background_playback_enabled")
        val KEEP_SCREEN_AWAKE = booleanPreferencesKey("keep_screen_awake_during_playback")
        val SLEEP_TIMER_FADE_OUT = booleanPreferencesKey("sleep_timer_fade_out")
        val DEFAULT_STORAGE_DESTINATION = stringPreferencesKey("default_storage_destination")
        val ASK_STORAGE_LOCATION = booleanPreferencesKey("ask_storage_location_before_download")
        val EQUALIZER_ENABLED = booleanPreferencesKey("equalizer_enabled")
        val EQUALIZER_PRESET = stringPreferencesKey("equalizer_preset")
        val EQUALIZER_BANDS = stringPreferencesKey("equalizer_bands_json")
        val BASS_BOOST = intPreferencesKey("bass_boost_strength")
        val VIRTUALIZER = intPreferencesKey("virtualizer_strength")
        val CROSSFADE_SECONDS = intPreferencesKey("crossfade_seconds")
        val LOUDNESS_NORMALIZATION = booleanPreferencesKey("loudness_normalization_enabled")
        val MAX_CACHE_SIZE_GB = intPreferencesKey("max_cache_size_gb")
        val CACHE_AUTO_CLEANUP_DAYS = intPreferencesKey("cache_auto_cleanup_days")
        val REMOVE_FROM_CACHE_AFTER_DOWNLOAD = booleanPreferencesKey("remove_from_cache_after_download")
        val CUSTOM_MIRROR_URL = stringPreferencesKey("custom_mirror_url")
        val RECENT_SEARCHES = stringPreferencesKey("recent_searches_json")
        val LAST_SEARCHED_CLIP = stringPreferencesKey("last_searched_clip_json")
    }

    val settingsFlow: Flow<UserSettings> = context.dataStore.data.map { prefs ->
        val theme = runCatching {
            ThemePreference.valueOf(prefs[Keys.THEME] ?: ThemePreference.SYSTEM.name)
        }.getOrDefault(ThemePreference.SYSTEM)
        val audioAnimation = runCatching {
            AudioAnimationMode.valueOf(prefs[Keys.AUDIO_ANIMATION_MODE] ?: AudioAnimationMode.ANIMATED.name)
        }.getOrDefault(AudioAnimationMode.ANIMATED)
        val visualizerStyle = prefs[Keys.AUDIO_VISUALIZER_STYLE] ?: "Vinyl Video"
        val turntableTheme = prefs[Keys.VINYL_TURNTABLE_THEME] ?: "classic_obsidian"
        val storageDestination = runCatching {
            StorageDestination.fromId(prefs[Keys.DEFAULT_STORAGE_DESTINATION])
        }.getOrDefault(StorageDestination.APP_STORAGE)
        val askStorage = prefs[Keys.ASK_STORAGE_LOCATION] ?: true
        val eqBands = prefs[Keys.EQUALIZER_BANDS]?.let { raw ->
            runCatching { prefsJson.decodeFromString<List<Int>>(raw) }.getOrNull()
        } ?: listOf(0, 0, 0, 0, 0)
        val recentSearches = prefs[Keys.RECENT_SEARCHES]?.let { raw ->
            runCatching { prefsJson.decodeFromString<List<String>>(raw) }.getOrNull()
        } ?: emptyList()
        val lastSearchedClip = prefs[Keys.LAST_SEARCHED_CLIP]?.let { raw ->
            runCatching { prefsJson.decodeFromString<YouTubeFeedClip>(raw) }.getOrNull()
        }

        UserSettings(
            themePreference = theme,
            wifiOnlyDownload = prefs[Keys.WIFI_ONLY] ?: true,
            chargingOnlyOvernight = prefs[Keys.CHARGING_ONLY] ?: true,
            overnightEnabled = prefs[Keys.OVERNIGHT_ENABLED] ?: false,
            overnightHour = prefs[Keys.OVERNIGHT_HOUR] ?: 2,
            overnightMinute = prefs[Keys.OVERNIGHT_MINUTE] ?: 0,
            audioQualityKbps = prefs[Keys.AUDIO_QUALITY_KBPS] ?: 320,
            autoExtractAudioOnDownload = prefs[Keys.AUTO_EXTRACT_AUDIO] ?: false,
            audioAnimationMode = audioAnimation,
            backgroundPlaybackEnabled = prefs[Keys.BACKGROUND_PLAYBACK] ?: true,
            keepScreenAwakeDuringPlayback = prefs[Keys.KEEP_SCREEN_AWAKE] ?: true,
            audioVisualizerStyle = visualizerStyle,
            vinylTurntableTheme = turntableTheme,
            sleepTimerFadeOut = prefs[Keys.SLEEP_TIMER_FADE_OUT] ?: true,
            defaultStorageDestination = storageDestination,
            askStorageLocationBeforeDownload = askStorage,
            equalizerEnabled = prefs[Keys.EQUALIZER_ENABLED] ?: false,
            equalizerPreset = prefs[Keys.EQUALIZER_PRESET] ?: "Flat",
            equalizerBands = eqBands,
            bassBoostStrength = prefs[Keys.BASS_BOOST] ?: 0,
            virtualizerStrength = prefs[Keys.VIRTUALIZER] ?: 0,
            crossfadeSeconds = (prefs[Keys.CROSSFADE_SECONDS] ?: 0).coerceIn(0, 8),
            loudnessNormalizationEnabled = prefs[Keys.LOUDNESS_NORMALIZATION] ?: false,
            maxCacheSizeGb = (prefs[Keys.MAX_CACHE_SIZE_GB] ?: 10).coerceAtLeast(0),
            cacheAutoCleanupDays = (prefs[Keys.CACHE_AUTO_CLEANUP_DAYS] ?: 0).coerceAtLeast(0),
            removeFromCacheAfterDownload = prefs[Keys.REMOVE_FROM_CACHE_AFTER_DOWNLOAD] ?: true,
            customMirrorUrl = prefs[Keys.CUSTOM_MIRROR_URL] ?: "",
            recentSearches = recentSearches,
            lastSearchedClip = lastSearchedClip
        )
    }

    suspend fun setThemePreference(theme: ThemePreference) {
        context.dataStore.edit { it[Keys.THEME] = theme.name }
    }

    suspend fun setWifiOnlyDownload(wifiOnly: Boolean) {
        context.dataStore.edit { it[Keys.WIFI_ONLY] = wifiOnly }
    }

    suspend fun setChargingOnlyOvernight(chargingOnly: Boolean) {
        context.dataStore.edit { it[Keys.CHARGING_ONLY] = chargingOnly }
    }

    suspend fun setOvernightSchedule(enabled: Boolean, hour: Int, minute: Int) {
        context.dataStore.edit {
            it[Keys.OVERNIGHT_ENABLED] = enabled
            it[Keys.OVERNIGHT_HOUR] = hour
            it[Keys.OVERNIGHT_MINUTE] = minute
        }
    }

    suspend fun setAudioQualityKbps(kbps: Int) {
        context.dataStore.edit { it[Keys.AUDIO_QUALITY_KBPS] = kbps }
    }

    suspend fun setAutoExtractAudio(autoExtract: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_EXTRACT_AUDIO] = autoExtract }
    }

    suspend fun setAudioAnimationMode(mode: AudioAnimationMode) {
        context.dataStore.edit { it[Keys.AUDIO_ANIMATION_MODE] = mode.name }
    }

    suspend fun setAudioVisualizerStyle(style: String) {
        context.dataStore.edit { it[Keys.AUDIO_VISUALIZER_STYLE] = style }
    }

    suspend fun setBackgroundPlaybackEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.BACKGROUND_PLAYBACK] = enabled }
    }

    suspend fun setKeepScreenAwakeDuringPlayback(keepAwake: Boolean) {
        context.dataStore.edit { it[Keys.KEEP_SCREEN_AWAKE] = keepAwake }
    }

    suspend fun setVinylTurntableTheme(themeId: String) {
        context.dataStore.edit { it[Keys.VINYL_TURNTABLE_THEME] = themeId }
    }

    suspend fun setSleepTimerFadeOut(fadeOut: Boolean) {
        context.dataStore.edit { it[Keys.SLEEP_TIMER_FADE_OUT] = fadeOut }
    }

    suspend fun setDefaultStorageDestination(destination: StorageDestination) {
        context.dataStore.edit { it[Keys.DEFAULT_STORAGE_DESTINATION] = destination.id }
    }

    suspend fun setAskStorageLocationBeforeDownload(ask: Boolean) {
        context.dataStore.edit { it[Keys.ASK_STORAGE_LOCATION] = ask }
    }

    suspend fun setEqualizerEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.EQUALIZER_ENABLED] = enabled }
    }

    suspend fun setEqualizerPreset(preset: String) {
        context.dataStore.edit { it[Keys.EQUALIZER_PRESET] = preset }
    }

    suspend fun setEqualizerBands(bands: List<Int>) {
        context.dataStore.edit { it[Keys.EQUALIZER_BANDS] = prefsJson.encodeToString(bands) }
    }

    suspend fun setBassBoostStrength(strength: Int) {
        context.dataStore.edit { it[Keys.BASS_BOOST] = strength.coerceIn(0, 1000) }
    }

    suspend fun setVirtualizerStrength(strength: Int) {
        context.dataStore.edit { it[Keys.VIRTUALIZER] = strength.coerceIn(0, 1000) }
    }

    suspend fun setCrossfadeSeconds(seconds: Int) {
        context.dataStore.edit { it[Keys.CROSSFADE_SECONDS] = seconds.coerceIn(0, 8) }
    }

    suspend fun setLoudnessNormalizationEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.LOUDNESS_NORMALIZATION] = enabled }
    }

    suspend fun setMaxCacheSizeGb(gb: Int) {
        context.dataStore.edit { it[Keys.MAX_CACHE_SIZE_GB] = gb.coerceAtLeast(0) }
    }

    suspend fun setCacheAutoCleanupDays(days: Int) {
        context.dataStore.edit { it[Keys.CACHE_AUTO_CLEANUP_DAYS] = days.coerceAtLeast(0) }
    }

    suspend fun setRemoveFromCacheAfterDownload(remove: Boolean) {
        context.dataStore.edit { it[Keys.REMOVE_FROM_CACHE_AFTER_DOWNLOAD] = remove }
    }

    suspend fun setCustomMirrorUrl(url: String) {
        val cleaned = url.trim().trimEnd('/')
        context.dataStore.edit { prefs ->
            if (cleaned.isBlank()) {
                prefs.remove(Keys.CUSTOM_MIRROR_URL)
            } else {
                prefs[Keys.CUSTOM_MIRROR_URL] = cleaned
            }
        }
    }

    suspend fun addRecentSearch(query: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.RECENT_SEARCHES]?.let { raw ->
                runCatching { prefsJson.decodeFromString<List<String>>(raw) }.getOrNull()
            } ?: emptyList()
            val updated = mergeRecentSearchQueries(current, query)
            prefs[Keys.RECENT_SEARCHES] = prefsJson.encodeToString(updated)
        }
    }

    suspend fun removeRecentSearch(query: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.RECENT_SEARCHES]?.let { raw ->
                runCatching { prefsJson.decodeFromString<List<String>>(raw) }.getOrNull()
            } ?: emptyList()
            val updated = current.filterNot { it.equals(query, ignoreCase = true) }
            prefs[Keys.RECENT_SEARCHES] = prefsJson.encodeToString(updated)
        }
    }

    suspend fun clearRecentSearches() {
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.RECENT_SEARCHES)
        }
    }

    suspend fun setLastSearchedClip(clip: YouTubeFeedClip?) {
        context.dataStore.edit { prefs ->
            if (clip == null) {
                prefs.remove(Keys.LAST_SEARCHED_CLIP)
            } else {
                prefs[Keys.LAST_SEARCHED_CLIP] = prefsJson.encodeToString(clip)
            }
        }
    }
}
