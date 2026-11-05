package com.dulink.core.bluetooth

import kotlin.math.max

/**
 * 平台 BLE 扫描配额的本地对齐。
 *
 * Android 对每个应用限制：最近 [windowMs] 内最多注册 [limit] 次扫描。超出后
 * startScan 只回调 SCAN_FAILED_APPLICATION_REGISTRATION_FAILED（状态码 6），
 * 不会再返回任何扫描结果。这里在真正调用平台之前做同样的判断，避免发起注定失败的注册，
 * 并把剩余等待秒数交给界面倒计时。
 */
class ScanQuota(
    private val limit: Int = 5,
    private val windowMs: Long = 30_000,
) {
    private val starts = ArrayDeque<Long>()
    private var blockedUntil = 0L

    /** 记录一次真正提交给平台的扫描启动。被拒绝的请求不应写账本，否则永远无法恢复。 */
    @Synchronized
    fun record(now: Long) {
        prune(now)
        starts.addLast(now)
    }

    /** 平台回报状态码 6 时兜底：封禁一个完整窗口，避免下一轮立刻再撞。 */
    @Synchronized
    fun block(now: Long) {
        blockedUntil = max(blockedUntil, now + windowMs)
    }

    /** 返回距离可以再次扫描的秒数；0 表示现在就可以。 */
    @Synchronized
    fun retryAfterSeconds(now: Long): Int {
        prune(now)
        val byWindow = if (starts.size >= limit) secondsUntil(starts.first() + windowMs, now) else 0
        val byBlock = if (blockedUntil > now) secondsUntil(blockedUntil, now) else 0
        return max(byWindow, byBlock)
    }

    /** 蓝牙开关状态变化后清空账本，与平台重新计数保持一致。 */
    @Synchronized
    fun reset() {
        starts.clear()
        blockedUntil = 0
    }

    private fun prune(now: Long) {
        while (starts.isNotEmpty() && now - starts.first() >= windowMs) starts.removeFirst()
    }

    private fun secondsUntil(target: Long, now: Long): Int =
        ((target - now + 999) / 1000).toInt().coerceAtLeast(1)
}
