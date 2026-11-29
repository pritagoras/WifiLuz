package com.pritagoras.volvio.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Live state of the recovery service; null while it is not running. */
object InternetRecoveryRuntimeState {
    private val _state = MutableStateFlow<RecoveryState?>(null)
    val state: StateFlow<RecoveryState?> = _state.asStateFlow()

    fun update(state: RecoveryState?) {
        _state.value = state
    }
}
