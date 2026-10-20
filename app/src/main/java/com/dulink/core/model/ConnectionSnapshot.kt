package com.dulink.core.model

enum class TransportType { BLE, CLASSIC_SPP }

data class TransportEndpoint(
    val type: TransportType,
    val address: String,
    val displayName: String?,
)

sealed interface LinkState {
    data object Disconnected : LinkState
    data class Connecting(val endpoint: TransportEndpoint) : LinkState
    data class Discovering(val phase: String) : LinkState
    data class Ready(val endpoint: TransportEndpoint) : LinkState
    data object Disconnecting : LinkState
    data class Failed(val message: String) : LinkState
}

data class ConnectionSnapshot(
    val selectedEndpoint: TransportEndpoint? = null,
    val ble: LinkState = LinkState.Disconnected,
    val spp: LinkState = LinkState.Disconnected,
) {
    val isReady: Boolean get() = ble is LinkState.Ready || spp is LinkState.Ready
}
