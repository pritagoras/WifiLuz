package com.example.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WifiTriggerDetectorTest {

    @Test
    fun `triggers immediately on first wifi connection when started offline`() {
        val detector = WifiTriggerDetector(initiallyConnected = false)

        assertTrue(detector.onWifiAvailable())
        // Subsequent duplicate available callbacks must not re-trigger
        assertFalse(detector.onWifiAvailable())
    }

    @Test
    fun `waits for disconnect before triggering when started while wifi is connected`() {
        val detector = WifiTriggerDetector(initiallyConnected = true)

        // Existing Wi-Fi available callback should not trigger
        assertFalse(detector.onWifiAvailable())

        // Power outage drops Wi-Fi
        detector.onWifiLost()

        // Power returns and Wi-Fi reconnects -> alarm triggers
        assertTrue(detector.onWifiAvailable())
        assertFalse(detector.onWifiAvailable())
    }
}
