package com.mozhi.reader.core.illustration.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VisionMemoryExtractorTest {
    @Test fun `extracts scene item world and character candidates`() {
        val text = "林晚有着琥珀色的眼睛，右眼下方有泪痣。她走进咖啡厅，窗边摆着一把旧吉他。这里讲述修仙宗门的往事。"
        val result = extractVisionMemories(text, chapterIndex = 3)
        val keys = result.map { it.category to it.name }.toSet()
        assertTrue(("CHARACTER" to "林晚").let { VisionMemoryCategory.CHARACTER to "林晚" in keys })
        assertTrue(VisionMemoryCategory.SCENE to "咖啡厅" in keys)
        assertTrue(VisionMemoryCategory.ITEM to "吉他" in keys)
        assertTrue(VisionMemoryCategory.WORLD to "修仙" in keys)
        assertTrue(result.all { it.fromChapter == 3 })
        assertTrue(result.all { it.traits.isNotEmpty() })
    }

    @Test fun `rejects body part false positive names and keeps traits short`() {
        val text = "臀肉上还穿着一条破旧的裙子，她慢慢走进昏暗的咖啡厅，窗边摆着一把旧吉他，灯光昏黄而温暖。"
        val result = extractVisionMemories(text, chapterIndex = 2)
        val characterNames = result.filter { it.category == VisionMemoryCategory.CHARACTER }.map { it.name }
        assertTrue("臀肉上还" !in characterNames)
        assertTrue(result.all { entry -> entry.traits.all { it.length <= 43 } })
    }

    @Test fun `blank text yields nothing`() {
        assertTrue(extractVisionMemories("   \n ", 0).isEmpty())
    }

    @Test fun `converts candidates skipping names already stored`() {
        val existing = listOf(VisionMemoryEntry(bookId = 7L, category = VisionMemoryCategory.SCENE, name = "咖啡厅"))
        val candidates = listOf(
            ExtractedVisionMemory(VisionMemoryCategory.SCENE, "咖啡厅", listOf("s1"), 0),
            ExtractedVisionMemory(VisionMemoryCategory.ITEM, "吉他", listOf("s2"), 0)
        )
        val entries = extractedToEntries(candidates, 7L, existing)
        assertEquals(1, entries.size)
        assertEquals("吉他", entries.first().name)
        assertEquals(VisionMemorySource.NOVEL_TEXT, entries.first().source)
        assertEquals(7L, entries.first().bookId)
    }
}