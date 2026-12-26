package com.dulink.core.data

import android.content.Context
import com.dulink.core.bluetooth.BluetoothBackend
import com.dulink.core.logging.SystemLogger
import com.dulink.core.model.*
import com.dulink.core.commands.SendArbiter

/** 应用作用域唯一仓库，功能页通过此边界访问平台连接。 */
class ConnectionRepository(context: Context, private val logger: SystemLogger) {
    val sendArbiter = SendArbiter()
    private val backend = BluetoothBackend(context.applicationContext)
    val snapshot = backend.snapshot
    val environment = backend.environment
    val discovery = backend.discovery
    val gatt = backend.gattState
    val logs = backend.logs

    fun refreshEnvironment() = backend.refreshEnvironment()

    /** 返回 null 表示已提交给平台；否则是未启动的原因，页面据此提示并倒计时。 */
    fun startScan(reset: Boolean = false): String? {
        if (sendArbiter.otaRunning.value) return "OTA 进行中，已跳过扫描"
        logger.user("扫描", "开始 BLE 扫描", mapOf("reset" to reset.toString()))
        val rejection = backend.startScan(reset)
        if (rejection != null) logger.user("扫描", "扫描未启动", mapOf("reason" to rejection))
        return rejection
    }

    fun stopScan() {
        logger.user("扫描", "停止扫描")
        backend.stopScan()
    }

    fun loadClassic() {
        logger.user("扫描", "读取经典蓝牙配对记录")
        backend.loadClassic()
    }

    /** 返回 null 表示已提交给系统；否则是未启动的原因，页面据此提示并倒计时。 */
    fun discoverClassic(reset: Boolean = false): String? {
        if (sendArbiter.otaRunning.value) return "OTA 进行中，已跳过搜索"
        logger.user("扫描", "开始经典蓝牙搜索", mapOf("reset" to reset.toString()))
        val rejection = backend.discoverClassic(reset)
        if (rejection != null) logger.user("扫描", "搜索未启动", mapOf("reason" to rejection))
        return rejection
    }

    fun pair(endpoint: TransportEndpoint) {
        if (sendArbiter.otaRunning.value) return
        logger.user("配对", "请求系统配对", endpointFields(endpoint))
        backend.pair(endpoint)
    }

    fun select(endpoint: TransportEndpoint) {
        logger.user("设备", "选择调试端点", endpointFields(endpoint))
        backend.select(endpoint)
    }

    fun selectSystemHome(address: String) {
        logger.user("设备", "切换首页显示设备", mapOf("address" to address))
        backend.selectSystemHome(address)
    }

    fun connect(endpoint: TransportEndpoint, uuid: String = "00001101-0000-1000-8000-00805f9b34fb") {
        if (sendArbiter.otaRunning.value) return
        val existing = snapshot.value.spp
        // 与后端一致：同端点同服务再次连接会真正重建，日志里要能看出这次不是复用。
        val rebuild = endpoint.type == TransportType.CLASSIC_SPP && existing is LinkState.Ready &&
            existing.endpoint.address == endpoint.address && existing.serviceUuid.equals(uuid, ignoreCase = true)
        logger.user(
            "连接",
            when {
                endpoint.type == TransportType.BLE -> "连接 BLE 调试通道"
                rebuild -> "同参数重建 SPP 会话（重置对端首帧仲裁）"
                else -> "连接 SPP 通道"
            },
            endpointFields(endpoint) + mapOf("sppUuid" to uuid),
        )
        backend.connect(endpoint, uuid)
    }

    fun disconnect(type: TransportType) {
        logger.user("连接", "断开通道", mapOf("transport" to type.name))
        backend.disconnect(type)
    }

    fun disconnectAll() {
        logger.user("连接", "断开全部 DuLink 调试通道")
        backend.disconnectAll()
    }

    fun disconnectDevice(address: String) {
        logger.user("连接", "断开设备通道", mapOf("address" to address))
        backend.disconnectDevice(address)
    }

    /** 真正解除系统蓝牙配对；失败时由界面回退到系统蓝牙设置。 */
    suspend fun unpairSystem(address: String, name: String? = null): Result<Unit> {
        val fields = mapOf("address" to address, "name" to name.orEmpty())
        logger.user("配对", "取消系统蓝牙配对", fields)
        val result = backend.unpair(address)
        result.onSuccess { logger.user("配对", "已取消系统蓝牙配对", fields) }
            .onFailure { logger.error("配对", "取消系统蓝牙配对失败：${it.message ?: "未知原因"}", fields) }
        return result
    }

    /** 断开系统蓝牙连接（保留配对）；失败时由界面回退到系统蓝牙设置。 */
    suspend fun disconnectSystem(address: String, name: String? = null): Result<Unit> {
        val fields = mapOf("address" to address, "name" to name.orEmpty())
        logger.user("连接", "断开系统蓝牙连接", fields)
        val result = backend.disconnectSystem(address)
        result.onSuccess { logger.user("连接", "已断开系统蓝牙连接", fields) }
            .onFailure { logger.error("连接", "断开系统蓝牙连接失败：${it.message ?: "未知原因"}", fields) }
        return result
    }

    fun clearLogs() {
        logger.user("调试日志", "清空当前调试日志窗口")
        backend.clearLogs()
    }

    suspend fun sendSpp(bytes: ByteArray) {
        logger.user("发送", "发送 SPP 数据", mapOf("bytes" to bytes.size.toString()))
        sendArbiter.manual { backend.sendSpp(bytes) }
    }

    suspend fun gattOperation(path: GattPath?, operation: String, bytes: ByteArray = byteArrayOf()) {
        logger.user(
            "GATT",
            operation,
            buildMap {
                path?.let { put("path", it.toString()) }
                if (bytes.isNotEmpty()) put("bytes", bytes.size.toString())
            },
        )
        if (operation in listOf("write", "writeNoResponse", "descriptorWrite") || sendArbiter.otaRunning.value) sendArbiter.manual { backend.gattOperation(path, operation, bytes) }
        else backend.gattOperation(path, operation, bytes)
    }

    internal suspend fun prepareOtaGatt(path: GattPath, operation: String) = sendArbiter.automatic("ota") {
        backend.gattOperation(path, operation)
    }

    internal suspend fun sendBound(binding: com.dulink.core.transport.ChannelBinding, bytes: ByteArray) {
        // OTA 传输由阶段日志和最终汇总记录，逐包日志会迅速写满系统日志并增加 IO 抖动。
        if (!sendArbiter.otaRunning.value) {
            logger.user(
                "发送",
                "指令通道发送",
                mapOf(
                    "type" to binding.type.name,
                    "session" to binding.sessionId.toString(),
                    "bytes" to bytes.size.toString(),
                ),
            )
        }
        if (binding.type == TransportType.CLASSIC_SPP) backend.sendSpp(bytes)
        else backend.gattOperation(binding.writePath, if (binding.noResponse) "writeNoResponse" else "write", bytes)
    }

    internal fun setOtaDataLogging(enabled: Boolean) = logger.setDataLoggingEnabled(enabled)

    internal fun takeSuppressedOtaDataEvents(): Long = logger.suppressedDataEvents()

    /** 仅已持有OTA租约的任务可显式恢复原端点，不放开页面的并发连接入口。 */
    internal fun reconnectOta(endpoint: TransportEndpoint, uuid: String) {
        check(sendArbiter.otaRunning.value) { "OTA 未持有通道" }
        logger.user("OTA 恢复", "重建原连接", endpointFields(endpoint) + ("uuid" to uuid))
        backend.connect(endpoint, uuid, insecure = false)
    }

    fun connectOta(endpoint: TransportEndpoint, uuid: String) {
        if (sendArbiter.otaRunning.value) return
        logger.user("OTA 连接", "连接OTA服务（Secure RFCOMM）", endpointFields(endpoint) + ("uuid" to uuid))
        backend.connect(endpoint, uuid, insecure = false)
    }
    internal fun logOtaPacket(message: String, fields: Map<String, String>) = logger.log("DATA", "OTA逐包", message, fields = fields)

    fun observeEvents(listener: (DebugEvent) -> Unit) = backend.observeEvents(listener)
    fun eventBoundary(): Long = backend.eventBoundary()

    fun logUser(action: String, message: String = "", fields: Map<String, String> = emptyMap()) =
        logger.user(action, message, fields)

    fun logError(action: String, message: String = "", fields: Map<String, String> = emptyMap()) =
        logger.error(action, message, fields)

    private fun endpointFields(endpoint: TransportEndpoint): Map<String, String> = mapOf(
        "type" to endpoint.type.name,
        "address" to endpoint.address,
        "name" to (endpoint.displayName ?: ""),
    )
}
