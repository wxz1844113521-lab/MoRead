package com.mozhi.reader.core.media

import androidx.lifecycle.ViewModelStore
import com.mozhi.reader.ai.client.*
import com.mozhi.reader.ai.knowledge.BookCharactersRepository
import com.mozhi.reader.ai.media.*
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.dao.ImageConsistencyDao
import com.mozhi.reader.core.database.dao.StudioKnowledgeDao
import com.mozhi.reader.core.database.dao.StudioLibraryDao
import com.mozhi.reader.core.database.entity.*
import com.mozhi.reader.core.datastore.*
import com.mozhi.reader.core.library.*
import com.mozhi.reader.feature.illustration.ImageStudioViewModel
import com.mozhi.reader.feature.illustration.StudioEntry
import com.mozhi.reader.feature.illustration.StudioPage
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PromptChannelsAndMacroFlowTest {

    @After
    fun teardown() {
        runCatching { Dispatchers.resetMain() }
    }

    @Test
    fun `prompt channels route by active backend and strip character design from scene plan`() {
        val defaults = DefaultPromptChannels.all().mapIndexed { index, it ->
            PromptChannel(
                id = it.id,
                name = it.name,
                kind = it.kind,
                triggerMode = it.triggerMode,
                keywords = it.keywords,
                scanDepth = it.scanDepth,
                position = it.position,
                depth = it.depth,
                role = it.role,
                sortOrder = (index + 1) * 10,
                content = it.content,
                enabled = true
            )
        }
        val builtinStory = BuiltinStudioPresets.pack("story-modes")!!.channels.mapIndexed { index, it ->
            PromptChannel(
                id = it.id,
                name = it.name,
                kind = it.kind,
                triggerMode = it.triggerMode,
                keywords = it.keywords,
                position = it.position,
                sortOrder = (index + 1) * 10,
                content = it.content,
                enabled = true
            )
        }
        val builtinDesign = BuiltinStudioPresets.pack("material-design")!!.channels.mapIndexed { index, it ->
            PromptChannel(
                id = it.id,
                name = it.name,
                kind = it.kind,
                triggerMode = it.triggerMode,
                keywords = it.keywords,
                position = it.position,
                sortOrder = (index + 1) * 10,
                content = it.content,
                enabled = true
            )
        }
        val allChannels = defaults + builtinStory + builtinDesign

        // 1. Clean scene with no enabled materials and natural-language image backend:
        val naturalResult = PromptChannels.render(
            allChannels,
            PromptChannelContext(
                recentText = "月光下的空教室，没有人物。",
                materials = emptyList(),
                purpose = PromptChannelContext.PURPOSE_SCENE,
                preferTags = false,
                preferNovelAi = false
            )
        )
        assertTrue(naturalResult.systemPrefix.contains("用自然语言描述"))
        assertFalse(naturalResult.systemPrefix.contains("全小写英文标签"))
        assertFalse(naturalResult.systemPrefix.contains("artist:"))
        assertFalse(naturalResult.systemPrefix.contains("<image_database>"))
        assertFalse(naturalResult.systemSuffix.contains("<character_design_instruction>"))
        assertFalse(naturalResult.systemSuffix.contains("<drawing_macro_instruction>"))
        assertFalse("builtin-story-standard" in naturalResult.matched)
        assertEquals(
            1,
            Regex("<image_generation_instruction>").findAll(naturalResult.systemPrefix).count()
        )

        // 2. NovelAI backend with one character material that only defines hair/face:
        val alice = MacroMaterial(
            id = "mat-alice",
            kind = MaterialParts.KIND_CHARACTER,
            name = "爱丽丝",
            trigger = "alice_v1",
            parts = mapOf("face" to "blue eyes", "hair" to "blonde hair")
        )
        val novelAiResult = PromptChannels.render(
            allChannels,
            PromptChannelContext(
                recentText = "爱丽丝走进客厅。",
                materials = listOf(alice),
                purpose = PromptChannelContext.PURPOSE_SCENE,
                preferTags = true,
                preferNovelAi = true
            )
        )
        assertTrue(novelAiResult.systemPrefix.contains("NovelAI V4.5"))
        assertFalse(novelAiResult.systemPrefix.contains("用自然语言描述"))
        assertFalse(novelAiResult.systemPrefix.contains("全小写英文标签"))
        assertTrue(novelAiResult.systemSuffix.contains("爱丽丝"))
        assertTrue(novelAiResult.systemSuffix.contains("\$爱丽丝-upper-<状态>\$"))
        assertFalse(novelAiResult.systemSuffix.contains("\$爱丽丝-crotch-"))
        assertFalse(novelAiResult.systemSuffix.contains("<character_design_instruction>"))

        // 3. Archive design mode still allows character design instruction:
        val archiveResult = PromptChannels.render(
            allChannels,
            PromptChannelContext(
                recentText = "新建人物档案",
                materials = emptyList(),
                purpose = PromptChannelContext.PURPOSE_ARCHIVE,
                preferTags = true
            )
        )
        assertTrue(archiveResult.systemSuffix.contains("<character_design_instruction>"))
    }

    @Test
    fun `scanDepth zero searches full recentText and replaces placeholders`() {
        val channel = PromptChannel(
            id = "world-1",
            name = "世界观",
            kind = PromptChannel.KIND_STORY,
            triggerMode = PromptChannel.TRIGGER_KEYWORD,
            keywords = "玄天宗",
            scanDepth = 0,
            position = 2,
            content = "主角：{{char}}，章节：{{chapter}}，摘录：{{lastMessage}}"
        )
        val result = PromptChannels.render(
            listOf(channel),
            PromptChannelContext(
                recentText = "第一行是玄天宗山门\n第二行没有关键词",
                placeholders = mapOf("char" to "林墨", "chapter" to "12", "lastMessage" to "山风吹过")
            )
        )
        assertEquals("主角：林墨，章节：12，摘录：山风吹过", result.userPrefix)
    }

    @Test
    fun `openAiCompatClient rejects content_filter completion cleanly`() = runBlocking {
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .code(200)
                .message("OK")
                .protocol(Protocol.HTTP_1_1)
                .body(
                    """{"choices":[{"index":0,"message":{"role":"assistant","content":"敏感内容拒绝"},"finish_reason":"content_filter"}]}"""
                        .toResponseBody("application/json".toMediaType())
                )
                .build()
        }.build()
        val client = OpenAiCompatClient("https://chat.example.test/v1", "k", "deepseek", http)
        val error = runCatching { client.chat(listOf(ChatMessage(ChatRole.USER, "hi"))) }.exceptionOrNull()
        assertTrue(error is AiClientException.ContentFiltered)
        assertTrue(error!!.message.orEmpty().contains("安全拦截"))
    }

    @Test
    fun `consistency repository resolves macros from planner shot and user promptOverride`() = runBlocking {
        val aliceEntity = StudioMaterialEntity(
            id = "m-alice",
            bookId = 7L,
            name = "爱丽丝",
            kind = MaterialParts.KIND_CHARACTER,
            category = "CHARACTER",
            trigger = "alice_base",
            partsJson = MaterialParts.encodeParts(mapOf("hair" to "blonde hair, [covered]hair ribbon")),
            enabled = true,
            createdAt = 1L,
            updatedAt = 1L
        )
        val libraryDao = mockk<StudioLibraryDao> {
            every { observeMaterials(7L) } returns flowOf(listOf(aliceEntity))
            coEvery { allMaterials() } returns listOf(aliceEntity)
            coEvery { listMacroRules(any()) } returns emptyList()
            coEvery { listPromptChannels() } returns emptyList()
        }
        val consistencyDao = mockk<ImageConsistencyDao> {
            every { observeStyle(7L) } returns flowOf(null)
            coEvery { style(7L) } returns null
            coEvery { template(any()) } returns null
            every { observeLooks(7L) } returns flowOf(emptyList())
            coEvery { looks(7L) } returns emptyList()
        }
        val database = mockk<MoReadDatabase> {
            every { studioLibraryDao() } returns libraryDao
            every { imageConsistencyDao() } returns consistencyDao
        }
        val library = mockk<LibraryRepository> {
            coEvery { getBook(7L) } returns BookEntity(7L, "测试小说", "", null, "", BookSourceType.TXT, 1, totalChapters = 1)
            coEvery { getChapter(7L, 0) } returns ChapterEntity(
                bookId = 7L,
                chapterIndex = 0,
                title = "第一章",
                href = "",
                charCount = 10
            )
        }
        val charactersRepo = mockk<BookCharactersRepository> {
            every { observe(7L) } returns flowOf(com.mozhi.reader.ai.knowledge.BookCharactersSnapshot())
            coEvery { currentGuide(7L) } returns null
        }
        val settings = mockk<ReaderSettingsRepository> {
            every { settings } returns flowOf(ReaderSettings())
        }
        val imageSettings = mockk<ImageApiSettingsStore> {
            coEvery { legacyCreativeConfigurations() } returns emptyList()
            coEvery { bookStyleTemplateId(any(), any()) } returns null
            coEvery { globalStyleTemplateId(any()) } returns null
            coEvery { current() } returns ImageApiSettings(provider = ImageApiProvider.NOVELAI)
        }
        val imageClient = NovelAiImageClient(
            baseUrl = "https://image.novelai.net",
            apiKey = "k",
            model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216",
            negativePrompt = "",
            httpClient = OkHttpClient()
        )
        val fakeChat = object : ChatApiClient {
            override suspend fun chat(messages: List<ChatMessage>, options: ChatOptions): String =
                """{"cast":[],"action":"${'$'}爱丽丝-upper-covered${'$'}, ${'$'}爱丽丝-missing-state${'$'}, holding lantern, spent ${'$'}100","setting":"street"}"""

            override fun chatStream(messages: List<ChatMessage>, tools: List<ToolSpec>, options: ChatOptions): Flow<ChatDelta> =
                emptyFlow()

            override suspend fun embed(texts: List<String>): List<FloatArray> = emptyList()
        }
        val clients = mockk<AiClientFactory> {
            coEvery { imageGeneration() } returns ResolvedImageGeneration(imageClient, "NovelAI")
            coEvery { forRole(any()) } returns ResolvedChatClient(
                client = fakeChat,
                options = ChatOptions(),
                provider = AiProviderEntity(
                    id = 1L,
                    name = "P",
                    baseUrl = "https://x.test",
                    apiKeyAlias = "alias",
                    type = AiProviderType.CHAT,
                    createdAt = 1L
                ),
                modelName = "m"
            )
        }
        val repo = ImageConsistencyRepository(
            database, library, charactersRepo, settings, clients, imageSettings, mockk(), mockk()
        )

        val recipe = repo.plan(7L, 0, "雨夜", useAdvancedRules = true)
        assertTrue(recipe.shot.action.contains("alice_base"))
        assertTrue(recipe.shot.action.contains("blonde hair"))
        assertTrue(recipe.shot.action.contains("hair ribbon"))
        assertFalse(recipe.shot.action.contains("missing-state"))
        assertTrue(recipe.shot.action.contains("\$100"))

        val overrideRecipe = recipe.copy(promptOverride = "${'$'}爱丽丝-upper-covered${'$'}, standing by window")
        val imageRequest = repo.request(overrideRecipe, imageClient, bookId = 7L)
        assertTrue(imageRequest.prompt.contains("alice_base"))
        assertTrue(imageRequest.prompt.contains("blonde hair"))
        assertFalse(imageRequest.prompt.contains("\$爱丽丝"))
    }

    @Test
    fun `studio viewmodel suggests macros immediately on dollar prefix`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val alice = StudioMaterialEntity(
            id = "m-alice",
            bookId = 7L,
            name = "爱丽丝",
            kind = MaterialParts.KIND_CHARACTER,
            category = "CHARACTER",
            description = "金发少女",
            partsJson = MaterialParts.encodeParts(mapOf("hair" to "blonde hair")),
            enabled = true,
            createdAt = 1L,
            updatedAt = 1L
        )
        val repository = mockk<ImageConsistencyRepository>()
        coEvery { repository.migrateCreativePresets() } just Runs
        coEvery { repository.resolveStyle(7L, any(), any()) } returns StyleSpec()
        val consistencyDao = mockk<ImageConsistencyDao> {
            every { observeTemplates() } returns flowOf(emptyList())
            every { observeQueue(7L) } returns flowOf(emptyList())
        }
        val studioDao = mockk<StudioKnowledgeDao> {
            every { observePrompts(7L) } returns flowOf(emptyList())
        }
        val database = mockk<MoReadDatabase> {
            coEvery { personaDao().getPersonas() } returns emptyList()
            every { studioKnowledgeDao() } returns studioDao
        }
        val book = BookEntity(7L, "Book", "", null, "", BookSourceType.TXT, 1, totalChapters = 1, maxReachedCharOffset = 100)
        coEvery { repository.bookContext(7L, null) } returns ImageBookContext(book, emptyList(), emptyList(), StyleSpec(), 0)
        every { repository.observeStyle(7L) } returns flowOf(StyleSpec())
        every { repository.observeLooks(7L) } returns flowOf(emptyList())
        every { repository.dao } returns consistencyDao
        val studioLibrary = mockk<StudioLibraryRepository> {
            every { observeMaterials(7L) } returns flowOf(listOf(alice))
            every { observeLexiconPacks() } returns flowOf(emptyList())
            every { observeMacroRules() } returns flowOf(emptyList())
            every { observePromptChannels() } returns flowOf(emptyList())
        }
        val settingsRepo = mockk<ReaderSettingsRepository> {
            every { settings } returns flowOf(ReaderSettings())
        }
        val storageSettingsRepo = mockk<ImageStorageSettingsStore> {
            every { settings } returns flowOf(ImageStorageSettings())
        }
        val clients = mockk<AiClientFactory> {
            coEvery { imageGeneration() } throws IllegalStateException("unconfigured")
        }
        val vm = ImageStudioViewModel(
            repository = repository,
            library = mockk<LibraryRepository>(relaxed = true),
            illustrations = mockk<IllustrationRepository> {
                every { observeForBook(7L) } returns flowOf(emptyList())
                every { observeUses(7L) } returns flowOf(emptyList())
            },
            importer = mockk(),
            settings = settingsRepo,
            clients = clients,
            media = mockk(),
            queueService = mockk<IllustrationQueue> { every { running } returns kotlinx.coroutines.flow.MutableStateFlow(emptySet()) },
            database = database,
            studioLibrary = studioLibrary,
            storageSettings = storageSettingsRepo,
            imageApiSettings = mockk {
                every { snapshot } returns flowOf(ImageApiSettingsSnapshot(ImageApiSettings(), emptyList(), emptyMap()))
                coEvery { categoryPresetId(any()) } returns null
            },
            channelResolver = mockk()
        )
        val store = ViewModelStore()
        store.put("vm", vm)
        vm.enter(7L, StudioEntry(StudioPage.GENERATE))

        vm.suggestTags("\$")
        assertEquals(listOf("\$爱丽丝\$"), vm.state.value.tagSuggestions.map { it.tag })

        vm.suggestTags("night, \$爱丽丝-")
        assertTrue(vm.state.value.tagSuggestions.any { it.tag == "\$爱丽丝-upper-covered\$" })

        store.clear()
    }
}
