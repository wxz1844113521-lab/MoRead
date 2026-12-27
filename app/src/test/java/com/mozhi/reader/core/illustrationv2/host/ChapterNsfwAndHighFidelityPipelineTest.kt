package com.mozhi.reader.core.illustrationv2.host

import android.content.Context
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.ChatApiClient
import com.mozhi.reader.ai.client.ChatDelta
import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatOptions
import com.mozhi.reader.ai.client.IllustrationPromptClientResolver
import com.mozhi.reader.ai.client.ImageGenerationClient
import com.mozhi.reader.ai.client.ResolvedChatClient
import com.mozhi.reader.ai.client.ResolvedImageGeneration
import com.mozhi.reader.ai.client.ToolSpec
import com.mozhi.reader.ai.client.UncensoredModelUnavailableException
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.ai.stpreset.StDirectorCharacter
import com.mozhi.reader.ai.stpreset.StDirectorImage
import com.mozhi.reader.ai.stpreset.StDirectorSnapshot
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.dao.AiProviderDao
import com.mozhi.reader.core.database.entity.AiModelEntity
import com.mozhi.reader.core.database.entity.AiModelType
import com.mozhi.reader.core.database.entity.AiProviderEntity
import com.mozhi.reader.core.database.entity.AiProviderType
import com.mozhi.reader.core.database.entity.BookEntity
import com.mozhi.reader.core.database.entity.BookSourceType
import com.mozhi.reader.core.database.entity.ChapterEntity
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.database.entity.ModelRole
import com.mozhi.reader.core.database.entity.NovelWorkbenchCharacterEntity
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.library.ImageConsistencyRepository
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.media.ChapterNsfwMode
import com.mozhi.reader.core.media.ImageApiPreset
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.ImageGenerationDispatchSettings
import com.mozhi.reader.core.media.ImageProviderProfile
import com.mozhi.reader.core.media.UncensoredPromptSettings
import com.mozhi.reader.core.media.UncensoredPromptSettingsStore
import com.mozhi.reader.feature.illustrationautomation.IllustrationAutomationOutcome
import com.mozhi.reader.feature.illustrationautomation.IllustrationAutomationProgress
import com.mozhi.reader.feature.illustrationautomation.IllustrationPlanningThrottle
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ChapterNsfwAndHighFidelityPipelineTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun streamingChapterAutoDetectsNsfwRoutesUncensoredSwitchesSchemeAndStripsOutfits() = runBlocking {
        val dir = tmp.newFolder()
        val body = "红烛摇曳的卧室里，纱雾缓缓褪去衣衫，两人赤身裸体相拥在温暖的锦被之间，发出轻柔的娇喘。"
        val context = mockk<Context>()
        every { context.applicationContext } returns context
        every { context.filesDir } returns dir
        val library = mockk<LibraryRepository>()
        coEvery { library.getBook(7L) } returns BookEntity(7L, "书", "作者", null, "", BookSourceType.TXT, 1L, 1, maxReachedChapterIndex = 0, maxReachedCharOffset = body.length)
        coEvery { library.getChapter(7L, 0) } returns ChapterEntity(bookId = 7L, chapterIndex = 0, title = "第8章 温存", href = "", charCount = body.length)
        coEvery { library.readChapterTextStrict(7L, any()) } returns body
        val consistency = mockk<ImageConsistencyRepository>()
        coEvery { consistency.looks(7L) } returns emptyList()
        coEvery { consistency.style(7L) } returns StyleSpec()
        coEvery { consistency.referenceVersions(any()) } returns emptyMap()
        coEvery { consistency.wardrobeOutfitPrompt(any(), any(), any(), any(), any(), any()) } returns ""
        val db = mockk<MoReadDatabase>(relaxed = true)
        coEvery { db.novelWorkbenchDao().characters(7L) } returns listOf(
            NovelWorkbenchCharacterEntity(
                bookId = 7L, characterKey = "sagiri", name = "纱雾",
                appearance = "silver hair, blue eyes, white dress, pleated skirt",
                confirmed = true, appearanceLocked = false, sinceChapter = 0, updatedAt = 1L
            )
        )
        every { db.studioLibraryDao().observeMaterials(7L) } returns flowOf(emptyList())

        val presets = listOf(
            ImageApiPreset("sfw-relay", "全年龄中转", ImageApiProvider.OPENAI_IMAGES, ImageProviderProfile(model = "gpt-image-1", sfwOnly = true)),
            ImageApiPreset("nai", "NovelAI4.5", ImageApiProvider.NOVELAI, ImageProviderProfile(model = "nai-diffusion-4-5-full", sfwOnly = false))
        )
        val apiSettings = mockk<ImageApiSettingsStore>()
        every { apiSettings.presets } returns flowOf(presets)
        every { apiSettings.activePresetId } returns flowOf("sfw-relay")
        every { apiSettings.generationDispatchSettings } returns flowOf(ImageGenerationDispatchSettings())
        coEvery { apiSettings.current() } returns ImageApiSettings(provider = ImageApiProvider.OPENAI_IMAGES, activePresetId = "sfw-relay", sfwOnly = true)

        val uncensoredProvider = AiProviderEntity(2L, "无审查模型", "https://uncensored.test/v1", "k2", AiProviderType.CHAT, createdAt = 2L)
        val uncensoredModel = AiModelEntity(20L, 2L, "grok-uncensored", AiModelType.CHAT, createdAt = 2L)
        val dao = mockk<AiProviderDao>(relaxed = true)
        coEvery { dao.getProvider(2L) } returns uncensoredProvider
        coEvery { dao.findModel(2L, "grok-uncensored", AiModelType.CHAT) } returns uncensoredModel

        val capturedMessages = CopyOnWriteArrayList<List<ChatMessage>>()
        val uncensoredChat = object : ChatApiClient {
            override fun chatStream(messages: List<ChatMessage>, tools: List<ToolSpec>, options: ChatOptions): Flow<ChatDelta> {
                capturedMessages += messages
                return flowOf(
                    ChatDelta.Text(
                        """{"images":[{"source":"红烛摇曳的卧室里，纱雾缓缓褪去衣衫","title":"红烛卧室","rating":"nsfw","size":"832x1216","scene":"bedroom, warm candlelight, soft shadows","composition":{"shot":"upper body","camera":"over-the-shoulder","layout":"intimate framing","lighting":"warm candlelight"},"characters":[{"name":"纱雾","registered":true,"gender":"girl","appearance":"silver hair, blue eyes","pose":"embracing","expression":"blush","outfit":"bare shoulders","position":{"x":0.5,"y":0.5,"depth":"foreground"}}]}]}"""
                    )
                )
            }
            override suspend fun chat(messages: List<ChatMessage>, options: ChatOptions): String = ""
            override suspend fun embed(texts: List<String>): List<FloatArray> = emptyList()
        }
        val imageClient = mockk<ImageGenerationClient>()
        every { imageClient.capabilities } returns ImageCapabilities(tags = true, seed = true, perCharacterPrompt = true, maxCharacters = 4, maxPromptChars = 2000, maxNegativePromptChars = 2000)
        val clients = mockk<AiClientFactory>()
        every { clients.forModel(uncensoredProvider, uncensoredModel) } returns ResolvedChatClient(uncensoredChat, ChatOptions.Default, uncensoredProvider, "grok-uncensored")
        val naiResolved = ResolvedImageGeneration(
            imageClient, "NovelAI", presetId = "nai",
            settings = ImageApiSettings(provider = ImageApiProvider.NOVELAI, model = "nai-diffusion-4-5-full", activePresetId = "nai")
        )
        coEvery { clients.imageGeneration("nai") } returns naiResolved
        coEvery { clients.imageGenerationForRequest("nai", any()) } returns naiResolved
        coEvery { clients.resolveKeyPool("nai") } returns listOf("mock-key-1")
        coEvery { clients.imageGenerationWithKey(any(), any(), any(), any(), any(), any()) } returns naiResolved

        val generatedRecipes = CopyOnWriteArrayList<ImageRecipe>()
        val media = mockk<AiMediaGenerationService>()
        coEvery { media.currentDispatchSettings() } returns ImageGenerationDispatchSettings()
        coEvery { media.currentImageConcurrency() } returns 1
        every { media.imageSettingsStore() } returns apiSettings
        coEvery { media.authorizeImageRequest(any(), any(), any(), any()) } returns
            ImageApiSettings(provider = ImageApiProvider.NOVELAI, model = "nai-diffusion-4-5-full").billingDecision("832x1216")
        coEvery {
            media.generateIllustration(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } coAnswers {
            val recipe = arg<ImageRecipe?>(10)!!
            generatedRecipes += recipe
            val file = File(dir, "nsfw-ch.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            IllustrationEntity(
                id = 0L, bookId = 7L, chapterIndex = 0, charOffset = arg(2),
                textAnchorJson = arg(6), sourceText = arg(3), prompt = recipe.promptOverride,
                imagePath = file.absolutePath, mediaType = "image/png", pixelWidth = 832, pixelHeight = 1216,
                recipeJson = recipe.encode(), createdAt = 1L
            )
        }
        val persisted = CopyOnWriteArrayList<IllustrationEntity>()
        val illustrations = mockk<IllustrationRepository>()
        coEvery { illustrations.observeForReader(7L) } answers { flowOf(persisted.toList()) }
        coEvery { illustrations.get(any()) } answers { persisted.firstOrNull { it.id == firstArg<Long>() } }
        coEvery { illustrations.keepStudioCandidate(any(), any()) } coAnswers {
            val entity = firstArg<IllustrationEntity>().copy(id = 1L)
            persisted += entity
            entity
        }

        val store = UncensoredPromptSettingsStore.inMemory(
            UncensoredPromptSettings(
                uncensoredProviderId = 2L,
                uncensoredModelName = "grok-uncensored",
                chapterNsfwMode = ChapterNsfwMode.AUTO_DETECT
            )
        )
        val resolver = IllustrationPromptClientResolver(clients, store, dao)
        val runtime = NovelAiIllustrationRuntime(context, library, consistency, db, apiSettings, clients, media, illustrations, resolver)
        val pipeline = StreamingChapterIllustrationPipeline(
            runtime,
            IllustrationPlanningThrottle.forTest({ 0L }, {}, baseCooldownMillis = 0L),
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
        val task = IllustrationAutomationTask("t1", 7L, 0, hash, IllustrationAutomationMode.IMMERSIVE, IllustrationAutomationTask.Origin.CURRENT, IllustrationAutomationTask.Status.QUEUED, createdAt = 1L, updatedAt = 1L)
        val policy = IllustrationAutomationPolicy(mode = IllustrationAutomationMode.IMMERSIVE, immersiveAuthorized = true)

        val outcome = pipeline.processChapter(task, policy, progress, interShotCooldownMillis = 0L)
        assertEquals(IllustrationAutomationOutcome.COMPLETED, outcome)
        assertEquals(1, generatedRecipes.size)
        val recipe = generatedRecipes.single()
        assertTrue(recipe.nsfw)
        assertEquals("nai", recipe.generationChannelPresetId)
        assertFalse(recipe.style.negative.contains("nsfw"))
        val castPrompt = recipe.frozenCharacterPrompts.orEmpty().joinToString(", ")
        assertTrue(castPrompt.contains("silver hair"))
        assertFalse(castPrompt.contains("white dress"))
        assertFalse(castPrompt.contains("pleated skirt"))
        coVerify(exactly = 0) { clients.forRole(ModelRole.IMAGE_PROMPT) }

        // Missing uncensored model on NSFW chapter must fail explicitly, never silently falling back to censored model.
        val missingResolver = IllustrationPromptClientResolver.forTesting(
            clients,
            UncensoredPromptSettingsStore.inMemory(UncensoredPromptSettings(chapterNsfwMode = ChapterNsfwMode.AUTO_DETECT))
        )
        val missingRuntime = NovelAiIllustrationRuntime(context, library, consistency, db, apiSettings, clients, media, illustrations, missingResolver)
        val missingPipeline = StreamingChapterIllustrationPipeline(
            missingRuntime,
            IllustrationPlanningThrottle.forTest({ 0L }, {}, baseCooldownMillis = 0L),
            missingResolver
        )
        val thrown = runCatching {
            missingPipeline.processChapter(task, policy, progress, interShotCooldownMillis = 0L)
        }.exceptionOrNull()
        assertTrue("Expected UncensoredModelUnavailableException, got $thrown", thrown is UncensoredModelUnavailableException)
        coVerify(exactly = 0) { clients.forRole(ModelRole.IMAGE_PROMPT) }
    }

    @Test fun stExpandDollarMarkersStripsEverydayClothingAndOutfitsInNsfwMode() {
        val snapshot = StDirectorSnapshot(
            presetId = "st1",
            presetName = "ST测试",
            images = listOf(
                StDirectorImage(
                    order = 0,
                    regex = "她靠在床边",
                    sceneComposition = "bedroom, \$纱雾\$, \$校服\$",
                    characters = listOf(StDirectorCharacter(0, "\$纱雾\$, \$校服\$, blush", "0.5,0.5", ""))
                )
            )
        )
        val characters = listOf(
            HostCharacter(
                key = "sagiri",
                name = "纱雾",
                appearances = listOf(
                    LookSpec("l1", "sagiri", "纱雾", 0, "银发蓝瞳，身穿白色连衣裙", "silver hair, blue eyes, white dress")
                ),
                appearanceLocked = true
            )
        )
        val outfits = listOf(HostOutfit("o1", "校服", "sailor uniform, pleated skirt"))

        val sfw = StDirectorHostSupport.expandDollarMarkers(snapshot, characters, outfits, emptyList(), multilingual = false, isNsfw = false)
        assertTrue(sfw.images.single().characters.single().prompt.contains("white dress"))
        assertTrue(sfw.images.single().characters.single().prompt.contains("sailor uniform"))

        val nsfw = StDirectorHostSupport.expandDollarMarkers(snapshot, characters, outfits, emptyList(), multilingual = false, isNsfw = true)
        val nsfwCharPrompt = nsfw.images.single().characters.single().prompt
        assertTrue(nsfwCharPrompt.contains("silver hair"))
        assertTrue(nsfwCharPrompt.contains("blue eyes"))
        assertFalse(nsfwCharPrompt.contains("white dress"))
        assertFalse(nsfwCharPrompt.contains("sailor uniform"))
    }

    @Test fun selectionDirectHighFidelityExpandsContextWindowInjectsGuidanceAndBoostsSteps() = runBlocking {
        val dir = tmp.newFolder()
        val earlyCue = "【远段伏笔】墙角放着一盏斑驳的青铜油灯，桌面上摊开着泛黄海图。"
        val filler = List(6) { idx -> "第${idx + 1}段日常过渡：" + "细雨敲打青瓦檐角，廊下木柱微潮。".repeat(8) }.joinToString("\n")
        val target = "她猛地回头，指尖按在冰冷的佩剑剑柄上。"
        val body = "$earlyCue\n$filler\n$target"
        val targetStart = body.indexOf(target)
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
        coEvery { consistency.wardrobeOutfitPrompt(any(), any(), any(), any(), any(), any()) } returns ""
        val db = mockk<MoReadDatabase>(relaxed = true)
        coEvery { db.novelWorkbenchDao().characters(7L) } returns emptyList()
        every { db.studioLibraryDao().observeMaterials(7L) } returns flowOf(emptyList())

        val presets = listOf(
            ImageApiPreset("nai", "NovelAI4.5", ImageApiProvider.NOVELAI, ImageProviderProfile(model = "nai-diffusion-4-5-full"))
        )
        val apiSettings = mockk<ImageApiSettingsStore>()
        every { apiSettings.presets } returns flowOf(presets)
        every { apiSettings.activePresetId } returns flowOf("nai")
        every { apiSettings.generationDispatchSettings } returns flowOf(ImageGenerationDispatchSettings())
        coEvery { apiSettings.current() } returns ImageApiSettings(provider = ImageApiProvider.NOVELAI, activePresetId = "nai")

        val recordedPrompts = CopyOnWriteArrayList<String>()
        val chatClient = object : ChatApiClient {
            override fun chatStream(messages: List<ChatMessage>, tools: List<ToolSpec>, options: ChatOptions): Flow<ChatDelta> {
                recordedPrompts += messages.joinToString("\n") { it.content }
                return flowOf(ChatDelta.Text("1girl, over-the-shoulder, gripping sword hilt, dramatic lighting"))
            }
            override suspend fun chat(messages: List<ChatMessage>, options: ChatOptions): String = ""
            override suspend fun embed(texts: List<String>): List<FloatArray> = emptyList()
        }
        val provider = AiProviderEntity(1L, "主力", "https://safe.test/v1", "k1", AiProviderType.CHAT, createdAt = 1L)
        val imageClient = mockk<ImageGenerationClient>()
        every { imageClient.capabilities } returns ImageCapabilities(tags = true, seed = true, maxPromptChars = 2000, maxNegativePromptChars = 2000)
        val clients = mockk<AiClientFactory>()
        coEvery { clients.forRole(ModelRole.IMAGE_PROMPT) } returns ResolvedChatClient(chatClient, ChatOptions.Default, provider, "gpt-test")
        val naiSettings = ImageApiSettings(provider = ImageApiProvider.NOVELAI, model = "nai-diffusion-4-5-full", activePresetId = "nai", steps = 28, freeTierOnly = false)
        coEvery { clients.imageGeneration("nai") } returns ResolvedImageGeneration(imageClient, "NovelAI", presetId = "nai", settings = naiSettings)
        val media = mockk<AiMediaGenerationService>()
        coEvery { media.authorizeImageRequest(any(), any(), any(), any()) } returns naiSettings.billingDecision("832x1216")
        val illustrations = mockk<IllustrationRepository>(relaxed = true)

        val uncensoredStore = UncensoredPromptSettingsStore.inMemory()
        val resolver = IllustrationPromptClientResolver.forTesting(clients, uncensoredStore)
        val runtime = NovelAiIllustrationRuntime(context, library, consistency, db, apiSettings, clients, media, illustrations, resolver)
        val engine = SelectionDirectIllustrationEngine(runtime, apiSettings, uncensoredStore, resolver)
        val passage = SelectedPassage("p1", 0, targetStart, targetStart + target.length, target)

        val fastDraft = engine.draftPrompt(7L, 0, listOf(passage), SelectionDirectOverrides(highFidelity = false))
        assertFalse(fastDraft.highFidelity)
        assertFalse(recordedPrompts[0].contains("远段伏笔"))
        assertFalse(recordedPrompts[0].contains("高还原精画模式"))

        val hdDraft = engine.draftPrompt(7L, 0, listOf(passage), SelectionDirectOverrides(highFidelity = true))
        assertTrue(hdDraft.highFidelity)
        assertTrue(recordedPrompts[1].contains("远段伏笔"))
        assertTrue(recordedPrompts[1].contains("高还原精画模式"))
        val savedSession = runtime.sessions.get(hdDraft.sessionId)
        val hdSteps = savedSession.shots.single().versions.single().frozenPrompt.recipe.generation?.steps
        assertEquals(32, hdSteps)
    }
}
