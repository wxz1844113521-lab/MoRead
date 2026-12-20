package com.mozhi.reader.feature.reader

/**
 * 追踪当前章节的自动配图入队与「过半提前预画下一章」状态，确保同一章内：
 * - 切章进入时只触发一次常规入队；
 * - 阅读进度跨过 [MID_CHAPTER_PREGENERATE_THRESHOLD] 时触发一次 `preferNextChapter = true` 预画，
 *   避免读者顺读时永远只等翻进下一章才开始画图，同时避免同章重复入队。
 */
internal class IllustrationAutomationMidChapterTracker(
    private val midChapterThreshold: Float = MID_CHAPTER_PREGENERATE_THRESHOLD
) {
    private var lastQueuedChapter: Int = -1
    private var lastPreGeneratedChapter: Int = -1

    fun shouldQueueOnEnter(chapterIndex: Int): Boolean =
        chapterIndex >= 0 && chapterIndex != lastQueuedChapter

    fun shouldPreGenerateNext(chapterIndex: Int, chapterProgress: Float): Boolean =
        chapterIndex >= 0 &&
            chapterProgress >= midChapterThreshold &&
            chapterIndex != lastPreGeneratedChapter

    fun markQueued(chapterIndex: Int, preferNextChapter: Boolean) {
        if (chapterIndex < 0) return
        lastQueuedChapter = chapterIndex
        if (preferNextChapter) {
            lastPreGeneratedChapter = chapterIndex
        }
    }

    fun resetChapter(chapterIndex: Int) {
        if (lastQueuedChapter == chapterIndex) lastQueuedChapter = -1
        if (lastPreGeneratedChapter == chapterIndex) lastPreGeneratedChapter = -1
    }

    fun reset() {
        lastQueuedChapter = -1
        lastPreGeneratedChapter = -1
    }

    companion object {
        const val MID_CHAPTER_PREGENERATE_THRESHOLD = 0.45f
    }
}
