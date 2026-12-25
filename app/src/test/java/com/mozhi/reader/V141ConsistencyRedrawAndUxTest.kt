package com.mozhi.reader

import android.content.Context
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.ChatApiClient
import com.mozhi.reader.ai.client.ChatOptions
import com.mozhi.reader.ai.client.ResolvedChatClient
import com.mozhi.reader.ai.illustrationv2.BuiltinCastMember
import com.mozhi.reader.ai.illustrationv2.BuiltinShotCompiler
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.ai.media.ImagePromptComposer
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.ImageRecipeCodec
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.ai.media.ReaderInlineArtPrompts
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.core.database.entity.AiProviderEntity
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.database.entity.ModelRole
import com.mozhi.reader.core.datastore.StageSettings
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.illustrationv2.host.BuiltinCharacterDnaSupport
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.feature.illustrationv2.center.activeChapterAutomationTask
import com.mozhi.reader.feature.reader.ReaderInlineArtController
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class V141ConsistencyRedrawAndUxTest {
    @Before fun setUp() {
        BuiltinCharacterDnaSupport.clearCacheForTest()
    }

    @After fun tearDown() {
        BuiltinCharacterDnaSupport.clearCacheForTest()
    }

    @Test fun enforceLockedStylePromptPreservesStyleAndArtistTagsOnRedraw() {
        val recipe = ImageRecipe(
            style = StyleSpec(negative = "lowres"),
            lockedStylePositive = "artist:ciloranko, 1.2::watercolor::, masterpiece",
            chinesePromptSummary = "雪夜里的白发少女"
        )
        val art = IllustrationEntity(
            id = 11L,
            bookId = 1L,
            imagePath = "art.png",
            prompt = "artist:ciloranko, 1.2::watercolor::, masterpiece, 1girl, snow",
            recipeJson = ImageRecipeCodec.json.encodeToString(ImageRecipe.serializer(), recipe),
            createdAt = 1L
        )
        val rewrittenWithoutStyle = "1girl, smiling, moonlight"

        val locked = ReaderInlineArtPrompts.enforceLockedStylePrompt(
            positive = rewrittenWithoutStyle,
            art = art,
            preserveStyleAndRefs = true,
            useTags = true
        )
        assertTrue(locked.contains("artist:ciloranko"))
        assertTrue(locked.contains("1.2::watercolor::"))
        assertTrue(locked.contains("1girl, smiling, moonlight"))

        val styleSwapped = ReaderInlineArtPrompts.enforceLockedStylePrompt(
            positive = rewrittenWithoutStyle,
            art = art,
            preserveStyleAndRefs = false,
            useTags = true
        )
        assertEquals(rewrittenWithoutStyle, styleSwapped)

        val fallbackStyle = StylePreset(
            id = "ink",
            name = "Ink",
            artistTags = "artist:wlop",
            styleTags = "painterly"
        )
        val legacyArt = art.copy(prompt = "1girl, snow", recipeJson = "{}")
        val fallbackLocked = ReaderInlineArtPrompts.enforceLockedStylePrompt(
            positive = rewrittenWithoutStyle,
            art = legacyArt,
            activeBookStyle = fallbackStyle,
            preserveStyleAndRefs = true,
            useTags = true
        )
        assertTrue(fallbackLocked.contains("artist:wlop"))
        assertTrue(fallbackLocked.contains("painterly"))
    }

    @Test fun persistedChineseSummaryLoadsInstantlyWithoutCallingTranslator() = runTest {
        val composer = mockk<ImagePromptComposer>()
        val controller = ReaderInlineArtController(
            context = mockk<Context>(relaxed = true),
            media = mockk<AiMediaGenerationService>(relaxed = true),
            illustrations = mockk<IllustrationRepository>(relaxed = true),
            settingsStore = mockk<ImageApiSettingsStore>(relaxed = true),
            promptComposer = composer,
            scope = backgroundScope
        )
        val recipe = ImageRecipe(chinesePromptSummary = "灯下回眸的红衣少女")
        val art = IllustrationEntity(
            id = 5L,
            bookId = 1L,
            imagePath = "x.png",
            prompt = "1girl, red dress, lantern",
            recipeJson = ImageRecipeCodec.json.encodeToString(ImageRecipe.serializer(), recipe),
            createdAt = 1L
        )

        val summary = controller.loadOrTranslateChineseDescription(art)
        assertEquals("灯下回眸的红衣少女", summary)
        coVerify(exactly = 0) { composer.translateToChinese(any()) }
    }

    @Test fun cancelAllStopsInPlaceRedrawAndClearsRedrawingBadge() = runTest {
        val gate = CompletableDeferred<Unit>()
        val media = mockk<AiMediaGenerationService>()
        val settingsStore = mockk<ImageApiSettingsStore>()
        coEvery { settingsStore.current() } returns ImageApiSettings(
            provider = ImageApiProvider.NOVELAI,
            baseUrl = "https://example.test",
            model = "nai-diffusion-5-full"
        )
        coEvery {
            media.generateIllustration(
                any(), any(), any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()
            )
        } coAnswers {
            gate.await()
            IllustrationEntity(id = 99L, bookId = 1L, imagePath = "done.png", prompt = "1girl", createdAt = 2L)
        }
        val dispatcher = StandardTestDispatcher(testScheduler)
        val controller = ReaderInlineArtController(
            context = mockk<Context>(relaxed = true),
            media = media,
            illustrations = mockk<IllustrationRepository>(relaxed = true),
            settingsStore = settingsStore,
            promptComposer = mockk<ImagePromptComposer>(relaxed = true),
            scope = CoroutineScope(dispatcher)
        )
        val art = IllustrationEntity(id = 42L, bookId = 1L, imagePath = "a.png", prompt = "1girl, night", createdAt = 1L)

        controller.redrawInPlace(1L, art)
        runCurrent()
        assertTrue(42L in controller.inPlaceRedrawingIds.value)

        val cancelled = controller.cancelAll()
        assertEquals(1, cancelled)
        assertTrue(controller.inPlaceRedrawingIds.value.isEmpty())
        advanceUntilIdle()
        assertTrue(controller.inPlaceRedrawingIds.value.isEmpty())
    }

    @Test fun chineseCharacterDnaAutoTranslatesOnceAndCachesEnglishTags() = runBlocking {
        val chatClient = mockk<ChatApiClient>()
        val provider = mockk<AiProviderEntity>(relaxed = true)
        every { provider.id } returns 1L
        val resolved = ResolvedChatClient(chatClient, ChatOptions(), provider, "test-model")
        val clients = mockk<AiClientFactory>()
        coEvery { clients.forRole(ModelRole.IMAGE_PROMPT) } returns resolved
        coEvery { chatClient.chat(any(), any()) } returns "long black hair, crimson eyes, beauty mark"

        val runtime = mockk<NovelAiIllustrationRuntime>(relaxed = true)
        every { runtime.clients } returns clients
        val look = LookSpec(
            id = "look-1",
            characterKey = "han_jue",
            name = "Han Jue",
            natural = "黑长发，绯红眼眸，眼角泪痣",
            tags = ""
        )

        val first = BuiltinCharacterDnaSupport.resolveEnglishAppearanceTags(runtime, 7L, "han_jue", look)
        val second = BuiltinCharacterDnaSupport.resolveEnglishAppearanceTags(runtime, 7L, "han_jue", look)

        assertEquals("long black hair, crimson eyes, beauty mark", first)
        assertEquals(first, second)
        coVerify(exactly = 1) { chatClient.chat(any(), any()) }
    }

    @Test fun compilerMatchesShortGivenNameUnambiguouslyAndRejectsAmbiguousOverlap() {
        val cast = listOf(
            BuiltinCastMember(key = "shen_wanrou", name = "沈婉柔", appearance = "long brown hair"),
            BuiltinCastMember(key = "chen_qingdai", name = "陈青黛", appearance = "black hair"),
            BuiltinCastMember(key = "chen_ming", name = "陈明", appearance = "short black hair")
        )
        assertEquals("shen_wanrou", BuiltinShotCompiler.matchCastMember("婉柔", cast)?.key)
        assertEquals("chen_qingdai", BuiltinShotCompiler.matchCastMember("青黛", cast)?.key)
        assertNull("Single-char or ambiguous surname must not mis-match", BuiltinShotCompiler.matchCastMember("陈", cast))
    }

    @Test fun activeChapterAutomationTaskSelectsLatestResumableTaskForChapter() {
        fun task(id: String, chapter: Int, status: IllustrationAutomationTask.Status, updatedAt: Long) =
            IllustrationAutomationTask(
                id = id, bookId = 1L, chapterIndex = chapter, sourceFingerprint = "fp",
                mode = IllustrationAutomationMode.IMMERSIVE,
                origin = IllustrationAutomationTask.Origin.CURRENT,
                status = status, createdAt = 1L, updatedAt = updatedAt
            )
        val tasks = listOf(
            task("done", 3, IllustrationAutomationTask.Status.COMPLETED, 100L),
            task("other", 4, IllustrationAutomationTask.Status.ANALYZING, 200L),
            task("active", 3, IllustrationAutomationTask.Status.ANALYZING, 150L)
        )
        assertEquals("active", activeChapterAutomationTask(tasks, 3)?.id)
        assertNull(activeChapterAutomationTask(listOf(task("done", 3, IllustrationAutomationTask.Status.COMPLETED, 100L)), 3))
    }

    @Test fun stageSpeakButtonsDefaultToDialogueOnlyAndCycleCleanly() {
        val defaults = StageSettings()
        assertTrue("Dialogue wave button must be enabled by default", defaults.showSpeakButtonFor(isNarration = false))
        assertFalse("Narration wave button must be hidden by default", defaults.showSpeakButtonFor(isNarration = true))

        val allMode = defaults.cycleSpeakButtonMode()
        assertTrue(allMode.showSpeakButtonFor(isNarration = false))
        assertTrue(allMode.showSpeakButtonFor(isNarration = true))

        val offMode = allMode.cycleSpeakButtonMode()
        assertFalse(offMode.showSpeakButtonFor(isNarration = false))
        assertFalse(offMode.showSpeakButtonFor(isNarration = true))

        val backToDialogue = offMode.cycleSpeakButtonMode()
        assertTrue(backToDialogue.showSpeakButtonFor(isNarration = false))
        assertFalse(backToDialogue.showSpeakButtonFor(isNarration = true))
    }
}
