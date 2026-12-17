package com.mozhi.reader.feature.reader

import com.mozhi.reader.ai.lorebook.LoreMatcher
import com.mozhi.reader.core.epub.EpubTextExtractor
import com.mozhi.reader.ai.lorebook.VisualLoreInput

/**
 * Builds extraction input from a displayed chapter body and the selected UTF-16 range.
 * The preceding window comes from [LoreMatcher.windowBefore] so pronoun resolution matches the
 * same matcher used by the visual lorebook pipeline.
 */
internal fun buildVisualLoreSelectionInput(
    body: String?,
    range: IntRange,
    selected: String = ""
): VisualLoreInput {
    val full = body.orEmpty()
    val start = range.first.coerceIn(0, full.length)
    val endExclusive = (range.last + 1).coerceIn(start, full.length)
    val fromBody = if (start < endExclusive) full.substring(start, endExclusive) else ""
    val rawSelection = fromBody.ifBlank { selected }
    val window = if (full.isNotEmpty() && start > 0) {
        LoreMatcher.windowBefore(full, start)
    } else {
        ""
    }
    return VisualLoreInput(
        selection = rawSelection.replace('\uFFFC'.toString(), EpubTextExtractor.IMAGE_PLACEHOLDER).trim(),
        window = window.replace('\uFFFC'.toString(), EpubTextExtractor.IMAGE_PLACEHOLDER).trim()
    )
}

/** Builds extraction input from the current chapter text (falling back to the current page text). */
internal fun buildVisualLoreChapterInput(body: String?, fallbackPage: String = ""): VisualLoreInput {
    val chapter = body.orEmpty().replace('\uFFFC'.toString(), " ").trim()
    val text = chapter.ifBlank { fallbackPage.replace('\uFFFC'.toString(), " ").trim() }
    return VisualLoreInput(selection = text, window = "")
}

internal fun ReaderViewModel.visualLoreInputForSelection(
    chapterIndex: Int,
    range: IntRange,
    selected: String = ""
): VisualLoreInput = buildVisualLoreSelectionInput(contentController.chapterBody(chapterIndex), range, selected)

internal fun ReaderViewModel.visualLoreInputForChapter(chapterIndex: Int): VisualLoreInput =
    buildVisualLoreChapterInput(contentController.chapterBody(chapterIndex), currentPageText())