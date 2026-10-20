package com.dulink.core.bluetooth

/** 旧扫描结果、旧超时任务都不能更新新扫描。 */
class ScanLease {
    private var generation = 0L
    private var active: Long? = null
    @Synchronized fun start(): Long? {
        if (active != null) return null
        return (++generation).also { active = it }
    }
    @Synchronized fun accepts(id: Long) = active == id
    @Synchronized fun stop() { active = null }
}
