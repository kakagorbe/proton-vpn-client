package com.example.protonvpn.vpn

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The single source of truth for "are we really connected?".
 *
 * Only the tunnel itself may move this to Connected — the Connect button
 * NEVER sets it. If the tunnel fails to come up, the state becomes Failed
 * with the real error message, and the UI shows that instead of a fake
 * "connected". After the process dies the state restarts as Disconnected
 * (honest: a dead process has no tunnel).
 */
sealed interface VpnState {
    data object Disconnected : VpnState
    data object Connecting : VpnState
    data class Connected(val label: String, val sinceMs: Long) : VpnState
    data class Failed(val message: String) : VpnState
}

object VpnStateHolder {
    private val _state = MutableStateFlow<VpnState>(VpnState.Disconnected)
    val state: StateFlow<VpnState> = _state.asStateFlow()

    fun update(next: VpnState) {
        _state.value = next
    }
}
