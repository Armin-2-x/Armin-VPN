package com.example.vpn.service

import com.example.core.model.ConnectionState
import com.example.core.model.TrafficTelemetry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Single source of truth for real-time VPN service state and telemetry.
 * Only updated by ArminVpnService and real network/traffic callbacks.
 */
object VpnSessionManager {
    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _telemetry = MutableStateFlow(TrafficTelemetry())
    val telemetry: StateFlow<TrafficTelemetry> = _telemetry.asStateFlow()

    private val _isNetworkOnline = MutableStateFlow(true)
    val isNetworkOnline: StateFlow<Boolean> = _isNetworkOnline.asStateFlow()

    fun updateState(state: ConnectionState) {
        _connectionState.value = state
    }

    fun updateTelemetry(telemetry: TrafficTelemetry) {
        _telemetry.value = telemetry
    }

    fun resetTelemetry() {
        _telemetry.value = TrafficTelemetry()
    }

    fun updateNetworkOnline(online: Boolean) {
        _isNetworkOnline.value = online
    }
}
