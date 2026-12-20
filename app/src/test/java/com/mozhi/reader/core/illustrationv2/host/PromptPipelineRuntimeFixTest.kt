package com.mozhi.reader.core.illustrationv2.host

import android.content.Context
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.ChatApiClient
import com.mozhi.reader.ai.client.ChatDelta
import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatOptions
import com.mozhi.reader.ai.client.ChatRole
import com.mozhi.reader.ai.client.ImageGenerationClient
import com.mozhi.reader.ai.client.ResolvedChatClient
import com.mozhi.reader.ai.client.ResolvedImageGeneration
import com.mozhi.reader.ai.director.DirectorModelType
import com.mozhi.reader.ai.director.DirectorPresets
import com.mozhi.reader.ai.director.DirectorPromptBuilder
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreScope
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ModelFamily
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.ai.stpreset.StPresetFrozenPrompt
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.AiProviderEntity
import com.mozhi.reader.core.database.entity.AiProviderType
import com.mozhi.reader.core.database.entity.BookEntity
import com.mozhi.reader.core.database.entity.BookSourceType
import com.mozhi.reader.core.database.entity.ChapterEntity
import com.mozhi.reader.core.database.entity.ModelRole
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.illustration.vision.StylePresetStore
import com.mozhi.reader.core.library.ImageConsistencyRepository
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.media.ImageApiPreset
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.ImageProviderProfile
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Runtime-level regressions for v1.37: deterministic style merge (#1) and tag-capability director routing (#2). */
class PromptPipelineRuntimeFixTest {
    @get:Rule val temporary = TemporaryFolder()
    private val library = mockk<LibraryRepository>()
    private val consistency = mockk<ImageConsistencyRepository>()
    private val database = mockk<MoReadDatabase>(relaxed = true)
    private val apiSettings = mockk<ImageApiSettingsStore>()
    private val clients = mockk<AiClientFactory>()
    private lateinit var runtime: NovelAiIllustrationRuntime
    private var activeSchemeId: String? = "scheme"
    private val body = "雨停了。" + "这是已经阅读的正文。".repeat(12)

    @Before fun setup() {
        val context = mockk<Context>()
        every { context.applicationContext } returns context
        every { context.filesDir } returns temporary.newFolder()
        coEvery { library.getBook(any()) } answers {
            val id = firstArg<Long>()
            BookEntity(id, "书名", "作者", null, "", BookSourceType.TXT,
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
        every { apiSettings.presets } returns flowOf(listOf(
            ImageApiPreset("scheme", "NovelAI", ImageApiProvider.NOVELAI,
                ImageProviderProfile(model = "nai-diffusion-4-5-full", size = "832x1216")),
            ImageApiPreset("gemini", "Gemini", ImageApiProvider.GEMINI,
                ImageProviderProfile(model = "gemini-3-pro-image-preview", aspectRatio = "16:9", resolution = "2K"))
        ))
        every { apiSettings.activePresetId } answers { flowOf(activeSchemeId) }
        val novelAi = mockk<ImageGenerationClient>()
        every { novelAi.capabilities } returns ImageCapabilities(tags = true, maxReferences = 4, seed = true)
        coEvery { clients.imageGeneration("scheme") } returns ResolvedImageGeneration(novelAi, "NovelAI",
            presetId = "scheme", settings = ImageApiSettings(provider = ImageApiProvider.NOVELAI,
                model = "nai-diffusion-4-5-full"))
        val gemini = mockk<ImageGenerationClient>()
        every { gemini.capabilities } returns ImageCapabilities(maxReferences = 3, seed = true,
            multilingual = true, imageToImage = true)
        coEvery { clients.imageGeneration("gemini") } returns ResolvedImageGeneration(gemini, "Gemini",
            presetId = "gemini", settings = ImageApiSettings(provider = ImageApiProvider.GEMINI,
                model = "gemini-3-pro-image-preview", aspectRatio = "16:9", resolution = "2K"))
        runtime = NovelAiIllustrationRuntime(context, library, consistency, database, apiSettings, clients,
            mockk<AiMediaGenerationService>(), mockk<IllustrationRepository>())
    }

    // #1: 画风预设的权重画师串与风格负面词本地确定性并入导演快照 → 最终正/负向提示词。
    @Test fun stylePresetArtistWeightsAndNegativesMergeDeterministicallyIntoDirectorSnapshot() = runBlocking {
        val custom = runtime.stylePresets.savePreset(StylePreset(
            id = "custom-weighted-style", name = "权重画风",
            artistTags = "-5::artist_collaboration::, 3::artist:foo::",
            styleTags = "ink wash, masterpiece", negativeTags = "neon, text"
        ))
        assertTrue(runtime.stylePresets.setBookStyle(7L, custom.id))

        val input = runtime.snapshot(7, 0, listOf(SelectedPassage("selected", 0, 0, 3, "雨停了")),
            emptyList(), "scheme", "只画此刻")

        assertTrue(input.director.qualityPrefix.contains("-5::artist_collaboration::"))
        assertTrue(input.director.qualityPrefix.contains("3::artist:foo::"))
        assertTrue(input.director.qualityPrefix.contains("ink wash"))
        assertEquals(1, Regex("(?i)\\bmasterpiece\\b").findAll(input.director.qualityPrefix).count())
        assertTrue(input.director.negativePrompt.contains("neon"))
        assertTrue(input.director.negativePrompt.contains("text"))
        // 兼容：画风说明条目仍保留在 loreSnapshot 中供审计/指纹使用。
        assertNotNull(input.lore.entries.firstOrNull { it.id == StylePresetStore.loreEntryId(custom.id) })

        val positive = DirectorPromptBuilder.composePositive(input.director, "1girl, solo")
        assertTrue(positive.contains("-5::artist_collaboration::, 3::artist:foo::"))
        assertTrue(positive.contains("ink wash"))
        val negative = DirectorPromptBuilder.composeNegative(input.director,
            ImageCapabilities(tags = true, modelFamily = ModelFamily.NOVELAI_V4))
        assertTrue(negative.contains("neon"))
    }

    // #1: 内置单次多镜读取 loreSnapshot 传入 planner，画风由导演快照确定性带上，不丢视觉设定。
    @Test fun builtinMultiShotCarriesStyleLoreAndDeterministicStylePrompt() = runBlocking {
        val custom = runtime.stylePresets.savePreset(StylePreset(
            id = "custom-multishot", name = "多镜画风",
            artistTags = "3::artist:foo::", styleTags = "ink wash", negativeTags = "neon"
        ))
        assertTrue(runtime.stylePresets.setBookStyle(7L, custom.id))
        runtime.lore.upsert(LoreEntry(id = "global-sky", title = "天空", scope = LoreScope.GLOBAL,
            isConstant = true, content = "red sky"))
        runtime.lore.upsert(LoreEntry(id = "trigger-rain", title = "雨夜", scope = LoreScope.BOOK, bookId = 7L,
            keys = listOf("雨停"), content = "wet cobblestone street"))
        val provider = AiProviderEntity(1, "p", "https://example.test/v1", "k", AiProviderType.CHAT, createdAt = 0)
        val chat = mockk<ChatApiClient>()
        coEvery { clients.forRole(ModelRole.IMAGE_PROMPT) } returns
            ResolvedChatClient(chat, ChatOptions.Default, provider, "prompt-model")
        val raw = """{"images":[{"source":"雨停了","title":"雨停","rating":"sfw","size":"832x1216",""" +
            """"scene":"rainy street","characters":[]}]}"""
        val promptSlot = slot<List<ChatMessage>>()
        every { chat.chatStream(capture(promptSlot), any(), any()) } returns flowOf(ChatDelta.Text(raw))

        val session = requireNotNull(runtime.startBuiltinMultiShotChapter(7, 0, emptyList(), "scheme", imageLimit = 1))

        val userPrompt = promptSlot.captured.first { it.role == ChatRole.USER }.content
        assertTrue(userPrompt.contains("red sky"))
        assertTrue(userPrompt.contains("wet cobblestone street"))
        assertFalse(userPrompt.contains("画风："))
        val snapshot = requireNotNull(session.input.stDirector)
        assertEquals(setOf("global-sky", "trigger-rain"), snapshot.loreHits.map { it.id }.toSet())
        assertTrue(snapshot.loreHits.any { it.id == "global-sky" && it.constant })
        assertTrue(snapshot.loreHits.any { it.id == "trigger-rain" && !it.constant && it.matchedKeys.contains("雨停") })

        val caps = ImageCapabilities(tags = true, perCharacterPrompt = true, maxCharacters = 4,
            modelFamily = ModelFamily.NOVELAI_V4)
        val frozen = StPresetFrozenPrompt.freeze(session.input, session.shots.single(), caps)
        assertFalse(frozen.draft)
        assertTrue(frozen.positive.contains("3::artist:foo::"))
        assertTrue(frozen.positive.contains("ink wash"))
        assertTrue(frozen.negative.contains("neon"))
    }

    // #2: 跟随生图模型解析导演：自然语言方案（Gemini）不再错用 Tag 导演；读取失败安全回退 true。
    @Test fun naturalLanguageSchemeResolvesNaturalDirectorInContextAndSnapshot() = runBlocking {
        activeSchemeId = "gemini"
        val naturalName = DirectorPresets.builtIn().first { it.id == DirectorPresets.NATURAL_ID }.name
        val tagName = DirectorPresets.builtIn().first { it.id == DirectorPresets.TAG_ID }.name
        assertEquals(naturalName, runtime.context(7, 0).directorName)

        val passages = listOf(SelectedPassage("selected", 0, 0, 3, "雨停了"))
        val natural = runtime.snapshot(7, 0, passages, emptyList(), "gemini", "只画此刻")
        assertEquals(DirectorModelType.NATURAL_LANGUAGE, natural.director.targetModelType)
        assertEquals(DirectorPresets.NATURAL_ID, natural.director.id)

        val tag = runtime.snapshot(7, 0, passages, emptyList(), "scheme", "只画此刻")
        assertEquals(DirectorModelType.TAG, tag.director.targetModelType)
        assertEquals(DirectorPresets.TAG_ID, tag.director.id)

        every { apiSettings.activePresetId } throws IllegalStateException("settings unavailable")
        assertEquals(tagName, runtime.context(7, 0).directorName)
    }
}