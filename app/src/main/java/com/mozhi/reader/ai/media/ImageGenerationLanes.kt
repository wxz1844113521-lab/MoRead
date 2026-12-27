package com.mozhi.reader.ai.media

import com.mozhi.reader.ai.client.ResolvedImageGeneration
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/** All image entry points share these request limits, including the novel workbench. */
internal object ImageGenerationLanes {
    private val guard = Mutex()
    private val lanes = mutableMapOf<String, DynamicPermitPool>()
    private var endpointConcurrency = 1
    private val total = Semaphore(ImageDispatchExecutor.MAX_ROTATED_TOTAL_CONCURRENCY)

    fun identity(resolved: ResolvedImageGeneration): String {
        val baseUrl = resolved.settings?.baseUrl?.trim()?.takeIf(String::isNotBlank) ?: return withKeySuffix(resolved.label, resolved.keySlotHash)
        val url = baseUrl.toHttpUrlOrNull() ?: return withKeySuffix(baseUrl.trimEnd('/').lowercase(), resolved.keySlotHash)
        val endpointPath = url.encodedPath.trimEnd('/').removeSuffix("/images/generations")
        val normalized = url.newBuilder().encodedPath(endpointPath.ifBlank { "/" }).build().toString().trimEnd('/')
        return withKeySuffix(normalized, resolved.keySlotHash)
    }

    private fun withKeySuffix(baseIdentity: String, keySlotHash: String): String =
        if (keySlotHash.isBlank()) baseIdentity else "$baseIdentity|key:$keySlotHash"

    suspend fun setConcurrency(value: Int) {
        val limit = value.coerceIn(1, 4)
        guard.withLock {
            endpointConcurrency = limit
            lanes.values.forEach { it.updateLimit(limit) }
        }
    }

    suspend fun <T> withLane(resolved: ResolvedImageGeneration, block: suspend () -> T): T {
        val lane = guard.withLock {
            lanes.getOrPut(identity(resolved)) { DynamicPermitPool(endpointConcurrency) }
        }
        return lane.withPermit { total.withPermit { block() } }
    }

    internal suspend fun resetForTests() {
        guard.withLock {
            endpointConcurrency = 1
            lanes.values.forEach { it.updateLimit(1) }
            lanes.clear()
        }
    }
}

private class DynamicPermitPool(initialLimit: Int) {
    private class Waiter {
        val ready = CompletableDeferred<Unit>()
        var granted = false
    }

    private val guard = Mutex()
    private var limit = initialLimit.coerceIn(1, 4)
    private var active = 0
    private val waiters = ArrayDeque<Waiter>()

    suspend fun updateLimit(value: Int) {
        guard.withLock {
            limit = value.coerceIn(1, 4)
            releaseWaiters()
        }
    }

    suspend fun <T> withPermit(block: suspend () -> T): T {
        acquire()
        return try {
            block()
        } finally {
            release()
        }
    }

    private suspend fun acquire() {
        val waiter = Waiter()
        guard.withLock {
            if (active < limit) {
                active++
                waiter.granted = true
                waiter.ready.complete(Unit)
            } else {
                waiters.addLast(waiter)
            }
        }
        try {
            waiter.ready.await()
        } catch (cancelled: CancellationException) {
            guard.withLock {
                if (!waiters.remove(waiter) && waiter.granted) {
                    active = (active - 1).coerceAtLeast(0)
                    releaseWaiters()
                }
            }
            throw cancelled
        }
    }

    private suspend fun release() {
        guard.withLock {
            active = (active - 1).coerceAtLeast(0)
            releaseWaiters()
        }
    }

    private fun releaseWaiters() {
        while (active < limit && waiters.isNotEmpty()) {
            val waiter = waiters.removeFirst()
            waiter.granted = true
            active++
            waiter.ready.complete(Unit)
        }
    }
}
