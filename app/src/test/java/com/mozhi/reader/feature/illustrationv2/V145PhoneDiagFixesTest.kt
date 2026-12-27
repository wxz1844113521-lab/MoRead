package com.mozhi.reader.feature.illustrationv2

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.BackgroundLlmGate
import com.mozhi.reader.ai.client.ImageGenerationClient
import com.mozhi.reader.ai.client.ResolvedImageGeneration
import com.mozhi.reader.ai.illustrationv2.GenerationSession
import com.mozhi.reader.ai.illustrationv2.GenerationSessionInput
import com.mozhi.reader.ai.illustrationv2.PlannedShot
import com.mozhi.reader.ai.illustrationv2.SessionFixture
import com.mozhi.reader.ai.illustrationv2.SessionInvalidException
import com.mozhi.reader.ai.illustrationv2.ShotStatus
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImageGenerationChannel
import com.mozhi.reader.ai.media.ImageGenerationChannelRequirements
import com.mozhi.reader.ai.media.ImageGenerationChannelResolver
import com.mozhi.reader.ai.media.analyzeRotationCompatibility
import com.mozhi.reader.ai.media.compatibleGenerationChannels
import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.core.illustration.automation.BookPreGenRunState
import com.mozhi.reader.core.illustration.automation.ChapterImagePriorityGate
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationRepository
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustration.automation.ImagePriorityRequest
import com.mozhi.reader.core.illustration.automation.PreGenPacing
import com.mozhi.reader.core.illustrationv2.host.HostChapterContext
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import com.mozhi.reader.core.media.ImageApiPreset
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.ImageGenerationDispatchSettings
import com.mozhi.reader.core.media.ImageProviderProfile
import com.mozhi.reader.core.media.ImagePurpose
import com.mozhi.reader.core.media.ImagePurposeRule
import com.mozhi.reader.core.media.ImageRoutingSettings
import com.mozhi.reader.core.media.permitsInActiveRotation
import com.mozhi.reader.feature.illustrationautomation.IllustrationAutomationOutcome
import com.mozhi.reader.feature.illustrationautomation.IllustrationAutomationProcessor
import com.mozhi.reader.feature.illustrationautomation.IllustrationAutomationProgress
import com.mozhi.reader.feature.illustrationautomation.IllustrationAutomationWorker
import com.mozhi.reader.feature.illustrationautomation.IllustrationPlanningThrottle
import com.mozhi.reader.feature.illustrationautomation.NovelAiIllustrationAutomationProcessor
import com.mozhi.reader.feature.illustrationautomation.PipelineRunResult
import com.mozhi.reader.feature.illustrationautomation.PipelineTaskAction
import com.mozhi.reader.feature.illustrationautomation.executeAutomationPipelineTask
import com.mozhi.reader.feature.illustrationautomation.resolveDynamicMaxActiveChapters
import com.mozhi.reader.feature.illustrationautomation.resolveDynamicPipelineLimits
import com.mozhi.reader.feature.illustrationautomation.resolveDynamicPlanningLimit
import com.mozhi.reader.feature.illustrationautomation.runAutomationPipeline
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class V145PhoneDiagFixesTest {
    @get:Rule val tempDir = TemporaryFolder()
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun task(
        id: String,
        chapterIndex: Int,
        status: IllustrationAutomationTask.Status = IllustrationAutomationTask.Status.QUEUED,
        sessionId: String = "",
        body: String = "雨夜街道"
    ) = IllustrationAutomationTask(
        id = id,
        bookId = 7L,
        chapterIndex = chapterIndex,
        sourceFingerprint = MessageDigest.getInstance("SHA-256")
            .digest(body.toByteArray()).joinToString("") { "%02x".format(it) },
        mode = IllustrationAutomationMode.IMMERSIVE,
        origin = IllustrationAutomationTask.Origin.PREGENERATE,
        status = status,
        sessionId = sessionId,
        createdAt = chapterIndex.toLong(),
        updatedAt = chapterIndex.toLong()
    )

    private val immersivePolicy = IllustrationAutomationPolicy(
        mode = IllustrationAutomationMode.IMMERSIVE,
        immersiveAuthorized = true
    )

    @Test
    fun progressReporterAllowsAnalyzingReentryAndResetSessionForReplan() = runTest {
        val repo = mockk<IllustrationAutomationRepository>(relaxed = true)
        var current = task("t16", 16, IllustrationAutomationTask.Status.ANALYZING, sessionId = "old-session")
        coEvery { repo.task("t16") } answers { current }
        coEvery { repo.policy(7L) } returns immersivePolicy
        coEvery { repo.saveProgress(any()) } answers { current = firstArg() }

        val reporter = IllustrationAutomationWorker.ProgressReporter(
            originalTask = current,
            initialPolicy = immersivePolicy,
            repository = repo,
            context = context,
            onForeground = {}
        )

        // Idempotent reentry on ANALYZING for both TEXT_ANALYSIS and IMAGE_GENERATION
        reporter.beforeTextAnalysis("old-session")
        assertEquals(IllustrationAutomationTask.Status.ANALYZING, current.status)

        reporter.beforeImageRequest("req-1", 1)
        assertEquals(IllustrationAutomationTask.Status.GENERATING, current.status)

        // Reset session clears stale sessionId and returns task to QUEUED
        reporter.resetSessionForReplan()
        assertEquals("", current.sessionId)
        assertEquals(IllustrationAutomationTask.Status.QUEUED, current.status)
    }

    @Test
    fun stoppedExceptionNeverPoisonsQueueWhilePolicyIsEnabled() = runTest {
        val repo = mockk<IllustrationAutomationRepository>(relaxed = true)
        var stored = task("t16", 16, IllustrationAutomationTask.Status.ANALYZING, sessionId = "b633428b")
        coEvery { repo.task("t16") } answers { stored }
        coEvery { repo.policy(7L) } returns immersivePolicy
        coEvery { repo.saveProgress(any()) } answers { stored = firstArg() }

        val throwingProcessor = object : IllustrationAutomationProcessor {
            override suspend fun process(
                task: IllustrationAutomationTask,
                policy: IllustrationAutomationPolicy,
                progress: IllustrationAutomationProgress
            ): IllustrationAutomationOutcome = throw IllustrationAutomationWorker.AutomationStoppedException()
        }

        // Policy still ON & not cancelled -> SINGLE_CHAPTER_TERMINAL (must NOT return STOP_QUEUE)
        val actionWhenOn = executeAutomationPipelineTask(
            context = context, task = stored, repository = repo, processor = throwingProcessor,
            runAttemptCount = 0, chapterTitle = "第16章", isPolicyEnabled = { true },
            onForeground = {}, onPlanningCompleted = {}
        )
        assertEquals(PipelineTaskAction.SINGLE_CHAPTER_TERMINAL, actionWhenOn)

        // Policy OFF -> STOP_QUEUE
        val actionWhenOff = executeAutomationPipelineTask(
            context = context, task = stored, repository = repo, processor = throwingProcessor,
            runAttemptCount = 0, chapterTitle = "第16章", isPolicyEnabled = { false },
            onForeground = {}, onPlanningCompleted = {}
        )
        assertEquals(PipelineTaskAction.STOP_QUEUE, actionWhenOff)

        // Subsequent chapters continue after ch16 hits SINGLE_CHAPTER_TERMINAL
        val queue = (16..19).map { ch -> task("t$ch", ch) }.toMutableList()
        val executed = mutableListOf<Int>()
        val result = runAutomationPipeline(
            bookId = 7L,
            planningConcurrency = 1,
            loadTasks = { queue.toList() },
            isPolicyEnabled = { true },
            prepareTask = { it },
            disablePolicyIfQueued = {},
            runTask = { item, done ->
                done()
                executed += item.chapterIndex
                val idx = queue.indexOfFirst { it.id == item.id }
                if (item.chapterIndex == 16) {
                    queue[idx] = item.copy(status = IllustrationAutomationTask.Status.PAUSED, updatedAt = 100L)
                    actionWhenOn
                } else {
                    queue[idx] = item.copy(status = IllustrationAutomationTask.Status.COMPLETED, updatedAt = 100L)
                    PipelineTaskAction.COMPLETED
                }
            },
            clearLiveProgress = { _, _ -> }
        )
        assertEquals(PipelineRunResult.SUCCESS, result)
        assertEquals(listOf(16, 17, 18, 19), executed)
    }

    @Test
    fun processorResetsSessionBeforeReplanningWhenAllShotsExpiredOrSchemeChanged() = runBlocking {
        val fixture = SessionFixture(tempDir.newFolder("replan"))
        fixture.live = fixture.live.copy(fullChapterAuthorized = true)
        val body = "雨夜街道上，少女撑着伞慢慢走过。"
        val expiredSession = fixture.create().let { created ->
            fixture.repository.update(created.id) { current ->
                current.copy(
                    input = current.input.copy(bookId = 7L, chapterIndex = 16, fullChapterAuthorized = true),
                    shots = current.shots.map { it.copy(status = ShotStatus.ANCHOR_EXPIRED) }
                )
            }
        }
        val runtime = mockk<NovelAiIllustrationRuntime>(relaxed = true)
        val service = mockk<com.mozhi.reader.ai.illustrationv2.IllustrationSessionService>(relaxed = true)
        every { runtime.sessions } returns fixture.repository
        every { runtime.service } returns service
        coEvery { runtime.context(7L, 16, true, true) } returns HostChapterContext(
            chapterTitle = "第16章", body = body, readableEnd = body.length,
            characters = emptyList(), outfits = emptyList(), schemes = emptyList(), notices = emptyList()
        )
        coEvery { runtime.context(7L, 16, true) } returns HostChapterContext(
            chapterTitle = "第16章", body = body, readableEnd = body.length,
            characters = emptyList(), outfits = emptyList(), schemes = emptyList(), notices = emptyList()
        )
        coEvery { runtime.activeNovelAiSchemeId(any()) } returns expiredSession.input.schemeId
        every { runtime.activeStDirectorPreset() } returns mockk<StPresetDocument>(relaxed = true)
        coEvery { runtime.startStDirectorChapter(7L, 16, any(), any(), any(), true, any(), true, any()) } coAnswers {
            throw SessionInvalidException(ShotStatus.ANCHOR_EXPIRED, "ANCHOR_EXPIRED")
        }

        val processor = NovelAiIllustrationAutomationProcessor(
            runtime,
            IllustrationPlanningThrottle.forTest(nowMillis = { 0L }, sleeper = {}, baseCooldownMillis = 0L)
        )
        var resetCalls = 0
        val progress = object : IllustrationAutomationProgress {
            override suspend fun beforeTextAnalysis(sessionId: String) = Unit
            override suspend fun analysisPrepared(sessionId: String, expectedImages: Int) = Unit
            override suspend fun beforeImageRequest(requestKey: String, count: Int) = Unit
            override suspend fun imageGenerated(sessionId: String, expectedImages: Int, generatedImages: Int) = Unit
            override suspend fun imagesAdopted(sessionId: String, adoptedImages: Int) = Unit
            override suspend fun beforeAutomaticAdoption() = Unit
            override suspend fun resetSessionForReplan() { resetCalls++ }
        }
        runCatching {
            processor.process(
                task("t16", 16, IllustrationAutomationTask.Status.PAUSED, expiredSession.id, body),
                immersivePolicy, progress
            )
        }
        assertEquals(1, resetCalls)
        coVerify(exactly = 1) { runtime.startStDirectorChapter(7L, 16, any(), any(), any(), true, any(), true, any()) }
    }

    @Test
    fun activeRotationPoolBypassesLegacyPurposeAllowlistWhileKeepingSfwOnlyGuard() = runBlocking {
        val presets = listOf(
            ImageApiPreset("mengma", "Mengma", ImageApiProvider.OPENAI_IMAGES, ImageProviderProfile(model = "gpt-image-2.6-sunburst")),
            ImageApiPreset("pipi", "皮皮智绘", ImageApiProvider.OPENAI_IMAGES, ImageProviderProfile(model = "grok-image-nsfw")),
            ImageApiPreset("tingfeng", "听风公益站", ImageApiProvider.OPENAI_IMAGES, ImageProviderProfile(model = "n33-nano-banana", sfwOnly = true))
        )
        val legacyRouting = ImageRoutingSettings(
            purposes = ImagePurpose.entries.associateWith { ImagePurposeRule(enabled = true, presetIds = setOf("legacy-nai")) },
            sfwOnlyPresetIds = setOf("tingfeng")
        )
        val dispatch = ImageGenerationDispatchSettings(
            enabled = true,
            presetIds = setOf("mengma", "pipi", "tingfeng"),
            routing = legacyRouting
        )
        val factory = mockk<AiClientFactory>()
        val settings = mockk<ImageApiSettingsStore>()
        every { settings.presets } returns flowOf(presets)
        coEvery { settings.current() } returns ImageApiSettings(activePresetId = "mengma", provider = ImageApiProvider.OPENAI_IMAGES, model = "gpt-image-2.6-sunburst")
        presets.forEach { preset ->
            val client = mockk<ImageGenerationClient>()
            every { client.capabilities } returns ImageCapabilities(tags = false)
            val resolved = ResolvedImageGeneration(
                client = client,
                label = preset.profile.model,
                presetId = preset.id,
                settings = ImageApiSettings(provider = preset.provider, model = preset.profile.model, activePresetId = preset.id, sfwOnly = preset.profile.sfwOnly)
            )
            coEvery { factory.imageGeneration(preset.id) } returns resolved
            if (preset.id == "mengma") coEvery { factory.imageGeneration() } returns resolved
        }

        val resolver = ImageGenerationChannelResolver(factory, settings)
        val sfwChannels = resolver.resolve(dispatch, ImageGenerationChannelRequirements(purpose = ImagePurpose.INLINE, nsfw = false, promptDialectTags = false))
        assertEquals(setOf("mengma", "pipi", "tingfeng"), sfwChannels.map { it.presetId }.toSet())

        val nsfwChannels = resolver.resolve(dispatch, ImageGenerationChannelRequirements(purpose = ImagePurpose.INLINE, nsfw = true, promptDialectTags = false))
        assertEquals(setOf("mengma", "pipi"), nsfwChannels.map { it.presetId }.toSet())

        // Exact consistency check for AiMediaGenerationService execSend
        assertTrue(dispatch.permitsInActiveRotation("pipi", ImagePurpose.INLINE, nsfw = false, automatic = true, presetSfwOnly = false, activePresetId = "mengma"))
        assertFalse(dispatch.permitsInActiveRotation("tingfeng", ImagePurpose.INLINE, nsfw = true, automatic = true, presetSfwOnly = true, activePresetId = "mengma"))
        assertFalse(dispatch.copy(enabled = false).permitsInActiveRotation("pipi", ImagePurpose.INLINE, nsfw = false, automatic = true, presetSfwOnly = false, activePresetId = "mengma"))
        assertFalse(dispatch.copy(routing = legacyRouting.copy(invalid = true)).permitsInActiveRotation("pipi", ImagePurpose.INLINE, nsfw = false, automatic = true, presetSfwOnly = false, activePresetId = "mengma"))
    }

    @Test
    fun naturalLanguageCrossModelsAreCompatibleWhileTagModelsStayIsolated() {
        fun channel(id: String, label: String, tags: Boolean): ImageGenerationChannel {
            val client = mockk<ImageGenerationClient>()
            every { client.capabilities } returns ImageCapabilities(tags = tags)
            return ImageGenerationChannel(
                id, id,
                ResolvedImageGeneration(
                    client = client,
                    label = label,
                    presetId = id,
                    settings = ImageApiSettings(model = label, activePresetId = id)
                )
            )
        }
        val candidates = listOf(
            channel("mengma", "gpt-image-2.6-sunburst", tags = false),
            channel("pipi", "grok-image-nsfw", tags = false),
            channel("tingfeng", "n33-nano-banana", tags = false),
            channel("nai", "NovelAI nai-diffusion-4-5-full", tags = true)
        )
        val nlMatched = compatibleGenerationChannels(
            candidates,
            ImageGenerationChannelRequirements(backend = "gpt-image-2.6-sunburst", promptDialectTags = false)
        )
        assertEquals(listOf("mengma", "pipi", "tingfeng"), nlMatched.map { it.presetId })

        val tagMatched = compatibleGenerationChannels(
            candidates,
            ImageGenerationChannelRequirements(backend = "NovelAI nai-diffusion-4-5-full", promptDialectTags = true)
        )
        assertEquals(listOf("nai"), tagMatched.map { it.presetId })

        val presets = listOf(
            ImageApiPreset("mengma", "Mengma", ImageApiProvider.OPENAI_IMAGES, ImageProviderProfile(model = "gpt-image-2.6-sunburst")),
            ImageApiPreset("pipi", "皮皮智绘", ImageApiProvider.OPENAI_IMAGES, ImageProviderProfile(model = "grok-image-nsfw")),
            ImageApiPreset("tingfeng", "听风公益站", ImageApiProvider.OPENAI_IMAGES, ImageProviderProfile(model = "n33-nano-banana")),
            ImageApiPreset("nai", "NovelAI", ImageApiProvider.NOVELAI, ImageProviderProfile(model = "nai-diffusion-4-5-full"))
        )
        val summary = analyzeRotationCompatibility(
            activeSettings = ImageApiSettings(provider = ImageApiProvider.OPENAI_IMAGES, model = "gpt-image-2.6-sunburst", activePresetId = "mengma"),
            presets = presets,
            dispatch = ImageGenerationDispatchSettings(enabled = true, presetIds = setOf("mengma", "pipi", "tingfeng", "nai"))
        )
        assertEquals(3, summary.compatibleCount)
        assertEquals(1, summary.incompatibleCount)
    }

    @Test
    fun dynamicPipelineLimitsScaleUpAndPriorityGateAllowsFullBatchAndFairShare() = runBlocking {
        // 3 compatible schemes, 6 total concurrency -> planning=3, maxActive=5
        assertEquals(3, resolveDynamicPlanningLimit(basePlanningLimit = 2, compatibleSchemes = 3, totalImageConcurrency = 6))
        assertEquals(5, resolveDynamicMaxActiveChapters(planningLimit = 3, compatibleSchemes = 3, totalImageConcurrency = 6))
        // 4+ schemes, 8+ concurrency -> capped at planning=4, maxActive=6
        assertEquals(4, resolveDynamicPlanningLimit(basePlanningLimit = 2, compatibleSchemes = 5, totalImageConcurrency = 10))
        assertEquals(6, resolveDynamicMaxActiveChapters(planningLimit = 4, compatibleSchemes = 5, totalImageConcurrency = 10))
        // Single scheme -> unchanged
        assertEquals(1, resolveDynamicPlanningLimit(basePlanningLimit = 1, compatibleSchemes = 1, totalImageConcurrency = 2))
        assertEquals(2, resolveDynamicMaxActiveChapters(planningLimit = 1, compatibleSchemes = 1, totalImageConcurrency = 2))

        val fastLimits = resolveDynamicPipelineLimits(
            userPlanningConcurrency = 2, userImageConcurrency = 2,
            config = BookPreGenRunState(active = true, pacing = PreGenPacing.FAST),
            compatibleSchemes = 3, currentChapterActive = false
        )
        assertEquals(3, fastLimits.planningLimit)
        assertEquals(5, fastLimits.maxActiveChapters)
        assertEquals(6, fastLimits.totalImageConcurrency)

        // BackgroundLlmGate allows 3 concurrent planning calls
        val gate = BackgroundLlmGate.forTest(nowMillis = { 0L }, sleeper = {}, baseCooldownMillis = 0L, staggerMillis = 0L)
        val inFlight = AtomicInteger(0)
        val peak = AtomicInteger(0)
        val enteredAll = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val planners = (0 until 3).map {
            launch(Dispatchers.Default) {
                gate.runWithConcurrency(3) {
                    val cur = inFlight.incrementAndGet()
                    peak.accumulateAndGet(cur, ::maxOf)
                    if (cur == 3) enteredAll.complete(Unit)
                    release.await()
                    inFlight.decrementAndGet()
                }
            }
        }
        withTimeout(3_000L) { enteredAll.await() }
        assertEquals(3, peak.get())
        release.complete(Unit)
        planners.joinAll()

        // PriorityGate: no active CURRENT -> all 6 pregen slots run concurrently
        val pGate = ChapterImagePriorityGate()
        val pInFlight = AtomicInteger(0)
        val pPeak = AtomicInteger(0)
        val pAll6 = CompletableDeferred<Unit>()
        val pRelease = CompletableDeferred<Unit>()
        val batchJobs = (0 until 6).map { idx ->
            launch(Dispatchers.Default) {
                pGate.withPermit(6, ImagePriorityRequest(isCurrentOrigin = false, chapterIndex = 15 + idx, bookId = 7L)) {
                    val cur = pInFlight.incrementAndGet()
                    pPeak.accumulateAndGet(cur, ::maxOf)
                    if (cur == 6) pAll6.complete(Unit)
                    pRelease.await()
                    pInFlight.decrementAndGet()
                }
            }
        }
        withTimeout(3_000L) { pAll6.await() }
        assertEquals(6, pPeak.get())
        pRelease.complete(Unit)
        batchJobs.joinAll()

        // PriorityGate: active CURRENT + maxPermits=6 -> pregen gets 3 slots instead of 1
        pGate.registerCurrentChapterActive(7L, 14)
        val activePregen = AtomicInteger(0)
        val threePregenIn = CompletableDeferred<Unit>()
        val fourthEntered = CompletableDeferred<Unit>()
        val hold3 = CompletableDeferred<Unit>()
        val fourJobs = (0 until 4).map { idx ->
            launch(Dispatchers.Default) {
                pGate.withPermit(6, ImagePriorityRequest(isCurrentOrigin = false, chapterIndex = 15 + idx, bookId = 7L)) {
                    val cur = activePregen.incrementAndGet()
                    if (cur == 3) threePregenIn.complete(Unit)
                    if (cur == 4) fourthEntered.complete(Unit)
                    hold3.await()
                    activePregen.decrementAndGet()
                }
            }
        }
        withTimeout(3_000L) { threePregenIn.await() }
        delay(50)
        assertFalse("4th pregen slot must wait when maxPermits=6 and CURRENT is active", fourthEntered.isCompleted)
        hold3.complete(Unit)
        pGate.unregisterCurrentChapterActive(7L, 14)
        fourJobs.joinAll()
    }
}
