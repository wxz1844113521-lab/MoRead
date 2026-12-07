package com.mozhi.reader.feature.reader

import com.mozhi.reader.core.speech.TapSentenceResolver
import com.mozhi.reader.feature.reader.engine.ReaderNovelQuoteMark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TapNovelSpeakerTest {

    @Test
    fun `点句朗读优先采用读小说模式整理出的说话人`() {
        val body = "她轻轻叹了口气，「今晚的风真冷。」"
        val session = TapSentenceResolver.session(body)
        val quoteStart = body.indexOf('「')
        val quoteEnd = body.indexOf('」') + 1
        val marks = listOf(
            ReaderNovelQuoteMark(
                chapterIndex = 0,
                startCharOffset = quoteStart,
                endCharOffset = quoteEnd,
                speaker = "林婉儿",
                face = "难过"
            )
        )

        val insideQuote = resolveTapWithNovelMarks(
            session = session,
            chapterIndex = 0,
            offset = quoteStart + 2,
            dialogueOnly = true,
            novelQuotes = marks
        )
        assertNotNull(insideQuote)
        assertEquals("林婉儿", insideQuote?.speaker)
        assertTrue(insideQuote?.isDialogue == true)

        val sameSentenceLead = resolveTapWithNovelMarks(
            session = session,
            chapterIndex = 0,
            offset = 1,
            dialogueOnly = false,
            novelQuotes = marks
        )
        assertEquals("林婉儿", sameSentenceLead?.speaker)
    }

    @Test
    fun `没有读小说标记时回落到点句规则默认行为`() {
        val body = "窗外雨声淅沥。"
        val session = TapSentenceResolver.session(body)
        val result = resolveTapWithNovelMarks(
            session = session,
            chapterIndex = 0,
            offset = 2,
            dialogueOnly = false,
            novelQuotes = emptyList()
        )
        assertNotNull(result)
        assertEquals(null, result?.speaker)
    }
}
