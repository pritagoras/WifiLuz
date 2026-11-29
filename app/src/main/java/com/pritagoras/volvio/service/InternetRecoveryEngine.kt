package com.pritagoras.volvio.service

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class RecoveryPhase {
    IDLE,
    /** Waiting to see whether the loss is real. */
    CONFIRMING,
    /** Android was asked to re-check the network; waiting for the result. */
    ATTEMPTING,
    WAITING_RETRY,
    /** Captive portal: only the user can sign in. */
    NEEDS_SIGN_IN,
    /** No more quick attempts for this outage. */
    EXHAUSTED
}

data class RecoveryState(
    val status: InternetStatus = InternetStatus.UNKNOWN,
    val phase: RecoveryPhase = RecoveryPhase.IDLE,
    val attempts: Int = 0
)

data class RecoveryConfig(
    /** How long Internet must be missing before acting. */
    val confirmDelayMs: Long = 30_000,
    /** Re-check period; 0 means react only to system events. */
    val checkIntervalMs: Long = 5 * 60_000L
)

enum class UserActionReason { NO_INTERNET, CAPTIVE_PORTAL }

interface RecoveryActions {
    /**
     * Asks Android to validate the network again. [currentlyValidated] is what Android
     * believes now; the system only re-checks when the report disagrees with it.
     */
    fun requestRevalidation(networkId: Any, currentlyValidated: Boolean)
    fun onStateChanged(state: RecoveryState)
    fun onRecovered()
    fun onUserActionNeeded(reason: UserActionReason)
    fun onUserActionResolved()
    /** Keep the CPU awake while an outage is being confirmed. */
    fun keepAwake(timeoutMs: Long)
    fun releaseAwake()
}

/**
 * Decides when to try to recover Internet on a Wi-Fi network that stays connected.
 * It never disconnects or toggles Wi-Fi. Timers exist only while there is something to do.
 *
 * Not thread safe: call it from the thread of [scope].
 */
class InternetRecoveryEngine(
    private val scope: CoroutineScope,
    private var config: RecoveryConfig,
    private val actions: RecoveryActions,
    private val now: () -> Long
) {
    private var wifiEnabled = true
    private var links: List<WifiLink> = emptyList()

    private var outageJob: Job? = null
    private var outageNetwork: Any? = null
    private var checkJob: Job? = null
    private var checkNetwork: Any? = null

    private var phase = RecoveryPhase.IDLE
    private var attempts = 0
    private var outageConfirmed = false
    private var lastOnlineNetwork: Any? = null
    private val recentAttempts = ArrayDeque<Long>()
    private val recentDrops = ArrayDeque<Long>()
    private var published: RecoveryState? = null

    fun update(wifiEnabled: Boolean, links: List<WifiLink>) {
        this.wifiEnabled = wifiEnabled
        this.links = if (wifiEnabled) links else emptyList()
        evaluate()
    }

    fun updateConfig(newConfig: RecoveryConfig) {
        if (newConfig == config) return
        config = newConfig
        stopChecks()
        // An exhausted outage restarts its slow re-check with the new period.
        if (phase == RecoveryPhase.EXHAUSTED) {
            outageJob?.cancel()
            outageJob = scope.launch { slowRecheck() }
        }
        evaluate()
    }

    fun stop() {
        cancelOutage()
        stopChecks()
    }

    private fun evaluate() {
        val link = selectLink(links, outageNetwork)

        // A network that was working and stopped validating (not a plain disconnect).
        if (link != null && !link.validated && link.id == lastOnlineNetwork) {
            recentDrops.addLast(now())
        }
        lastOnlineNetwork = link?.takeIf { it.validated }?.id

        when {
            link == null || (!link.validated && !link.captivePortal && !link.hasInternet) -> {
                // Nothing to recover. A confirmed outage is remembered until Internet returns.
                cancelOutage()
                stopChecks()
                phase = RecoveryPhase.IDLE
                actions.onUserActionResolved()
            }

            link.validated -> {
                cancelOutage()
                phase = RecoveryPhase.IDLE
                actions.onUserActionResolved()
                if (outageConfirmed) {
                    outageConfirmed = false
                    actions.onRecovered()
                }
                startChecks(link.id)
            }

            link.captivePortal -> {
                cancelOutage()
                stopChecks()
                if (phase != RecoveryPhase.NEEDS_SIGN_IN) {
                    phase = RecoveryPhase.NEEDS_SIGN_IN
                    actions.onUserActionNeeded(UserActionReason.CAPTIVE_PORTAL)
                }
            }

            // Capability updates for the same network must not restart the sequence.
            outageNetwork != link.id -> {
                cancelOutage()
                stopChecks()
                actions.onUserActionResolved()
                startOutage(link.id)
            }
        }
        publish()
    }

    private fun startOutage(networkId: Any) {
        outageNetwork = networkId
        attempts = 0
        phase = RecoveryPhase.CONFIRMING
        outageJob = scope.launch {
            if (hasAttemptSlot()) {
                actions.keepAwake(config.confirmDelayMs + VERIFY_WINDOW_MS + 5_000)
            }
            delay(config.confirmDelayMs)
            outageConfirmed = true

            while (attempts < MAX_ATTEMPTS && takeAttemptSlot()) {
                attempts++
                phase = RecoveryPhase.ATTEMPTING
                publish()
                actions.requestRevalidation(networkId, currentlyValidated = false)
                delay(VERIFY_WINDOW_MS)
                actions.releaseAwake()

                if (attempts == ATTEMPTS_BEFORE_ASKING) {
                    actions.onUserActionNeeded(UserActionReason.NO_INTERNET)
                }
                if (attempts < MAX_ATTEMPTS) {
                    phase = RecoveryPhase.WAITING_RETRY
                    publish()
                    delay(backoffMs(attempts))
                }
            }

            actions.releaseAwake()
            phase = RecoveryPhase.EXHAUSTED
            publish()
            actions.onUserActionNeeded(UserActionReason.NO_INTERNET)
            slowRecheck()
        }
    }

    /** After giving up, only the normal periodic check remains (if the user keeps it on). */
    private suspend fun slowRecheck() {
        val networkId = outageNetwork ?: return
        while (config.checkIntervalMs > 0) {
            delay(config.checkIntervalMs)
            actions.requestRevalidation(networkId, currentlyValidated = false)
        }
    }

    private fun cancelOutage() {
        if (outageJob != null) actions.releaseAwake()
        outageJob?.cancel()
        outageJob = null
        outageNetwork = null
    }

    /**
     * Android does not re-test a validated network on a fixed schedule, so a router that
     * loses its uplink can stay "validated". These checks only run while the CPU is awake.
     */
    private fun startChecks(networkId: Any) {
        if (config.checkIntervalMs <= 0) return
        if (checkNetwork == networkId && checkJob?.isActive == true) return
        stopChecks()
        checkNetwork = networkId
        checkJob = scope.launch {
            while (true) {
                delay(config.checkIntervalMs)
                actions.requestRevalidation(networkId, currentlyValidated = true)
                // The "unstable" label expires with time, not with an event.
                publish()
            }
        }
    }

    private fun stopChecks() {
        checkJob?.cancel()
        checkJob = null
        checkNetwork = null
    }

    /** Global limit, so a flapping network cannot cause endless attempts. */
    private fun takeAttemptSlot(): Boolean {
        if (!hasAttemptSlot()) return false
        recentAttempts.addLast(now())
        return true
    }

    private fun hasAttemptSlot(): Boolean {
        recentAttempts.removeOlderThan(now() - ATTEMPT_WINDOW_MS)
        return recentAttempts.size < MAX_ATTEMPTS_PER_WINDOW
    }

    private fun currentStatus(): InternetStatus {
        recentDrops.removeOlderThan(now() - UNSTABLE_WINDOW_MS)
        val raw = classifyWifi(wifiEnabled, links)
        return when {
            raw == InternetStatus.NO_INTERNET && phase == RecoveryPhase.CONFIRMING ->
                InternetStatus.CHECKING
            (raw == InternetStatus.ONLINE || raw == InternetStatus.NO_INTERNET) &&
                recentDrops.size >= UNSTABLE_DROPS -> InternetStatus.UNSTABLE
            else -> raw
        }
    }

    private fun publish() {
        val state = RecoveryState(currentStatus(), phase, attempts)
        if (state == published) return
        published = state
        actions.onStateChanged(state)
    }

    private fun ArrayDeque<Long>.removeOlderThan(limit: Long) {
        while (isNotEmpty() && first() <= limit) removeFirst()
    }

    companion object {
        const val MAX_ATTEMPTS = 5
        const val VERIFY_WINDOW_MS = 15_000L
        const val ATTEMPTS_BEFORE_ASKING = 2
        const val MAX_ATTEMPTS_PER_WINDOW = 10
        const val ATTEMPT_WINDOW_MS = 30 * 60_000L
        const val UNSTABLE_DROPS = 3
        const val UNSTABLE_WINDOW_MS = 10 * 60_000L
        private const val MAX_BACKOFF_MS = 8 * 60_000L

        /** 30 s, 1 min, 2 min, 4 min, 8 min. */
        fun backoffMs(attempt: Int): Long =
            (30_000L shl (attempt - 1).coerceIn(0, 10)).coerceAtMost(MAX_BACKOFF_MS)
    }
}
