package com.pritagoras.volvio.service

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.pritagoras.volvio.R
import com.pritagoras.volvio.data.AlarmPreferencesRepository
import java.time.Duration
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkCapabilities
import org.robolectric.shadows.ShadowSystemClock

/**
 * The service with no Activity, as when the app is in the background. Network and battery
 * events are simulated; this does not replace a test on a phone with the screen off.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class InternetRecoveryServiceTest {

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val repository = AlarmPreferencesRepository(app)
    private val connectivity =
        app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val notifications =
        app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private var controller: ServiceController<WifiWatchService>? = null
    private val wifi: Network = ShadowNetwork.newInstance(7)

    @Before
    fun setUp() = runBlocking {
        repository.setArmed(false)
        repository.setRecoveryEnabled(false)
        repository.setSources(useWifi = true, useCharger = false)
        WifiWatchRuntimeState.reset()
    }

    @After
    fun tearDown() {
        controller?.destroy()
        setUp()
    }

    private fun waitUntil(condition: () -> Boolean) {
        repeat(300) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(10)
        }
        assertTrue("condition not met in time", condition())
    }

    private fun settle() {
        repeat(20) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    private fun service(): WifiWatchService {
        val created = controller ?: Robolectric.buildService(WifiWatchService::class.java)
            .create()
            .also { controller = it }
        return created.get()
    }

    private fun send(action: String?) {
        service().onStartCommand(action?.let { Intent(app, WifiWatchService::class.java).setAction(it) }, 0, 1)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun enableRecovery() {
        runBlocking { repository.setRecoveryEnabled(true) }
        send(WifiWatchService.ACTION_MONITOR_INTERNET)
        waitUntil { callbacks().isNotEmpty() }
    }

    private fun callbacks() = shadowOf(connectivity).networkCallbacks.toList()

    private fun wifiState(validated: Boolean) {
        val capabilities = ShadowNetworkCapabilities.newInstance()
        if (validated) {
            shadowOf(capabilities).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
        callbacks().forEach { it.onCapabilitiesChanged(wifi, capabilities) }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun pass(seconds: Long) = ShadowSystemClock.advanceBy(Duration.ofSeconds(seconds))

    private fun restoredNotice() =
        shadowOf(notifications).getNotification(WifiWatchService.RESTORED_NOTIFICATION_ID)

    private fun ongoingTitle(): String? = shadowOf(service()).lastForegroundNotification
        ?.extras?.getCharSequence("android.title")?.toString()

    private fun plugged(value: Boolean) = Intent(Intent.ACTION_BATTERY_CHANGED)
        .putExtra(BatteryManager.EXTRA_PLUGGED, if (value) 1 else 0)

    private fun isRinging() = WifiWatchRuntimeState.state.value.phase == WatchPhase.RINGING

    private fun isArmed() = runBlocking { repository.getSettings().isArmed }

    @Test
    fun `only wifi is requested`() {
        val request = wifiNetworkRequest()
        assertTrue(request.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))
        assertFalse(request.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR))
    }

    @Test
    fun `in the background it notifies the return once and records it`() {
        enableRecovery()
        wifiState(validated = true)
        assertNull(restoredNotice())

        wifiState(validated = false)
        pass(60)
        wifiState(validated = true)
        assertNotNull(restoredNotice())
        waitUntil { runBlocking { repository.getRecoverySettings().lastRecoveryAt != null } }

        notifications.cancel(WifiWatchService.RESTORED_NOTIFICATION_ID)
        pass(60)
        wifiState(validated = true)
        assertNull(restoredNotice())
    }

    @Test
    fun `turning recovery off stops the service when the alarm is off`() {
        enableRecovery()
        assertEquals(app.getString(R.string.recovery_title), ongoingTitle())

        runBlocking { repository.setRecoveryEnabled(false) }
        waitUntil { shadowOf(service()).isStoppedBySelf }
        assertTrue(callbacks().isEmpty())
    }

    @Test
    fun `without recovery, stopping the alarm stops the service as before`() {
        send(WifiWatchService.ACTION_START_WATCH)
        waitUntil { isArmed() && callbacks().size == 1 }

        send(WifiWatchService.ACTION_STOP_WATCH)
        waitUntil { shadowOf(service()).isStoppedBySelf }
        assertFalse(isArmed())
    }

    @Test
    fun `wifi alarm still rings, and stopping it keeps recovery running`() {
        enableRecovery()
        send(WifiWatchService.ACTION_START_WATCH)
        waitUntil { isArmed() && callbacks().size == 2 }

        callbacks().forEach { it.onAvailable(wifi) }
        callbacks().forEach { it.onLost(wifi) }
        settle()
        callbacks().forEach { it.onAvailable(wifi) }
        waitUntil { isRinging() }

        send(WifiWatchService.ACTION_STOP_ALARM)
        waitUntil { ongoingTitle() == app.getString(R.string.recovery_title) }
        assertFalse(isArmed())
        assertFalse(shadowOf(service()).isStoppedBySelf)
        assertEquals(1, callbacks().size)
    }

    @Test
    fun `charger alarm still rings with recovery on`() {
        app.sendStickyBroadcast(plugged(true))
        runBlocking { repository.setSources(useWifi = false, useCharger = true) }
        enableRecovery()
        send(WifiWatchService.ACTION_START_WATCH)
        waitUntil { isArmed() }
        settle()

        app.sendStickyBroadcast(plugged(false))
        waitUntil { runBlocking { !repository.getSettings().awaitingUnplug } }
        app.sendStickyBroadcast(plugged(true))
        waitUntil { isRinging() }
    }

    @Test
    fun `turning recovery off from its action leaves the alarm armed`() {
        enableRecovery()
        send(WifiWatchService.ACTION_START_WATCH)
        waitUntil { isArmed() && callbacks().size == 2 }

        send(WifiWatchService.ACTION_DISABLE_RECOVERY)
        waitUntil { callbacks().size == 1 }
        settle()
        assertTrue(isArmed())
        assertFalse(shadowOf(service()).isStoppedBySelf)
    }

    @Test
    fun `system restart with only recovery on keeps monitoring`() {
        runBlocking { repository.setRecoveryEnabled(true) }
        send(null)
        waitUntil { ongoingTitle() == app.getString(R.string.recovery_title) }
        assertFalse(shadowOf(service()).isStoppedBySelf)
        assertFalse(isArmed())
    }

    @Test
    fun `reboot resumes monitoring only when left on and never arms the alarm`() = runBlocking {
        restoreRecovery(app)
        assertNull(shadowOf(app).nextStartedService)

        repository.setRecoveryEnabled(true)
        restoreRecovery(app)
        assertEquals(
            WifiWatchService.ACTION_MONITOR_INTERNET,
            shadowOf(app).nextStartedService.action
        )
        assertFalse(repository.getSettings().isArmed)
    }
}
