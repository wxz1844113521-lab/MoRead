package com.mozhi.reader.ai.illustrationv2

import com.mozhi.reader.ai.characteranalysis.CharacterProfile
import com.mozhi.reader.ai.characteranalysis.parseCharacterAnalysis
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.ChatApiClient
import com.mozhi.reader.ai.client.ChatDelta
import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatOptions
import com.mozhi.reader.ai.client.ImageRequest
import com.mozhi.reader.ai.client.NovelAiImageClient
import com.mozhi.reader.ai.client.ResolvedChatClient
import com.mozhi.reader.ai.director.DirectorModelType
import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreScope
import com.mozhi.reader.ai.lorebook.LoreSnapshot
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.ai.media.ModelFamily
import com.mozhi.reader.ai.media.RecipeAssembler
import com.mozhi.reader.ai.media.ReferenceKind
import com.mozhi.reader.ai.media.ReferenceSpec
import com.mozhi.reader.ai.media.SlotCenter
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.ai.stpreset.StDirectorCharacter
import com.mozhi.reader.ai.stpreset.StDirectorImage
import com.mozhi.reader.ai.stpreset.StDirectorSnapshot
import com.mozhi.reader.ai.stpreset.StImageReplyParser
import com.mozhi.reader.ai.stpreset.StPresetFrozenPrompt
import com.mozhi.reader.ai.stpreset.StShotAnchorMapper
import com.mozhi.reader.core.characteranalysis.SuggestionFields
import com.mozhi.reader.core.database.entity.AiProviderEntity
import com.mozhi.reader.core.database.entity.AiProviderType
import com.mozhi.reader.core.database.entity.ModelRole
import com.mozhi.reader.core.illustration.vision.StylePresetStore
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Wave2PromptAndClientPrecisionTest {

    @Test
    fun parseCharacterAnalysisExtractsEnglishAppearanceTagsAndDropsHanTags() {
        val raw = """
            {
              "suggestions": [
                {
                  "key": "hero",
                  "name": "林晚",
                  "field": "appearance",
                  "value": "银发蓝眸，穿白色长裙",
                  "appearanceTags": "silver hair, blue eyes, white dress"
                },
                {
                  "key": "",
                  "name": "顾北",
                  "field": "appearance",
                  "value": "黑发青年",
                  "appearanceTags": "黑发, black jacket"
                }
              ],
              "roles": []
            }
        """.trimIndent()
        val parsed = parseCharacterAnalysis(
            listOf(CharacterProfile("hero", "林晚", "", "", false)),
            raw
        )
        assertEquals(2, parsed.suggestions.size)
        val first = parsed.suggestions[0]
        assertEquals(SuggestionFields.APPEARANCE, first.field)
        assertEquals("银发蓝眸，穿白色长裙", first.newValue)
        assertEquals("silver hair, blue eyes, white dress", first.appearanceTags)
        assertEquals("", parsed.suggestions[1].appearanceTags)
    }

    @Test
    fun builtinCompilerMatchesAliasesAndNeverInjectsHanBaselineInEnglishMode() {
        val cast = listOf(
            BuiltinCastMember(
                key = "hero-1",
                name = "林晚",
                appearance = "银色长发，红色眸子",
                outfit = "玄色大氅",
                aliases = listOf("阿晚", "小晚")
            )
        )
        val shot = BuiltinPlannedShot(
            source = "推开门",
            scene = "rainy courtyard",
            characters = listOf(
                BuiltinCharacterPlan(
                    name = "阿晚",
                    gender = "girl",
                    appearance = "long silver hair, red eyes",
                    outfit = "dark cloak",
                    pose = "standing"
                )
            )
        )
        val compiled = BuiltinShotCompiler.compilePrompt(shot, cast, useTags = true, requireEnglish = true)
        assertEquals(listOf("hero-1"), compiled.characterKeys)
        assertEquals(1, compiled.characterPrompts.size)
        val prompt = compiled.characterPrompts.single()
        assertTrue(prompt.contains("long silver hair"))
        assertTrue(prompt.contains("dark cloak"))
        assertFalse(prompt.contains("银色长发"))
        assertFalse(prompt.contains("玄色大氅"))
    }

    @Test
    fun builtinNaturalLanguageModeOmitsTagFragmentsAndDefaultSize() {
        val request = BuiltinPlanRequest(
            text = "她站在雨夜的石桥上望向远方。",
            imageLimit = 2,
            useTags = false
        )
        val messages = BuiltinMultiShotPlanner.buildMessages(request)
        val systemPrompt = messages.first().content
        assertTrue(systemPrompt.contains("natural-language"))
        assertFalse(systemPrompt.contains("English Danbooru-style tags"))

        val shot = BuiltinPlannedShot(
            source = "站在雨夜的石桥上",
            rating = "sfw",
            scene = "a rainy stone bridge at night",
            characters = listOf(
                BuiltinCharacterPlan(
                    name = "Alice",
                    gender = "girl",
                    appearance = "a young woman with silver hair in a white dress",
                    pose = "leaning on the railing"
                )
            )
        )
        val compiled = BuiltinShotCompiler.compilePrompt(shot, emptyList(), useTags = false, requireEnglish = true)
        assertEquals("", compiled.size)
        assertFalse(compiled.positive.contains("sfw"))
        assertFalse(compiled.positive.contains("1girl"))
        assertFalse(compiled.characterPrompts.single().contains("centered"))
    }

    @Test
    fun gridCentersAndPerCharacterUcFlowThroughToNovelAiV4Payload() {
        val image = StDirectorImage(
            order = 0,
            regex = "雨夜",
            sceneComposition = "1girl, 1boy, rainy night",
            characters = listOf(
                StDirectorCharacter(0, "silver hair, white dress", centers = "A1", uc = "hat, glasses"),
                StDirectorCharacter(1, "black hair, suit", centers = "e5; B3", uc = "")
            ),
            characterKeys = listOf("a", "b"),
            characterKeysResolved = true
        )
        val input = GenerationSessionInput(
            bookId = 1L,
            chapterIndex = 0,
            stableAnchor = "st",
            passages = listOf(SelectedPassage("st-img-0", 0, 0, 2, "雨夜")),
            bodyHash = "h",
            authorizedChapterIndexes = setOf(0),
            authorizedEndOffsets = mapOf(0 to 2),
            characterSnapshot = emptyList(),
            lore = LoreSnapshot.EMPTY,
            recipe = ImageRecipe(promptDialectTags = true),
            schemeId = "nai",
            configFingerprint = "cfg",
            director = DirectorPresetSnapshot(id = "d", name = "Tag", targetModelType = DirectorModelType.TAG),
            stDirector = StDirectorSnapshot(presetId = "st", presetName = "ST", images = listOf(image))
        )
        val caps = ImageCapabilities(tags = true, perCharacterPrompt = true, maxCharacters = 6, modelFamily = ModelFamily.NOVELAI_V4)
        val frozen = StPresetFrozenPrompt.freeze(
            input,
            PlannedShot("s0", 0, listOf("st-img-0"), "雨夜"),
            caps
        )
        assertEquals(listOf("hat, glasses", ""), frozen.characterNegativePrompts)
        assertFalse(frozen.negative.contains("hat"))
        assertEquals(
            listOf(
                listOf(SlotCenter(0.1f, 0.1f)),
                listOf(SlotCenter(0.9f, 0.9f), SlotCenter(0.3f, 0.5f))
            ),
            frozen.recipe.characterCenters
        )

        val assembled = RecipeAssembler.assemble(frozen.recipe, caps)
        assertEquals(listOf("hat, glasses", ""), assembled.characterNegativePrompts)

        val client = NovelAiImageClient(
            baseUrl = "https://image.novelai.net",
            apiKey = "k",
            model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216",
            negativePrompt = "",
            httpClient = OkHttpClient()
        )
        val payload = client.buildPayload(
            ImageRequest(
                prompt = assembled.prompt,
                characterPrompts = assembled.characterPrompts,
                negative = assembled.negative,
                characterCenters = assembled.characterCenters,
                characterNegativePrompts = assembled.characterNegativePrompts
            ),
            "832x1216"
        )
        val params = payload["parameters"]!!.jsonObject
        val v4Neg = params["v4_negative_prompt"]!!.jsonObject
        assertFalse(v4Neg["legacy_uc"]!!.jsonPrimitive.boolean)
        val negCaption = v4Neg["caption"]!!.jsonObject
        assertFalse(negCaption["base_caption"]!!.jsonPrimitive.content.contains("hat"))
        val negChars = negCaption["char_captions"]!!.jsonArray
        assertEquals(2, negChars.size)
        assertEquals("hat, glasses", negChars[0].jsonObject["char_caption"]!!.jsonPrimitive.content)
        assertEquals("", negChars[1].jsonObject["char_caption"]!!.jsonPrimitive.content)
        val c0 = negChars[0].jsonObject["centers"]!!.jsonArray[0].jsonObject
        assertEquals(0.1f, c0["x"]!!.jsonPrimitive.content.toFloat(), 0.001f)
        assertEquals(0.1f, c0["y"]!!.jsonPrimitive.content.toFloat(), 0.001f)
    }

    @Test
    fun novelAiNativeParametersMatchRecommendedV4AndV5Defaults() {
        val v4Client = NovelAiImageClient(
            baseUrl = "https://image.novelai.net",
            apiKey = "k",
            model = "nai-diffusion-4-curated-preview",
            defaultSize = "832x1216",
            negativePrompt = "",
            sampler = "k_euler_ancestral",
            httpClient = OkHttpClient()
        )
        val v4Params = v4Client.buildPayload("1girl", "832x1216")["parameters"]!!.jsonObject
        assertEquals(3, v4Params["ucPreset"]!!.jsonPrimitive.int)
        assertFalse(v4Params["qualityToggle"]!!.jsonPrimitive.boolean)
        assertFalse(v4Params["dynamic_thresholding"]!!.jsonPrimitive.boolean)
        assertFalse(v4Params["legacy_uc"]!!.jsonPrimitive.boolean)
        assertEquals(0, v4Params["cfg_rescale"]!!.jsonPrimitive.int)
        assertEquals("karras", v4Params["noise_schedule"]!!.jsonPrimitive.content)
        assertTrue(v4Params["prefer_brownian"]!!.jsonPrimitive.boolean)
        assertFalse(v4Params["deliberate_euler_ancestral_bug"]!!.jsonPrimitive.boolean)

        val ddimClient = NovelAiImageClient(
            baseUrl = "https://image.novelai.net",
            apiKey = "k",
            model = "nai-diffusion-4-5-full",
            defaultSize = "832x1216",
            negativePrompt = "",
            sampler = "ddim_v3",
            httpClient = OkHttpClient()
        )
        val ddimParams = ddimClient.buildPayload("1girl", "832x1216")["parameters"]!!.jsonObject
        assertFalse(ddimParams.containsKey("noise_schedule"))
        assertFalse(ddimParams.containsKey("prefer_brownian"))
    }

    @Test
    fun regexAnchorsAdvanceMonotonicallyAcrossRepeatedPhrases() {
        val body = "第一段她推门而出。第二段窗外暴雨如注。第三段她推门而出。"
        val images = listOf(
            StImageReplyParser.StParsedImage(0, "她[推]门而出", "第一次", "", "832x1216", "1girl", emptyList()),
            StImageReplyParser.StParsedImage(1, "她[推]门而出", "第二次", "", "832x1216", "1girl", emptyList())
        )
        val mapped = StShotAnchorMapper.map(body, 0, body.length, images, flexible = false)
        assertTrue(mapped[1].passage.startOffset > mapped[0].passage.startOffset)
    }

    @Test
    fun visualDirectorPlannerFiltersStyleLoreAndBindsPerShotReferences() = runBlocking {
        val clients = mockk<AiClientFactory>()
        val chat = mockk<ChatApiClient>()
        val sent = mutableListOf<List<ChatMessage>>()
        every { chat.chatStream(any(), any(), any()) } answers {
            sent += firstArg<List<ChatMessage>>()
            flowOf(ChatDelta.Text("no humans, empty rainy street"))
        }
        val provider = AiProviderEntity(1L, "p", "https://example.test", "k", AiProviderType.CHAT, createdAt = 0L)
        coEvery { clients.forRole(ModelRole.IMAGE_PROMPT) } returns
            ResolvedChatClient(chat, ChatOptions.Default, provider, "model")

        val hash = "a".repeat(64)
        val refs = listOf(
            ReferenceSpec("char-a", ReferenceKind.CHARACTER, "a"),
            ReferenceSpec("style-1", ReferenceKind.STYLE)
        )
        val input = GenerationSessionInput(
            bookId = 1L,
            chapterIndex = 0,
            stableAnchor = "anchor",
            passages = listOf(SelectedPassage("p1", 0, 0, 6, "雨夜空巷子。")),
            bodyHash = "h",
            authorizedChapterIndexes = setOf(0),
            authorizedEndOffsets = mapOf(0 to 6),
            characterSnapshot = listOf(CharacterSnapshot("a", "林晚", "silver hair", "", 0, 5)),
            lore = LoreSnapshot(
                1L, 1L, "f",
                entries = listOf(
                    LoreEntry(StylePresetStore.loreEntryId("ink"), "画风", LoreScope.BOOK, 1L, isConstant = true, content = "3::artist:dup::"),
                    LoreEntry("real-lore", "夜雨街", LoreScope.BOOK, 1L, isConstant = true, content = "stone alley")
                )
            ),
            recipe = ImageRecipe(
                style = StyleSpec(referenceIds = listOf("style-1")),
                cast = listOf(LookSpec("a-look", "a", "林晚", referenceIds = listOf("char-a"))),
                references = refs,
                referenceVersions = refs.associate { it.assetId to hash }
            ),
            schemeId = "nai",
            configFingerprint = "cfg",
            director = DirectorPresetSnapshot(id = "d", name = "Tag", targetModelType = DirectorModelType.TAG, systemPrompt = "plan scene", ambientTriggersEnabled = true)
        )
        val plan = VisualDirectorPlanner(clients).analyze(input, PlannedShot("s1", 0, listOf("p1"), "空镜"))
        val llmText = sent.single().joinToString("\n") { it.content }
        assertFalse(llmText.contains("artist:dup"))
        assertTrue(llmText.contains("stone alley"))
        assertEquals(listOf("style-1"), plan.recipe.references.map { it.assetId })
        assertEquals(setOf("style-1"), plan.recipe.referenceVersions.keys)
    }

    @Test
    fun frozenAmbientTriggersEnrichPromptWhilePreservingNumericWeights() {
        val image = StDirectorImage(0, "雨", sceneComposition = "1.2::rain, dark sky::, street", characters = emptyList())
        val input = GenerationSessionInput(
            bookId = 1L,
            chapterIndex = 0,
            stableAnchor = "st",
            passages = listOf(SelectedPassage("st-img-0", 0, 0, 1, "雨")),
            bodyHash = "h",
            authorizedChapterIndexes = setOf(0),
            authorizedEndOffsets = mapOf(0 to 1),
            characterSnapshot = emptyList(),
            lore = LoreSnapshot.EMPTY,
            recipe = ImageRecipe(promptDialectTags = true),
            schemeId = "nai",
            configFingerprint = "cfg",
            director = DirectorPresetSnapshot(id = "d", name = "Tag", targetModelType = DirectorModelType.TAG, ambientTriggersEnabled = true),
            stDirector = StDirectorSnapshot("st", "ST", images = listOf(image))
        )
        val frozen = StPresetFrozenPrompt.freeze(
            input,
            PlannedShot("s0", 0, listOf("st-img-0"), "雨"),
            ImageCapabilities(tags = true, perCharacterPrompt = true)
        )
        assertTrue(frozen.positive.contains("1.2::rain, dark sky::"))
        assertTrue(frozen.positive.contains("wet ground"))
    }
}
