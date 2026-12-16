package com.dulink.feature.debug

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dulink.app.DuLinkApplication
import com.dulink.core.model.*
import com.dulink.designsystem.*
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private const val DefaultSppUuid = "00001101-0000-1000-8000-00805f9b34fb"
private const val ScanRefreshCooldownMs = 1_500L
private const val ScanRoundGapSeconds = 10

private enum class ScanMode(val label: String) { Classic("经典蓝牙"), Ble("BLE"), Spp("SPP") }

@Composable
fun ScanScreen(
    model: DebugViewModel,
    onBack: () -> Unit,
    initialClassic: Boolean = false,
    pairingOnly: Boolean = false,
    onPaired: () -> Unit = {},
    selectOnly: Boolean = false,
    connectOnSelect: Boolean = false,
    connectUuid: String = "",
    onConnected: (TransportType) -> Unit,
) {
    val discovery by model.discovery.collectAsStateWithLifecycle()
    val environment by model.environment.collectAsStateWithLifecycle()
    val initialMode = when {
        selectOnly -> if (initialClassic) ScanMode.Spp else ScanMode.Ble
        pairingOnly -> ScanMode.Classic
        initialClassic -> ScanMode.Spp
        else -> ScanMode.Ble
    }
    var modeName by rememberSaveable { mutableStateOf(initialMode.name) }
    val mode = runCatching { ScanMode.valueOf(modeName) }.getOrDefault(initialMode)
    val classic = mode != ScanMode.Ble
    var query by rememberSaveable { mutableStateOf("") }
    var minimumRssi by rememberSaveable { mutableStateOf<Int?>(null) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    var sppUuidTarget by remember { mutableStateOf<TransportEndpoint?>(null) }
    var foreground by remember { mutableStateOf(true) }
    var refreshGeneration by remember { mutableIntStateOf(0) }
    var refreshing by remember { mutableStateOf(false) }
    var countdown by remember { mutableIntStateOf(0) }
    var pairedExpanded by rememberSaveable { mutableStateOf(true) }
    var waitingPair by remember { mutableStateOf<String?>(null) }
    val connection by model.connection.collectAsStateWithLifecycle()
    var sortedNearby by remember { mutableStateOf(discovery.classicNearby) }
    val latestNearby by rememberUpdatedState(discovery.classicNearby)
    var sortedBle by remember { mutableStateOf(discovery.devices.byBleSignal()) }
    val latestBle by rememberUpdatedState(discovery.devices)
    val expandedNow by rememberUpdatedState(expanded)
    LaunchedEffect(Unit) { while (true) { if (expandedNow == null) sortedBle = latestBle.byBleSignal(); delay(1000) } }
    LaunchedEffect(Unit) { while (true) { if (expandedNow == null) sortedNearby = latestNearby.bySignal(); delay(1000) } }
    LaunchedEffect(mode) { expanded = null }
    val context = LocalContext.current
    val filter = remember(query, minimumRssi) { ScanFilter(query, minimumRssi) }
    val devices = remember(sortedBle, filter) { sortedBle.filter(filter::matches) }
    val nearby = sortedNearby.filter { filter.matches(it.endpoint) }
    val paired = (if (classic) discovery.classic else discovery.blePaired).byPairedAddress().filter { filter.matches(it) }
    var autoExpanded by remember { mutableStateOf(false) }
    val connectedRow = paired.firstOrNull { connection.isEndpointConnected(it) }?.let { "paired:${it.address}" }
        ?: nearby.firstOrNull { connection.isEndpointConnected(it.endpoint) }?.let { "nearby:${it.endpoint.address}" }
        ?: devices.firstOrNull { connection.isEndpointConnected(it.endpoint) }?.let { "ble:${it.endpoint.address}" }
    LaunchedEffect(connectedRow) {
        if (autoExpanded || connectedRow == null || expanded != null) return@LaunchedEffect
        if (connectedRow.startsWith("paired:")) pairedExpanded = true
        expanded = connectedRow
        autoExpanded = true
    }
    val total = if (classic) (discovery.classicNearby.map { it.endpoint.address } + discovery.classic.map { it.address }).distinct().size else (discovery.devices.map { it.endpoint.address } + discovery.blePaired.map { it.address }).distinct().size
    val visible = if (classic) (paired.map { it.address } + nearby.map { it.endpoint.address }).distinct().size else (paired.map { it.address } + devices.map { it.endpoint.address }).distinct().size
    val canAct = environment.supported && environment.enabled && environment.connectPermission &&
        environment.scanPermission && environment.locationEnabled
    val filtered = query.isNotBlank() || !classic && minimumRssi != null
    val link = if (classic) connection.spp else connection.ble
    val connecting = link is LinkState.Connecting || link is LinkState.Discovering
    val back = { if (expanded != null) expanded = null else onBack() }
    val chooseDevice: (TransportEndpoint) -> Unit = { endpoint ->
        model.select(endpoint)
        if (connectOnSelect) {
            val targetUuid = if (endpoint.type == TransportType.CLASSIC_SPP) connectUuid.ifBlank { DefaultSppUuid } else DefaultSppUuid
            model.connectOta(endpoint, targetUuid)
            onConnected(endpoint.type)
        } else onBack()
    }
    val scanning = discovery.scanning || discovery.classicScanning
    BackHandler(expanded != null) { expanded = null }
    DisposableEffect(Unit) { onDispose { model.stopScan() } }
    LaunchedEffect(refreshing) { if (refreshing) { delay(ScanRefreshCooldownMs); refreshing = false } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { foreground = false; model.stopScan() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { foreground = true; model.refresh() }
    LaunchedEffect(pairedExpanded) { if (pairedExpanded) model.refresh() }
    val currentDiscovery by rememberUpdatedState(discovery)
    LaunchedEffect(classic, canAct, foreground, refreshGeneration, discovery.pairingAddress, waitingPair, connecting) {
        countdown = 0
        if (!canAct || !foreground || discovery.pairingAddress != null || waitingPair != null || connecting) return@LaunchedEffect
        while (true) {
            model.scanRound(classic)
            delay(500)
            while (if (classic) currentDiscovery.classicScanning else currentDiscovery.scanning) delay(250)
            val wait = currentDiscovery.scanRetryAfter
            for (seconds in (if (wait > 0) wait else ScanRoundGapSeconds) downTo 1) { countdown = seconds; delay(1000) }
            countdown = 0
        }
    }
    LaunchedEffect(connection.pairedEndpoint, discovery.pairingAddress, waitingPair) {
        if (waitingPair != null && connection.pairedEndpoint?.address == waitingPair && discovery.pairingAddress == null) {
            waitingPair = null; onPaired()
        } else if (waitingPair != null && discovery.pairingAddress == null) waitingPair = null
    }
    val refreshEnabled = canAct && !connecting && discovery.pairingAddress == null && !refreshing
    val doRefresh: () -> Unit = {
        if (refreshEnabled) {
            refreshing = true; model.stopScan(); expanded = null; refreshGeneration++
        }
    }
    val title = when {
        selectOnly && connectOnSelect -> "连接 OTA ${if (classic) "SPP" else "BLE"} 设备"
        selectOnly -> "选择 OTA ${if (classic) "SPP" else "BLE"} 设备"
        pairingOnly -> "经典蓝牙设备"
        classic -> "SPP 连接设备"
        else -> "BLE 连接设备"
    }

    Box(Modifier.fillMaxSize().background(DlColor.Page)) {
        Column(Modifier.fillMaxSize()) {
            if (selectOnly) {
                DlTopBar(
                    title = title,
                    onBack = back,
                    actions = {
                        Row(
                            Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
                                .clickable(enabled = refreshEnabled, role = Role.Button, onClick = doRefresh)
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("刷新", style = DlType.Body.copy(color = if (refreshEnabled) DlColor.Accent else DlColor.TextDisabled))
                        }
                    },
                )
                Spacer(Modifier.height(4.dp))
                Box(Modifier.padding(horizontal = 16.dp)) {
                    DlSearchField(query, { query = it })
                }
            } else {
                DlNavBar(
                    onBack = back,
                    backLabel = "主页",
                    actions = {
                        Row(
                            Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
                                .clickable(enabled = refreshEnabled, role = Role.Button, onClick = doRefresh)
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(RefreshGlyph, null, Modifier.size(17.dp), tint = if (refreshEnabled) DlColor.Accent else DlColor.TextDisabled)
                            Spacer(Modifier.width(4.dp))
                            Text("刷新", style = DlType.Body.copy(color = if (refreshEnabled) DlColor.Accent else DlColor.TextDisabled))
                        }
                    },
                )
                Spacer(Modifier.height(2.dp))
                DlLargeTitle("扫描设备")
                DlSegmented(
                    options = ScanMode.entries.map { it.label },
                    selectedIndex = mode.ordinal,
                    onSelect = { index -> modeName = ScanMode.entries[index].name; expanded = null },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 6.dp),
                    height = 36.dp,
                )
                Spacer(Modifier.height(10.dp))
                Box(Modifier.padding(horizontal = 16.dp)) {
                    DlSearchField(query, { query = it })
                }
            }
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
            ) {
                item(key = "tools") {
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        if (!classic) {
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("RSSI", style = DlType.MonoSmall.copy(color = DlColor.TextSecondary), modifier = Modifier.padding(end = 2.dp))
                                listOf(null, -90, -80, -70).forEach { threshold ->
                                    DlFilterPill(
                                        text = threshold?.let { "≥ $it" } ?: "不限",
                                        selected = minimumRssi == threshold,
                                        onClick = { minimumRssi = threshold },
                                    )
                                }
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 32.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (scanning) {
                                SearchingLabel()
                            } else if (countdown > 0) {
                                Text("${countdown}s 后重新扫描", style = DlType.Meta)
                            } else {
                                Text(if (classic) mode.label else "BLE 广播", style = DlType.Meta)
                            }
                            Spacer(Modifier.weight(1f))
                            if (filtered) {
                                Text("$visible / $total 台", style = DlType.MonoSmall)
                                Spacer(Modifier.width(8.dp))
                            }
                            if (!selectOnly && !pairingOnly && !classic) {
                                Text(
                                    "精细筛选",
                                    style = DlType.Meta.copy(color = DlColor.Accent, fontWeight = FontWeight.Medium),
                                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { advanced = !advanced }.padding(horizontal = 4.dp, vertical = 4.dp),
                                )
                            } else if (!classic) {
                                if (!selectOnly) {
                                    Text(
                                        "精细筛选",
                                        style = DlType.Meta.copy(color = DlColor.Accent, fontWeight = FontWeight.Medium),
                                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { advanced = !advanced }.padding(horizontal = 4.dp, vertical = 4.dp),
                                    )
                                }
                            } else {
                                Text(
                                    "系统蓝牙配对",
                                    style = DlType.Meta.copy(color = DlColor.Accent, fontWeight = FontWeight.Medium),
                                    modifier = Modifier.clip(RoundedCornerShape(8.dp))
                                        .clickable(role = Role.Button) { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
                                        .padding(horizontal = 4.dp, vertical = 4.dp),
                                )
                            }
                        }
                        if (advanced && !classic) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(minimumRssi?.let { "最低信号 $it dBm" } ?: "最低信号 不限制", style = DlType.Meta, modifier = Modifier.weight(1f))
                                TextButton(onClick = { minimumRssi = null; query = "" }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                                    Text("重置", style = DlType.Button.copy(color = DlColor.Accent))
                                }
                            }
                            Slider(
                                value = (minimumRssi ?: -100).toFloat(),
                                onValueChange = { minimumRssi = it.roundToInt() },
                                valueRange = -100f..-30f,
                                steps = 69,
                                modifier = Modifier.semantics { contentDescription = "最低 RSSI，单位 dBm" },
                            )
                            Text("只显示 RSSI ≥ 阈值；越接近 0 信号越强。", style = DlType.Caption)
                        }
                        if (!canAct) {
                            Spacer(Modifier.height(8.dp))
                            DlCard(color = DlColor.CardMuted, contentPadding = PaddingValues(12.dp)) {
                                EnvironmentActions(model, true, if (classic) "搜索设备" else "扫描", if (classic) model::searchClassic else model::scan)
                            }
                        }
                        val message = discovery.message
                        if (message != null && (message.contains("失败") || message.contains("权限") || message.contains("错误") || message.contains("请先"))) {
                            Spacer(Modifier.height(6.dp))
                            DlNotice(message, tone = DlTone.Danger)
                        }
                        val scanError = discovery.scanError
                        if (scanError != null) {
                            val text = if (discovery.scanRetryAfter > 0 && countdown > 0) "扫描过于频繁，请 $countdown 秒后再试" else scanError
                            Spacer(Modifier.height(6.dp))
                            DlNotice(text, tone = DlTone.Danger)
                        }
                    }
                }

                item(key = "paired-title") {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 14.dp, bottom = 7.dp)
                            .heightIn(min = 32.dp).clickable(role = Role.Button) { pairedExpanded = !pairedExpanded },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("已配对", style = DlType.Meta.copy(fontWeight = FontWeight.Medium))
                        Spacer(Modifier.width(6.dp))
                        CountBadge(paired.size)
                        Spacer(Modifier.weight(1f))
                        DlChevron(pairedExpanded, contentDescription = if (pairedExpanded) "收起已配对设备" else "展开已配对设备")
                    }
                }
                if (pairedExpanded) {
                    if (paired.isEmpty()) item {
                        Text("暂无符合条件的已配对设备", style = DlType.Meta, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                    }
                    itemsIndexed(paired, key = { _, it -> "paired:${it.address}" }) { index, endpoint ->
                        val rowKey = "paired:${endpoint.address}"
                        val shape = groupShape(index, paired.size)
                        Column(Modifier.padding(horizontal = 16.dp).clip(shape).background(DlColor.Card)) {
                            DeviceRow(endpoint, null, "", expanded == rowKey, connection.deviceTag(endpoint, paired = true)) { expanded = if (expanded == rowKey) null else rowKey }
                            ExpandArea(visible = expanded == rowKey) {
                                Column(Modifier.fillMaxWidth().background(DlColor.CardMuted).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    when {
                                        selectOnly -> DlButton(if (connectOnSelect) "连接此设备" else "选择此设备", { chooseDevice(endpoint) }, modifier = Modifier.fillMaxWidth(), height = 42.dp)
                                        mode == ScanMode.Classic -> DlButton(
                                            label = if (discovery.pairingAddress == endpoint.address) "等待系统配对…" else "查看设备",
                                            onClick = { waitingPair = endpoint.address; model.pair(endpoint) },
                                            enabled = discovery.pairingAddress == null,
                                            modifier = Modifier.fillMaxWidth(),
                                            height = 42.dp,
                                        )
                                        mode == ScanMode.Spp -> {
                                            Text("可能提示系统配对；SPP 支持需实测。", style = DlType.Meta)
                                            DeviceActions({ sppUuidTarget = endpoint }, "连接 SPP")
                                        }
                                        else -> DeviceActions({ model.connect(endpoint, DefaultSppUuid); onConnected(TransportType.BLE) }, "连接 BLE")
                                    }
                                }
                            }
                            if (index != paired.lastIndex) DlDivider(startPadding = 16.dp)
                        }
                    }
                }

                if (classic) {
                    item(key = "nearby-title") {
                        Row(Modifier.padding(horizontal = 20.dp).padding(top = 14.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("附近设备", style = DlType.Meta.copy(fontWeight = FontWeight.Medium))
                            Spacer(Modifier.width(6.dp))
                            CountBadge(nearby.size)
                        }
                    }
                    if (nearby.isEmpty() && visible > 0) item {
                        Text(
                            if (scanning) "正在搜索，请让外设进入配对模式…" else "未发现附近设备，点击右上角刷新",
                            style = DlType.Meta,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                        )
                    }
                    itemsIndexed(nearby, key = { _, it -> "nearby:${it.endpoint.address}" }) { index, device ->
                        val endpoint = device.endpoint
                        val rowKey = "nearby:${endpoint.address}"
                        val shape = groupShape(index, nearby.size)
                        Column(Modifier.padding(horizontal = 16.dp).clip(shape).background(DlColor.Card)) {
                            DeviceRow(endpoint, device.rssi, if (!device.seenThisRound) "本轮未发现" else "", expanded == rowKey, connection.deviceTag(endpoint, device.bonded)) { expanded = if (expanded == rowKey) null else rowKey }
                            ExpandArea(visible = expanded == rowKey) {
                                Column(Modifier.fillMaxWidth().background(DlColor.CardMuted).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    when {
                                        selectOnly -> DlButton(if (connectOnSelect) "连接此设备" else "选择此设备", { chooseDevice(endpoint) }, modifier = Modifier.fillMaxWidth(), height = 42.dp)
                                        mode == ScanMode.Classic -> DlButton(
                                            label = if (discovery.pairingAddress == endpoint.address) "等待系统配对…" else if (device.bonded) "查看设备" else "配对设备",
                                            onClick = { waitingPair = endpoint.address; model.pair(endpoint) },
                                            enabled = discovery.pairingAddress == null,
                                            modifier = Modifier.fillMaxWidth(),
                                            height = 42.dp,
                                        )
                                        mode == ScanMode.Spp -> {
                                            Text("可能提示系统配对；SPP 支持需实测。", style = DlType.Meta)
                                            DeviceActions({ sppUuidTarget = endpoint }, "连接 SPP")
                                        }
                                        else -> DeviceActions({ model.connect(endpoint, DefaultSppUuid); onConnected(TransportType.BLE) }, "连接 BLE")
                                    }
                                }
                            }
                            if (index != nearby.lastIndex) DlDivider(startPadding = 16.dp)
                        }
                    }
                } else {
                    item(key = "ble-nearby-title") {
                        Row(Modifier.padding(horizontal = 20.dp).padding(top = 14.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("附近设备", style = DlType.Meta.copy(fontWeight = FontWeight.Medium))
                            Spacer(Modifier.width(6.dp))
                            CountBadge(devices.size)
                        }
                    }
                    if (devices.isEmpty() && visible > 0) item {
                        Text(
                            if (scanning) "正在扫描广播，列表会实时更新…" else "暂无广播设备，点击右上角刷新",
                            style = DlType.Meta,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                        )
                    }
                    itemsIndexed(devices, key = { _, it -> "ble:${it.endpoint.address}" }) { index, device ->
                        val summary = if (!device.seenThisRound) "上轮发现 · 本轮未发现" else device.fields.firstOrNull { it.type in listOf(2, 3, 4, 5, 6, 7, 255) }?.description ?: "${device.raw.size} 字节广播 · ${device.fields.size} 个 AD 字段"
                        val rowKey = "ble:${device.endpoint.address}"
                        val shape = groupShape(index, devices.size)
                        Column(Modifier.padding(horizontal = 16.dp).clip(shape).background(DlColor.Card)) {
                            DeviceRow(device.endpoint, device.rssi, summary, expanded == rowKey, connection.deviceTag(device.endpoint, discovery.blePaired.any { it.address.equals(device.endpoint.address, ignoreCase = true) })) { expanded = if (expanded == rowKey) null else rowKey }
                            ExpandArea(visible = expanded == rowKey) {
                                if (selectOnly) {
                                    Column(Modifier.fillMaxWidth().background(DlColor.CardMuted).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        DlButton(if (connectOnSelect) "连接此设备" else "选择此设备", { chooseDevice(device.endpoint) }, modifier = Modifier.fillMaxWidth(), height = 42.dp)
                                        AdvertisementDetails(device, {}, selectOnly = true)
                                    }
                                } else {
                                    AdvertisementDetails(device, { model.connect(device.endpoint, DefaultSppUuid); onConnected(TransportType.BLE) })
                                }
                            }
                            if (index != devices.lastIndex) DlDivider(startPadding = 16.dp)
                        }
                    }
                }
                if (visible == 0) item(key = "empty") {
                    DlEmptyState(
                        icon = if (scanning) BluetoothLineGlyph else SearchGlyph,
                        title = when {
                            filtered -> "没有符合条件的设备"
                            scanning -> "正在发现附近设备"
                            else -> "暂无附近设备"
                        },
                        body = when {
                            filtered -> "检查名称、地址或信号阈值"
                            scanning && classic -> "让目标进入配对模式，稍候即可看到"
                            scanning -> "保持目标广播，列表会实时更新"
                            classic -> "让目标进入配对模式，再点击刷新"
                            else -> "点击右上角刷新重新发现"
                        },
                        actionLabel = if (filtered) "清除筛选" else null,
                        onAction = if (filtered) ({ query = ""; minimumRssi = null }) else null,
                    )
                }
            }
        }
    }
    sppUuidTarget?.let { target ->
        SppUuidDialog(
            title = "SPP 连接配置",
            onDismiss = { sppUuidTarget = null },
            onConfirm = { value ->
                model.connect(target, value)
                sppUuidTarget = null
                onConnected(TransportType.CLASSIC_SPP)
            },
        )
    }
}

private fun groupShape(index: Int, count: Int): RoundedCornerShape {
    val r = 22.dp
    return RoundedCornerShape(
        topStart = if (index == 0) r else 0.dp,
        topEnd = if (index == 0) r else 0.dp,
        bottomStart = if (index == count - 1) r else 0.dp,
        bottomEnd = if (index == count - 1) r else 0.dp,
    )
}

@Composable
private fun CountBadge(count: Int) {
    Box(
        Modifier.clip(RoundedCornerShape(9.dp)).background(DlColor.Inset).padding(horizontal = 6.dp, vertical = 1.dp),
    ) {
        Text("$count", style = DlType.Micro.copy(color = DlColor.TextPrimary, fontWeight = FontWeight.SemiBold))
    }
}

@Composable
private fun ExpandArea(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(140)) + expandVertically(tween(180)),
        exit = fadeOut(tween(100)) + shrinkVertically(tween(150)),
    ) { content() }
}

@Composable
private fun SearchingLabel() {
    val transition = rememberInfiniteTransition(label = "searching")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "dot",
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).alpha(alpha).background(DlColor.StateBlue, CircleShape))
        Spacer(Modifier.width(7.dp))
        Text("正在搜索…", style = DlType.Meta.copy(color = DlColor.StateBlueInk, fontWeight = FontWeight.Medium))
    }
}

@Composable
private fun DeviceRow(endpoint: TransportEndpoint, rssi: Int?, summary: String, expanded: Boolean, tag: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = if (expanded) "收起广播详情" else "展开设备详情", onClick = onClick)
            .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                endpoint.displayName?.takeIf { it.isNotBlank() } ?: "名称未获取",
                style = DlType.RowTitle.copy(fontWeight = FontWeight.Medium),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(endpoint.address, style = DlType.MonoSmall, maxLines = 1)
            if (summary.isNotBlank()) {
                Text(summary, style = DlType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (tag != null) {
            Spacer(Modifier.width(8.dp))
            val connected = tag == "已连接"
            Row(
                Modifier.clip(RoundedCornerShape(6.dp)).background(Color.Transparent).padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (connected) {
                    Box(Modifier.size(6.dp).background(DlColor.StateGreen, CircleShape))
                    Spacer(Modifier.width(4.dp))
                }
                Text(tag, style = DlType.Meta.copy(color = if (connected) DlColor.Connected else DlColor.TextSecondary, fontWeight = if (connected) FontWeight.Medium else FontWeight.Normal), maxLines = 1)
            }
        }
        if (rssi != null) {
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(if (rssi == 127) "未知" else "$rssi dBm", style = DlType.MonoSmall, maxLines = 1)
                SignalBars(rssi)
            }
        }
        Spacer(Modifier.width(5.dp))
        val rotation by animateFloatAsState(if (expanded) 180f else 0f, tween(160), label = "rowChevron")
        Icon(ChevronDownGlyph, if (expanded) "收起详情" else "展开详情", Modifier.size(13.dp).rotate(rotation), tint = DlColor.TextTertiary)
    }
}

private fun ConnectionSnapshot.deviceTag(endpoint: TransportEndpoint, paired: Boolean): String? = when {
    isEndpointConnected(endpoint) -> "已连接"
    paired -> "已配对"
    else -> null
}

@Composable
private fun SignalBars(rssi: Int) {
    val active = if (rssi == 127) 0 else when { rssi >= -60 -> 4; rssi >= -75 -> 3; rssi >= -90 -> 2; else -> 1 }
    val foreground = DlColor.TextSecondary
    val divider = DlColor.TextTertiary.copy(alpha = 0.35f)
    Canvas(Modifier.size(18.dp, 10.dp)) {
        repeat(4) { index ->
            val width = size.width / 7
            val height = size.height * (index + 1) / 4
            drawRect(
                if (index < active) foreground else divider,
                Offset(index * (size.width + 2f) / 4, size.height - height),
                Size(width, height),
            )
        }
    }
}

@Composable
private fun AdvertisementDetails(device: ScanDevice, onConnect: () -> Unit, selectOnly: Boolean = false) {
    Column(
        Modifier.fillMaxWidth().background(DlColor.CardMuted).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (!selectOnly) DeviceActions(onConnect, "连接 BLE")
        DlDivider()
        Text("广播数据", style = DlType.Meta.copy(fontWeight = FontWeight.Medium))
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                device.fields.forEach { field ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(field.description, style = DlType.Meta.copy(color = DlColor.TextPrimary))
                        Text(
                            "AD 0x${field.type?.toString(16)?.uppercase() ?: "??"} · 偏移 ${field.offset}${if (field.malformed) " · 长度异常" else ""}",
                            style = DlType.MonoMicro,
                        )
                        Text(field.hex.ifEmpty { "（空值）" }, style = DlType.MonoSmall, fontFamily = FontFamily.Monospace)
                    }
                }
                DlDivider()
                Text("原始 HEX · ${device.raw.size} 字节", style = DlType.Micro)
                Text(device.raw.hex().ifEmpty { "无广播字节" }, style = DlType.MonoSmall)
            }
        }
    }
}

@Composable
private fun DeviceActions(onConnect: () -> Unit, label: String) {
    DlButton(label, onClick = onConnect, modifier = Modifier.fillMaxWidth(), height = 42.dp)
}
