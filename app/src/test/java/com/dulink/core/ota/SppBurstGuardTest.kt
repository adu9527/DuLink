package com.dulink.core.ota

import org.junit.Assert.*
import org.junit.Test

class SppBurstGuardTest {
    @Test fun limitsByteBurstsAndProtectsFlashCrossing() {
        val guard = SppBurstGuard(0)
        assertEquals(15L, guard.afterWrite(656, 15, 0).delayMs)
        assertEquals(15L, guard.afterWrite(1312, 15, 0).delayMs)
        assertEquals(30L, guard.afterWrite(1968, 15, 0).delayMs)
        guard.afterWrite(2624, 15, 0); guard.afterWrite(3280, 15, 0)
        assertEquals(30L, guard.afterWrite(3936, 15, 0).delayMs)
        val crossing = guard.afterWrite(4592, 15, 0)
        assertTrue(crossing.flashBoundary); assertEquals(45L, crossing.delayMs)
    }
    @Test fun existingDevicePacingIsNeverReduced() {
        val guard = SppBurstGuard(0)
        assertEquals(100L, guard.afterWrite(4096, 100, 2).delayMs)
    }
    @Test fun resumeAndRetryUseActualOffsetsAndFreshBudget() {
        val guard = SppBurstGuard(3840)
        assertEquals(50L, guard.afterWrite(4352, 15, 1).delayMs)
        assertEquals(15L, guard.afterWrite(4864, 15, 1).delayMs)
        val retry = SppBurstGuard(3840)
        assertEquals(55L, retry.afterWrite(4352, 15, 2).delayMs)
    }
}
