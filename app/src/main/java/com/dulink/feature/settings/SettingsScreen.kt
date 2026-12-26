package com.dulink.feature.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.background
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dulink.BuildConfig
import com.dulink.R
import com.dulink.core.data.DebugPreferences
import com.dulink.core.data.ThemeMode
import com.dulink.core.logging.SystemLogger
import com.dulink.core.logging.formatBytes
import com.dulink.core.storage.AppStorage
import com.dulink.designsystem.*
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun SettingsScreen(preferences: DebugPreferences, logger: SystemLogger, onCommands: () -> Unit) {
    val theme by preferences.theme.collectAsStateWithLifecycle(ThemeMode.SYSTEM)
    val stats by logger.stats.collectAsStateWithLifecycle()
    val loggingFailure by logger.failure.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var selection by rememberSaveable { mutableStateOf<String?>(null) }
    var clearConfirm by rememberSaveable { mutableStateOf(false) }
    var exporting by rememberSaveable { mutableStateOf(false) }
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
    Box(Modifier.fillMaxSize().background(DlColor.Page)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Spacer(Modifier.height(4.dp))
            DlLargeTitle("设置")

            Column(Modifier.padding(horizontal = 16.dp)) {
                DlSectionLabel("指令与权限", Modifier.padding(top = 8.dp))
                DlCard {
                    SettingsRow("产测序列", leadingIcon = ListGlyph, tile = DlTiles.Indigo, onClick = onCommands)
                    DlDivider(startPadding = 60.dp)
                    SettingsRow("系统蓝牙", leadingIcon = BluetoothLineGlyph, tile = DlTiles.Blue) {
                        logger.user("设置", "打开系统蓝牙设置")
                        open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                    }
                    DlDivider(startPadding = 60.dp)
                    SettingsRow("应用权限", leadingIcon = LockGlyph, tile = DlTiles.Orange) {
                        logger.user("设置", "打开应用权限设置")
                        open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()))
                    }
                }

                DlSectionLabel("日志与存储")
                loggingFailure?.let { DlNotice(it, Modifier.padding(bottom = 8.dp), tone = DlTone.Danger) }
                DlCard {
                    SettingsRow(
                        "系统日志",
                        subtitle = if (stats.isEmpty) "暂无日志" else "${stats.files} 个日志文件 · ${stats.sizeText} · UTF-8 TXT",
                        leadingIcon = DocumentGlyph,
                        tile = DlTiles.Gray,
                    )
                    DlDivider(startPadding = 60.dp)
                    SettingsRow(
                        "应用存储目录",
                        subtitle = "点按复制路径",
                        value = "复制",
                        leadingIcon = FolderGlyph,
                        tile = DlTiles.Gray,
                        showChevron = true,
                    ) {
                        val path = AppStorage.displayPath(context)
                        context.getSystemService(ClipboardManager::class.java)
                            .setPrimaryClip(ClipData.newPlainText("DuLink 存储目录", path))
                        scope.launch { snackbar.showSnackbar("路径已复制：$path") }
                    }
                    SelectionContainer {
                        Text(
                            AppStorage.displayPath(context),
                            style = DlType.MonoMicro,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                        )
                    }
                    DlDivider(startPadding = 60.dp)
                    SettingsRow(
                        "导出日志",
                        subtitle = when {
                            exporting -> "正在合并日志文件…"
                            stats.isEmpty -> "暂无日志"
                            else -> "合并为单个 TXT，通过系统分享发送"
                        },
                        leadingIcon = UploadGlyph,
                        tile = DlTiles.Indigo,
                        onClick = if (stats.isEmpty || exporting) null else {
                            {
                                exporting = true
                                val files = stats.files
                                val bytes = stats.bytes
                                scope.launch {
                                    logger.user("日志", "导出系统日志", mapOf("files" to files.toString(), "bytes" to bytes.toString()))
                                    val result = runCatching {
                                        val dir = File(AppStorage.root(context), "log-export")
                                        val (file, exported) = logger.exportTextToFile(dir, "dulink-logs")
                                        // 只保留本次导出的文件，避免旧导出长期占空间。
                                        dir.listFiles()?.forEach { old -> if (old.name != file.name) runCatching { old.delete() } }
                                        file to exported
                                    }
                                    exporting = false
                                    result.onSuccess { (file, exported) ->
                                        logger.user(
                                            "日志",
                                            "系统日志已导出",
                                            mapOf("file" to file.name, "bytes" to exported.toString(), "fileBytes" to file.length().toString()),
                                        )
                                        logger.flush()
                                        val shared = runCatching {
                                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                            val send = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_STREAM, uri)
                                                putExtra(Intent.EXTRA_SUBJECT, "DuLink 系统日志")
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                clipData = ClipData.newUri(context.contentResolver, file.name, uri)
                                            }
                                            context.startActivity(Intent.createChooser(send, "分享系统日志"))
                                        }
                                        if (shared.isFailure) {
                                            logger.error("日志", "打开分享面板失败：${shared.exceptionOrNull()?.message ?: "未知原因"}")
                                            snackbar.showSnackbar("已导出到 ${file.absolutePath}，但无法打开分享面板")
                                        }
                                    }.onFailure { error ->
                                        logger.error("日志", "导出系统日志失败：${error.message ?: error.javaClass.simpleName}")
                                        snackbar.showSnackbar("导出失败：${error.message ?: "未知错误"}")
                                    }
                                }
                            }
                        },
                    )
                    DlDivider(startPadding = 60.dp)
                    SettingsRow(
                        "清除日志缓存",
                        subtitle = "不影响指令集和运行记录",
                        leadingIcon = ClearGlyph,
                        tile = DlTiles.Red,
                        danger = !stats.isEmpty,
                        onClick = if (stats.isEmpty) null else {
                            { clearConfirm = true; logger.user("日志", "打开清除确认") }
                        },
                    )
                }

                DlSectionLabel("外观")
                DlCard {
                    SettingsRow(
                        "主题",
                        value = theme.label,
                        leadingIcon = MoonGlyph,
                        tile = DlTiles.Gray,
                        onClick = { selection = "theme" },
                    )
                }

                DlSectionLabel("关于")
                DlCard {
                    SettingsRow("关于 DuLink", leadingIcon = InfoGlyph, tile = DlTiles.Blue) { selection = "about" }
                    DlDivider(startPadding = 60.dp)
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DlIconTile(InfoGlyph, DlTiles.Gray, size = 29.dp, corner = 7.5.dp, iconSize = 17.dp)
                        Spacer(Modifier.width(12.dp))
                        Text("版本", style = DlType.RowTitle, modifier = Modifier.weight(1f))
                        Text(BuildConfig.VERSION_NAME, style = DlType.RowMeta.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace))
                    }
                }
                Spacer(Modifier.height(128.dp))
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp))

        selection?.let { key ->
            val title = when (key) {
                "theme" -> "主题"
                else -> "关于 DuLink"
            }
            DlAlertDialog(
                title = title,
                onDismiss = { selection = null },
                confirmLabel = "关闭",
                onConfirm = { selection = null },
                dismissLabel = null,
                text = {
                    when (key) {
                        "about" -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("DuLink", style = DlType.RowTitle.copy(fontWeight = FontWeight.SemiBold))
                                Spacer(Modifier.width(8.dp))
                                DlTag("v${BuildConfig.VERSION_NAME}", tone = DlTone.Neutral)
                            }
                            Text(stringResource(R.string.about_body), style = DlType.BodySecondary, modifier = Modifier.padding(top = 8.dp))
                        }
                        "theme" -> ThemeMode.entries.forEach { mode ->
                            ChoiceRow(mode.label, theme == mode) {
                                selection = null
                                save("主题 · ${mode.label}") { preferences.theme(mode) }
                            }
                        }
                    }
                },
            )
        }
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
                Spacer(Modifier.height(8.dp))
                DlNotice("不影响指令集、运行记录和设置。", tone = DlTone.Warning)
            },
        )
    }
}

@Composable
private fun SettingsRow(
    title: String,
    leadingIcon: androidx.compose.ui.graphics.vector.ImageVector,
    tile: androidx.compose.ui.graphics.Brush,
    subtitle: String? = null,
    value: String? = null,
    danger: Boolean = false,
    showChevron: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    DlRow(
        title = title,
        subtitle = subtitle,
        value = value,
        onClick = onClick,
        showChevron = showChevron && (onClick != null || value != null),
        danger = danger,
        minHeight = 50.dp,
        leading = { DlIconTile(leadingIcon, tile, size = 29.dp, corner = 7.5.dp, iconSize = 17.dp) },
    )
}

@Composable
private fun ChoiceRow(label: String, selected: Boolean, onSelect: () -> Unit) {
    val audit = LocalInteractionAudit.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = auditedAction(audit, label, "选择选项", onSelect))
            .heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(selectedColor = DlColor.Accent, unselectedColor = DlColor.TextSecondary),
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(label, style = DlType.Body)
    }
}
