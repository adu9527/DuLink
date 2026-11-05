package com.dulink.feature.debug

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dulink.core.model.*
import com.dulink.designsystem.DlTopBar
import com.dulink.designsystem.DlDimen
import com.dulink.designsystem.DlColor
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.dulink.app.DuLinkApplication
import com.dulink.core.data.InputPreferences
import kotlinx.coroutines.launch

private const val SPP_UUID = "00001101-0000-1000-8000-00805f9b34fb"

@Composable
private fun ScreenHeader(title: String, onBack: () -> Unit) {
    DlTopBar(title = title, onBack = onBack)
}

/** 权限仅由用户动作触发；恢复前台时重新检查系统设置及撤权。 */
@Composable
internal fun EnvironmentActions(model: DebugViewModel, scan: Boolean, actionLabel: String, action: () -> Unit) {
    val env by model.environment.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var denial by rememberSaveable { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf(false) }
    val permissions = if (Build.VERSION.SDK_INT >= 31) {
        if (scan) arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT) else arrayOf(Manifest.permission.BLUETOOTH_CONNECT)
    } else if (scan) arrayOf(Manifest.permission.ACCESS_FINE_LOCATION) else emptyArray()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        model.refresh()
        val rejected = result.filterValues { !it }.keys
        if (rejected.isNotEmpty()) {
            val activity = context as? Activity
            val permanent = activity != null && rejected.any { !activity.shouldShowRequestPermissionRationale(it) }
            denial = if (permanent) "权限已拒绝且系统不再弹窗，请在应用设置中允许附近设备/位置权限" else "权限被拒绝，可再次点击授权；扫描用于发现设备，连接权限用于读取身份和建立调试通道"
        } else if (pending) { pending = false; action() }
    }
    val enable = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { model.refresh() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { model.refresh() }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            !env.supported -> Text("此设备不支持蓝牙")
            !env.connectPermission || (scan && !env.scanPermission) -> {
                Text(denial ?: "需要附近设备权限")
                Button(onClick = { pending = true; launcher.launch(permissions) }) { Text("授权并$actionLabel") }
                TextButton(onClick = { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())) }) { Text("打开应用设置") }
            }
            !env.enabled -> {
                Text("系统蓝牙已关闭")
                Button(onClick = { enable.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }) { Text("开启蓝牙") }
            }
            scan && !env.locationEnabled -> {
                Text("扫描需要开启位置服务。")
                Button(onClick = { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }) { Text("打开位置设置") }
            }
            else -> Button(onClick = action) { Text(actionLabel) }
        }
    }
}

private fun LinkState.label(): String = when (this) {
    LinkState.Disconnected -> "未连接"
    is LinkState.Connecting -> "连接中"
    is LinkState.Discovering -> phase
    is LinkState.Ready -> "Ready · 调试通道已就绪"
    LinkState.Disconnecting -> "断开中"
    is LinkState.Failed -> "失败：$message"
}

@Composable
fun WorkbenchScreen(model: DebugViewModel, type: TransportType, onBack: () -> Unit, onSelect: () -> Unit, onCommands: () -> Unit, onTest: () -> Unit = {}) {
    val app = LocalContext.current.applicationContext as DuLinkApplication
    val preferences by app.preferences.values.collectAsStateWithLifecycle(InputPreferences())
    val scope = rememberCoroutineScope()
    val sequenceRunning by model.sequenceRunning.collectAsStateWithLifecycle()
    val connection by model.connection.collectAsStateWithLifecycle()
    val gatt by model.gatt.collectAsStateWithLifecycle()
    val feedback by model.feedback.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val logs by model.logs.collectAsStateWithLifecycle()
    val ble = type == TransportType.BLE
    val link = if (ble) connection.ble else connection.spp
    var uuid by rememberSaveable { mutableStateOf(SPP_UUID) }
    LaunchedEffect(preferences.sppUuid) { uuid = preferences.sppUuid }
    if (ble && link is LinkState.Ready) {
        BleGattScreen(model, link, onBack, onSelect, onCommands, onTest)
        return
    }
    if (!ble) {
        // 终端视图粘性：连接成功后即使断链或重连，也留在终端页，不再被迫退回连接页。
        var terminal by remember { mutableStateOf(false) }
        LaunchedEffect(link) { if (link is LinkState.Ready) terminal = true }
        val current = (link as? LinkState.Ready)?.endpoint ?: connection.sppEndpoint
        if ((terminal || link is LinkState.Ready) && current != null) {
            SppTerminalScreen(
                model,
                current,
                link,
                onBack,
                onSelect,
                onCommands,
                onTest = onTest,
                onReconnect = {
                    // 系统回连后原 RFCOMM socket 已失效：直接重建通道，不必退出页面再点连接。
                    app.systemLogger.user("连接", "重连 SPP 通道", mapOf("address" to current.address))
                    model.disconnect(TransportType.CLASSIC_SPP)
                    model.connect(current, uuid)
                },
            )
            return
        }
    }
    val actual = when (link) { is LinkState.Ready -> link.endpoint; is LinkState.Connecting -> link.endpoint; else -> null }
    val selected = if (ble) connection.bleEndpoint else connection.sppEndpoint
    val endpoint = actual ?: selected
    if (!ble && link !is LinkState.Ready) {
        SppConnectionEntry(model, link, endpoint, uuid, { uuid = it }, onBack, onSelect, onCommands) { scope.launch { runCatching { app.preferences.uuid(uuid) } } }
        return
    }
    var input by rememberSaveable { mutableStateOf("") }
    var encoding by rememberSaveable { mutableStateOf(InputEncoding.HEX) }
    var ending by rememberSaveable { mutableStateOf(LineEnding.NONE) }
    LaunchedEffect(preferences.encoding, preferences.ending) { encoding = preferences.encoding; ending = preferences.ending }
    var target by remember { mutableStateOf<GattPath?>(null) }
    var paused by rememberSaveable { mutableStateOf(false) }
    var frozen by remember { mutableStateOf(LogWindow()) }
    var detail by remember { mutableStateOf<DebugEvent?>(null) }
    val context = LocalContext.current
    val displayed = if (paused) frozen else logs
    val filtered = displayed.events.filter { it.transport == type }
    LaunchedEffect(gatt.services) { if (gatt.services.flatMap { it.characteristics }.none { it.path == target || target in it.descriptors }) target = null }
    Column(Modifier.fillMaxSize().background(DlColor.Page)) {
        ScreenHeader(if (ble) "BLE · GATT 调试" else "SPP · 字节终端", onBack)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(DlDimen.PagePadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text(endpoint?.displayName ?: endpoint?.address ?: "尚未选择${if (ble) " BLE" else " SPP"}目标", style = MaterialTheme.typography.titleMedium)
                endpoint?.let { Mono(it.address) }
                Text(link.label())
                if (link is LinkState.Ready || link is LinkState.Connecting || link is LinkState.Discovering) {
                    TextButton(onClick = { model.disconnect(type) }) { Text("断开 DuLink 通道") }
                } else if (endpoint != null) EnvironmentActions(model, false, "连接") { model.connect(endpoint, uuid) }
                TextButton(onClick = onSelect) { Text("选择 / 切换设备") }
                TextButton(onClick = onCommands) { Text("指令集 / 序列") }
                if (sequenceRunning) Text("序列运行中；请在序列页暂停。")
            }
            if (ble && link is LinkState.Ready) {
                item {
                    Text("GATT 服务 · MTU ${gatt.mtu}", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { model.operate(null, "mtu") }, enabled = !busy) { Text("请求 MTU 247") }
                }
                gatt.services.forEach { service ->
                    item(key = "service:${service.uuid}:${service.instance}") { Text("服务 #${service.instance}"); Mono(service.uuid.toString()) }
                    items(service.characteristics, key = { it.path.toString() }) { attribute ->
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Mono("特征值 #${attribute.path.instance}\n${attribute.path.characteristic}")
                            Text(propertyLabels(attribute.properties))
                            gatt.subscriptions[attribute.path]?.let { Text("订阅中：$it") }
                            TextButton(onClick = { target = attribute.path }) { Text(if (target == attribute.path) "当前操作特征值" else "选择操作特征值") }
                            attribute.descriptors.forEach { descriptor ->
                                TextButton(onClick = { target = descriptor }) { Text("描述符 #${descriptor.descriptorIndex} ${descriptor.descriptor}") }
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
            if (!ble || target != null) item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (ble) Mono("当前操作端点：$target")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        InputEncoding.entries.forEach { mode -> FilterChip(encoding == mode, { encoding = mode; scope.launch { app.preferences.input(mode, ending) } }, { Text(mode.name) }) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        LineEnding.entries.forEach { mode -> FilterChip(ending == mode, { ending = mode; scope.launch { app.preferences.input(encoding, mode) } }, { Text(mode.name) }) }
                    }
                    OutlinedTextField(input, { input = it }, enabled = !busy && !sequenceRunning, label = { Text("发送内容 · $encoding / 换行 $ending") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                    if (!ble) Button(onClick = { model.send(input, encoding, ending) }, enabled = link is LinkState.Ready && !busy && !sequenceRunning) { Text("手动发送") }
                    else {
                        val attribute = gatt.services.flatMap { it.characteristics }.firstOrNull { it.path.characteristic == target?.characteristic && it.path.instance == target?.instance && it.path.service == target?.service && it.path.serviceInstance == target?.serviceInstance }
                        val properties = attribute?.properties ?: 0
                        val ready = link is LinkState.Ready && !busy && !sequenceRunning
                        val p = target
                        if (p?.descriptor != null) {
                            Row {
                                TextButton(onClick = { model.operate(p, "descriptorRead") }, enabled = ready) { Text("读描述符") }
                                TextButton(onClick = { model.operate(p, "descriptorWrite", input, encoding, ending) }, enabled = ready && p.descriptor.toString() != "00002902-0000-1000-8000-00805f9b34fb") { Text("写描述符") }
                            }
                        } else {
                            Row {
                                TextButton(onClick = { model.operate(p, "read") }, enabled = ready && properties and 2 != 0) { Text("读取") }
                                TextButton(onClick = { model.operate(p, "write", input, encoding, ending) }, enabled = ready && properties and 8 != 0) { Text("写有响应") }
                                TextButton(onClick = { model.operate(p, "writeNoResponse", input, encoding, ending) }, enabled = ready && properties and 4 != 0) { Text("写无响应") }
                            }
                            Row {
                                TextButton(onClick = { model.operate(p, "notify") }, enabled = ready && properties and 16 != 0) { Text("Notification") }
                                TextButton(onClick = { model.operate(p, "indicate") }, enabled = ready && properties and 32 != 0) { Text("Indication") }
                            }
                            TextButton(onClick = { model.operate(p, "unsubscribe") }, enabled = ready && target in gatt.subscriptions) { Text("取消订阅") }
                        }
                    }
                    if (busy) Text("操作进行中…")
                    feedback?.let { Text(it) }
                }
            }
            item {
                Text("调试日志 · 当前留存窗口", style = MaterialTheme.typography.titleMedium)
                Text("最多 2000 条，已覆盖 ${displayed.overwritten} 条；${if (paused) "显示已暂停，接收继续" else "接收/显示中"}")
                Row {
                    TextButton(onClick = { if (!paused) frozen = logs; paused = !paused }) { Text(if (paused) "继续显示" else "暂停显示") }
                    TextButton(onClick = { model.clearLogs(); frozen = LogWindow() }) { Text("清屏") }
                    TextButton(onClick = { copy(context, filtered.joinToString("\n") { eventText(it) }) }) { Text("复制显示窗口") }
                }
                Text("文本按块预览；原始 HEX 保留。")
            }
            items(filtered.asReversed(), key = { it.sequence }) { event ->
                Column(Modifier.fillMaxWidth().clickable { detail = event }.padding(vertical = 8.dp)) {
                    Mono("${time(event.wallTimeMs)} #${event.sequence} ${event.kind} · 会话 ${event.session}")
                    event.path?.let { Mono("${it.characteristic} #${it.instance}${it.descriptor?.let { d -> " / $d" } ?: ""}") }
                    event.bytes?.let { Mono(it.take(64).toByteArray().hex() + if (it.size > 64) " …（点击查看全部 ${it.size} 字节）" else "") }
                    if (event.message.isNotEmpty()) Text(event.message)
                    HorizontalDivider()
                }
            }
        }
    }
    detail?.let { event -> AlertDialog(
        onDismissRequest = { detail = null }, title = { Text("${event.kind} · 消息详情") },
        text = { SelectionContainer { Column(Modifier.verticalScroll(rememberScrollState())) { Mono(eventText(event)) } } },
        confirmButton = { TextButton(onClick = { copy(context, eventText(event)) }) { Text("复制完整原始记录") } },
        dismissButton = { TextButton(onClick = { detail = null }) { Text("关闭") } },
    ) }
}

@Composable
private fun SppConnectionEntry(
    model: DebugViewModel,
    link: LinkState,
    endpoint: TransportEndpoint?,
    uuid: String,
    onUuid: (String) -> Unit,
    onBack: () -> Unit,
    onSelect: () -> Unit,
    onCommands: () -> Unit,
    onPersistUuid: () -> Unit,
) {
    var configuration by rememberSaveable { mutableStateOf(false) }
    val connecting = link is LinkState.Connecting || link is LinkState.Discovering || link is LinkState.Disconnecting
    Column(Modifier.fillMaxSize().background(DlColor.Page)) {
        ScreenHeader("SPP 串口", onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Surface(color = DlColor.AccentSubtle, shape = RoundedCornerShape(24.dp)) {
                Box(Modifier.size(88.dp), contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Filled.Send, null, Modifier.size(32.dp), tint = DlColor.Accent)
                }
            }
            Spacer(Modifier.height(24.dp))
            Text(if (connecting) "正在建立串口连接" else if (link is LinkState.Failed) "连接未成功" else "连接串口设备", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Spacer(Modifier.height(10.dp))
            Text("连接后可收发数据。", style = MaterialTheme.typography.bodyMedium, color = DlColor.WorkbenchSecondary, textAlign = TextAlign.Center)
            Spacer(Modifier.height(28.dp))
            if (endpoint != null) {
                Surface(color = DlColor.Card, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(endpoint.displayName ?: "未知经典蓝牙设备", style = MaterialTheme.typography.titleMedium)
                        Text(endpoint.address, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = DlColor.WorkbenchSecondary)
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
            if (link is LinkState.Failed) {
                ConnectionErrorNotice(link.message, Modifier.padding(bottom = 16.dp))
            }
            if (connecting) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                Spacer(Modifier.height(12.dp))
                TextButton(onClick = { model.disconnect(TransportType.CLASSIC_SPP) }) { Text("取消连接") }
            } else if (endpoint == null) {
                Button(onClick = onSelect, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = RoundedCornerShape(14.dp)) { Text("选择串口设备") }
            } else {
                EnvironmentActions(model, false, if (link is LinkState.Failed) "重试连接" else "连接 SPP") { onPersistUuid(); model.connect(endpoint, uuid) }
                TextButton(onClick = onSelect) { Text("更换设备") }
                TextButton(onClick = { configuration = !configuration }) {
                    Text("连接配置", color = DlColor.WorkbenchSecondary)
                    Icon(if (configuration) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, null, tint = DlColor.WorkbenchSecondary)
                }
                if (configuration) {
                    OutlinedTextField(uuid, onUuid, label = { Text("RFCOMM 服务 UUID") }, modifier = Modifier.fillMaxWidth(), textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                    Text("默认标准串口 UUID，可修改。", style = MaterialTheme.typography.bodySmall, color = DlColor.WorkbenchSecondary, modifier = Modifier.padding(top = 8.dp))
                }
            }
            TextButton(onClick = onCommands) { Text("管理指令集 / 序列") }
        }
    }
}

private fun propertyLabels(properties: Int): String = listOf(1 to "Broadcast", 2 to "Read", 4 to "WriteNoResponse", 8 to "Write", 16 to "Notify", 32 to "Indicate", 64 to "SignedWrite", 128 to "Extended").filter { properties and it.first != 0 }.joinToString(" · ") { it.second }
@Composable private fun Mono(value: String) { Text(value, fontFamily = FontFamily.Monospace, fontSize = 12.sp) }
private fun time(millis: Long) = SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT).format(Date(millis))
internal fun eventText(event: DebugEvent): String = buildString {
    append("${time(event.wallTimeMs)} #${event.sequence} ${event.kind}\n${event.transport} ${event.target} 会话=${event.session} 单调时间=${event.elapsedMs}ms\n")
    event.path?.let { append("$it\n") }
    append(event.message)
    event.bytes?.let { bytes ->
        append("\nHEX (${bytes.size} bytes): ${bytes.hex()}\nASCII: ")
        append(bytes.map { if ((it.toInt() and 255) in 32..126) it.toInt().toChar() else '.' }.joinToString(""))
        append("\nUTF-8（按块替换）: ${bytes.toString(Charsets.UTF_8)}")
    }
}
private fun copy(context: Context, text: String) { context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("DuLink 当前窗口", text)) }
