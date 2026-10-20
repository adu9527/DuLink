package com.dulink.core.model

import org.junit.Assert.*
import org.junit.Test

class DebugModelsTest {
    @Test fun advertisementsKeepUnknownFieldsAndOffsets() {
        val fields = parseAdvertisement(byteArrayOf(2, 1, 6, 3, 0x7f, 0x12, 0x34, 0))
        assertEquals(2, fields.size)
        assertEquals(3, fields[1].offset)
        assertEquals(127, fields[1].type)
        assertEquals("12 34", fields[1].hex)
        assertFalse(fields[1].malformed)
    }
    @Test fun advertisementsHandleTruncationEmptyAndTerminator() {
        assertTrue(parseAdvertisement(byteArrayOf()).isEmpty())
        assertTrue(parseAdvertisement(byteArrayOf(0, 4, 9)).isEmpty())
        assertTrue(parseAdvertisement(byteArrayOf(5, 9, 65)).single().malformed)
        assertNull(parseAdvertisement(byteArrayOf(1)).single().type)
        assertEquals("", parseAdvertisement(byteArrayOf(1, 9)).single().hex)
    }
    @Test fun advertisementDescriptionsDecodeLittleEndianAndKeepMalformedUuid() {
        assertTrue(AdField(0, 3, "0D 18").description.contains("0x180D"))
        assertTrue(AdField(0, 255, "4C 00 FF").description.contains("0x004C"))
        assertTrue(AdField(0, 7, "00").description.contains("不完整 UUID"))
        assertTrue(AdField(0, 9, "41 42").description.contains("AB"))
    }
    @Test fun encodingsPreserveExactBytesAndExplicitNewline() {
        assertArrayEquals(byteArrayOf(0, -1, 13, 10), encodePayload("00 fF", InputEncoding.HEX, LineEnding.CRLF))
        assertArrayEquals("你好".toByteArray(), encodePayload("你好", InputEncoding.UTF8, LineEnding.NONE))
        assertArrayEquals(byteArrayOf(65, 10), encodePayload("A", InputEncoding.ASCII, LineEnding.LF))
    }
    @Test fun invalidHexAndAsciiReportPositions() {
        listOf("0", "GG", "", "   ", "0xFF", "00,FF").forEach { input -> assertTrue(runCatching { encodePayload(input, InputEncoding.HEX, LineEnding.NONE) }.isFailure) }
        val error = runCatching { encodePayload("A中", InputEncoding.ASCII, LineEnding.NONE) }.exceptionOrNull()
        assertTrue(error!!.message!!.contains("第 2"))
    }
    @Test fun frozenDisplayDoesNotStopReceptionAndOverflowIsVisible() {
        val window = EventWindow(2)
        fun event(id: Long) = DebugEvent(id, 1, TransportType.BLE, "test", "RX", byteArrayOf(id.toByte()), "", id, id)
        window.add(event(1))
        val paused = window.snapshot()
        window.add(event(2)); window.add(event(3))
        assertEquals(listOf(1L), paused.events.map { it.sequence })
        assertEquals(listOf(2L, 3L), window.snapshot().events.map { it.sequence })
        assertEquals(1L, window.snapshot().overwritten)
        window.clear()
        assertTrue(window.snapshot().events.isEmpty())
    }
    @Test fun readyChannelCannotBeRelabelledAsOtherSelectedDevice() {
        val old = TransportEndpoint(TransportType.BLE, "A", "BLE")
        val selected = TransportEndpoint(TransportType.CLASSIC_SPP, "B", "SPP")
        val snapshot = ConnectionSnapshot(selectedEndpoint = selected, ble = LinkState.Ready(old))
        assertNull(snapshot.homeEndpoint)
        assertEquals(old, (snapshot.ble as LinkState.Ready).endpoint)
    }
}
