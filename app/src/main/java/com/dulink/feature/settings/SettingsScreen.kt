package com.dulink.feature.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.ui.unit.sp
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
import com.dulink.core.storage.AppStorage
import com.dulink.designsystem.*
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(preferences: DebugPreferences, logger: SystemLogger, onCommands: () -> Unit) {
    val values by preferences.values.collectAsStateWithLifecycle(InputPreferences())
    val theme by preferences.theme.collectAsStateWithLifecycle(ThemeMode.SYSTEM)
    val stats by logger.stats.collectAsStateWithLifecycle()
    val loggingFailure by logger.failure.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var selection by rememberSaveable { mutableStateOf<String?>(null) }
    var clearConfirm by rememberSaveable { mutableStateOf(false) }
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
                DlSectionLabel("诊断与日志", trailing = "总量上限 100 MiB")
                loggingFailure?.let { DlNotice(it, tone = DlTone.Danger) }
                DlCard {
                    DlRow(
                        "系统日志",
                        subtitle = if (stats.isEmpty) "暂无日志"
                        else "${stats.files} 个日志文件 · ${stats.sizeText} · UTF-8 TXT",
                    )
                    DlDivider(startPadding = 14.dp)
                    DlRow(
                        "清除日志缓存",
                        subtitle = "不影响指令集和运行记录",
                        danger = !stats.isEmpty,
                        onClick = if (stats.isEmpty) null else { { clearConfirm = true; logger.user("日志", "打开清除确认") } },
                    )
                    DlDivider(startPadding = 14.dp)
                    DlRow(
                        "应用存储目录",
                        subtitle = "点此复制路径",
                        value = "复制",
                        onClick = {
                            val path = AppStorage.displayPath(context)
                            context.getSystemService(ClipboardManager::class.java)
                                .setPrimaryClip(ClipData.newPlainText("DuLink 存储目录", path))
                            scope.launch { snackbar.showSnackbar("路径已复制：$path") }
                        },
                    )
                    SelectionContainer {
                        Text(
                            AppStorage.displayPath(context),
                            style = DlType.MonoMicro.copy(lineHeight = 15.sp),
                            modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                        )
                    }
                }
                Text(
                    "日志每片最多 2 MiB，总量 100 MiB，超限删除最旧文件。OTA 只记录阶段和总用时；固件保存在 bin 目录。",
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
                        DlNotice("系统配对不等于调试通道；OTA 完成后需重启核对版本。", modifier = Modifier.padding(top = 4.dp))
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
                    "将删除 ${stats.files} 个文件，共 ${formatBytes(stats.bytes)}。清除后无法恢复。",
                    style = DlType.BodySecondary,
                )
                DlNotice("不影响指令集、运行记录和设置。", tone = DlTone.Warning)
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
