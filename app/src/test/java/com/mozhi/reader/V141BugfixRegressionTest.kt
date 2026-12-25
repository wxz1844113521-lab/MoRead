package com.mozhi.reader

import com.mozhi.reader.ai.client.ImageClientSupport
import com.mozhi.reader.ai.client.NovelAiPayloadSupport
import com.mozhi.reader.ai.client.NovelAiPromptGuard
import com.mozhi.reader.ai.client.NovelAiRelayPayload
import com.mozhi.reader.ai.client.StJsonRoleCallExpander
import com.mozhi.reader.ai.director.MultiCharacterInteractionSupport
import com.mozhi.reader.ai.director.ShotPacingTracker
import com.mozhi.reader.ai.director.ShotScale
import com.mozhi.reader.ai.illustrationv2.CharacterSnapshot
import com.mozhi.reader.ai.illustrationv2.GenerationSessionInput
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.ImageRecipeCodec
import com.mozhi.reader.ai.media.SlotCenter
import com.mozhi.reader.ai.media.WardrobeInlineArtBridge
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustrationv2.host.ChapterNsfwRoutingSupport
import com.mozhi.reader.core.speech.TtsSettings
import com.mozhi.reader.feature.illustrationv2.center.queueActiveCount
import com.mozhi.reader.feature.illustrationv2.center.queueBadgeCount
import com.mozhi.reader.feature.illustrationv2.center.queueFailedCount
import com.mozhi.reader.feature.illustrationv2.center.queueTasks
import com.mozhi.reader.feature.reader.CustomTweakInputError
import com.mozhi.reader.feature.reader.MAX_CUSTOM_TWEAK_NAME_CHARS
import com.mozhi.reader.feature.reader.validateCustomTweakPresetInput
import com.mozhi.reader.feature.settings.PersonalConfigPackCodec
import com.mozhi.reader.feature.settings.PersonalTtsPreferences
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests locking real v1.4.1 bug fixes across all five audited pipelines:
 * 1) NovelAI prompt clamping, weight splitting, relay/native payload safety, ST JSON macros
 * 2) Shot pacing chapter isolation/thread safety, multi-character gender/coords, NSFW priority
 * 3) Custom quick-tweak input validation
 * 4) Illustration center queue deduplication & badge consistency
 * 5) Personal config pack secret scrubbing, BOM resilience & NaN-safe TTS preference merge
 */
class V141BugfixRegressionTest {

    // 1. NAI 4.5 prompt, delimiters, multi-character centers & ST JSON macros

    @Test
    fun clampNovelAiPromptPreservesBracketAndWeightBoundaries() {
        val bracketed = "1girl, [artist:very_long_name_token_here], masterpiece"
        val clipped = ImageClientSupport.clampNovelAiPrompt(bracketed, maxChars = 24)
        assertEquals(clipped.count { it == '[' }, clipped.count { it == ']' })
        assertFalse(clipped.endsWith(":"))

        val singleLongWeight = "1.2::artist_alpha_beta_gamma_delta::"
        val clippedSingle = ImageClientSupport.clampNovelAiPrompt(singleLongWeight, maxChars = 16)
        assertEquals(0, Regex("::").findAll(clippedSingle).count() % 2)
    }

    @Test
    fun splitWeightAwareTagsDoesNotGetStuckOnStrayDoubleColon() {
        val tags = ImageClientSupport.splitWeightAwareTags("weird::orphan, 1girl, silver hair, 1.3::dress, lace::")
            .map(String::trim)
            .filter(String::isNotEmpty)
        assertTrue(tags.contains("1girl"))
        assertTrue(tags.contains("silver hair"))
        assertTrue(tags.any { it == "1.3::dress, lace::" })
    }

    @Test
    fun normalizePromptDelimitersAndRelayNegativeHandleBlankAndMessyInput() {
        val normalized = NovelAiPromptGuard.normalizePromptDelimiters(" , lowres,, \r\n\r\n bad hands , , ")
        assertEquals("lowres, bad hands", normalized)

        val relayEmptyNeg = NovelAiRelayPayload.build(
            model = "nai-diffusion-4-5-full",
            prompt = "1girl,\r\nsilver hair,, ",
            negative = " , \r\n ,, ",
            size = "832x1216",
            generation = null,
            freeTierOnly = false,
            seed = 123L
        )
        assertEquals("1girl, silver hair", (relayEmptyNeg["prompt"] as JsonPrimitive).content)
        assertFalse(relayEmptyNeg.containsKey("negative_prompt"))
        assertFalse(relayEmptyNeg.containsKey("v4_negative_prompt"))
    }

    @Test
    fun nativeStructuredPromptFiltersBlankCaptionsAndFixesMissingOrDuplicateCenters() {
        val fields = NovelAiPayloadSupport.structuredPromptFields(
            prompt = "2girls,\r\nnight,,",
            negative = " , lowres,, \n watermark ,",
            characterPrompts = listOf("silver hair", "   ", "black hair"),
            characterCenters = listOf(
                listOf(SlotCenter(0.5f, 0.5f)),
                listOf(SlotCenter(0.2f, 0.2f)),
                listOf(SlotCenter(0.5f, 0.5f))
            ),
            paramsVersion = 3,
            tagHintQt = null,
            characterNegativePrompts = listOf("hat", "ignored", "glasses")
        )
        val v4Prompt = fields["v4_prompt"] as JsonObject
        val caption = v4Prompt["caption"]!!.jsonObject
        assertEquals("2girls, night", caption["base_caption"]!!.jsonPrimitive.content)
        val chars = caption["char_captions"]!!.jsonArray
        assertEquals(2, chars.size)
        assertEquals("silver hair", chars[0].jsonObject["char_caption"]!!.jsonPrimitive.content)
        assertEquals("black hair", chars[1].jsonObject["char_caption"]!!.jsonPrimitive.content)
        assertTrue(v4Prompt["use_coords"]!!.jsonPrimitive.boolean)

        val c0 = chars[0].jsonObject["centers"]!!.jsonArray.single().jsonObject
        val c1 = chars[1].jsonObject["centers"]!!.jsonArray.single().jsonObject
        val x0 = c0["x"]!!.jsonPrimitive.float
        val x1 = c1["x"]!!.jsonPrimitive.float
        assertTrue(x0 in 0.1f..0.9f && x1 in 0.1f..0.9f)
        assertNotEquals(x0, x1)

        val v4Neg = fields["v4_negative_prompt"] as JsonObject
        val negCaption = v4Neg["caption"]!!.jsonObject
        assertEquals("lowres, watermark", negCaption["base_caption"]!!.jsonPrimitive.content)
        val negChars = negCaption["char_captions"]!!.jsonArray
        assertEquals(2, negChars.size)
        assertEquals("hat", negChars[0].jsonObject["char_caption"]!!.jsonPrimitive.content)
        assertEquals("glasses", negChars[1].jsonObject["char_caption"]!!.jsonPrimitive.content)

        // Missing center for second character gets a safe default center when use_coords is true.
        val partial = NovelAiPayloadSupport.structuredPromptFields(
            prompt = "2girls",
            negative = "",
            characterPrompts = listOf("red hair", "blue hair"),
            characterCenters = listOf(listOf(SlotCenter(0.25f, 0.5f)), emptyList()),
            paramsVersion = 3,
            tagHintQt = null
        )
        val pChars = (partial["v4_prompt"] as JsonObject)["caption"]!!.jsonObject["char_captions"]!!.jsonArray
        assertEquals(1, pChars[1].jsonObject["centers"]!!.jsonArray.size)
    }

    @Test
    fun stJsonRoleCallExpanderHandlesMultilineSingleQuotesChinesePunctAndAdjacentMacros() {
        val chars = mapOf("沈砚" to "1girl, silver hair", "陆离" to "1boy, black hair")
        val macro = "$\n{'name':'沈砚}', 'angle':'low angle'}$" +
            "\${\"name\"：“陆离”，“upperBody”：“dark coat”}$"
        val expanded = StJsonRoleCallExpander.expand(macro, chars, emptyMap())
        assertFalse("Unexpected residue: $expanded", expanded.any { it == '{' || it == '}' || it == '$' || it == '"' })
        assertTrue(expanded.contains("low angle"))
        assertTrue(expanded.contains("dark coat"))
        assertTrue(expanded.contains("1boy, black hair"))

        // Unclosed first macro on the same line must not swallow the adjacent second macro.
        val unclosedAdjacent = "\${\"name\":\"沈砚\",\"angle\":\"high angle\" \${\"name\":\"陆离\",\"angle\":\"side view\"}$"
        val cleaned = StJsonRoleCallExpander.expand(unclosedAdjacent, chars, emptyMap())
        assertFalse("Unexpected residue: $cleaned", cleaned.any { it == '{' || it == '}' || it == '$' || it == '"' })
        assertTrue(cleaned.contains("high angle"))
        assertTrue(cleaned.contains("side view"))

        // Ordinary English tags containing `name:` / `angle:` substrings must not be mangled.
        val stripped = StJsonRoleCallExpander.stripMacroResidueForSanitize("filename:foo, triangle:shape, masterpiece")
        assertTrue(stripped.contains("filename:foo"))
        assertTrue(stripped.contains("triangle:shape"))
    }

    // 2. Shot pacing, multi-character gender inference & NSFW precedence

    @Test
    fun shotPacingTrackerIsolatesChaptersAndHandlesConcurrentWrites() {
        val tracker = ShotPacingTracker()
        tracker.ensureChapter("1:0")
        tracker.recordScale(ShotScale.CLOSE_UP, "close-up face")
        assertEquals(1, tracker.recent().size)

        tracker.ensureChapter("1:1")
        assertTrue(tracker.recent().isEmpty())

        val pool = Executors.newFixedThreadPool(4)
        val latch = CountDownLatch(40)
        repeat(40) { i ->
            pool.execute {
                try {
                    tracker.recordScale(if (i % 2 == 0) ShotScale.CLOSE_UP else ShotScale.WIDE_ATMOSPHERE, "shot-$i")
                    tracker.recent()
                } finally {
                    latch.countDown()
                }
            }
        }
        assertTrue(latch.await(5, TimeUnit.SECONDS))
        pool.shutdownNow()
        assertTrue(tracker.recent().size in 1..8)
    }

    @Test
    fun multiCharacterGenderInferenceDoesNotMistakeBoyLookingAtGirlForFemale() {
        val refined = MultiCharacterInteractionSupport.refineShot(
            positive = "1girl, 1boy, outdoors, holding hands",
            characters = listOf(
                "girl, silver hair, white dress, looking at boy",
                "boy, black hair, black coat, looking at girl"
            ),
            centers = listOf("0.3,0.5", "0.7,0.5"),
            perCharacterPrompt = true,
            useTags = true
        )
        assertTrue(refined.positive.contains("1girl"))
        assertTrue(refined.positive.contains("1boy"))
        assertFalse(refined.positive.contains("2girls"))

        val clampedSingle = MultiCharacterInteractionSupport.assignSeparatedCenters(1, listOf("1.5,-0.2"))
        assertEquals(listOf("0.9,0.1"), clampedSingle)
    }

    @Test
    fun chapterNsfwFallbackKeepsStrippedAppearanceAndWardrobeBridgePreservesNsfwFlag() {
        val input = GenerationSessionInput(
            bookId = 1L,
            chapterIndex = 0,
            stableAnchor = "anchor",
            passages = emptyList(),
            bodyHash = "hash",
            authorizedChapterIndexes = setOf(0),
            authorizedEndOffsets = emptyMap(),
            characterSnapshot = listOf(
                CharacterSnapshot(
                    key = "lin",
                    name = "林雪",
                    appearance = "silver hair, blue eyes, white dress",
                    wardrobe = "white dress",
                    sourceChapterIndex = 0,
                    sourceEndOffset = 10,
                    permanentAppearance = "",
                    outfitSplitActive = true
                )
            ),
            recipe = ImageRecipe(nsfw = false),
            schemeId = "scheme",
            configFingerprint = "fp"
        )
        val nsfwInput = ChapterNsfwRoutingSupport.applyNsfwSnapshot(input, isNsfw = true)
        assertTrue(nsfwInput.recipe.nsfw)
        assertTrue(nsfwInput.recipe.taskInstruction.contains("NSFW 成人向"))
        assertEquals(1, nsfwInput.characterSnapshot.size)
        assertTrue(nsfwInput.characterSnapshot.single().appearance.contains("silver hair"))
        assertEquals("", nsfwInput.characterSnapshot.single().wardrobe)

        val art = IllustrationEntity(
            id = 5L,
            bookId = 1L,
            chapterIndex = 0,
            charOffset = 0,
            textAnchorJson = "a",
            sourceText = "她褪去衣衫，赤裸相拥。",
            imagePath = "p.png",
            prompt = "1girl, silver hair",
            recipeJson = ImageRecipeCodec.json.encodeToString(ImageRecipe.serializer(), ImageRecipe(nsfw = false)),
            createdAt = 1L
        )
        val swapRecipe = WardrobeInlineArtBridge.buildWardrobeSwapRecipe(art, "1girl, silver hair, nude")
        assertTrue("Wardrobe swap recipe must preserve detected NSFW flag", swapRecipe.nsfw)
    }

    // 3. Reader custom quick-tweak validation

    @Test
    fun customTweakPresetValidationRejectsBlankOverlongAndDuplicateNames() {
        assertEquals(
            CustomTweakInputError.EMPTY_NAME,
            validateCustomTweakPresetInput("   ", "desc", emptyList()).error
        )
        assertEquals(
            CustomTweakInputError.NAME_TOO_LONG,
            validateCustomTweakPresetInput("a".repeat(MAX_CUSTOM_TWEAK_NAME_CHARS + 1), "desc", emptyList()).error
        )
        assertEquals(
            CustomTweakInputError.DUPLICATE_NAME,
            validateCustomTweakPresetInput("  Low Angle ", "desc", listOf("low angle")).error
        )
        val ok = validateCustomTweakPresetInput("  雨夜回眸  ", "   ", listOf("低角度"))
        assertTrue(ok.isValid)
        assertEquals("雨夜回眸", ok.name)
        assertEquals("雨夜回眸", ok.instruction)
    }

    // 4. Queue deduplication

    @Test
    fun queueTasksDeduplicatesSameIdKeepingLatestStatusAndUpdatesCounts() {
        val older = IllustrationAutomationTask(
            id = "t1", bookId = 1L, chapterIndex = 0, sourceFingerprint = "fp",
            mode = IllustrationAutomationMode.IMMERSIVE,
            origin = IllustrationAutomationTask.Origin.CURRENT,
            status = IllustrationAutomationTask.Status.GENERATING,
            createdAt = 1L, updatedAt = 10L
        )
        val newer = older.copy(status = IllustrationAutomationTask.Status.FAILED, updatedAt = 20L)
        val blankId = older.copy(id = "  ")
        val list = queueTasks(listOf(older, newer, blankId))
        assertEquals(1, list.size)
        assertEquals(IllustrationAutomationTask.Status.FAILED, list.single().status)
        assertEquals(1, queueBadgeCount(listOf(older, newer, blankId)))
        assertEquals(0, queueActiveCount(listOf(older, newer, blankId)))
        assertEquals(1, queueFailedCount(listOf(older, newer, blankId)))
    }

    // 5. Personal config pack safety & boundary checks

    @Test
    fun personalConfigPackScrubsExtendedSecretsBomUrlsAndGuardsNonFiniteFloats() {
        assertTrue(PersonalConfigPackCodec.isSecretFieldName("sessionToken"))
        assertTrue(PersonalConfigPackCodec.isSecretFieldName("nai_token"))
        assertTrue(PersonalConfigPackCodec.isSecretFieldName("x-api-key"))
        assertTrue(PersonalConfigPackCodec.isSecretFieldName("access_key"))
        assertFalse(PersonalConfigPackCodec.isSecretFieldName("characterKey"))
        assertFalse(PersonalConfigPackCodec.isSecretFieldName("maxTokens"))
        assertFalse(PersonalConfigPackCodec.isSecretFieldName("tokenBudget"))

        val bomJson = "\uFEFF{\"group\":\"lead\",\"sessionToken\":\"sec-1\",\"bot_token\":\"sec-2\"}"
        val scrubbed = PersonalConfigPackCodec.scrubJsonSecrets(bomJson)
        assertFalse(scrubbed.contains("sec-1"))
        assertFalse(scrubbed.contains("sec-2"))
        assertTrue(scrubbed.contains("lead"))

        assertEquals(
            "https://example.com/v1?model=nai",
            PersonalConfigPackCodec.scrubUrlSecrets("https://example.com/v1?api_key=sk-123&model=nai&token=tok-456")
        )

        val sneaky = """
            {
              "format": "moread-personal-config",
              "schemaVersion": 1,
              "includesSecrets": false,
              "apiSecrets": {"k": "should-be-dropped"},
              "voices": [{"voiceId":"v1","displayName":"V","extraJson":"{\"nai_token\":\"leak\",\"ok\":true}"}],
              "imagePresets": [{
                "id": "p1",
                "name": "N",
                "provider": "NOVELAI",
                "profile": {"baseUrl": "https://relay.test/v1?api_key=url-leak", "workflow": "{}"}
              }]
            }
        """.trimIndent()
        val decoded = PersonalConfigPackCodec.decode("\uFEFF$sneaky")
        assertFalse(decoded.includesSecrets)
        assertNull(decoded.apiSecrets)
        assertFalse(decoded.voices.single().extraJson.contains("leak"))
        assertFalse(decoded.imagePresets.single().profile.baseUrl.contains("url-leak"))

        val mergedTts = with(PersonalConfigPackCodec) {
            PersonalTtsPreferences(systemRate = Float.NaN, aiSpeed = Float.POSITIVE_INFINITY)
                .applyTo(TtsSettings(systemRate = 1.2f, aiSpeed = 1.1f))
        }
        assertEquals(1.2f, mergedTts.systemRate, 0.0001f)
        assertEquals(1.1f, mergedTts.aiSpeed, 0.0001f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun personalConfigPackRejectsTopLevelJsonArray() {
        PersonalConfigPackCodec.decode("[]")
    }
}
