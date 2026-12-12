package com.mozhi.reader.feature.reader

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.mozhi.reader.core.speech.SentenceSegmenter
import com.mozhi.reader.feature.reader.engine.SelectionRect
import com.mozhi.reader.feature.reader.engine.TextPage
import com.mozhi.reader.feature.reader.engine.frameToPhysical
import com.mozhi.reader.feature.reader.engine.selectionRects

/** Use the whole source paragraph so either page of a split paragraph toggles the same range. */
internal fun imagePickParagraphRange(body: String, offset: Int): IntRange? {
    val spans = SentenceSegmenter.segmentParagraphs(body, maxChars = Int.MAX_VALUE)
    val span = spans.firstOrNull { offset in it.start until it.end }
        ?: spans.minByOrNull { kotlin.math.abs(it.start - offset) }
        ?: return null
    return span.start..(span.end - 1)
}

internal fun TextPage.imagePickSelectionRects(chapterIndex: Int, state: ReaderImagePickState): List<SelectionRect> =
    if (!state.active || chapterIndex != state.chapter) emptyList()
    else state.ranges.flatMap { selectionRects(it) }.map { frameToPhysical(it) }

internal fun ReaderImagePickState.drawHighlight(scope: DrawScope, palette: ReaderPalette, holder: ReaderPaneHolder) {
    for ((laid, origin) in holder.visiblePages()) {
        drawImagePickRects(scope, palette, laid.page.imagePickSelectionRects(laid.chapterIndex, this), origin)
    }
}

internal fun ReaderImagePickState.drawHighlight(scope: DrawScope, palette: ReaderPalette, holder: ScrollPaneHolder) {
    for (visible in holder.visiblePages(chapter)) {
        drawImagePickRects(scope, palette, visible.page.imagePickSelectionRects(chapter, this), visible.origin)
    }
}

private fun drawImagePickRects(scope: DrawScope, palette: ReaderPalette, rects: List<SelectionRect>, origin: Offset) {
    val color = palette.accent.copy(alpha = if (palette.isDark) 0.18f else 0.30f)
    for (rect in rects) scope.drawRect(
        color = color,
        topLeft = origin + Offset(rect.left, rect.top),
        size = Size(rect.right - rect.left, rect.bottom - rect.top)
    )
}
