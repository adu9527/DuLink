package com.dulink.feature.ota

import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dulink.app.DuLinkApplication
import kotlinx.coroutines.delay
import com.dulink.core.model.LinkState
import com.dulink.core.model.TransportType
import com.dulink.core.ota.*
import com.dulink.designsystem.*
import com.dulink.feature.debug.ConnectionErrorNotice
import java.io.File
import java.util.Locale
import java.util.UUID

private val SppOtaService = UUID.fromString(BesProtocol.OTA_UUID)
private val SppOtaCharacteristic = UUID.fromString(BesProtocol.OTA_CHARACTERISTIC)
private val TotaService = UUID.fromString(BesProtocol.TOTA_UUID)
private val TotaCharacteristic = UUID.fromString(BesProtocol.TOTA_CHARACTERISTIC)

/**
 * BES OTA 工作页：协议与通道已分离，通道在上一页选择。
 * 页面负责连接、固件、设置和升级进度，不显示具体设备型号。
 */
@Composable
fun BesOtaWorkScreen(
    application: DuLinkApplication,
    channel: String,
    onBack: () -> Unit,
    onSelectDevice: (String?) -> Unit,
) {
    val repository = application.connectionRepository
    val ota = application.otaRepository
    val state by ota.state.collectAsStateWithLifecycle()
    val connection by repository.snapshot.collectAsStateWithLifecycle()
    val gatt by repository.gatt.collectAsStateWithLifecycle()
    val environment by repository.environment.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val type = if (channel.equals("SPP", ignoreCase = true)) TransportType.CLASSIC_SPP else TransportType.BLE
    val isBle = type == TransportType.BLE
    val channelLabel = if (isBle) "BLE" else "SPP"
    var modeIndex by rememberSaveable { mutableIntStateOf(0) }
    var earsIndex by rememberSaveable { mutableIntStateOf(0) }
    // 0=稳定 20ms，1=快速 10ms，2=极速 6ms；设备 0x7F 指定间隔时以设备为准。
    var pacingIndex by rememberSaveable { mutableIntStateOf(1) }
    var uuidOverride by rememberSaveable { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var cancelConfirm by remember { mutableStateOf(false) }
    var advanced by remember { mutableStateOf(false) }
    var help by remember { mutableStateOf(false) }
    var binSheet by remember { mutableStateOf(false) }
    var binFiles by remember { mutableStateOf(ota.listLocalBins()) }
    var shaExpanded by rememberSaveable { mutableStateOf(false) }

    val mode = BesMode.entries[modeIndex]
    val modeLabel = mode.labelFor(isBle)
    val transferDelayMs = when (pacingIndex) { 0 -> 20L; 1 -> 10L; else -> 6L }
    val pacingLabel = when (pacingIndex) { 0 -> "稳定"; 1 -> "快速"; else -> "极速" }
    val options = BesOptions(ears = BesEarMode.entries[earsIndex], transferDelayMs = transferDelayMs)
    val defaultUuid = if (mode == BesMode.BES_V2) BesProtocol.OTA_UUID else BesProtocol.SERIAL_UUID
    val uuid = uuidOverride ?: defaultUuid
    val validUuid = Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}").matches(uuid)
    val link = if (type == TransportType.BLE) connection.ble else connection.spp
    val ready = link as? LinkState.Ready
    val selected = connection.selectedEndpoint?.takeIf { it.type == type }
    val endpoint = selected ?: ready?.endpoint
    val connecting = link is LinkState.Connecting || link is LinkState.Discovering
    val locked = state.running || state.loading
    val addressMatches = ready != null && endpoint != null && ready.endpoint.address == endpoint.address
    val serviceMatches = type == TransportType.BLE || (ready?.serviceUuid.equals(uuid, ignoreCase = true) && ready?.insecure == false)
    val matchingConnection = addressMatches && serviceMatches
    val requiredService = if (mode == BesMode.BES_V2) SppOtaService else TotaService
    val requiredCharacteristic = if (mode == BesMode.BES_V2) SppOtaCharacteristic else TotaCharacteristic
    val bleServiceReady = type != TransportType.BLE || (matchingConnection && gatt.services.any { service ->
        service.uuid == requiredService && service.characteristics.any { it.path.characteristic == requiredCharacteristic }
    })
    val otaReady = matchingConnection && bleServiceReady
    val environmentReady = environment.supported && environment.enabled && environment.connectPermission
    val protocolLocked = locked || connecting || ready != null
    val canSelectDevice = !locked && !connecting && (type == TransportType.BLE || validUuid)
    val canStart = state.file != null && !state.loading && !state.running && otaReady
    val showRun = state.running || state.progress.total > 0
    LaunchedEffect(state.file, state.loading) { binFiles = ota.listLocalBins() }

    DisposableEffect(state.running) {
        val activity = context as? android.app.Activity
        if (state.running) activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    // 首轮采用前台升级契约，后台/息屏主动中止，不让没有前台服务的任务静默继续。
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (ota.state.value.running) ota.cancel() }

    val leave: () -> Unit = {
        if (!state.running) ota.resetResult()
        onBack()
    }
    BackHandler {
        if (state.running) cancelConfirm = true else leave()
    }

    Column(Modifier.fillMaxSize().background(DlColor.Page)) {
        DlTopBar(
            "BES OTA",
            onBack = { if (state.running) cancelConfirm = true else leave() },
            subtitle = "$channelLabel 通道 · $modeLabel 协议",
            actions = { DlIconButton(InfoGlyph, "OTA 说明", { help = true }) },
        )
        if (showRun) {
            OtaRunBody(
                modifier = Modifier.weight(1f),
                state = state,
                channelLabel = channelLabel,
                modeLabel = modeLabel,
                endpoint = endpoint,
                fileName = state.file?.name,
            )
            OtaActionBar(
                reason = when {
                    state.running -> "保持前台；切换应用会中止"
                    state.progress.applied -> "设备已确认应用"
                     else -> "重新连接后可继续同一固件"
                },
                label = when {
                    state.running -> "中止升级"
                    state.progress.applied -> "完成"
                    else -> "返回设置"
                },
                style = when {
                    state.running -> DlButtonStyle.Danger
                    state.progress.applied -> DlButtonStyle.Primary
                    else -> DlButtonStyle.Outline
                },
                onClick = {
                    when {
                        state.running -> cancelConfirm = true
                        state.progress.applied -> leave()
                        else -> ota.resetResult()
                    }
                },
            )
        } else {
            OtaSetupBody(
                modifier = Modifier.weight(1f),
                mode = mode,
                protocolLocked = protocolLocked,
                onModeChange = { index ->
                    repository.logUser("OTA 设置", "选择协议", mapOf("protocol" to BesMode.entries[index].labelFor(isBle)))
                    modeIndex = index
                    uuidOverride = null
                },
                endpoint = endpoint,
                link = link,
                ready = ready,
                connecting = connecting,
                matchingConnection = matchingConnection,
                bleServiceReady = bleServiceReady,
                environmentReady = environmentReady,
                environmentEnabled = environment.enabled,
                environmentPermission = environment.connectPermission,
                validUuid = validUuid,
                canSelectDevice = canSelectDevice,
                uuid = uuid,
                onSelectDevice = {
                    if (canSelectDevice) onSelectDevice(if (type == TransportType.CLASSIC_SPP) uuid else null)
                },
                onConnect = {
                    endpoint?.takeIf { type != TransportType.CLASSIC_SPP || validUuid }?.let { chosen ->
                        repository.disconnect(type)
                        repository.connectOta(chosen, uuid)
                    }
                },
                onDisconnect = { repository.disconnect(type) },
                onOpenBluetoothSettings = { runCatching { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) } },
                onOpenAppSettings = {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()),
                        )
                    }
                },
                file = state.file,
                fileLoading = state.loading,
                fileError = state.error.takeIf { state.progress.total == 0 },
                shaExpanded = shaExpanded,
                onShaExpanded = { shaExpanded = !shaExpanded },
                onPickFile = { if (!locked) { repository.logUser("OTA 固件", "打开 bin 目录选择", mapOf("directory" to ota.binDirectory.absolutePath)); binFiles = ota.listLocalBins(); binSheet = true } },
                options = options,
                pacingLabel = pacingLabel,
                onAdvanced = { advanced = true },
                isSpp = type == TransportType.CLASSIC_SPP,
            )
            OtaActionBar(
                reason = when {
                    state.loading -> "正在读取固件…"
                    state.file == null && endpoint == null -> "选择固件并连接设备"
                    state.file == null -> "选择固件"
                    connecting -> "正在连接…"
                    !matchingConnection -> "先连接设备"
                    !bleServiceReady -> "未发现 $modeLabel OTA 服务"
                    !validUuid -> "UUID 格式不正确"
                    else -> "已就绪"
                },
                label = "开始升级",
                style = DlButtonStyle.Primary,
                enabled = canStart,
                onClick = { confirm = true },
            )
        }
    }

    if (advanced) {
        // 续传记录独立于日志缓存，用户需显式清除才能强制从头升级。
        OtaAdvancedSheet(
            onClearResume = { ota.clearResumeRecords() },
            onDismiss = { advanced = false },
            isSpp = type == TransportType.CLASSIC_SPP,
            mode = mode,
            earsIndex = earsIndex,
            pacingIndex = pacingIndex,
            onEarsChange = { repository.logUser("OTA 设置", "升级对象", mapOf("value" to BesEarMode.entries[it].label)); earsIndex = it },
            onPacingChange = { repository.logUser("OTA 设置", "发送节奏", mapOf("index" to it.toString())); pacingIndex = it },
            uuid = uuid,
            uuidEnabled = !protocolLocked && !locked,
            onUuidChange = { uuidOverride = it },
            onResetUuid = { uuidOverride = null },
            connected = ready != null,
        )
    }
    if (binSheet) {
        OtaBinSheet(
            files = binFiles,
            directory = ota.binDirectory.absolutePath,
            onDismiss = { binSheet = false },
            onPick = { file ->
                binSheet = false
                ota.importLocalFile(file)
            },
        )
    }
    if (help) OtaHelpSheet(onDismiss = { help = false })
    if (confirm) DlAlertDialog(
        title = "开始升级？",
        onDismiss = { confirm = false },
        confirmLabel = "开始升级",
        onConfirm = {
            confirm = false
            endpoint?.let { ota.start(options, mode, type, it.address, uuid) }
        },
        dismissLabel = "取消",
        confirmEnabled = canStart,
        text = {
            Text(endpoint?.displayName?.takeIf { it.isNotBlank() } ?: endpoint?.address ?: "设备未连接", style = DlType.RowTitle)
            Text(
                state.file?.name ?: "未选择固件",
                style = DlType.Meta,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
            Text("请确认固件匹配；升级期间保持前台。", style = DlType.Caption)
        },
    )
    if (cancelConfirm) DlAlertDialog(
        title = "中止升级？",
        onDismiss = { cancelConfirm = false },
        confirmLabel = "中止",
        onConfirm = { cancelConfirm = false; ota.cancel() },
        dismissLabel = "继续",
        danger = true,
        text = { Text("已写入的数据无法撤回，重新连接后需从头升级。", style = DlType.Caption) },
    )
}

@Composable
private fun OtaSetupBody(
    modifier: Modifier,
    mode: BesMode,
    protocolLocked: Boolean,
    onModeChange: (Int) -> Unit,
    endpoint: com.dulink.core.model.TransportEndpoint?,
    link: LinkState,
    ready: LinkState.Ready?,
    connecting: Boolean,
    matchingConnection: Boolean,
    bleServiceReady: Boolean,
    environmentReady: Boolean,
    environmentEnabled: Boolean,
    environmentPermission: Boolean,
    validUuid: Boolean,
    canSelectDevice: Boolean,
    uuid: String,
    onSelectDevice: () -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    onOpenAppSettings: () -> Unit,
    file: com.dulink.core.data.OtaFile?,
    fileLoading: Boolean,
    fileError: String?,
    shaExpanded: Boolean,
    onShaExpanded: () -> Unit,
    onPickFile: () -> Unit,
    options: BesOptions,
    pacingLabel: String,
    onAdvanced: () -> Unit,
    isSpp: Boolean,
) {
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(horizontal = DlDimen.PagePadding).padding(bottom = 20.dp),
    ) {
        Spacer(Modifier.height(12.dp))
        OtaProtocolCard(
            mode = mode,
            isSpp = isSpp,
            locked = protocolLocked,
            onModeChange = onModeChange,
        )

        // 0x1101 是产测与 TOTA 2.0 共用的 RFCOMM 服务，靠首帧仲裁区分 owner；选错模式会锁死整条连接。
        if (isSpp && uuid.equals(BesProtocol.SERIAL_UUID, ignoreCase = true)) {
            Spacer(Modifier.height(10.dp))
            Text(
                if (mode == BesMode.BES_V2) "0x1101 是产测与 TOTA 共用的串口服务，BES 2.0 请用 ${BesProtocol.OTA_UUID}；用错会锁死产测首帧仲裁。"
                else "TOTA 2.0 占用标准串口 0x1101，与产测共用首帧仲裁；升级期间及结束前不要在同一条连接上发产测帧。",
                style = DlType.Caption.copy(color = if (mode == BesMode.BES_V2) DlColor.Error else DlColor.Warning),
            )
        }

        DlSectionLabel("OTA 设备")
        OtaConnectionCard(
            endpoint = endpoint,
            link = link,
            ready = ready,
            connecting = connecting,
            matchingConnection = matchingConnection,
            bleServiceReady = bleServiceReady,
            environmentReady = environmentReady,
            environmentEnabled = environmentEnabled,
            environmentPermission = environmentPermission,
            validUuid = validUuid,
            isSpp = isSpp,
            canSelect = canSelectDevice,
            onSelectDevice = onSelectDevice,
            onConnect = onConnect,
            onDisconnect = onDisconnect,
            onOpenBluetoothSettings = onOpenBluetoothSettings,
            onOpenAppSettings = onOpenAppSettings,
        )

        DlSectionLabel("固件")
        OtaFirmwareCard(
            file = file,
            loading = fileLoading,
            error = fileError,
            expanded = shaExpanded,
            enabled = !fileLoading,
            onToggleDetails = onShaExpanded,
            onPick = onPickFile,
        )
        Spacer(Modifier.height(12.dp))
        DlCard {
            DlRow(
                "升级设置",
                subtitle = "单耳 / 对耳 · 传输节奏",
                value = "${options.ears.label} · $pacingLabel",
                onClick = onAdvanced,
            )
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun OtaProtocolCard(mode: BesMode, isSpp: Boolean, locked: Boolean, onModeChange: (Int) -> Unit) {
    val label = mode.labelFor(!isSpp)
    DlCard(contentPadding = PaddingValues(14.dp)) {
        if (locked) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("协议", style = DlType.RowTitle)
                    Spacer(Modifier.height(2.dp))
                    Text(label, style = DlType.Meta)
                }
                Text("断开后可切换", style = DlType.Caption)
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("协议", style = DlType.RowTitle, modifier = Modifier.weight(1f))
                Text("可切换", style = DlType.Caption)
            }
            Spacer(Modifier.height(8.dp))
            DlSegmented(
                listOf(
                    if (isSpp) "SPP 2.0" else "BLE 2.0",
                    if (isSpp) "SPP TOTA 2.0" else "BLE TOTA 2.0",
                ),
                if (mode == BesMode.BES_V2) 0 else 1,
                onModeChange,
                Modifier.fillMaxWidth(),
                enabled = true,
                height = 44.dp,
                monospace = false,
            )
        }
    }
}

@Composable
private fun OtaConnectionCard(
    endpoint: com.dulink.core.model.TransportEndpoint?,
    link: LinkState,
    ready: LinkState.Ready?,
    connecting: Boolean,
    matchingConnection: Boolean,
    bleServiceReady: Boolean,
    environmentReady: Boolean,
    environmentEnabled: Boolean,
    environmentPermission: Boolean,
    validUuid: Boolean,
    isSpp: Boolean,
    canSelect: Boolean,
    onSelectDevice: () -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    onOpenAppSettings: () -> Unit,
) {
    val audit = LocalInteractionAudit.current
    val status = when {
        ready != null && matchingConnection && bleServiceReady -> "已就绪" to DlTone.Success
        ready != null && matchingConnection -> "缺少 OTA 服务" to DlTone.Warning
        ready != null -> "连接不匹配" to DlTone.Warning
        connecting -> "连接中" to DlTone.Accent
        link is LinkState.Failed -> "连接异常" to DlTone.Danger
        endpoint != null -> "待连接" to DlTone.Neutral
        else -> "未连接" to DlTone.Neutral
    }
    DlCard {
        if (endpoint == null) {
            Row(
                Modifier.fillMaxWidth()
                    .clickable(enabled = canSelect, role = Role.Button, onClickLabel = "选择 OTA 设备", onClick = auditedAction(audit, "OTA 设备", "选择", onSelectDevice))
                    .heightIn(min = 66.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(DlColor.Inset),
                    contentAlignment = Alignment.Center,
                ) { Icon(LinkGlyph, null, Modifier.size(19.dp), tint = DlColor.TextSecondary) }
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Text("选择 OTA 设备", style = DlType.RowTitle)
                    Text(if (isSpp) "经典蓝牙" else "低功耗蓝牙", style = DlType.Caption)
                }
                Icon(ChevronRightGlyph, null, Modifier.size(16.dp), tint = DlColor.TextTertiary)
            }
        } else {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(DlColor.Inset),
                    contentAlignment = Alignment.Center,
                ) { Icon(LinkGlyph, null, Modifier.size(19.dp), tint = if (ready != null) DlColor.Connected else DlColor.TextSecondary) }
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        endpoint.displayName?.takeIf { it.isNotBlank() } ?: "名称未获取",
                        style = DlType.RowTitle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(endpoint.address, style = DlType.MonoSmall, maxLines = 1)
                }
                DlStatusChip(status.first, tone = status.second)
            }
            when {
                connecting -> Row(
                    Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 1.8.dp, color = DlColor.Accent)
                    Spacer(Modifier.width(8.dp))
                    Text("正在连接…", style = DlType.Meta, modifier = Modifier.weight(1f))
                    TextButton(onClick = onDisconnect) { Text("取消", style = DlType.Button.copy(color = DlColor.Accent)) }
                }
                ready != null && matchingConnection && bleServiceReady -> Row(
                    Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDisconnect) { Text("断开", style = DlType.Button.copy(color = DlColor.TextSecondary)) }
                    TextButton(onClick = onSelectDevice, enabled = canSelect) { Text("更换设备", style = DlType.Button.copy(color = DlColor.Accent)) }
                }
                ready != null && matchingConnection && !bleServiceReady -> Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp)) {
                    Text("未发现 OTA 服务。", style = DlType.Meta.copy(color = DlColor.Warning))
                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        TextButton(onClick = onDisconnect) { Text("断开", style = DlType.Button.copy(color = DlColor.TextSecondary)) }
                        TextButton(onClick = onSelectDevice, enabled = canSelect) { Text("更换", style = DlType.Button.copy(color = DlColor.Accent)) }
                    }
                }
                ready != null -> Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp)) {
                    Text("连接不匹配，请断开重连。", style = DlType.Meta.copy(color = DlColor.Warning))
                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        TextButton(onClick = onDisconnect) { Text("断开", style = DlType.Button.copy(color = DlColor.TextSecondary)) }
                        TextButton(onClick = onSelectDevice, enabled = canSelect) { Text("更换", style = DlType.Button.copy(color = DlColor.Accent)) }
                    }
                }
                else -> Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp)) {
                    if (!environmentReady) {
                        Text(
                            when {
                                !environmentEnabled -> "蓝牙未开启。"
                                !environmentPermission -> "缺少附近设备权限。"
                                else -> "当前设备不支持蓝牙连接。"
                            },
                            style = DlType.Caption.copy(color = DlColor.Warning),
                        )
                        TextButton(
                            onClick = if (environmentEnabled) onOpenAppSettings else onOpenBluetoothSettings,
                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
                            modifier = Modifier.heightIn(min = 32.dp),
                        ) { Text(if (environmentEnabled) "打开应用设置" else "打开蓝牙设置", style = DlType.Caption.copy(color = DlColor.Accent)) }
                    }
                    if (!validUuid) {
                        Text("UUID 格式不正确。", style = DlType.Caption.copy(color = DlColor.Error))
                        Spacer(Modifier.height(4.dp))
                    }
                    if (link is LinkState.Failed) {
                        ConnectionErrorNotice(link.message)
                        Spacer(Modifier.height(6.dp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        DlButton(
                            if (link is LinkState.Failed) "重试" else "连接",
                            onConnect,
                            Modifier.weight(1f),
                            enabled = environmentReady && validUuid,
                            height = 42.dp,
                        )
                        TextButton(onClick = onSelectDevice, enabled = canSelect) {
                            Text("更换设备", style = DlType.Button.copy(color = DlColor.Accent))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OtaFirmwareCard(
    file: com.dulink.core.data.OtaFile?,
    loading: Boolean,
    error: String?,
    expanded: Boolean,
    enabled: Boolean,
    onToggleDetails: () -> Unit,
    onPick: () -> Unit,
) {
    val audit = LocalInteractionAudit.current
    DlCard {
        Row(
            Modifier.fillMaxWidth()
                .clickable(enabled = enabled, role = Role.Button, onClickLabel = if (file == null) "选择固件" else "更换固件", onClick = auditedAction(audit, if (file == null) "固件" else "更换固件", "选择", onPick))
                .heightIn(min = 72.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(11.dp)).background(DlColor.Inset),
                contentAlignment = Alignment.Center,
            ) { Icon(FirmwareGlyph, null, Modifier.size(20.dp), tint = if (file == null) DlColor.TextSecondary else DlColor.Accent) }
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    file?.name ?: "未选择固件",
                    style = DlType.RowTitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    file?.let { "${formatBytes(it.size)} · ${if (it.path != null) "已保存到 bin" else "已选中"}" }
                        ?: "放入 bin 目录后点击选择 · 最大 32 MiB",
                    style = DlType.Caption,
                )
            }
            Text(
                if (file == null) "选择" else "更换",
                style = DlType.Button.copy(color = if (enabled) DlColor.Accent else DlColor.TextDisabled),
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        if (file != null) {
            file.warning?.let { warning ->
                DlDivider()
                Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    DlNotice(warning, tone = DlTone.Warning)
                }
            }
            DlDivider()
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = auditedAction(audit, "固件信息", if (expanded) "收起" else "展开", onToggleDetails))
                    .heightIn(min = 42.dp).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("固件信息", style = DlType.Caption)
                Spacer(Modifier.weight(1f))
                Text(if (expanded) "收起" else "查看", style = DlType.Caption.copy(color = DlColor.Accent))
                Spacer(Modifier.width(4.dp))
                DlChevron(expanded, tint = DlColor.Accent)
            }
            AnimatedVisibility(expanded) {
                val identity = file.identity
                Column(
                    Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (identity == null) {
                        Text("未识别到固件信息", style = DlType.Caption)
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            OtaInfoCell("芯片", identity.chip, Modifier.weight(1f))
                            OtaInfoCell("格式", identity.format, Modifier.weight(1f))
                        }
                        OtaInfoCell("构建时间", formatFirmwareBuildDate(identity.buildDate), Modifier.fillMaxWidth())
                        OtaInfoCell("校验码", identity.firmwareCode.ifBlank { "未嵌入" }, Modifier.fillMaxWidth(), mono = true)
                        Text(
                            identity.verification,
                            style = DlType.Caption.copy(color = if (identity.verification.contains("通过")) DlColor.Connected else DlColor.Warning),
                        )
                    }
                }
            }
        }
        if (loading) {
            DlDivider()
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = DlColor.Accent, trackColor = DlColor.Inset)
                Spacer(Modifier.height(5.dp))
                Text("读取并校验固件…", style = DlType.Caption)
            }
        }
        if (error != null) {
            DlDivider()
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                DlNotice(error, tone = DlTone.Danger)
            }
        }
    }
}

@Composable
private fun OtaInfoCell(label: String, value: String, modifier: Modifier = Modifier, mono: Boolean = false) {
    Column(modifier) {
        Text(label, style = DlType.Caption)
        Spacer(Modifier.height(2.dp))
        Text(
            value,
            style = if (mono) DlType.MonoSmall.copy(color = DlColor.TextPrimary) else DlType.Meta.copy(color = DlColor.TextPrimary, fontWeight = FontWeight.Medium),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun OtaRunBody(
    modifier: Modifier,
    state: com.dulink.core.data.OtaState,
    channelLabel: String,
    modeLabel: String,
    endpoint: com.dulink.core.model.TransportEndpoint?,
    fileName: String?,
) {
    val fraction = otaDisplayFraction(state.progress)
    val applied = state.progress.applied
    val failed = state.error != null && !state.running
    var now by remember { mutableStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(state.running) {
        while (state.running) {
            now = SystemClock.elapsedRealtime()
            delay(1_000)
        }
    }
    val elapsed = state.startedAtMs?.let { (state.finishedAtMs ?: now) - it }?.coerceAtLeast(0L) ?: 0L
    val speedKib = if (elapsed > 0) state.progress.confirmed / 1024.0 / (elapsed / 1000.0) else 0.0
    val estimator = remember(state.startedAtMs) { OtaRemainingEstimator() }
    var remainingMs by remember(state.startedAtMs) { mutableStateOf<Long?>(null) }
    val latestProgress by rememberUpdatedState(state.progress)
    LaunchedEffect(state.startedAtMs, state.running) {
        while (state.running) {
            val current = latestProgress
            remainingMs = estimator.update(SystemClock.elapsedRealtime(), maxOf(current.sent, current.confirmed), current.total)
            delay(1000)
        }
    }
    val deviceName = endpoint?.displayName?.takeIf { it.isNotBlank() } ?: endpoint?.address ?: "设备未连接"
    val animatedFraction by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(140, easing = androidx.compose.animation.core.LinearEasing), label = "otaProgress")
    val percent = String.format(Locale.US, "%.2f%%", animatedFraction * 100)

    Column(
        modifier.verticalScroll(rememberScrollState()).padding(horizontal = DlDimen.PagePadding).padding(top = 12.dp, bottom = 20.dp),
    ) {
        DlCard(
            color = when {
                applied -> DlColor.SuccessSubtle
                failed -> DlColor.ErrorSubtle
                else -> DlColor.Card
            },
        ) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                when {
                    applied -> Box(
                        Modifier.size(54.dp).clip(CircleShape).background(DlColor.Card),
                        contentAlignment = Alignment.Center,
                    ) { Icon(CheckGlyph, null, Modifier.size(28.dp), tint = DlColor.Connected) }
                    failed -> Box(
                        Modifier.size(54.dp).clip(CircleShape).background(DlColor.Card),
                        contentAlignment = Alignment.Center,
                    ) { Icon(AlertGlyph, null, Modifier.size(26.dp), tint = DlColor.Error) }
                    else -> Box(Modifier.size(94.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(
                            progress = { animatedFraction },
                            modifier = Modifier.size(88.dp),
                            color = DlColor.Accent,
                            strokeWidth = 5.dp,
                            trackColor = DlColor.Divider,
                        )
                        Text(percent, style = DlType.RowTitle.copy(color = DlColor.Accent, fontWeight = FontWeight.SemiBold), maxLines = 1)
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            when {
                                applied -> "升级完成"
                                failed -> "升级未完成"
                                else -> "正在升级"
                            },
                            style = DlType.DialogTitle,
                        )
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(
                        when {
                            applied -> "设备已确认应用"
                            failed -> "已写入的数据不能撤回"
                            else -> "请保持前台"
                        },
                        style = DlType.Meta,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (state.running) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) {
                    Box(
                        Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)).background(DlColor.Divider),
                    ) {
                        Box(
                            Modifier.fillMaxWidth(animatedFraction.coerceIn(0f, 1f)).fillMaxHeight().background(DlColor.Accent),
                        )
                    }
                    Spacer(Modifier.height(7.dp))
                    Row(Modifier.fillMaxWidth()) {
                        Text("已发送 ${formatBytes(state.progress.sent)} / ${formatBytes(state.progress.total)}", style = DlType.MonoSmall)
                        Spacer(Modifier.weight(1f))
                        Text(percent, style = DlType.Meta.copy(fontWeight = FontWeight.Medium, color = DlColor.TextSecondary))
                    }
                }
            }
        }

        if (failed) {
            Spacer(Modifier.height(10.dp))
            DlNotice(state.error ?: "升级已停止，请重新连接后从头升级。", tone = DlTone.Danger)
        }

        Spacer(Modifier.height(12.dp))
        DlCard {
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                OtaStat(if (state.running) "已用时" else "总用时", formatDuration(elapsed), Modifier.weight(1f))
                OtaStatDivider()
                OtaStat("平均速度", formatSpeed(speedKib), Modifier.weight(1f))
                OtaStatDivider()
                when {
                    state.running -> OtaStat("预计剩余", remainingMs?.let { formatDuration(it) } ?: if (fraction >= .9999f) "正在确认" else "计算中", Modifier.weight(1f))
                    failed -> OtaStat("已校验", String.format(Locale.US, "%.2f%%", if (state.progress.total > 0) state.progress.confirmed * 100.0 / state.progress.total else 0.0), Modifier.weight(1f))
                    else -> OtaStat("固件大小", formatBytes(state.progress.total), Modifier.weight(1f))
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        DlCard {
            OtaContextLine(
                LinkGlyph,
                deviceName,
                endpoint?.address ?: "尚未连接",
                channelLabel,
            )
            DlDivider(startPadding = 14.dp)
            OtaContextLine(
                FirmwareGlyph,
                fileName ?: "未选择固件",
                "$modeLabel · ${formatBytes(state.progress.total)}",
                null,
            )
        }

        if (applied) {
            Spacer(Modifier.height(12.dp))
            DlNotice("重启设备并重新连接后核对版本。", tone = DlTone.Success)
        }
    }
}

@Composable
private fun OtaStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = DlType.Caption, maxLines = 1)
        Spacer(Modifier.height(3.dp))
        Text(
            value,
            style = DlType.RowTitle.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun OtaStatDivider() {
    Box(Modifier.width(0.5.dp).height(30.dp).background(DlColor.Divider))
}

@Composable
private fun OtaContextLine(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    trailing: String?,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(32.dp).clip(RoundedCornerShape(9.dp)).background(DlColor.Inset),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, Modifier.size(17.dp), tint = DlColor.TextSecondary) }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = DlType.Body.copy(fontWeight = FontWeight.Medium), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, style = DlType.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (trailing != null) Text(trailing, style = DlType.Caption, modifier = Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun OtaActionBar(
    reason: String,
    label: String,
    style: DlButtonStyle,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    Column(Modifier.fillMaxWidth().background(DlColor.Card)) {
        HorizontalDivider(color = DlColor.Divider, thickness = 0.5.dp)
        Column(Modifier.padding(horizontal = DlDimen.PagePadding, vertical = 10.dp)) {
            Text(reason, style = DlType.Caption, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(7.dp))
            DlButton(label, onClick, Modifier.fillMaxWidth(), style = style, enabled = enabled, height = 50.dp)
        }
    }
}

@Composable
private fun OtaAdvancedSheet(
    onClearResume: () -> Unit,
    onDismiss: () -> Unit,
    isSpp: Boolean,
    mode: BesMode,
    earsIndex: Int,
    pacingIndex: Int,
    onEarsChange: (Int) -> Unit,
    onPacingChange: (Int) -> Unit,
    uuid: String,
    uuidEnabled: Boolean,
    onUuidChange: (String) -> Unit,
    onResetUuid: () -> Unit,
    connected: Boolean,
) {
    DlSheet(onDismiss = onDismiss, title = "升级设置") {
        DlRow("清除断点续传记录", subtitle = "下次从头升级，不删除固件", onClick = onClearResume)
        Text("升级对象", style = DlType.Meta.copy(fontWeight = FontWeight.Medium))
        Spacer(Modifier.height(7.dp))
        DlSegmented(
            BesEarMode.entries.map { it.label },
            earsIndex,
            onEarsChange,
            Modifier.fillMaxWidth(),
            height = 44.dp,
            monospace = false,
        )
        Spacer(Modifier.height(6.dp))
        Text("需要固件支持 0x7B；不支持时请用固件默认。", style = DlType.Caption)
        Spacer(Modifier.height(16.dp))
        Text("传输节奏", style = DlType.Meta.copy(fontWeight = FontWeight.Medium))
        Spacer(Modifier.height(7.dp))
        DlSegmented(
            listOf("稳定", "快速", "极速"),
            pacingIndex,
            onPacingChange,
            Modifier.fillMaxWidth(),
            height = 44.dp,
            monospace = false,
        )
        Spacer(Modifier.height(6.dp))
        Text("原生SPP至少15ms、TOTA SPP至少20ms、BLE写完成后至少10ms；CRC前等待50ms。失败自动降速，连续校验通过后小幅恢复，设备流控优先。", style = DlType.Caption)
        if (isSpp) {
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("RFCOMM 服务 UUID", style = DlType.Meta.copy(fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f))
                if (uuidEnabled) {
                    TextButton(onClick = onResetUuid, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
                        Text("恢复默认", style = DlType.Caption.copy(color = DlColor.Accent))
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            DlTextField(
                uuid,
                onUuidChange,
                enabled = uuidEnabled,
                monospace = true,
                singleLine = false,
                isError = !Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}").matches(uuid),
                supportingText = if (!Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}").matches(uuid)) "请输入完整的 128 位 UUID" else null,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                when {
                    connected -> "断开后可修改。"
                    isSpp && mode == BesMode.TOTA_V2 -> "TOTA 2.0 固定使用标准串口 0x1101，该服务与产测共用首帧仲裁。"
                    isSpp -> "BES 2.0 默认 6666…；不要改成 0x1101，那是产测与 TOTA 共用的信道。"
                    else -> "默认值适用多数固件；仅自定义服务时修改。"
                },
                style = DlType.Caption,
            )
        }
        Spacer(Modifier.height(18.dp))
        DlButton("完成", onDismiss, Modifier.fillMaxWidth())
    }
}

@Composable
private fun OtaBinSheet(files: List<File>, directory: String, onDismiss: () -> Unit, onPick: (File) -> Unit) {
    DlSheet(onDismiss = onDismiss, title = "应用目录固件") {
        if (files.isEmpty()) {
            Text("bin 目录暂无固件。放入 .bin 后重新打开。", style = DlType.BodySecondary)
        } else {
            files.forEach { file ->
                DlSheetAction(
                    FirmwareGlyph,
                    file.name,
                    subtitle = "${formatBytes(file.length().toInt())} · 点击载入",
                    onClick = { onPick(file) },
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text("目录", style = DlType.Caption)
        Text(directory, style = DlType.MonoMicro)
        Spacer(Modifier.height(14.dp))
        DlButton("关闭", onDismiss, Modifier.fillMaxWidth())
    }
}

@Composable
private fun OtaHelpSheet(onDismiss: () -> Unit) {
    DlSheet(onDismiss = onDismiss, title = "BES OTA 说明") {
        OtaHelpItem("通道与协议", "SPP / BLE 是通道；协议按通道显示为 2.0 或 TOTA 2.0。")
        OtaHelpItem("设备连接", "选择设备后自动连接对应 OTA 服务；App 不识别型号。")
        OtaHelpItem("升级过程", "请保持前台。中断后重新连接原设备、选择相同固件和协议，由设备决定是否续传。")
        OtaHelpItem("结果边界", "设备确认应用后，请重启并重新连接核对版本。")
        Spacer(Modifier.height(16.dp))
        DlButton("知道了", onDismiss, Modifier.fillMaxWidth())
    }
}

@Composable
private fun OtaHelpItem(title: String, body: String) {
    Column(Modifier.padding(bottom = 12.dp)) {
        Text(title, style = DlType.Body.copy(fontWeight = FontWeight.Medium))
        Spacer(Modifier.height(3.dp))
        Text(body, style = DlType.BodySecondary)
    }
}

private fun formatSpeed(kibPerSecond: Double): String = when {
    kibPerSecond <= 0.0 -> "计算中"
    kibPerSecond >= 1024.0 -> String.format(Locale.US, "%.2f MiB/s", kibPerSecond / 1024.0)
    else -> String.format(Locale.US, "%.1f KiB/s", kibPerSecond)
}

private fun formatDuration(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    else String.format(Locale.US, "%02d:%02d", minutes, seconds)
}

private fun formatBytes(bytes: Int): String = when {
    bytes >= 1024 * 1024 -> String.format(Locale.US, "%.2f MiB", bytes / 1024f / 1024f)
    bytes >= 1024 -> String.format(Locale.US, "%.1f KiB", bytes / 1024f)
    else -> "$bytes B"
}
