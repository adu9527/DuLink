package com.dulink.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.net.toUri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.dulink.R
import com.dulink.core.data.ConnectionRepository
import com.dulink.designsystem.*
import com.dulink.feature.home.*
import com.dulink.feature.debug.*
import com.dulink.core.model.TransportType
import kotlinx.serialization.Serializable
import androidx.compose.ui.platform.LocalContext
import com.dulink.feature.commands.*
import com.dulink.feature.settings.SettingsScreen
import com.dulink.feature.ota.*

@Serializable
private data object Root : NavKey
@Serializable
private data class Scan(val classic: Boolean = true, val pairingOnly: Boolean = true) : NavKey
@Serializable
private data class DeviceDetail(val address: String? = null, val name: String? = null, val ble: Boolean = false) : NavKey
@Serializable
private data object Ble : NavKey
@Serializable
private data object Spp : NavKey
@Serializable
private data class Commands(val source: String? = null) : NavKey
@Serializable
private data class TestHub(val transport: String) : NavKey
@Serializable
private data class TestRun(val setId: String, val transport: String) : NavKey
@Serializable
private data object Ota : NavKey
@Serializable
private data object BesOta : NavKey
@Serializable
private data class BesOtaWork(val channel: String) : NavKey
@Serializable
private data class OtaDevice(val classic: Boolean, val uuid: String? = null) : NavKey

@Composable
fun DuLinkApp(repository: ConnectionRepository) {
    val context = LocalContext.current
    val application = LocalContext.current.applicationContext as DuLinkApplication
    val commandsViewModel: CommandsViewModel = viewModel(factory = CommandsViewModel.factory(application))
    val homeViewModel: HomeViewModel = viewModel(factory = HomeViewModel.factory(repository))
    val debugViewModel: DebugViewModel = viewModel(factory = DebugViewModel.factory(repository))
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { repository.refreshEnvironment() }
    val connection by homeViewModel.connection.collectAsStateWithLifecycle()
    val backStack = rememberNavBackStack(Root)
    var settingsSelected by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(backStack.lastOrNull(), settingsSelected) {
        val page = if (settingsSelected && backStack.lastOrNull() == Root) "设置" else (backStack.lastOrNull()?.toString() ?: "主页")
        application.systemLogger.pageOpened(page)
    }
    var deviceNameVisible by rememberSaveable { mutableStateOf(false) }
    var connectionActionsVisible by rememberSaveable { mutableStateOf(false) }
    var switchDeviceVisible by rememberSaveable { mutableStateOf(false) }
    var systemAction by rememberSaveable { mutableStateOf<String?>(null) }
    var systemActionAddress by rememberSaveable { mutableStateOf<String?>(null) }
    var systemActionName by rememberSaveable { mutableStateOf<String?>(null) }
    var permissionNotice by rememberSaveable { mutableStateOf(false) }
    var permissionRequested by rememberSaveable { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        repository.refreshEnvironment()
        permissionNotice = !granted
    }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 31 && context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED && !permissionRequested) {
            permissionRequested = true
            permissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
        }
    }
    val openScan = { backStack.add(Scan(classic = true)); Unit }
    BackHandler(backStack.lastOrNull() == Root && settingsSelected) { settingsSelected = false }

    CompositionLocalProvider(LocalInteractionAudit provides { control, action -> application.systemLogger.interaction(control, action) }) {
    Surface(Modifier.fillMaxSize(), color = DlColor.Page) {
        Column(Modifier.fillMaxSize().background(DlColor.Card).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
            Box(Modifier.weight(1f).background(DlColor.Card).windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))) {
                NavDisplay(
                    modifier = Modifier.fillMaxSize(),
                    sizeTransform = null,
                    backStack = backStack,
                    transitionSpec = { EnterTransition.None togetherWith ExitTransition.None },
                    popTransitionSpec = { EnterTransition.None togetherWith ExitTransition.None },
                    predictivePopTransitionSpec = { EnterTransition.None togetherWith ExitTransition.None },
                    onBack = { application.systemLogger.interaction("系统返回"); if (backStack.size > 1) backStack.removeLastOrNull() },
                    entryProvider = entryProvider {
                        entry<Root> {
                            Column(Modifier.fillMaxSize().background(DlColor.Page)) {
                            Box(Modifier.weight(1f)) {
                            if (settingsSelected) {
                                 SettingsScreen(application.preferences, application.systemLogger) { backStack.add(Commands()) }
                            } else {
                                HomeScreen(
                                    connection = connection,
                                    onScan = openScan,
                                    onConnect = {
                                        connection.homeEndpoint?.let { endpoint ->
                                            backStack.add(DeviceDetail(endpoint.address, endpoint.displayName, endpoint.type == TransportType.BLE))
                                        }
                                    },
                                    onConnectionActions = { connectionActionsVisible = true },
                                    onDeviceName = { deviceNameVisible = true },
                                    onFeature = { feature ->
                                        application.systemLogger.interaction("主页 · $feature")
                                        when (feature) {
                                            HomeFeature.Ota -> backStack.add(Ota)
                                            HomeFeature.Ble -> backStack.add(Ble)
                                            HomeFeature.Spp -> backStack.add(Spp)
                                        }
                                    },
                                )
                            }
                            }
                             BottomBar(settingsSelected) { application.systemLogger.interaction(if (it) "底栏 · 设置" else "底栏 · 主页"); settingsSelected = it }
                            }
                        }
                        entry<Ota> { OtaVendorScreen({ backStack.removeLastOrNull() }, { backStack.add(BesOta) }) }
                        entry<BesOta> {
                            BesChannelScreen(application, { backStack.removeLastOrNull() }) { channel ->
                                backStack.add(BesOtaWork(channel))
                            }
                        }
                        entry<BesOtaWork> { key ->
                            BesOtaWorkScreen(
                                application,
                                key.channel,
                                { backStack.removeLastOrNull() },
                                { uuid -> backStack.add(OtaDevice(key.channel.equals("SPP", ignoreCase = true), uuid)) },
                            )
                        }
                        entry<OtaDevice> { key ->
                            ScanScreen(
                                debugViewModel,
                                { backStack.removeLastOrNull() },
                                initialClassic = key.classic,
                                selectOnly = true,
                                connectOnSelect = true,
                                connectUuid = key.uuid.orEmpty(),
                                onConnected = { backStack.removeLastOrNull() },
                            )
                        }
                        entry<Scan> { key ->
                            ScanScreen(debugViewModel, { backStack.removeLastOrNull() }, initialClassic = key.classic, pairingOnly = key.pairingOnly, onPaired = {
                                backStack.removeLastOrNull(); backStack.add(DeviceDetail())
                            }) { type ->
                                backStack.removeLastOrNull()
                                val destination = if (type == TransportType.BLE) Ble else Spp
                                if (backStack.lastOrNull() != destination) backStack.add(destination)
                            }
                        }
                        entry<Ble> {
                            if (connection.ble is com.dulink.core.model.LinkState.Ready) {
                                WorkbenchScreen(
                                    debugViewModel,
                                    TransportType.BLE,
                                    { backStack.removeLastOrNull() },
                                    { backStack.add(Scan(classic = false, pairingOnly = false)) },
                                    { backStack.add(Commands("BLE")) },
                                    onTest = { backStack.add(TestHub(TransportType.BLE.name)) },
                                )
                            } else ScanScreen(debugViewModel, { backStack.removeLastOrNull() }, initialClassic = false) { type -> if (type == TransportType.CLASSIC_SPP) { backStack.removeLastOrNull(); backStack.add(Spp) } }
                        }
                        entry<Spp> {
                            if (connection.spp is com.dulink.core.model.LinkState.Ready) {
                                WorkbenchScreen(
                                    debugViewModel,
                                    TransportType.CLASSIC_SPP,
                                    { backStack.removeLastOrNull() },
                                    { backStack.add(Scan(classic = true, pairingOnly = false)) },
                                    { backStack.add(Commands("SPP")) },
                                    onTest = { backStack.add(TestHub(TransportType.CLASSIC_SPP.name)) },
                                )
                            } else ScanScreen(debugViewModel, { backStack.removeLastOrNull() }, initialClassic = true) { type -> if (type == TransportType.BLE) { backStack.removeLastOrNull(); backStack.add(Ble) } }
                        }
                        entry<DeviceDetail> { key ->
                            val target = key.address?.let { com.dulink.core.model.TransportEndpoint(if (key.ble) TransportType.BLE else TransportType.CLASSIC_SPP, it, key.name) }
                            PairedDeviceScreen(debugViewModel, { backStack.removeLastOrNull() }, { backStack.add(Ble) }, { backStack.add(Spp) }, target) { endpoint, unpair ->
                                systemActionAddress = endpoint.address
                                systemActionName = endpoint.displayName
                                repository.disconnectDevice(endpoint.address)
                                systemAction = if (unpair) "unpair" else "disconnect"
                            }
                        }
                        entry<Commands> { key ->
                            CommandsScreen(
                                commandsViewModel,
                                when (key.source) { "BLE" -> TransportType.BLE; "SPP" -> TransportType.CLASSIC_SPP; else -> null },
                                { backStack.removeLastOrNull() },
                                onTest = { setId ->
                                    val type = when {
                                        connection.spp is com.dulink.core.model.LinkState.Ready -> TransportType.CLASSIC_SPP
                                        connection.ble is com.dulink.core.model.LinkState.Ready -> TransportType.BLE
                                        else -> TransportType.CLASSIC_SPP
                                    }
                                    backStack.add(TestRun(setId, type.name))
                                },
                            )
                        }
                        entry<TestHub> { key ->
                            val transport = runCatching { TransportType.valueOf(key.transport) }.getOrDefault(TransportType.CLASSIC_SPP)
                            CommandTestHubScreen(
                                commandsViewModel,
                                transport,
                                { backStack.removeLastOrNull() },
                                { setId -> backStack.add(TestRun(setId, transport.name)) },
                                { backStack.add(Commands()) },
                            )
                        }
                        entry<TestRun> { key ->
                            val transport = runCatching { TransportType.valueOf(key.transport) }.getOrDefault(TransportType.CLASSIC_SPP)
                            CommandTestScreen(
                                commandsViewModel,
                                transport,
                                key.setId,
                                { backStack.removeLastOrNull() },
                                {
                                    backStack.removeLastOrNull()
                                    backStack.add(TestHub(transport.name))
                                },
                            )
                        }
                    },
                )
            }
        }
    }
    if (connectionActionsVisible) {
        DlAlertDialog(
            title = stringResource(R.string.connection_actions),
            onDismiss = { connectionActionsVisible = false },
            confirmLabel = stringResource(R.string.cancel),
            onConfirm = { connectionActionsVisible = false },
            dismissLabel = null,
            text = {
                connection.homeEndpoint?.let { endpoint ->
                    Column(Modifier.padding(bottom = 6.dp)) {
                        Text(endpoint.displayName?.takeIf { it.isNotBlank() } ?: "名称未获取", style = DlType.RowTitle)
                        Text(endpoint.address, style = DlType.MonoSmall)
                    }
                }
                DialogAction(SwapGlyph, stringResource(R.string.switch_device)) {
                    connectionActionsVisible = false
                    switchDeviceVisible = true
                }
                DialogAction(PowerGlyph, "断开设备", enabled = connection.homeEndpoint != null) {
                    connection.homeEndpoint?.let { endpoint ->
                        systemActionAddress = endpoint.address
                        systemActionName = endpoint.displayName
                        repository.disconnectDevice(endpoint.address)
                        systemAction = "disconnect"
                    }
                    connectionActionsVisible = false
                }
                DialogAction(ClearGlyph, "断开并清除配对", danger = true, enabled = connection.homeEndpoint != null) {
                    connection.homeEndpoint?.let { endpoint ->
                        systemActionAddress = endpoint.address
                        systemActionName = endpoint.displayName
                        repository.disconnectDevice(endpoint.address)
                        systemAction = "unpair"
                    }
                    connectionActionsVisible = false
                }
                DialogAction(
                    PowerGlyph,
                    stringResource(R.string.disconnect),
                    danger = true,
                    enabled = connection.ble != com.dulink.core.model.LinkState.Disconnected || connection.spp != com.dulink.core.model.LinkState.Disconnected,
                ) { repository.disconnectAll(); connectionActionsVisible = false }
            },
        )
    }
    if (switchDeviceVisible) {
        DlAlertDialog(
            title = "切换设备",
            onDismiss = { switchDeviceVisible = false },
            confirmLabel = stringResource(R.string.cancel),
            onConfirm = { switchDeviceVisible = false },
            dismissLabel = null,
            text = {
                if (connection.classicConnectedEndpoints.isEmpty()) {
                    Text("暂无已连接的经典设备，可扫描选择。", style = DlType.BodySecondary)
                }
                connection.classicConnectedEndpoints.forEach { endpoint ->
                    val current = connection.systemHomeEndpoint?.address == endpoint.address
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .clickable(role = Role.Button) { repository.selectSystemHome(endpoint.address); switchDeviceVisible = false }
                            .heightIn(min = 54.dp).padding(horizontal = 6.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(endpoint.displayName?.takeIf { it.isNotBlank() } ?: "名称未获取", style = DlType.RowTitle, maxLines = 1)
                            Text(endpoint.address, style = DlType.MonoSmall)
                        }
                        if (current) DlTag("当前显示", tone = DlTone.Accent)
                    }
                }
                DialogAction(SearchGlyph, "扫描 / 选择其他设备") {
                    switchDeviceVisible = false
                    openScan()
                }
            },
        )
    }
    if (systemAction != null) {
        DlAlertDialog(
            title = if (systemAction == "unpair") "断开并清除配对" else "断开设备",
            onDismiss = { systemAction = null },
            confirmLabel = "打开系统蓝牙设置",
            onConfirm = {
                runCatching { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
                    .onSuccess { systemAction = null }
                    .onFailure { android.widget.Toast.makeText(context, "无法打开设置，请手动进入手机蓝牙设置", android.widget.Toast.LENGTH_LONG).show() }
            },
            dismissLabel = "关闭",
            text = {
                systemActionName?.let { Text(it, style = DlType.RowTitle) }
                Text(if (systemAction == "unpair") "请前往系统蓝牙设置取消配对。" else "请前往系统蓝牙设置断开设备。", style = DlType.BodySecondary)
                Text("系统配对不等于 DuLink 调试通道。", style = DlType.Caption)
            },
        )
    }
    if (permissionNotice) {
        DlAlertDialog(
            title = "需要附近设备权限",
            onDismiss = { permissionNotice = false },
            confirmLabel = "应用设置",
            onConfirm = {
                runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())) }
                permissionNotice = false
            },
            dismissLabel = "暂不",
            text = { Text("允许附近设备权限后，才能读取系统已连接的蓝牙设备。", style = DlType.BodySecondary) },
        )
    }
    if (deviceNameVisible) {
        DlAlertDialog(
            title = stringResource(R.string.device_name),
            onDismiss = { deviceNameVisible = false },
            confirmLabel = stringResource(R.string.understood),
            onConfirm = { deviceNameVisible = false },
            dismissLabel = null,
            text = {
                Text(connection.homeEndpoint?.displayName ?: connection.homeEndpoint?.address ?: "未连接", style = DlType.RowTitle)
                connection.homeEndpoint?.let { Text(it.address, style = DlType.MonoSmall) }
            },
        )
    }
}

}

/** 弹窗内的操作行：图标 + 15sp 标题，危险动作用错误色。 */
@Composable
private fun DialogAction(
    icon: ImageVector,
    label: String,
    danger: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .then(if (enabled) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = 48.dp).padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            icon, null, Modifier.size(18.dp),
            tint = when {
                !enabled -> DlColor.TextDisabled
                danger -> DlColor.Error
                else -> DlColor.TextSecondary
            },
        )
        Spacer(Modifier.width(12.dp))
        Text(
            label,
            style = DlType.RowTitle.copy(color = when { !enabled -> DlColor.TextDisabled; danger -> DlColor.Error; else -> DlColor.TextPrimary }),
        )
    }
}

@Composable
private fun BottomBar(settingsSelected: Boolean, onSelect: (Boolean) -> Unit) {
    Column(Modifier.fillMaxWidth().background(DlColor.Card)) {
        HorizontalDivider(thickness = .5.dp, color = DlColor.Divider)
        Row(Modifier.fillMaxWidth().height(DlDimen.NavHeight)) {
            listOf(false, true).forEach { settings ->
                val selected = settingsSelected == settings
                val color by animateColorAsState(if (selected) DlColor.Accent else DlColor.TextTertiary, tween(160), label = "navColor")
                Column(
                    Modifier.weight(1f).fillMaxHeight().clickable(role = Role.Tab) { onSelect(settings) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(if (settings) SettingsGlyph else HomeGlyph, null, tint = color, modifier = Modifier.size(21.dp))
                    Spacer(Modifier.height(4.dp))
                    Text(stringResource(if (settings) R.string.settings else R.string.home), style = DlType.NavLabel.copy(color = color))
                }
            }
        }
    }
}
