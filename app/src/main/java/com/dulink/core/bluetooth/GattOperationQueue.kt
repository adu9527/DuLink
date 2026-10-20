package com.dulink.core.bluetooth

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout

/** 超时/取消后关闭会话，避免无法携带请求 ID 的迟到平台回调完成下一项操作。 */
class GattOperationQueue(private val invalidate: (String) -> Unit) {
    private val mutex = Mutex()
    private var closed: String? = null
    private var pending: Pair<String, CompletableDeferred<ByteArray>>? = null

    suspend fun execute(key: String, timeoutMs: Long = 10_000, start: () -> Boolean): ByteArray = mutex.withLock {
        val deferred = CompletableDeferred<ByteArray>()
        synchronized(this) {
            check(closed == null) { closed.orEmpty() }
            pending = key to deferred
        }
        try {
            check(start()) { "$key：平台拒绝启动操作" }
            withTimeout(timeoutMs) { deferred.await() }
        } catch (error: CancellationException) {
            close("$key 超时或取消，会话已关闭，请显式重连")
            invalidate("$key 超时或取消")
            throw error
        } finally {
            synchronized(this) { if (pending?.second === deferred) pending = null }
        }
    }

    @Synchronized fun complete(key: String, status: Int, bytes: ByteArray = byteArrayOf()) {
        val current = pending?.takeIf { it.first == key } ?: return
        if (status == 0) current.second.complete(bytes.copyOf())
        else current.second.completeExceptionally(IllegalStateException("$key：平台状态码 $status"))
    }

    @Synchronized fun close(reason: String) {
        closed = reason
        pending?.second?.completeExceptionally(IllegalStateException(reason))
        pending = null
    }
}
