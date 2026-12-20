package com.mozhi.reader.core.illustrationv2.host

import android.content.Context
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.ChatApiClient
import com.mozhi.reader.ai.client.ChatDelta
import com.mozhi.reader.ai.client.ChatOptions
import com.mozhi.reader.ai.client.ImageGenerationClient
import com.mozhi.reader.ai.client.ResolvedChatClient
import com.mozhi.reader.ai.client.ResolvedImageGeneration
import com.mozhi.reader.ai.director.PromptLayer
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreScope
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ai.illustrationv2.sessionFingerprint
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.ai.stpreset.StPresetEntry
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.illustration.vision.StoryLookKind
import com.mozhi.reader.core.illustration.vision.StoryLookPatch
import com.mozhi.reader.core.illustration.vision.StoryLookTag
import com.mozhi.reader.core.illustration.vision.VisionMemoryEntry
import com.mozhi.reader.core.illustration.vision.WeightedTag
import com.mozhi.reader.core.illustration.vision.composeStylePrompt
import com.mozhi.reader.core.illustration.vision.effectivePixelSize
import com.mozhi.reader.core.database.entity.AiProviderEntity
import com.mozhi.reader.core.database.entity.AiProviderType
import com.mozhi.reader.core.database.entity.BookEntity
import com.mozhi.reader.core.database.entity.BookSourceType
import com.mozhi.reader.core.database.entity.ChapterEntity
import com.mozhi.reader.core.database.entity.ModelRole
import com.mozhi.reader.core.database.entity.NovelWorkbenchCharacterEntity
import com.mozhi.reader.core.library.ImageConsistencyRepository
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.media.ImageApiPreset
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.ImageProviderProfile
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NovelAiIllustrationRuntimeTest {
    @get:Rule val temporary = TemporaryFolder()
    private val library = mockk<LibraryRepository>()
    private val consistency = mockk<ImageConsistencyRepository>()
    private val database = mockk<MoReadDatabase>(relaxed = true)
    private val apiSettings = mockk<ImageApiSettingsStore>()
    private val clients = mockk<AiClientFactory>()
    private lateinit var runtime: NovelAiIllustrationRuntime
    private var body = "雨停了。" + "这是已经阅读的正文。".repeat(12)
    private var deletedBook: Long? = null

    @Before fun setup() {
        val context = mockk<Context>()
        every { context.applicationContext } returns context
        every { context.filesDir } returns temporary.newFolder()
        coEvery { library.getBook(any()) } answers {
            val id = firstArg<Long>()
            if (deletedBook == id) null else BookEntity(id, "书名", "作者", null, "", BookSourceType.TXT,
                1, 1, maxReachedChapterIndex = 0, maxReachedCharOffset = body.length)
        }
        coEvery { library.getChapter(any(), 0) } answers { ChapterEntity(bookId = firstArg(), chapterIndex = 0,
            title = "第一章", href = "", charCount = body.length) }
        coEvery { library.readChapterTextStrict(any(), any()) } answers { body }
        coEvery { consistency.looks(any()) } returns emptyList()
        coEvery { consistency.style(any()) } returns StyleSpec()
        coEvery { consistency.referenceVersions(any()) } returns emptyMap()
        coEvery { database.novelWorkbenchDao().characters(any()) } returns emptyList()
        every { database.studioLibraryDao().observeMaterials(any()) } returns flowOf(emptyList())
        every { apiSettings.presets } returns flowOf(listOf(ImageApiPreset("scheme", "NovelAI", ImageApiProvider.NOVELAI,
            ImageProviderProfile(model = "nai-diffusion-4-5-full", size = "832x1216"))))
        val imageClient = mockk<ImageGenerationClient>()
        every { imageClient.capabilities } returns ImageCapabilities(tags = true, maxReferences = 4, seed = true)
        coEvery { clients.imageGeneration("scheme") } returns ResolvedImageGeneration(imageClient, "NovelAI", presetId = "scheme",
            settings = ImageApiSettings(provider = ImageApiProvider.NOVELAI, model = "nai-diffusion-4-5-full"))
        runtime = NovelAiIllustrationRuntime(context, library, consistency, database, apiSettings, clients,
            mockk<AiMediaGenerationService>(), mockk<IllustrationRepository>())
        runtime.lore.upsert(LoreEntry(id = "global-sky", title = "天空", scope = LoreScope.GLOBAL,
            isConstant = true, content = "red sky"))
    }

    private suspend fun create(bookId: Long = 7) = runtime.snapshot(bookId, 0,
        listOf(SelectedPassage("selected", 0, 0, 3, "雨停了")), emptyList(), "scheme", "只画此刻").let {
        runtime.create(it, listOf(listOf("selected")), emptyList())
    }

    @Test fun currentInputRebuildsSourceBodyRatherThanReusingSavedHash() = runBlocking {
        val session = create()
        assertEquals(sessionFingerprint(session.input), sessionFingerprint(runtime.currentInput(session)))
        body = body.dropLast(1) + "！"
        val live = runtime.currentInput(session)
        assertNotEquals(session.input.bodyHash, live.bodyHash)
        assertNotEquals(sessionFingerprint(session.input), sessionFingerprint(live))
        assertEquals(session.input.passages, live.passages)
    }

    @Test fun recoveryIsolatesDeletedBookAndNeverResendsOtherSession() = runBlocking {
        val broken = create(7)
        val healthy = create(8)
        deletedBook = 7
        runtime.service.recover()
        assertTrue(runtime.sessionNotices.value.containsKey(broken.id))
        assertFalse(runtime.sessionNotices.value.containsKey(healthy.id))
        assertEquals(sessionFingerprint(healthy.input), sessionFingerprint(runtime.currentInput(healthy)))
        assertTrue(runtime.sessions.store.load().sessions.all { it.shots.all { shot -> shot.versions.isEmpty() } })
    }

    @Test fun loreEditsInvalidateSavedReviewAndOtherBookEntriesStayOutOfSession() = runBlocking {
        val session = create()
        runtime.lore.upsert(LoreEntry(id = "other-book", title = "别书设定", scope = LoreScope.BOOK,
            bookId = 8, isConstant = true, content = "blue moon"))
        val afterOtherBookEdit = runtime.currentInput(session)
        assertNotEquals(sessionFingerprint(session.input), sessionFingerprint(afterOtherBookEdit))
        assertTrue(afterOtherBookEdit.lore.entries.none { it.id == "other-book" })
        assertEquals(session.input.lore.entries, afterOtherBookEdit.lore.entries)

        runtime.lore.setEnabled("global-sky", false)
        assertNotEquals(sessionFingerprint(afterOtherBookEdit), sessionFingerprint(runtime.currentInput(session)))
        val live = runtime.currentInput(session)
        assertTrue(live.lore.entries.none { it.id == "global-sky" || it.id == "other-book" })
    }

    @Test fun stMultiDirectorChapterRoutesToDedicatedModelRole() = runBlocking {
        val provider = AiProviderEntity(1, "p", "https://example.test/v1", "k", AiProviderType.CHAT, createdAt = 0)
        val chat = mockk<ChatApiClient>()
        coEvery { clients.forRole(ModelRole.ST_MULTI_DIRECTOR) } returns
            ResolvedChatClient(chat, ChatOptions.Default, provider, "director-model")
        runtime.importStDirectorPreset(StPresetDocument(
            id = "st-route", name = "ST 路由",
            entries = listOf(StPresetEntry("u", "正文", "user", true, "{{正文}}", 0))
        ))
        every { chat.chatStream(any(), any(), any()) } returns flowOf(
            ChatDelta.Text(
                "<images><image><regex>雨停了</regex><title_styled>雨停</title_styled>" +
                    "<prompts><scene_composition>雨后的街道</scene_composition></prompts></image></images>"
            )
        )

        val session = runtime.startStDirectorChapter(7, 0, emptyList(), "scheme")

        assertEquals("st-route", session.input.stDirector?.presetId)
        coVerify(exactly = 1) { clients.forRole(ModelRole.ST_MULTI_DIRECTOR) }
        coVerify(exactly = 0) { clients.forRole(ModelRole.IMAGE_PROMPT) }
    }

    @Test fun excerptScenePickingKeepsLightweightImagePromptRole() = runBlocking {
        val provider = AiProviderEntity(1, "p", "https://example.test/v1", "k", AiProviderType.CHAT, createdAt = 0)
        val chat = mockk<ChatApiClient>()
        coEvery { clients.forRole(ModelRole.IMAGE_PROMPT) } returns
            ResolvedChatClient(chat, ChatOptions.Default, provider, "prompt-model")
        every { chat.chatStream(any(), any(), any()) } returns flowOf(ChatDelta.Text("""{"paragraphs":[1]}"""))

        val passages = runtime.pickChapter(7, 0, 1)

        assertTrue(passages.isNotEmpty())
        coVerify(exactly = 1) { clients.forRole(ModelRole.IMAGE_PROMPT) }
        coVerify(exactly = 0) { clients.forRole(ModelRole.ST_MULTI_DIRECTOR) }
    }

    @Test fun noActiveStylePresetKeepsPromptLayersAndInputUnchanged() = runBlocking {
        val passages = listOf(SelectedPassage("selected", 0, 0, 3, "雨停了"))
        val input = runtime.snapshot(7, 0, passages, emptyList(), "scheme", "只画此刻")

        assertTrue(input.lore.entries.none { it.id.startsWith("style-preset-") })
        assertFalse(input.lore.fingerprint.contains("+style-"))
        val preview = runtime.previewPromptLayers(7, 0)
        val styleLayer = preview.layers.first { it.layer == PromptLayer.STYLE_PRESET }
        assertFalse(styleLayer.content.contains("画风预设："))
        assertFalse(styleLayer.content.contains("画风正向："))
    }

    @Test fun activeStylePresetInjectsStyleLayerLoreEntryAndFingerprint() = runBlocking {
        val passages = listOf(SelectedPassage("selected", 0, 0, 3, "雨停了"))
        val before = runtime.snapshot(7, 0, passages, emptyList(), "scheme", "只画此刻")
        val beforePreview = runtime.previewPromptLayers(7, 0)

        assertTrue(runtime.stylePresets.setGlobalStyle("builtin-cyber-neon"))
        val preset = runtime.stylePresets.activeStyleForBook(7)!!
        val after = runtime.snapshot(7, 0, passages, emptyList(), "scheme", "只画此刻")
        val afterPreview = runtime.previewPromptLayers(7, 0)

        assertNotEquals(sessionFingerprint(before), sessionFingerprint(after))
        assertEquals(before.lore.fingerprint + "+style-${preset.id}-${preset.updatedAt}", after.lore.fingerprint)
        assertTrue(before.lore.entries.none { it.id.startsWith("style-preset-") })
        val entry = after.lore.entries.firstOrNull { it.id == "style-preset-${preset.id}" }
        assertNotNull(entry)
        val styleEntry = entry!!
        assertTrue(styleEntry.isConstant)
        assertTrue(styleEntry.content.contains(composeStylePrompt(preset)))
        assertTrue(styleEntry.content.contains(preset.negativeTags))
        assertEquals(preset.updatedAt, styleEntry.updatedAt)

        val styleLayer = afterPreview.layers.first { it.layer == PromptLayer.STYLE_PRESET }
        assertTrue(styleLayer.content.contains("画风预设：${preset.name}"))
        assertTrue(styleLayer.content.contains(composeStylePrompt(preset)))
        assertTrue(styleLayer.content.contains(preset.negativeTags))
        assertEquals("1024x1024", preset.effectivePixelSize())
        assertTrue(styleEntry.content.contains("推荐尺寸：1024x1024"))
        assertTrue(styleLayer.content.contains("推荐尺寸：1024x1024"))
        val bookLoreLayer = afterPreview.layers.first { it.layer == PromptLayer.BOOK_LORE }
        assertFalse(bookLoreLayer.content.contains("画风预设："))
        assertEquals(beforePreview.layers.first { it.layer == PromptLayer.BOOK_LORE }.content, bookLoreLayer.content)
    }

    @Test fun perBookOverrideAndPresetEditsChangeFingerprint() = runBlocking {
        val passages = listOf(SelectedPassage("selected", 0, 0, 3, "雨停了"))
        assertTrue(runtime.stylePresets.setGlobalStyle("builtin-ink-xianxia"))
        val custom = runtime.stylePresets.savePreset(
            StylePreset(
                id = "custom-neon-test",
                name = "Custom Neon",
                artistTags = "neon artist",
                styleTags = "cyan glow",
                negativeTags = "text"
            )
        )
        assertTrue(runtime.stylePresets.setBookStyle(7L, custom.id))

        assertEquals(custom.id, runtime.stylePresets.activeStyleForBook(7L)?.id)
        assertEquals("builtin-ink-xianxia", runtime.stylePresets.activeStyleForBook(8L)?.id)

        val before = runtime.snapshot(7, 0, passages, emptyList(), "scheme", "只画此刻")
        val otherBook = runtime.snapshot(8, 0, passages, emptyList(), "scheme", "只画此刻")
        assertTrue(before.lore.entries.any { it.id == "style-preset-${custom.id}" && it.content.contains("cyan glow") })
        assertTrue(otherBook.lore.entries.any { it.id == "style-preset-builtin-ink-xianxia" })

        val edited = runtime.stylePresets.savePreset(custom.copy(styleTags = "magenta glow"))
        assertTrue(edited.updatedAt > custom.updatedAt)
        val after = runtime.snapshot(7, 0, passages, emptyList(), "scheme", "只画此刻")
        assertNotEquals(sessionFingerprint(before), sessionFingerprint(after))
        assertTrue(after.lore.fingerprint.contains("+style-${custom.id}-${edited.updatedAt}"))
        val entry = after.lore.entries.first { it.id == "style-preset-${custom.id}" }
        assertTrue(entry.content.contains("magenta glow"))
        assertFalse(entry.content.contains("cyan glow"))

        assertTrue(runtime.stylePresets.clearBookStyle(7L))
        assertEquals("builtin-ink-xianxia", runtime.stylePresets.activeStyleForBook(7L)?.id)
    }

    @Test fun savedSchemesExposeEveryProviderAndEmptyPresetsShowStoreHint() = runBlocking {
        every { apiSettings.presets } returns flowOf(listOf(
            ImageApiPreset("nai", "NovelAI", ImageApiProvider.NOVELAI,
                ImageProviderProfile(model = "nai-diffusion-4-5-full", size = "832x1216")),
            ImageApiPreset("openai-images", "OpenAI Images", ImageApiProvider.OPENAI_IMAGES,
                ImageProviderProfile(model = "gpt-image-1", size = "1024x1024")),
            ImageApiPreset("openai-chat", "Chat 中转", ImageApiProvider.OPENAI_CHAT,
                ImageProviderProfile(model = "gpt-image-1", size = "1024x1024")),
            ImageApiPreset("gemini", "Gemini", ImageApiProvider.GEMINI,
                ImageProviderProfile(model = "gemini-3-pro-image-preview", aspectRatio = "16:9", resolution = "2K")),
            ImageApiPreset("grok", "Grok", ImageApiProvider.GROK,
                ImageProviderProfile(model = "grok-2-image", aspectRatio = "16:9", resolution = "2k")),
            ImageApiPreset("sd", "SD WebUI", ImageApiProvider.SD_WEBUI,
                ImageProviderProfile(model = "sd_xl_base_1.0", size = "1024x1024")),
            ImageApiPreset("comfy", "ComfyUI", ImageApiProvider.COMFYUI,
                ImageProviderProfile(workflow = "{}"))
        ))
        val all = runtime.context(7, 0)
        assertEquals(setOf("nai", "openai-images", "openai-chat", "gemini", "grok", "sd", "comfy"),
            all.schemes.map { it.id }.toSet())

        every { apiSettings.presets } returns flowOf(emptyList())
        val empty = runtime.context(7, 0)
        assertTrue(empty.schemes.isEmpty())
        assertTrue(empty.notices.contains("请先在设置中保存一个生图方案。"))
    }

    @Test fun softCharactersExposeExtractedAppearanceWithStoryLookPatchWhenRequested() = runBlocking {
        coEvery { database.novelWorkbenchDao().characters(7L) } returns listOf(
            NovelWorkbenchCharacterEntity(
                bookId = 7L, characterKey = "lin", name = "林晚",
                appearance = "black hair, green eyes", sinceChapter = 0,
                confirmed = true, appearanceLocked = false, updatedAt = 1L
            )
        )
        runtime.storyLooks.savePatch(
            7L,
            StoryLookPatch(
                characterKey = "lin",
                add = listOf(StoryLookTag(en = "silver_hair", kind = StoryLookKind.LOOK)),
                drop = listOf("black_hair"),
                updatedChapter = 2
            )
        )

        assertTrue(runtime.context(7, 0).characters.isEmpty())
        val soft = runtime.context(7, 0, includeSoftCharacters = true).characters.single()
        assertEquals("lin", soft.key)
        assertFalse(soft.appearanceLocked)
        assertEquals("green eyes, silver_hair", soft.appearances.single().natural)

        val input = runtime.snapshot(7, 0, listOf(SelectedPassage("selected", 0, 0, 3, "雨停了")),
            listOf(HostCharacterSelection("lin", soft.appearances.single().id)), "scheme", "只画此刻")
        assertEquals("green eyes, silver_hair", input.recipe.cast.single().natural)
    }

    @Test fun activeStylePresetBoundSamplingOverridesRecipeGenerationOnly() = runBlocking {
        val passages = listOf(SelectedPassage("selected", 0, 0, 3, "雨停了"))
        assertNull(runtime.snapshot(7, 0, passages, emptyList(), "scheme", "只画此刻").recipe.generation)

        val custom = runtime.stylePresets.savePreset(
            StylePreset(
                id = "custom-bound-sampling",
                name = "Bound Sampling",
                styleTags = "ink wash",
                boundModel = "nai-diffusion-4-5-full",
                boundSteps = 30,
                boundScale = 6.5f,
                boundSampler = "k_euler_ancestral"
            )
        )
        assertTrue(runtime.stylePresets.setBookStyle(7L, custom.id))

        val input = runtime.snapshot(7, 0, passages, emptyList(), "scheme", "只画此刻")
        val generation = input.recipe.generation
        assertNotNull(generation)
        assertEquals(ImageApiSettingsStore.FREE_TIER_MAX_STEPS, generation!!.steps)
        assertEquals(6.5f, generation.scale!!, 0.001f)
        assertEquals("k_euler_ancestral", generation.sampler)
        assertEquals("scheme", input.schemeId)
    }

    @Test fun stDirectorChapterSavesReplyLedgerForNextChapter() = runBlocking {
        val provider = AiProviderEntity(1, "p", "https://example.test/v1", "k", AiProviderType.CHAT, createdAt = 0)
        val chat = mockk<ChatApiClient>()
        coEvery { clients.forRole(ModelRole.ST_MULTI_DIRECTOR) } returns
            ResolvedChatClient(chat, ChatOptions.Default, provider, "director-model")
        every { chat.chatStream(any(), any(), any()) } returns flowOf(
            ChatDelta.Text(
                "<images><image><regex>雨停了</regex><title_styled>雨停</title_styled>" +
                    "<prompts><scene_composition>雨后的街道</scene_composition></prompts></image></images>" +
                    "<ledger>\n- 林晚：黑色外套，左臂受伤\n</ledger>"
            )
        )
        runtime.importStDirectorPreset(StPresetDocument(
            id = "st-ledger", name = "ST 账本",
            entries = listOf(StPresetEntry("u", "正文", "user", true, "{{正文}}", 0))
        ))

        runtime.startStDirectorChapter(7, 0, emptyList(), "scheme")

        assertEquals("- 林晚：黑色外套，左臂受伤", runtime.chapterLedgers.ledger(7, 0))
        assertEquals("- 林晚：黑色外套，左臂受伤" to "", runtime.chapterLedgers.previousLedgers(7, 1))
    }

    @Test fun nonNovelAiSnapshotKeepsStylePresetButDropsMemoryVariablesAndWeights() = runBlocking {
        every { apiSettings.presets } returns flowOf(listOf(
            ImageApiPreset("gemini-scheme", "Gemini", ImageApiProvider.GEMINI,
                ImageProviderProfile(model = "gemini-3-pro-image-preview", aspectRatio = "16:9", resolution = "2K"))
        ))
        val imageClient = mockk<ImageGenerationClient>()
        every { imageClient.capabilities } returns ImageCapabilities(maxReferences = 3, seed = true,
            multilingual = true, imageToImage = true)
        coEvery { clients.imageGeneration("gemini-scheme") } returns ResolvedImageGeneration(imageClient, "Gemini",
            presetId = "gemini-scheme", settings = ImageApiSettings(provider = ImageApiProvider.GEMINI,
                model = "gemini-3-pro-image-preview", aspectRatio = "16:9", resolution = "2K"))
        runtime.visionMemory.upsert(VisionMemoryEntry(bookId = 7, name = "雨停了", traits = listOf("记忆特征")))
        runtime.promptVariables.saveForBook(7, mapOf("sky" to "green sky"))
        runtime.promptWeights.saveForBook(7, listOf(WeightedTag("cyan glow", 1.4f)))
        runtime.lore.upsert(LoreEntry(id = "global-vars", title = "变量天空", scope = LoreScope.GLOBAL,
            isConstant = true, content = "red sky {{sky}}"))
        assertTrue(runtime.stylePresets.setGlobalStyle("builtin-cyber-neon"))

        val input = runtime.snapshot(7, 0, listOf(SelectedPassage("selected", 0, 0, 3, "雨停了")),
            emptyList(), "gemini-scheme", "只画此刻")

        assertEquals("gemini-scheme", input.schemeId)
        assertTrue(input.lore.entries.any { it.id.startsWith("style-preset-") })
        assertEquals("red sky {{sky}}", input.lore.entries.first { it.id == "global-vars" }.content)
        assertTrue(input.lore.entries.none { it.id.startsWith("vision-") || it.content.contains("记忆特征") })
        assertFalse(input.recipe.style.tags.contains("cyan glow"))
        assertFalse(input.recipe.style.natural.contains("cyan glow"))
        assertNull(input.recipe.size)
        assertEquals("1:1", input.recipe.generation?.aspectRatio)
        assertEquals("2K", input.recipe.generation?.resolution)
    }

    @Test fun activeStylePresetPixelSizeFillsRecipeSizeWithoutChangingScheme() = runBlocking {
        val passages = listOf(SelectedPassage("selected", 0, 0, 3, "雨停了"))
        assertTrue(runtime.stylePresets.setGlobalStyle("builtin-cyber-neon"))

        val cyber = runtime.snapshot(7, 0, passages, emptyList(), "scheme", "只画此刻")
        assertEquals("1024x1024", cyber.recipe.size)
        assertEquals("scheme", cyber.schemeId)
        assertNull(cyber.recipe.generation)

        val landscape = runtime.stylePresets.savePreset(
            StylePreset(id = "custom-landscape", name = "Landscape", artistTags = "film", boundSize = "1536x1024")
        )
        assertTrue(runtime.stylePresets.setBookStyle(7L, landscape.id))
        val clamped = runtime.snapshot(7, 0, passages, emptyList(), "scheme", "只画此刻")
        assertEquals("1216x832", clamped.recipe.size)
        assertEquals("scheme", clamped.schemeId)
    }

    @Test fun builtinMultiShotChapterStreamsPlanCompilesPromptsAndCreatesAnchoredSession() = runBlocking {
        val provider = AiProviderEntity(1, "p", "https://example.test/v1", "k", AiProviderType.CHAT, createdAt = 0)
        val chat = mockk<ChatApiClient>()
        coEvery { clients.forRole(ModelRole.IMAGE_PROMPT) } returns
            ResolvedChatClient(chat, ChatOptions.Default, provider, "prompt-model")
        val raw = """<think>内部推理不出镜</think>{"images":[""" +
            """{"source":"雨停了","title":"雨停","rating":"sfw","size":"832x1216","scene":"rainy street, 832x1216",""" +
            """"composition":{"shot":"wide shot"},"characters":[{"name":"女主（主角）","gender":"girl","registered":false,""" +
            """"appearance":"long black hair","outfit":"white dress","position":{"x":0.2,"y":0.5}}]},""" +
            """{"source":"这是已经阅读的正文","title":"阅读","rating":"sfw","size":"1216x832","scene":"reading room","characters":[]}]}"""
        every { chat.chatStream(any(), any(), any()) } returns flowOf(
            ChatDelta.Text(raw.substring(0, raw.length / 2)),
            ChatDelta.Text(raw.substring(raw.length / 2))
        )

        val session = runtime.startBuiltinMultiShotChapter(7, 0, emptyList(), "scheme", imageLimit = 2)

        assertNotNull(session)
        session!!
        assertEquals("builtin-multi-shot", session.input.stDirector?.presetId)
        assertEquals(2, session.shots.size)
        val firstImage = session.input.stDirector!!.images[0]
        assertEquals("sfw, 1girl, rainy street, wide shot", firstImage.sceneComposition)
        assertEquals("832x1216", firstImage.size)
        assertEquals("long black hair, white dress, on left", firstImage.characters.single().prompt)
        assertEquals("0.1,0.5", firstImage.characters.single().centers)
        assertEquals("st-img-0", session.shots[0].passageIds.single())
        assertEquals("st-img-1", session.shots[1].passageIds.single())
        val firstPassage = session.input.passages.first { it.id == "st-img-0" }
        assertEquals(0, firstPassage.startOffset)
        assertEquals("雨停了。", firstPassage.text)
        assertEquals(body.substring(firstPassage.startOffset, firstPassage.endOffset), firstPassage.text)
        assertEquals("1216x832", session.input.stDirector!!.images[1].size)
        assertEquals("sfw, no humans, reading room", session.input.stDirector!!.images[1].sceneComposition)
        assertTrue(session.shots.all { it.status == com.mozhi.reader.ai.illustrationv2.ShotStatus.UNANALYZED })
        coVerify(exactly = 0) { chat.chat(any(), any()) }
    }
}
