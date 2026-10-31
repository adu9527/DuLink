package com.dulink.core.ota

import java.security.MessageDigest
import java.util.zip.CRC32
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

enum class BesMode(val label: String) {
    /** 原生 BES OTA TLV；通道不同，界面显示为 SPP 2.0 或 BLE 2.0。 */
    BES_V2("BES 2.0"),
    TOTA_V2("TOTA 2.0");

    /** 原生 OTA 模式按实际通道显示，TOTA 模式保持独立名称。 */
    fun labelFor(ble: Boolean): String = when (this) {
        BES_V2 -> if (ble) "BLE 2.0" else "SPP 2.0"
        TOTA_V2 -> if (ble) "BLE TOTA 2.0" else "SPP TOTA 2.0"
    }
}
enum class BesEarMode(val label: String) { DEFAULT("固件默认"), SINGLE("单耳"), PAIR("对耳同包") }
enum class BesSpeed(val label: String, val code: Int) { DEFAULT("固件默认", 0), NORMAL("普通", 1), FAST("快速", 2) }
data class BesOptions(
    val ears: BesEarMode = BesEarMode.DEFAULT,
    val speed: BesSpeed = BesSpeed.DEFAULT,
    /** App 侧逐包发送间隔；设备通过 0x7F 指定时以设备值为准。 */
    val transferDelayMs: Long = 10L,
)
data class BesPacket(val type: Int, val payload: ByteArray)

/** BES 0.0.0.1：type + uint32 LE（低 10 位长度，高 22 位保留）。 */
object BesProtocol {
    val magic: ByteArray get() = byteArrayOf(0x42, 0x45, 0x53, 0x54)
    const val OTA_UUID = "66666666-6666-6666-6666-666666666666"
    const val OTA_CHARACTERISTIC = "77777777-7777-7777-7777-777777777777"
    const val TOTA_UUID = "86868686-8686-8686-8686-868686868686"
    const val TOTA_CHARACTERISTIC = "97979797-9797-9797-9797-979797979797"
    const val SERIAL_UUID = "00001101-0000-1000-8000-00805f9b34fb"
    const val MAX_IMAGE = 32 * 1024 * 1024
    fun le(value: Long, size: Int = 4) = ByteArray(size) { (value ushr (it * 8)).toByte() }
    fun uint(bytes: ByteArray, offset: Int = 0, size: Int = 4): Long {
        require(offset >= 0 && size in 1..4 && offset + size <= bytes.size) { "BES 响应长度不足" }
        return (0 until size).fold(0L) { value, i -> value or ((bytes[offset + i].toLong() and 255) shl (8 * i)) }
    }
    fun crc(bytes: ByteArray, offset: Int = 0, size: Int = bytes.size - offset): Long = CRC32().apply { update(bytes, offset, size) }.value
    fun packet(type: Int, payload: ByteArray = byteArrayOf()): ByteArray {
        require(payload.size <= 1023) { "BES TLV 载荷超过 1023 字节" }
        return byteArrayOf(type.toByte()) + le(payload.size.toLong()) + payload
    }
    fun resume(segment: Int, token: ByteArray = ByteArray(32)): ByteArray {
        require(token.size == 32)
        val content = token + le(segment.toLong())
        return packet(0x8c, magic + content + le(crc(content)))
    }
    fun config(image: ByteArray): ByteArray {
        require(image.size >= 4)
        // 与官方 Android SDK 一致：尾部 4 字节中的低 24 位为写入偏移；不删除尾部。
        val offset = uint(image, image.size - 4) and 0xffffff
        val content = le(88) + le(offset) + ByteArray(80)
        return packet(0x86, content + le(crc(content)))
    }
    fun validateImage(bytes: ByteArray) {
        require(bytes.size in 8..MAX_IMAGE) { "OTA 固件大小须为 8 字节至 32 MiB" }
        require(uint(bytes) == 0xffffffffL) { "请选择 BES 打包生成的 OTA bin（起始字须为 FFFFFFFF），不能直接使用烧录镜像" }
    }
}

/** 有界流式解析，适用于 RFCOMM 拆包/粘包及 BLE 通知拆包。非法长度不尝试猜测同步。 */
class BesPacketDecoder {
    private var pending = byteArrayOf()
    fun accept(bytes: ByteArray): List<BesPacket> {
        require(pending.size + bytes.size <= 65536) { "BES 接收缓冲溢出" }
        pending += bytes
        val packets = mutableListOf<BesPacket>()
        var offset = 0
        while (pending.size - offset >= 5) {
            val length = BesProtocol.uint(pending, offset + 1)
            require(length <= 1023) { "BES TLV 长度或保留位非法：$length" }
            val end = offset + 5 + length.toInt()
            if (end > pending.size) break
            packets += BesPacket(pending[offset].toInt() and 255, pending.copyOfRange(offset + 5, end))
            offset = end
        }
        pending = pending.copyOfRange(offset, pending.size)
        return packets
    }
}

/** TOTA v2 HEAD/length/payload/CRC32/TAIL；CRC 覆盖密文，握手包为明文。 */
class TotaDecoder {
    private var pending = byteArrayOf()
    fun accept(bytes: ByteArray): List<ByteArray> {
        require(pending.size + bytes.size <= 65536) { "TOTA 接收缓冲溢出" }
        pending += bytes
        val result = mutableListOf<ByteArray>()
        var offset = 0
        while (pending.size - offset >= 8) {
            require(pending.copyOfRange(offset, offset + 4).contentEquals("HEAD".toByteArray())) { "TOTA 帧头错误" }
            val length = BesProtocol.uint(pending, offset + 4)
            require(length in 1..4096) { "TOTA 帧长度非法：$length" }
            val end = offset + 16 + length.toInt()
            if (end > pending.size) break
            val payload = pending.copyOfRange(offset + 8, end - 8)
            require(pending.copyOfRange(end - 4, end).contentEquals("TAIL".toByteArray())) { "TOTA 帧尾错误" }
            require(BesProtocol.uint(pending, end - 8) == BesProtocol.crc(payload)) { "TOTA CRC32 不匹配" }
            result += payload
            offset = end
        }
        pending = pending.copyOfRange(offset, pending.size)
        return result
    }
}

object TotaProtocol {
    fun frame(payload: ByteArray) = "HEAD".toByteArray() + BesProtocol.le(payload.size.toLong()) + payload + BesProtocol.le(BesProtocol.crc(payload)) + "TAIL".toByteArray()
    fun command(opcode: Int, payload: ByteArray) = BesProtocol.le(opcode.toLong(), 2) + BesProtocol.le(payload.size.toLong(), 2) + payload
    fun hash(a: ByteArray, b: ByteArray): ByteArray {
        require(a.size in 16..128 && b.size in 16..128) { "TOTA 随机数长度非法" }
        val mixed = ByteArray(maxOf(a.size, b.size)) { i ->
            val x = a.getOrElse(i) { 0 }.toInt() and 255
            val y = b.getOrElse(i) { 0 }.toInt() and 255
            when (i % 6) { 0 -> x + y; 1 -> x * y; 2 -> x and y; 3 -> x or y; 4 -> x xor y; else -> x * x + y * y }.toByte()
        }
        return MessageDigest.getInstance("SHA-256").digest(mixed)
    }
    fun key(hash: ByteArray) = ByteArray(16) { hash[it * 2] }
    fun crypt(bytes: ByteArray, key: ByteArray, encrypt: Boolean): ByteArray {
        require(encrypt || bytes.size % 16 == 0) { "TOTA 密文未按 AES 块对齐" }
        val input = if (encrypt) bytes.copyOf((bytes.size + 15) / 16 * 16) else bytes
        return Cipher.getInstance("AES/CBC/NoPadding").apply {
            init(if (encrypt) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(ByteArray(16) { it.toByte() }))
        }.doFinal(input)
    }
}
