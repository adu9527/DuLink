package com.dulink.feature.debug

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dulink.app.DuLinkApplication
import com.dulink.core.data.InputPreferences
import com.dulink.core.model.*
import com.dulink.designsystem.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class TerminalFilter(val label: String) {
    DATA("收发消息"), TX("只看 TX"), RX("只看 RX"), ERROR("只看错误"), EVENTS("全部事件");
    fun accepts(event: DebugEvent): Boolean = when (this) {
        DATA -> event.kind in listOf("TX", "RX_BLOCK", "ERROR")
        TX -> event.kind == "TX"
        RX -> event.kind == "RX_BLOCK"
        ERROR -> event.kind == "ERROR"
        EVENTS -> true
    }
}

@Composable
fun SppTerminalScreen(
    model: DebugViewModel,
    endpoint: TransportEndpoint,
    link: LinkState,
    onBack: () -> Unit,
    onSelect: () -> Unit,
    onCommands: () -> Unit,
    onTest: () -> Unit = {},
    onReconnect: () -> Unit = {},
) {
    val context = LocalContext.current
    val app = context.applicationContext as DuLinkApplication
    val preferences by app.preferences.values.collectAsStateWithLifecycle(InputPreferences())
    val sets by app.commandRepository.sets.collectAsStateWithLifecycle()
    val logs by model.logs.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val running by model.sequenceRunning.collectAsStateWithLifecycle()
    val ready = link as? LinkState.Ready
    val connected = ready != null
    var input by rememberSaveable { mutableStateOf("") }
    var encoding by rememberSaveable { mutableStateOf(InputEncoding.HEX) }
    var ending by rememberSaveable { mutableStateOf(LineEnding.NONE) }
    var filter by rememberSaveable { mutableStateOf(TerminalFilter.DATA) }
    var textPreview by rememberSaveable { mutableStateOf(false) }
    var paused by remember { mutableStateOf(false) }
    var frozen by remember { mutableStateOf(LogWindow()) }
    var settings by remember { mutableStateOf(false) }
    var filterMenu by remember { mutableStateOf(false) }
    var endingMenu by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<DebugEvent?>(null) }
    var follow by remember { mutableStateOf(true) }
    var saveDialog by remember { mutableStateOf(false) }
    var saveRemark by remember { mutableStateOf("") }
    var saveTarget by remember { mutableStateOf<String?>(null) }
    var newSetName by remember { mutableStateOf("我的 SPP 指令") }
    var saveError by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val list = rememberLazyListState()
    val window = if (paused) frozen else logs
    // 重连期间会话号会变；保留上一次会话，断开后日志不突然清空。
    var shownSession by rememberSaveable { mutableStateOf<Long?>(null) }
    LaunchedEffect(ready?.sessionId) { ready?.sessionId?.let { shownSession = it } }
    val session = ready?.sessionId ?: shownSession
    val events = remember(window, filter, session) {
        window.events.filter {
            it.transport == TransportType.CLASSIC_SPP && (session == null || it.session == session) && filter.accepts(it)
        }
    }
    LaunchedEffect(preferences.encoding, preferences.ending) { encoding = preferences.encoding; ending = preferences.ending }
    LaunchedEffect(Unit) { model.notices.collect { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(it, duration = SnackbarDuration.Short) } }
    LaunchedEffect(list) { snapshotFlow { list.isScrollInProgress }.collect { scrolling -> if (scrolling) follow = !list.canScrollForward } }
    LaunchedEffect(events.lastOrNull()?.sequence, paused, filter) { if (!paused && follow && events.isNotEmpty()) list.scrollToItem(events.lastIndex) }
    fun copy(text: String) { context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("DuLink 当前显示窗口", text)) }
    fun saveFormat() { scope.launch { runCatching { app.preferences.input(encoding, ending) }.onFailure { snackbar.showSnackbar("格式保存失败：${it.message}") } } }
    fun openSaveDialog() {
        val bytes = runCatching { encodePayload(input, encoding, ending) }
        if (bytes.isFailure) {
            scope.launch { snackbar.showSnackbar("无法保存：${bytes.exceptionOrNull()?.message ?: "输入无效"}") }
            return
        }
        val candidates = sets.filter { it.transportScope == null || it.transportScope == "SPP" }
        saveRemark = "手动指令"
        saveTarget = candidates.firstOrNull()?.id
        newSetName = "我的 SPP 指令"
        saveError = null
        saveDialog = true
    }
    fun performSave() {
        if (saving) return
        val remark = saveRemark.trim()
        val target = saveTarget
        val newName = newSetName.trim()
        if (remark.isEmpty() || target == null && newName.isEmpty()) return
        saving = true
        saveError = null
        val payload = input
        val encodingName = encoding.name
        val endingName = ending.name
        scope.launch {
            val result = runCatching {
                if (target == null) {
                    app.commandRepository.createSetWithCommand(newName, remark, payload, encodingName, endingName)
                } else {
                    app.commandRepository.appendCommand(target, remark, payload, encodingName, endingName)
                }
            }
            saving = false
            result.onSuccess { set ->
                saveDialog = false
                val hex = runCatching { encodePayload(payload, encoding, ending).hex() }.getOrDefault("")
                app.systemLogger.user("指令保存", set.name, mapOf("remark" to remark, "hex" to hex, "setId" to set.id))
                snackbar.showSnackbar("已保存到 ${set.name}")
            }.onFailure { saveError = it.message ?: "保存失败，请重试" }
        }
    }

    Box(Modifier.fillMaxSize().background(DlColor.Page)) {
        Column(Modifier.fillMaxSize()) {
            DlTopBar(
                title = "字节终端",
                onBack = onBack,
                actions = { DlIconButton(SettingsGlyph, "终端设置", { settings = true }, iconSize = 20.dp) },
            )
            Row(
                Modifier.fillMaxWidth().background(DlColor.Card).clickable { settings = true }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    BluetoothLineGlyph, null, Modifier.size(15.dp),
                    tint = if (connected) DlColor.Accent else DlColor.TextTertiary,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    endpoint.displayName ?: endpoint.address,
                    style = DlType.RowTitle.copy(fontSize = 14.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                when (link) {
                    is LinkState.Ready -> {
                        Box(Modifier.size(5.dp).background(DlColor.Connected, CircleShape))
                        Spacer(Modifier.width(5.dp))
                        Text("已连接", style = DlType.Caption.copy(color = DlColor.TextSecondary))
                    }
                    is LinkState.Connecting -> {
                        CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp, color = DlColor.Accent)
                        Spacer(Modifier.width(5.dp))
                        Text("正在重连", style = DlType.Caption.copy(color = DlColor.Accent))
                    }
                    LinkState.Disconnecting -> Text("断开中", style = DlType.Caption.copy(color = DlColor.TextSecondary))
                    is LinkState.Failed -> Text("已断开", style = DlType.Caption.copy(color = DlColor.Error))
                    else -> Text("未连接", style = DlType.Caption.copy(color = DlColor.TextTertiary))
                }
            }
            DlDivider()
            Row(
                Modifier.fillMaxWidth().background(DlColor.Card).padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box {
                    TextButton(onClick = { filterMenu = true }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)) {
                        Text(filter.label, style = DlType.Caption.copy(color = DlColor.TextSecondary, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium))
                        Spacer(Modifier.width(3.dp))
                        DlChevron(false, tint = DlColor.TextTertiary)
                    }
                    DropdownMenu(filterMenu, { filterMenu = false }) {
                        TerminalFilter.entries.forEach { mode ->
                            DropdownMenuItem(
                                text = { Text(mode.label, style = DlType.Body.copy(color = if (mode == filter) DlColor.Accent else DlColor.TextPrimary)) },
                                onClick = { filter = mode; filterMenu = false; follow = true },
                            )
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                DlSegmented(
                    options = listOf("HEX", "文本"),
                    selectedIndex = if (textPreview) 1 else 0,
                    onSelect = { textPreview = it == 1 },
                    modifier = Modifier.width(104.dp),
                    height = 32.dp,
                    monospace = false,
                )
                Spacer(Modifier.width(4.dp))
                DlIconButton(if (paused) PlayGlyph else PauseGlyph, if (paused) "继续显示" else "暂停显示", {
                    if (!paused) frozen = logs
                    paused = !paused
                }, size = 36.dp, iconSize = 18.dp)
                DlIconButton(ClearGlyph, "清空显示", { model.clearLogs(); frozen = LogWindow() }, size = 36.dp, iconSize = 18.dp)
                DlIconButton(CopyGlyph, "复制当前显示窗口", { copy(events.joinToString("\n", transform = ::eventText)) }, size = 36.dp, iconSize = 18.dp)
            }
            DlDivider()
            if (paused || window.overwritten > 0) {
                Text(
                    if (paused) "显示已暂停 · 数据接收继续" else "已覆盖 ${window.overwritten} 条旧记录",
                    style = DlType.Caption,
                    modifier = Modifier.fillMaxWidth().background(DlColor.CardMuted).padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (events.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        DlEmptyState(
                            icon = TerminalGlyph,
                            title = if (filter == TerminalFilter.DATA) "暂无收发数据" else "当前筛选下暂无记录",
                            body = if (filter == TerminalFilter.DATA) "输入指令并发送，消息会实时显示在这里" else "切换筛选条件查看其他事件",
                        )
                    }
                }
                LazyColumn(
                    state = list,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(events, key = { it.sequence }) { event ->
                        MessageBubble(event, textPreview) { detail = event }
                    }
                }
                if (!follow && events.isNotEmpty()) {
                    DlButton(
                        "回到最新",
                        onClick = { follow = true; scope.launch { list.animateScrollToItem(events.lastIndex) } },
                        style = DlButtonStyle.Tonal,
                        height = 34.dp,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
                    )
                }
            }
            Surface(color = DlColor.Card, shadowElevation = 0.dp) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ManageCommandsEntry(onCommands)
                        Spacer(Modifier.weight(1f))
                        ToolPill(PlayGlyph, "测试模式", enabled = !running, onClick = onTest)
                        Spacer(Modifier.width(6.dp))
                        ToolPill(RefreshGlyph, "重连 SPP", enabled = !busy && !running && link !is LinkState.Connecting, onClick = onReconnect)
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DlEncodingSelector(encoding, { encoding = it; saveFormat() }, Modifier.weight(1f), enabled = !busy && !running)
                        Box {
                            TextButton(onClick = { endingMenu = true }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                                Text(if (ending == LineEnding.NONE) "无换行" else ending.name, style = DlType.Caption.copy(color = DlColor.TextSecondary))
                                Spacer(Modifier.width(2.dp))
                                DlChevron(false, tint = DlColor.TextTertiary)
                            }
                            DropdownMenu(endingMenu, { endingMenu = false }) {
                                LineEnding.entries.forEach { mode ->
                                    DropdownMenuItem(
                                        text = { Text(if (mode == LineEnding.NONE) "不追加换行" else mode.name, style = DlType.Body.copy(color = if (mode == ending) DlColor.Accent else DlColor.TextPrimary)) },
                                        onClick = { ending = mode; saveFormat(); endingMenu = false },
                                    )
                                }
                            }
                        }
                    }
                    if (running) Text("序列运行中，暂停后可手动发送。", style = DlType.Caption.copy(color = DlColor.Warning))
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DlTextField(
                            value = input,
                            onValueChange = { input = it },
                            modifier = Modifier.weight(1f),
                            enabled = !busy && !running,
                            placeholder = if (encoding == InputEncoding.HEX) "输入 HEX，如 01 0A FF" else "输入发送文本",
                            monospace = true,
                            minLines = 1,
                            maxLines = 3,
                            trailingIcon = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    // 长命令逐字删除太慢，这里给一个一键清空；禁用态与输入框保持一致。
                                    DlIconButton(
                                        CloseGlyph,
                                        "清空发送框",
                                        { input = "" },
                                        size = 30.dp,
                                        iconSize = 15.dp,
                                        enabled = input.isNotEmpty() && !busy && !running,
                                        tint = DlColor.TextTertiary,
                                    )
                                    DlIconButton(
                                        BookmarkGlyph,
                                        "保存为指令",
                                        { openSaveDialog() },
                                        size = 30.dp,
                                        iconSize = 17.dp,
                                        enabled = input.isNotBlank() && !busy && !running,
                                        tint = if (input.isNotBlank()) DlColor.Accent else DlColor.TextDisabled,
                                    )
                                }
                            },
                        )
                        Box(
                            Modifier.size(46.dp).clip(RoundedCornerShape(12.dp))
                                .background(if (input.isNotBlank() && !busy && !running && connected) DlColor.Accent else DlColor.Inset)
                                .clickable(enabled = input.isNotBlank() && !busy && !running, role = Role.Button) {
                                    if (connected) model.send(input, encoding, ending)
                                    else scope.launch { snackbar.showSnackbar("SPP 未连接，请先点“重连 SPP”") }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                SendGlyph, "发送数据", Modifier.size(19.dp),
                                tint = if (input.isNotBlank() && !busy && !running && connected) DlColor.OnAccent else DlColor.TextDisabled,
                            )
                        }
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp).padding(bottom = 150.dp)) { data ->
            DlSnackbar(data.visuals.message, onDismiss = { data.dismiss() })
        }
    }
    if (settings) {
        DlSheet(onDismiss = { settings = false }, title = "终端设置") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(endpoint.displayName ?: "名称未获取", style = DlType.RowTitle)
                        Text(endpoint.address, style = DlType.MonoSmall)
                        Text("SPP · 会话 ${session ?: "—"}", style = DlType.Caption)
                    }
                    DlTag(
                        if (connected) "已连接" else "未连接",
                        tone = if (connected) DlTone.Success else DlTone.Neutral,
                        filled = connected,
                    )
                }
                DlDivider()
                DlSheetAction(LinkGlyph, "切换设备", subtitle = "选中并连接新设备后再断开当前通道") {
                    settings = false
                    // 不预先断开：保持旧通道可用，连接新设备时由 connect() 替换旧 socket。
                    onSelect()
                }
                DlSheetAction(TerminalGlyph, "管理产测指令序列") {
                    settings = false
                    onCommands()
                }
                DlSheetAction(PlayGlyph, "测试模式", subtitle = "按备注点击发送并查看回复") {
                    settings = false
                    onTest()
                }
                DlSheetAction(PowerGlyph, "断开 SPP 通道", danger = true, showChevron = false) {
                    settings = false
                    model.disconnect(TransportType.CLASSIC_SPP)
                }
                DlDivider()
                Text("保留最近 2000 条；暂停只停显示。", style = DlType.Caption)
                Text("RX 是接收块，不保证完整帧。", style = DlType.Caption)
            }
        }
    }
    if (saveDialog) {
        val preview = remember(input, encoding, ending) {
            runCatching { encodePayload(input, encoding, ending).hex() }.getOrElse { input }
        }
        val candidates = sets.filter { it.transportScope == null || it.transportScope == "SPP" }
        DlAlertDialog(
            title = "保存为指令",
            onDismiss = { if (!saving) saveDialog = false },
            confirmLabel = if (saving) "保存中…" else "保存",
            confirmEnabled = !saving && saveRemark.isNotBlank() && (saveTarget != null || newSetName.isNotBlank()),
            onConfirm = { performSave() },
            dismissLabel = "取消",
            text = {
                Text("命令（HEX）", style = DlType.Caption)
                DlCodeBlock(preview.ifBlank { "（空）" })
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DlTag(encoding.name)
                    DlTag(if (ending == LineEnding.NONE) "无换行" else ending.name)
                }
                DlTextField(
                    value = saveRemark,
                    onValueChange = { saveRemark = it },
                    label = "备注",
                    placeholder = "例如：查询电量",
                    singleLine = true,
                    isError = saveRemark.isBlank(),
                    supportingText = if (saveRemark.isBlank()) "显示在测试模式按钮上" else null,
                    enabled = !saving,
                )
                Text("保存到", style = DlType.Caption)
                candidates.forEach { set ->
                    SaveTargetRow(
                        title = set.name,
                        detail = "${set.commands.size} 条",
                        selected = saveTarget == set.id,
                        onClick = { saveTarget = set.id },
                    )
                }
                SaveTargetRow(
                    title = "新建指令集",
                    detail = null,
                    selected = saveTarget == null,
                    onClick = { saveTarget = null },
                )
                if (saveTarget == null) {
                    DlTextField(
                        value = newSetName,
                        onValueChange = { newSetName = it },
                        label = "新指令集名称",
                        singleLine = true,
                        enabled = !saving,
                    )
                }
                saveError?.let { DlNotice(it, tone = DlTone.Danger) }
            },
        )
    }
    detail?.let { event ->
        DlAlertDialog(
            title = "消息详情",
            onDismiss = { detail = null },
            confirmLabel = "复制完整记录",
            onConfirm = { copy(eventText(event)) },
            dismissLabel = "关闭",
            text = {
                SelectionContainer {
                    Text(
                        eventText(event),
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        fontFamily = FontFamily.Monospace,
                        style = DlType.MonoSmall.copy(lineHeight = 18.sp),
                    )
                }
            },
        )
    }
}

@Composable
private fun MessageBubble(event: DebugEvent, textPreview: Boolean, onClick: () -> Unit) {
    val tx = event.kind == "TX"
    val error = event.kind == "ERROR"
    val meta = when {
        tx -> "TX"
        event.kind == "RX_BLOCK" -> "RX"
        else -> event.kind
    }
    val bubbleColor = when {
        error -> DlColor.ErrorSubtle
        tx -> DlColor.AccentSubtle
        else -> DlColor.CardMuted
    }
    val metaColor = when {
        error -> DlColor.Error
        tx -> DlColor.Accent
        else -> DlColor.TextSecondary
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (tx) Arrangement.End else Arrangement.Start) {
        Column(
            Modifier.fillMaxWidth(0.86f),
            horizontalAlignment = if (tx) Alignment.End else Alignment.Start,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    meta,
                    style = DlType.Micro.copy(color = metaColor, fontSize = 10.sp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT).format(Date(event.wallTimeMs)),
                    style = DlType.MonoMicro,
                )
            }
            Spacer(Modifier.height(3.dp))
            val bytes = event.bytes
            val preview = if (bytes == null) event.message else if (textPreview) bytes.take(512).toByteArray().toString(Charsets.UTF_8) else bytes.take(128).toByteArray().hex()
            Text(
                preview + if (bytes != null && bytes.size > if (textPreview) 512 else 128) " …" else "",
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(bubbleColor)
                    .clickable(role = Role.Button, onClick = onClick)
                    .padding(horizontal = 11.dp, vertical = 8.dp),
                fontFamily = FontFamily.Monospace,
                style = DlType.MonoSmall.copy(color = if (error) DlColor.Error else DlColor.TextPrimary, lineHeight = 17.sp),
                maxLines = 8,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 指令集入口：只保留一个带图标的小胶囊，不再罗列可填入的普通命令。 */
@Composable
private fun ManageCommandsEntry(onClick: () -> Unit) {
    Row(
        Modifier.heightIn(min = 32.dp).clip(RoundedCornerShape(8.dp))
            .background(DlColor.AccentSubtle)
            .clickable(role = Role.Button, onClickLabel = "管理产测指令序列", onClick = onClick)
            .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(TerminalGlyph, null, Modifier.size(14.dp), tint = DlColor.Accent)
        Spacer(Modifier.width(5.dp))
        Text(
            "管理产测指令序列",
            style = DlType.Meta.copy(
                color = DlColor.Accent,
                fontSize = 12.sp,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 150.dp),
        )
    }
}

@Composable
private fun ToolPill(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val foreground = if (enabled) DlColor.TextSecondary else DlColor.TextDisabled
    Row(
        Modifier.heightIn(min = 32.dp).clip(RoundedCornerShape(8.dp)).background(DlColor.Inset)
            .then(if (enabled) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(14.dp), tint = foreground)
        Spacer(Modifier.width(5.dp))
        Text(label, style = DlType.Meta.copy(color = foreground, fontSize = 12.sp), maxLines = 1)
    }
}

@Composable
private fun SaveTargetRow(title: String, detail: String?, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 44.dp).padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = DlType.Body, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, style = DlType.Caption)
        }
        if (selected) Icon(CheckGlyph, "已选择", Modifier.size(16.dp), tint = DlColor.Accent)
    }
}

internal val TerminalCopy get() = CopyGlyph
