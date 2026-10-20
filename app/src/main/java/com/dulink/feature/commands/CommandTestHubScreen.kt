package com.dulink.feature.commands

import androidx.compose.foundation.background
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dulink.core.model.LinkState
import com.dulink.core.model.TransportType
import com.dulink.designsystem.*

/**
 * 从 SPP/BLE 已连接页的设置进入：先看当前通道，再选择一个已有指令集进入测试。
 * 导入 CSV/JSON 后直接进入新指令集，省一次点击。
 */
@Composable
fun CommandTestHubScreen(
    model: CommandsViewModel,
    transport: TransportType,
    onBack: () -> Unit,
    onOpenSet: (String) -> Unit,
    onManage: () -> Unit,
) {
    val sets by model.sets.collectAsStateWithLifecycle()
    val connection by model.connection.collectAsStateWithLifecycle()
    val link = if (transport == TransportType.BLE) connection.ble else connection.spp
    val ready = link is LinkState.Ready
    val scopeLabel = if (transport == TransportType.BLE) "BLE" else "SPP"
    val usable = sets.filter { set ->
        set.commands.isNotEmpty() && (set.transportScope == null || set.transportScope == scopeLabel)
    }
    Column(Modifier.fillMaxSize().background(DlColor.Page)) {
        DlTopBar(
            title = "测试模式",
            onBack = onBack,
            actions = { DlIconButton(TerminalGlyph, "管理指令集", onManage, iconSize = 20.dp) },
        )
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp).padding(top = 12.dp, bottom = 24.dp),
        ) {
            DlCard(contentPadding = PaddingValues(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(DlColor.AccentSubtle),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (transport == TransportType.BLE) BluetoothLineGlyph else TerminalGlyph,
                            null,
                            Modifier.size(21.dp),
                            tint = DlColor.Accent,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("$scopeLabel 测试通道", style = DlType.RowTitle)
                        Text(
                            when (link) {
                                is LinkState.Ready -> (link.endpoint.displayName ?: link.endpoint.address) + " · 会话 ${link.sessionId}"
                                is LinkState.Connecting -> "正在连接 ${link.endpoint.address}"
                                is LinkState.Failed -> "连接失败"
                                else -> "请先连接设备"
                            },
                            style = DlType.Caption,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    DlStatusChip(
                        if (ready) "已就绪" else "未连接",
                        tone = if (ready) DlTone.Success else DlTone.Neutral,
                    )
                }
                if (!ready) {
                    Spacer(Modifier.height(10.dp))
                    DlNotice(
                        "请先在 $scopeLabel 工作页连接目标设备。测试页会按当前会话发送，不会自动重连。",
                        tone = DlTone.Warning,
                    )
                } else if (transport == TransportType.BLE) {
                    Spacer(Modifier.height(10.dp))
                    DlNotice("BLE 需要在测试页选择写入端点；接收端点必须已在 GATT 工作页订阅。")
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BulkImportActions(
                    model = model,
                    onImported = { set -> onOpenSet(set.id) },
                    modifier = Modifier.weight(2f),
                )
                DlButton(
                    "管理",
                    onClick = onManage,
                    style = DlButtonStyle.Outline,
                    leading = SettingsGlyph,
                    dense = true,
                    height = 38.dp,
                    modifier = Modifier.weight(1f),
                )
            }
            DlSectionLabel("选择指令集", trailing = "${usable.size} 组")
            if (usable.isEmpty()) {
                DlEmptyState(
                    icon = TerminalGlyph,
                    title = "还没有可用指令集",
                    body = "导入 CSV/JSON，或到指令集管理里新建。导入的命令可在测试模式按备注直接发送。",
                )
            } else {
                usable.forEach { set ->
                    DlCard(modifier = Modifier.padding(bottom = 8.dp)) {
                        DlRow(
                            title = set.name,
                            subtitle = "${set.transportScope ?: "通用"} · ${set.commands.size} 条指令" +
                                if (set.sequences.isNotEmpty()) " · ${set.sequences.size} 组序列" else "",
                            onClick = { onOpenSet(set.id) },
                            leading = {
                                Box(
                                    Modifier.size(32.dp).clip(RoundedCornerShape(9.dp)).background(DlColor.Inset),
                                    contentAlignment = Alignment.Center,
                                ) { Icon(PlayGlyph, null, Modifier.size(15.dp), tint = DlColor.TextSecondary) }
                            },
                        )
                    }
                }
            }
            Text(
                "测试模式只发送单条指令，不执行序列；序列仍在指令集详情里运行。",
                style = DlType.Caption,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
    }
}
