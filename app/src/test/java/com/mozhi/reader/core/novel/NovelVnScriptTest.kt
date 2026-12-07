package com.mozhi.reader.core.novel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NovelVnScriptTest {

    @Test fun `未整理章节按正文逐段降级生成并保持原文一字不差`() {
        val body = "第一章 初遇\n\n秋风吹过长街。\n\n“你好。”她轻声开口。"
        val beats = NovelVnScript.compile(
            chapterIndex = 0,
            chapterTitle = "第一章 初遇",
            body = body,
            presentation = null
        )
        assertEquals(2, beats.size)
        assertEquals("秋风吹过长街。", beats[0].text)
        assertNull(beats[0].speaker)
        assertEquals("“你好。”她轻声开口。", beats[1].text)
    }

    @Test fun `同段多句对白切分后保持原文无损并切换说话人背景立绘与CG`() {
        val body = "第一章\n\n众人走进茶馆。\n\n“请坐。”甲笑道。“多谢。”乙点头。\n\n茶香袅袅升起。"
        val marks = NovelMarkResult(
            lines = mapOf(
                2 to listOf(
                    NovelQuoteMark("甲", "微笑"),
                    NovelQuoteMark("乙", "点头")
                )
            ),
            places = listOf(NovelPlaceMark(1, "茶馆", "清晨")),
            cast = emptyList(),
            cg = NovelCgMark(3, "茶香画面")
        )
        val presentation = NovelStagePresentation.resolve(
            chapterIndex = 0,
            body = body,
            title = "第一章",
            marks = marks,
            cgIllustrationId = 10L
        )
        val beats = NovelVnScript.compile(
            chapterIndex = 0,
            chapterTitle = "第一章",
            body = body,
            presentation = presentation,
            backgroundPaths = mapOf("茶馆" to "/bg/teahouse.png"),
            spritePaths = mapOf("甲" to "/sp/a.png", "乙" to "/sp/b.png"),
            cgPath = "/cg/tea.png"
        )

        assertEquals(4, beats.size)
        // 第一拍为茶馆旁白
        assertEquals("众人走进茶馆。", beats[0].text)
        assertEquals("/bg/teahouse.png", beats[0].backgroundPath)
        assertNull(beats[0].spritePath)

        // 第二段切分成两句对白，拼接后与原段一字不差
        val multiParaBeats = beats.filter { it.paragraphNo == 2 }
        assertEquals(2, multiParaBeats.size)
        assertEquals("“请坐。”甲笑道。“多谢。”乙点头。", multiParaBeats.joinToString("") { it.text })
        assertEquals("甲", multiParaBeats[0].speaker)
        assertEquals("/sp/a.png", multiParaBeats[0].spritePath)
        assertTrue(multiParaBeats[0].isSpeakerActive)
        assertEquals("乙", multiParaBeats[1].speaker)
        assertEquals("/sp/b.png", multiParaBeats[1].spritePath)
        assertTrue(multiParaBeats[1].isSpeakerActive)

        // 最后一拍挂 CG 且保留最近说话人立绘余留
        assertEquals("茶香袅袅升起。", beats[3].text)
        assertEquals("/cg/tea.png", beats[3].cgPath)
        assertEquals("茶香画面", beats[3].cgDescription)
        assertFalse(beats[3].isSpeakerActive)
        assertEquals("/sp/b.png", beats[3].spritePath)

        // 偏移映射定位准确
        val secondQuoteOffset = body.indexOf("“多谢。”")
        assertEquals(2, NovelVnScript.beatIndexForOffset(beats, secondQuoteOffset))
    }
}
