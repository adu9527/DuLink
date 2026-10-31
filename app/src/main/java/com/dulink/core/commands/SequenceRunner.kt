package com.dulink.core.commands

import com.dulink.core.model.*
import com.google.re2j.Pattern
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import java.util.UUID

/** 发送门同时覆盖工作页和指令页；锁内检查，不能靠 UI 禁用保证互斥。 */
class SendArbiter {
    private val mutex = Mutex()
    private val mutableRunning = MutableStateFlow(false)
    val running = mutableRunning.asStateFlow()
    private val mutableOta = MutableStateFlow(false)
    val otaRunning = mutableOta.asStateFlow()
    private var owner: String? = null
    suspend fun reserve(owner: String = "sequence") = mutex.withLock {
        check(this.owner == null) { "已有序列或 OTA 任务占用通道" }
        this.owner = owner; mutableRunning.value = true; mutableOta.value = owner == "ota"
    }
    suspend fun release(owner: String = "sequence") = mutex.withLock {
        if (this.owner == owner) { this.owner = null; mutableRunning.value = false; mutableOta.value = false }
    }
    suspend fun <T> manual(action: suspend () -> T): T = mutex.withLock { check(owner == null) { "序列或 OTA 运行中，暂不能手动操作" }; action() }
    suspend fun <T> automatic(owner: String = "sequence", action: suspend () -> T): T = mutex.withLock { check(this.owner == owner) { "任务已暂停或通道所有权已变化" }; action() }
}

interface SequenceTransport {
    val incoming: Flow<DebugEvent>
    fun boundary(): Long
    fun valid(): Boolean
    suspend fun send(bytes: ByteArray)
}
fun interface RunStore { suspend fun save(record: RunRecord) }
@Serializable
data class AttemptRecord(val step: Int, val attempt: Int, val command: String, val payloadHex: String, val waitType: String, val status: String, val elapsedMs: Long, val responseHex: String = "", val responseSource: String = "", val truncated: Boolean = false, val message: String = "")
@Serializable
data class RunRecord(val id: String, val name: String, val startedAt: Long, val status: String = "ACTIVE", val attempts: List<AttemptRecord> = emptyList(), val message: String = "")
data class RunnerState(val phase: String = "IDLE", val step: Int = 0, val total: Int = 0, val attempt: Int = 0, val message: String = "", val record: RunRecord? = null)
enum class ResumeChoice { RETRY, NEXT, END }

class ResponseMatcher(private val wait: WaitRule) {
    private val bytes = java.io.ByteArrayOutputStream()
    private var pending = byteArrayOf()
    private val text = StringBuilder()
    private val decoder = (if (wait.responseEncoding == "ASCII") Charsets.US_ASCII else Charsets.UTF_8).newDecoder()
        .onMalformedInput(CodingErrorAction.REPLACE).onUnmappableCharacter(CodingErrorAction.REPLACE)
    private val pattern = wait.pattern?.let { Pattern.compile(it) }
    private val needle = wait.patternHex?.let { encodePayload(it, InputEncoding.HEX, LineEnding.NONE) }
    val response: ByteArray get() = bytes.toByteArray()
    fun accept(chunk: ByteArray): Boolean {
        require(bytes.size() + chunk.size <= 16384) { "响应窗口超过 16384 字节" }
        bytes.write(chunk)
        return when (wait.type) {
            "ANY_RESPONSE" -> chunk.isNotEmpty()
            "MATCH_BYTES" -> { val all = bytes.toByteArray(); val n = requireNotNull(needle); (0..all.size - n.size).any { offset -> n.indices.all { all[offset + it] == n[it] } } }
            "MATCH_TEXT_REGEX" -> {
                val input = ByteBuffer.wrap(pending + chunk)
                val output = CharBuffer.allocate(input.remaining() + 2)
                decoder.decode(input, output, false)
                pending = ByteArray(input.remaining()).also { input.get(it) }
                output.flip(); text.append(output)
                requireNotNull(pattern).matcher(text).find()
            }
            else -> false
        }
    }
}

class SequenceRunner(
    private val scope: CoroutineScope,
    private val arbiter: SendArbiter,
    private val store: RunStore,
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
    private val wallTime: () -> Long = System::currentTimeMillis,
) {
    private val mutableState = MutableStateFlow(RunnerState())
    val state = mutableState.asStateFlow()
    private var job: Job? = null
    @Volatile private var pauseRequested = false
    private val resume = Channel<ResumeChoice>(1)
    private val lifecycle = Mutex()
    suspend fun start(set: CommandSet, sequence: CommandSequence, transport: SequenceTransport) = lifecycle.withLock {
        check(job?.isActive != true) { "已有活动序列，请先结束" }
        CommandCodec.validate(set)
        require(sequence in set.sequences) { "序列不属于当前指令集" }
        check(transport.valid()) { "通道绑定已失效" }
        arbiter.reserve()
        pauseRequested = false
        while (resume.tryReceive().isSuccess) { /* 丢弃上轮选择 */ }
        val record = RunRecord(UUID.randomUUID().toString(), "${set.name} / ${sequence.label}", wallTime())
        try { store.save(record) } catch (e: Exception) { arbiter.release(); throw e }
        mutableState.value = RunnerState("RUNNING", total = sequence.steps.size, record = record)
        job = scope.launch { execute(set, sequence, transport, record) }
    }
    fun pause() { if (state.value.phase == "RUNNING") { pauseRequested = true; mutableState.update { it.copy(message = "暂停请求已提交；等待在途写入真实结果") } } }
    fun resume(choice: ResumeChoice) { if (state.value.phase == "PAUSED") resume.trySend(choice) }
    fun cancel() { job?.cancel(CancellationException("用户取消序列")) }

    private suspend fun execute(set: CommandSet, sequence: CommandSequence, transport: SequenceTransport, initial: RunRecord) {
        var record = initial
        var index = 0
        var attempt = 1
        suspend fun persist(status: String = "ACTIVE", message: String = "") {
            record = record.copy(status = status, message = message)
            store.save(record)
            mutableState.update { it.copy(record = record) }
        }
        try {
            while (index < sequence.steps.size) {
                check(transport.valid()) { "连接断开或会话已改变" }
                val step = sequence.steps[index]
                val command = set.commands.first { it.id == step.commandId }
                mutableState.update { it.copy(phase = "RUNNING", step = index + 1, attempt = attempt, message = "发送前延迟 / 发送 / ${step.wait.type}") }
                val start = now()
                val matcher = ResponseMatcher(step.wait)
                val events = Channel<DebugEvent>(64)
                val observer = CoroutineScope(currentCoroutineContext()).launch(start = CoroutineStart.UNDISPATCHED) {
                    try { transport.incoming.collect { if (events.trySend(it).isFailure) events.close(IllegalStateException("响应事件队列溢出")) } }
                    catch (e: Exception) { events.close(e) }
                }
                var source = ""
                var outcome = "SUCCESS"
                var message = ""
                try {
                    waitInterruptibly(step.delayBeforeMs, transport)
                    checkPause()
                    arbiter.automatic { checkPause(); transport.send(command.bytes()) }
                    val boundary = transport.boundary()
                    val sentAt = now()
                    checkPause()
                    when (step.wait.type) {
                        "FIXED_DELAY" -> waitInterruptibly(requireNotNull(step.wait.durationMs), transport)
                        "NO_WAIT" -> Unit
                        else -> withTimeout(requireNotNull(step.timeoutMs)) {
                            while (true) {
                                checkPause(); check(transport.valid()) { "连接断开或会话已改变" }
                                val event = withTimeoutOrNull(20) { events.receive() } ?: continue
                                if (event.sequence > boundary && event.elapsedMs >= sentAt && matcher.accept(event.bytes ?: byteArrayOf())) { source = "${event.transport} / ${event.path ?: event.target} / 会话 ${event.session}"; break }
                            }
                        }
                    }
                } catch (_: PausedStep) { outcome = "PAUSED_INTERRUPTED"; message = "暂停中断，写入如已提交则不能撤回；需明确恢复选择" }
                catch (e: TimeoutCancellationException) { outcome = "TIMEOUT"; message = e.message.orEmpty() }
                catch (e: CancellationException) {
                    record = record.copy(attempts = record.attempts + AttemptRecord(index + 1, attempt, command.label, command.bytes().hex(), step.wait.type, "CANCELLED", now() - start, message = "取消；已提交写入结果见通道日志"))
                    throw e
                }
                catch (e: Exception) { outcome = "FAILED"; message = e.message.orEmpty() }
                finally { withContext(NonCancellable) { observer.cancelAndJoin() }; events.cancel() }
                val response = matcher.response
                check(record.attempts.size < 1000) { "运行记录已达到 1000 次尝试上限" }
                record = record.copy(attempts = record.attempts + AttemptRecord(index + 1, attempt, command.label, command.bytes().hex(), step.wait.type, outcome, now() - start, response.take(1024).toByteArray().hex(), source, response.size > 1024, message))
                persist()
                if (pauseRequested) {
                    arbiter.release()
                    mutableState.update { it.copy(phase = "PAUSED", message = "暂停：手动发送已开放，请选择恢复方式") }
                    persist("PAUSED")
                    var choice: ResumeChoice? = null
                    while (choice == null) { check(transport.valid()) { "暂停期间通道断开或会话改变" }; choice = withTimeoutOrNull(20) { resume.receive() } }
                    if (choice == ResumeChoice.END) { persist("CANCELLED", "用户选择结束"); return }
                    arbiter.reserve(); pauseRequested = false
                    if (choice == ResumeChoice.NEXT) {
                        record = record.copy(attempts = record.attempts + AttemptRecord(index + 1, attempt, command.label, command.bytes().hex(), step.wait.type, "USER_SKIPPED", 0, message = "用户从下一步继续"))
                        index++; attempt = 1
                    } else { attempt = 1 }
                    persist(); continue
                }
                check(transport.valid()) { "连接断开或会话已改变" }
                if (outcome == "SUCCESS") { index++; attempt = 1 }
                else if (attempt <= step.maxRetries) { attempt++; mutableState.update { it.copy(message = "重试 $attempt / ${1 + step.maxRetries}") } }
                else if (step.onFailure == "CONTINUE") { index++; attempt = 1 }
                else { persist("FAILED", message); return }
            }
            persist("COMPLETED", "序列执行结束；步骤完成不等于客户 PASS")
        } catch (e: CancellationException) { withContext(NonCancellable) { persist("CANCELLED", e.message.orEmpty()) } }
        catch (e: Exception) { withContext(NonCancellable) { persist("INTERRUPTED", e.message.orEmpty()) } }
        finally { withContext(NonCancellable) { arbiter.release() }; mutableState.update { it.copy(phase = "FINISHED", record = record, message = record.message) } }
    }
    private fun checkPause() { if (pauseRequested) throw PausedStep() }
    private suspend fun waitInterruptibly(duration: Long, transport: SequenceTransport) {
        val end = now() + duration
        do { checkPause(); check(transport.valid()) { "连接断开或会话改变" }; val remaining = end - now(); if (remaining <= 0) break; delay(minOf(20, remaining)) } while (true)
    }
    private class PausedStep : Exception()
}
