package com.example.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WifiTriggerDetectorTest {

    @Test
    fun `triggers immediately on first wifi connection when started offline`() {
        val detector = WifiTriggerDetector(initiallyConnected = false)

        assertTrue(detector.onWifiAvailable("router"))
        // Subsequent duplicate available callbacks must not re-trigger
        assertFalse(detector.onWifiAvailable("router"))
    }

    @Test
    fun `waits for disconnect before triggering when started while wifi is connected`() {
        val detector = WifiTriggerDetector(initiallyConnected = true)

        // Existing Wi-Fi available callback should not trigger
        assertFalse(detector.onWifiAvailable("router"))

        // Power outage drops Wi-Fi
        detector.onWifiLost("router")

        // Power returns and Wi-Fi reconnects -> alarm triggers
        assertTrue(detector.onWifiAvailable("router"))
        assertFalse(detector.onWifiAvailable("router"))
    }

    @Test
    fun `does not arm the trigger while another wifi network is still up`() {
        val detector = WifiTriggerDetector(initiallyConnected = true)
        detector.onWifiAvailable("a")
        detector.onWifiAvailable("b")

        detector.onWifiLost("a")
        assertTrue(detector.awaitingDisconnect)

        detector.onWifiLost("b")
        // After a reboot the router comes back as a new Network object
        assertTrue(detector.onWifiAvailable("c"))
    }
}
