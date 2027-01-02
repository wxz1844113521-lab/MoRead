package com.mozhi.reader.ai.media

import com.mozhi.reader.core.media.ImageApiProvider
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Marks a coroutine already holding a lease inside [ImageKeyPoolCoordinator] to avoid re-entrant deadlocks. */
internal data class ActiveKeyPoolLease(
    val poolKey: String,
    val provider: ImageApiProvider,
    val baseUrl: String
) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<ActiveKeyPoolLease>
}

internal class KeyPermitPool(initialLimit: Int) {
    private val guard = Mutex()
    private var limit = initialLimit.coerceIn(1, 4)
    private var active = 0
    private val waiters = ArrayDeque<CompletableDeferred<Unit>>()

    suspend fun updateLimit(value: Int) {
        guard.withLock {
            limit = value.coerceIn(1, 4)
            wakeWaiters()
        }
    }

    suspend fun <T> withPermit(block: suspend () -> T): T {
        val waiter = CompletableDeferred<Unit>()
        val immediate = guard.withLock {
            if (active < limit) {
                active++
                true
            } else {
                waiters.addLast(waiter)
                false
            }
        }
        if (!immediate) {
            try {
                waiter.await()
            } catch (cancelled: CancellationException) {
                withContext(NonCancellable) {
                    guard.withLock {
                        if (!waiters.remove(waiter)) {
                            active = (active - 1).coerceAtLeast(0)
                            wakeWaiters()
                        }
                    }
                }
                throw cancelled
            }
        }
        return try {
            block()
        } finally {
            withContext(NonCancellable) {
                guard.withLock {
                    active = (active - 1).coerceAtLeast(0)
                    wakeWaiters()
                }
            }
        }
    }

    private fun wakeWaiters() {
        while (active < limit && waiters.isNotEmpty()) {
            val next = waiters.removeFirst()
            active++
            next.complete(Unit)
        }
    }
}
