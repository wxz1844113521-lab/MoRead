package com.mozhi.reader.core.illustration.automation

/**
 * Resolves the unified per-chapter shot cap.
 * A null result keeps the caller's native unlimited behavior.
 */
fun resolveChapterShotLimit(
    maxShotsPerChapter: Int,
    chapterLength: Int,
    fallbackPolicy: IllustrationAutomationPolicy
): Int? = when {
    maxShotsPerChapter == -1 -> null
    maxShotsPerChapter > 0 -> maxShotsPerChapter.coerceIn(1, 20)
    else -> when (fallbackPolicy.density) {
        IllustrationDensity.MINIMAL -> 2
        IllustrationDensity.STANDARD -> 4
        IllustrationDensity.RICH -> 8
        IllustrationDensity.COMIC -> 10
        IllustrationDensity.ADAPTIVE -> (chapterLength.coerceAtLeast(0) / 1200).coerceIn(2, 5)
        IllustrationDensity.CUSTOM -> fallbackPolicy.customImageCount.coerceIn(1, 20)
    }
}
