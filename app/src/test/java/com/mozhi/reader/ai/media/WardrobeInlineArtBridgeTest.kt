package com.mozhi.reader.ai.media

import com.mozhi.reader.ai.novel.CharacterWardrobeEntry
import com.mozhi.reader.ai.novel.CharacterWardrobeItem
import com.mozhi.reader.ai.novel.NovelMarkDirector
import com.mozhi.reader.ai.novel.NovelStageRepository
import com.mozhi.reader.ai.novel.outfitSignature
import com.mozhi.reader.core.database.entity.ChapterStageMarkEntity
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.database.entity.StageArtAssetEntity
import com.mozhi.reader.core.datastore.StageSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WardrobeInlineArtBridgeTest {
    private val sigCrimson = outfitSignature("linwan", "crimson silk dress, gold hairpin")
    private val sigWinter = outfitSignature("linwan", "white wool cloak, blue scarf")

    private val drawnCrimson = StageArtAssetEntity(
        bookId = 1L,
        kind = NovelStageRepository.ASSET_SPRITE_OUTFIT,
        name = "linwan@2#$sigCrimson",
        illustrationId = 101L,
        prompt = "2|$sigCrimson|crimson silk dress, gold hairpin",
        createdAt = 10L
    )

    private val undrawnWinterMark = ChapterStageMarkEntity(
        bookId = 1L,
        chapterIndex = 4,
        sourceRevision = "rev1",
        status = NovelMarkDirector.STATUS_DONE,
        marksJson = """{"outfits":[{"name":"林晚","outfit":"white wool cloak, blue scarf","summary":"素白冬氅"}]}""",
        updatedAt = 20L
    )

    private val baseLook = LookSpec(
        id = "look-linwan",
        characterKey = "linwan",
        name = "林晚",
        sinceChapter = 0,
        natural = "long silver hair, amber eyes, wearing a plain white dress",
        tags = "silver hair, amber eyes, white dress, boots",
        referenceIds = listOf("face-ref-1"),
        referenceStrength = 0.7f,
        fidelity = 0.9f,
        source = "manual"
    )

    @Test
    fun explicitPreferredOutfitOverridesDefaultBaseAndReturnsSpritePath() {
        val resolved = WardrobeInlineArtBridge.resolveOutfitForCharacter(
            bookId = 1L,
            characterKey = "linwan",
            characterName = "林晚",
            chapterIndex = 5,
            preferredOutfits = mapOf("1:linwan" to sigCrimson),
            assets = listOf(drawnCrimson),
            marks = listOf(undrawnWinterMark),
            validImagePaths = mapOf(101L to "/tmp/linwan_crimson.png"),
            baseOutfitPrompt = "white cotton dress",
            isNsfw = false
        )

        assertEquals(WardrobeOutfitSource.PREFERRED, resolved.source)
        assertEquals(sigCrimson, resolved.signature)
        assertEquals("crimson silk dress, gold hairpin", resolved.outfitPrompt)
        assertEquals(2, resolved.chapterIndex)
        assertEquals("/tmp/linwan_crimson.png", resolved.referenceImagePath)

        val updatedLook = WardrobeInlineArtBridge.applyOutfitToLook(baseLook, resolved, tags = true)
        assertTrue(updatedLook.tags.contains("crimson silk dress"))
        assertTrue(updatedLook.tags.contains("silver hair"))
        assertTrue(updatedLook.tags.contains("amber eyes"))
        assertFalse(updatedLook.tags.contains("white dress"))
        assertEquals(listOf("face-ref-1"), updatedLook.referenceIds)
    }

    @Test
    fun explicitPreferredUndrawnMarkResolvesFromDoneChapterMarks() {
        val resolved = WardrobeInlineArtBridge.resolveOutfitForCharacter(
            bookId = 1L,
            characterKey = "linwan",
            characterName = "林晚",
            chapterIndex = 5,
            preferredOutfits = mapOf("1:linwan" to sigWinter),
            assets = listOf(drawnCrimson),
            marks = listOf(undrawnWinterMark),
            validImagePaths = mapOf(101L to "/tmp/linwan_crimson.png"),
            baseOutfitPrompt = "white cotton dress",
            isNsfw = false
        )

        assertEquals(WardrobeOutfitSource.PREFERRED, resolved.source)
        assertEquals(sigWinter, resolved.signature)
        assertEquals("white wool cloak, blue scarf", resolved.outfitPrompt)
        assertEquals("素白冬氅", resolved.summary)
        assertEquals(4, resolved.chapterIndex)
        assertNull(resolved.referenceImagePath)
    }

    @Test
    fun baseOutfitChoiceFallsBackToDefaultBaseIgnoringTimelineAsset() {
        val resolved = WardrobeInlineArtBridge.resolveOutfitForCharacter(
            bookId = 1L,
            characterKey = "linwan",
            characterName = "林晚",
            chapterIndex = 5,
            preferredOutfits = mapOf("1:linwan" to StageSettings.BASE_OUTFIT_CHOICE),
            assets = listOf(drawnCrimson),
            marks = listOf(undrawnWinterMark),
            validImagePaths = mapOf(101L to "/tmp/linwan_crimson.png"),
            baseOutfitPrompt = "white cotton dress",
            isNsfw = false
        )

        assertEquals(WardrobeOutfitSource.DEFAULT_BASE, resolved.source)
        assertEquals(StageSettings.BASE_OUTFIT_CHOICE, resolved.signature)
        assertEquals("white cotton dress", resolved.outfitPrompt)
        assertNull(resolved.referenceImagePath)

        val untouchedLook = WardrobeInlineArtBridge.applyOutfitToLook(baseLook, resolved, tags = true)
        assertEquals(baseLook, untouchedLook)
    }

    @Test
    fun timelineFallsBackToLatestDrawnOutfitBeforeChapterOrBaseWhenEarlier() {
        val atOrAfter = WardrobeInlineArtBridge.resolveOutfitForCharacter(
            bookId = 1L,
            characterKey = "linwan",
            characterName = "林晚",
            chapterIndex = 3,
            preferredOutfits = emptyMap(),
            assets = listOf(drawnCrimson),
            marks = listOf(undrawnWinterMark),
            validImagePaths = mapOf(101L to "/tmp/linwan_crimson.png"),
            baseOutfitPrompt = "white cotton dress",
            isNsfw = false
        )
        assertEquals(WardrobeOutfitSource.CHAPTER_TIMELINE, atOrAfter.source)
        assertEquals("crimson silk dress, gold hairpin", atOrAfter.outfitPrompt)

        val beforeDrawn = WardrobeInlineArtBridge.resolveOutfitForCharacter(
            bookId = 1L,
            characterKey = "linwan",
            characterName = "林晚",
            chapterIndex = 1,
            preferredOutfits = emptyMap(),
            assets = listOf(drawnCrimson),
            marks = listOf(undrawnWinterMark),
            validImagePaths = mapOf(101L to "/tmp/linwan_crimson.png"),
            baseOutfitPrompt = "white cotton dress",
            isNsfw = false
        )
        assertEquals(WardrobeOutfitSource.DEFAULT_BASE, beforeDrawn.source)
        assertEquals("white cotton dress", beforeDrawn.outfitPrompt)
    }

    @Test
    fun nsfwModeStrictlySuppressesWardrobeAndDefaultClothingKeepingFaceLock() {
        assertTrue(WardrobeInlineArtBridge.isIntimateOrNsfw(explicitNsfw = true))
        assertTrue(WardrobeInlineArtBridge.isIntimateOrNsfw(explicitNsfw = false, sourceText = "红烛摇曳，两人衣衫尽褪，赤身裸体相拥。"))
        assertTrue(WardrobeInlineArtBridge.isIntimateOrNsfw(explicitNsfw = false, prompt = "1girl, silver hair, nude, bed"))
        assertFalse(WardrobeInlineArtBridge.isIntimateOrNsfw(explicitNsfw = false, sourceText = "清晨窗外飘起细雨，她提灯走进长廊。"))

        val resolvedNsfw = WardrobeInlineArtBridge.resolveOutfitForCharacter(
            bookId = 1L,
            characterKey = "linwan",
            characterName = "林晚",
            chapterIndex = 5,
            preferredOutfits = mapOf("1:linwan" to sigCrimson),
            assets = listOf(drawnCrimson),
            marks = listOf(undrawnWinterMark),
            validImagePaths = mapOf(101L to "/tmp/linwan_crimson.png"),
            baseOutfitPrompt = "white cotton dress",
            isNsfw = true
        )
        assertEquals(WardrobeOutfitSource.NSFW_SUPPRESSED, resolvedNsfw.source)
        assertEquals("", resolvedNsfw.outfitPrompt)
        assertNull(resolvedNsfw.referenceImagePath)
        assertNull(resolvedNsfw.signature)

        val baseRecipe = ImageRecipe(
            style = StyleSpec(
                presetId = "ink-warm",
                negative = "nsfw, nude, lowres, worst quality, bad anatomy"
            ),
            cast = listOf(baseLook),
            shot = ShotSpec(
                cast = listOf("linwan"),
                wardrobe = "crimson silk dress",
                characterSlots = listOf(CharacterSlot(characterKey = "linwan", wardrobe = "white dress", pose = "lying"))
            ),
            references = listOf(ReferenceSpec("face-ref-1", ReferenceKind.CHARACTER, "linwan", 0.7f)),
            nsfw = false
        )

        val sanitized = WardrobeInlineArtBridge.applyWardrobeToRecipe(
            recipe = baseRecipe,
            resolvedByKey = mapOf("linwan" to resolvedNsfw),
            isNsfw = true,
            tags = true
        )
        assertTrue(sanitized.nsfw)
        assertEquals("", sanitized.shot.wardrobe)
        assertEquals("", sanitized.shot.characterSlots.first().wardrobe)
        assertEquals("lying", sanitized.shot.characterSlots.first().pose)
        val castLook = sanitized.cast.first()
        assertTrue(castLook.tags.contains("silver hair"))
        assertTrue(castLook.tags.contains("amber eyes"))
        assertFalse(castLook.tags.contains("white dress"))
        assertFalse(castLook.tags.contains("crimson"))
        assertEquals(listOf("face-ref-1"), castLook.referenceIds)
        assertEquals(listOf("face-ref-1"), sanitized.references.map { it.assetId })
        assertFalse(sanitized.style.negative.contains("nsfw"))
        assertFalse(sanitized.style.negative.contains("nude"))
        assertTrue(sanitized.style.negative.contains("lowres"))
    }

    @Test
    fun wardrobeSwapInstructionAndRecipeLockOriginalStyleAndReferences() {
        val outfitItem = CharacterWardrobeItem(
            signature = sigCrimson,
            characterKey = "linwan",
            characterName = "林晚",
            chapterIndex = 2,
            outfit = "crimson silk dress, gold hairpin, change style wording test",
            summary = "绯红丝裙",
            imagePath = "/tmp/linwan_crimson.png",
            illustrationId = 101L,
            isDrawn = true,
            isPreferred = true
        )
        val baseItem = CharacterWardrobeItem(
            signature = StageSettings.BASE_OUTFIT_CHOICE,
            characterKey = "linwan",
            characterName = "林晚",
            chapterIndex = 0,
            outfit = "",
            summary = "",
            isDrawn = true,
            isBase = true
        )

        val swapInstruction = WardrobeInlineArtBridge.buildWardrobeSwapInstruction(baseItem.copy(outfit = "plain white robe"))
        assertFalse(ReaderInlineArtPrompts.isStyleChangeInstruction(swapInstruction))
        assertTrue(swapInstruction.contains("林晚"))
        assertTrue(swapInstruction.contains("plain white robe"))

        val originalRecipe = ImageRecipe(
            style = StyleSpec(
                presetId = "watercolor-v2",
                fixedPositive = "artist:foo, soft paper",
                negative = "nsfw, lowres, watermark",
                referenceIds = listOf("style-ref-1")
            ),
            cast = listOf(baseLook),
            references = listOf(
                ReferenceSpec("face-ref-1", ReferenceKind.CHARACTER, "linwan", 0.7f),
                ReferenceSpec("style-ref-1", ReferenceKind.STYLE, null, 0.5f)
            ),
            generation = RecipeGenerationParameters(steps = 28, sampler = "k_euler_ancestral", scale = 6.5f),
            generationChannelPresetId = "nai-uncensored",
            generationChannelBound = true,
            generationChannelConfigHash = "hash-123",
            characterCenters = listOf(listOf(SlotCenter(0.5f, 0.4f))),
            nsfw = true
        )
        val art = IllustrationEntity(
            id = 55L,
            bookId = 1L,
            chapterIndex = 3,
            sourceText = "红烛摇曳",
            prompt = "1girl, silver hair, amber eyes, white dress",
            imagePath = "/tmp/original.png",
            recipeJson = originalRecipe.encode(),
            castKeys = """["linwan"]""",
            createdAt = 99L
        )

        val swappedRecipe = WardrobeInlineArtBridge.buildWardrobeSwapRecipe(
            art = art,
            positive = "1girl, silver hair, amber eyes, crimson silk dress, gold hairpin"
        )
        // Even though the outfit string contains "change style", style & refs stay 100% locked!
        assertEquals("watercolor-v2", swappedRecipe.style.presetId)
        assertEquals("artist:foo, soft paper", swappedRecipe.style.fixedPositive)
        assertEquals(listOf("style-ref-1"), swappedRecipe.style.referenceIds)
        assertEquals(listOf("face-ref-1", "style-ref-1"), swappedRecipe.references.map { it.assetId })
        assertEquals("nai-uncensored", swappedRecipe.generationChannelPresetId)
        assertTrue(swappedRecipe.generationChannelBound)
        assertEquals("hash-123", swappedRecipe.generationChannelConfigHash)
        assertEquals(28, swappedRecipe.generation?.steps)
        assertEquals(listOf(listOf(SlotCenter(0.5f, 0.4f))), swappedRecipe.characterCenters)
        assertTrue(swappedRecipe.nsfw)
        assertFalse(swappedRecipe.style.negative.contains("nsfw"))
        assertTrue(swappedRecipe.style.negative.contains("lowres"))

        val entries = listOf(
            CharacterWardrobeEntry("shenyan", "沈砚", isProtagonist = false, items = listOf(outfitItem.copy(characterKey = "shenyan", characterName = "沈砚"))),
            CharacterWardrobeEntry("linwan", "林晚", isProtagonist = true, items = listOf(outfitItem))
        )
        val (ordered, matched) = WardrobeInlineArtBridge.orderWardrobeEntriesForArt(entries, art)
        assertEquals(listOf("linwan", "shenyan"), ordered.map { it.characterKey })
        assertEquals(setOf("linwan"), matched)
        assertNotNull(outfitItem.imagePath)
    }
}
