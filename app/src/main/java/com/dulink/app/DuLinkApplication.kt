package com.dulink.app

import android.app.Application
import android.os.Build
import android.os.Process
import com.dulink.BuildConfig
import com.dulink.core.data.ConnectionRepository
import com.dulink.core.data.CommandRepository
import com.dulink.core.data.DebugPreferences
import com.dulink.core.commands.SequenceRunner
import com.dulink.core.logging.SystemLogger
import com.dulink.core.model.LinkState
import com.dulink.core.storage.AppStorage
import kotlinx.coroutines.*

/** 集中式依赖装配；正式接入平台连接时继续共享同一仓库。 */
class DuLinkApplication : Application() {
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val systemLogger by lazy {
        SystemLogger(
            directory = AppStorage.logs(this),
            appLabel = "DuLink ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            deviceLabel = "${Build.MANUFACTURER} ${Build.MODEL} / Android ${Build.VERSION.RELEASE} / SDK ${Build.VERSION.SDK_INT}",
        )
    }
    val connectionRepository by lazy { ConnectionRepository(this, systemLogger) }
    val commandRepository by lazy { CommandRepository(this) }
    val preferences by lazy { DebugPreferences(this) }
    val otaRepository by lazy { com.dulink.core.data.OtaRepository(this, connectionRepository, applicationScope) }
    val sequenceRunner by lazy { SequenceRunner(applicationScope, connectionRepository.sendArbiter, commandRepository, { android.os.SystemClock.elapsedRealtime() }) }

    override fun onCreate() {
        super.onCreate()
        AppStorage.migrateLegacyLogs(this)
        systemLogger.start()
        systemLogger.system(
            "应用启动",
            "进程已创建",
            mapOf("pid" to Process.myPid().toString(), "package" to packageName),
        )
        connectionRepository.observeEvents { event -> systemLogger.dataEvent(event) }
        observeConnectionState()
        observeEnvironment()
        observeScanning()
        applicationScope.launch { runCatching { commandRepository.initialize() } }
    }

    private fun observeConnectionState() {
        applicationScope.launch {
            var previous = ""
            connectionRepository.snapshot.collect { snapshot ->
                val text = buildString {
                    append("BLE=").append(snapshot.ble.describe())
                    append(" SPP=").append(snapshot.spp.describe())
                    snapshot.homeEndpoint?.let { append(" home=").append(it.displayName ?: it.address) }
                    if (snapshot.systemConnectedEndpoints.isNotEmpty()) {
                        append(" system=").append(snapshot.systemConnectedEndpoints.joinToString(",") { it.address })
                    }
                }
                if (text != previous) {
                    previous = text
                    systemLogger.system("连接状态", text)
                }
            }
        }
    }

    private fun observeEnvironment() {
        applicationScope.launch {
            var previous = ""
            connectionRepository.environment.collect { environment ->
                val text = "supported=${environment.supported} enabled=${environment.enabled} scan=${environment.scanPermission} connect=${environment.connectPermission} location=${environment.locationEnabled}"
                if (text != previous) {
                    previous = text
                    systemLogger.system("蓝牙环境", text)
                }
            }
        }
    }

    private fun observeScanning() {
        applicationScope.launch {
            var previous: Boolean? = null
            var lastMessage: String? = null
            connectionRepository.discovery.collect { discovery ->
                val scanning = discovery.scanning || discovery.classicScanning
                if (previous != scanning) {
                    previous = scanning
                    systemLogger.system("扫描状态", if (scanning) "开始" else "结束")
                }
                val message = discovery.message
                if (message != null && message != lastMessage) {
                    lastMessage = message
                    systemLogger.system("扫描提示", message)
                }
            }
        }
    }

    private fun LinkState.describe(): String = when (this) {
        LinkState.Disconnected -> "未连接"
        is LinkState.Connecting -> "连接中 ${endpoint.address}"
        is LinkState.Discovering -> "发现中 $phase"
        is LinkState.Ready -> "就绪 ${endpoint.address} 会话$sessionId"
        LinkState.Disconnecting -> "断开中"
        is LinkState.Failed -> "失败 $message"
    }
}
