package com.dulink.core.bluetooth

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class GattOperationQueueTest {
    @Test fun operationsSerializeAndPlatformFailureAllowsNextOperation() = runBlocking {
        val queue = GattOperationQueue { error("unexpected invalidation") }
        var secondStarted = false
        val first = async { runCatching { queue.execute("read") { true } } }
        yield()
        val second = async { queue.execute("write") { secondStarted = true; true } }
        yield()
        assertFalse(secondStarted)
        queue.complete("read", 133)
        assertTrue(first.await().exceptionOrNull()!!.message!!.contains("133"))
        yield()
        assertTrue(secondStarted)
        queue.complete("write", 0, byteArrayOf(42))
        assertArrayEquals(byteArrayOf(42), second.await())
    }
    @Test fun timeoutInvalidatesOldQueueAndNewSessionCanProceed() = runBlocking {
        var invalidated = false
        val old = GattOperationQueue { invalidated = true }
        assertTrue(runCatching { old.execute("read", 20) { true } }.isFailure)
        assertTrue(invalidated)
        assertTrue(runCatching { old.execute("read") { true } }.isFailure)
        val next = GattOperationQueue { }
        val op = async { next.execute("read") { true } }
        yield()
        old.complete("read", 0, byteArrayOf(1))
        assertFalse(op.isCompleted)
        next.complete("read", 0, byteArrayOf(2))
        assertArrayEquals(byteArrayOf(2), op.await())
    }
    @Test fun cancellationInvalidatesAndDisconnectReleasesWaiter() = runBlocking {
        var invalidated = false
        val queue = GattOperationQueue { invalidated = true }
        val job = launch { queue.execute("read") { true } }
        yield(); job.cancelAndJoin()
        assertTrue(invalidated)
        val next = GattOperationQueue { }
        val waiting = async { runCatching { next.execute("read") { true } } }
        yield(); next.close("disconnected")
        assertEquals("disconnected", waiting.await().exceptionOrNull()?.message)
    }
    @Test fun rejectedStartDoesNotBlockQueue() = runBlocking {
        val queue = GattOperationQueue { }
        assertTrue(runCatching { queue.execute("read") { false } }.isFailure)
        val result = async { queue.execute("write") { true } }
        yield(); queue.complete("write", 0)
        assertTrue(result.await().isEmpty())
    }
}
