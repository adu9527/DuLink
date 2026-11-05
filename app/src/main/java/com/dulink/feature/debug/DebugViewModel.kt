package com.dulink.feature.debug

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.dulink.core.data.ConnectionRepository
import com.dulink.core.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class DebugViewModel(private val repository: ConnectionRepository) : ViewModel() {
    val sequenceRunning = repository.sendArbiter.running
    val connection = repository.snapshot
    val environment = repository.environment
    val discovery = repository.discovery
    val gatt = repository.gatt
    val logs = repository.logs
    private val mutableFeedback = MutableStateFlow<String?>(null)
    val feedback = mutableFeedback.asStateFlow()
    private val mutableNotices = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val notices = mutableNotices.asSharedFlow()
    private val mutableBusy = MutableStateFlow(false)
    val busy = mutableBusy.asStateFlow()
    fun refresh() = repository.refreshEnvironment()
    fun scan() { repository.startScan() }
    /** 返回 null 表示已提交给平台；否则是未启动的原因（含配额不足的等待秒数）。 */
    fun scanRound(classic: Boolean): String? = if (classic) repository.discoverClassic() else repository.startScan()
    fun pair(endpoint: TransportEndpoint) = repository.pair(endpoint)
    fun stopScan() = repository.stopScan()
    fun classic() = repository.loadClassic()
    fun searchClassic() { repository.discoverClassic() }
    fun select(endpoint: TransportEndpoint) = repository.select(endpoint)
    fun connect(endpoint: TransportEndpoint, uuid: String) = repository.connect(endpoint, uuid)
    fun connectOta(endpoint: TransportEndpoint, uuid: String) = repository.connectOta(endpoint, uuid)
    fun disconnect(type: TransportType) = repository.disconnect(type)
    fun clearLogs() = repository.clearLogs()
    fun operate(path: GattPath?, operation: String, input: String = "", encoding: InputEncoding = InputEncoding.HEX, ending: LineEnding = LineEnding.NONE) = perform {
        val bytes = if (operation in listOf("write", "writeNoResponse", "descriptorWrite")) encodePayload(input, encoding, ending) else byteArrayOf()
        repository.gattOperation(path, operation, bytes)
    }
    fun send(input: String, encoding: InputEncoding, ending: LineEnding) = perform("数据已发送") { repository.sendSpp(encodePayload(input, encoding, ending)) }
    private fun perform(success: String = "操作完成", action: suspend () -> Unit) {
        if (mutableBusy.value) return
        mutableBusy.value = true
        viewModelScope.launch {
            try {
                action()
                // 成功只更新页内状态，不弹 Snackbar：发送是高频动作，黑色提示会一直遮挡日志和输入区。
                mutableFeedback.value = success
            }
            catch (e: CancellationException) {
                mutableFeedback.value = "操作超时或取消；BLE 操作超时后请显式重连"
                throw e
            }
            catch (e: Exception) {
                val message = e.message ?: "操作失败"
                mutableFeedback.value = message
                repository.logError("调试操作失败", message)
                mutableNotices.emit(message)
            }
            finally { mutableBusy.value = false }
        }
    }
    companion object {
        fun factory(repository: ConnectionRepository): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = DebugViewModel(repository) as T
        }
    }
}
