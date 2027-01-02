package com.mozhi.reader.ai.illustrationv2

import android.content.Context
import com.mozhi.reader.R
import com.mozhi.reader.ai.client.AiClientException
import com.mozhi.reader.ai.client.TRANSIENT_IMAGE_CODES
import com.mozhi.reader.ai.client.imageHttpError
import com.mozhi.reader.ai.client.isRetryableImageFailure
import com.mozhi.reader.ai.media.CharacterAnchorV2Support
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.KeyPermitPool
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.ai.media.ReferenceKind
import com.mozhi.reader.ai.media.ReferenceSpec
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.ai.media.UnifiedOutfitReader
import com.mozhi.reader.core.database.entity.StudioMaterialEntity
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationRepository
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.media.MaterialParts
import com.mozhi.reader.feature.illustrationautomation.AUTOMATION_BARRIER_STATUSES
import com.mozhi.reader.feature.illustrationautomation.IllustrationAutomationNotification
import com.mozhi.reader.feature.illustrationautomation.IllustrationAutomationWorker
import com.mozhi.reader.feature.illustrationautomation.localizedAutomationErrorRes
import com.mozhi.reader.feature.illustrationautomation.prepareRunnableAutomationTask
import com.mozhi.reader.feature.illustrationautomation.shouldRescheduleAfterExit
import com.mozhi.reader.feature.illustrationv2.center.IllustrationQueueGroup
import com.mozhi.reader.feature.illustrationv2.center.queueGroup
import com.mozhi.reader.feature.illustrationv2.center.queueStatusLabelRes
import com.mozhi.reader.feature.illustrationv2.center.queueTasks
import com.mozhi.reader.feature.reader.ReaderArtStripCurrentKind
import com.mozhi.reader.feature.reader.buildReaderArtStripModel
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase4P0HotfixTest {

    private fun sampleTask(
        id: String = "t1",
        status: IllustrationAutomationTask.Status,
        mode: IllustrationAutomationMode = IllustrationAutomationMode.AUTO_ILLUSTRATION,
        sessionId: String = "sess-1",
        generated: Int = 0,
        expected: Int = 0
    ) = IllustrationAutomationTask(
        id = id,
        bookId = 7L,
        chapterIndex = 2,
        sourceFingerprint = "fp",
        mode = mode,
        origin = IllustrationAutomationTask.Origin.CURRENT,
        status = status,
        sessionId = sessionId,
        generatedImages = generated,
        expectedImages = expected,
        createdAt = 1L,
        updatedAt = 2L
    )

    @Test fun exitRescheduleNeverLoopsOnUnknownPausedPlannedOrBarrierStatuses() = runBlocking {
        val repo = mockk<IllustrationAutomationRepository>()
        coEvery { repo.policy(7L) } returns IllustrationAutomationPolicy(mode = IllustrationAutomationMode.AUTO_ILLUSTRATION)

        listOf(
            IllustrationAutomationTask.Status.UNKNOWN_RESULT,
            IllustrationAutomationTask.Status.PAUSED,
            IllustrationAutomationTask.Status.PLANNED,
            IllustrationAutomationTask.Status.FAILED,
            IllustrationAutomationTask.Status.WAITING_FOR_READER
        ).forEach { status ->
            coEvery { repo.scheduledTasks(7L) } returns listOf(sampleTask(status = status))
            assertFalse("Status $status must not trigger follow-up reschedule", shouldRescheduleAfterExit(7L, repo))
        }

        coEvery { repo.scheduledTasks(7L) } returns listOf(sampleTask(status = IllustrationAutomationTask.Status.QUEUED))
        assertTrue(shouldRescheduleAfterExit(7L, repo))
        assertTrue(IllustrationAutomationTask.Status.UNKNOWN_RESULT in AUTOMATION_BARRIER_STATUSES)
        assertTrue(IllustrationAutomationTask.Status.PAUSED in AUTOMATION_BARRIER_STATUSES)
    }

    @Test fun prepareRunnableAutomationTaskNeverAutoResetsUnknownResult() = runBlocking {
        val repo = mockk<IllustrationAutomationRepository>(relaxed = true)
        val unknown = sampleTask(status = IllustrationAutomationTask.Status.UNKNOWN_RESULT, sessionId = "s-unk")
        val kept = prepareRunnableAutomationTask(unknown, repo)
        assertEquals(IllustrationAutomationTask.Status.UNKNOWN_RESULT, kept.status)
        coVerify(exactly = 0) { repo.saveProgress(any()) }

        val interrupted = sampleTask(status = IllustrationAutomationTask.Status.GENERATING, sessionId = "s-gen")
        val reset = prepareRunnableAutomationTask(interrupted, repo)
        assertEquals(IllustrationAutomationTask.Status.PLANNED, reset.status)
        coVerify(exactly = 1) { repo.saveProgress(any()) }
    }

    @Test fun http504IsExcludedFromTransientImageRetryCodesAndReportsBillingGuardMessage() {
        assertFalse(504 in TRANSIENT_IMAGE_CODES)
        assertFalse(isRetryableImageFailure(504, "gateway timeout"))
        assertTrue(isRetryableImageFailure(502, "bad gateway"))
        assertTrue(isRetryableImageFailure(503, "unavailable"))
        val mapped = imageHttpError(504, "upstream timeout") as AiClientException.Http
        assertEquals(504, mapped.code)
        assertTrue(mapped.detail.orEmpty().contains("504"))
        assertTrue(mapped.detail.orEmpty().contains("重复扣费"))
    }

    @Test fun keyPermitPoolReleasesPermitCleanlyWhenHolderOrWaiterIsCancelled() = runBlocking {
        val pool = KeyPermitPool(initialLimit = 1)
        val entered = CompletableDeferred<Unit>()
        val holder = launch {
            pool.withPermit {
                entered.complete(Unit)
                CompletableDeferred<Unit>().await()
            }
        }
        entered.await()
        val waiter = launch { pool.withPermit { Unit } }
        waiter.cancel()
        waiter.join()
        holder.cancel()
        holder.join()

        val acquired = withTimeout(2_000L) { pool.withPermit { "ok" } }
        assertEquals("ok", acquired)
    }

    @Test fun hasValidInputReferencesAllowsCapabilityTrimmedSubsetsWhileRejectingForeignIds() {
        val shaA = "a".repeat(64)
        val shaB = "b".repeat(64)
        val look1 = LookSpec(id = "l1", characterKey = "alice", name = "Alice", referenceIds = listOf("ref-alice"))
        val look2 = LookSpec(id = "l2", characterKey = "bob", name = "Bob", referenceIds = listOf("ref-bob"))
        val style = StyleSpec(referenceIds = listOf("ref-style"))
        val base = ImageRecipe(style = style, cast = listOf(look1, look2))

        // Channel with no reference support -> trimmed to empty list must pass.
        assertTrue(CharacterAnchorV2Support.hasValidInputReferences(base.copy(references = emptyList(), referenceVersions = emptyMap())))

        // Channel with maxCharacterReferences = 1 and exclusiveCharacterAndStyle = true -> single char ref passes.
        val trimmedSingle = base.copy(
            references = listOf(ReferenceSpec("ref-alice", ReferenceKind.CHARACTER, characterKey = "alice")),
            referenceVersions = mapOf("ref-alice" to shaA)
        )
        assertTrue(CharacterAnchorV2Support.hasValidInputReferences(trimmedSingle))

        // Style-only subset passes.
        val styleOnly = base.copy(
            references = listOf(ReferenceSpec("ref-style", ReferenceKind.STYLE)),
            referenceVersions = mapOf("ref-style" to shaB)
        )
        assertTrue(CharacterAnchorV2Support.hasValidInputReferences(styleOnly))

        // Foreign / tampered reference id must still be rejected.
        val foreign = base.copy(
            references = listOf(ReferenceSpec("ref-evil", ReferenceKind.STYLE)),
            referenceVersions = mapOf("ref-evil" to shaA)
        )
        assertFalse(CharacterAnchorV2Support.hasValidInputReferences(foreign))
    }

    @Test fun progressReporterUpdateExpectedAndResetForFallbackPreserveStateMachine() = runBlocking {
        val stored = AtomicReference(sampleTask(status = IllustrationAutomationTask.Status.QUEUED, sessionId = ""))
        val repo = mockk<IllustrationAutomationRepository>(relaxed = true)
        coEvery { repo.task("t1") } answers { stored.get() }
        coEvery { repo.policy(7L) } returns IllustrationAutomationPolicy(mode = IllustrationAutomationMode.AUTO_ILLUSTRATION)
        coEvery { repo.saveProgress(any()) } answers { stored.set(firstArg()); Unit }
        val context = mockk<Context>(relaxed = true)

        val reporter = IllustrationAutomationWorker.ProgressReporter(
            originalTask = stored.get(),
            initialPolicy = IllustrationAutomationPolicy(mode = IllustrationAutomationMode.AUTO_ILLUSTRATION),
            repository = repo,
            context = context,
            onForeground = {}
        )

        // Builtin multi-shot enters ANALYZING, fails before emitting shots -> reset allows fallback pickChapter.
        reporter.beforeTextAnalysis()
        assertEquals(IllustrationAutomationTask.Status.ANALYZING, stored.get().status)
        reporter.resetTextAnalysisForFallback()
        assertEquals(IllustrationAutomationTask.Status.QUEUED, stored.get().status)
        reporter.beforeTextAnalysis()
        assertEquals(IllustrationAutomationTask.Status.ANALYZING, stored.get().status)

        // Prepare session, enter GENERATING, then dynamically expand expectedImages without reverting to PLANNED.
        reporter.analysisPrepared("sess-1", 2)
        reporter.beforeImageRequest("req-1", 1)
        assertEquals(IllustrationAutomationTask.Status.GENERATING, stored.get().status)
        reporter.updateExpectedImages("sess-1", 5)
        assertEquals(IllustrationAutomationTask.Status.GENERATING, stored.get().status)
        assertEquals(5, stored.get().expectedImages)
        // Active request counter must remain intact so cancellation still flags UNKNOWN_RESULT.
        assertTrue(reporter.markUnknownIfRequestMayBeInFlight())
        assertEquals(IllustrationAutomationTask.Status.UNKNOWN_RESULT, stored.get().status)
    }

    @Test fun plannedSmartAssistedFlowsThroughQueueAndStatusStripAsReview() {
        val reviewTask = sampleTask(
            id = "rev",
            status = IllustrationAutomationTask.Status.PLANNED,
            mode = IllustrationAutomationMode.SMART_ASSISTED,
            expected = 3
        )
        assertEquals(listOf("rev"), queueTasks(listOf(reviewTask)).map { it.id })
        assertEquals(IllustrationQueueGroup.REVIEW, queueGroup(IllustrationAutomationTask.Status.PLANNED))
        assertEquals(R.string.v146_queue_status_review, queueStatusLabelRes(IllustrationAutomationTask.Status.PLANNED))

        val strip = buildReaderArtStripModel(listOf(reviewTask), currentChapterIndex = 2, inPlaceRedrawing = false)!!
        assertEquals(ReaderArtStripCurrentKind.REVIEW, strip.current?.kind)
        assertFalse(strip.current!!.canRetry)
    }

    @Test fun unifiedOutfitReaderPreservesMaterialNameInTitleField() {
        val studio = listOf(
            StudioMaterialEntity(
                id = "m1",
                name = "暗红礼服",
                kind = MaterialParts.KIND_OUTFIT,
                positive = "crimson evening gown",
                description = "丝绒暗红长礼服",
                createdAt = 1L,
                updatedAt = 1L
            )
        )
        val merged = UnifiedOutfitReader.merge(emptyList(), studio, "素材库服装")
        assertEquals(1, merged.size)
        val item = merged.single().items.single()
        assertEquals(UnifiedOutfitReader.STUDIO_CHARACTER_KEY, item.characterKey)
        assertEquals("暗红礼服", item.title)
        assertEquals("丝绒暗红长礼服", item.summary)
    }

    @Test fun localizedAutomationErrorClassifiesCommonEnglishFailuresAndPreservesChineseCopy() {
        assertEquals(R.string.v146_auto_err_auth, localizedAutomationErrorRes("HTTP 401 unauthorized"))
        assertEquals(R.string.v146_auto_err_budget, localizedAutomationErrorRes("402 Payment Required"))
        assertEquals(R.string.v146_auto_err_rate_limit, localizedAutomationErrorRes("HTTP 429 Too Many Requests"))
        assertEquals(R.string.v146_auto_err_timeout, localizedAutomationErrorRes("SocketTimeoutException: read timed out"))
        assertEquals(R.string.v146_auto_err_server, localizedAutomationErrorRes("502 Bad Gateway"))
        assertEquals(R.string.v146_auto_err_filter, localizedAutomationErrorRes("Blocked by safety content filter"))
        assertEquals(R.string.v146_auto_err_network, localizedAutomationErrorRes("Unable to resolve host api.example.com"))
        // Existing Chinese messages should pass through unchanged (null resource override).
        assertEquals(null, localizedAutomationErrorRes("模型超时"))
    }

    @Test fun batchSummaryNotificationFormatsCompletedMixedFailedAndReviewStates() {
        val ctx = mockk<Context>()
        io.mockk.every { ctx.getString(R.string.v146_notif_batch_done_ok, "雪中悍刀行", 3) } returns "ok:3"
        io.mockk.every { ctx.getString(R.string.v146_notif_batch_done_mixed, "雪中悍刀行", 2, 1) } returns "mixed:2:1"
        io.mockk.every { ctx.getString(R.string.v146_notif_batch_done_fail, "雪中悍刀行", 2) } returns "fail:2"
        io.mockk.every { ctx.getString(R.string.v146_notif_batch_done_review, "雪中悍刀行", 1) } returns "review:1"

        assertEquals("ok:3", IllustrationAutomationNotification.formatBatchSummaryMessage(ctx, "雪中悍刀行", 3, 0, 0))
        assertEquals("mixed:2:1", IllustrationAutomationNotification.formatBatchSummaryMessage(ctx, "雪中悍刀行", 2, 1, 0))
        assertEquals("fail:2", IllustrationAutomationNotification.formatBatchSummaryMessage(ctx, "雪中悍刀行", 0, 2, 0))
        assertEquals("review:1", IllustrationAutomationNotification.formatBatchSummaryMessage(ctx, "雪中悍刀行", 0, 0, 1))
        assertEquals(null, IllustrationAutomationNotification.formatBatchSummaryMessage(ctx, "雪中悍刀行", 0, 0, 0))
    }
}
