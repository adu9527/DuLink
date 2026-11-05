package com.dulink.feature.home

import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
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
                .shadow(6.dp, shape, ambientColor = DlColor.ShadowCard, spotColor = DlColor.ShadowCard)
                .background(DlColor.Card, shape).padding(vertical = 14.dp),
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
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(DlDimen.StatusGap)) {
                    val classicConnected = connection.systemConnectedEndpoints.any { it.type == TransportType.CLASSIC_SPP }
                    HomeStatus("经典", if (classicConnected) "已连接" else "未连接", classicConnected, Modifier.weight(1f), onConnectionActions)
                    HomeStatus("BLE", connection.ble.homeLabel(), connection.ble is LinkState.Ready, Modifier.weight(1f)) { onFeature(HomeFeature.Ble) }
                    HomeStatus("SPP", connection.spp.homeLabel(), connection.spp is LinkState.Ready, Modifier.weight(1f)) { onFeature(HomeFeature.Spp) }
                }
            }
        }
        Spacer(Modifier.height(DlDimen.HeroToPrimary))
        val buttonShape = RoundedCornerShape(DlDimen.PrimaryCorner)
        Box(
            Modifier.fillMaxWidth().heightIn(min = DlDimen.PrimaryHeight)
                .shadow(8.dp, buttonShape, ambientColor = DlColor.ShadowPrimary, spotColor = DlColor.ShadowPrimary)
                .clip(buttonShape).background(DlColor.AccentFill).clickable(role = Role.Button, onClick = onScan)
                .padding(vertical = 16.dp),
            contentAlignment = Alignment.Center,
        ) { Text(stringResource(R.string.scan_devices), style = DlType.PrimaryLabel) }
        Spacer(Modifier.height(DlDimen.PrimaryToSection))
        Text(stringResource(R.string.quick_actions), style = DlType.SectionLabel)
        Spacer(Modifier.height(DlDimen.SectionToCards))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DlDimen.FeatureGap)) {
            HomeFeature.entries.forEach { feature ->
                val (label, caption) = when (feature) {
                    HomeFeature.Ota -> R.string.ota to R.string.ota_caption
                    HomeFeature.Ble -> R.string.ble to R.string.ble_caption
                    HomeFeature.Spp -> R.string.spp to R.string.spp_caption
                }
                val cardShape = RoundedCornerShape(DlDimen.FeatureCorner)
                Column(
                    Modifier.weight(1f).heightIn(min = DlDimen.FeatureHeight)
                        .shadow(3.dp, cardShape, ambientColor = DlColor.ShadowFeature, spotColor = DlColor.ShadowFeature)
                        .clip(cardShape).background(DlColor.Card).clickable(role = Role.Button) { onFeature(feature) }
                        .padding(vertical = 24.dp, horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    val foreground = DlColor.TextPrimary
                    val background = DlColor.WorkbenchInset
                    Box(Modifier.size(DlDimen.FeatureIconBackground).background(background, RoundedCornerShape(DlDimen.FeatureIconCorner)), contentAlignment = Alignment.Center) {
                        Icon(when (feature) {
                            HomeFeature.Ota -> FirmwareGlyph
                            HomeFeature.Ble -> BluetoothLineGlyph
                            HomeFeature.Spp -> TerminalGlyph
                        }, null, tint = foreground, modifier = Modifier.size(DlDimen.FeatureIconSize))
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(label), style = DlType.CardTitle)
                    Spacer(Modifier.height(3.dp))
                    Text(stringResource(caption), style = DlType.CardCaption, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun HomeStatus(title: String, status: String, connected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val failed = status == "连接失败"
    val color = if (failed) DlColor.Error else DlColor.WorkbenchSecondary
    Column(modifier.clip(RoundedCornerShape(DlDimen.StatusCorner)).background(if (failed) DlColor.ErrorSubtle else if (connected) DlColor.SuccessSubtle else DlColor.NeutralSubtle)
        .clickable(role = Role.Button, onClick = onClick).heightIn(min = DlDimen.StatusHeight)
        .padding(horizontal = DlDimen.StatusHorizontalPadding, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(title, style = DlType.Pill.copy(color = color))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.size(6.dp).background(if (failed) DlColor.Error else if (connected) DlColor.Connected else DlColor.DotIdle, CircleShape))
            // 状态值跟随语义色，避免"已连接"和"未连接"都是一片灰。
            Text(
                status,
                style = DlType.Pill.copy(
                    color = when {
                        failed -> DlColor.Error
                        connected -> DlColor.Connected
                        else -> color
                    },
                ),
            )
        }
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
