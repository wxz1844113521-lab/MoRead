package com.mozhi.reader.ai.media

import com.mozhi.reader.ai.client.ResolvedImageGeneration
import com.mozhi.reader.core.media.ImageApiSettings
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ImageGenerationSerialGateTest {
    @Test fun mixedEndpointsAndLegacyCallersShareOneSerialRequestPermit() = runBlocking {
        withTimeout(5_000) {
            val active = AtomicInteger()
            val peak = AtomicInteger()
            val finished = AtomicInteger()
            (0 until 8).map { index -> async {
                ImageGenerationSerialGate.withPermit {
                    val generate: suspend () -> Unit = {
                        peak.accumulateAndGet(active.incrementAndGet(), ::maxOf)
                        yield()
                        active.decrementAndGet()
                        finished.incrementAndGet()
                        Unit
                    }
                    if (index % 2 == 0) {
                        val resolved = ResolvedImageGeneration(mockk(), "lane-$index",
                            settings = ImageApiSettings(baseUrl = "https://lane-$index.example/v1"))
                        ImageGenerationLanes.withLane(resolved, generate)
                    } else generate()
                }
            } }.awaitAll()
            assertEquals(1, peak.get())
            assertEquals(8, finished.get())
        }
    }

    @Test fun minIntervalCooldownWaitsBetweenRequestsAndDefaultStaysFast() = runBlocking {
        withTimeout(5_000) {
            val finishes = mutableListOf<Long>()
            ImageGenerationSerialGate.withPermit(120L) {
                finishes += System.nanoTime()
                Unit
            }
            ImageGenerationSerialGate.withPermit(120L) {
                finishes += System.nanoTime()
                Unit
            }
            val gapMillis = (finishes[1] - finishes[0]) / 1_000_000L
            assertTrue("两次请求应至少间隔约 120ms，实际 ${gapMillis}ms", gapMillis >= 100L)
            val started = System.nanoTime()
            ImageGenerationSerialGate.withPermit { Unit }
            val zeroWaitMillis = (System.nanoTime() - started) / 1_000_000L
            assertTrue("默认无冷却调用不应明显拖慢，实际 ${zeroWaitMillis}ms", zeroWaitMillis < 80L)
        }
    }

    @Test fun cancellingDuringCooldownReleasesPermit() = runBlocking {
        withTimeout(5_000) {
            // Prime the previous-finish timestamp, then cancel while waiting for the cooldown.
            ImageGenerationSerialGate.withPermit(2_000L) { Unit }
            var secondRan = false
            val waiter = launch { ImageGenerationSerialGate.withPermit(2_000L) { secondRan = true } }
            yield()
            waiter.cancelAndJoin()
            assertEquals(false, secondRan)
            var nextRan = false
            ImageGenerationSerialGate.withPermit { nextRan = true }
            assertEquals(true, nextRan)
        }
    }

    @Test fun cancellingInFlightOrWaitingRequestsReleasesPermitWithoutRunningCancelledWaiter() = runBlocking {
        withTimeout(5_000) {
            val started = CompletableDeferred<Unit>()
            val never = CompletableDeferred<Unit>()
            val first = launch { ImageGenerationSerialGate.withPermit { started.complete(Unit); never.await() } }
            started.await()
            var cancelledWaiterSent = false
            val waiter = launch { ImageGenerationSerialGate.withPermit { cancelledWaiterSent = true } }
            yield()
            waiter.cancelAndJoin()
            first.cancelAndJoin()
            var nextRan = false
            ImageGenerationSerialGate.withPermit { nextRan = true }
            assertEquals(false, cancelledWaiterSent)
            assertEquals(true, nextRan)
        }
    }
}
