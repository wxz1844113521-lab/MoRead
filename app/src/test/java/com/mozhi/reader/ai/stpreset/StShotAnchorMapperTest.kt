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
        assertEquals("她回头看了一眼。", mapped[0].passage.text)
        assertEquals("她转身走入夜色。", mapped[1].passage.text)
    }

    @Test
    fun `字面量缺失时回退正则匹配`() {
        val body = "夜小巷深处亮着一盏灯。"
        val mapped = StShotAnchorMapper.map(body, 0, body.length,
            images = listOf(image(0, "夜.巷")))

        assertEquals(1, mapped.size)
        assertEquals("夜小巷深处亮着一盏灯。", mapped[0].passage.text)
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
        assertTrue(shots[0].summary.endsWith("…"))
    }

    @Test
    fun `summary 截断优先回退到最近标点或空白并补省略号`() {
        val title = "灯".repeat(80) + "，" + "灯".repeat(60) + "，远处传来钟声。"
        val body = "江面泛着金光。"
        val mapped = StShotAnchorMapper.map(body, 0, body.length,
            images = listOf(image(0, "江面泛着金光", title)))
        val summary = StShotAnchorMapper.proposedShots(mapped)[0].summary
        assertTrue(summary.length <= 120)
        assertTrue(summary.endsWith("…"))
        assertTrue(summary.dropLast(1).endsWith("，"))
    }

    @Test
    fun `单字锚点扩展到完整句子且不越出已读边界`() {
        val body = "前半句内容。后半句里她站在桥头看落日。尾巴内容。"
        val readableEnd = body.indexOf("。", body.indexOf("。") + 1) + 1
        val mapped = StShotAnchorMapper.map(body, 0, readableEnd,
            images = listOf(image(0, "她")))
        val passage = mapped.single().passage
        assertEquals("后半句里她站在桥头看落日。", passage.text)
        assertTrue(passage.endOffset <= readableEnd)
    }

    @Test
    fun `超长段落单字锚点扩展最多约八十字符并包含锚点`() {
        val body = "甲".repeat(200) + "她" + "乙".repeat(200) + "。"
        val mapped = StShotAnchorMapper.map(body, 0, body.length,
            images = listOf(image(0, "她")))
        val passage = mapped.single().passage
        assertTrue(passage.text.length in 6..80)
        assertTrue(passage.text.contains("她"))
        assertEquals(body.substring(passage.startOffset, passage.endOffset), passage.text)
    }

    @Test
    fun `flexible 模式归一化空白标点后映射回原 UTF-16 区间`() {
        val body = "她推开木门，\n夜风 灌 进 屋 里。桌上的茶还冒着热气。"
        val mapped = StShotAnchorMapper.map(body, 0, body.length,
            images = listOf(image(0, "夜风，灌进屋里！")), flexible = true)
        val passage = mapped.single().passage
        assertEquals("夜风 灌 进 屋 里", passage.text)
        assertEquals(body.substring(passage.startOffset, passage.endOffset), passage.text)
        assertTrue(passage.startOffset >= 0 && passage.endOffset > passage.startOffset)
        assertTrue(passage.endOffset <= body.length)
    }

    @Test
    fun `flexible 模式过滤危险嵌套量词正则并滑窗相似度兜底`() {
        val body = "雨夜里的青石板路泛着微光，少女撑着油纸伞慢慢走过长街。"
        val mapped = StShotAnchorMapper.map(body, 0, body.length,
            images = listOf(image(0, "(少女撑伞)+"), image(1, "青石板路泛着微微的光")),
            flexible = true)
        assertEquals(2, mapped.size)
        mapped.forEach { shot ->
            val p = shot.passage
            assertTrue(p.startOffset in 0 until p.endOffset)
            assertTrue(p.endOffset <= body.length)
            assertEquals(body.substring(p.startOffset, p.endOffset), p.text)
        }
        assertTrue(mapped[0].passage.startOffset <= mapped[1].passage.startOffset)
        assertTrue(!StShotAnchorMapper.isSafeRegex("(a+)+"))
        assertTrue(StShotAnchorMapper.isSafeRegex("夜.巷"))
    }

    @Test
    fun `flexible 模式完全找不到时均匀分布到有效段落区间`() {
        val body = "第一段写的是山间的清晨。\n第二段写的是渡口的黄昏。\n第三段写的是雪夜的灯火。"
        val mapped = StShotAnchorMapper.map(body, 0, body.length,
            images = listOf(image(0, "完全不存在甲"), image(1, "完全不存在乙"), image(2, "完全不存在丙")),
            flexible = true)
        assertEquals(3, mapped.size)
        mapped.forEachIndexed { index, shot ->
            val p = shot.passage
            assertTrue(p.startOffset in 0 until p.endOffset)
            assertTrue(p.endOffset <= body.length)
            assertEquals(body.substring(p.startOffset, p.endOffset), p.text)
            if (index > 0) assertTrue(p.startOffset >= mapped[index - 1].passage.startOffset)
        }
        assertTrue(mapped.map { it.passage.startOffset }.distinct().size >= 2)
        // 默认严格模式仍应失败。
        assertThrowsIllegal {
            StShotAnchorMapper.map(body, 0, body.length, listOf(image(0, "完全不存在甲")))
        }
    }

    @Test
    fun `flexible 模式保证 emoji 与已读边界不越界`() {
        val body = "她🍃站在桥头看落日余晖。这段在已读边界之后。"
        val readableEnd = body.indexOf("。") + 1
        val mapped = StShotAnchorMapper.map(body, 0, readableEnd,
            images = listOf(image(0, "她🍃站在桥头"), image(1, "已读边界之后")),
            flexible = true)
        mapped.forEach { shot ->
            val p = shot.passage
            assertTrue(p.startOffset in 0 until p.endOffset)
            assertTrue(p.endOffset <= readableEnd)
            assertEquals(body.substring(p.startOffset, p.endOffset), p.text)
        }
        assertEquals("她🍃站在桥头", mapped[0].passage.text)
    }

    @Test
    fun `mapWithCursor 在流式单镜连续调用时游标单调递增不归零`() {
        val body = "第一段是雨夜玄关的暖灯。\n第二段是廊下低声安慰。\n第三段是窗外渐渐停下的雨声。\n第四段是书桌上摊开的速写本。"
        val first = StShotAnchorMapper.mapWithCursor(
            body, 0, body.length, listOf(image(0, "完全不存在甲")),
            flexible = true, initialLastStart = -1, streamingOrder = true
        )
        assertTrue(first.lastStart >= 0)
        val second = StShotAnchorMapper.mapWithCursor(
            body, 0, body.length, listOf(image(1, "完全不存在乙")),
            flexible = true, initialLastStart = first.lastStart, streamingOrder = true
        )
        assertTrue(second.lastStart > first.lastStart)
        val third = StShotAnchorMapper.mapWithCursor(
            body, 0, body.length, listOf(image(2, "完全不存在丙")),
            flexible = true, initialLastStart = second.lastStart, streamingOrder = true
        )
        assertTrue(third.lastStart > second.lastStart)
        assertTrue(first.shots.single().passage.startOffset < second.shots.single().passage.startOffset)
        assertTrue(second.shots.single().passage.startOffset < third.shots.single().passage.startOffset)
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
