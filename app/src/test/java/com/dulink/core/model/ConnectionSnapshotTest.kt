package com.dulink.core.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionSnapshotTest {
    private val endpoint = TransportEndpoint(TransportType.BLE, "test-address", "测试设备")

    @Test
    fun selectedOrConnectingDeviceDoesNotMeanReady() {
        assertFalse(ConnectionSnapshot(selectedEndpoint = endpoint).isReady)
        assertFalse(ConnectionSnapshot(endpoint, ble = LinkState.Connecting(endpoint)).isReady)
        assertFalse(ConnectionSnapshot(endpoint, ble = LinkState.Discovering("services")).isReady)
        assertFalse(ConnectionSnapshot(endpoint, spp = LinkState.Failed("连接失败")).isReady)
    }

    @Test
    fun eitherChannelReadyMakesHomeConnected() {
        assertTrue(ConnectionSnapshot(endpoint, ble = LinkState.Ready(endpoint)).isReady)
        assertTrue(ConnectionSnapshot(endpoint, spp = LinkState.Ready(endpoint)).isReady)
    }
}
