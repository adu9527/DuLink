package com.dulink.core.ota

import org.junit.Assert.*
import org.junit.Test

class OtaDisplayProgressTest {
    @Test fun sentProgressDoesNotClaimApplicationSuccess() {
        val progress = OtaProgress(total = 10000, confirmed = 1000, sent = 2067)
        assertEquals(.2067f, otaDisplayFraction(progress), .00001f)
        assertTrue(otaDisplayFraction(progress.copy(sent = 10000)) < 1f)
        assertEquals(1f, otaDisplayFraction(progress.copy(applied = true)), 0f)
    }
    @Test fun etaIgnoresSubsecondUpdatesAndDoesNotCountDownWhileStalled() {
        val eta = OtaRemainingEstimator()
        assertNull(eta.update(1000, 0, 10000))
        val first = eta.update(2000, 1000, 10000)!!
        assertEquals(first, eta.update(2200, 1200, 10000))
        assertEquals(first, eta.update(3000, 1000, 10000))
        assertNull(eta.update(4000, 10000, 10000))
    }
    @Test fun etaCorrectionIsBoundedAndRecoveryResetsEstimator() {
        val eta = OtaRemainingEstimator()
        eta.update(1000, 0, 100000)
        val before = eta.update(2000, 1000, 100000)!!
        val after = eta.update(3000, 1100, 100000)!!
        assertTrue(after <= before)
        assertTrue(after >= before - 3000)
        assertNull(eta.update(4000, 0, 100000))
    }
}
