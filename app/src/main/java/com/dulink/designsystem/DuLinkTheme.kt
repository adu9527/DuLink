package com.dulink.designsystem

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object DlColor {
    val Page = Color(0xFFF4F4F7)
    val Card = Color.White
    val AccentSubtle = Color(0xFFEEF1FE)
    val SuccessSubtle = Color(0xFFEDF7F2)
    val NeutralSubtle = Color(0xFFF2F2F5)
    val TextPrimary = Color(0xFF141418)
    val TextSecondary = Color(0xFF8E8E98)
    val TextTertiary = Color(0xFFA8A8B0)
    val TextDisabled = Color(0xFFB8B8C2)
    val Divider = Color(0xFFE4E4E9)
    val Accent = Color(0xFF2F55F2)
    val AccentWeak = Color(0xFF9BAAF3)
    val Connected = Color(0xFF1D9E75)
    val DotIdle = Color(0xFF9B9BA4)
    val ShadowCard = Color(0x1A141423)
    val ShadowFeature = Color(0x12141423)
    val ShadowPrimary = Color(0x382F55F2)
}

object DlDimen {
    val PagePadding = 16.dp
    val TopSpacer = 38.dp
    val HeroHeight = 314.dp
    val HeroCorner = 26.dp
    val RingCircle = 108.dp
    val RingCanvas = 200.dp
    val PrimaryHeight = 54.dp
    val PrimaryCorner = 16.dp
    val FeatureHeight = 150.dp
    val FeatureCorner = 22.dp
    val FeatureGap = 10.dp
    val HeroToPrimary = 24.dp
    val PrimaryToSection = 32.dp
    val SectionToCards = 10.dp
    val NavHeight = 56.dp
}

object DlType {
    val DeviceName = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.3).sp, color = DlColor.TextPrimary)
    val PrimaryLabel = TextStyle(fontSize = 14.5.sp, fontWeight = FontWeight.Medium, color = DlColor.Card)
    val Pill = TextStyle(fontSize = 12.sp)
    val CardTitle = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, color = DlColor.TextPrimary)
    val CardCaption = TextStyle(fontSize = 11.sp, color = DlColor.TextTertiary)
    val SectionLabel = TextStyle(fontSize = 13.sp, color = DlColor.TextSecondary)
    val NavLabel = TextStyle(fontSize = 10.sp)
}

@Composable
fun DuLinkTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = DlColor.Accent,
            onPrimary = DlColor.Card,
            background = DlColor.Page,
            onBackground = DlColor.TextPrimary,
            surface = DlColor.Card,
            onSurface = DlColor.TextPrimary,
            surfaceContainer = DlColor.Card,
        ),
        content = content,
    )
}
