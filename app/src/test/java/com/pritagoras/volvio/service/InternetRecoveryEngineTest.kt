package com.pritagoras.volvio.service

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class InternetRecoveryEngineTest {

    private class FakeActions(private val now: () -> Long) : RecoveryActions {
        /** time to (network, validated as believed by the system) */
        val requests = mutableListOf<Pair<Long, Pair<Any, Boolean>>>()
        val prompts = mutableListOf<UserActionReason>()
        var state = RecoveryState()
        var recoveries = 0
        var awake = false

        val attempts get() = requests.filter { !it.second.second }

        override fun requestRevalidation(networkId: Any, currentlyValidated: Boolean) {
            requests += now() to (networkId to currentlyValidated)
        }
        override fun onStateChanged(state: RecoveryState) { this.state = state }
        override fun onRecovered() { recoveries++ }
        override fun onUserActionNeeded(reason: UserActionReason) { prompts += reason }
        override fun onUserActionResolved() = Unit
        override fun keepAwake(timeoutMs: Long) { awake = true }
        override fun releaseAwake() { awake = false }
    }

    private class Setup(val engine: InternetRecoveryEngine, val actions: FakeActions)

    private fun TestScope.setup(checkMs: Long = 0): Setup {
        val actions = FakeActions { testScheduler.currentTime }
        val engine = InternetRecoveryEngine(
            scope = backgroundScope,
            config = RecoveryConfig(confirmDelayMs = 30_000, checkIntervalMs = checkMs),
            actions = actions,
            now = { testScheduler.currentTime }
        )
        return Setup(engine, actions)
    }

    private fun online(id: String = "a") = WifiLink(id, true, validated = true, captivePortal = false)
    private fun offline(id: String = "a") = WifiLink(id, true, validated = false, captivePortal = false)
    private fun portal(id: String = "a") = WifiLink(id, true, validated = false, captivePortal = true)

    private fun Setup.show(vararg links: WifiLink) = engine.update(true, links.toList())

    private fun TestScope.pass(ms: Long) {
        advanceTimeBy(ms)
        runCurrent()
    }

    @Test
    fun `wifi with internet takes no action and sets no timers when checks are off`() = runTest {
        val s = setup()
        s.show(online())
        pass(HOUR)
        assertEquals(InternetStatus.ONLINE, s.actions.state.status)
        assertTrue(s.actions.requests.isEmpty())
        assertFalse(s.actions.awake)
    }

    @Test
    fun `periodic check reports a validated network so Android re-tests it`() = runTest {
        val s = setup(checkMs = 5 * MINUTE)
        s.show(online())
        // Repeated capability updates must not push the next check back.
        repeat(10) {
            pass(MINUTE)
            s.show(online())
        }
        assertEquals(2, s.actions.requests.size)
        assertTrue(s.actions.requests.all { it.second.second })
    }

    @Test
    fun `wifi without internet is confirmed before the first attempt`() = runTest {
        val s = setup()
        s.show(offline())
        runCurrent()
        assertEquals(InternetStatus.CHECKING, s.actions.state.status)
        assertEquals(RecoveryPhase.CONFIRMING, s.actions.state.phase)
        assertTrue(s.actions.awake)

        pass(29_999)
        assertTrue(s.actions.requests.isEmpty())
        pass(1)
        assertEquals(1, s.actions.attempts.size)
        assertEquals(InternetStatus.NO_INTERNET, s.actions.state.status)
        assertEquals(RecoveryPhase.ATTEMPTING, s.actions.state.phase)

        pass(InternetRecoveryEngine.VERIFY_WINDOW_MS)
        assertFalse(s.actions.awake)
        assertEquals(RecoveryPhase.WAITING_RETRY, s.actions.state.phase)
    }

    @Test
    fun `a momentary loss causes no attempt and no recovery record`() = runTest {
        val s = setup()
        s.show(online())
        s.show(offline())
        pass(10_000)
        s.show(online())
        pass(HOUR)
        assertTrue(s.actions.requests.isEmpty())
        assertEquals(0, s.actions.recoveries)
        assertFalse(s.actions.awake)
    }

    @Test
    fun `attempts stop and the recovery is recorded when internet returns`() = runTest {
        val s = setup()
        s.show(offline())
        pass(30_000)
        s.show(online())
        pass(HOUR)
        assertEquals(1, s.actions.attempts.size)
        assertEquals(1, s.actions.recoveries)
        assertEquals(RecoveryPhase.IDLE, s.actions.state.phase)
        assertEquals(1, s.actions.state.attempts)
    }

    @Test
    fun `attempts are limited and spaced progressively`() = runTest {
        val s = setup()
        s.show(offline())
        pass(24 * HOUR)

        val times = s.actions.attempts.map { it.first }
        assertEquals(InternetRecoveryEngine.MAX_ATTEMPTS, times.size)
        val gaps = times.zipWithNext { a, b -> b - a }
        assertEquals(listOf(45_000L, 75_000L, 135_000L, 255_000L), gaps)
        assertEquals(RecoveryPhase.EXHAUSTED, s.actions.state.phase)
        assertTrue(UserActionReason.NO_INTERNET in s.actions.prompts)
        assertFalse(s.actions.awake)
    }

    @Test
    fun `after giving up only the slow periodic check remains`() = runTest {
        val s = setup(checkMs = 15 * MINUTE)
        s.show(offline())
        pass(30 * MINUTE)
        val before = s.actions.requests.size
        repeat(60) {
            pass(MINUTE)
            s.show(offline())
        }
        assertEquals(4, s.actions.requests.size - before)
        assertEquals(InternetRecoveryEngine.MAX_ATTEMPTS, s.actions.state.attempts)

        s.show(online())
        assertEquals(1, s.actions.recoveries)
    }

    @Test
    fun `turning periodic checks off stops the slow check`() = runTest {
        val s = setup(checkMs = 5 * MINUTE)
        s.show(offline())
        pass(HOUR)
        s.engine.updateConfig(RecoveryConfig(confirmDelayMs = 30_000, checkIntervalMs = 0))
        val count = s.actions.requests.size
        pass(HOUR)
        assertEquals(count, s.actions.requests.size)
    }

    @Test
    fun `full wifi disconnection cancels everything`() = runTest {
        val s = setup(checkMs = 5 * MINUTE)
        s.show(offline())
        pass(10_000)
        s.show()
        pass(HOUR)
        assertEquals(InternetStatus.DISCONNECTED, s.actions.state.status)

        s.engine.update(false, emptyList())
        pass(HOUR)
        assertEquals(InternetStatus.WIFI_OFF, s.actions.state.status)
        assertTrue(s.actions.requests.isEmpty())
        assertFalse(s.actions.awake)
    }

    @Test
    fun `changing network restarts the sequence for the new one`() = runTest {
        val s = setup()
        s.show(offline("a"))
        pass(30_000)
        s.show(offline("b"))
        runCurrent()
        assertEquals(RecoveryPhase.CONFIRMING, s.actions.state.phase)
        assertEquals(0, s.actions.state.attempts)
        pass(30_000)
        assertEquals("b", s.actions.attempts.last().second.first)

        s.show(online("c"))
        pass(HOUR)
        assertEquals(2, s.actions.attempts.size)
        assertEquals(1, s.actions.recoveries)
    }

    @Test
    fun `a working network is never acted on because another one is broken`() = runTest {
        val s = setup()
        s.show(offline("a"), online("b"))
        pass(HOUR)
        assertEquals(InternetStatus.ONLINE, s.actions.state.status)
        assertTrue(s.actions.requests.isEmpty())
    }

    @Test
    fun `captive portal asks the user once and makes no attempts`() = runTest {
        val s = setup(checkMs = 5 * MINUTE)
        s.show(portal())
        s.show(portal())
        pass(HOUR)
        assertEquals(InternetStatus.CAPTIVE_PORTAL, s.actions.state.status)
        assertEquals(RecoveryPhase.NEEDS_SIGN_IN, s.actions.state.phase)
        assertEquals(listOf(UserActionReason.CAPTIVE_PORTAL), s.actions.prompts)
        assertTrue(s.actions.requests.isEmpty())
    }

    @Test
    fun `a network without the internet capability is left alone`() = runTest {
        val s = setup()
        s.show(WifiLink("iot", hasInternet = false, validated = false, captivePortal = false))
        pass(HOUR)
        assertEquals(InternetStatus.LOCAL_ONLY, s.actions.state.status)
        assertTrue(s.actions.requests.isEmpty())
    }

    @Test
    fun `repeated drops are shown as unstable`() = runTest {
        val s = setup()
        repeat(3) {
            s.show(online())
            pass(5_000)
            s.show(offline())
            pass(5_000)
        }
        s.show(online())
        assertEquals(InternetStatus.UNSTABLE, s.actions.state.status)
    }

    @Test
    fun `a flapping network cannot exceed the global attempt limit`() = runTest {
        val s = setup()
        repeat(40) {
            s.show(offline())
            pass(31_000)
            s.show()
            pass(1_000)
        }
        // 40 cycles take under 22 minutes, inside one 30 minute window.
        assertEquals(InternetRecoveryEngine.MAX_ATTEMPTS_PER_WINDOW, s.actions.attempts.size)
        s.show(offline())
        runCurrent()
        assertFalse(s.actions.awake)
    }

    @Test
    fun `stop cancels pending work`() = runTest {
        val s = setup(checkMs = 5 * MINUTE)
        s.show(offline())
        runCurrent()
        s.engine.stop()
        pass(HOUR)
        assertTrue(s.actions.requests.isEmpty())
        assertFalse(s.actions.awake)
    }

    private companion object {
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
    }
}
