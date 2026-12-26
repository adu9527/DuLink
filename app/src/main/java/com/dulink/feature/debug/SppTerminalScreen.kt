package com.dulink.feature.debug

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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
    var uuidDialog by remember { mutableStateOf(false) }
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
    val audit = LocalInteractionAudit.current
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
            DlNavBar(
                title = "SPP · 字节终端",
                centeredTitle = true,
                onBack = onBack,
                actions = { DlIconButton(SettingsGlyph, "终端设置", { settings = true }, tint = DlColor.Accent, iconSize = 22.dp) },
            )
            DlCard(Modifier.padding(horizontal = 16.dp).padding(top = 2.dp)) {
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button) { audit("连接信息", "打开终端设置"); settings = true }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(8.dp).clip(CircleShape).background(
                            when {
                                connected -> DlColor.StateGreen
                                link is LinkState.Failed -> DlColor.Error
                                else -> DlColor.DotIdle
                            },
                        ),
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            endpoint.displayName?.takeIf { it.isNotBlank() } ?: endpoint.address,
                            style = DlType.Body.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            when {
                                connected -> "SPP 通道已就绪"
                                link is LinkState.Connecting || link is LinkState.Discovering -> "正在连接…"
                                link is LinkState.Failed -> "连接已断开"
                                else -> "SPP 通道"
                            },
                            style = DlType.Meta,
                            maxLines = 1,
                        )
                    }
                    when (link) {
                        is LinkState.Ready -> Text("已连接", style = DlType.Meta.copy(color = DlColor.Connected, fontWeight = FontWeight.Medium))
                        is LinkState.Connecting, is LinkState.Discovering -> {
                            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 1.5.dp, color = DlColor.Accent)
                            Spacer(Modifier.width(4.dp))
                            Text("正在重连", style = DlType.Meta.copy(color = DlColor.Accent))
                        }
                        LinkState.Disconnecting -> Text("断开中", style = DlType.Meta)
                        is LinkState.Failed -> Text("已断开", style = DlType.Meta.copy(color = DlColor.Error))
                        else -> Text("未连接", style = DlType.Meta)
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box {
                    Row(
                        Modifier.heightIn(min = 34.dp).clip(RoundedCornerShape(9.dp)).background(DlColor.Inset)
                            .clickable(role = Role.Button) { audit("接收过滤", "打开菜单"); filterMenu = true }.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(filter.label, style = DlType.Meta.copy(color = DlColor.TextPrimary, fontWeight = FontWeight.SemiBold), maxLines = 1)
                        Spacer(Modifier.width(3.dp))
                        Icon(ChevronDownGlyph, null, Modifier.size(12.dp), tint = DlColor.TextSecondary)
                    }
                    DropdownMenu(filterMenu, { filterMenu = false }) {
                        TerminalFilter.entries.forEach { mode ->
                            DropdownMenuItem(
                                text = { Text(mode.label, style = DlType.Body.copy(color = if (mode == filter) DlColor.Accent else DlColor.TextPrimary)) },
                                onClick = { audit("接收过滤", mode.label); filter = mode; filterMenu = false; follow = true },
                            )
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                DlSegmented(
                    options = listOf("HEX", "文本"),
                    selectedIndex = if (textPreview) 1 else 0,
                    onSelect = { textPreview = it == 1 },
                    modifier = Modifier.width(96.dp),
                    height = 34.dp,
                )
                DlIconButton(if (paused) PlayGlyph else PauseGlyph, if (paused) "继续显示" else "暂停显示", {
                    if (!paused) frozen = logs
                    paused = !paused
                }, size = 36.dp, iconSize = 18.dp, tint = DlColor.Accent)
                DlIconButton(ClearGlyph, "清空显示", { model.clearLogs(); frozen = LogWindow() }, size = 36.dp, iconSize = 18.dp, tint = DlColor.Accent)
                DlIconButton(CopyGlyph, "复制当前显示窗口", { copy(events.joinToString("\n", transform = ::eventText)) }, size = 36.dp, iconSize = 18.dp, tint = DlColor.Accent)
            }
            if (paused || window.overwritten > 0) {
                Text(
                    if (paused) "显示已暂停 · 数据接收继续" else "已覆盖 ${window.overwritten} 条旧记录",
                    style = DlType.Meta,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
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
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    itemsIndexed(events, key = { _, event -> event.sequence }) { index, event ->
                        val shape = terminalGroupShape(index, events.size)
                        Column(Modifier.fillMaxWidth().clip(shape).background(DlColor.Card)) {
                            MessageBubble(event, textPreview) { detail = event }
                            if (index != events.lastIndex) DlDivider(startPadding = 14.dp)
                        }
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
            val composerShape = RoundedCornerShape(24.dp)
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 6.dp, bottom = 8.dp)
                    .clip(composerShape).background(DlColor.TabBarBg)
                    .border(0.5.dp, DlColor.TabBarBorder, composerShape)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val placeholder = if (encoding == InputEncoding.HEX) "输入 HEX，如 01 0A FF" else "输入发送文本"
                    Box(
                        Modifier.weight(1f).heightIn(min = 40.dp).clip(RoundedCornerShape(20.dp))
                            .background(DlColor.Inset).padding(horizontal = 14.dp, vertical = 9.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (input.isEmpty()) {
                            Text(placeholder, style = DlType.MonoSmall.copy(color = DlColor.TextSecondary), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        BasicTextField(
                            value = input,
                            onValueChange = { input = it },
                            enabled = !busy && !running,
                            textStyle = DlType.Mono.copy(
                                fontSize = 13.sp,
                                lineHeight = 18.sp,
                                color = if (busy || running) DlColor.TextDisabled else DlColor.TextPrimary,
                            ),
                            cursorBrush = SolidColor(DlColor.Accent),
                            maxLines = 3,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (input.isNotEmpty()) {
                        DlIconButton(CloseGlyph, "清空发送框", { input = "" }, size = 30.dp, iconSize = 14.dp, enabled = !busy && !running, tint = DlColor.TextSecondary)
                    }
                    DlIconButton(
                        BookmarkGlyph,
                        "保存为指令",
                        { openSaveDialog() },
                        size = 32.dp,
                        iconSize = 18.dp,
                        enabled = input.isNotBlank() && !busy && !running,
                        tint = if (input.isNotBlank()) DlColor.Accent else DlColor.TextDisabled,
                    )
                    Box(
                        Modifier.size(38.dp).clip(CircleShape)
                            .background(if (input.isNotBlank() && !busy && !running && connected) DlColor.AccentFill else DlColor.Inset)
                            .clickable(enabled = input.isNotBlank() && !busy && !running, role = Role.Button) {
                                audit("发送", "点击")
                                if (connected) model.send(input, encoding, ending)
                                else scope.launch { snackbar.showSnackbar("SPP 未连接，请先点“重连 SPP”") }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            SendGlyph, "发送数据", Modifier.size(18.dp),
                            tint = if (input.isNotBlank() && !busy && !running && connected) DlColor.OnAccentFill else DlColor.TextDisabled,
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DlEncodingSelector(encoding, { encoding = it; saveFormat() }, Modifier.width(148.dp), enabled = !busy && !running, height = 32.dp)
                    Spacer(Modifier.weight(1f))
                    Box {
                        Row(
                            Modifier.heightIn(min = 32.dp).clip(RoundedCornerShape(8.dp)).background(DlColor.Inset)
                                .clickable(enabled = !busy && !running, role = Role.Button) { audit("行尾符", "打开菜单"); endingMenu = true }
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(if (ending == LineEnding.NONE) "无换行" else ending.name, style = DlType.Meta.copy(color = DlColor.TextPrimary, fontWeight = FontWeight.SemiBold))
                            Spacer(Modifier.width(2.dp))
                            Icon(ChevronDownGlyph, null, Modifier.size(12.dp), tint = DlColor.TextSecondary)
                        }
                        DropdownMenu(endingMenu, { endingMenu = false }) {
                            LineEnding.entries.forEach { mode ->
                                DropdownMenuItem(
                                    text = { Text(if (mode == LineEnding.NONE) "不追加换行" else mode.name, style = DlType.Body.copy(color = if (mode == ending) DlColor.Accent else DlColor.TextPrimary)) },
                                    onClick = { audit("行尾符", if (mode == LineEnding.NONE) "不追加换行" else mode.name); ending = mode; saveFormat(); endingMenu = false },
                                )
                            }
                        }
                    }
                }
                if (running) Text("序列运行中，暂停后可手动发送。", style = DlType.Caption.copy(color = DlColor.Warning))
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ToolPill(PlayGlyph, "测试模式", enabled = !running, onClick = onTest, modifier = Modifier.weight(1f))
                    ToolPill(RefreshGlyph, "重连 SPP", enabled = !busy && !running && link !is LinkState.Connecting, onClick = onReconnect, modifier = Modifier.weight(1f))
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
                DlSheetAction(SwapGlyph, "切换 SPP UUID", subtitle = preferences.sppUuid) {
                    settings = false
                    uuidDialog = true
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
            }
        }
    }
    if (uuidDialog) {
        SppUuidDialog(
            title = "切换 SPP UUID",
            confirmLabel = "保存并重连",
            onDismiss = { uuidDialog = false },
            onConfirm = { value ->
                uuidDialog = false
                // 与"重连 SPP"一致：断开当前通道后立刻用新 UUID 重建。
                app.systemLogger.user("连接", "切换 SPP UUID", mapOf("address" to endpoint.address, "uuid" to value))
                model.disconnect(TransportType.CLASSIC_SPP)
                model.connect(endpoint, value)
            },
        )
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
                // 外层 DlAlertDialog 已带滚动容器，消息详情里不再嵌套 verticalScroll。
                SelectionContainer {
                    Text(
                        eventText(event),
                        fontFamily = FontFamily.Monospace,
                        style = DlType.MonoSmall,
                    )
                }
            },
        )
    }
}

@Composable
private fun MessageBubble(event: DebugEvent, textPreview: Boolean, onClick: () -> Unit) {
    val tx = event.kind == "TX"
    val rx = event.kind == "RX_BLOCK"
    val error = event.kind == "ERROR"
    val label = when {
        tx -> "TX"
        rx -> "RX"
        else -> event.kind.take(9)
    }
    val tagBg = when {
        error -> DlColor.ErrorSubtle
        tx -> DlColor.AccentSubtle
        rx -> DlColor.SuccessSubtle
        else -> DlColor.Inset
    }
    val tagFg = when {
        error -> DlColor.Error
        tx -> DlColor.Accent
        rx -> DlColor.Connected
        else -> DlColor.TextSecondary
    }
    val bytes = event.bytes
    val preview = if (bytes == null) event.message else if (textPreview) bytes.take(512).toByteArray().toString(Charsets.UTF_8) else bytes.take(128).toByteArray().hex()
    val suffix = if (bytes != null && bytes.size > if (textPreview) 512 else 128) " …" else ""
    val audit = LocalInteractionAudit.current
    Column(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = auditedAction(audit, "日志行 #${event.sequence}", "查看详情", onClick))
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                style = DlType.Micro.copy(color = tagFg, fontWeight = FontWeight.Bold, fontSize = 10.sp),
                modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(tagBg).padding(horizontal = 6.dp, vertical = 2.dp),
            )
            Spacer(Modifier.width(7.dp))
            Text(
                SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT).format(Date(event.wallTimeMs)),
                style = DlType.MonoMicro,
            )
            Spacer(Modifier.weight(1f))
            Text("#${event.sequence}", style = DlType.MonoMicro)
        }
        Spacer(Modifier.height(5.dp))
        Text(
            preview + suffix,
            fontFamily = FontFamily.Monospace,
            style = DlType.Mono.copy(fontSize = 13.sp, lineHeight = 19.sp, color = if (error) DlColor.Error else DlColor.TextPrimary),
            maxLines = 8,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun terminalGroupShape(index: Int, count: Int): RoundedCornerShape {
    val r = 22.dp
    return RoundedCornerShape(
        topStart = if (index == 0) r else 0.dp,
        topEnd = if (index == 0) r else 0.dp,
        bottomStart = if (index == count - 1) r else 0.dp,
        bottomEnd = if (index == count - 1) r else 0.dp,
    )
}

@Composable
private fun ToolPill(icon: ImageVector, label: String, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val audit = LocalInteractionAudit.current
    val foreground = if (enabled) DlColor.Accent else DlColor.TextDisabled
    Row(
        modifier.heightIn(min = 32.dp).clip(RoundedCornerShape(8.dp)).background(DlColor.Inset)
            .then(if (enabled) Modifier.clickable(role = Role.Button, onClick = auditedAction(audit, label, block = onClick)) else Modifier)
            .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, Modifier.size(14.dp), tint = foreground)
        Spacer(Modifier.width(5.dp))
        Text(label, style = DlType.Meta.copy(color = foreground, fontWeight = FontWeight.SemiBold), maxLines = 1)
    }
}

@Composable
private fun SaveTargetRow(title: String, detail: String?, selected: Boolean, onClick: () -> Unit) {
    val audit = LocalInteractionAudit.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.RadioButton, onClick = auditedAction(audit, title, "选择保存目标", onClick))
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
