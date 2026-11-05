package com.dulink.core.bluetooth

import org.junit.Assert.assertEquals
import org.junit.Test

class ScanQuotaTest {
    @Test
    fun `allows five scans inside the window`() {
        val quota = ScanQuota()
        repeat(5) { index ->
            val now = index * 100L
            assertEquals(0, quota.retryAfterSeconds(now))
            quota.record(now)
        }
    }

    @Test
    fun `rejects the sixth scan until the oldest leaves the window`() {
        val quota = ScanQuota()
        repeat(5) { quota.record(it * 100L) }
        assertEquals(29, quota.retryAfterSeconds(1_000L))
        // 第一条记录在 0ms，到 30s 时滑出窗口，重新可用。
        assertEquals(0, quota.retryAfterSeconds(30_000L))
    }

    @Test
    fun `waiting seconds count down as the window slides`() {
        val quota = ScanQuota()
        quota.record(0)
        repeat(4) { quota.record(1_000L) }
        assertEquals(20, quota.retryAfterSeconds(10_000L))
    }

    @Test
    fun `platform failure blocks a full window`() {
        val quota = ScanQuota()
        quota.block(5_000L)
        assertEquals(30, quota.retryAfterSeconds(5_000L))
        assertEquals(11, quota.retryAfterSeconds(24_000L))
        assertEquals(0, quota.retryAfterSeconds(35_000L))
    }

    @Test
    fun `reset clears history and block`() {
        val quota = ScanQuota()
        repeat(5) { quota.record(it.toLong()) }
        quota.block(100L)
        quota.reset()
        assertEquals(0, quota.retryAfterSeconds(200L))
    }
}
