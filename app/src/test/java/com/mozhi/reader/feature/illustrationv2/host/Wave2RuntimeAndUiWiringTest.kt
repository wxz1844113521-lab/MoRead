package com.mozhi.reader.feature.illustrationv2.host

import android.content.Context
import com.mozhi.reader.R
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.BackgroundLlmGate
import com.mozhi.reader.ai.client.ChatApiClient
import com.mozhi.reader.ai.client.ChatDelta
import com.mozhi.reader.ai.client.ChatOptions
import com.mozhi.reader.ai.client.ImageGenerationClient
import com.mozhi.reader.ai.client.ResolvedChatClient
import com.mozhi.reader.ai.client.ResolvedImageGeneration
import com.mozhi.reader.ai.director.DirectorModelType
import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImagePromptComposer
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.ai.media.ModelFamily
import com.mozhi.reader.ai.media.ReferenceKind
import com.mozhi.reader.ai.media.ReferenceSpec
import com.mozhi.reader.ai.media.SlotCenter
import com.mozhi.reader.ai.media.ReaderInlineArtPrompts
import com.mozhi.reader.ai.stpreset.StDirectorCharacter
import com.mozhi.reader.ai.stpreset.StDirectorImage
import com.mozhi.reader.ai.stpreset.StDirectorSnapshot
import com.mozhi.reader.ai.characteranalysis.AnalysisChapter
import com.mozhi.reader.ai.characteranalysis.CharacterAnalysisResult
import com.mozhi.reader.ai.characteranalysis.CharacterAnalyzer
import com.mozhi.reader.ai.characteranalysis.RawCharacterSuggestion
import com.mozhi.reader.core.characteranalysis.CharacterAnalysisStore
import com.mozhi.reader.core.characteranalysis.CharacterAutoAnalysisCoordinator
import com.mozhi.reader.core.characteranalysis.CharacterProfileGateway
import com.mozhi.reader.core.characteranalysis.CharacterSuggestion
import com.mozhi.reader.core.characteranalysis.SuggestionFields
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.AiProviderEntity
import com.mozhi.reader.core.database.entity.AiProviderType
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.database.entity.ModelRole
import com.mozhi.reader.core.database.entity.NovelWorkbenchCharacterEntity
import com.mozhi.reader.core.datastore.ReaderSettings
import com.mozhi.reader.core.datastore.ReaderSettingsRepository
import com.mozhi.reader.core.i18n.UiText
import com.mozhi.reader.core.illustration.vision.StoryLookAutoUpdater
import com.mozhi.reader.core.illustration.vision.StoryLookCursorStore
import com.mozhi.reader.core.illustration.vision.StoryLookKind
import com.mozhi.reader.core.illustration.vision.StoryLookPatch
import com.mozhi.reader.core.illustration.vision.StoryLookStore
import com.mozhi.reader.core.illustration.vision.StoryLookTag
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.illustration.vision.StylePresetStore
import com.mozhi.reader.core.illustration.vision.VibeReferenceItem
import com.mozhi.reader.core.illustration.vision.VibeTransferStore
import com.mozhi.reader.core.illustrationv2.host.HostCharacterSelection
import com.mozhi.reader.core.illustrationv2.host.HostOutfit
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import com.mozhi.reader.core.illustrationv2.host.StDirectorHostSupport
import com.mozhi.reader.core.illustrationv2.host.buildHostCharacters
import com.mozhi.reader.core.illustrationv2.host.triggerStoryLookAutoUpdateAsync
import com.mozhi.reader.core.library.ImageConsistencyRepository
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.library.loadBookVibeTransferInputs
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.retrieval.ReadingScope
import com.mozhi.reader.feature.reader.ReaderInlineArtController
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class Wave2RuntimeAndUiWiringTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun stExpandDollarMarkersSupportsAliasesAndBlocksRawHanInEnglishMode() {
        val character = com.mozhi.reader.core.illustrationv2.host.HostCharacter(
            key = "hero",
            name = "林晚",
            appearances = listOf(LookSpec("l1", "hero", "林晚", natural = "银发红瞳少女", tags = "")),
            appearanceLocked = true,
            aliases = listOf("阿晚")
        )
        val taggedCharacter = character.copy(
            appearances = listOf(LookSpec("l2", "hero", "林晚", natural = "银发红瞳少女", tags = "silver hair, red eyes"))
        )
        val snapshot = StDirectorSnapshot(
            presetId = "st",
            presetName = "ST",
            images = listOf(
                StDirectorImage(
                    order = 0,
                    regex = "月光",
                    sceneComposition = "1girl, \$林晚\$, moonlight",
                    characters = listOf(StDirectorCharacter(0, "\$阿晚\$, white dress"))
                ),
                StDirectorImage(
                    order = 1,
                    regex = "夜景",
                    sceneComposition = "no humans, street",
                    characters = emptyList()
                )
            )
        )
        val blockedHan = StDirectorHostSupport.expandDollarMarkers(
            snapshot, listOf(character), listOf(HostOutfit("o1", "常服", "玄色长裙")), emptyList(), multilingual = false
        )
        assertFalse(blockedHan.images[0].sceneComposition.contains("银发"))
        assertFalse(blockedHan.images[0].characters[0].prompt.contains("阿晚"))

        val aliased = StDirectorHostSupport.expandDollarMarkers(
            snapshot, listOf(taggedCharacter), emptyList(), emptyList(), multilingual = false
        )
        assertTrue(aliased.images[0].sceneComposition.contains("silver hair, red eyes"))
        assertTrue(aliased.images[0].characters[0].prompt.contains("silver hair, red eyes"))
        assertEquals(listOf("hero"), aliased.images[0].characterKeys)
        assertTrue(aliased.images[1].characterKeysResolved)
        assertTrue(aliased.images[1].characterKeys.isEmpty())
    }

    @Test
    fun autoAnalysisPersistsEnglishTagsAndBuildHostCharactersSplitsUiVsPromptTags() = runBlocking {
        val dir = temp.newFolder()
        val store = CharacterAnalysisStore(File(dir, "analysis.json"))
        val storyLooks = StoryLookStore(File(dir, "story-look.json"))
        val accepted = mutableListOf<CharacterSuggestion>()
        val gateway = object : CharacterProfileGateway {
            override suspend fun profiles(bookId: Long) = emptyList<com.mozhi.reader.ai.characteranalysis.CharacterProfile>()
            override suspend fun chapter(bookId: Long, chapterIndex: Int) = AnalysisChapter(chapterIndex, "Ch1", "text")
            override suspend fun accept(bookId: Long, suggestion: CharacterSuggestion) { accepted += suggestion }
        }
        val analyzer = CharacterAnalyzer { _, _ ->
            CharacterAnalysisResult(
                suggestions = listOf(
                    RawCharacterSuggestion(
                        characterKey = "hero",
                        name = "林晚",
                        field = SuggestionFields.APPEARANCE,
                        oldValue = "",
                        newValue = "银发白裙",
                        appearanceTags = "silver hair, white dress"
                    )
                )
            )
        }
        val coordinator = CharacterAutoAnalysisCoordinator(store, analyzer, gateway, minRunIntervalMs = 0L)
        coordinator.onProgress(7L, completedChapters = 1, networkAllowed = true)
        val pendingId = coordinator.document().pendingFor(7L).single().id
        coordinator.review(7L, pendingId, accept = true, networkAllowed = true)

        val appearanceTagsMap = coordinator.document().appearanceTagsFor(7L)
        assertEquals("silver hair, white dress", appearanceTagsMap["hero"])
        storyLooks.savePatch(7L, StoryLookPatch("hero", add = listOf(StoryLookTag("wet hair", "湿发", StoryLookKind.LOOK))))

        val entity = NovelWorkbenchCharacterEntity(
            bookId = 7L,
            characterKey = "hero",
            name = "林晚",
            aliases = "阿晚，小晚",
            appearance = "银发白裙",
            confirmed = true,
            appearanceLocked = true,
            updatedAt = 1L
        )
        val built = buildHostCharacters(
            bookId = 7L,
            chapterIndex = 0,
            entities = listOf(entity),
            looks = listOf(LookSpec("l1", "hero", "林晚", natural = "银发白裙", tags = "")),
            scope = ReadingScope.WholeBook,
            includeSoftCharacters = true,
            storyLooks = storyLooks,
            appearanceTagsByCharacter = appearanceTagsMap
        )
        assertEquals(listOf("阿晚", "小晚"), built.single().aliases)
        val look = built.single().appearances.single()
        assertTrue(look.natural.contains("银发白裙"))
        assertEquals("silver hair, white dress, wet hair", look.tags)
    }

    @Test
    fun inlineRecipePreservesCharacterSlotsAndControllerSurfacesFailureDetail() = runTest {
        val original = ImageRecipe(
            promptOverride = "rainy night",
            frozenCharacterPrompts = listOf("silver hair"),
            characterCenters = listOf(listOf(SlotCenter(0.3f, 0.5f))),
            characterNegativePrompts = listOf("hat")
        )
        val art = IllustrationEntity(
            id = 11L, bookId = 3L, imagePath = "a.png", prompt = "rainy night",
            recipeJson = original.encode(), createdAt = 1L
        )
        val rebuilt = ReaderInlineArtPrompts.inlineRecipeFor(art, "moonlit night", "blurry")
        assertEquals(listOf("silver hair"), rebuilt.frozenCharacterPrompts)
        assertEquals(listOf(listOf(SlotCenter(0.3f, 0.5f))), rebuilt.characterCenters)
        assertEquals(listOf("hat"), rebuilt.characterNegativePrompts)

        val context = mockk<Context>(relaxed = true)
        val media = mockk<AiMediaGenerationService>()
        val illustrations = mockk<IllustrationRepository>(relaxed = true)
        val settingsStore = mockk<ImageApiSettingsStore>()
        val composer = mockk<ImagePromptComposer>()
        coEvery { settingsStore.current() } returns ImageApiSettings()
        coEvery {
            media.generateIllustration(any(), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } throws IllegalStateException("HTTP 429 rate limited")

        val dispatcher = StandardTestDispatcher(testScheduler)
        val controller = ReaderInlineArtController(context, media, illustrations, settingsStore, composer, CoroutineScope(dispatcher))
        val emitted = mutableListOf<UiText>()
        val collector = backgroundScope.launch(kotlinx.coroutines.test.UnconfinedTestDispatcher(testScheduler)) {
            controller.messages.collect { emitted += it }
        }
        controller.redrawInPlace(3L, art)
        advanceUntilIdle()
        collector.cancel()
        coVerify(exactly = 1) {
            media.generateIllustration(any(), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        }
        val msg = emitted.single() as UiText.Resource
        assertEquals(R.string.reader_art_inline_failed_detail, msg.id)
        assertEquals(listOf("HTTP 429 rate limited"), msg.args)
    }

    @Test
    fun directorLlmPolisherMergesActiveBookStylePreset() = runBlocking {
        val dir = temp.newFolder()
        val styleStore = StylePresetStore(File(dir, "styles.json"))
        val presetStyle = styleStore.savePreset(
            StylePreset(id = "s1", name = "水墨", artistTags = "3::artist:ink::", styleTags = "ink wash", negativeTags = "neon")
        )
        assertTrue(styleStore.setBookStyle(7L, presetStyle.id))

        val clients = mockk<AiClientFactory>()
        val chat = mockk<ChatApiClient>()
        every { chat.chatStream(any(), any(), any()) } returns flowOf(ChatDelta.Text("1girl, bamboo forest"))
        val provider = AiProviderEntity(1L, "p", "https://example.test", "k", AiProviderType.CHAT, createdAt = 0L)
        coEvery { clients.forRole(ModelRole.IMAGE_PROMPT) } returns
            ResolvedChatClient(chat, ChatOptions.Default, provider, "model")
        val imgClient = mockk<ImageGenerationClient>()
        every { imgClient.capabilities } returns ImageCapabilities(tags = true, modelFamily = ModelFamily.NOVELAI_V4)
        coEvery { clients.imageGeneration("scheme") } returns ResolvedImageGeneration(imgClient, "NovelAI", presetId = "scheme")

        val polisher = DirectorLlmPolisher(clients, styleStore)
        val result = polisher.polish(
            GenerateConfirmPolishRequest(
                shotId = "shot-1",
                preset = DirectorPresetSnapshot(
                    id = "d", name = "Tag", targetModelType = DirectorModelType.TAG,
                    systemPrompt = "plan scene", qualityPrefix = "best quality", negativePrompt = "lowres"
                ),
                constant = emptyList(),
                triggered = emptyList(),
                schemeId = "scheme",
                bookId = 7L
            )
        )
        assertTrue(result.positive.contains("3::artist:ink::"))
        assertTrue(result.positive.contains("ink wash"))
        assertTrue(result.negative.contains("neon"))
    }

    @Test
    fun imageConsistencyWiresVibeTransfersWhenNoCharacterReferenceConflicts() = runBlocking {
        val dir = temp.newFolder()
        val vibeFile = File(dir, "nai-vision/vibe-transfer-v1.json")
        val imgFile = File(dir, "sample.png").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        VibeTransferStore(vibeFile).saveForBook(
            9L,
            listOf(VibeReferenceItem(assetId = "v1", imagePath = imgFile.absolutePath, informationExtracted = 0.8f, referenceStrength = 0.5f))
        )

        val context = mockk<Context>(relaxed = true)
        every { context.filesDir } returns dir
        val settingsRepo = mockk<ReaderSettingsRepository>()
        every { settingsRepo.settings } returns flowOf(ReaderSettings())
        val db = mockk<MoReadDatabase>(relaxed = true)
        val repo = ImageConsistencyRepository(
            database = db,
            library = mockk(relaxed = true),
            characters = mockk(relaxed = true),
            settings = settingsRepo,
            clients = mockk(relaxed = true),
            imageApiSettings = mockk(relaxed = true),
            promptComposer = mockk(relaxed = true),
            context = context
        )
        val client = mockk<ImageGenerationClient>()
        every { client.capabilities } returns ImageCapabilities(tags = true, vibe = true, perCharacterPrompt = true)

        val withVibe = repo.request(ImageRecipe(promptOverride = "1girl, snow", exactRequest = true), client, bookId = 9L)
        assertEquals(1, withVibe.vibeTransfers.size)
        assertEquals(0.8f, withVibe.vibeTransfers.single().informationExtracted, 0.001f)
        assertEquals(0.5f, withVibe.vibeTransfers.single().referenceStrength, 0.001f)

        val conflict = loadBookVibeTransferInputs(
            context = context,
            bookId = 9L,
            recipe = ImageRecipe(
                promptOverride = "1girl, snow",
                exactRequest = true,
                references = listOf(ReferenceSpec("char", ReferenceKind.CHARACTER, "k"))
            ),
            capabilities = ImageCapabilities(tags = true, vibe = true, perCharacterPrompt = true),
            assetPathsById = emptyMap(),
            allowVibeTransfers = true
        )
        assertTrue(conflict.isEmpty())

        val img2imgSkipped = loadBookVibeTransferInputs(
            context = context,
            bookId = 9L,
            recipe = ImageRecipe(promptOverride = "1girl, snow", exactRequest = true),
            capabilities = ImageCapabilities(tags = true, vibe = true),
            assetPathsById = emptyMap(),
            allowVibeTransfers = false
        )
        assertTrue(img2imgSkipped.isEmpty())
    }

    @Test
    fun triggerStoryLookAutoUpdateAsyncRespectsDueCheck() = runTest {
        val dir = temp.newFolder()
        val updater = StoryLookAutoUpdater(
            StoryLookStore(File(dir, "look.json")),
            StoryLookCursorStore(File(dir, "cursor.json")),
            BackgroundLlmGate()
        ) { _, _ -> """{"characters":[]}""" }
        val runtime = mockk<NovelAiIllustrationRuntime>(relaxed = true)
        every { runtime.storyLookUpdater } returns updater

        triggerStoryLookAutoUpdateAsync(runtime, this, bookId = 7L, chapterIndex = 0)
        advanceUntilIdle()
        coVerify(exactly = 0) { runtime.updateStoryLooks(any(), any(), any()) }

        updater.setAutoEnabled(7L, true)
        triggerStoryLookAutoUpdateAsync(runtime, this, bookId = 7L, chapterIndex = 0)
        advanceUntilIdle()
        coVerify(exactly = 1) { runtime.updateStoryLooks(7L, 0, force = false) }
    }
}
