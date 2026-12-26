@file:Suppress("DEPRECATION")
@file:android.annotation.SuppressLint("MissingPermission")

package com.dulink.core.bluetooth

import android.Manifest
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.*
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.SystemClock
import com.dulink.core.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

/** 唯一平台对象所有者。所有公开动作由应用级仓库调用；不自动重连。 */
class BluetoothBackend(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val adapter get() = context.getSystemService(BluetoothManager::class.java)?.adapter
    private val mutableEnvironment = MutableStateFlow(BluetoothEnvironment())
    val environment = mutableEnvironment.asStateFlow()
    private val mutableSnapshot = MutableStateFlow(ConnectionSnapshot())
    val snapshot = mutableSnapshot.asStateFlow()
    private val systemConnections = SystemConnectionMonitor(context, scope) { endpoints ->
        mutableSnapshot.update { it.withSystemConnections(endpoints) }
    }
    private val mutableDiscovery = MutableStateFlow(DiscoveryState())
    val discovery = mutableDiscovery.asStateFlow()
    private val mutableGatt = MutableStateFlow(GattState())
    val gattState = mutableGatt.asStateFlow()
    private val window = EventWindow()
    private val mutableLogs = MutableStateFlow(LogWindow())
    val logs = mutableLogs.asStateFlow()
    private val eventListeners = mutableSetOf<(DebugEvent) -> Unit>()
    private val sequence = AtomicLong()
    private var generation = 0L
    private var scanCallback: ScanCallback? = null
    private var scanner: BluetoothLeScanner? = null
    private var scanTimeout: Job? = null
    private val scanLease = ScanLease()
    // 与 Android 平台的 5 次/30 秒配额对齐；经典搜索另计一套，避免两个入口互相吃额度。
    private val bleQuota = ScanQuota()
    private val classicQuota = ScanQuota()
    private var classicReceiver: BroadcastReceiver? = null
    private var pairingTimeout: Job? = null
    private val pendingUnpair = java.util.concurrent.ConcurrentHashMap<String, CompletableDeferred<Boolean>>()
    @Volatile private var ble: BleSession? = null
    @Volatile private var spp: SppSession? = null

    private class BleSession(val id: Long, val endpoint: TransportEndpoint) {
        var gatt: BluetoothGatt? = null
        lateinit var queue: GattOperationQueue
        val connected = CompletableDeferred<Unit>()
        var job: Job? = null
        val subscriptions = mutableMapOf<GattPath, String>()
    }
    private class SppSession(val id: Long, val endpoint: TransportEndpoint, val serviceUuid: UUID, val insecure: Boolean) {
        @Volatile var socket: BluetoothSocket? = null
        var job: Job? = null
        val writes = kotlinx.coroutines.sync.Mutex()
    }

    init {
        val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED).apply {
            addAction(LocationManager.MODE_CHANGED_ACTION)
            addAction(BluetoothDevice.ACTION_NAME_CHANGED)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
            if (Build.VERSION.SDK_INT >= 29) addAction(BluetoothHearingAid.ACTION_CONNECTION_STATE_CHANGED)
            if (Build.VERSION.SDK_INT >= 33) addAction(BluetoothLeAudio.ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED)
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == BluetoothDevice.ACTION_ACL_CONNECTED || intent?.action == BluetoothDevice.ACTION_ACL_DISCONNECTED) {
                    val device = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) else intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
                    if (device != null) systemConnections.onAcl(device, intent.action == BluetoothDevice.ACTION_ACL_CONNECTED,
                        if (Build.VERSION.SDK_INT >= 33) intent.getIntExtra(BluetoothDevice.EXTRA_TRANSPORT, BluetoothDevice.TRANSPORT_AUTO) else BluetoothDevice.TRANSPORT_AUTO)
                    return
                }
                if (intent?.action in listOf(BluetoothDevice.ACTION_NAME_CHANGED, BluetoothDevice.ACTION_BOND_STATE_CHANGED)) {
                    val device = if (Build.VERSION.SDK_INT >= 33) intent?.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) else intent?.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
                    if (device != null) runCatching {
                        val name = device.name
                        mutableSnapshot.update { state -> state.copy(
                            pairedEndpoint = state.pairedEndpoint?.let { if (it.address == device.address) {
                                if (device.bondState == BluetoothDevice.BOND_BONDED) it.copy(displayName = name) else null
                            } else it },
                            selectedEndpoint = state.selectedEndpoint?.let { if (it.address == device.address) {
                                if (intent?.action == BluetoothDevice.ACTION_BOND_STATE_CHANGED && device.bondState == BluetoothDevice.BOND_NONE) null else it.copy(displayName = name)
                            } else it },
                        ) }
                        systemConnections.refresh()
                        mutableDiscovery.update { state -> state.copy(
                            // 正在配对中的设备即使类型暂时未知也保留在附近列表（界面显示「配对中」），配对完成后再归入已配对分组。
                            classicNearby = state.classicNearby.filter { it.endpoint.address != device.address || supportsClassicDiscovery(device.type) || state.pairingAddress == device.address }.map { if (it.endpoint.address == device.address) it.copy(endpoint = it.endpoint.copy(displayName = name ?: it.endpoint.displayName), bonded = device.bondState == BluetoothDevice.BOND_BONDED) else it },
                            classic = adapter?.bondedDevices.orEmpty().filter { supportsClassicDiscovery(it.type) }.map { TransportEndpoint(TransportType.CLASSIC_SPP, it.address, it.name) }.byPairedAddress(),
                            blePaired = adapter?.bondedDevices.orEmpty().filter { it.type == BluetoothDevice.DEVICE_TYPE_LE || it.type == BluetoothDevice.DEVICE_TYPE_DUAL }.map { TransportEndpoint(TransportType.BLE, it.address, it.name) }.byPairedAddress(),
                        ) }
                        if (mutableDiscovery.value.pairingAddress == device.address && device.bondState != BluetoothDevice.BOND_BONDING) {
                            pairingTimeout?.cancel()
                            mutableDiscovery.update { it.copy(pairingAddress = null, message = if (device.bondState == BluetoothDevice.BOND_BONDED) "配对成功" else "配对未完成，可重试") }
                            if (device.bondState == BluetoothDevice.BOND_BONDED) mutableSnapshot.update { it.copy(pairedEndpoint = TransportEndpoint(TransportType.CLASSIC_SPP, device.address, name)) }
                        }
                        if (intent?.action == BluetoothDevice.ACTION_BOND_STATE_CHANGED && device.bondState == BluetoothDevice.BOND_NONE) {
                            pendingUnpair.remove(device.address)?.complete(true)
                        }
                    }
                } else refreshEnvironment()
            }
        }
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        else context.registerReceiver(receiver, filter)
        refreshEnvironment()
        scope.launch { while (isActive) { delay(100); mutableLogs.value = window.snapshot() } }
    }

    private fun granted(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    fun refreshEnvironment() {
        val connect = Build.VERSION.SDK_INT < 31 || granted(Manifest.permission.BLUETOOTH_CONNECT)
        val scan = if (Build.VERSION.SDK_INT >= 31) granted(Manifest.permission.BLUETOOTH_SCAN) else granted(Manifest.permission.ACCESS_FINE_LOCATION)
        val enabled = runCatching { adapter?.isEnabled == true }.getOrDefault(false)
        val location = if (Build.VERSION.SDK_INT >= 31) true else context.getSystemService(LocationManager::class.java).let {
            it.isProviderEnabled(LocationManager.GPS_PROVIDER) || it.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }
        mutableEnvironment.value = BluetoothEnvironment(adapter != null, enabled, scan, connect, location)
        if (connect && enabled) runCatching {
            val bonded = adapter?.bondedDevices.orEmpty()
            mutableDiscovery.update { state -> state.copy(
                classic = bonded.filter { supportsClassicDiscovery(it.type) }.map { TransportEndpoint(TransportType.CLASSIC_SPP, it.address, it.name) }.byPairedAddress(),
                blePaired = bonded.filter { it.type == BluetoothDevice.DEVICE_TYPE_LE || it.type == BluetoothDevice.DEVICE_TYPE_DUAL }.map { TransportEndpoint(TransportType.BLE, it.address, it.name) }.byPairedAddress(),
            ) }
        }
        systemConnections.refresh(connect && enabled)
        if (!connect || !enabled) {
            stopScan(); disconnectAll(); pairingTimeout?.cancel()
            // 平台在蓝牙关闭时会清空扫描注册账本；本地计数必须同步，否则重开蓝牙后仍被误拦。
            bleQuota.reset(); classicQuota.reset()
            mutableDiscovery.update { it.copy(pairingAddress = null, classic = emptyList(), blePaired = emptyList()) }
            mutableSnapshot.update { it.copy(pairedEndpoint = null) }
        }
        else if (!scan || !location) stopScan()
    }

    /** 返回 null 表示已提交给平台；否则是未启动的原因，界面据此提示并倒计时。 */
    fun startScan(reset: Boolean = true): String? {
        refreshEnvironment()
        val env = environment.value
        if (!env.supported || !env.enabled || !env.scanPermission || !env.connectPermission || !env.locationEnabled) {
            mutableDiscovery.update { it.copy(message = "请先授予权限、开启蓝牙；旧版 Android 还需开启位置服务") }
            return "权限或蓝牙状态不满足，无法开始扫描"
        }
        stopScan()
        val now = SystemClock.elapsedRealtime()
        val wait = bleQuota.retryAfterSeconds(now)
        if (wait > 0) {
            val message = "扫描过于频繁，请 $wait 秒后再试"
            mutableDiscovery.update { it.copy(scanning = false, scanError = message, scanRetryAfter = wait) }
            return message
        }
        val currentScanner = adapter?.bluetoothLeScanner
        if (currentScanner == null) {
            val message = "当前系统未提供 BLE 扫描器"
            mutableDiscovery.update { it.copy(scanning = false, scanError = message) }
            return message
        }
        val lease = scanLease.start() ?: return "扫描已由新的请求接管"
        // 只有真正提交给平台的请求才记账，被本地拦下的请求不消耗配额。
        bleQuota.record(now)
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) { val self = this; scope.launch {
                if (scanCallback !== self || !scanLease.accepts(lease)) return@launch
                val raw = result.scanRecord?.bytes?.copyOf() ?: byteArrayOf()
                val endpoint = TransportEndpoint(TransportType.BLE, result.device.address, result.scanRecord?.deviceName)
                val device = ScanDevice(endpoint, result.rssi, raw, parseAdvertisement(raw))
                mutableDiscovery.update { state ->
                    val index = state.devices.indexOfFirst { it.endpoint.address == endpoint.address }
                    val devices = if (index >= 0) state.devices.toMutableList().also { it[index] = device }
                    else (state.devices + device).takeLast(1000)
                    state.copy(devices = devices, scanError = null)
                }
            } }
            override fun onScanFailed(errorCode: Int) { val self = this; scope.launch {
                val failedAt = SystemClock.elapsedRealtime()
                // 配额封禁必须记账：即使这次回调已过期，下一轮也不能立刻再撞墙。
                if (errorCode == ScanCallback.SCAN_FAILED_APPLICATION_REGISTRATION_FAILED || errorCode == 7) bleQuota.block(failedAt)
                if (scanCallback !== self) return@launch
                stopScan()
                val message = if (errorCode == ScanCallback.SCAN_FAILED_APPLICATION_REGISTRATION_FAILED || errorCode == 7) {
                    "扫描过于频繁，请 ${bleQuota.retryAfterSeconds(failedAt)} 秒后再试"
                } else "BLE 扫描失败，平台状态码 $errorCode"
                mutableDiscovery.update { it.copy(scanning = false, message = null, scanError = message, scanRetryAfter = bleQuota.retryAfterSeconds(failedAt)) }
            } }
        }
        scanCallback = callback; scanner = currentScanner
        mutableDiscovery.update { it.copy(scanning = true, devices = if (reset) emptyList() else it.devices.map { device -> device.copy(seenThisRound = false) }, message = "扫描中，30 秒后自动停止", scanError = null, scanRetryAfter = 0) }
        runCatching { currentScanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback) }
            .onFailure {
                stopScan()
                mutableDiscovery.update { state -> state.copy(message = null, scanError = "扫描失败：${it.message}") }
            }
        if (scanLease.accepts(lease)) scanTimeout = scope.launch { delay(30_000); if (scanLease.accepts(lease)) { stopScan(); mutableDiscovery.update { it.copy(message = "扫描已结束，可重新扫描") } } }
        return null
    }

    fun stopScan() {
        val receiver = classicReceiver; classicReceiver = null
        if (receiver != null) {
            runCatching { adapter?.cancelDiscovery() }
            runCatching { context.unregisterReceiver(receiver) }
        }
        val callback = scanCallback; scanCallback = null
        scanLease.stop()
        scanTimeout?.cancel(); scanTimeout = null
        if (callback != null) runCatching { scanner?.stopScan(callback) }
        scanner = null
        mutableDiscovery.update { it.copy(scanning = false, classicScanning = false, scanRetryAfter = 0) }
    }

    fun loadClassic() {
        stopScan(); refreshEnvironment()
        runCatching {
            check(environment.value.connectPermission && environment.value.enabled) { "请先授予连接权限并开启蓝牙" }
            adapter?.bondedDevices.orEmpty().filter { supportsClassicDiscovery(it.type) }.map {
                TransportEndpoint(TransportType.CLASSIC_SPP, it.address, it.name)
            }.byPairedAddress()
        }.onSuccess { devices -> mutableDiscovery.update { it.copy(classic = devices, message = if (devices.isEmpty()) "暂无已配对经典设备，请前往系统蓝牙设置配对" else "配对不等于 SPP Ready，请确认目标支持 RFCOMM 服务") } }
            .onFailure { error -> mutableDiscovery.update { it.copy(message = error.message) } }
    }

    /** 返回 null 表示已提交给系统；否则是未启动的原因。 */
    fun discoverClassic(reset: Boolean = true): String? {
        loadClassic()
        val env = environment.value
        if (!env.supported || !env.enabled || !env.scanPermission || !env.connectPermission || !env.locationEnabled) {
            mutableDiscovery.update { it.copy(message = "请先授予扫描和连接权限并开启蓝牙；旧系统需开启位置服务") }
            return "权限或蓝牙状态不满足，无法开始搜索"
        }
        val now = SystemClock.elapsedRealtime()
        val wait = classicQuota.retryAfterSeconds(now)
        if (wait > 0) {
            val message = "扫描过于频繁，请 $wait 秒后再试"
            mutableDiscovery.update { it.copy(classicScanning = false, scanError = message, scanRetryAfter = wait) }
            return message
        }
        val lease = scanLease.start() ?: return "搜索已由新的请求接管"
        classicQuota.record(now)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (classicReceiver !== this || !scanLease.accepts(lease)) return
                if (intent?.action == BluetoothAdapter.ACTION_DISCOVERY_FINISHED) {
                    stopScan()
                    mutableDiscovery.update { it.copy(message = "经典蓝牙搜索结束；未找到时请让外设进入配对/可发现模式") }
                    return
                }
                if (intent?.action != BluetoothDevice.ACTION_FOUND) return
                val device = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    else intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
                if (device == null) return
                runCatching {
                    if (!supportsClassicDiscovery(device.type)) {
                        mutableDiscovery.update { state -> state.copy(classicNearby = state.classicNearby.filterNot { it.endpoint.address == device.address }) }
                        return
                    }
                    val endpoint = TransportEndpoint(TransportType.CLASSIC_SPP, device.address, intent.getStringExtra(BluetoothDevice.EXTRA_NAME) ?: device.name)
                    val rssi = if (intent.hasExtra(BluetoothDevice.EXTRA_RSSI)) intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE).toInt().takeUnless { it == Short.MIN_VALUE.toInt() } else null
                    val found = ClassicDiscoveryDevice(endpoint, rssi, device.bondState == BluetoothDevice.BOND_BONDED)
                    mutableDiscovery.update { it.copy(classicNearby = it.classicNearby.withDiscovered(found)) }
                }.onFailure { error -> stopScan(); mutableDiscovery.update { it.copy(message = null, scanError = "经典搜索失败：${error.message}") } }
            }
        }
        classicReceiver = receiver
        mutableDiscovery.update { it.copy(classicNearby = if (reset) emptyList() else it.classicNearby.map { device -> device.copy(seenThisRound = false) }, classicScanning = true, message = "正在搜索附近经典设备", scanError = null, scanRetryAfter = 0) }
        try {
            val filter = IntentFilter(BluetoothDevice.ACTION_FOUND).apply { addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED) }
            if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            else context.registerReceiver(receiver, filter)
            check(adapter?.startDiscovery() == true) { "系统拒绝启动搜索，请稍后重试" }
            scanTimeout = scope.launch {
                delay(20_000)
                if (scanLease.accepts(lease)) {
                    stopScan()
                    mutableDiscovery.update { it.copy(message = "经典搜索已结束；请确认外设处于配对/可发现模式") }
                }
            }
        } catch (error: Exception) {
            stopScan()
            val message = "经典搜索失败：${error.message}"
            mutableDiscovery.update { it.copy(message = null, scanError = message) }
            return message
        }
        return null
    }

    fun pair(endpoint: TransportEndpoint) {
        stopScan()
        if (discovery.value.pairingAddress != null) return
        runCatching {
            val device = adapter!!.getRemoteDevice(endpoint.address)
            if (device.bondState == BluetoothDevice.BOND_BONDED) {
                mutableDiscovery.update { it.copy(message = "配对成功") }
                mutableSnapshot.update { it.copy(pairedEndpoint = endpoint,
                    systemHomeAddress = if (it.systemConnectedEndpoints.any { connected -> connected.address == endpoint.address }) endpoint.address else it.systemHomeAddress) }
                return
            }
            mutableDiscovery.update { it.copy(pairingAddress = endpoint.address, message = "请完成系统配对确认") }
            check(device.createBond()) { "系统未启动配对，请重试或前往系统蓝牙设置" }
            pairingTimeout = scope.launch {
                delay(60_000)
                mutableDiscovery.update { it.copy(pairingAddress = null, message = "配对等待超时；请检查系统配对提示后重试") }
            }
        }.onFailure { error -> mutableDiscovery.update { it.copy(pairingAddress = null, message = "配对失败：${error.message}") } }
    }

    fun select(endpoint: TransportEndpoint) {
        stopScan()
        val current = if (endpoint.type == TransportType.BLE) ble?.endpoint else spp?.endpoint
        if (current != null && current != endpoint) disconnect(endpoint.type)
        mutableSnapshot.update {
            val preferred = if (it.systemConnectedEndpoints.any { device -> device.address == endpoint.address }) endpoint.address else it.systemHomeAddress
            if (endpoint.type == TransportType.BLE) it.copy(selectedEndpoint = endpoint, bleEndpoint = endpoint, systemHomeAddress = preferred)
            else it.copy(selectedEndpoint = endpoint, sppEndpoint = endpoint, systemHomeAddress = preferred)
        }
    }
    fun selectSystemHome(address: String) {
        mutableSnapshot.update { state ->
            if (state.systemConnectedEndpoints.any { it.address == address }) state.copy(systemHomeAddress = address) else state
        }
    }
    fun connect(endpoint: TransportEndpoint, serviceUuid: String = "00001101-0000-1000-8000-00805f9b34fb", insecure: Boolean = false) {
        stopScan(); refreshEnvironment()
        if (!environment.value.enabled || !environment.value.connectPermission) { setLink(endpoint.type, LinkState.Failed("蓝牙关闭或连接权限不足")); return }
        select(endpoint)
        if (endpoint.type == TransportType.BLE) connectBle(endpoint) else connectSpp(endpoint, serviceUuid, insecure)
    }

    private fun setLink(type: TransportType, state: LinkState) {
        mutableSnapshot.update {
            val previous = if (type == TransportType.BLE) it.ble else it.spp
            check(previous.canTransitionTo(state)) { "非法连接状态迁移：$previous -> $state" }
            if (type == TransportType.BLE) it.copy(ble = state) else it.copy(spp = state)
        }
    }
    @Synchronized private fun event(id: Long, endpoint: TransportEndpoint, kind: String, bytes: ByteArray? = null, message: String = "", path: GattPath? = null) {
        val event = DebugEvent(sequence.incrementAndGet(), id, endpoint.type, endpoint.address, kind, bytes?.copyOf(), message, SystemClock.elapsedRealtime(), System.currentTimeMillis(), path)
        window.add(event)
        synchronized(eventListeners) { eventListeners.toList() }.forEach { it(event) }
    }
    fun eventBoundary(): Long = sequence.get()
    fun observeEvents(listener: (DebugEvent) -> Unit): () -> Unit {
        synchronized(eventListeners) { eventListeners.add(listener) }
        return { synchronized(eventListeners) { eventListeners.remove(listener) }; Unit }
    }
    fun clearLogs() { window.clear(); mutableLogs.value = window.snapshot() }

    private fun connectBle(endpoint: TransportEndpoint) {
        if (ble?.endpoint == endpoint) return
        disconnect(TransportType.BLE)
        val session = BleSession(++generation, endpoint)
        session.queue = GattOperationQueue { reason -> scope.launch { failBle(session, reason) } }
        ble = session
        setLink(TransportType.BLE, LinkState.Connecting(endpoint))
        session.job = scope.launch {
            try {
                session.gatt = adapter!!.getRemoteDevice(endpoint.address).connectGatt(context, false, callbacks(session), BluetoothDevice.TRANSPORT_LE)
                checkNotNull(session.gatt) { "平台未创建 GATT" }
                try {
                    withTimeout(20_000) { session.connected.await() }
                } catch (_: TimeoutCancellationException) {
                    error("20 秒内未建立 BLE 连接，请确认目标允许连接、未被其他设备占用，并刷新扫描后重试")
                }
                if (ble !== session) return@launch
                setLink(TransportType.BLE, LinkState.Discovering("发现 GATT 服务"))
                session.queue.execute("discover") { session.gatt!!.discoverServices() }
                if (ble !== session) return@launch
                publishGatt(session)
                setLink(TransportType.BLE, LinkState.Ready(endpoint, session.id))
                event(session.id, endpoint, "READY", message = "GATT 连接及服务发现完成")
            } catch (e: Exception) { if (ble === session) failBle(session, "连接/服务发现：${e.message}") }
        }
    }

    private fun path(c: BluetoothGattCharacteristic, descriptor: BluetoothGattDescriptor? = null): GattPath = GattPath(c.service.uuid, c.service.instanceId, c.uuid, c.instanceId, descriptor?.uuid, if (descriptor == null) -1 else c.descriptors.indexOf(descriptor))
    private fun key(kind: String, path: GattPath) = "$kind:$path"
    private fun callbacks(session: BleSession) = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) { scope.launch {
            if (ble !== session) { gatt.close(); return@launch }
            if (status != BluetoothGatt.GATT_SUCCESS || newState == BluetoothProfile.STATE_DISCONNECTED) failBle(session, "GATT 连接变化：state=$newState，平台状态码 $status")
            else if (newState == BluetoothProfile.STATE_CONNECTED) session.connected.complete(Unit)
        } }
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) { if (ble === session) session.queue.complete("discover", status) }
        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) { scope.launch {
            if (ble !== session) return@launch
            if (status == 0) mutableGatt.update { it.copy(mtu = mtu) }
            session.queue.complete("mtu", status)
        } }
        private fun read(c: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            val p = path(c); val copy = value.copyOf()
            if (ble === session) { event(session.id, session.endpoint, "READ", copy, "平台状态码 $status", p); session.queue.complete(key("read", p), status, copy) }
        }
        override fun onCharacteristicRead(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) { if (Build.VERSION.SDK_INT < 33) read(characteristic, characteristic.value ?: byteArrayOf(), status) }
        override fun onCharacteristicRead(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray, status: Int) { read(characteristic, value, status) }
        override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) { if (ble === session) session.queue.complete(key("write", path(characteristic)), status) }
        private fun changed(c: BluetoothGattCharacteristic, value: ByteArray) {
            val copy = value.copyOf(); val p = path(c)
            scope.launch { if (ble === session) {
                val kind = session.subscriptions[p] ?: "UNSUBSCRIBED_CALLBACK"
                event(session.id, session.endpoint, kind, copy, if (kind == "UNSUBSCRIBED_CALLBACK") "未订阅/取消后的在途回调" else "", p)
            } }
        }
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) { if (Build.VERSION.SDK_INT < 33) changed(characteristic, characteristic.value ?: byteArrayOf()) }
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) { changed(characteristic, value) }
        private fun descriptorRead(d: BluetoothGattDescriptor, value: ByteArray, status: Int) {
            val p = path(d.characteristic, d)
            if (ble === session) { event(session.id, session.endpoint, "DESCRIPTOR_READ", value, "平台状态码 $status", p); session.queue.complete(key("descriptorRead", p), status, value) }
        }
        override fun onDescriptorRead(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) { if (Build.VERSION.SDK_INT < 33) descriptorRead(descriptor, descriptor.value ?: byteArrayOf(), status) }
        override fun onDescriptorRead(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int, value: ByteArray) { descriptorRead(descriptor, value.copyOf(), status) }
        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) { if (ble === session) session.queue.complete(key("descriptorWrite", path(descriptor.characteristic, descriptor)), status) }
    }

    private fun publishGatt(session: BleSession) {
        mutableGatt.value = GattState(session.gatt!!.services.map { service -> GattServiceInfo(service.uuid, service.instanceId, service.characteristics.map { c -> GattAttribute(path(c), c.properties, c.descriptors.map { path(c, it) }) }) }, mutableGatt.value.mtu, session.subscriptions.toMap())
    }
    private fun characteristic(session: BleSession, p: GattPath): BluetoothGattCharacteristic = session.gatt!!.services.first { it.uuid == p.service && it.instanceId == p.serviceInstance }.characteristics.first { it.uuid == p.characteristic && it.instanceId == p.instance }

    suspend fun gattOperation(p: GattPath?, operation: String, bytes: ByteArray = byteArrayOf()) {
        val session = checkNotNull(ble) { "BLE 未连接" }
        check(snapshot.value.ble is LinkState.Ready) { "BLE 尚未 Ready" }
        val gatt = session.gatt!!
        try {
            if (operation == "mtu") {
                session.queue.execute("mtu") { gatt.requestMtu(247) }
            } else {
                val target = checkNotNull(p)
                val c = characteristic(session, target)
                when (operation) {
                    "read" -> { check(c.properties and BluetoothGattCharacteristic.PROPERTY_READ != 0) { "不支持读取" }; session.queue.execute(key("read", target)) { gatt.readCharacteristic(c) } }
                    "write", "writeNoResponse" -> {
                        val noResponse = operation == "writeNoResponse"
                        val property = if (noResponse) BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE else BluetoothGattCharacteristic.PROPERTY_WRITE
                        check(c.properties and property != 0) { "不支持所选写入类型" }
                        require(bytes.size <= minOf(512, gattState.value.mtu - 3)) { "载荷 ${bytes.size} 字节超过当前上限 ${minOf(512, gattState.value.mtu - 3)}；未定义厂商分包" }
                        val type = if (noResponse) BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                        session.queue.execute(key("write", target)) {
                            if (Build.VERSION.SDK_INT >= 33) gatt.writeCharacteristic(c, bytes, type) == BluetoothStatusCodes.SUCCESS
                            else { c.writeType = type; c.value = bytes; gatt.writeCharacteristic(c) }
                        }
                        event(session.id, session.endpoint, "TX", bytes, "手动 $operation 写入 API 完成，不代表设备业务执行成功", target)
                    }
                    "notify", "indicate", "unsubscribe" -> {
                        val enabled = operation != "unsubscribe"
                        val property = if (operation == "indicate") BluetoothGattCharacteristic.PROPERTY_INDICATE else BluetoothGattCharacteristic.PROPERTY_NOTIFY
                        if (enabled) check(c.properties and property != 0) { "不支持所选订阅类型" }
                        val descriptor = checkNotNull(c.getDescriptor(UUID.fromString("00002902-0000-1000-8000-00805f9b34fb"))) { "缺少 CCCD" }
                        val old = session.subscriptions[target]
                        if (!enabled) session.subscriptions.remove(target)
                        check(gatt.setCharacteristicNotification(c, enabled)) { "本地通知开关设置失败" }
                        val value = if (!enabled) BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE else if (operation == "indicate") BluetoothGattDescriptor.ENABLE_INDICATION_VALUE else BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                        try {
                            writeDescriptor(session, descriptor, value)
                            if (enabled) session.subscriptions[target] = if (operation == "indicate") "INDICATION" else "NOTIFICATION"
                        } catch (e: Exception) {
                            gatt.setCharacteristicNotification(c, old != null)
                            if (old != null) session.subscriptions[target] = old
                            throw e
                        } finally { if (ble === session) publishGatt(session) }
                    }
                    "descriptorRead", "descriptorWrite" -> {
                        val descriptor = c.descriptors[target.descriptorIndex].also { check(it.uuid == target.descriptor) }
                        if (operation == "descriptorRead") session.queue.execute(key(operation, target)) { gatt.readDescriptor(descriptor) }
                        else {
                            check(descriptor.uuid != UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")) { "CCCD 请使用订阅操作，保持本地开关一致" }
                            require(bytes.size <= minOf(512, gattState.value.mtu - 3)) { "描述符载荷超过当前 MTU 上限" }
                            writeDescriptor(session, descriptor, bytes)
                            event(session.id, session.endpoint, "DESCRIPTOR_TX", bytes, "描述符写入完成", target)
                        }
                    }
                    else -> error("未知 GATT 操作")
                }
            }
            event(session.id, session.endpoint, "OPERATION", message = "$operation 完成", path = p)
        } catch (e: Exception) {
            event(session.id, session.endpoint, "ERROR", message = "$operation：${e.message}", path = p)
            throw e
        }
    }

    private suspend fun writeDescriptor(session: BleSession, d: BluetoothGattDescriptor, bytes: ByteArray) {
        session.queue.execute(key("descriptorWrite", path(d.characteristic, d))) {
            if (Build.VERSION.SDK_INT >= 33) session.gatt!!.writeDescriptor(d, bytes) == BluetoothStatusCodes.SUCCESS
            else { d.value = bytes; session.gatt!!.writeDescriptor(d) }
        }
    }

    private fun failBle(session: BleSession, message: String) {
        if (ble !== session) return
        event(session.id, session.endpoint, "ERROR", message = message)
        disconnect(TransportType.BLE)
        setLink(TransportType.BLE, LinkState.Failed(message))
    }

    private fun connectSpp(endpoint: TransportEndpoint, serviceUuid: String, insecure: Boolean) {
        val uuid = runCatching { UUID.fromString(serviceUuid) }.getOrElse { disconnect(TransportType.CLASSIC_SPP); setLink(TransportType.CLASSIC_SPP, LinkState.Failed("服务 UUID 格式错误")); return }
        // 同参数重复“连接”按重建处理：0x1101 这类与产测共用 server 的信道会把首帧仲裁留在当前会话上，
        // 静默复用会让用户以为已重连。建链过程中仍去重，避免并发建链。
        val existing = spp
        val same = existing != null && existing.endpoint == endpoint && existing.serviceUuid == uuid && existing.insecure == insecure
        if (same && snapshot.value.spp is LinkState.Connecting) return
        if (same) event(existing!!.id, endpoint, "RECONNECT", message = "同参数重复连接，重建 RFCOMM 会话以重置对端首帧仲裁")
        disconnect(TransportType.CLASSIC_SPP)
        val session = SppSession(++generation, endpoint, uuid, insecure); spp = session
        setLink(TransportType.CLASSIC_SPP, LinkState.Connecting(endpoint))
        session.job = scope.launch {
            val timeout = scope.launch { delay(20_000); failSpp(session, "RFCOMM 连接超时（20 秒）") }
            try {
                val socket = withContext(Dispatchers.IO) {
                    val device = adapter!!.getRemoteDevice(endpoint.address)
                    (if (insecure) device.createInsecureRfcommSocketToServiceRecord(uuid) else device.createRfcommSocketToServiceRecord(uuid)).also {
                        session.socket = it
                        if (spp !== session) it.close()
                    }
                }
                if (spp !== session) { withContext(Dispatchers.IO) { socket.close() }; return@launch }
                withContext(Dispatchers.IO) { socket.connect() }
                timeout.cancel()
                if (spp !== session) return@launch
                setLink(TransportType.CLASSIC_SPP, LinkState.Ready(endpoint, session.id, uuid.toString(), insecure))
                event(session.id, endpoint, "READY", message = "RFCOMM socket 建立；服务 $uuid；insecure=$insecure")
                withContext(Dispatchers.IO) {
                    readStreamBlocks(socket.inputStream, { isActive && spp === session }) { bytes ->
                        event(session.id, endpoint, "RX_BLOCK", bytes, "SPP 接收块，不代表协议帧")
                    }
                }
            } catch (e: Exception) { if (spp === session) failSpp(session, "RFCOMM：${e.message}") }
            finally { timeout.cancel() }
        }
    }

    suspend fun sendSpp(bytes: ByteArray) {
        val session = checkNotNull(spp) { "SPP 未连接" }
        check(snapshot.value.spp is LinkState.Ready) { "SPP 尚未 Ready" }
        require(bytes.isNotEmpty() && bytes.size <= 65536) { "单次发送应为 1–65536 字节" }
        session.writes.lock()
        try {
            check(spp === session) { "SPP 会话已变化" }
            val timeout = scope.launch { delay(10_000); failSpp(session, "SPP 写入超时（10 秒）") }
            try {
                withContext(Dispatchers.IO) { session.socket!!.outputStream.write(bytes); if (!session.insecure) session.socket!!.outputStream.flush() }
                check(spp === session) { "SPP 写入期间已断开，结果不确定" }
                event(session.id, session.endpoint, "TX", bytes, "手动写入成功，不代表设备业务执行成功")
            } finally { timeout.cancel() }
        } catch (e: Exception) { failSpp(session, "SPP 写入：${e.message}"); throw e }
        finally { session.writes.unlock() }
    }

    private fun failSpp(session: SppSession, message: String) {
        if (spp !== session) return
        event(session.id, session.endpoint, "ERROR", message = message)
        disconnect(TransportType.CLASSIC_SPP)
        setLink(TransportType.CLASSIC_SPP, LinkState.Failed(message))
    }

    fun disconnect(type: TransportType) {
        setLink(type, LinkState.Disconnecting)
        if (type == TransportType.BLE) {
            val old = ble; ble = null
            old?.queue?.close("BLE 已断开")
            old?.connected?.cancel(); old?.job?.cancel()
            runCatching { old?.gatt?.disconnect() }; runCatching { old?.gatt?.close() }
            mutableGatt.value = GattState()
            if (old != null) event(old.id, old.endpoint, "DISCONNECTED", message = "DuLink BLE 通道关闭")
        } else {
            val old = spp; spp = null
            old?.job?.cancel()
            // close 在独立 IO 任务执行，解除 connect/read/write 的阻塞；不依赖被取消任务的 finally。
            scope.launch(Dispatchers.IO) { runCatching { old?.socket?.close() } }
            if (old != null) event(old.id, old.endpoint, "DISCONNECTED", message = "DuLink SPP 通道关闭")
        }
        setLink(type, LinkState.Disconnected)
    }
    /**
     * 真正解除系统蓝牙配对：与荣耀智慧空间同一路径，反射调用隐藏 API BluetoothDevice.removeBond()，
     * 再等待系统广播 BOND_NONE（最长 10 秒）。隐藏 API 被拦截、系统返回 false 或超时都返回 Failure，
     * 由界面回退到「打开系统蓝牙设置」。
     */
    suspend fun unpair(address: String): Result<Unit> = withContext(Dispatchers.Main.immediate) {
        refreshEnvironment()
        val env = environment.value
        if (!env.supported || !env.enabled || !env.connectPermission) {
            return@withContext Result.failure(IllegalStateException("蓝牙未开启或缺少附近设备权限"))
        }
        stopScan()
        disconnectDevice(address)
        val device = runCatching { adapter?.getRemoteDevice(address) }.getOrNull()
            ?: return@withContext Result.failure(IllegalStateException("无法获取该蓝牙设备"))
        when (device.bondState) {
            BluetoothDevice.BOND_NONE -> { refreshEnvironment(); return@withContext Result.success(Unit) }
            BluetoothDevice.BOND_BONDING -> return@withContext Result.failure(IllegalStateException("设备正在配对中，请稍后再试"))
        }
        val waiter = CompletableDeferred<Boolean>()
        pendingUnpair[device.address] = waiter
        try {
            if (!reflectRemoveBond(device)) return@withContext Result.failure(IllegalStateException("当前系统未允许应用直接取消配对"))
            val removed = withTimeoutOrNull(10_000) { waiter.await() } ?: false
            if (!removed) return@withContext Result.failure(IllegalStateException("系统未在 10 秒内完成取消配对"))
            refreshEnvironment()
            mutableDiscovery.update { it.copy(message = "已取消系统配对") }
            Result.success(Unit)
        } finally {
            pendingUnpair.remove(device.address)
        }
    }

    /** 返回 false 表示隐藏 API 不可用、被系统拒绝或返回 false。 */
    private fun reflectRemoveBond(device: BluetoothDevice): Boolean = try {
        val method = BluetoothDevice::class.java.getDeclaredMethod("removeBond")
        method.isAccessible = true
        method.invoke(device) as? Boolean ?: false
    } catch (_: Throwable) {
        false
    }

    /**
     * 断开系统蓝牙连接（保留配对）：走公开 Profile API（A2DP / HFP / HID / LE Audio / 助听器）逐个 disconnect，
     * 全部 Profile 断开后由系统自动拆除 ACL，效果与系统设置「断开连接」（disconnectAllEnabledProfiles）一致。
     * 注：Android 16 公开的 BluetoothDevice.disconnect() 要求 BLUETOOTH_PRIVILEGED 或 CompanionDevice 关联，
     * 普通应用调用会被拒，因此这里不依赖隐藏/受限接口。
     * 等待系统已连接列表移除该设备（最长 8 秒）；没有可断开的 Profile 或超时返回 Failure。
     */
    suspend fun disconnectSystem(address: String): Result<Unit> = withContext(Dispatchers.Main.immediate) {
        refreshEnvironment()
        val env = environment.value
        if (!env.supported || !env.enabled || !env.connectPermission) {
            return@withContext Result.failure(IllegalStateException("蓝牙未开启或缺少附近设备权限"))
        }
        stopScan()
        disconnectDevice(address)
        fun stillConnected() = snapshot.value.systemConnectedEndpoints.any { it.address.equals(address, ignoreCase = true) }
        if (!stillConnected()) return@withContext Result.success(Unit)
        val device = runCatching { adapter?.getRemoteDevice(address) }.getOrNull()
            ?: return@withContext Result.failure(IllegalStateException("无法获取该蓝牙设备"))
        if (!requestProfileDisconnect(device)) {
            return@withContext Result.failure(IllegalStateException("没有可由应用断开的 Profile 连接（可能仅被其他应用的 GATT 连接保持）"))
        }
        val deadline = SystemClock.elapsedRealtime() + 8_000
        while (SystemClock.elapsedRealtime() < deadline) {
            if (!stillConnected()) return@withContext Result.success(Unit)
            delay(150)
        }
        // 个别机型断开回调较慢；主动刷新一次 Profile 状态再判定，避免误报失败。
        refreshEnvironment()
        delay(200)
        if (!stillConnected()) Result.success(Unit) else Result.failure(IllegalStateException("系统未在 8 秒内完成断开"))
    }

    /** 绑定 A2DP/HFP/HID/LE Audio/助听器 Profile 代理并对该设备发起断开；至少一个已连接 Profile 受理时返回 true。 */
    private suspend fun requestProfileDisconnect(device: BluetoothDevice): Boolean {
        val adapter = adapter ?: return false
        val profiles = buildList {
            add(BluetoothProfile.A2DP)
            add(BluetoothProfile.HEADSET)
            add(HID_HOST_PROFILE)
            if (Build.VERSION.SDK_INT >= 29) add(BluetoothProfile.HEARING_AID)
            if (Build.VERSION.SDK_INT >= 33) add(BluetoothProfile.LE_AUDIO)
        }
        val proxies = java.util.concurrent.ConcurrentHashMap<Int, BluetoothProfile>()
        val pending = java.util.concurrent.atomic.AtomicInteger(profiles.size)
        val ready = CompletableDeferred<Unit>()
        val listener = object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                proxies[profile] = proxy
                if (pending.decrementAndGet() <= 0 && !ready.isCompleted) ready.complete(Unit)
            }
            override fun onServiceDisconnected(profile: Int) { proxies.remove(profile) }
        }
        profiles.forEach { profile ->
            val ok = runCatching { adapter.getProfileProxy(context, listener, profile) }.getOrDefault(false)
            if (!ok && pending.decrementAndGet() <= 0 && !ready.isCompleted) ready.complete(Unit)
        }
        withTimeoutOrNull(1_500) { ready.await() }
        var accepted = false
        proxies.forEach { (profile, proxy) ->
            runCatching {
                val connected = proxy.connectedDevices.any { it.address.equals(device.address, ignoreCase = true) }
                if (connected && invokeProfileDisconnect(proxy, device)) accepted = true
            }
            runCatching { adapter.closeProfileProxy(profile, proxy) }
        }
        return accepted
    }

    /**
     * 公开 SDK 37 已从各 Profile 类移除 disconnect(BluetoothDevice)，但 Android 16 及以前的设备框架仍是公开方法，
     * 按运行时类型反射调用即可，不触发 hidden API 拦截。
     */
    private fun invokeProfileDisconnect(proxy: BluetoothProfile, device: BluetoothDevice): Boolean = try {
        val method = proxy.javaClass.getMethod("disconnect", BluetoothDevice::class.java)
        method.invoke(proxy, device) as? Boolean ?: false
    } catch (_: Throwable) {
        false
    }

    fun disconnectAll() { disconnect(TransportType.BLE); disconnect(TransportType.CLASSIC_SPP) }
    private companion object { const val HID_HOST_PROFILE = 4 } // BluetoothProfile.HID_HOST，SDK 37 公开 API 未暴露
    fun disconnectDevice(address: String) {
        if (snapshot.value.bleEndpoint?.address == address) disconnect(TransportType.BLE)
        if (snapshot.value.sppEndpoint?.address == address) disconnect(TransportType.CLASSIC_SPP)
    }
}
