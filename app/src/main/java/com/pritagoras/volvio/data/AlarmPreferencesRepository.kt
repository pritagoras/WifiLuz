package com.pritagoras.volvio.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "luzwifi_prefs")

enum class AudioSource {
    DEFAULT,
    FILE,
    RINGTONE
}

data class AlarmSettings(
    val isArmed: Boolean = false,
    val awaitingDisconnect: Boolean = true,
    val awaitingUnplug: Boolean = true,
    val useWifi: Boolean = true,
    val useCharger: Boolean = false,
    val selectedAudioUri: String? = null,
    val selectedAudioTitle: String? = null,
    val audioSource: AudioSource = AudioSource.DEFAULT
)

class AlarmPreferencesRepository(private val context: Context) {

    private object Keys {
        val IS_ARMED = booleanPreferencesKey("is_armed")
        val AWAITING_DISCONNECT = booleanPreferencesKey("awaiting_disconnect")
        val AWAITING_UNPLUG = booleanPreferencesKey("awaiting_unplug")
        val USE_WIFI = booleanPreferencesKey("use_wifi")
        val USE_CHARGER = booleanPreferencesKey("use_charger")
        val AUDIO_URI = stringPreferencesKey("selected_audio_uri")
        val AUDIO_TITLE = stringPreferencesKey("selected_audio_title")
        val AUDIO_SOURCE = stringPreferencesKey("selected_audio_source")
    }

    val settingsFlow: Flow<AlarmSettings> = context.dataStore.data.map { prefs ->
        val sourceName = prefs[Keys.AUDIO_SOURCE]
        val source = runCatching {
            if (sourceName != null) AudioSource.valueOf(sourceName) else AudioSource.DEFAULT
        }.getOrDefault(AudioSource.DEFAULT)

        AlarmSettings(
            isArmed = prefs[Keys.IS_ARMED] ?: false,
            awaitingDisconnect = prefs[Keys.AWAITING_DISCONNECT] ?: true,
            awaitingUnplug = prefs[Keys.AWAITING_UNPLUG] ?: true,
            useWifi = prefs[Keys.USE_WIFI] ?: true,
            useCharger = prefs[Keys.USE_CHARGER] ?: false,
            selectedAudioUri = prefs[Keys.AUDIO_URI],
            selectedAudioTitle = prefs[Keys.AUDIO_TITLE],
            audioSource = source
        )
    }

    suspend fun getSettings(): AlarmSettings = settingsFlow.first()

    suspend fun setArmed(armed: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.IS_ARMED] = armed
        }
    }

    suspend fun setAwaitingDisconnect(awaiting: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.AWAITING_DISCONNECT] = awaiting
        }
    }

    suspend fun setAwaitingUnplug(awaiting: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.AWAITING_UNPLUG] = awaiting
        }
    }

    suspend fun setSources(useWifi: Boolean, useCharger: Boolean) {
        if (!useWifi && !useCharger) return
        context.dataStore.edit { prefs ->
            prefs[Keys.USE_WIFI] = useWifi
            prefs[Keys.USE_CHARGER] = useCharger
        }
    }

    suspend fun setSelectedAudio(
        uri: String?,
        title: String?,
        source: AudioSource
    ) {
        context.dataStore.edit { prefs ->
            if (uri != null) {
                prefs[Keys.AUDIO_URI] = uri
            } else {
                prefs.remove(Keys.AUDIO_URI)
            }
            if (title != null) {
                prefs[Keys.AUDIO_TITLE] = title
            } else {
                prefs.remove(Keys.AUDIO_TITLE)
            }
            prefs[Keys.AUDIO_SOURCE] = source.name
        }
    }
}
