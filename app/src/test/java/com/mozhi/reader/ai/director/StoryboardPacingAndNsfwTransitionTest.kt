package com.mozhi.reader.ai.director

import com.mozhi.reader.ai.client.ChatRole
import com.mozhi.reader.ai.illustrationv2.CharacterSnapshot
import com.mozhi.reader.ai.illustrationv2.GenerationSessionInput
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ai.lorebook.LoreSnapshot
import com.mozhi.reader.ai.media.CharacterSlot
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.ai.media.ReferenceKind
import com.mozhi.reader.ai.media.ReferenceSpec
import com.mozhi.reader.ai.media.ShotSpec
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.core.illustrationv2.host.ChapterNsfwRoutingSupport
import com.mozhi.reader.core.illustrationv2.host.StDirectorFloorSupport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StoryboardPacingAndNsfwTransitionTest {

    @Test
    fun consecutiveFourShotsRotateScalesAndAvoidFrontStandingRepeats() {
        val tracker = ShotPacingTracker()
        val chosenScales = mutableListOf<ShotScale>()

        val first = tracker.record("close-up, front view, standing, looking at viewer")
        assertNotNull(first)
        assertEquals(ShotScale.CLOSE_UP, first!!.scale)
        assertTrue(first.isFrontStanding)
        chosenScales += first.scale

        repeat(3) { step ->
            val suggestion = tracker.suggestNext(hasMultipleCharacters = (step == 0))
            assertNotNull("Expected pacing suggestion for shot ${step + 2}", suggestion)
            assertNotEquals(
                "Adjacent shots must not repeat the same scale",
                chosenScales.last(),
                suggestion!!.preferredScale
            )
            assertTrue(chosenScales.last() in suggestion.avoidedScales)
            chosenScales += suggestion.preferredScale
            tracker.recordScale(suggestion.preferredScale, suggestion.guideTags)
        }

        assertTrue(
            "Four consecutive shots should cover at least 3 distinct scales, got $chosenScales",
            chosenScales.toSet().size >= 3
        )
        assertTrue(tracker.previousCompositionSummaries().isNotEmpty())
    }

    @Test
    fun explicitUserCompositionAlwaysWinsOverAutoPacing() {
        val tracker = ShotPacingTracker()
        tracker.record("close-up, portrait")

        assertNull(
            tracker.suggestNext(
                hasMultipleCharacters = false,
                explicitUserInstruction = "请严格使用特写镜头拍摄主角眼神"
            )
        )
        assertNull(
            ShotPacingPlanner.suggestNext(
                recent = tracker.recent(),
                explicitUserInstruction = "wide shot of the rainy alley"
            )
        )

        val suggestion = tracker.suggestNext(hasMultipleCharacters = true)
        assertNotNull(suggestion)
        val promptWithExplicitFraming = "1girl, 1boy, close-up, moonlight"
        assertEquals(
            promptWithExplicitFraming,
            ShotPacingPlanner.injectGentleTags(promptWithExplicitFraming, suggestion, useTags = true)
        )

        val promptWithoutFraming = "1girl, 1boy, moonlight"
        val injected = ShotPacingPlanner.injectGentleTags(promptWithoutFraming, suggestion, useTags = true)
        assertTrue(injected.startsWith(promptWithoutFraming))
        assertTrue(injected.length > promptWithoutFraming.length)

        val explicitInstruction = "Use over-the-shoulder angle"
        assertEquals(
            explicitInstruction,
            ShotPacingPlanner.appendGuidance(explicitInstruction, suggestion, tracker.recent())
        )
    }

    @Test
    fun directorPromptBuilderIncludesOptionalPacingGuidanceOnlyWhenAppropriate() {
        val preset = DirectorPresetSnapshot(
            id = "test",
            name = "Test",
            targetModelType = DirectorModelType.TAG,
            systemPrompt = "SYSTEM"
        )
        val baseMessages = DirectorPromptBuilder.build(
            preset = preset,
            constant = emptyList(),
            triggered = emptyList(),
            selection = "她回头望去"
        )
        assertFalse(baseMessages.last().content.contains("分镜节奏参考"))

        val withPacing = DirectorPromptBuilder.build(
            preset = preset,
            constant = emptyList(),
            triggered = emptyList(),
            selection = "她回头望去",
            pacingGuidance = "【分镜呼吸感建议】上一镜为特写，建议拉开至广角氛围"
        )
        assertEquals(listOf(ChatRole.SYSTEM, ChatRole.USER), withPacing.map { it.role })
        assertTrue(withPacing.last().content.contains("分镜节奏参考"))

        val overridden = DirectorPromptBuilder.build(
            preset = preset,
            constant = emptyList(),
            triggered = emptyList(),
            selection = "她回头望去",
            instruction = "特写拍摄她的眼睛",
            pacingGuidance = "【分镜呼吸感建议】上一镜为特写，建议拉开至广角氛围"
        )
        assertFalse(overridden.last().content.contains("分镜节奏参考"))
    }

    @Test
    fun multiCharacterNativeModeFixesCountsCentersInteractionAndNegativeIsolation() {
        val profiles = listOf(
            MultiCharacterProfile(key = "lin", name = "林清欢", gender = "girl", hairColor = "silver hair", eyeColor = "blue eyes"),
            MultiCharacterProfile(key = "shen", name = "沈昭", gender = "girl", hairColor = "black hair", eyeColor = "crimson eyes")
        )
        val refined = MultiCharacterInteractionSupport.refineShot(
            positive = "masterpiece, 2girls, 1girl, solo, 林清欢, library, holding hands",
            characters = listOf(
                "林清欢, silver hair, blue eyes, white dress, smiling",
                "沈昭, black hair, crimson eyes, dark coat, gentle smile"
            ),
            centers = listOf("0.5,0.5", "0.5,0.5"),
            characterNegatives = listOf("bad hands", "blurry"),
            profiles = profiles,
            interactionHint = "两人十指相扣对视",
            perCharacterPrompt = true,
            useTags = true,
            multilingual = false,
            isNsfw = false
        )

        assertTrue(refined.countTagsNormalized)
        assertFalse(refined.flattenedWithSegments)
        assertTrue(refined.positive.contains("2girls"))
        assertFalse(refined.positive.contains("solo"))
        assertFalse(Regex("""\b1girl\b""").containsMatchIn(refined.positive))
        assertFalse(refined.positive.contains("林清欢"))
        assertFalse(refined.characters[0].contains("林清欢"))
        assertFalse(refined.characters[1].contains("沈昭"))

        assertEquals(listOf("0.3,0.5", "0.7,0.5"), refined.centers)
        assertTrue(refined.characters[0].contains("on left"))
        assertTrue(refined.characters[1].contains("on right"))
        assertTrue(refined.characters[0].contains("source#holding hands"))
        assertTrue(refined.characters[1].contains("target#holding hands"))

        assertTrue(refined.characterNegatives[0].contains("bad hands"))
        assertTrue(refined.characterNegatives[0].contains("black hair"))
        assertTrue(refined.characterNegatives[0].contains("crimson eyes"))
        assertFalse(refined.characterNegatives[0].contains("silver hair"))
        assertTrue(refined.characterNegatives[1].contains("blurry"))
        assertTrue(refined.characterNegatives[1].contains("silver hair"))
        assertTrue(refined.characterNegatives[1].contains("blue eyes"))
        assertFalse(refined.characterNegatives[1].contains("black hair"))
    }

    @Test
    fun multiCharacterFlattenedModeEmitsCleanPositionalSegmentsWithoutSolo() {
        val refined = MultiCharacterInteractionSupport.refineShot(
            positive = "masterpiece, 1girl, 1boy, solo, rainy street",
            characters = listOf(
                "girl, silver hair, blue eyes, umbrella",
                "boy, black hair, amber eyes, trench coat"
            ),
            centers = listOf("0.5,0.5", "0.5,0.5"),
            perCharacterPrompt = false,
            useTags = true,
            multilingual = false,
            isNsfw = false
        )

        assertTrue(refined.flattenedWithSegments)
        assertTrue(refined.characters.isEmpty())
        assertTrue(refined.centers.isEmpty())
        assertFalse(refined.positive.contains("solo"))
        assertTrue(refined.positive.contains("left character:"))
        assertTrue(refined.positive.contains("right character:"))
        assertTrue(refined.positive.contains("silver hair"))
        assertTrue(refined.positive.contains("black hair"))
        assertTrue(refined.warnings.any { it.contains("分段式") })
    }

    @Test
    fun crossChapterSfwToNsfwToSfwTransitionStripsAndRestoresCleanly() {
        val refHash = "a".repeat(64)
        val styleHash = "b".repeat(64)
        val passage = SelectedPassage("p1", 10, 0, 12, "0123456789ab", "anchor-10")
        val dailyInput = GenerationSessionInput(
            bookId = 7L,
            chapterIndex = 10,
            stableAnchor = "anchor-10",
            passages = listOf(passage),
            bodyHash = "body-10",
            authorizedChapterIndexes = setOf(10, 1),
            authorizedEndOffsets = mapOf(10 to 12, 1 to 50),
            characterSnapshot = listOf(
                CharacterSnapshot(
                    key = "lin",
                    name = "林清欢",
                    appearance = "silver hair, blue eyes, white dress",
                    wardrobe = "academy uniform",
                    sourceChapterIndex = 1,
                    sourceEndOffset = 30,
                    permanentAppearance = "silver hair, blue eyes",
                    outfitSplitActive = true
                )
            ),
            lore = LoreSnapshot(fingerprint = "lore-fp"),
            recipe = ImageRecipe(
                style = StyleSpec(negative = "nsfw, nude, watermark, lowres", referenceIds = listOf("ref-style")),
                cast = listOf(
                    LookSpec(
                        id = "look-1",
                        characterKey = "lin",
                        name = "林清欢",
                        sinceChapter = 1,
                        natural = "silver hair, blue eyes, white dress",
                        tags = "silver hair, blue eyes, white dress",
                        referenceIds = listOf("ref-lin")
                    )
                ),
                shot = ShotSpec(
                    wardrobe = "pleated skirt",
                    characterSlots = listOf(CharacterSlot("lin", wardrobe = "school uniform"))
                ),
                references = listOf(
                    ReferenceSpec("ref-lin", ReferenceKind.CHARACTER, characterKey = "lin"),
                    ReferenceSpec("ref-style", ReferenceKind.STYLE, characterKey = null)
                ),
                referenceVersions = mapOf("ref-lin" to refHash, "ref-style" to styleHash),
                nsfw = false,
                taskInstruction = "保持柔和灯光"
            ),
            schemeId = "nai",
            configFingerprint = "cfg-fp",
            fullChapterAuthorized = true,
            director = DirectorPresetSnapshot(
                systemPrompt = "director",
                negativePrompt = "nsfw, explicit, bad anatomy, lowres"
            )
        )

        // 1. Entering intimate / NSFW chapter: strip wardrobe & shot wardrobe, preserve permanent face & face-lock ref.
        val nsfwInstruction = ChapterNsfwRoutingSupport.appendNsfwGuidance(dailyInput.recipe.taskInstruction, isNsfw = true)
        val nsfwInput = ChapterNsfwRoutingSupport.applyNsfwSnapshot(
            dailyInput.copy(recipe = dailyInput.recipe.copy(taskInstruction = nsfwInstruction)),
            isNsfw = true
        )
        assertTrue(nsfwInput.recipe.nsfw)
        assertTrue(ChapterNsfwRoutingSupport.enforceUncensoredModel(isNsfw = true, requestedUseUncensored = false))
        assertEquals("silver hair, blue eyes", nsfwInput.characterSnapshot.single().appearance)
        assertEquals("", nsfwInput.characterSnapshot.single().wardrobe)
        assertEquals("", nsfwInput.recipe.shot.wardrobe)
        assertEquals("", nsfwInput.recipe.shot.characterSlots.single().wardrobe)
        assertTrue(nsfwInput.recipe.references.any { it.assetId == "ref-lin" })
        assertFalse(nsfwInput.director.negativePrompt.contains("nsfw"))
        assertFalse(nsfwInput.director.negativePrompt.contains("explicit"))
        assertTrue(nsfwInput.director.negativePrompt.contains("bad anatomy"))
        assertFalse(nsfwInput.recipe.style.negative.contains("nsfw"))
        assertFalse(nsfwInput.recipe.style.negative.contains("nude"))
        assertTrue(nsfwInput.recipe.style.negative.contains("watermark"))

        // 2. Returning to ordinary SFW chapter: reset flags/guidance and sanitize previous intimate ledger/tail.
        val backToSfw = ChapterNsfwRoutingSupport.applyNsfwSnapshot(nsfwInput, isNsfw = false)
        assertFalse(backToSfw.recipe.nsfw)
        assertFalse(backToSfw.recipe.taskInstruction.contains("NSFW 成人向"))
        assertTrue(backToSfw.recipe.taskInstruction.contains("保持柔和灯光"))
        assertFalse(ChapterNsfwRoutingSupport.enforceUncensoredModel(isNsfw = false, requestedUseUncensored = false))

        val mixedLedger = """
            场景：二楼卧室，窗外细雨
            林清欢：赤身裸体，衣衫尽褪，躺在锦被上
            情绪：清晨醒来，准备出门去书院
        """.trimIndent()
        val sanitizedLedger = ChapterNsfwRoutingSupport.sanitizeLedgerForSfw(mixedLedger)
        assertTrue(sanitizedLedger.contains("二楼卧室"))
        assertTrue(sanitizedLedger.contains("准备出门去书院"))
        assertFalse(sanitizedLedger.contains("赤身裸体"))
        assertFalse(sanitizedLedger.contains("衣衫尽褪"))

        val explicitTail = """
            红烛摇曳，两人赤身裸体相拥在锦被之中，低声娇喘。
            天色微亮，窗外传来早市的吆喝声。
        """.trimIndent()
        val sanitizedTail = ChapterNsfwRoutingSupport.sanitizePreviousTailForSfw(explicitTail, prevChapterWasNsfw = true)
        assertFalse(sanitizedTail.contains("赤身裸体"))
        assertFalse(sanitizedTail.contains("娇喘"))
        assertTrue(sanitizedTail.contains("早市的吆喝声"))

        // 3. ST floor helper honors pacing guidance and defers to explicit framing.
        val stGuidance = StDirectorFloorSupport.pacingGuidanceFromCompositions(
            compositions = listOf("close-up / portrait"),
            instruction = "",
            hasMultipleCharacters = true
        )
        assertTrue(stGuidance.contains("分镜呼吸感建议"))
        assertEquals(
            "",
            StDirectorFloorSupport.pacingGuidanceFromCompositions(
                compositions = listOf("close-up / portrait"),
                instruction = "请用特写拍摄",
                hasMultipleCharacters = true
            )
        )
    }
}
