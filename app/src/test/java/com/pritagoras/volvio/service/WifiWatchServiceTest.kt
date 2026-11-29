package com.pritagoras.volvio.service

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.pritagoras.volvio.data.AlarmPreferencesRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The existing charger alarm keeps arming while recovery is enabled. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WifiWatchServiceTest {

    @Test
    fun `charger alarm still arms with internet recovery enabled`() {
        val app: Application = ApplicationProvider.getApplicationContext()
        val repository = AlarmPreferencesRepository(app)
        runBlocking {
            repository.setSources(useWifi = false, useCharger = true)
            repository.setRecoveryEnabled(true)
        }

        val controller = Robolectric.buildService(WifiWatchService::class.java).create()
        val service = controller.get()
        service.onStartCommand(WifiWatchService.startIntent(app), 0, 1)

        assertNotNull(shadowOf(service).lastForegroundNotification)
        var armed = false
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            armed = runBlocking { repository.settingsFlow.first().isArmed }
            if (!armed) Thread.sleep(10)
        }
        assertTrue(armed)

        controller.destroy()
        WifiWatchRuntimeState.reset()
        runBlocking {
            repository.setArmed(false)
            repository.setSources(useWifi = true, useCharger = false)
            repository.setRecoveryEnabled(false)
        }
    }
}
