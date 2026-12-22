package com.mozhi.reader.core.illustrationv2.host

import android.content.Context
import com.mozhi.reader.ai.client.AiClientException
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.ChatApiClient
import com.mozhi.reader.ai.client.ChatDelta
import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatOptions
import com.mozhi.reader.ai.client.ChatStreamSupport
import com.mozhi.reader.ai.client.IllustrationPromptClientResolver
import com.mozhi.reader.ai.client.ImageGenerationClient
import com.mozhi.reader.ai.client.ResolvedChatClient
import com.mozhi.reader.ai.client.ResolvedImageGeneration
import com.mozhi.reader.ai.client.ToolSpec
import com.mozhi.reader.ai.illustrationv2.GenerationSession
import com.mozhi.reader.ai.illustrationv2.GenerationSessionInput
import com.mozhi.reader.ai.illustrationv2.PlannedShot
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ai.illustrationv2.SessionStatus
import com.mozhi.reader.ai.illustrationv2.ShotStatus
import com.mozhi.reader.ai.lorebook.LoreSnapshot
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.ai.stpreset.StPresetEntry
import com.mozhi.reader.ai.stpreset.StPresetFrozenPrompt
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.AiProviderEntity
import com.mozhi.reader.core.database.entity.AiProviderType
import com.mozhi.reader.core.database.entity.BookEntity
import com.mozhi.reader.core.database.entity.BookSourceType
import com.mozhi.reader.core.database.entity.ChapterEntity
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.database.entity.ModelRole
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.library.ImageConsistencyRepository
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.media.IllustrationExecutionSettings
import com.mozhi.reader.core.media.IllustrationExecutionSettingsStore
import com.mozhi.reader.core.media.ImageApiPreset
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.ImageGenerationDispatchSettings
import com.mozhi.reader.core.media.ImageProviderProfile
import com.mozhi.reader.core.media.UncensoredPromptSettingsStore
import com.mozhi.reader.feature.illustrationautomation.IllustrationAutomationOutcome
import com.mozhi.reader.feature.illustrationautomation.IllustrationAutomationProgress
import com.mozhi.reader.feature.illustrationautomation.IllustrationPlanningThrottle
import com.mozhi.reader.feature.reader.EmbeddedArtAdmission
import com.mozhi.reader.feature.reader.engine.ArtPlaceholderState
import com.mozhi.reader.feature.reader.engine.ReaderIllustrationMark
import com.mozhi.reader.feature.reader.engine.buildChapterArtPlaceholders
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class V1395FlowPipelineTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun streamIdleTimeoutIsTightenedToNinetySeconds() {
        assertEquals(90_000L, ChatStreamSupport.DEFAULT_STREAM_IDLE_TIMEOUT_MS)
    }

    @Test fun autoIllustrationRunsTrueConcurrentStreamingAndAdoptsWithFreshTimestamp() = runBlocking {
        val dir = tmp.newFolder()
        val body = "第一幕，雨夜长街灯光摇曳，她停在屋檐下。\n\n第二幕，门扉缓缓推开，屋内暖黄灯光洒在木地板上。"
        val context = mockk<Context>()
        every { context.applicationContext } returns context
        every { context.filesDir } returns dir
        val library = mockk<LibraryRepository>()
        coEvery { library.getBook(7L) } returns BookEntity(7L, "书", "作者", null, "", BookSourceType.TXT, 1L, 1, maxReachedChapterIndex = 0, maxReachedCharOffset = body.length)
        coEvery { library.getChapter(7L, 0) } returns ChapterEntity(bookId = 7L, chapterIndex = 0, title = "第1章", href = "", charCount = body.length)
        coEvery { library.readChapterTextStrict(7L, any()) } returns body
        val consistency = mockk<ImageConsistencyRepository>()
        coEvery { consistency.looks(7L) } returns emptyList()
        coEvery { consistency.style(7L) } returns StyleSpec()
        coEvery { consistency.referenceVersions(any()) } returns emptyMap()
        val db = mockk<MoReadDatabase>(relaxed = true)
        coEvery { db.novelWorkbenchDao().characters(7L) } returns emptyList()
        every { db.studioLibraryDao().observeMaterials(7L) } returns flowOf(emptyList())
        val apiSettings = mockk<ImageApiSettingsStore>()
        every { apiSettings.presets } returns flowOf(
            listOf(ImageApiPreset("nai", "NovelAI", ImageApiProvider.NOVELAI, ImageProviderProfile(model = "nai-diffusion-4-5-full")))
        )
        every { apiSettings.activePresetId } returns flowOf("nai")
        every { apiSettings.generationDispatchSettings } returns flowOf(ImageGenerationDispatchSettings())
        coEvery { apiSettings.current() } returns ImageApiSettings(provider = ImageApiProvider.NOVELAI, model = "nai-diffusion-4-5-full", activePresetId = "nai")

        val shot1InFlight = CompletableDeferred<Unit>()
        val bothInFlight = CompletableDeferred<Unit>()
        val activeCalls = AtomicInteger(0)
        val peakCalls = AtomicInteger(0)
        val adoptedTimestamps = CopyOnWriteArrayList<Long>()
        val chapterEnteredAt = System.currentTimeMillis() - 5_000L

        val chatClient = object : ChatApiClient {
            override fun chatStream(messages: List<ChatMessage>, tools: List<ToolSpec>, options: ChatOptions): Flow<ChatDelta> = flow {
                emit(ChatDelta.Text("""{"images":[{"source":"第一幕，雨夜长街灯光摇曳，她停在屋檐下。","title":"雨檐","scene":"rainy night street, warm lantern","characters":[]},"""))
                shot1InFlight.await()
                emit(ChatDelta.Text("""{"source":"第二幕，门扉缓缓推开，屋内暖黄灯光洒在木地板上。","title":"暖门","scene":"wooden doorway, warm light","characters":[]}]}"""))
            }
            override suspend fun chat(messages: List<ChatMessage>, options: ChatOptions): String = ""
            override suspend fun embed(texts: List<String>): List<FloatArray> = emptyList()
        }
        val provider = AiProviderEntity(1L, "Chat", "https://chat.test/v1", "k", AiProviderType.CHAT, createdAt = 1L)
        val imageClient = mockk<ImageGenerationClient>()
        every { imageClient.capabilities } returns ImageCapabilities(tags = true, seed = true, maxPromptChars = 2000, maxNegativePromptChars = 2000)
        val clients = mockk<AiClientFactory>()
        coEvery { clients.forRole(ModelRole.IMAGE_PROMPT) } returns ResolvedChatClient(chatClient, ChatOptions.Default, provider, "gpt-test")
        val naiResolved = ResolvedImageGeneration(
            imageClient, "NovelAI", presetId = "nai",
            settings = ImageApiSettings(provider = ImageApiProvider.NOVELAI, model = "nai-diffusion-4-5-full", activePresetId = "nai")
        )
        coEvery { clients.imageGeneration("nai") } returns naiResolved
        coEvery { clients.imageGenerationForRequest("nai", any()) } returns naiResolved
        // NovelAI enforces per-key concurrency = 1; provide 2 keys to verify true 2-lane streaming concurrency.
        coEvery { clients.resolveKeyPool("nai") } returns listOf("mock-key-1", "mock-key-2")
        coEvery { clients.imageGenerationWithKey(any(), any(), any(), any(), any(), any()) } returns naiResolved

        val imgCounter = AtomicInteger(0)
        val media = mockk<AiMediaGenerationService>()
        coEvery { media.currentDispatchSettings() } returns com.mozhi.reader.core.media.ImageGenerationDispatchSettings()
        coEvery { media.currentImageConcurrency() } returns 2
        every { media.imageSettingsStore() } returns apiSettings
        coEvery { media.authorizeImageRequest(any(), any(), any(), any()) } returns
            ImageApiSettings(provider = ImageApiProvider.NOVELAI, model = "nai-diffusion-4-5-full").billingDecision("832x1216")
        coEvery {
            media.generateIllustration(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } coAnswers {
            val idx = imgCounter.incrementAndGet()
            val cur = activeCalls.incrementAndGet()
            peakCalls.accumulateAndGet(cur, ::maxOf)
            try {
                if (idx == 1) shot1InFlight.complete(Unit)
                if (cur >= 2) bothInFlight.complete(Unit)
                kotlinx.coroutines.withTimeoutOrNull(2_000L) { bothInFlight.await() }
                delay(20L)
                val recipe = arg<ImageRecipe?>(10)!!
                val file = File(dir, "gen-$idx.png").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
                IllustrationEntity(
                    id = 0L, bookId = 7L, chapterIndex = 0, charOffset = arg(2),
                    textAnchorJson = arg(6), sourceText = arg(3), prompt = recipe.promptOverride,
                    imagePath = file.absolutePath, mediaType = "image/png", pixelWidth = 832, pixelHeight = 1216,
                    recipeJson = recipe.encode(), createdAt = 100L
                )
            } finally {
                activeCalls.decrementAndGet()
            }
        }
        val illustrations = mockk<IllustrationRepository>()
        val persisted = CopyOnWriteArrayList<IllustrationEntity>()
        coEvery { illustrations.observeForReader(7L) } answers { flowOf(persisted.toList()) }
        coEvery { illustrations.get(any()) } answers { persisted.firstOrNull { it.id == firstArg<Long>() } }
        coEvery { illustrations.keepStudioCandidate(any(), any()) } coAnswers {
            val raw = firstArg<IllustrationEntity>()
            adoptedTimestamps += raw.createdAt
            val saved = raw.copy(id = (persisted.size + 1).toLong())
            persisted += saved
            saved
        }

        val resolver = IllustrationPromptClientResolver.forTesting(clients, UncensoredPromptSettingsStore.inMemory())
        val execStore = IllustrationExecutionSettingsStore.inMemory(IllustrationExecutionSettings(imageConcurrency = 2))
        val runtime = NovelAiIllustrationRuntime(
            context, library, consistency, db, apiSettings, clients, media, illustrations, resolver, execStore
        )
        val pipeline = StreamingChapterIllustrationPipeline(
            runtime,
            IllustrationPlanningThrottle.forTest({ System.currentTimeMillis() }, {}, baseCooldownMillis = 0L),
            resolver
        )
        val progress = object : IllustrationAutomationProgress {
            override suspend fun beforeTextAnalysis(sessionId: String) = Unit
            override suspend fun analysisPrepared(sessionId: String, expectedImages: Int) = Unit
            override suspend fun beforeImageRequest(requestKey: String, count: Int) = Unit
            override suspend fun imageGenerated(sessionId: String, expectedImages: Int, generatedImages: Int) = Unit
            override suspend fun imagesAdopted(sessionId: String, adoptedImages: Int) = Unit
            override suspend fun beforeAutomaticAdoption() = Unit
        }
        val hash = MessageDigest.getInstance("SHA-256").digest(body.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
        val task = IllustrationAutomationTask("t1", 7L, 0, hash, IllustrationAutomationMode.AUTO_ILLUSTRATION, IllustrationAutomationTask.Origin.CURRENT, IllustrationAutomationTask.Status.QUEUED, createdAt = 1L, updatedAt = 1L)
        val policy = IllustrationAutomationPolicy(mode = IllustrationAutomationMode.AUTO_ILLUSTRATION)

        val outcome = pipeline.processChapter(task, policy, progress, interShotCooldownMillis = 0L)
        assertEquals(IllustrationAutomationOutcome.COMPLETED, outcome)
        assertTrue("Expected true concurrent image calls (peak>=2), got ${peakCalls.get()}", peakCalls.get() >= 2)
        assertEquals(2, persisted.size)
        assertTrue("Adopt must refresh createdAt instead of keeping stale asset timestamp", adoptedTimestamps.all { it >= chapterEnteredAt })

        val admission = EmbeddedArtAdmission()
        admission.admit(0, readerOffset = 0, fresh = true, marks = emptyList(), now = chapterEnteredAt)
        val admitted = admission.admit(
            currentChapter = 0, readerOffset = 0, fresh = false,
            marks = persisted.map { ReaderIllustrationMark(it.id, 0, it.charOffset ?: 0, (it.charOffset ?: 0) + 10, it.createdAt) },
            now = System.currentTimeMillis()
        )
        assertEquals(persisted.map { it.id }.toSet(), admitted)
    }

    @Test fun placeholdersDropStaleSessionsGhostPlanningAndNearAdoptedOffsets() {
        val input = GenerationSessionInput(
            bookId = 1L,
            chapterIndex = 2,
            stableAnchor = "a",
            passages = listOf(
                SelectedPassage("p1", 2, 100, 120, "第一幕", "a1"),
                SelectedPassage("p2", 2, 300, 320, "第二幕", "a2"),
                SelectedPassage("p3", 2, 500, 520, "第三幕", "a3")
            ),
            bodyHash = "h",
            authorizedChapterIndexes = setOf(2),
            authorizedEndOffsets = mapOf(2 to 1000),
            characterSnapshot = emptyList(),
            lore = LoreSnapshot.EMPTY,
            recipe = ImageRecipe(),
            schemeId = "nai",
            configFingerprint = "cfg",
            fullChapterAuthorized = true
        )
        val oldSession = GenerationSession(
            id = "old", input = input, status = SessionStatus.INTERRUPTED, updatedAt = 100L,
            shots = listOf(PlannedShot("old-sh", 0, listOf("p1"), "旧会话幽灵", status = ShotStatus.REVIEW))
        )
        val latestDone = GenerationSession(
            id = "latest", input = input, status = SessionStatus.READY, updatedAt = 200L,
            shots = listOf(
                PlannedShot("s1", 0, listOf("p1"), "绝望的深渊", status = ShotStatus.REVIEW),
                PlannedShot("s2", 1, listOf("p2"), "雨巷", status = ShotStatus.REQUESTING),
                PlannedShot("s3", 2, listOf("p3"), "失败镜头", status = ShotStatus.FAILED)
            )
        )
        val idle = listOf(oldSession, latestDone).buildChapterArtPlaceholders(
            bookId = 1L, chapterIndex = 2, adoptedOffsets = setOf(130), labelForState = { it.wireKey }, hasActiveTask = false
        )
        assertEquals(1, idle.size)
        assertEquals("s3", idle.single().placeholderShotId)
        assertEquals(ArtPlaceholderState.FAILED.wireKey, idle.single().placeholderKind)

        val active = listOf(oldSession, latestDone).buildChapterArtPlaceholders(
            bookId = 1L, chapterIndex = 2, adoptedOffsets = setOf(130), labelForState = { it.wireKey }, hasActiveTask = true
        )
        assertEquals(listOf("s2", "s3"), active.map { it.placeholderShotId })
    }

    @Test fun repairDraftPromptCleansMinorDefectsAndRejectsUnrecoverableEmptyPrompt() {
        val caps = ImageCapabilities(
            tags = true, multilingual = false, perCharacterPrompt = true, maxCharacters = 6,
            maxPromptChars = 1000, maxNegativePromptChars = 1000, maxCharacterPromptChars = 1000
        )
        val repaired = StPresetFrozenPrompt.repairDraftPrompt(
            positive = "masterpiece, 1girl, 中文备注残留, 1.2::warm lighting, rain",
            negative = "lowres, 不要模糊",
            characters = listOf("silver hair, 黑丝注释"),
            characterNegatives = emptyList(),
            caps = caps
        )
        assertTrue(repaired.changed)
        assertFalse(repaired.positive.contains("中文"))
        assertTrue(StPresetFrozenPrompt.balancedWeights(repaired.positive))
        assertEquals("lowres", repaired.negative)
        assertEquals(listOf("silver hair"), repaired.characters)
        StPresetFrozenPrompt.validate(repaired.positive, repaired.negative, repaired.characters, caps)

        val unrecoverable = StPresetFrozenPrompt.repairDraftPrompt(
            positive = "纯中文无法修复", negative = "", characters = emptyList(), characterNegatives = emptyList(), caps = caps
        )
        assertTrue(unrecoverable.positive.isBlank())
    }

    @Test fun stDirectorIsolatesSingleSliceFailureAfterPriorSliceProducedShots() = runBlocking {
        val dir = tmp.newFolder()
        val a1 = "第一片雨停了她推开木门"
        val a2 = "第二片会触发五零二错误"
        val a3 = "第三片灯下两人并肩坐着"
        val body = a1 + "。".repeat(25) + "\n" + a2 + "。".repeat(25) + "\n" + a3 + "。".repeat(25)
        val context = mockk<Context>()
        every { context.applicationContext } returns context
        every { context.filesDir } returns dir
        val library = mockk<LibraryRepository>()
        coEvery { library.getBook(7L) } returns BookEntity(7L, "书", "作者", null, "", BookSourceType.TXT, 1L, 1, maxReachedChapterIndex = 0, maxReachedCharOffset = body.length)
        coEvery { library.getChapter(7L, 0) } returns ChapterEntity(bookId = 7L, chapterIndex = 0, title = "长章", href = "", charCount = body.length)
        coEvery { library.readChapterTextStrict(7L, any()) } returns body
        val consistency = mockk<ImageConsistencyRepository>()
        coEvery { consistency.looks(7L) } returns emptyList()
        coEvery { consistency.style(7L) } returns StyleSpec()
        coEvery { consistency.referenceVersions(any()) } returns emptyMap()
        val db = mockk<MoReadDatabase>(relaxed = true)
        coEvery { db.novelWorkbenchDao().characters(7L) } returns emptyList()
        every { db.studioLibraryDao().observeMaterials(7L) } returns flowOf(emptyList())
        val apiSettings = mockk<ImageApiSettingsStore>()
        every { apiSettings.presets } returns flowOf(
            listOf(ImageApiPreset("nai", "NovelAI", ImageApiProvider.NOVELAI, ImageProviderProfile(model = "nai-diffusion-4-5-full")))
        )
        every { apiSettings.activePresetId } returns flowOf("nai")
        every { apiSettings.generationDispatchSettings } returns flowOf(ImageGenerationDispatchSettings())
        coEvery { apiSettings.current() } returns ImageApiSettings(provider = ImageApiProvider.NOVELAI, activePresetId = "nai")

        val stChat = object : ChatApiClient {
            override fun chatStream(messages: List<ChatMessage>, tools: List<ToolSpec>, options: ChatOptions): Flow<ChatDelta> {
                val prompt = messages.joinToString("\n") { it.content }
                return when {
                    prompt.contains(a2) -> flow { throw AiClientException.Http(500, "slice failed") }
                    prompt.contains(a1) -> flowOf(ChatDelta.Text("<images><image><regex>$a1</regex><scene_composition>doorway rain</scene_composition><char_0>1girl</char_0></image></images>"))
                    else -> flowOf(ChatDelta.Text("<images><image><regex>$a3</regex><scene_composition>lamp room</scene_composition><char_0>1girl</char_0></image></images>"))
                }
            }
            override suspend fun chat(messages: List<ChatMessage>, options: ChatOptions): String = ""
            override suspend fun embed(texts: List<String>): List<FloatArray> = emptyList()
        }
        val provider = AiProviderEntity(1L, "主力", "https://safe.test/v1", "k", AiProviderType.CHAT, createdAt = 1L)
        val imageClient = mockk<ImageGenerationClient>()
        every { imageClient.capabilities } returns ImageCapabilities(tags = true, seed = true, maxPromptChars = 2000, maxNegativePromptChars = 2000)
        val clients = mockk<AiClientFactory>()
        coEvery { clients.forRole(ModelRole.IMAGE_PROMPT) } returns ResolvedChatClient(stChat, ChatOptions.Default, provider, "st-test")
        coEvery { clients.imageGeneration("nai") } returns ResolvedImageGeneration(imageClient, "NovelAI", presetId = "nai", settings = ImageApiSettings(provider = ImageApiProvider.NOVELAI, model = "nai-diffusion-4-5-full"))

        val runtime = NovelAiIllustrationRuntime(
            context, library, consistency, db, apiSettings, clients,
            mockk<AiMediaGenerationService>(relaxed = true),
            mockk<IllustrationRepository>(relaxed = true),
            IllustrationPromptClientResolver.forTesting(clients)
        )
        runtime.stDirectorPresets.savePreset(
            StPresetDocument(
                id = "st-iso", name = "ST容错测试",
                entries = listOf(StPresetEntry(identifier = "sys", name = "sys", role = "system", content = "BODY={{正文}}"))
            )
        )
        runtime.stDirectorPresets.setActivePreset("st-iso")

        val streamed = ArrayList<StDirectorHostSupport.StreamedStShot>()
        StDirectorHostSupport.streamStDirectorChapter(
            runtime, 7L, 0, emptyList(), "nai", "", true, Random(1), flexibleAnchors = true, isNsfw = false, maxFloorChars = 42
        ) { streamed += it }
        assertEquals(2, streamed.size)
        assertTrue(streamed[0].passage.text.contains(a1))
        assertTrue(streamed[1].passage.text.contains(a3))
    }
}
