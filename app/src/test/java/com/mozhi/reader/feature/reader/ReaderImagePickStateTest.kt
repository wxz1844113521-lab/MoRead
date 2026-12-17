package com.mozhi.reader.feature.reader

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderImagePickStateTest {
    @Test
    fun paragraphTapsKeepOnlyChosenParagraphsInSelectionOrderAndUseFirstAnchor() = runTest {
        val body = "first paragraph\n\nsecond paragraph\n\nthird paragraph"
        val first = 0..14
        val third = 35..49
        val viewModel = sourceReader(body)
        val state = ReaderImagePickState()
        state.start(paragraph = true)
        state.select(chapter = 2, range = third)
        state.select(chapter = 2, range = first)

        val entry = state.complete(viewModel)!!

        assertEquals("third paragraph\n\nfirst paragraph", entry.passages.joinToString("\n\n") { it.text })
        assertEquals(35, entry.passages.first().startOffset)
        assertEquals("anchor:35:49", entry.passages.first().stableAnchorJson)
        assertEquals(2, entry.chapterIndex)
        coVerify(exactly = 1) { viewModel.sourceSelectionForDisplayed(2, first) }
        coVerify(exactly = 1) { viewModel.sourceSelectionForDisplayed(2, third) }
        coVerify(exactly = 2) { viewModel.sourceSelectionForDisplayed(any(), any()) }
        assertFalse(state.active)
    }

    @Test
    fun tappingSelectedParagraphAgainCancelsOnlyThatParagraph() = runTest {
        val viewModel = sourceReader("first\n\nsecond\n\nthird")
        val state = ReaderImagePickState()
        state.start(paragraph = true)
        state.select(0, 0..4)
        state.select(0, 15..19)
        state.select(0, 0..4)
        assertEquals("third", state.complete(viewModel)!!.passages.single().text)
        coVerify(exactly = 0) { viewModel.sourceSelectionForDisplayed(0, 0..4) }
    }

    @Test
    fun cancellingTheLastParagraphLeavesPickModeActiveWithoutSource() = runTest {
        val viewModel = sourceReader("paragraph")
        val state = ReaderImagePickState()
        state.start(paragraph = true)
        state.select(1, 0..8)
        state.select(1, 0..8)
        assertTrue(state.active)
        assertNull(state.complete(viewModel))
        coVerify(exactly = 0) { viewModel.sourceSelectionForDisplayed(any(), any()) }
    }

    @Test
    fun wordTapsContinueToExtendOneRangeAndNewChapterStartsOver() = runTest {
        val viewModel = sourceReader("0123456789abcdefghij")
        val state = ReaderImagePickState()
        state.start(paragraph = false)
        state.select(0, 9..10)
        state.select(0, 2..3)
        assertEquals("23456789a", state.complete(viewModel)!!.passages.single().text)
        state.start(paragraph = true)
        state.select(0, 0..2)
        state.select(1, 15..18)
        assertEquals("fghi", state.complete(viewModel)!!.passages.single().text)
        coVerify(exactly = 1) { viewModel.sourceSelectionForDisplayed(0, 2..10) }
        coVerify(exactly = 1) { viewModel.sourceSelectionForDisplayed(1, 15..18) }
    }

    @Test
    fun togglingModeStartsANewSessionAndCancelClearsTheSelection() {
        val state = ReaderImagePickState()
        state.start(paragraph = false)
        val firstSession = state.session
        state.select(chapter = 1, range = 8..8)

        state.start(paragraph = true)
        assertTrue(state.session > firstSession)
        assertTrue(state.active)
        assertTrue(state.paragraph)
        assertTrue(state.ranges.isEmpty())

        state.cancel()
        assertFalse(state.active)
        assertTrue(state.ranges.isEmpty())
        assertEquals(-1, state.chapter)
    }

    @Test
    fun cancellingWhileSourceIsLoadingDoesNotReopenOrSubmitTheOldSelection() = runTest {
        val pending = CompletableDeferred<ReaderSourceSelection>()
        val reader = mockk<ReaderViewModel>()
        coEvery { reader.sourceSelectionForDisplayed(any(), any()) } coAnswers { pending.await() }
        val state = ReaderImagePickState().apply { start(paragraph = true); select(0, 0..4) }
        val completion = async { state.complete(reader) }
        yield()
        state.cancel()
        state.start(paragraph = true)
        state.select(0, 7..11)
        pending.complete(ReaderSourceSelection(0, 5, "first", "first-anchor"))
        assertNull(completion.await())
        assertTrue(state.active)
        assertEquals(listOf(7..11), state.ranges)
    }

    @Test
    fun emptyRangesAreIgnored() {
        val state = ReaderImagePickState()
        state.start()
        state.select(chapter = 1, range = IntRange.EMPTY)
        assertTrue(state.ranges.isEmpty())
    }

    private suspend fun ReaderImagePickState.complete(viewModel: ReaderViewModel): ReaderIllustrationRequest? =
        completeIllustration(bookId = 1) { chapter, ranges ->
            val selections = ranges.map { range ->
                viewModel.sourceSelectionForDisplayed(chapter, range) ?: return@completeIllustration null
            }
            ReaderIllustrationRequest(1, chapter, selections.mapIndexed { index, selection ->
                ReaderIllustrationPassage("passage-$index", selection.start, selection.end,
                    selection.text, selection.textAnchorJson)
            })
        }

    private fun sourceReader(body: String): ReaderViewModel = mockk<ReaderViewModel>().also { reader ->
        coEvery { reader.sourceSelectionForDisplayed(any(), any()) } answers {
            val range = secondArg<IntRange>()
            ReaderSourceSelection(range.first, range.last + 1,
                body.substring(range.first, range.last + 1), "anchor:${range.first}:${range.last}")
        }
    }
}