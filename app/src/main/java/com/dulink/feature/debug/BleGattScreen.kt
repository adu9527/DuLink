package com.dulink.feature.debug

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dulink.app.DuLinkApplication
import com.dulink.core.data.InputPreferences
import com.dulink.core.model.*
import com.dulink.designsystem.*
import kotlinx.coroutines.launch
import java.util.UUID
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BleGattScreen(model: DebugViewModel, ready: LinkState.Ready, onBack: () -> Unit, onSelect: () -> Unit, onCommands: () -> Unit, onTest: () -> Unit = {}) {
    val context = LocalContext.current
    val app = context.applicationContext as DuLinkApplication
    val preferences by app.preferences.values.collectAsStateWithLifecycle(InputPreferences())
    val gatt by model.gatt.collectAsStateWithLifecycle()
    val logs by model.logs.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val running by model.sequenceRunning.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var settings by remember { mutableStateOf(false) }
    var logHelp by rememberSaveable { mutableStateOf(false) }
    var logTab by rememberSaveable { mutableStateOf(false) }
    var allEvents by rememberSaveable { mutableStateOf(false) }
    var paused by remember { mutableStateOf(false) }
    var frozen by remember { mutableStateOf(LogWindow()) }
    var servicesOpen by remember(ready.sessionId) { mutableStateOf(setOf<String>()) }
    var descriptorsOpen by remember(ready.sessionId) { mutableStateOf(setOf<GattPath>()) }
    var target by remember(ready.sessionId) { mutableStateOf<GattPath?>(null) }
    var detail by remember { mutableStateOf<DebugEvent?>(null) }
    var input by rememberSaveable { mutableStateOf("") }
    var encoding by rememberSaveable { mutableStateOf(InputEncoding.HEX) }
    var ending by rememberSaveable { mutableStateOf(LineEnding.NONE) }
    LaunchedEffect(preferences) { encoding = preferences.encoding; ending = preferences.ending }
    LaunchedEffect(model) { model.notices.collect { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(it, duration = SnackbarDuration.Short) } }
    LaunchedEffect(gatt.services) { if (gatt.services.flatMap { it.characteristics }.none { it.path == target || target in it.descriptors }) target = null }
    fun copy(value: String) {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("DuLink", value))
    }
    fun saveFormat() { scope.launch { runCatching { app.preferences.input(encoding, ending) }.onFailure { snackbar.showSnackbar("格式保存失败，请重试") } } }
    val displayed = if (paused) frozen else logs
    val events = remember(displayed, ready.sessionId, allEvents) {
        displayed.events.filter {
            it.transport == TransportType.BLE && it.session == ready.sessionId && (allEvents || it.kind in listOf("READ", "DESCRIPTOR_READ", "TX", "NOTIFICATION", "INDICATION", "ERROR"))
        }
    }
    Box(Modifier.fillMaxSize().background(DlColor.Page)) {
        Column(Modifier.fillMaxSize()) {
            DlTopBar(
                title = "BLE GATT 调试",
                onBack = onBack,
                actions = { DlIconButton(SettingsGlyph, "BLE 设置", { settings = true }, iconSize = 20.dp) },
            )
            Column(Modifier.fillMaxWidth().background(DlColor.Card)
                .clickable(role = Role.Button, onClickLabel = "打开 BLE 设置") { settings = true }
                .padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(DlColor.AccentSubtle),
                        contentAlignment = Alignment.Center,
                    ) { Icon(BluetoothLineGlyph, null, Modifier.size(20.dp), tint = DlColor.Accent) }
                    Spacer(Modifier.width(11.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            ready.endpoint.displayName ?: "名称未获取",
                            style = DlType.RowTitle.copy(fontSize = 16.sp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(ready.endpoint.address, style = DlType.MonoMicro, maxLines = 1)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        DlStatusChip("已连接", tone = DlTone.Success)
                        Spacer(Modifier.height(4.dp))
                        Text("MTU ${gatt.mtu}", style = DlType.MonoMicro)
                    }
                }
            }
            DlTabRow(
                tabs = listOf("服务" + if (gatt.services.isEmpty()) "" else " ${gatt.services.size}", "日志"),
                selectedIndex = if (logTab) 1 else 0,
                onSelect = { logTab = it == 1 },
            )
            if (!logTab) {
                LazyColumn(Modifier.weight(1f).background(DlColor.Card), contentPadding = PaddingValues(bottom = 24.dp)) {
                    if (gatt.services.isEmpty()) {
                        item { DlEmptyState(BluetoothLineGlyph, "未发现 GATT 服务", body = "确认外设已开启服务，或重新连接") }
                    }
                    gatt.services.forEach { service ->
                        val id = "${service.uuid}:${service.instance}"
                        val open = id in servicesOpen
                        item(key = "service:$id") {
                            Row(
                                Modifier.fillMaxWidth().clickable(role = Role.Button) {
                                    servicesOpen = if (open) servicesOpen - id else servicesOpen + id
                                }.padding(start = 6.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                DlIconButton(
                                    icon = if (open) ChevronDownGlyph else ChevronRightGlyph,
                                    contentDescription = if (open) "折叠服务" else "展开服务",
                                    onClick = { servicesOpen = if (open) servicesOpen - id else servicesOpen + id },
                                    size = 36.dp,
                                    iconSize = 17.dp,
                                    tint = DlColor.TextTertiary,
                                )
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(compactUuid(service.uuid), style = DlType.Mono.copy(fontSize = 14.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium))
                                        if (isStandardUuid(service.uuid)) {
                                            Spacer(Modifier.width(6.dp))
                                            DlTag("标准", tone = DlTone.Neutral)
                                        }
                                    }
                                    Text("${service.characteristics.size} 个特征值 · 实例 ${service.instance}", style = DlType.Caption)
                                }
                                DlIconButton(CopyGlyph, "复制完整服务 UUID", { copy(service.uuid.toString()) }, size = 36.dp, iconSize = 17.dp, tint = DlColor.TextTertiary)
                            }
                            DlDivider()
                        }
                        if (open) {
                            service.characteristics.forEach { attribute ->
                                val path = attribute.path
                                val selected = target == path
                                item(key = "characteristic:$path") {
                                    Row(
                                        Modifier.fillMaxWidth().background(if (selected) DlColor.AccentSubtle else Color.Transparent)
                                            .clickable(role = Role.Button) { target = path }
                                            .padding(start = 20.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(
                                            Modifier.width(3.dp).height(34.dp)
                                                .clip(RoundedCornerShape(2.dp))
                                                .background(if (selected) DlColor.Accent else Color.Transparent),
                                        )
                                        Spacer(Modifier.width(13.dp))
                                        Column(Modifier.weight(1f)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text("特征值", style = DlType.Caption)
                                                Spacer(Modifier.width(6.dp))
                                                Text(compactUuid(path.characteristic), style = DlType.Mono.copy(fontSize = 13.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium))
                                            }
                                            Text("实例 ${path.instance}", style = DlType.MonoMicro)
                                            Spacer(Modifier.height(4.dp))
                                            PropertyBadges(attribute.properties)
                                            gatt.subscriptions[path]?.let { subscription ->
                                                Spacer(Modifier.height(3.dp))
                                                Text(
                                                    if (subscription == "INDICATION") "指示已订阅" else "通知已订阅",
                                                    style = DlType.Caption.copy(color = DlColor.Connected),
                                                )
                                            }
                                        }
                                        if (attribute.descriptors.isNotEmpty()) {
                                            DlIconButton(
                                                icon = ChevronDownGlyph,
                                                contentDescription = "描述符 ${attribute.descriptors.size} 项",
                                                onClick = { descriptorsOpen = if (path in descriptorsOpen) descriptorsOpen - path else descriptorsOpen + path },
                                                size = 36.dp,
                                                iconSize = 16.dp,
                                                tint = DlColor.TextTertiary,
                                            )
                                        }
                                        Icon(ChevronRightGlyph, "打开操作", Modifier.size(14.dp), tint = DlColor.TextTertiary)
                                    }
                                    DlDivider(startPadding = 36.dp)
                                }
                                if (path in descriptorsOpen) {
                                    items(attribute.descriptors, key = { "descriptor:$it" }) { descriptor ->
                                        Row(
                                            Modifier.fillMaxWidth()
                                                .clickable(role = Role.Button) { target = descriptor }
                                                .padding(start = 52.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Text("描述符", style = DlType.Caption)
                                                Text(compactUuid(descriptor.descriptor!!), style = DlType.MonoSmall.copy(color = DlColor.TextSecondary))
                                                Text("实例 ${path.instance} · 描述符 #${descriptor.descriptorIndex}", style = DlType.MonoMicro)
                                            }
                                            Icon(ChevronRightGlyph, null, Modifier.size(14.dp), tint = DlColor.TextTertiary)
                                        }
                                        DlDivider(startPadding = 52.dp)
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth().background(DlColor.Card).padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    DlFilterPill("系统事件", allEvents, { allEvents = !allEvents })
                    Spacer(Modifier.weight(1f))
                    DlIconButton(if (paused) PlayGlyph else PauseGlyph, if (paused) "继续显示" else "暂停显示", {
                        if (!paused) frozen = logs
                        paused = !paused
                    }, size = 36.dp, iconSize = 18.dp)
                    DlIconButton(CopyGlyph, "复制当前日志", { copy(events.joinToString("\n", transform = ::eventText)) }, size = 36.dp, iconSize = 18.dp)
                    DlIconButton(ClearGlyph, "清空日志", { model.clearLogs(); frozen = LogWindow() }, size = 36.dp, iconSize = 18.dp)
                }
                Text(
                    if (paused) "展示已暂停 · 接收继续" else "实时接收",
                    style = DlType.Caption,
                    modifier = Modifier.fillMaxWidth().background(DlColor.Card).padding(horizontal = 16.dp, vertical = 4.dp),
                )
                LazyColumn(Modifier.weight(1f).background(DlColor.Card), contentPadding = PaddingValues(bottom = 24.dp)) {
                    if (events.isEmpty()) item { DlEmptyState(TerminalGlyph, "暂无调试日志", body = "读取特征值或订阅通知后显示") }
                    items(events.asReversed(), key = { it.sequence }) { event ->
                        LogRow(event) { detail = event }
                        DlDivider(startPadding = 16.dp)
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp).padding(bottom = 8.dp)) { data ->
            DlSnackbar(data.visuals.message, onDismiss = { data.dismiss() })
        }
    }
    if (settings) {
        DlSheet(onDismiss = { settings = false }, title = "BLE 设置") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(ready.endpoint.displayName ?: "名称未获取", style = DlType.RowTitle)
                        Text(ready.endpoint.address, style = DlType.MonoSmall)
                    }
                    DlTag("会话 ${ready.sessionId}", tone = DlTone.Neutral)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("当前 MTU", style = DlType.RowTitle)
                        Text("由系统与外设协商", style = DlType.Caption)
                    }
                    Text("${gatt.mtu}", style = DlType.Mono.copy(fontSize = 15.sp))
                }
                DlButton("请求 MTU 247", onClick = { model.operate(null, "mtu") }, enabled = !busy && !running, modifier = Modifier.fillMaxWidth(), style = DlButtonStyle.Tonal)
                DlDivider()
                DlSheetAction(TerminalGlyph, "指令集 / 序列", onClick = { settings = false; onCommands() })
                DlSheetAction(PlayGlyph, "测试模式", subtitle = "按备注点击发送并查看回复", onClick = { settings = false; onTest() })
                DlSheetAction(BluetoothLineGlyph, "选择 / 切换设备", onClick = { settings = false; onSelect() })
                DlSheetAction(PowerGlyph, "断开 BLE 通道", danger = true, showChevron = false, onClick = { settings = false; model.disconnect(TransportType.BLE) })
                DlDivider()
                DlRow(
                    "日志上限 2000 条",
                    subtitle = if (logHelp) "暂停只停显示，接收继续。" else "查看日志规则",
                    onClick = { logHelp = !logHelp },
                    showChevron = false,
                    trailing = { DlChevron(logHelp) },
                )
            }
        }
    }
    val activeTarget = target
    if (activeTarget != null) {
        val attribute = gatt.services.flatMap { it.characteristics }.firstOrNull { it.path == activeTarget.copy(descriptor = null, descriptorIndex = -1) }
        val properties = attribute?.properties ?: 0
        val descriptor = activeTarget.descriptor != null
        val cccd = activeTarget.descriptor?.toString() == "00002902-0000-1000-8000-00805f9b34fb"
        val writable = if (descriptor) !cccd else properties and (4 or 8) != 0
        val enabled = !busy && !running
        val feedback by model.feedback.collectAsStateWithLifecycle()
        var showRaw by remember(feedback) { mutableStateOf(false) }
        DlSheet(onDismiss = { target = null }, title = if (descriptor) "描述符操作" else "特征值操作") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.Top) {
                    SelectionContainer {
                        Text(
                            (activeTarget.descriptor ?: activeTarget.characteristic).toString(),
                            style = DlType.MonoSmall,
                            modifier = Modifier.weight(1f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    DlIconButton(CopyGlyph, "复制完整 UUID", { copy(activeTarget.toString()) }, size = 32.dp, iconSize = 16.dp, tint = DlColor.TextTertiary)
                }
                Text(
                    "服务实例 ${activeTarget.serviceInstance} · 特征实例 ${activeTarget.instance}" + if (descriptor) " · 描述符 #${activeTarget.descriptorIndex}" else "",
                    style = DlType.Caption,
                )
                if (!descriptor) PropertyBadges(properties)
                if (running) DlNotice("序列运行中，请先暂停序列", tone = DlTone.Warning)
                val readSupported = descriptor || properties and 2 != 0
                val writeWithResponse = descriptor && !cccd || !descriptor && properties and 8 != 0
                val writeNoResponse = !descriptor && properties and 4 != 0
                val notify = !descriptor && properties and 16 != 0
                val indicate = !descriptor && properties and 32 != 0
                val primaryAction = when {
                    writeWithResponse -> "write"
                    readSupported -> "read"
                    notify -> "notify"
                    indicate -> "indicate"
                    else -> null
                }
                if (writable) {
                    DlEncodingSelector(encoding, { encoding = it; saveFormat() }, enabled = enabled)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        LineEnding.entries.forEach { mode ->
                            DlFilterPill(if (mode == LineEnding.NONE) "无换行" else mode.name, ending == mode, { ending = mode; saveFormat() }, enabled = enabled)
                        }
                    }
                    DlTextField(
                        value = input,
                        onValueChange = { input = it },
                        enabled = enabled,
                        placeholder = if (encoding == InputEncoding.HEX) "输入 HEX，如 01 0A FF" else "输入发送内容",
                        monospace = true,
                        minLines = 2,
                        maxLines = 4,
                    )
                }
                when (primaryAction) {
                    "write" -> DlButton(
                        if (descriptor) "写描述符" else "写入 · 有响应",
                        onClick = { model.operate(activeTarget, if (descriptor) "descriptorWrite" else "write", input, encoding, ending) },
                        enabled = enabled && input.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                        height = 44.dp,
                    )
                    "read" -> DlButton("读取", onClick = { model.operate(activeTarget, if (descriptor) "descriptorRead" else "read") }, enabled = enabled, modifier = Modifier.fillMaxWidth(), height = 44.dp)
                    "notify" -> DlButton("订阅通知", onClick = { model.operate(activeTarget, "notify") }, enabled = enabled, modifier = Modifier.fillMaxWidth(), height = 44.dp)
                    "indicate" -> DlButton("订阅指示", onClick = { model.operate(activeTarget, "indicate") }, enabled = enabled, modifier = Modifier.fillMaxWidth(), height = 44.dp)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (readSupported && primaryAction != "read") {
                        DlButton("读取", onClick = { model.operate(activeTarget, if (descriptor) "descriptorRead" else "read") }, enabled = enabled, style = DlButtonStyle.Outline, height = 42.dp)
                    }
                    if (writeNoResponse) {
                        DlButton(
                            "写入 · 无响应",
                            onClick = { model.operate(activeTarget, "writeNoResponse", input, encoding, ending) },
                            enabled = enabled && input.isNotBlank(),
                            style = DlButtonStyle.Outline,
                            height = 42.dp,
                        )
                    }
                    if (notify && primaryAction != "notify") {
                        DlButton("订阅通知", onClick = { model.operate(activeTarget, "notify") }, enabled = enabled, style = DlButtonStyle.Outline, height = 42.dp)
                    }
                    if (indicate && primaryAction != "indicate") {
                        DlButton("订阅指示", onClick = { model.operate(activeTarget, "indicate") }, enabled = enabled, style = DlButtonStyle.Outline, height = 42.dp)
                    }
                    if (!descriptor && activeTarget in gatt.subscriptions) {
                        DlButton("取消订阅", onClick = { model.operate(activeTarget, "unsubscribe") }, enabled = enabled, style = DlButtonStyle.Ghost, height = 42.dp)
                    }
                }
                if (cccd) Text("请通过订阅操作修改 CCCD。", style = DlType.Caption)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = DlColor.Accent, trackColor = DlColor.Inset)
                feedback?.let { raw ->
                    val failure = raw.contains("状态码") || raw.contains("失败") || raw.contains("异常") || raw.contains("超时")
                    DlNotice(conciseFeedback(raw), tone = if (failure) DlTone.Danger else DlTone.Neutral)
                    Text(
                        if (showRaw) "收起原始信息" else "原始信息",
                        style = DlType.Caption.copy(color = DlColor.Accent, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium),
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { showRaw = !showRaw }.padding(vertical = 2.dp),
                    )
                    if (showRaw) DlCodeBlock(raw)
                }
                val result = logs.events.lastOrNull { it.session == ready.sessionId && it.path == activeTarget && it.bytes != null }
                result?.let { event ->
                    Text("最近一次成功数据 · ${event.kind}", style = DlType.Micro.copy(color = DlColor.TextSecondary))
                    DlCodeBlock(event.bytes!!.take(128).toByteArray().hex() + if (event.bytes.size > 128) " …" else "", maxLines = 4)
                    Text(
                        "查看完整记录",
                        style = DlType.Caption.copy(color = DlColor.Accent, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium),
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { detail = event }.padding(horizontal = 2.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
    detail?.let { event ->
        DlAlertDialog(
            title = "${event.kind} · 完整记录",
            onDismiss = { detail = null },
            confirmLabel = "复制",
            onConfirm = { copy(eventText(event)) },
            dismissLabel = "关闭",
            text = {
                SelectionContainer {
                    Text(
                        eventText(event),
                        fontFamily = FontFamily.Monospace,
                        style = DlType.MonoSmall.copy(lineHeight = 18.sp),
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                    )
                }
            },
        )
    }
}

@Composable
private fun LogRow(event: DebugEvent, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        KindTag(event.kind)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT).format(Date(event.wallTimeMs)), style = DlType.MonoMicro, maxLines = 1)
                Spacer(Modifier.weight(1f))
                Text("#${event.sequence}", style = DlType.MonoMicro)
            }
            event.path?.let { Text(compactUuid(it.descriptor ?: it.characteristic), style = DlType.MonoMicro, maxLines = 1) }
            Text(
                event.bytes?.let { it.take(64).toByteArray().hex() + if (it.size > 64) " …" else "" } ?: event.message,
                fontFamily = FontFamily.Monospace,
                style = DlType.MonoSmall.copy(color = DlColor.TextPrimary, lineHeight = 16.sp),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun KindTag(kind: String) {
    val tone = when (kind) {
        "READ", "DESCRIPTOR_READ" -> DlTone.Accent
        "TX" -> DlTone.Warning
        "NOTIFICATION", "INDICATION" -> DlTone.Success
        "ERROR" -> DlTone.Danger
        else -> DlTone.Neutral
    }
    DlTag(kind.take(9), tone = tone)
}

internal fun compactUuid(uuid: UUID): String {
    val text = uuid.toString()
    return if (text.endsWith("-0000-1000-8000-00805f9b34fb")) text.take(8).uppercase() else "${text.take(8).uppercase()}…${text.takeLast(4).uppercase()}"
}

/** 将底层 "read:<完整路径>：平台状态码 19" 收敛成可读结论，原文仍可在弹层展开。 */
private fun conciseFeedback(raw: String): String {
    val code = Regex("平台状态码\\s*(\\d+)").find(raw)?.groupValues?.get(1)
    val action = when {
        raw.startsWith("descriptorRead") -> "读取描述符"
        raw.startsWith("descriptorWrite") -> "写入描述符"
        raw.startsWith("writeNoResponse") -> "写入（无响应）"
        raw.startsWith("write") -> "写入"
        raw.startsWith("read") -> "读取"
        raw.startsWith("notify") -> "订阅通知"
        raw.startsWith("indicate") -> "订阅指示"
        raw.startsWith("unsubscribe") -> "取消订阅"
        raw.startsWith("mtu") -> "MTU 请求"
        else -> "操作"
    }
    return when {
        code != null -> "${action}失败 · 平台状态码 $code"
        raw.contains("超时") || raw.contains("取消") -> "${action}未完成，请重试或重连"
        else -> raw
    }
}

private fun isStandardUuid(uuid: UUID): Boolean = uuid.toString().endsWith("-0000-1000-8000-00805f9b34fb")

@Composable
private fun PropertyBadges(properties: Int) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (properties and 2 != 0) Capability("Read", DlTone.Accent)
        if (properties and 8 != 0) Capability("Write", DlTone.Warning)
        if (properties and 4 != 0) Capability("Write NR", DlTone.Warning)
        if (properties and 16 != 0) Capability("Notify", DlTone.Success)
        if (properties and 32 != 0) Capability("Indicate", DlTone.Success)
        if (properties and 1 != 0) Capability("Broadcast", DlTone.Neutral)
        if (properties and 64 != 0) Capability("Signed", DlTone.Neutral)
        if (properties and 128 != 0) Capability("Extended", DlTone.Neutral)
    }
}

@Composable
private fun Capability(label: String, tone: DlTone) {
    DlTag(label, tone = tone)
}
