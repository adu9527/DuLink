package com.dulink.feature.debug

import com.dulink.core.model.*
import org.junit.Assert.*
import org.junit.Test

class TerminalFilterTest {
    private fun event(kind: String) = DebugEvent(1, 1, TransportType.CLASSIC_SPP, "test", kind, null, "", 0, 0)
    @Test fun normalViewOnlyContainsDataAndErrorsWithoutDiscardingSystemEvents() {
        assertTrue(TerminalFilter.DATA.accepts(event("TX")))
        assertTrue(TerminalFilter.DATA.accepts(event("RX_BLOCK")))
        assertTrue(TerminalFilter.DATA.accepts(event("ERROR")))
        assertFalse(TerminalFilter.DATA.accepts(event("READY")))
        assertTrue(TerminalFilter.EVENTS.accepts(event("READY")))
        assertFalse(TerminalFilter.TX.accepts(event("RX_BLOCK")))
        assertFalse(TerminalFilter.RX.accepts(event("TX")))
        assertTrue(TerminalFilter.ERROR.accepts(event("ERROR")))
    }
}
