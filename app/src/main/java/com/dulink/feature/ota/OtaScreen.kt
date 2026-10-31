package com.dulink.feature.ota

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dulink.app.DuLinkApplication
import com.dulink.core.model.LinkState
import com.dulink.designsystem.*

/**
 * OTA 厂商入口。目前仅接入 BES，仍保留独立入口，便于后续增加芯片方案；
 * OTA 工作页不显示具体耳机型号。
 */
@Composable
fun OtaVendorScreen(onBack: () -> Unit, onBes: () -> Unit) {
    val audit = LocalInteractionAudit.current
    Column(Modifier.fillMaxSize().background(DlColor.Page)) {
        DlTopBar("OTA 固件升级", onBack = onBack)
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = DlDimen.PagePadding),
        ) {
            Spacer(Modifier.height(10.dp))
            Text("选择芯片方案", style = DlType.PageTitle)
            Spacer(Modifier.height(5.dp))
            Text("目前仅接入 BES 恒玄方案。", style = DlType.BodySecondary)
            Spacer(Modifier.height(18.dp))
            DlCard {
                Row(
                    Modifier.fillMaxWidth()
                        .clickable(role = Role.Button, onClickLabel = "进入 BES OTA") { audit("BES 恒玄", "选择厂商"); onBes() }
                        .heightIn(min = 104.dp)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(DlColor.AccentSubtle),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(FirmwareGlyph, null, Modifier.size(24.dp), tint = DlColor.Accent)
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("BES 恒玄", style = DlType.RowTitle.copy(fontSize = 17.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold))
                        Spacer(Modifier.height(3.dp))
                        Text("SPP / BLE 双通道 · 本地固件升级", style = DlType.Meta)
                    }
                    Icon(ChevronRightGlyph, null, Modifier.size(16.dp), tint = DlColor.TextTertiary)
                }
            }
            Spacer(Modifier.height(12.dp))
            Text("固件从 bin 目录选择；升级时保持前台。", style = DlType.Caption)
            Spacer(Modifier.height(24.dp))
        }
    }
}

/**
 * BES 通道选择。用户只在这里选 SPP / BLE，不再选择具体型号；
 * 进入工作页后再选择协议、连接设备并开始升级。
 */
@Composable
fun BesChannelScreen(application: DuLinkApplication, onBack: () -> Unit, onChannel: (String) -> Unit) {
    val connection by application.connectionRepository.snapshot.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().background(DlColor.Page)) {
        DlTopBar("BES OTA", onBack = onBack, subtitle = "恒玄方案 · 本地固件升级")
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = DlDimen.PagePadding),
        ) {
            Spacer(Modifier.height(10.dp))
            Text("选择传输通道", style = DlType.PageTitle)
            Spacer(Modifier.height(5.dp))
            Text("先选通道，再连接设备并选择协议。", style = DlType.BodySecondary)
            Spacer(Modifier.height(18.dp))
            OtaChannelCard(
                title = "SPP",
                nativeLabel = "SPP 2.0",
                totaLabel = "SPP TOTA 2.0",
                subtitle = "经典蓝牙串口",
                icon = TerminalGlyph,
                link = connection.spp,
                onClick = { application.systemLogger.interaction("SPP", "选择 OTA 通道"); onChannel("SPP") },
            )
            Spacer(Modifier.height(12.dp))
            OtaChannelCard(
                title = "BLE",
                nativeLabel = "BLE 2.0",
                totaLabel = "BLE TOTA 2.0",
                subtitle = "低功耗蓝牙",
                icon = BluetoothLineGlyph,
                link = connection.ble,
                onClick = { application.systemLogger.interaction("BLE", "选择 OTA 通道"); onChannel("BLE") },
            )
            Spacer(Modifier.height(16.dp))
            Text("固件需开启对应 OTA 服务。", style = DlType.Caption)
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun OtaChannelCard(
    title: String,
    nativeLabel: String,
    totaLabel: String,
    subtitle: String,
    icon: ImageVector,
    link: LinkState,
    onClick: () -> Unit,
) {
    val tone = when (link) {
        is LinkState.Ready -> DlTone.Success
        is LinkState.Connecting, is LinkState.Discovering -> DlTone.Accent
        is LinkState.Failed -> DlTone.Danger
        else -> DlTone.Neutral
    }
    val label = when (link) {
        is LinkState.Ready -> "已连接"
        is LinkState.Connecting, is LinkState.Discovering -> "连接中"
        is LinkState.Failed -> "连接异常"
        LinkState.Disconnecting -> "断开中"
        LinkState.Disconnected -> "未连接"
    }
    DlCard {
        Row(
            Modifier.fillMaxWidth()
                .clickable(role = Role.Button, onClickLabel = "选择 $title 通道", onClick = onClick)
                .heightIn(min = 112.dp)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(50.dp).clip(RoundedCornerShape(15.dp)).background(DlColor.AccentSubtle),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, Modifier.size(25.dp), tint = DlColor.Accent)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title,
                        style = DlType.RowTitle.copy(fontSize = 19.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
                    )
                    Spacer(Modifier.width(8.dp))
                    DlStatusChip(label, tone = tone)
                }
                Spacer(Modifier.height(2.dp))
                Text(subtitle, style = DlType.Meta)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DlTag(nativeLabel)
                    DlTag(totaLabel)
                }
            }
            Spacer(Modifier.width(8.dp))
            Icon(ChevronRightGlyph, null, Modifier.size(17.dp), tint = DlColor.TextTertiary)
        }
    }
}
