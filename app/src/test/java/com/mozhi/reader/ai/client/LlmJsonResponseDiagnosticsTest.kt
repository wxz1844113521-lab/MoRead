package com.mozhi.reader.ai.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LlmJsonResponseDiagnosticsTest {
    @Test fun asyncProxyStatusTextIsClassifiedAsPlainTextWithFriendlyMessage() {
        val raw = "✅ 请求已进入后台并发处理（并发路数：1），请稍后重新发送本条消息获取结果。"
        val diagnosis = LlmJsonResponseDiagnostics.diagnose(raw)
        assertEquals(LlmJsonResponseDiagnostics.Kind.NON_JSON_STATUS, diagnosis.kind)
        assertTrue(diagnosis.userMessage.contains("非 JSON 状态消息"))
        assertTrue(diagnosis.userMessage.contains("同步直出结果的模型通道"))
        assertTrue(diagnosis.userMessage.contains("原始返回摘要：✅ 请求已进入后台并发处理"))
        assertFalse(diagnosis.userMessage.contains("Unexpected JSON"))
        assertFalse(diagnosis.userMessage.contains("Serialization"))
    }

    @Test fun htmlErrorPageUsesHtmlDiagnostic() {
        val raw = "  <!DOCTYPE html><html><body><h1>502 Bad Gateway</h1></body></html>"
        val diagnosis = LlmJsonResponseDiagnostics.diagnose(raw)
        assertEquals(LlmJsonResponseDiagnostics.Kind.HTML_PAGE, diagnosis.kind)
        assertTrue(diagnosis.userMessage.contains("HTML 错误页"))
        assertTrue(diagnosis.userMessage.contains("原始返回摘要：<!DOCTYPE html>"))
    }

    @Test fun truncatedJsonAndEmptyReplyAreClassifiedSeparately() {
        val truncated = LlmJsonResponseDiagnostics.diagnose("{\"suggestions\":[")
        assertEquals(LlmJsonResponseDiagnostics.Kind.MALFORMED_JSON, truncated.kind)
        assertTrue(truncated.userMessage.contains("不完整或格式异常"))
        val empty = LlmJsonResponseDiagnostics.diagnose("  \n ")
        assertEquals(LlmJsonResponseDiagnostics.Kind.EMPTY, empty.kind)
        assertTrue(empty.userMessage.contains("空内容"))
    }

    @Test fun snippetCollapsesWhitespaceAndStaysWithinLimit() {
        val raw = "第一行\n\n第二行   第三行" + "很长".repeat(100)
        val snippet = LlmJsonResponseDiagnostics.snippet(raw)
        assertFalse(snippet.contains("\n"))
        assertTrue(snippet.contains("第一行 第二行 第三行"))
        assertTrue(snippet.length <= LlmJsonResponseDiagnostics.MAX_SNIPPET_CHARS)
        assertTrue(snippet.endsWith("…"))
        val messageSnippet = LlmJsonResponseDiagnostics.diagnose(raw).userMessage
            .substringAfter("原始返回摘要：")
        assertEquals(snippet, messageSnippet)
        assertTrue(messageSnippet.length <= 80)
    }
}