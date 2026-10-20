package com.dulink.core.transport

import com.dulink.core.data.ConnectionRepository
import com.dulink.core.model.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import com.dulink.core.commands.SequenceTransport

data class ChannelBinding(val type: TransportType, val sessionId: Long, val writePath: GattPath? = null, val receivePath: GattPath? = null, val noResponse: Boolean = false)

/** 不拥有平台连接；绑定当前会话和明确端点，切换后必须重新创建。 */
class DebugByteChannel(private val repository: ConnectionRepository, val binding: ChannelBinding) : SequenceTransport {
    private fun checkSession() {
        val snapshot = repository.snapshot.value
        val state = if (binding.type == TransportType.BLE) snapshot.ble else snapshot.spp
        check(state is LinkState.Ready && state.sessionId == binding.sessionId) { "字节通道绑定已失效，请重新选择当前会话" }
        if (binding.type == TransportType.BLE) {
            val attributes = repository.gatt.value.services.flatMap { it.characteristics }
            val write = attributes.firstOrNull { it.path == binding.writePath }
            val property = if (binding.noResponse) 4 else 8
            check(write != null && write.properties and property != 0) { "请选择支持所选写入类型的 BLE 特征值" }
            check(binding.receivePath in repository.gatt.value.subscriptions) { "请选择已订阅的 BLE 接收特征值" }
        }
    }
    override fun valid(): Boolean = runCatching { checkSession() }.isSuccess
    override fun boundary(): Long = repository.eventBoundary()
    override suspend fun send(bytes: ByteArray) {
        checkSession()
        repository.sendBound(binding, bytes.copyOf())
    }
    override val incoming: Flow<DebugEvent> = flow {
        checkSession()
        val events = Channel<DebugEvent>(64)
        val remove = repository.observeEvents { event ->
            if (event.session == binding.sessionId && event.transport == binding.type &&
                (binding.type == TransportType.CLASSIC_SPP && event.kind == "RX_BLOCK" ||
                    binding.type == TransportType.BLE && event.path == binding.receivePath && event.kind in listOf("NOTIFICATION", "INDICATION"))) {
                // 慢消费者必须看到明确错误；不能静默丢掉可能被用于响应匹配的数据。
                if (events.trySend(event).isFailure) events.close(IllegalStateException("字节通道接收缓冲已满，消费者需重新建立观察窗口"))
            }
            if (event.session == binding.sessionId && event.transport == binding.type && event.kind == "DISCONNECTED") events.close(IllegalStateException("通道已断开"))
        }
        try { for (event in events) emit(event) } finally { remove(); events.cancel() }
    }
}
