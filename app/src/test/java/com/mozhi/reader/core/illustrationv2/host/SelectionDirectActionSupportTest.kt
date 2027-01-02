package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.ai.director.DirectorModelType
import com.mozhi.reader.ai.director.DirectorPreset
import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.director.DirectorPresets
import com.mozhi.reader.ai.illustrationv2.CharacterSnapshot
import com.mozhi.reader.ai.illustrationv2.FrozenPrompt
import com.mozhi.reader.ai.illustrationv2.GenerationSession
import com.mozhi.reader.ai.illustrationv2.GenerationSessionInput
import com.mozhi.reader.ai.illustrationv2.PlannedShot
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ai.illustrationv2.ShotStatus
import com.mozhi.reader.ai.illustrationv2.ShotVersion
import com.mozhi.reader.ai.illustrationv2.sessionFingerprint
import com.mozhi.reader.ai.illustrationv2.validateDirectedFields
import com.mozhi.reader.ai.lorebook.LoreHits
import com.mozhi.reader.ai.lorebook.LoreSnapshot
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.RecipeAssembler
import com.mozhi.reader.ai.media.ShotSpec
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.feature.illustrationv2.ReviewStatus
import com.mozhi.reader.feature.illustrationv2.host.toIllustrationUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectionDirectActionSupportTest {

    private val naiCaps = ImageCapabilities(
        tags = true,
        perCharacterPrompt = true,
        seed = true
    )

    @Test
    fun parsesStructuredSceneAndMultiCharacterSlotsIntoNativeNovelAiFrozenPrompt() {
        val raw = """
            <scene>
            1girl, 1boy, dynamic low angle, rooftop leap under moonlight, flowing sleeves, windblown night mist
            </scene>
            <char center="0.32,0.48">
            boy, young adult, lean build, dark navy hanfu, leaning forward mid-stride, right hand gripping sword hilt, looking at the black-haired woman, source#looking at another
            </char>
            <char center="0.68,0.52">
            girl, tall woman, ornate crimson palace robes, black hair in high updo, golden phoenix hairpin, arched back mid-leap, left hand holding emerald lantern, looking at the young man, target#looking at another
            </char>
        """.trimIndent()

        val parsed = SelectionDirectActionSupport.parseStructuredReply(raw)
        assertNotNull(parsed)
        assertEquals(2, parsed!!.characters.size)
        assertEquals("0.32,0.48", parsed.characters[0].center)
        assertEquals("0.68,0.52", parsed.characters[1].center)

        val actionPreset = DirectorPresets.builtIn().first { it.id == DirectorPresets.ACTION_MULTICHAR_ID }
        val input = GenerationSessionInput(
            bookId = 7L,
            chapterIndex = 20,
            stableAnchor = "anchor",
            passages = listOf(SelectedPassage("p1", 20, 0, 20, "她纵身跃起，与他四目相对。", "anchor")),
            bodyHash = "body-1",
            authorizedChapterIndexes = setOf(20),
            authorizedEndOffsets = mapOf(20 to 20),
            characterSnapshot = listOf(
                CharacterSnapshot("xie", "谢盛", "black hair", "dark navy hanfu", 0, 20),
                CharacterSnapshot("zhao", "昭宁公主", "black hair, crimson eyes", "crimson palace robes", 0, 20)
            ),
            lore = LoreSnapshot(bookId = 7L, libraryVersion = 1, fingerprint = "lore-1"),
            recipe = ImageRecipe(style = StyleSpec(tags = "anime"), shot = ShotSpec()),
            schemeId = "nai45",
            configFingerprint = "cfg-1",
            director = DirectorPresetSnapshot.from(actionPreset)
        )

        val frozen = SelectionDirectActionSupport.freezeStructuredReply(
            input = input,
            parsed = parsed,
            hits = LoreHits(),
            selectionText = "她纵身跃起，与他四目相对。",
            capabilities = naiCaps
        )

        assertEquals(2, frozen.character.size)
        assertEquals(2, frozen.recipe.frozenCharacterPrompts?.size)
        assertEquals(2, frozen.recipe.characterCenters.size)
        assertEquals(2, frozen.characterNegativePrompts.size)
        val assembled = RecipeAssembler.assemble(frozen.recipe, naiCaps)
        assertEquals(frozen.positive, assembled.prompt)
        assertEquals(frozen.negative, assembled.negative)
        assertEquals(frozen.character, assembled.characterPrompts)
        assertEquals(frozen.characterNegativePrompts, assembled.characterNegativePrompts)
        assertEquals(frozen.recipe.characterCenters, assembled.characterCenters)
        assertTrue(frozen.positive.contains("masterpiece"))
        assertTrue(frozen.positive.contains("1girl"))
        assertTrue(frozen.positive.contains("1boy"))
        assertFalse("Must not collapse 1boy+1girl into 2boys", frozen.positive.contains("2boys"))
        assertFalse("Sanitized frozen prompt should not stay draft", frozen.draft)
        validateDirectedFields(frozen.positive, frozen.negative, frozen.targetModelType, naiCaps)
        assertTrue(frozen.recipe.exactRequest)
    }

    @Test
    fun singleCharacterWithoutPerSlotNegativeMatchesRecipeAssemblerAudit() {
        val raw = """
            <scene>
            1boy, dynamic low angle, leaping onto moonlit rooftop eaves, flying sleeves, wind
            </scene>
            <char center="0.52,0.46">
            boy, young man, slim athletic build, dark robes, knees bent mid-leap, right hand steadying waist, cold glare
            </char>
        """.trimIndent()
        val parsed = SelectionDirectActionSupport.parseStructuredReply(raw)!!
        val actionPreset = DirectorPresets.builtIn().first { it.id == DirectorPresets.ACTION_MULTICHAR_ID }
        val input = GenerationSessionInput(
            bookId = 7L,
            chapterIndex = 20,
            stableAnchor = "anchor",
            passages = listOf(SelectedPassage("p1", 20, 0, 12, "谢盛脚下发力跃上屋檐。", "anchor")),
            bodyHash = "body-1",
            authorizedChapterIndexes = setOf(20),
            authorizedEndOffsets = mapOf(20 to 12),
            characterSnapshot = listOf(CharacterSnapshot("xie", "谢盛", "black hair", "dark robes", 0, 20)),
            lore = LoreSnapshot(bookId = 7L, libraryVersion = 1, fingerprint = "lore-1"),
            recipe = ImageRecipe(style = StyleSpec(tags = "anime"), shot = ShotSpec()),
            schemeId = "nai45",
            configFingerprint = "cfg-1",
            director = DirectorPresetSnapshot.from(actionPreset)
        )
        val frozen = SelectionDirectActionSupport.freezeStructuredReply(
            input = input,
            parsed = parsed,
            hits = LoreHits(),
            selectionText = "谢盛脚下发力跃上屋檐。",
            capabilities = naiCaps
        )
        assertEquals(1, frozen.character.size)
        assertTrue("Blank single-slot uc must normalize to emptyList to match RecipeAssembler", frozen.characterNegativePrompts.isEmpty())
        val assembled = RecipeAssembler.assemble(frozen.recipe, naiCaps)
        assertEquals(frozen.positive, assembled.prompt)
        assertEquals(frozen.negative, assembled.negative)
        assertEquals(frozen.character, assembled.characterPrompts)
        assertEquals(frozen.characterNegativePrompts, assembled.characterNegativePrompts)
        assertEquals(frozen.recipe.characterCenters, assembled.characterCenters)
        validateDirectedFields(frozen.positive, frozen.negative, frozen.targetModelType, naiCaps)
    }

    @Test
    fun plainSingleLineReplyReturnsNullAndLegacyNoXmlPresetDisablesStructuredMode() {
        assertNull(SelectionDirectActionSupport.parseStructuredReply("1girl, dynamic leap, flowing hair, night rooftop"))

        val legacyNoXml = DirectorPreset(
            id = "custom-legacy",
            name = "Legacy Single Tag",
            targetModelType = DirectorModelType.TAG,
            systemPrompt = "Return only one comma-separated tag list. No XML, no JSON."
        )
        assertFalse(SelectionDirectActionSupport.supportsStructuredSlots(legacyNoXml, naiCaps, isMultiPanel = false))

        val actionBuiltIn = DirectorPresets.builtIn().first { it.id == DirectorPresets.ACTION_MULTICHAR_ID }
        assertTrue(SelectionDirectActionSupport.supportsStructuredSlots(actionBuiltIn, naiCaps, isMultiPanel = false))
        assertFalse(SelectionDirectActionSupport.supportsStructuredSlots(actionBuiltIn, naiCaps, isMultiPanel = true))
    }

    @Test
    fun forceStaleStillAllowsReanalyzeWhenBodyHashMatches() {
        val input = GenerationSessionInput(
            bookId = 1L,
            chapterIndex = 21,
            stableAnchor = "anchor",
            passages = listOf(SelectedPassage("p1", 21, 0, 10, "正文", "anchor")),
            bodyHash = "same-body",
            authorizedChapterIndexes = setOf(21),
            authorizedEndOffsets = mapOf(21 to 10),
            characterSnapshot = emptyList(),
            lore = LoreSnapshot(bookId = 1L, libraryVersion = 1, fingerprint = "lore-v1"),
            recipe = ImageRecipe(style = StyleSpec(tags = "anime"), shot = ShotSpec()),
            schemeId = "nai",
            configFingerprint = "cfg-1",
            director = DirectorPresetSnapshot.from(DirectorPresets.defaultPreset())
        )
        val version = ShotVersion(
            id = "v1",
            frozenPrompt = FrozenPrompt(
                recipe = input.recipe,
                positive = "1girl",
                negative = "lowres",
                character = emptyList(),
                loreFingerprint = input.lore.fingerprint,
                configFingerprint = input.configFingerprint,
                bodyHash = input.bodyHash,
                fingerprint = "fp",
                approvedInputFingerprint = sessionFingerprint(input),
                directorPresetId = input.director.id,
                directorPresetName = input.director.name,
                targetModelType = input.director.targetModelType,
                qualityPrefix = input.director.qualityPrefix
            ),
            status = ShotStatus.REVIEW,
            createdAt = 1L
        )
        val shot = PlannedShot("s3", 2, listOf("p1"), "紫光消散星盘对峙", ShotStatus.REVIEW, listOf(version), "v1")
        val session = GenerationSession("sess", input, listOf(shot), updatedAt = 1L)

        val ui = shot.toIllustrationUi(
            session = session,
            liveInput = input,
            title = "镜头 3",
            anchorLabel = "原文",
            forceStale = true
        )
        assertEquals(ReviewStatus.STALE, ui.review)
        assertFalse(ui.canGenerate)
        assertTrue("STALE shot with unchanged body must expose re-analyze", ui.canAnalyze)
    }
}
