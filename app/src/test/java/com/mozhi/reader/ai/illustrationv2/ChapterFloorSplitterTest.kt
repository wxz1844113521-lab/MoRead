package com.mozhi.reader.ai.illustrationv2

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterFloorSplitterTest {
    @Test
    fun shortChapterStaysSingleFloorWithExactSlice() {
        val body = "雨停了。她推开门，月光洒进走廊。"
        val floors = ChapterFloorSplitter.split(body)
        assertEquals(1, floors.size)
        val floor = floors.single()
        assertEquals(0, floor.index)
        assertEquals(0, floor.startOffset)
        assertEquals(body.length, floor.endOffset)
        assertEquals(body, floor.text)
        assertEquals(body, body.substring(floor.startOffset, floor.endOffset))
        assertTrue(floor.key.isNotBlank())
    }

    @Test
    fun longChapterSplitsOnParagraphBoundariesAndKeepsExactSlices() {
        val body = (1..12).joinToString("\n") { index ->
            "第${index}段：" + "甲乙丙丁戊己庚辛壬癸".repeat(2) + "。"
        }
        val floors = ChapterFloorSplitter.split(body, maxFloorChars = 60)
        assertTrue(floors.size > 1)
        assertEquals(0, floors.first().startOffset)
        assertEquals(body.length, floors.last().endOffset)
        floors.forEachIndexed { index, floor ->
            assertEquals(index, floor.index)
            assertEquals(body.substring(floor.startOffset, floor.endOffset), floor.text)
            assertTrue(floor.text.length <= 60)
            if (index > 0) assertEquals(floors[index - 1].endOffset, floor.startOffset)
            if (floor.endOffset < body.length) {
                assertEquals('\n', body[floor.endOffset - 1])
            }
        }
        assertEquals(body, floors.joinToString("") { it.text })
    }

    @Test
    fun overlongParagraphSplitsAtSentenceBoundaries() {
        val sentence = "这是一个很长的句子。"
        val body = sentence.repeat(10)
        val floors = ChapterFloorSplitter.split(body, maxFloorChars = 30)
        assertTrue(floors.size > 1)
        floors.forEach { floor ->
            assertEquals(body.substring(floor.startOffset, floor.endOffset), floor.text)
            assertTrue(floor.text.length <= 30)
            assertTrue(floor.text.endsWith("。"))
            assertTrue(floor.text.startsWith("这"))
        }
        assertEquals(body, floors.joinToString("") { it.text })
    }

    @Test
    fun completedFloorKeysSkipPlannedFloorsPreservingIndexes() {
        val body = (1..10).joinToString("\n") { index -> "段落$index：" + "风雨雷电山海云雾".repeat(3) }
        val all = ChapterFloorSplitter.split(body, maxFloorChars = 50)
        assertTrue(all.size >= 3)
        val completed = setOf(all[0].key, all[1].key)
        val remaining = ChapterFloorSplitter.split(
            body,
            maxFloorChars = 50,
            completedFloorKeys = completed
        )
        assertEquals(all.drop(2).map { it.index }, remaining.map { it.index })
        assertEquals(all.drop(2).map { it.startOffset }, remaining.map { it.startOffset })
        assertEquals(all.drop(2).map { it.endOffset }, remaining.map { it.endOffset })
        assertFalse(remaining.any { it.key in completed })
    }

    @Test
    fun readableEndLimitsFloorRange() {
        val body = "第一段内容。\n第二段内容还没有读完。"
        val end = body.indexOf('\n') + 1
        val floors = ChapterFloorSplitter.split(body, maxFloorChars = 100, readableEnd = end)
        assertEquals(1, floors.size)
        assertEquals(0, floors.single().startOffset)
        assertEquals(end, floors.single().endOffset)
        assertEquals(body.substring(0, end), floors.single().text)
        assertTrue(ChapterFloorSplitter.split("", readableEnd = 0).isEmpty())
    }

    @Test
    fun hardWrapDoesNotBreakSurrogatePair() {
        val body = "a".repeat(29) + "😀" + "b".repeat(5)
        val floors = ChapterFloorSplitter.split(body, maxFloorChars = 30)
        floors.forEach { floor ->
            assertEquals(body.substring(floor.startOffset, floor.endOffset), floor.text)
            assertTrue(floor.text.length <= 30)
        }
        assertEquals(body, floors.joinToString("") { it.text })
    }
}