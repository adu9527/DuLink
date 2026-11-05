package com.dulink.core.commands

import com.dulink.core.model.InputEncoding
import com.dulink.core.model.LineEnding
import com.dulink.core.model.encodePayload
import com.dulink.core.model.hex
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.UUID

/** 批量指令的一行：备注用于测试模式按钮，命令统一为 HEX。 */
data class BulkCommand(val remark: String, val command: String)

enum class BulkFormat(val label: String) { CSV("CSV"), JSON("JSON") }

data class BulkParseResult(val format: BulkFormat, val commands: List<BulkCommand>)

/**
 * BES K3 产测指令模板。
 *
 * 数据来源为 `Doc/K3.json`，与厂商产测文档逐条对齐，共 27 条 HEX 指令；
 * 这里不再保留任何编造的示例命令，模板导出的就是可直接使用的产测集合。
 */
object BesK3Template {
    const val NOTE =
        "remark 是测试模式按钮上的备注；command 是 HEX，空格可省略。" +
            "注意：0x16/0x1C/0x50/0x52 写入成功后立即生效、不自动重启，可连续设置；" +
            "设置完成后发 0x54 手动复位（0x1C 的 MAC 必须复位后才在控制器真正生效）；" +
            "0x03/0x04/0x07/0x54 为动作指令，执行后设备重启或断链，等待期间（约 200ms）再发其它动作指令会返回 Busy(0x05)；" +
            "0x16/0x1C 在播放音乐或通话中会返回 Busy(0x05)，请先停止播放。"

    val commands: List<BulkCommand> = listOf(
        BulkCommand("查软件版本", "55 AA CC 0C 00 00 DB"),
        BulkCommand("查电量百分比", "55 AA CC 05 00 00 55"),
        BulkCommand("查电池电压(mV)", "55 AA CC 0B 00 00 A1"),
        BulkCommand("查蓝牙名称", "55 AA CC 17 00 00 50"),
        BulkCommand("查蓝牙MAC", "55 AA CC 1B 00 00 EB"),
        BulkCommand("查固件校验码CRC32", "55 AA CC 4F 00 00 0E"),
        BulkCommand("查自适应ANC状态", "55 AA CC 51 00 00 B0"),
        BulkCommand("查固定ANC档位", "55 AA CC 53 00 00 FF"),
        BulkCommand("查测试MIC", "55 AA CC 13 00 00 CE"),
        BulkCommand("设MIC 左前馈LFF", "55 AA CC 13 01 00 01 20"),
        BulkCommand("设MIC 左反馈LFB", "55 AA CC 13 01 00 02 C2"),
        BulkCommand("设MIC 右前馈RFF", "55 AA CC 13 01 00 03 9C"),
        BulkCommand("设MIC 右反馈RFB", "55 AA CC 13 01 00 04 1F"),
        BulkCommand("设MIC 独立通话MIC", "55 AA CC 13 01 00 05 41"),
        BulkCommand("恢复默认通话MIC", "55 AA CC 13 01 00 00 7E"),
        BulkCommand("设蓝牙名称HTS407(示例)", "55 AA CC 16 06 00 48 54 53 34 30 37 47"),
        BulkCommand("设蓝牙MAC(示例123456789ABC)", "55 AA CC 1C 06 00 12 34 56 78 9A BC 15"),
        BulkCommand("开启自适应ANC", "55 AA CC 50 01 00 01 48"),
        BulkCommand("关闭自适应ANC", "55 AA CC 50 01 00 00 16"),
        BulkCommand("设固定ANC中档", "55 AA CC 52 01 00 01 4F"),
        BulkCommand("设固定ANC高档", "55 AA CC 52 01 00 02 AD"),
        BulkCommand("打开ANC", "55 AA CC 1E 00 00 DE"),
        BulkCommand("关闭ANC", "55 AA CC 1F 00 00 75"),
        BulkCommand("进入配对模式", "55 AA CC 07 00 00 1A"),
        BulkCommand("恢复出厂并重启", "55 AA CC 03 00 00 84"),
        BulkCommand("产测复位(软重启)", "55 AA CC 54 00 00 85"),
        BulkCommand("产测关机", "55 AA CC 04 00 00 FE"),
    )

    /** 首次启动内置的指令集；固定 ID 便于识别，避免重复写入。仅用于 SPP 产测。 */
    const val SET_ID = "bes_k3"
    const val SET_NAME = "BES K3 产测指令"

    fun toCommandSet(): CommandSet = CommandSet(
        schema = "dulink.commandset/1",
        id = SET_ID,
        name = SET_NAME,
        vendor = "BES",
        transportScope = "SPP",
        commands = commands.mapIndexed { index, item ->
            Command(
                id = "cmd_${index + 1}",
                label = item.remark,
                payload = item.command,
                encoding = InputEncoding.HEX.name,
                lineEnding = LineEnding.NONE.name,
            )
        },
        sequences = emptyList(),
    )
}

/**
 * CSV/JSON 批量指令模板。
 *
 * CSV：两列，`备注,命令`，可选表头；命令为 HEX，空格可省略。
 * JSON：数组或 `{ "commands": [...] }`，每项至少含 remark/备注 与 command/命令。
 * 两种格式按内容自动识别，扩展名只作为提示。
 */
object CommandTemplateCodec {
    const val MAX_FILE_BYTES = 2 * 1024 * 1024
    const val MAX_COMMANDS = 200

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val pretty = Json { prettyPrint = true; encodeDefaults = true }

    private val remarkKeys = listOf("remark", "备注", "name", "label", "说明")
    private val commandKeys = listOf("command", "命令", "payload", "hex", "指令")
    private val csvRemarkHeaders = setOf("备注", "名称", "说明", "remark", "label", "name")
    private val csvCommandHeaders = setOf("命令", "指令", "数据", "command", "payload", "hex")

    fun decode(fileName: String, text: String): BulkParseResult {
        require(text.toByteArray(Charsets.UTF_8).size <= MAX_FILE_BYTES) { "文件超过 2 MiB" }
        val content = text.removePrefix("\uFEFF").trim()
        require(content.isNotEmpty()) { "文件为空" }
        val looksJson = content.startsWith("[") || content.startsWith("{")
        return if (looksJson) {
            BulkParseResult(BulkFormat.JSON, parseJson(content))
        } else {
            BulkParseResult(BulkFormat.CSV, parseCsv(content))
        }
    }

    fun templateCsv(): String = encodeCsv(BesK3Template.commands)

    fun templateJson(): String = pretty.encodeToString(
        JsonObject.serializer(),
        kotlinx.serialization.json.buildJsonObject {
            put("说明", JsonPrimitive(BesK3Template.NOTE))
            put(
                "commands",
                JsonArray(
                    BesK3Template.commands.map { item ->
                        kotlinx.serialization.json.buildJsonObject {
                            put("remark", JsonPrimitive(item.remark))
                            put("command", JsonPrimitive(item.command))
                        }
                    },
                ),
            )
        },
    )

    fun encodeCsv(items: List<BulkCommand>): String = buildString {
        append("备注,命令\n")
        items.forEach { item ->
            append(csvField(item.remark)).append(',').append(csvField(item.command)).append('\n')
        }
    }

    fun encodeJson(items: List<BulkCommand>): String = pretty.encodeToString(
        JsonArray.serializer(),
        JsonArray(items.map { item ->
            kotlinx.serialization.json.buildJsonObject {
                put("remark", JsonPrimitive(item.remark))
                put("command", JsonPrimitive(item.command))
            }
        }),
    )

    fun toCommandSet(name: String, items: List<BulkCommand>): CommandSet {
        val cleanName = name.trim().ifBlank { "导入指令" }.take(120)
        val commands = items.mapIndexed { index, item ->
            Command(
                id = "cmd_${index + 1}",
                label = item.remark,
                payload = item.command,
                encoding = InputEncoding.HEX.name,
                lineEnding = LineEnding.NONE.name,
            )
        }
        val set = CommandSet(
            schema = "dulink.commandset/1",
            id = "set_" + UUID.randomUUID().toString().replace("-", "").take(16),
            name = cleanName,
            vendor = null,
            transportScope = null,
            commands = commands,
            sequences = emptyList(),
        )
        CommandCodec.validate(set)
        return set
    }

    private fun parseJson(content: String): List<BulkCommand> {
        val root = runCatching { json.parseToJsonElement(content) }
            .getOrElse { throw IllegalArgumentException("JSON 解析失败：${it.message}") }
        val array = when (root) {
            is JsonArray -> root
            is JsonObject -> root["commands"]?.jsonArray
                ?: throw IllegalArgumentException("JSON 需要数组，或包含 commands 数组")
            else -> throw IllegalArgumentException("JSON 顶层必须是数组或对象")
        }
        require(array.isNotEmpty()) { "JSON 中没有指令" }
        require(array.size <= MAX_COMMANDS) { "最多导入 $MAX_COMMANDS 条指令" }
        return array.mapIndexed { index, element ->
            val obj = element as? JsonObject
                ?: throw IllegalArgumentException("第 ${index + 1} 项不是对象")
            val remark = firstString(obj, remarkKeys)
                ?: throw IllegalArgumentException("第 ${index + 1} 项缺少 remark/备注")
            val command = firstString(obj, commandKeys)
                ?: throw IllegalArgumentException("第 ${index + 1} 项缺少 command/命令")
            build(remark, command, "第 ${index + 1} 项")
        }
    }

    private fun parseCsv(content: String): List<BulkCommand> {
        val rows = parseCsvRows(content)
        require(rows.isNotEmpty()) { "CSV 中没有数据行" }
        val dataRows = if (isHeader(rows.first())) rows.drop(1) else rows
        require(dataRows.isNotEmpty()) { "CSV 只有表头，没有指令" }
        require(dataRows.size <= MAX_COMMANDS) { "最多导入 $MAX_COMMANDS 条指令" }
        return dataRows.mapIndexed { index, row ->
            val line = index + 1 + if (isHeader(rows.first())) 1 else 0
            val cells = row.map { it.trim() }
            require(cells.size == 2) { "第 $line 行应为两列（备注,命令），当前 ${cells.size} 列" }
            build(cells[0], cells[1], "第 $line 行")
        }
    }

    private fun build(remark: String, command: String, where: String): BulkCommand {
        val cleanRemark = remark.trim()
        require(cleanRemark.isNotEmpty()) { "$where：备注不能为空" }
        require(cleanRemark.length <= 120) { "$where：备注最多 120 字符" }
        val normalized = normalizeHex(command, where)
        return BulkCommand(cleanRemark, normalized)
    }

    private fun normalizeHex(command: String, where: String): String {
        val compact = command.trim()
            .removePrefix("0x").removePrefix("0X")
            .replace(" ", "").replace("\t", "").replace("\n", "")
            .replace(":", "").replace("-", "")
        require(compact.isNotEmpty()) { "$where：命令不能为空" }
        require(compact.length % 2 == 0) { "$where：HEX 必须是偶数位" }
        require(compact.all { it.digitToIntOrNull(16) != null }) { "$where：命令含非 HEX 字符" }
        val bytes = compact.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        // 复用发送链路的校验，避免导入一条发送时才报错的指令。
        encodePayload(bytes.hex(), InputEncoding.HEX, LineEnding.NONE)
        return bytes.hex()
    }

    private fun isHeader(row: List<String>): Boolean {
        if (row.size < 2) return false
        val first = row[0].trim().lowercase()
        val second = row[1].trim().lowercase()
        return first in csvRemarkHeaders && second in csvCommandHeaders
    }

    private fun firstString(obj: JsonObject, keys: List<String>): String? {
        for (key in keys) {
            val value = obj[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            if (value != null) return value
        }
        return null
    }

    private fun parseCsvRows(content: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var index = 0
        fun endField() { row.add(field.toString()); field.clear() }
        fun endRow() {
            endField()
            if (row.any { it.isNotBlank() }) rows.add(row)
            row = mutableListOf()
        }
        while (index < content.length) {
            val char = content[index]
            if (quoted) {
                when (char) {
                    '"' -> {
                        if (index + 1 < content.length && content[index + 1] == '"') {
                            field.append('"'); index++
                        } else {
                            quoted = false
                        }
                    }
                    else -> field.append(char)
                }
            } else {
                when (char) {
                    '"' -> quoted = true
                    ',' -> endField()
                    '\r' -> Unit
                    '\n' -> endRow()
                    else -> field.append(char)
                }
            }
            index++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) endRow()
        return rows
    }

    private fun csvField(value: String): String {
        val needsQuote = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        return if (needsQuote) "\"" + value.replace("\"", "\"\"") + "\"" else value
    }
}
