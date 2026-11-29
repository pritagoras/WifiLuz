package com.pritagoras.volvio.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.pritagoras.volvio.service.RecoveryConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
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

/** Settings of the Internet recovery feature, independent from the alarm. */
data class RecoverySettings(
    val enabled: Boolean = false,
    val confirmSeconds: Int = 30,
    /** 0 = react only to system events. */
    val checkMinutes: Int = 5,
    val lastRecoveryAt: Long? = null
) {
    fun toConfig() = RecoveryConfig(
        confirmDelayMs = confirmSeconds * 1_000L,
        checkIntervalMs = checkMinutes * 60_000L
    )
}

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
        val RECOVERY_ENABLED = booleanPreferencesKey("recovery_enabled")
        val RECOVERY_CONFIRM_SECONDS = intPreferencesKey("recovery_confirm_seconds")
        val RECOVERY_CHECK_MINUTES = intPreferencesKey("recovery_check_minutes")
        val RECOVERY_LAST_SUCCESS = longPreferencesKey("recovery_last_success")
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

    val recoveryFlow: Flow<RecoverySettings> = context.dataStore.data
        .map { prefs ->
            RecoverySettings(
                enabled = prefs[Keys.RECOVERY_ENABLED] ?: false,
                confirmSeconds = (prefs[Keys.RECOVERY_CONFIRM_SECONDS] ?: 30).coerceIn(10, 600),
                checkMinutes = (prefs[Keys.RECOVERY_CHECK_MINUTES] ?: 5).coerceIn(0, 120),
                lastRecoveryAt = prefs[Keys.RECOVERY_LAST_SUCCESS]
            )
        }
        // Alarm writes to the same file must not look like recovery changes.
        .distinctUntilChanged()

    suspend fun getRecoverySettings(): RecoverySettings = recoveryFlow.first()

    suspend fun setRecoveryEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs -> prefs[Keys.RECOVERY_ENABLED] = enabled }
    }

    suspend fun setRecoveryIntervals(confirmSeconds: Int, checkMinutes: Int) {
        context.dataStore.edit { prefs ->
            prefs[Keys.RECOVERY_CONFIRM_SECONDS] = confirmSeconds
            prefs[Keys.RECOVERY_CHECK_MINUTES] = checkMinutes
        }
    }

    suspend fun setLastRecovery(timestamp: Long) {
        context.dataStore.edit { prefs -> prefs[Keys.RECOVERY_LAST_SUCCESS] = timestamp }
    }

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
