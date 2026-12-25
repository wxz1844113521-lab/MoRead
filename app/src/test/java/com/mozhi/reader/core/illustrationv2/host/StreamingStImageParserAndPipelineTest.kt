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
import com.mozhi.reader.ai.illustrationv2.ShotStatus
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.ai.stpreset.StImageReplyParser
import com.mozhi.reader.ai.stpreset.StreamingStImageParser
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
import com.mozhi.reader.core.media.ImageApiPreset
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.ImageProviderProfile
import com.mozhi.reader.core.media.UncensoredPromptSettingsStore
import com.mozhi.reader.feature.illustrationautomation.IllustrationAutomationOutcome
import com.mozhi.reader.feature.illustrationautomation.IllustrationAutomationProgress
import com.mozhi.reader.feature.illustrationautomation.IllustrationPlanningThrottle
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StreamingStImageParserAndPipelineTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun streamingStImageParserEmitsFirstShotBeforeSecondShotArrives() {
        val emitted = mutableListOf<StImageReplyParser.StParsedImage>()
        val parser = StreamingStImageParser { image, _ -> emitted += image }
        parser.feed("<think>plan</think><images><image><regex>雨停了。</regex><size>832x1216</size>")
        assertEquals(0, emitted.size)
        parser.feed("<prompts><scene_composition>1girl, rain, street</scene_composition></prompts></image>")
        assertEquals(1, emitted.size)
        assertEquals("雨停了。", emitted.first().regex)
        assertEquals("1girl, rain, street", emitted.first().sceneComposition)

        parser.feed("<image><regex>她回头微笑。</regex><prompts><scene_composition>1girl, smile</scene_composition></prompts></image></images>")
        parser.finish()
        assertEquals(2, emitted.size)
        assertEquals(1, emitted.last().order)
    }

    @Test fun streamingPipelineStartsDrawingAndAdoptingShot1BeforeShot2FinishesStreaming() = runBlocking {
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

        val shot1Adopted = CompletableDeferred<Unit>()
        val timeline = CopyOnWriteArrayList<String>()

        val chatClient = object : ChatApiClient {
            override fun chatStream(messages: List<ChatMessage>, tools: List<ToolSpec>, options: ChatOptions): Flow<ChatDelta> = flow {
                timeline += "llm_emit_shot1"
                emit(ChatDelta.Text("""{"images":[{"source":"第一幕，雨夜长街灯光摇曳，她停在屋檐下。","title":"雨檐","scene":"rainy night street, warm lantern","characters":[]},"""))
                // Hold shot 2 until shot 1 has already been drawn and adopted!
                shot1Adopted.await()
                timeline += "llm_emit_shot2"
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
        coEvery { clients.imageGeneration("nai") } returns ResolvedImageGeneration(
            imageClient, "NovelAI", presetId = "nai",
            settings = ImageApiSettings(provider = ImageApiProvider.NOVELAI, model = "nai-diffusion-4-5-full", activePresetId = "nai")
        )
        coEvery { clients.imageGenerationForRequest("nai", any()) } returns ResolvedImageGeneration(
            imageClient, "NovelAI", presetId = "nai",
            settings = ImageApiSettings(provider = ImageApiProvider.NOVELAI, model = "nai-diffusion-4-5-full", activePresetId = "nai")
        )

        var imageCounter = 0L
        val media = mockk<AiMediaGenerationService>()
        coEvery { media.currentDispatchSettings() } returns com.mozhi.reader.core.media.ImageGenerationDispatchSettings()
        coEvery { media.currentImageConcurrency() } returns 1
        every { media.imageSettingsStore() } returns apiSettings
        coEvery { clients.resolveKeyPool(any()) } returns listOf("mock-key-1")
        coEvery { clients.imageGenerationWithKey(any(), any(), any(), any(), any(), any()) } returns ResolvedImageGeneration(
            imageClient, "NovelAI", presetId = "nai",
            settings = ImageApiSettings(provider = ImageApiProvider.NOVELAI, model = "nai-diffusion-4-5-full", activePresetId = "nai")
        )
        coEvery { media.authorizeImageRequest(any(), any(), any(), any()) } returns
            ImageApiSettings(provider = ImageApiProvider.NOVELAI, model = "nai-diffusion-4-5-full").billingDecision("832x1216")
        coEvery {
            media.generateIllustration(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } coAnswers {
            val recipe = arg<com.mozhi.reader.ai.media.ImageRecipe?>(10)!!
            val idx = ++imageCounter
            timeline += "image_generated_$idx"
            val file = File(dir, "gen-$idx.png").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
            IllustrationEntity(
                id = 0L, bookId = 7L, chapterIndex = 0, charOffset = arg(2),
                textAnchorJson = arg(6), sourceText = arg(3), prompt = recipe.promptOverride,
                imagePath = file.absolutePath, mediaType = "image/png", pixelWidth = 832, pixelHeight = 1216,
                recipeJson = recipe.encode(), createdAt = idx
            )
        }
        val illustrations = mockk<IllustrationRepository>()
        val persisted = CopyOnWriteArrayList<IllustrationEntity>()
        coEvery { illustrations.observeForReader(7L) } answers { flowOf(persisted.toList()) }
        coEvery { illustrations.get(any()) } answers {
            val id = firstArg<Long>()
            persisted.firstOrNull { it.id == id }
        }
        coEvery { illustrations.keepStudioCandidate(any(), any()) } coAnswers {
            val entity = firstArg<IllustrationEntity>().copy(id = (persisted.size + 1).toLong())
            persisted += entity
            timeline += "adopted_${entity.id}"
            if (entity.id == 1L) shot1Adopted.complete(Unit)
            entity
        }

        val resolver = IllustrationPromptClientResolver.forTesting(clients, UncensoredPromptSettingsStore.inMemory())
        val runtime = NovelAiIllustrationRuntime(context, library, consistency, db, apiSettings, clients, media, illustrations, resolver)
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
        val task = IllustrationAutomationTask("t1", 7L, 0, hash, IllustrationAutomationMode.IMMERSIVE, IllustrationAutomationTask.Origin.CURRENT, IllustrationAutomationTask.Status.QUEUED, createdAt = 1L, updatedAt = 1L)
        val policy = IllustrationAutomationPolicy(mode = IllustrationAutomationMode.IMMERSIVE, immersiveAuthorized = true)

        val outcome = pipeline.processChapter(task, policy, progress, interShotCooldownMillis = 0L)
        assertEquals(IllustrationAutomationOutcome.COMPLETED, outcome)
        assertEquals(2, persisted.size)
        val adopt1Idx = timeline.indexOf("adopted_1")
        val emit2Idx = timeline.indexOf("llm_emit_shot2")
        assertTrue("Shot 1 must be adopted before LLM emits shot 2! timeline=$timeline", adopt1Idx in 0 until emit2Idx)
        val sessions = runtime.sessions.store.load().sessions
        assertEquals(1, sessions.size)
        assertTrue(sessions.single().shots.all { it.status == ShotStatus.ADOPTED })
    }

    @Test fun normalizedStreamShotKeyDedupsReorderedRetries() {
        val k1 = StDirectorHostSupport.normalizedStreamShotKey("第一幕，雨夜长街。", "rainy street, 1girl", 0)
        val k1Reordered = StDirectorHostSupport.normalizedStreamShotKey("第一幕 雨夜长街", "rainy street 1girl", 1)
        val k2 = StDirectorHostSupport.normalizedStreamShotKey("第二幕，暖黄灯光。", "warm lamp, doorway", 1)
        assertEquals(k1, k1Reordered)
        assertTrue(k1 != k2)
    }
}
