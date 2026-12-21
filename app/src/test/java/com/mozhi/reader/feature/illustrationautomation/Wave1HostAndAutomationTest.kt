package com.mozhi.reader.feature.illustrationautomation

import android.app.Application
import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.mozhi.reader.ai.characteranalysis.AnalysisChapter
import com.mozhi.reader.ai.characteranalysis.CharacterAnalysisResult
import com.mozhi.reader.ai.characteranalysis.CharacterAnalyzer
import com.mozhi.reader.ai.characteranalysis.CharacterProfile
import com.mozhi.reader.ai.characteranalysis.RawCharacterSuggestion
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.BackgroundLlmGate
import com.mozhi.reader.ai.client.ImageGenerationClient
import com.mozhi.reader.ai.client.ResolvedImageGeneration
import com.mozhi.reader.ai.illustrationv2.IllustrationSessionService
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ai.illustrationv2.SessionFixture
import com.mozhi.reader.ai.illustrationv2.sessionFingerprint
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.core.characteranalysis.CharacterAnalysisStore
import com.mozhi.reader.core.characteranalysis.CharacterAutoAnalysisCoordinator
import com.mozhi.reader.core.characteranalysis.CharacterProfileGateway
import com.mozhi.reader.core.characteranalysis.CharacterSuggestion
import com.mozhi.reader.core.characteranalysis.SuggestionFields
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.NovelWorkbenchCharacterEntity
import com.mozhi.reader.core.director.DirectorPresetStore
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationRepository
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustration.automation.IllustrationDensity
import com.mozhi.reader.core.illustration.vision.StoryLookKind
import com.mozhi.reader.core.illustration.vision.StoryLookPatch
import com.mozhi.reader.core.illustration.vision.StoryLookTag
import com.mozhi.reader.core.illustrationv2.host.HostCharacterSelection
import com.mozhi.reader.core.illustrationv2.host.HostChapterContext
import com.mozhi.reader.core.illustrationv2.host.HostScheme
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import com.mozhi.reader.core.library.ImageConsistencyRepository
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.lorebook.LoreRepository
import com.mozhi.reader.core.media.ImageApiPreset
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.ImageProviderProfile
import com.mozhi.reader.feature.illustrationv2.host.NovelAiIllustrationViewModel
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class Wave1HostAndAutomationTest {
    @get:Rule val temporary = TemporaryFolder()

    @Before fun setUpDispatcher() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After fun tearDownDispatcher() {
        Dispatchers.resetMain()
    }

    @Test
    fun workerProgressAllowsPolicyDensityChangeAndIdempotentCompletedAndPausesWhenDisabled() = runBlocking {
        val repo = mockk<IllustrationAutomationRepository>(relaxed = true)
        val initialPolicy = IllustrationAutomationPolicy(
            mode = IllustrationAutomationMode.IMMERSIVE,
            density = IllustrationDensity.STANDARD,
            preGenerateChapters = 1,
            immersiveAuthorized = true
        )
        val updatedDensityPolicy = initialPolicy.copy(
            density = IllustrationDensity.RICH,
            preGenerateChapters = 3
        )
        var currentTask = IllustrationAutomationTask(
            id = "t1",
            bookId = 7L,
            chapterIndex = 0,
            sourceFingerprint = "fp",
            mode = IllustrationAutomationMode.IMMERSIVE,
            origin = IllustrationAutomationTask.Origin.CURRENT,
            status = IllustrationAutomationTask.Status.GENERATING,
            sessionId = "s1",
            expectedImages = 2,
            generatedImages = 2,
            createdAt = 1L,
            updatedAt = 1L
        )
        coEvery { repo.task("t1") } answers { currentTask }
        coEvery { repo.saveProgress(any()) } answers { currentTask = firstArg() }
        coEvery { repo.policy(7L) } returns updatedDensityPolicy

        val app = ApplicationProvider.getApplicationContext<Application>()
        val reporter = IllustrationAutomationWorker.ProgressReporter(
            originalTask = currentTask,
            initialPolicy = initialPolicy,
            repository = repo,
            context = app,
            onForeground = {}
        )

        // Changing density or preGenerateChapters must NOT throw away finished images.
        reporter.beforeAutomaticAdoption()
        reporter.imagesAdopted("s1", 2)
        assertEquals(2, currentTask.adoptedImages)

        // Idempotent completion when all shots were already ADOPTED in an earlier run.
        val idempotentReporter = IllustrationAutomationWorker.ProgressReporter(
            originalTask = currentTask.copy(status = IllustrationAutomationTask.Status.PLANNED),
            initialPolicy = initialPolicy,
            repository = repo,
            context = app,
            onForeground = {}
        )
        idempotentReporter.finish(IllustrationAutomationOutcome.COMPLETED)
        assertEquals(IllustrationAutomationTask.Status.COMPLETED, currentTask.status)

        // Switching to MANUAL mid-run must move an active GENERATING task to PAUSED, not leave GENERATING.
        currentTask = currentTask.copy(status = IllustrationAutomationTask.Status.GENERATING)
        coEvery { repo.policy(7L) } returns initialPolicy.copy(mode = IllustrationAutomationMode.MANUAL)
        val stopped = runCatching { reporter.beforeAutomaticAdoption() }.exceptionOrNull()
        assertTrue(stopped is IllustrationAutomationWorker.AutomationStoppedException)
        assertEquals(IllustrationAutomationTask.Status.PAUSED, currentTask.status)
    }

    @Test
    fun schedulerCancelTaskAndCancelAllCancelUniqueWorkAndPauseSession() = runBlocking {
        val repo = mockk<IllustrationAutomationRepository>(relaxed = true)
        val runtime = mockk<NovelAiIllustrationRuntime>(relaxed = true)
        val service = mockk<IllustrationSessionService>(relaxed = true)
        every { runtime.service } returns service
        val t1 = IllustrationAutomationTask(
            id = "task-1", bookId = 7L, chapterIndex = 0, sourceFingerprint = "fp1",
            mode = IllustrationAutomationMode.IMMERSIVE, origin = IllustrationAutomationTask.Origin.CURRENT,
            status = IllustrationAutomationTask.Status.GENERATING, sessionId = "sess-1", createdAt = 1L, updatedAt = 1L
        )
        val t2 = t1.copy(id = "task-2", chapterIndex = 1, status = IllustrationAutomationTask.Status.COMPLETED, sessionId = "")
        val t3 = t1.copy(id = "task-3", chapterIndex = 2, status = IllustrationAutomationTask.Status.FAILED, sessionId = "sess-3")
        coEvery { repo.task("task-1") } returns t1
        coEvery { repo.task("task-3") } returns t3
        coEvery { repo.cancelTask(any(), any()) } returns true
        coEvery { repo.scheduledTasks(7L) } returnsMany listOf(listOf(t3), emptyList())
        every { repo.observeTasks(7L) } returns flowOf(listOf(t1, t2, t3))

        val cancelledWork = mutableListOf<Long>()
        val scheduler = IllustrationAutomationScheduler(
            ApplicationProvider.getApplicationContext(),
            repo,
            runtime
        ).apply { workCanceller = { cancelledWork += it } }

        val count = scheduler.cancelAll(7L, now = 999L)
        assertEquals(2, count)
        assertEquals(listOf(7L), cancelledWork)
        coVerify(exactly = 1) { repo.cancelTask("task-1", 999L) }
        coVerify(exactly = 1) { repo.cancelTask("task-3", 999L) }
        coVerify(exactly = 0) { repo.cancelTask("task-2", any()) }
        coVerify(exactly = 1) { service.pause("sess-1") }
        coVerify(exactly = 1) { service.pause("sess-3") }
    }

    @Test
    fun characterAutoAnalysisCoordinatorGuardsReentrancyThrottlesCooldownAndCapsChapters() = runBlocking {
        val store = CharacterAnalysisStore(File(temporary.root, "char-throttle.json"))
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var calls = 0
        val gateway = object : CharacterProfileGateway {
            override suspend fun profiles(bookId: Long): List<CharacterProfile> = emptyList()
            override suspend fun chapter(bookId: Long, chapterIndex: Int): AnalysisChapter =
                AnalysisChapter(chapterIndex, "Ch $chapterIndex", "text $chapterIndex")
            override suspend fun accept(bookId: Long, suggestion: CharacterSuggestion) {}
        }
        val analyzer = CharacterAnalyzer { chapters, _ ->
            calls++
            if (calls == 1) {
                started.complete(Unit)
                release.await()
            }
            CharacterAnalysisResult(
                suggestions = listOf(RawCharacterSuggestion(null, "A", SuggestionFields.DESCRIPTION, "", "d${chapters.first().index}"))
            )
        }
        var now = 1_000L
        val coordinator = CharacterAutoAnalysisCoordinator(
            store = store,
            analyzer = analyzer,
            gateway = gateway,
            clock = { now },
            idFactory = { "id-${System.nanoTime()}" },
            minRunIntervalMs = 60_000L,
            maxChaptersPerRun = 2
        )

        val firstJob = async { coordinator.onProgress(1L, completedChapters = 4, networkAllowed = true) }
        started.await()
        // Concurrent re-entrant call for the same bookId must return immediately without stacking a request.
        val concurrent = coordinator.onProgress(1L, completedChapters = 4, networkAllowed = true)
        assertTrue(concurrent.ranChapters.isEmpty())
        release.complete(Unit)
        val firstOutcome = withTimeout(5_000) { firstJob.await() }
        // Capped at maxChaptersPerRun = 2.
        assertEquals(listOf(0, 1), firstOutcome.ranChapters)
        assertEquals(2, calls)

        // Within 60s cooldown: throttled (no new LLM call).
        now += 10_000L
        val throttled = coordinator.onProgress(1L, completedChapters = 4, networkAllowed = true)
        assertTrue(throttled.ranChapters.isEmpty())
        assertEquals(2, calls)

        // After 60s cooldown: drains next 2 chapters.
        now += 60_000L
        val resumed = coordinator.onProgress(1L, completedChapters = 4, networkAllowed = true)
        assertEquals(listOf(2, 3), resumed.ranChapters)
        assertEquals(4, calls)
    }

    @Test
    fun runtimeAppliesStoryLookPatchToLockedCharactersAndIsolatesSilentUpdatesFromSessionFingerprint() = runBlocking {
        val context = mockk<Context>()
        every { context.applicationContext } returns context
        every { context.filesDir } returns temporary.newFolder("runtime")
        val body = "雨停了。这是正文。"
        val library = mockk<LibraryRepository>()
        coEvery { library.getBook(7L) } returns com.mozhi.reader.core.database.entity.BookEntity(
            7L, "书", "作者", null, "", com.mozhi.reader.core.database.entity.BookSourceType.TXT,
            1, 1, maxReachedChapterIndex = 0, maxReachedCharOffset = body.length
        )
        coEvery { library.getChapter(7L, 0) } returns com.mozhi.reader.core.database.entity.ChapterEntity(
            bookId = 7L, chapterIndex = 0, title = "第1章", href = "", charCount = body.length
        )
        coEvery { library.readChapterTextStrict(7L, any()) } returns body
        val lockedLook = LookSpec("look-hero", "hero", "沈棠", sinceChapter = 0, natural = "black hair, blue eyes", source = "manual")
        val consistency = mockk<ImageConsistencyRepository>()
        coEvery { consistency.looks(7L) } returns listOf(lockedLook)
        coEvery { consistency.style(7L) } returns StyleSpec()
        coEvery { consistency.referenceVersions(any()) } returns emptyMap()
        val database = mockk<MoReadDatabase>(relaxed = true)
        var softAppearance = "brown robe"
        coEvery { database.novelWorkbenchDao().characters(7L) } answers {
            listOf(
                NovelWorkbenchCharacterEntity(7L, "hero", "沈棠", appearance = "black hair, blue eyes", sinceChapter = 0, confirmed = true, appearanceLocked = true, updatedAt = 1L),
                NovelWorkbenchCharacterEntity(7L, "soft1", "配角", appearance = softAppearance, sinceChapter = 0, confirmed = true, appearanceLocked = false, updatedAt = 1L)
            )
        }
        every { database.studioLibraryDao().observeMaterials(7L) } returns flowOf(emptyList())
        val apiSettings = mockk<ImageApiSettingsStore>()
        every { apiSettings.presets } returns flowOf(listOf(ImageApiPreset("scheme", "NovelAI", ImageApiProvider.NOVELAI, ImageProviderProfile(model = "nai-diffusion-4-5-full", size = "832x1216"))))
        every { apiSettings.activePresetId } returns flowOf("scheme")
        val clients = mockk<AiClientFactory>()
        val imgClient = mockk<ImageGenerationClient> {
            every { capabilities } returns ImageCapabilities(tags = true, maxReferences = 4, seed = true)
        }
        coEvery { clients.imageGeneration("scheme") } returns ResolvedImageGeneration(
            imgClient, "NovelAI", presetId = "scheme",
            settings = ImageApiSettings(provider = ImageApiProvider.NOVELAI, model = "nai-diffusion-4-5-full")
        )
        val runtime = NovelAiIllustrationRuntime(
            context, library, consistency, database, apiSettings, clients,
            mockk<AiMediaGenerationService>(), mockk<IllustrationRepository>()
        )

        runtime.storyLooks.savePatch(
            7L,
            StoryLookPatch("hero", add = listOf(StoryLookTag("silver_hair", kind = StoryLookKind.LOOK)), drop = listOf("black_hair"), updatedChapter = 0)
        )
        // Locked characters MUST receive StoryLookPatch even when includeSoftCharacters = false.
        val lockedCtx = runtime.context(7L, 0, includeSoftCharacters = false)
        assertTrue(lockedCtx.characters.single().appearances.single().natural.contains("silver_hair"))

        val passages = listOf(SelectedPassage("p1", 0, 0, 3, "雨停了"))
        val selections = listOf(
            HostCharacterSelection("hero", "look-hero"),
            HostCharacterSelection("soft1", "soft-soft1")
        )
        val session = runtime.create(
            runtime.snapshot(7L, 0, passages, selections, "scheme", ""),
            listOf(listOf("p1")),
            selections
        )

        // Simulate background silent writes after review: StoryLookPatch + unlocked character appearance change.
        runtime.storyLooks.savePatch(
            7L,
            StoryLookPatch("hero", add = listOf(StoryLookTag("red_scarf", kind = StoryLookKind.OUTFIT)), updatedChapter = 0)
        )
        softAppearance = "updated blue robe"

        val validated = runtime.currentInput(session)
        assertEquals(sessionFingerprint(session.input), sessionFingerprint(validated))
    }

    @Test
    fun viewModelPickChapterRoutesToStPresetOrBuiltinMultiShotAndGenerateUsesResilienceDefaults() = runBlocking {
        val fixture = SessionFixture(temporary.newFolder("vm"))
        val runtime = mockk<NovelAiIllustrationRuntime>(relaxed = true)
        val stSession = fixture.create()
        val builtinSession = fixture.create()
        val chapter = HostChapterContext(
            chapterTitle = "第一章", body = "雨停了。", readableEnd = 4,
            characters = emptyList(), outfits = emptyList(),
            schemes = listOf(HostScheme("scheme", "NovelAI", "nai-diffusion-4-5-full", "832x1216", 23, "k_euler", 5f)),
            notices = emptyList()
        )
        every { runtime.lore } returns LoreRepository(temporary.newFolder("lore"))
        every { runtime.directorPresets } returns DirectorPresetStore(temporary.newFolder("dir"))
        every { runtime.sessions } returns fixture.repository
        every { runtime.service } returns fixture.service
        coEvery { runtime.context(7L, 2) } returns chapter
        coEvery { runtime.currentInput(any()) } returns fixture.live
        coEvery { runtime.startStDirectorChapter(7L, 2, any(), "scheme", any(), any(), any(), true) } returns stSession
        coEvery { runtime.startBuiltinMultiShotChapter(7L, 2, any(), "scheme", any(), any(), 3, any(), any()) } returns builtinSession

        val viewModel = NovelAiIllustrationViewModel(runtime, SavedStateHandle(), ApplicationProvider.getApplicationContext()).apply {
            planningGate = BackgroundLlmGate.forTest(nowMillis = { 0L }, sleeper = {}, baseCooldownMillis = 0L)
        }
        try {
            viewModel.open(7L, 2)
            viewModel.state.first { !it.busy }

            // 1. Active ST preset -> pickChapter routes to startStDirectorChapter(..., flexibleAnchors = true).
            every { runtime.activeStDirectorPreset() } returns mockk<StPresetDocument>(relaxed = true)
            viewModel.pickChapter(3, prepare = true)
            val afterSt = viewModel.state.first { !it.busy && !it.pickingChapter }
            assertEquals(stSession.id, afterSt.session?.id)
            coVerify(atLeast = 1) {
                runtime.startStDirectorChapter(7L, 2, any(), "scheme", any(), any(), any(), true)
            }

            // 2. Manual runStDirectorChapter passes flexibleAnchors = true.
            viewModel.runStDirectorChapter()
            viewModel.state.first { !it.busy }
            coVerify(atLeast = 2) {
                runtime.startStDirectorChapter(7L, 2, any(), "scheme", any(), any(), any(), true)
            }

            // 3. No ST preset -> pickChapter routes to startBuiltinMultiShotChapter.
            every { runtime.activeStDirectorPreset() } returns null
            viewModel.pickChapter(3, prepare = true)
            val afterBuiltin = viewModel.state.first { !it.busy && !it.pickingChapter }
            assertEquals(builtinSession.id, afterBuiltin.session?.id)
            coVerify(exactly = 1) {
                runtime.startBuiltinMultiShotChapter(7L, 2, any(), "scheme", any(), any(), 3, any(), any())
            }

            // 4. Manual generate enables continueOnShotFailure = true and interShotCooldownMillis = 0L.
            val mockService = mockk<IllustrationSessionService>(relaxed = true)
            every { runtime.service } returns mockService
            viewModel.generate(listOf(builtinSession.shots.first().id))
            viewModel.state.first { !it.busy }
            coVerify {
                mockService.generateApproved(
                    sessionId = builtinSession.id,
                    shotIds = listOf(builtinSession.shots.first().id),
                    candidatesPerShot = any(),
                    beforeImageRequest = any(),
                    onImageRequestSettled = any(),
                    onImageGenerated = any(),
                    continueOnShotFailure = true,
                    onShotCandidateReady = any(),
                    interShotCooldownMillis = 0L,
                    interShotCooldown = any(),
                    concurrency = any()
                )
            }
        } finally {
            viewModel.viewModelScope.cancel()
        }
    }
}
