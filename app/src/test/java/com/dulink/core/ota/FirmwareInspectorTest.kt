package com.dulink.core.ota

import org.junit.Assert.*
import org.junit.Test
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.LZMAOutputStream
import java.io.ByteArrayOutputStream

class FirmwareInspectorTest {
    @Test fun buildDateFormatsExactlyAndRejectsInvalidDates() {
        assertEquals("2026年10月21日12:54:32", formatFirmwareBuildDate("Oct 21 2026 12:54:32"))
        assertEquals("2026年10月21日12:54:32", formatFirmwareBuildDate("2026-10-21 12:54:32"))
        assertEquals("未嵌入", formatFirmwareBuildDate(""))
        assertEquals("Feb 30 2026 12:00:00", formatFirmwareBuildDate("Feb 30 2026 12:00:00"))
    }
    @Test fun optionalHardwareFixture() {
        val path = System.getenv("DULINK_OTA_FIXTURE") ?: return
        val result = FirmwareInspector.inspect(java.io.File(path).readBytes())
        println("Hardware fixture: $result")
        assertTrue(result.ota)
    }
    private fun raw(): ByteArray {
        val before = ByteArray(128) { 0x55 } + "\nCHIP=best1502p\nKERNEL=RTX\nBUILD_DATE=Oct 21 2026 10:00:00\nCRC32_OF_IMAGE=0x".toByteArray()
        return before + "%08X".format(BesProtocol.crc(before)).toByteArray() + "\n\u0000".toByteArray()
    }
    private fun pack(image: ByteArray): ByteArray {
        val compressed = ByteArrayOutputStream()
        LZMAOutputStream(compressed, LZMA2Options(), image.size.toLong()).use { it.write(image) }
        val block = compressed.toByteArray()
        val prefix = byteArrayOf(-1, -1, -1, -1) + ByteArray(4) { (block.size ushr (24 - it * 8)).toByte() } + block + "CRC32_OF_IMAGE=0x".toByteArray()
        return prefix + "%08X\n".format(BesProtocol.crc(prefix)).toByteArray()
    }
    @Test fun rawImageIsNotOtaEvenWhenRenamedBin() {
        val result = FirmwareInspector.inspect(raw())
        assertEquals("best1502p", result.chip); assertFalse(result.ota)
    }
    @Test fun compressedOtaIdentifiesChipAndChecksBothCrcs() {
        val result = FirmwareInspector.inspect(pack(raw()))
        assertTrue(result.ota); assertEquals("best1502p", result.chip)
        assertTrue(result.verification.contains("CRC"))
    }
    @Test fun corruptedPayloadOrFooterFails() {
        val invalid = raw().also { it[30] = 0 }
        assertThrows(IllegalArgumentException::class.java) { FirmwareInspector.inspect(pack(invalid)) }
        val footer = pack(raw()).also { it[it.size - 5] = '0'.code.toByte(); it[it.size - 4] = '0'.code.toByte() }
        assertThrows(IllegalArgumentException::class.java) { FirmwareInspector.inspect(footer) }
    }
    @Test fun malformedBlockAndUnknownFileFail() {
        assertThrows(IllegalArgumentException::class.java) { FirmwareInspector.inspect(ByteArray(100)) }
        val bytes = pack(raw()).also { it[4] = 0x7f }
        assertThrows(IllegalArgumentException::class.java) { FirmwareInspector.inspect(bytes) }
    }

    @Test fun unknownFirmwareCanBeSelectedWithWarning() {
        val bytes = byteArrayOf(-1, -1, -1, -1) + ByteArray(96)
        val result = FirmwareInspector.inspectForSelection(bytes)
        assertNull(result.identity)
        assertTrue(result.warning!!.contains("仍可开始升级"))
        // 升级执行器使用同一协议校验，未知信息段不会在开始时再次被拦截。
        BesProtocol.validateImage(bytes)
    }

    @Test fun inspectionFailureDoesNotRejectSelection() {
        val invalid = pack(raw()).also { it[4] = 0x7f }
        val result = FirmwareInspector.inspectForSelection(invalid)
        assertNull(result.identity)
        assertTrue(result.warning!!.contains("OTA 压缩块越界"))
        val badCrc = pack(raw().also { it[30] = 0 })
        assertTrue(FirmwareInspector.inspectForSelection(badCrc).warning!!.contains("CRC32_OF_IMAGE 校验不一致"))
    }

    @Test fun knownOtaStillProvidesIdentityWithoutWarning() {
        val result = FirmwareInspector.inspectForSelection(pack(raw()))
        assertEquals("best1502p", result.identity!!.chip)
        assertTrue(result.identity.ota)
        assertNull(result.warning)
    }

    @Test fun unrecognizedFormatIsAdvisoryButProtocolRequirementsStillApply() {
        val rawWithOtaHeader = raw().also { it.fill(-1, 0, 4) }
        val crcOffset = rawWithOtaHeader.size - 10
        "%08X".format(BesProtocol.crc(rawWithOtaHeader, 0, crcOffset)).toByteArray().copyInto(rawWithOtaHeader, crcOffset)
        val result = FirmwareInspector.inspectForSelection(rawWithOtaHeader)
        assertNotNull(result.identity)
        assertFalse(result.identity!!.ota)
        assertNotNull(result.warning)
        assertThrows(IllegalArgumentException::class.java) { FirmwareInspector.inspectForSelection(ByteArray(100)) }
        assertThrows(IllegalArgumentException::class.java) { FirmwareInspector.inspectForSelection(byteArrayOf(-1, -1, -1, -1)) }
    }
}
