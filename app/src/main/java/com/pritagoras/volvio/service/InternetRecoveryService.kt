package com.pritagoras.volvio.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.pritagoras.volvio.MainActivity
import com.pritagoras.volvio.R
import com.pritagoras.volvio.data.AlarmPreferencesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Keeps watching the Wi-Fi Internet access while the app is closed. Independent from
 * [WifiWatchService]: it has its own notification and never disconnects the network,
 * so it cannot interfere with the alarm.
 */
class InternetRecoveryService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var repository: AlarmPreferencesRepository
    private lateinit var connectivityManager: ConnectivityManager
    private lateinit var notificationManager: NotificationManager

    private var engine: InternetRecoveryEngine? = null
    private var monitor: WifiLinkMonitor? = null
    private var settingsJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var attentionReason: UserActionReason? = null

    private val actions = object : RecoveryActions {
        override fun requestRevalidation(networkId: Any, currentlyValidated: Boolean) {
            val network = networkId as? Network ?: return
            // A report that matches the system's view is ignored by Android, so report the
            // opposite. Android then runs its own check; our report does not decide it.
            runCatching {
                connectivityManager.reportNetworkConnectivity(network, !currentlyValidated)
            }
        }

        override fun onStateChanged(state: RecoveryState) {
            InternetRecoveryRuntimeState.update(state)
            notificationManager.notify(NOTIFICATION_ID, buildStatusNotification(state))
        }

        override fun onRecovered() {
            serviceScope.launch { repository.setLastRecovery(System.currentTimeMillis()) }
        }

        override fun onUserActionNeeded(reason: UserActionReason) {
            if (attentionReason == reason) return
            attentionReason = reason
            notificationManager.notify(ATTENTION_NOTIFICATION_ID, buildAttentionNotification(reason))
        }

        override fun onUserActionResolved() {
            attentionReason = null
            notificationManager.cancel(ATTENTION_NOTIFICATION_ID)
        }

        override fun keepAwake(timeoutMs: Long) {
            releaseAwake()
            val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = powerManager
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Volvio::RecoveryWakeLock")
                .apply {
                    setReferenceCounted(false)
                    acquire(timeoutMs)
                }
        }

        override fun releaseAwake() {
            wakeLock?.let { if (it.isHeld) runCatching { it.release() } }
            wakeLock = null
        }
    }

    override fun onCreate() {
        super.onCreate()
        repository = AlarmPreferencesRepository(applicationContext)
        connectivityManager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        ensureNotificationChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Always enter the foreground first, as required after startForegroundService.
        startInForeground()

        if (intent?.action == ACTION_DISABLE) {
            serviceScope.launch {
                repository.setRecoveryEnabled(false)
                shutDown()
            }
            return START_NOT_STICKY
        }

        if (settingsJob?.isActive != true) {
            settingsJob = serviceScope.launch {
                repository.recoveryFlow.collect { settings ->
                    if (!settings.enabled) {
                        shutDown()
                    } else {
                        val config = settings.toConfig()
                        val running = engine
                        if (running == null) startMonitoring(config) else running.updateConfig(config)
                    }
                }
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopMonitoring()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startMonitoring(config: RecoveryConfig) {
        val newEngine = InternetRecoveryEngine(
            scope = serviceScope,
            config = config,
            actions = actions,
            now = SystemClock::elapsedRealtime
        )
        engine = newEngine
        monitor = WifiLinkMonitor(this, newEngine::update).also { it.start() }
    }

    private fun stopMonitoring() {
        monitor?.stop()
        monitor = null
        engine?.stop()
        engine = null
        actions.releaseAwake()
        actions.onUserActionResolved()
        InternetRecoveryRuntimeState.update(null)
    }

    private fun shutDown() {
        stopMonitoring()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun startInForeground() {
        val notification = buildStatusNotification(
            InternetRecoveryRuntimeState.state.value ?: RecoveryState()
        )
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

    private fun ensureNotificationChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val status = NotificationChannel(
            CHANNEL_STATUS_ID,
            getString(R.string.notif_channel_recovery_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notif_channel_recovery_desc)
            setShowBadge(false)
        }
        val attention = NotificationChannel(
            CHANNEL_ATTENTION_ID,
            getString(R.string.notif_channel_attention_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply { description = getString(R.string.notif_channel_attention_desc) }
        notificationManager.createNotificationChannel(status)
        notificationManager.createNotificationChannel(attention)
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this,
        10,
        Intent(this, MainActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun buildStatusNotification(state: RecoveryState): Notification {
        val disableIntent = PendingIntent.getService(
            this,
            11,
            Intent(this, InternetRecoveryService::class.java).setAction(ACTION_DISABLE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val text = when (state.status) {
            InternetStatus.UNKNOWN -> R.string.net_status_unknown
            InternetStatus.WIFI_OFF -> R.string.net_status_wifi_off
            InternetStatus.DISCONNECTED -> R.string.net_status_disconnected
            InternetStatus.LOCAL_ONLY -> R.string.net_status_local_only
            InternetStatus.CHECKING -> R.string.net_status_checking
            InternetStatus.NO_INTERNET -> R.string.net_status_no_internet
            InternetStatus.UNSTABLE -> R.string.net_status_unstable
            InternetStatus.CAPTIVE_PORTAL -> R.string.net_status_captive
            InternetStatus.ONLINE -> R.string.net_status_online
        }
        return NotificationCompat.Builder(this, CHANNEL_STATUS_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
            .setContentTitle(getString(R.string.recovery_title))
            .setContentText(getString(text))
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

    private fun buildAttentionNotification(reason: UserActionReason): Notification {
        val settingsIntent = PendingIntent.getActivity(
            this,
            12,
            networkSettingsIntent(),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val (title, text) = when (reason) {
            UserActionReason.CAPTIVE_PORTAL ->
                R.string.notif_captive_title to R.string.notif_captive_text
            UserActionReason.NO_INTERNET ->
                R.string.notif_no_internet_title to R.string.notif_no_internet_text
        }
        return NotificationCompat.Builder(this, CHANNEL_ATTENTION_ID)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle(getString(title))
            .setContentText(getString(text))
            .setStyle(NotificationCompat.BigTextStyle().bigText(getString(text)))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(settingsIntent)
            .addAction(
                android.R.drawable.ic_menu_preferences,
                getString(R.string.action_network_settings),
                settingsIntent
            )
            .build()
    }

    companion object {
        const val ACTION_DISABLE = "com.pritagoras.volvio.action.DISABLE_RECOVERY"

        private const val CHANNEL_STATUS_ID = "internet_recovery_channel"
        private const val CHANNEL_ATTENTION_ID = "internet_attention_channel"
        const val NOTIFICATION_ID = 4103
        private const val ATTENTION_NOTIFICATION_ID = 4104

        /** Safe to call repeatedly: there is a single instance and a single engine. */
        fun start(context: Context) {
            // Android may refuse a start from the background; the next app open retries.
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, InternetRecoveryService::class.java)
                )
            }
        }
    }
}
