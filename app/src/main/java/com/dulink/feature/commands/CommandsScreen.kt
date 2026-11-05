package com.dulink.feature.commands

import android.content.ClipboardManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import com.dulink.core.commands.*
import com.dulink.core.data.ImportChoice
import com.dulink.core.model.*
import com.dulink.designsystem.*
import kotlinx.coroutines.delay

@Composable
fun CommandsScreen(model: CommandsViewModel, initialType: TransportType?, onBack: () -> Unit, onTest: (String) -> Unit) {
    val sets by model.sets.collectAsStateWithLifecycle()
    val runs by model.runs.collectAsStateWithLifecycle()
    val runner by model.runner.collectAsStateWithLifecycle()
    val feedback by model.feedback.collectAsStateWithLifecycle()
    val preview by model.preview.collectAsStateWithLifecycle()
    val binding by model.binding.collectAsStateWithLifecycle()
    val connection by model.connection.collectAsStateWithLifecycle()
    val gatt by model.gatt.collectAsStateWithLifecycle()
    val draft by model.draft.collectAsStateWithLifecycle()
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var text by rememberSaveable { mutableStateOf<String?>(null) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var editError by rememberSaveable { mutableStateOf("") }
    var type by remember { mutableStateOf(initialType ?: TransportType.CLASSIC_SPP) }
    var write by remember { mutableStateOf<GattPath?>(null) }
    var receive by remember { mutableStateOf<GattPath?>(null) }
    var noResponse by rememberSaveable { mutableStateOf(false) }
    var showBinding by rememberSaveable { mutableStateOf(initialType == TransportType.BLE) }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<CommandSet?>(null) }
    var editCommand by remember { mutableStateOf<Command?>(null) }
    var exportSet by remember { mutableStateOf<CommandSet?>(null) }
    var draftInput by rememberSaveable { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    LaunchedEffect(feedback) {
        if (feedback.isBlank()) return@LaunchedEffect
        // 反馈固定在顶栏下方展示，避免用户滚到列表中部时看不到操作结果。
        notice = feedback
        delay(4000)
        if (notice == feedback) notice = ""
    }
    LaunchedEffect(draft) { draftInput = draft?.payload.orEmpty() }
    // SPP 只有一个 socket，进入指令集页即自动绑定当前会话，省掉一次手动点击。
    LaunchedEffect(initialType, connection.spp, binding) {
        if (initialType != TransportType.CLASSIC_SPP) return@LaunchedEffect
        val link = connection.spp
        if (link is LinkState.Ready && binding?.sessionId != link.sessionId) {
            model.bind(TransportType.CLASSIC_SPP, null, null, false, quiet = true)
        }
    }
    val context = LocalContext.current
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(model::read) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> if (uri != null) exportSet?.let { model.export(uri, it) } }
    val selected = sets.firstOrNull { it.id == selectedId }
    BackHandler(enabled = text != null || selectedId != null) {
        if (text != null) { text = null; editError = "" } else selectedId = null
    }
    val running = runner.phase == "RUNNING"
    val title = when {
        text != null -> if (editing) "编辑指令集 JSON" else "粘贴 JSON"
        selected != null -> "指令集"
        else -> "指令集与序列"
    }
    Column(Modifier.fillMaxSize().background(DlColor.Page)) {
        DlTopBar(
            title = title,
            onBack = {
                if (text != null) { text = null; editError = "" }
                else if (selectedId != null) selectedId = null
                else onBack()
            },
        )
        if (notice.isNotEmpty()) {
            DlNotice(notice, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        }
        if (text != null) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp).padding(top = 12.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                DlNotice("保存前会校验；删除被序列引用的命令需先移除引用。")
                DlTextField(
                    value = text.orEmpty(),
                    onValueChange = { text = it },
                    label = "dulink.commandset/1 JSON",
                    monospace = true,
                    minLines = 12,
                    maxLines = 22,
                )
                if (editError.isNotEmpty()) DlNotice(editError, tone = DlTone.Danger)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DlButton(
                        label = if (editing) "校验并保存" else "校验并预览",
                        onClick = {
                            if (editing) {
                                try {
                                    val decoded = CommandCodec.decode(text.orEmpty())
                                    require(decoded.id == selectedId) { "编辑时不能更改指令集 ID" }
                                    model.save(decoded); text = null
                                } catch (e: Exception) {
                                    editError = e.message.orEmpty()
                                }
                            } else {
                                model.preview(text.orEmpty()); text = null
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                    DlButton("取消", onClick = { text = null }, style = DlButtonStyle.Outline, modifier = Modifier.weight(0.5f))
                }
            }
        } else {
            LazyColumn(
                Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BulkImportActions(
                            model = model,
                            onImported = { set -> selectedId = set.id },
                            modifier = Modifier.weight(2f),
                            onAdvancedImport = { open.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                            onPasteJson = {
                                editing = false
                                text = context.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                            },
                        )
                        DlButton(
                            "运行记录",
                            onClick = { showHistory = !showHistory },
                            style = if (showHistory) DlButtonStyle.Tonal else DlButtonStyle.Outline,
                            leading = HistoryGlyph,
                            dense = true,
                            height = 38.dp,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                runner.record?.let { record ->
                    item {
                        DlCard(contentPadding = PaddingValues(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("序列执行", style = DlType.RowTitle)
                                Spacer(Modifier.weight(1f))
                                DlStatusChip(
                                    label = when (runner.phase) { "RUNNING" -> "运行中"; "PAUSED" -> "已暂停"; "FAILED" -> "失败"; else -> runner.phase },
                                    tone = when (runner.phase) { "RUNNING" -> DlTone.Accent; "PAUSED" -> DlTone.Warning; "FAILED" -> DlTone.Danger; else -> DlTone.Neutral },
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(record.name, style = DlType.Body, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text("步骤 ${runner.step} / ${runner.total} · 尝试 ${runner.attempt}", style = DlType.Caption)
                            if (runner.total > 0) {
                                Spacer(Modifier.height(8.dp))
                                LinearProgressIndicator(
                                    progress = { (runner.step.toFloat() / runner.total).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                                    color = DlColor.Accent,
                                    trackColor = DlColor.Inset,
                                    gapSize = 0.dp,
                                    drawStopIndicator = {},
                                )
                            }
                            if (runner.message.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                Text(runner.message, style = DlType.Meta)
                            }
                            if (running || runner.phase == "PAUSED") {
                                Spacer(Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (running) DlButton("暂停序列", onClick = model::pause, style = DlButtonStyle.Tonal, height = 36.dp)
                                    DlButton("取消序列", onClick = model::cancel, style = DlButtonStyle.Ghost, height = 36.dp)
                                }
                            }
                            if (runner.phase == "PAUSED") {
                                Spacer(Modifier.height(8.dp))
                                Text("自动响应不回填；重发可能重复执行。", style = DlType.Caption)
                                Spacer(Modifier.height(6.dp))
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    DlButton("重试当前步骤", onClick = { model.resume(ResumeChoice.RETRY) }, style = DlButtonStyle.Outline, height = 34.dp)
                                    DlButton("从下一步继续", onClick = { model.resume(ResumeChoice.NEXT) }, style = DlButtonStyle.Outline, height = 34.dp)
                                    DlButton("结束序列", onClick = { model.resume(ResumeChoice.END) }, style = DlButtonStyle.Ghost, height = 34.dp)
                                }
                            }
                            record.attempts.takeLast(3).forEach { AttemptRow(it) }
                        }
                    }
                }
                if (showHistory) {
                    item {
                        Row(Modifier.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("运行记录", style = DlType.RowTitle, modifier = Modifier.weight(1f))
                            Text("最近 100 次", style = DlType.Caption)
                            Spacer(Modifier.width(8.dp))
                            DlButton(
                                "清空",
                                onClick = { confirmClear = true },
                                style = DlButtonStyle.Tonal,
                                leading = ClearGlyph,
                                dense = true,
                                height = 34.dp,
                                enabled = !running && runs.isNotEmpty(),
                            )
                        }
                    }
                    if (runs.isEmpty()) item {
                        Text(
                            "暂无运行记录",
                            style = DlType.Caption,
                            modifier = Modifier.padding(horizontal = 2.dp, vertical = 10.dp),
                        )
                    }
                    items(runs, key = { "run:${it.id}" }) { run ->
                        HistoricalRun(run)
                    }
                }
                item {
                    DlCard {
                        DlRow(
                            "通道绑定",
                            subtitle = binding?.let { "${if (it.type == TransportType.BLE) "BLE" else "SPP"} · 会话 ${it.sessionId}" }
                                ?: if (type == TransportType.CLASSIC_SPP) "SPP 未连接，返回 SPP 页连接后自动绑定" else "未绑定，发送前需绑定当前会话",
                            onClick = { showBinding = !showBinding },
                            showChevron = false,
                            trailing = { DlChevron(showBinding) },
                        )
                        if (showBinding) {
                            Column(Modifier.padding(horizontal = 14.dp).padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    if (type == TransportType.BLE) "需先在 GATT 页订阅接收端点；切换会话后重新绑定。"
                                    else "SPP 使用当前会话，无需选择端点；切换设备后重新进入本页即可。",
                                    style = DlType.Caption,
                                )
                                DlSegmented(
                                    options = listOf("BLE", "SPP"),
                                    selectedIndex = if (type == TransportType.BLE) 0 else 1,
                                    onSelect = { type = if (it == 0) TransportType.BLE else TransportType.CLASSIC_SPP },
                                    monospace = true,
                                )
                                val link = if (type == TransportType.BLE) connection.ble else connection.spp
                                Text(
                                    if (link is LinkState.Ready) "当前会话 ${link.sessionId}：${link.endpoint.displayName ?: link.endpoint.address}" else "通道尚未 Ready，请返回工作页连接",
                                    style = DlType.Meta,
                                )
                                if (type == TransportType.BLE) {
                                    Text("写入端点", style = DlType.Caption)
                                    val writable = gatt.services.flatMap { it.characteristics }.filter { it.properties and 12 != 0 }
                                    if (writable.isEmpty()) Text("暂无可用写入端点", style = DlType.Caption)
                                    writable.forEach { attribute ->
                                        DlRow(
                                            attribute.path.toString(),
                                            monoTitle = true,
                                            value = if (write == attribute.path) "已选" else null,
                                            onClick = { write = attribute.path },
                                            showChevron = false,
                                            minHeight = 42.dp,
                                        )
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(noResponse, { noResponse = it }, colors = CheckboxDefaults.colors(checkedColor = DlColor.Accent, uncheckedColor = DlColor.TextTertiary))
                                        Text("写无响应", style = DlType.Meta)
                                    }
                                    Text("接收端点（已订阅）", style = DlType.Caption)
                                    if (gatt.subscriptions.isEmpty()) Text("暂无已订阅端点", style = DlType.Caption)
                                    gatt.subscriptions.keys.forEach { path ->
                                        DlRow(
                                            path.toString(),
                                            monoTitle = true,
                                            value = if (receive == path) "已选" else null,
                                            onClick = { receive = path },
                                            showChevron = false,
                                            minHeight = 42.dp,
                                        )
                                    }
                                }
                                DlButton("绑定当前会话", onClick = { model.bind(type, write, receive, noResponse) }, enabled = link is LinkState.Ready && !running, modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
                if (selected == null) {
                    if (sets.isEmpty()) item {
                        DlEmptyState(
                            icon = TerminalGlyph,
                            title = "尚无指令集",
                            body = "从 JSON 文件或剪贴板导入，校验后确认保存",
                            actionLabel = "文件导入",
                            onAction = { open.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                        )
                    }
                    items(sets, key = { it.id }) { set ->
                        DlCard {
                            DlRow(
                                set.name,
                                subtitle = "${set.vendor ?: "通用厂商"} · ${set.transportScope ?: "通用传输"} · ${set.commands.size} 指令 / ${set.sequences.size} 序列",
                                onClick = { selectedId = set.id },
                            )
                        }
                    }
                } else {
                    item {
                        DlCard(contentPadding = PaddingValues(14.dp)) {
                            Text(selected.name, style = DlType.DialogTitle)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                DlTag(selected.vendor ?: "通用厂商")
                                DlTag(selected.transportScope ?: "通用传输")
                                Text("${selected.commands.size} 条指令 · ${selected.sequences.size} 组序列", style = DlType.Caption)
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                MiniAction("测试", PlayGlyph, accent = true) { onTest(selected.id) }
                                MiniAction("编辑", EditGlyph) { editing = true; editError = ""; text = CommandCodec.encode(selected) }
                                MiniAction("导出", UploadGlyph) { exportSet = selected; save.launch("${selected.id}.json") }
                                MiniAction("删除", ClearGlyph, danger = true) { confirmDelete = selected }
                            }
                        }
                    }
                    items(selected.commands, key = { "command:${it.id}" }) { command ->
                        DlCard(contentPadding = PaddingValues(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(command.label, style = DlType.RowTitle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Text("${command.encoding} / ${command.lineEnding}", style = DlType.MonoMicro)
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(command.payload.take(160), style = DlType.MonoSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Spacer(Modifier.weight(1f))
                                MiniAction("编辑") { editCommand = command }
                                MiniAction("填入") { model.fill(command) }
                                MiniAction("立即发送", enabled = !running, accent = true) { model.send(selected, command) }
                            }
                        }
                    }
                    if (draft != null) item {
                        DlCard(contentPadding = PaddingValues(12.dp)) {
                            DlTextField(
                                value = draftInput,
                                onValueChange = { draftInput = it },
                                label = "手动输入 · ${draft?.encoding} / ${draft?.lineEnding}",
                                enabled = !running,
                                monospace = true,
                                minLines = 2,
                            )
                            Spacer(Modifier.height(8.dp))
                            DlButton("手动发送输入内容", onClick = { draft?.let { model.send(selected, it.copy(payload = draftInput)) } }, enabled = !running, modifier = Modifier.fillMaxWidth())
                        }
                    }
                    item {
                        Text("序列", style = DlType.RowTitle, modifier = Modifier.padding(top = 6.dp))
                        Text("默认超时停止、不重试；重试可能重复执行。", style = DlType.Caption)
                    }
                    items(selected.sequences, key = { "sequence:${it.id}" }) { sequence ->
                        DlCard(contentPadding = PaddingValues(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(sequence.label, style = DlType.RowTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${sequence.steps.size} 步", style = DlType.Caption)
                                }
                                DlButton(
                                    "开始",
                                    onClick = { model.start(selected, sequence) },
                                    enabled = runner.phase !in listOf("RUNNING", "PAUSED"),
                                    style = DlButtonStyle.Tonal,
                                    height = 34.dp,
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            sequence.steps.forEachIndexed { index, step ->
                                Text(
                                    "${index + 1}. ${step.commandId} · ${step.wait.type} · 重试 ${step.maxRetries} · ${step.onFailure}",
                                    style = DlType.MonoMicro,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    if (confirmClear) {
        DlAlertDialog(
            title = "清空运行记录？",
            onDismiss = { confirmClear = false },
            confirmLabel = "清空",
            danger = true,
            onConfirm = { model.clearHistory(); confirmClear = false },
            dismissLabel = "取消",
            text = {
                Text("将删除本机全部 ${runs.size} 条序列运行记录，不可恢复。", style = DlType.BodySecondary)
                Text("指令集与序列定义不受影响。", style = DlType.Caption)
            },
        )
    }
    preview?.let { set ->
        val conflict = sets.any { it.id == set.id }
        var copyName by remember(set) { mutableStateOf("${set.name} 副本") }
        var update by remember(set) { mutableStateOf(false) }
        DlAlertDialog(
            title = if (update) "确认替换现有指令集？" else "导入预览",
            onDismiss = model::dismissPreview,
            confirmLabel = when { update -> "确认更新"; conflict -> "另存新副本"; else -> "确认导入" },
            onConfirm = { model.import(if (update) ImportChoice.UPDATE else if (conflict) ImportChoice.COPY else ImportChoice.NEW, copyName) },
            dismissLabel = "取消",
            text = {
                Text(set.name, style = DlType.RowTitle)
                Text("ID ${set.id}", style = DlType.MonoSmall)
                Text("${set.commands.size} 指令 / ${set.sequences.size} 序列 · ${set.transportScope ?: "通用传输"}", style = DlType.Caption)
                if (conflict) {
                    DlNotice("ID 已存在；默认另存副本，更新会覆盖原内容。", tone = DlTone.Warning)
                    DlTextField(value = copyName, onValueChange = { copyName = it }, label = "副本名称")
                    Text(
                        if (update) "改为另存副本" else "改为更新现有指令集",
                        style = DlType.Caption.copy(color = DlColor.Accent, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium),
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(role = Role.Button) { update = !update }.padding(vertical = 4.dp),
                    )
                }
            },
        )
    }
    confirmDelete?.let { set ->
        DlAlertDialog(
            title = "删除指令集？",
            onDismiss = { confirmDelete = null },
            confirmLabel = "删除",
            confirmEnabled = true,
            danger = true,
            onConfirm = { model.delete(set.id); confirmDelete = null; selectedId = null },
            dismissLabel = "取消",
            text = {
                Text("「${set.name}」", style = DlType.RowTitle, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("命令及序列将一并删除，已有运行记录保留。", style = DlType.BodySecondary)
            },
        )
    }
    editCommand?.let { command ->
        var label by remember(command) { mutableStateOf(command.label) }
        var payload by remember(command) { mutableStateOf(command.payload) }
        var encoding by remember(command) { mutableStateOf(command.encoding) }
        var ending by remember(command) { mutableStateOf(command.lineEnding) }
        var error by remember(command) { mutableStateOf("") }
        DlAlertDialog(
            title = "编辑单条指令",
            onDismiss = { editCommand = null },
            confirmLabel = "保存",
            onConfirm = {
                try {
                    val set = requireNotNull(selected)
                    val updated = set.copy(commands = set.commands.map { if (it.id == command.id) it.copy(label = label, payload = payload, encoding = encoding, lineEnding = ending) else it })
                    CommandCodec.validate(updated); model.save(updated); editCommand = null
                } catch (e: Exception) {
                    error = e.message.orEmpty()
                }
            },
            dismissLabel = "取消",
            text = {
                DlTextField(value = label, onValueChange = { label = it }, label = "名称")
                DlTextField(value = payload, onValueChange = { payload = it }, label = "有效负载", monospace = true, minLines = 2)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    InputEncoding.entries.forEach { mode ->
                        DlFilterPill(encodingShort(mode), encoding == mode.name, { encoding = mode.name })
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    LineEnding.entries.forEach { mode ->
                        DlFilterPill(if (mode == LineEnding.NONE) "无换行" else mode.name, ending == mode.name, { ending = mode.name })
                    }
                }
                if (error.isNotEmpty()) DlNotice(error, tone = DlTone.Danger)
                MiniAction("删除此指令", ClearGlyph, danger = true, enabled = selected?.commands?.size != 1) {
                    val set = selected ?: return@MiniAction
                    if (set.sequences.any { s -> s.steps.any { it.commandId == command.id } }) {
                        error = "指令被序列引用，请先编辑序列步骤移除引用"
                    } else {
                        model.save(set.copy(commands = set.commands.filterNot { it.id == command.id }))
                        editCommand = null
                    }
                }
            },
        )
    }
}

private fun encodingShort(value: InputEncoding) = when (value) {
    InputEncoding.HEX -> "HEX"
    InputEncoding.ASCII -> "ASCII"
    InputEncoding.UTF8 -> "UTF-8"
}

@Composable
private fun MiniAction(    label: String,
    icon: ImageVector? = null,
    danger: Boolean = false,
    enabled: Boolean = true,
    accent: Boolean = false,
    onClick: () -> Unit,
) {
    val fg = when {
        !enabled -> DlColor.TextDisabled
        danger -> DlColor.Error
        accent -> DlColor.Accent
        else -> DlColor.TextSecondary
    }
    Row(
        Modifier.clip(RoundedCornerShape(7.dp))
            .background(if (danger) DlColor.ErrorSubtle else if (accent) DlColor.AccentSubtle else DlColor.Inset)
            .then(if (enabled) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(13.dp), tint = fg)
            Spacer(Modifier.width(4.dp))
        }
        Text(label, style = DlType.Caption.copy(color = fg, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium, fontFamily = FontFamily.Default), maxLines = 1)
    }
}

@Composable
private fun HistoricalRun(run: RunRecord) {
    var expanded by rememberSaveable(run.id) { mutableStateOf(false) }
    DlCard {
        DlRow(
            run.name,
            subtitle = "${run.attempts.size} 次尝试",
            value = run.status,
            onClick = { expanded = !expanded },
            showChevron = false,
            trailing = { DlChevron(expanded) },
        )
        if (expanded) {
            Column(Modifier.padding(horizontal = 14.dp).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (run.message.isNotEmpty()) Text(run.message, style = DlType.Meta)
                run.attempts.forEach { AttemptRow(it) }
            }
        }
    }
}

@Composable
private fun AttemptRow(record: AttemptRecord) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("步骤 ${record.step} · 尝试 ${record.attempt}", style = DlType.Caption)
            Spacer(Modifier.width(6.dp))
            DlTag(record.status, tone = if (record.status == "OK") DlTone.Success else DlTone.Danger)
            Spacer(Modifier.weight(1f))
            Text("${record.elapsedMs} ms", style = DlType.MonoMicro)
        }
        Text("TX ${record.payloadHex}", style = DlType.MonoMicro, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("RX ${record.responseHex}${if (record.truncated) "（已截断）" else ""}", style = DlType.MonoMicro, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (record.responseSource.isNotEmpty()) Text(record.responseSource, style = DlType.MonoMicro, maxLines = 1)
        if (record.message.isNotEmpty()) Text(record.message, style = DlType.Caption)
    }
}
