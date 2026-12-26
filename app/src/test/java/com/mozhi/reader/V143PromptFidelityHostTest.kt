package com.mozhi.reader

import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.director.MultiCharacterInteractionSupport
import com.mozhi.reader.ai.director.MultiCharacterProfile
import com.mozhi.reader.ai.illustrationv2.BuiltinCastMember
import com.mozhi.reader.ai.illustrationv2.BuiltinCharacterPlan
import com.mozhi.reader.ai.illustrationv2.BuiltinCharacterPosition
import com.mozhi.reader.ai.illustrationv2.BuiltinComposition
import com.mozhi.reader.ai.illustrationv2.BuiltinPlannedShot
import com.mozhi.reader.ai.illustrationv2.BuiltinShotCompiler
import com.mozhi.reader.ai.illustrationv2.CharacterSlotGuard
import com.mozhi.reader.ai.illustrationv2.CharacterSnapshot
import com.mozhi.reader.ai.illustrationv2.GenerationSessionInput
import com.mozhi.reader.ai.illustrationv2.PlannedShot
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.ImageRecipeCodec
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.ai.media.ModelFamily
import com.mozhi.reader.ai.media.NsfwPromptSanitizer
import com.mozhi.reader.ai.media.ReaderInlineArtPrompts
import com.mozhi.reader.ai.media.SlotCenter
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.ai.media.WardrobeInlineArtBridge
import com.mozhi.reader.ai.stpreset.StDirectorCharacter
import com.mozhi.reader.ai.stpreset.StDirectorImage
import com.mozhi.reader.ai.stpreset.StDirectorSnapshot
import com.mozhi.reader.ai.stpreset.StPresetFrozenPrompt
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.illustration.vision.CharacterCardMeta
import com.mozhi.reader.core.illustrationv2.host.buildStreamingMultiCharacterProfiles
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V143 host sanitizer & compiler fidelity regression tests covering:
 * 1) Headcount tag unification (zero `1other`/`2others`, natural count phrases, streaming profiles)
 * 2) BuiltinShotCompiler outfit override & P0 scene/camera budget protection
 * 3) ST `<uc>` positive-pollution filtering & NSFW conflicting `sfw` stripping
 * 4) In-place redraw conditional guard against stale `frozenCharacterPrompts`
 */
class V143PromptFidelityHostTest {

    // 1. Headcount unification & zero `1other`

    @Test
    fun multiCharacterSupportKeepsConsistentNaturalPhraseAndEliminatesOtherCounts() {
        val cleaned = MultiCharacterInteractionSupport.stripContradictoryCountTags(
            prompt = "1girl and 2boys, solo, cafe, talking",
            actualCharacterCount = 3,
            genders = listOf("girl", "boy", "boy"),
            useTags = true
        )
        assertEquals("1girl and 2boys, cafe, talking", cleaned)
        assertFalse(cleaned.contains("solo", ignoreCase = true))
        assertFalse(cleaned.contains("1other", ignoreCase = true))

        // Mixed known + unknown genders never emit 1other / 2others / multiple others.
        val refinedUnknown = MultiCharacterInteractionSupport.refineShot(
            positive = "1girl, 1other, 2others, multiple others, rainy street",
            characters = listOf("silver hair, white dress", "tall silhouette, coat", "umbrella, shadow"),
            centers = listOf("0.2,0.5", "0.5,0.5", "0.8,0.5"),
            profiles = listOf(
                MultiCharacterProfile(key = "a", gender = "girl"),
                MultiCharacterProfile(key = "b", gender = ""),
                MultiCharacterProfile(key = "c", gender = "unspecified")
            ),
            perCharacterPrompt = true,
            useTags = true
        )
        assertFalse("Unexpected 1other in ${refinedUnknown.positive}", refinedUnknown.positive.contains("1other", ignoreCase = true))
        assertFalse("Unexpected 2others in ${refinedUnknown.positive}", refinedUnknown.positive.contains("2others", ignoreCase = true))
        assertFalse("Unexpected multiple others in ${refinedUnknown.positive}", refinedUnknown.positive.contains("multiple others", ignoreCase = true))
        assertTrue(refinedUnknown.positive.contains("1girl"))
    }

    @Test
    fun characterSlotGuardAndStreamingProfilesAvoidOtherCountsAndKeepNaturalPhrases() {
        val keptNatural = CharacterSlotGuard.guard(
            positive = "sfw, 1girl and 2boys, solo, library",
            characterPrompts = listOf("girl, silver hair", "boy, black hair", "boy, glasses"),
            characterCenters = listOf("0.2,0.5", "0.5,0.5", "0.8,0.5"),
            characterKeys = listOf("a", "b", "c"),
            preferredGenders = listOf("girl", "boy", "boy")
        )
        assertEquals("sfw, 1girl and 2boys, library", keptNatural.positive)
        assertTrue(keptNatural.adjustedCountTags)

        val unknownOnly = CharacterSlotGuard.guard(
            positive = "sfw, 1other, night alley",
            characterPrompts = listOf("cloaked figure", "distant figure"),
            characterCenters = listOf("0.3,0.5", "0.7,0.5"),
            characterKeys = listOf("u1", "u2"),
            preferredGenders = listOf("", "")
        )
        assertEquals("sfw, night alley", unknownOnly.positive)
        assertFalse(unknownOnly.positive.contains("no humans"))
        assertFalse(unknownOnly.positive.contains("other"))

        val profiles = buildStreamingMultiCharacterProfiles(
            slotCount = 3,
            shotKeys = listOf("k_girl", "k_boy", "k_snap"),
            cast = listOf(LookSpec("l1", "k_girl", "林晚")),
            snapshots = listOf(CharacterSnapshot("k_snap", "顾青", "黑发少年", "", 0, 10)),
            selectionKeys = listOf("k_girl", "k_boy", "k_snap"),
            cardMetaByKey = mapOf(
                "k_girl" to CharacterCardMeta("k_girl", gender = CharacterCardMeta.GENDER_FEMALE),
                "k_boy" to CharacterCardMeta("k_boy", gender = CharacterCardMeta.GENDER_MALE)
            )
        )
        assertEquals(listOf("girl", "boy", "boy"), profiles.map { it.gender })
        assertEquals(listOf("林晚", "", "顾青"), profiles.map { it.name })
    }

    // 2. BuiltinShotCompiler outfit override & P0 scene/camera protection

    @Test
    fun builtinShotCompilerOverridesOutfitAndProtectsSceneAndCameraInP0() {
        val cast = listOf(
            BuiltinCastMember("k1", "林晚", "silver hair, blue eyes", "school uniform")
        )
        val overridden = BuiltinShotCompiler.compilePrompt(
            shot = BuiltinPlannedShot(
                scene = "snowy courtyard",
                composition = BuiltinComposition(
                    shot = "wide shot",
                    camera = "low angle",
                    layout = "diagonal leading lines, rule of thirds",
                    lighting = "soft dusk glow, warm rim light"
                ),
                interaction = "turning back",
                characters = listOf(
                    BuiltinCharacterPlan(
                        name = "林晚",
                        gender = "girl",
                        outfit = "crimson silk dress",
                        position = BuiltinCharacterPosition(0.3f, 0.5f)
                    )
                )
            ),
            cast = cast,
            promptMaxChars = 80
        )
        val charPrompt = overridden.characterPrompts.single()
        assertTrue("Expected planned outfit override in $charPrompt", charPrompt.contains("crimson silk dress"))
        assertFalse("Default cast outfit must not stack over planned outfit: $charPrompt", charPrompt.contains("school uniform"))

        // Under tight budget, P0 scene + shot + camera survive while P3 layout/lighting drop first.
        assertTrue("Scene must stay in P0: ${overridden.positive}", overridden.positive.contains("snowy courtyard"))
        assertTrue("Shot framing must stay in P0: ${overridden.positive}", overridden.positive.contains("wide shot"))
        assertTrue("Camera angle must stay in P0: ${overridden.positive}", overridden.positive.contains("low angle"))
        assertFalse("P3 layout should yield before P0 under tight budget: ${overridden.positive}", overridden.positive.contains("diagonal leading lines"))

        // When plan.outfit is blank, compiler falls back to cast default outfit.
        val fallback = BuiltinShotCompiler.compilePrompt(
            shot = BuiltinPlannedShot(
                scene = "classroom",
                characters = listOf(
                    BuiltinCharacterPlan(
                        name = "林晚",
                        gender = "girl",
                        outfit = "",
                        position = BuiltinCharacterPosition(0.5f, 0.5f)
                    )
                )
            ),
            cast = cast
        )
        assertTrue(fallback.characterPrompts.single().contains("school uniform"))

        // Unknown character genders never emit 1other / 2others.
        val unknownCount = BuiltinShotCompiler.compilePrompt(
            shot = BuiltinPlannedShot(
                scene = "foggy pier",
                characters = listOf(
                    BuiltinCharacterPlan(name = "路人甲", gender = "", tags = listOf("hoodie")),
                    BuiltinCharacterPlan(name = "路人乙", gender = "unknown", tags = listOf("scarf"))
                )
            ),
            cast = emptyList()
        )
        assertFalse(unknownCount.positive.contains("1other"))
        assertFalse(unknownCount.positive.contains("2others"))
        assertFalse(unknownCount.positive.contains("no humans"))
    }

    // 3. ST `<uc>` positive-pollution filtering & NSFW `sfw` removal

    @Test
    fun stFreezeFiltersPositiveUcPollutionAndStripsConflictingSfwInNsfwShots() {
        val passage = SelectedPassage("st-img-0", 0, 0, 4, "月色如水")
        val input = GenerationSessionInput(
            bookId = 1L,
            chapterIndex = 0,
            stableAnchor = "st-v143",
            passages = listOf(passage),
            bodyHash = "h",
            authorizedChapterIndexes = setOf(0),
            authorizedEndOffsets = mapOf(0 to 4),
            characterSnapshot = emptyList(),
            recipe = ImageRecipe(nsfw = true),
            schemeId = "nai",
            configFingerprint = "cfg",
            director = DirectorPresetSnapshot(
                qualityPrefix = "sfw, masterpiece, best quality",
                negativePrompt = "nsfw, worst quality"
            ),
            stDirector = StDirectorSnapshot(
                presetId = "st1",
                presetName = "ST",
                images = listOf(
                    StDirectorImage(
                        order = 0,
                        regex = "月色如水",
                        sceneComposition = "1.2::nsfw, nude::, sfw, (sfw), 1girl, bedroom",
                        characters = listOf(
                            StDirectorCharacter(
                                index = 0,
                                prompt = "1.1::sfw, soft lighting::, sfw, silver hair, nsfw",
                                centers = "0.5,0.5",
                                uc = "第1个角色:clear face, soft features, Gentle, kind, detailed face, masterpiece, best quality, highres, bad hands, extra digits"
                            )
                        )
                    )
                )
            )
        )
        val caps = ImageCapabilities(tags = true, perCharacterPrompt = true, modelFamily = ModelFamily.NOVELAI_V4)
        val frozen = StPresetFrozenPrompt.freeze(input, PlannedShot("s0", 0, listOf("st-img-0"), "月色"), caps)

        // Positive & character slots strip conflicting standalone `sfw` while keeping `nsfw` and weights intact.
        assertFalse("Conflicting sfw leaked into positive: ${frozen.positive}", Regex("""\bsfw\b""", RegexOption.IGNORE_CASE).containsMatchIn(frozen.positive))
        assertTrue(frozen.positive.contains("1.2::nsfw, nude::"))
        val charPrompt = frozen.character.single()
        assertFalse("Conflicting sfw leaked into char slot: $charPrompt", Regex("""\bsfw\b""", RegexOption.IGNORE_CASE).containsMatchIn(charPrompt))
        assertTrue(charPrompt.contains("1.1::soft lighting::"))
        assertTrue(charPrompt.contains("nsfw"))

        // `<uc>` strips positive face/quality/personality pollution words while keeping true negatives.
        val uc = frozen.characterNegativePrompts.single()
        listOf("clear face", "soft features", "gentle", "kind", "detailed face", "masterpiece", "best quality", "highres").forEach { bad ->
            assertFalse("Positive tag '$bad' leaked into UC: $uc", uc.contains(bad, ignoreCase = true))
        }
        assertTrue(uc.contains("bad hands"))
        assertTrue(uc.contains("extra digits"))

        // Direct sanitizer check keeps weight balance.
        assertEquals(
            "1.2::nsfw, nude::, 1girl",
            NsfwPromptSanitizer.stripConflictingSfwTags("1.2::nsfw, nude::, sfw, (sfw), 1girl")
        )
        assertEquals("1.1::warm glow::, nsfw", NsfwPromptSanitizer.stripConflictingSfwTags("1.1::sfw, warm glow::, nsfw"))
    }

    // 4. In-place redraw stale frozenCharacterPrompts guard

    @Test
    fun inlineRedrawKeepsFrozenSlotsForSameSceneTweaksAndDropsOnHeadcountConflict() {
        val threeSlotRecipe = ImageRecipe(
            style = StyleSpec(presetId = "ink", tags = "ink wash", negative = "lowres"),
            frozenCharacterPrompts = listOf("girl, silver hair", "boy, black hair", "boy, glasses"),
            characterCenters = listOf(
                listOf(SlotCenter(0.2f, 0.5f)),
                listOf(SlotCenter(0.5f, 0.5f)),
                listOf(SlotCenter(0.8f, 0.5f))
            ),
            characterNegativePrompts = listOf("hat", "scarf", "beard")
        )
        val art = IllustrationEntity(
            id = 42L,
            bookId = 7L,
            chapterIndex = 1,
            sourceText = "茶室三人对谈",
            prompt = "1girl, 2boys, tea room",
            imagePath = "old.png",
            recipeJson = ImageRecipeCodec.json.encodeToString(ImageRecipe.serializer(), threeSlotRecipe),
            createdAt = 1L
        )

        // Same-scene tweak without changing headcount keeps frozen slots intact.
        val sameScene = ReaderInlineArtPrompts.inlineRecipeFor(art, "smiling, soft sunlight, tea room", preserveStyleAndRefs = true)
        assertEquals(3, sameScene.frozenCharacterPrompts?.size)
        assertEquals(3, sameScene.characterCenters.size)
        assertEquals(3, sameScene.characterNegativePrompts.size)

        // Matching natural phrase keeps frozen slots intact.
        assertTrue(ReaderInlineArtPrompts.shouldKeepFrozenCharacterSlots(threeSlotRecipe, "1girl and 2boys, sunset", preserveStyleAndRefs = true))

        // Wardrobe swap with matching count keeps slots; conflicting solo/no-humans clears stale slots.
        val wardrobeOk = WardrobeInlineArtBridge.buildWardrobeSwapRecipe(art, "1girl, 2boys, winter coats")
        assertEquals(3, wardrobeOk.frozenCharacterPrompts?.size)

        val conflictSolo = ReaderInlineArtPrompts.inlineRecipeFor(art, "1boy, solo, night street", preserveStyleAndRefs = true)
        assertTrue(conflictSolo.frozenCharacterPrompts.orEmpty().isEmpty())
        assertTrue(conflictSolo.characterCenters.isEmpty())
        assertTrue(conflictSolo.characterNegativePrompts.isEmpty())

        val conflictNoHumans = ReaderInlineArtPrompts.inlineRecipeFor(art, "no humans, snowy peak", preserveStyleAndRefs = true)
        assertTrue(conflictNoHumans.frozenCharacterPrompts.orEmpty().isEmpty())
        assertTrue(conflictNoHumans.characterCenters.isEmpty())
        assertTrue(conflictNoHumans.characterNegativePrompts.isEmpty())

        val conflictCount = ReaderInlineArtPrompts.inlineRecipeFor(art, "2girls, garden", preserveStyleAndRefs = true)
        assertTrue(conflictCount.frozenCharacterPrompts.orEmpty().isEmpty())
        assertTrue(conflictCount.characterCenters.isEmpty())
        assertTrue(conflictCount.characterNegativePrompts.isEmpty())

        // Style preset swap always preserves base character slots, centers, and negative prompts.
        val preset = com.mozhi.reader.core.illustration.vision.StylePreset(id = "oil", name = "油画", styleTags = "oil painting")
        val settings = ImageApiSettings(provider = ImageApiProvider.NOVELAI, model = "nai-diffusion-4-5-full")
        val styleKept = ReaderInlineArtPrompts.buildStylePresetSwapRecipe(art, preset, "oil painting, 1girl, 2boys", null, settings)
        assertEquals(3, styleKept.frozenCharacterPrompts?.size)
        val stylePreserved = ReaderInlineArtPrompts.buildStylePresetSwapRecipe(art, preset, "oil painting, no humans, empty room", null, settings)
        assertEquals(threeSlotRecipe.frozenCharacterPrompts, stylePreserved.frozenCharacterPrompts)
        assertEquals(threeSlotRecipe.characterCenters, stylePreserved.characterCenters)
        assertEquals(threeSlotRecipe.characterNegativePrompts, stylePreserved.characterNegativePrompts)
    }

    // 5. V143 review boundary regressions

    @Test
    fun sceneryShotWithShotKeysReturnsEmptyProfilesAndAddsNoCountTags() {
        val profiles = buildStreamingMultiCharacterProfiles(
            slotCount = 0,
            shotKeys = listOf("k_girl", "k_boy"),
            cast = listOf(LookSpec("l1", "k_girl", "林晚"), LookSpec("l2", "k_boy", "顾青")),
            snapshots = listOf(
                CharacterSnapshot("k_girl", "林晚", "银发少女", "", 0, 10),
                CharacterSnapshot("k_boy", "顾青", "黑发少年", "", 0, 10)
            ),
            cardMetaByKey = mapOf(
                "k_girl" to CharacterCardMeta("k_girl", gender = CharacterCardMeta.GENDER_FEMALE),
                "k_boy" to CharacterCardMeta("k_boy", gender = CharacterCardMeta.GENDER_MALE)
            )
        )
        assertTrue(profiles.isEmpty())

        val refined = MultiCharacterInteractionSupport.refineShot(
            positive = "snowy mountain, dusk, quiet valley",
            characters = emptyList(),
            centers = emptyList(),
            profiles = profiles,
            perCharacterPrompt = true,
            useTags = true
        )
        assertEquals("snowy mountain, dusk, quiet valley", refined.positive)
        assertFalse(refined.countTagsNormalized)
        assertFalse(Regex("""\b\d+\s*(?:girls?|boys?)\b""", RegexOption.IGNORE_CASE).containsMatchIn(refined.positive))
    }

    @Test
    fun duplicateSingularCountTagAddsMissingBoyInsteadOfSkippingAsNaturalPhrase() {
        val cleaned = MultiCharacterInteractionSupport.stripContradictoryCountTags(
            prompt = "1girl, 1girl, night alley",
            actualCharacterCount = 2,
            genders = listOf("girl", "boy"),
            useTags = true
        )
        assertEquals("1boy, 1girl, night alley", cleaned)
        assertEquals(1, Regex("""\b1boy\b""", RegexOption.IGNORE_CASE).findAll(cleaned).count())
        assertEquals(1, Regex("""\b1girl\b""", RegexOption.IGNORE_CASE).findAll(cleaned).count())
    }

    @Test
    fun stylePresetSwapPreservesFrozenSlotsWhenRewrittenPositiveOmitsCountTags() {
        val twoSlotRecipe = ImageRecipe(
            style = StyleSpec(presetId = "ink", tags = "ink wash", negative = "lowres"),
            frozenCharacterPrompts = listOf("girl, silver hair", "boy, black hair"),
            characterCenters = listOf(listOf(SlotCenter(0.3f, 0.5f)), listOf(SlotCenter(0.7f, 0.5f))),
            characterNegativePrompts = listOf("black hair", "silver hair")
        )
        val art = IllustrationEntity(
            id = 43L,
            bookId = 7L,
            chapterIndex = 1,
            sourceText = "夜巷双人重逢",
            prompt = "1girl, 1boy, night alley",
            imagePath = "old_pair.png",
            recipeJson = ImageRecipeCodec.json.encodeToString(ImageRecipe.serializer(), twoSlotRecipe),
            createdAt = 2L
        )
        val preset = com.mozhi.reader.core.illustration.vision.StylePreset(id = "watercolor", name = "水彩", styleTags = "watercolor")
        val settings = ImageApiSettings(provider = ImageApiProvider.NOVELAI, model = "nai-diffusion-4-5-full")
        val swapped = ReaderInlineArtPrompts.buildStylePresetSwapRecipe(art, preset, "watercolor, soft lighting, night alley", null, settings)
        assertEquals(twoSlotRecipe.frozenCharacterPrompts, swapped.frozenCharacterPrompts)
        assertEquals(twoSlotRecipe.characterCenters, swapped.characterCenters)
        assertEquals(twoSlotRecipe.characterNegativePrompts, swapped.characterNegativePrompts)
    }

    @Test
    fun stripNovelNamesAndRefineShotPreservePositiveAndNegativeNovelAiWeights() {
        val profiles = listOf(
            MultiCharacterProfile(key = "song", name = "宋怜月", gender = "female"),
            MultiCharacterProfile(key = "xie", name = "谢盛", gender = "male")
        )
        val prompt = "-5::artist_collaboration::, 3::artist:herohero_(higashi_no_dou)::, " +
            "1.2::warm candlelight::, 1.3::宋怜月 smiling::, 1.4::谢盛::, 宋怜月: leaning close, 1girl, 1boy"
        val stripped = MultiCharacterInteractionSupport.stripNovelNames(prompt, profiles, useTags = true)
        assertTrue(stripped.contains("-5::artist_collaboration::"))
        assertTrue(stripped.contains("3::artist:herohero_(higashi_no_dou)::"))
        assertTrue(stripped.contains("1.2::warm candlelight::"))
        assertTrue(stripped.contains("1.3::smiling::"))
        assertTrue(stripped.contains("leaning close"))
        assertFalse(stripped.contains("宋怜月"))
        assertFalse(stripped.contains("谢盛"))

        val refined = MultiCharacterInteractionSupport.refineShot(
            positive = prompt,
            characters = listOf("girl, 1.2::black hair::, 宋怜月", "boy, -1::glasses::, 谢盛"),
            centers = listOf("0.3,0.5", "0.7,0.5"),
            profiles = profiles,
            perCharacterPrompt = true,
            useTags = true
        )
        val caps = com.mozhi.reader.ai.media.ImageCapabilities(
            maxCharacters = 6,
            perCharacterPrompt = true,
            tags = true,
            multilingual = false
        )
        com.mozhi.reader.ai.stpreset.StPresetFrozenPrompt.validate(
            positive = refined.positive,
            negative = "lowres",
            characters = refined.characters,
            capabilities = caps
        )
        assertTrue(refined.positive.contains("-5::artist_collaboration::"))
        assertTrue(refined.positive.contains("3::artist:herohero_(higashi_no_dou)::"))
        assertTrue(refined.characters[0].contains("1.2::black hair::"))
        assertTrue(refined.characters[1].contains("-1::glasses::"))
    }
}
