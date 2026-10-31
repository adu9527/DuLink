package com.dulink.core.ota

import org.tukaani.xz.LZMAInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

data class FirmwareIdentity(val chip: String, val format: String, val buildDate: String, val firmwareCode: String, val verification: String, val ota: Boolean)

data class FirmwareInspection(val identity: FirmwareIdentity?, val warning: String?)

fun formatFirmwareBuildDate(value: String): String {
    val normalized = value.trim().replace(Regex("\\s+"), " ")
    for (pattern in listOf("MMM d yyyy HH:mm:ss", "yyyy-MM-dd HH:mm:ss", "yyyy/MM/dd HH:mm:ss", "yyyy年MM月dd日HH:mm:ss")) {
        val parser = java.text.SimpleDateFormat(pattern, java.util.Locale.US).apply { isLenient = false }
        val position = java.text.ParsePosition(0)
        val date = parser.parse(normalized, position)
        if (date != null && position.index == normalized.length) return java.text.SimpleDateFormat("yyyy年MM月dd日HH:mm:ss", java.util.Locale.CHINA).format(date)
    }
    return if (normalized.isEmpty()) "未嵌入" else normalized
}

/** 对照 DuCom FirmwareAnalyzer 的 BES 结构/校验规则移植；不以文件名推断芯片。 */
object FirmwareInspector {
    private val footerPrefix = "CRC32_OF_IMAGE=0x".toByteArray()

    /** 协议必需条件仍须满足；本地识别规则仅提供信息，不作为新版固件的准入条件。 */
    fun inspectForSelection(file: ByteArray): FirmwareInspection {
        BesProtocol.validateImage(file)
        return try {
            val identity = inspect(file)
            FirmwareInspection(identity, if (identity.ota) null else "未识别为已知 OTA 格式，文件已选中，仍可开始升级。")
        } catch (e: java.util.concurrent.CancellationException) {
            throw e
        } catch (e: Exception) {
            FirmwareInspection(null, "固件信息未能识别或校验：${e.message ?: "当前规则不支持此文件"}。文件已选中，仍可开始升级。")
        }
    }

    fun inspect(file: ByteArray): FirmwareIdentity {
        require(file.size in 8..BesProtocol.MAX_IMAGE) { "文件为空、过短或超过 32 MiB" }
        val footerOffset = file.size - 26
        val compressed = footerOffset >= 4 && file.copyOfRange(0, 4).all { it.toInt() == -1 } && matches(file, footerOffset, footerPrefix)
        val image = if (compressed) decode(file, footerOffset) else file
        val marker = "\nCHIP=".toByteArray()
        val starts = mutableListOf<Int>()
        for (index in image.indices) if (image[index] == 10.toByte() && matches(image, index, marker)) {
            starts += index
            require(starts.size <= 1) { "存在多个 CHIP 信息段，无法唯一识别" }
        }
        require(starts.size == 1) { if (starts.isEmpty()) "未识别 BES build_info，不能确认芯片型号或 OTA 格式" else "存在多个 CHIP 信息段，无法唯一识别" }
        val begin = starts.single()
        val end = (begin until minOf(image.size, begin + 8199)).firstOrNull { image[it].toInt() == 0 } ?: error("BES 信息段缺少结束符或过长")
        val text = image.copyOfRange(begin, end).toString(Charsets.ISO_8859_1)
        val entries = Regex("(?:^|\n)([A-Z_0-9]+)=([^\r\n]*)").findAll(text).toList()
        require(entries.map { it.groupValues[1] }.distinct().size == entries.size) { "BES 信息字段重复" }
        val fields = entries.associate { it.groupValues[1] to it.groupValues[2] }
        val chip = fields["CHIP"].orEmpty()
        require(Regex("best[0-9A-Za-z_]+", RegexOption.IGNORE_CASE).matches(chip) && fields.containsKey("KERNEL") && fields.containsKey("BUILD_DATE")) { "信息段不足以确认 BES 固件结构" }
        val crcMatch = Regex("(?<=\n)CRC32_OF_IMAGE=0x([0-9A-Fa-f]{8})(?=\r?\n|$)").find(text)
        var crcValid = false
        var imageValid = false
        if (crcMatch != null) {
            val stored = crcMatch.groupValues[1]
            val offset = begin + crcMatch.groups[1]!!.range.first
            crcValid = BesProtocol.crc(image, 0, offset) == stored.toLong(16)
            // 部分交付镜像在 build_info 之前另有原厂 CRC 槽，build_info 仅保存它的副本。
            // 只有同值槽的实际前缀 CRC 验证成功才接受，不能仅凭出现相同字符串放行。
            if (!crcValid && !fields.containsKey("FW_ID_SCHEMA")) {
                val label = "CRC32_OF_IMAGE=0x".toByteArray()
                crcValid = image.indices.any { index ->
                    index < begin && image[index] == 'C'.code.toByte() && matches(image, index, label) &&
                        index + label.size + 8 <= image.size && image.copyOfRange(index + label.size, index + label.size + 8).toString(Charsets.US_ASCII).equals(stored, true) &&
                        BesProtocol.crc(image, 0, index + label.size) == stored.toLong(16)
                }
            }
            require(stored == "00000000" || crcValid) { "固件 CRC32_OF_IMAGE 校验不一致，文件可能损坏" }
            val shaMatch = Regex("(?<=\n)IMAGE_SHA256=([0-9A-Fa-f]{64})(?=\r?\n|$)").find(text)
            if (shaMatch != null) {
                val normalized = image.copyOf()
                normalized.fill('0'.code.toByte(), offset, offset + 8)
                val shaOffset = begin + shaMatch.groups[1]!!.range.first
                normalized.fill('0'.code.toByte(), shaOffset, shaOffset + 64)
                val hash = MessageDigest.getInstance("SHA-256").digest(normalized).joinToString("") { "%02X".format(it.toInt() and 255) }
                imageValid = hash.equals(shaMatch.groupValues[1], true)
                require(imageValid) { "整镜像 SHA-256 校验不一致" }
            }
            if (compressed) {
                val footer = file.copyOfRange(footerOffset + footerPrefix.size, file.size - 1).toString(Charsets.US_ASCII)
                val packageCrc = BesProtocol.crc(file, 0, file.size - 9)
                require(footer.toLong(16) == packageCrc || (crcValid && footer.equals(stored, true))) { "OTA 压缩包尾部 CRC 不匹配" }
            }
        }
        fields["FW_ID_SCHEMA"]?.let {
            require(it == "1" && listOf("SOURCE_SHA256", "BUILD_SHA256", "IMAGE_SHA256", "IDENTITY_TARGET").all(fields::containsKey) && crcMatch != null) { "固件身份字段缺失或版本不支持" }
        }
        fields["FIRMWARE_CODE"]?.let { code ->
            val build = fields["BUILD_SHA256"].orEmpty()
            require(Regex("[0-9A-Fa-f]{64}").matches(build) && Regex("[0-9A-Fa-f]{8}").matches(code)) { "固件版本码格式错误" }
            val bytes = build.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
            require(BesProtocol.crc(bytes) == code.toLong(16)) { "固件版本码与构建标识不一致" }
        }
        return FirmwareIdentity(chip, if (compressed) "BES LZMA OTA 压缩包" else "BES 烧录镜像", fields["BUILD_DATE"].orEmpty(), fields["FIRMWARE_CODE"] ?: crcMatch?.groupValues?.get(1).orEmpty(),
            if (imageValid) "整镜像 SHA-256 通过" else if (crcValid) "BES 前缀 CRC 通过（非整文件校验）" else "未提供有效镜像校验字段", compressed)
    }
    private fun matches(data: ByteArray, offset: Int, pattern: ByteArray): Boolean = offset >= 0 && offset + pattern.size <= data.size && pattern.indices.all { data[offset + it] == pattern[it] }
    private fun decode(file: ByteArray, end: Int): ByteArray {
        require(file.last() == 10.toByte() && Regex("[0-9A-Fa-f]{8}").matches(file.copyOfRange(end + footerPrefix.size, file.size - 1).toString(Charsets.US_ASCII))) { "OTA 尾部 CRC 格式损坏" }
        var offset = 4
        val output = ByteArrayOutputStream()
        while (offset < end) {
            require(offset + 4 <= end) { "OTA 压缩块长度缺失" }
            val size = (0..3).fold(0L) { n, i -> (n shl 8) or (file[offset + i].toLong() and 255) }
            offset += 4
            require(size >= 13 && size <= end - offset) { "OTA 压缩块越界" }
            val dictionary = BesProtocol.uint(file, offset + 1)
            require(dictionary <= 128 * 1024 * 1024) { "LZMA 字典声明超限" }
            val blockEnd = offset + size.toInt()
            val unpacked = (0..7).fold(0L) { value, i -> value or ((file[offset + 5 + i].toLong() and 255) shl (8 * i)) }
            require(unpacked == -1L || unpacked in 1..131072) { "OTA 块解压长度无效" }
            // 每块最多 128 KiB，不需要按打包工具的 64/128 MiB 字典声明分配内存。
            LZMAInputStream(ByteArrayInputStream(file, offset + 13, size.toInt() - 13), unpacked, file[offset], minOf(dictionary, 131072).toInt()).use { input ->
                val buffer = ByteArray(8192)
                var blockBytes = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    blockBytes += count
                    require(blockBytes <= 131072 && output.size() + count <= 64 * 1024 * 1024) { "OTA 解压数据超限" }
                    output.write(buffer, 0, count)
                }
                require(blockBytes > 0) { "OTA 压缩块为空" }
            }
            offset = blockEnd
        }
        require(offset == end && output.size() > 0) { "OTA 压缩包结构不完整" }
        return output.toByteArray()
    }
}
