package com.dulink.designsystem

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class DlTone { Neutral, Accent, Success, Warning, Danger }

enum class DlButtonStyle { Primary, Tonal, Outline, Ghost, Danger }

/** 图标 tile 渐变：与 iOS 设置 / 工具列表的语义色块一致，明暗模式共用。 */
object DlTiles {
    val Blue: Brush @Composable get() = Brush.linearGradient(listOf(Color(0xFF47A8FF), Color(0xFF0071EC)))
    val Orange: Brush @Composable get() = Brush.linearGradient(listOf(Color(0xFFFFB74D), Color(0xFFFF8A00)))
    val Green: Brush @Composable get() = Brush.linearGradient(listOf(Color(0xFF5AD66F), Color(0xFF28A745)))
    val Indigo: Brush @Composable get() = Brush.linearGradient(listOf(Color(0xFF8583FF), Color(0xFF5856D6)))
    val Gray: Brush @Composable get() = Brush.linearGradient(listOf(Color(0xFFAEAEB2), Color(0xFF8E8E93)))
    val Red: Brush @Composable get() = Brush.linearGradient(listOf(Color(0xFFFF6B61), Color(0xFFE5382E)))
}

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

/** 语义色图标块：尺寸 29/34/40/52 对应圆角 7.5/9/10/14，同 iOS 设置图标。 */
@Composable
fun DlIconTile(
    icon: ImageVector,
    background: Brush,
    modifier: Modifier = Modifier,
    size: Dp = 34.dp,
    corner: Dp = 9.dp,
    iconSize: Dp = 19.dp,
) {
    Box(
        modifier.size(size).clip(RoundedCornerShape(corner)).background(background),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(iconSize), tint = Color.White)
    }
}

/** iOS 风格顶部导航栏：44dp 高、页面底色、返回 chevron / 可选文字，无底部分隔线。 */
@Composable
fun DlNavBar(
    modifier: Modifier = Modifier,
    title: String? = null,
    onBack: (() -> Unit)? = null,
    backLabel: String? = null,
    centeredTitle: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Box(modifier.fillMaxWidth().heightIn(min = DlDimen.TopBarHeight), contentAlignment = Alignment.Center) {
        if (onBack != null) {
            val audit = LocalInteractionAudit.current
            Row(
                Modifier.align(Alignment.CenterStart)
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button, onClickLabel = "返回", onClick = auditedAction(audit, backLabel ?: "返回", "返回", onBack))
                    .padding(start = 4.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(BackGlyph, null, Modifier.size(22.dp), tint = DlColor.Accent)
                if (backLabel != null) {
                    Spacer(Modifier.width(1.dp))
                    Text(backLabel, style = DlType.Body.copy(color = DlColor.Accent), maxLines = 1)
                }
            }
        }
        if (title != null) {
            Text(
                title,
                style = DlType.TopBarTitle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = if (centeredTitle) 72.dp else 16.dp),
            )
        }
        Row(Modifier.align(Alignment.CenterEnd).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}

/** 兼容旧页面的紧凑顶栏：现在用页面底色 + chevron 返回 + 17sp 标题。 */
@Composable
fun DlTopBar(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Column(modifier.fillMaxWidth().background(DlColor.Page)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = DlDimen.TopBarHeight).padding(start = if (onBack != null) 4.dp else 16.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                DlIconButton(BackGlyph, "返回", onBack, tint = DlColor.Accent, iconSize = 22.dp)
            }
            Column(Modifier.weight(1f).padding(start = if (onBack != null) 2.dp else 0.dp)) {
                Text(title, style = DlType.TopBarTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                subtitle?.let { Text(it, style = DlType.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            Row(verticalAlignment = Alignment.CenterVertically, content = actions)
        }
    }
}

/** 大标题页头（34sp Bold），用于 Tab 根页面 / 一级页面。 */
@Composable
fun DlLargeTitle(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = DlType.LargeTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(subtitle, style = DlType.BodySecondary)
            }
        }
        if (trailing != null) Row(verticalAlignment = Alignment.CenterVertically, content = trailing)
    }
}

/** 无返回的一级页面标题。 */
@Composable
fun DlPageTitle(text: String, modifier: Modifier = Modifier, trailing: (@Composable RowScope.() -> Unit)? = null) {
    DlLargeTitle(text, modifier, trailing = trailing)
}

@Composable
fun DlSectionLabel(text: String, modifier: Modifier = Modifier, trailing: String? = null) {
    Row(
        modifier.fillMaxWidth().padding(top = 18.dp, bottom = 7.dp).padding(start = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = DlType.Meta.copy(fontWeight = FontWeight.Medium),
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) Text(trailing, style = DlType.Meta)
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
    Surface(
        modifier.fillMaxWidth(),
        color = color,
        shape = shape,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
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

/** 设置 / 列表通用行：17pt 标题、13pt 副标题、右侧值 + 13pt 细箭头。 */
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
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading?.let { Box(Modifier.padding(end = 12.dp)) { it() } }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = if (monoTitle) DlType.MonoTitle.copy(color = if (danger) DlColor.Error else DlColor.TextPrimary)
                else DlType.RowTitle.copy(color = if (danger) DlColor.Error else DlColor.TextPrimary),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Spacer(Modifier.height(1.dp))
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
                modifier = Modifier.padding(start = 6.dp).size(13.dp),
                tint = if (danger) DlColor.Error else DlColor.TextTertiary,
            )
        }
    }
}

@Composable
fun DlStatusChip(label: String, modifier: Modifier = Modifier, tone: DlTone = DlTone.Neutral, dot: Boolean = true) {
    Row(
        modifier.clip(RoundedCornerShape(7.dp)).background(toneBackground(tone)).padding(horizontal = 7.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot) {
            Box(Modifier.size(6.dp).background(toneForeground(tone), CircleShape))
            Spacer(Modifier.width(5.dp))
        }
        Text(label, style = DlType.Micro.copy(color = toneForeground(tone)), maxLines = 1)
    }
}

@Composable
fun DlTag(text: String, modifier: Modifier = Modifier, tone: DlTone = DlTone.Neutral, filled: Boolean = false) {
    Text(
        text,
        modifier = modifier.clip(RoundedCornerShape(6.dp))
            .background(if (filled) toneForeground(tone) else toneBackground(tone))
            .padding(horizontal = 7.dp, vertical = 2.dp),
        style = DlType.Micro.copy(
            color = if (filled) Color.White else toneForeground(tone),
            letterSpacing = 0.1.sp,
            fontWeight = if (filled) FontWeight.SemiBold else FontWeight.Medium,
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
    height: Dp = 50.dp,
    dense: Boolean = false,
) {
    val audit = LocalInteractionAudit.current
    val background = when (style) {
        DlButtonStyle.Primary -> DlColor.AccentFill
        DlButtonStyle.Tonal -> DlColor.AccentSubtle
        DlButtonStyle.Outline -> DlColor.Inset
        DlButtonStyle.Ghost -> Color.Transparent
        DlButtonStyle.Danger -> DlColor.ErrorSubtle
    }
    val foreground = when (style) {
        DlButtonStyle.Primary -> DlColor.OnAccentFill
        DlButtonStyle.Tonal -> DlColor.Accent
        DlButtonStyle.Outline -> DlColor.TextPrimary
        DlButtonStyle.Ghost -> DlColor.Accent
        DlButtonStyle.Danger -> DlColor.Error
    }
    val shape = RoundedCornerShape(if (style == DlButtonStyle.Primary) DlDimen.PrimaryCorner else DlDimen.ControlCorner)
    val alpha = if (enabled) 1f else 0.42f
    val labelSize = when {
        dense -> 13.sp
        style == DlButtonStyle.Primary && height >= 48.dp -> 17.sp
        else -> 15.sp
    }
    Row(
        modifier.heightIn(min = height).clip(shape).background(background.copy(alpha = background.alpha * alpha))
            .then(if (enabled) Modifier.clickable(role = Role.Button, onClick = auditedAction(audit, label, block = onClick)) else Modifier)
            .padding(horizontal = if (dense) 10.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (leading != null) {
            Icon(leading, null, Modifier.size(if (dense) 15.dp else 17.dp), tint = foreground.copy(alpha = alpha))
            Spacer(Modifier.width(if (dense) 5.dp else 7.dp))
        }
        Text(
            label,
            style = DlType.Button.copy(color = foreground.copy(alpha = alpha), fontSize = labelSize, fontWeight = FontWeight.SemiBold),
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
    Icon(ChevronDownGlyph, contentDescription, modifier.size(14.dp).rotate(rotation), tint = tint)
}

@Composable
fun DlSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "搜索名称或 MAC 地址",
    enabled: Boolean = true,
    minHeight: Dp = 40.dp,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(DlScan.SearchCorner)
    Row(
        modifier.fillMaxWidth().heightIn(min = minHeight).clip(shape)
            .background(DlColor.Inset)
            .then(if (focused) Modifier.background(DlColor.Inset) else Modifier)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(SearchGlyph, null, Modifier.size(17.dp), tint = DlColor.TextSecondary)
        Spacer(Modifier.width(7.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.weight(1f),
            enabled = enabled,
            singleLine = true,
            textStyle = DlType.Body.copy(fontSize = 16.sp, lineHeight = 21.sp, color = DlColor.TextPrimary),
            cursorBrush = SolidColor(DlColor.Accent),
            interactionSource = interaction,
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text(placeholder, style = DlType.Body.copy(fontSize = 16.sp, lineHeight = 21.sp, color = DlColor.TextSecondary), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    inner()
                }
            },
        )
        if (value.isNotEmpty()) {
            Spacer(Modifier.width(4.dp))
            DlIconButton(CloseGlyph, "清除搜索", { onValueChange("") }, size = 32.dp, iconSize = 14.dp, tint = DlColor.TextSecondary)
        }
    }
}

@Composable
fun DlFilterPill(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val audit = LocalInteractionAudit.current
    val bg by animateColorAsState(if (selected) DlColor.AccentSubtle else DlColor.Inset, tween(150), label = "pillBg")
    val fg by animateColorAsState(if (selected) DlColor.Accent else DlColor.TextPrimary, tween(150), label = "pillFg")
    Box(
        modifier.heightIn(min = 32.dp).clip(CircleShape).background(bg)
            .then(if (enabled) Modifier.clickable(role = Role.RadioButton, onClick = auditedAction(audit, text, "选择筛选", onClick)) else Modifier)
            .padding(horizontal = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = DlType.Meta.copy(
                color = if (enabled) fg else DlColor.TextDisabled,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            maxLines = 1,
        )
    }
}

/** iOS 分段控件：浅灰轨道 + 选中白色滑块，字重 600。 */
@Composable
fun DlSegmented(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = 36.dp,
    monospace: Boolean = false,
) {
    val audit = LocalInteractionAudit.current
    Row(
        modifier.clip(RoundedCornerShape(10.dp)).background(DlColor.SegmentTrack).padding(2.dp).selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            val bg by animateColorAsState(if (selected) DlColor.SegmentSelected else Color.Transparent, tween(150), label = "segBg")
            val fg by animateColorAsState(if (selected) DlColor.TextPrimary else DlColor.TextPrimary, tween(150), label = "segFg")
            val shape = RoundedCornerShape(8.dp)
            Box(
                Modifier.weight(1f).heightIn(min = height - 4.dp)
                    .then(if (selected) Modifier.shadow(1.5.dp, shape) else Modifier)
                    .clip(shape).background(bg)
                    .selectable(selected, enabled = enabled, role = Role.RadioButton) { audit(label, "选择选项"); onSelect(index) }
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = DlType.Meta.copy(
                        color = if (enabled) fg else DlColor.TextDisabled,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
                        fontSize = 13.sp,
                    ),
                    maxLines = 1,
                )
            }
        }
    }
}

/** 旧式顶部下划线页签（兼容部分二级页面）。 */
@Composable
fun DlTabRow(tabs: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val audit = LocalInteractionAudit.current
    Column(modifier.fillMaxWidth().background(DlColor.Page)) {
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
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            fontSize = 15.sp,
                        ),
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(5.dp))
                    Box(
                        Modifier.widthIn(min = 22.dp).height(2.dp)
                            .clip(RoundedCornerShape(1.dp))
                            .background(if (selected) DlColor.Accent else Color.Transparent),
                    )
                }
            }
        }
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
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(DlColor.Inset), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(24.dp), tint = DlColor.TextSecondary)
        }
        Spacer(Modifier.height(14.dp))
        Text(title, style = DlType.RowTitle.copy(fontWeight = FontWeight.SemiBold), textAlign = TextAlign.Center)
        if (body != null) {
            Spacer(Modifier.height(5.dp))
            Text(body, style = DlType.Meta, textAlign = TextAlign.Center)
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(10.dp))
            TextButton(onClick = onAction, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                Text(actionLabel, style = DlType.Button, color = DlColor.Accent)
            }
        }
    }
}

@Composable
fun DlCodeBlock(text: String, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) {
    SelectionContainer {
        Text(
            text,
            modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(DlColor.CardMuted).padding(10.dp),
            style = DlType.MonoSmall,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 统一输入框：iOS 浅灰填充圆角，聚焦时系统蓝描边。 */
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
        textStyle = DlType.Body.copy(
            fontSize = if (monospace) 15.sp else 16.sp,
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
        ),
        label = label?.let { { Text(it, style = DlType.Caption) } },
        placeholder = placeholder?.let { { Text(it, style = DlType.Body.copy(fontSize = 15.sp, color = DlColor.TextSecondary)) } },
        supportingText = supportingText?.let { { Text(it, style = DlType.Caption.copy(color = if (isError) DlColor.Error else DlColor.TextSecondary)) } },
        trailingIcon = trailingIcon,
        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
            focusedBorderColor = DlColor.Accent,
            unfocusedBorderColor = Color.Transparent,
            disabledBorderColor = Color.Transparent,
            errorBorderColor = DlColor.Error,
            focusedContainerColor = DlColor.CardMuted,
            unfocusedContainerColor = DlColor.CardMuted,
            disabledContainerColor = DlColor.CardMuted,
            cursorColor = DlColor.Accent,
            focusedTextColor = DlColor.TextPrimary,
            unfocusedTextColor = DlColor.TextPrimary,
            disabledTextColor = DlColor.TextDisabled,
            focusedLabelColor = DlColor.Accent,
            unfocusedLabelColor = DlColor.TextSecondary,
            disabledLabelColor = DlColor.TextDisabled,
            errorLabelColor = DlColor.Error,
        ),
    )
}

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
    DisposableEffect(title) { audit(title, "打开弹窗"); onDispose {} }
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
                Text(
                    confirmLabel,
                    style = DlType.Body.copy(
                        fontWeight = FontWeight.SemiBold,
                        color = when {
                            !confirmEnabled -> DlColor.TextDisabled
                            danger -> DlColor.Error
                            else -> DlColor.Accent
                        },
                    ),
                )
            }
        },
        dismissButton = if (dismissLabel != null) {
            {
                TextButton(onClick = auditedAction(audit, "$title · $dismissLabel", block = onDismiss)) {
                    Text(dismissLabel, style = DlType.Body.copy(color = DlColor.TextSecondary))
                }
            }
        } else null,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DlSheet(onDismiss: () -> Unit, title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val audit = LocalInteractionAudit.current
    DisposableEffect(title) { audit(title ?: "底部面板", "打开面板"); onDispose {} }
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = auditedAction(audit, title ?: "底部面板", "关闭面板", onDismiss),
        sheetState = state,
        containerColor = DlColor.Card,
        contentColor = DlColor.TextPrimary,
        scrimColor = DlColor.Scrim,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = {
            Box(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(width = 36.dp, height = 5.dp).clip(CircleShape).background(DlColor.TextTertiary.copy(alpha = 0.35f)))
            }
        },
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 20.dp)) {
            if (title != null) {
                Text(title, style = DlType.DialogTitle, modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 12.dp))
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
    val audit = LocalInteractionAudit.current
    val fg = if (danger) DlColor.Error else DlColor.TextPrimary
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = auditedAction(audit, title, block = onClick))
            .heightIn(min = 52.dp).padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(30.dp).clip(RoundedCornerShape(8.dp))
                .background(if (danger) DlColor.ErrorSubtle else DlColor.Inset),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, Modifier.size(17.dp), tint = if (danger) DlColor.Error else DlColor.TextSecondary) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = DlType.RowTitle.copy(color = fg), maxLines = 1)
            if (subtitle != null) Text(subtitle, style = DlType.Caption, maxLines = 1)
        }
        if (showChevron) Icon(ChevronRightGlyph, null, Modifier.size(13.dp), tint = DlColor.TextTertiary)
    }
}

@Composable
fun DlNotice(text: String, modifier: Modifier = Modifier, tone: DlTone = DlTone.Neutral) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(toneBackground(tone)).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(if (tone == DlTone.Danger) AlertGlyph else InfoGlyph, null, Modifier.padding(top = 1.dp).size(16.dp), tint = toneForeground(tone))
        Spacer(Modifier.width(8.dp))
        Text(text, style = DlType.Meta.copy(color = if (tone == DlTone.Neutral) DlColor.TextSecondary else toneForeground(tone)))
    }
}

@Composable
fun DlSnackbar(message: String, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(12.dp)).background(DlColor.SnackBarBg),
    ) {
        Text(
            message,
            modifier = Modifier.padding(start = 14.dp, end = 28.dp, top = 8.dp, bottom = 8.dp),
            style = DlType.Meta.copy(color = DlColor.SnackBarText, fontSize = 13.sp, lineHeight = 18.sp),
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        DlIconButton(
            CloseGlyph,
            "关闭提示",
            onDismiss,
            modifier = Modifier.align(Alignment.TopEnd).padding(2.dp),
            size = 22.dp,
            iconSize = 11.dp,
            tint = DlColor.SnackBarText.copy(alpha = 0.8f),
        )
    }
}
