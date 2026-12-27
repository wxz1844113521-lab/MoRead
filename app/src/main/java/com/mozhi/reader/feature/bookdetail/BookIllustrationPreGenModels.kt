package com.mozhi.reader.feature.bookdetail

import androidx.annotation.StringRes
import com.mozhi.reader.core.illustration.automation.BookPreGenRunState
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustration.automation.IllustrationPreGenSettings
import com.mozhi.reader.core.illustration.automation.PreGenStopReason

/** Selectable image scheme option shown in the pre-gen sheet wheel picker. */
data class PreGenSchemeOption(
    val id: String,
    val name: String,
    val model: String = "",
    val inRotationPool: Boolean = false
)

/** Selectable ST director preset option shown in the pre-gen sheet wheel picker. */
data class PreGenStPresetOption(
    val id: String,
    val name: String
)

/** Selectable art-style preset option shown in the pre-gen sheet wheel picker. */
data class PreGenStyleOption(
    val id: String,
    val name: String,
    val note: String = ""
)

/** UI state rendered by [BookIllustrationPreGenCard] and [BookIllustrationPreGenSheet]. */
data class BookIllustrationPreGenUiState(
    val bookId: Long = 0L,
    val bookTitle: String = "",
    val totalChapters: Int = 0,
    val currentChapterIndex: Int = 0,
    val currentChapterTitle: String = "",
    val chapterTitles: Map<Int, String> = emptyMap(),
    val illustratedChapterCount: Int = 0,
    val settings: IllustrationPreGenSettings = IllustrationPreGenSettings(),
    val generatedToday: Int = 0,
    val isRunning: Boolean = false,
    val activeChapterIndex: Int? = null,
    val activeChapterTitle: String = "",
    val activeChapterIsDrawing: Boolean = false,
    val activeProgressFraction: Float? = null,
    val remainingChapters: Int = 0,
    val stopReason: PreGenStopReason? = null,
    val stopError: String = "",
    val isSubmitting: Boolean = false,
    val availableSchemes: List<PreGenSchemeOption> = emptyList(),
    val activeSchemeId: String? = null,
    val activeSchemeName: String = "",
    val rotationEnabled: Boolean = false,
    val rotationSchemeCount: Int = 0,
    val availableStPresets: List<PreGenStPresetOption> = emptyList(),
    val activeStPresetId: String? = null,
    val activeStPresetName: String = "",
    val availableStyles: List<PreGenStyleOption> = emptyList(),
    val activeStyleId: String? = null,
    val activeStyleName: String = ""
) {
    val activeDailyLimit: Int
        get() = settings.dailyImageLimit

    fun resolvedChapterCount(startChapterIndex: Int, requestedCount: Int): Int {
        if (totalChapters <= 0) return 0
        val safeStart = startChapterIndex.coerceIn(0, totalChapters - 1)
        val available = (totalChapters - safeStart).coerceAtLeast(0)
        return if (requestedCount == IllustrationPreGenSettings.REMAINING_BOOK) available
        else requestedCount.coerceIn(1, available.coerceAtLeast(1))
    }

    fun rangeEndChapterIndex(startChapterIndex: Int, requestedCount: Int): Int {
        if (totalChapters <= 0) return 0
        val safeStart = startChapterIndex.coerceIn(0, totalChapters - 1)
        val count = resolvedChapterCount(safeStart, requestedCount)
        return (safeStart + count - 1).coerceIn(safeStart, totalChapters - 1)
    }
}

sealed interface BookPreGenEvent {
    data class ShowMessageRes(@StringRes val resId: Int, val arg: Int? = null) : BookPreGenEvent
}

private val RESUME_REQUEUE_STATUSES = setOf(
    IllustrationAutomationTask.Status.PAUSED,
    IllustrationAutomationTask.Status.FAILED,
    IllustrationAutomationTask.Status.CANCELLED,
    IllustrationAutomationTask.Status.QUEUED
)

/**
 * Resolves the next `(startChapterIndex, chapterCount)` for resuming a stopped batch pre-generation
 * run by locating the first unfinished chapter inside the previous target range.
 */
internal fun resolvePreGenResumeRange(
    lastRun: BookPreGenRunState?,
    tasks: List<IllustrationAutomationTask>,
    illustratedChapters: Set<Int>,
    currentChapterIndex: Int,
    defaultChapterCount: Int,
    totalChapters: Int
): Pair<Int, Int> {
    if (totalChapters <= 0) return currentChapterIndex to defaultChapterCount
    if (lastRun == null || lastRun.targetChapters <= 0) {
        return currentChapterIndex to defaultChapterCount
    }
    val start = lastRun.startChapterIndex.coerceIn(0, totalChapters - 1)
    val end = (start + lastRun.targetChapters - 1).coerceIn(start, totalChapters - 1)
    val latestByChapter = tasks.groupBy { it.chapterIndex }.mapValues { (_, list) ->
        list.maxWithOrNull(compareBy<IllustrationAutomationTask> { it.updatedAt }.thenBy { it.createdAt })
    }
    val firstUnfinished = (start..end).firstOrNull { chapterIndex ->
        val task = latestByChapter[chapterIndex]
        val needsRetry = task != null && task.status in RESUME_REQUEUE_STATUSES
        val notDoneYet = task?.status != IllustrationAutomationTask.Status.COMPLETED &&
            chapterIndex !in illustratedChapters
        needsRetry || notDoneYet
    }
    return if (firstUnfinished != null) {
        firstUnfinished to (end - firstUnfinished + 1)
    } else {
        currentChapterIndex to defaultChapterCount
    }
}
