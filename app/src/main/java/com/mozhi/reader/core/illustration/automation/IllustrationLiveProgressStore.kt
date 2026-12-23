package com.mozhi.reader.core.illustration.automation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class ChapterLiveStage {
    PREPARING,
    PLANNING,
    DRAWING,
    ADOPTING
}

data class ChapterIllustrationLiveProgress(
    val bookId: Long,
    val chapterIndex: Int,
    val stage: ChapterLiveStage,
    val floorCurrent: Int = 0,
    val floorTotal: Int = 0,
    val inFlightImages: Int = 0,
    val completedImages: Int = 0,
    val totalImages: Int = 0,
    val adoptedImages: Int = 0,
    val nsfwRouted: Boolean = false,
    val stageStartedAtMs: Long = 0L,
    val updatedAtMs: Long = 0L
) {
    fun elapsedSeconds(nowMs: Long = System.currentTimeMillis()): Long {
        if (stageStartedAtMs <= 0L) return 0L
        return ((nowMs - stageStartedAtMs) / 1000L).coerceAtLeast(0L)
    }
}

/**
 * In-memory live progress tracker for chapter illustration pipelines.
 * Zero database/Room writes; callers always clear entries inside `finally`.
 */
class ChapterLiveProgressTracker {
    private val mutable = MutableStateFlow<Map<Pair<Long, Int>, ChapterIllustrationLiveProgress>>(emptyMap())
    private val keysLock = Any()
    private val activeRequestKeys = mutableMapOf<Pair<Long, Int>, MutableSet<String>>()
    val state: StateFlow<Map<Pair<Long, Int>, ChapterIllustrationLiveProgress>> = mutable.asStateFlow()

    fun progressFor(bookId: Long, chapterIndex: Int): ChapterIllustrationLiveProgress? =
        mutable.value[bookId to chapterIndex]

    fun beginStage(
        bookId: Long,
        chapterIndex: Int,
        stage: ChapterLiveStage,
        floorCurrent: Int = 0,
        floorTotal: Int = 0,
        totalImages: Int = 0,
        nsfwRouted: Boolean? = null,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (bookId <= 0L || chapterIndex < 0) return
        val key = bookId to chapterIndex
        mutable.update { current ->
            val prev = current[key]
            val sameStage = prev?.stage == stage
            val next = ChapterIllustrationLiveProgress(
                bookId = bookId,
                chapterIndex = chapterIndex,
                stage = stage,
                floorCurrent = if (floorCurrent > 0) floorCurrent else (prev?.floorCurrent ?: 0),
                floorTotal = if (floorTotal > 0) floorTotal else (prev?.floorTotal ?: 0),
                inFlightImages = prev?.inFlightImages ?: 0,
                completedImages = prev?.completedImages ?: 0,
                totalImages = maxOf(totalImages, prev?.totalImages ?: 0),
                adoptedImages = prev?.adoptedImages ?: 0,
                nsfwRouted = nsfwRouted ?: (prev?.nsfwRouted ?: false),
                stageStartedAtMs = if (sameStage && prev.stageStartedAtMs > 0L) prev.stageStartedAtMs else nowMs,
                updatedAtMs = nowMs
            )
            current + (key to next)
        }
    }

    fun updateFloor(
        bookId: Long,
        chapterIndex: Int,
        floorCurrent: Int,
        floorTotal: Int,
        nsfwRouted: Boolean? = null,
        nowMs: Long = System.currentTimeMillis()
    ) {
        beginStage(
            bookId = bookId,
            chapterIndex = chapterIndex,
            stage = ChapterLiveStage.PLANNING,
            floorCurrent = floorCurrent,
            floorTotal = floorTotal,
            nsfwRouted = nsfwRouted,
            nowMs = nowMs
        )
    }

    fun imageRequestStarted(
        bookId: Long,
        chapterIndex: Int,
        count: Int = 1,
        totalHint: Int = 0,
        nowMs: Long = System.currentTimeMillis(),
        requestKey: String = ""
    ) {
        if (bookId <= 0L || chapterIndex < 0) return
        val key = bookId to chapterIndex
        val increment = if (requestKey.isNotBlank()) {
            val added = synchronized(keysLock) {
                activeRequestKeys.getOrPut(key) { mutableSetOf() }.add(requestKey)
            }
            if (added) count.coerceAtLeast(1) else 0
        } else {
            count.coerceAtLeast(1)
        }
        mutable.update { current ->
            val prev = current[key]
            val sameStage = prev?.stage == ChapterLiveStage.DRAWING
            val next = (prev ?: ChapterIllustrationLiveProgress(
                bookId = bookId,
                chapterIndex = chapterIndex,
                stage = ChapterLiveStage.DRAWING,
                stageStartedAtMs = nowMs,
                updatedAtMs = nowMs
            )).copy(
                stage = ChapterLiveStage.DRAWING,
                inFlightImages = ((prev?.inFlightImages ?: 0) + increment),
                totalImages = maxOf(totalHint, prev?.totalImages ?: 0),
                stageStartedAtMs = if (sameStage && prev.stageStartedAtMs > 0L) prev.stageStartedAtMs else nowMs,
                updatedAtMs = nowMs
            )
            current + (key to next)
        }
    }

    fun imageRequestFinished(
        bookId: Long,
        chapterIndex: Int,
        count: Int = 1,
        nowMs: Long = System.currentTimeMillis(),
        requestKey: String = ""
    ) {
        if (bookId <= 0L || chapterIndex < 0) return
        val key = bookId to chapterIndex
        val decrement = if (requestKey.isNotBlank()) {
            val removed = synchronized(keysLock) {
                val set = activeRequestKeys[key] ?: return@synchronized false
                val ok = set.remove(requestKey)
                if (set.isEmpty()) activeRequestKeys.remove(key)
                ok
            }
            if (removed) count.coerceAtLeast(1) else 0
        } else {
            count.coerceAtLeast(1)
        }
        if (decrement <= 0) return
        mutable.update { current ->
            val prev = current[key] ?: return@update current
            val next = prev.copy(
                inFlightImages = (prev.inFlightImages - decrement).coerceAtLeast(0),
                updatedAtMs = nowMs
            )
            current + (key to next)
        }
    }

    fun updateCounts(
        bookId: Long,
        chapterIndex: Int,
        completedImages: Int? = null,
        totalImages: Int? = null,
        adoptedImages: Int? = null,
        stage: ChapterLiveStage? = null,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (bookId <= 0L || chapterIndex < 0) return
        val key = bookId to chapterIndex
        mutable.update { current ->
            val prev = current[key] ?: ChapterIllustrationLiveProgress(
                bookId = bookId,
                chapterIndex = chapterIndex,
                stage = stage ?: ChapterLiveStage.DRAWING,
                stageStartedAtMs = nowMs,
                updatedAtMs = nowMs
            )
            val targetStage = stage ?: prev.stage
            val sameStage = targetStage == prev.stage
            val next = prev.copy(
                stage = targetStage,
                completedImages = completedImages?.let { maxOf(it, prev.completedImages) } ?: prev.completedImages,
                totalImages = totalImages?.let { maxOf(it, prev.totalImages) } ?: prev.totalImages,
                adoptedImages = adoptedImages?.let { maxOf(it, prev.adoptedImages) } ?: prev.adoptedImages,
                stageStartedAtMs = if (sameStage && prev.stageStartedAtMs > 0L) prev.stageStartedAtMs else nowMs,
                updatedAtMs = nowMs
            )
            current + (key to next)
        }
    }

    fun clear(bookId: Long, chapterIndex: Int) {
        val key = bookId to chapterIndex
        synchronized(keysLock) { activeRequestKeys.remove(key) }
        mutable.update { current ->
            if (key !in current) current else current - key
        }
    }

    fun clearAll() {
        synchronized(keysLock) { activeRequestKeys.clear() }
        mutable.value = emptyMap()
    }
}

object IllustrationLiveProgressStore {
    val shared = ChapterLiveProgressTracker()
    val state: StateFlow<Map<Pair<Long, Int>, ChapterIllustrationLiveProgress>>
        get() = shared.state

    fun progressFor(bookId: Long, chapterIndex: Int): ChapterIllustrationLiveProgress? =
        shared.progressFor(bookId, chapterIndex)

    fun beginStage(
        bookId: Long,
        chapterIndex: Int,
        stage: ChapterLiveStage,
        floorCurrent: Int = 0,
        floorTotal: Int = 0,
        totalImages: Int = 0,
        nsfwRouted: Boolean? = null,
        nowMs: Long = System.currentTimeMillis()
    ) = shared.beginStage(bookId, chapterIndex, stage, floorCurrent, floorTotal, totalImages, nsfwRouted, nowMs)

    fun updateFloor(
        bookId: Long,
        chapterIndex: Int,
        floorCurrent: Int,
        floorTotal: Int,
        nsfwRouted: Boolean? = null,
        nowMs: Long = System.currentTimeMillis()
    ) = shared.updateFloor(bookId, chapterIndex, floorCurrent, floorTotal, nsfwRouted, nowMs)

    fun imageRequestStarted(
        bookId: Long,
        chapterIndex: Int,
        count: Int = 1,
        totalHint: Int = 0,
        nowMs: Long = System.currentTimeMillis(),
        requestKey: String = ""
    ) = shared.imageRequestStarted(bookId, chapterIndex, count, totalHint, nowMs, requestKey)

    fun imageRequestFinished(
        bookId: Long,
        chapterIndex: Int,
        count: Int = 1,
        nowMs: Long = System.currentTimeMillis(),
        requestKey: String = ""
    ) = shared.imageRequestFinished(bookId, chapterIndex, count, nowMs, requestKey)

    fun updateCounts(
        bookId: Long,
        chapterIndex: Int,
        completedImages: Int? = null,
        totalImages: Int? = null,
        adoptedImages: Int? = null,
        stage: ChapterLiveStage? = null,
        nowMs: Long = System.currentTimeMillis()
    ) = shared.updateCounts(bookId, chapterIndex, completedImages, totalImages, adoptedImages, stage, nowMs)

    fun clear(bookId: Long, chapterIndex: Int) = shared.clear(bookId, chapterIndex)
}
