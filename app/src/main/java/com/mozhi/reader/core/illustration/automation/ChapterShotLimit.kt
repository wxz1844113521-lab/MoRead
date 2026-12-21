package com.mozhi.reader.core.illustration.automation

/**
 * Resolves the unified per-chapter shot cap.
 * A null result keeps the caller's native unlimited behavior.
 */
fun resolveChapterShotLimit(
    maxShotsPerChapter: Int,
    chapterLength: Int,
    @Suppress("UNUSED_PARAMETER") fallbackPolicy: IllustrationAutomationPolicy
): Int? = when {
    maxShotsPerChapter == -1 -> null
    maxShotsPerChapter > 0 -> maxShotsPerChapter.coerceIn(1, 20)
    else -> (chapterLength.coerceAtLeast(0) / 1200).coerceIn(2, 5)
}
