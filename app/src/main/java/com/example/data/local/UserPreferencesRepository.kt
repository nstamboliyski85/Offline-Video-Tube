package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.ThemePreference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "offline_yt_prefs")

data class UserSettings(
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val wifiOnlyDownload: Boolean = true,
    val chargingOnlyOvernight: Boolean = true,
    val overnightEnabled: Boolean = false,
    val overnightHour: Int = 2,
    val overnightMinute: Int = 0,
    val audioQualityKbps: Int = 320,
    val autoExtractAudioOnDownload: Boolean = false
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
    }

    val settingsFlow: Flow<UserSettings> = context.dataStore.data.map { prefs ->
        val theme = runCatching {
            ThemePreference.valueOf(prefs[Keys.THEME] ?: ThemePreference.SYSTEM.name)
        }.getOrDefault(ThemePreference.SYSTEM)

        UserSettings(
            themePreference = theme,
            wifiOnlyDownload = prefs[Keys.WIFI_ONLY] ?: true,
            chargingOnlyOvernight = prefs[Keys.CHARGING_ONLY] ?: true,
            overnightEnabled = prefs[Keys.OVERNIGHT_ENABLED] ?: false,
            overnightHour = prefs[Keys.OVERNIGHT_HOUR] ?: 2,
            overnightMinute = prefs[Keys.OVERNIGHT_MINUTE] ?: 0,
            audioQualityKbps = prefs[Keys.AUDIO_QUALITY_KBPS] ?: 320,
            autoExtractAudioOnDownload = prefs[Keys.AUTO_EXTRACT_AUDIO] ?: false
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
}
