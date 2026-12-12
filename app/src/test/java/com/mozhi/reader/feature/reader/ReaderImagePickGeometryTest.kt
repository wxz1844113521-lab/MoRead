package com.mozhi.reader.feature.reader

import androidx.compose.ui.geometry.Offset
import com.mozhi.reader.feature.reader.engine.ChapterTypesetter
import com.mozhi.reader.feature.reader.engine.FakeMeasure
import com.mozhi.reader.feature.reader.engine.ReaderContentController
import com.mozhi.reader.feature.reader.engine.RenderPage
import com.mozhi.reader.feature.reader.engine.TextPage
import com.mozhi.reader.feature.reader.engine.TypesetSpec
import com.mozhi.reader.feature.reader.engine.selectionRects
import com.mozhi.reader.feature.reader.engine.textPosAtBodyOffset
import com.mozhi.reader.feature.reader.render.Leaf
import com.mozhi.reader.feature.reader.render.PageHit
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderImagePickGeometryTest {
    private val spec = TypesetSpec(
        visibleWidth = 100f, visibleHeight = 80f, contentLineStep = 25f, titleLineStep = 34f,
        paragraphSpacing = 9f, blankLineSpacing = 9f, titleTopSpacing = 0f, titleBottomSpacing = 0f
    )

    @Test
    fun bothPagedAndScrollingTapsOnDifferentPagesToggleTheSameWholeLongParagraph() {
        val body = "paragraph ".repeat(90).trimEnd()
        val pages = ChapterTypesetter(spec, FakeMeasure()).typeset(0, "", body).pages
        assertTrue(pages.size > 1)
        assertTrue(body.length > 400)
        val controller = mockk<ReaderContentController>()
        val pagedHolder = mockk<ReaderPaneHolder>()
        val scrollHolder = mockk<ScrollPaneHolder>()
        every { controller.chapterBody(0) } returns body
        every { scrollHolder.chapterBody(0) } returns body
        val paged = ReaderSelectionController(controller, pagedHolder) {}
        val scrolling = ScrollSelectionController(scrollHolder, {}, {})
        val pagedState = ReaderImagePickState().apply { start(paragraph = true) }
        val scrollState = ReaderImagePickState().apply { start(paragraph = true) }
        pages.take(2).forEachIndexed { index, page ->
            val point = pointOnText(page)
            val laid = RenderPage.Laid(0, "", index, pages.size, page)
            every { pagedHolder.hitAt(point) } returns PageHit(Leaf.LEFT, laid, point)
            every { scrollHolder.resolve(point) } returns ResolvedScrollPoint(0, index, page, point)
            assertTrue(paged.selectForImagePick(point, true, pagedState))
            assertTrue(scrolling.selectForImagePick(point, true, scrollState))
            if (index == 0) {
                assertEquals(listOf(body.indices), pagedState.ranges)
                assertEquals(pagedState.ranges, scrollState.ranges)
            }
        }
        assertTrue(pagedState.ranges.isEmpty())
        assertTrue(scrollState.ranges.isEmpty())
        assertTrue(pagedState.active)
        assertTrue(scrollState.active)
        assertNull(paged.active)
        assertNull(scrolling.active)
    }

    @Test
    fun pagedAndScrollControllersResolveEachTapWithoutExtendingThePreviousTap() {
        val body = "aaaaa\n\nbbbbb\n\nccccc"
        val page = ChapterTypesetter(spec.copy(visibleHeight = 500f), FakeMeasure()).typeset(0, "", body).pages.single()
        val controller = mockk<ReaderContentController>()
        val pagedHolder = mockk<ReaderPaneHolder>()
        val scrollHolder = mockk<ScrollPaneHolder>()
        every { controller.chapterBody(0) } returns body
        every { scrollHolder.chapterBody(0) } returns body
        val paged = ReaderSelectionController(controller, pagedHolder) {}
        val scrolling = ScrollSelectionController(scrollHolder, {}, {})
        val pagedState = ReaderImagePickState().apply { start(paragraph = true) }
        val scrollState = ReaderImagePickState().apply { start(paragraph = true) }
        for (offset in listOf(0, 14)) {
            val position = page.textPosAtBodyOffset(offset)!!
            val line = page.lines[position.lineIndex]
            val column = line.columns[position.columnIndex]
            val point = Offset((column.start + column.end) / 2, (line.lineTop + line.lineBottom) / 2)
            every { pagedHolder.hitAt(point) } returns PageHit(Leaf.LEFT, RenderPage.Laid(0, "", 0, 1, page), point)
            every { scrollHolder.resolve(point) } returns ResolvedScrollPoint(0, 0, page, point)
            assertTrue(paged.selectForImagePick(point, true, pagedState))
            assertTrue(scrolling.selectForImagePick(point, true, scrollState))
        }
        assertEquals(listOf(0..4, 14..18), pagedState.ranges)
        assertEquals(pagedState.ranges, scrollState.ranges)
    }

    @Test
    fun discreteHighlightsLeaveTheUnselectedMiddleParagraphClear() {
        val body = "aaaaa\n\nbbbbb\n\nccccc"
        val page = ChapterTypesetter(spec.copy(visibleHeight = 500f), FakeMeasure()).typeset(0, "", body).pages.single()
        val state = ReaderImagePickState().apply {
            start(paragraph = true)
            select(0, 0..4)
            select(0, 14..18)
        }
        val expected = page.selectionRects(0..4) + page.selectionRects(14..18)
        val middle = page.selectionRects(7..11)
        val actual = page.imagePickSelectionRects(0, state)
        assertFalse(expected.isEmpty())
        assertFalse(middle.isEmpty())
        assertEquals(expected, actual)
        assertTrue(actual.none { selected -> middle.any { skipped ->
            selected.left < skipped.right && selected.right > skipped.left &&
                selected.top < skipped.bottom && selected.bottom > skipped.top
        } })

        state.select(0, 0..4)
        assertEquals(page.selectionRects(14..18), page.imagePickSelectionRects(0, state))
        assertTrue(page.imagePickSelectionRects(1, state).isEmpty())
        state.cancel()
        assertTrue(page.imagePickSelectionRects(0, state).isEmpty())
    }

    @Test
    fun sameChapterHighlightSurvivesAcrossSeveralLaidPages() {
        val body = "paragraph ".repeat(90).trimEnd()
        val pages = ChapterTypesetter(spec, FakeMeasure()).typeset(0, "", body).pages
        val state = ReaderImagePickState().apply { start(paragraph = true); select(0, body.indices) }
        assertTrue(pages.size > 1)
        assertTrue(pages.all { it.imagePickSelectionRects(0, state).isNotEmpty() })
        state.select(0, imagePickParagraphRange(body, pages[1].chapterPosition)!!)
        assertTrue(pages.all { it.imagePickSelectionRects(0, state).isEmpty() })
    }

    private fun pointOnText(page: TextPage): Offset {
        val line = page.lines.first { it.charLength > 0 }
        val column = line.columns.first { it.sourceLength > 0 }
        return Offset((column.start + column.end) / 2, (line.lineTop + line.lineBottom) / 2)
    }
}
