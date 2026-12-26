package com.dulink.core.data

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import com.dulink.core.model.*
import com.dulink.core.ota.*
import com.dulink.core.storage.AppStorage
import com.dulink.core.transport.ChannelBinding
import com.dulink.core.transport.DebugByteChannel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import kotlin.math.roundToInt

data class OtaFile(val name: String, val size: Int, val sha256: String, val path: String? = null, val identity: FirmwareIdentity? = null, val warning: String? = null)
data class OtaState(
    val file: OtaFile? = null,
    val loading: Boolean = false,
    val running: Boolean = false,
    val progress: OtaProgress = OtaProgress(),
    val error: String? = null,
    val startedAtMs: Long? = null,
    val finishedAtMs: Long? = null,
) {
    val elapsedMs: Long get() = if (startedAtMs == null) 0L else (finishedAtMs ?: SystemClock.elapsedRealtime()) - startedAtMs
}

class OtaRepository(private val context: Context, private val connections: ConnectionRepository, private val scope: CoroutineScope) {
    private val mutableState = MutableStateFlow(OtaState())
    val state = mutableState.asStateFlow()
    private var image: ByteArray? = null
    private var job: Job? = null
    private val resumeStore = OtaResumeStore(File(context.filesDir, "ota-resume"))
    fun clearResumeRecords() {
        if (state.value.running) return
        scope.launch { runCatching { resumeStore.clearAll() }.onSuccess { connections.logUser("OTA", "清除续传记录"); mutableState.update { it.copy(error = null) } }.onFailure { e -> mutableState.update { it.copy(error = e.message) } } }
    }

    val binDirectory: File get() = AppStorage.bins(context)

    fun listLocalBins(): List<File> = binDirectory.listFiles { file -> file.isFile && file.name.endsWith(".bin", ignoreCase = true) }
        ?.sortedWith(compareByDescending<File> { it.lastModified() }.thenBy { it.name })
        .orEmpty()

    fun importFile(uri: Uri) {
        if (state.value.running || state.value.loading) return
        mutableState.update { it.copy(loading = true, error = null) }
        scope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) {
                    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0) else null
                    } ?: "OTA 固件.bin"
                    require(name.endsWith(".bin", ignoreCase = true)) { "请选择 BES OTA .bin 固件文件" }
                    val bytes = checkNotNull(context.contentResolver.openInputStream(uri)) { "无法读取固件文件" }.use { input ->
                        val output = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            require(output.size() + count <= BesProtocol.MAX_IMAGE) { "固件超过 32 MiB 上限" }
                            output.write(buffer, 0, count)
                        }
                        output.toByteArray()
                    }
                    val inspection = FirmwareInspector.inspectForSelection(bytes)
                    val hash = sha256(bytes)
                    val stored = storeBin(name, bytes)
                    bytes to OtaFile(name, bytes.size, hash, stored.absolutePath, inspection.identity, inspection.warning)
                }
                image = loaded.first
                mutableState.value = OtaState(file = loaded.second)
                connections.logUser("OTA", "导入固件", mapOf("file" to loaded.second.name, "sha256" to loaded.second.sha256, "path" to loaded.second.path.orEmpty()))
                loaded.second.warning?.let { connections.logUser("固件检查提示", it) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { mutableState.update { it.copy(loading = false, error = e.message ?: "固件导入失败") } }
            finally { mutableState.update { it.copy(loading = false) } }
        }
    }

    /** 从固定 bin 目录直接选择，避免每次都经过系统文件选择器。 */
    fun importLocalFile(file: File) {
        if (state.value.running || state.value.loading) return
        connections.logUser("OTA 固件", "选择目录文件", mapOf("path" to file.absolutePath))
        image = null
        mutableState.update { it.copy(file = null, loading = true, error = null) }
        scope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) {
                    require(file.isFile) { "固件文件不存在或已被移除" }
                    require(file.canonicalFile.parentFile == binDirectory.canonicalFile) { "只能读取应用 bin 目录中的文件" }
                    require(file.name.endsWith(".bin", ignoreCase = true)) { "请选择 BES OTA .bin 固件文件" }
                    require(file.length() <= BesProtocol.MAX_IMAGE) { "固件超过 32 MiB 上限" }
                    val bytes = file.readBytes()
                    val inspection = FirmwareInspector.inspectForSelection(bytes)
                    bytes to OtaFile(file.name, bytes.size, sha256(bytes), file.absolutePath, inspection.identity, inspection.warning)
                }
                image = loaded.first
                mutableState.value = OtaState(file = loaded.second)
                connections.logUser("OTA", "从 bin 目录导入固件", mapOf("file" to loaded.second.name, "sha256" to loaded.second.sha256, "path" to loaded.second.path.orEmpty()))
                connections.logUser("固件识别", loaded.second.identity.toString())
                loaded.second.warning?.let { connections.logUser("固件检查提示", it) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { connections.logError("固件校验失败", e.stackTraceToString()); mutableState.update { it.copy(loading = false, error = e.message ?: "固件导入失败") } }
            finally { mutableState.update { it.copy(loading = false) } }
        }
    }

    fun start(options: BesOptions, mode: BesMode, type: TransportType, expectedAddress: String, expectedUuid: String) {
        if (state.value.running || state.value.loading || job?.isActive == true) return
        val bytes = image ?: run { mutableState.update { it.copy(error = "请先选择 OTA 固件") }; return }
        val startedAt = SystemClock.elapsedRealtime()
        val runId = java.util.UUID.randomUUID().toString()
        val resumeSession = resumeStore.session(expectedAddress, type.name, expectedUuid, mode, sha256(bytes), options)
        connections.logUser("OTA", "请求开始升级", mapOf("runId" to runId, "file" to state.value.file.toString(), "options" to options.toString(), "mode" to mode.name, "address" to expectedAddress, "uuid" to expectedUuid))
        mutableState.update {
            it.copy(
                running = true,
                error = null,
                progress = OtaProgress("准备通道", total = bytes.size),
                startedAtMs = startedAt,
                finishedAtMs = null,
            )
        }
        job = scope.launch {
            var reserved = false
            var binding: ChannelBinding? = null
            try {
                // OTA 原始收发也完整镜像到系统日志（80 MiB 分片足以承接）；阶段日志与逐包摘要照常保留。
                connections.setOtaDataLogging(true)
                connections.sendArbiter.reserve("ota"); reserved = true
                connections.stopScan()
                var recoveryAttempt = 0
                var effectiveOptions = options
                while (true) {
                val link = (if (type == TransportType.BLE) connections.snapshot.value.ble else connections.snapshot.value.spp) as? LinkState.Ready
                    ?: error("请先连接 OTA 设备")
                require(link.endpoint.address == expectedAddress) { "已连接设备与当前选择不一致，请连接所选 OTA 设备" }
                if (type == TransportType.CLASSIC_SPP) require(link.serviceUuid.equals(expectedUuid, ignoreCase = true)) { "当前 SPP 服务与 OTA 配置不一致，请重新连接 OTA 服务" }
                if (type == TransportType.CLASSIC_SPP) require(!link.insecure) { "请从OTA页重新连接，切换至修复版Secure RFCOMM" }
                if (type == TransportType.CLASSIC_SPP) {
                    // 0x1101 是 TOTA v2 与产测共用的 server，靠首帧仲裁区分；BES 2.0 的首包是 BEST TLV，走这里会锁死产测。
                    val serial = link.serviceUuid.equals(BesProtocol.SERIAL_UUID, ignoreCase = true)
                    check(!(mode == BesMode.BES_V2 && serial)) { "BES 2.0 必须使用 OTA 服务 ${BesProtocol.OTA_UUID}；0x1101 与产测共用首帧仲裁" }
                    if (serial) connections.logUser(
                        "OTA",
                        "TOTA 2.0 占用标准串口 0x1101",
                        mapOf("warning" to "该服务与产测共用首帧仲裁；升级期间及本连接结束前不要发送 55AA 产测帧"),
                    )
                }
                binding = ChannelBinding(type, link.sessionId)
                val path = if (type == TransportType.BLE) {
                    val service = UUID.fromString(if (mode == BesMode.BES_V2) BesProtocol.OTA_UUID else BesProtocol.TOTA_UUID)
                    val characteristic = UUID.fromString(if (mode == BesMode.BES_V2) BesProtocol.OTA_CHARACTERISTIC else BesProtocol.TOTA_CHARACTERISTIC)
                    val candidates = connections.gatt.value.services.filter { it.uuid == service }.flatMap { it.characteristics }.filter { it.path.characteristic == characteristic }
                    require(candidates.size == 1) { "未找到唯一 ${mode.labelFor(true)} OTA 服务；请确认设备固件已开启该服务" }
                    val attribute = candidates.single()
                    require(attribute.properties and 8 != 0) { "BES OTA 特征值不支持 Write Request" }
                    if (attribute.path !in connections.gatt.value.subscriptions) {
                        val operation = when { attribute.properties and 16 != 0 -> "notify"; attribute.properties and 32 != 0 -> "indicate"; else -> error("OTA 特征值缺少通知/指示能力") }
                        connections.prepareOtaGatt(attribute.path, operation)
                    }
                    connections.prepareOtaGatt(attribute.path, "mtu")
                    attribute.path
                } else null
                val preparedBinding = ChannelBinding(type, link.sessionId, path, path)
                binding = preparedBinding
                val channel = DebugByteChannel(connections, preparedBinding)
                val transport = object : OtaTransport {
                    override val incoming = channel.incoming.map { it.bytes ?: byteArrayOf() }
                    override val maxWrite = if (type == TransportType.BLE) minOf(512, connections.gatt.value.mtu - 3) else 1024
                    override val spp = type == TransportType.CLASSIC_SPP
                    override val responsePaced = type == TransportType.BLE
                    override fun valid() = channel.valid()
                    override suspend fun send(bytes: ByteArray) = connections.sendArbiter.automatic("ota") { channel.send(bytes) }
                }
                connections.logUser(
                    "OTA",
                    "开始 ${mode.labelFor(type == TransportType.BLE)} / $type / ${options.ears.label} / 间隔 ${options.transferDelayMs}ms",
                    mapOf("address" to link.endpoint.address, "file" to state.value.file!!.name),
                )
                var lastPhase = ""
                try {
                BesOtaRunner(audit = { action, fields ->
                    val context = fields + mapOf("runId" to runId, "recovery" to recoveryAttempt.toString(), "session" to link.sessionId.toString(), "insecure" to link.insecure.toString())
                    if (action == "数据包写入完成") connections.logOtaPacket(action, context) else connections.logUser("OTA 协议", action, context)
                }, resumeSession = resumeSession, fixedPacing = false).run(bytes, mode, transport, effectiveOptions) { progress ->
                    mutableState.update { it.copy(progress = progress) }
                    if (progress.phase != lastPhase) {
                        connections.logUser(
                            "OTA",
                            progress.phase,
                            mapOf(
                                "confirmed" to progress.confirmed.toString(),
                                 "elapsedMs" to (SystemClock.elapsedRealtime() - startedAt).toString(),
                                 "detail" to progress.message,
                                 "runId" to runId,
                            ),
                        )
                        lastPhase = progress.phase
                    }
                }
                break
                } catch (e: OtaCrcStalledException) {
                    currentCoroutineContext().ensureActive()
                    check(recoveryAttempt < 2) { "自动降档恢复已尝试两次，设备仍未响应 CRC 查询" }
                    val current = if (type == TransportType.BLE) connections.snapshot.value.ble else connections.snapshot.value.spp
                    check(current is LinkState.Ready && current.sessionId == link.sessionId) { "原 OTA 会话已被外部断开，停止自动恢复" }
                    recoveryAttempt++
                    effectiveOptions = effectiveOptions.copy(transferDelayMs = if (recoveryAttempt == 1) maxOf(20L, effectiveOptions.transferDelayMs) else maxOf(30L, effectiveOptions.transferDelayMs))
                    connections.logUser("OTA 恢复", "CRC停滞，自动断开并降档从头重传", mapOf("runId" to runId, "attempt" to recoveryAttempt.toString(), "intervalMs" to effectiveOptions.transferDelayMs.toString(), "session" to link.sessionId.toString()))
                    mutableState.update { it.copy(progress = OtaProgress("自动恢复", total = bytes.size)) }
                    connections.disconnect(type)
                    delay(800)
                    connections.reconnectOta(link.endpoint, expectedUuid)
                    withTimeout(25_000) {
                        connections.snapshot.first { snapshot ->
                            val candidate = if (type == TransportType.BLE) snapshot.ble else snapshot.spp
                            if (candidate is LinkState.Failed) error("OTA恢复连接失败：${candidate.message}")
                            candidate is LinkState.Ready && candidate.endpoint.address == expectedAddress && candidate.sessionId != link.sessionId
                        }
                    }
                    connections.logUser("OTA 恢复", "重建成功，重新握手", mapOf("runId" to runId, "attempt" to recoveryAttempt.toString()))
                }
                }
            } catch (e: TimeoutCancellationException) {
                connections.logError("OTA 超时", e.stackTraceToString(), mapOf("runId" to runId))
                mutableState.update { it.copy(error = "${it.progress.phase}：设备响应或恢复连接超时，自动恢复未完成") }
            } catch (e: CancellationException) {
                mutableState.update { it.copy(error = "OTA 已中断；续传凭据已保留，重新连接并选择同一固件后可再次开始，由设备确认恢复位置") }
            } catch (e: Exception) {
                connections.logError("OTA 异常", e.stackTraceToString(), mapOf("runId" to runId))
                mutableState.update { it.copy(error = "${it.progress.phase}：${e.message ?: "OTA 失败"}") }
            } finally {
                withContext(NonCancellable) {
                    val finishedAt = SystemClock.elapsedRealtime()
                    val elapsed = finishedAt - startedAt
                    val suppressed = connections.takeSuppressedOtaDataEvents()
                    connections.setOtaDataLogging(true)
                    // 只关闭本任务绑定的会话，防止清理误伤后来建立的连接。
                    binding?.let { old ->
                        val current = if (old.type == TransportType.BLE) connections.snapshot.value.ble else connections.snapshot.value.spp
                        if (current is LinkState.Ready && current.sessionId == old.sessionId) connections.disconnect(old.type)
                    }
                    if (reserved) connections.sendArbiter.release("ota")
                    mutableState.update { it.copy(running = false, finishedAtMs = finishedAt) }
                    val result = state.value
                    val applied = result.progress.applied
                    val seconds = (elapsed / 1000.0).coerceAtLeast(0.001)
                    val kibPerSecond = (result.progress.confirmed / 1024.0 / seconds).roundToInt()
                    connections.logUser(
                        "OTA",
                        if (applied) "升级结束 · 设备已确认应用" else "升级结束 · 未完成",
                        buildMap {
                            put("elapsedMs", elapsed.toString())
                            put("runId", runId)
                            put("confirmed", result.progress.confirmed.toString())
                            put("total", result.progress.total.toString())
                            put("kibPerSecond", kibPerSecond.toString())
                            put("suppressedDataEvents", suppressed.toString())
                        },
                    )
                    result.error?.let { connections.logError("OTA", it) }
                }
            }
        }
    }
    fun cancel() { connections.logUser("OTA", "请求中止升级"); job?.cancel() }

    /** 用户确认/离开结果页后清除上次进度与错误，保留已导入固件；运行中不可清除。 */
    fun resetResult() {
        if (state.value.running) return
        mutableState.update { it.copy(progress = OtaProgress(), error = null, startedAtMs = null, finishedAtMs = null) }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) }

    private fun storeBin(rawName: String, bytes: ByteArray): File {
        val dir = binDirectory.also { it.mkdirs() }
        val target = AppStorage.uniqueBinFile(context, rawName)
        val temp = File(dir, ".${target.name}.part")
        temp.writeBytes(bytes)
        if (!temp.renameTo(target)) {
            temp.copyTo(target, overwrite = true)
            temp.delete()
        }
        return target
    }
}
