package com.dulink.core.model

enum class TransportType { BLE, CLASSIC_SPP }

data class TransportEndpoint(
    val type: TransportType,
    val address: String,
    val displayName: String?,
)

/** 配对列表固定按地址排序，不随名称、RSSI、连接状态或系统集合枚举顺序改变。 */
fun List<TransportEndpoint>.byPairedAddress(): List<TransportEndpoint> =
    sortedWith(compareBy<TransportEndpoint> { it.address.uppercase(java.util.Locale.ROOT) }.thenBy { it.type.name })

sealed interface LinkState {
    data object Disconnected : LinkState
    data class Connecting(val endpoint: TransportEndpoint) : LinkState
    data class Discovering(val phase: String) : LinkState
    data class Ready(val endpoint: TransportEndpoint, val sessionId: Long = 0, val serviceUuid: String? = null, val insecure: Boolean = false) : LinkState
    data object Disconnecting : LinkState
    data class Failed(val message: String) : LinkState
}

fun LinkState.canTransitionTo(next: LinkState): Boolean = when (next) {
    LinkState.Disconnected -> this is LinkState.Disconnecting || this is LinkState.Disconnected
    is LinkState.Connecting -> this is LinkState.Disconnected || this is LinkState.Failed
    is LinkState.Discovering -> this is LinkState.Connecting
    is LinkState.Ready -> this is LinkState.Connecting || this is LinkState.Discovering
    LinkState.Disconnecting -> true
    is LinkState.Failed -> this !is LinkState.Ready
}

data class ConnectionSnapshot(
    val selectedEndpoint: TransportEndpoint? = null,
    val ble: LinkState = LinkState.Disconnected,
    val spp: LinkState = LinkState.Disconnected,
    val bleEndpoint: TransportEndpoint? = null,
    val sppEndpoint: TransportEndpoint? = null,
    val pairedEndpoint: TransportEndpoint? = null,
    val systemConnectedEndpoints: List<TransportEndpoint> = emptyList(),
    val systemHomeAddress: String? = null,
) {
    val isReady: Boolean get() = ble is LinkState.Ready || spp is LinkState.Ready
    val classicConnectedEndpoints: List<TransportEndpoint> get() = systemConnectedEndpoints.filter { it.type == TransportType.CLASSIC_SPP }
    val systemHomeEndpoint: TransportEndpoint? get() = classicConnectedEndpoints.firstOrNull { it.address == systemHomeAddress }
        ?: classicConnectedEndpoints.firstOrNull()
    val isHomeConnected: Boolean get() = homeEndpoint != null
    val homeEndpoint: TransportEndpoint? get() = systemHomeEndpoint

    /** 列表的连接状态按地址匹配：同一物理设备任一通道已连（系统连接或调试通道 Ready）即视为已连接。 */
    fun isEndpointConnected(endpoint: TransportEndpoint): Boolean {
        // 同一物理地址可能同时有 BLE 与经典蓝牙端点；状态徽标不能跨传输类型串用。
        fun TransportEndpoint.matches() = type == endpoint.type && address.equals(endpoint.address, ignoreCase = true)
        return systemConnectedEndpoints.any { it.matches() } ||
            (ble is LinkState.Ready && ble.endpoint.matches()) ||
            (spp is LinkState.Ready && spp.endpoint.matches())
    }

    fun withSystemConnections(endpoints: List<TransportEndpoint>): ConnectionSnapshot {
        val unique = endpoints.distinctBy { it.type to it.address }
        return copy(systemConnectedEndpoints = unique, systemHomeAddress =
            unique.firstOrNull { it.type == TransportType.CLASSIC_SPP && it.address == systemHomeAddress }?.address ?: unique.firstOrNull { it.type == TransportType.CLASSIC_SPP }?.address)
    }
}
