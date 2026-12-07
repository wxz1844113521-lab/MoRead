package com.mozhi.reader.core.novel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NovelStagePresentationTest {
    private val cast = NovelCastMark("林晚", "晚晚,小林", "girl", "black hair", "coat", "", "", "")

    @Test fun `引号地点与CG都使用原始正文坐标`() {
        val body = "第一章\n\n他低声说：“别怕。”\n\n他们走进旧书房。\n\n桌上有一封信。"
        val marks = NovelMarkResult(
            lines = mapOf(1 to listOf(NovelQuoteMark("晚晚", "害羞"))),
            places = listOf(NovelPlaceMark(2, "旧书房", "深夜")),
            cast = listOf(cast),
            cg = NovelCgMark(3, "烛光照着信")
        )
        val presentation = NovelStagePresentation.resolve(4, body, "第一章", marks, cgIllustrationId = 9)
        val quote = presentation.quotes.single()
        assertEquals("“别怕。”", body.substring(quote.startCharOffset, quote.endCharOffset))
        assertEquals("林晚", quote.speaker)
        assertEquals("害羞", quote.face)
        assertEquals(body.indexOf("他们走进"), presentation.places.single().startCharOffset)
        assertEquals("旧书房", presentation.places.single().place)
        assertEquals("深夜", presentation.places.single().time)
        assertEquals(body.indexOf("桌上"), presentation.cg!!.startCharOffset)
        assertEquals(body.indexOf("桌上") + "桌上有一封信。".length, presentation.cg!!.endCharOffset)
        assertEquals(9L, presentation.cg!!.illustrationId)
    }

    @Test fun `越界与不匹配的模型标记静默跳过`() {
        val presentation = NovelStagePresentation.resolve(
            0,
            "标题\n\n只有一段。",
            "标题",
            NovelMarkResult(
                lines = mapOf(0 to listOf(NovelQuoteMark("甲", "开心")), 1 to listOf(NovelQuoteMark("甲", "开心"))),
                places = listOf(NovelPlaceMark(8, "不存在", "")),
                cast = emptyList(),
                cg = NovelCgMark(9, "不存在")
            )
        )
        assertTrue(presentation.quotes.isEmpty())
        assertTrue(presentation.places.isEmpty())
        assertNull(presentation.cg)
    }

    @Test fun `嵌套引号只占一个说话人位置`() {
        val body = "她说：「他答：『好。』」"
        val presentation = NovelStagePresentation.resolve(
            0,
            body,
            "",
            NovelMarkResult(
                lines = mapOf(1 to listOf(NovelQuoteMark("她", "微笑"), NovelQuoteMark("他", "平静"))),
                places = emptyList(),
                cast = emptyList(),
                cg = null
            )
        )
        assertEquals(1, presentation.quotes.size)
        assertEquals(body.indexOf('「'), presentation.quotes.single().startCharOffset)
        assertEquals(body.length, presentation.quotes.single().endCharOffset)
    }

    @Test fun `本名别名规范名与缺失称呼`() {
        val marks = NovelMarkResult(emptyMap(), emptyList(), listOf(cast), null)
        assertEquals("林晚", NovelCastMarks.canonicalName(marks, "晚晚"))
        assertEquals("林晚", NovelCastMarks.canonicalName(marks, "小林"))
        assertEquals("路人", NovelCastMarks.canonicalName(marks, "路人"))
    }
}
