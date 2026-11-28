package com.example.service

/**
 * Tracks Wi-Fi state transitions so the alarm triggers only on a fresh connection.
 *
 * - If Wi-Fi was disconnected when armed, the very first connection triggers the alarm.
 * - If Wi-Fi was already connected when armed, we wait for a drop (power outage) first,
 *   and trigger when Wi-Fi reconnects afterward.
 */
class WifiTriggerDetector(initiallyConnected: Boolean) {

    var awaitingDisconnect: Boolean = initiallyConnected
        private set

    var hasTriggered: Boolean = false
        private set

    fun onWifiAvailable(): Boolean {
        if (hasTriggered) return false
        if (awaitingDisconnect) return false
        hasTriggered = true
        return true
    }

    fun onWifiLost() {
        if (!hasTriggered) {
            awaitingDisconnect = false
        }
    }
}
