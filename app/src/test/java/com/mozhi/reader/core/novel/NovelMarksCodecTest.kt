package com.mozhi.reader.core.novel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NovelMarksCodecTest {
    @Test fun `整理结果可无损往返且未知字段可忽略`() {
        val marks = NovelMarkResult(
            lines = mapOf(2 to listOf(NovelQuoteMark("林晚", "微笑"), null)),
            places = listOf(NovelPlaceMark(1, "旧书房", "深夜")),
            cast = listOf(NovelCastMark("林晚", "晚晚", "girl", "black hair", "coat", "安静", "清亮", "GEMINI:voice_1")),
            cg = NovelCgMark(2, "她抬起头")
        )
        assertEquals(marks, NovelMarksCodec.decode(NovelMarksCodec.encode(marks)))
        assertEquals(marks, NovelMarksCodec.decode(NovelMarksCodec.encode(marks).dropLast(1) + ",\"future\":true}"))
        assertNull(NovelMarksCodec.decode("broken"))
    }
}
