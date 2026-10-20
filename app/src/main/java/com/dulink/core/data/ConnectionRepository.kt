package com.dulink.core.data

import com.dulink.core.model.ConnectionSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 当前仅发布真实的初始断开状态；不以系统配对或选中设备冒充通道 Ready。 */
class ConnectionRepository {
    private val mutableSnapshot = MutableStateFlow(ConnectionSnapshot())
    val snapshot = mutableSnapshot.asStateFlow()
}
