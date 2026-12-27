package com.mozhi.reader.core.illustration.automation

import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred

/** Priority tag carried by single-shot image generation requests. */
data class ImagePriorityRequest(
    val isCurrentOrigin: Boolean,
    val chapterIndex: Int,
    val bookId: Long = 0L
)

/**
 * Process-wide dynamic priority permit pool for image generation slots.
 *
 * Scheduling order is re-evaluated on every grant using the latest registered current chapter
 * for each `bookId`:
 * 1. Effective current chapter (`CURRENT` always beats `PREGENERATE`, even after page turns);
 * 2. Ascending `chapterIndex` within the same tier;
 * 3. FIFO sequence number within the same chapter.
 *
 * Fast-lane reservation: while a book has an active `CURRENT` chapter (planning or drawing),
 * `PREGENERATE` requests may occupy at most `1` slot when `maxPermits >= 2` (leaving the remaining
 * `maxPermits - 1` slots exclusively for `CURRENT`), and `0` slots when `maxPermits == 1` (waiting
 * until `CURRENT` completes/fails/cancels). All active registrations must be unregistered in
 * `finally`, waking queued waiters with zero deadlock risk.
 */
class ChapterImagePriorityGate {
    private class SlotToken(
        val bookId: Long,
        val chapterIndex: Int
    )

    private class Waiter(
        val bookId: Long,
        val isCurrentOrigin: Boolean,
        val chapterIndex: Int,
        val sequence: Long,
        val token: SlotToken = SlotToken(bookId, chapterIndex),
        val deferred: CompletableDeferred<Unit> = CompletableDeferred()
    )

    private val lock = Any()
    private val queue = mutableListOf<Waiter>()
    private val inFlightTokens = mutableListOf<SlotToken>()
    private val currentChapterByBook = mutableMapOf<Long, Int>()
    private val activeChaptersByBook = mutableMapOf<Long, MutableSet<Int>>()
    private val sequences = AtomicLong(0L)
    private var maxLimit = 1

    /** Snapshot of currently occupied slots (diagnostic / test use). */
    internal val activePermits: Int
        get() = synchronized(lock) { inFlightTokens.size }

    /** Updates the latest `CURRENT` reading chapter for [bookId] and re-evaluates queued waiters. */
    fun setCurrentChapter(bookId: Long, chapterIndex: Int?) {
        if (bookId <= 0L) return
        val toComplete = synchronized(lock) {
            currentChapterByBook[bookId] = if (chapterIndex == null || chapterIndex < 0) {
                NO_CURRENT_CHAPTER
            } else {
                chapterIndex
            }
            collectGrantedWaitersLocked()
        }
        toComplete.forEach { it.deferred.complete(Unit) }
    }

    /** Clears all tracked current/active chapter state for [bookId] and wakes queued waiters. */
    fun clearBook(bookId: Long) {
        if (bookId <= 0L) return
        val toComplete = synchronized(lock) {
            currentChapterByBook.remove(bookId)
            activeChaptersByBook.remove(bookId)
            collectGrantedWaitersLocked()
        }
        toComplete.forEach { it.deferred.complete(Unit) }
    }

    /** Marks [chapterIndex] as actively running (planning or drawing) for [bookId]. */
    fun registerActiveChapter(bookId: Long, chapterIndex: Int) {
        if (bookId <= 0L || chapterIndex < 0) return
        val toComplete = synchronized(lock) {
            activeChaptersByBook.getOrPut(bookId) { mutableSetOf() }.add(chapterIndex)
            collectGrantedWaitersLocked()
        }
        toComplete.forEach { it.deferred.complete(Unit) }
    }

    /** Unmarks [chapterIndex] as actively running for [bookId] and wakes waiting requests. */
    fun unregisterActiveChapter(bookId: Long, chapterIndex: Int) {
        if (bookId <= 0L || chapterIndex < 0) return
        val toComplete = synchronized(lock) {
            val active = activeChaptersByBook[bookId]
            if (active != null) {
                active.remove(chapterIndex)
                if (active.isEmpty()) activeChaptersByBook.remove(bookId)
            }
            collectGrantedWaitersLocked()
        }
        toComplete.forEach { it.deferred.complete(Unit) }
    }

    /** Convenience helper: sets [chapterIndex] as `CURRENT` and marks it active for [bookId]. */
    fun registerCurrentChapterActive(bookId: Long, chapterIndex: Int) {
        if (bookId <= 0L || chapterIndex < 0) return
        val toComplete = synchronized(lock) {
            currentChapterByBook[bookId] = chapterIndex
            activeChaptersByBook.getOrPut(bookId) { mutableSetOf() }.add(chapterIndex)
            collectGrantedWaitersLocked()
        }
        toComplete.forEach { it.deferred.complete(Unit) }
    }

    /** Convenience helper: unmarks [chapterIndex] active and wakes waiting `PREGENERATE` requests. */
    fun unregisterCurrentChapterActive(bookId: Long, chapterIndex: Int) {
        unregisterActiveChapter(bookId, chapterIndex)
    }

    suspend fun <T> withPermit(
        maxPermits: Int,
        request: ImagePriorityRequest,
        block: suspend () -> T
    ): T = withPermitInternal(
        maxPermits = maxPermits,
        bookId = request.bookId,
        isCurrentOrigin = request.isCurrentOrigin,
        chapterIndex = request.chapterIndex,
        block = block
    )

    suspend fun <T> withPermit(
        maxPermits: Int,
        isCurrentOrigin: Boolean,
        chapterIndex: Int,
        block: suspend () -> T
    ): T = withPermitInternal(
        maxPermits = maxPermits,
        bookId = 0L,
        isCurrentOrigin = isCurrentOrigin,
        chapterIndex = chapterIndex,
        block = block
    )

    private suspend fun <T> withPermitInternal(
        maxPermits: Int,
        bookId: Long,
        isCurrentOrigin: Boolean,
        chapterIndex: Int,
        block: suspend () -> T
    ): T {
        val waiter = Waiter(bookId, isCurrentOrigin, chapterIndex, sequences.incrementAndGet())
        val mustWait = enqueueAndDrain(maxPermits, waiter)
        if (mustWait) {
            try {
                waiter.deferred.await()
            } catch (cancelled: CancellationException) {
                val removed = synchronized(lock) { queue.remove(waiter) }
                if (!removed) {
                    // Already granted and popped before cancellation propagated.
                    release(waiter.token)
                }
                throw cancelled
            }
        }
        return try {
            block()
        } finally {
            release(waiter.token)
        }
    }

    private fun enqueueAndDrain(maxPermits: Int, waiter: Waiter): Boolean {
        val granted: List<Waiter> = synchronized(lock) {
            maxLimit = maxPermits.coerceIn(1, MAX_PERMITS_CAP)
            queue.add(waiter)
            collectGrantedWaitersLocked()
        }
        granted.forEach { it.deferred.complete(Unit) }
        return waiter !in granted
    }

    private fun release(token: SlotToken) {
        val granted = synchronized(lock) {
            inFlightTokens.remove(token)
            collectGrantedWaitersLocked()
        }
        granted.forEach { it.deferred.complete(Unit) }
    }

    private fun effectiveIsCurrentLocked(waiter: Waiter): Boolean {
        if (waiter.bookId > 0L && currentChapterByBook.containsKey(waiter.bookId)) {
            return waiter.chapterIndex == currentChapterByBook[waiter.bookId]
        }
        return waiter.isCurrentOrigin
    }

    private fun hasActiveCurrentLocked(bookId: Long): Boolean {
        val currentIdx = currentChapterByBook[bookId] ?: return false
        if (currentIdx == NO_CURRENT_CHAPTER) return false
        return currentIdx in activeChaptersByBook[bookId].orEmpty()
    }

    private fun pregenInFlightForBookLocked(bookId: Long): Int {
        val currentIdx = currentChapterByBook[bookId]
        return inFlightTokens.count { it.bookId == bookId && it.chapterIndex != currentIdx }
    }

    private fun canGrantLocked(waiter: Waiter): Boolean {
        if (inFlightTokens.size >= maxLimit) return false
        if (effectiveIsCurrentLocked(waiter)) return true
        if (waiter.bookId > 0L && hasActiveCurrentLocked(waiter.bookId)) {
            val pregenAllowance = when {
                maxLimit <= 1 -> 0
                maxLimit >= 4 -> (maxLimit / 2).coerceAtLeast(1)
                else -> 1
            }
            return pregenInFlightForBookLocked(waiter.bookId) < pregenAllowance
        }
        return true
    }

    private fun collectGrantedWaitersLocked(): List<Waiter> {
        if (queue.isEmpty() || inFlightTokens.size >= maxLimit) return emptyList()
        queue.sortWith(
            compareBy<Waiter> { if (effectiveIsCurrentLocked(it)) 0 else 1 }
                .thenBy { it.chapterIndex }
                .thenBy { it.sequence }
        )
        val granted = mutableListOf<Waiter>()
        val iterator = queue.iterator()
        while (iterator.hasNext() && inFlightTokens.size < maxLimit) {
            val candidate = iterator.next()
            if (canGrantLocked(candidate)) {
                iterator.remove()
                inFlightTokens += candidate.token
                granted += candidate
            }
        }
        return granted
    }

    companion object {
        const val NO_CURRENT_CHAPTER = -1
        const val MAX_PERMITS_CAP = 12
        val shared = ChapterImagePriorityGate()
    }
}
