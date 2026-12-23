package com.mozhi.reader.core.illustrationv2.host

import android.content.Context
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.ChatApiClient
import com.mozhi.reader.ai.client.ChatDelta
import com.mozhi.reader.ai.client.ChatOptions
import com.mozhi.reader.ai.client.IllustrationPromptClientResolver
import com.mozhi.reader.ai.client.ImageGenerationClient
import com.mozhi.reader.ai.client.ResolvedChatClient
import com.mozhi.reader.ai.client.ResolvedImageGeneration
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ai.illustrationv2.ShotStatus
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.StyleSpec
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
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationSimpleState
import com.mozhi.reader.core.illustration.automation.toSimpleState
import com.mozhi.reader.core.library.ImageConsistencyRepository
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.ai.client.UncensoredModelUnavailableException
import com.mozhi.reader.core.media.ImageApiPreset
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.ImageGenerationDispatchSettings
import com.mozhi.reader.core.media.ImageProviderProfile
import com.mozhi.reader.core.media.UncensoredPromptSettings
import com.mozhi.reader.core.media.UncensoredPromptSettingsStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SelectionDirectAndSimpleModeTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun simpleAutomationModeMapsAndPreservesLegacyEnumCompatibility() {
        val off = IllustrationAutomationPolicy(mode = IllustrationAutomationMode.MANUAL).toSimpleState()
        assertFalse(off.autoIllustrateWhileReading)
        assertFalse(off.reviewBeforeGenerating)
        assertEquals(IllustrationAutomationMode.MANUAL, off.toPolicy().mode)

        val review = IllustrationAutomationPolicy(mode = IllustrationAutomationMode.SMART_ASSISTED).toSimpleState()
        assertTrue(review.autoIllustrateWhileReading)
        assertTrue(review.reviewBeforeGenerating)
        assertEquals(IllustrationAutomationMode.SMART_ASSISTED, review.toPolicy().mode)

        val auto = IllustrationAutomationPolicy(mode = IllustrationAutomationMode.AUTO_ILLUSTRATION).toSimpleState()
        assertTrue(auto.autoIllustrateWhileReading)
        assertFalse(auto.reviewBeforeGenerating)
        val roundTripped = IllustrationAutomationSimpleState(autoIllustrateWhileReading = true, reviewBeforeGenerating = false)
            .toPolicy(IllustrationAutomationPolicy(preGenerateChapters = 3))
        assertEquals(IllustrationAutomationMode.IMMERSIVE, roundTripped.mode)
        assertTrue(roundTripped.immersiveAuthorized)
        assertEquals(3, roundTripped.preGenerateChapters)
    }

    @Test fun selectionDirectSwitchesAwayFromSfwOnlyAndSupportsTwoPhaseDraftAndEmbed() = runBlocking {
        val dir = tmp.newFolder()
        val body = "夜深了，纱雾轻声喊住哥哥，在暖黄床头灯下靠在门边。"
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
        coEvery { db.novelWorkbenchDao().characters(7L) } returns listOf(
            NovelWorkbenchCharacterEntity(
                bookId = 7L, characterKey = "sagiri", name = "纱雾",
                appearance = "silver hair, blue eyes, white dress",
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

        val chatClient = mockk<ChatApiClient>()
        every { chatClient.chatStream(any(), any(), any()) } returns flowOf(ChatDelta.Text("1girl, silver hair, bedroom, warm lamp"))
        val imageClient = mockk<ImageGenerationClient>()
        every { imageClient.capabilities } returns ImageCapabilities(tags = true, seed = true, maxPromptChars = 2000, maxNegativePromptChars = 2000)
        val clients = mockk<AiClientFactory>()
        every { clients.forModel(uncensoredProvider, uncensoredModel) } returns ResolvedChatClient(chatClient, ChatOptions.Default, uncensoredProvider, "grok-uncensored")
        coEvery { clients.imageGeneration("nai") } returns ResolvedImageGeneration(
            imageClient, "NovelAI", presetId = "nai",
            settings = ImageApiSettings(provider = ImageApiProvider.NOVELAI, model = "nai-diffusion-4-5-full", activePresetId = "nai")
        )
        coEvery { clients.imageGenerationForRequest("nai", any()) } returns ResolvedImageGeneration(
            imageClient, "NovelAI", presetId = "nai",
            settings = ImageApiSettings(provider = ImageApiProvider.NOVELAI, model = "nai-diffusion-4-5-full", activePresetId = "nai")
        )
        coEvery { clients.resolveKeyPool("nai") } returns listOf("test-key")
        coEvery { clients.imageGenerationWithKey("nai", any(), any(), any(), any(), any()) } returns ResolvedImageGeneration(
            imageClient, "NovelAI", presetId = "nai",
            settings = ImageApiSettings(provider = ImageApiProvider.NOVELAI, model = "nai-diffusion-4-5-full", activePresetId = "nai")
        )

        val media = mockk<AiMediaGenerationService>()
        coEvery { media.authorizeImageRequest(any(), any(), any(), any()) } returns
            ImageApiSettings(provider = ImageApiProvider.NOVELAI, model = "nai-diffusion-4-5-full").billingDecision("832x1216")
        coEvery { media.currentDispatchSettings() } returns ImageGenerationDispatchSettings()
        coEvery { media.currentImageConcurrency() } returns 1
        every { media.imageSettingsStore() } returns apiSettings
        val persisted = CopyOnWriteArrayList<IllustrationEntity>()
        coEvery {
            media.generateIllustration(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } coAnswers {
            val recipe = arg<ImageRecipe?>(10)!!
            assertTrue(recipe.nsfw)
            val file = File(dir, "direct.png").apply { writeBytes(byteArrayOf(7, 8, 9)) }
            IllustrationEntity(
                id = 0L, bookId = 7L, chapterIndex = 0, charOffset = arg(2),
                textAnchorJson = arg(6), sourceText = arg(3), prompt = recipe.promptOverride,
                imagePath = file.absolutePath, mediaType = "image/png", pixelWidth = 832, pixelHeight = 1216,
                recipeJson = recipe.encode(), createdAt = 100L
            )
        }
        val illustrations = mockk<IllustrationRepository>()
        coEvery { illustrations.observeForReader(7L) } answers { flowOf(persisted.toList()) }
        coEvery { illustrations.get(any()) } answers { persisted.firstOrNull { it.id == firstArg<Long>() } }
        coEvery { illustrations.keepStudioCandidate(any(), any()) } coAnswers {
            val entity = firstArg<IllustrationEntity>().copy(id = 42L)
            persisted += entity
            entity
        }

        val uncensoredStore = UncensoredPromptSettingsStore.inMemory(
            UncensoredPromptSettings(uncensoredProviderId = 2L, uncensoredModelName = "grok-uncensored")
        )
        val resolver = IllustrationPromptClientResolver(clients, uncensoredStore, dao)
        val runtime = NovelAiIllustrationRuntime(context, library, consistency, db, apiSettings, clients, media, illustrations, resolver)
        val engine = SelectionDirectIllustrationEngine(runtime, apiSettings, uncensoredStore, resolver)

        val passage = SelectedPassage("p1", 0, 0, body.length, body)
        // Phase 1: Draft prompt only (no image generation call yet)
        val draft = engine.draftPrompt(7L, 0, listOf(passage), SelectionDirectOverrides(isNsfw = true))
        assertEquals("nai", draft.schemeId)
        assertTrue(draft.isNsfw)
        assertTrue(draft.promptModelLabel.contains("grok-uncensored"))
        assertFalse(draft.negative.contains("nsfw"))
        coVerify(exactly = 0) {
            media.generateIllustration(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        }

        // Phase 2: User edits prompt and embeds into reader
        val result = engine.generateAndEmbed(
            draft = draft,
            editedPositive = "${draft.positive}, blush",
            editedNegative = draft.negative,
            editedCharacterPrompts = draft.characterPrompts
        )
        assertEquals(42L, result.asset.assetId)
        assertTrue(result.draft.positive.contains("blush"))
        assertEquals(1, persisted.size)
        val savedShot = runtime.sessions.get(draft.sessionId).shots.single()
        assertEquals(ShotStatus.ADOPTED, savedShot.status)

        // Missing uncensored model in NSFW mode fails explicitly instead of falling back to regular model
        val emptyResolver = IllustrationPromptClientResolver.forTesting(clients, UncensoredPromptSettingsStore.inMemory())
        val unconfiguredEngine = SelectionDirectIllustrationEngine(runtime, apiSettings, UncensoredPromptSettingsStore.inMemory(), emptyResolver)
        val missingError = runCatching {
            unconfiguredEngine.draftPrompt(7L, 0, listOf(passage), SelectionDirectOverrides(isNsfw = true))
        }.exceptionOrNull()
        assertTrue(missingError is UncensoredModelUnavailableException)
    }
}
