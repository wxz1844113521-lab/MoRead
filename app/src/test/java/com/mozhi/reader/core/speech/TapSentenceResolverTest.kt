package com.mozhi.reader.core.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TapSentenceResolverTest {

    @Test
    fun `点击正文任意字符得到整句`() {
        val body = "第一句话。第二句话！第三句话？"
        val tap = TapSentenceResolver.resolve(body, body.indexOf('二'))
        assertEquals("第二句话！", body.substring(tap!!.span.start, tap.span.end))
    }

    @Test
    fun `对白带上说话人`() {
        val body = "张三说：“今日天气不错。”李四点头。"
        val tap = TapSentenceResolver.resolve(body, body.indexOf("天气"))
        assertTrue(tap!!.isDialogue)
        assertEquals("张三", tap.speaker)
    }

    @Test
    fun `无法判断说话人时回落旁白`() {
        val body = "“有人吗？”远处传来回声。"
        val tap = TapSentenceResolver.resolve(body, body.indexOf("有人"))
        assertTrue(tap!!.isDialogue)
        assertNull(tap.speaker)
    }

    @Test
    fun `空白与越界不朗读`() {
        assertNull(TapSentenceResolver.resolve("  \n  ", 1))
        assertNull(TapSentenceResolver.resolve("", 0))
        val body = "一句话。"
        assertFalse(TapSentenceResolver.resolve(body, 99) == null)
    }

    @Test
    fun `旁白不带说话人`() {
        val body = "夜色沉了下来。张三说：“走吧。”"
        val tap = TapSentenceResolver.resolve(body, body.indexOf("夜色"))
        assertFalse(tap!!.isDialogue)
        assertNull(tap.speaker)
    }

    @Test
    fun `仅对白模式跳过旁白`() {
        val body = "夜色沉了下来。张三说：“走吧。”"
        assertNull(TapSentenceResolver.resolve(body, body.indexOf("夜色"), dialogueOnly = true))
        val tap = TapSentenceResolver.resolve(body, body.indexOf("走吧"), dialogueOnly = true)
        assertTrue(tap!!.isDialogue)
        assertEquals("张三", tap.speaker)
    }

    @Test
    fun `同一章的会话缓存与单次解析结果一致`() {
        val body = "第一句话。张三说：“第二句话。”"
        val session = TapSentenceResolver.session(body)
        val tap = session.resolve(body.indexOf("第二"))
        assertEquals(TapSentenceResolver.resolve(body, body.indexOf("第二")), tap)
    }
}
