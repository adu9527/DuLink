@file:android.annotation.SuppressLint("MissingPermission")

package com.dulink.core.bluetooth

import android.bluetooth.*
import android.content.Context
import android.os.Build
import com.dulink.core.model.TransportEndpoint
import com.dulink.core.model.TransportType
import kotlinx.coroutines.*

/** 系统 Profile 用于冷启动查询；ACL 广播补充运行期间的设备变化。绝不创建调试连接。 */
internal class SystemConnectionMonitor(
    private val context: Context,
    private val scope: CoroutineScope,
    private val publish: (List<TransportEndpoint>) -> Unit,
) {
    private val manager = context.getSystemService(BluetoothManager::class.java)
    private val proxies = linkedMapOf<Int, BluetoothProfile>()
    private val requested = mutableSetOf<Int>()
    private val acl = linkedMapOf<String, TransportEndpoint>()
    private var revision = 0L
    private var enabled = false
    private val listener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            if (!enabled) {
                runCatching { manager?.adapter?.closeProfileProxy(profile, proxy) }
                requested.remove(profile)
                return
            }
            proxies[profile] = proxy
            refresh()
        }
        override fun onServiceDisconnected(profile: Int) {
            proxies.remove(profile)
            requested.remove(profile)
            refresh()
        }
    }

    fun refresh(available: Boolean = enabled) {
        enabled = available
        val token = ++revision
        if (!available) {
            acl.clear()
            proxies.forEach { (profile, proxy) -> runCatching { manager?.adapter?.closeProfileProxy(profile, proxy) } }
            proxies.clear(); requested.clear()
            publish(emptyList())
            return
        }
        val profiles = mutableListOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET)
        if (Build.VERSION.SDK_INT >= 29) profiles += BluetoothProfile.HEARING_AID
        if (Build.VERSION.SDK_INT >= 33) profiles += BluetoothProfile.LE_AUDIO
        profiles.forEach { profile ->
            if (requested.add(profile)) {
                if (!runCatching { manager?.adapter?.getProfileProxy(context, listener, profile) == true }.getOrDefault(false)) requested.remove(profile)
            }
        }
        val current = proxies.toMap()
        scope.launch {
            val endpoints = withContext(Dispatchers.IO) {
                current.flatMap { (profile, proxy) ->
                    val type = if (profile == BluetoothProfile.A2DP || profile == BluetoothProfile.HEADSET) TransportType.CLASSIC_SPP else TransportType.BLE
                    runCatching { proxy.connectedDevices.map { endpoint(it, type) } }.getOrDefault(emptyList())
                } + runCatching { manager?.getConnectedDevices(BluetoothProfile.GATT).orEmpty().map { endpoint(it, TransportType.BLE) } }.getOrDefault(emptyList())
            }
            if (token != revision || !enabled) return@launch
            publish((endpoints + acl.values).distinctBy { it.type to it.address })
        }
    }

    fun onAcl(device: BluetoothDevice, connected: Boolean, transport: Int) {
        runCatching {
            val type = when (transport) {
                BluetoothDevice.TRANSPORT_BREDR -> TransportType.CLASSIC_SPP
                BluetoothDevice.TRANSPORT_LE -> TransportType.BLE
                else -> if (device.type == BluetoothDevice.DEVICE_TYPE_CLASSIC) TransportType.CLASSIC_SPP else TransportType.BLE
            }
            val key = "$type:${device.address}"
            if (connected) acl[key] = endpoint(device, type)
            else if (transport == BluetoothDevice.TRANSPORT_AUTO) acl.entries.removeAll { it.value.address == device.address }
            else acl.remove(key)
        }
        refresh()
    }

    private fun endpoint(device: BluetoothDevice, type: TransportType) = TransportEndpoint(
        type,
        device.address, device.name?.takeIf { it.isNotBlank() },
    )
}
