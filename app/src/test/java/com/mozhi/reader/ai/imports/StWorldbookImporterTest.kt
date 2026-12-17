package com.mozhi.reader.ai.imports

import com.mozhi.reader.ai.lorebook.LoreScope
import com.mozhi.reader.ai.lorebook.LoreSource
import com.mozhi.reader.ai.lorebook.SelectiveLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StWorldbookImporterTest {
    @Test fun parsesObjectEntriesAndMapsSillyTavernFields() {
        val result = StWorldbookImporter.parse(
            """{"entries":{"10":{"uid":10,"comment":"主角","constant":true,"disable":false,"key":"林, 雨","keysecondary":["夜","窗"],"selectiveLogic":1,"use_regex":true,"order":7,"position":0,"content":"黑发"}}}""",
            scope = LoreScope.BOOK,
            bookId = 42
        )
        val entry = result.entries.single()
        assertEquals("主角", entry.title)
        assertEquals(listOf("林", "雨"), entry.keys)
        assertEquals(listOf("夜", "窗"), entry.secondaryKeys)
        assertEquals(SelectiveLogic.AND_ALL, entry.selectiveLogic)
        assertTrue(entry.isConstant)
        assertTrue(entry.useRegex)
        assertTrue(entry.enabled)
        assertEquals(7, entry.order)
        assertEquals(42L, entry.bookId)
        assertEquals(LoreSource.ST_IMPORT, entry.source)
        assertEquals("0", entry.sourceMetadata["position"]?.toString())
    }

    @Test fun parsesArrayEntriesAndCleansMarkupWithoutExecutingMacros() {
        val source = """{"entries":[{"uid":1,"name":"测试","disable":true,"content":"甲<!-- 注释 --><script>alert(1)</script><b>乙</b> {{char}} {@getvar::name@}"}]}"""
        val kept = StWorldbookImporter.parse(source, scope = LoreScope.GLOBAL).entries.single()
        val removed = StWorldbookImporter.parse(source, scope = LoreScope.GLOBAL, macroHandling = StMacroHandling.REMOVE).entries.single()
        assertEquals("甲 乙 {{char}} {@getvar::name@}", kept.content)
        assertEquals("甲 乙", removed.content)
        assertFalse(kept.enabled)
        assertTrue(kept.macroWarnings.isNotEmpty())
    }

    @Test fun rejectsInvalidJsonAndMissingBookScope() {
        val invalid = runCatching { StWorldbookImporter.parse("not json", scope = LoreScope.GLOBAL) }.exceptionOrNull()
        val missingBook = runCatching { StWorldbookImporter.parse("""{"entries":[]}""") }.exceptionOrNull()
        assertTrue(invalid is IllegalArgumentException)
        assertTrue(invalid?.message.orEmpty().contains("JSON"))
        assertTrue(missingBook is IllegalArgumentException)
        assertTrue(missingBook?.message.orEmpty().contains("bookId"))
    }
}
