package com.mozhi.reader.ai.illustrationv2

import com.mozhi.reader.ai.client.AiClientException
import com.mozhi.reader.ai.client.GeminiImageClient
import com.mozhi.reader.ai.client.GrokImageClient
import com.mozhi.reader.ai.client.ImageHttpRetrySupport
import com.mozhi.reader.ai.client.ImageReferenceInput
import com.mozhi.reader.ai.client.ImageRequest
import com.mozhi.reader.ai.client.OpenAiMediaClient
import com.mozhi.reader.ai.client.SdWebUiImageClient
import com.mozhi.reader.ai.director.DirectorModelType
import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.lorebook.LoreSnapshot
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.ReferenceKind
import com.mozhi.reader.ai.media.ReferenceSpec
import com.mozhi.reader.ai.media.SlotCenter
import com.mozhi.reader.ai.media.UnifiedOutfitReader
import com.mozhi.reader.ai.novel.CharacterWardrobeEntry
import com.mozhi.reader.ai.novel.CharacterWardrobeItem
import com.mozhi.reader.core.database.entity.AiModelEntity
import com.mozhi.reader.core.database.entity.AiProviderEntity
import com.mozhi.reader.core.database.entity.AiProviderType
import com.mozhi.reader.core.database.entity.StudioMaterialEntity
import com.mozhi.reader.core.illustrationv2.host.ChapterNsfwRoutingSupport
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import com.mozhi.reader.core.illustrationv2.host.SelectionDirectMultiCharSupport
import com.mozhi.reader.core.media.ImageApiPreset
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.ImageGenerationDispatchSettings
import com.mozhi.reader.core.media.ImageProviderProfile
import com.mozhi.reader.core.media.MaterialParts
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase2ImageUxAndChannelsTest {

    private val tinyPng = Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==")

    private fun okClient(handler: (Request) -> Response): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor { chain -> handler(chain.request()) }
        .build()

    private fun jsonResponse(request: Request, code: Int, body: String, retryAfter: String? = null): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("msg")
            .apply { if (retryAfter != null) header("Retry-After", retryAfter) }
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()

    // --- Block 2.2: UnifiedOutfitReader ---

    @Test fun unifiedOutfitReaderMergesStudioOutfitsWithoutMutatingOrDuplicating() {
        val vn = listOf(
            CharacterWardrobeEntry(
                characterKey = "lin",
                characterName = "林晚",
                items = listOf(CharacterWardrobeItem("s1", "lin", "林晚", 0, "sailor uniform, pleated skirt", "校服"))
            )
        )
        val studio = listOf(
            StudioMaterialEntity(
                id = "m-dup", name = "重复校服", kind = MaterialParts.KIND_OUTFIT,
                positive = "sailor uniform, pleated skirt", createdAt = 1L, updatedAt = 1L
            ),
            StudioMaterialEntity(
                id = "m-new", name = "晚礼服", kind = MaterialParts.KIND_OUTFIT,
                positive = "black evening dress", description = "黑色晚礼服", createdAt = 1L, updatedAt = 1L
            ),
            StudioMaterialEntity(
                id = "m-off", name = "停用", kind = MaterialParts.KIND_OUTFIT,
                positive = "red coat", enabled = false, createdAt = 1L, updatedAt = 1L
            )
        )
        val merged = UnifiedOutfitReader.merge(vn, studio, "素材库服装")
        assertEquals(2, merged.size)
        val studioGroup = merged.last()
        assertEquals(UnifiedOutfitReader.STUDIO_CHARACTER_KEY, studioGroup.characterKey)
        assertEquals(listOf("black evening dress"), studioGroup.items.map { it.outfit })
        assertEquals(1, vn.size)
    }

    // --- Block 2.3: Multi-Char Splitting & Weight Syntax Guard ---

    @Test fun selectionDirectMultiCharSplitsSlotsAndCentersAndPreservesWeights() {
        val chars = listOf(
            CharacterSnapshot("lin", "林晚", "silver hair, red eyes", "white dress", 0, 10),
            CharacterSnapshot("zhou", "周言", "black hair, blue eyes", "school uniform", 0, 10)
        )
        val caps = ImageCapabilities(tags = true, perCharacterPrompt = true, maxCharacters = 4, maxCharacterPromptChars = 300)
        val split = SelectionDirectMultiCharSupport.split("1girl, 1boy, garden", chars, caps, isNsfw = false, useTags = true)
        assertEquals(2, split.characterPrompts.size)
        assertEquals(listOf(listOf(SlotCenter(0.3f, 0.5f)), listOf(SlotCenter(0.7f, 0.5f))), split.characterCenters)
        assertTrue(split.characterPrompts[0].contains("silver hair"))
        assertTrue(split.characterPrompts[1].contains("black hair"))

        assertEquals(
            listOf(listOf(SlotCenter(0.2f, 0.5f)), listOf(SlotCenter(0.5f, 0.5f)), listOf(SlotCenter(0.8f, 0.5f))),
            SelectionDirectMultiCharSupport.balancedCenters(3)
        )

        val single = SelectionDirectMultiCharSupport.split("1girl", chars.take(1), caps, isNsfw = false, useTags = true)
        assertTrue(single.characterPrompts.isEmpty())

        val input = GenerationSessionInput(
            bookId = 1L, chapterIndex = 0, stableAnchor = "a",
            passages = listOf(SelectedPassage("p1", 0, 0, 4, "test")),
            bodyHash = "h", authorizedChapterIndexes = setOf(0), authorizedEndOffsets = mapOf(0 to 4),
            characterSnapshot = emptyList(), lore = LoreSnapshot(fingerprint = "lf"),
            recipe = ImageRecipe(), schemeId = "s", configFingerprint = "cf",
            director = DirectorPresetSnapshot(id = "d", name = "D", targetModelType = DirectorModelType.TAG, systemPrompt = "sys")
        )
        val current = FrozenPrompt(
            recipe = ImageRecipe(), positive = "1girl", negative = "", character = emptyList(),
            loreFingerprint = "lf", configFingerprint = "cf", bodyHash = "h",
            fingerprint = "fp", approvedInputFingerprint = "afp", targetModelType = DirectorModelType.TAG
        )
        val edited = normalizeEditedPromptFields(
            input, current, "  1.2::watercolor::, {soft light}, [sharp]  ", "", listOf("1.1::silver hair::")
        )
        assertEquals("1.2::watercolor::, {soft light}, [sharp]", edited.positive)
        assertEquals(listOf("1.1::silver hair::"), edited.characters)
    }

    // --- Block 2.4: Non-NovelAI Channel Parity ---

    @Test fun imageHttpRetrySupportRetries503And429ButNever504() = runBlocking {
        val calls = AtomicInteger(0)
        val waits = mutableListOf<Long>()
        val client = okClient { req ->
            when (calls.incrementAndGet()) {
                1 -> jsonResponse(req, 503, """{"error":"busy"}""")
                2 -> jsonResponse(req, 429, """{"error":"slow"}""", retryAfter = "2")
                else -> jsonResponse(req, 200, """{"ok":true}""")
            }
        }
        val body = ImageHttpRetrySupport.executeImageWithRetry(
            client, Request.Builder().url("https://example.com/img").build(),
            waitBeforeRetry = { waits += it }
        )
        assertEquals("""{"ok":true}""", body)
        assertEquals(3, calls.get())
        assertEquals(2_000L, waits.last())

        val calls504 = AtomicInteger(0)
        val client504 = okClient { req ->
            calls504.incrementAndGet()
            jsonResponse(req, 504, """{"error":"gateway timeout"}""")
        }
        val err504 = runCatching {
            ImageHttpRetrySupport.executeImageWithRetry(
                client504, Request.Builder().url("https://example.com/img").build(),
                waitBeforeRetry = {}
            )
        }.exceptionOrNull()
        assertTrue(err504 is AiClientException.Http && err504.code == 504)
        assertEquals(1, calls504.get())
    }

    @Test fun geminiContentFilterGemini3CapAndUnsupportedMasks() = runBlocking {
        val blockedClient = okClient { req ->
            jsonResponse(req, 200, """{"promptFeedback":{"blockReason":"SAFETY"}}""")
        }
        val g2 = GeminiImageClient("https://generativelanguage.googleapis.com/v1beta", "k", "gemini-2.5-flash-image", httpClient = blockedClient, waitBeforeRetry = {})
        val g3 = GeminiImageClient("https://generativelanguage.googleapis.com/v1beta", "k", "gemini-3-pro-image-preview", httpClient = blockedClient, waitBeforeRetry = {})
        assertEquals(3, g2.capabilities.maxReferences)
        assertEquals(6, g3.capabilities.maxReferences)

        val blockedErr = runCatching { g2.generateImages(ImageRequest(prompt = "test")) }.exceptionOrNull()
        assertTrue("Expected ContentFiltered, got $blockedErr", blockedErr is AiClientException.ContentFiltered)

        val maskErrG = runCatching { g2.generateImages(ImageRequest(prompt = "test", mask = tinyPng)) }.exceptionOrNull()
        assertTrue(maskErrG is AiClientException.Unsupported)

        val grokCalls = AtomicInteger(0)
        val grok = GrokImageClient("https://api.x.ai/v1", "k", "grok-imagine-image", httpClient = okClient { req ->
            if (grokCalls.incrementAndGet() == 1) jsonResponse(req, 503, """{"error":"retry"}""")
            else jsonResponse(req, 200, """{"data":[{"b64_json":"${Base64.getEncoder().encodeToString(tinyPng)}"}]}""")
        }, waitBeforeRetry = {})
        assertEquals(1, grok.generateImages(ImageRequest(prompt = "cat")).size)
        assertEquals(2, grokCalls.get())
        assertTrue(runCatching { grok.generateImages(ImageRequest(prompt = "cat", mask = tinyPng)) }.exceptionOrNull() is AiClientException.Unsupported)

        val sdCalls = AtomicInteger(0)
        val sd = SdWebUiImageClient("http://127.0.0.1:7860", "", "", "832x1216", httpClient = okClient { req ->
            if (sdCalls.incrementAndGet() == 1) jsonResponse(req, 503, """{"error":"busy"}""")
            else jsonResponse(req, 200, """{"images":["${Base64.getEncoder().encodeToString(tinyPng)}"]}""")
        }, waitBeforeRetry = {})
        assertEquals(1, sd.generateImages(ImageRequest(prompt = "1girl")).size)
        assertEquals(2, sdCalls.get())
        assertTrue(runCatching { sd.generateImages(ImageRequest(prompt = "1girl", mask = tinyPng)) }.exceptionOrNull() is AiClientException.Unsupported)
    }

    @Test fun openAiMapsSizesAndPassesMaskOnEditsAndRejectsMaskWithoutRef() = runBlocking {
        assertEquals("1024x1536", ImageHttpRetrySupport.mapSizeForOpenAiModel("gpt-image-1", "832x1216"))
        assertEquals("1024x1792", ImageHttpRetrySupport.mapSizeForOpenAiModel("dall-e-3", "832x1216"))
        assertEquals("832x1216", ImageHttpRetrySupport.mapSizeForOpenAiModel("custom-relay-model", "832x1216"))

        var capturedMultipart = ""
        val provider = AiProviderEntity(id = 1L, name = "OpenAI", baseUrl = "https://api.openai.com/v1", apiKeyAlias = "openai", type = AiProviderType.IMAGE, createdAt = 1L)
        val model = AiModelEntity(id = 1L, providerId = 1L, modelName = "gpt-image-1", endpointPath = "/images/generations", createdAt = 1L)
        val client = OpenAiMediaClient(provider, model, "sk-test", okClient { req ->
            val buf = Buffer()
            req.body?.writeTo(buf)
            capturedMultipart = buf.readUtf8()
            jsonResponse(req, 200, """{"data":[{"b64_json":"${Base64.getEncoder().encodeToString(tinyPng)}"}]}""")
        })
        assertTrue(runCatching { client.generateImages(ImageRequest(prompt = "fix", mask = tinyPng)) }.exceptionOrNull() is AiClientException.Unsupported)

        val ref = ImageReferenceInput(ReferenceSpec("r1", ReferenceKind.CHARACTER), tinyPng, "image/png")
        client.generateImages(ImageRequest(prompt = "inpaint", size = "832x1216", references = listOf(ref), mask = tinyPng))
        assertTrue("Expected mask part in multipart body", capturedMultipart.contains("name=\"mask\""))
        assertTrue("Expected mapped size 1024x1536", capturedMultipart.contains("1024x1536"))
    }

    @Test fun billingSummaryDropsStepsForCloudModelsAndNsfwRoutingBlocksEmptyPresetsSfwOnly() = runBlocking {
        val gemini = ImageApiSettings(provider = ImageApiProvider.GEMINI, model = "gemini-2.5-flash-image", aspectRatio = "3:4", resolution = "2K")
        val grok = ImageApiSettings(provider = ImageApiProvider.GROK, model = "grok-imagine-image", aspectRatio = "16:9", resolution = "1k")
        val openai = ImageApiSettings(provider = ImageApiProvider.OPENAI_IMAGES, model = "gpt-image-1", size = "1024x1536")
        listOf(gemini, grok, openai).forEach { cfg ->
            val summary = cfg.billingSummary()
            assertFalse("Must not show fake step count: $summary", summary.contains("步"))
            assertTrue("Must show per-request billing: $summary", summary.contains("按次计费"))
        }

        // Empty presets with sfwOnly current settings must block NSFW
        val apiSettings = mockk<ImageApiSettingsStore>()
        val runtime = mockk<NovelAiIllustrationRuntime>()
        every { runtime.apiSettings } returns apiSettings
        every { apiSettings.presets } returns flowOf(emptyList())
        coEvery { apiSettings.current() } returns ImageApiSettings(provider = ImageApiProvider.OPENAI_IMAGES, sfwOnly = true)
        assertTrue(runCatching { ChapterNsfwRoutingSupport.resolveChapterSchemeId(runtime, "p1", isNsfw = true) }.isFailure)

        // When picking fallback, Pixiv must be skipped in favor of real generator
        val presets = listOf(
            ImageApiPreset("sfw", "SFW", ImageApiProvider.OPENAI_IMAGES, ImageProviderProfile(sfwOnly = true)),
            ImageApiPreset("px", "Pixiv", ImageApiProvider.PIXIV, ImageProviderProfile(sfwOnly = false)),
            ImageApiPreset("gen", "Grok", ImageApiProvider.GROK, ImageProviderProfile(sfwOnly = false))
        )
        every { apiSettings.presets } returns flowOf(presets)
        every { apiSettings.generationDispatchSettings } returns flowOf(ImageGenerationDispatchSettings())
        assertEquals("gen", ChapterNsfwRoutingSupport.resolveChapterSchemeId(runtime, "sfw", isNsfw = true))
    }
}
