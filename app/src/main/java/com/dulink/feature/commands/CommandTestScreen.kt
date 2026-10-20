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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dulink.app.DuLinkApplication
import com.dulink.core.commands.Command
import com.dulink.core.commands.CommandSet
import com.dulink.core.model.*
import com.dulink.core.transport.ChannelBinding
import com.dulink.designsystem.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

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
    val snackbar = remember { SnackbarHostState() }
    val sets by model.sets.collectAsStateWithLifecycle()
    val connection by model.connection.collectAsStateWithLifecycle()
    val gatt by model.gatt.collectAsStateWithLifecycle()
    val logs by model.logs.collectAsStateWithLifecycle()
    val binding by model.binding.collectAsStateWithLifecycle()
    val runner by model.runner.collectAsStateWithLifecycle()
    val feedback by model.feedback.collectAsStateWithLifecycle()
    val set = sets.firstOrNull { it.id == setId }
    val link = if (transport == TransportType.BLE) connection.ble else connection.spp
    val ready = link is LinkState.Ready
    val sessionId = (link as? LinkState.Ready)?.sessionId
    val bindingValid = binding != null && binding?.type == transport && binding?.sessionId == sessionId
    val running = runner.phase == "RUNNING" || runner.phase == "PAUSED"
    val scopeLabel = if (transport == TransportType.BLE) "BLE" else "SPP"
    val scopeMatches = set == null || set.transportScope == null || set.transportScope == scopeLabel
    var showBind by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    val events = remember(logs, transport, sessionId) {
        logs.events.filter { event ->
            event.transport == transport && event.session == sessionId &&
                event.kind in setOf("TX", "RX_BLOCK", "NOTIFICATION", "INDICATION", "READ", "DESCRIPTOR_READ", "ERROR")
        }
    }
    val canSend = ready && bindingValid && scopeMatches && !running

    LaunchedEffect(sessionId, transport, binding) {
        if (transport == TransportType.CLASSIC_SPP && sessionId != null && !bindingValid) {
            model.bind(TransportType.CLASSIC_SPP, null, null, false)
        }
    }
    LaunchedEffect(events.lastOrNull()?.sequence) {
        if (events.isNotEmpty()) listState.scrollToItem(events.lastIndex)
    }
    LaunchedEffect(feedback) {
        val text = feedback
        if (text.isNotBlank() && listOf("失败", "超时", "绑定", "请先", "不支持", "状态码", "错误", "失效", "已断开").any { text.contains(it) }) {
            snackbar.showSnackbar(text)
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
        if (!bindingValid) {
            showBind = true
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
        scope.launch { snackbar.showSnackbar("发送：${command.label}", duration = SnackbarDuration.Short) }
    }

    if (set == null) {
        Column(Modifier.fillMaxSize().background(DlColor.Page)) {
            DlTopBar("测试模式", onBack = onBack)
            DlEmptyState(TerminalGlyph, "指令集不存在", body = "可能已被删除，返回重新选择")
        }
        return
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
                bindingValid = bindingValid,
                onBind = {
                    if (transport == TransportType.BLE) showBind = true
                    else model.bind(TransportType.CLASSIC_SPP, null, null, false)
                },
            )
            if (!scopeMatches) {
                DlNotice("该指令集仅适用于 ${set.transportScope}，当前是 $scopeLabel 通道。", tone = DlTone.Warning, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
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
                    Text(
                        "导出",
                        style = DlType.Caption.copy(color = DlColor.Accent, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium),
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable {
                            exportLauncher.launch(defaultChatFileName(set.name))
                        }.padding(horizontal = 6.dp, vertical = 4.dp),
                    )
                }
            }
            Box(Modifier.weight(0.30f).fillMaxWidth().background(DlColor.CardMuted)) {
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
            Column(Modifier.weight(0.70f).fillMaxWidth().background(DlColor.Card)) {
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
                            !bindingValid -> "请先绑定通道"
                            running -> "序列运行中"
                            !scopeMatches -> "传输范围不符"
                            else -> "点击即发送"
                        },
                        style = DlType.Caption,
                    )
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    gridItems(set.commands, key = { it.id }) { command ->
                        CommandKey(
                            label = command.label,
                            enabled = canSend,
                            onClick = { send(command) },
                        )
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp))
    }

    if (showBind) {
        BindBleSheet(
            model = model,
            gatt = gatt,
            binding = binding,
            onDismiss = { showBind = false },
        )
    }
}

@Composable
private fun TestChannelBar(
    transport: TransportType,
    link: LinkState,
    bindingValid: Boolean,
    onBind: () -> Unit,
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
                style = DlType.RowTitle.copy(fontSize = 14.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                when {
                    !ready -> "请先连接设备"
                    bindingValid -> "会话 ${(link as LinkState.Ready).sessionId} · 已绑定"
                    else -> "会话 ${(link as LinkState.Ready).sessionId} · 未绑定"
                },
                style = DlType.Caption,
            )
        }
        when {
            !ready -> DlStatusChip("未连接", tone = DlTone.Neutral)
            bindingValid -> DlStatusChip("可发送", tone = DlTone.Success)
            else -> DlButton("绑定", onClick = onBind, style = DlButtonStyle.Tonal, dense = true, height = 32.dp)
        }
    }
    DlDivider()
}

@Composable
private fun CommandKey(label: String, enabled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(shape)
            .background(DlColor.Card)
            .border(1.dp, DlColor.Divider, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else 0.45f)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = DlType.RowTitle.copy(fontSize = 13.5.sp, lineHeight = 19.sp),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(4.dp))
        Icon(SendGlyph, null, Modifier.size(13.dp), tint = DlColor.TextTertiary)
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
        "TX" -> "TX"
        "RX_BLOCK" -> "RX"
        "NOTIFICATION" -> "NTF"
        "INDICATION" -> "IND"
        "READ" -> "READ"
        "ERROR" -> "ERR"
        else -> event.kind.take(5)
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
                style = DlType.MonoSmall.copy(color = if (event.kind == "ERROR") DlColor.Error else DlColor.TextPrimary, lineHeight = 15.sp),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (label != null) Text("[$label]", style = DlType.Micro)
        }
    }
}

@Composable
private fun BindBleSheet(
    model: CommandsViewModel,
    gatt: GattState,
    binding: ChannelBinding?,
    onDismiss: () -> Unit,
) {
    var write by remember { mutableStateOf(binding?.writePath) }
    var receive by remember { mutableStateOf(binding?.receivePath) }
    var noResponse by remember { mutableStateOf(binding?.noResponse ?: false) }
    val writable = gatt.services.flatMap { it.characteristics }.filter { it.properties and 12 != 0 }
    val receivers = gatt.subscriptions.keys.toList()
    DlSheet(onDismiss = onDismiss, title = "绑定 BLE 写入与接收端点") {
        Text("发送仍走统一 GATT 队列；序列运行期间测试发送会被锁定。", style = DlType.Caption)
        Text("写入端点", style = DlType.RowTitle, modifier = Modifier.padding(top = 4.dp))
        if (writable.isEmpty()) {
            DlNotice("当前会话没有可写特征值；请先在 GATT 工作页确认属性。", tone = DlTone.Warning)
        }
        writable.forEach { attribute ->
            BindChoiceRow(
                title = "${shortUuid(attribute.path.characteristic)} · 实例 ${attribute.path.instance}",
                detail = "服务 ${shortUuid(attribute.path.service)} · ${propertiesText(attribute.properties)}",
                selected = write == attribute.path,
                onClick = { write = attribute.path },
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                noResponse,
                { noResponse = it },
                colors = CheckboxDefaults.colors(checkedColor = DlColor.Accent, uncheckedColor = DlColor.TextTertiary),
            )
            Text("写无响应", style = DlType.Meta)
        }
        Text("接收端点（已订阅，必选）", style = DlType.RowTitle)
        if (receivers.isEmpty()) {
            DlNotice("当前会话没有已订阅的通知/指示端点。请先在 GATT 工作页订阅一个特征值。", tone = DlTone.Warning)
        }
        receivers.forEach { path ->
            BindChoiceRow(
                title = "${shortUuid(path.characteristic)} · 实例 ${path.instance}",
                detail = "服务 ${shortUuid(path.service)}",
                selected = receive == path,
                onClick = { receive = path },
            )
        }
        DlButton(
            "绑定当前会话",
            onClick = {
                model.bind(TransportType.BLE, write, receive, noResponse)
                onDismiss()
            },
            enabled = write != null && receive != null,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        )
    }
}

@Composable
private fun BindChoiceRow(title: String, detail: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp))
            .clickable(role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 46.dp).padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = DlType.MonoSmall.copy(color = DlColor.TextPrimary), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, style = DlType.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (selected) Icon(CheckGlyph, "已选择", Modifier.size(16.dp), tint = DlColor.Accent)
    }
}

private fun shortUuid(uuid: UUID): String = uuid.toString().take(8).uppercase()

private fun propertiesText(properties: Int): String = listOf(
    2 to "Read",
    4 to "Write NR",
    8 to "Write",
    16 to "Notify",
    32 to "Indicate",
).filter { properties and it.first != 0 }.joinToString(" · ") { it.second }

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
                "TX" -> "TX"
                "RX_BLOCK" -> "RX"
                "NOTIFICATION" -> "NTF"
                "INDICATION" -> "IND"
                "READ" -> "READ"
                "ERROR" -> "ERR"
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
