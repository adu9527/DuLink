package com.dulink.core.bluetooth

import com.dulink.core.model.*
import org.junit.Assert.*
import org.junit.Test
import java.io.InputStream
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class LifecycleTest {
    @Test fun stoppedScanRejectsLateResultsAndDoesNotCancelNextScan() {
        val lease = ScanLease()
        val old = lease.start()!!
        assertNull(lease.start())
        assertTrue(lease.accepts(old))
        lease.stop()
        val next = lease.start()!!
        assertFalse(lease.accepts(old))
        assertTrue(lease.accepts(next))
        lease.stop()
        assertFalse(lease.accepts(next))
    }
    @Test fun onlyLegalConnectionStagesCanBecomeReady() {
        val endpoint = TransportEndpoint(TransportType.BLE, "test", null)
        val ready = LinkState.Ready(endpoint, 7)
        assertFalse(LinkState.Disconnected.canTransitionTo(ready))
        assertFalse(LinkState.Failed("test").canTransitionTo(ready))
        assertTrue(LinkState.Connecting(endpoint).canTransitionTo(LinkState.Discovering("services")))
        assertTrue(LinkState.Discovering("services").canTransitionTo(ready))
        assertFalse(ready.canTransitionTo(LinkState.Connecting(endpoint)))
        assertTrue(ready.canTransitionTo(LinkState.Disconnecting))
    }
    @Test fun closeReleasesBlockedReaderAndNoLateBlockIsPublished() {
        val entered = CountDownLatch(1)
        val closed = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val input = object : InputStream() {
            override fun read(): Int { entered.countDown(); closed.await(); throw IOException("closed") }
            override fun close() { closed.countDown() }
        }
        var received = false
        val reader = thread(isDaemon = true) {
            try { readStreamBlocks(input, { true }) { received = true } }
            catch (_: IOException) { } finally { finished.countDown() }
        }
        assertTrue(entered.await(1, TimeUnit.SECONDS))
        input.close()
        assertTrue(finished.await(1, TimeUnit.SECONDS))
        reader.join(1000)
        assertFalse(reader.isAlive)
        assertFalse(received)
    }
}
