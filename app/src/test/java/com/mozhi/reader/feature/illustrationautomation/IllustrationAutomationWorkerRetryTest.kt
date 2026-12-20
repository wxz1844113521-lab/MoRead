package com.mozhi.reader.feature.illustrationautomation

import com.mozhi.reader.ai.client.AiClientException
import java.io.IOException
import java.net.SocketTimeoutException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Deterministic automation failures stop immediately; transient/network ones retry up to the cap. */
class IllustrationAutomationWorkerRetryTest {

    @Test fun deterministicHttpAndDomainFailuresNeverRetry() {
        val failures = listOf(
            AiClientException.Http(400, "bad request"),
            AiClientException.Http(401, "unauthorized"),
            AiClientException.Http(403, "forbidden"),
            AiClientException.Http(404, "not found"),
            AiClientException.Http(422, "invalid"),
            AiClientException.InvalidKey(401),
            AiClientException.InvalidKey(403),
            IllegalArgumentException("CHAPTER_CHANGED"),
            IllegalArgumentException("NO_VISUAL_SCENES"),
            IllegalArgumentException("CHAPTER_AUTHORIZATION_MISSING"),
            IllegalStateException("bad state")
        )
        failures.forEach { failure ->
            assertFalse("${failure.javaClass.simpleName}: ${failure.message}",
                shouldRetryAutomationFailure(failure, runAttemptCount = 0))
        }
    }

    @Test fun transientAndNetworkFailuresRetryUntilAttemptCap() {
        val transient = listOf(
            AiClientException.Http(502, null),
            AiClientException.Http(503, null),
            AiClientException.Http(504, null),
            AiClientException.RateLimited(),
            AiClientException.Network(),
            AiClientException.Timeout(),
            IOException("connection reset"),
            SocketTimeoutException("timeout")
        )
        transient.forEach { failure ->
            listOf(0, 1, 2).forEach { attempt ->
                assertTrue("${failure.javaClass.simpleName} attempt=$attempt",
                    shouldRetryAutomationFailure(failure, attempt))
            }
            assertFalse("${failure.javaClass.simpleName} attempt=3",
                shouldRetryAutomationFailure(failure, 3))
        }
    }

    @Test fun attemptCapAppliesToDeterministicErrorsAndNetworkWrappedByIo() {
        assertFalse(shouldRetryAutomationFailure(IllegalArgumentException("CHAPTER_CHANGED"), 3))
        assertTrue(shouldRetryAutomationFailure(RuntimeException("wrapped", IOException("reset")), 0))
        assertFalse(shouldRetryAutomationFailure(RuntimeException("wrapped", IOException("reset")), 3))
        assertFalse(shouldRetryAutomationFailure(AiClientException.Http(400, "bad"), 2, maxRetryAttempts = 2))
    }
}