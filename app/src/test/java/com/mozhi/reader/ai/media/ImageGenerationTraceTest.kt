package com.mozhi.reader.ai.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageGenerationTraceTest {
    @Test fun savedImageAndLiveTaskSeeSameFilteredWirePayload() = kotlinx.coroutines.test.runTest {
        val payload = ImageRecipeCodec.json.parseToJsonElement("""{"prompt":"scene","parameters":{"steps":23,"image":"private image bytes"},"private_account":{"text":"private metadata"},"Authorization":"private credential"}""") as kotlinx.serialization.json.JsonObject
        var trace = ImageGenerationTrace().start(10)
        var saved: ImageWireAudit? = null
        withImageGenerationObserver({ trace = trace.record(it) }) {
            captureImageWire({ saved = it }) {
                com.mozhi.reader.ai.client.observeSerializedImageRequest("fixture", payload)
            }
        }
        assertEquals(mapOf("prompt" to "scene", "parameters.steps" to "23", "parameters.image" to "[image payload omitted]"), saved?.fields)
        val stored = ImageRecipe(savedAudit = trace.current?.requestAudit).encode()
        assertEquals(saved?.fields, ImageRecipeCodec.decode(stored)?.savedAudit?.wireFields)
        assertFalse(stored.contains("private"))
    }

    @Test
    fun phasesRecordOnlyObservedBoundariesAndFinishClosesCurrentPhase() {
        val trace = ImageGenerationTrace().start(10).phase(ImageGenerationPhase.Preparing, 11)
            .phase(ImageGenerationPhase.Requesting, 25).phase(ImageGenerationPhase.Persisting, 50)
            .finish(now = 68)

        assertEquals(10L, trace.current?.startedAt)
        assertEquals(68L, trace.current?.endedAt)
        assertEquals(listOf(ImageGenerationPhase.Preparing, ImageGenerationPhase.Requesting,
            ImageGenerationPhase.Persisting), trace.current?.phases?.map { it.phase })
        assertEquals(listOf(25L, 50L, 68L), trace.current?.phases?.map { it.endedAt })
    }

    @Test
    fun finishedAttemptIsImmutableAndNextPhaseStartsManualRetry() {
        val failed = ImageGenerationTrace().start(10).phase(ImageGenerationPhase.Requesting, 12)
            .finish(error = "timeout", now = 20)
        val unchanged = failed.finish(error = "overwritten", now = 30)
        val retried = unchanged.phase(ImageGenerationPhase.Preparing, 40)
            .bindChannel("relay", "image-model")

        assertSame(failed, unchanged)
        assertNotSame(failed, retried)
        assertEquals(2, retried.attempts.size)
        assertEquals("timeout", retried.attempts.first().error)
        assertEquals(20L, retried.attempts.first().endedAt)
        assertEquals("relay", retried.current?.channel)
        assertEquals("image-model", retried.current?.model)
        assertEquals(40L, retried.current?.phases?.single()?.startedAt)
    }

    @Test
    fun preparationMergesOnlyIntoFirstSlotAttemptAndKeepsRetryHistory() {
        val preparation = ImageGenerationTrace().start(1).phase(ImageGenerationPhase.Preparing, 2).finish(now = 5)
        val slot = ImageGenerationTrace().start(6).phase(ImageGenerationPhase.Preparing, 7)
            .phase(ImageGenerationPhase.Requesting, 9).finish(error = "first failed", now = 12)
            .phase(ImageGenerationPhase.Preparing, 20).phase(ImageGenerationPhase.Requesting, 22)
            .finish(error = "second failed", now = 26)

        val merged = preparation.mergedWith(slot)

        assertEquals(2, merged.attempts.size)
        assertEquals(1L, merged.attempts[0].startedAt)
        assertEquals("first failed", merged.attempts[0].error)
        assertEquals(12L, merged.attempts[0].endedAt)
        assertEquals(20L, merged.attempts[1].startedAt)
        assertEquals("second failed", merged.attempts[1].error)
        assertEquals(listOf(ImageGenerationPhase.Preparing, ImageGenerationPhase.Preparing,
            ImageGenerationPhase.Requesting), merged.attempts[0].phases.map { it.phase })
    }

    @Test
    fun cancelledAttemptClosesObservedPhaseAndDoesNotInventAnAttemptWithoutTrace() {
        val running = ImageGenerationTrace().start(3).phase(ImageGenerationPhase.Requesting, 8)
        val cancelled = running.finish(cancelled = true, now = 15)

        assertEquals(true, cancelled.current?.cancelled)
        assertEquals(15L, cancelled.current?.phases?.single()?.endedAt)
        assertTrue(ImageGenerationTrace().finish(cancelled = true, now = 15).attempts.isEmpty())
    }

    @Test
    fun requestAuditPersistsTextAndReferenceMetadataButNoImageBytes() {
        val audit = ImageRequestAudit(prompt = "white coat, silver sash", negative = "photo (medium)",
            references = listOf(ImageReferenceAudit("asset-1", ReferenceKind.CHARACTER, .7f)),
            imageToImageInput = true)
        val trace = ImageGenerationTrace().start(1).requestAudit(audit)
        val restored = ImageRecipeCodec.json.decodeFromString<ImageGenerationTrace>(
            ImageRecipeCodec.json.encodeToString(ImageGenerationTrace.serializer(), trace))

        assertEquals(audit, restored.current?.requestAudit)
        assertTrue(ImageRecipeCodec.json.encodeToString(ImageGenerationTrace.serializer(), restored)
            .contains("white coat, silver sash"))
    }

    @Test
    fun wireAuditIsPersistedWithImageBytesExcluded() {
        val trace = ImageGenerationTrace().start(1).wireAudit(ImageWireAudit("test", mapOf(
            "prompt" to "watercolor",
            "image" to "[image payload omitted]"
        )))
        val encoded = ImageRecipeCodec.json.encodeToString(ImageGenerationTrace.serializer(), trace)

        assertTrue(trace.current?.requestAudit?.serializedByProvider == true)
        assertEquals("watercolor", trace.current?.requestAudit?.wireFields?.get("prompt"))
        assertFalse(encoded.contains("Bearer "))
        assertFalse(encoded.contains("base64"))
    }

    @Test
    fun wireAuditKeepsEveryRetryAndMarksDiagnosticCopyTruncation() {
        val first = ImageWireAudit("NovelAI relay", mapOf("prompt" to "short"))
        val second = ImageWireAudit("NovelAI relay fallback", mapOf("prompt" to "x".repeat(8_000)),
            truncatedFieldLengths = mapOf("prompt" to 16_000))
        val trace = ImageGenerationTrace().start(1).wireAudit(first).wireAudit(second)

        val audit = trace.current?.requestAudit
        assertEquals(listOf(first, second), audit?.wireAttempts)
        assertEquals(16_000, audit?.wireTruncatedFieldLengths?.get("prompt"))
        assertEquals(8_000, audit?.wireFields?.get("prompt")?.length)
    }

    @Test
    fun promptPreparationReportPersistsLengthsBudgetAndTransformationFlags() {
        val preparation = PromptPreparationReport(
            sourceLength = 12_000,
            plannerInputLimit = 12_000,
            promptLength = 980,
            promptLimit = 1_000,
            negativeLength = 120,
            negativeLimit = 1_000,
            characterPromptLengths = listOf(240, 310),
            characterPromptLimit = 1_000,
            limitsAreEstimates = true,
            macroResolved = true,
            translatedToEnglish = true,
            characterTrackSupported = false,
            referenceCount = 2
        )
        val trace = ImageGenerationTrace().start(1)
            .requestAudit(ImageRequestAudit("prompt", "negative", preparation = preparation))
        val restored = ImageRecipeCodec.json.decodeFromString<ImageGenerationTrace>(
            ImageRecipeCodec.json.encodeToString(ImageGenerationTrace.serializer(), trace))

        assertEquals(preparation, restored.current?.requestAudit?.preparation)
        assertTrue(restored.current?.requestAudit?.preparation?.withinPromptBudget == true)
        assertTrue(restored.current?.requestAudit?.preparation?.withinCharacterBudget == true)
    }
}
