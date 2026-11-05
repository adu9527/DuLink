package com.dulink.feature.debug

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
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
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dulink.core.model.*
import com.dulink.designsystem.*
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import androidx.lifecycle.Lifecycle

private const val DefaultSppUuid = "00001101-0000-1000-8000-00805f9b34fb"
/** 刷新按钮的静默冷却：1.5 秒内的重复点击直接忽略，不弹提示。 */
private const val ScanRefreshCooldownMs = 1_500L
/** 扫描结束后到下一轮的空档；配额不足时改用后端算出的等待秒数。 */
private const val ScanRoundGapSeconds = 10

@Composable
fun ScanScreen(model: DebugViewModel, onBack: () -> Unit, initialClassic: Boolean = false, pairingOnly: Boolean = false, onPaired: () -> Unit = {}, selectOnly: Boolean = false, connectOnSelect: Boolean = false, connectUuid: String = "", onConnected: (TransportType) -> Unit) {
    val discovery by model.discovery.collectAsStateWithLifecycle()
    val environment by model.environment.collectAsStateWithLifecycle()
    val classic = initialClassic
    var query by rememberSaveable { mutableStateOf("") }
    var minimumRssi by rememberSaveable { mutableStateOf<Int?>(null) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    var uuid by rememberSaveable { mutableStateOf(DefaultSppUuid) }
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
    // 展开详情期间保持顺序，避免每秒重排把正在点击的行移走。
    LaunchedEffect(Unit) { while (true) { if (expandedNow == null) sortedBle = latestBle.byBleSignal(); delay(1000) } }
    LaunchedEffect(Unit) { while (true) { if (expandedNow == null) sortedNearby = latestNearby.bySignal(); delay(1000) } }
    val context = LocalContext.current
    val filter = remember(query, minimumRssi) { ScanFilter(query, minimumRssi) }
    val devices = remember(sortedBle, filter) { sortedBle.filter(filter::matches) }
    val nearby = sortedNearby.filter { filter.matches(it.endpoint) }
    val paired = (if (classic) discovery.classic else discovery.blePaired).byPairedAddress().filter { filter.matches(it) }
    // 进入页面直接展开已连接的那台：用户点"连接 SPP/BLE"就是要连它，不该再找一次。
    // 用 remember 而非 rememberSaveable：每次从工作台进来都应重新展开一次。
    var autoExpanded by remember { mutableStateOf(false) }
    val connectedRow = paired.firstOrNull { connection.isEndpointConnected(it) }?.let { "paired:${it.address}" }
        ?: nearby.firstOrNull { connection.isEndpointConnected(it.endpoint) }?.let { "nearby:${it.endpoint.address}" }
        ?: devices.firstOrNull { connection.isEndpointConnected(it.endpoint) }?.let { "ble:${it.endpoint.address}" }
    LaunchedEffect(connectedRow) {
        if (autoExpanded || connectedRow == null || expanded != null) return@LaunchedEffect
        // 已配对分组被折叠时先展开分组，否则设备行展开了也看不见。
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
            // 配额不足时直接等后端算出的秒数，避免每 10 秒空撞一次平台限制。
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

    Column(Modifier.fillMaxSize().background(DlColor.Card)) {
        DlTopBar(
            title = when {
                selectOnly && connectOnSelect -> "连接 OTA ${if (classic) "SPP" else "BLE"} 设备"
                selectOnly -> "选择 OTA ${if (classic) "SPP" else "BLE"} 设备"
                pairingOnly -> "经典蓝牙设备"
                classic -> "SPP 连接设备"
                else -> "BLE 连接设备"
            },
            onBack = back,
            actions = {
                // 冷却期内静默禁用：不弹提示、不改文案，只有按钮颜色变灰。
                val refreshEnabled = canAct && !connecting && discovery.pairingAddress == null && !refreshing
                TextButton(
                    onClick = { refreshing = true; model.stopScan(); expanded = null; refreshGeneration++ },
                    enabled = refreshEnabled,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        "刷新",
                        style = DlType.Button.copy(color = if (refreshEnabled) DlColor.Accent else DlColor.TextDisabled),
                    )
                }
            },
        )
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 20.dp)) {
            item(key = "paired-title") {
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button) { pairedExpanded = !pairedExpanded }
                        .heightIn(min = 44.dp).padding(horizontal = DlScan.Padding),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("已配对", style = DlType.Meta.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium))
                    Spacer(Modifier.width(6.dp))
                    DlTag("${paired.size}", tone = DlTone.Neutral)
                    Spacer(Modifier.weight(1f))
                    DlChevron(pairedExpanded, contentDescription = if (pairedExpanded) "收起已配对设备" else "展开已配对设备")
                }
                DlDivider()
            }
            if (pairedExpanded) {
                if (paired.isEmpty()) item {
                    Text("暂无符合条件的已配对设备", style = DlType.Caption, modifier = Modifier.padding(horizontal = DlScan.Padding, vertical = 14.dp))
                }
                items(paired, key = { "paired:${it.address}" }) { endpoint ->
                    Column {
                        val rowKey = "paired:${endpoint.address}"
                        DeviceRow(endpoint, null, "", expanded == rowKey, connection.deviceTag(endpoint, paired = true)) { expanded = if (expanded == rowKey) null else rowKey }
                        ExpandArea(visible = expanded == rowKey) {
                            Column(Modifier.fillMaxWidth().background(DlColor.CardMuted).padding(DlScan.Padding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                if (selectOnly) {
                                    DlButton(if (connectOnSelect) "连接此设备" else "选择此设备", { chooseDevice(endpoint) }, modifier = Modifier.fillMaxWidth())
                                } else if (pairingOnly) {
                                    DlButton("查看设备", onClick = { waitingPair = endpoint.address; model.pair(endpoint) }, enabled = discovery.pairingAddress == null, modifier = Modifier.fillMaxWidth(), height = 42.dp)
                                } else {
                                    DeviceActions({ model.connect(endpoint, uuid); onConnected(endpoint.type) }, if (classic) "连接 SPP" else "连接 BLE")
                                }
                            }
                        }
                        DlDivider(modifier = Modifier.padding(horizontal = DlScan.Padding))
                    }
                }
            }
            item { DlDivider() }
            if (connecting) item {
                val targetName = when (link) {
                    is LinkState.Connecting -> link.endpoint.displayName ?: link.endpoint.address
                    else -> (if (classic) connection.sppEndpoint else connection.bleEndpoint)?.let { it.displayName ?: it.address }
                }
                Row(
                    Modifier.fillMaxWidth().background(DlColor.CardMuted).padding(horizontal = DlScan.Padding, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 1.5.dp, color = DlColor.Accent)
                    Spacer(Modifier.width(9.dp))
                    Column(Modifier.weight(1f)) {
                        Text("正在连接", style = DlType.Meta.copy(color = DlColor.Accent, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium))
                        if (targetName != null) Text(targetName, style = DlType.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    TextButton(onClick = { model.disconnect(if (classic) TransportType.CLASSIC_SPP else TransportType.BLE) }) {
                        Text("取消连接", style = DlType.Button.copy(color = DlColor.Accent))
                    }
                }
            }
            if (link is LinkState.Failed) item {
                ConnectionErrorNotice(link.message, Modifier.padding(horizontal = DlScan.Padding, vertical = 8.dp))
            }
            item(key = "filters") {
                Column(Modifier.padding(horizontal = DlScan.Padding).padding(top = 12.dp)) {
                    DlSearchField(value = query, onValueChange = { query = it }, placeholder = "搜索名称或 MAC 地址")
                    if (!classic) {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("RSSI", style = DlType.MonoSmall.copy(fontFamily = FontFamily.Monospace), modifier = Modifier.padding(end = 2.dp))
                            listOf(null, -90, -80, -70).forEach { threshold ->
                                DlFilterPill(
                                    text = threshold?.let { "≥ $it" } ?: "不限",
                                    selected = minimumRssi == threshold,
                                    onClick = { minimumRssi = threshold },
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth().heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (scanning) {
                            SearchingLabel()
                        } else if (countdown > 0) {
                            Text("${countdown}s 后重新扫描", style = DlType.Caption)
                        } else {
                            Text(if (classic) "经典蓝牙" else "BLE 广播", style = DlType.Caption)
                        }
                        Spacer(Modifier.weight(1f))
                        if (filtered) Text("$visible / $total 台", style = DlType.MonoSmall)
                        if (!pairingOnly && !selectOnly) {
                            TextButton(
                                onClick = { advanced = !advanced },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier.heightIn(min = 32.dp),
                            ) {
                                Text(if (classic) "连接配置" else "精细筛选", style = DlType.Caption.copy(color = DlColor.Accent, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium))
                                Spacer(Modifier.width(3.dp))
                                DlChevron(advanced, tint = DlColor.Accent)
                            }
                        }
                    }
                    if (advanced) {
                        if (classic) {
                            Spacer(Modifier.height(6.dp))
                            DlTextField(
                                value = uuid,
                                onValueChange = { uuid = it },
                                label = "RFCOMM 服务 UUID",
                                monospace = true,
                            )
                            Text("按目标服务填写；默认标准串口 UUID。", style = DlType.Caption, modifier = Modifier.padding(top = 6.dp, bottom = 6.dp))
                        } else {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(minimumRssi?.let { "最低信号 $it dBm" } ?: "最低信号 不限制", style = DlType.Meta, modifier = Modifier.weight(1f))
                                TextButton(onClick = { minimumRssi = null; query = "" }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                                    Text("重置", style = DlType.Button.copy(color = DlColor.Accent))
                                }
                            }
                            Slider(value = (minimumRssi ?: -100).toFloat(), onValueChange = { minimumRssi = it.roundToInt() }, valueRange = -100f..-30f, steps = 69, modifier = Modifier.semantics { contentDescription = "最低 RSSI，单位 dBm" })
                            Text("只显示 RSSI ≥ 阈值；越接近 0 信号越强。", style = DlType.Caption)
                        }
                    }
                    if (!canAct) {
                        Spacer(Modifier.height(10.dp))
                        DlCard(color = DlColor.CardMuted, contentPadding = PaddingValues(12.dp)) {
                            EnvironmentActions(model, true, if (classic) "搜索设备" else "扫描", if (classic) model::searchClassic else model::scan)
                        }
                    }
                    val message = discovery.message
                    if (message != null && (message.contains("失败") || message.contains("权限") || message.contains("错误") || message.contains("请先"))) {
                        DlNotice(message, Modifier.padding(top = 8.dp), tone = DlTone.Danger)
                    }
                    val scanError = discovery.scanError
                    if (scanError != null) {
                        // 倒计时进行中用剩余秒数重写提示，避免用户看到过期的等待时长。
                        val text = if (discovery.scanRetryAfter > 0 && countdown > 0) "扫描过于频繁，请 $countdown 秒后再试" else scanError
                        DlNotice(text, Modifier.padding(top = 8.dp), tone = DlTone.Danger)
                    }
                    if (classic) {
                        Spacer(Modifier.height(4.dp))
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                .clickable(role = Role.Button) { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
                                .heightIn(min = 40.dp).padding(horizontal = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("在系统蓝牙中配对", style = DlType.Caption)
                            Spacer(Modifier.weight(1f))
                            Icon(ChevronRightGlyph, null, Modifier.size(14.dp), tint = DlColor.TextTertiary)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                DlDivider()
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
            if (classic) {
                item(key = "nearby-title") {
                    Row(Modifier.padding(start = DlScan.Padding, end = DlScan.Padding, top = 12.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("附近设备", style = DlType.Meta.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium))
                        Spacer(Modifier.width(6.dp))
                        DlTag("${nearby.size}", tone = DlTone.Neutral)
                    }
                }
                if (nearby.isEmpty() && visible > 0) item {
                    Text(
                        if (scanning) "正在搜索，请让外设进入配对模式…" else "未发现附近设备，点击右上角刷新",
                        style = DlType.Caption,
                        modifier = Modifier.padding(horizontal = DlScan.Padding, vertical = 8.dp),
                    )
                }
                items(nearby, key = { "nearby:${it.endpoint.address}" }) { device ->
                    val endpoint = device.endpoint
                    Column {
                        val rowKey = "nearby:${endpoint.address}"
                        DeviceRow(endpoint, device.rssi, if (!device.seenThisRound) "本轮未发现" else "", expanded == rowKey, connection.deviceTag(endpoint, device.bonded)) { expanded = if (expanded == rowKey) null else rowKey }
                        ExpandArea(visible = expanded == rowKey) {
                            Column(Modifier.fillMaxWidth().background(DlColor.CardMuted).padding(DlScan.Padding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                if (selectOnly) {
                                    DlButton(if (connectOnSelect) "连接此设备" else "选择此设备", { chooseDevice(endpoint) }, modifier = Modifier.fillMaxWidth())
                                } else if (pairingOnly) {
                                    DlButton(
                                        label = if (discovery.pairingAddress == endpoint.address) "等待系统配对…" else if (device.bonded) "查看设备" else "配对设备",
                                        onClick = { waitingPair = endpoint.address; model.pair(endpoint) },
                                        enabled = discovery.pairingAddress == null,
                                        modifier = Modifier.fillMaxWidth(),
                                        height = 42.dp,
                                    )
                                } else {
                                    Text("可能提示系统配对；SPP 支持需实测。", style = DlType.Caption)
                                    DeviceActions({ model.connect(endpoint, uuid); onConnected(TransportType.CLASSIC_SPP) }, "连接 SPP")
                                }
                            }
                        }
                        DlDivider(modifier = Modifier.padding(horizontal = DlScan.Padding))
                    }
                }
            } else {
                item(key = "ble-nearby-title") {
                    Row(Modifier.padding(start = DlScan.Padding, end = DlScan.Padding, top = 12.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("附近设备", style = DlType.Meta.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium))
                        Spacer(Modifier.width(6.dp))
                        DlTag("${devices.size}", tone = DlTone.Neutral)
                    }
                }
                if (devices.isEmpty() && visible > 0) item {
                    Text(
                        if (scanning) "正在扫描广播，列表会实时更新…" else "暂无广播设备，点击右上角刷新",
                        style = DlType.Caption,
                        modifier = Modifier.padding(horizontal = DlScan.Padding, vertical = 8.dp),
                    )
                }
                items(devices, key = { "ble:${it.endpoint.address}" }) { device ->
                    Column {
                        val summary = if (!device.seenThisRound) "上轮发现 · 本轮未发现" else device.fields.firstOrNull { it.type in listOf(2, 3, 4, 5, 6, 7, 255) }?.description ?: "${device.raw.size} 字节广播 · ${device.fields.size} 个 AD 字段"
                        val rowKey = "ble:${device.endpoint.address}"
                        DeviceRow(device.endpoint, device.rssi, summary, expanded == rowKey, connection.deviceTag(device.endpoint, discovery.blePaired.any { it.address.equals(device.endpoint.address, ignoreCase = true) })) { expanded = if (expanded == rowKey) null else rowKey }
                        ExpandArea(visible = expanded == rowKey) {
                            if (selectOnly) {
                                Column(Modifier.padding(DlScan.Padding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    DlButton(if (connectOnSelect) "连接此设备" else "选择此设备", { chooseDevice(device.endpoint) }, modifier = Modifier.fillMaxWidth())
                                    AdvertisementDetails(device, {}, selectOnly = true)
                                }
                            } else AdvertisementDetails(device, { model.connect(device.endpoint, DefaultSppUuid); onConnected(TransportType.BLE) })
                        }
                        DlDivider(modifier = Modifier.padding(horizontal = DlScan.Padding))
                    }
                }
            }
        }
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
        Box(Modifier.size(6.dp).alpha(alpha).background(DlColor.Accent, CircleShape))
        Spacer(Modifier.width(6.dp))
        Text("正在搜索", style = DlType.Caption.copy(color = DlColor.Accent))
    }
}

@Composable
private fun DeviceRow(endpoint: TransportEndpoint, rssi: Int?, summary: String, expanded: Boolean, tag: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = if (expanded) "收起广播详情" else "展开设备详情", onClick = onClick)
            .padding(horizontal = DlScan.Padding, vertical = DlScan.RowVertical),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    endpoint.displayName?.takeIf { it.isNotBlank() } ?: "名称未获取",
                    style = DlScan.DeviceName,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (tag != null) {
                    Spacer(Modifier.width(6.dp))
                    // 已连接是当前生效状态，用实心标签；已配对只是历史关系，保持浅底。
                    val connected = tag == "已连接"
                    DlTag(
                        tag,
                        tone = when {
                            connected -> DlTone.Success
                            tag == "已配对" -> DlTone.Accent
                            else -> DlTone.Neutral
                        },
                        filled = connected,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(endpoint.address, style = DlType.MonoSmall, maxLines = 1)
            }
            if (summary.isNotBlank()) {
                Text(summary, style = DlType.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(10.dp))
        if (rssi != null) {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(if (rssi == 127) "未知" else "$rssi dBm", style = DlType.MonoSmall, maxLines = 1)
                SignalBars(rssi)
            }
            Spacer(Modifier.width(4.dp))
        }
        Icon(ChevronDownGlyph, if (expanded) "收起详情" else "展开详情", Modifier.size(16.dp).rotate(if (expanded) 180f else 0f), tint = DlColor.TextTertiary)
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
    val divider = DlColor.Divider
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
        Modifier.fillMaxWidth().background(DlColor.CardMuted).padding(DlScan.Padding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (!selectOnly) DeviceActions(onConnect, "连接 BLE")
        DlDivider()
        Text("广播数据", style = DlType.Meta.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium))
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
                Text("原始 HEX · ${device.raw.size} 字节", style = DlType.Micro.copy(color = DlColor.TextSecondary))
                Text(device.raw.hex().ifEmpty { "无广播字节" }, style = DlType.MonoSmall)
            }
        }
    }
}

@Composable
private fun DeviceActions(onConnect: () -> Unit, label: String) {
    // 只保留连接动作；单按钮限宽居中，避免占满整行后显得笨重。
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        DlButton(
            label,
            onClick = onConnect,
            modifier = Modifier.widthIn(min = 168.dp, max = 220.dp).fillMaxWidth(),
            height = 42.dp,
        )
    }
}
