package com.dulink.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * DuLink 视觉 Token（Apple / iOS 分组样式）。
 *
 * 冷灰分组底、白色圆角卡片、系统蓝控件、系统绿连接状态、发丝分隔线。
 * 所有颜色都有明暗两套值，业务页面不得写死 Color(0xFF...)。
 */
private class DlPalette {
    val Page = Color(0xFFF2F2F7)
    val Card = Color(0xFFFFFFFF)
    val CardMuted = Color(0xFFF0F0F3)
    val CardBorder = Color(0x00000000)
    val StrokeIdle = Color(0xFFD9D9DE)
    val Inset = Color(0xFFF0F0F3)
    val AccentSubtle = Color(0xFFDCEBFF)
    val AccentFill = Color(0xFF0071EC)
    val OnAccentFill = Color(0xFFFFFFFF)
    val SuccessSubtle = Color(0xFFE4F7EA)
    val WarningSubtle = Color(0xFFFFF4E0)
    val ErrorSubtle = Color(0xFFFFE9E7)
    val TextPrimary = Color(0xFF000000)
    val TextSecondary = Color(0xFF5F5F66)
    val TextTertiary = Color(0xFF6E6E73)
    val TextDisabled = Color(0xFFB0B0B5)
    val Divider = Color(0xFFD1D1D6)
    val Accent = Color(0xFF0062CE)
    val AccentWeak = Color(0xFF8AB4FF)
    val Connected = Color(0xFF187A38)
    val Warning = Color(0xFF935000)
    val DotIdle = Color(0xFF8E8E93)
    val ShadowCard = Color(0x00000000)
    val ShadowFeature = Color(0x00000000)
    val ShadowPrimary = Color(0x00000000)
    val WorkbenchSecondary = Color(0xFF5F5F66)
    val WorkbenchInset = Color(0xFFF2F2F7)
    val WriteForeground = Color(0xFF935000)
    val WriteSubtle = Color(0xFFFFF4E0)
    val SignalStrong = Color(0xFF187A38)
    val SignalWeak = Color(0xFFD70015)
    val Error = Color(0xFFD70015)
    val Scrim = Color(0x66000000)
    val SnackBarBg = Color(0xFF2C2C2E)
    val SnackBarText = Color(0xFFFFFFFF)

    // 设备状态色（扁平信号盘 / 按钮 / 选中态）
    val StateGreen = Color(0xFF34C759)
    val StateGreenInk = Color(0xFF187A38)
    val StateGreenTint = Color(0x1F34C759)
    val StateGreenTintStrong = Color(0x3334C759)
    val StateGreenBorder = Color(0x4734C759)
    val StateGreenLine = Color(0xB834C759)
    val StateBlue = Color(0xFF007AFF)
    val StateBlueInk = Color(0xFF0062CE)
    val StateBlueTint = Color(0x1A007AFF)
    val StateBlueTintStrong = Color(0x2B007AFF)
    val StateBlueBorder = Color(0x3D007AFF)
    val StateBlueLine = Color(0x9E007AFF)
    val SegmentTrack = Color(0x1F767680)
    val SegmentSelected = Color(0xFFFFFFFF)
    val TabBarBg = Color(0xD1FAFAFC)
    val TabBarBorder = Color(0xADFFFFFF)
}

// 深色模式：不用纯黑 OLED 底，整体抬亮为中性深灰（底 #141416 / 卡片 #242427 / 弱化块 #2F2F33），
// 层次关系与浅色一致：底 < 卡片 < 卡片内弱化块，避免大面积纯黑显得过重。
private class DlDarkPalette {
    val Page = Color(0xFF141416)
    val Card = Color(0xFF242427)
    val CardMuted = Color(0xFF2F2F33)
    val CardBorder = Color(0x00000000)
    val StrokeIdle = Color(0xFF4E4E53)
    val Inset = Color(0xFF2F2F33)
    val AccentSubtle = Color(0xFF1C3A5C)
    val AccentFill = Color(0xFF0974DF)
    val OnAccentFill = Color(0xFFFFFFFF)
    val SuccessSubtle = Color(0xFF1C4129)
    val WarningSubtle = Color(0xFF42341C)
    val ErrorSubtle = Color(0xFF452826)
    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFFB4B4B8)
    val TextTertiary = Color(0xFF9E9EA3)
    val TextDisabled = Color(0xFF6C6C71)
    val Divider = Color(0xFF3D3D42)
    val Accent = Color(0xFF3F9EFF)
    val AccentWeak = Color(0xFF7389D8)
    val Connected = Color(0xFF30D158)
    val Warning = Color(0xFFFFB340)
    val DotIdle = Color(0xFF8E8E93)
    val ShadowCard = Color(0x00000000)
    val ShadowFeature = Color(0x00000000)
    val ShadowPrimary = Color(0x00000000)
    val WorkbenchSecondary = Color(0xFFB4B4B8)
    val WorkbenchInset = Color(0xFF2F2F33)
    val WriteForeground = Color(0xFFFFB340)
    val WriteSubtle = Color(0xFF42341C)
    val SignalStrong = Color(0xFF30D158)
    val SignalWeak = Color(0xFFFF6961)
    val Error = Color(0xFFFF6961)
    val Scrim = Color(0x99000000)
    val SnackBarBg = Color(0xFF3C3C41)
    val SnackBarText = Color(0xFFFFFFFF)

    val StateGreen = Color(0xFF30D158)
    val StateGreenInk = Color(0xFF30D158)
    val StateGreenTint = Color(0x2630D158)
    val StateGreenTintStrong = Color(0x3D30D158)
    val StateGreenBorder = Color(0x5730D158)
    val StateGreenLine = Color(0xC230D158)
    val StateBlue = Color(0xFF0A84FF)
    val StateBlueInk = Color(0xFF3F9EFF)
    val StateBlueTint = Color(0x2B0A84FF)
    val StateBlueTintStrong = Color(0x470A84FF)
    val StateBlueBorder = Color(0x570A84FF)
    val StateBlueLine = Color(0xC70A84FF)
    val SegmentTrack = Color(0x3D767680)
    val SegmentSelected = Color(0xFF606066)
    val TabBarBg = Color(0xE627272B)
    val TabBarBorder = Color(0x26FFFFFF)
}

private val LocalDarkTheme = staticCompositionLocalOf { false }

/** 所有页面通过组合上下文读取颜色，主题切换不会留下静态缓存颜色。 */
object DlColor {
    private val light = DlPalette()
    private val dark = DlDarkPalette()
    private val d: Boolean @Composable get() = LocalDarkTheme.current

    val Page @Composable get() = if (d) dark.Page else light.Page
    val Card @Composable get() = if (d) dark.Card else light.Card
    val CardMuted @Composable get() = if (d) dark.CardMuted else light.CardMuted
    val CardBorder @Composable get() = if (d) dark.CardBorder else light.CardBorder
    val StrokeIdle @Composable get() = if (d) dark.StrokeIdle else light.StrokeIdle
    val Inset @Composable get() = if (d) dark.Inset else light.Inset
    val AccentSubtle @Composable get() = if (d) dark.AccentSubtle else light.AccentSubtle
    val AccentFill @Composable get() = if (d) dark.AccentFill else light.AccentFill
    val OnAccentFill @Composable get() = if (d) dark.OnAccentFill else light.OnAccentFill
    val SuccessSubtle @Composable get() = if (d) dark.SuccessSubtle else light.SuccessSubtle
    val WarningSubtle @Composable get() = if (d) dark.WarningSubtle else light.WarningSubtle
    val NeutralSubtle @Composable get() = Inset
    val TextPrimary @Composable get() = if (d) dark.TextPrimary else light.TextPrimary
    val TextSecondary @Composable get() = if (d) dark.TextSecondary else light.TextSecondary
    val TextTertiary @Composable get() = if (d) dark.TextTertiary else light.TextTertiary
    val TextDisabled @Composable get() = if (d) dark.TextDisabled else light.TextDisabled
    val Divider @Composable get() = if (d) dark.Divider else light.Divider
    val Accent @Composable get() = if (d) dark.Accent else light.Accent
    val OnAccent @Composable get() = Color(0xFFFFFFFF)
    val AccentWeak @Composable get() = if (d) dark.AccentWeak else light.AccentWeak
    val Connected @Composable get() = if (d) dark.Connected else light.Connected
    val Warning @Composable get() = if (d) dark.Warning else light.Warning
    val DotIdle @Composable get() = if (d) dark.DotIdle else light.DotIdle
    val ShadowCard @Composable get() = if (d) dark.ShadowCard else light.ShadowCard
    val ShadowFeature @Composable get() = if (d) dark.ShadowFeature else light.ShadowFeature
    val ShadowPrimary @Composable get() = if (d) dark.ShadowPrimary else light.ShadowPrimary
    val WorkbenchSecondary @Composable get() = if (d) dark.WorkbenchSecondary else light.WorkbenchSecondary
    val WorkbenchInset @Composable get() = if (d) dark.WorkbenchInset else light.WorkbenchInset
    val WriteForeground @Composable get() = if (d) dark.WriteForeground else light.WriteForeground
    val WriteSubtle @Composable get() = if (d) dark.WriteSubtle else light.WriteSubtle
    val SignalStrong @Composable get() = if (d) dark.SignalStrong else light.SignalStrong
    val SignalWeak @Composable get() = if (d) dark.SignalWeak else light.SignalWeak
    val Error @Composable get() = if (d) dark.Error else light.Error
    val ErrorSubtle @Composable get() = if (d) dark.ErrorSubtle else light.ErrorSubtle
    val Scrim @Composable get() = if (d) dark.Scrim else light.Scrim
    val SnackBarBg @Composable get() = if (d) dark.SnackBarBg else light.SnackBarBg
    val SnackBarText @Composable get() = if (d) dark.SnackBarText else light.SnackBarText

    val StateGreen @Composable get() = if (d) dark.StateGreen else light.StateGreen
    val StateGreenInk @Composable get() = if (d) dark.StateGreenInk else light.StateGreenInk
    val StateGreenTint @Composable get() = if (d) dark.StateGreenTint else light.StateGreenTint
    val StateGreenTintStrong @Composable get() = if (d) dark.StateGreenTintStrong else light.StateGreenTintStrong
    val StateGreenBorder @Composable get() = if (d) dark.StateGreenBorder else light.StateGreenBorder
    val StateGreenLine @Composable get() = if (d) dark.StateGreenLine else light.StateGreenLine
    val StateBlue @Composable get() = if (d) dark.StateBlue else light.StateBlue
    val StateBlueInk @Composable get() = if (d) dark.StateBlueInk else light.StateBlueInk
    val StateBlueTint @Composable get() = if (d) dark.StateBlueTint else light.StateBlueTint
    val StateBlueTintStrong @Composable get() = if (d) dark.StateBlueTintStrong else light.StateBlueTintStrong
    val StateBlueBorder @Composable get() = if (d) dark.StateBlueBorder else light.StateBlueBorder
    val StateBlueLine @Composable get() = if (d) dark.StateBlueLine else light.StateBlueLine
    val SegmentTrack @Composable get() = if (d) dark.SegmentTrack else light.SegmentTrack
    val SegmentSelected @Composable get() = if (d) dark.SegmentSelected else light.SegmentSelected
    val TabBarBg @Composable get() = if (d) dark.TabBarBg else light.TabBarBg
    val TabBarBorder @Composable get() = if (d) dark.TabBarBorder else light.TabBarBorder
}

/** 扫描工具页的密度规则；独立于冻结首页。 */
object DlScan {
    val Padding = 16.dp
    val RowVertical = 10.dp
    val ToolbarHeight = 48.dp
    val TouchTarget = 48.dp
    val SearchCorner = 11.dp
    val DeviceName @Composable get() = DlType.RowTitle
    val Metadata @Composable get() = DlType.Meta
    val Signal @Composable get() = DlType.MonoSmall
}

object DlDimen {
    val PagePadding = 16.dp
    val TopSpacer = 4.dp
    val HeroHeight = 158.dp
    val HeroCorner = 22.dp
    val RingCircle = 88.dp
    val RingCanvas = 158.dp
    val PrimaryHeight = 50.dp
    val PrimaryCorner = 14.dp
    val FeatureHeight = 50.dp
    val FeatureCorner = 22.dp
    val FeatureGap = 0.dp
    val FeatureIconBackground = 34.dp
    val FeatureIconCorner = 9.dp
    val FeatureIconSize = 19.dp
    val HeroToPrimary = 16.dp
    val PrimaryToSection = 12.dp
    val SectionToCards = 7.dp
    val NavHeight = 58.dp
    val StatusGap = 10.dp
    val StatusHeight = 44.dp
    val StatusWidth = 106.dp

    // 工作页密度
    val TopBarHeight = 44.dp
    val RowMin = 50.dp
    val RowHorizontal = 16.dp
    val CardCorner = 22.dp
    val ControlCorner = 12.dp
    val SheetCorner = 24.dp
    val DividerInset = 16.dp
    val IconButton = 44.dp
    val SmallIcon = 18.dp
}

/**
 * iOS 字号层级：Large Title 34 / Title 22 / Headline 17 / Body 17 / Subhead 15 / Footnote 13 / Caption 12 / Caption2 11。
 * 数据一律等宽并启用表格数字。
 */
object DlType {
    val LargeTitle @Composable get() = TextStyle(fontSize = 34.sp, lineHeight = 41.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp, color = DlColor.TextPrimary)
    val DeviceName @Composable get() = TextStyle(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.2).sp, color = DlColor.TextPrimary)
    val PrimaryLabel @Composable get() = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, color = DlColor.OnAccentFill)
    val Pill @Composable get() = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, color = DlColor.TextPrimary)
    val CardTitle @Composable get() = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, color = DlColor.TextPrimary)
    val CardCaption @Composable get() = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, color = DlColor.WorkbenchSecondary)
    val SectionLabel @Composable get() = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, color = DlColor.WorkbenchSecondary)
    val NavLabel = TextStyle(fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.Medium)

    // 工作页
    val PageTitle @Composable get() = TextStyle(fontSize = 34.sp, lineHeight = 41.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp, color = DlColor.TextPrimary)
    val TopBarTitle @Composable get() = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, color = DlColor.TextPrimary)
    val DialogTitle @Composable get() = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, color = DlColor.TextPrimary)
    val RowTitle @Composable get() = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Normal, color = DlColor.TextPrimary)
    val RowMeta @Composable get() = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, color = DlColor.TextSecondary)
    val Body @Composable get() = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, color = DlColor.TextPrimary)
    val BodySecondary @Composable get() = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, color = DlColor.TextSecondary)
    val Meta @Composable get() = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, color = DlColor.TextSecondary)
    val Caption @Composable get() = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, color = DlColor.TextSecondary)
    val Micro @Composable get() = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.1.sp, color = DlColor.TextSecondary)
    val Button @Composable get() = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = DlColor.TextPrimary)
    val Mono @Composable get() = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontFamily = FontFamily.Monospace, fontFeatureSettings = "tnum", color = DlColor.TextPrimary)
    val MonoTitle @Composable get() = TextStyle(fontSize = 13.sp, lineHeight = 20.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum", color = DlColor.TextPrimary)
    val MonoSmall @Composable get() = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontFamily = FontFamily.Monospace, fontFeatureSettings = "tnum", color = DlColor.TextSecondary)
    val MonoMicro @Composable get() = TextStyle(fontSize = 11.sp, lineHeight = 16.sp, fontFamily = FontFamily.Monospace, fontFeatureSettings = "tnum", color = DlColor.TextSecondary)
}

private fun Typography.refined(): Typography = copy(
    headlineLarge = TextStyle(fontSize = 34.sp, lineHeight = 41.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
    headlineSmall = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp),
    titleLarge = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium),
    titleSmall = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 17.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun DuLinkTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalDarkTheme provides darkTheme) {
        val base = if (darkTheme) darkColorScheme() else lightColorScheme()
        MaterialTheme(
            colorScheme = base.copy(
                primary = DlColor.Accent,
                onPrimary = DlColor.OnAccent,
                primaryContainer = DlColor.AccentSubtle,
                onPrimaryContainer = DlColor.Accent,
                inversePrimary = DlColor.AccentWeak,
                secondary = DlColor.Accent,
                onSecondary = DlColor.OnAccent,
                secondaryContainer = DlColor.AccentSubtle,
                onSecondaryContainer = DlColor.TextPrimary,
                tertiary = DlColor.Connected,
                onTertiary = DlColor.OnAccent,
                background = DlColor.Page,
                onBackground = DlColor.TextPrimary,
                surface = DlColor.Card,
                onSurface = DlColor.TextPrimary,
                surfaceVariant = DlColor.Inset,
                onSurfaceVariant = DlColor.TextSecondary,
                surfaceTint = Color.Transparent,
                inverseSurface = DlColor.TextPrimary,
                inverseOnSurface = DlColor.Card,
                error = DlColor.Error,
                onError = DlColor.OnAccent,
                errorContainer = DlColor.ErrorSubtle,
                onErrorContainer = DlColor.Error,
                outline = DlColor.TextTertiary,
                outlineVariant = DlColor.Divider,
                scrim = DlColor.Scrim,
                surfaceBright = DlColor.Card,
                surfaceDim = DlColor.Page,
                surfaceContainerLowest = DlColor.Page,
                surfaceContainerLow = DlColor.Card,
                surfaceContainer = DlColor.Card,
                surfaceContainerHigh = DlColor.CardMuted,
                surfaceContainerHighest = DlColor.Inset,
            ),
            typography = Typography().refined(),
            content = content,
        )
    }
}
