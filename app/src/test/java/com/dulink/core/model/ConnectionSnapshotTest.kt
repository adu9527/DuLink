package com.dulink.core.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConnectionSnapshotTest {
    private val endpoint = TransportEndpoint(TransportType.CLASSIC_SPP, "test-address", "测试设备")

    @Test fun pairedOrderStaysFixedAcrossSystemOrderAndNameUpdates() {
        val first = endpoint.copy(address = "AA:00:00:00:00:01", displayName = "Z")
        val second = endpoint.copy(address = "BB:00:00:00:00:02", displayName = "A")
        assertEquals(listOf(first.address, second.address), listOf(second, first).byPairedAddress().map { it.address })
        assertEquals(listOf(first.address, second.address), listOf(first.copy(displayName = null), second.copy(displayName = "新名称")).byPairedAddress().map { it.address })
        assertEquals(listOf(first.address, second.address), listOf(first, second).byPairedAddress().map { it.address })
    }

    @Test
    fun selectedOrConnectingDeviceDoesNotMeanReady() {
        assertFalse(ConnectionSnapshot(selectedEndpoint = endpoint).isReady)
        assertFalse(ConnectionSnapshot(endpoint, ble = LinkState.Connecting(endpoint)).isReady)
        assertFalse(ConnectionSnapshot(endpoint, ble = LinkState.Discovering("services")).isReady)
        assertFalse(ConnectionSnapshot(endpoint, spp = LinkState.Failed("连接失败")).isReady)
    }

    @Test
    fun eitherChannelReadyDoesNotReplaceClassicHomeConnection() {
        assertTrue(ConnectionSnapshot(endpoint, ble = LinkState.Ready(endpoint)).isReady)
        assertTrue(ConnectionSnapshot(endpoint, spp = LinkState.Ready(endpoint)).isReady)
        assertFalse(ConnectionSnapshot(ble = LinkState.Ready(endpoint)).isHomeConnected)
        assertFalse(ConnectionSnapshot(spp = LinkState.Ready(endpoint)).isHomeConnected)
    }

    @Test fun systemConnectionShowsOnColdStartWithoutMakingDebugReady() {
        val state = ConnectionSnapshot().withSystemConnections(listOf(endpoint))
        assertEquals(endpoint, state.homeEndpoint)
        assertTrue(state.isHomeConnected)
        assertFalse(state.isReady)
    }

    @Test fun multipleDevicesKeepFirstAcrossReorderingThenAdvanceWhenDisconnected() {
        val other = endpoint.copy(address = "other", displayName = "第二台")
        val first = ConnectionSnapshot().withSystemConnections(listOf(endpoint, other, endpoint))
        assertEquals(2, first.systemConnectedEndpoints.size)
        assertEquals(endpoint, first.withSystemConnections(listOf(other, endpoint)).homeEndpoint)
        val remaining = first.withSystemConnections(listOf(other))
        assertEquals(other, remaining.homeEndpoint)
        assertNull(remaining.withSystemConnections(emptyList()).homeEndpoint)
        assertFalse(remaining.withSystemConnections(emptyList()).isHomeConnected)
    }

    @Test fun explicitSelectionAndSystemDeviceTakePriorityOverAnotherDebugChannel() {
        val other = endpoint.copy(address = "other")
        val state = ConnectionSnapshot(ble = LinkState.Ready(endpoint)).withSystemConnections(listOf(other))
        assertEquals(other, state.homeEndpoint)
        assertNull(state.withSystemConnections(emptyList()).homeEndpoint)
        assertEquals(other, state.copy(systemConnectedEndpoints = listOf(endpoint, other), systemHomeAddress = other.address).homeEndpoint)
    }

    @Test fun pairedOnlyNeverMeansConnectedAndNameCanRefresh() {
        assertFalse(ConnectionSnapshot(pairedEndpoint = endpoint).isHomeConnected)
        assertNull(ConnectionSnapshot(selectedEndpoint = endpoint, pairedEndpoint = endpoint).homeEndpoint)
        val renamed = endpoint.copy(displayName = "新名称")
        assertEquals(renamed, ConnectionSnapshot().withSystemConnections(listOf(endpoint)).withSystemConnections(listOf(renamed)).homeEndpoint)
    }

    @Test fun classicDisconnectClearsNameDespiteHistoryAndBleReady() {
        val ble = endpoint.copy(type = TransportType.BLE)
        val connected = ConnectionSnapshot(selectedEndpoint = endpoint, pairedEndpoint = endpoint, ble = LinkState.Ready(ble))
            .withSystemConnections(listOf(endpoint, ble))
        val disconnected = connected.withSystemConnections(listOf(ble))
        assertNull(disconnected.homeEndpoint)
        assertFalse(disconnected.isHomeConnected)
        assertTrue(disconnected.isReady)
    }

    @Test fun connectedBadgeDistinguishesSameNameDevicesByAddressAndIgnoresNameChanges() {
        val other = endpoint.copy(address = "other")
        val state = ConnectionSnapshot().withSystemConnections(listOf(endpoint))
        assertTrue(state.isEndpointConnected(endpoint.copy(displayName = "新名称")))
        assertFalse(state.isEndpointConnected(other))
        assertFalse(state.isReady)
    }

    @Test fun connectedBadgeDoesNotCrossTransportsEvenAtSameAddress() {
        val bleEndpoint = endpoint.copy(type = TransportType.BLE)
        val classicState = ConnectionSnapshot(spp = LinkState.Ready(endpoint)).withSystemConnections(listOf(endpoint))
        assertTrue(classicState.isEndpointConnected(endpoint))
        assertFalse(classicState.isEndpointConnected(bleEndpoint))
        val bleState = ConnectionSnapshot(ble = LinkState.Ready(bleEndpoint)).withSystemConnections(listOf(bleEndpoint))
        assertTrue(bleState.isEndpointConnected(bleEndpoint))
        assertFalse(bleState.isEndpointConnected(endpoint))
    }

    @Test fun selectedPairedConnectingAndFailedDevicesDoNotGetConnectedBadge() {
        val state = ConnectionSnapshot(selectedEndpoint = endpoint, pairedEndpoint = endpoint, sppEndpoint = endpoint)
        for (link in listOf(LinkState.Disconnected, LinkState.Connecting(endpoint), LinkState.Discovering("services"), LinkState.Disconnecting, LinkState.Failed("失败"))) {
            assertFalse(state.copy(spp = link).isEndpointConnected(endpoint))
        }
        val connected = state.copy(spp = LinkState.Ready(endpoint)).withSystemConnections(listOf(endpoint))
        assertTrue(connected.isEndpointConnected(endpoint))
        assertFalse(connected.copy(spp = LinkState.Disconnected).withSystemConnections(emptyList()).isEndpointConnected(endpoint))
    }

    @Test fun connectedBadgeMatchesAddressWithoutCaseSensitivity() {
        val upper = endpoint.copy(address = "AA:BB:CC:DD:EE:FF")
        val lower = upper.copy(address = upper.address.lowercase())
        assertTrue(ConnectionSnapshot().withSystemConnections(listOf(upper)).isEndpointConnected(lower))
        assertTrue(ConnectionSnapshot(spp = LinkState.Ready(lower)).isEndpointConnected(upper))
    }
}
