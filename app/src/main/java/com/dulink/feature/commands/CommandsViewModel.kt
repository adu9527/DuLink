package com.dulink.feature.commands

import android.net.Uri
import androidx.lifecycle.*
import com.dulink.app.DuLinkApplication
import com.dulink.core.commands.*
import com.dulink.core.data.ImportChoice
import com.dulink.core.model.*
import com.dulink.core.transport.*import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

class CommandsViewModel(private val app: DuLinkApplication) : ViewModel() {
    val sets = app.commandRepository.sets
    val runs = app.commandRepository.runs
    val runner = app.sequenceRunner.state
    val connection = app.connectionRepository.snapshot
    val gatt = app.connectionRepository.gatt
    val logs = app.connectionRepository.logs
    private val mutablePreview = MutableStateFlow<CommandSet?>(null)
    val preview = mutablePreview.asStateFlow()
    private val mutableFeedback = MutableStateFlow("")
    val feedback = mutableFeedback.asStateFlow()
    private val mutableBinding = MutableStateFlow<ChannelBinding?>(null)
    val binding = mutableBinding.asStateFlow()
    private val mutableDraft = MutableStateFlow<Command?>(null)
    val draft = mutableDraft.asStateFlow()
    private val mutableImportedId = MutableStateFlow<String?>(null)
    val importedSetId = mutableImportedId.asStateFlow()

    init {
        viewModelScope.launch {
            var previous = ""
            app.sequenceRunner.state.collect { state ->
                val key = "${state.phase}/${state.step}/${state.attempt}"
                if (key != previous) {
                    previous = key
                    app.systemLogger.log(
                        if (state.phase == "FAILED") "ERROR" else "SYSTEM",
                        "序列执行",
                        "phase=${state.phase}",
                        state.message,
                        buildMap {
                            put("record", state.record?.name ?: "")
                            put("step", "${state.step}/${state.total}")
                            put("attempt", state.attempt.toString())
                        },
                    )
                }
            }
        }
    }

    fun consumeImportedSet() { mutableImportedId.value = null }

    fun preview(text: String) = work {
        app.systemLogger.user("指令导入", "校验 DuLink 指令集 JSON", mapOf("bytes" to text.toByteArray().size.toString()))
        mutablePreview.value = CommandCodec.decode(text); mutableFeedback.value = "校验通过，请确认导入"
    }

    fun read(uri: Uri) = work {
        app.systemLogger.user("指令导入", "选择文件", mapOf("uri" to uri.toString()))
        mutablePreview.value = app.commandRepository.read(uri)
    }

    fun dismissPreview() { mutablePreview.value = null }

    fun import(choice: ImportChoice, name: String) = work {
        val set = requireNotNull(mutablePreview.value)
        app.commandRepository.import(set, choice, name)
        mutablePreview.value = null; mutableFeedback.value = "指令集已保存"
        app.systemLogger.user("指令导入", "保存指令集", mapOf("name" to name, "choice" to choice.name))
    }

    /** CSV/JSON 批量导入：预览确认后新建指令集，不覆盖已有集合。 */
    fun importBulk(name: String, items: List<BulkCommand>) = work {
        val set = CommandTemplateCodec.toCommandSet(name, items)
        app.commandRepository.import(set, ImportChoice.NEW)
        mutableFeedback.value = "已导入 ${items.size} 条指令：${set.name}"
        mutableImportedId.value = set.id
        app.systemLogger.user(
            "指令导入",
            "批量导入",
            mapOf("name" to set.name, "count" to items.size.toString(), "id" to set.id),
        )
    }

    fun save(set: CommandSet) = work {
        app.commandRepository.import(set, ImportChoice.UPDATE)
        mutableFeedback.value = "修改已保存"
        app.systemLogger.user("指令集", "保存修改", mapOf("name" to set.name, "commands" to set.commands.size.toString()))
    }

    fun delete(id: String) = work {
        val name = sets.value.firstOrNull { it.id == id }?.name ?: id
        app.commandRepository.delete(id)
        app.systemLogger.user("指令集", "删除", mapOf("name" to name, "id" to id))
    }

    fun export(uri: Uri, set: CommandSet) = work {
        app.commandRepository.export(uri, set)
        mutableFeedback.value = "JSON 已导出"
        app.systemLogger.user("指令集", "导出 JSON", mapOf("name" to set.name, "uri" to uri.toString()))
    }

    fun bind(type: TransportType, write: GattPath?, receive: GattPath?, noResponse: Boolean, quiet: Boolean = false) = work {
        val link = if (type == TransportType.BLE) connection.value.ble else connection.value.spp
        check(link is LinkState.Ready) { "请先在工作页连接通道" }
        val binding = ChannelBinding(type, link.sessionId, write, receive, noResponse)
        check(DebugByteChannel(app.connectionRepository, binding).valid()) { "请选择有效写入端点及已订阅接收端点" }
        mutableBinding.value = binding
        // 自动绑定时不刷提示条，避免从 SPP 进入就弹一条"已绑定"。
        if (!quiet) mutableFeedback.value = "已绑定当前会话；切换会话后需重新绑定"
        app.systemLogger.user(
            "指令通道",
            "绑定当前会话",
            buildMap {
                put("type", type.name)
                put("session", link.sessionId.toString())
                write?.let { put("write", it.toString()) }
                receive?.let { put("receive", it.toString()) }
                put("noResponse", noResponse.toString())
            },
        )
    }

    fun fill(command: Command) {
        mutableDraft.value = command
        mutableFeedback.value = "已填入手动输入区，尚未发送"
        app.systemLogger.user("指令集", "填入指令", mapOf("command" to command.label))
    }

    fun send(set: CommandSet, command: Command) = work {
        app.systemLogger.user(
            "指令发送",
            set.name,
            mapOf("command" to command.label, "hex" to command.bytes().hex()),
        )
        app.connectionRepository.sendArbiter.manual { channel(set).send(command.bytes()) }
        mutableFeedback.value = "手动写入完成（不代表设备业务执行成功）"
    }

    private fun channel(set: CommandSet): DebugByteChannel {
        val b = requireNotNull(binding.value) { "请先绑定通道" }
        val scope = if (b.type == TransportType.BLE) "BLE" else "SPP"
        require(set.transportScope == null || set.transportScope == scope) { "指令集传输范围不适用于当前通道" }
        return DebugByteChannel(app.connectionRepository, b)
    }

    fun start(set: CommandSet, sequence: CommandSequence) = work {
        app.systemLogger.user("序列", "开始", mapOf("set" to set.name, "sequence" to sequence.label))
        app.sequenceRunner.start(set, sequence, channel(set))
    }

    fun pause() {
        app.systemLogger.user("序列", "暂停")
        app.sequenceRunner.pause()
    }

    fun resume(choice: ResumeChoice) {
        app.systemLogger.user("序列", "恢复", mapOf("choice" to choice.name))
        app.sequenceRunner.resume(choice)
    }

    fun cancel() {
        app.systemLogger.user("序列", "取消")
        app.sequenceRunner.cancel()
    }

    fun clearHistory() = work {
        app.systemLogger.user("序列", "清理运行记录")
        app.commandRepository.clearHistory()
        mutableFeedback.value = "运行记录已清空"
    }

    private fun work(action: suspend () -> Unit) = viewModelScope.launch {
        try { withContext(Dispatchers.IO) { action() } }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            val message = e.message ?: "操作失败，请重试"
            mutableFeedback.value = message
            app.systemLogger.error("指令操作失败", message)
        }
    }
    companion object {
        fun factory(app: DuLinkApplication) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST") override fun <T : ViewModel> create(modelClass: Class<T>): T = CommandsViewModel(app) as T
        }
    }
}
