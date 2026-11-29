package com.pritagoras.volvio.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TriggerDetectorTest {

    @Test
    fun `triggers immediately on first wifi connection when started offline`() {
        val detector = TriggerDetector(initiallyConnected = false)

        assertTrue(detector.onSourceAvailable("router"))
        // Subsequent duplicate available callbacks must not re-trigger
        assertFalse(detector.onSourceAvailable("router"))
    }

    @Test
    fun `waits for disconnect before triggering when started while wifi is connected`() {
        val detector = TriggerDetector(initiallyConnected = true)

        // Existing Wi-Fi available callback should not trigger
        assertFalse(detector.onSourceAvailable("router"))

        // Power outage drops Wi-Fi
        detector.onSourceLost("router")

        // Power returns and Wi-Fi reconnects -> alarm triggers
        assertTrue(detector.onSourceAvailable("router"))
        assertFalse(detector.onSourceAvailable("router"))
    }

    @Test
    fun `does not arm the trigger while another wifi network is still up`() {
        val detector = TriggerDetector(initiallyConnected = true)
        detector.onSourceAvailable("a")
        detector.onSourceAvailable("b")

        detector.onSourceLost("a")
        assertTrue(detector.awaitingDisconnect)

        detector.onSourceLost("b")
        // After a reboot the router comes back as a new Network object
        assertTrue(detector.onSourceAvailable("c"))
    }

    @Test
    fun `charger plugged when armed rings only after unplug and replug`() {
        val detector = TriggerDetector(initiallyConnected = true)
        // The sticky battery broadcast and later level updates repeat "plugged"
        assertFalse(detector.onSourceAvailable("charger"))
        assertFalse(detector.onSourceAvailable("charger"))

        detector.onSourceLost("charger")
        detector.onSourceLost("charger")
        assertTrue(detector.onSourceAvailable("charger"))
    }
}
