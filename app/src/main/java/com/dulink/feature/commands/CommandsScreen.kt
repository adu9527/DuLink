package com.dulink.feature.commands

import android.content.ClipboardManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dulink.core.commands.*
import com.dulink.core.data.ImportChoice
import com.dulink.core.model.*
import com.dulink.designsystem.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun CommandsScreen(model: CommandsViewModel, initialType: TransportType?, onBack: () -> Unit, rootTab: Boolean = false, onTest: (String) -> Unit) {
    val sets by model.sets.collectAsStateWithLifecycle()
    val runner by model.runner.collectAsStateWithLifecycle()
    val feedback by model.feedback.collectAsStateWithLifecycle()
    val preview by model.preview.collectAsStateWithLifecycle()
    val draft by model.draft.collectAsStateWithLifecycle()
    val audit = LocalInteractionAudit.current
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var text by rememberSaveable { mutableStateOf<String?>(null) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var editError by rememberSaveable { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf<CommandSet?>(null) }
    // 多选删除模式：点顶部"删除"进入，勾选后一次批量删除。
    var selectMode by rememberSaveable { mutableStateOf(false) }
    val checkedIds = remember { mutableStateListOf<String>() }
    var confirmBatchDelete by remember { mutableStateOf(false) }
    var editCommand by remember { mutableStateOf<Command?>(null) }
    var exportSet by remember { mutableStateOf<CommandSet?>(null) }
    var draftInput by rememberSaveable { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    LaunchedEffect(feedback) {
        if (feedback.isBlank()) return@LaunchedEffect
        // 反馈固定在顶栏下方展示，避免用户滚到列表中部时看不到操作结果。
        notice = feedback
        delay(4000)
        if (notice == feedback) notice = ""
    }
    LaunchedEffect(draft) { draftInput = draft?.payload.orEmpty() }
    val context = LocalContext.current
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(model::read) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> if (uri != null) exportSet?.let { model.export(uri, it) } }
    val selected = sets.firstOrNull { it.id == selectedId }
    BackHandler(enabled = text != null || selectedId != null || selectMode) {
        when {
            text != null -> { text = null; editError = "" }
            selectedId != null -> selectedId = null
            else -> { selectMode = false; checkedIds.clear() }
        }
    }
    val running = runner.phase == "RUNNING"
    val title = when {
        text != null -> if (editing) "编辑指令集 JSON" else "粘贴 JSON"
        selected != null -> "产测序列"
        selectMode -> "选择要删除的指令集"
        else -> "产测序列"
    }
    val isMainList = text == null && selected == null && !selectMode
    Column(Modifier.fillMaxSize().background(DlColor.Page)) {
        if (isMainList) {
            if (rootTab) {
                Spacer(Modifier.height(4.dp))
                DlLargeTitle(title)
            } else {
                DlNavBar(onBack = onBack)
                Spacer(Modifier.height(2.dp))
                DlLargeTitle(title)
            }
        } else {
            DlTopBar(
                title = title,
                onBack = {
                    when {
                        text != null -> { text = null; editError = "" }
                        selectedId != null -> selectedId = null
                        selectMode -> { selectMode = false; checkedIds.clear() }
                        else -> onBack()
                    }
                },
            )
        }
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
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = if (rootTab) 128.dp else 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    if (selectMode) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DlButton(
                                "全选",
                                onClick = {
                                    if (checkedIds.size == sets.size) checkedIds.clear()
                                    else { checkedIds.clear(); sets.forEach { checkedIds.add(it.id) } }
                                },
                                style = DlButtonStyle.Outline,
                                dense = true,
                                height = 38.dp,
                                modifier = Modifier.weight(1f),
                            )
                            DlButton(
                                "删除所选 ${checkedIds.size}",
                                onClick = { confirmBatchDelete = true },
                                style = DlButtonStyle.Danger,
                                enabled = checkedIds.isNotEmpty(),
                                dense = true,
                                height = 38.dp,
                                modifier = Modifier.weight(2f),
                            )
                            DlButton(
                                "取消",
                                onClick = { selectMode = false; checkedIds.clear() },
                                style = DlButtonStyle.Ghost,
                                dense = true,
                                height = 38.dp,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    } else {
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
                                "删除",
                                onClick = { selectMode = true; checkedIds.clear() },
                                style = DlButtonStyle.Danger,
                                leading = ClearGlyph,
                                dense = true,
                                height = 42.dp,
                                modifier = Modifier.weight(1f),
                            )
                        }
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
                if (selected == null) {
                    if (sets.isEmpty()) item {
                        DlEmptyState(
                            icon = TerminalGlyph,
                            title = "尚无产测序列",
                            body = "从 JSON 文件或剪贴板导入，校验后确认保存",
                            actionLabel = "文件导入",
                            onAction = { open.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                        )
                    }
                    if (sets.isNotEmpty()) item(key = "sets-card") {
                        DlCard {
                            sets.forEachIndexed { index, set ->
                                if (selectMode) {
                                    SelectableSetRow(
                                        title = set.name,
                                        subtitle = "${set.vendor ?: "通用厂商"} · ${set.commands.size} 指令 / ${set.sequences.size} 序列",
                                        checked = set.id in checkedIds,
                                        onToggle = {
                                            if (set.id in checkedIds) checkedIds.remove(set.id) else checkedIds.add(set.id)
                                        },
                                    )
                                } else {
                                    // 左滑露出红色删除按钮；点按钮弹确认框，与"删除"入口共用同一确认流程。
                                    SwipeToDeleteRow(onDelete = { confirmDelete = set }) {
                                        CommandSetRow(
                                            title = set.name,
                                            subtitle = "${set.vendor ?: "通用厂商"} · ${set.transportScope ?: "通用传输"} · ${set.commands.size} 指令 / ${set.sequences.size} 序列",
                                        ) { selectedId = set.id }
                                    }
                                }
                                if (index != sets.lastIndex) DlDivider(startPadding = if (selectMode) 16.dp else 62.dp)
                            }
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
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(role = Role.Button) { audit("导入冲突", if (update) "改为另存副本" else "改为更新现有指令集"); update = !update }.padding(vertical = 4.dp),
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
    if (confirmBatchDelete) {
        DlAlertDialog(
            title = "删除所选指令集？",
            onDismiss = { confirmBatchDelete = false },
            confirmLabel = "删除 ${checkedIds.size} 组",
            danger = true,
            onConfirm = {
                model.deleteMany(checkedIds.toList())
                selectMode = false; checkedIds.clear(); confirmBatchDelete = false
            },
            dismissLabel = "取消",
            text = {
                Text("命令及序列将一并删除，已有运行记录保留。", style = DlType.BodySecondary)
                checkedIds.take(6).forEach { id ->
                    sets.firstOrNull { it.id == id }?.let {
                        Text("· ${it.name}", style = DlType.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (checkedIds.size > 6) Text("…以及另外 ${checkedIds.size - 6} 组", style = DlType.Caption)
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

/** 左滑露出的删除按钮宽度。 */
private val SwipeRevealWidth = 84.dp

/**
 * 左滑删除行：按住卡片向左拖动露出红色删除按钮，点按钮触发删除，未拖过半程松手自动弹回。
 * 只响应水平拖拽，不影响 LazyColumn 的纵向滚动。
 */
@Composable
private fun SwipeToDeleteRow(onDelete: () -> Unit, content: @Composable () -> Unit) {
    val audit = LocalInteractionAudit.current
    val revealPx = with(LocalDensity.current) { SwipeRevealWidth.toPx() }
    val offsetX = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    fun settle() {
        scope.launch {
            val target = if (offsetX.value < -revealPx / 2) -revealPx else 0f
            offsetX.animateTo(target, tween(180))
        }
    }
    Box(Modifier.fillMaxWidth()) {
        // 背景：卡片左移后右侧露出的删除按钮。
        Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
            Row(
                Modifier.fillMaxHeight().width(SwipeRevealWidth)
                    .clip(RoundedCornerShape(DlDimen.CardCorner))
                    .background(DlColor.ErrorSubtle)
                    .clickable(role = Role.Button) {
                        audit("指令集", "左滑删除")
                        scope.launch { offsetX.animateTo(0f, tween(160)) }
                        onDelete()
                    },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(ClearGlyph, null, Modifier.size(15.dp), tint = DlColor.Error)
                Spacer(Modifier.width(4.dp))
                Text("删除", style = DlType.Meta.copy(color = DlColor.Error, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium))
            }
        }
        // 前景卡片：跟随手势左移。
        Box(
            Modifier.offset { IntOffset(offsetX.value.roundToInt(), 0) }
                .pointerInput(revealPx) {
                    detectHorizontalDragGestures(
                        onDragEnd = { if (offsetX.value < -revealPx / 2) audit("指令集", "左滑露出删除"); settle() },
                        onDragCancel = { settle() },
                    ) { change, dragAmount ->
                        val current = offsetX.value
                        val next = (current + dragAmount).coerceIn(-revealPx, 0f)
                        if (dragAmount < 0f || current < 0f) {
                            change.consume()
                            scope.launch { offsetX.snapTo(next) }
                        }
                    }
                },
        ) { content() }
    }
}

/** 指令集列表行：34pt 图标 tile + 标题 + 13pt 副标题 + 细箭头。 */
@Composable
private fun CommandSetRow(title: String, subtitle: String, onClick: () -> Unit) {
    val audit = LocalInteractionAudit.current
    Row(
        Modifier.fillMaxWidth().background(DlColor.Card).clickable(role = Role.Button, onClick = auditedAction(audit, title, "选择指令集", onClick))
            .heightIn(min = 66.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DlIconTile(ListGlyph, DlTiles.Indigo, size = 34.dp, corner = 9.dp, iconSize = 19.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = DlType.RowTitle.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(1.dp))
            Text(subtitle, style = DlType.RowMeta, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(ChevronRightGlyph, null, Modifier.size(13.dp), tint = DlColor.TextTertiary)
    }
}

/** 多选删除模式下的指令集行：勾选框 + 名称，整行可点切换选中。 */
@Composable
private fun SelectableSetRow(title: String, subtitle: String, checked: Boolean, onToggle: () -> Unit) {
    val audit = LocalInteractionAudit.current
    DlRow(
        title,
        subtitle = subtitle,
        onClick = { audit(title, "选择指令集"); onToggle() },
        leading = {
            Checkbox(checked, onCheckedChange = { audit(title, if (checked) "取消勾选" else "勾选"); onToggle() }, colors = CheckboxDefaults.colors(checkedColor = DlColor.Accent, uncheckedColor = DlColor.TextTertiary))
        },
    )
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
    val audit = LocalInteractionAudit.current
    Row(
        Modifier.clip(RoundedCornerShape(7.dp))
            .background(if (danger) DlColor.ErrorSubtle else if (accent) DlColor.AccentSubtle else DlColor.Inset)
            .then(if (enabled) Modifier.clickable(role = Role.Button, onClick = auditedAction(audit, label, block = onClick)) else Modifier)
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
