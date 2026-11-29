package com.pritagoras.volvio.service

/**
 * Reports when the same Wi-Fi connection gets validated Internet back after losing it.
 * It has no timers: the length of the outage is measured when Internet returns.
 *
 * Disconnecting forgets the network, so changing networks is never a recovery.
 * Not thread safe.
 */
class InternetReturnTracker(
    private val now: () -> Long,
    private val minOutageMs: Long = MIN_OUTAGE_MS
) {
    // Networks that have had Internet. Value: when they lost it, or null while they have it.
    private val lostSince = HashMap<Any, Long?>()

    /** [links] are all the Wi-Fi networks connected now. True if a recovery must be notified. */
    fun update(links: Collection<WifiLink>): Boolean {
        lostSince.keys.retainAll(links.map { it.id }.toSet())
        var recovered = false
        for (link in links) {
            if (link.validated) {
                val since = lostSince[link.id]
                if (since != null && now() - since >= minOutageMs) recovered = true
                lostSince[link.id] = null
            } else if (link.id in lostSince && lostSince[link.id] == null) {
                lostSince[link.id] = now()
            }
        }
        return recovered
    }

    companion object {
        /** Shorter losses are treated as noise. */
        const val MIN_OUTAGE_MS = 10_000L
    }
}
