package com.mozhi.reader.ai.media

import com.mozhi.reader.ai.client.ResolvedImageGeneration
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.feature.illustration.dispatchGenerationSlots
import io.mockk.mockk
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ImageGenerationLanesTest {
    private fun lane(id: String) = ResolvedImageGeneration(mockk(), id, settings = ImageApiSettings(baseUrl = "https://$id.example/v1"))

    @Before fun resetBefore() = runBlocking { ImageGenerationLanes.resetForTests() }

    @After fun resetAfter() = runBlocking { ImageGenerationLanes.resetForTests() }

    @Test fun fullGenerationsUrlAndVersionedBaseShareOneLaneIdentity() {
        val versionedBase = ResolvedImageGeneration(mockk(), "provider-a", settings = ImageApiSettings(
            provider = ImageApiProvider.OPENAI_IMAGES, baseUrl = "https://images.example/draw/api/v1"
        ))
        val fullEndpoint = ResolvedImageGeneration(mockk(), "provider-b", settings = ImageApiSettings(
            provider = ImageApiProvider.OPENAI_IMAGES, baseUrl = "https://images.example/draw/api/v1/images/generations/"
        ))

        assertEquals(ImageGenerationLanes.identity(versionedBase), ImageGenerationLanes.identity(fullEndpoint))
    }

    @Test fun threeEndpointsOverlapAndSameEndpointSerializesByDefault() = runBlocking {
        withTimeout(5_000) {
            val started = AtomicInteger()
            val threeStarted = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val jobs = (0..3).map { index -> async {
                ImageGenerationLanes.withLane(lane("lane-$index")) {
                    if (started.incrementAndGet() == 3) threeStarted.complete(Unit)
                    release.await()
                }
            } }
            threeStarted.await()
            yield()
            assertEquals(3, started.get())
            release.complete(Unit)
            jobs.awaitAll()
            val running = AtomicInteger(); val peak = AtomicInteger()
            (0..4).map { async {
                ImageGenerationLanes.withLane(lane("same")) {
                    peak.accumulateAndGet(running.incrementAndGet(), ::maxOf)
                    yield(); running.decrementAndGet()
                }
            } }.awaitAll()
            assertEquals(1, peak.get())
        }
    }

    @Test fun concurrencyThreeSendsThreeSameEndpointRequestsSimultaneously(): Unit = runBlocking {
        withTimeout(5_000) {
            ImageGenerationLanes.setConcurrency(3)
            val started = AtomicInteger()
            val peak = AtomicInteger()
            val allThreeStarted = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val jobs = (0 until 3).map {
                async(start = CoroutineStart.UNDISPATCHED) {
                    ImageGenerationLanes.withLane(lane("same")) {
                        peak.accumulateAndGet(started.incrementAndGet(), ::maxOf)
                        if (started.get() == 3) allThreeStarted.complete(Unit)
                        release.await()
                    }
                }
            }
            withTimeout(2_000) { allThreeStarted.await() }
            assertEquals(3, peak.get())
            release.complete(Unit)
            jobs.awaitAll()
        }
    }

    @Test fun raisingConcurrencyAtRuntimeReleasesQueuedSameEndpointWaiters(): Unit = runBlocking {
        withTimeout(5_000) {
            val started = AtomicInteger()
            val release = CompletableDeferred<Unit>()
            val jobs = (0 until 3).map {
                async(start = CoroutineStart.UNDISPATCHED) {
                    ImageGenerationLanes.withLane(lane("same")) {
                        started.incrementAndGet()
                        release.await()
                    }
                }
            }
            assertEquals("默认并发 1 时同 endpoint 只允许一张在途", 1, started.get())
            ImageGenerationLanes.setConcurrency(3)
            yield()
            assertEquals("运行时调到 3 后应唤醒等待中的请求", 3, started.get())
            release.complete(Unit)
            jobs.awaitAll()
        }
    }
    @Test fun queuedRequestsForOneEndpointDoNotOccupyOtherEndpointsWorkerPermits() = runBlocking {
        withTimeout(5_000) {
            val otherStarted = CompletableDeferred<Unit>()
            val result = async {
                dispatchGenerationSlots(listOf("a", "a", "a", "b"), 2, laneKey = { it }) { key ->
                    if (key == "a") otherStarted.await() else otherStarted.complete(Unit)
                }
            }
            otherStarted.await()
            assertTrue(result.await().all { it.isSuccess })
        }
    }
}
