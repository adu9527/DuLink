package com.dulink.feature.ota

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dulink.app.DuLinkApplication
import com.dulink.core.model.LinkState
import com.dulink.core.storage.AppStorage
import com.dulink.designsystem.*

@Composable
fun OtaVendorScreen(onBack: () -> Unit, onBes: () -> Unit) {
    val audit = LocalInteractionAudit.current
    val context = LocalContext.current
    // 副标题直接展示固件存放目录：去掉 /storage/emulated/0 前缀，只留应用可见的相对路径，用户照此放 .bin。
    val binPath = remember {
        runCatching {
            val full = AppStorage.bins(context).absolutePath
            @Suppress("DEPRECATION")
            val storageRoot = android.os.Environment.getExternalStorageDirectory()?.absolutePath
            if (!storageRoot.isNullOrEmpty() && full.startsWith("$storageRoot/")) full.substring(storageRoot.length + 1) else full
        }.getOrDefault("")
    }
    Column(Modifier.fillMaxSize().background(DlColor.Page)) {
        DlNavBar(onBack = onBack, backLabel = "主页")
        Column(
            Modifier.verticalScroll(rememberScrollState()),
        ) {
            Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 4.dp)) {
                Text("OTA 固件升级", style = DlType.LargeTitle.copy(fontSize = 24.sp, lineHeight = 30.sp))
                if (binPath.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text("bin文件存放路径", style = DlType.Caption, maxLines = 1)
                    Spacer(Modifier.height(1.dp))
                    Text(binPath, style = DlType.MonoSmall.copy(fontSize = 12.sp, lineHeight = 16.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Column(Modifier.padding(horizontal = 16.dp)) {
                Spacer(Modifier.height(12.dp))
                DlCard {
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable(role = Role.Button, onClickLabel = "进入 BES OTA") { audit("BES 恒玄", "选择厂商"); onBes() }
                            .heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DlIconTile(FirmwareGlyph, DlTiles.Orange, size = 40.dp, corner = 10.dp, iconSize = 22.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("BES 恒玄", style = DlType.RowTitle.copy(fontWeight = FontWeight.Medium))
                            Spacer(Modifier.height(1.dp))
                            Text("SPP / BLE 双通道 · 本地固件升级", style = DlType.RowMeta)
                        }
                        Icon(ChevronRightGlyph, null, Modifier.size(13.dp), tint = DlColor.TextTertiary)
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
fun BesChannelScreen(application: DuLinkApplication, onBack: () -> Unit, onChannel: (String) -> Unit) {
    val connection by application.connectionRepository.snapshot.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().background(DlColor.Page)) {
        DlNavBar(onBack = onBack, backLabel = "主页")
        Column(
            Modifier.verticalScroll(rememberScrollState()),
        ) {
            DlLargeTitle("BES OTA", subtitle = "恒玄方案 · 本地固件升级")
            Column(Modifier.padding(horizontal = 16.dp)) {
                DlSectionLabel("传输通道")
                DlCard {
                    OtaChannelCard(
                        title = "SPP",
                        nativeLabel = "SPP 2.0",
                        totaLabel = "SPP TOTA 2.0",
                        subtitle = "经典蓝牙串口",
                        icon = TerminalGlyph,
                        tile = DlTiles.Green,
                        link = connection.spp,
                        onClick = { application.systemLogger.interaction("SPP", "选择 OTA 通道"); onChannel("SPP") },
                    )
                    DlDivider()
                    OtaChannelCard(
                        title = "BLE",
                        nativeLabel = "BLE 2.0",
                        totaLabel = "BLE TOTA 2.0",
                        subtitle = "低功耗蓝牙",
                        icon = BluetoothLineGlyph,
                        tile = DlTiles.Blue,
                        link = connection.ble,
                        onClick = { application.systemLogger.interaction("BLE", "选择 OTA 通道"); onChannel("BLE") },
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text("固件需开启对应 OTA 服务。", style = DlType.Meta, modifier = Modifier.padding(horizontal = 4.dp))
                Spacer(Modifier.height(24.dp))
            }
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
    tile: androidx.compose.ui.graphics.Brush,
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
    val statusColor = when (tone) {
        DlTone.Success -> DlColor.Connected
        DlTone.Accent -> DlColor.Accent
        DlTone.Danger -> DlColor.Error
        else -> DlColor.TextSecondary
    }
    Row(
        Modifier.fillMaxWidth()
            .clickable(role = Role.Button, onClickLabel = "选择 $title 通道", onClick = onClick)
            .heightIn(min = 90.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DlIconTile(icon, tile, size = 40.dp, corner = 10.dp, iconSize = 22.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = DlType.RowTitle.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.weight(1f))
                Box(Modifier.size(7.dp).clip(CircleShape).background(if (tone == DlTone.Neutral) DlColor.DotIdle else statusColor))
                Spacer(Modifier.width(5.dp))
                Text(label, style = DlType.Meta.copy(color = statusColor), maxLines = 1)
            }
            Spacer(Modifier.height(2.dp))
            Text(subtitle, style = DlType.RowMeta)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DlTag(nativeLabel)
                DlTag(totaLabel)
            }
        }
        Spacer(Modifier.width(6.dp))
        Icon(ChevronRightGlyph, null, Modifier.size(13.dp), tint = DlColor.TextTertiary)
    }
}
