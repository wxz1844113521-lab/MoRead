package com.mozhi.reader.ai.client

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundLlmGateTest {

    @Test
    fun defaultsMatchTheSharedBackgroundPolicy() {
        assertEquals(2_500L, BackgroundLlmGate.DEFAULT_COOLDOWN_MILLIS)
        assertEquals(5_000L, BackgroundLlmGate.TRANSIENT_BACKOFF_BASE_MILLIS)
        assertEquals(30_000L, BackgroundLlmGate.MAX_BACKOFF_MILLIS)
        assertEquals(setOf(429, 502, 503, 504), BackgroundLlmGate.TRANSIENT_STATUS_CODES)
        assertSame(BackgroundLlmGate.shared, BackgroundLlmGate.shared)
    }

    @Test
    fun serializesConcurrentCallsAndEnforcesCooldownBetweenThem() = runBlocking {
        var now = 0L
        val sleeps = mutableListOf<Long>()
        val gate = BackgroundLlmGate.forTest(
            nowMillis = { now },
            sleeper = { slept -> sleeps += slept; now += slept }
        )
        val active = AtomicInteger(0)
        val maxActive = AtomicInteger(0)

        val jobs = List(3) {
            launch {
                gate.run {
                    val current = active.incrementAndGet()
                    maxActive.updateAndGet { maxOf(it, current) }
                    delay(5)
                    active.decrementAndGet()
                }
            }
        }

        jobs.joinAll()
        assertEquals(1, maxActive.get())
        assertTrue(sleeps.all { it == BackgroundLlmGate.DEFAULT_COOLDOWN_MILLIS })
        assertTrue(sleeps.size <= 2)
        assertEquals(0, gate.transientFailureCount)
    }

    @Test
    fun transientFailuresEscalateFrom5sTo30sCapAndResetAfterSuccess() = runBlocking {
        var now = 1_000L
        val sleeps = mutableListOf<Long>()
        val gate = BackgroundLlmGate.forTest(
            nowMillis = { now },
            sleeper = { slept -> sleeps += slept; now += slept }
        )

        val expected = listOf(5_000L, 10_000L, 20_000L, 30_000L, 30_000L)
        expected.forEachIndexed { round, backoff ->
            val error = runCatching {
                gate.run { throw AiClientException.Http(503, "overloaded") }
            }.exceptionOrNull()
            assertTrue(error is AiClientException.Http)
            assertEquals(backoff, gate.nextAllowedAt - now)
            assertEquals(round + 1, gate.transientFailureCount)
        }

        runCatching { gate.run { "ok" } }
        assertEquals(30_000L, sleeps.last())
        assertEquals(0, gate.transientFailureCount)
        assertEquals(2_500L, gate.nextAllowedAt - now)

        runCatching { gate.run { throw AiClientException.RateLimited() } }
        assertEquals(5_000L, gate.nextAllowedAt - now)
        assertEquals(1, gate.transientFailureCount)
    }

    @Test
    fun cancellationIsRethrownWithoutEscalatingBackoff() = runBlocking {
        var now = 100L
        val gate = BackgroundLlmGate.forTest(nowMillis = { now }, sleeper = { now += it })

        val error = runCatching {
            gate.run { throw CancellationException("cancelled by caller") }
        }.exceptionOrNull()

        assertTrue(error is CancellationException)
        assertEquals("cancelled by caller", error?.message)
        assertEquals(0, gate.transientFailureCount)
        assertEquals(0L, gate.nextAllowedAt)
        assertEquals(100L, now)
    }

    @Test
    fun nonTransientFailureKeepsCooldownWithoutEscalating() = runBlocking {
        var now = 0L
        val gate = BackgroundLlmGate.forTest({ now }, { now += it })
        val error = runCatching { gate.run { error("bad prompt") } }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
        assertEquals(0, gate.transientFailureCount)
        assertEquals(2_500L, gate.nextAllowedAt - now)
    }

    @Test
    fun statusHelpersRecognizeTransientFailuresThroughNestedCausesAndMessages() {
        assertTrue(isTransientPlanningError(AiClientException.Http(502, null)))
        assertTrue(isTransientPlanningError(AiClientException.Http(503, null)))
        assertTrue(isTransientPlanningError(AiClientException.Http(504, null)))
        assertTrue(isTransientPlanningError(AiClientException.RateLimited()))
        assertFalse(isTransientPlanningError(AiClientException.Http(500, "boom")))
        assertFalse(isTransientPlanningError(IllegalArgumentException("HTTP 400 bad request")))
        assertEquals(503, httpStatusCodeOf(IllegalStateException("relay HTTP 503 busy")))
        assertEquals(429, httpStatusCodeOf(AiClientException.FallbackExhausted(AiClientException.RateLimited())))
        assertEquals(502, httpStatusCodeOf(AiClientException.FallbackExhausted(
            AiClientException.Network(), AiClientException.Http(502, null))))
        assertEquals(504, httpStatusCodeOf(RuntimeException("wrapper", IllegalStateException("HTTP 504"))))
    }
}