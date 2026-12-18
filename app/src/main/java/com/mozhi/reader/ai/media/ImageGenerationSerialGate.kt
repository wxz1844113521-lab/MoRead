package com.mozhi.reader.ai.media

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal object ImageGenerationSerialGate {
    private val mutex = Mutex()
    private var lastFinishedNanos: Long? = null

    suspend fun <Result> withPermit(request: suspend () -> Result): Result =
        withPermit(0L, request)

    /**
     * Serializes image generation requests and optionally enforces a pacing cooldown between the
     * end of one request and the start of the next. Waiting happens while holding the permit so
     * concurrent callers remain FIFO; cancellation breaks the wait and releases the permit.
     */
    suspend fun <Result> withPermit(minIntervalMs: Long, request: suspend () -> Result): Result =
        mutex.withLock {
            val interval = minIntervalMs.coerceAtLeast(0L)
            if (interval > 0L) {
                val previous = lastFinishedNanos
                if (previous != null) {
                    val elapsedMillis = (System.nanoTime() - previous) / 1_000_000L
                    val remaining = interval - elapsedMillis
                    if (remaining > 0L) delay(remaining)
                }
            }
            try {
                request()
            } finally {
                lastFinishedNanos = System.nanoTime()
            }
        }
}