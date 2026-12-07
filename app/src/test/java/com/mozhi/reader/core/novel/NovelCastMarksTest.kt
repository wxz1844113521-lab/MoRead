package com.mozhi.reader.core.novel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NovelCastMarksTest {
    private fun person(name: String, aliases: String, looks: String = "black hair") = NovelCastMark(
        name, aliases, "girl", looks, "coat", "", "", ""
    )

    @Test fun `别名交叉命中也合并且补齐缺失信息`() {
        val marks = NovelMarkResult(
            emptyMap(),
            emptyList(),
            listOf(
                person("林晚", "晚晚", ""),
                person("小林", "晚晚", "long black hair"),
                person("林舟", "舟舟")
            ),
            null
        )
        val cast = NovelCastMarks.canonical(marks)
        assertEquals(listOf("林晚", "林舟"), cast.map { it.name })
        assertEquals("long black hair", cast.first().looks)
        assertTrue("晚晚" in cast.first().aliases.split(','))
        assertTrue("小林" in cast.first().aliases.split(','))
    }
}
