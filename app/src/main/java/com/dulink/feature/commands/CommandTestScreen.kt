package com.dulink.feature.commands

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items as listItems
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dulink.app.DuLinkApplication
import com.dulink.core.commands.Command
import com.dulink.core.commands.CommandSet
import com.dulink.core.model.*
import com.dulink.designsystem.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * SPP/BLE 测试模式：上方小聊天窗，下方按备注排列的指令键，点击即发送。
 * 发送仍走统一 SendArbiter；序列运行期间锁定，不绕过原有互斥规则。
 */
@Composable
fun CommandTestScreen(
    model: CommandsViewModel,
    transport: TransportType,
    setId: String,
    onBack: () -> Unit,
    onSwitchSet: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as DuLinkApplication
    val scope = rememberCoroutineScope()
    val audit = LocalInteractionAudit.current
    val snackbar = remember { SnackbarHostState() }
    val sets by model.sets.collectAsStateWithLifecycle()
    val connection by model.connection.collectAsStateWithLifecycle()
    val logs by model.logs.collectAsStateWithLifecycle()
    val runner by model.runner.collectAsStateWithLifecycle()
    val feedback by model.feedback.collectAsStateWithLifecycle()
    val set = sets.firstOrNull { it.id == setId }
    val link = if (transport == TransportType.BLE) connection.ble else connection.spp
    val ready = link is LinkState.Ready
    val sessionId = (link as? LinkState.Ready)?.sessionId
    val running = runner.phase == "RUNNING" || runner.phase == "PAUSED"
    val scopeLabel = if (transport == TransportType.BLE) "BLE" else "SPP"
    val scopeMatches = set == null || set.transportScope == null || set.transportScope == scopeLabel
    var clearedThrough by rememberSaveable { mutableStateOf(0L) }
    var looping by remember { mutableStateOf(false) }
    var intervalMs by rememberSaveable { mutableStateOf(300L) }
    var intervalMenu by remember { mutableStateOf(false) }
    var customInterval by remember { mutableStateOf("") }
    var showCustomInterval by remember { mutableStateOf(false) }
    var loopIndex by remember { mutableStateOf(-1) }
    var loopRound by remember { mutableStateOf(0) }
    var showLoopConfirm by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val gridState = rememberLazyListState()

    val events = remember(logs, transport, sessionId, clearedThrough) {
        logs.events.filter { event ->
            event.transport == transport && event.session == sessionId && event.sequence > clearedThrough &&
                event.kind in setOf("TX", "RX_BLOCK", "NOTIFICATION", "INDICATION", "READ", "DESCRIPTOR_READ", "ERROR")
        }
    }
    val canSend = ready && scopeMatches && !running
    val canLoop by rememberUpdatedState(canSend)
    val currentInterval by rememberUpdatedState(intervalMs)

    LaunchedEffect(events.lastOrNull()?.sequence) {
        if (events.isNotEmpty()) listState.scrollToItem(events.lastIndex)
    }
    // 循环发送时让指令键位跟随当前项，用户不用自己上下找现在发到哪条。
    LaunchedEffect(looping, loopIndex) {
        if (looping && loopIndex >= 0) gridState.scrollToItem(loopIndex / 2)
    }
    LaunchedEffect(feedback) {
        val text = feedback
        if (text.isNotBlank() && listOf("失败", "超时", "绑定", "请先", "不支持", "状态码", "错误", "失效", "已断开").any { text.contains(it) }) {
            snackbar.showSnackbar(text)
        }
    }
    // 循环发送：按指令集顺序逐条发送，等本次发送完成后再等一个间隔；离开页面或关掉开关即停止。
    LaunchedEffect(looping, setId) {
        if (!looping) { loopIndex = -1; return@LaunchedEffect }
        val target = set ?: return@LaunchedEffect
        try {
            loopRound = 0
            while (isActive) {
                loopRound++
                for (index in target.commands.indices) {
                    if (!isActive) break
                    loopIndex = index
                    if (!canLoop) { looping = false; break }
                    model.send(target, target.commands[index]).join()
                    delay(currentInterval)
                }
                if (!looping) break
            }
        } finally {
            loopIndex = -1
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val currentSet = set ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        val text = buildTestChatText(currentSet, transport, link, events)
        scope.launch {
            val result = runCatching {
                writeText(context, uri, text)
            }
            result.onSuccess {
                app.systemLogger.user(
                    "测试模式",
                    "导出聊天记录",
                    mapOf("set" to currentSet.name, "transport" to transport.name, "events" to events.size.toString()),
                )
                snackbar.showSnackbar("聊天记录已导出（${events.size} 条）")
            }.onFailure {
                snackbar.showSnackbar("导出失败：${it.message ?: "无法写入文件"}")
            }
        }
    }

    fun send(command: Command) {
        if (!ready) {
            scope.launch { snackbar.showSnackbar("$scopeLabel 通道未连接，请先在工作页连接设备") }
            return
        }
        if (!scopeMatches) {
            scope.launch { snackbar.showSnackbar("该指令集仅适用于 ${set?.transportScope}") }
            return
        }
        if (running) {
            scope.launch { snackbar.showSnackbar("序列运行中，测试发送已锁定") }
            return
        }
        model.send(set!!, command)
    }

    if (set == null) {
        Column(Modifier.fillMaxSize().background(DlColor.Page)) {
            DlTopBar("测试模式", onBack = onBack)
            DlEmptyState(TerminalGlyph, "指令集不存在", body = "可能已被删除，返回重新选择")
        }
        return
    }

    // 循环会连续执行全部指令；命中动作类指令时先让用户确认，避免误触恢复出厂或关机。
    val riskyCommands = set.commands.map { it.label }.filter { label ->
        listOf("恢复出厂", "关机", "复位", "擦除", "清除").any { label.contains(it) }
    }

    Box(Modifier.fillMaxSize().background(DlColor.Page)) {
        Column(Modifier.fillMaxSize()) {
            DlTopBar(
                title = set.name,
                onBack = onBack,
                subtitle = "测试模式 · $scopeLabel · ${set.commands.size} 条",
                actions = {
                    DlIconButton(
                        DownloadGlyph,
                        "导出聊天记录",
                        { exportLauncher.launch(defaultChatFileName(set.name)) },
                        enabled = events.isNotEmpty(),
                        iconSize = 20.dp,
                    )
                    DlIconButton(SwapGlyph, "切换指令集", onSwitchSet, iconSize = 20.dp)
                },
            )
            TestChannelBar(
                transport = transport,
                link = link,
            )
            if (!scopeMatches) {
                DlNotice("该指令集仅用于 ${set.transportScope}，当前是 $scopeLabel。", tone = DlTone.Warning, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
            Row(
                Modifier.fillMaxWidth().background(DlColor.Card).padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("设备回复", style = DlType.RowTitle)
                Spacer(Modifier.width(6.dp))
                DlTag("${events.size} 条")
                Spacer(Modifier.weight(1f))
                if (events.isNotEmpty()) {
                    SmallAction(CloseGlyph, "清空") {
                        clearedThrough = logs.events.lastOrNull()?.sequence ?: clearedThrough
                    }
                    Spacer(Modifier.width(6.dp))
                    SmallAction(DownloadGlyph, "导出") {
                        exportLauncher.launch(defaultChatFileName(set.name))
                    }
                }
            }
            Box(Modifier.weight(0.42f).fillMaxWidth().background(DlColor.CardMuted)) {
                if (events.isEmpty()) {
                    Text(
                        "暂无收发数据；点击下方指令即可发送",
                        style = DlType.Caption,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    listItems(events, key = { it.sequence }) { event -> TestChatRow(event, set) }                }
            }
            DlDivider()
            Column(Modifier.weight(0.58f).fillMaxWidth().background(DlColor.Card)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("指令", style = DlType.RowTitle)
                    Spacer(Modifier.width(6.dp))
                    DlTag("${set.commands.size} 条")
                    Spacer(Modifier.weight(1f))
                    Text(
                        when {
                            !ready -> "通道未连接"
                            running -> "序列运行中"
                            !scopeMatches -> "传输范围不符"
                            else -> "点击即发送"
                        },
                        style = DlType.Caption,
                    )
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DlButton(
                        if (looping) "停止循环" else "循环发送",
                        onClick = {
                            if (looping) looping = false
                            else if (riskyCommands.isEmpty()) looping = true
                            else showLoopConfirm = true
                        },
                        style = if (looping) DlButtonStyle.Danger else DlButtonStyle.Tonal,
                        leading = if (looping) PauseGlyph else PlayGlyph,
                        dense = true,
                        height = 32.dp,
                        enabled = looping || canSend,
                    )
                    Spacer(Modifier.width(8.dp))
                    Box {
                        Row(
                            Modifier.heightIn(min = 32.dp).clip(RoundedCornerShape(8.dp)).background(DlColor.Inset)
                                .clickable(enabled = !looping, role = Role.Button) { audit("发送间隔", "打开菜单"); intervalMenu = true }
                                .padding(horizontal = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "间隔 ${intervalMs}ms",
                                style = DlType.Caption.copy(color = if (looping) DlColor.TextDisabled else DlColor.TextSecondary),
                                maxLines = 1,
                            )
                            Spacer(Modifier.width(2.dp))
                            DlChevron(false, tint = DlColor.TextTertiary)
                        }
                        DropdownMenu(intervalMenu, { intervalMenu = false }) {
                            listOf(100L, 200L, 300L, 500L, 1000L).forEach { value ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            "$value ms",
                                            style = DlType.Body.copy(color = if (value == intervalMs) DlColor.Accent else DlColor.TextPrimary),
                                        )
                                    },
                                    onClick = { audit("发送间隔", "${value}ms"); intervalMs = value; intervalMenu = false },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("自定义…", style = DlType.Body) },
                                onClick = {
                                    audit("发送间隔", "自定义")
                                    intervalMenu = false
                                    customInterval = intervalMs.toString()
                                    showCustomInterval = true
                                },
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    if (looping) {
                        Text(
                            "${(loopIndex + 1).coerceAtLeast(1)}/${set.commands.size} · 第 $loopRound 轮",
                            style = DlType.MonoMicro,
                            maxLines = 1,
                        )
                    }
                }
                // 两列一行的等高键位：IntrinsicSize.Min 让同一排卡片取最大内容高度，
                // 长备注完整显示且左右对齐，不再出现一高一矮的参差。
                val rows = set.commands.chunked(2)
                LazyColumn(
                    state = gridState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(rows.size, key = { index -> rows[index].joinToString("-") { it.id } }) { rowIndex ->
                        Row(
                            Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            rows[rowIndex].forEach { command ->
                                CommandKey(
                                    label = command.label,
                                    enabled = canSend && !looping,
                                    active = looping && loopIndex == set.commands.indexOf(command),
                                    onClick = { send(command) },
                                    modifier = Modifier.weight(1f).fillMaxHeight(),
                                )
                            }
                        }
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp).padding(bottom = 12.dp)) { data ->
            DlSnackbar(data.visuals.message, onDismiss = { data.dismiss() })
        }
    }

    if (showLoopConfirm) {
        DlAlertDialog(
            title = "循环发送全部指令？",
            onDismiss = { showLoopConfirm = false },
            confirmLabel = "开始",
            onConfirm = { showLoopConfirm = false; looping = true },
            dismissLabel = "取消",
            text = {
                Text(
                    "将按列表顺序连续发送「${set.name}」的全部 ${set.commands.size} 条指令，间隔 ${intervalMs} ms，直到点「停止循环」。",
                    style = DlType.BodySecondary,
                )
                DlNotice(
                    "其中包含动作类指令：${riskyCommands.joinToString("、")}；执行后设备可能重启或断链。",
                    tone = DlTone.Warning,
                )
            },
        )
    }
    if (showCustomInterval) {
        val value = customInterval.toLongOrNull()
        DlAlertDialog(
            title = "发送间隔",
            onDismiss = { showCustomInterval = false },
            confirmLabel = "确定",
            confirmEnabled = value != null && value in 50..60_000,
            onConfirm = {
                value?.let { intervalMs = it }
                showCustomInterval = false
            },
            dismissLabel = "取消",
            text = {
                DlTextField(
                    value = customInterval,
                    onValueChange = { customInterval = it.filter(Char::isDigit).take(5) },
                    label = "毫秒",
                    supportingText = "50–60000 ms，默认 300 ms",
                    singleLine = true,
                )
            },
        )
    }
}

@Composable
private fun TestChannelBar(
    transport: TransportType,
    link: LinkState,
) {
    val ready = link is LinkState.Ready
    val scopeLabel = if (transport == TransportType.BLE) "BLE" else "SPP"
    Row(
        Modifier.fillMaxWidth().background(DlColor.Card).padding(horizontal = 16.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DlTag(scopeLabel, tone = DlTone.Accent)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                when (link) {
                    is LinkState.Ready -> link.endpoint.displayName ?: link.endpoint.address
                    is LinkState.Connecting -> "正在连接…"
                    is LinkState.Failed -> "连接失败"
                    else -> "$scopeLabel 通道"
                },
                style = DlType.Body.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (ready) "会话 ${(link as LinkState.Ready).sessionId}" else "请先连接设备",
                style = DlType.Caption,
            )
        }
        when {
            !ready -> DlStatusChip("未连接", tone = DlTone.Neutral)
            else -> DlStatusChip("可发送", tone = DlTone.Success)
        }
    }
    DlDivider()
}

@Composable
private fun CommandKey(label: String, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, active: Boolean = false) {
    val audit = LocalInteractionAudit.current
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier.fillMaxWidth().heightIn(min = 52.dp).clip(shape)
            .background(if (active) DlColor.AccentSubtle else DlColor.Card)
            .border(1.dp, if (active) DlColor.Accent else DlColor.Divider, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = auditedAction(audit, label, "点击", onClick))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            label,
            style = DlType.Body.copy(
                fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                color = when {
                    active -> DlColor.Accent
                    enabled -> DlColor.TextPrimary
                    else -> DlColor.TextSecondary
                },
            ),
        )
    }
}

/** 列表头部的紧凑动作按钮，保证至少 32dp 触控高度。 */
@Composable
private fun SmallAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    val audit = LocalInteractionAudit.current
    Row(
        Modifier.heightIn(min = 32.dp).clip(RoundedCornerShape(8.dp)).background(DlColor.Inset)
            .clickable(role = Role.Button, onClick = auditedAction(audit, label, block = onClick))
            .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(13.dp), tint = DlColor.TextSecondary)
        Spacer(Modifier.width(4.dp))
        Text(
            label,
            style = DlType.Caption.copy(color = DlColor.TextSecondary, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium),
            maxLines = 1,
        )
    }
}

@Composable
private fun TestChatRow(event: DebugEvent, set: CommandSet) {
    val tx = event.kind == "TX"
    val tone = when (event.kind) {
        "TX" -> DlTone.Accent
        "ERROR" -> DlTone.Danger
        "NOTIFICATION", "INDICATION" -> DlTone.Success
        else -> DlTone.Neutral
    }
    val direction = when (event.kind) {
        "TX" -> "发送"
        "RX_BLOCK" -> "接收"
        "NOTIFICATION" -> "通知"
        "INDICATION" -> "指示"
        "READ" -> "读取"
        "DESCRIPTOR_READ" -> "描述符"
        "ERROR" -> "错误"
        else -> event.kind.take(4)
    }
    val label = if (tx) {
        val bytes = event.bytes
        set.commands.firstOrNull { command ->
            bytes != null && runCatching { command.bytes().contentEquals(bytes) }.getOrDefault(false)
        }?.label
    } else null
    Row(Modifier.fillMaxWidth().padding(vertical = 1.dp), verticalAlignment = Alignment.Top) {
        DlTag(direction, tone = tone)
        Spacer(Modifier.width(5.dp))
        Text(
            SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT).format(Date(event.wallTimeMs)),
            style = DlType.MonoMicro,
            modifier = Modifier.padding(top = 2.dp),
        )
        Spacer(Modifier.width(5.dp))
        Column(Modifier.weight(1f)) {
            Text(
                event.bytes?.hex()?.ifEmpty { event.message } ?: event.message,
                style = DlType.MonoSmall.copy(color = if (event.kind == "ERROR") DlColor.Error else DlColor.TextPrimary),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (label != null) Text("[$label]", style = DlType.Micro)
        }
    }
}

private fun defaultChatFileName(setName: String): String {
    val safe = setName.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_").take(40).ifBlank { "test" }
    val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
    return "dulink-test-$safe-$stamp.txt"
}

private fun buildTestChatText(
    set: CommandSet,
    transport: TransportType,
    link: LinkState,
    events: List<DebugEvent>,
): String {
    val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT)
    val endpoint = (link as? LinkState.Ready)?.endpoint
    val session = (link as? LinkState.Ready)?.sessionId
    return buildString {
        appendLine("DuLink 测试模式记录")
        appendLine("指令集：${set.name}")
        appendLine("通道：${if (transport == TransportType.BLE) "BLE" else "SPP"}" +
            endpoint?.let { " · ${it.displayName ?: it.address} · ${it.address}" }.orEmpty() +
            session?.let { " · 会话 $it" }.orEmpty())
        appendLine("导出时间：${time.format(Date())}")
        appendLine("记录数：${events.size}")
        appendLine("=".repeat(64))
        events.forEach { event ->
            val direction = when (event.kind) {
                "TX" -> "发送"
                "RX_BLOCK" -> "接收"
                "NOTIFICATION" -> "通知"
                "INDICATION" -> "指示"
                "READ" -> "读取"
                "ERROR" -> "错误"
                else -> event.kind
            }
            val label = if (event.kind == "TX") {
                event.bytes?.let { bytes ->
                    set.commands.firstOrNull { command -> runCatching { command.bytes().contentEquals(bytes) }.getOrDefault(false) }?.label
                }
            } else null
            append(time.format(Date(event.wallTimeMs))).append("  ").append(direction)
            label?.let { append("  [").append(it).append(']') }
            appendLine()
            event.bytes?.let { bytes ->
                appendLine("  HEX: " + bytes.hex())
                appendLine("  ASCII: " + asciiPreview(bytes, 512))
            }
            if (event.message.isNotBlank()) appendLine("  MSG: " + event.message.replace("\n", "\\n"))
        }
        appendLine("=".repeat(64))
        appendLine("共 ${events.size} 条记录")
    }
}

private fun asciiPreview(bytes: ByteArray, limit: Int): String {
    val text = bytes.take(limit).joinToString("") { byte ->
        val value = byte.toInt() and 0xff
        if (value in 32..126) value.toChar().toString() else "."
    }
    return text + if (bytes.size > limit) "…" else ""
}

private fun writeText(context: Context, uri: Uri, text: String) {
    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
        ?: error("无法写入所选文件")
}
