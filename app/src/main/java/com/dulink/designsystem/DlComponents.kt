package com.dulink.designsystem

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class DlTone { Neutral, Accent, Success, Warning, Danger }

enum class DlButtonStyle { Primary, Tonal, Outline, Ghost, Danger }

@Composable
private fun toneForeground(tone: DlTone): Color = when (tone) {
    DlTone.Neutral -> DlColor.TextSecondary
    DlTone.Accent -> DlColor.Accent
    DlTone.Success -> DlColor.Connected
    DlTone.Warning -> DlColor.Warning
    DlTone.Danger -> DlColor.Error
}

@Composable
private fun toneBackground(tone: DlTone): Color = when (tone) {
    DlTone.Neutral -> DlColor.Inset
    DlTone.Accent -> DlColor.AccentSubtle
    DlTone.Success -> DlColor.SuccessSubtle
    DlTone.Warning -> DlColor.WarningSubtle
    DlTone.Danger -> DlColor.ErrorSubtle
}

/** 统一 56dp 顶栏：返回、17sp 标题、右侧动作；底部一条发丝线。 */
@Composable
fun DlTopBar(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Column(modifier.fillMaxWidth().background(DlColor.Card)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = DlDimen.TopBarHeight).padding(start = if (onBack != null) 4.dp else 16.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                DlIconButton(BackGlyph, "返回", onBack, iconSize = 22.dp)
            }
            Column(Modifier.weight(1f).padding(start = if (onBack != null) 2.dp else 0.dp)) {
                Text(title, style = DlType.TopBarTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                subtitle?.let { Text(it, style = DlType.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            Row(verticalAlignment = Alignment.CenterVertically, content = actions)
        }
        HorizontalDivider(color = DlColor.Divider, thickness = 0.5.dp)
    }
}

/** 无返回的一级页面标题。 */
@Composable
fun DlPageTitle(text: String, modifier: Modifier = Modifier, trailing: (@Composable RowScope.() -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = DlDimen.PagePadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = DlType.PageTitle, modifier = Modifier.weight(1f))
        if (trailing != null) Row(verticalAlignment = Alignment.CenterVertically, content = trailing)
    }
}

@Composable
fun DlSectionLabel(text: String, modifier: Modifier = Modifier, trailing: String? = null) {
    Row(
        modifier.fillMaxWidth().padding(top = 20.dp, bottom = 8.dp).padding(start = 2.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = DlType.Meta.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium),
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) Text(trailing, style = DlType.MonoSmall)
    }
}

@Composable
fun DlCard(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    color: Color = DlColor.Card,
    shape: RoundedCornerShape = RoundedCornerShape(DlDimen.CardCorner),
    content: @Composable ColumnScope.() -> Unit,
) {
    // 0.5dp 描边替代"只靠阴影"，保证浅色白卡与深色暗卡在强光下都有清晰轮廓。
    Surface(
        modifier.fillMaxWidth(),
        color = color,
        shape = shape,
        border = BorderStroke(0.5.dp, DlColor.CardBorder),
    ) {
        Column(Modifier.padding(contentPadding), content = content)
    }
}

@Composable
fun DlDivider(modifier: Modifier = Modifier, startPadding: Dp = 0.dp) {
    HorizontalDivider(
        modifier = modifier.padding(start = startPadding),
        color = DlColor.Divider,
        thickness = 0.5.dp,
    )
}

/**
 * 通用设置行：标题、可选副标题、右侧当前值/动作与箭头。
 * 行高最小 52dp，保持 48dp 以上点击热区。
 */
@Composable
fun DlRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    value: String? = null,
    onClick: (() -> Unit)? = null,
    showChevron: Boolean = onClick != null,
    minHeight: Dp = DlDimen.RowMin,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    danger: Boolean = false,
    monoTitle: Boolean = false,
) {
    val audit = LocalInteractionAudit.current
    Row(
        modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = auditedAction(audit, title, block = onClick)) else Modifier)
            .heightIn(min = minHeight)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading?.let { Box(Modifier.padding(end = 12.dp)) { it() } }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = if (monoTitle) DlType.Mono.copy(color = if (danger) DlColor.Error else DlColor.TextPrimary, fontSize = 13.sp)
                else DlType.RowTitle.copy(color = if (danger) DlColor.Error else DlColor.TextPrimary),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(subtitle, style = DlType.RowMeta, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (value != null) {
            Text(value, style = DlType.RowMeta.copy(color = if (danger) DlColor.Error else DlColor.TextSecondary), modifier = Modifier.padding(start = 12.dp))
        }
        trailing?.invoke()
        if (showChevron) {
            Icon(
                ChevronRightGlyph,
                null,
                modifier = Modifier.padding(start = 8.dp).size(16.dp),
                tint = if (danger) DlColor.Error else DlColor.TextTertiary,
            )
        }
    }
}

@Composable
fun DlStatusChip(label: String, modifier: Modifier = Modifier, tone: DlTone = DlTone.Neutral, dot: Boolean = true) {
    Row(
        modifier.clip(RoundedCornerShape(7.dp)).background(toneBackground(tone)).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot) {
            Box(Modifier.size(5.dp).background(toneForeground(tone), CircleShape))
            Spacer(Modifier.width(5.dp))
        }
        Text(
            label,
            style = DlType.Micro.copy(color = toneForeground(tone), fontSize = 11.sp, letterSpacing = 0.1.sp),
            maxLines = 1,
        )
    }
}

/**
 * 小标签。`filled = true` 用状态色实心底 + 反色文字，
 * 只留给"当前生效"的状态（如已连接），静态标签仍用浅底，避免层级混淆。
 */
@Composable
fun DlTag(text: String, modifier: Modifier = Modifier, tone: DlTone = DlTone.Neutral, filled: Boolean = false) {
    Text(
        text,
        modifier = modifier.clip(RoundedCornerShape(5.dp))
            .background(if (filled) toneForeground(tone) else toneBackground(tone))
            .padding(horizontal = if (filled) 7.dp else 6.dp, vertical = 2.dp),
        style = DlType.Micro.copy(
            color = if (filled) DlColor.Card else toneForeground(tone),
            fontSize = if (filled) 10.5.sp else 10.sp,
            letterSpacing = 0.15.sp,
            fontWeight = if (filled) androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Medium,
        ),
        maxLines = 1,
    )
}

@Composable
fun DlButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: DlButtonStyle = DlButtonStyle.Primary,
    enabled: Boolean = true,
    leading: ImageVector? = null,
    height: Dp = 48.dp,
    dense: Boolean = false,
) {
    val audit = LocalInteractionAudit.current
    val background = when (style) {
        DlButtonStyle.Primary -> DlColor.AccentFill
        DlButtonStyle.Tonal -> DlColor.AccentSubtle
        DlButtonStyle.Outline -> Color.Transparent
        DlButtonStyle.Ghost -> Color.Transparent
        DlButtonStyle.Danger -> DlColor.ErrorSubtle
    }
    val foreground = when (style) {
        DlButtonStyle.Primary -> DlColor.OnAccentFill
        DlButtonStyle.Tonal -> DlColor.Accent
        DlButtonStyle.Outline, DlButtonStyle.Ghost -> DlColor.TextPrimary
        DlButtonStyle.Danger -> DlColor.Error
    }
    val shape = RoundedCornerShape(DlDimen.ControlCorner)
    val alpha = if (enabled) 1f else 0.42f
    Row(
        modifier.heightIn(min = height).clip(shape).background(background.copy(alpha = background.alpha * alpha))
            .then(if (style == DlButtonStyle.Outline) Modifier.border(1.dp, DlColor.Divider.copy(alpha = alpha), shape) else Modifier)
            .then(if (enabled) Modifier.clickable(role = Role.Button, onClick = auditedAction(audit, label, block = onClick)) else Modifier)
            .padding(horizontal = if (dense) 10.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (leading != null) {
            Icon(leading, null, Modifier.size(if (dense) 15.dp else 18.dp), tint = foreground.copy(alpha = alpha))
            Spacer(Modifier.width(if (dense) 5.dp else 7.dp))
        }
        Text(
            label,
            style = DlType.Button.copy(color = foreground.copy(alpha = alpha), fontSize = if (dense) 12.5.sp else 13.5.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun DlIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = DlColor.TextSecondary,
    size: Dp = DlDimen.IconButton,
    iconSize: Dp = 20.dp,
    enabled: Boolean = true,
) {
    val audit = LocalInteractionAudit.current
    Box(
        modifier.size(size).clip(CircleShape)
            .then(if (enabled) Modifier.clickable(role = Role.Button, onClick = auditedAction(audit, contentDescription, block = onClick)) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription, Modifier.size(iconSize), tint = if (enabled) tint else DlColor.TextDisabled)
    }
}

@Composable
fun DlChevron(expanded: Boolean, modifier: Modifier = Modifier, contentDescription: String? = null, tint: Color = DlColor.TextTertiary) {
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, tween(180), label = "chevron")
    Icon(ChevronDownGlyph, contentDescription, modifier.size(16.dp).rotate(rotation), tint = tint)
}

@Composable
fun DlSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "搜索名称或 MAC 地址",
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(DlDimen.ControlCorner)
    Row(
        modifier.fillMaxWidth().heightIn(min = 42.dp).clip(shape)
            .background(DlColor.Inset)
            .then(if (focused) Modifier.border(1.dp, DlColor.Accent.copy(alpha = 0.7f), shape) else Modifier)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(SearchGlyph, null, Modifier.size(17.dp), tint = DlColor.TextTertiary)
        Spacer(Modifier.width(9.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.weight(1f),
            enabled = enabled,
            singleLine = true,
            textStyle = DlType.Body.copy(color = DlColor.TextPrimary),
            cursorBrush = SolidColor(DlColor.Accent),
            interactionSource = interaction,
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text(placeholder, style = DlType.Body.copy(color = DlColor.TextTertiary), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    inner()
                }
            },
        )
        if (value.isNotEmpty()) {
            Spacer(Modifier.width(6.dp))
            DlIconButton(CloseGlyph, "清除搜索", { onValueChange("") }, size = 28.dp, iconSize = 15.dp, tint = DlColor.TextTertiary)
        }
    }
}

@Composable
fun DlFilterPill(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val audit = LocalInteractionAudit.current
    val bg by animateColorAsState(if (selected) DlColor.AccentSubtle else DlColor.Inset, tween(150), label = "pillBg")
    val fg by animateColorAsState(if (selected) DlColor.Accent else DlColor.TextSecondary, tween(150), label = "pillFg")
    Box(
        modifier.heightIn(min = 32.dp).clip(RoundedCornerShape(8.dp)).background(bg)
            .then(if (enabled) Modifier.clickable(role = Role.RadioButton, onClick = auditedAction(audit, text, "选择筛选", onClick)) else Modifier)
            .padding(horizontal = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = DlType.Meta.copy(color = if (enabled) fg else DlColor.TextDisabled, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium), maxLines = 1)
    }
}

/** 分段选择：容器浅底、选中项强调浅底 + 强调色文字；最低 36dp。 */
@Composable
fun DlSegmented(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = 38.dp,
    monospace: Boolean = true,
) {
    val audit = LocalInteractionAudit.current
    Row(
        modifier.clip(RoundedCornerShape(9.dp)).background(DlColor.Inset).padding(3.dp).selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            val bg by animateColorAsState(if (selected) DlColor.AccentSubtle else Color.Transparent, tween(150), label = "segBg")
            val fg by animateColorAsState(if (selected) DlColor.Accent else DlColor.TextSecondary, tween(150), label = "segFg")
            Box(
                Modifier.weight(1f).heightIn(min = height - 6.dp).clip(RoundedCornerShape(7.dp)).background(bg)
                    .selectable(selected, enabled = enabled, role = Role.RadioButton) { audit(label, "选择选项"); onSelect(index) }
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = DlType.Meta.copy(
                        color = if (enabled) fg else DlColor.TextDisabled,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                        fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
                        fontSize = 12.sp,
                    ),
                    maxLines = 1,
                )
            }
        }
    }
}

/** 44dp 顶部分段标签，选中项带 2dp 强调下划线。 */
@Composable
fun DlTabRow(tabs: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val audit = LocalInteractionAudit.current
    Column(modifier.fillMaxWidth().background(DlColor.Card)) {
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            tabs.forEachIndexed { index, label ->
                val selected = index == selectedIndex
                Column(
                    Modifier.weight(1f).fillMaxHeight().clickable(role = Role.Tab) { audit(label, "切换页签"); onSelect(index) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        label,
                        style = DlType.RowTitle.copy(
                            color = if (selected) DlColor.TextPrimary else DlColor.TextSecondary,
                            fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Medium,
                        ),
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(6.dp))
                    Box(
                        Modifier.widthIn(min = 22.dp).height(2.dp)
                            .clip(RoundedCornerShape(1.dp))
                            .background(if (selected) DlColor.Accent else Color.Transparent),
                    )
                }
            }
        }
        HorizontalDivider(color = DlColor.Divider, thickness = 0.5.dp)
    }
}

@Composable
fun DlEmptyState(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    body: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 44.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(DlColor.Inset), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(22.dp), tint = DlColor.TextTertiary)
        }
        Spacer(Modifier.height(14.dp))
        Text(title, style = DlType.RowTitle, textAlign = TextAlign.Center)
        if (body != null) {
            Spacer(Modifier.height(5.dp))
            Text(body, style = DlType.Meta, textAlign = TextAlign.Center)
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onAction, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                Text(actionLabel, style = DlType.Button, color = DlColor.Accent)
            }
        }
    }
}

/** 带选中态、等宽数据与状态点的“数据块”，用于日志详情与原始数据。 */
@Composable
fun DlCodeBlock(text: String, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) {
    SelectionContainer {
        Text(
            text,
            modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(DlColor.CardMuted).padding(10.dp),
            style = DlType.MonoSmall.copy(lineHeight = 17.sp),
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 统一输入框：浅色填充、1dp 发丝描边、聚焦强调色、可选等宽数据。 */
@Composable
fun DlTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    monospace: Boolean = false,
    enabled: Boolean = true,
    isError: Boolean = false,
    supportingText: String? = null,
    minLines: Int = 1,
    maxLines: Int = 4,
    singleLine: Boolean = false,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    androidx.compose.material3.OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        isError = isError,
        singleLine = singleLine,
        minLines = minLines,
        maxLines = maxLines,
        shape = RoundedCornerShape(DlDimen.ControlCorner),
        textStyle = DlType.Body.copy(fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default),
        label = label?.let { { Text(it, style = DlType.Caption) } },
        placeholder = placeholder?.let { { Text(it, style = DlType.Body.copy(color = DlColor.TextTertiary)) } },
        supportingText = supportingText?.let { { Text(it, style = DlType.Caption.copy(color = if (isError) DlColor.Error else DlColor.TextTertiary)) } },
        trailingIcon = trailingIcon,
        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
            focusedBorderColor = DlColor.Accent,
            unfocusedBorderColor = DlColor.Divider,
            disabledBorderColor = DlColor.Divider,
            focusedContainerColor = DlColor.CardMuted,
            unfocusedContainerColor = DlColor.CardMuted,
            disabledContainerColor = DlColor.CardMuted,
            cursorColor = DlColor.Accent,
            focusedTextColor = DlColor.TextPrimary,
            unfocusedTextColor = DlColor.TextPrimary,
            focusedLabelColor = DlColor.Accent,
            unfocusedLabelColor = DlColor.TextTertiary,
            errorBorderColor = DlColor.Error,
        ),
    )
}

/**
 * 统一弹窗：18sp 标题、圆角 22、按钮走强调色或危险色。
 *
 * `text` 内部已经是 `Column(verticalScroll)`；调用方不要再嵌套 verticalScroll 或 LazyColumn，
 * 否则内层会以无限高度约束测量并抛 IllegalStateException。
 */
@Composable
fun DlAlertDialog(
    title: String,
    onDismiss: () -> Unit,
    confirmLabel: String,
    onConfirm: () -> Unit,
    dismissLabel: String? = "取消",
    confirmEnabled: Boolean = true,
    danger: Boolean = false,
    text: @Composable ColumnScope.() -> Unit,
) {
    val audit = LocalInteractionAudit.current
    androidx.compose.runtime.DisposableEffect(title) { audit(title, "打开弹窗"); onDispose {} }
    AlertDialog(
        onDismissRequest = auditedAction(audit, title, "关闭弹窗", onDismiss),
        shape = RoundedCornerShape(22.dp),
        containerColor = DlColor.Card,
        titleContentColor = DlColor.TextPrimary,
        textContentColor = DlColor.TextSecondary,
        tonalElevation = 0.dp,
        title = { Text(title, style = DlType.DialogTitle) },
        text = {
            CompositionLocalProvider(LocalContentColor provides DlColor.TextSecondary) {
                Column(Modifier.verticalScroll(rememberScrollState())) { text() }
            }
        },
        confirmButton = {
            TextButton(onClick = auditedAction(audit, "$title · $confirmLabel", block = onConfirm), enabled = confirmEnabled) {
                Text(confirmLabel, style = DlType.Button.copy(color = when { !confirmEnabled -> DlColor.TextDisabled; danger -> DlColor.Error; else -> DlColor.Accent }))
            }
        },
        dismissButton = if (dismissLabel != null) {
            { TextButton(onClick = auditedAction(audit, "$title · $dismissLabel", block = onDismiss)) { Text(dismissLabel, style = DlType.Button.copy(color = DlColor.TextSecondary)) } }
        } else null,
    )
}

/** 统一底部弹层：24 圆角、6dp 拖拽条、18sp 标题、20dp 内边距。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DlSheet(onDismiss: () -> Unit, title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val audit = LocalInteractionAudit.current
    androidx.compose.runtime.DisposableEffect(title) { audit(title ?: "底部面板", "打开面板"); onDispose {} }
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = auditedAction(audit, title ?: "底部面板", "关闭面板", onDismiss),
        sheetState = state,
        containerColor = DlColor.Card,
        contentColor = DlColor.TextPrimary,
        scrimColor = DlColor.Scrim,
        tonalElevation = 0.dp,
        dragHandle = {
            Box(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(width = 32.dp, height = 4.dp).clip(CircleShape).background(DlColor.Divider))
            }
        },
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp)) {
            if (title != null) {
                Text(title, style = DlType.DialogTitle, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
            }
            content()
        }
    }
}

@Composable
fun DlSheetAction(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    danger: Boolean = false,
    showChevron: Boolean = true,
    onClick: () -> Unit,
) {
    val fg = if (danger) DlColor.Error else DlColor.TextPrimary
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 52.dp).padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(32.dp).clip(RoundedCornerShape(9.dp))
                .background(if (danger) DlColor.ErrorSubtle else DlColor.Inset),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, Modifier.size(17.dp), tint = if (danger) DlColor.Error else DlColor.TextSecondary) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = DlType.RowTitle.copy(color = fg), maxLines = 1)
            if (subtitle != null) Text(subtitle, style = DlType.Caption, maxLines = 1)
        }
        if (showChevron) Icon(ChevronRightGlyph, null, Modifier.size(15.dp), tint = DlColor.TextTertiary)
    }
}

/** 紧凑的信息提示条，用于连接错误、权限与后续版本说明。 */
@Composable
fun DlNotice(text: String, modifier: Modifier = Modifier, tone: DlTone = DlTone.Neutral) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(toneBackground(tone)).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(if (tone == DlTone.Danger) AlertGlyph else InfoGlyph, null, Modifier.padding(top = 1.dp).size(15.dp), tint = toneForeground(tone))
        Spacer(Modifier.width(8.dp))
        Text(text, style = DlType.Meta.copy(color = if (tone == DlTone.Neutral) DlColor.TextSecondary else toneForeground(tone), lineHeight = 18.sp))
    }
}

/**
 * 紧凑浮层提示：深色底、最多三行、右上角可关闭。
 *
 * 比 Material 默认 Snackbar 更窄更矮，避免在字节终端和测试模式里遮挡输入区与指令网格；
 * 只用于错误、未连接等需要即时告知的信息，成功动作不再弹层。
 */
@Composable
fun DlSnackbar(message: String, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(10.dp)).background(DlColor.SnackBarBg),
    ) {
        Text(
            message,
            modifier = Modifier.padding(start = 12.dp, end = 26.dp, top = 7.dp, bottom = 7.dp),
            style = DlType.Meta.copy(color = DlColor.SnackBarText, fontSize = 12.sp, lineHeight = 16.sp),
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        DlIconButton(
            CloseGlyph,
            "关闭提示",
            onDismiss,
            modifier = Modifier.align(Alignment.TopEnd).padding(2.dp),
            size = 20.dp,
            iconSize = 10.dp,
            tint = DlColor.SnackBarText.copy(alpha = 0.75f),
        )
    }
}
