package com.dulink.feature.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import kotlinx.coroutines.delay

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
    val audit = LocalInteractionAudit.current
    val connected = connection.isHomeConnected
    val deviceLabel = connection.homeEndpoint?.let { it.displayName?.takeIf(String::isNotBlank) ?: it.address } ?: "未连接"
    val classicConnected = connection.systemConnectedEndpoints.any { it.type == TransportType.CLASSIC_SPP }

    Column(
        Modifier.fillMaxSize().background(DlColor.Page).verticalScroll(rememberScrollState()),
    ) {
        Spacer(Modifier.height(4.dp))
        DlLargeTitle("DuLink")

        DlCard(
            modifier = Modifier.padding(horizontal = 16.dp).padding(top = 10.dp),
        ) {
            DeviceVisual(
                connected = connected,
                onCoreClick = {
                    audit(if (connected) "设备详情" else "扫描设备", "点击设备核心")
                    if (connected) onConnect() else onScan()
                },
            )
            Text(
                deviceLabel,
                style = DlType.RowTitle.copy(
                    fontWeight = FontWeight.SemiBold,
                    color = if (connected) DlColor.TextPrimary else DlColor.TextSecondary,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 10.dp)
                    .then(
                        if (connected) Modifier.clickable(role = Role.Button, onClickLabel = "设备名称") {
                            audit("设备名称", "查看设备名称"); onDeviceName()
                        } else Modifier,
                    ),
            )
            DlDivider(startPadding = 16.dp)
            ChannelRow("经典蓝牙", if (classicConnected) "已连接" else "未连接", classicConnected, false, onConnectionActions)
            DlDivider(startPadding = 16.dp)
            ChannelRow("BLE", connection.ble.homeLabel(), connection.ble is LinkState.Ready, connection.ble is LinkState.Failed, { onFeature(HomeFeature.Ble) })
            DlDivider(startPadding = 16.dp)
            ChannelRow("SPP", connection.spp.homeLabel(), connection.spp is LinkState.Ready, connection.spp is LinkState.Failed, { onFeature(HomeFeature.Spp) })
        }

        DlButton(
            label = "扫描设备",
            onClick = onScan,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 16.dp),
            leading = SignalWavesGlyph,
            height = 50.dp,
        )

        DlSectionLabel("工具", Modifier.padding(horizontal = 16.dp).padding(top = 8.dp))
        DlCard(modifier = Modifier.padding(horizontal = 16.dp)) {
            ToolRow("OTA 固件升级", FirmwareGlyph, DlTiles.Orange) { onFeature(HomeFeature.Ota) }
            DlDivider(startPadding = 62.dp)
            ToolRow("BLE 调试", BluetoothLineGlyph, DlTiles.Blue) { onFeature(HomeFeature.Ble) }
            DlDivider(startPadding = 62.dp)
            ToolRow("SPP 串口", TerminalGlyph, DlTiles.Green) { onFeature(HomeFeature.Spp) }
        }
        Spacer(Modifier.height(128.dp))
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
private fun ChannelRow(title: String, status: String, connected: Boolean, failed: Boolean, onClick: () -> Unit) {
    val audit = LocalInteractionAudit.current
    val statusColor = when {
        failed -> DlColor.Error
        connected -> DlColor.Connected
        else -> DlColor.TextSecondary
    }
    Row(
        Modifier.fillMaxWidth()
            .clickable(role = Role.Button, onClick = { audit(title, "打开通道"); onClick() })
            .heightIn(min = 44.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (connected) DlColor.StateGreen else DlColor.DotIdle))
        Spacer(Modifier.width(10.dp))
        Text(title, style = DlType.RowTitle, modifier = Modifier.weight(1f))
        Text(status, style = DlType.Pill.copy(color = statusColor), maxLines = 1)
        Spacer(Modifier.width(5.dp))
        Icon(ChevronRightGlyph, null, Modifier.size(13.dp), tint = DlColor.TextTertiary)
    }
}

@Composable
private fun ToolRow(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, brush: androidx.compose.ui.graphics.Brush, onClick: () -> Unit) {
    val audit = LocalInteractionAudit.current
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = { audit(title, "打开工具"); onClick() })
            .heightIn(min = 50.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DlIconTile(icon, brush, size = 34.dp, corner = 9.dp, iconSize = 19.dp)
        Spacer(Modifier.width(12.dp))
        Text(title, style = DlType.RowTitle, modifier = Modifier.weight(1f))
        Icon(ChevronRightGlyph, null, Modifier.size(13.dp), tint = DlColor.TextTertiary)
    }
}

@Composable
private fun DeviceVisual(connected: Boolean, onCoreClick: () -> Unit) {
    var boosting by remember { mutableStateOf(false) }
    var tapped by remember { mutableStateOf(false) }
    LaunchedEffect(boosting) {
        if (boosting) {
            delay(1100)
            boosting = false
        }
    }
    val tapProgress = remember { Animatable(1f) }
    LaunchedEffect(tapped) {
        if (tapped) {
            tapProgress.snapTo(0f)
            tapProgress.animateTo(1f, tween(900))
            tapped = false
        }
    }

    val transition = rememberInfiniteTransition(label = "deviceVisual")
    val spin = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (connected) 48000 else if (boosting) 900 else 4200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "spin",
    )
    val breath = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(4800, easing = LinearEasing), RepeatMode.Restart),
        label = "breath",
    )
    val ping = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (boosting) 1050 else 3600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "ping",
    )

    val lineColor = if (connected) DlColor.StateGreenLine else DlColor.StateBlueLine
    val coreBg = if (connected) DlColor.StateGreenTint else DlColor.StateBlueTint
    val coreBgStrong = if (connected) DlColor.StateGreenTintStrong else DlColor.StateBlueTintStrong
    val coreBorder = if (connected) DlColor.StateGreenBorder else DlColor.StateBlueBorder
    val coreInk = if (connected) DlColor.StateGreenInk else DlColor.StateBlueInk

    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val coreScale by animateFloatAsState(if (pressed) 0.93f else if (boosting) 0.96f else 1f, tween(120), label = "coreScale")

    Box(Modifier.fillMaxWidth().height(158.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(width = 148.dp, height = 158.dp)) {
            val center = androidx.compose.ui.geometry.Offset(size.width / 2f, size.height / 2f)
            val outerR = 66.dp.toPx()
            val innerR = 53.dp.toPx()
            drawCircle(lineColor.copy(alpha = if (connected) 0.42f else 0.30f), outerR, center, style = Stroke(1.2.dp.toPx()))
            drawCircle(lineColor.copy(alpha = 0.16f), innerR, center, style = Stroke(1.dp.toPx()))

            if (!connected) {
                val base = spin.value * 360f
                val rectTopLeft = androidx.compose.ui.geometry.Offset(center.x - outerR, center.y - outerR)
                val rectSize = androidx.compose.ui.geometry.Size(outerR * 2f, outerR * 2f)
                drawArc(
                    color = lineColor.copy(alpha = 0.28f),
                    startAngle = base + 212f,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = rectTopLeft,
                    size = rectSize,
                    style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round),
                )
                drawArc(
                    color = lineColor.copy(alpha = 0.80f),
                    startAngle = base + 292f,
                    sweepAngle = 62f,
                    useCenter = false,
                    topLeft = rectTopLeft,
                    size = rectSize,
                    style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round),
                )
                repeat(2) { index ->
                    val p = (ping.value + index * 0.5f) % 1f
                    val eased = 1f - (1f - p) * (1f - p)
                    val radius = 44.dp.toPx() + (66.dp.toPx() - 44.dp.toPx()) * eased
                    drawCircle(
                        color = lineColor.copy(alpha = 0.34f * (1f - p)),
                        radius = radius,
                        center = center,
                        style = Stroke(1.dp.toPx()),
                    )
                }
            } else {
                val p = breath.value
                val eased = 1f - (1f - p) * (1f - p)
                val radius = 48.dp.toPx() + (66.dp.toPx() - 48.dp.toPx()) * eased
                drawCircle(
                    color = lineColor.copy(alpha = 0.26f * (1f - p)),
                    radius = radius,
                    center = center,
                    style = Stroke(1.dp.toPx()),
                )
                if (tapProgress.value < 1f) {
                    val tp = tapProgress.value
                    val tapR = 44.dp.toPx() + (62.dp.toPx() - 44.dp.toPx()) * tp
                    drawCircle(
                        color = lineColor.copy(alpha = 0.50f * (1f - tp)),
                        radius = tapR,
                        center = center,
                        style = Stroke(1.5.dp.toPx()),
                    )
                }
            }
        }

        Box(
            Modifier.size(88.dp)
                .graphicsLayer { scaleX = coreScale; scaleY = coreScale }
                .clip(CircleShape)
                .background(if (pressed || boosting) coreBgStrong else coreBg)
                .border(1.dp, coreBorder, CircleShape)
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    role = Role.Button,
                    onClickLabel = if (connected) "查看设备详情" else "扫描设备",
                ) {
                    if (connected) {
                        tapped = true
                    } else {
                        boosting = true
                    }
                    onCoreClick()
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (connected) BluetoothLineGlyph else AddGlyph,
                contentDescription = null,
                modifier = Modifier.size(36.dp),
                tint = coreInk,
            )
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
