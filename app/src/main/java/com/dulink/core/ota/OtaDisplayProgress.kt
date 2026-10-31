package com.dulink.core.ota

/** 百分比为已发送进度，整包/应用未确认时不显示100%。 */
fun otaDisplayFraction(progress: OtaProgress): Float = when {
    progress.applied -> 1f
    progress.total <= 0 -> 0f
    else -> (maxOf(progress.sent, progress.confirmed).toFloat() / progress.total).coerceIn(0f, .9999f)
}

/** 使用最近发送速率EWMA，ETA每秒更新并限制修正幅度；停滞时不虚构倒计时。 */
class OtaRemainingEstimator {
    private var previousTime = 0L
    private var previousBytes = 0
    private var speed = 0.0
    private var estimate: Long? = null
    fun update(timeMs: Long, bytes: Int, total: Int): Long? {
        if (timeMs < previousTime || bytes < previousBytes) {
            previousTime = 0; previousBytes = 0; speed = 0.0; estimate = null
        }
        val dt = timeMs - previousTime
        if (previousTime == 0L) { previousTime = timeMs; previousBytes = bytes; return null }
        if (dt < 1000) return estimate
        val delta = bytes - previousBytes
        previousTime = timeMs; previousBytes = bytes
        if (bytes >= total && total > 0) { estimate = null; return null }
        if (delta <= 0) return estimate
        val sample = delta * 1000.0 / dt
        speed = if (speed == 0.0) sample else .85 * speed + .15 * sample
        val raw = ((total - bytes).coerceAtLeast(0) / speed * 1000).toLong()
        val old = estimate
        estimate = if (old == null) raw else {
            val countdown = (old - dt).coerceAtLeast(0)
            (countdown * .8 + raw * .2).toLong().coerceIn((countdown - 2000).coerceAtLeast(0), countdown + 1000)
        }
        return estimate
    }
}
