package com.dulink.core.ota

/** 按官方Write Request完成后等待的顺序调度；自适应只调整本地间隔，不抵扣完成等待。 */
fun officialOtaInterval(requestedMs: Long, mode: BesMode, spp: Boolean): Long =
    if (spp) maxOf(requestedMs, if (mode == BesMode.TOTA_V2) 20L else 15L) else maxOf(requestedMs, 10L)

/** 只根据设备校验结果探测节奏；失败间隔形成下限，不将临时退避值永久锁定。 */
class OtaPacing(requestedMs: Long, minimumMs: Long = requestedMs, private val cleanRequired: Int = 3, private val stepMs: Long = 2) {
    var intervalMs = requestedMs.coerceIn(0, 200)
        private set
    var floorMs = minimumMs.coerceIn(0, intervalMs)
        private set
    private var cleanSegments = 0

    fun failed(): Long {
        floorMs = maxOf(floorMs, minOf(200, intervalMs + 2))
        intervalMs = maxOf(floorMs, when {
            intervalMs < 10 -> 10
            intervalMs < 20 -> 20
            else -> minOf(200, intervalMs + 5)
        })
        cleanSegments = 0
        return intervalMs
    }

    fun verified(retried: Boolean): Long {
        if (retried) { cleanSegments = 0; return intervalMs }
        if (++cleanSegments >= cleanRequired && intervalMs > floorMs) {
            intervalMs = maxOf(floorMs, intervalMs - stepMs)
            cleanSegments = 0
        }
        return intervalMs
    }
}
