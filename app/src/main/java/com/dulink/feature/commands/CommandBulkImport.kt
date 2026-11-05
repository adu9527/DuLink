package com.dulink.feature.commands

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dulink.core.commands.BesK3Template
import com.dulink.core.commands.BulkCommand
import com.dulink.core.commands.BulkFormat
import com.dulink.core.commands.CommandSet
import com.dulink.core.commands.CommandTemplateCodec
import com.dulink.designsystem.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStream

private data class PendingBulk(
    val source: String,
    val format: BulkFormat,
    val items: List<BulkCommand>,
)

/**
 * CSV/JSON 批量导入与模板入口。
 * 导入前必须确认名称（默认取文件名），成功后在 onImported 回调里选中新集合。
 */
@Composable
fun BulkImportActions(
    model: CommandsViewModel,
    onImported: (CommandSet) -> Unit,
    modifier: Modifier = Modifier,
    onAdvancedImport: (() -> Unit)? = null,
    onPasteJson: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<PendingBulk?>(null) }
    var pendingName by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var help by remember { mutableStateOf(false) }
    var reading by remember { mutableStateOf(false) }
    val importedId by model.importedSetId.collectAsStateWithLifecycle()

    LaunchedEffect(importedId) {
        val id = importedId ?: return@LaunchedEffect
        model.sets.value.firstOrNull { it.id == id }?.let(onImported)
        model.consumeImportedSet()
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        reading = true
        scope.launch {
            val result = runCatching { readBulk(context, uri) }
            reading = false
            result.onSuccess { parsed ->
                pending = parsed
                pendingName = parsed.source.substringBeforeLast('.').ifBlank { "导入指令" }.take(120)
            }.onFailure { error = it.message ?: "无法读取文件" }
        }
    }
    val csvTemplate = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        writeTemplate(context, uri, CommandTemplateCodec.templateCsv(), "CSV")
    }
    val jsonTemplate = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        writeTemplate(context, uri, CommandTemplateCodec.templateJson(), "JSON")
    }

    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DlButton(
            if (reading) "读取中…" else "导入指令",
            onClick = {
                picker.launch(arrayOf("text/csv", "text/comma-separated-values", "text/plain", "application/json", "application/octet-stream"))
            },
            enabled = !reading,
            style = DlButtonStyle.Outline,
            leading = DownloadGlyph,
            dense = true,
            height = 38.dp,
            modifier = Modifier.weight(1f),
        )
        DlButton(
            "模板",
            onClick = { help = true },
            style = DlButtonStyle.Outline,
            leading = InfoGlyph,
            dense = true,
            height = 38.dp,
            modifier = Modifier.weight(1f),
        )
    }

    pending?.let { data ->
        DlAlertDialog(
            title = "导入批量指令",
            onDismiss = { pending = null },
            confirmLabel = "导入",
            confirmEnabled = pendingName.isNotBlank(),
            onConfirm = {
                val name = pendingName.trim()
                if (name.isNotEmpty()) {
                    pending = null
                    model.importBulk(name, data.items)
                }
            },
            dismissLabel = "取消",
            text = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DlTag(data.format.label, tone = DlTone.Accent)
                    DlTag("${data.items.size} 条指令")
                }
                Text("来源：${data.source}", style = DlType.Caption)
                data.items.take(2).forEach { item ->
                    Text(
                        "${item.remark} · ${item.command}",
                        style = DlType.MonoMicro,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
                if (data.items.size > 2) {
                    Text("…以及另外 ${data.items.size - 2} 条", style = DlType.Caption)
                }
                DlTextField(
                    value = pendingName,
                    onValueChange = { pendingName = it },
                    label = "指令集名称（备注）",
                    placeholder = "例如：XX 耳机产测指令",
                    singleLine = true,
                )
                Text("空格可省略；导入后可在测试模式点击发送。", style = DlType.Caption)
            },
        )
    }

    error?.let { message ->
        DlAlertDialog(
            title = "无法导入",
            onDismiss = { error = null },
            confirmLabel = "知道了",
            onConfirm = { error = null },
            dismissLabel = null,
            text = {
                Text(message, style = DlType.BodySecondary)
                Text("CSV：备注,命令；JSON：数组或 commands 对象。", style = DlType.Caption)
            },
        )
    }

    if (help) {
        val sample = BesK3Template.commands.take(2)
        DlSheet(onDismiss = { help = false }, title = "批量指令格式与模板") {
            DlNotice("模板即 BES K3 产测指令 ${BesK3Template.commands.size} 条，导出后可直接导入。")
            Spacer(Modifier.height(10.dp))
            Text("CSV · 两列", style = DlType.RowTitle)
            Text("两列：备注、HEX 命令；表头可选。", style = DlType.Caption)
            DlCodeBlock(buildString {
                append("备注,命令\n")
                sample.forEach { append(it.remark).append(',').append(it.command).append('\n') }
            }.trimEnd())
            Spacer(Modifier.height(10.dp))
            Text("JSON · 数组或 commands 对象", style = DlType.RowTitle)
            Text("每项包含 remark 和 command；command 为 HEX。", style = DlType.Caption)
            DlCodeBlock(
                "[\n  {\n    \"remark\": \"${sample.first().remark}\",\n    \"command\": \"${sample.first().command}\"\n  }\n]",
            )
            Text("最多 200 条；按 HEX、无换行保存，传输范围通用。", style = DlType.Caption)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DlButton(
                    "导出 CSV 模板",
                    onClick = { help = false; csvTemplate.launch("dulink-bes-k3-template.csv") },
                    style = DlButtonStyle.Tonal,
                    dense = true,
                    height = 40.dp,
                    modifier = Modifier.weight(1f),
                )
                DlButton(
                    "导出 JSON 模板",
                    onClick = { help = false; jsonTemplate.launch("dulink-bes-k3-template.json") },
                    style = DlButtonStyle.Tonal,
                    dense = true,
                    height = 40.dp,
                    modifier = Modifier.weight(1f),
                )
            }
            if (onAdvancedImport != null || onPasteJson != null) {
                Spacer(Modifier.height(6.dp))
                if (onAdvancedImport != null) {
                    DlSheetAction(DownloadGlyph, "导入完整指令集 JSON", subtitle = "包含序列和厂商信息的完整格式，高级用法") {
                        help = false
                        onAdvancedImport()
                    }
                }
                if (onPasteJson != null) {
                    DlSheetAction(ClipboardGlyph, "从剪贴板粘贴 JSON", subtitle = "完整指令集 JSON，校验后预览") {
                        help = false
                        onPasteJson()
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

private suspend fun readBulk(context: Context, uri: Uri): PendingBulk = withContext(Dispatchers.IO) {
    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        ?: uri.lastPathSegment?.substringAfterLast('/') ?: "commands.csv"
    val text = context.contentResolver.openInputStream(uri)?.use { input ->
        readLimited(input, CommandTemplateCodec.MAX_FILE_BYTES).toString(Charsets.UTF_8)
    } ?: error("无法读取文件")
    val result = CommandTemplateCodec.decode(name, text)
    PendingBulk(name, result.format, result.commands)
}

private fun readLimited(input: InputStream, limit: Int): ByteArray {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = input.read(buffer, 0, minOf(buffer.size, limit + 1 - output.size()))
        if (count < 0) break
        output.write(buffer, 0, count)
        if (output.size() > limit) error("文件超过 2 MiB")
    }
    return output.toByteArray()
}

private fun writeTemplate(context: Context, uri: Uri, text: String, label: String) {
    runCatching {
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            ?: error("无法写入文件")
    }.onSuccess {
        (context.applicationContext as? com.dulink.app.DuLinkApplication)?.systemLogger
            ?.user("指令导入", "导出模板", mapOf("format" to label))
        Toast.makeText(context, "$label 模板已导出", Toast.LENGTH_SHORT).show()
    }.onFailure {
        Toast.makeText(context, "模板导出失败：${it.message}", Toast.LENGTH_LONG).show()
    }
}
