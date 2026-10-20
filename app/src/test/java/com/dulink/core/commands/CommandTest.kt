package com.dulink.core.commands

import com.dulink.core.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CommandTest {
    private fun set(wait: WaitRule = WaitRule("NO_WAIT"), retries: Int = 0, failure: String = "STOP", delay: Long = 0) = CommandSet(
        "dulink.commandset/1", "test", "合成测试", commands = listOf(Command("ping", "合成指令", "01", "HEX")),
        sequences = listOf(CommandSequence("seq", "合成序列", listOf(CommandStep("ping", delay, wait, if (wait.type in listOf("ANY_RESPONSE", "MATCH_BYTES", "MATCH_TEXT_REGEX")) 100 else null, retries, failure)))),
    )
    private class Fake(private val time: () -> Long) : SequenceTransport {
        val flow = MutableSharedFlow<DebugEvent>(extraBufferCapacity = 64)
        override val incoming = flow.asSharedFlow()
        var seq = 0L
        var sends = 0
        var connected = true
        var onSend: suspend () -> Unit = {}
        override fun boundary() = seq
        override fun valid() = connected
        override suspend fun send(bytes: ByteArray) { sends++; onSend() }
        suspend fun emit(bytes: ByteArray) { flow.emit(DebugEvent(++seq, 1, TransportType.CLASSIC_SPP, "fake", "RX_BLOCK", bytes, "", time(), 0)) }
    }
    @Test fun codecRoundTripAndUnknownFields() {
        val source = set(); assertEquals(source, CommandCodec.decode(CommandCodec.encode(source)))
        assertThrows(IllegalArgumentException::class.java) { CommandCodec.decode(CommandCodec.encode(source).replace("\"schema\":", "\"unknown\":1,\"schema\":")) }
        assertThrows(IllegalArgumentException::class.java) { CommandCodec.validate(source.copy(schema = "unknown")) }
        assertThrows(IllegalArgumentException::class.java) { CommandCodec.validate(source.copy(commands = source.commands + source.commands)) }
    }
    @Test fun waitFieldsAreExclusive() {
        assertThrows(IllegalArgumentException::class.java) { CommandCodec.validate(set(WaitRule("FIXED_DELAY", durationMs = 3)).let { it.copy(sequences = listOf(it.sequences[0].copy(steps = listOf(it.sequences[0].steps[0].copy(timeoutMs = 20))))) }) }
        assertThrows(IllegalArgumentException::class.java) { CommandCodec.validate(set(WaitRule("ANY_RESPONSE", durationMs = 2))) }
        assertThrows(IllegalArgumentException::class.java) { CommandCodec.validate(set(WaitRule("MATCH_BYTES", patternHex = "0Z"))) }
        assertThrows(IllegalArgumentException::class.java) { CommandCodec.validate(set(WaitRule("MATCH_TEXT_REGEX", pattern = "(?=x)", responseEncoding = "UTF8"))) }
    }
    @Test fun resourceAndEncodingLimits() {
        val s = set()
        assertThrows(IllegalArgumentException::class.java) { CommandCodec.decode(" ".repeat(CommandCodec.MAX_FILE + 1)) }
        assertThrows(IllegalArgumentException::class.java) { CommandCodec.decode("[".repeat(17)) }
        assertThrows(IllegalArgumentException::class.java) { CommandCodec.validate(s.copy(commands = listOf(s.commands[0].copy(payload = "中", encoding = "ASCII")))) }
        assertThrows(IllegalArgumentException::class.java) { CommandCodec.validate(s.copy(commands = listOf(s.commands[0].copy(payload = "a".repeat(4097), encoding = "UTF8")))) }
        assertThrows(IllegalArgumentException::class.java) { CommandCodec.validate(set(retries = 4)) }
        assertThrows(IllegalArgumentException::class.java) { CommandCodec.validate(s.copy(sequences = listOf(s.sequences[0].copy(steps = listOf(s.sequences[0].steps[0].copy(commandId = "missing")))))) }
    }
    @Test fun fixedDelayCompletesAndCancelAfterSend() = runTest {
        val records = mutableListOf<RunRecord>(); val fake = Fake { testScheduler.currentTime }; val s = set(WaitRule("FIXED_DELAY", durationMs = 100))
        val runner = SequenceRunner(backgroundScope, SendArbiter(), { records += it }, { testScheduler.currentTime })
        runner.start(s, s.sequences[0], fake); advanceTimeBy(101); runCurrent(); assertEquals("COMPLETED", records.last().status)
        runner.start(s, s.sequences[0], fake); runCurrent(); runner.cancel(); runCurrent(); assertEquals("CANCELLED", records.last().status)
        assertEquals(0, fake.flow.subscriptionCount.value)
    }
    @Test fun pauseDuringWriteWaitsForRealWriteResultWithoutResending() = runTest {
        val records = mutableListOf<RunRecord>(); val fake = Fake { testScheduler.currentTime }; val s = set()
        val write = CompletableDeferred<Unit>(); fake.onSend = { write.await() }
        val gate = SendArbiter(); val runner = SequenceRunner(backgroundScope, gate, { records += it }, { testScheduler.currentTime })
        runner.start(s, s.sequences[0], fake); runCurrent(); runner.pause(); runCurrent()
        assertTrue(gate.running.value); assertEquals("RUNNING", runner.state.value.phase)
        write.complete(Unit); runCurrent(); assertEquals("PAUSED", runner.state.value.phase)
        assertEquals("PAUSED_INTERRUPTED", records.last().attempts.single().status)
        runner.resume(ResumeChoice.END); advanceTimeBy(25); runCurrent(); assertEquals(1, fake.sends)
    }
    @Test fun bytesMatchAcrossChunksAndBounded() {
        val m = ResponseMatcher(WaitRule("MATCH_BYTES", patternHex = "01 02 03"))
        assertFalse(m.accept(byteArrayOf(0, 1, 2))); assertTrue(m.accept(byteArrayOf(3)))
        assertThrows(IllegalArgumentException::class.java) { m.accept(ByteArray(16384)) }
    }
    @Test fun utf8SplitCharacterAndLinearRegex() {
        val m = ResponseMatcher(WaitRule("MATCH_TEXT_REGEX", pattern = "你好", responseEncoding = "UTF8"))
        val bytes = "你好".toByteArray(); assertFalse(m.accept(bytes.copyOfRange(0, 2))); assertTrue(m.accept(bytes.copyOfRange(2, bytes.size)))
        val pathological = ResponseMatcher(WaitRule("MATCH_TEXT_REGEX", pattern = "(a+)+$", responseEncoding = "ASCII"))
        assertFalse(pathological.accept(("a".repeat(16000) + "!").toByteArray()))
    }
    @Test fun retriesAreOnePlusMaxAndStop() = runTest {
        val records = mutableListOf<RunRecord>(); val fake = Fake { testScheduler.currentTime }
        val s = set(WaitRule("ANY_RESPONSE"), 2)
        val runner = SequenceRunner(backgroundScope, SendArbiter(), { records += it }, { testScheduler.currentTime })
        runner.start(s, s.sequences[0], fake); advanceTimeBy(400); runCurrent()
        assertEquals(3, fake.sends); assertEquals("FAILED", records.last().status); assertEquals(3, records.last().attempts.size)
        assertEquals(0, fake.flow.subscriptionCount.value)
    }
    @Test fun historicalAndDuringSendResponsesDoNotMatch() = runTest {
        val records = mutableListOf<RunRecord>(); val fake = Fake { testScheduler.currentTime }
        fake.onSend = { fake.emit(byteArrayOf(1)); yield() }
        val s = set(WaitRule("ANY_RESPONSE")); val runner = SequenceRunner(backgroundScope, SendArbiter(), { records += it }, { testScheduler.currentTime })
        fake.emit(byteArrayOf(1)); runner.start(s, s.sequences[0], fake); advanceTimeBy(150); runCurrent()
        assertEquals("FAILED", records.last().status)
    }
    @Test fun freshResponseCompletesAndReleasesObserver() = runTest {
        val records = mutableListOf<RunRecord>(); val fake = Fake { testScheduler.currentTime }
        val s = set(WaitRule("MATCH_BYTES", patternHex = "01 02")); val runner = SequenceRunner(backgroundScope, SendArbiter(), { records += it }, { testScheduler.currentTime })
        runner.start(s, s.sequences[0], fake); runCurrent(); fake.emit(byteArrayOf(1)); runCurrent(); fake.emit(byteArrayOf(2)); runCurrent()
        assertEquals("COMPLETED", records.last().status); assertEquals("01 02", records.last().attempts.last().responseHex); assertEquals(0, fake.flow.subscriptionCount.value)
    }
    @Test fun pausedAllowsManualAndNextDoesNotResend() = runTest {
        val gate = SendArbiter(); val records = mutableListOf<RunRecord>(); val fake = Fake { testScheduler.currentTime }
        val s = set(WaitRule("ANY_RESPONSE")); val runner = SequenceRunner(backgroundScope, gate, { records += it }, { testScheduler.currentTime })
        runner.start(s, s.sequences[0], fake); runCurrent()
        try { gate.manual { fail("运行中不应发送") }; fail("应拒绝") } catch (_: IllegalStateException) { }
        runner.pause(); advanceTimeBy(25); runCurrent(); assertEquals("PAUSED", runner.state.value.phase)
        gate.manual { fake.send(byteArrayOf(9)) }; fake.emit(byteArrayOf(1)); runCurrent()
        runner.resume(ResumeChoice.NEXT); advanceTimeBy(25); runCurrent()
        assertEquals("COMPLETED", records.last().status); assertEquals(2, fake.sends); assertTrue(records.last().attempts.any { it.status == "USER_SKIPPED" })
    }
    @Test fun pauseRetryCreatesNewWindowAndEndCancels() = runTest {
        val records = mutableListOf<RunRecord>(); val fake = Fake { testScheduler.currentTime }; val s = set(WaitRule("ANY_RESPONSE"))
        val runner = SequenceRunner(backgroundScope, SendArbiter(), { records += it }, { testScheduler.currentTime })
        runner.start(s, s.sequences[0], fake); runCurrent(); runner.pause(); advanceTimeBy(25); runCurrent()
        runner.resume(ResumeChoice.RETRY); advanceTimeBy(25); runCurrent(); assertEquals(2, fake.sends)
        runner.pause(); advanceTimeBy(25); runCurrent(); runner.resume(ResumeChoice.END); advanceTimeBy(25); runCurrent()
        assertEquals("CANCELLED", records.last().status); assertEquals(0, fake.flow.subscriptionCount.value)
    }
    @Test fun disconnectAndCancellationCleanUp() = runTest {
        val records = mutableListOf<RunRecord>(); val fake = Fake { testScheduler.currentTime }; val s = set(WaitRule("FIXED_DELAY", durationMs = 1000), delay = 50)
        val runner = SequenceRunner(backgroundScope, SendArbiter(), { records += it }, { testScheduler.currentTime })
        runner.start(s, s.sequences[0], fake); runCurrent(); runner.cancel(); runCurrent(); assertEquals(0, fake.sends); assertEquals("CANCELLED", records.last().status)
        runner.start(s, s.sequences[0], fake); advanceTimeBy(60); runCurrent(); fake.connected = false; advanceTimeBy(25); runCurrent()
        assertEquals("INTERRUPTED", records.last().status); assertEquals(0, fake.flow.subscriptionCount.value)
    }
    @Test fun continueAfterWriteFailureAndNoWait() = runTest {
        val records = mutableListOf<RunRecord>(); val fake = Fake { testScheduler.currentTime }; fake.onSend = { if (fake.sends == 1) error("合成写入失败") }
        val source = set(failure = "CONTINUE"); val sequence = source.sequences[0].copy(steps = source.sequences[0].steps + source.sequences[0].steps)
        val s = source.copy(sequences = listOf(sequence)); val runner = SequenceRunner(backgroundScope, SendArbiter(), { records += it }, { testScheduler.currentTime })
        runner.start(s, sequence, fake); runCurrent(); assertEquals(2, fake.sends); assertEquals("COMPLETED", records.last().status); assertEquals(listOf("FAILED", "SUCCESS"), records.last().attempts.map { it.status })
    }
    @Test fun repeatedRunsAndCancellationNeverLeaveObserversOrSendingGate() = runTest {
        val fake = Fake { testScheduler.currentTime }; val gate = SendArbiter()
        val records = mutableListOf<RunRecord>(); val s = set(WaitRule("ANY_RESPONSE"))
        val runner = SequenceRunner(backgroundScope, gate, { records += it }, { testScheduler.currentTime })
        repeat(20) { index ->
            runner.start(s, s.sequences[0], fake); runCurrent()
            if (index % 2 == 0) { fake.emit(byteArrayOf(1)); runCurrent() }
            else { runner.cancel(); runCurrent() }
            assertEquals(0, fake.flow.subscriptionCount.value)
            assertFalse(gate.running.value)
            assertEquals("FINISHED", runner.state.value.phase)
        }
        assertEquals(20, fake.sends)
    }

    @Test fun pausedDisconnectEndsWithoutRetryAndDuplicateStartIsRejected() = runTest {
        val fake = Fake { testScheduler.currentTime }; val gate = SendArbiter()
        val records = mutableListOf<RunRecord>(); val s = set(WaitRule("ANY_RESPONSE"))
        val runner = SequenceRunner(backgroundScope, gate, { records += it }, { testScheduler.currentTime })
        runner.start(s, s.sequences[0], fake); runCurrent()
        try { runner.start(s, s.sequences[0], fake); fail("重复开始应拒绝") } catch (_: IllegalStateException) { }
        runner.pause(); advanceTimeBy(25); runCurrent()
        fake.connected = false; advanceTimeBy(25); runCurrent()
        assertEquals("INTERRUPTED", records.last().status)
        assertEquals(1, fake.sends); assertEquals(0, fake.flow.subscriptionCount.value); assertFalse(gate.running.value)
    }
}
