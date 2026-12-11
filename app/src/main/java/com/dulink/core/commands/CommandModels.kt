package com.dulink.core.commands

import com.dulink.core.model.*
import com.google.re2j.Pattern
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

@Serializable
data class CommandSet(val schema: String, val id: String, val name: String, val vendor: String? = null, val transportScope: String? = null, val commands: List<Command>, val sequences: List<CommandSequence> = emptyList())
@Serializable
data class Command(val id: String, val label: String, val payload: String, val encoding: String, val lineEnding: String = "NONE") {
    fun bytes() = encodePayload(payload, InputEncoding.valueOf(encoding), LineEnding.valueOf(lineEnding))
}
@Serializable
data class CommandSequence(val id: String, val label: String, val steps: List<CommandStep>)
@Serializable
data class CommandStep(val commandId: String, val delayBeforeMs: Long = 0, val wait: WaitRule, val timeoutMs: Long? = null, val maxRetries: Int = 0, val onFailure: String = "STOP")
@Serializable
data class WaitRule(val type: String, val durationMs: Long? = null, val patternHex: String? = null, val pattern: String? = null, val responseEncoding: String? = null)

object CommandCodec {
    const val MAX_FILE = 1024 * 1024
    val json = Json { prettyPrint = true; encodeDefaults = true; explicitNulls = false }
    fun decode(text: String): CommandSet {
        require(text.toByteArray().size <= MAX_FILE) { "$: 文件超过 1 MiB" }
        var depth = 0
        var inString = false
        var escaped = false
        text.forEach { c ->
            if (inString) { if (escaped) escaped = false else if (c == '\\') escaped = true else if (c == '"') inString = false }
            else when (c) { '"' -> inString = true; '{', '[' -> { depth++; require(depth <= 16) { "JSON: 嵌套超过 16 层" } }; '}', ']' -> depth-- }
        }
        val set = try { json.decodeFromString<CommandSet>(text) } catch (e: Exception) { throw IllegalArgumentException("JSON: ${e.message}", e) }
        validate(set)
        return set
    }
    fun encode(set: CommandSet): String { validate(set); return json.encodeToString(set) }
    fun validate(set: CommandSet) {
        fun rule(ok: Boolean, path: String, message: String) { require(ok) { "$path: $message" } }
        fun id(value: String, path: String) = rule(value.matches(Regex("[A-Za-z0-9_-]{1,64}")), path, "ID 需为 1–64 位字母、数字、下划线或横线")
        fun label(value: String, path: String) = rule(value.isNotBlank() && value.length <= 120, path, "名称需为 1–120 字符")
        rule(set.schema == "dulink.commandset/1", "$.schema", "不支持的 Schema")
        id(set.id, "$.id"); label(set.name, "$.name")
        rule(set.vendor in listOf(null, "JL", "BLUETRUM", "BES", "X10"), "$.vendor", "未知厂商")
        rule(set.transportScope in listOf(null, "BLE", "SPP"), "$.transportScope", "仅支持 BLE/SPP/null")
        rule(set.commands.size in 1..200, "$.commands", "需为 1–200 条")
        rule(set.sequences.size <= 50, "$.sequences", "最多 50 组")
        rule(set.commands.map { it.id }.distinct().size == set.commands.size, "$.commands", "重复 ID")
        rule(set.sequences.map { it.id }.distinct().size == set.sequences.size, "$.sequences", "重复 ID")
        set.commands.forEachIndexed { i, c ->
            val p = "$.commands[$i]"
            id(c.id, "$p.id"); label(c.label, "$p.label")
            rule(c.payload.length in 1..8192, "$p.payload", "需为 1–8192 字符")
            try { rule(c.bytes().size <= 4096, "$p.payload", "编码后最多 4096 字节") } catch (e: Exception) { throw IllegalArgumentException("$p: ${e.message}", e) }
        }
        set.sequences.forEachIndexed { i, s ->
            val p = "$.sequences[$i]"
            id(s.id, "$p.id"); label(s.label, "$p.label")
            rule(s.steps.size in 1..200, "$p.steps", "需为 1–200 步")
            s.steps.forEachIndexed { j, step ->
                val q = "$p.steps[$j]"
                rule(set.commands.any { it.id == step.commandId }, "$q.commandId", "引用不存在")
                rule(step.delayBeforeMs in 0..60000, "$q.delayBeforeMs", "范围 0–60000")
                rule(step.maxRetries in 0..3, "$q.maxRetries", "范围 0–3")
                rule(step.onFailure in listOf("STOP", "CONTINUE"), "$q.onFailure", "仅 STOP/CONTINUE")
                val w = step.wait
                rule(w.type in listOf("NO_WAIT", "FIXED_DELAY", "ANY_RESPONSE", "MATCH_BYTES", "MATCH_TEXT_REGEX"), "$q.wait.type", "未知等待策略")
                val response = w.type in listOf("ANY_RESPONSE", "MATCH_BYTES", "MATCH_TEXT_REGEX")
                rule(if (response) step.timeoutMs != null && step.timeoutMs in 1..60000 else step.timeoutMs == null, "$q.timeoutMs", "响应等待必须为 1–60000，其他等待不得设置")
                rule(if (w.type == "FIXED_DELAY") w.durationMs != null && w.durationMs in 0..60000 else w.durationMs == null, "$q.wait.durationMs", "仅固定延迟使用 0–60000")
                rule((w.patternHex != null) == (w.type == "MATCH_BYTES"), "$q.wait.patternHex", "仅字节匹配必填")
                w.patternHex?.let { rule(it.length <= 8192, "$q.wait.patternHex", "模式过长"); try { encodePayload(it, InputEncoding.HEX, LineEnding.NONE) } catch (e: Exception) { throw IllegalArgumentException("$q.wait.patternHex: ${e.message}") } }
                rule((w.pattern != null) == (w.type == "MATCH_TEXT_REGEX"), "$q.wait.pattern", "仅正则匹配必填")
                rule(if (w.type == "MATCH_TEXT_REGEX") w.responseEncoding in listOf("ASCII", "UTF8") else w.responseEncoding == null, "$q.wait.responseEncoding", "仅正则使用 ASCII/UTF8")
                w.pattern?.let { rule(it.length in 1..256, "$q.wait.pattern", "模式需为 1–256 字符"); try { Pattern.compile(it) } catch (e: Exception) { throw IllegalArgumentException("$q.wait.pattern: RE2 不支持此表达式：${e.message}") } }
            }
        }
    }
}
