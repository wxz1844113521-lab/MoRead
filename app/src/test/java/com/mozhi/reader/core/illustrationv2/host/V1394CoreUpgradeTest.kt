package com.mozhi.reader.core.illustrationv2.host

import android.content.Context
import com.mozhi.reader.ai.client.AiClientException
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
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.PromptBreakdownSupport
import com.mozhi.reader.ai.media.PromptTranslationService
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.ai.stpreset.StPresetEntry
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.dao.AiProviderDao
import com.mozhi.reader.core.database.entity.AiModelEntity
import com.mozhi.reader.core.database.entity.AiModelType
import com.mozhi.reader.core.database.entity.AiProviderEntity
import com.mozhi.reader.core.database.entity.AiProviderType
import com.mozhi.reader.core.database.entity.BookEntity
import com.mozhi.reader.core.database.entity.BookSourceType
import com.mozhi.reader.core.database.entity.ChapterEntity
import com.mozhi.reader.core.database.entity.ModelRole
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.library.ImageConsistencyRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.media.ImageApiPreset
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.ImageGenerationDispatchSettings
import com.mozhi.reader.core.media.ImageProviderProfile
import com.mozhi.reader.core.media.UncensoredPromptSettings
import com.mozhi.reader.core.media.UncensoredPromptSettingsStore
import com.mozhi.reader.feature.reader.IllustrationDisplayMode
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class V1394CoreUpgradeTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun promptBreakdownSplitsFixedPrefixesFromSceneAndCharacterPrompts() {
        val recipe = ImageRecipe(
            style = StyleSpec(
                tags = "watercolor, ink wash",
                fixedPositive = "3::artist:foo::, -2::artist_collaboration::",
                negative = "lowres, bad hands, watermark"
            ),
            frozenCharacterPrompts = listOf("1girl, silver hair, blue eyes, smiling", "  "),
            backend = "NovelAI",
            size = "832x1216",
            seed = 42L
        )
        val raw = "masterpiece, best quality, 3::artist:foo::, year 2024, 1girl, rainy balcony, warm lantern"
        val breakdown = PromptBreakdownSupport.parse(raw, recipe.encode())
        assertEquals("masterpiece, best quality, 3::artist:foo::, year 2024", breakdown.stylePrefix)
        assertEquals("1girl, rainy balcony, warm lantern", breakdown.scenePrompt)
        assertEquals(listOf("1girl, silver hair, blue eyes, smiling"), breakdown.characterPrompts)
        assertEquals("lowres, bad hands, watermark", breakdown.negativePrompt)
        assertEquals("NovelAI", breakdown.modelLabel)
        assertEquals("832x1216", breakdown.sizeLabel)
        assertEquals("42", breakdown.seedLabel)
    }

    @Test fun promptTranslationUsesTranslationRoleFallsBackOnContentFilterAndCachesToDisk() = runBlocking {
        val cacheFile = File(tmp.root, "prompt-trans-cache.json")
        val primaryCalls = AtomicInteger(0)
        val uncensoredCalls = AtomicInteger(0)
        val safeProvider = AiProviderEntity(1L, "主力", "https://safe.test/v1", "k1", AiProviderType.CHAT, createdAt = 1L)
        val uncProvider = AiProviderEntity(2L, "无审查", "https://unc.test/v1", "k2", AiProviderType.CHAT, createdAt = 2L)
        val uncModel = AiModelEntity(20L, 2L, "unc-trans", AiModelType.CHAT, createdAt = 2L)
        val dao = mockk<AiProviderDao>(relaxed = true)
        coEvery { dao.getProvider(2L) } returns uncProvider
        coEvery { dao.findModel(2L, "unc-trans", AiModelType.CHAT) } returns uncModel

        val safeChat = object : ChatApiClient {
            override fun chatStream(messages: List<ChatMessage>, tools: List<ToolSpec>, options: ChatOptions): Flow<ChatDelta> = flowOf()
            override suspend fun chat(messages: List<ChatMessage>, options: ChatOptions): String {
                val n = primaryCalls.incrementAndGet()
                val text = messages.last().content
                if (text.contains("intimate")) throw AiClientException.ContentFiltered("filtered")
                return "雨夜阳台暖灯 ($n)"
            }
            override suspend fun embed(texts: List<String>): List<FloatArray> = emptyList()
        }
        val uncChat = object : ChatApiClient {
            override fun chatStream(messages: List<ChatMessage>, tools: List<ToolSpec>, options: ChatOptions): Flow<ChatDelta> = flowOf()
            override suspend fun chat(messages: List<ChatMessage>, options: ChatOptions): String {
                uncensoredCalls.incrementAndGet()
                return "亲密拥抱低语"
            }
            override suspend fun embed(texts: List<String>): List<FloatArray> = emptyList()
        }
        val clients = mockk<AiClientFactory>()
        coEvery { clients.forRole(ModelRole.TRANSLATION) } returns ResolvedChatClient(safeChat, ChatOptions.Default, safeProvider, "trans-main")
        every { clients.forModel(uncProvider, uncModel) } returns ResolvedChatClient(uncChat, ChatOptions.Default, uncProvider, "unc-trans")

        val resolver = IllustrationPromptClientResolver(
            clients,
            UncensoredPromptSettingsStore.inMemory(
                UncensoredPromptSettings(uncensoredProviderId = 2L, uncensoredModelName = "unc-trans", autoFallbackOnContentFilter = true)
            ),
            dao
        )
        val svc1 = PromptTranslationService(resolver, cacheFile)
        val first = svc1.translatePrompt("1girl, rainy balcony, warm lantern")
        val second = svc1.translatePrompt("1girl, rainy balcony, warm lantern")
        assertEquals(first, second)
        assertEquals(1, primaryCalls.get())

        val nsfwZh = svc1.translatePrompt("1girl, 1boy, intimate embrace, dim bedroom")
        assertEquals("亲密拥抱低语", nsfwZh)
        assertEquals(1, uncensoredCalls.get())

        // New service instance hits disk cache without calling LLM again.
        val svc2 = PromptTranslationService(resolver, cacheFile)
        assertEquals(first, svc2.translatePrompt("1girl, rainy balcony, warm lantern"))
        assertEquals(2, primaryCalls.get()) // only 1 SFW + 1 filtered attempt earlier
    }

    @Test fun stDirectorSlicesLongChapterAndCarriesLedgerAndContextAcrossFloors() = runBlocking {
        val dir = tmp.newFolder()
        val floor1Anchor = "第一片雨停了她推开木门"
        val floor2Anchor = "第二片灯下两人并肩坐着"
        val body = floor1Anchor + "。".repeat(25) + "\n" + floor2Anchor + "。".repeat(25)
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

        val presets = listOf(ImageApiPreset("nai", "NovelAI", ImageApiProvider.NOVELAI, ImageProviderProfile(model = "nai-diffusion-4-5-full")))
        val apiSettings = mockk<ImageApiSettingsStore>()
        every { apiSettings.presets } returns flowOf(presets)
        every { apiSettings.activePresetId } returns flowOf("nai")
        every { apiSettings.generationDispatchSettings } returns flowOf(ImageGenerationDispatchSettings())
        coEvery { apiSettings.current() } returns ImageApiSettings(provider = ImageApiProvider.NOVELAI, activePresetId = "nai")

        val seenPrompts = CopyOnWriteArrayList<String>()
        val callIndex = AtomicInteger(0)
        val stChat = object : ChatApiClient {
            override fun chatStream(messages: List<ChatMessage>, tools: List<ToolSpec>, options: ChatOptions): Flow<ChatDelta> {
                seenPrompts += messages.joinToString("\n") { it.content }
                val n = callIndex.incrementAndGet()
                val reply = if (n == 1) {
                    "<images><image><regex>$floor1Anchor</regex><scene_composition>doorway rain</scene_composition><char_0>1girl</char_0></image></images><ledger>LEDGER_SLICE_1</ledger>"
                } else {
                    "<images><image><regex>$floor2Anchor</regex><scene_composition>warm lamp room</scene_composition><char_0>1girl, 1boy</char_0></image></images><ledger>LEDGER_SLICE_2</ledger>"
                }
                return flowOf(ChatDelta.Text(reply))
            }
            override suspend fun chat(messages: List<ChatMessage>, options: ChatOptions): String = ""
            override suspend fun embed(texts: List<String>): List<FloatArray> = emptyList()
        }
        val provider = AiProviderEntity(1L, "主力", "https://safe.test/v1", "k", AiProviderType.CHAT, createdAt = 1L)
        val imageClient = mockk<ImageGenerationClient>()
        every { imageClient.capabilities } returns ImageCapabilities(tags = true, seed = true, maxPromptChars = 2000, maxNegativePromptChars = 2000)
        val clients = mockk<AiClientFactory>()
        coEvery { clients.forRole(ModelRole.ST_MULTI_DIRECTOR) } returns ResolvedChatClient(stChat, ChatOptions.Default, provider, "st-test")
        coEvery { clients.imageGeneration("nai") } returns ResolvedImageGeneration(imageClient, "NovelAI", presetId = "nai", settings = ImageApiSettings(provider = ImageApiProvider.NOVELAI, model = "nai-diffusion-4-5-full"))

        val runtime = NovelAiIllustrationRuntime(
            context, library, consistency, db, apiSettings, clients,
            mockk<AiMediaGenerationService>(relaxed = true),
            mockk<IllustrationRepository>(relaxed = true),
            IllustrationPromptClientResolver.forTesting(clients)
        )
        runtime.stDirectorPresets.savePreset(
            StPresetDocument(
                id = "st-floor-test",
                name = "ST测试",
                entries = listOf(
                    StPresetEntry(identifier = "sys", name = "sys", role = "system", content = "LEDGER={{分镜账本}} CTX={{上下文}} BODY={{正文}}")
                )
            )
        )
        runtime.stDirectorPresets.setActivePreset("st-floor-test")

        val streamed = ArrayList<StDirectorHostSupport.StreamedStShot>()
        StDirectorHostSupport.streamStDirectorChapter(
            runtime, 7L, 0, emptyList(), "nai", "", true, Random(1), flexibleAnchors = true, isNsfw = false, maxFloorChars = 42
        ) { streamed += it }
        assertEquals(2, streamed.size)
        assertTrue(streamed[0].passage.startOffset < streamed[1].passage.startOffset)
        assertEquals(2, seenPrompts.size)
        assertTrue("Slice 2 should receive slice 1 ledger", seenPrompts[1].contains("LEDGER_SLICE_1"))
        assertTrue("Slice 2 should receive slice 1 tail context", seenPrompts[1].contains(floor1Anchor))
        assertEquals("LEDGER_SLICE_2", runtime.chapterLedgers.previousLedgers(7L, 1).first)

        // Non-streaming entry also slices cleanly and preserves monotonic order.
        seenPrompts.clear()
        callIndex.set(0)
        val session = StDirectorHostSupport.startStDirectorChapter(
            runtime, 7L, 0, emptyList(), "nai", "", true, Random(1), flexibleAnchors = true, isNsfw = false, maxFloorChars = 42
        )
        assertEquals(2, session.shots.size)
        assertEquals(2, seenPrompts.size)
        assertTrue(seenPrompts[1].contains("LEDGER_SLICE_1"))
    }

    @Test fun displayModesHaveDistinctFlagsForReflow() {
        assertNotEquals(IllustrationDisplayMode.NATURAL.heightFraction, IllustrationDisplayMode.IMMERSIVE.heightFraction)
        assertFalse(IllustrationDisplayMode.IMMERSIVE.allowShrinkToFit)
        assertFalse(IllustrationDisplayMode.FULLSCREEN.allowShrinkToFit)
        assertTrue(IllustrationDisplayMode.FULLSCREEN.forcePageBreak)
        assertTrue(IllustrationDisplayMode.COLLAPSIBLE.collapsedStrip)
        assertTrue(IllustrationDisplayMode.SMALL.widthFraction < IllustrationDisplayMode.NATURAL.widthFraction)
    }
}
