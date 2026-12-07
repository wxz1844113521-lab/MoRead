package com.mozhi.reader.feature.reader.render

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import com.mozhi.reader.core.datastore.ReaderSettings
import com.mozhi.reader.core.datastore.ReaderTheme
import com.mozhi.reader.feature.reader.engine.*
import com.mozhi.reader.feature.reader.readerPalette
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NovelOverlayRenderingTest {
    private val settings = ReaderSettings(theme = ReaderTheme.PAPER, showHeader = false, showFooter = false,
        firstLineIndentEm = 0f, textJustification = false)
    private val style = ReaderPageStyle.resolve(settings,
        readerPalette(ReaderTheme.PAPER, false, Color(0xff9c764b)), Density(2f), 820, 1420, 0f, 0f)
    private val body = "清晨，她打开书，坐在窗前静静阅读。\n雨落在屋檐上，远处传来了钟声。"

    @Test fun pageTopPlaceLabelDoesNotPaintOverBodyText() {
        val chapter = ChapterTypesetter(style.spec.copy(titleTopSpacing = 0f), style.measure).typeset(0, "", body)
        val page = RenderPage.Laid(0, "", 0, chapter.pageCount, chapter.pages.first())
        val plain = draw(page)
        val marked = draw(page, places = listOf(ReaderNovelPlaceMark(0, 0, "图书馆", "清晨")))
        try {
            assertEquals("a page-top label must be omitted when there is no free line above it", 0,
                differences(plain, marked, 0, plain.height))
        } finally { plain.recycle(); marked.recycle() }
    }

    @Test fun pageTopSpeakerLabelDoesNotPaintOverBodyText() {
        val chapter = ChapterTypesetter(style.spec.copy(titleTopSpacing = 0f), style.measure).typeset(0, "", body)
        val page = RenderPage.Laid(0, "", 0, chapter.pageCount, chapter.pages.first())
        val mark = ReaderNovelQuoteMark(0, 0, 8, "读者", "平静")
        // Both bitmaps retain the intended quote underline; only the optional label differs.
        val plain = draw(page, quotes = listOf(mark.copy(speaker = "", face = "")))
        val marked = draw(page, quotes = listOf(mark))
        try { assertEquals(0, differences(plain, marked, 0, plain.height)) }
        finally { plain.recycle(); marked.recycle() }
    }

    @Test fun placeLabelStillAppearsWhenTheParagraphGapHasRoom() {
        val chapter = ChapterTypesetter(style.spec.copy(titleTopSpacing = 0f,
            paragraphSpacing = style.contentSizePx * 2f), style.measure).typeset(0, "", body)
        val page = RenderPage.Laid(0, "", 0, chapter.pageCount, chapter.pages.first())
        val plain = draw(page)
        val marked = draw(page, places = listOf(ReaderNovelPlaceMark(0, body.indexOf('\n') + 1, "图书馆", "清晨")))
        try {
            assertTrue("the label should remain visible in a sufficiently large paragraph gap",
                differences(plain, marked, 0, plain.height) > 0)
            page.page.lines.forEach { line ->
                assertEquals("label ink overlaps a body row", 0,
                    differences(plain, marked, line.lineTop.toInt(), kotlin.math.ceil(line.lineBottom).toInt()))
            }
        } finally { plain.recycle(); marked.recycle() }
    }

    @Test fun speakerLabelAppearsInTheGapWithoutOverlappingBody() {
        val chapter = ChapterTypesetter(style.spec.copy(titleTopSpacing = 0f,
            paragraphSpacing = style.contentSizePx * 2f), style.measure).typeset(0, "", body)
        val page = RenderPage.Laid(0, "", 0, chapter.pageCount, chapter.pages.first())
        val start = body.indexOf('\n') + 1
        val mark = ReaderNovelQuoteMark(0, start, start + 4, "读者", "平静")
        // Both bitmaps keep the quote underline; only the speaker label may differ.
        val plain = draw(page, quotes = listOf(mark.copy(speaker = "", face = "")))
        val marked = draw(page, quotes = listOf(mark))
        try {
            assertTrue("the speaker label should stay visible in a large paragraph gap",
                differences(plain, marked, 0, plain.height) > 0)
            page.page.lines.forEach { line ->
                assertEquals("speaker label ink overlaps a body row", 0,
                    differences(plain, marked, line.lineTop.toInt(), kotlin.math.ceil(line.lineBottom).toInt()))
            }
        } finally { plain.recycle(); marked.recycle() }
    }

    private fun draw(page: RenderPage.Laid, places: List<ReaderNovelPlaceMark> = emptyList(),
        quotes: List<ReaderNovelQuoteMark> = emptyList()): Bitmap {
        val bitmap = Bitmap.createBitmap(style.viewWidth, style.viewHeight, Bitmap.Config.ARGB_8888)
        val renderer = PageBitmapRenderer(style)
        try { renderer.drawContent(Canvas(bitmap), page, emptyList(), novelPlaces = places,
            novelQuotes = quotes, drawPageBackground = false) }
        finally { renderer.release() }
        return bitmap
    }

    private fun differences(a: Bitmap, b: Bitmap, top: Int, bottom: Int): Int {
        var count = 0
        for (y in top.coerceAtLeast(0) until bottom.coerceAtMost(a.height)) {
            for (x in 0 until a.width) if (a.getPixel(x, y) != b.getPixel(x, y)) count++
        }
        return count
    }
}
