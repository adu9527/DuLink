package com.dulink.app

import android.app.Application
import android.os.Build
import android.os.Process
import androidx.core.content.edit
import com.dulink.BuildConfig
import com.dulink.core.commands.BesK3Template
import com.dulink.core.commands.X10Template
import com.dulink.core.data.ConnectionRepository
import com.dulink.core.data.CommandRepository
import com.dulink.core.data.DebugPreferences
import com.dulink.core.commands.SequenceRunner
import com.dulink.core.logging.SystemLogger
import com.dulink.core.model.LinkState
import com.dulink.core.storage.AppStorage
import kotlinx.coroutines.*

private const val SEED_BES_K3 = "seed.bes_k3.v1"
private const val SEED_X10_LEFT = "seed.x10_left.v1"
private const val SEED_X10_RIGHT = "seed.x10_right.v1"
private const val CLEAN_LEGACY_SAMPLE = "clean.legacy_sample.v1"
private const val LEGACY_SAMPLE_NAME = "合成示例（请按真实协议修改）"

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
        applicationScope.launch {
            val initialized = runCatching { commandRepository.initialize() }.isSuccess
            if (initialized) runCatching { migrateContent() }
        }
    }

    /**
     * 一次性内容迁移：
     * 1. 删除早期版本遗留的合成示例指令集；
     * 2. 写入内置 BES K3 产测指令（只写一次，用户删除后不再补回）。
     */
    private suspend fun migrateContent() {
        val flags = getSharedPreferences("dulink-flags", MODE_PRIVATE)
        if (!flags.getBoolean(CLEAN_LEGACY_SAMPLE, false)) {
            runCatching { commandRepository.deleteSetsByName(LEGACY_SAMPLE_NAME) }.onSuccess { count ->
                if (count > 0) systemLogger.user("指令集", "清理历史合成示例", mapOf("count" to count.toString()))
                flags.edit { putBoolean(CLEAN_LEGACY_SAMPLE, true) }
            }
        }
        if (!flags.getBoolean(SEED_BES_K3, false)) {
            runCatching { commandRepository.ensureSeed(BesK3Template.toCommandSet()) }
                .onSuccess { seeded -> if (seeded) systemLogger.user("指令集", "写入内置 ${BesK3Template.SET_NAME}") }
                .onFailure { systemLogger.error("指令集", "内置 ${BesK3Template.SET_NAME} 写入失败：${it.message}") }
                .also { flags.edit { putBoolean(SEED_BES_K3, true) } }
        }
        seedX10(flags, SEED_X10_LEFT, X10Template.Side.LEFT, X10Template.SET_NAME_LEFT)
        seedX10(flags, SEED_X10_RIGHT, X10Template.Side.RIGHT, X10Template.SET_NAME_RIGHT)
    }

    /** 内置 X10 左右耳指令集只写一次；写入失败不置标记，下次启动重试。 */
    private suspend fun seedX10(flags: android.content.SharedPreferences, flag: String, side: X10Template.Side, label: String) {
        if (flags.getBoolean(flag, false)) return
        runCatching { commandRepository.ensureSeed(X10Template.toCommandSet(side)) }
            .onSuccess { seeded ->
                if (seeded) systemLogger.user("指令集", "写入内置 $label")
                flags.edit { putBoolean(flag, true) }
            }
            .onFailure { systemLogger.error("指令集", "内置 $label 写入失败：${it.message}") }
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
