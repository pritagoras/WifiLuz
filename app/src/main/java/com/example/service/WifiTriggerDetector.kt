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

    // Wi-Fi networks reported by the callback and not yet lost.
    private val activeNetworks = mutableSetOf<Any>()

    val isConnected: Boolean
        get() = activeNetworks.isNotEmpty()

    fun onWifiAvailable(network: Any): Boolean {
        activeNetworks.add(network)
        if (hasTriggered) return false
        if (awaitingDisconnect) return false
        hasTriggered = true
        return true
    }

    fun onWifiLost(network: Any) {
        activeNetworks.remove(network)
        if (activeNetworks.isEmpty() && !hasTriggered) {
            awaitingDisconnect = false
        }
    }
}
