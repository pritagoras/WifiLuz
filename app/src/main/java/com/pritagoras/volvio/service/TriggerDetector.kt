package com.pritagoras.volvio.service

/**
 * Tracks one signal (Wi-Fi or charger) so the alarm triggers only on a fresh connection.
 *
 * - Disconnected when armed: the first connection triggers the alarm.
 * - Connected when armed: waits for a drop (power outage) and triggers on reconnection.
 */
class TriggerDetector(initiallyConnected: Boolean) {

    var awaitingDisconnect: Boolean = initiallyConnected
        private set

    var hasTriggered: Boolean = false
        private set

    // Sources reported as connected and not yet lost.
    private val activeNetworks = mutableSetOf<Any>()

    val isConnected: Boolean
        get() = activeNetworks.isNotEmpty()

    fun onSourceAvailable(network: Any): Boolean {
        activeNetworks.add(network)
        if (hasTriggered) return false
        if (awaitingDisconnect) return false
        hasTriggered = true
        return true
    }

    fun onSourceLost(network: Any) {
        activeNetworks.remove(network)
        if (activeNetworks.isEmpty() && !hasTriggered) {
            awaitingDisconnect = false
        }
    }
}
