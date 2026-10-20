package com.dulink.core.model

import org.junit.Assert.*
import org.junit.Test

class DiscoveryPolicyTest {
    @Test fun classicAcceptsOnlyConfirmedClassicAndDualTypes() {
        assertFalse(supportsClassicDiscovery(0))
        assertTrue(supportsClassicDiscovery(1))
        assertFalse(supportsClassicDiscovery(2))
        assertTrue(supportsClassicDiscovery(3))
    }

    @Test fun bleSortsStrongestFirstWithStableTiesAndUnknownLast() {
        fun device(address: String, rssi: Int, current: Boolean = true) = ScanDevice(
            TransportEndpoint(TransportType.BLE, address, null), rssi, byteArrayOf(), emptyList(), current,
        )
        val input = listOf(device("unknown", 127), device("weak", -90), device("b", -40), device("a", -40), device("old", -60, false))
        assertEquals(listOf("a", "b", "old", "weak", "unknown"), input.byBleSignal().map { it.endpoint.address })
        assertEquals("weak", listOf(input[1].copy(rssi = -20), input[2]).byBleSignal().first().endpoint.address)
    }
}
