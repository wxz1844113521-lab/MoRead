package com.mozhi.reader.ai.media

import com.mozhi.reader.ai.client.AiClientException
import com.mozhi.reader.core.library.computeAdaptivePlannerBudget
import com.mozhi.reader.core.library.splitPassageIntoChunks
import com.mozhi.reader.core.library.summarizeChunksToVisualBeats
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImagePhaseThreeFourTest {

    @Test
    fun adaptiveBudgetSubtractsPromptAndCastOverhead() {
        val tight = computeAdaptivePlannerBudget(modelContextChars = 16_000, overheadChars = 10_000)
        assertEquals(5_200, tight)

        val generous = computeAdaptivePlannerBudget(modelContextChars = 32_000, overheadChars = 2_000)
        assertEquals(12_000, generous)

        val floored = computeAdaptivePlannerBudget(modelContextChars = 8_000, overheadChars = 7_500)
        assertEquals(2_000, floored)
    }

    @Test
    fun splitPassageIntoChunksPreservesParagraphBoundariesAndCapsCount() = runBlocking {
        val passage = (1..8).joinToString("\n") { "Paragraph $it: " + "x".repeat(450) }
        val chunks = splitPassageIntoChunks(passage, maxChunkChars = 1_000, maxChunks = 4)
        assertEquals(4, chunks.size)
        assertTrue(chunks.all { it.length <= 1_000 })

        val digest = summarizeChunksToVisualBeats(chunks) { idx, total, chunk ->
            "beat-$idx/$total(${chunk.take(11)})"
        }
        assertTrue(digest.contains("[Part 1/4] beat-1/4"))
        assertTrue(digest.contains("[Part 4/4] beat-4/4"))
    }

    @Test
    fun interactiveTaskStoreUpgradesStaleProcessCheckpointToInterruptedUnknown() {
        val dir = Files.createTempDirectory("task-store").toFile()
        try {
            val store = ImageStudioTaskStore(dir)
            val recipe = ImageRecipe(shot = ShotSpec(action = "walking in rain"))
            store.saveRunning(
                ImageStudioTaskCheckpoint(
                    taskId = "t-1",
                    bookId = 42L,
                    chapterIndex = 3,
                    source = "Rain fell on the slate roof.",
                    recipeJson = recipe.encode(),
                    processId = 1111,
                    startedAt = 100L
                )
            )
            // Same process while still running is not treated as an OS-killed orphan.
            assertNull(store.loadRecoverable(42L, currentPid = 1111))

            // Different PID means the previous process died mid-flight -> INTERRUPTED_UNKNOWN.
            val recovered = store.loadRecoverable(42L, currentPid = 2222)
            assertNotNull(recovered)
            assertEquals(InteractiveTaskStatus.INTERRUPTED_UNKNOWN, recovered!!.status)
            assertEquals(3, recovered.chapterIndex)

            // Other books do not inherit this checkpoint.
            assertNull(store.loadRecoverable(99L, currentPid = 2222))

            store.markCompleted()
            assertNull(store.loadRecoverable(42L, currentPid = 2222))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun queueGuardClassifiesErrorsAndPersistsAcrossRestarts() {
        assertEquals(
            ImageBatchErrorKind.AUTH,
            IllustrationQueueGuardStore.classifyError(AiClientException.Http(401, "invalid token"))
        )
        assertEquals(
            ImageBatchErrorKind.RATE_LIMIT,
            IllustrationQueueGuardStore.classifyError(AiClientException.Http(429, "too many requests"))
        )
        assertEquals(
            ImageBatchErrorKind.CONTENT_FILTER,
            IllustrationQueueGuardStore.classifyError(AiClientException.ContentFiltered("安全拦截"))
        )
        assertEquals(
            ImageBatchErrorKind.BUDGET_EXCEEDED,
            IllustrationQueueGuardStore.classifyError(IllegalArgumentException("主提示词超过预算"))
        )

        val dir = Files.createTempDirectory("queue-guard").toFile()
        try {
            val writer = IllustrationQueueGuardStore(dir)
            writer.save(
                IllustrationQueueGuardState(
                    bookId = 7L,
                    consecutiveFailures = 3,
                    circuitTripped = true,
                    lastErrorKind = ImageBatchErrorKind.RATE_LIMIT,
                    lastErrorMessage = "429"
                )
            )
            val reader = IllustrationQueueGuardStore(dir)
            val loaded = reader.load(7L)
            assertTrue(loaded.circuitTripped)
            assertEquals(3, loaded.consecutiveFailures)
            assertEquals(ImageBatchErrorKind.RATE_LIMIT, loaded.lastErrorKind)

            reader.clear(7L)
            val reset = reader.load(7L)
            assertEquals(0, reset.consecutiveFailures)
            assertEquals(false, reset.circuitTripped)
        } finally {
            dir.deleteRecursively()
        }
    }
}
