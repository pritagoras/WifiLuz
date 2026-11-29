package com.pritagoras.volvio.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.pritagoras.volvio.MainActivity
import com.pritagoras.volvio.R
import com.pritagoras.volvio.data.AlarmPreferencesRepository
import com.pritagoras.volvio.data.AudioMetadataHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The single foreground service. It hosts two independent features: the alarm (Wi-Fi and
 * charger) and the Internet recovery notice. It stops when neither is on.
 */
class WifiWatchService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var preferencesRepository: AlarmPreferencesRepository
    private lateinit var connectivityManager: ConnectivityManager
    private lateinit var notificationManager: NotificationManager
    private lateinit var audioManager: AudioManager

    private var wifiDetector: TriggerDetector? = null
    private var chargerDetector: TriggerDetector? = null
    private var batteryReceiver: BroadcastReceiver? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var mediaPlayer: MediaPlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var vibrator: Vibrator? = null
    private var isRinging = false
    private var startJob: Job? = null
    private var internetMonitor: WifiLinkMonitor? = null

    private val isAlarmActive: Boolean
        get() = isRinging || startJob?.isActive == true ||
            wifiDetector != null || chargerDetector != null

    override fun onCreate() {
        super.onCreate()
        preferencesRepository = AlarmPreferencesRepository(applicationContext)
        connectivityManager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        vibrator = resolveVibrator()
        ensureNotificationChannels()
        observeRecoverySetting()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_ALARM, ACTION_STOP_WATCH -> {
                stopAlarm()
                return if (internetMonitor != null) START_STICKY else START_NOT_STICKY
            }
            ACTION_MONITOR_INTERNET -> {
                enterForeground(currentNotification())
                serviceScope.launch {
                    val enabled = preferencesRepository.getRecoverySettings().enabled
                    if (!enabled && !isAlarmActive) finishService()
                }
            }
            ACTION_DISABLE_RECOVERY -> {
                val alarmActive = isAlarmActive
                serviceScope.launch {
                    preferencesRepository.setRecoveryEnabled(false)
                    stopInternetMonitor()
                    if (!isAlarmActive) finishService()
                }
                return if (alarmActive) START_STICKY else START_NOT_STICKY
            }
            ACTION_START_WATCH -> startWatching(restartedBySystem = false)
            // START_STICKY restart: the system delivers a null intent.
            null -> startWatching(restartedBySystem = true)
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        cleanupResources()
        stopInternetMonitor()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startWatching(restartedBySystem: Boolean) {
        // startForeground must run right away, before reading preferences.
        val notification = if (isRinging) {
            buildRingingNotification()
        } else {
            buildWatchingNotification(waitingForDrop = false)
        }

        enterForeground(notification)

        if (wifiDetector != null || chargerDetector != null || startJob?.isActive == true) return

        startJob = serviceScope.launch {
            val saved = preferencesRepository.getSettings()
            if (restartedBySystem && !saved.isArmed) {
                stopAlarm()
                return@launch
            }

            // When resuming, keep an outage that was already seen. A source that is down
            // now must ring on its next connection.
            if (saved.useWifi) {
                val awaiting = connectivityManager.isOnWifi() &&
                    (!saved.isArmed || saved.awaitingDisconnect)
                wifiDetector = TriggerDetector(initiallyConnected = awaiting)
                preferencesRepository.setAwaitingDisconnect(awaiting)
            }
            if (saved.useCharger) {
                val awaiting = isCharging() && (!saved.isArmed || saved.awaitingUnplug)
                chargerDetector = TriggerDetector(initiallyConnected = awaiting)
                preferencesRepository.setAwaitingUnplug(awaiting)
            }
            preferencesRepository.setArmed(true)

            updateWatchingState()
            if (saved.useWifi) registerWifiCallback()
            if (saved.useCharger) registerBatteryReceiver()
        }
    }

    private fun enterForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                } else {
                    0
                }
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun currentNotification(): Notification = when {
        isRinging -> buildRingingNotification()
        isAlarmActive -> {
            val detectors = listOfNotNull(wifiDetector, chargerDetector)
            buildWatchingNotification(
                waitingForDrop = detectors.isNotEmpty() && detectors.all { it.awaitingDisconnect }
            )
        }
        else -> buildRecoveryNotification()
    }

    private fun observeRecoverySetting() {
        serviceScope.launch {
            preferencesRepository.recoveryFlow
                .map { it.enabled }
                .distinctUntilChanged()
                .collect { enabled ->
                    if (enabled) {
                        startInternetMonitor()
                    } else if (internetMonitor != null) {
                        stopInternetMonitor()
                        if (!isAlarmActive) finishService()
                    }
                }
        }
    }

    private fun startInternetMonitor() {
        if (internetMonitor != null) return
        val tracker = InternetReturnTracker(now = SystemClock::elapsedRealtime)
        internetMonitor = WifiLinkMonitor(this) { links ->
            if (tracker.update(links)) onInternetReturned()
        }.also { it.start() }
    }

    private fun stopInternetMonitor() {
        internetMonitor?.stop()
        internetMonitor = null
    }

    private fun onInternetReturned() {
        notificationManager.notify(RESTORED_NOTIFICATION_ID, buildRestoredNotification())
        serviceScope.launch {
            preferencesRepository.setLastRecovery(System.currentTimeMillis())
        }
    }

    /** "Waiting for a drop" only while every selected source is still connected. */
    private fun updateWatchingState() {
        if (isRinging) return
        val waitingForDrop = listOfNotNull(wifiDetector, chargerDetector)
            .all { it.awaitingDisconnect }
        WifiWatchRuntimeState.updatePhase(
            if (waitingForDrop) WatchPhase.WATCHING_ONLINE_WAIT_DROP else WatchPhase.WATCHING_OFFLINE,
            usedFallbackTone = false
        )
        notificationManager.notify(NOTIFICATION_ID, buildWatchingNotification(waitingForDrop))
    }

    private fun registerBatteryReceiver() {
        if (batteryReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val plugged = intent.isPluggedIn()
                serviceScope.launch {
                    val detector = chargerDetector ?: return@launch
                    if (plugged) {
                        if (detector.onSourceAvailable(CHARGER)) triggerAlarm()
                    } else {
                        val wasAwaiting = detector.awaitingDisconnect
                        detector.onSourceLost(CHARGER)
                        if (wasAwaiting) {
                            preferencesRepository.setAwaitingUnplug(false)
                            updateWatchingState()
                        }
                    }
                }
            }
        }
        batteryReceiver = receiver
        // The battery broadcast is sticky: the current state arrives right after registering.
        ContextCompat.registerReceiver(
            this,
            receiver,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    private fun registerWifiCallback() {
        if (networkCallback != null) return

        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                serviceScope.launch {
                    val detector = wifiDetector ?: return@launch
                    if (detector.onSourceAvailable(network)) {
                        triggerAlarm()
                    }
                }
            }

            override fun onLost(network: Network) {
                serviceScope.launch {
                    val detector = wifiDetector ?: return@launch
                    // Decide from the callback's own events: querying activeNetwork here
                    // can still return the network that was just lost.
                    detector.onSourceLost(network)
                    if (!detector.isConnected) {
                        preferencesRepository.setAwaitingDisconnect(detector.awaitingDisconnect)
                        updateWatchingState()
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

        // Last resort: a tone shipped inside the app, so the alarm is never silent.
        val bundledUri = Uri.parse("android.resource://$packageName/${R.raw.alarma}")
        if (tryStartMediaPlayer(bundledUri, alarmAttrs)) {
            return false to true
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
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Volvio::AlarmWakeLock").apply {
            acquire(15 * 60 * 1000L)
        }
    }

    /** Stops the alarm only. The service stays if the Internet recovery notice is on. */
    private fun stopAlarm() {
        cleanupResources()
        WifiWatchRuntimeState.reset()
        serviceScope.launch {
            preferencesRepository.setArmed(false)
            val keepMonitoring = preferencesRepository.getRecoverySettings().enabled
            if (isAlarmActive) return@launch // Armed again in the meantime.
            if (keepMonitoring) {
                startInternetMonitor()
                runCatching { enterForeground(buildRecoveryNotification()) }
            } else {
                finishService()
            }
        }
    }

    private fun finishService() {
        stopInternetMonitor()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun cleanupResources() {
        startJob?.cancel()
        startJob = null
        isRinging = false
        wifiDetector = null
        chargerDetector = null
        batteryReceiver?.let { runCatching { unregisterReceiver(it) } }
        batteryReceiver = null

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

            val restoredChannel = NotificationChannel(
                CHANNEL_RESTORED_ID,
                getString(R.string.notif_channel_restored_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = getString(R.string.notif_channel_restored_desc)
            }

            notificationManager.createNotificationChannel(restoredChannel)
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

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    /** Ongoing notification used only while the alarm is off. */
    private fun buildRecoveryNotification(): Notification {
        val disableIntent = PendingIntent.getService(
            this,
            3,
            Intent(this, WifiWatchService::class.java).apply { action = ACTION_DISABLE_RECOVERY },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_WATCHING_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
            .setContentTitle(getString(R.string.recovery_title))
            .setContentText(getString(R.string.notif_recovery_text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent())
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                getString(R.string.action_deactivate),
                disableIntent
            )
            .build()
    }

    private fun buildRestoredNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_RESTORED_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
            .setContentTitle(getString(R.string.notif_restored_title))
            .setContentText(getString(R.string.notif_restored_text))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent())
            .build()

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
        const val ACTION_START_WATCH = "com.pritagoras.volvio.action.START_WATCH"
        const val ACTION_STOP_WATCH = "com.pritagoras.volvio.action.STOP_WATCH"
        const val ACTION_STOP_ALARM = "com.pritagoras.volvio.action.STOP_ALARM"
        const val ACTION_MONITOR_INTERNET = "com.pritagoras.volvio.action.MONITOR_INTERNET"
        const val ACTION_DISABLE_RECOVERY = "com.pritagoras.volvio.action.DISABLE_RECOVERY"
        const val RESTORED_NOTIFICATION_ID = 4103
        private const val CHANNEL_RESTORED_ID = "internet_restored_channel"

        private const val CHANNEL_WATCHING_ID = "wifi_watch_channel"
        private const val CHANNEL_ALARM_ID = "wifi_alarm_channel"
        const val NOTIFICATION_ID = 4102
        private const val CHARGER = "charger"

        /** Safe to call repeatedly: there is a single service and a single monitor. */
        fun startInternetMonitoring(context: Context) {
            val intent = Intent(context, WifiWatchService::class.java)
                .setAction(ACTION_MONITOR_INTERNET)
            // Android may refuse a start from the background; the next app open retries.
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun startIntent(context: Context): Intent =
            Intent(context, WifiWatchService::class.java).apply { action = ACTION_START_WATCH }

        fun stopIntent(context: Context): Intent =
            Intent(context, WifiWatchService::class.java).apply { action = ACTION_STOP_WATCH }

        fun stopAlarmIntent(context: Context): Intent =
            Intent(context, WifiWatchService::class.java).apply { action = ACTION_STOP_ALARM }
    }
}
