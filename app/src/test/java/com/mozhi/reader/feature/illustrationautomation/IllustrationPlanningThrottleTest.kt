package com.mozhi.reader.feature.illustrationautomation

import com.mozhi.reader.ai.client.AiClientException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IllustrationPlanningThrottleTest {

    @Test
    fun `serializes concurrent planning calls and enforces cooldown between them`() = runBlocking {
        var now = 0L
        val sleeps = mutableListOf<Long>()
        val throttle = IllustrationPlanningThrottle.forTest(
            nowMillis = { now },
            sleeper = { slept -> sleeps += slept; now += slept }
        )
        val active = AtomicInteger(0)
        val maxActive = AtomicInteger(0)

        val jobs = List(3) {
            launch {
                throttle.plan {
                    val current = active.incrementAndGet()
                    maxActive.updateAndGet { maxOf(it, current) }
                    delay(5)
                    active.decrementAndGet()
                }
            }
        }

        jobs.joinAll()
        assertEquals(1, maxActive.get())
        assertTrue(sleeps.all { it == 2_500L })
        assertTrue(sleeps.size <= 2)
        assertEquals(0, throttle.transientFailureCount)
    }

    @Test
    fun `transient failures escalate backoff from 5s to capped 30s and success resets it`() = runBlocking {
        var now = 1_000L
        val sleeps = mutableListOf<Long>()
        val throttle = IllustrationPlanningThrottle.forTest(
            nowMillis = { now },
            sleeper = { slept -> sleeps += slept; now += slept }
        )

        val expected = listOf(5_000L, 10_000L, 20_000L, 30_000L, 30_000L)
        expected.forEachIndexed { round, backoff ->
            val error = runCatching {
                throttle.plan { throw AiClientException.Http(503, "overloaded") }
            }.exceptionOrNull()
            assertTrue(error is AiClientException.Http)
            assertEquals(backoff, throttle.nextAllowedAt - now)
            assertEquals(round + 1, throttle.transientFailureCount)
        }

        runCatching { throttle.plan { "ok" } }
        assertEquals(30_000L, sleeps.last())
        assertEquals(0, throttle.transientFailureCount)
        assertEquals(2_500L, throttle.nextAllowedAt - now)

        runCatching { throttle.plan { throw AiClientException.RateLimited() } }
        assertEquals(5_000L, throttle.nextAllowedAt - now)
    }

    @Test
    fun `transient status codes include 429 502 503 504 and parse nested messages`() {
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
    }

    @Test
    fun `non transient failure still keeps cooldown without escalating`() = runBlocking {
        var now = 0L
        val throttle = IllustrationPlanningThrottle.forTest({ now }, { now += it })
        runCatching { throttle.plan { error("bad prompt") } }
        assertEquals(0, throttle.transientFailureCount)
        assertEquals(2_500L, throttle.nextAllowedAt - now)
    }
}