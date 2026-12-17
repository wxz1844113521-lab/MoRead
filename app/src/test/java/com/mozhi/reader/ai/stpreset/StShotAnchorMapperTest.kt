package com.mozhi.reader.ai.stpreset

import com.mozhi.reader.ai.stpreset.StImageReplyParser.StParsedImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StShotAnchorMapperTest {

    private fun image(order: Int, regex: String, titleStyled: String = ""): StParsedImage =
        StParsedImage(
            order = order,
            regex = regex,
            titleStyled = titleStyled,
            tagThink = "",
            size = "",
            sceneComposition = "",
            characters = emptyList()
        )

    @Test
    fun `字面量锚点定位且 passage 与正文子串相等`() {
        val body = "她推开木门，夜风灌进屋里。桌上的茶还冒着热气。"
        val mapped = StShotAnchorMapper.map(body, chapterIndex = 0, readableEnd = body.length,
            images = listOf(image(0, "夜风灌进屋里")))

        assertEquals(1, mapped.size)
        val passage = mapped[0].passage
        assertEquals("st-img-0", passage.id)
        assertEquals(0, passage.chapterIndex)
        assertTrue(passage.startOffset >= 0)
        assertTrue(passage.endOffset > passage.startOffset)
        assertTrue(passage.endOffset <= body.length)
        assertEquals("夜风灌进屋里", passage.text)
        assertEquals(body.substring(passage.startOffset, passage.endOffset), passage.text)
        assertEquals(passage.text.length, passage.endOffset - passage.startOffset)
    }

    @Test
    fun `重复锚点顺次取下一处而不是堆在同一位置`() {
        val body = "她回头看了一眼。她转身走入夜色。她停下脚步。"
        val mapped = StShotAnchorMapper.map(body, 0, body.length,
            images = listOf(image(0, "她"), image(1, "她")))

        assertEquals(2, mapped.size)
        assertEquals(0, mapped[0].passage.startOffset)
        assertTrue(mapped[1].passage.startOffset > mapped[0].passage.startOffset)
        assertEquals("她", mapped[0].passage.text)
        assertEquals("她", mapped[1].passage.text)
    }

    @Test
    fun `字面量缺失时回退正则匹配`() {
        val body = "夜小巷深处亮着一盏灯。"
        val mapped = StShotAnchorMapper.map(body, 0, body.length,
            images = listOf(image(0, "夜.巷")))

        assertEquals(1, mapped.size)
        assertEquals("夜小巷", mapped[0].passage.text)
        assertEquals(body.substring(mapped[0].passage.startOffset, mapped[0].passage.endOffset),
            mapped[0].passage.text)
    }

    @Test
    fun `锚点在已读范围内找不到抛异常`() {
        val body = "完全无关的一段正文内容。"
        assertThrowsIllegal {
            StShotAnchorMapper.map(body, 0, body.length,
                images = listOf(image(0, "不存在的锚点短语")))
        }
    }

    @Test
    fun `锚点只出现在已读边界之后抛异常`() {
        val body = "前半句内容，后半句内容。"
        // 可读边界只覆盖前半句，“后半句”落在已读范围之外。
        assertThrowsIllegal {
            StShotAnchorMapper.map(body, 0, readableEnd = 4,
                images = listOf(image(0, "后半句内容")))
        }
    }

    @Test
    fun `非法正则回退被忽略后仍抛未找到`() {
        val body = "一段平静的正文描述。"
        assertThrowsIllegal {
            StShotAnchorMapper.map(body, 0, body.length,
                images = listOf(image(0, "([未闭合")))
        }
    }

    @Test
    fun `UTF-16 含 emoji 与中文时子串相等`() {
        val body = "她🍃站在桥头看落日余晖。"
        val mapped = StShotAnchorMapper.map(body, 2, body.length,
            images = listOf(image(0, "她🍃站在桥头")))

        assertEquals(1, mapped.size)
        val passage = mapped[0].passage
        assertEquals(2, passage.chapterIndex)
        assertEquals("她🍃站在桥头", passage.text)
        assertEquals(body.substring(passage.startOffset, passage.endOffset), passage.text)
        assertEquals(passage.text.length, passage.endOffset - passage.startOffset)
        assertTrue(passage.endOffset <= body.length)
    }

    @Test
    fun `非法章节序号或已读边界抛异常`() {
        val body = "一段正文。"
        assertThrowsIllegal { StShotAnchorMapper.map(body, -1, body.length, emptyList()) }
        assertThrowsIllegal { StShotAnchorMapper.map(body, 0, -1, emptyList()) }
        assertThrowsIllegal { StShotAnchorMapper.map(body, 0, body.length + 5, emptyList()) }
    }

    @Test
    fun `空图片列表抛异常`() {
        assertThrowsIllegal {
            StShotAnchorMapper.map("一段正文。", 0, 5, emptyList())
        }
    }

    @Test
    fun `多张图产出对应数量的 ProposedShot`() {
        val body = "江面泛着金光。灯笼在夜风中摇晃。"
        val mapped = StShotAnchorMapper.map(body, 0, body.length,
            images = listOf(
                image(0, "江面泛着金光", "江畔暮色"),
                image(1, "灯笼在夜风中摇晃")
            ))

        val shots = StShotAnchorMapper.proposedShots(mapped)
        assertEquals(2, shots.size)
        assertEquals(listOf("st-img-0"), shots[0].passageIds)
        assertEquals("江畔暮色", shots[0].summary)
        assertEquals(listOf("st-img-1"), shots[1].passageIds)
        // 无 title_styled 时回退到 regex。
        assertEquals("灯笼在夜风中摇晃", shots[1].summary)
        assertTrue(shots[0].characterKeys.isEmpty())
        assertTrue(shots[1].characterKeys.isEmpty())
        assertEquals("", shots[0].suggestedFraming)
        assertEquals("", shots[1].suggestedFraming)
    }

    @Test
    fun `summary 超过一百二十字符时截断`() {
        val longTitle = "题".repeat(130)
        val body = "江面泛着金光。"
        val mapped = StShotAnchorMapper.map(body, 0, body.length,
            images = listOf(image(0, "江面泛着金光", longTitle)))
        val shots = StShotAnchorMapper.proposedShots(mapped)
        assertEquals(120, shots[0].summary.length)
    }

    private fun assertThrowsIllegal(block: () -> Unit) {
        var thrown: IllegalArgumentException? = null
        try {
            block()
        } catch (e: IllegalArgumentException) {
            thrown = e
        }
        assertTrue("应抛出 IllegalArgumentException", thrown != null)
    }
}
