package com.mozhi.reader.ai.stpreset

import com.mozhi.reader.ai.client.GeminiImageClient
import com.mozhi.reader.ai.client.GrokImageClient
import com.mozhi.reader.ai.client.OpenAiMediaClient
import com.mozhi.reader.ai.director.DirectorModelType
import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.director.DirectorPresets
import com.mozhi.reader.ai.illustrationv2.CharacterSnapshot
import com.mozhi.reader.ai.illustrationv2.GenerationSessionInput
import com.mozhi.reader.ai.illustrationv2.PlannedShot
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ai.lorebook.LoreSnapshot
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.ModelFamily
import com.mozhi.reader.core.database.entity.AiModelEntity
import com.mozhi.reader.core.database.entity.AiModelType
import com.mozhi.reader.core.database.entity.AiProviderAdapter
import com.mozhi.reader.core.database.entity.AiProviderEntity
import com.mozhi.reader.core.database.entity.AiProviderType
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regression coverage for v1.39.12: ST multi-shot presets working with natural-language image models. */
class V13912StPresetNaturalLanguageTest {

    private val body = "第1章\n她推开木门，窗外细雨绵绵。\n少年回头望来，眼神温柔。"

    private fun sessionInput(
        images: List<StDirectorImage>,
        presetId: String = "custom-gpt-st-preset",
        director: DirectorPresetSnapshot = DirectorPresetSnapshot(
            id = "custom-natural",
            name = "自定义自然语言",
            targetModelType = DirectorModelType.NATURAL_LANGUAGE,
            qualityPrefix = "",
            negativePrompt = ""
        ),
        recipeSize: String? = "1024x1024"
    ): GenerationSessionInput = GenerationSessionInput(
        bookId = 10L,
        chapterIndex = 0,
        stableAnchor = "anchor-v13912",
        passages = images.map { img ->
            SelectedPassage("st-img-${img.order}", 0, 0, body.length, body, "anchor-v13912")
        },
        bodyHash = "body-hash",
        authorizedChapterIndexes = setOf(0),
        authorizedEndOffsets = mapOf(0 to body.length),
        characterSnapshot = listOf(CharacterSnapshot("c1", "林晚", "a young woman with silver hair", "white coat", 0, 10)),
        lore = LoreSnapshot.EMPTY,
        recipe = ImageRecipe(size = recipeSize),
        schemeId = "gpt-scheme",
        configFingerprint = "cfg-gpt",
        director = director,
        stDirector = StDirectorSnapshot(presetId = presetId, presetName = "GPT 电影感预设", images = images)
    )

    private fun shot(order: Int = 0) =
        PlannedShot(id = "shot-$order", order = order, passageIds = listOf("st-img-$order"), summary = "镜头 $order")

    @Test
    fun customStPresetPassesFreezeAndValidateForNonTagGptCapabilities() {
        val image = StDirectorImage(
            order = 0,
            regex = "推开木门",
            size = "1024x1536",
            sceneComposition = "A cinematic medium shot of a quiet wooden doorway during gentle evening rain.",
            characters = listOf(
                StDirectorCharacter(1, "A young woman with silver hair stands in the doorway, holding a warm paper lantern.")
            )
        )
        val caps = ImageCapabilities(tags = false, perCharacterPrompt = false, multilingual = false)
        val input = sessionInput(listOf(image))

        val frozen = StPresetFrozenPrompt.freeze(input, shot(), caps)

        assertFalse(frozen.draft)
        assertTrue(frozen.character.isEmpty())
        assertEquals("1024x1536", frozen.recipe.size)
        assertTrue(frozen.positive.contains("A cinematic medium shot of a quiet wooden doorway"))
        assertTrue(frozen.positive.contains("A young woman with silver hair stands in the doorway"))
        // Review validation passes even with default allowNonTag parameter and explicit allowNonTag = false.
        StPresetFrozenPrompt.validate(frozen.positive, frozen.negative, frozen.character, caps)
        StPresetFrozenPrompt.validate(frozen.positive, frozen.negative, frozen.character, caps, allowNonTag = false)
    }

    @Test
    fun naturalLanguageModeMergesSceneAndCharactersWithoutDanbooruCommaDedupe() {
        val scene = "Wide shot of a misty courtyard, soft light, soft light reflecting on wet stones, quiet atmosphere."
        val char1 = "On the left, a tall girl in a white coat looks toward the gate, quiet atmosphere, her hair damp."
        val char2 = "On the right, a boy holds an umbrella, softly smiling, his eyes catching the warm light."
        val image = StDirectorImage(
            order = 0,
            regex = "细雨绵绵",
            size = "1536x1024",
            sceneComposition = scene,
            characters = listOf(
                StDirectorCharacter(1, char1),
                StDirectorCharacter(2, char2)
            )
        )
        val director = DirectorPresetSnapshot(
            id = "custom-natural",
            name = "自然语言",
            targetModelType = DirectorModelType.NATURAL_LANGUAGE,
            qualityPrefix = "Painterly editorial illustration, rich film grain.",
            negativePrompt = ""
        )
        val caps = ImageCapabilities(
            tags = false, perCharacterPrompt = false, multilingual = true, modelFamily = ModelFamily.NATURAL_LANGUAGE
        )

        val frozen = StPresetFrozenPrompt.freeze(sessionInput(listOf(image), director = director), shot(), caps)

        assertFalse(frozen.draft)
        assertTrue(frozen.character.isEmpty())
        val expected = listOf(
            "Painterly editorial illustration, rich film grain. $scene",
            char1,
            char2
        ).joinToString("\n")
        assertEquals(expected, frozen.positive)
        // Repeated phrases inside natural sentences are kept verbatim rather than stripped as duplicate tags.
        assertEquals(2, Regex("quiet atmosphere").findAll(frozen.positive).count())
        assertEquals(2, Regex("soft light").findAll(frozen.positive).count())
    }

    @Test
    fun naturalLanguageModeNeverInjectsNovelAiDefaultNegativeTags() {
        val image = StDirectorImage(
            order = 0,
            regex = "回头望来",
            sceneComposition = "Warm afternoon sunlight across an old library desk.",
            characters = listOf(
                StDirectorCharacter(1, "A quiet reader turns a page.", uc = "extra watermark, blurry text")
            )
        )
        val caps = ImageCapabilities(
            tags = false, perCharacterPrompt = false, multilingual = true, modelFamily = ModelFamily.NATURAL_LANGUAGE
        )

        // Blank preset negative -> keep only ST <uc>.
        val blankFrozen = StPresetFrozenPrompt.freeze(sessionInput(listOf(image)), shot(), caps)
        assertEquals("extra watermark, blurry text", blankFrozen.negative)
        assertFalse(blankFrozen.negative.contains("lowres"))
        assertFalse(blankFrozen.negative.contains("bad anatomy"))

        // Built-in NATURAL_ID historically carries DEFAULT_NEGATIVE; style additions survive while boilerplate is dropped.
        val naturalWithStyle = DirectorPresetSnapshot.from(
            DirectorPresets.builtIn().first { it.id == DirectorPresets.NATURAL_ID }
        ).copy(negativePrompt = "${DirectorPresets.DEFAULT_NEGATIVE}, neon glare")
        val naturalFrozen = StPresetFrozenPrompt.freeze(
            sessionInput(listOf(image), director = naturalWithStyle), shot(), caps
        )
        assertEquals("neon glare, extra watermark, blurry text", naturalFrozen.negative)
        assertFalse(naturalFrozen.negative.contains("lowres"))
        assertFalse(naturalFrozen.negative.contains("scan artifacts"))

        // Custom explicit negative stays verbatim.
        val explicitDirector = DirectorPresetSnapshot(
            id = "custom-neg",
            name = "自定义负面",
            targetModelType = DirectorModelType.NATURAL_LANGUAGE,
            negativePrompt = "photorealistic, 3d render"
        )
        val explicitFrozen = StPresetFrozenPrompt.freeze(
            sessionInput(listOf(image.copy(characters = emptyList())), director = explicitDirector), shot(), caps
        )
        assertEquals("photorealistic, 3d render", explicitFrozen.negative)
    }

    @Test
    fun typographicPunctuationAndDoubleColonsPassNaturalLanguageFreezeAndValidate() {
        val image = StDirectorImage(
            order = 0,
            regex = "眼神温柔",
            sceneComposition = "A quiet room — warm\u00A0candlelight, shadows stretching across the floor… " +
                "mid–century chairs, framed aspect 16::9 without closing weight.",
            characters = listOf(
                StDirectorCharacter(1, "She whispers “wait”… gazing toward the rain–streaked window.")
            )
        )
        val strictAsciiCaps = ImageCapabilities(
            tags = false, perCharacterPrompt = false, multilingual = false, modelFamily = ModelFamily.NATURAL_LANGUAGE
        )

        val frozen = StPresetFrozenPrompt.freeze(sessionInput(listOf(image)), shot(), strictAsciiCaps)

        assertFalse("Typographic dashes/ellipses/NBSP must normalize before ASCII check", frozen.draft)
        assertFalse(frozen.positive.contains('—'))
        assertFalse(frozen.positive.contains('–'))
        assertFalse(frozen.positive.contains('…'))
        assertFalse(frozen.positive.contains('\u00A0'))
        assertTrue(frozen.positive.contains("A quiet room - warm candlelight"))
        assertTrue(frozen.positive.contains("floor..."))
        assertTrue(frozen.positive.contains("mid-century"))
        assertTrue(frozen.positive.contains("16::9"))
        StPresetFrozenPrompt.validate(frozen.positive, frozen.negative, frozen.character, strictAsciiCaps)
    }

    @Test
    fun sizeTagPassesThroughAndBlankSizeFallsBackToSchemeDefault() {
        val landscape = StDirectorImage(0, "门", size = "<size>1536x1024</size>", sceneComposition = "Wide hallway.")
        val portrait = StDirectorImage(1, "雨", size = "1024x1536", sceneComposition = "Tall window.")
        val blank = StDirectorImage(2, "风", size = "", sceneComposition = "Calm sky.")
        val caps = ImageCapabilities(tags = false, perCharacterPrompt = false, multilingual = true)
        val input = sessionInput(listOf(landscape, portrait, blank), recipeSize = "1024x1024")

        assertEquals("1536x1024", StPresetFrozenPrompt.freeze(input, shot(0), caps).recipe.size)
        assertEquals("1024x1536", StPresetFrozenPrompt.freeze(input, shot(1), caps).recipe.size)
        assertEquals("1024x1024", StPresetFrozenPrompt.freeze(input, shot(2), caps).recipe.size)
    }

    @Test
    fun clientCapabilitiesAndChatSizeForwardingMatchNaturalLanguageAndNovelAiModels() = runBlocking {
        val provider = AiProviderEntity(
            id = 1, name = "relay", baseUrl = "https://example.test/v1",
            apiKeyAlias = "alias", type = AiProviderType.CHAT, apiFormat = "OPENAI",
            adapter = AiProviderAdapter.CUSTOM, createdAt = 1
        )
        val gptModel = AiModelEntity(1, 1, "gpt-image-1", AiModelType.IMAGE, createdAt = 1)
        val naiModel = AiModelEntity(2, 1, "nai-diffusion-4-5-full", AiModelType.IMAGE, createdAt = 1)

        var capturedChatBody = ""
        val http = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val req = chain.request()
            capturedChatBody = Buffer().also { req.body?.writeTo(it) }.readUtf8()
            val bodyJson = """{"choices":[{"message":{"images":[{"type":"image_url","image_url":{"url":"data:image/png;base64,AQID"}}]}}]}"""
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .header("Content-Type", "application/json")
                .body(bodyJson.toResponseBody("application/json".toMediaType())).build()
        }).build()

        val gptClient = OpenAiMediaClient(provider, gptModel, "key", http)
        assertFalse(gptClient.capabilities.tags)
        assertTrue(gptClient.capabilities.multilingual)
        assertEquals(ModelFamily.NATURAL_LANGUAGE, gptClient.capabilities.modelFamily)

        val naiClient = OpenAiMediaClient(provider, naiModel, "key", http)
        assertTrue(naiClient.capabilities.tags)
        assertFalse(naiClient.capabilities.multilingual)

        val geminiClient = GeminiImageClient("https://generativelanguage.googleapis.com/v1beta", "key", "gemini-2.5-flash-image", httpClient = http)
        assertFalse(geminiClient.capabilities.tags)
        assertTrue(geminiClient.capabilities.multilingual)
        assertEquals(ModelFamily.NATURAL_LANGUAGE, geminiClient.capabilities.modelFamily)

        val grokClient = GrokImageClient("https://api.x.ai/v1", "key", "grok-2-image", httpClient = http)
        assertFalse(grokClient.capabilities.tags)
        assertTrue(grokClient.capabilities.multilingual)
        assertEquals(ModelFamily.NATURAL_LANGUAGE, grokClient.capabilities.modelFamily)

        // Ensure chat/completions path forwards explicit size into the prompt canvas hint.
        val chatModel = gptModel.copy(endpointPath = "/chat/completions")
        OpenAiMediaClient(provider, chatModel, "key", http).generateImages("A sunlit harbor.", count = 1, size = "1536x1024")
        val content = Json.parseToJsonElement(capturedChatBody).jsonObject
            .getValue("messages").jsonArray[0].jsonObject.getValue("content").jsonPrimitive.content
        assertTrue(content.contains("Canvas: 1536x1024."))
    }

    @Test
    fun novelAiTagPathRemainsUnchangedForWeightsSlotsAndUc() {
        val image = StDirectorImage(
            order = 0,
            regex = "推开木门",
            size = "832x1216",
            sceneComposition = "1girl, doorway, rain, moonlight",
            characters = listOf(
                StDirectorCharacter(1, "1.3::silver hair, blue eyes::, white dress", centers = "0.4,0.5", uc = "extra arms")
            )
        )
        val tagDirector = DirectorPresetSnapshot(
            id = DirectorPresets.TAG_ID,
            name = "Tag",
            targetModelType = DirectorModelType.TAG,
            qualityPrefix = "masterpiece, best quality",
            negativePrompt = "lowres"
        )
        val caps = ImageCapabilities(
            tags = true, perCharacterPrompt = true, maxCharacters = 6, modelFamily = ModelFamily.NOVELAI_V4
        )
        val frozen = StPresetFrozenPrompt.freeze(
            sessionInput(listOf(image), presetId = "custom-nai-st", director = tagDirector, recipeSize = "832x1216"),
            shot(),
            caps
        )

        assertFalse(frozen.draft)
        assertEquals("masterpiece, best quality, 1girl, doorway, rain, moonlight", frozen.positive)
        assertEquals(listOf("1.3::silver hair, blue eyes::, white dress"), frozen.character)
        assertEquals(listOf("extra arms"), frozen.characterNegativePrompts)
        assertTrue(frozen.negative.contains("lowres"))
        assertTrue(frozen.negative.contains("bad anatomy"))
        assertFalse(frozen.negative.contains("extra arms"))
    }
}
