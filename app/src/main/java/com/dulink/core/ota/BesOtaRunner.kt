package com.dulink.core.ota

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import java.security.SecureRandom

interface OtaTransport {
    val incoming: Flow<ByteArray>
    val maxWrite: Int
    /** BLE Write Request已由串行队列等待完成，可将耗时计入发送周期；SPP写入不等于设备接收。 */
    val responsePaced: Boolean get() = false
    val spp: Boolean get() = false
    fun valid(): Boolean
    suspend fun send(bytes: ByteArray)
}

data class OtaProgress(val phase: String = "就绪", val confirmed: Int = 0, val total: Int = 0, val message: String = "", val applied: Boolean = false, val sent: Int = confirmed)
class OtaCrcStalledException : IllegalStateException("CRC 查询持续无响应，需要重建 OTA 通道后降档重传")
class OtaDeviceResultException(val code: Int) : IllegalStateException("设备结束OTA，结果码 $code${if (code == 4) "（分段校验重试耗尽，设备续传记录已失效）" else ""}")

/** 协议执行器不拥有蓝牙连接；由调用者取得 OTA 独占发送租约后运行。 */
class BesOtaRunner(private val timeoutMs: Long = 5_000, private val audit: (String, Map<String, String>) -> Unit = { _, _ -> }, private val resumeSession: OtaResumeSession? = null, private val fixedPacing: Boolean = false) {
    suspend fun run(image: ByteArray, mode: BesMode, transport: OtaTransport, options: BesOptions = BesOptions(), progress: (OtaProgress) -> Unit) = coroutineScope {
        BesProtocol.validateImage(image)
        check(transport.valid()) { "OTA 通道未就绪" }
        val replies = Channel<BesPacket>(128)
        var key: ByteArray? = null
        var interval = officialOtaInterval(options.transferDelayMs.coerceIn(0L, 200L), mode, transport.spp)
        var devicePacing = false
        val decoder = BesPacketDecoder()
        val totaDecoder = TotaDecoder()
        var commandBytes = byteArrayOf()
        var confirmed = 0
        var sent = 0
        var lastProgressNs = 0L
        var packetSequence = 0L
        val pacing = OtaPacing(interval, (interval - 3).coerceAtLeast(6), cleanRequired = 5, stepMs = 1)
        audit("官方节奏基线", mapOf("initialMs" to interval.toString(), "minimumMs" to pacing.floorMs.toString(), "crcGuardMs" to "50", "fixedPacing" to fixedPacing.toString()))
        fun report(phase: String, message: String = "", applied: Boolean = false) = progress(OtaProgress(phase, confirmed, image.size, message, applied, maxOf(sent, confirmed)))
        val receiver = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                transport.incoming.collect { chunk ->
                    val packets = if (mode == BesMode.BES_V2) decoder.accept(chunk) else {
                        val received = mutableListOf<BesPacket>()
                        for (frame in totaDecoder.accept(chunk)) {
                            // OP_TOTA_STRING（包括 connect success.）始终不加密。
                            val plain = if (frame.size >= 4 && BesProtocol.uint(frame, 0, 2) == 0x1000L) frame
                                else key?.let { TotaProtocol.crypt(frame, it, false) } ?: frame
                            commandBytes += plain
                            require(commandBytes.size <= 8192) { "TOTA 命令缓冲溢出" }
                            if (commandBytes.size >= 4) {
                                val opcode = BesProtocol.uint(commandBytes, 0, 2).toInt()
                                val length = BesProtocol.uint(commandBytes, 2, 2).toInt()
                                require(length <= 4096) { "TOTA 命令长度非法" }
                                if (commandBytes.size >= length + 4) {
                                    val payload = commandBytes.copyOfRange(4, 4 + length)
                                    // 每条命令的末块可有 AES 零填充，不能当成下一条命令。
                                    commandBytes = byteArrayOf()
                                    if (opcode == 0x9000) received += decoder.accept(payload)
                                    else received += BesPacket(opcode, payload)
                                }
                            }
                        }
                        received
                    }
                    for (packet in packets) {
                        when (packet.type) {
                            0x7f -> {
                                val value = BesProtocol.uint(packet.payload)
                                require(value <= 5000) { "设备要求的发包间隔过大" }
                                interval = if (value == 0L) 20L else value
                                devicePacing = true
                                audit("设备流控", mapOf("requestedMs" to value.toString(), "effectiveMs" to interval.toString()))
                            }
                            0x95 -> error("设备请求角色切换，OTA 已中断；请等待设备稳定后显式重新连接并从头升级")
                            0x8b, 0x96 -> Unit
                            else -> check(replies.trySend(packet).isSuccess) { "OTA 响应队列溢出" }
                        }
                    }
                }
                replies.close(IllegalStateException("OTA 接收已结束"))
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { replies.close(e) }
        }
        suspend fun writeRaw(bytes: ByteArray) {
            check(transport.valid()) { "OTA 连接已断开或会话已改变" }
            require(transport.maxWrite >= 20) { "OTA 写入上限异常" }
            // BES TLV 与 TOTA 固件均有流式重组，BLE 按真实 ATT 上限切块。
            var offset = 0
            while (offset < bytes.size) {
                currentCoroutineContext().ensureActive()
                val end = minOf(bytes.size, offset + transport.maxWrite)
                transport.send(bytes.copyOfRange(offset, end)); offset = end
            }
        }
        suspend fun send(packet: ByteArray) {
            if (packet[0].toInt() and 255 != 0x85) audit("发送控制包", mapOf("type" to "%02X".format(packet[0]), "bytes" to packet.joinToString("") { "%02X".format(it.toInt() and 255) }))
            if (mode == BesMode.BES_V2) writeRaw(packet)
            else {
                val command = TotaProtocol.command(0x9000, packet)
                writeRaw(TotaProtocol.frame(TotaProtocol.crypt(command, checkNotNull(key), true)))
            }
        }
        suspend fun await(type: Int): BesPacket = withTimeout(timeoutMs) {
            while (true) {
                val packet = replies.receive()
                audit("收到控制应答", mapOf("expected" to type.toString(16), "type" to packet.type.toString(16), "payload" to packet.payload.joinToString("") { "%02X".format(it.toInt() and 255) }))
                if (packet.type == 0x84 && (type != 0x84 || packet.payload.firstOrNull()?.toInt() != 1)) {
                    val code = packet.payload.firstOrNull()?.toInt()?.and(255) ?: error("设备结果包缺少状态")
                    throw OtaDeviceResultException(code)
                }
                check(packet.type == type) { "OTA 响应顺序异常：期待 0x${type.toString(16)}，收到 0x${packet.type.toString(16)}" }
                return@withTimeout packet
            }
            @Suppress("UNREACHABLE_CODE") error("unreachable")
        }
        suspend fun request(type: Int, payload: ByteArray, response: Int): BesPacket {
            send(BesProtocol.packet(type, payload))
            return await(response)
        }
        fun passed(packet: BesPacket) {
            require(packet.payload.isNotEmpty()) { "OTA 应答缺少状态码" }
            check(packet.payload[0].toInt() == 1) { "设备拒绝 0x${packet.type.toString(16)}，结果码 ${packet.payload[0].toInt() and 255}" }
        }
        fun magic(payload: ByteArray, minSize: Int) {
            require(payload.size >= minSize && payload.copyOfRange(0, 4).contentEquals(BesProtocol.magic)) { "BES 响应长度或 BEST 标识错误" }
        }
        try {
            if (mode == BesMode.TOTA_V2) {
                report("TOTA 握手")
                val random = ByteArray(32).also { SecureRandom().nextBytes(it) }
                writeRaw(TotaProtocol.frame(TotaProtocol.command(0x1001, byteArrayOf(random.size.toByte()) + random)))
                val response = await(0x1002).payload
                require(response.isNotEmpty()) { "TOTA 握手响应为空" }
                val size = response[0].toInt() and 255
                require(response.size == size + 1) { "TOTA 握手随机数长度不匹配" }
                val hash = TotaProtocol.hash(response.copyOfRange(1, response.size), random)
                writeRaw(TotaProtocol.frame(TotaProtocol.command(0x1003, byteArrayOf(32) + hash)))
                key = TotaProtocol.key(hash)
                val success = await(0x1000).payload.toString(Charsets.US_ASCII)
                check(success == "connect success.") { "TOTA 握手失败：$success" }
            }
            report("协议握手")
            val version = request(0x99, byteArrayOf(0, 0, 0, 1), 0x9a).payload
            require(version.contentEquals(byteArrayOf(0, 0, 0, 1))) { "设备不支持 BES OTA 0.0.0.1" }
            passed(request(0x97, byteArrayOf(1), 0x98))
            // 不再按型号分支：只要用户显式选择单耳/对耳，就发送 7B 并等待 7C。
            // 固件未实现该扩展时会以超时明确失败，不会静默回退为固件默认。
            if (options.ears != BesEarMode.DEFAULT) {
                report("设置单耳 / 对耳")
                passed(request(0x7b, byteArrayOf(if (options.ears == BesEarMode.SINGLE) 1 else 0), 0x7c))
            }
            val info = request(0x8e, BesProtocol.magic, 0x8f).payload
            magic(info, 13)
            val deviceType = info[4].toInt() and 255
            require(deviceType in 0..2) { "设备类型 $deviceType 需要差分/多镜像流程，不能使用单固件升级" }
            require(options.ears != BesEarMode.PAIR || deviceType != 0) { "设备报告为 Stereo，不能确认为对耳升级，请使用固件默认" }
            val deviceVersion = info.copyOfRange(5, 9).joinToString(".") { (it.toInt() and 255).toString() }
            report("准备升级", "设备版本 $deviceVersion；${if (deviceType == 0) "Stereo" else "TWS 同包升级"}")
            if (options.speed != BesSpeed.DEFAULT) {
                report("协商${options.speed.label}升级模式")
                val accepted = request(0x9d, byteArrayOf(options.speed.code.toByte()), 0x9e).payload
                require(accepted.size == 1 && accepted[0].toInt() == options.speed.code) { "设备未接受所选升级模式，不自动降级" }
            }
            // 两套固件的 9D/9B/7D 并非都有响应；标准单镜像流程不依赖这些扩展命令。
            val segmentSize = 32 * 1024
            var checkpoint = resumeSession?.load()
            send(BesProtocol.resume(segmentSize, checkpoint?.bytes() ?: ByteArray(32)))
            val resume = await(0x8d).payload
            require(resume.size == 40 && BesProtocol.uint(resume, 36) == BesProtocol.crc(resume, 0, 36)) { "BES 断点响应 CRC 或长度错误" }
            val breakpoint = BesProtocol.uint(resume)
            require(breakpoint <= image.size && (breakpoint == image.size.toLong() || breakpoint % 256 == 0L)) { "设备断点越界或未按256字节对齐：$breakpoint" }
            val mtu: Int
            if (breakpoint == 0L) {
                val newToken = resume.copyOfRange(4, 36)
                if (resumeSession != null) {
                    checkpoint = OtaCheckpoint(newToken.map { it.toInt() and 255 })
                    resumeSession.save(checkpoint)
                }
                val start = request(0x80, BesProtocol.magic + BesProtocol.le(image.size.toLong()) + BesProtocol.le(BesProtocol.crc(image)), 0x81).payload
                magic(start, 10)
                mtu = BesProtocol.uint(start, 8, 2).toInt()
                checkpoint = checkpoint?.copy(mtu = mtu)
                checkpoint?.let { resumeSession?.save(it) }
            } else {
                val saved = checkNotNull(checkpoint) { "设备返回非零断点，但本机没有匹配凭据；不能猜测续传" }
                require(saved.mtu >= 16) { "本机缺少原升级MTU，请清除续传记录后从头升级" }
                // 固件8C非零路径从设备NV恢复镜像大小/CRC；再次80会重置环境，必须跳过。
                mtu = saved.mtu
                confirmed = breakpoint.toInt()
                sent = confirmed
                audit("设备确认断点续传", mapOf("breakpoint" to confirmed.toString(), "localConfirmed" to saved.confirmed.toString()))
                report("恢复升级", "从设备确认的 $confirmed 字节继续")
            }
            audit("设备信息", mapOf("deviceType" to deviceType.toString(), "version" to deviceVersion, "otaMtu" to mtu.toString(), "maxWrite" to transport.maxWrite.toString()))
            require(mtu >= 16) { "设备返回的 OTA MTU 无效：$mtu" }
            send(BesProtocol.config(image)); passed(await(0x87))
            // 保守上限兼容 TWS/SPP，TOTA 预留 OP/加密/外帧空间。
            val payloadSize = if (mode == BesMode.BES_V2 && transport.spp) minOf(656, mtu - 5, transport.maxWrite - 5)
                else minOf(512, mtu - 5, if (mode == BesMode.TOTA_V2) 400 else 512)
            while (confirmed < image.size) {
                val end = minOf(image.size, (confirmed / segmentSize + 1) * segmentSize)
                val expectedCrc = BesProtocol.crc(image, confirmed, end - confirmed)
                var attempt = 0
                var verifyRetriesForSegment = 0
                while (true) {
                    val segmentStartedNs = System.nanoTime()
                    var segmentWriteMs = 0L
                    var segmentSleepMs = 0L
                    audit("分段开始", mapOf("offset" to confirmed.toString(), "end" to end.toString(), "attempt" to (attempt + 1).toString(), "crc32" to expectedCrc.toString(16), "payloadSize" to payloadSize.toString(), "intervalMs" to interval.toString()))
                    report("传输中", "分段 ${confirmed / segmentSize + 1} · 尝试 ${attempt + 1}")
                    var offset = confirmed
                    val burstGuard = if (transport.spp) SppBurstGuard(offset) else null
                    var burstWaits = 0
                    var flashWaits = 0
                    while (offset < end) {
                        // 若设备提前拒绝或流解析失败，立即停止发送。
                        val unexpected = replies.tryReceive()
                        unexpected.exceptionOrNull()?.let { throw it }
                        check(unexpected.getOrNull() == null) { "设备在数据传输阶段返回了异常应答" }
                        val next = minOf(end, offset + payloadSize)
                        val writeStartedNs = System.nanoTime()
                        val sequence = ++packetSequence
                        val startedWallMs = System.currentTimeMillis()
                        try {
                            send(BesProtocol.packet(0x85, image.copyOfRange(offset, next)))
                        } catch (e: Exception) {
                            audit("数据包写入失败", mapOf("packet" to sequence.toString(), "offset" to offset.toString(), "length" to (next - offset).toString(), "error" to e.toString()))
                            throw e
                        }
                        val writeElapsedMs = ((System.nanoTime() - writeStartedNs) / 1_000_000).coerceAtLeast(0)
                        audit("数据包写入完成", mapOf("packet" to sequence.toString(), "offset" to offset.toString(), "length" to (next - offset).toString(), "attempt" to (attempt + 1).toString(), "startWallMs" to startedWallMs.toString(), "startMonoNs" to writeStartedNs.toString(), "writeMs" to writeElapsedMs.toString(), "intervalMs" to interval.toString()))
                        segmentWriteMs += writeElapsedMs
                        offset = next
                        sent = maxOf(sent, offset)
                        val progressNs = System.nanoTime()
                        if (progressNs - lastProgressNs >= 80_000_000L || offset == end) {
                            report("传输中")
                            lastProgressNs = progressNs
                        }
                        val guard = burstGuard?.afterWrite(offset, interval, attempt)
                        // 包后等待取max而非叠加；段尾统一由50ms CRC保护覆盖，重试建立独立预算。
                        if (offset < end && interval > 0L) {
                            val remaining = guard?.delayMs ?: interval
                            if (guard?.flashBoundary == true) flashWaits++
                            else if (guard?.batchEnd == true) burstWaits++
                            if (remaining > 0) { segmentSleepMs += remaining; delay(remaining) }
                        }
                    }
                    report("分段校验")
                    val verifyPayload = BesProtocol.magic + BesProtocol.le(expectedCrc)
                    var verifyRetries = 0
                    var verification: BesPacket? = null
                    while (verification == null) {
                        try {
                            // 官方SDK与APK均在分段数据结束后延迟50ms发送82；补查也保留间隔。
                            delay(50)
                            verification = request(0x82, verifyPayload, 0x83)
                        } catch (e: TimeoutCancellationException) {
                            currentCoroutineContext().ensureActive()
                            if (!transport.valid()) throw e
                            if (verifyRetries >= 2) throw OtaCrcStalledException()
                            verifyRetries++
                            verifyRetriesForSegment++
                            val before = interval
                            if (!devicePacing && !fixedPacing) {
                                interval = pacing.failed()
                            }
                            audit("CRC查询超时自动降档", mapOf("offset" to confirmed.toString(), "retry" to verifyRetries.toString(), "beforeMs" to before.toString(), "afterMs" to interval.toString()))
                            // 固件对重复82有明确应答路径；未知结果时只重复CRC查询，不能盲目重复数据。
                            delay(200)
                        }
                    }
                    val result = verification
                    audit("分段耗时", mapOf("offset" to confirmed.toString(), "attempt" to (attempt + 1).toString(), "writeMs" to segmentWriteMs.toString(), "requestedSleepMs" to segmentSleepMs.toString(), "elapsedMs" to ((System.nanoTime() - segmentStartedNs) / 1_000_000).toString(), "responsePaced" to transport.responsePaced.toString(), "burstWaits" to burstWaits.toString(), "flashWaits" to flashWaits.toString()))
                    require(result.payload.size == 1 || result.payload.size == 5) { "分段 CRC 响应长度错误" }
                    if (result.payload.size == 5 && result.payload[0].toInt() == 1) require(BesProtocol.uint(result.payload, 1) == expectedCrc) { "分段 CRC 回显不一致" }
                    if (result.payload[0].toInt() == 1) break
                    audit("分段校验失败", mapOf("offset" to confirmed.toString(), "attempt" to (attempt + 1).toString(), "status" to result.payload[0].toString()))
                    check(result.payload[0].toInt() == 0 && attempt < 2) { "分段校验失败，结果码 ${result.payload[0].toInt() and 255}；已重试 $attempt 次" }
                    attempt++
                    if (!devicePacing && !fixedPacing) {
                        val previous = interval
                        interval = pacing.failed()
                        audit("重传降速", mapOf("beforeMs" to previous.toString(), "afterMs" to interval.toString(), "floorMs" to pacing.floorMs.toString()))
                        if (interval != previous) report("分段校验", "设备要求重试，发送间隔调整为 ${interval}ms")
                    }
                }
                confirmed = end
                checkpoint = checkpoint?.copy(confirmed = confirmed)
                checkpoint?.let { resumeSession?.save(it) }
                audit("分段通过", mapOf("confirmed" to confirmed.toString(), "retries" to attempt.toString(), "intervalMs" to interval.toString()))
                if (!devicePacing && !fixedPacing) {
                    val previous = interval
                    interval = pacing.verified(attempt > 0 || verifyRetriesForSegment > 0)
                    if (interval != previous) audit("连续校验通过恢复节奏", mapOf("beforeMs" to previous.toString(), "afterMs" to interval.toString(), "floorMs" to pacing.floorMs.toString()))
                }
                report("传输中")
            }
            report("整包校验")
            passed(request(0x88, byteArrayOf(), 0x84))
            report("应用固件")
            passed(request(0x92, BesProtocol.magic, 0x93))
            resumeSession?.clear()
            report("设备已确认应用", "传输及校验完成，断开 OTA 通道后等待设备重启；新版本启动结果待重新连接核对", applied = true)
        } catch (e: OtaDeviceResultException) {
            // 本次目标固件在分段重试耗尽结果4前明确销毁升级记录。
            if (e.code == 4) {
                withContext(NonCancellable) { resumeSession?.clear() }
                audit("设备结束导致续传失效", mapOf("result" to e.code.toString()))
            }
            throw e
        } finally {
            withContext(NonCancellable) { receiver.cancelAndJoin() }
            replies.cancel()
            key?.fill(0)
        }
    }
}
