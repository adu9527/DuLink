package com.dulink.core.model

import org.junit.Assert.*
import org.junit.Test

class ClassicDiscoveryTest {
    @Test fun currentRoundSortsByStrongestSignalAndMissingSignalLast() {
        fun device(address: String, rssi: Int?, seen: Boolean = true) = ClassicDiscoveryDevice(TransportEndpoint(TransportType.CLASSIC_SPP, address, null), rssi, false, seen)
        val sorted = listOf(device("weak", -90), device("old", -20, false), device("unknown", null), device("near", -40)).bySignal()
        assertEquals(listOf("near", "weak", "unknown", "old"), sorted.map { it.endpoint.address })
        assertTrue(sorted.map { it.copy(seenThisRound = false) }.withDiscovered(device("old", -50)).last().seenThisRound)
    }
    @Test fun resultsDeduplicateByAddressAndPreserveOrderAndLastKnownName() {
        fun found(address: String, name: String?, rssi: Int?, paired: Boolean = false) = ClassicDiscoveryDevice(TransportEndpoint(TransportType.CLASSIC_SPP, address, name), rssi, paired)
        val devices = emptyList<ClassicDiscoveryDevice>().withDiscovered(found("A", "Board", -80))
            .withDiscovered(found("B", "Board", -60)).withDiscovered(found("A", null, -50, true))
        assertEquals(listOf("A", "B"), devices.map { it.endpoint.address })
        assertEquals("Board", devices.first().endpoint.displayName)
        assertEquals(-50, devices.first().rssi)
        assertTrue(devices.first().bonded)
        assertEquals(-50, devices.withDiscovered(found("A", null, null)).first().rssi)
    }
    @Test fun pairedRecordsCannotAppearAsFreshNearbyResults() {
        val paired = TransportEndpoint(TransportType.CLASSIC_SPP, "A", "Old")
        val state = DiscoveryState(classic = listOf(paired))
        assertTrue(state.classicNearby.isEmpty())
        assertFalse(state.classicScanning)
    }
}
