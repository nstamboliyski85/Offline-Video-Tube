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
    val backgroundPlaybackEnabled: Boolean = false,
    val audioVisualizerStyle: String = "Vinyl Video",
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
        val BACKGROUND_PLAYBACK = booleanPreferencesKey("background_playback_enabled")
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
            backgroundPlaybackEnabled = prefs[Keys.BACKGROUND_PLAYBACK] ?: false,
            audioVisualizerStyle = visualizerStyle,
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
