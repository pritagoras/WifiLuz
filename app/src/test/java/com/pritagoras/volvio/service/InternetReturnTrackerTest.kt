package com.pritagoras.volvio.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InternetReturnTrackerTest {

    private var time = 0L
    private val tracker = InternetReturnTracker(now = { time })

    private fun online(id: String = "a") = WifiLink(id, validated = true)
    private fun offline(id: String = "a") = WifiLink(id, validated = false)

    private fun see(vararg links: WifiLink) = tracker.update(links.toList())

    private fun seeAfter(ms: Long, vararg links: WifiLink): Boolean {
        time += ms
        return see(*links)
    }

    @Test
    fun `wifi with internet never notifies`() {
        assertFalse(see(online()))
        assertFalse(seeAfter(HOUR, online()))
    }

    @Test
    fun `the three states are told apart`() {
        assertEquals(InternetStatus.DISCONNECTED, classifyWifi(emptyList()))
        assertEquals(InternetStatus.NO_INTERNET, classifyWifi(listOf(offline())))
        assertEquals(InternetStatus.ONLINE, classifyWifi(listOf(online())))
    }

    @Test
    fun `internet returning on the same wifi notifies exactly once per outage`() {
        see(online())
        assertFalse(see(offline()))
        // Repeated events during the outage must not restart the measurement.
        assertFalse(seeAfter(8_000, offline()))
        assertTrue(seeAfter(2_000, online()))
        assertFalse(see(online()))
        assertFalse(seeAfter(HOUR, online()))

        see(offline())
        assertTrue(seeAfter(HOUR, online()))
    }

    @Test
    fun `a brief loss is ignored`() {
        see(online())
        see(offline())
        assertFalse(seeAfter(InternetReturnTracker.MIN_OUTAGE_MS - 1, online()))
    }

    @Test
    fun `a network that never had internet is not a recovery`() {
        see(offline())
        assertFalse(seeAfter(HOUR, online()))
    }

    @Test
    fun `a full disconnection is not a recovery`() {
        see(online())
        see(offline())
        assertFalse(seeAfter(HOUR))
        assertFalse(see(online()))
    }

    @Test
    fun `switching to another wifi is not a recovery`() {
        see(online("a"))
        see(offline("a"))
        assertFalse(seeAfter(HOUR, online("b")))

        // Even if the new one connects before the old one is gone.
        see(offline("b"))
        assertFalse(seeAfter(HOUR, offline("b"), offline("c")))
        assertFalse(see(online("c")))
    }

    @Test
    fun `moving to mobile data drops the wifi and notifies nothing`() {
        see(online())
        see(offline())
        // Mobile data never reaches the tracker; Android just reports the Wi-Fi as lost.
        assertFalse(seeAfter(HOUR))
    }

    private companion object {
        const val HOUR = 3_600_000L
    }
}
