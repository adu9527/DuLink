package com.dulink.feature.debug

import com.dulink.core.model.ScanDevice
import com.dulink.core.model.TransportEndpoint

data class ScanFilter(val query: String = "", val minimumRssi: Int? = null) {
    fun matches(endpoint: TransportEndpoint): Boolean {
        val needle = query.trim()
        return needle.isEmpty() || endpoint.displayName.orEmpty().contains(needle, ignoreCase = true) ||
            endpoint.address.contains(needle, ignoreCase = true)
    }

    fun matches(device: ScanDevice): Boolean = matches(device.endpoint) &&
        (minimumRssi == null || device.rssi in minimumRssi..20)
}
