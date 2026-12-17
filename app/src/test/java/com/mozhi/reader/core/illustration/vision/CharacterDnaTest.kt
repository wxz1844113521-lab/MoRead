package com.mozhi.reader.core.illustration.vision

import com.mozhi.reader.ai.media.LookSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CharacterDnaTest {
    @Test fun `suggests contained shorter name as alias of longer canonical name`() {
        val result = suggestAliasMerges(listOf(
            DnaCharacter("a", "林晚", emptyList()),
            DnaCharacter("b", "林晚晚", emptyList())
        ))
        assertEquals(listOf(AliasMergeSuggestion("b", "林晚晚", "林晚")), result)
    }

    @Test fun `skips when alias already present`() {
        val result = suggestAliasMerges(listOf(
            DnaCharacter("a", "林晚", emptyList()),
            DnaCharacter("b", "林晚晚", listOf("晚晚", "林晚"))
        ))
        assertTrue(result.isEmpty())
    }

    @Test fun `does not suggest unrelated characters`() {
        val result = suggestAliasMerges(listOf(
            DnaCharacter("a", "林晚", emptyList()),
            DnaCharacter("b", "顾沉", emptyList())
        ))
        assertTrue(result.isEmpty())
    }

    @Test fun `detects duplicate character names`() {
        val issues = detectCharacterDnaConflicts(listOf(
            DnaCharacter("a", "林晚", emptyList()),
            DnaCharacter("b", "林晚", emptyList())
        ))
        assertEquals(1, issues.size)
        assertTrue(issues.first().contains("同名"))
    }

    @Test fun `detects alias shared across characters`() {
        val issues = detectCharacterDnaConflicts(listOf(
            DnaCharacter("a", "林晚", listOf("晚晚")),
            DnaCharacter("b", "林小晚", listOf("晚晚"))
        ))
        assertTrue(issues.any { it.contains("晚晚") })
    }

    @Test fun `look timeline is chronological per character`() {
        val looks = listOf(
            LookSpec("1", "a", "林晚", sinceChapter = 20, natural = "米色风衣"),
            LookSpec("2", "a", "林晚", sinceChapter = 0, natural = "白衬衫"),
            LookSpec("3", "b", "顾沉", sinceChapter = 0, natural = "黑西装")
        )
        val timeline = lookTimeline(looks, "a")
        assertEquals(listOf(0, 20), timeline.map { it.sinceChapter })
        assertEquals("白衬衫", timeline.first().natural)
    }

    @Test fun `look at chapter picks latest look not later than chapter`() {
        val looks = listOf(
            LookSpec("1", "a", "林晚", sinceChapter = 20, natural = "米色风衣"),
            LookSpec("2", "a", "林晚", sinceChapter = 0, natural = "白衬衫")
        )
        assertEquals("白衬衫", lookAtChapter(looks, "a", 7)?.natural)
        assertEquals("米色风衣", lookAtChapter(looks, "a", 20)?.natural)
        assertEquals(null, lookAtChapter(looks, "b", 20))
    }
}