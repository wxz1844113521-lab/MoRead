package com.mozhi.reader.feature.illustrationautomation

/**
 * Thread-safe arbiter selecting the single foreground notification state during pipelined
 * multi-chapter execution. Always prefers the latest `CURRENT` reading chapter over `PREGENERATE`
 * chapters, falling back to ascending `chapterIndex` when no `CURRENT` chapter is active.
 */
internal class AutomationForegroundArbiter {
    private val lock = Any()
    private val activeStates = LinkedHashMap<Int, AutomationForegroundState>()
    private var currentChapterIndex: Int? = null
    private var lastEmitted: AutomationForegroundState? = null

    /** Updates the active `CURRENT` chapter index; returns the new state only if display changed. */
    fun updateCurrentChapter(chapterIndex: Int?): AutomationForegroundState? = synchronized(lock) {
        currentChapterIndex = chapterIndex?.takeIf { it >= 0 }
        selectChangedLocked()
    }

    /** Records a chapter's foreground state; returns it only if the winning display state changed. */
    fun report(state: AutomationForegroundState): AutomationForegroundState? = synchronized(lock) {
        activeStates[state.chapterIndex] = state
        selectChangedLocked()
    }

    /** Removes a finished chapter; returns the fallback winning state if it changed. */
    fun remove(chapterIndex: Int): AutomationForegroundState? = synchronized(lock) {
        activeStates.remove(chapterIndex)
        selectChangedLocked()
    }

    private fun selectChangedLocked(): AutomationForegroundState? {
        val winner = activeStates.values.minWithOrNull(
            compareBy<AutomationForegroundState> { if (it.chapterIndex == currentChapterIndex) 0 else 1 }
                .thenBy { it.chapterIndex }
        ) ?: run {
            lastEmitted = null
            return null
        }
        return if (winner == lastEmitted) null else winner.also { lastEmitted = it }
    }
}
