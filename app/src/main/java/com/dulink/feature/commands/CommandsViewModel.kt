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
    private val mutableDraft = MutableStateFlow<Command?>(null)
    val draft = mutableDraft.asStateFlow()
    private val mutableImportedId = MutableStateFlow<String?>(null)
    val importedSetId = mutableImportedId.asStateFlow()

    init {
        viewModelScope.launch {
            // null = 尚未收到首个状态；冷启动的初始 IDLE 不记，避免每次启动都写一条无意义的序列记录。
            var previous: String? = null
            var previousRecordId: String? = null
            var loggedAttempts = 0
            app.sequenceRunner.state.collect { state ->
                val key = "${state.phase}/${state.step}/${state.attempt}"
                if (previous != null && key != previous) {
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
                previous = key
                // 每次尝试（含重试、跳过、超时）连同发送与响应 HEX 写入系统日志，运行记录 DB 之外再留一份可导出的文本轨迹。
                val record = state.record
                if (record != null) {
                    if (record.id != previousRecordId) { previousRecordId = record.id; loggedAttempts = 0 }
                    if (record.attempts.size > loggedAttempts) {
                        record.attempts.drop(loggedAttempts).forEach { a ->
                            app.systemLogger.log(
                                "SYSTEM",
                                "序列步骤",
                                "步骤 ${a.step} · 尝试 ${a.attempt}",
                                "${a.command} → ${a.status}",
                                buildMap {
                                    put("record", record.name)
                                    put("step", a.step.toString())
                                    put("attempt", a.attempt.toString())
                                    put("status", a.status)
                                    put("wait", a.waitType)
                                    put("elapsedMs", a.elapsedMs.toString())
                                    put("payloadHex", a.payloadHex)
                                    if (a.responseHex.isNotEmpty()) put("responseHex", a.responseHex)
                                    if (a.responseSource.isNotEmpty()) put("source", a.responseSource)
                                    if (a.truncated) put("truncated", "true")
                                    if (a.message.isNotEmpty()) put("detail", a.message)
                                },
                            )
                        }
                        loggedAttempts = record.attempts.size
                    }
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

    /** 多选批量删除：确认弹框通过后一次提交。 */
    fun deleteMany(ids: Collection<String>) = work {
        val names = ids.mapNotNull { id -> sets.value.firstOrNull { it.id == id }?.name }
        app.commandRepository.deleteAll(ids)
        mutableFeedback.value = "已删除 ${ids.size} 组指令集"
        app.systemLogger.user("指令集", "批量删除", mapOf("count" to ids.size.toString(), "names" to names.joinToString(",")))
    }

    fun export(uri: Uri, set: CommandSet) = work {
        app.commandRepository.export(uri, set)
        mutableFeedback.value = "JSON 已导出"
        app.systemLogger.user("指令集", "导出 JSON", mapOf("name" to set.name, "uri" to uri.toString()))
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

    /**
     * 发送通道直接取当前 Ready 会话，不再需要手动绑定：
     * SPP 用当前会话；BLE 自动选首个可写特征值与已订阅接收端点。
     */
    private fun channel(set: CommandSet): DebugByteChannel {
        val snapshot = connection.value
        val sppLink = snapshot.spp
        val bleLink = snapshot.ble
        val binding = when {
            set.transportScope != "BLE" && sppLink is LinkState.Ready ->
                ChannelBinding(TransportType.CLASSIC_SPP, sppLink.sessionId)
            set.transportScope != "SPP" && bleLink is LinkState.Ready -> {
                val attributes = gatt.value.services.flatMap { it.characteristics }
                val withResponse = attributes.firstOrNull { it.properties and 8 != 0 }
                val writePath = (withResponse ?: attributes.firstOrNull { it.properties and 4 != 0 })?.path
                val receivePath = gatt.value.subscriptions.keys.firstOrNull()
                check(writePath != null && receivePath != null) { "BLE 通道需先在 GATT 页订阅接收端点" }
                ChannelBinding(TransportType.BLE, bleLink.sessionId, writePath, receivePath, noResponse = withResponse == null)
            }
            else -> error(if (set.transportScope == "BLE") "BLE 通道未连接，请先连接设备" else "SPP 通道未连接，请先连接设备")
        }
        val scope = if (binding.type == TransportType.BLE) "BLE" else "SPP"
        require(set.transportScope == null || set.transportScope == scope) { "指令集传输范围不适用于当前通道" }
        return DebugByteChannel(app.connectionRepository, binding)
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
