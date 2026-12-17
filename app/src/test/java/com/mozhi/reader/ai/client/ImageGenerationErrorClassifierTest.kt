package com.mozhi.reader.ai.client

import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageGenerationErrorClassifierTest {
    @Test
    fun authFailuresAreNotRetriedAndMentionKeyOrPermission() {
        for (code in listOf(401, 403)) {
            val classified = ImageGenerationErrorClassifier.classify(null, code)
            assertEquals(ImageFailureCategory.AUTH_FAILED, classified.category)
            assertEquals(code, classified.httpStatus)
            assertFalse(classified.shouldRetry)
            assertEquals(0, classified.maxRetries)
            assertTrue(classified.userMessage.contains("API Key"))
            assertTrue(classified.userMessage.contains("无效") || classified.userMessage.contains("权限"))
        }
        val fromException = ImageGenerationErrorClassifier.classify(AiClientException.InvalidKey(403))
        assertEquals(ImageFailureCategory.AUTH_FAILED, fromException.category)
        assertEquals(403, fromException.httpStatus)
        assertFalse(fromException.shouldRetry)
    }

    @Test
    fun transientStatusesAreRetryableWithTwoRetries() {
        for (code in listOf(429, 500, 502, 503, 504)) {
            val classified = ImageGenerationErrorClassifier.classify(null, code)
            assertEquals(ImageFailureCategory.TRANSIENT_RETRYABLE, classified.category)
            assertEquals(code, classified.httpStatus)
            assertTrue(classified.shouldRetry)
            assertEquals(2, classified.maxRetries)
            assertTrue(classified.userMessage.isNotBlank())
        }
        assertEquals(429, ImageGenerationErrorClassifier.classify(AiClientException.RateLimited()).httpStatus)
        assertEquals(
            ImageFailureCategory.TRANSIENT_RETRYABLE,
            ImageGenerationErrorClassifier.classify(AiClientException.Http(502, "bad gateway")).category
        )
    }

    @Test
    fun timeoutIsUnknownResultAndNeverAutoRetried() {
        val direct = ImageGenerationErrorClassifier.classify(SocketTimeoutException("read timed out"))
        val wrapped = ImageGenerationErrorClassifier.classify(
            RuntimeException("wrapper", SocketTimeoutException("read timed out"))
        )
        val mapped = ImageGenerationErrorClassifier.classify(AiClientException.Timeout())
        for (classified in listOf(direct, wrapped, mapped)) {
            assertEquals(ImageFailureCategory.UNKNOWN_RESULT, classified.category)
            assertNull(classified.httpStatus)
            assertFalse(classified.shouldRetry)
            assertEquals(0, classified.maxRetries)
            assertTrue(classified.userMessage.contains("重复扣费") || classified.userMessage.contains("不会自动"))
        }
    }

    @Test
    fun invalidRequestStatusesAreNotRetried() {
        for (code in listOf(400, 422)) {
            val classified = ImageGenerationErrorClassifier.classify(null, code)
            assertEquals(ImageFailureCategory.REQUEST_INVALID, classified.category)
            assertEquals(code, classified.httpStatus)
            assertFalse(classified.shouldRetry)
            assertEquals(0, classified.maxRetries)
            assertTrue(classified.userMessage.contains("参数") || classified.userMessage.contains("提示词"))
        }
    }

    @Test
    fun preConnectFailuresAreNetworkUnreachable() {
        for (error in listOf(UnknownHostException("api.example.invalid"), ConnectException("connection refused"))) {
            val classified = ImageGenerationErrorClassifier.classify(error)
            assertEquals(ImageFailureCategory.NETWORK_UNREACHABLE, classified.category)
            assertNull(classified.httpStatus)
            assertTrue(classified.shouldRetry)
            assertEquals(2, classified.maxRetries)
        }
    }

    @Test
    fun unknownThrowableDefaultsToUnknownResultWithoutRetry() {
        val classified = ImageGenerationErrorClassifier.classify(IllegalStateException("unexpected"))
        assertEquals(ImageFailureCategory.UNKNOWN_RESULT, classified.category)
        assertFalse(classified.shouldRetry)
        assertEquals(0, classified.maxRetries)
    }

    @Test
    fun executorRetriesTransientFailureTwiceWithExponentialBackoff() = runBlocking {
        var attempts = 0
        val delays = mutableListOf<Long>()
        val error = runCatching {
            ImageGenerationErrorClassifier.executeWithPolicy(delayFn = { delays += it }) {
                attempts++
                throw AiClientException.Http(503, "upstream busy")
            }
        }.exceptionOrNull()

        assertEquals(3, attempts)
        assertEquals(listOf(1_000L, 2_000L), delays)
        assertTrue(error is AiClientException.Http)
    }

    @Test
    fun executorStopsAsSoonAsTransientRequestSucceeds() = runBlocking {
        var attempts = 0
        val delays = mutableListOf<Long>()
        val value = ImageGenerationErrorClassifier.executeWithPolicy(
            maxRetries = 2,
            delayFn = { delays += it }
        ) {
            attempts++
            if (attempts < 3) throw AiClientException.Http(429, "slow down")
            "ok"
        }

        assertEquals("ok", value)
        assertEquals(3, attempts)
        assertEquals(listOf(1_000L, 2_000L), delays)
    }

    @Test
    fun executorNeverRetriesAuthOrTimeoutFailures() = runBlocking {
        for (failure in listOf<Throwable>(
            AiClientException.InvalidKey(401),
            SocketTimeoutException("read timed out")
        )) {
            var attempts = 0
            val delays = mutableListOf<Long>()
            val error = runCatching {
                ImageGenerationErrorClassifier.executeWithPolicy(delayFn = { delays += it }) {
                    attempts++
                    throw failure
                }
            }.exceptionOrNull()

            assertEquals(1, attempts)
            assertTrue(delays.isEmpty())
            assertEquals(failure, error)
        }
    }

    @Test
    fun executorHonorsCallerMaxRetriesAndClassifierCap() = runBlocking {
        suspend fun runWith(maxRetries: Int): Pair<Int, List<Long>> {
            var attempts = 0
            val delays = mutableListOf<Long>()
            runCatching {
                ImageGenerationErrorClassifier.executeWithPolicy(
                    maxRetries = maxRetries,
                    delayFn = { delays += it }
                ) {
                    attempts++
                    throw AiClientException.Http(500, "busy")
                }
            }
            return attempts to delays
        }

        assertEquals(1 to emptyList<Long>(), runWith(0))
        assertEquals(2 to listOf(1_000L), runWith(1))
        assertEquals(3 to listOf(1_000L, 2_000L), runWith(5))
    }

    @Test
    fun imageClientSupportDelegatesToSharedClassifierAndRetryPolicy() = runBlocking {
        assertEquals(ImageFailureCategory.AUTH_FAILED, ImageClientSupport.classifyHttpFailure(403).category)
        assertEquals(ImageFailureCategory.TRANSIENT_RETRYABLE, ImageClientSupport.classifyHttpFailure(503).category)

        var attempts = 0
        val delays = mutableListOf<Long>()
        val error = runCatching {
            ImageClientSupport.executeWithControlledRetry(delayFn = { delays += it }) {
                attempts++
                throw ConnectException("connection refused")
            }
        }.exceptionOrNull()

        assertEquals(3, attempts)
        assertEquals(listOf(1_000L, 2_000L), delays)
        assertTrue(error is ConnectException)
    }
}