package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.MainActivity
import com.example.R
import com.example.data.AlarmPreferencesRepository
import com.example.data.AudioMetadataHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class WifiWatchService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var preferencesRepository: AlarmPreferencesRepository
    private lateinit var connectivityManager: ConnectivityManager
    private lateinit var notificationManager: NotificationManager
    private lateinit var audioManager: AudioManager

    private var triggerDetector: WifiTriggerDetector? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var mediaPlayer: MediaPlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var vibrator: Vibrator? = null
    private var isRinging = false

    override fun onCreate() {
        super.onCreate()
        preferencesRepository = AlarmPreferencesRepository(applicationContext)
        connectivityManager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        vibrator = resolveVibrator()
        ensureNotificationChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_ALARM, ACTION_STOP_WATCH -> {
                stopAllAndFinish()
                return START_NOT_STICKY
            }
            ACTION_START_WATCH, null -> {
                startWatching()
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        cleanupResources()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startWatching() {
        val currentlyConnected = isCurrentlyOnWifi()
        if (triggerDetector == null) {
            triggerDetector = WifiTriggerDetector(initiallyConnected = currentlyConnected)
        }

        val initialPhase = if (currentlyConnected) {
            WatchPhase.WATCHING_ONLINE_WAIT_DROP
        } else {
            WatchPhase.WATCHING_OFFLINE
        }
        if (!isRinging) {
            WifiWatchRuntimeState.updatePhase(initialPhase, usedFallbackTone = false)
        }

        val notification = if (isRinging) {
            buildRingingNotification()
        } else {
            buildWatchingNotification(currentlyConnected)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                } else {
                    0
                }
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        serviceScope.launch {
            preferencesRepository.setArmed(true)
        }

        registerWifiCallback()
    }

    private fun registerWifiCallback() {
        if (networkCallback != null) return

        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                serviceScope.launch {
                    val detector = triggerDetector ?: return@launch
                    if (detector.onWifiAvailable(network)) {
                        triggerAlarm()
                    }
                }
            }

            override fun onLost(network: Network) {
                serviceScope.launch {
                    val detector = triggerDetector ?: return@launch
                    // Decide from the callback's own events: querying activeNetwork here
                    // can still return the network that was just lost.
                    detector.onWifiLost(network)
                    if (!detector.isConnected) {
                        if (!isRinging) {
                            WifiWatchRuntimeState.updatePhase(WatchPhase.WATCHING_OFFLINE)
                            notificationManager.notify(
                                NOTIFICATION_ID,
                                buildWatchingNotification(waitingForDrop = false)
                            )
                        }
                    }
                }
            }
        }

        networkCallback = callback
        connectivityManager.registerNetworkCallback(request, callback)
    }

    private fun triggerAlarm() {
        if (isRinging) return
        isRinging = true

        acquireWakeLock()

        serviceScope.launch {
            val settings = preferencesRepository.getSettings()
            val (startedCustom, fallbackUsed) = startAlarmPlayback(settings.selectedAudioUri)
            if (!startedCustom && !fallbackUsed) {
                WifiWatchRuntimeState.updatePhase(WatchPhase.RINGING, usedFallbackTone = true)
            } else {
                WifiWatchRuntimeState.updatePhase(WatchPhase.RINGING, usedFallbackTone = fallbackUsed)
            }
            startVibration()
            notificationManager.notify(NOTIFICATION_ID, buildRingingNotification())
        }
    }

    private fun startAlarmPlayback(customUriString: String?): Pair<Boolean, Boolean> {
        requestAlarmAudioFocus()

        val alarmAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()

        if (!customUriString.isNullOrBlank()) {
            val customUri = runCatching { Uri.parse(customUriString) }.getOrNull()
            if (customUri != null && tryStartMediaPlayer(customUri, alarmAttrs)) {
                return true to false
            }
        }

        val fallbackUri = AudioMetadataHelper.getDefaultAlarmUri()
        if (fallbackUri != null && tryStartMediaPlayer(fallbackUri, alarmAttrs)) {
            val hadCustomUri = !customUriString.isNullOrBlank()
            return false to hadCustomUri
        }

        return false to true
    }

    private fun tryStartMediaPlayer(uri: Uri, attributes: AudioAttributes): Boolean {
        return runCatching {
            val player = MediaPlayer().apply {
                setAudioAttributes(attributes)
                setDataSource(applicationContext, uri)
                isLooping = true
                setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
                prepare()
                start()
            }
            mediaPlayer?.release()
            mediaPlayer = player
            true
        }.getOrElse {
            false
        }
    }

    private fun requestAlarmAudioFocus() {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attrs)
                .setAcceptsDelayedFocusGain(false)
                .build()
            audioFocusRequest = request
            audioManager.requestAudioFocus(request)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                null,
                AudioManager.STREAM_ALARM,
                AudioManager.AUDIOFOCUS_GAIN
            )
        }
    }

    private fun startVibration() {
        val vib = vibrator ?: return
        if (!vib.hasVibrator()) return

        val pattern = longArrayOf(0, 600, 400, 600, 1200)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val effect = VibrationEffect.createWaveform(pattern, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val attrs = android.os.VibrationAttributes.Builder()
                    .setUsage(android.os.VibrationAttributes.USAGE_ALARM)
                    .build()
                vib.vibrate(effect, attrs)
            } else {
                @Suppress("DEPRECATION")
                val audioAttrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .build()
                @Suppress("DEPRECATION")
                vib.vibrate(effect, audioAttrs)
            }
        } else {
            @Suppress("DEPRECATION")
            vib.vibrate(pattern, 0)
        }
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LuzWiFi::AlarmWakeLock").apply {
            acquire(15 * 60 * 1000L)
        }
    }

    private fun stopAllAndFinish() {
        cleanupResources()
        WifiWatchRuntimeState.reset()
        serviceScope.launch {
            preferencesRepository.setArmed(false)
            ServiceCompat.stopForeground(this@WifiWatchService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun cleanupResources() {
        isRinging = false
        triggerDetector = null

        networkCallback?.let { cb ->
            runCatching { connectivityManager.unregisterNetworkCallback(cb) }
        }
        networkCallback = null

        mediaPlayer?.let { player ->
            runCatching {
                if (player.isPlaying) player.stop()
                player.release()
            }
        }
        mediaPlayer = null

        vibrator?.let { vib ->
            runCatching { vib.cancel() }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioFocusRequest?.let { req ->
                runCatching { audioManager.abandonAudioFocusRequest(req) }
            }
        } else {
            @Suppress("DEPRECATION")
            runCatching { audioManager.abandonAudioFocus(null) }
        }
        audioFocusRequest = null

        wakeLock?.let { lock ->
            if (lock.isHeld) {
                runCatching { lock.release() }
            }
        }
        wakeLock = null
    }

    private fun isCurrentlyOnWifi(): Boolean {
        val activeNetwork = connectivityManager.activeNetwork ?: return false
        val capabilities = connectivityManager.getNetworkCapabilities(activeNetwork) ?: return false
        return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    private fun resolveVibrator(): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            manager.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
    }

    private fun ensureNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val watchChannel = NotificationChannel(
                CHANNEL_WATCHING_ID,
                getString(R.string.notif_channel_watching_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notif_channel_watching_desc)
                setShowBadge(false)
            }

            val alarmChannel = NotificationChannel(
                CHANNEL_ALARM_ID,
                getString(R.string.notif_channel_alarm_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = getString(R.string.notif_channel_alarm_desc)
                setSound(null, null)
                enableVibration(false)
            }

            notificationManager.createNotificationChannel(watchChannel)
            notificationManager.createNotificationChannel(alarmChannel)
        }
    }

    private fun buildWatchingNotification(waitingForDrop: Boolean): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, WifiWatchService::class.java).apply { action = ACTION_STOP_WATCH },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val contentText = if (waitingForDrop) {
            getString(R.string.notif_watching_text_online)
        } else {
            getString(R.string.notif_watching_text_offline)
        }

        return NotificationCompat.Builder(this, CHANNEL_WATCHING_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(getString(R.string.notif_watching_title))
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                getString(R.string.action_deactivate),
                stopIntent
            )
            .build()
    }

    private fun buildRingingNotification(): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopAlarmIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, WifiWatchService::class.java).apply { action = ACTION_STOP_ALARM },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ALARM_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(getString(R.string.notif_ringing_title))
            .setContentText(getString(R.string.notif_ringing_text))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(openAppIntent)
            .addAction(
                android.R.drawable.ic_media_pause,
                getString(R.string.action_stop_alarm),
                stopAlarmIntent
            )
            .build()
    }

    companion object {
        const val ACTION_START_WATCH = "com.example.action.START_WATCH"
        const val ACTION_STOP_WATCH = "com.example.action.STOP_WATCH"
        const val ACTION_STOP_ALARM = "com.example.action.STOP_ALARM"

        private const val CHANNEL_WATCHING_ID = "wifi_watch_channel"
        private const val CHANNEL_ALARM_ID = "wifi_alarm_channel"
        private const val NOTIFICATION_ID = 4102

        fun startIntent(context: Context): Intent =
            Intent(context, WifiWatchService::class.java).apply { action = ACTION_START_WATCH }

        fun stopIntent(context: Context): Intent =
            Intent(context, WifiWatchService::class.java).apply { action = ACTION_STOP_WATCH }

        fun stopAlarmIntent(context: Context): Intent =
            Intent(context, WifiWatchService::class.java).apply { action = ACTION_STOP_ALARM }
    }
}
