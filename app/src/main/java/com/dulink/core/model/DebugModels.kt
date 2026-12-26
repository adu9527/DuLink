package com.dulink.core.model

import java.util.UUID

data class AdField(val offset: Int, val type: Int?, val hex: String, val malformed: Boolean = false) {
    val description: String get() {
        val bytes = if (hex.isEmpty()) byteArrayOf() else hex.split(" ").map { it.toInt(16).toByte() }.toByteArray()
        return when (type) {
            0x01 -> "Flags"
            0x08, 0x09 -> "广播名称：${bytes.toString(Charsets.UTF_8)}"
            0x02, 0x03, 0x04, 0x05, 0x06, 0x07 -> {
                val width = when (type) { 0x02, 0x03 -> 2; 0x04, 0x05 -> 4; else -> 16 }
                val ids = bytes.toList().chunked(width).map { part ->
                    if (part.size != width) "不完整 UUID：${part.toByteArray().hex()}"
                    else {
                        val value = part.reversed().toByteArray().hex().replace(" ", "")
                        if (width == 16) "${value.take(8)}-${value.substring(8, 12)}-${value.substring(12, 16)}-${value.substring(16, 20)}-${value.substring(20)}" else "0x$value"
                    }
                }
                "服务 UUID：${ids.joinToString()}"
            }
            0x0a -> "TX Power：${bytes.firstOrNull()?.toInt() ?: "缺失"} dBm"
            0x16, 0x20, 0x21 -> "服务数据（原始小端 UUID 及载荷）"
            0xff -> if (bytes.size < 2) "厂商数据（公司 ID 不完整）" else "厂商数据 · Company ID 0x%02X%02X".format(bytes[1].toInt() and 255, bytes[0].toInt() and 255)
            else -> "未知 AD，保留原始值"
        }
    }
}

fun ByteArray.hex(): String = joinToString(" ") { "%02X".format(it.toInt() and 255) }

fun parseAdvertisement(bytes: ByteArray): List<AdField> {
    val result = mutableListOf<AdField>()
    var offset = 0
    while (offset < bytes.size) {
        val length = bytes[offset].toInt() and 255
        if (length == 0) break
        val end = offset + 1 + length
        if (end > bytes.size) {
            result += AdField(offset, bytes.getOrNull(offset + 1)?.toInt()?.and(255), bytes.copyOfRange(offset + 1, bytes.size).hex(), true)
            break
        }
        result += AdField(offset, bytes[offset + 1].toInt() and 255, bytes.copyOfRange(offset + 2, end).hex())
        offset = end
    }
    return result
}

enum class InputEncoding { HEX, ASCII, UTF8 }
enum class LineEnding(val suffix: String) { NONE(""), LF("\n"), CR("\r"), CRLF("\r\n") }

fun encodePayload(input: String, encoding: InputEncoding, ending: LineEnding): ByteArray {
    require(input.isNotEmpty()) { "输入不能为空" }
    val payload = when (encoding) {
        InputEncoding.HEX -> {
            val digits = input.withIndex().filterNot { it.value.isWhitespace() }
            digits.forEach { require(it.value.digitToIntOrNull(16) != null) { "第 ${it.index + 1} 个字符不是 HEX" } }
            require(digits.isNotEmpty() && digits.size % 2 == 0) { "HEX 必须是完整字节（偶数位）" }
            digits.chunked(2).map { ((it[0].value.digitToInt(16) shl 4) or it[1].value.digitToInt(16)).toByte() }.toByteArray()
        }
        InputEncoding.ASCII -> {
            input.forEachIndexed { index, c -> require(c.code <= 127) { "第 ${index + 1} 个字符超出 ASCII 范围" } }
            input.toByteArray(Charsets.US_ASCII)
        }
        InputEncoding.UTF8 -> input.toByteArray(Charsets.UTF_8)
    }
    return payload + ending.suffix.toByteArray(Charsets.US_ASCII)
}

data class ScanDevice(val endpoint: TransportEndpoint, val rssi: Int, val raw: ByteArray, val fields: List<AdField>, val seenThisRound: Boolean = true)
fun List<ScanDevice>.byBleSignal(): List<ScanDevice> = sortedWith(
    compareByDescending<ScanDevice> { if (it.rssi == 127) Int.MIN_VALUE else it.rssi }.thenBy { it.endpoint.address },
)

/** Android DEVICE_TYPE_CLASSIC=1、DUAL=3；未知类型不冒充经典设备。 */
fun supportsClassicDiscovery(deviceType: Int): Boolean = deviceType == 1 || deviceType == 3
data class ClassicDiscoveryDevice(val endpoint: TransportEndpoint, val rssi: Int?, val bonded: Boolean, val seenThisRound: Boolean = true)
fun List<ClassicDiscoveryDevice>.bySignal(): List<ClassicDiscoveryDevice> = sortedWith(
    compareByDescending<ClassicDiscoveryDevice> { it.seenThisRound }.thenByDescending { it.rssi ?: Int.MIN_VALUE }.thenBy { it.endpoint.address },
)

/** 展开详情期间冻结排序，但仍合并最新信号并追加新发现设备，避免「已连接自动展开」时列表永不刷新。 */
fun List<ScanDevice>.mergeKeepingOrder(latest: List<ScanDevice>): List<ScanDevice> {
    val fresh = latest.associateBy { it.endpoint.address }
    val kept = mapNotNull { fresh[it.endpoint.address] }
    val known = kept.mapTo(HashSet()) { it.endpoint.address }
    return kept + latest.filter { it.endpoint.address !in known }
}
fun List<ClassicDiscoveryDevice>.mergeNearbyKeepingOrder(latest: List<ClassicDiscoveryDevice>): List<ClassicDiscoveryDevice> {
    val fresh = latest.associateBy { it.endpoint.address }
    val kept = mapNotNull { fresh[it.endpoint.address] }
    val known = kept.mapTo(HashSet()) { it.endpoint.address }
    return kept + latest.filter { it.endpoint.address !in known }
}
fun List<ClassicDiscoveryDevice>.withDiscovered(device: ClassicDiscoveryDevice): List<ClassicDiscoveryDevice> {
    val index = indexOfFirst { it.endpoint.address == device.endpoint.address }
    if (index < 0) return (this + device).takeLast(1000)
    val old = this[index]
    return toMutableList().also { it[index] = device.copy(endpoint = device.endpoint.copy(displayName = device.endpoint.displayName ?: old.endpoint.displayName), rssi = device.rssi ?: old.rssi) }
}
/** scanError 与 message 分开：平台拒绝或配额不足时必须常驻到用户真正看到，不能被下一轮"扫描中"覆盖。 */
data class DiscoveryState(val scanning: Boolean = false, val devices: List<ScanDevice> = emptyList(), val classic: List<TransportEndpoint> = emptyList(), val message: String? = null, val classicNearby: List<ClassicDiscoveryDevice> = emptyList(), val classicScanning: Boolean = false, val pairingAddress: String? = null, val blePaired: List<TransportEndpoint> = emptyList(), val scanError: String? = null, val scanRetryAfter: Int = 0)
data class BluetoothEnvironment(val supported: Boolean = true, val enabled: Boolean = false, val scanPermission: Boolean = false, val connectPermission: Boolean = false, val locationEnabled: Boolean = true)

data class GattPath(val service: UUID, val serviceInstance: Int, val characteristic: UUID, val instance: Int, val descriptor: UUID? = null, val descriptorIndex: Int = -1) {
    override fun toString(): String = "$service#$serviceInstance / $characteristic#$instance" + (descriptor?.let { " / $it#$descriptorIndex" } ?: "")
}
data class GattAttribute(val path: GattPath, val properties: Int, val descriptors: List<GattPath>)
data class GattServiceInfo(val uuid: UUID, val instance: Int, val characteristics: List<GattAttribute>)
data class GattState(val services: List<GattServiceInfo> = emptyList(), val mtu: Int = 23, val subscriptions: Map<GattPath, String> = emptyMap())
data class DebugEvent(val sequence: Long, val session: Long, val transport: TransportType, val target: String, val kind: String, val bytes: ByteArray?, val message: String, val elapsedMs: Long, val wallTimeMs: Long, val path: GattPath? = null)
data class LogWindow(val events: List<DebugEvent> = emptyList(), val overwritten: Long = 0)

/** 展示快照与接收窗口分离；暂停显示不会丢弃底层事件。 */
class EventWindow(private val capacity: Int = 2000) {
    private val events = ArrayDeque<DebugEvent>()
    private var overwritten = 0L
    @Synchronized fun add(event: DebugEvent) {
        if (events.size == capacity) { events.removeFirst(); overwritten++ }
        events.addLast(event)
    }
    @Synchronized fun snapshot() = LogWindow(events.toList(), overwritten)
    @Synchronized fun clear() { events.clear(); overwritten = 0 }
}
