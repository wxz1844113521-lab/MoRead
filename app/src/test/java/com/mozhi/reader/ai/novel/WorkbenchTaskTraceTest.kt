package com.mozhi.reader.ai.novel

import com.mozhi.reader.ai.media.*
import com.mozhi.reader.core.database.entity.NovelWorkbenchTaskEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkbenchTaskTraceTest {
    private fun task(snapshot: String = "") = NovelWorkbenchTaskEntity(
        id = "image", bookId = 1, chapterIndex = 1, kind = "CG", assetKey = "1", label = "scene",
        sourceRevision = "r", createdAt = 1, updatedAt = 1, requestSnapshotJson = snapshot
    )

    @Test fun traceRoundTripKeepsFrozenRequestAndAddsAttemptHistory() {
        val snapshot = GenerationRequestSnapshot(
            recipe = ImageRecipe(promptOverride = "scene"), channels = listOf(
                GenerationChannelSnapshot("p", "Provider", "model", "hash")
            ), steps = 20, sampler = "", scale = 7f, aspectRatio = "", resolution = "",
            billingConfirmed = true
        )
        val trace = ImageGenerationTrace().start(10).bindChannel("Provider", "model")
            .phase(ImageGenerationPhase.Preparing, 10).phase(ImageGenerationPhase.Requesting, 20)
            .finish("network", now = 30)
        val updated = task(snapshot.encode()).withGenerationTrace(trace)
        val restored = GenerationRequestSnapshot.decode(updated.requestSnapshotJson)
        assertEquals("scene", restored?.recipe?.promptOverride)
        assertEquals("model", restored?.channels?.single()?.model)
        assertEquals("network", updated.generationTrace().current?.error)
        assertTrue(updated.hasFrozenGenerationRequest())
    }

    @Test fun traceOnlyLegacyRowsCanStillResolveCurrentRouting() {
        val updated = task().withGenerationTrace(ImageGenerationTrace().start(5))
        assertTrue(!updated.hasFrozenGenerationRequest())
        assertEquals(5L, updated.generationTrace().current?.startedAt)
    }

    @Test fun legacyFrozenSnapshotWithoutTraceStillDecodes() {
        val snapshot = GenerationRequestSnapshot(ImageRecipe(), emptyList(), 20, "", 7f, "", "", false)
        val fields = ImageRecipeCodec.json.parseToJsonElement(snapshot.encode()) as kotlinx.serialization.json.JsonObject
        val legacy = task(kotlinx.serialization.json.JsonObject(fields - "trace").toString())
        assertTrue(legacy.hasFrozenGenerationRequest())
        assertEquals(ImageGenerationTrace(), GenerationRequestSnapshot.decode(legacy.requestSnapshotJson)?.trace)
    }

    @Test fun interruptedAttemptKeepsOnlyObservedTimesAndPreservesHistoryOnRetry() {
        val original = ImageGenerationTrace().start(10).phase(ImageGenerationPhase.Preparing, 10)
            .phase(ImageGenerationPhase.Requesting, 20)
        val interrupted = task().withGenerationTrace(original).interruptedGenerationTrace("interrupted").generationTrace()
        assertEquals("interrupted", interrupted.current?.error)
        assertNull(interrupted.current?.endedAt)
        assertEquals(original.current?.phases, interrupted.current?.phases)
        val retried = interrupted.start(50).phase(ImageGenerationPhase.Preparing, 50).finish(now = 60)
        assertEquals(interrupted.current, retried.attempts.first())
        assertEquals(2, retried.attempts.size)
        assertEquals(60L, retried.current?.endedAt)
    }

    @Test fun currentSchemeRegenerationDropsFrozenRequestButKeepsVisibleSource() {
        val original = NovelWorkbenchTaskEntity("task", 1, 3, "INLINE", "scene", "Scene",
            prompt = "old final prompt", sourceText = "Selected passage", sourceRevision = "rev",
            recipeJson = ImageRecipe(shot = ShotSpec(action = "visible action")).encode(),
            requestSnapshotJson = "frozen", candidateJson = "old candidate", illustrationId = 9,
            status = "FAILED", error = "old failure", channelName = "old channel", createdAt = 1, updatedAt = 2)
        val fresh = original.forCurrentScheme()
        assertEquals("visible action", fresh.prompt)
        assertNotEquals(original.id, fresh.id)
        assertEquals(original.id, fresh.sourceTaskId)
        assertEquals("", fresh.recipeJson)
        assertEquals("", fresh.requestSnapshotJson)
        assertEquals("", fresh.candidateJson)
        assertNull(fresh.illustrationId)
        assertEquals("PENDING", fresh.status)
        assertEquals("old final prompt", original.prompt)
        assertEquals("frozen", original.requestSnapshotJson)
    }

    @Test fun recoveryDoesNotCreateTraceForUnrecordedLegacyOrRepairCorruptSnapshot() {
        val legacy = task()
        assertEquals(legacy, legacy.interruptedGenerationTrace("interrupted"))
        val corrupt = task("{broken")
        assertTrue(corrupt.hasFrozenGenerationRequest())
        assertEquals(corrupt, corrupt.interruptedGenerationTrace("interrupted"))
    }
}
