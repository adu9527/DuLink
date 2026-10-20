package com.dulink.feature.settings

import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dulink.BuildConfig
import com.dulink.R
import com.dulink.core.data.DebugPreferences
import com.dulink.core.data.InputPreferences
import com.dulink.core.data.ThemeMode
import com.dulink.core.logging.SystemLogger
import com.dulink.core.logging.formatBytes
import com.dulink.core.model.InputEncoding
import com.dulink.core.model.LineEnding
import com.dulink.designsystem.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen(preferences: DebugPreferences, logger: SystemLogger, onCommands: () -> Unit) {
    val values by preferences.values.collectAsStateWithLifecycle(InputPreferences())
    val theme by preferences.theme.collectAsStateWithLifecycle(ThemeMode.SYSTEM)
    val stats by logger.stats.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var selection by rememberSaveable { mutableStateOf<String?>(null) }
    var clearConfirm by rememberSaveable { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        exporting = true
        scope.launch {
            val result = runCatching {
                context.contentResolver.openOutputStream(uri, "wt")?.use { output -> logger.exportText(output) }
                    ?: error("无法写入所选文件")
            }
            exporting = false
            result.onSuccess { bytes ->
                snackbar.showSnackbar("系统日志已导出（${formatBytes(bytes)}）")
            }.onFailure {
                snackbar.showSnackbar("导出失败：${it.message ?: "未知错误"}")
            }
        }
    }
    LaunchedEffect(Unit) { logger.refreshStats() }
    val open: (Intent) -> Unit = { intent ->
        runCatching { context.startActivity(intent) }.onFailure {
            Toast.makeText(context, "无法打开系统页面，请从手机设置中进入", Toast.LENGTH_LONG).show()
        }
    }
    fun save(logAction: String, action: suspend () -> Unit) {
        scope.launch {
            runCatching { action() }
                .onSuccess { logger.user("设置", logAction) }
                .onFailure { snackbar.showSnackbar("偏好保存失败，请重试") }
        }
    }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            DlPageTitle("设置")
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState())
                    .padding(horizontal = DlDimen.PagePadding).padding(bottom = 28.dp),
            ) {
                DlSectionLabel("调试偏好")
                DlCard {
                    DlRow(
                        "默认发送格式",
                        value = if (values.encoding == InputEncoding.UTF8) "UTF-8" else values.encoding.name,
                        onClick = { selection = "encoding" },
                    )
                    DlDivider(startPadding = 14.dp)
                    DlRow(
                        "默认换行符",
                        value = if (values.ending == LineEnding.NONE) "无换行" else values.ending.name,
                        onClick = { selection = "ending" },
                    )
                }
                DlSectionLabel("指令与数据")
                DlCard {
                    DlRow("本地指令集", onClick = onCommands)
                }
                DlSectionLabel("系统与权限")
                DlCard {
                    DlRow("系统蓝牙", onClick = {
                        logger.user("设置", "打开系统蓝牙设置")
                        open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                    })
                    DlDivider(startPadding = 14.dp)
                    DlRow("应用权限", onClick = {
                        logger.user("设置", "打开应用权限设置")
                        open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()))
                    })
                }
                DlSectionLabel("外观")
                DlCard {
                    DlRow("主题", value = theme.label, onClick = { selection = "theme" })
                }
                DlSectionLabel("诊断与日志", trailing = "总量上限 100 MB")
                DlCard {
                    DlRow(
                        "系统日志",
                        subtitle = if (stats.isEmpty) "暂无日志；操作、连接与收发会记录在这里"
                        else "${stats.files} 个分片 · ${stats.sizeText} · 仅本机保存",
                    )
                    DlDivider(startPadding = 14.dp)
                    DlRow(
                        "导出系统日志",
                        subtitle = "合并为可读 TXT，经系统文件选择器保存",
                        value = if (exporting) "导出中…" else "TXT",
                        onClick = if (exporting) null else {
                            {
                                logger.user("日志", "选择导出系统日志")
                                exportLauncher.launch("dulink-logs-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())}.txt")
                            }
                        },
                    )
                    DlDivider(startPadding = 14.dp)
                    DlRow(
                        "清除日志缓存",
                        subtitle = "仅清理日志，不影响指令集与运行记录",
                        danger = !stats.isEmpty,
                        onClick = if (stats.isEmpty) null else { { clearConfirm = true; logger.user("日志", "打开清除确认") } },
                    )
                }
                Text(
                    "单个日志分片达到 2 MB 自动切换；总量达到 100 MB 后按时间删除最旧日志。导出为单个 TXT 文件。",
                    style = DlType.Caption,
                    modifier = Modifier.padding(start = 2.dp, top = 8.dp, end = 2.dp),
                )
                DlSectionLabel("关于")
                DlCard {
                    DlRow(stringResource(R.string.about), onClick = { selection = "about" })
                    DlDivider(startPadding = 14.dp)
                    DlRow("版本", value = BuildConfig.VERSION_NAME)
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp))
    }
    selection?.let { key ->
        val encoding = key == "encoding"
        val title = when (key) {
            "encoding" -> "默认发送格式"
            "ending" -> "默认换行符"
            "theme" -> "主题"
            else -> "关于 DuLink"
        }
        DlAlertDialog(
            title = title,
            onDismiss = { selection = null },
            confirmLabel = if (key == "about") "知道了" else "关闭",
            onConfirm = { selection = null },
            dismissLabel = null,
            text = {
                when (key) {
                    "about" -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("DuLink", style = DlType.RowTitle)
                            Spacer(Modifier.width(8.dp))
                            DlTag("v${BuildConfig.VERSION_NAME}", tone = DlTone.Neutral)
                        }
                        Text(stringResource(R.string.about_body), style = DlType.BodySecondary, modifier = Modifier.padding(top = 8.dp))
                        DlNotice("系统配对和音频连接与调试通道独立。OTA 将在后续版本提供。", modifier = Modifier.padding(top = 4.dp))
                    }
                    "theme" -> ThemeMode.entries.forEach { mode ->
                        ChoiceRow(mode.label, theme == mode) {
                            selection = null
                            save("主题 · ${mode.label}") { preferences.theme(mode) }
                        }
                    }
                    else -> {
                        if (encoding) {
                            InputEncoding.entries.forEach { mode ->
                                ChoiceRow(encodingLabel(mode), values.encoding == mode) {
                                    selection = null
                                    save("默认发送格式 · ${encodingLabel(mode)}") { preferences.input(mode, values.ending) }
                                }
                            }
                        } else {
                            LineEnding.entries.forEach { mode ->
                                ChoiceRow(endingLabel(mode), values.ending == mode) {
                                    selection = null
                                    save("默认换行符 · ${endingLabel(mode)}") { preferences.input(values.encoding, mode) }
                                }
                            }
                        }
                    }
                }
            },
        )
    }
    if (clearConfirm) {
        DlAlertDialog(
            title = "清除系统日志？",
            onDismiss = { clearConfirm = false },
            confirmLabel = "清除",
            danger = true,
            onConfirm = {
                clearConfirm = false
                scope.launch {
                    logger.user("日志", "确认清除系统日志", mapOf("files" to stats.files.toString(), "bytes" to stats.bytes.toString()))
                    val result = runCatching { logger.clearLogs() }
                    logger.user(
                        "日志",
                        if (result.isSuccess) "系统日志已清除" else "清除失败",
                        mapOf("files" to stats.files.toString(), "bytes" to stats.bytes.toString()),
                    )
                    logger.flush()
                    snackbar.showSnackbar(if (result.isSuccess) "系统日志已清除" else "清除失败：${result.exceptionOrNull()?.message ?: "未知错误"}")
                }
            },
            dismissLabel = "取消",
            text = {
                Text(
                    "将删除 ${stats.files} 个分片，共 ${formatBytes(stats.bytes)}。日志用于排查问题，清除后无法恢复。",
                    style = DlType.BodySecondary,
                )
                DlNotice("指令集、运行记录、连接配置和设置不受影响；清除后会记录一条新的日志清理记录。", tone = DlTone.Warning)
            },
        )
    }
}

@Composable
private fun ChoiceRow(label: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(selectedColor = DlColor.Accent, unselectedColor = DlColor.TextTertiary),
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(label, style = DlType.Body)
    }
}

private fun encodingLabel(value: InputEncoding) = when (value) {
    InputEncoding.HEX -> "HEX · 十六进制"
    InputEncoding.ASCII -> "ASCII · 文本"
    InputEncoding.UTF8 -> "UTF-8 · 文本"
}

private fun endingLabel(value: LineEnding) = when (value) {
    LineEnding.NONE -> "无换行"
    LineEnding.LF -> "LF · \\n"
    LineEnding.CR -> "CR · \\r"
    LineEnding.CRLF -> "CRLF · \\r\\n"
}
