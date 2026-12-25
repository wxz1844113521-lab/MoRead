package com.mozhi.reader.ai.stpreset

import com.mozhi.reader.ai.client.NovelAiImageClient
import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.director.DirectorPresets
import com.mozhi.reader.ai.illustrationv2.GenerationSessionInput
import com.mozhi.reader.ai.illustrationv2.PlannedShot
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ai.lorebook.LoreSnapshot
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.RecipeAssembler
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StJsonRoleCallAndCharacterTrackTest {
    private val characters = mapOf("沈砚" to "1girl, black hair, blue eyes", "Shen" to "red eyes, short hair")
    private val outfits = mapOf("夜行衣" to "black cloak, silver belt")

    @Test fun expandJsonRoleCallsResolvesCharacterAndOutfitAndComposesExtraKeys() {
        val macro = """${'$'}{"name":"沈砚","angle":"high angle","upperBody":"white shirt, red ribbon","lowerBody":"black skirt"}$"""
        val warnings = mutableListOf<String>()
        val out = StChatu8Compat.expandJsonRoleCalls(macro, characters, outfits, warnings)
        assertNoMacroResidue(out)
        listOf("black hair", "blue eyes", "high angle", "white shirt", "red ribbon", "black skirt").forEach {
            assertTrue("展开结果缺少 $it：$out", out.contains(it))
        }
        assertTrue(warnings.isEmpty())

        // Outfit map lookup and snake_case extra keys + array values.
        val outfitOut = StChatu8Compat.expandJsonRoleCalls(
            """${'$'}{"name":"夜行衣","upper_body":["dark gloves"],"lower_body":"boots"}$""",
            characters, outfits
        )
        assertNoMacroResidue(outfitOut)
        assertTrue(outfitOut.contains("black cloak") && outfitOut.contains("dark gloves") && outfitOut.contains("boots"))

        // Case-insensitive name match.
        val caseOut = StChatu8Compat.expandJsonRoleCalls("""${'$'}{"name":"shen"}$""", characters, outfits)
        assertNoMacroResidue(caseOut)
        assertTrue(caseOut.contains("red eyes"))
    }

    @Test fun unknownKeysAndUnmatchedNamesAreStrippedWithChineseWarnings() {
        val warnings = mutableListOf<String>()
        val out = StChatu8Compat.expandJsonRoleCalls(
            """prefix, ${'$'}{"name":"不存在角色","angle":"low angle","weapon":"katana","customField":"unknownvalue"}$ , suffix""",
            characters, outfits, warnings
        )
        assertNoMacroResidue(out)
        assertTrue(out.contains("low angle") && out.contains("prefix") && out.contains("suffix"))
        assertFalse(out.contains("katana") || out.contains("unknownvalue"))
        assertFalse(out.contains("weapon") || out.contains("customField") || out.contains("angle:"))
        assertTrue(warnings.any { it.contains("未命中") })

        // Unmatched name with no other fields collapses cleanly between surrounding tags.
        val between = StChatu8Compat.expandJsonRoleCalls(
            """sunlight, ${'$'}{"name":"不存在角色"}$ , garden""", characters, outfits
        )
        assertNoMacroResidue(between)
        assertFalse(between.contains(",,") || between.contains("不存在角色"))
    }

    @Test fun expandDollarPlaceholdersRunsJsonMacroBeforeDollarTokens() {
        val text = """2girls, ${'$'}{"name":"沈砚","angle":"close up"}$, ${'$'}夜行衣$, ${'$'}未命中${'$'}"""
        val out = StChatu8Compat.expandDollarPlaceholders(text, characters, outfits)
        assertNoMacroResidue(out)
        assertFalse(out.contains("未命中"))
        assertTrue(out.contains("2girls") && out.contains("black hair") && out.contains("close up") && out.contains("black cloak"))
    }

    @Test fun malformedJsonVariantsNeverLeakQuotesBracesOrDollarSigns() {
        val samples = listOf(
            """${'$'}{{"angle":"dutch angle","upperBody":"leather jacket"}}$""",
            """start, ${'$'}{"angle":"low angle"} missing_dollar, end""",
            """${'$'}{"angle":"bird eye", "upperBody":}""",
            """begin ${'$'}{"angle":"side view", "upperBody":"blue coat""",
            "head, ${'$'}{\"angle\":\"high angle\",\"upperBody\":\"long\nblack scarf\"}\$ , tail",
            """${'$'}{"angle":123,"upperBody":true}$"""
        )
        samples.forEach { input ->
            val out = StChatu8Compat.expandDollarPlaceholders(input, characters, outfits)
            assertNoMacroResidue(out)
        }
        // Unclosed at newline keeps the next line's tags.
        val multiline = StChatu8Compat.expandDollarPlaceholders(
            "head, ${'$'}{\"angle\":\"high angle\"\nnext_tag, tail", characters, outfits
        )
        assertNoMacroResidue(multiline)
        assertTrue(multiline.contains("next_tag") && multiline.contains("tail"))
    }

    @Test fun nativeFreezeKeepsCharacterPromptsCentersNegativesAndPromptSourcesWithoutFlattening() {
        val nativeCaps = caps("https://image.novelai.net", true)
        val (input, shot) = sessionWith(
            scene = "2girls, outdoors, night",
            chars = listOf(
                StDirectorCharacter(1, "1.2::silver hair::, blue eyes", centers = "0.3, 0.4", uc = "hat"),
                StDirectorCharacter(2, "1.1::black hair::, red coat", centers = "0.7, 0.4", uc = "glasses")
            ),
            upstreamWarnings = listOf("上游解析 warning")
        )
        val frozen = StPresetFrozenPrompt.freeze(input, shot, nativeCaps)
        assertEquals(2, frozen.character.size)
        assertFalse("原生 base 不应拍平角色槽位 tag", frozen.positive.contains("silver hair"))
        assertTrue(frozen.positive.contains("outdoors"))
        assertEquals(frozen.character, frozen.recipe.frozenCharacterPrompts)
        assertEquals(2, frozen.recipe.characterCenters.size)
        assertTrue(frozen.recipe.characterCenters[0].isNotEmpty())
        assertEquals(2, frozen.characterNegativePrompts.size)
        assertTrue(frozen.characterNegativePrompts.joinToString(",").contains("hat"))
        assertTrue(frozen.warnings.contains("上游解析 warning"))
        assertTrue(frozen.warnings.none { it.contains("characterTrackSupported=false") })
        assertTrue(frozen.recipe.evidence.any { it.source == "characterTrackSupported" && it.value == "true" })
        assertTrue(frozen.promptSources.any { it.id.startsWith("st:character:") })

        val assembled = RecipeAssembler.assemble(frozen.recipe, nativeCaps)
        assertEquals(2, assembled.characterPrompts.size)
        assertEquals(frozen.positive, assembled.prompt)
        assertFalse(assembled.prompt.contains("silver hair"))
        assertEquals(2, assembled.characterNegativePrompts.size)
        assertEquals(2, assembled.characterCenters.size)
    }

    @Test fun relayFreezeFlattensCharactersAndEmitsExplicitTrackWarningAndEvidence() {
        val relayCaps = caps("https://relay.example.com/v1", false)
        val (input, shot) = sessionWith(
            scene = "2girls, outdoors, night",
            chars = listOf(
                StDirectorCharacter(1, "1.2::silver hair::, blue eyes", centers = "0.3, 0.4", uc = "hat"),
                StDirectorCharacter(2, "1.1::black hair::, red coat", centers = "0.7, 0.4", uc = "glasses")
            ),
            upstreamWarnings = listOf("上游解析 warning")
        )
        val frozen = StPresetFrozenPrompt.freeze(input, shot, relayCaps)
        assertTrue(frozen.character.isEmpty())
        assertTrue(frozen.recipe.frozenCharacterPrompts.orEmpty().isEmpty())
        assertTrue("拍平后角色 tag 应合入主提示词", frozen.positive.contains("silver hair") && frozen.positive.contains("black hair"))
        assertTrue(frozen.positive.contains("outdoors"))
        assertTrue(frozen.characterNegativePrompts.isEmpty())
        assertTrue("人物 UC 被合并到全局负面词", frozen.negative.contains("hat") && frozen.negative.contains("glasses"))
        assertTrue(frozen.warnings.contains("上游解析 warning"))
        assertTrue(frozen.warnings.any { it.contains("characterTrackSupported=false") && it.contains("拍平") })
        assertTrue(frozen.recipe.evidence.any { it.source == "characterTrackSupported" && it.value == "false" })
        assertTrue(frozen.recipe.evidence.any { it.source == "stFreezeWarning" && it.reason.contains("拍平") })
        assertTrue(frozen.promptSources.none { it.id.startsWith("st:character:") })

        val assembled = RecipeAssembler.assemble(frozen.recipe, relayCaps)
        assertTrue(assembled.characterPrompts.isEmpty())
        assertTrue(assembled.characterNegativePrompts.isEmpty())
        assertTrue(assembled.prompt.contains("silver hair"))
    }

    @Test fun sceneryShotWithoutCharactersHasNoFalseFlattenWarning() {
        val (input, shot) = sessionWith("castle, night sky", emptyList())
        val frozen = StPresetFrozenPrompt.freeze(input, shot, caps("https://relay.example.com/v1", false))
        assertTrue(frozen.character.isEmpty())
        assertTrue(frozen.warnings.none { it.contains("拍平") })
    }

    private fun assertNoMacroResidue(text: String) {
        assertFalse("残留引号/花括号/${'$'} 符号：$text", text.any { it == '"' || it == '{' || it == '}' || it == '$' })
    }

    private fun caps(baseUrl: String, perCharacterPrompt: Boolean): ImageCapabilities =
        NovelAiImageClient(
            baseUrl = baseUrl, apiKey = "k", model = "nai-diffusion-4-5-full", defaultSize = "832x1216",
            negativePrompt = "lowres", httpClient = OkHttpClient(), nativeProtocol = perCharacterPrompt
        ).capabilities

    private fun sessionWith(
        scene: String,
        chars: List<StDirectorCharacter>,
        upstreamWarnings: List<String> = emptyList()
    ): Pair<GenerationSessionInput, PlannedShot> {
        val body = "她推开窗看向夜色。"
        val passage = SelectedPassage("st-img-0", 0, 0, body.length, body, "anchor")
        val snapshot = StDirectorSnapshot(
            presetId = "st-track-test", presetName = "分栏测试", images = listOf(
                StDirectorImage(0, "推开窗", size = "832x1216", sceneComposition = scene, characters = chars)
            ), warnings = upstreamWarnings
        )
        val input = GenerationSessionInput(
            bookId = 1L, chapterIndex = 0, stableAnchor = "anchor", passages = listOf(passage),
            bodyHash = "hash", authorizedChapterIndexes = setOf(0), authorizedEndOffsets = mapOf(0 to body.length),
            characterSnapshot = emptyList(), lore = LoreSnapshot.EMPTY, recipe = ImageRecipe(),
            schemeId = "scheme", configFingerprint = "fp",
            director = DirectorPresetSnapshot.from(DirectorPresets.defaultPreset()),
            stDirector = snapshot
        )
        val shot = PlannedShot(id = "shot-0", order = 0, passageIds = listOf("st-img-0"), summary = "夜")
        return input to shot
    }
}
