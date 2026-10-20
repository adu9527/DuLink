package com.dulink.feature.debug

import com.dulink.core.model.*
import org.junit.Assert.*
import org.junit.Test

class ScanFilterTest {
    private fun device(name: String?, rssi: Int, address: String = "AA:BB:CC:DD:EE:FF") =
        ScanDevice(TransportEndpoint(TransportType.BLE, address, name), rssi, byteArrayOf(), emptyList())

    @Test fun thresholdIncludesBoundaryAndExcludesWeakerAndUnavailableRssi() {
        val filter = ScanFilter(minimumRssi = -80)
        assertTrue(filter.matches(device("A", -80)))
        assertTrue(filter.matches(device("A", -45)))
        assertFalse(filter.matches(device("A", -81)))
        assertFalse(filter.matches(device("A", 127)))
        assertTrue(ScanFilter().matches(device(null, 127)))
    }
    @Test fun queryMatchesNameOrAddressIgnoringCaseAndWhitespace() {
        assertTrue(ScanFilter(" nrf ").matches(device("nRF Board", -60)))
        assertTrue(ScanFilter("aa:bb").matches(device(null, -60)))
        assertFalse(ScanFilter("missing").matches(device(null, -60)))
    }
    @Test fun filtersIntersectAndPreserveDiscoveryOrder() {
        val devices = listOf(device("nRF A", -70), device("Other", -50), device("nRF B", -90), device("nRF C", -60))
        assertEquals(listOf("nRF A", "nRF C"), devices.filter(ScanFilter("nrf", -80)::matches).map { it.endpoint.displayName })
    }
}
