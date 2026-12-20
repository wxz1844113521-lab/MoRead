package com.mozhi.reader.feature.illustrationv2.host

import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure fallback anchoring for companion 「画这一幕」 requests that arrive without reader passages. */
class CompanionDraftFallbackTest {
    @Test
    fun matchesParagraphContainingHintSnippet() {
        val body = "第一段：雨停之后，林舟把旧信折好放回抽屉。\n" +
            "第二段：小满推开门，外套上还带着雨水。\n" +
            "第三段：灯塔的光掠过海湾。"
        val hint = "画面：小满推开门，外套上还带着雨水，门外的风很冷"

        val passage = requireNotNull(resolveFallbackDraftFromChapter(2, body, hint))

        assertEquals("第二段：小满推开门，外套上还带着雨水。", passage.text)
        assertEquals(body.indexOf("第二段"), passage.startOffset)
        assertEquals(body.indexOf("\n第三段"), passage.endOffset)
        assertEquals("companion-hint-2-${passage.startOffset}", passage.id)
        assertEquals(2, passage.chapterIndex)
        assertTrue(passage.stableAnchor.isEmpty())
        assertValidPassage(body, passage)
    }

    @Test
    fun quotedHintMatchesQuotedPhraseParagraph() {
        val body = "清晨，灯塔里的记录被风吹翻。\n门外，小满站在门边，外套上还带着雨水。\n他放下信，起身去开门。"
        val hint = "她想起那句“小满站在门边”，决定把这一幕画下来"

        val passage = requireNotNull(resolveFallbackDraftFromChapter(5, body, hint))

        assertEquals("门外，小满站在门边，外套上还带着雨水。", passage.text)
        assertValidPassage(body, passage)
    }

    @Test
    fun rewrittenDescriptionWithoutMatchAnchorsFirstNonEmptyParagraph() {
        val body = "\n  \n\t第一段正文，有雨。\r\n第二段：灯塔的光掠过海湾。"
        val hint = "一位黑发少女在雨夜推开木门，灯光从身后洒出来"

        val passage = requireNotNull(resolveFallbackDraftFromChapter(4, body, hint))

        assertEquals("第一段正文，有雨。", passage.text)
        assertEquals(body.indexOf("第一段正文"), passage.startOffset)
        assertEquals(body.indexOf("\r\n"), passage.endOffset)
        assertEquals("companion-hint-4-${passage.startOffset}", passage.id)
        assertValidPassage(body, passage)
    }

    @Test
    fun longMatchedParagraphIsCappedAroundTheMatch() {
        val body = "甲".repeat(100) + "目标台词" + "乙".repeat(400) + "\n下一段"
        val hint = "目标台词"

        val passage = requireNotNull(resolveFallbackDraftFromChapter(1, body, hint))

        assertTrue(passage.text.contains("目标台词"))
        assertTrue(passage.text.length <= COMPANION_FALLBACK_MAX_CHARS)
        assertValidPassage(body, passage)
    }

    @Test
    fun firstParagraphFallbackIsCappedWithinLimit() {
        val body = "长".repeat(400) + "\n第二段"

        val passage = requireNotNull(resolveFallbackDraftFromChapter(0, body, "完全不在正文里的改写描述"))

        assertEquals(0, passage.startOffset)
        assertEquals(COMPANION_FALLBACK_MAX_CHARS, passage.endOffset)
        assertEquals(COMPANION_FALLBACK_MAX_CHARS, passage.text.length)
        assertValidPassage(body, passage)
    }

    @Test
    fun offsetsNeverSplitSurrogatePairs() {
        val capped = "\n" + "a".repeat(239) + "😀" + "b".repeat(20)
        val cappedPassage = requireNotNull(resolveFallbackDraftFromChapter(0, capped, "改写描述"))
        assertValidPassage(capped, cappedPassage)
        assertFalse(cappedPassage.text.last().isHighSurrogate())
        assertEquals(239, cappedPassage.text.length)

        val withLeadingEmoji = "  😀" + "b".repeat(300)
        val emojiPassage = requireNotNull(resolveFallbackDraftFromChapter(0, withLeadingEmoji, "改写描述"))
        assertTrue(emojiPassage.text.startsWith("😀"))
        assertValidPassage(withLeadingEmoji, emojiPassage)
    }

    @Test
    fun blankChapterOrBlankHintReturnsNull() {
        assertNull(resolveFallbackDraftFromChapter(0, "", "雨夜"))
        assertNull(resolveFallbackDraftFromChapter(0, "   \n\t\r\n", "雨夜"))
        assertNull(resolveFallbackDraftFromChapter(0, "雨夜正文。", ""))
        assertNull(resolveFallbackDraftFromChapter(0, "雨夜正文。", " \n\t "))
    }

    @Test
    fun planResolvesImmediatelyOrDefersUntilChapterLoads() {
        val immediate = planCompanionAccept(emptyList(), "雨夜正文。", 3, "  雨夜  ", emptyList())
        assertEquals(1, immediate.drafts.size)
        assertEquals("雨夜", immediate.hint)
        assertNull(immediate.pendingHint)
        assertEquals("雨夜正文。", immediate.drafts.single().text)

        val deferred = planCompanionAccept(emptyList(), null, 3, "雨夜", emptyList())
        assertTrue(deferred.drafts.isEmpty())
        assertEquals("雨夜", deferred.hint)
        assertEquals("雨夜", deferred.pendingHint)

        val existing = planCompanionAccept(
            listOf(SelectedPassage("old", 0, 0, 2, "旧", "")),
            "雨夜正文。", 0, "雨夜", emptyList()
        )
        assertTrue(existing.drafts.isEmpty())
        assertEquals("雨夜", existing.hint)
        assertNull(existing.pendingHint)
    }

    private fun assertValidPassage(body: String, passage: SelectedPassage) {
        assertTrue(passage.startOffset >= 0)
        assertTrue(passage.endOffset <= body.length)
        assertTrue(passage.endOffset > passage.startOffset)
        assertTrue(passage.text.isNotBlank())
        assertTrue(passage.text.length <= COMPANION_FALLBACK_MAX_CHARS)
        assertEquals(body.substring(passage.startOffset, passage.endOffset), passage.text)
        assertFalse(
            "start must not split a surrogate pair",
            passage.startOffset in 1 until body.length &&
                body[passage.startOffset].isLowSurrogate() && body[passage.startOffset - 1].isHighSurrogate()
        )
        assertFalse(
            "end must not split a surrogate pair",
            passage.endOffset in 1 until body.length &&
                body[passage.endOffset].isLowSurrogate() && body[passage.endOffset - 1].isHighSurrogate()
        )
    }
}