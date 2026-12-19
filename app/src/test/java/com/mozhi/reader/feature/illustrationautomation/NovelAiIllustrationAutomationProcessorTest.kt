package com.mozhi.reader.feature.illustrationautomation

import com.mozhi.reader.ai.client.AiClientException
import com.mozhi.reader.ai.illustrationv2.ShotStatus
import com.mozhi.reader.ai.illustrationv2.SessionFixture
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ai.illustrationv2.activeVersion
import com.mozhi.reader.ai.illustrationv2.replaceVersion
import com.mozhi.reader.ai.illustrationv2.NovelAiSessionGateway
import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustrationv2.host.HostChapterContext
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NovelAiIllustrationAutomationProcessorTest {
    @get:Rule val temporary = TemporaryFolder()

    private class RecordingProgress : IllustrationAutomationProgress {
        val events = mutableListOf<String>()
        val adoptedCounts = mutableListOf<Int>()
        var inFlight = false
        var adoptionAuthorized = false
        var onAnalysisPrepared: suspend (sessionId: String) -> Unit = {}

        override suspend fun beforeTextAnalysis(sessionId: String) {
            events += "text:$sessionId"
        }

        override suspend fun analysisPrepared(sessionId: String, expectedImages: Int) {
            events += "prepared:$sessionId:$expectedImages"
            onAnalysisPrepared(sessionId)
        }

        override suspend fun beforeImageRequest(requestKey: String, count: Int) {
            inFlight = true
            events += "request:$requestKey"
        }

        override suspend fun imageGenerated(sessionId: String, expectedImages: Int, generatedImages: Int) {
            inFlight = false
            events += "generated:$generatedImages"
        }

        override suspend fun imagesAdopted(sessionId: String, adoptedImages: Int) {
            check(adoptionAuthorized) { "imagesAdopted called before beforeAutomaticAdoption" }
            inFlight = false
            adoptedCounts += adoptedImages
            events += "adopted:$adoptedImages"
        }

        override suspend fun beforeAutomaticAdoption() {
            check(!inFlight) { "adoption attempted while an image request may still be in flight" }
            adoptionAuthorized = true
            events += "authorize"
        }
    }

    private class Harness(directory: File) {
        val fixture = SessionFixture(directory)
        val runtime: NovelAiIllustrationRuntime = mockk(relaxed = true)
        val sessionGateway: NovelAiSessionGateway = mockk(relaxed = true)
        val cooldownWaits = mutableListOf<Long>()
        val processor = NovelAiIllustrationAutomationProcessor(
            runtime,
            IllustrationPlanningThrottle.forTest(nowMillis = { 0L }, sleeper = { }, baseCooldownMillis = 0L)
        ).apply { interShotCooldownSleeper = { millis -> cooldownWaits += millis } }
        val body = "雨夜街道上，少女撑着伞慢慢走过。"
        val chapter = HostChapterContext(
            chapterTitle = "第一章",
            body = body,
            readableEnd = body.length,
            characters = emptyList(),
            outfits = emptyList(),
            schemes = emptyList(),
            notices = emptyList()
        )

        init {
            fixture.live = fixture.live.copy(fullChapterAuthorized = true)
            every { runtime.sessions } returns fixture.repository
            every { runtime.service } returns fixture.service
            every { runtime.gateway } returns sessionGateway
            coEvery { runtime.context(7L, 2, true, true) } returns chapter
            coEvery { runtime.activeNovelAiSchemeId(any()) } returns "scheme"
            coEvery { sessionGateway.configurationFingerprint("scheme") } returns "config-v1"
        }

        fun task() = IllustrationAutomationTask(
            id = "task-1",
            bookId = 7,
            chapterIndex = 2,
            sourceFingerprint = sha256(body),
            mode = IllustrationAutomationMode.IMMERSIVE,
            origin = IllustrationAutomationTask.Origin.CURRENT,
            status = IllustrationAutomationTask.Status.QUEUED,
            createdAt = 0,
            updatedAt = 0
        )

        fun immersivePolicy() = IllustrationAutomationPolicy(
            mode = IllustrationAutomationMode.IMMERSIVE,
            immersiveAuthorized = true
        )

        fun autoPolicy() = IllustrationAutomationPolicy(
            mode = IllustrationAutomationMode.AUTO_ILLUSTRATION
        )

        suspend fun markDraft(sessionId: String, shotId: String) {
            fixture.repository.update(sessionId) { session ->
                session.copy(shots = session.shots.map { shot ->
                    if (shot.id != shotId) shot else {
                        val active = shot.activeVersion()
                        shot.replaceVersion(active.copy(frozenPrompt = active.frozenPrompt.copy(draft = true)))
                    }
                })
            }
        }

        private fun sha256(text: String): String = MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    @Test
    fun stPresetPlansChapterOnceAndImmersiveAdoptsEachShotImmediately() = runBlocking {
        val harness = Harness(temporary.newFolder())
        every { harness.runtime.activeStDirectorPreset() } returns mockk<StPresetDocument>(relaxed = true)
        var createdId = ""
        coEvery { harness.runtime.startStDirectorChapter(7L, 2, any(), "scheme", any(), true, any(), true) } coAnswers {
            harness.fixture.create().also { createdId = it.id }
        }
        val progress = RecordingProgress()

        val outcome = harness.processor.process(harness.task(), harness.immersivePolicy(), progress)

        assertEquals(IllustrationAutomationOutcome.COMPLETED, outcome)
        coVerify(exactly = 1) {
            harness.runtime.startStDirectorChapter(7L, 2, any(), "scheme", any(), true, any(), true)
        }
        coVerify(exactly = 0) {
            harness.runtime.pickChapter(any(), any(), any(), any(), any(), any())
        }
        assertEquals(listOf(1, 2), progress.adoptedCounts)
        val events = progress.events
        val firstGenerate = events.indexOfFirst { it.startsWith("generated:") }
        val firstAuthorize = events.indexOfFirst { it == "authorize" }
        val secondRequest = events.indexOfLast { it.startsWith("request:") }
        assertTrue(firstGenerate in 0 until firstAuthorize)
        assertTrue(firstAuthorize < secondRequest)
        val shots = harness.fixture.repository.get(createdId).shots
        assertTrue(shots.all { it.status == ShotStatus.ADOPTED })
        assertTrue(shots.all { File(it.activeVersion().asset!!.path).exists() })
        // 两镜之间只冷却一次，最后一镜后不再等待。
        assertEquals(listOf(DEFAULT_IMAGE_COOLDOWN_MILLIS), harness.cooldownWaits)
        // startStDirectorChapter received flexibleAnchors = true only; analysis used the single ST plan.
    }

    @Test
    fun singleShotFailureContinuesLaterShotsKeepsAdoptedImageAndDoesNotReportCompleted() = runBlocking {
        val harness = Harness(temporary.newFolder())
        every { harness.runtime.activeStDirectorPreset() } returns mockk<StPresetDocument>(relaxed = true)
        var createdId = ""
        coEvery { harness.runtime.startStDirectorChapter(7L, 2, any(), "scheme", any(), true, any(), true) } coAnswers {
            harness.fixture.create().also {
                createdId = it.id
                harness.fixture.gateway.failPreparingFor = setOf(it.shots[1].id)
            }
        }
        val progress = RecordingProgress()

        val outcome = harness.processor.process(harness.task(), harness.immersivePolicy(), progress)

        assertEquals(IllustrationAutomationOutcome.FAILED, outcome)
        val session = harness.fixture.repository.get(createdId)
        val failed = session.shots.first { it.status == ShotStatus.FAILED }
        val adopted = session.shots.filter { it.status == ShotStatus.ADOPTED }
        assertEquals(1, adopted.size)
        assertEquals(listOf(1), progress.adoptedCounts)
        assertTrue(File(adopted.single().activeVersion().asset!!.path).exists())
        assertEquals(1, progress.events.count { it == "authorize" })
        // The failed shot stays recorded, and the already-adopted shot is never rolled back.
        assertEquals(ShotStatus.FAILED, failed.status)
        assertTrue(session.status != com.mozhi.reader.ai.illustrationv2.SessionStatus.COMPLETE)
    }

    @Test
    fun defaultUserPlansOnceWithBuiltinMultiShotInsteadOfLegacyPickChapter() = runBlocking {
        val harness = Harness(temporary.newFolder())
        every { harness.runtime.activeStDirectorPreset() } returns null
        var createdId = ""
        coEvery {
            harness.runtime.startBuiltinMultiShotChapter(7L, 2, any(), "scheme", any(), true, any(), any(), any())
        } coAnswers {
            harness.fixture.create().also { createdId = it.id }
        }
        val progress = RecordingProgress()

        val outcome = harness.processor.process(harness.task(), harness.immersivePolicy(), progress)

        assertEquals(IllustrationAutomationOutcome.COMPLETED, outcome)
        coVerify(exactly = 1) {
            harness.runtime.startBuiltinMultiShotChapter(7L, 2, any(), "scheme", any(), true, any(), any(), any())
        }
        coVerify(exactly = 0) {
            harness.runtime.pickChapter(any(), any(), any(), any(), any(), any())
        }
        assertEquals(listOf(1, 2), progress.adoptedCounts)
        val shots = harness.fixture.repository.get(createdId).shots
        assertTrue(shots.isNotEmpty() && shots.all { it.status == ShotStatus.ADOPTED })
    }

    @Test
    fun defaultUserFallsBackToLegacyPickChapterWhenBuiltinThrowsOrReturnsNull() = runBlocking {
        val harness = Harness(temporary.newFolder())
        every { harness.runtime.activeStDirectorPreset() } returns null
        coEvery {
            harness.runtime.startBuiltinMultiShotChapter(7L, 2, any(), "scheme", any(), true, any(), any(), any())
        } throws IllegalStateException("planner unavailable")
        val passages = listOf(
            SelectedPassage("one", 2, 10, 13, "雨停了", "anchor-one"),
            SelectedPassage("two", 2, 30, 33, "她回头", "anchor-two")
        )
        coEvery { harness.runtime.pickChapter(7L, 2, any(), true, any(), any()) } returns passages
        coEvery { harness.runtime.snapshot(7L, 2, any(), any(), "scheme", any(), true) } returns harness.fixture.live
        coEvery { harness.runtime.create(any(), any(), any(), any()) } coAnswers { harness.fixture.create() }
        val progress = RecordingProgress()

        val outcome = harness.processor.process(harness.task(), harness.immersivePolicy(), progress)

        assertEquals(IllustrationAutomationOutcome.COMPLETED, outcome)
        coVerify(exactly = 1) {
            harness.runtime.startBuiltinMultiShotChapter(7L, 2, any(), "scheme", any(), true, any(), any(), any())
        }
        coVerify(exactly = 1) {
            harness.runtime.pickChapter(7L, 2, any(), true, any(), any())
        }
        assertEquals(listOf(1, 2), progress.adoptedCounts)

        val nullHarness = Harness(temporary.newFolder())
        every { nullHarness.runtime.activeStDirectorPreset() } returns null
        coEvery {
            nullHarness.runtime.startBuiltinMultiShotChapter(7L, 2, any(), "scheme", any(), true, any(), any(), any())
        } returns null
        coEvery { nullHarness.runtime.pickChapter(7L, 2, any(), true, any(), any()) } returns passages
        coEvery { nullHarness.runtime.snapshot(7L, 2, any(), any(), "scheme", any(), true) } returns nullHarness.fixture.live
        coEvery { nullHarness.runtime.create(any(), any(), any(), any()) } coAnswers { nullHarness.fixture.create() }

        val fallbackOutcome = nullHarness.processor.process(
            nullHarness.task(), nullHarness.immersivePolicy(), RecordingProgress()
        )
        assertEquals(IllustrationAutomationOutcome.COMPLETED, fallbackOutcome)
        coVerify(exactly = 1) {
            nullHarness.runtime.pickChapter(7L, 2, any(), true, any(), any())
        }
    }

    @Test
    fun transientBuiltinFailureIsPreservedWhenLegacyFallbackAlsoFails() = runBlocking {
        val harness = Harness(temporary.newFolder())
        every { harness.runtime.activeStDirectorPreset() } returns null
        coEvery {
            harness.runtime.startBuiltinMultiShotChapter(7L, 2, any(), "scheme", any(), true, any(), any(), any())
        } throws AiClientException.Http(503, "overloaded")
        coEvery { harness.runtime.pickChapter(7L, 2, any(), true, any(), any()) } throws
            IllegalStateException("NO_VISUAL_SCENES")

        val error = runCatching {
            harness.processor.process(harness.task(), harness.immersivePolicy(), RecordingProgress())
        }.exceptionOrNull()

        assertTrue(error is AiClientException.Http)
        assertEquals(503, (error as AiClientException.Http).code)
    }

    @Test
    fun autoIllustrationContinuesAfterSingleShotFailureAndKeepsSuccessfulCandidate() = runBlocking {
        val harness = Harness(temporary.newFolder())
        every { harness.runtime.activeStDirectorPreset() } returns mockk<StPresetDocument>(relaxed = true)
        var createdId = ""
        coEvery { harness.runtime.startStDirectorChapter(7L, 2, any(), "scheme", any(), true, any(), true) } coAnswers {
            harness.fixture.create().also { created ->
                createdId = created.id
                harness.fixture.gateway.failPreparingFor = setOf(created.shots[1].id)
            }
        }
        val progress = RecordingProgress()

        val outcome = harness.processor.process(harness.task(), harness.autoPolicy(), progress)

        assertEquals(IllustrationAutomationOutcome.FAILED, outcome)
        val session = harness.fixture.repository.get(createdId)
        val succeeded = session.shots.first()
        val failed = session.shots.last()
        assertEquals(ShotStatus.CANDIDATE, succeeded.status)
        assertEquals(ShotStatus.FAILED, failed.status)
        assertEquals(listOf(succeeded.id), harness.fixture.gateway.sends)
        assertEquals(listOf(DEFAULT_IMAGE_COOLDOWN_MILLIS), harness.cooldownWaits)
        assertTrue(progress.adoptedCounts.isEmpty())
    }

    @Test
    fun immersiveSkipsOverBudgetDraftKeepsGeneratedShotAndReturnsNeedsApproval() = runBlocking {
        val harness = Harness(temporary.newFolder())
        every { harness.runtime.activeStDirectorPreset() } returns mockk<StPresetDocument>(relaxed = true)
        var createdId = ""
        coEvery { harness.runtime.startStDirectorChapter(7L, 2, any(), "scheme", any(), true, any(), true) } coAnswers {
            harness.fixture.create().also { createdId = it.id }
        }
        val progress = RecordingProgress()
        var draftMarked = false
        progress.onAnalysisPrepared = { sessionId ->
            val current = harness.fixture.repository.get(sessionId)
            val reviewed = current.shots.filter { it.status == ShotStatus.REVIEW && it.activeVersionId != null }
            if (!draftMarked && reviewed.size == 2) {
                draftMarked = true
                harness.markDraft(sessionId, reviewed.last().id)
            }
        }

        val outcome = harness.processor.process(harness.task(), harness.immersivePolicy(), progress)

        assertEquals(IllustrationAutomationOutcome.NEEDS_APPROVAL, outcome)
        val session = harness.fixture.repository.get(createdId)
        val generated = session.shots.first()
        val draft = session.shots.last()
        assertEquals(ShotStatus.ADOPTED, generated.status)
        assertTrue(File(generated.activeVersion().asset!!.path).exists())
        assertEquals(ShotStatus.REVIEW, draft.status)
        assertTrue(draft.activeVersion().frozenPrompt.draft)
        assertEquals(listOf(generated.id), harness.fixture.gateway.sends)
        assertEquals(listOf(1), progress.adoptedCounts)
        assertTrue(harness.cooldownWaits.isEmpty())
    }

    @Test
    fun allDraftChapterReturnsNeedsApprovalWithoutThrowingOrSendingImages() = runBlocking {
        val harness = Harness(temporary.newFolder())
        every { harness.runtime.activeStDirectorPreset() } returns mockk<StPresetDocument>(relaxed = true)
        var createdId = ""
        coEvery { harness.runtime.startStDirectorChapter(7L, 2, any(), "scheme", any(), true, any(), true) } coAnswers {
            harness.fixture.create().also { createdId = it.id }
        }
        val progress = RecordingProgress()
        var draftsMarked = false
        progress.onAnalysisPrepared = { sessionId ->
            val current = harness.fixture.repository.get(sessionId)
            val reviewed = current.shots.filter { it.status == ShotStatus.REVIEW && it.activeVersionId != null }
            if (!draftsMarked && reviewed.size == 2) {
                draftsMarked = true
                reviewed.forEach { harness.markDraft(sessionId, it.id) }
            }
        }

        val outcome = harness.processor.process(harness.task(), harness.immersivePolicy(), progress)

        assertEquals(IllustrationAutomationOutcome.NEEDS_APPROVAL, outcome)
        val session = harness.fixture.repository.get(createdId)
        assertTrue(session.shots.all { it.status == ShotStatus.REVIEW && it.activeVersion().frozenPrompt.draft })
        assertTrue(harness.fixture.gateway.sends.isEmpty())
        assertTrue(progress.adoptedCounts.isEmpty())
        assertTrue(harness.cooldownWaits.isEmpty())
    }
}