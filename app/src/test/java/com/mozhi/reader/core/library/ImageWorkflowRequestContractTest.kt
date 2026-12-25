package com.mozhi.reader.core.library

import com.mozhi.reader.ai.client.*
import com.mozhi.reader.ai.knowledge.*
import com.mozhi.reader.ai.media.*
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.dao.*
import com.mozhi.reader.core.database.entity.*
import com.mozhi.reader.core.datastore.*
import com.mozhi.reader.core.media.*
import io.mockk.*
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

/** Deterministic planner outputs verify request plumbing, not a real model's extraction quality. */
class ImageWorkflowRequestContractTest {
    @Test fun selectedMomentsEnglishPlanningAndRemovedPhotoReachClientWithoutOldFacts() = runTest {
        val dao = mockk<ImageConsistencyDao>(relaxed = true)
        val studio = mockk<StudioLibraryDao>(relaxed = true)
        val database = mockk<MoReadDatabase> {
            every { imageConsistencyDao() } returns dao
            every { studioLibraryDao() } returns studio
        }
        coEvery { dao.style(7) } returns null
        coEvery { dao.looks(7) } returns listOf(LookSpec("old", "shen", "Shen", natural = "wheelchair").let {
            CharacterLookEntity(it.id, 7, it.characterKey, 0, ImageRecipeCodec.json.encodeToString(LookSpec.serializer(), it))
        })
        every { studio.observeMaterials(7) } returns flowOf(emptyList())
        coEvery { studio.listPromptChannels() } returns listOf(StudioPromptChannelEntity(
            id = "disabled", name = "disabled", content = "photo (medium)", enabled = false, createdAt = 1, updatedAt = 1))
        val library = mockk<LibraryRepository> {
            coEvery { getBook(7) } returns BookEntity(7, "Fixture", "", null, "", BookSourceType.TXT, 1, totalChapters = 1)
        }
        val people = mockk<BookCharactersRepository> {
            every { observe(7) } returns flowOf(BookCharactersSnapshot())
        }
        val reader = mockk<ReaderSettingsRepository> { every { settings } returns flowOf(ReaderSettings()) }
        val settings = mockk<ImageApiSettingsStore>(relaxed = true)
        coEvery { settings.current() } returns ImageApiSettings(positivePrompt = "photo (medium)")
        val image = mockk<ImageGenerationClient>()
        every { image.capabilities } returns ImageCapabilities(tags = true)
        every { image.defaultImageSize } returns "832x1216"
        val transmitted = mutableListOf<ImageRequest>()
        coEvery { image.generateImages(any<ImageRequest>()) } answers { transmitted += firstArg<ImageRequest>(); emptyList() }
        val factory = mockk<AiClientFactory>()
        coEvery { factory.imageGeneration() } returns ResolvedImageGeneration(image, "fake")
        val planner = mockk<ChatApiClient>()
        val messages = mutableListOf<List<ChatMessage>>()
        val provider = AiProviderEntity(1, "fake", "https://example.test", "local", AiProviderType.CHAT, createdAt = 1)
        coEvery { factory.forRole(any()) } returns ResolvedChatClient(planner, ChatOptions.Default, provider, "fake")
        val sources = listOf("审讯时，他穿白衣银带，坐轮椅。", "炼丹时，他盘膝在炉边。",
            "炉中此刻有九枚丹药。", "取走三枚，剩下六枚丹药。", "再取一枚，剩下五枚丹药。")
        val actions = listOf("sitting in a wheelchair", "sitting cross-legged beside the furnace", "nine pills", "six pills", "five pills")
        coEvery { planner.chat(any(), any()) } answers {
            val input = firstArg<List<ChatMessage>>(); messages += input
            val index = sources.indexOfFirst { it in input.last().content }
            if (index == 0) """{"action":"${actions[index]}","wardrobe":"white coat, silver sash"}"""
            else """{"action":"${actions[index]}"}"""
        }
        val composer = mockk<ImagePromptComposer>()
        val repository = ImageConsistencyRepository(database, library, people, reader, factory, settings, composer, mockk(relaxed = true))
        val watercolor = StyleSpec(natural = "watercolor", tags = "watercolor", negative = "", fixedPositive = "artist:sample")
        sources.forEach { source ->
            val recipe = repository.plan(
                7, 0, source, styleOverride = watercolor, useAdvancedRules = true
            )
            val request = repository.request(recipe, image)
            image.generateImages(request)
            assertTrue(request.evidence.any { it.kind == ImageEvidenceKind.ModelShot && it.reason == "model-output" })
            assertTrue(request.evidence.any { it.kind == ImageEvidenceKind.Channel && it.reason == "disabled" })
            assertTrue(request.evidence.any { it.kind == ImageEvidenceKind.Macro && it.reason == "not-referenced" })
            assertTrue(request.evidence.any { it.kind == ImageEvidenceKind.Conversion && it.reason == "not-required" })
        }
        assertTrue(transmitted[0].prompt.contains("white coat, silver sash"))
        assertTrue(transmitted[0].prompt.contains("wheelchair"))
        assertFalse(transmitted[1].prompt.contains("wheelchair"))
        assertTrue(transmitted[1].prompt.contains("cross-legged beside the furnace"))
        transmitted.drop(2).forEachIndexed { index, request ->
            assertTrue(request.prompt.contains(actions[index + 2]))
            actions.drop(2).filter { it != actions[index + 2] }.forEach { assertFalse(request.prompt.contains(it)) }
        }
        transmitted.forEach { request ->
            assertFalse(request.prompt.contains("photo (medium)"))
            assertEquals(1, Regex("artist:sample").findAll(request.prompt).count())
        }
        coVerify(exactly = 0) { composer.compose(any(), any(), any(), any()) }
        // English is still planned when the caller asks for a new scene, rather than mistaken for exact retry.
        coEvery { planner.chat(any(), any()) } returns """{"action":"holding five pills"}"""
        repository.plan(7, 0, "He holds five pills.", styleOverride = watercolor)
        assertEquals(6, messages.size + 1)
        coVerify(exactly = 6) { planner.chat(any(), any()) }
    }
}
