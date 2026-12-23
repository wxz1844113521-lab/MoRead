package com.mozhi.reader.core.illustrationv2.host

import android.content.Context
import com.mozhi.reader.ai.illustrationv2.GenerationSession
import com.mozhi.reader.ai.illustrationv2.GenerationSessionInput
import com.mozhi.reader.ai.illustrationv2.NovelAiSessionGateway
import com.mozhi.reader.ai.illustrationv2.PlannedShot
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ai.illustrationv2.SessionInvalidException
import com.mozhi.reader.ai.illustrationv2.SessionStatus
import com.mozhi.reader.ai.illustrationv2.ShotStatus
import com.mozhi.reader.ai.lorebook.LoreSnapshot
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.dao.IllustrationAutomationDao
import com.mozhi.reader.core.database.entity.ChapterEntity
import com.mozhi.reader.core.database.entity.IllustrationAutomationTaskEntity
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationRepository
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustrationv2.GenerationSessionStore
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.feature.illustrationautomation.IllustrationAutomationOutcome
import com.mozhi.reader.feature.illustrationautomation.IllustrationAutomationProgress
import com.mozhi.reader.feature.illustrationautomation.IllustrationAutomationScheduler
import com.mozhi.reader.feature.illustrationautomation.IllustrationPlanningThrottle
import com.mozhi.reader.feature.illustrationautomation.NovelAiIllustrationAutomationProcessor
import com.mozhi.reader.feature.illustrationv2.host.clearChapterSessionsAndAdopted
import com.mozhi.reader.feature.reader.engine.ArtPlaceholderState
import com.mozhi.reader.feature.reader.engine.buildChapterArtPlaceholders
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class V1396PlaceholderAndReplanTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun sampleInput(bookId: Long = 1L, chapterIndex: Int = 2, authorized: Boolean = true) = GenerationSessionInput(
        bookId = bookId,
        chapterIndex = chapterIndex,
        stableAnchor = "anchor",
        passages = listOf(
            SelectedPassage("p1", chapterIndex, 10, 30, "第一幕", "a1"),
            SelectedPassage("p2", chapterIndex, 200, 220, "第二幕", "a2")
        ),
        bodyHash = "h",
        authorizedChapterIndexes = setOf(chapterIndex),
        authorizedEndOffsets = mapOf(chapterIndex to 1000),
        characterSnapshot = emptyList(),
        lore = LoreSnapshot.EMPTY,
        recipe = ImageRecipe(),
        schemeId = "nai",
        configFingerprint = "cfg",
        fullChapterAuthorized = authorized
    )

    @Test fun generationSessionStoreSharesRevisionsAcrossInstancesForSameFile() = runTest {
        val file = File(tmp.root, "sessions-v2.json")
        val writer = GenerationSessionStore(file)
        val reader = GenerationSessionStore(File(file.absolutePath))
        val before = reader.revisions.value
        val session = GenerationSession(
            id = "s-rev", input = sampleInput(), shots = emptyList(),
            status = SessionStatus.RUNNING, updatedAt = 1L
        )
        writer.update { listOf(session) }
        assertEquals(before + 1L, reader.revisions.value)
        assertEquals(writer.revisions.value, reader.revisions.value)

        writer.update { emptyList() }
        assertEquals(before + 2L, reader.revisions.value)
    }

    @Test fun placeholderLifecycleShowsLiveProgressRemovesAdoptedAndDropsIdleGhosts() {
        val input = sampleInput(bookId = 7L, chapterIndex = 3)
        val running = GenerationSession(
            id = "live",
            input = input,
            status = SessionStatus.RUNNING,
            updatedAt = 100L,
            shots = listOf(
                PlannedShot("sh1", 0, listOf("p1"), "雨檐", status = ShotStatus.UNANALYZED),
                PlannedShot("sh2", 1, listOf("p2"), "灯下", status = ShotStatus.REQUESTING)
            )
        )
        // 1. Streaming just started (even before Room task Flow ticks): session.status == RUNNING shows both.
        val initial = listOf(running).buildChapterArtPlaceholders(
            bookId = 7L, chapterIndex = 3, adoptedOffsets = emptySet(),
            labelForState = { it.wireKey }, hasActiveTask = false
        )
        assertEquals(listOf("sh1", "sh2"), initial.map { it.placeholderShotId })
        assertEquals(ArtPlaceholderState.PLANNING.wireKey, initial[0].placeholderKind)
        assertEquals(ArtPlaceholderState.GENERATING.wireKey, initial[1].placeholderKind)

        // 2. Shot 1 adopted (offset 10 -> within 80 chars): disappears immediately, shot 2 remains.
        val partial = listOf(running).buildChapterArtPlaceholders(
            bookId = 7L, chapterIndex = 3, adoptedOffsets = setOf(15),
            labelForState = { it.wireKey }, hasActiveTask = true
        )
        assertEquals(listOf("sh2"), partial.map { it.placeholderShotId })

        // 3. Finished session with no active task: leftover UNANALYZED/REVIEW/REQUESTING ghosts are dropped.
        val finished = running.copy(status = SessionStatus.READY, updatedAt = 200L)
        val idle = listOf(finished).buildChapterArtPlaceholders(
            bookId = 7L, chapterIndex = 3, adoptedOffsets = emptySet(),
            labelForState = { it.wireKey }, hasActiveTask = false
        )
        assertTrue(idle.isEmpty())
    }

    @Test fun processorDropsOrphanSessionAndReplansOnceOnSessionInvalidException() = runBlocking {
        val runtime = mockk<NovelAiIllustrationRuntime>(relaxed = true)
        val pipeline = mockk<StreamingChapterIllustrationPipeline>()
        val throttle = IllustrationPlanningThrottle.forTest({ 0L }, {}, baseCooldownMillis = 0L)
        val processor = NovelAiIllustrationAutomationProcessor(runtime, throttle, pipeline)
        val progress = mockk<IllustrationAutomationProgress>(relaxed = true)
        val policy = IllustrationAutomationPolicy(mode = IllustrationAutomationMode.IMMERSIVE, immersiveAuthorized = true)
        val gateway = mockk<NovelAiSessionGateway>(relaxed = true)
        every { runtime.gateway } returns gateway
        coEvery { gateway.configurationFingerprint(any()) } returns "fp"
        coEvery { runtime.activeNovelAiSchemeId(any()) } returns "nai"
        coEvery { runtime.context(any(), any(), any()) } returns HostChapterContext(
            chapterTitle = "", body = "", readableEnd = 0, characters = emptyList(),
            outfits = emptyList(), schemes = emptyList(), notices = emptyList()
        )

        // Case A: orphan sessionId missing from sessions-v2.json -> drops sessionId and runs streaming pipeline.
        coEvery { runtime.sessions.get("missing-id") } throws NoSuchElementException("missing")
        coEvery {
            pipeline.processChapter(match { it.sessionId.isEmpty() }, policy, progress, any(), any(), any(), any(), any())
        } returns IllustrationAutomationOutcome.COMPLETED
        val orphanTask = IllustrationAutomationTask(
            id = "t-orphan", bookId = 1L, chapterIndex = 2, sourceFingerprint = "fp",
            mode = IllustrationAutomationMode.IMMERSIVE, origin = IllustrationAutomationTask.Origin.CURRENT,
            status = IllustrationAutomationTask.Status.QUEUED, sessionId = "missing-id", createdAt = 1L, updatedAt = 2L
        )
        assertEquals(IllustrationAutomationOutcome.COMPLETED, processor.process(orphanTask, policy, progress))
        coVerify(exactly = 1) {
            pipeline.processChapter(match { it.sessionId.isEmpty() }, policy, progress, any(), any(), any(), any(), any())
        }

        // Case B: stale cross-version session raises SessionInvalidException -> replans fresh once via streaming.
        val staleSession = GenerationSession(
            id = "stale-id", input = sampleInput(bookId = 1L, chapterIndex = 2),
            shots = emptyList(), status = SessionStatus.READY, updatedAt = 1L
        )
        coEvery { runtime.sessions.get("stale-id") } returns staleSession
        coEvery { runtime.service.recover() } throws SessionInvalidException(ShotStatus.REVIEW, "快照变化")
        val staleTask = orphanTask.copy(id = "t-stale", sessionId = "stale-id")
        assertEquals(IllustrationAutomationOutcome.COMPLETED, processor.process(staleTask, policy, progress))
        coVerify(exactly = 2) {
            pipeline.processChapter(match { it.sessionId.isEmpty() }, policy, progress, any(), any(), any(), any(), any())
        }
    }

    @Test fun forceReplanResetsCompletedAndPlannedTasksWhileBatchSkipsCompleted() = runTest {
        val dao = mockk<IllustrationAutomationDao>(relaxed = true)
        val repo = IllustrationAutomationRepository(dao)
        val completed = IllustrationAutomationTaskEntity(
            id = "t-done", bookId = 12L, chapterIndex = 3, sourceFingerprint = "hash",
            mode = "IMMERSIVE", origin = "CURRENT", status = "COMPLETED",
            sessionId = "old-session", expectedImages = 4, generatedImages = 4, adoptedImages = 4,
            error = "old", createdAt = 1L, updatedAt = 2L
        )
        coEvery { dao.task(12L, 3, "hash") } returns completed

        // Batch mode (forceReplan = false): keeps COMPLETED untouched.
        val skipped = repo.enqueueOrRequeue(
            bookId = 12L, chapterIndex = 3, sourceFingerprint = "hash",
            mode = IllustrationAutomationMode.IMMERSIVE, origin = IllustrationAutomationTask.Origin.PREGENERATE,
            now = 50L, forceReplan = false
        )
        assertEquals(IllustrationAutomationTask.Status.COMPLETED, skipped.status)
        assertEquals("old-session", skipped.sessionId)
        coVerify(exactly = 0) { dao.saveTask(any()) }

        // Single-chapter Draw Chapter (forceReplan = true): resets to QUEUED and clears sessionId + counters.
        val replanned = repo.enqueueOrRequeue(
            bookId = 12L, chapterIndex = 3, sourceFingerprint = "hash",
            mode = IllustrationAutomationMode.IMMERSIVE, origin = IllustrationAutomationTask.Origin.CURRENT,
            now = 60L, forceReplan = true
        )
        assertEquals(IllustrationAutomationTask.Status.QUEUED, replanned.status)
        assertEquals("", replanned.sessionId)
        assertEquals(0, replanned.expectedImages)
        assertEquals(0, replanned.generatedImages)
        assertEquals(0, replanned.adoptedImages)
        assertEquals("", replanned.error)
        coVerify(exactly = 1) {
            dao.saveTask(match { it.id == "t-done" && it.status == "QUEUED" && it.sessionId == "" && it.adoptedImages == 0 })
        }

        // Actively running ANALYZING/GENERATING task is never interrupted even when forceReplan = true.
        val running = completed.copy(id = "t-run", status = "GENERATING", sessionId = "live-s")
        coEvery { dao.task(12L, 4, "hash-r") } returns running
        val kept = repo.enqueueOrRequeue(
            bookId = 12L, chapterIndex = 4, sourceFingerprint = "hash-r",
            mode = IllustrationAutomationMode.IMMERSIVE, origin = IllustrationAutomationTask.Origin.CURRENT,
            now = 70L, forceReplan = true
        )
        assertEquals(IllustrationAutomationTask.Status.GENERATING, kept.status)
        assertEquals("live-s", kept.sessionId)
    }

    @Test fun schedulerPassesForceReplanOnlyForSingleChapterBatch() = runBlocking {
        val library = mockk<LibraryRepository>(relaxed = true)
        val repository = mockk<IllustrationAutomationRepository>(relaxed = true)
        val runtime = mockk<NovelAiIllustrationRuntime>(relaxed = true)
        val gateway = mockk<NovelAiSessionGateway>(relaxed = true)
        val chapters = (0 until 4).map { ChapterEntity(bookId = 9L, chapterIndex = it, title = "c$it", href = "", charCount = 10) }
        every { runtime.library } returns library
        every { runtime.gateway } returns gateway
        coEvery { gateway.configurationFingerprint(any()) } returns "fp"
        coEvery { runtime.context(any(), any(), any()) } returns HostChapterContext(
            chapterTitle = "", body = "", readableEnd = 0, characters = emptyList(),
            outfits = emptyList(), schemes = emptyList(), notices = emptyList()
        )
        coEvery { runtime.activeNovelAiSchemeId(any()) } returns "s1"
        coEvery { library.getChapters(9L) } returns chapters
        coEvery { library.getChapter(9L, any()) } answers { chapters.getOrNull(secondArg()) }
        coEvery { library.readChapterTextStrict(9L, any()) } returns "正文内容"
        coEvery { repository.policy(9L) } returns IllustrationAutomationPolicy(IllustrationAutomationMode.IMMERSIVE, immersiveAuthorized = true)
        val capturedFlags = mutableListOf<Pair<Int, Boolean>>()
        coEvery { repository.enqueueOrRequeue(any(), any(), any(), any(), any(), any(), any(), any()) } answers {
            val ch = secondArg<Int>()
            val force = arg<Boolean>(7)
            capturedFlags += ch to force
            IllustrationAutomationTask(
                "id-$ch", 9L, ch, thirdArg(), IllustrationAutomationMode.IMMERSIVE,
                IllustrationAutomationTask.Origin.CURRENT, IllustrationAutomationTask.Status.QUEUED, createdAt = 1L, updatedAt = 1L
            )
        }
        val scheduler = IllustrationAutomationScheduler(mockk<Context>(relaxed = true), repository, runtime)
        scheduler.workEnqueuer = {}

        scheduler.enqueueChapterBatch(9L, 1, 1)
        scheduler.enqueueChapterBatch(9L, 0, 3)

        assertEquals(listOf(1 to true, 0 to false, 1 to false, 2 to false), capturedFlags)
    }

    @Test fun clearChapterSessionsAlsoClearsAutomationTaskSessionReferences() = runBlocking {
        val file = File(tmp.root, "clear-sessions.json")
        val store = GenerationSessionStore(file)
        val dao = mockk<IllustrationAutomationDao>(relaxed = true)
        val db = mockk<MoReadDatabase>(relaxed = true)
        every { db.illustrationAutomationDao() } returns dao
        val runtime = mockk<NovelAiIllustrationRuntime>(relaxed = true)
        every { runtime.database } returns db
        every { runtime.sessions.store } returns store
        coEvery { runtime.sessions.delete(any()) } returns Unit
        val session = GenerationSession(
            id = "s-old", input = sampleInput(bookId = 5L, chapterIndex = 2),
            shots = emptyList(), status = SessionStatus.READY, updatedAt = 1L
        )
        store.update { listOf(session) }

        val removed = clearChapterSessionsAndAdopted(runtime, bookId = 5L, chapterIndex = 2)
        assertEquals(1, removed)
        coVerify(exactly = 1) { dao.clearChapterTaskSessions(5L, 2, any(), any()) }
    }
}
