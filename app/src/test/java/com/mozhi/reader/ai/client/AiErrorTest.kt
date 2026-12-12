package com.mozhi.reader.ai.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiErrorTest {
    @Test
    fun authorizationErrorsKeepTheActualStatusWithoutDeclaringTheKeyInvalid() {
        for (status in listOf(401, 403)) {
            val error = httpError(status, "access denied")
            assertTrue(error is AiClientException.InvalidKey)
            assertTrue(error.message.orEmpty().contains(status.toString()))
            assertFalse(error.message.orEmpty().contains("Key 无效"))
        }
    }

    @Test
    fun channelWordIsNotMistakenForChinesePromptRejection() {
        assertFalse(isHanRejectionDetail("No available channel"))
        assertFalse(isHanRejectionDetail("channel temporarily unavailable"))
        assertFalse(isHanRejectionDetail("No available channel for model nai-diffusion-4-5-full"))
        assertFalse(isHanRejectionDetail("enhance image quality"))
    }

    @Test
    fun actualHanRejectionDetailsAreRecognized() {
        assertTrue(isHanRejectionDetail("han"))
        assertTrue(isHanRejectionDetail("Han detected"))
        assertTrue(isHanRejectionDetail("文本处理后仍包含 Han 字符"))
        assertTrue(isHanRejectionDetail("contains Han character"))
        assertTrue(isHanRejectionDetail("Han 字符"))
        assertTrue(isHanRejectionDetail("Han characters are not supported"))
        assertTrue(isHanRejectionDetail("only English prompts are supported"))
        assertTrue(isHanRejectionDetail("不支持中文"))
        assertTrue(isHanRejectionDetail("non-ASCII characters detected"))
    }

    @Test
    fun modelNotFoundIsNotRetriedAndHasDedicatedHint() {
        val detail = "No available channel for model nai-diffusion-unknown-model under group NovelAI分组"

        assertTrue(isModelNotFoundDetail(detail))
        assertFalse(isRetryableImageFailure(503, detail))
        val error = imageHttpError(503, detail) as AiClientException.Http
        assertTrue(error.message.orEmpty().contains("模型"))
        assertFalse(error.message.orEmpty().contains("暂时不可用"))
    }

    @Test
    fun transientAndRateLimitErrorsAreRetryable() {
        assertTrue(isRetryableImageFailure(500, "upstream overloaded"))
        assertTrue(isRetryableImageFailure(502, "bad gateway"))
        assertTrue(isRetryableImageFailure(503, "No available channel"))
        assertTrue(isRetryableImageFailure(429, "too many requests"))
        assertFalse(isRetryableImageFailure(400, "invalid request"))
        assertFalse(isRetryableImageFailure(500, "n 只接受 1"))
    }

    @Test
    fun batchSizeOneDetailIsRecognized() {
        assertTrue(isBatchSizeOneDetail("n 只接受 1"))
        assertTrue(isBatchSizeOneDetail("n must be 1"))
        assertTrue(isBatchSizeOneDetail("only supports n=1"))
        assertTrue(isBatchSizeOneDetail("batch size must be 1"))
        assertFalse(isBatchSizeOneDetail("No available channel"))
    }

    @Test
    fun transientChannelFailureUsesRetryMessageInsteadOfChinesePromptHint() {
        val error = imageHttpError(503, "No available channel") as AiClientException.Http

        assertEquals(503, error.code)
        assertTrue(error.message.orEmpty().contains("暂时不可用"))
        assertFalse(error.message.orEmpty().contains("只接受英文提示词"))
    }

    @Test
    fun fallbackFailureKeepsOriginalErrorAndExplainsWhatWasTried() {
        val error = AiClientException.FallbackExhausted(
            original = AiClientException.Http(500, "upstream overloaded"),
            fallback = AiClientException.Http(502, "bad gateway"),
            model = "nai-diffusion-4-5-full",
            size = "832x1216"
        )

        assertTrue(error.message.orEmpty().contains("upstream overloaded"))
        assertTrue(error.message.orEmpty().contains("bad gateway"))
        assertTrue(error.message.orEmpty().contains("精简提示词、基础参数与最短提示词"))
        assertTrue(error.message.orEmpty().contains("模型 nai-diffusion-4-5-full"))
        assertTrue(error.message.orEmpty().contains("尺寸 832x1216"))
    }

    @Test
    fun errorExtractionReadsTopLevelMessageAndCode() {
        assertEquals(
            "upstream overloaded [upstream_busy]",
            extractErrorMessage("""{"message":"upstream overloaded","code":"upstream_busy"}""")
        )
    }

    @Test
    fun errorExtractionReadsStringErrorAndNestedDialects() {
        assertEquals(
            "quota exceeded",
            extractErrorMessage("""{"error":"quota exceeded"}""")
        )
        assertEquals(
            "bad request [invalid_request]",
            extractErrorMessage("""{"error":{"message":"bad request","code":"invalid_request"}}""")
        )
    }

    @Test
    fun errorExtractionCleansHtmlAndPlainText() {
        assertEquals(
            "Bad gateway Han characters are not supported",
            extractErrorMessage("<html><body><h1>Bad gateway</h1><p>Han characters are not supported</p></body></html>")
        )
        assertEquals("plain upstream failure", extractErrorMessage("  plain upstream failure  "))
    }
}
