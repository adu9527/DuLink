package com.dulink.feature.home

import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.dulink.R
import com.dulink.core.model.ConnectionSnapshot
import com.dulink.core.model.LinkState
import com.dulink.core.model.TransportEndpoint
import com.dulink.core.model.TransportType
import com.dulink.designsystem.*

enum class HomeFeature { Ota, Ble, Spp }

@Composable
fun HomeScreen(
    connection: ConnectionSnapshot,
    onScan: () -> Unit,
    onConnect: () -> Unit,
    onConnectionActions: () -> Unit,
    onDeviceName: () -> Unit,
    onFeature: (HomeFeature) -> Unit,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = DlDimen.PagePadding).padding(top = DlDimen.TopSpacer),
    ) {
        val connected = connection.isHomeConnected
        val shape = RoundedCornerShape(DlDimen.HeroCorner)
        Box(
            Modifier.fillMaxWidth().heightIn(min = DlDimen.HeroHeight)
                .background(DlColor.Card, shape)
                .border(0.5.dp, DlColor.CardBorder, shape)
                .padding(vertical = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(contentAlignment = Alignment.Center) {
                    RippleRings(connected)
                    Box(
                        Modifier.size(DlDimen.RingCircle).clip(CircleShape).background(DlColor.AccentSubtle)
                            .clickable(role = Role.Button, onClickLabel = if (connected) "连接 BLE / SPP" else stringResource(R.string.select_device)) {
                                if (connected) onConnect() else onScan()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (connected) BluetoothGlyph else Icons.Default.Add,
                            stringResource(if (connected) R.string.connected else R.string.select_device),
                            tint = if (connected) DlColor.Accent else DlColor.AccentWeak,
                            modifier = Modifier.size(if (connected) 46.dp else 44.dp),
                        )
                    }
                }
                Spacer(Modifier.height(18.dp))
                Text(
                    connection.homeEndpoint?.displayName ?: connection.homeEndpoint?.address ?: stringResource(R.string.not_connected),
                    style = DlType.DeviceName.copy(color = if (connection.homeEndpoint == null) DlColor.TextTertiary else DlColor.TextPrimary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 16.dp).then(
                        if (connection.homeEndpoint != null) Modifier.clickable(onClick = onDeviceName) else Modifier,
                    ),
                )
                Spacer(Modifier.height(16.dp))
                // 胶囊按 106dp 等比放宽；窄屏机型按可用宽度收缩，并预留 20dp 内缩，避免贴死主卡边缘。
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val capsuleWidth = minOf(DlDimen.StatusWidth, (maxWidth - DlDimen.StatusGap * 2 - 20.dp) / 3)
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(DlDimen.StatusGap, Alignment.CenterHorizontally),
                    ) {
                        val classicConnected = connection.systemConnectedEndpoints.any { it.type == TransportType.CLASSIC_SPP }
                        HomeStatus("经典", if (classicConnected) "已连接" else "未连接", classicConnected, Modifier.width(capsuleWidth), onConnectionActions)
                        HomeStatus("BLE", connection.ble.homeLabel(), connection.ble is LinkState.Ready, Modifier.width(capsuleWidth)) { onFeature(HomeFeature.Ble) }
                        HomeStatus("SPP", connection.spp.homeLabel(), connection.spp is LinkState.Ready, Modifier.width(capsuleWidth)) { onFeature(HomeFeature.Spp) }
                    }
                }
            }
        }
        Spacer(Modifier.height(DlDimen.HeroToPrimary))
        val buttonShape = RoundedCornerShape(DlDimen.PrimaryCorner)
        Box(
            Modifier.fillMaxWidth().heightIn(min = DlDimen.PrimaryHeight)
                .clip(buttonShape).background(DlColor.AccentFill).clickable(role = Role.Button, onClick = onScan)
                .padding(vertical = 16.dp),
            contentAlignment = Alignment.Center,
        ) { Text(stringResource(R.string.scan_devices), style = DlType.PrimaryLabel) }
        Spacer(Modifier.height(24.dp))
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(DlDimen.FeatureGap)) {
            HomeFeature.entries.forEach { feature ->
                val label = when (feature) {
                    HomeFeature.Ota -> R.string.feature_ota
                    HomeFeature.Ble -> R.string.feature_ble
                    HomeFeature.Spp -> R.string.feature_spp
                }
                val cardShape = RoundedCornerShape(DlDimen.FeatureCorner)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = DlDimen.FeatureHeight)
                        .clip(cardShape).background(DlColor.Card)
                        .border(0.5.dp, DlColor.CardBorder, cardShape)
                        .clickable(role = Role.Button) { onFeature(feature) }
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(DlDimen.FeatureIconBackground)
                            .clip(RoundedCornerShape(DlDimen.FeatureIconCorner))
                            .background(DlColor.AccentSubtle),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            when (feature) {
                                HomeFeature.Ota -> FirmwareGlyph
                                HomeFeature.Ble -> BluetoothLineGlyph
                                HomeFeature.Spp -> TerminalGlyph
                            },
                            null,
                            tint = DlColor.Accent,
                            modifier = Modifier.size(DlDimen.FeatureIconSize),
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Text(stringResource(label), style = DlType.CardTitle)
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/**
 * 通道状态胶囊：描边即空闲，填充即连通。
 *
 * 未连接只用 0.5dp 描边表达"空位"，不给底色，避免主卡里出现三块灰方框；
 * 已连接整块填充成功浅绿，扫视时先看到哪块亮了，而不是去读三遍"未连接"。
 * 状态语义务必通过 stateDescription 播报，不能只靠颜色区分。
 */
@Composable
private fun HomeStatus(title: String, status: String, connected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val failed = status == "连接失败"
    val busy = status == "连接中" || status == "断开中"
    val filled = failed || connected || busy
    val dotColor = when {
        failed -> DlColor.Error
        connected -> DlColor.Connected
        busy -> DlColor.Accent
        else -> DlColor.DotIdle
    }
    val labelColor = when {
        failed -> DlColor.Error
        connected -> DlColor.Connected
        busy -> DlColor.TextPrimary
        else -> DlColor.TextSecondary
    }
    Row(
        modifier
            .clip(CircleShape)
            .background(
                when {
                    failed -> DlColor.ErrorSubtle
                    connected -> DlColor.SuccessSubtle
                    busy -> DlColor.Inset
                    else -> Color.Transparent
                },
            )
            .then(if (filled) Modifier else Modifier.border(0.5.dp, DlColor.StrokeIdle, CircleShape))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { stateDescription = status }
            .heightIn(min = DlDimen.StatusHeight)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.size(8.dp).background(dotColor, CircleShape))
        Spacer(Modifier.width(7.dp))
        Text(
            title,
            style = DlType.Pill.copy(color = labelColor, fontWeight = FontWeight.Medium, fontSize = 14.sp),
            maxLines = 1,
        )
    }
}

private fun LinkState.homeLabel(): String = when (this) {
    LinkState.Disconnected -> "未连接"
    is LinkState.Connecting, is LinkState.Discovering -> "连接中"
    is LinkState.Ready -> "已连接"
    LinkState.Disconnecting -> "断开中"
    is LinkState.Failed -> "连接失败"
}

@Composable
private fun RippleRings(connected: Boolean) {
    val mix by animateFloatAsState(if (connected) 1f else 0f, tween(600), label = "connectionRipple")
    val currentMix by rememberUpdatedState(mix)
    val context = LocalContext.current
    var animationScale by remember { mutableFloatStateOf(1f) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        animationScale = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }
    var phase by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(animationScale) {
        if (animationScale <= 0f) return@LaunchedEffect
        var previous = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                val duration = 2100f + 1100f * currentMix
                phase = (phase + (now - previous) / 1_000_000f / duration / animationScale) % 1f
                previous = now
            }
        }
    }
    val accent = DlColor.Accent
    Canvas(Modifier.size(DlDimen.RingCanvas)) {
        val baseRadius = DlDimen.RingCircle.toPx() / 2f
        val stroke = Stroke(1.dp.toPx())
        if (animationScale <= 0f) {
            drawCircle(accent.copy(alpha = .26f), baseRadius, style = stroke)
        } else {
            // 波纹只作背景呼吸，不抢设备名与按钮；深色下高 alpha 会显得像监控雷达。
            val peak = .32f - .12f * mix
            val endScale = 1.86f - .06f * mix
            repeat(3) { index ->
                val ringPhase = (phase + index / 3f) % 1f
                val radius = baseRadius * (1f + (endScale - 1f) * ringPhase)
                if (radius <= size.minDimension / 2f) {
                    drawCircle(accent.copy(alpha = peak * (1f - ringPhase)), radius, style = stroke)
                }
            }
        }
    }
}

@Preview(name = "首页 · 未连接", showBackground = true)
@Composable
private fun HomeIdlePreview() {
    DuLinkTheme { HomeScreen(ConnectionSnapshot(), {}, {}, {}, {}, {}) }
}

@Preview(name = "首页 · Ready（仅预览）", showBackground = true)
@Composable
private fun HomeReadyPreview() {
    val endpoint = TransportEndpoint(TransportType.BLE, "preview", "BLE 预览设备")
    DuLinkTheme { HomeScreen(ConnectionSnapshot(endpoint, ble = LinkState.Ready(endpoint)), {}, {}, {}, {}, {}) }
}
