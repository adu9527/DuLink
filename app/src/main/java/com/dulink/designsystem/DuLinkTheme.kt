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
 * DuLink 视觉 Token。
 *
 * 首页与工作页共享同一套 Token：冷灰页面底、白色卡片、澄蓝强调色、
 * 发丝分隔线，数据统一等宽。所有颜色必须有明暗两套值，业务页面不得写死 Color(0xFF...)。
 */
private class DlPalette {
    val Page = Color(0xFFF5F7FB)
    val Card = Color.White
    val CardMuted = Color(0xFFEDF1F7)
    val CardBorder = Color(0xFFE3E8F0)
    /** 空闲态保留清晰轮廓，但不使用厚重实色块。 */
    val StrokeIdle = Color(0xFFCBD3DF)
    val Inset = Color(0xFFF1F4F9)
    val AccentSubtle = Color(0xFFEAF0FF)
    val AccentFill = Color(0xFF3867E8)
    val OnAccentFill = Color(0xFFFFFFFF)
    val SuccessSubtle = Color(0xFFE9F7F1)
    val WarningSubtle = Color(0xFFFFF6E5)
    val ErrorSubtle = Color(0xFFFFF1F0)
    val TextPrimary = Color(0xFF171A21)
    val TextSecondary = Color(0xFF68707D)
    val TextTertiary = Color(0xFF7A8492)
    val TextDisabled = Color(0xFFA6ADB8)
    val Divider = Color(0xFFE3E8F0)
    val Accent = Color(0xFF3867E8)
    val AccentWeak = Color(0xFF93A9F2)
    val Connected = Color(0xFF14866D)
    val Warning = Color(0xFF935000)
    val DotIdle = Color(0xFF98A2B0)
    val ShadowCard = Color(0x1A141423)
    val ShadowFeature = Color(0x12141423)
    val ShadowPrimary = Color(0x383867E8)
    val WorkbenchSecondary = Color(0xFF68707D)
    val WorkbenchInset = Color(0xFFF7F9FC)
    val WriteForeground = Color(0xFF935000)
    val WriteSubtle = Color(0xFFFFF2DF)
    val SignalStrong = Color(0xFF14866D)
    val SignalWeak = Color(0xFFB42318)
    val Error = Color(0xFFB42318)
    val Scrim = Color(0x66000000)
    val SnackBarBg = Color(0xFF23262E)
    val SnackBarText = Color(0xFFF5F6F8)
}

/** 深色模式保持与浅色相同的语义层级，并单独校准对比度。 */
private class DlDarkPalette {
    // 中性石墨灰承托品牌蓝，避免夜间使用过饱和底色。
    val Page = Color(0xFF0F1218)
    val Card = Color(0xFF181C24)
    val CardMuted = Color(0xFF202631)
    val CardBorder = Color(0xFF2C3441)
    val StrokeIdle = Color(0xFF3A4452)
    val Inset = Color(0xFF222832)
    val AccentSubtle = Color(0xFF24365F)
    val AccentFill = Color(0xFF4C60CC)
    val OnAccentFill = Color(0xFFF5F7FF)
    val SuccessSubtle = Color(0xFF14332B)
    val WarningSubtle = Color(0xFF362A16)
    val ErrorSubtle = Color(0xFF3C2220)
    val TextPrimary = Color(0xFFEDF1F7)
    val TextSecondary = Color(0xFFAAB3C1)
    val TextTertiary = Color(0xFF8791A1)
    val TextDisabled = Color(0xFF626C7A)
    val Divider = Color(0xFF2C3441)
    val Accent = Color(0xFF9AAEFF)
    val AccentWeak = Color(0xFF7389D8)
    val Connected = Color(0xFF67D3AA)
    val Warning = Color(0xFFF3C17B)
    val DotIdle = Color(0xFF8791A1)
    val WorkbenchSecondary = Color(0xFFAAB3C1)
    val WorkbenchInset = Color(0xFF1C222B)
    val WriteForeground = Color(0xFFF3C17B)
    val WriteSubtle = Color(0xFF44321D)
    val SignalStrong = Color(0xFF67D3AA)
    val SignalWeak = Color(0xFFFFB4AB)
    val Error = Color(0xFFFFB4AB)
    val Scrim = Color(0x99000000)
    val SnackBarBg = Color(0xFF2C3441)
    val SnackBarText = Color(0xFFEDF1F7)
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
    /** 实心主按钮底色：浅色用高饱和品牌蓝，深色降亮避免大面积刺眼。 */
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
    val OnAccent @Composable get() = if (d) Color(0xFF172657) else Color.White
    val AccentWeak @Composable get() = if (d) dark.AccentWeak else light.AccentWeak
    val Connected @Composable get() = if (d) dark.Connected else light.Connected
    val Warning @Composable get() = if (d) dark.Warning else light.Warning
    val DotIdle @Composable get() = if (d) dark.DotIdle else light.DotIdle
    val ShadowCard @Composable get() = if (d) Color.Transparent else light.ShadowCard
    val ShadowFeature @Composable get() = if (d) Color.Transparent else light.ShadowFeature
    val ShadowPrimary @Composable get() = if (d) Color.Transparent else light.ShadowPrimary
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
}

/** 扫描工具页的密度规则；独立于冻结首页。 */
object DlScan {
    val Padding = 16.dp
    val RowVertical = 10.dp
    val ToolbarHeight = 56.dp
    val TouchTarget = 48.dp
    val SearchCorner = 10.dp
    val DeviceName @Composable get() = DlType.RowTitle
    val Metadata @Composable get() = DlType.Meta
    val Signal @Composable get() = DlType.MonoSmall
}

object DlDimen {
    // 首页冻结值
    val PagePadding = 16.dp
    val TopSpacer = 38.dp
    val HeroHeight = 356.dp
    val HeroCorner = 24.dp
    val RingCircle = 116.dp
    val RingCanvas = 204.dp
    val PrimaryHeight = 54.dp
    val PrimaryCorner = 16.dp
    val FeatureHeight = 72.dp
    val FeatureCorner = 16.dp
    val FeatureGap = 10.dp
    val FeatureIconBackground = 40.dp
    val FeatureIconCorner = 12.dp
    val FeatureIconSize = 20.dp
    val HeroToPrimary = 24.dp
    val PrimaryToSection = 32.dp
    val SectionToCards = 10.dp
    val NavHeight = 56.dp
    val StatusGap = 10.dp
    val StatusHeight = 41.dp
    val StatusWidth = 106.dp

    // 工作页密度
    val TopBarHeight = 56.dp
    val RowMin = 52.dp
    val RowHorizontal = 14.dp
    val CardCorner = 14.dp
    val ControlCorner = 10.dp
    val SheetCorner = 24.dp
    val DividerInset = 14.dp
    val IconButton = 40.dp
    val SmallIcon = 18.dp
}

/**
 * 排版层级：页面 22 / 顶栏 17 / 行标题 15 / 正文 14 / 辅助 12。
 * 行高按中文阅读重新校准，数据一律等宽并启用表格数字。
 */
object DlType {
    // 首页：设备名突出但不拥挤，操作标签与辅助信息明确分层。
    val DeviceName @Composable get() = TextStyle(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.2).sp, color = DlColor.TextPrimary)
    val PrimaryLabel @Composable get() = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.1.sp, color = DlColor.OnAccentFill)
    val Pill @Composable get() = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, color = DlColor.TextPrimary)
    val CardTitle @Composable get() = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium, color = DlColor.TextPrimary)
    val CardCaption @Composable get() = TextStyle(fontSize = 12.sp, lineHeight = 18.sp, color = DlColor.WorkbenchSecondary)
    val SectionLabel @Composable get() = TextStyle(fontSize = 12.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.1.sp, color = DlColor.WorkbenchSecondary)
    val NavLabel = TextStyle(fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)

    // 工作页：中文采用充足行高，标识符与数字使用等宽及表格数字。
    val PageTitle @Composable get() = TextStyle(fontSize = 22.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.1).sp, color = DlColor.TextPrimary)
    val TopBarTitle @Composable get() = TextStyle(fontSize = 17.sp, lineHeight = 26.sp, fontWeight = FontWeight.Medium, color = DlColor.TextPrimary)
    val DialogTitle @Composable get() = TextStyle(fontSize = 18.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, color = DlColor.TextPrimary)
    val RowTitle @Composable get() = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, color = DlColor.TextPrimary)
    val RowMeta @Composable get() = TextStyle(fontSize = 12.sp, lineHeight = 18.sp, color = DlColor.TextSecondary)
    val Body @Composable get() = TextStyle(fontSize = 14.sp, lineHeight = 22.sp, color = DlColor.TextPrimary)
    val BodySecondary @Composable get() = TextStyle(fontSize = 14.sp, lineHeight = 22.sp, color = DlColor.TextSecondary)
    val Meta @Composable get() = TextStyle(fontSize = 12.sp, lineHeight = 18.sp, color = DlColor.TextSecondary)
    val Caption @Composable get() = TextStyle(fontSize = 12.sp, lineHeight = 18.sp, color = DlColor.TextTertiary)
    val Micro @Composable get() = TextStyle(fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.1.sp, color = DlColor.TextTertiary)
    val Button @Composable get() = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, color = DlColor.TextPrimary)
    val Mono @Composable get() = TextStyle(fontSize = 12.sp, lineHeight = 18.sp, fontFamily = FontFamily.Monospace, fontFeatureSettings = "tnum", color = DlColor.TextPrimary)
    val MonoTitle @Composable get() = TextStyle(fontSize = 13.sp, lineHeight = 20.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum", color = DlColor.TextPrimary)
    val MonoSmall @Composable get() = TextStyle(fontSize = 12.sp, lineHeight = 18.sp, fontFamily = FontFamily.Monospace, fontFeatureSettings = "tnum", color = DlColor.TextSecondary)
    val MonoMicro @Composable get() = TextStyle(fontSize = 11.sp, lineHeight = 16.sp, fontFamily = FontFamily.Monospace, fontFeatureSettings = "tnum", color = DlColor.TextTertiary)
}

private fun Typography.refined(): Typography = copy(
    headlineLarge = TextStyle(fontSize = 26.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    headlineMedium = TextStyle(fontSize = 22.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.1).sp),
    headlineSmall = TextStyle(fontSize = 18.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 17.sp, lineHeight = 26.sp, fontWeight = FontWeight.Medium),
    titleMedium = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium),
    titleSmall = TextStyle(fontSize = 13.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 22.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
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
