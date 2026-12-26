package com.dulink.feature.debug

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dulink.core.model.*
import com.dulink.designsystem.*
import kotlinx.coroutines.launch

@Composable
fun PairedDeviceScreen(model: DebugViewModel, onBack: () -> Unit, onBle: () -> Unit, onSpp: () -> Unit, target: TransportEndpoint? = null, onSystemAction: (TransportEndpoint, Boolean) -> Unit) {
    val connection by model.connection.collectAsStateWithLifecycle()
    val discovery by model.discovery.collectAsStateWithLifecycle()
    val endpoint = target ?: connection.pairedEndpoint
    val scope = rememberCoroutineScope()
    if (endpoint == null) {
        // 设备已不在系统配对里（刚取消配对或被系统侧移除）：不展示「名称未获取」的空壳详情页，自动退回上一页。
        LaunchedEffect(Unit) { onBack() }
        return
    }
    var uuidVisible by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val paired = endpoint != null && (connection.pairedEndpoint?.address == endpoint.address || (discovery.classic + discovery.blePaired).any { it.address == endpoint.address })
    val systemConnected = endpoint != null && connection.systemConnectedEndpoints.any { it.address == endpoint.address }
    val channelReady = endpoint != null && listOf(connection.ble, connection.spp).any { it is LinkState.Ready && it.endpoint.address == endpoint.address }
    val connected = systemConnected || channelReady
    Column(Modifier.fillMaxSize().background(DlColor.Page)) {
        DlTopBar("设备详情", onBack = onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState())
                .padding(horizontal = DlDimen.PagePadding).padding(top = 16.dp, bottom = 28.dp),
        ) {
            DlCard(contentPadding = PaddingValues(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(46.dp).clip(RoundedCornerShape(13.dp)).background(DlColor.AccentSubtle),
                        contentAlignment = Alignment.Center,
                    ) { Icon(BluetoothLineGlyph, null, Modifier.size(24.dp), tint = DlColor.Accent) }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            endpoint?.displayName ?: "名称未获取",
                            style = DlType.DeviceName,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            endpoint?.address.orEmpty(),
                            style = DlType.MonoSmall.copy(color = DlColor.TextSecondary),
                            maxLines = 1,
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DlStatusChip(
                        label = when {
                            channelReady -> "调试通道就绪"
                            systemConnected -> "系统已连接"
                            paired -> "系统已配对"
                            else -> "尚未配对"
                        },
                        tone = when {
                            channelReady || systemConnected -> DlTone.Success
                            paired -> DlTone.Accent
                            else -> DlTone.Neutral
                        },
                    )
                    if (connection.ble is LinkState.Ready) DlTag("BLE", tone = DlTone.Accent)
                    if (connection.spp is LinkState.Ready) DlTag("SPP", tone = DlTone.Accent)
                }
            }

            DlSectionLabel("调试通道")
            // 只有该设备的通道真正就绪（已选中并连接成功）才高亮；仅点进过或未连接保持普通卡片，避免回来仍亮着。
            val bleReady = (connection.ble as? LinkState.Ready)?.endpoint?.address.equals(endpoint.address, ignoreCase = true)
            val sppReady = (connection.spp as? LinkState.Ready)?.endpoint?.address.equals(endpoint.address, ignoreCase = true)
            ChannelTile(
                icon = BluetoothLineGlyph,
                title = "BLE 调试",
                caption = if (bleReady) "打开 GATT 调试" else "选择 BLE 端点并浏览 GATT",
                primary = bleReady,
                enabled = endpoint != null,
                onClick = onBle,
            )
            Spacer(Modifier.height(8.dp))
            ChannelTile(
                icon = TerminalGlyph,
                title = "SPP 串口",
                caption = when {
                    sppReady -> "打开字节终端"
                    endpoint?.type == TransportType.BLE -> "选择经典蓝牙端点"
                    else -> "连接当前设备"
                },
                primary = sppReady,
                enabled = endpoint != null,
                onClick = {
                    if (endpoint?.type == TransportType.CLASSIC_SPP && !sppReady) {
                        uuidVisible = true
                    } else onSpp()
                },
            )
            Spacer(Modifier.height(10.dp))

            DlSectionLabel("设备管理")
            DlCard {
                DlRow(
                    "断开设备",
                    leading = { Icon(PowerGlyph, null, Modifier.size(18.dp), tint = DlColor.TextSecondary) },
                    onClick = endpoint?.let { ep -> { onSystemAction(ep, false) } },
                )
                DlDivider(startPadding = 44.dp)
                DlRow(
                    "断开并清除配对",
                    leading = { Icon(ClearGlyph, null, Modifier.size(18.dp), tint = DlColor.Error) },
                    danger = true,
                    onClick = endpoint?.let { ep -> { onSystemAction(ep, true) } },
                )
            }
            Spacer(Modifier.height(12.dp))
            Text("取消配对会直接移除手机系统蓝牙中的配对记录，之后需要重新配对。", style = DlType.Caption)
        }
    }
    if (uuidVisible) {
        SppUuidDialog(
            title = "SPP 连接配置",
            confirmLabel = if (saving) "正在连接…" else "确认连接",
            onDismiss = { if (!saving) uuidVisible = false },
            onConfirm = { value ->
                val selected = endpoint
                if (selected != null) {
                    saving = true
                    scope.launch {
                        try {
                            model.connect(selected, value)
                            uuidVisible = false
                            onSpp()
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            saving = false
                        }
                    }
                }
            },
        )
    }
}

@Composable
private fun ChannelTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    caption: String,
    primary: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val audit = LocalInteractionAudit.current
    // 未选中与页面其它卡片一致（白底/深灰底 + 发丝描边），点过之后才填实心蓝。
    val background = if (primary) DlColor.AccentFill else DlColor.Card
    val foreground = if (primary) DlColor.OnAccentFill else DlColor.TextPrimary
    val shape = RoundedCornerShape(DlDimen.CardCorner)
    val alpha = if (enabled) 1f else 0.45f
    Row(
        Modifier.fillMaxWidth().clip(shape)
            .background(background.copy(alpha = background.alpha * alpha))
            .then(if (primary) Modifier else Modifier.border(0.5.dp, DlColor.CardBorder.copy(alpha = alpha), shape))
            .then(if (enabled) Modifier.clickable(role = Role.Button, onClick = auditedAction(audit, title, "打开通道", onClick)) else Modifier)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(30.dp).clip(RoundedCornerShape(9.dp))
                .background(if (primary) foreground.copy(alpha = 0.16f) else DlColor.AccentSubtle),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                null,
                Modifier.size(17.dp),
                tint = if (primary) foreground.copy(alpha = alpha) else DlColor.Accent.copy(alpha = alpha),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = DlType.RowTitle.copy(color = foreground.copy(alpha = alpha)))
            Text(
                caption,
                style = DlType.Caption.copy(color = if (primary) foreground.copy(alpha = 0.78f * alpha) else DlColor.TextSecondary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            ChevronRightGlyph,
            null,
            Modifier.size(16.dp),
            tint = if (primary) foreground.copy(alpha = alpha) else DlColor.TextTertiary,
        )
    }
}
