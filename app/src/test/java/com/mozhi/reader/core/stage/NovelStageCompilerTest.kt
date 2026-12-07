package com.mozhi.reader.core.stage

import com.mozhi.reader.core.novel.NovelCastMark
import com.mozhi.reader.core.novel.NovelMarkResult
import com.mozhi.reader.core.novel.NovelPlaceMark
import com.mozhi.reader.core.novel.NovelQuoteMark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NovelStageCompilerTest {
    @Test fun `整理结果优先于本地说话人表情与地点规则`() {
        val body = "林舟走进旧书房。\n林舟笑道：“你来了。”\n她低下头。"
        val marks = NovelMarkResult(
            lines = mapOf(2 to listOf(NovelQuoteMark("林晚", "害羞"))),
            places = listOf(NovelPlaceMark(1, "沈府书房", "清晨")),
            cast = listOf(NovelCastMark("林晚", "晚晚", "girl", "black hair", "coat", "", "", "")),
            cg = null
        )
        val script = StageCompiler.compile(0, "测试章", body, StageCompileContext(novelMarks = marks))
        val dialogue = script.beats.first { it.kind == BeatKind.DIALOGUE }
        assertEquals("林晚", dialogue.speaker!!.label)
        assertEquals(StageSource.NOVEL_MARKS, dialogue.speaker!!.source)
        assertEquals(StageEmotion.NEUTRAL, dialogue.emotion)
        assertEquals("害羞", dialogue.face)
        assertEquals(StageSource.NOVEL_MARKS, dialogue.sources["emotion"])
        val place = script.beats.first { it.sources["place"] == StageSource.NOVEL_MARKS }
        assertEquals("时间：清晨｜地点：沈府书房", place.text)
        assertEquals(body.indexOf("林舟走进"), place.range!!.start)
        StageAssertions.assertScript(body, script)
    }

    @Test fun `规则情绪仍用于没有表情的整理说话人`() {
        val script = StageCompiler.compile(
            0,
            "",
            "她笑道：“太好了。”",
            StageCompileContext(
                novelMarks = NovelMarkResult(
                    lines = mapOf(1 to listOf(NovelQuoteMark("林晚", ""))),
                    places = emptyList(),
                    cast = emptyList(),
                    cg = null
                )
            )
        )
        val dialogue = script.beats.first { it.kind == BeatKind.DIALOGUE }
        assertEquals("林晚", dialogue.speaker!!.label)
        assertEquals(StageEmotion.HAPPY, dialogue.emotion)
        assertTrue(dialogue.sources["emotion"] == null || dialogue.sources["emotion"] == StageSource.RULE)
    }
}
