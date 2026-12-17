package com.mozhi.reader.core.illustration.vision

import com.mozhi.reader.ai.media.LookSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CharacterDnaMergeTest {
    @Test fun `merge keeps target canonical and dedupes source name and aliases`() {
        val source = DnaCharacter("source", "林晚", listOf("晚晚", "小晚", "林晚晚"))
        val target = DnaCharacter("target", "林晚晚", listOf("晚晚", "林晚晚"))
        val result = planCharacterMerge(source, target)
        assertEquals("target", result.targetKey)
        assertEquals(listOf("晚晚", "林晚", "小晚"), result.aliases)
        assertFalse(result.inheritedAppearance)
    }

    @Test fun `merge strips blanks and never re-adds target name`() {
        val source = DnaCharacter("source", " 顾沉 ", listOf("", "  ", "顾总", "顾总", "顾沉"))
        val target = DnaCharacter("target", "顾沉", listOf("顾沉", " 顾总 "))
        val result = planCharacterMerge(source, target)
        assertEquals(listOf("顾总"), result.aliases)
    }

    @Test fun `blank target appearance inherits non-blank source appearance`() {
        val source = DnaCharacter("source", "林晚", emptyList(), appearance = "黑发红瞳", appearanceLocked = true)
        val target = DnaCharacter("target", "林晚晚", emptyList(), appearance = "", appearanceLocked = false)
        val result = planCharacterMerge(source, target)
        assertTrue(result.inheritedAppearance)
        assertEquals("黑发红瞳", result.appearance)
        assertTrue(result.appearanceLocked)
    }

    @Test fun `locked target appearance is never overwritten`() {
        val source = DnaCharacter("source", "林晚", emptyList(), appearance = "短发新设定", appearanceLocked = true)
        val target = DnaCharacter("target", "林晚晚", emptyList(), appearance = "已锁定的黑长发", appearanceLocked = true)
        val result = planCharacterMerge(source, target)
        assertFalse(result.inheritedAppearance)
        assertEquals("已锁定的黑长发", result.appearance)
        assertTrue(result.appearanceLocked)
    }

    @Test fun `merge keeps target look on same chapter and orders timeline by chapter`() {
        val target = DnaCharacter("target", "林晚晚", emptyList(), looks = listOf(
            LookSpec("t-10", "target", "林晚晚", sinceChapter = 10, natural = "米色风衣")
        ))
        val source = DnaCharacter("source", "林晚", emptyList(), looks = listOf(
            LookSpec("s-10", "source", "林晚", sinceChapter = 10, natural = "红裙"),
            LookSpec("s-0", "source", "林晚", sinceChapter = 0, natural = "白衬衫"),
            LookSpec("s-5", "source", "林晚", sinceChapter = 5, natural = "校服")
        ))
        val result = planCharacterMerge(source, target)
        assertEquals(listOf(0, 5, 10), result.looks.map { it.sinceChapter })
        assertEquals(listOf("s-0", "s-5", "t-10"), result.looks.map { it.id })
        assertEquals("米色风衣", result.looks.last().natural)
        assertTrue(result.looks.all { it.characterKey == "target" && it.name == "林晚晚" })
    }

    @Test fun `splitAliasTokens handles mixed separators and trims`() {
        assertEquals(listOf("晚晚", "小晚", "Lin"), splitAliasTokens(" 晚晚，小晚、Lin；； "))
        assertTrue(splitAliasTokens(null).isEmpty())
    }
}