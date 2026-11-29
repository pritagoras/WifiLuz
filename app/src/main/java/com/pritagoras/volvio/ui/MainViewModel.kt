package com.pritagoras.volvio.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pritagoras.volvio.R
import com.pritagoras.volvio.data.AlarmPreferencesRepository
import com.pritagoras.volvio.data.AlarmSettings
import com.pritagoras.volvio.data.AudioMetadataHelper
import com.pritagoras.volvio.data.AudioSource
import com.pritagoras.volvio.data.RecoverySettings
import com.pritagoras.volvio.service.InternetRecoveryRuntimeState
import com.pritagoras.volvio.service.InternetRecoveryService
import com.pritagoras.volvio.service.InternetStatus
import com.pritagoras.volvio.service.RecoveryPhase
import com.pritagoras.volvio.service.WifiLinkMonitor
import com.pritagoras.volvio.service.classifyWifi
import com.pritagoras.volvio.service.ServiceRuntimeState
import com.pritagoras.volvio.service.WatchPhase
import com.pritagoras.volvio.service.WifiWatchRuntimeState
import com.pritagoras.volvio.service.WifiWatchService
import com.pritagoras.volvio.service.isOnWifi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class MainUiState(
    val phase: WatchPhase = WatchPhase.IDLE,
    val isWifiConnected: Boolean = false,
    val selectedAudioTitle: String? = null,
    val audioSource: AudioSource = AudioSource.DEFAULT,
    val isPreviewPlaying: Boolean = false,
    val isAlarmVolumeLow: Boolean = false,
    val alarmVolumePercent: Int = 100,
    val snackbarMessage: String? = null,
    val useWifi: Boolean = true,
    val useCharger: Boolean = false
)

data class RecoveryUiState(
    val enabled: Boolean = false,
    val status: InternetStatus = InternetStatus.UNKNOWN,
    val phase: RecoveryPhase = RecoveryPhase.IDLE,
    val attempts: Int = 0,
    val confirmSeconds: Int = 30,
    val checkMinutes: Int = 5,
    val lastRecoveryAt: Long? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val repository = AlarmPreferencesRepository(appContext)
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val audioManager =
        appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val previewPlayer = AudioPreviewPlayer(appContext)

    private val isWifiConnectedFlow = MutableStateFlow(checkWifiConnected())
    private val isPreviewPlayingFlow = MutableStateFlow(false)
    private val alarmVolumePercentFlow = MutableStateFlow(readAlarmVolumePercent())
    private val snackbarMessageFlow = MutableStateFlow<String?>(null)

    // Shows the connection status even when recovery is off.
    private val passiveStatusFlow = MutableStateFlow(InternetStatus.UNKNOWN)
    private val linkMonitor = WifiLinkMonitor(appContext) { enabled, links ->
        passiveStatusFlow.value = classifyWifi(enabled, links)
    }

    val recoveryState: StateFlow<RecoveryUiState> = combine(
        repository.recoveryFlow,
        InternetRecoveryRuntimeState.state,
        passiveStatusFlow
    ) { settings: RecoverySettings, runtime, passive ->
        RecoveryUiState(
            enabled = settings.enabled,
            status = runtime?.status?.takeIf { it != InternetStatus.UNKNOWN } ?: passive,
            phase = runtime?.phase ?: RecoveryPhase.IDLE,
            attempts = runtime?.attempts ?: 0,
            confirmSeconds = settings.confirmSeconds,
            checkMinutes = settings.checkMinutes,
            lastRecoveryAt = settings.lastRecoveryAt
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = RecoveryUiState()
    )

    private val wifiCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            isWifiConnectedFlow.value = true
        }

        override fun onLost(network: Network) {
            isWifiConnectedFlow.value = checkWifiConnected()
        }
    }

    val uiState: StateFlow<MainUiState> = combine(
        repository.settingsFlow,
        WifiWatchRuntimeState.state,
        isWifiConnectedFlow,
        isPreviewPlayingFlow,
        combine(alarmVolumePercentFlow, snackbarMessageFlow) { vol, msg -> vol to msg }
    ) { settings: AlarmSettings,
        runtime: ServiceRuntimeState,
        wifiConnected: Boolean,
        previewPlaying: Boolean,
        volAndMsg: Pair<Int, String?> ->

        val effectivePhase = when {
            runtime.phase != WatchPhase.IDLE -> runtime.phase
            settings.isArmed && wifiConnected -> WatchPhase.WATCHING_ONLINE_WAIT_DROP
            settings.isArmed -> WatchPhase.WATCHING_OFFLINE
            else -> WatchPhase.IDLE
        }

        val (volPercent, snackbar) = volAndMsg
        MainUiState(
            phase = effectivePhase,
            isWifiConnected = wifiConnected,
            selectedAudioTitle = settings.selectedAudioTitle,
            audioSource = settings.audioSource,
            isPreviewPlaying = previewPlaying,
            isAlarmVolumeLow = volPercent <= 20,
            alarmVolumePercent = volPercent,
            snackbarMessage = snackbar,
            useWifi = settings.useWifi,
            useCharger = settings.useCharger
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = MainUiState(
            isWifiConnected = checkWifiConnected(),
            alarmVolumePercent = readAlarmVolumePercent(),
            isAlarmVolumeLow = readAlarmVolumePercent() <= 20
        )
    )

    init {
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()
        runCatching {
            connectivityManager.registerNetworkCallback(request, wifiCallback)
        }

        linkMonitor.start()

        viewModelScope.launch {
            if (repository.getRecoverySettings().enabled) InternetRecoveryService.start(appContext)
        }

        // Restore active foreground monitoring if process was restarted while armed
        viewModelScope.launch {
            val saved = repository.settingsFlow.first()
            if (saved.isArmed && WifiWatchRuntimeState.state.value.phase == WatchPhase.IDLE) {
                ContextCompat.startForegroundService(
                    appContext,
                    WifiWatchService.startIntent(appContext)
                )
            }
        }
    }

    override fun onCleared() {
        previewPlayer.stop()
        linkMonitor.stop()
        runCatching {
            connectivityManager.unregisterNetworkCallback(wifiCallback)
        }
        super.onCleared()
    }

    fun togglePower() {
        stopPreview()
        val currentPhase = uiState.value.phase
        when (currentPhase) {
            WatchPhase.RINGING -> {
                appContext.startService(WifiWatchService.stopAlarmIntent(appContext))
            }
            WatchPhase.WATCHING_OFFLINE, WatchPhase.WATCHING_ONLINE_WAIT_DROP -> {
                appContext.startService(WifiWatchService.stopIntent(appContext))
            }
            WatchPhase.IDLE -> {
                ContextCompat.startForegroundService(
                    appContext,
                    WifiWatchService.startIntent(appContext)
                )
            }
        }
    }

    fun setSources(useWifi: Boolean, useCharger: Boolean) {
        viewModelScope.launch { repository.setSources(useWifi, useCharger) }
    }

    fun setRecoveryEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setRecoveryEnabled(enabled)
            // When turned off, the service sees the preference and stops itself.
            if (enabled) InternetRecoveryService.start(appContext)
        }
    }

    fun setRecoveryIntervals(confirmSeconds: Int, checkMinutes: Int) {
        viewModelScope.launch { repository.setRecoveryIntervals(confirmSeconds, checkMinutes) }
    }

    fun onAudioFilePicked(uri: Uri) {
        stopPreview()
        viewModelScope.launch {
            runCatching {
                appContext.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val title = withContext(Dispatchers.IO) {
                AudioMetadataHelper.resolveAudioFileTitle(appContext, uri)
            }
            repository.setSelectedAudio(
                uri = uri.toString(),
                title = title,
                source = AudioSource.FILE
            )
        }
    }

    fun onRingtonePicked(uri: Uri?) {
        stopPreview()
        viewModelScope.launch {
            if (uri == null) {
                repository.setSelectedAudio(
                    uri = null,
                    title = null,
                    source = AudioSource.DEFAULT
                )
            } else {
                val title = withContext(Dispatchers.IO) {
                    AudioMetadataHelper.resolveRingtoneTitle(appContext, uri)
                }
                repository.setSelectedAudio(
                    uri = uri.toString(),
                    title = title,
                    source = AudioSource.RINGTONE
                )
            }
        }
    }

    fun togglePreview() {
        if (isPreviewPlayingFlow.value) {
            stopPreview()
            return
        }

        viewModelScope.launch {
            val settings = repository.getSettings()
            previewPlayer.play(
                uriString = settings.selectedAudioUri,
                onStarted = { usedFallback ->
                    isPreviewPlayingFlow.value = true
                    if (usedFallback) {
                        snackbarMessageFlow.value =
                            appContext.getString(R.string.error_open_audio)
                    }
                },
                onCompleted = {
                    isPreviewPlayingFlow.value = false
                },
                onError = {
                    isPreviewPlayingFlow.value = false
                    snackbarMessageFlow.value =
                        appContext.getString(R.string.error_open_audio)
                }
            )
        }
    }

    fun stopPreview() {
        if (isPreviewPlayingFlow.value) {
            previewPlayer.stop()
            isPreviewPlayingFlow.value = false
        }
    }

    fun refreshSystemStatus() {
        isWifiConnectedFlow.value = checkWifiConnected()
        alarmVolumePercentFlow.value = readAlarmVolumePercent()
    }

    fun openAlarmVolumeControls() {
        runCatching {
            val current = audioManager.getStreamVolume(AudioManager.STREAM_ALARM)
            val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            if (current == 0 && max > 0) {
                val target = (max * 0.7f).toInt().coerceAtLeast(1)
                audioManager.setStreamVolume(
                    AudioManager.STREAM_ALARM,
                    target,
                    AudioManager.FLAG_SHOW_UI
                )
            } else {
                audioManager.adjustStreamVolume(
                    AudioManager.STREAM_ALARM,
                    AudioManager.ADJUST_SAME,
                    AudioManager.FLAG_SHOW_UI
                )
            }
        }
        alarmVolumePercentFlow.value = readAlarmVolumePercent()
    }

    fun clearSnackbar() {
        snackbarMessageFlow.value = null
    }

    private fun checkWifiConnected(): Boolean = connectivityManager.isOnWifi()

    private fun readAlarmVolumePercent(): Int {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        if (max <= 0) return 100
        val current = audioManager.getStreamVolume(AudioManager.STREAM_ALARM)
        return ((current.toFloat() / max.toFloat()) * 100f).toInt().coerceIn(0, 100)
    }
}
