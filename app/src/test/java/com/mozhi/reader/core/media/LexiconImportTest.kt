package com.mozhi.reader.core.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LexiconImportTest {
    @Test fun csvSupportsQuotedCommasEscapedQuotesHeadersAndDuplicates() {
        val text = listOf(
            "tag,weight,中文",
            "\"looking, back\",4,回头看",
            "\"say \"\"hi\"\"\",0,说嗨",
            "artist:foo,1,画师",
            "duplicate,0,重复",
            "DUPLICATE,0,重复二"
        ).joinToString("\n")

        val parsed = LexiconImport.parse("general.csv", text)

        assertEquals(4, parsed.count)
        assertEquals(1, parsed.skipped)
        assertEquals("looking, back", parsed.entries[0].tag)
        assertEquals("回头看", parsed.entries[0].label)
        assertEquals(4, parsed.entries[0].weight)
        assertEquals("CHARACTER", parsed.entries[0].category)
        assertEquals("say \"hi\"", parsed.entries[1].tag)
        assertEquals("GENERAL", parsed.entries[1].category)
        assertEquals("artist:foo", parsed.entries[2].tag)
        assertEquals("duplicate", parsed.entries[3].tag)
        assertEquals("GENERAL", parsed.category)
    }

    @Test fun tsvUsesHeatAndFallsBackToFileNameCategory() {
        val text = "tag\tweight\t中文\nlong_hair\t5\t长发\nyuri\t0\t百合"
        val parsed = LexiconImport.parse("general.tsv", text)

        assertEquals(listOf("long_hair", "yuri"), parsed.entries.map { it.tag })
        assertEquals("META", parsed.entries[0].category)
        assertEquals(5, parsed.entries[0].weight)
        assertEquals("GENERAL", parsed.entries[1].category)
        assertFalse(parsed.truncated)
    }

    @Test fun utf8BomBeforeHeaderIsIgnored() {
        val parsed = LexiconImport.parse("标签.txt", "\uFEFFtag,weight\nsmile,0\n")

        assertEquals(1, parsed.count)
        assertEquals("smile", parsed.entries.single().tag)
    }

    @Test fun jsonSupportsObjectsDisabledRowsAndDuplicateRemoval() {
        val text = """
            {"entries":[
              {"tag":"blue_hair","label":"蓝发","weight":4},
              {"tag":"disabled","enabled":false},
              {"tag":"blue_hair","label":"重复"},
              {"name":"wings","category":"character","count":5}
            ]}
        """.trimIndent()

        val parsed = LexiconImport.parse("custom.json", text)

        assertEquals(2, parsed.count)
        assertEquals(2, parsed.skipped)
        assertEquals("blue_hair", parsed.entries[0].tag)
        assertEquals("蓝发", parsed.entries[0].label)
        assertEquals(4, parsed.entries[0].weight)
        assertEquals("wings", parsed.entries[1].tag)
        assertEquals("CHARACTER", parsed.entries[1].category)
        assertEquals(5, parsed.entries[1].weight)
    }

    @Test fun fileNameMapsKnownDanbooruPackCategories() {
        assertEquals("ARTIST", LexiconImport.categoryFor("artist-0001.csv"))
        assertEquals("CHARACTER", LexiconImport.categoryFor("角色.csv"))
        assertEquals("COPYRIGHT", LexiconImport.categoryFor("copyright.json"))
        assertEquals("META", LexiconImport.categoryFor("general-meta.txt"))
        assertEquals("CUSTOM", LexiconImport.categoryFor("我的词库.txt"))
        assertEquals("角色名称 12", LexiconImport.packName("character12.csv"))
        assertTrue(LexiconImport.packName("我的词库.txt").contains("我的词库"))
    }
}
