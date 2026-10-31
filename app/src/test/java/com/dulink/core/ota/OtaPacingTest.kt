package com.dulink.core.ota

import org.junit.Assert.assertEquals
import org.junit.Test

class OtaPacingTest {
    @Test fun repeatedStartupFailuresDoNotLockThirtyMillisecondsForever() {
        val pacing = OtaPacing(6)
        assertEquals(10L, pacing.failed())
        assertEquals(20L, pacing.failed())
        assertEquals(25L, pacing.failed())
        assertEquals(22L, pacing.floorMs)
        pacing.verified(true)
        repeat(12) { pacing.verified(false) }
        assertEquals(22L, pacing.intervalMs)
        repeat(30) { pacing.verified(false) }
        assertEquals(22L, pacing.intervalMs)
    }
    @Test fun failsAtProbeThenNeverProbesThatIntervalAgain() {
        val pacing = OtaPacing(10)
        pacing.failed()
        repeat(6) { pacing.verified(false) }
        assertEquals(16L, pacing.intervalMs)
        pacing.failed()
        assertEquals(18L, pacing.floorMs)
        repeat(30) { pacing.verified(false) }
        assertEquals(18L, pacing.intervalMs)
    }
    @Test fun retransmissionBreaksCleanStreak() {
        val pacing = OtaPacing(10)
        pacing.failed()
        repeat(2) { pacing.verified(false) }
        pacing.verified(true)
        repeat(2) { pacing.verified(false) }
        assertEquals(20L, pacing.intervalMs)
        assertEquals(18L, pacing.verified(false))
    }
    @Test fun bleProbesBelowInitialSettingButNeverBelowTwoMilliseconds() {
        val pacing = OtaPacing(10, 2)
        repeat(12) { pacing.verified(false) }
        assertEquals(2L, pacing.intervalMs)
        pacing.failed()
        assertEquals(4L, pacing.floorMs)
        repeat(30) { pacing.verified(false) }
        assertEquals(4L, pacing.intervalMs)
    }
    @Test fun officialBaselinesAndConservativeProbeBudget() {
        assertEquals(15L, officialOtaInterval(10, BesMode.BES_V2, true))
        assertEquals(20L, officialOtaInterval(6, BesMode.TOTA_V2, true))
        assertEquals(10L, officialOtaInterval(6, BesMode.BES_V2, false))
        assertEquals(20L, officialOtaInterval(20, BesMode.BES_V2, false))
        val pacing = OtaPacing(15, 12, cleanRequired = 5, stepMs = 1)
        repeat(4) { pacing.verified(false) }
        assertEquals(15L, pacing.intervalMs)
        assertEquals(14L, pacing.verified(false))
        repeat(30) { pacing.verified(false) }
        assertEquals(12L, pacing.intervalMs)
        pacing.failed()
        repeat(100) { pacing.verified(false) }
        assertEquals(14L, pacing.intervalMs)
    }
}
