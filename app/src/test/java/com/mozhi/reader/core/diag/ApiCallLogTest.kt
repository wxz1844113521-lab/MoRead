package com.mozhi.reader.core.diag

import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiCallLogTest {

    @Test
    fun `gemini style key query is redacted`() {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini:streamGenerateContent?alt=sse&key=AIzaSySECRET"
        val redacted = redactSensitiveQuery(url)
        assertFalse(redacted.contains("AIzaSySECRET"))
        assertTrue(redacted.contains("key=***"))
        assertTrue("无关参数保持原样", redacted.contains("alt=sse"))
    }

    @Test
    fun `common secret parameter names are redacted case-insensitively`() {
        val url = "https://api.example.com/v1/chat?API_KEY=abc&access_token=tok&normal=1"
        val redacted = redactSensitiveQuery(url)
        // 参数名保留（access_token 本身含 "tok"），断言只针对参数值。
        assertFalse(redacted.contains("=abc"))
        assertFalse(redacted.contains("=tok"))
        assertTrue(redacted.contains("API_KEY=***"))
        assertTrue(redacted.contains("access_token=***"))
        assertTrue(redacted.contains("normal=1"))
    }

    @Test
    fun `urls without sensitive queries pass through untouched`() {
        val url = "https://api.openai.com/v1/chat/completions"
        assertEquals(url, redactSensitiveQuery(url))
    }

    @Test
    fun `unparseable urls drop their query part entirely`() {
        val redacted = redactSensitiveQuery("not a url?key=secret")
        assertFalse(redacted.contains("secret"))
    }

    @Test
    fun `clipPreview keeps short text and truncates long text with a note`() {
        assertEquals("short", clipPreview("short", 100))
        val clipped = clipPreview("a".repeat(500), 100)
        assertTrue(clipped.startsWith("a".repeat(100)))
        assertTrue(clipped.contains("已截断"))
        assertTrue(clipped.contains("500"))
    }

    @Test
    fun `jsonl round trips and skips corrupt lines`() {
        val entries = listOf(
            ApiCallLogEntry(
                timestamp = 1_722_600_000_000,
                method = "POST",
                url = "https://api.openai.com/v1/chat/completions",
                status = 200,
                durationMs = 843,
                streaming = true,
                requestBytes = 2048,
                requestPreview = "{\"model\":\"gpt\"}",
                responseType = "text/event-stream",
                purpose = "整章规划"
            ),
            ApiCallLogEntry(
                timestamp = 1_722_600_100_000,
                method = "POST",
                url = "https://api.anthropic.com/v1/messages",
                status = 0,
                durationMs = 20_000,
                error = "SocketTimeoutException：timeout"
            )
        )
        val raw = buildString {
            appendLine(ApiCallLogCodec.encodeLine(entries[0]))
            appendLine("{corrupt json line")
            appendLine()
            appendLine(ApiCallLogCodec.encodeLine(entries[1]))
        }
        val decoded = ApiCallLogCodec.decodeLines(raw)
        assertEquals(entries, decoded)
        assertTrue(decoded[0].succeeded)
        assertFalse(decoded[1].succeeded)
    }

    @Test
    fun `decode of blank or missing content is empty`() {
        assertTrue(ApiCallLogCodec.decodeLines(null).isEmpty())
        assertTrue(ApiCallLogCodec.decodeLines("  \n ").isEmpty())
    }

    @Test
    fun `legacy jsonl without purpose decodes with empty purpose`() {
        val legacy = """{"timestamp":1,"method":"POST","url":"https://api.example.com/v1/chat/completions","status":200}"""
        val decoded = ApiCallLogCodec.decodeLines(legacy)
        assertEquals(1, decoded.size)
        assertEquals("", decoded[0].purpose)
    }

    @Test
    fun `purpose header is stripped before leaving the device`() {
        val original = Request.Builder()
            .url("https://api.example.com/v1/chat/completions")
            .header(API_CALL_PURPOSE_HEADER, "planning")
            .build()
        val (outbound, purpose) = stripPurposeHeader(original)
        assertNull(outbound.header(API_CALL_PURPOSE_HEADER))
        assertEquals("整章规划", purpose)
        val encoded = Request.Builder().url("https://api.example.com/v1/images/generations")
            .header(API_CALL_PURPOSE_HEADER, "%E7%94%9F%E5%9B%BE").build()
        assertEquals("生图", stripPurposeHeader(encoded).second)

        val plain = Request.Builder().url("https://api.example.com/v1/models").build()
        val (unchanged, absent) = stripPurposeHeader(plain)
        assertNull(unchanged.header(API_CALL_PURPOSE_HEADER))
        assertNull(absent)
    }

    @Test
    fun `purpose is inferred from endpoint path and planning body markers`() {
        assertEquals("生图", inferApiCallPurpose("https://image.novelai.net/ai/generate-image", "{}"))
        assertEquals("生图", inferApiCallPurpose("https://api.example.com/v1/images/generations", "{}"))
        assertEquals("整章规划", inferApiCallPurpose("https://relay.example/v1/chat/completions",
            "{\"messages\":[{\"content\":\"You are the storyboard planner\"}]}"))
        assertEquals("整章规划", inferApiCallPurpose("https://relay.example/v1/chat/completions",
            "{\"messages\":[{\"content\":\"你是小说插画编辑，请挑选分镜\"}]}"))
        assertEquals("对话/分析", inferApiCallPurpose("https://relay.example/v1/chat/completions",
            "{\"messages\":[{\"content\":\"你好\"}]}"))
        assertEquals("", inferApiCallPurpose("https://relay.example/v1/models", null))
    }

    @Test
    fun `interceptor strips purpose header and records explicit purpose`() {
        val store = mockk<ApiCallLogStore>(relaxed = true)
        every { store.recordingEnabled } returns true
        val recorded = slot<ApiCallLogEntry>()
        every { store.record(capture(recorded)) } just Runs
        val original = Request.Builder()
            .url("https://relay.example/v1/chat/completions")
            .header(API_CALL_PURPOSE_HEADER, "planning")
            .post("{\"messages\":[]}".toRequestBody("application/json".toMediaType()))
            .build()
        val sent = slot<Request>()
        val chain = mockk<Interceptor.Chain>()
        every { chain.request() } returns original
        every { chain.proceed(capture(sent)) } answers {
            Response.Builder().request(sent.captured).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK")
                .body("{}".toResponseBody("application/json".toMediaType())).build()
        }

        val response = ApiCallLogInterceptor(store).intercept(chain)

        assertEquals(200, response.code)
        assertNull(sent.captured.header(API_CALL_PURPOSE_HEADER))
        assertEquals("整章规划", recorded.captured.purpose)
    }

    @Test
    fun `interceptor still strips purpose header when recording is disabled`() {
        val store = mockk<ApiCallLogStore>(relaxed = true)
        every { store.recordingEnabled } returns false
        val original = Request.Builder()
            .url("https://relay.example/v1/chat/completions")
            .header(API_CALL_PURPOSE_HEADER, "image")
            .build()
        val sent = slot<Request>()
        val chain = mockk<Interceptor.Chain>()
        every { chain.request() } returns original
        every { chain.proceed(capture(sent)) } answers {
            Response.Builder().request(sent.captured).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").build()
        }

        ApiCallLogInterceptor(store).intercept(chain)

        assertNull(sent.captured.header(API_CALL_PURPOSE_HEADER))
        verify(exactly = 0) { store.record(any()) }
    }
}
