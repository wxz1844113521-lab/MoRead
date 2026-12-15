package com.mozhi.reader.feature.reader

import com.mozhi.reader.core.datastore.ChineseConversionMode
import com.mozhi.reader.core.library.ReaderTextAnchorCodec
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderIllustrationSelectionTest {
    @Test
    fun manualOrderAndUtf16RangesRemainDiscreteAndAnchorsUseOriginalText() = runTest {
        val body = "甲🙂乙\n未选内容\n第三段"
        val state = ReaderImagePickState().apply {
            start(paragraph = true)
            select(2, 10..12)
            select(2, 0..3)
        }
        val request = state.completeIllustration(90) { chapter, ranges ->
            resolveReaderIllustrationSelection(90, chapter, ranges, { body }) { range ->
                ReaderSourceSelection(range.first, range.last + 1,
                    body.substring(range.first, range.last + 1), "display-converted-anchor")
            }
        }!!
        assertEquals(listOf("第三段", "甲🙂乙"), request.passages.map { it.text })
        assertEquals(listOf(10, 0), request.passages.map { it.startOffset })
        assertEquals(listOf(13, 4), request.passages.map { it.endOffset })
        assertTrue(request.passages.map { it.id }.distinct().size == 2)
        request.passages.forEach { passage ->
            val anchor = ReaderTextAnchorCodec.decode(passage.stableAnchorJson)!!
            assertEquals(ChineseConversionMode.OFF, anchor.mode)
            assertEquals(passage.text, anchor.quote)
        }
        assertFalse(state.active)
    }

    @Test
    fun noSelectionAndChangedSourceAreNeverAuthorized() = runTest {
        assertNull(resolveReaderIllustrationSelection(1, 0, emptyList(), { "abc" }) { error("must not resolve") })
        var body = "abc"
        assertNull(resolveReaderIllustrationSelection(1, 0, listOf(0..1), { body }) {
            body = "changed"
            ReaderSourceSelection(0, 2, "ab", "old-anchor")
        })
        assertNull(resolveReaderIllustrationSelection(1, 0, listOf(0..1), { "abc" }) {
            ReaderSourceSelection(0, 2, "wrong", "old-anchor")
        })
    }

    @Test
    fun cancelledSelectionDoesNotReopenAfterSuspendedResolution() = runTest {
        val deferred = CompletableDeferred<ReaderIllustrationRequest?>()
        val state = ReaderImagePickState().apply { start(paragraph = true); select(0, 0..2) }
        val completed = async { state.completeIllustration(1) { _, _ -> deferred.await() } }
        yield()
        state.cancel()
        state.start(paragraph = true)
        state.select(0, 7..9)
        deferred.complete(ReaderIllustrationRequest(1, 0, listOf(
            ReaderIllustrationPassage("old", 0, 3, "old", "old-anchor")
        )))
        assertNull(completed.await())
        assertTrue(state.active)
        assertEquals(listOf(7..9), state.ranges)
    }

    @Test
    fun removingAndReaddingAParagraphMovesItToTheEndOfTheChosenOrder() {
        val state = ReaderImagePickState().apply { start(paragraph = true) }
        state.select(0, 0..2)
        state.select(0, 7..9)
        state.select(0, 0..2)
        state.select(0, 0..2)
        assertEquals(listOf(7..9, 0..2), state.ranges)
    }
}
