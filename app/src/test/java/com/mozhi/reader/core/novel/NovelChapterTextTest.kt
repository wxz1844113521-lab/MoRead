package com.mozhi.reader.core.novel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NovelChapterTextTest {
    @Test fun `段落保留原文坐标并剔除标题`() {
        val body = "\u3000第一章（1）\u3000\r\n\n  第一段  \r\n\t第二段\t"
        val paragraphs = NovelChapterText.paragraphs(body, "第一章（1）")
        assertEquals(listOf(1, 2, 3), paragraphs.map { it.paragraphNo })
        assertEquals(listOf("第一章（1）", "第一段", "第二段"), paragraphs.map { it.text })
        for (paragraph in paragraphs) {
            assertEquals(paragraph.text, body.substring(paragraph.start, paragraph.end))
        }
        assertTrue(paragraphs.all { it.start < it.end })
    }

    @Test fun `标题只剔除完全相同的首段`() {
        val body = "第一章\n正文里仍提到第一章。"
        val paragraphs = NovelChapterText.paragraphs(body, "第一章（2）")
        assertEquals(listOf("正文里仍提到第一章。"), paragraphs.map { it.text })
        assertEquals("第一章", NovelChapterText.paragraphs("第一章", "别章").single().text)
        assertTrue(NovelChapterText.paragraphs(" \n\t\n", "空章").isEmpty())
    }

    @Test fun `引号识别多个外层对白与嵌套引用`() {
        val line = "他说“第一句”，又说「第二句『里面的话』」。最后是\"第三句\"。"
        val ranges = NovelChapterText.quoteRanges(line)
        assertEquals(
            listOf("“第一句”", "「第二句『里面的话』」", "\"第三句\""),
            ranges.map { line.substring(it.first, it.last + 1) }
        )
        assertEquals(ranges.map { it.first }, NovelChapterText.quoteStarts(line))
    }

    @Test fun `未闭合引号延伸到行尾且直引号不嵌套`() {
        assertEquals(1 until 7, NovelChapterText.quoteRanges("甲\"乙「丙」丁").single())
        assertEquals(0 until 4, NovelChapterText.quoteRanges("「甲乙丁").single())
        assertEquals(0 until 6, NovelChapterText.quoteRanges("\"甲乙「丙」").single())
        assertTrue(NovelChapterText.quoteRanges("没有对白").isEmpty())
    }

    @Test fun `长章按段落切片且单片上下文遵守边界`() {
        val paragraphs = (1..6).map { number ->
            NovelChapterParagraph(number, (number - 1) * 5000, number * 5000, "段$number " + "甲".repeat(4500))
        }
        val pieces = NovelChapterText.piecesOf(paragraphs)
        assertEquals(listOf(0 until 2, 2 until 4, 4 until 6), pieces)
        val moment = NovelChapterText.momentOf(paragraphs, 3, before = 1, after = 1)
        assertEquals(listOf("段2", "段3", "段4"), moment.lines().map { it.substringBefore(' ') })
    }
}
