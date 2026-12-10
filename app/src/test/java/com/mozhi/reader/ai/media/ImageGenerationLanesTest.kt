package com.mozhi.reader.ai.media

import com.mozhi.reader.ai.client.ResolvedImageGeneration
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.feature.illustration.dispatchGenerationSlots
import io.mockk.mockk
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ImageGenerationLanesTest {
    private fun lane(id: String) = ResolvedImageGeneration(mockk(), id, settings = ImageApiSettings(baseUrl = "https://$id.example/v1"))
    @Test fun fullGenerationsUrlAndVersionedBaseShareOneLaneIdentity() {
        val versionedBase = ResolvedImageGeneration(mockk(), "provider-a", settings = ImageApiSettings(
            provider = ImageApiProvider.OPENAI_IMAGES, baseUrl = "https://images.example/draw/api/v1"
        ))
        val fullEndpoint = ResolvedImageGeneration(mockk(), "provider-b", settings = ImageApiSettings(
            provider = ImageApiProvider.OPENAI_IMAGES, baseUrl = "https://images.example/draw/api/v1/images/generations/"
        ))

        assertEquals(ImageGenerationLanes.identity(versionedBase), ImageGenerationLanes.identity(fullEndpoint))
    }

    @Test fun threeEndpointsOverlapButFourthWaitsAndSameEndpointSerializes() = runBlocking {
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
