package com.dulink.core.logging

import com.dulink.core.model.DebugEvent
import com.dulink.core.model.hex
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.BufferedWriter
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/** 日志占用概况；设置页和导出头部共用。 */
data class LogStats(
    val files: Int = 0,
    val bytes: Long = 0,
    val oldestMs: Long = 0,
    val newestMs: Long = 0,
) {
    val isEmpty: Boolean get() = files == 0 || bytes == 0L
    val sizeText: String get() = formatBytes(bytes)
}

fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> String.format(Locale.ROOT, "%.2f GB", bytes / 1024.0 / 1024 / 1024)
    bytes >= 1024L * 1024 -> String.format(Locale.ROOT, "%.1f MB", bytes / 1024.0 / 1024)
    bytes >= 1024L -> String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0)
    else -> "$bytes B"
}

/**
 * 本机系统日志：JSONL 追加写，单片 2MB，总量 100MB，超限按时间删除最旧分片。
 *
 * 写入走单一 IO 协程与 4096 条缓冲；调用方线程只做一次 trySend，不阻塞蓝牙回调。
 * 导出时先 flush，再把所有分片合并成人类可读 TXT；读不到/半行写入的记录会跳过，不中断导出。
 */
class SystemLogger(
    private val directory: File,
    private val maxFileBytes: Long = 2L * 1024 * 1024,
    private val maxTotalBytes: Long = 100L * 1024 * 1024,
    private val clock: () -> Long = System::currentTimeMillis,
    private val appLabel: String = "",
    private val deviceLabel: String = "",
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val outbox = Channel<Message>(capacity = 4096)
    private val json = Json { encodeDefaults = true }
    private val dropped = AtomicLong()
    private val fileSequence = AtomicLong()
    private val _stats = MutableStateFlow(LogStats())
    val stats: StateFlow<LogStats> = _stats.asStateFlow()

    @Volatile private var started = false
    @Volatile private var closed = false
    private var writer: BufferedWriter? = null
    private var currentFile: File? = null
    private var currentBytes = 0L
    private var lastFlush = 0L

    private sealed interface Message {
        data class Record(val level: String, val category: String, val action: String, val message: String, val fields: Map<String, String>, val time: Long) : Message
        data class Flush(val done: CompletableDeferred<Unit>) : Message
        data class Stats(val done: CompletableDeferred<LogStats>) : Message
        data class Clear(val done: CompletableDeferred<Unit>) : Message
        data object Close : Message
    }

    fun start() {
        synchronized(this) {
            if (started || closed) return
            started = true
        }
        runCatching { directory.mkdirs() }
        scope.launch { writeLoop() }
        system("日志会话开始", appLabel, buildMap {
            if (deviceLabel.isNotBlank()) put("device", deviceLabel)
        })
    }

    fun log(level: String, category: String, action: String, message: String = "", fields: Map<String, String> = emptyMap()) {
        if (closed) return
        if (!started) start()
        val droppedNow = dropped.getAndSet(0)
        val enriched = if (droppedNow > 0) fields + ("dropped" to droppedNow.toString()) else fields
        val queued = outbox.trySend(Message.Record(level, category, action, message, enriched, clock())).isSuccess
        if (!queued) dropped.incrementAndGet()
    }

    fun user(action: String, message: String = "", fields: Map<String, String> = emptyMap()) =
        log("USER", "用户", action, message, fields)

    fun system(action: String, message: String = "", fields: Map<String, String> = emptyMap()) =
        log("SYSTEM", "系统", action, message, fields)

    fun error(action: String, message: String = "", fields: Map<String, String> = emptyMap()) =
        log("ERROR", "错误", action, message, fields)

    /** 把一次 GATT/SPP 事件镜像到系统日志；长数据截断到 2048 字节并标注总长度。 */
    fun dataEvent(event: DebugEvent) {
        val max = 2048
        val bytes = event.bytes
        val hex = if (bytes != null) {
            bytes.take(max).toByteArray().hex() + if (bytes.size > max) " …(共 ${bytes.size} B)" else ""
        } else ""
        val ascii = if (bytes != null) asciiPreview(bytes, 128) else ""
        val fields = buildMap {
            put("transport", event.transport.name)
            put("target", event.target)
            put("session", event.session.toString())
            put("seq", event.sequence.toString())
            put("elapsedMs", event.elapsedMs.toString())
            event.path?.let { put("path", it.toString()) }
            if (hex.isNotEmpty()) put("hex", hex)
            if (ascii.isNotEmpty()) put("ascii", ascii)
        }
        log(if (event.kind == "ERROR") "ERROR" else "DATA", "收发", event.kind, event.message, fields)
    }

    suspend fun flush() {
        if (!started) start()
        val done = CompletableDeferred<Unit>()
        if (outbox.trySend(Message.Flush(done)).isSuccess) done.await()
    }

    suspend fun refreshStats(): LogStats {
        if (!started) start()
        val done = CompletableDeferred<LogStats>()
        if (outbox.trySend(Message.Stats(done)).isSuccess) return done.await()
        return readStats()
    }

    suspend fun clearLogs() {
        if (!started) start()
        val done = CompletableDeferred<Unit>()
        outbox.send(Message.Clear(done))
        done.await()
    }

    /** 合并所有分片为 TXT；返回本次导出的原始日志字节数。 */
    suspend fun exportText(output: OutputStream): Long = withContext(Dispatchers.IO) {
        if (!started) start()
        flush()
        val files = logFiles()
        val snapshot = readStats()
        val out = BufferedWriter(output.writer(Charsets.UTF_8))
        val timeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT)
        out.use { writer ->
            writer.appendLine("DuLink 系统日志")
            writer.appendLine("导出时间：${timeFormat.format(Date(clock()))}")
            if (appLabel.isNotBlank()) writer.appendLine("应用：$appLabel")
            if (deviceLabel.isNotBlank()) writer.appendLine("设备：$deviceLabel")
            writer.appendLine("分片：${snapshot.files} 个，原始大小：${snapshot.sizeText}")
            if (!snapshot.isEmpty) {
                writer.appendLine("范围：${timeFormat.format(Date(snapshot.oldestMs))} ~ ${timeFormat.format(Date(snapshot.newestMs))}")
            }
            writer.appendLine("=".repeat(72))
            var lines = 0L
            files.forEach { file ->
                runCatching {
                    file.bufferedReader(Charsets.UTF_8).useLines { sequence ->
                        sequence.forEach { line ->
                            if (line.isBlank()) return@forEach
                            val formatted = formatLine(line, timeFormat)
                            if (formatted != null) {
                                writer.appendLine(formatted)
                                lines++
                            }
                        }
                    }
                }
            }
            writer.appendLine("=".repeat(72))
            writer.appendLine("共 $lines 条记录")
            writer.flush()
        }
        system("导出系统日志", "${snapshot.files} 个分片 / ${snapshot.sizeText}", mapOf("records" to "exported"))
        snapshot.bytes
    }

    fun close() {
        if (closed) return
        closed = true
        outbox.trySend(Message.Close)
        scope.launch {
            delay(1_500)
            scope.cancel()
        }
    }

    private suspend fun writeLoop() {
        var lastStats = 0L
        try {
            for (message in outbox) {
                when (message) {
                    is Message.Record -> {
                        appendRecord(message)
                        val now = clock()
                        if (now - lastFlush >= 300) {
                            runCatching { writer?.flush() }
                            lastFlush = now
                        }
                        if (now - lastStats >= 2_000) {
                            publishStats()
                            lastStats = now
                        }
                    }
                    is Message.Flush -> {
                        runCatching { writer?.flush() }
                        publishStats()
                        message.done.complete(Unit)
                    }
                    is Message.Stats -> {
                        runCatching { writer?.flush() }
                        message.done.complete(readStats().also { _stats.value = it })
                    }
                    is Message.Clear -> {
                        runCatching { writer?.flush(); writer?.close() }
                        writer = null
                        currentFile = null
                        currentBytes = 0
                        directory.listFiles()?.forEach { runCatching { it.delete() } }
                        publishStats()
                        message.done.complete(Unit)
                    }
                    Message.Close -> {
                        runCatching { writer?.flush(); writer?.close() }
                        writer = null
                        publishStats()
                        break
                    }
                }
            }
        } finally {
            runCatching { writer?.flush(); writer?.close() }
            writer = null
        }
    }

    private fun appendRecord(record: Message.Record) {
        runCatching {
            val line = encode(record)
            val bytes = line.toByteArray(Charsets.UTF_8).size.toLong()
            ensureFile(bytes)
            val out = writer ?: return@runCatching
            out.write(line)
            out.newLine()
            currentBytes += bytes
        }.onFailure {
            // 日志不可写时不影响 App 主流程；下次写入重试。
            runCatching { writer?.close() }
            writer = null
            currentFile = null
            currentBytes = 0
        }
    }

    private fun ensureFile(nextBytes: Long) {
        val existing = currentFile
        if (existing != null && writer != null && currentBytes + nextBytes <= maxFileBytes) return
        runCatching { writer?.flush(); writer?.close() }
        writer = null
        currentFile = null
        currentBytes = 0
        runCatching { directory.mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date(clock()))
        val index = fileSequence.incrementAndGet().toString().padStart(4, '0')
        val file = File(directory, "dulink-$stamp-$index.jsonl")
        writer = file.bufferedWriter(Charsets.UTF_8)
        currentFile = file
        prune()
    }

    private fun prune() {
        val files = logFiles()
        var total = files.sumOf { it.length() }
        if (total <= maxTotalBytes) return
        for (file in files) {
            if (total <= maxTotalBytes) break
            if (file == currentFile) continue
            val size = file.length()
            if (runCatching { file.delete() }.getOrDefault(false)) total -= size
        }
    }

    private fun publishStats() {
        _stats.value = readStats()
    }

    private fun readStats(): LogStats {
        val files = logFiles()
        if (files.isEmpty()) return LogStats()
        val total = files.sumOf { it.length() }
        val oldest = files.first().lastModified().takeIf { it > 0 } ?: 0L
        val newest = files.last().lastModified().takeIf { it > 0 } ?: 0L
        return LogStats(files.size, total, oldest, newest)
    }

    private fun logFiles(): List<File> =
        directory.listFiles { file -> file.isFile && file.name.endsWith(".jsonl") }
            ?.sortedBy { it.name }
            .orEmpty()

    private fun encode(record: Message.Record): String = buildJsonObject {
        put("t", record.time)
        put("lvl", record.level)
        put("cat", record.category)
        put("act", record.action)
        if (record.message.isNotEmpty()) put("msg", record.message)
        record.fields.forEach { (key, value) ->
            if (key.isNotBlank() && value.isNotEmpty()) put(key, value)
        }
    }.toString()

    private fun formatLine(line: String, timeFormat: SimpleDateFormat): String? {
        val obj = runCatching { json.parseToJsonElement(line).jsonObject }.getOrNull() ?: return null
        val time = obj["t"]?.jsonPrimitive?.longOrNull ?: return null
        val level = obj["lvl"]?.jsonPrimitive?.contentOrNull ?: "INFO"
        val category = obj["cat"]?.jsonPrimitive?.contentOrNull ?: ""
        val action = obj["act"]?.jsonPrimitive?.contentOrNull ?: ""
        val message = obj["msg"]?.jsonPrimitive?.contentOrNull ?: ""
        val reserved = setOf("t", "lvl", "cat", "act", "msg")
        val extras = obj.entries.filter { it.key !in reserved }.joinToString(" ") { (key, value) ->
            "$key=${value.jsonPrimitive.contentOrNull ?: value.toString()}"
        }.replace("\n", "\\n")
        return buildString {
            append(timeFormat.format(Date(time)))
            append(" [").append(level).append("] ")
            if (category.isNotBlank()) append(category)
            if (action.isNotBlank()) append(" · ").append(action)
            if (message.isNotBlank()) append(" | ").append(message.replace("\n", "\\n"))
            if (extras.isNotBlank()) append(" | ").append(extras)
        }
    }

    private fun asciiPreview(bytes: ByteArray, limit: Int): String = bytes.take(limit).joinToString("") { b ->
        val value = b.toInt() and 0xff
        if (value in 32..126) value.toChar().toString() else "."
    } + if (bytes.size > limit) "…" else ""
}
