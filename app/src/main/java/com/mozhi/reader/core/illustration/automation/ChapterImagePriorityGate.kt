package com.mozhi.reader.core.illustration.automation

import java.util.PriorityQueue
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred

/** Priority tag carried by single-shot image generation requests. */
data class ImagePriorityRequest(
    val isCurrentOrigin: Boolean,
    val chapterIndex: Int
)

/**
 * Process-wide priority permit pool for image generation slots.
 *
 * Scheduling order:
 * 1. [ImagePriorityRequest.isCurrentOrigin] (`CURRENT` always beats `PREGENERATE`);
 * 2. Ascending `chapterIndex` within the same origin tier;
 * 3. FIFO sequence number within the same chapter.
 *
 * Safe against cancellation: if a waiter is cancelled right as it is granted a slot, the slot is
 * immediately returned and forwarded to the next highest-priority waiter.
 */
class ChapterImagePriorityGate {
    private class Waiter(
        val isCurrentOrigin: Boolean,
        val chapterIndex: Int,
        val sequence: Long,
        val deferred: CompletableDeferred<Unit> = CompletableDeferred()
    ) : Comparable<Waiter> {
        override fun compareTo(other: Waiter): Int {
            val originCmp = compareValues(if (isCurrentOrigin) 0 else 1, if (other.isCurrentOrigin) 0 else 1)
            if (originCmp != 0) return originCmp
            val chapterCmp = compareValues(chapterIndex, other.chapterIndex)
            if (chapterCmp != 0) return chapterCmp
            return compareValues(sequence, other.sequence)
        }
    }

    private val lock = Any()
    private val queue = PriorityQueue<Waiter>()
    private val sequences = AtomicLong(0L)
    private var inFlight = 0
    private var maxLimit = 1

    /** Snapshot of currently occupied slots (diagnostic / test use). */
    internal val activePermits: Int
        get() = synchronized(lock) { inFlight }

    suspend fun <T> withPermit(
        maxPermits: Int,
        request: ImagePriorityRequest,
        block: suspend () -> T
    ): T = withPermit(
        maxPermits = maxPermits,
        isCurrentOrigin = request.isCurrentOrigin,
        chapterIndex = request.chapterIndex,
        block = block
    )

    suspend fun <T> withPermit(
        maxPermits: Int,
        isCurrentOrigin: Boolean,
        chapterIndex: Int,
        block: suspend () -> T
    ): T {
        val waiter = acquireOrEnqueue(maxPermits, isCurrentOrigin, chapterIndex)
        if (waiter != null) {
            try {
                waiter.deferred.await()
            } catch (cancelled: CancellationException) {
                val removed = synchronized(lock) { queue.remove(waiter) }
                if (!removed) {
                    // Already granted and popped before cancellation propagated.
                    release()
                }
                throw cancelled
            }
        }
        return try {
            block()
        } finally {
            release()
        }
    }

    private fun acquireOrEnqueue(
        maxPermits: Int,
        isCurrentOrigin: Boolean,
        chapterIndex: Int
    ): Waiter? {
        var waiterToWait: Waiter? = null
        val toComplete: List<Waiter> = synchronized(lock) {
            val clamped = maxPermits.coerceIn(1, 4)
            maxLimit = clamped
            if (inFlight < maxLimit && queue.isEmpty()) {
                inFlight++
                emptyList()
            } else {
                val waiter = Waiter(isCurrentOrigin, chapterIndex, sequences.incrementAndGet())
                queue.add(waiter)
                val granted = collectGrantedWaitersLocked()
                if (waiter !in granted) waiterToWait = waiter
                granted
            }
        }
        toComplete.forEach { it.deferred.complete(Unit) }
        return waiterToWait
    }

    private fun release() {
        val toComplete = synchronized(lock) {
            inFlight = (inFlight - 1).coerceAtLeast(0)
            collectGrantedWaitersLocked()
        }
        toComplete.forEach { it.deferred.complete(Unit) }
    }

    private fun collectGrantedWaitersLocked(): List<Waiter> {
        val granted = mutableListOf<Waiter>()
        while (inFlight < maxLimit) {
            val next = queue.poll() ?: break
            inFlight++
            granted += next
        }
        return granted
    }

    companion object {
        val shared = ChapterImagePriorityGate()
    }
}
