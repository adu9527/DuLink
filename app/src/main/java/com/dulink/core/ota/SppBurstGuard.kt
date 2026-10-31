package com.dulink.core.ota

data class SppGuardWait(val delayMs: Long, val batchEnd: Boolean, val flashBoundary: Boolean)

/** App侧字节预算，不等同于设备邮箱空位；设备无逐包ACK，不能据此声称精确限制在途包。 */
class SppBurstGuard(startOffset: Int) {
    private var batchBytes = 0
    private var previousOffset = startOffset
    fun afterWrite(endOffset: Int, intervalMs: Long, retry: Int): SppGuardWait {
        require(endOffset > previousOffset)
        batchBytes += endOffset - previousOffset
        val boundary = endOffset / 4096 > previousOffset / 4096
        val batchEnd = batchBytes >= 1968 // 原生656字节最多3包，TOTA按自身载荷累计。
        previousOffset = endOffset
        if (boundary || batchEnd) batchBytes = 0
        val protection = when {
            boundary -> 45L
            batchEnd -> 30L
            else -> 0L
        }
        return SppGuardWait(maxOf(intervalMs, if (protection > 0) protection + retry.coerceIn(0, 2) * 5 else 0), batchEnd, boundary)
    }
}
