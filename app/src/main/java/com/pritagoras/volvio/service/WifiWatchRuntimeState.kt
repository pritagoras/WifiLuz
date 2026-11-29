package com.pritagoras.volvio.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class WatchPhase {
    IDLE,
    WATCHING_OFFLINE,
    WATCHING_ONLINE_WAIT_DROP,
    RINGING
}

data class ServiceRuntimeState(
    val phase: WatchPhase = WatchPhase.IDLE,
    val usedFallbackTone: Boolean = false
)

object WifiWatchRuntimeState {
    private val _state = MutableStateFlow(ServiceRuntimeState())
    val state: StateFlow<ServiceRuntimeState> = _state.asStateFlow()

    fun updatePhase(phase: WatchPhase, usedFallbackTone: Boolean = _state.value.usedFallbackTone) {
        _state.value = ServiceRuntimeState(
            phase = phase,
            usedFallbackTone = usedFallbackTone
        )
    }

    fun reset() {
        _state.value = ServiceRuntimeState(phase = WatchPhase.IDLE, usedFallbackTone = false)
    }
}
