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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dulink.app.DuLinkApplication
import com.dulink.core.data.InputPreferences
import com.dulink.core.model.*
import com.dulink.designsystem.*
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
fun PairedDeviceScreen(model: DebugViewModel, onBack: () -> Unit, onBle: () -> Unit, onSpp: () -> Unit, target: TransportEndpoint? = null, onSystemAction: (TransportEndpoint, Boolean) -> Unit) {
    val connection by model.connection.collectAsStateWithLifecycle()
    val discovery by model.discovery.collectAsStateWithLifecycle()
    val endpoint = target ?: connection.pairedEndpoint
    val app = LocalContext.current.applicationContext as DuLinkApplication
    val scope = rememberCoroutineScope()
    var uuidVisible by rememberSaveable { mutableStateOf(false) }
    var uuid by rememberSaveable { mutableStateOf("") }
    var uuidError by rememberSaveable { mutableStateOf<String?>(null) }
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
                            style = DlType.DeviceName.copy(fontSize = 19.sp, lineHeight = 26.sp),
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
            // 默认不高亮任何通道，用户点哪个就点亮哪个；已就绪只影响副标题文案。
            var pickedChannel by rememberSaveable { mutableStateOf<TransportType?>(null) }
            val bleReady = connection.ble is LinkState.Ready
            val sppReady = connection.spp is LinkState.Ready
            ChannelTile(
                icon = BluetoothLineGlyph,
                title = "BLE 调试",
                caption = if (bleReady) "打开 GATT 调试" else "选择 BLE 端点并浏览 GATT",
                primary = pickedChannel == TransportType.BLE,
                enabled = endpoint != null,
                onClick = {
                    pickedChannel = TransportType.BLE
                    onBle()
                },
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
                primary = pickedChannel == TransportType.CLASSIC_SPP,
                enabled = endpoint != null,
                onClick = {
                    pickedChannel = TransportType.CLASSIC_SPP
                    if (endpoint?.type == TransportType.CLASSIC_SPP && connection.spp !is LinkState.Ready) {
                        uuid = InputPreferences().sppUuid; uuidError = null; uuidVisible = true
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
            Text("断开或取消配对请到系统蓝牙设置。", style = DlType.Caption)
        }
    }
    if (uuidVisible) {
        DlAlertDialog(
            title = "SPP 连接配置",
            onDismiss = { if (!saving) uuidVisible = false },
            confirmLabel = if (saving) "正在连接…" else "确认连接",
            confirmEnabled = !saving,
            onConfirm = {
                val value = uuid.trim()
                val parsed = runCatching { UUID.fromString(value) }.getOrNull()
                if (parsed == null || !parsed.toString().equals(value, ignoreCase = true)) {
                    uuidError = "请输入完整 UUID：xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx"
                } else {
                    val selected = endpoint
                    if (selected != null) {
                        saving = true
                        scope.launch {
                            try {
                                app.preferences.uuid(parsed.toString())
                                model.connect(selected, parsed.toString())
                                uuidVisible = false
                                onSpp()
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                uuidError = "无法保存或发起连接，请重试"
                            } finally {
                                saving = false
                            }
                        }
                    }
                }
            },
            dismissLabel = "取消",
            text = {
                Text(endpoint?.displayName ?: endpoint?.address.orEmpty(), style = DlType.RowTitle)
                DlTextField(
                    value = uuid,
                    onValueChange = { uuid = it; uuidError = null },
                    enabled = !saving,
                    label = "RFCOMM 服务 UUID",
                    monospace = true,
                    isError = uuidError != null,
                    supportingText = uuidError ?: "按目标设备填写",
                    singleLine = true,
                )
                TextButtonCompat("使用标准串口 UUID", enabled = !saving) { uuid = InputPreferences().sppUuid; uuidError = null }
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
    // 未选中与页面其它卡片一致（白底/深灰底 + 发丝描边），点过之后才填实心蓝。
    val background = if (primary) DlColor.AccentFill else DlColor.Card
    val foreground = if (primary) DlColor.OnAccentFill else DlColor.TextPrimary
    val shape = RoundedCornerShape(DlDimen.CardCorner)
    val alpha = if (enabled) 1f else 0.45f
    Row(
        Modifier.fillMaxWidth().clip(shape)
            .background(background.copy(alpha = background.alpha * alpha))
            .then(if (primary) Modifier else Modifier.border(0.5.dp, DlColor.CardBorder.copy(alpha = alpha), shape))
            .then(if (enabled) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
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

@Composable
private fun TextButtonCompat(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Text(
        label,
        style = DlType.Button.copy(color = if (enabled) DlColor.Accent else DlColor.TextDisabled),
        modifier = Modifier.clip(RoundedCornerShape(8.dp))
            .then(if (enabled) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 8.dp, vertical = 8.dp),
    )
}
