package com.mozhi.reader.feature.illustration

import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.media.ImageBillingDecision
import com.mozhi.reader.core.media.ImageBillingRisk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicInteger

class ImageStudioGenerationStateTest {
    private val recipes = listOf(
        ImageRecipe(seed = 11),
        ImageRecipe(seed = 12),
        ImageRecipe(seed = 13)
    )

    @Test
    fun initialSlotsStayInStableRecipeOrder() {
        val progress = ImageGenerationStateMachine.prepare(recipes)

        assertEquals(GenerationStage.Preparing, progress.stage)
        assertEquals(listOf(0, 1, 2), progress.slots.map { it.index })
        assertEquals(listOf(11L, 12L, 13L), progress.slots.map { it.recipe.seed })
        assertTrue(progress.slots.all { it.status == GenerationSlotStatus.Pending })
        assertEquals(0f, progress.fraction, 0f)
    }

    @Test
    fun partialSuccessKeepsFailedSlotAtItsOriginalPosition() {
        var progress = ImageGenerationStateMachine.prepare(recipes)
        progress = ImageGenerationStateMachine.requesting(progress, 0, GenerationStage.Requesting)
        progress = ImageGenerationStateMachine.succeeded(progress, 0, candidate("slot-0"))
        progress = ImageGenerationStateMachine.requesting(progress, 1, GenerationStage.Requesting)
        progress = ImageGenerationStateMachine.failed(progress, 1, "network")
        progress = ImageGenerationStateMachine.requesting(progress, 2, GenerationStage.Requesting)
        progress = ImageGenerationStateMachine.succeeded(progress, 2, candidate("slot-2"))
        progress = ImageGenerationStateMachine.finished(progress)

        assertEquals(2, progress.succeeded)
        assertEquals(1, progress.failed)
        assertEquals(listOf(true, false, true), progress.slots.map { it.candidate != null })
        assertEquals(listOf("slot-0", "slot-2"), progress.slots.mapNotNull { it.candidate?.imagePath })
        assertEquals(listOf(1), progress.failedIndices)
        assertEquals(GenerationStage.Finished, progress.stage)
        assertFalse(progress.inFlight)
    }

    @Test
    fun singleSlotRetryPreservesOtherCandidatesAndReusesRecipeAndSeed() {
        var progress = ImageGenerationStateMachine.prepare(recipes)
        progress = ImageGenerationStateMachine.succeeded(progress, 0, candidate("kept-0"))
        progress = ImageGenerationStateMachine.failed(progress, 1, "timeout")
        progress = ImageGenerationStateMachine.succeeded(progress, 2, candidate("kept-2"))
        progress = ImageGenerationStateMachine.finished(progress)

        val retried = ImageGenerationStateMachine.retry(progress, 1)
        requireNotNull(retried)

        assertEquals(12L, retried.slots[1].recipe.seed)
        assertEquals(GenerationSlotStatus.Running, retried.slots[1].status)
        assertEquals("kept-0", retried.slots[0].candidate?.imagePath)
        assertEquals("kept-2", retried.slots[2].candidate?.imagePath)
        assertEquals(1, retried.currentSlot)
    }

    @Test
    fun retryRejectsSuccessfulAndUnknownSlots() {
        val progress = ImageGenerationStateMachine.finished(
            ImageGenerationStateMachine.succeeded(
                ImageGenerationStateMachine.prepare(recipes),
                0,
                candidate("kept")
            )
        )

        assertNull(ImageGenerationStateMachine.retry(progress, 0))
        assertNull(ImageGenerationStateMachine.retry(progress, 99))
    }

    @Test
    fun cancellationMarksOnlyUnfinishedSlotsAndKeepsSuccessfulOnes() {
        var progress = ImageGenerationStateMachine.prepare(recipes)
        progress = ImageGenerationStateMachine.succeeded(progress, 0, candidate("kept"))
        progress = ImageGenerationStateMachine.requesting(progress, 1, GenerationStage.Requesting)
        val cancelled = ImageGenerationStateMachine.cancelUnfinished(progress)

        assertEquals(GenerationSlotStatus.Succeeded, cancelled.slots[0].status)
        assertEquals(GenerationSlotStatus.Cancelled, cancelled.slots[1].status)
        assertEquals(GenerationSlotStatus.Cancelled, cancelled.slots[2].status)
        assertEquals(1, cancelled.succeeded)
        assertEquals(GenerationStage.Finished, cancelled.stage)
    }

    @Test
    fun allFailedProgressIsFinishedAndRetryable() {
        var progress = ImageGenerationStateMachine.prepare(recipes)
        recipes.indices.forEach { index ->
            progress = ImageGenerationStateMachine.requesting(progress, index, GenerationStage.Requesting)
            progress = ImageGenerationStateMachine.failed(progress, index, "error-$index")
        }
        progress = ImageGenerationStateMachine.finished(progress)

        assertEquals(0, progress.succeeded)
        assertEquals(3, progress.failed)
        assertEquals(listOf(0, 1, 2), progress.failedIndices)
        assertEquals(1f, progress.fraction, 0f)
        assertEquals(GenerationSlotStatus.Running, ImageGenerationStateMachine.retry(progress, 0)?.slots?.first()?.status)
    }

    @Test
    fun concurrentSchedulerActuallyOverlapsAndHonorsLimit() = runBlocking {
        val active = AtomicInteger()
        val peak = AtomicInteger()
        val started = AtomicInteger()
        val results = dispatchGenerationSlots((0 until 6).toList(), maxConcurrency = 2) { index ->
            started.incrementAndGet()
            val now = active.incrementAndGet()
            peak.updateAndGet { old -> maxOf(old, now) }
            delay(40)
            active.decrementAndGet()
            index
        }

        assertEquals((0 until 6).toList(), results.map { it.getOrThrow() })
        assertEquals(2, peak.get())
        assertEquals(6, started.get())
    }

    @Test
    fun oneSlotFailureDoesNotCancelOtherConcurrentSlots() = runBlocking {
        val secondFinished = CompletableDeferred<Int>()
        val results = dispatchGenerationSlots(listOf(0, 1, 2), maxConcurrency = 2) { index ->
            when (index) {
                0 -> error("provider failed")
                1 -> {
                    delay(50)
                    secondFinished.complete(1)
                    1
                }
                else -> 2
            }
        }

        assertTrue(results[0].isFailure)
        assertEquals(1, results[1].getOrThrow())
        assertEquals(2, results[2].getOrThrow())
        assertEquals(1, secondFinished.await())
    }

    @Test
    fun cancellationKeepsCompletedResultsAndStopsPendingWork() = runBlocking {
        val firstDone = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val completed = AtomicInteger()
        val job = async {
            dispatchGenerationSlots(listOf(0, 1, 2), maxConcurrency = 1) { index ->
                if (index == 0) {
                    completed.incrementAndGet()
                    firstDone.complete(Unit)
                } else {
                    gate.await()
                    completed.incrementAndGet()
                }
            }
        }

        firstDone.await()
        job.cancel()
        val cancellation = runCatching { job.await() }.exceptionOrNull()

        assertTrue(cancellation != null)
        assertEquals(1, completed.get())
    }

    @Test
    fun channelDistributionIsStableAndRoundRobin() {
        val channels = listOf("primary", "relay-a", "relay-b")
        assertEquals(
            listOf("primary", "relay-a", "relay-b", "primary", "relay-a"),
            distributeAcrossChannels(listOf(0, 1, 2, 3, 4), channels)
        )
        assertTrue(distributeAcrossChannels(emptyList<Int>(), channels).isEmpty())
        assertTrue(distributeAcrossChannels(listOf(1), emptyList<String>()).isEmpty())
    }

    @Test
    fun channelBindingSurvivesFailureAndRetry() {
        var progress = ImageGenerationStateMachine.prepare(recipes)
        progress = ImageGenerationStateMachine.bindChannel(
            progress,
            1,
            presetId = "relay-a",
            channelName = "备用中转 A",
            backend = "NovelAI nai-diffusion-4-5-full"
        )
        progress = ImageGenerationStateMachine.failed(progress, 1, "timeout")
        progress = ImageGenerationStateMachine.finished(progress)

        val retried = requireNotNull(ImageGenerationStateMachine.retry(progress, 1))

        assertEquals("relay-a", retried.slots[1].presetId)
        assertEquals("备用中转 A", retried.slots[1].channelName)
        assertEquals(12L, retried.slots[1].recipe.seed)
        assertEquals(GenerationSlotStatus.Running, retried.slots[1].status)
    }

    @Test
    fun billingConfirmationListsEachRiskyChannelOnce() {
        val relay = ImageBillingDecision(
            risk = ImageBillingRisk.RELAY_UNKNOWN,
            effectiveSize = "832x1216",
            effectiveSteps = 23,
            summary = "832x1216 · 23步 · 实际费用未知"
        )
        val paid = ImageBillingDecision(
            risk = ImageBillingRisk.OFFICIAL_PAID_OR_UNKNOWN,
            effectiveSize = "1024x1536",
            effectiveSteps = 35,
            summary = "1024x1536 · 35步 · 可能触发 anlas 点费"
        )
        val safe = ImageBillingDecision(
            risk = ImageBillingRisk.FREE_SAFE,
            effectiveSize = "832x1216",
            effectiveSteps = 23,
            summary = "免费档"
        )

        val summary = generationBillingConfirmation(listOf(
            "中转 A" to relay,
            "官方方案" to paid,
            "免费方案" to safe,
            "中转 A" to relay
        ))

        assertEquals(2, summary.lines().size)
        assertTrue(summary.contains("中转 A：832x1216"))
        assertTrue(summary.contains("官方方案：1024x1536"))
        assertFalse(summary.contains("免费方案"))
    }

    private fun candidate(path: String) = IllustrationEntity(
        bookId = 1,
        prompt = "prompt",
        imagePath = path,
        createdAt = 1
    )
}
