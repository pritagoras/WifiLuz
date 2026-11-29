package com.pritagoras.volvio.service

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.NetworkCapabilities
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.pritagoras.volvio.data.AlarmPreferencesRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class InternetRecoveryAndroidTest {

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val repository = AlarmPreferencesRepository(app)

    @Before
    fun reset() = runBlocking {
        repository.setRecoveryEnabled(false)
    }

    private fun waitUntil(condition: () -> Boolean) {
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(10)
        }
        assertTrue("condition not met in time", condition())
    }

    private fun capabilities(vararg values: Int): NetworkCapabilities {
        val capabilities = ShadowNetworkCapabilities.newInstance()
        values.forEach { shadowOf(capabilities).addCapability(it) }
        return capabilities
    }

    @Test
    fun `maps Android capabilities to the link state`() {
        val declared = capabilities(NetworkCapabilities.NET_CAPABILITY_INTERNET).toWifiLink("a")
        assertEquals(InternetStatus.NO_INTERNET, classifyWifi(true, listOf(declared)))

        val validated = capabilities(
            NetworkCapabilities.NET_CAPABILITY_INTERNET,
            NetworkCapabilities.NET_CAPABILITY_VALIDATED
        ).toWifiLink("a")
        assertEquals(InternetStatus.ONLINE, classifyWifi(true, listOf(validated)))

        val portal = capabilities(
            NetworkCapabilities.NET_CAPABILITY_INTERNET,
            NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL
        ).toWifiLink("a")
        assertEquals(InternetStatus.CAPTIVE_PORTAL, classifyWifi(true, listOf(portal)))

        assertEquals(InternetStatus.DISCONNECTED, classifyWifi(true, emptyList()))
        assertEquals(InternetStatus.WIFI_OFF, classifyWifi(false, emptyList()))
    }

    @Test
    fun `recovery is off by default and does not touch alarm settings`() = runBlocking {
        repository.setSources(useWifi = true, useCharger = true)
        val alarmBefore = repository.getSettings()

        repository.setRecoveryEnabled(true)
        repository.setRecoveryIntervals(confirmSeconds = 60, checkMinutes = 15)
        repository.setLastRecovery(1234L)

        assertEquals(alarmBefore, repository.getSettings())
        val recovery = repository.getRecoverySettings()
        assertEquals(RecoveryConfig(60_000, 15 * 60_000L), recovery.toConfig())
        assertEquals(1234L, recovery.lastRecoveryAt)
    }

    @Test
    fun `reboot restarts recovery only when the user left it on`() = runBlocking {
        restoreRecovery(app)
        assertEquals(null, shadowOf(app).nextStartedService)

        repository.setRecoveryEnabled(true)
        restoreRecovery(app)
        assertEquals(
            InternetRecoveryService::class.java.name,
            shadowOf(app).nextStartedService.component?.className
        )
    }

    @Test
    fun `boot receiver is registered and ignores other actions`() {
        val boot = Intent(Intent.ACTION_BOOT_COMPLETED).setPackage(app.packageName)
        assertTrue(app.packageManager.queryBroadcastReceivers(boot, 0).isNotEmpty())

        BootReceiver().onReceive(app, Intent("other.action"))
        assertEquals(null, shadowOf(app).nextStartedService)
    }

    @Test
    fun `service restarted with the app closed runs in the foreground while enabled`() {
        runBlocking { repository.setRecoveryEnabled(true) }
        val controller = Robolectric.buildService(InternetRecoveryService::class.java).create()
        val service = controller.get()

        // A START_STICKY restart delivers a null intent.
        service.onStartCommand(null, 0, 1)
        assertNotNull(shadowOf(service).lastForegroundNotification)
        waitUntil { InternetRecoveryRuntimeState.state.value != null }

        // Turning it off stops the service by itself.
        runBlocking { repository.setRecoveryEnabled(false) }
        waitUntil { shadowOf(service).isStoppedBySelf }
        controller.destroy()
        assertEquals(null, InternetRecoveryRuntimeState.state.value)
    }

    @Test
    fun `notification action turns recovery off`() {
        runBlocking { repository.setRecoveryEnabled(true) }
        val controller = Robolectric.buildService(InternetRecoveryService::class.java).create()
        val service = controller.get()

        service.onStartCommand(
            Intent(InternetRecoveryService.ACTION_DISABLE), 0, 1
        )
        waitUntil { shadowOf(service).isStoppedBySelf }
        assertEquals(false, runBlocking { repository.getRecoverySettings().enabled })
        controller.destroy()
    }

    @Test
    fun `the alarm service and its permissions are still declared`() {
        val context: Context = app
        listOf(WifiWatchService::class.java, InternetRecoveryService::class.java).forEach {
            context.packageManager.getServiceInfo(ComponentName(context, it), 0)
        }
        val permissions = context.packageManager
            .getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
            .requestedPermissions
            .orEmpty()
        assertTrue("android.permission.ACCESS_NETWORK_STATE" in permissions)
        assertTrue("android.permission.WAKE_LOCK" in permissions)
        assertTrue(permissions.none { "LOCATION" in it })
    }
}
