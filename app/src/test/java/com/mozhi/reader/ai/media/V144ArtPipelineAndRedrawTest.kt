package com.mozhi.reader.ai.media

import android.content.Context
import com.mozhi.reader.ai.client.AiClientException
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.ChatApiClient
import com.mozhi.reader.ai.client.ChatDelta
import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatOptions
import com.mozhi.reader.ai.client.ChatRole
import com.mozhi.reader.ai.client.IllustrationPromptClientResolver
import com.mozhi.reader.ai.client.ImageRequest
import com.mozhi.reader.ai.client.NovelAiImageClient
import com.mozhi.reader.ai.client.NovelAiTokenBudget
import com.mozhi.reader.ai.client.ResolvedChatClient
import com.mozhi.reader.ai.client.UncensoredPromptBudgetGuard
import com.mozhi.reader.ai.director.DirectorModelType
import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.director.DirectorPresets
import com.mozhi.reader.ai.illustrationv2.GenerationSessionInput
import com.mozhi.reader.ai.illustrationv2.PlannedShot
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ai.lorebook.LoreSnapshot
import com.mozhi.reader.ai.stpreset.StDirectorCharacter
import com.mozhi.reader.ai.stpreset.StDirectorImage
import com.mozhi.reader.ai.stpreset.StDirectorSnapshot
import com.mozhi.reader.ai.stpreset.StPresetFrozenPrompt
import com.mozhi.reader.core.database.entity.AiProviderEntity
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.database.entity.ModelRole
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.UncensoredPromptSettings
import com.mozhi.reader.feature.reader.ReaderInlineArtController
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V144 Track 1 unit tests (all mocked, zero Gradle/device dependency):
 * - ST short title no longer pollutes `chinesePromptSummary`
 * - Display style-prefix stripping, Chinese delta sync, and source-text omission for visual tweaks
 * - Uncensored prompt routing, fallback, ContentFiltered recovery, and 16k char budget guard
 * - NAI 4.5 Chinese overflow parsing, native 400 slim retry, solo collapse, and 500 backoff guard
 */
class V144ArtPipelineAndRedrawTest {

    private val v45 = ImageApiSettings(
        provider = ImageApiProvider.NOVELAI,
        baseUrl = "https://api.cunzaijiang.cn",
        model = "nai-diffusion-4-5-full",
        size = "832x1216"
    )

    // ---- Task 1: ST title pollution, display strip, delta sync, style lock & source omission ----

    @Test
    fun stFreezeDoesNotWriteShortTitleIntoChinesePromptSummary() {
        val passage = SelectedPassage("st-img-0", 0, 0, 12, "晨光洒入船舱，她簪起玉钗。", "anchor")
        val input = GenerationSessionInput(
            bookId = 1L, chapterIndex = 0, stableAnchor = "anchor",
            passages = listOf(passage), bodyHash = "hash",
            authorizedChapterIndexes = setOf(0), authorizedEndOffsets = mapOf(0 to 12),
            characterSnapshot = emptyList(), lore = LoreSnapshot.EMPTY,
            recipe = ImageRecipe(), schemeId = "s", configFingerprint = "cfg",
            director = DirectorPresetSnapshot(
                id = DirectorPresets.TAG_ID, name = "Tag",
                targetModelType = DirectorModelType.TAG, qualityPrefix = "masterpiece, best quality"
            ),
            stDirector = StDirectorSnapshot(
                presetId = "p1", presetName = "ST",
                images = listOf(
                    StDirectorImage(
                        order = 0, regex = "晨光洒入", titleStyled = "晨舱簪玉", size = "832x1216",
                        sceneComposition = "1girl, jade hairpin, morning cabin, sunlight",
                        characters = listOf(StDirectorCharacter(1, "girl, long black hair, white dress", "0.5,0.5"))
                    )
                )
            )
        )
        val shot = PlannedShot("shot-0", 0, listOf("st-img-0"), summary = "晨舱簪玉")
        val caps = ImageCapabilities(tags = true, perCharacterPrompt = true, maxCharacters = 4, modelFamily = ModelFamily.NOVELAI_V4)
        val frozen = StPresetFrozenPrompt.freeze(input, shot, caps)
        assertEquals("", frozen.recipe.chinesePromptSummary)
    }

    @Test
    fun stripLockedStylePrefixAndShortSummaryDetectionWorkCleanly() {
        val recipe = ImageRecipe(
            lockedStylePositive = "1.2::artist:ciloranko::, watercolor, masterpiece",
            chinesePromptSummary = "晨舱簪玉"
        )
        val rawPrompt = "1.2::artist:ciloranko::, watercolor, masterpiece, best quality, artist:wlop, 1girl, silver hair, white dress, smile, cabin window"
        val art = IllustrationEntity(
            id = 10L, bookId = 1L, imagePath = "a.png", prompt = rawPrompt,
            recipeJson = ImageRecipeCodec.json.encodeToString(ImageRecipe.serializer(), recipe),
            createdAt = 1L
        )
        assertTrue(ReaderInlineArtPrompts.isChineseSummaryTooShort("晨舱簪玉", rawPrompt))
        assertFalse(ReaderInlineArtPrompts.isChineseSummaryTooShort("灯下回眸的红衣少女", "1girl, red dress, lantern"))
        val stripped = ReaderInlineArtPrompts.stripLockedStylePrefixForDisplay(
            rawPrompt, art, StylePreset(id = "ink", name = "Ink", artistTags = "artist:extra")
        )
        assertFalse(stripped.contains("artist:ciloranko"))
        assertFalse(stripped.contains("artist:wlop"))
        assertFalse(stripped.contains("watercolor"))
        assertFalse(stripped.contains("masterpiece"))
        assertFalse(stripped.contains("best quality"))
        assertTrue(stripped.contains("1girl, silver hair, white dress, smile, cabin window"))
    }

    @Test
    fun mergeUniqueTagsDeduplicatesWeightedAndBareStyleTokens() {
        val merged = ImagePromptQuality.mergeUniqueTags(
            "1.2::watercolor::, 1.20 :: artist:foo ::",
            "watercolor, ARTIST:FOO, 1girl, smile"
        )
        assertEquals("1.2::watercolor::, 1.20 :: artist:foo ::, 1girl, smile", merged)
    }

    @Test
    fun tweakAdviceOmitsSourceTextForPureVisualEditsAndDeltaSyncPreservesDetails() {
        val source = "这是一段很长的小说原文剧情上下文".repeat(8)
        val exprAdvice = ReaderInlineArtPrompts.tweakAdvice("换表情：微笑", source)
        assertFalse(exprAdvice.contains("原文："))
        val plotAdvice = ReaderInlineArtPrompts.tweakAdvice("", source)
        assertTrue(plotAdvice.contains("原文："))
        val deltaAdvice = ReaderInlineArtPrompts.buildChineseDeltaSyncAdvice("白发少女站在窗边", "白发少女微笑着站在窗边")
        assertTrue(deltaAdvice.contains("增量局部同步"))
        assertTrue(deltaAdvice.contains("原封不动保留"))
        assertTrue(deltaAdvice.contains("修改前中文描述：白发少女站在窗边"))
        assertTrue(deltaAdvice.contains("修改后中文描述：白发少女微笑着站在窗边"))
    }

    @Test
    fun inlineChineseEditUnchangedSkipsLlmAndEditedRunsDeltaSyncWithUncensoredPreference() = runTest {
        val media = mockk<AiMediaGenerationService>()
        val illustrations = mockk<IllustrationRepository>()
        val settingsStore = mockk<ImageApiSettingsStore>()
        val composer = mockk<ImagePromptComposer>()
        val prompts = mutableListOf<String>()
        val candidate = IllustrationEntity(id = 2L, bookId = 1L, imagePath = "n.png", prompt = "1girl", createdAt = 2L)
        coEvery { settingsStore.current() } returns v45
        coEvery {
            media.generateIllustration(any(), any(), any(), any(), capture(prompts), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns candidate
        coEvery { illustrations.keepStudioCandidate(candidate, any(), any()) } returns candidate

        val controller = ReaderInlineArtController(
            context = mockk<Context>(relaxed = true), media = media, illustrations = illustrations,
            settingsStore = settingsStore, promptComposer = composer, scope = backgroundScope
        )
        val recipe = ImageRecipe(
            lockedStylePositive = "1.2::artist:ciloranko::, watercolor",
            chinesePromptSummary = "晨舱簪玉"
        )
        val art = IllustrationEntity(
            id = 1L, bookId = 1L, imagePath = "o.png",
            prompt = "1.2::artist:ciloranko::, watercolor, 1girl, serious face, white dress, morning cabin",
            recipeJson = ImageRecipeCodec.json.encodeToString(ImageRecipe.serializer(), recipe),
            sourceText = "很长的小说原文", createdAt = 1L
        )
        // Legacy 4-char title triggers auto-translation of style-stripped English via preferUncensored=true
        coEvery { composer.translateToChinese(any(), preferUncensored = true) } returns "白裙少女神色严肃站在晨光船舱里"
        val loaded = controller.loadOrTranslateChineseDescription(art)
        assertEquals("白裙少女神色严肃站在晨光船舱里", loaded)
        coVerify(exactly = 1) {
            composer.translateToChinese(match { !it.contains("artist:ciloranko") && it.contains("serious face") }, preferUncensored = true)
        }

        // Unchanged Chinese redraw skips LLM revise completely
        controller.performChineseEdit(1L, art, loaded, loaded, "")
        coVerify(exactly = 0) { composer.revise(any(), any(), any(), any()) }

        // Edited Chinese triggers delta sync via preferUncensored=true and re-locks style without duplication
        coEvery { composer.revise(art.prompt, match { it.contains("增量局部同步") }, planSettings = v45, preferUncensored = true) } returns
            "watercolor, 1girl, gentle smile, white dress, morning cabin"
        controller.performChineseEdit(1L, art, loaded, "白裙少女温柔微笑站在晨光船舱里", "")
        assertTrue(prompts.last().contains("1.2::artist:ciloranko::"))
        assertTrue(prompts.last().contains("gentle smile"))
        assertEquals(1, Regex("watercolor", RegexOption.IGNORE_CASE).findAll(prompts.last()).count())
    }

    // ---- Task 2: Uncensored routing & 16,000-char budget guard ----

    @Test
    fun composerPrefersUncensoredAndFallsBackOnFailureOrContentFilter() = runTest {
        val primaryClient = mockk<ChatApiClient>()
        val uncensoredClient = mockk<ChatApiClient>()
        val primaryProvider = mockk<AiProviderEntity>(relaxed = true).also { every { it.id } returns 1L; every { it.name } returns "Primary" }
        val uncensoredProvider = mockk<AiProviderEntity>(relaxed = true).also { every { it.id } returns 2L; every { it.name } returns "Uncensored" }
        val primaryResolved = ResolvedChatClient(primaryClient, ChatOptions(), primaryProvider, "gpt-main")
        val uncensoredResolved = ResolvedChatClient(uncensoredClient, ChatOptions(), uncensoredProvider, "free-uncensored")
        val factory = mockk<AiClientFactory>()
        val resolver = mockk<IllustrationPromptClientResolver>()
        val store = mockk<ImageApiSettingsStore>()
        coEvery { store.current() } returns v45
        coEvery { factory.forRole(ModelRole.IMAGE_PROMPT) } returns primaryResolved
        coEvery { factory.forRole(any()) } returns primaryResolved
        coEvery { resolver.resolveUncensoredClientOrNull() } returns uncensoredResolved
        coEvery { resolver.currentSettings() } returns UncensoredPromptSettings(2L, "free-uncensored", autoFallbackOnContentFilter = true)

        val composer = ImagePromptComposer(factory, store, resolver)
        // 1) preferUncensored = true hits uncensored first
        every { uncensoredClient.chatStream(any(), any(), any()) } returns flowOf(ChatDelta.Text("晨光里的白裙少女"))
        assertEquals("晨光里的白裙少女", composer.translateToChinese("1girl, white dress", preferUncensored = true))
        verify(exactly = 1) { uncensoredClient.chatStream(any(), any(), any()) }
        verify(exactly = 0) { primaryClient.chatStream(any(), any(), any()) }

        // 2) uncensored failure (500 non-retryable in stream) falls back smoothly to IMAGE_PROMPT
        every { uncensoredClient.chatStream(any(), any(), any()) } returns flow { throw AiClientException.Http(500, "down") }
        every { primaryClient.chatStream(any(), any(), any()) } returns flowOf(ChatDelta.Text("1girl, smile"))
        assertEquals("1girl, smile", composer.revise("1girl", "smile", v45, preferUncensored = true))

        // 3) primary ContentFiltered auto-retries on uncensored when autoFallbackOnContentFilter=true
        every { primaryClient.chatStream(any(), any(), any()) } returns flow { throw AiClientException.ContentFiltered("blocked") }
        every { uncensoredClient.chatStream(any(), any(), any()) } returns flowOf(ChatDelta.Text("1girl, warm light"))
        assertEquals("1girl, warm light", composer.revise("1girl", "warm light", v45, preferUncensored = false))
    }

    @Test
    fun uncensoredBudgetGuardTrimsLongHistoryAndLoreWhilePreservingUserTail() {
        val coreTail = "核心输出指令：请只输出完整的 <image> XML 标签。"
        val messages = listOf(
            ChatMessage(ChatRole.SYSTEM, "基础规则。\n\n世界书设定：" + "甲".repeat(9_000) + "\n\n输出格式要求。"),
            ChatMessage(ChatRole.ASSISTANT, "历史摘要：" + "乙".repeat(5_000)),
            ChatMessage(ChatRole.USER, "正文片段：" + "丙".repeat(4_000) + "\n" + coreTail)
        )
        val result = UncensoredPromptBudgetGuard.fitWithinCharLimit(messages, maxChars = 14_500)
        assertTrue(result.trimmed)
        assertTrue("Expected <= 14500 chars, got ${result.finalChars}", result.finalChars <= 14_500)
        assertTrue(result.messages.last().content.endsWith(coreTail))
    }

    // ---- Task 3 & 4: NAI 4.5 Chinese limit parsing, native retry, solo collapse & 500 backoff ----

    @Test
    fun tokenBudgetParsesChineseOverflowAndDeduplicatesWeightedTags() {
        val msg = "NAI 4.5 的提示词过长（正向 533/512）"
        assertTrue(NovelAiTokenBudget.isTokenLimitDetail(msg))
        val parsed = NovelAiTokenBudget.parseTokenLimitError(msg)
        assertNotNull(parsed)
        assertEquals(512, parsed!!.limitTokens)
        assertEquals(533, parsed.actualTokens)
        assertEquals(NovelAiTokenBudget.PromptTarget.POSITIVE, parsed.targetField)

        val negParsed = NovelAiTokenBudget.parseTokenLimitError("提示词过长（反向 610/512）")
        assertEquals(NovelAiTokenBudget.PromptTarget.NEGATIVE, negParsed?.targetField)
        assertEquals(610, negParsed?.actualTokens)

        val deduped = NovelAiTokenBudget.dedupeNormalizedTags(listOf("watercolor", "1.2::watercolor::", "1girl", "1girl"))
        assertEquals(listOf("1.2::watercolor::", "1girl"), deduped)
    }

    @Test
    fun nativeThirdParty400ChineseOverflowRetriesOnceWithSlimmedPromptAndSucceeds() = kotlinx.coroutines.runBlocking {
        val bodies = mutableListOf<String>()
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3)
        val zipBytes = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { z ->
                z.putNextEntry(ZipEntry("image_0.png")); z.write(png); z.closeEntry()
            }
        }.toByteArray()
        var calls = 0
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            calls++
            bodies += Buffer().also { chain.request().body?.writeTo(it) }.readUtf8()
            if (calls == 1) {
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(400).message("Bad Request")
                    .header("Content-Type", "application/json")
                    .body("""{"error":{"message":"NAI 4.5 的提示词过长（正向 533/512）"}}""".toResponseBody("application/json".toMediaType()))
                    .build()
            } else {
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .header("Content-Type", "application/zip")
                    .body(zipBytes.toResponseBody("application/zip".toMediaType()))
                    .build()
            }
        }.build()
        val client = NovelAiImageClient(
            baseUrl = "https://api.cunzaijiang.cn/v1", apiKey = "k", model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216", negativePrompt = "lowres", httpClient = http,
            nativeProtocol = true, waitBeforeRetry = {}
        )
        val rich = "artist:ciloranko, 1girl, solo, " + (1..40).joinToString(", ") { "detailed_ornament_tag_$it" }
        val img = client.generateImages(rich).single()
        assertEquals(2, calls)
        assertTrue(img.bytes!!.isNotEmpty())
        val firstInput = Json.parseToJsonElement(bodies[0]).jsonObject["input"]!!.jsonPrimitive.content
        val secondInput = Json.parseToJsonElement(bodies[1]).jsonObject["input"]!!.jsonPrimitive.content
        assertTrue(NovelAiTokenBudget.estimateTokens(secondInput) < NovelAiTokenBudget.estimateTokens(firstInput))
        assertTrue(secondInput.contains("artist:ciloranko"))
    }

    @Test
    fun thirdPartyNativeCollapsesSingleSoloCaptionAndLimits500FallbackStorm() = kotlinx.coroutines.runBlocking {
        val native = NovelAiImageClient(
            baseUrl = "https://api.cunzaijiang.cn/v1", apiKey = "k", model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216", negativePrompt = "lowres", httpClient = OkHttpClient(), nativeProtocol = true
        )
        val soloPayload = native.buildPayload(
            ImageRequest(prompt = "morning cabin, window", characterPrompts = listOf("boy, solo, jade hairpin")),
            size = "832x1216"
        )
        val v4Caption = soloPayload["parameters"]!!.jsonObject["v4_prompt"]!!.jsonObject["caption"]!!.jsonObject
        assertTrue(v4Caption["char_captions"]!!.jsonArray.isEmpty())
        assertTrue(v4Caption["base_caption"]!!.jsonPrimitive.content.contains("jade hairpin"))

        // 5xx retry backoff starts at >= 1600ms (gentler than 800ms)
        val delay500 = native.retryDelayMillis(attempt = 1, retryAfterSeconds = null, httpStatus = 500)
        assertTrue("Expected >= 1600ms for 500 backoff, got $delay500", delay500 in 1_600L..2_400L)

        // Persistent 500 with characterPrompts: 5 primary + at most 1 fallback (6 total, never 10)
        var attempts = 0
        val failingHttp = OkHttpClient.Builder().addInterceptor { chain ->
            attempts++
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(500).message("Err")
                .header("Content-Type", "application/json")
                .body("""{"error":"upstream 500"}""".toResponseBody("application/json".toMediaType()))
                .build()
        }.build()
        val official = NovelAiImageClient(
            baseUrl = "https://image.novelai.net", apiKey = "k", model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216", negativePrompt = "lowres", httpClient = failingHttp, waitBeforeRetry = {}
        )
        val err = runCatching {
            official.generateImages(
                ImageRequest(prompt = "2girls, street", characterPrompts = listOf("red hair", "blue hair"))
            )
        }.exceptionOrNull()
        assertTrue(err is AiClientException.Http)
        assertEquals(NovelAiImageClient.MAX_IMAGE_ATTEMPTS + 1, attempts)
    }
}
