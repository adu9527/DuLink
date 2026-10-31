package com.dulink.core.ota

import com.dulink.core.commands.SendArbiter
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BesOtaTest {
    @Test fun sppBurstProtectionIsAppliedAndReportedPerSegment() = runTest {
        val device = Device(maxWrite = 1024).apply { spp = true }
        val audit = mutableListOf<Pair<String, Map<String, String>>>()
        BesOtaRunner(audit = { action, fields -> audit += action to fields }, fixedPacing = true).run(image(32768), BesMode.BES_V2, device) {}
        val stats = audit.single { it.first == "分段耗时" }.second
        assertTrue(stats.getValue("burstWaits").toInt() > 0)
        assertEquals(7, stats.getValue("flashWaits").toInt())
        assertEquals(50, device.sent.count { it == 0x85 })
        assertTrue(device.applied)
    }
    @Test fun fixedOfficialPacingNeverAcceleratesOrBacksOffAfterNack() = runTest {
        val device = Device(maxWrite = 1024).apply { spp = true; failSegments = 1 }
        val records = mutableListOf<Pair<String, Map<String, String>>>()
        BesOtaRunner(audit = { action, fields -> records += action to fields }, fixedPacing = true).run(image(7 * 32768), BesMode.BES_V2, device, BesOptions(transferDelayMs = 10)) {}
        assertTrue(device.applied)
        assertTrue(records.filter { it.first == "分段开始" }.all { it.second["intervalMs"] == "15" })
        assertFalse(records.any { it.first in listOf("重传降速", "连续校验通过恢复节奏") })
        val packets = records.filter { it.first == "数据包写入完成" }
        assertEquals(device.sent.count { it == 0x85 }, packets.size)
        assertEquals((1L..packets.size.toLong()).toList(), packets.map { it.second.getValue("packet").toLong() })
    }
    @Test fun pacingRecoversAfterConsecutiveVerifiedSegmentsAndAuditRecordsRetry() = runTest {
        val device = Device().apply { failSegments = 1 }
        val records = mutableListOf<Pair<String, Map<String, String>>>()
        BesOtaRunner(audit = { action, fields -> records += action to fields }).run(image(8 * 32768), BesMode.BES_V2, device, BesOptions(transferDelayMs = 10)) {}
        assertTrue(records.any { it.first == "分段校验失败" })
        assertTrue(records.any { it.first == "重传降速" && it.second["afterMs"] == "20" })
        assertTrue(records.any { it.first == "连续校验通过恢复节奏" && it.second["afterMs"] == "19" })
        assertTrue(records.any { it.first == "收到控制应答" && it.second["type"] == "93" })
    }
    private fun image(size: Int = 34000) = ByteArray(size) { (it % 251).toByte() }.also { BesProtocol.le(0xffffffff).copyInto(it) }

    private class Device(val tota: Boolean = false, override val maxWrite: Int = 244) : OtaTransport {
        val responses = Channel<ByteArray>(Channel.UNLIMITED)
        override val incoming = responses.receiveAsFlow()
        var connected = true
        var failSegments = 0
        var segmentRequests = 0
        var ignoreVerify = 0
        var applied = false
        var silent = false
        var badResume = false
        var rejectApply = false
        var disconnectOnData = false
        var ignoreEar = false
        var fatalSegment = false
        var onPacket: (Int) -> Unit = {}
        var breakpoint = 0L
        var resumeToken = ByteArray(32)
        override var spp = false
        val sent = mutableListOf<Int>()
        val received = java.io.ByteArrayOutputStream()
        private val tlv = BesPacketDecoder()
        private val outer = TotaDecoder()
        private var key: ByteArray? = null
        private var hash: ByteArray? = null
        override fun valid() = connected
        suspend fun reply(type: Int, payload: ByteArray) {
            val packet = BesProtocol.packet(type, payload)
            val bytes = if (!tota) packet else TotaProtocol.frame(TotaProtocol.crypt(TotaProtocol.command(0x9000, packet), checkNotNull(key), true))
            // 任意字节拆分，不以传输读取块作为帧边界。
            for (chunk in bytes.toList().chunked(7)) responses.send(chunk.toByteArray())
        }
        override suspend fun send(bytes: ByteArray) {
            check(bytes.size <= maxWrite)
            if (silent) return
            if (tota) {
                for (frame in outer.accept(bytes)) {
                    val plain = key?.let { TotaProtocol.crypt(frame, it, false) } ?: frame
                    val opcode = BesProtocol.uint(plain, 0, 2).toInt()
                    val size = BesProtocol.uint(plain, 2, 2).toInt()
                    val payload = plain.copyOfRange(4, 4 + size)
                    when (opcode) {
                        0x1001 -> {
                            val a = ByteArray(32) { (it * 3).toByte() }
                            hash = TotaProtocol.hash(a, payload.copyOfRange(1, payload.size))
                            responses.send(TotaProtocol.frame(TotaProtocol.command(0x1002, byteArrayOf(32) + a)))
                        }
                        0x1003 -> {
                            check(payload.copyOfRange(1, payload.size).contentEquals(hash))
                            key = TotaProtocol.key(checkNotNull(hash))
                            responses.send(TotaProtocol.frame(TotaProtocol.command(0x1000, "connect success.".toByteArray())))
                        }
                        0x9000 -> for (packet in tlv.accept(payload)) handle(packet)
                        else -> error("Unexpected TOTA opcode")
                    }
                }
            } else for (packet in tlv.accept(bytes)) handle(packet)
        }
        private suspend fun handle(packet: BesPacket) {
            onPacket(packet.type)
            sent += packet.type
            when (packet.type) {
                0x99 -> reply(0x9a, byteArrayOf(0, 0, 0, 1))
                0x97 -> reply(0x98, byteArrayOf(1))
                0x7b -> if (!ignoreEar) reply(0x7c, byteArrayOf(1))
                0x9d -> reply(0x9e, packet.payload)
                0x8e -> reply(0x8f, BesProtocol.magic + byteArrayOf(1, 1, 2, 3, 4) + ByteArray(4))
                0x8c -> {
                    val content = BesProtocol.le(breakpoint) + resumeToken
                    reply(0x8d, content + BesProtocol.le(if (badResume) 1 else BesProtocol.crc(content)))
                }
                0x80 -> {
                    assertEquals(12, packet.payload.size)
                    reply(0x81, BesProtocol.magic + byteArrayOf(1, 0, 1, 0) + BesProtocol.le(if (spp) 1004 else 512, 2))
                }
                0x86 -> {
                    assertEquals(92, packet.payload.size)
                    assertEquals(BesProtocol.crc(packet.payload, 0, 88), BesProtocol.uint(packet.payload, 88))
                    reply(0x87, byteArrayOf(1))
                }
                0x85 -> {
                    if (disconnectOnData) { connected = false; responses.close(IllegalStateException("fake disconnected")); return }
                    received.write(packet.payload)
                }
                0x82 -> {
                    segmentRequests++
                    if (fatalSegment) { reply(0x84, byteArrayOf(4)); return }
                    if (ignoreVerify > 0) { ignoreVerify--; return }
                    if (failSegments > 0) {
                        failSegments--; received.reset(); reply(0x83, byteArrayOf(0))
                    } else reply(0x83, byteArrayOf(1) + packet.payload.copyOfRange(4, 8))
                }
                0x88 -> reply(0x84, byteArrayOf(1))
                0x92 -> { applied = !rejectApply; reply(0x93, byteArrayOf(if (rejectApply) 0 else 1)) }
                else -> error("Unexpected BES type ${packet.type}")
            }
        }
    }

    @Test fun tlvEverySplitAndCoalescedFrames() {
        val bytes = BesProtocol.packet(0x81, ByteArray(10) { it.toByte() }) + BesProtocol.packet(0x83, byteArrayOf(1))
        for (split in bytes.indices) {
            val decoder = BesPacketDecoder()
            val packets = decoder.accept(bytes.copyOfRange(0, split)) + decoder.accept(bytes.copyOfRange(split, bytes.size))
            assertEquals(listOf(0x81, 0x83), packets.map { it.type })
            assertArrayEquals(ByteArray(10) { it.toByte() }, packets[0].payload)
        }
    }
    @Test fun rejectsTlvReservedBitsAndOversize() {
        assertThrows(IllegalArgumentException::class.java) { BesPacketDecoder().accept(byteArrayOf(0x81.toByte()) + BesProtocol.le(1024)) }
        assertThrows(IllegalArgumentException::class.java) { BesProtocol.packet(0x85, ByteArray(1024)) }
    }
    @Test fun crcKnownVectorAndConfiguration() {
        assertEquals(0xcbf43926L, BesProtocol.crc("123456789".toByteArray()))
        val bytes = image(256).also { BesProtocol.le(0x123450).copyInto(it, it.size - 4) }
        val config = BesPacketDecoder().accept(BesProtocol.config(bytes)).single().payload
        assertEquals(88, BesProtocol.uint(config).toInt())
        assertEquals(0x123450L, BesProtocol.uint(config, 4))
        assertTrue(config.copyOfRange(8, 88).all { it.toInt() == 0 })
        assertEquals(BesProtocol.crc(config, 0, 88), BesProtocol.uint(config, 88))
    }
    @Test fun otaImageRejectsRawFlashAndTooShort() {
        assertThrows(IllegalArgumentException::class.java) { BesProtocol.validateImage(ByteArray(256)) }
        assertThrows(IllegalArgumentException::class.java) { BesProtocol.validateImage(ByteArray(4) { -1 }) }
        BesProtocol.validateImage(image())
    }
    @Test fun totaFramingSplitsAndDetectsCorruption() {
        val frame = TotaProtocol.frame(ByteArray(48) { it.toByte() })
        val decoder = TotaDecoder()
        val result = frame.flatMap { decoder.accept(byteArrayOf(it)) }
        assertArrayEquals(ByteArray(48) { it.toByte() }, result.single())
        frame[10] = (frame[10].toInt() xor 1).toByte()
        assertThrows(IllegalArgumentException::class.java) { TotaDecoder().accept(frame) }
    }
    @Test fun totaAesKnownVector() {
        fun hex(value: String) = value.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val key = hex("2b7e151628aed2a6abf7158809cf4f3c")
        val plain = hex("6bc1bee22e409f96e93d7e117393172a")
        val encrypted = TotaProtocol.crypt(plain, key, true)
        assertArrayEquals(hex("7649abac8119b246cee98e9b12e9197d"), encrypted)
        assertArrayEquals(plain, TotaProtocol.crypt(encrypted, key, false))
    }
    @Test fun sppWholeTransferKeepsAllFileBytesAndConfirmsApply() = runTest {
        val device = Device(); val bytes = image(); val progress = mutableListOf<OtaProgress>()
        BesOtaRunner().run(bytes, BesMode.BES_V2, device, progress = { progress += it })
        assertArrayEquals(bytes, device.received.toByteArray())
        assertTrue(device.applied); assertTrue(progress.last().applied)
        assertEquals(bytes.size, progress.last().confirmed)
        assertEquals(2, device.segmentRequests)
    }
    @Test fun totaEncryptedHandshakeAndTransferOverSmallAttWrites() = runTest {
        val device = Device(tota = true, maxWrite = 20)
        val bytes = image(1000)
        BesOtaRunner().run(bytes, BesMode.TOTA_V2, device) {}
        assertArrayEquals(bytes, device.received.toByteArray()); assertTrue(device.applied)
    }
    @Test fun segmentNackResendsOnlyCurrentSegment() = runTest {
        val device = Device().apply { failSegments = 1 }; val bytes = image(1000)
        BesOtaRunner().run(bytes, BesMode.BES_V2, device) {}
        assertEquals(2, device.segmentRequests); assertArrayEquals(bytes, device.received.toByteArray())
    }
    @Test fun segmentVerificationKeepsOfficialFiftyMillisecondGuard() = runTest {
        val device = Device()
        var lastDataAt = -1L
        val guards = mutableListOf<Long>()
        device.onPacket = { type ->
            if (type == 0x85) lastDataAt = testScheduler.currentTime
            if (type == 0x82) guards += testScheduler.currentTime - lastDataAt
        }
        BesOtaRunner().run(image(), BesMode.BES_V2, device) {}
        assertEquals(2, guards.size)
        assertTrue(guards.all { it >= 50 })
    }
    private class ResumeMemory(var checkpoint: OtaCheckpoint?) : OtaResumeSession {
        override suspend fun load() = checkpoint
        override suspend fun save(checkpoint: OtaCheckpoint) { this.checkpoint = checkpoint }
        override suspend fun clear() { checkpoint = null }
    }
    @Test fun fatalSegmentResultInvalidatesCredentialButNormalDisconnectKeepsIt() = runTest {
        val memory = ResumeMemory(null)
        val fatal = Device().apply { resumeToken = ByteArray(32) { 5 }; fatalSegment = true }
        val result = runCatching { BesOtaRunner(resumeSession = memory).run(image(1000), BesMode.BES_V2, fatal) {} }
        assertTrue(result.exceptionOrNull() is OtaDeviceResultException)
        assertNull(memory.checkpoint)
        val interrupted = Device().apply { resumeToken = ByteArray(32) { 6 }; disconnectOnData = true }
        assertTrue(runCatching { BesOtaRunner(resumeSession = memory).run(image(1000), BesMode.BES_V2, interrupted) {} }.isFailure)
        assertNotNull(memory.checkpoint)
    }
    @Test fun resumeSkipsStartAndSendsOnlyDeviceConfirmedRemainder() = runTest {
        val bytes = image(70000)
        val memory = ResumeMemory(OtaCheckpoint(List(32) { 7 }, mtu = 512, confirmed = 32768))
        val device = Device().apply { breakpoint = 32768 }
        BesOtaRunner(resumeSession = memory).run(bytes, BesMode.BES_V2, device) {}
        assertFalse(0x80 in device.sent)
        assertArrayEquals(bytes.copyOfRange(32768, bytes.size), device.received.toByteArray())
        assertTrue(device.applied); assertNull(memory.checkpoint)
    }
    @Test fun resumeRejectsUnalignedOffsetAndMissingCredentials() = runTest {
        val memory = ResumeMemory(OtaCheckpoint(List(32) { 7 }, mtu = 512))
        val unaligned = Device().apply { breakpoint = 257 }
        assertTrue(runCatching { BesOtaRunner(resumeSession = memory).run(image(), BesMode.BES_V2, unaligned) {} }.isFailure)
        val unknown = Device().apply { breakpoint = 256 }
        assertTrue(runCatching { BesOtaRunner().run(image(), BesMode.BES_V2, unknown) {} }.isFailure)
        assertFalse(0x85 in unknown.sent)
    }
    @Test fun totaResumePerformsFreshHandshakeWithoutRestartingImage() = runTest {
        val memory = ResumeMemory(OtaCheckpoint(List(32) { 9 }, mtu = 630, confirmed = 65536))
        val device = Device(tota = true, maxWrite = 20).apply { breakpoint = 32768 }
        val bytes = image(34000)
        BesOtaRunner(resumeSession = memory).run(bytes, BesMode.TOTA_V2, device) {}
        assertFalse(0x80 in device.sent)
        assertArrayEquals(bytes.copyOfRange(32768, bytes.size), device.received.toByteArray())
        assertNull(memory.checkpoint)
    }
    @Test fun invalidatedCredentialStartsFreshAndPersistsNewTokenBeforeData() = runTest {
        val memory = ResumeMemory(OtaCheckpoint(List(32) { 7 }, mtu = 512, confirmed = 32768))
        val device = Device().apply { resumeToken = ByteArray(32) { 11 }; disconnectOnData = true }
        assertTrue(runCatching { BesOtaRunner(resumeSession = memory).run(image(), BesMode.BES_V2, device) {} }.isFailure)
        assertTrue(0x80 in device.sent)
        assertEquals(List(32) { 11 }, memory.checkpoint!!.token)
        assertEquals(512, memory.checkpoint!!.mtu)
        assertEquals(0, memory.checkpoint!!.confirmed)
    }
    @Test fun nativeSppUsesOfficial656BytePayloadWithoutSplittingFrame() = runTest {
        val device = Device(maxWrite = 1024).apply { spp = true }
        BesOtaRunner().run(image(2000), BesMode.BES_V2, device) {}
        assertTrue(device.applied)
        // 512字节方案需要4包，656字节方案同样4包，用较大镜像比较总包数。
        val bigger = Device(maxWrite = 1024).apply { spp = true }
        BesOtaRunner().run(image(32768), BesMode.BES_V2, bigger) {}
        assertEquals(50, bigger.sent.count { it == 0x85 })
    }
    @Test fun extremeTimeoutAutomaticallyDowngradesAndQueriesCrcWithoutDuplicateData() = runTest {
        val device = Device().apply { ignoreVerify = 1 }
        val audit = mutableListOf<Pair<String, Map<String, String>>>()
        val bytes = image(1000)
        BesOtaRunner(100, audit = { action, fields -> audit += action to fields }).run(bytes, BesMode.BES_V2, device, BesOptions(transferDelayMs = 6)) {}
        assertTrue(device.applied)
        assertArrayEquals(bytes, device.received.toByteArray())
        assertEquals(2, device.segmentRequests)
        assertTrue(audit.any { it.first == "CRC查询超时自动降档" && it.second["afterMs"] == "20" })
    }
    @Test fun repeatedCrcTimeoutIsBoundedAndDoesNotApply() = runTest {
        val device = Device().apply { ignoreVerify = 10 }
        assertTrue(runCatching { BesOtaRunner(100).run(image(1000), BesMode.BES_V2, device) {} }.isFailure)
        assertEquals(3, device.segmentRequests)
        assertFalse(device.applied)
    }
    @Test fun segmentRetriesAreBoundedAndNeverApplyOnFailure() = runTest {
        val device = Device().apply { failSegments = 10 }
        val result = runCatching { BesOtaRunner().run(image(1000), BesMode.BES_V2, device) {} }
        assertTrue(result.isFailure); assertEquals(3, device.segmentRequests); assertFalse(device.applied)
    }
    @Test fun responseTimeoutCleansObserver() = runTest {
        val device = Device().apply { silent = true }
        val result = runCatching { BesOtaRunner(100).run(image(1000), BesMode.BES_V2, device) {} }
        assertTrue(result.exceptionOrNull() is TimeoutCancellationException); assertFalse(device.applied)
    }
    @Test fun corruptedResumeStopsBeforeStart() = runTest {
        val device = Device().apply { badResume = true }
        assertTrue(runCatching { BesOtaRunner().run(image(1000), BesMode.BES_V2, device) {} }.isFailure)
        assertFalse(0x80 in device.sent)
    }
    @Test fun rejectedApplyNeverReportsSuccess() = runTest {
        val device = Device().apply { rejectApply = true }; val progress = mutableListOf<OtaProgress>()
        assertTrue(runCatching { BesOtaRunner().run(image(1000), BesMode.BES_V2, device, progress = { progress += it }) }.isFailure)
        assertTrue(progress.none { it.applied })
    }
    @Test fun disconnectStopsTransfer() = runTest {
        val device = Device().apply { disconnectOnData = true }
        assertTrue(runCatching { BesOtaRunner().run(image(), BesMode.BES_V2, device) {} }.isFailure)
        assertFalse(device.applied)
    }
    @Test fun explicitEarAndSpeedOptionsAreNegotiated() = runTest {
        val device = Device()
        BesOtaRunner().run(image(1000), BesMode.BES_V2, device, BesOptions(BesEarMode.SINGLE, BesSpeed.FAST)) {}
        assertTrue(0x7b in device.sent); assertTrue(0x9d in device.sent)
    }
    @Test fun unsupportedEarCommandFailsExplicitly() = runTest {
        val device = Device().apply { ignoreEar = true }
        val result = runCatching { BesOtaRunner(100).run(image(1000), BesMode.BES_V2, device, BesOptions(ears = BesEarMode.SINGLE)) {} }
        assertTrue(result.exceptionOrNull() is TimeoutCancellationException)
        assertTrue(0x7b in device.sent); assertFalse(device.applied)
    }
    @Test fun cancellationStopsFurtherWrites() = runTest {
        val device = Device()
        val job = launch { BesOtaRunner().run(image(), BesMode.BES_V2, device) {} }
        runCurrent(); job.cancelAndJoin()
        val count = device.sent.size; advanceTimeBy(10_000); runCurrent()
        assertEquals(count, device.sent.size); assertFalse(device.applied)
    }
    @Test fun otaLeaseCannotBeReleasedByPausedSequence() = runTest {
        val gate = SendArbiter()
        gate.reserve("ota"); gate.release()
        assertTrue(gate.otaRunning.value)
        assertTrue(runCatching { gate.manual {} }.isFailure)
        assertTrue(runCatching { gate.reserve() }.isFailure)
        assertTrue(runCatching { gate.automatic {} }.isFailure)
        gate.automatic("ota") {}
        gate.release("ota"); assertFalse(gate.running.value); gate.manual {}
    }
}
