package com.mozhi.reader.core.media

import com.mozhi.reader.ai.media.*
import com.mozhi.reader.ai.novel.GenerationDraft
import org.junit.Assert.*
import org.junit.Test

class ImageRoutingSettingsTest {
    @Test fun blacklistPermitsNormalPresetsForNsfwUnlessMarkedSfwOnly() {
        val rules = ImageRoutingSettings(
            purposes = mapOf(ImagePurpose.BACKGROUND to ImagePurposeRule(true, setOf("a", "b"))),
            sfwOnlyPresetIds = setOf("a")
        )
        // SFW permits anything in the purpose pool
        assertTrue(rules.permits("a", ImagePurpose.BACKGROUND, nsfw = false, automatic = true))
        // NSFW blocks explicitly SFW-only preset "a", permits normal preset "b" even when nsfwPresetIds is empty
        assertFalse(rules.permits("a", ImagePurpose.BACKGROUND, nsfw = true, automatic = true))
        assertTrue(rules.permits("b", ImagePurpose.BACKGROUND, nsfw = true, automatic = true))
        assertFalse(rules.permits("b", ImagePurpose.BACKGROUND, nsfw = true, automatic = true, presetSfwOnly = true))
        // Purpose pool still constrains automatic dispatch
        assertFalse(rules.permits("c", ImagePurpose.BACKGROUND, nsfw = true, automatic = true))
        assertTrue(rules.permits("c", ImagePurpose.BACKGROUND, nsfw = true, automatic = false))
        // Unlisted / empty routing permits normal channels like NovelAI for NSFW
        assertTrue(ImageRoutingSettings().permits("novelai", ImagePurpose.GENERAL, nsfw = true, automatic = false))
        assertFalse(ImageRoutingSettings().permits("novelai", ImagePurpose.GENERAL, nsfw = true, automatic = false, presetSfwOnly = true))
    }

    @Test fun legacyNsfwPresetIdsJsonDeserializesSafelyWithoutBlockingNormalChannels() {
        val decoded = ImageRecipeCodec.json.decodeFromString<ImageRoutingSettings>(
            """{"purposes":{},"nsfwPresetIds":["legacy-id"],"invalid":false}"""
        )
        assertEquals(setOf("legacy-id"), decoded.nsfwPresetIds)
        assertTrue(decoded.permits("novelai", ImagePurpose.GENERAL, nsfw = true, automatic = false))
    }

    @Test fun deletingLastPresetAndCorruptSettingsNeverWidenPool() {
        val rules = ImageRoutingSettings(
            purposes = mapOf(ImagePurpose.SPRITE to ImagePurposeRule(true, setOf("a"))),
            sfwOnlyPresetIds = setOf("a")
        ).remove("a")
        assertTrue(rules.purposes.getValue(ImagePurpose.SPRITE).enabled)
        assertFalse(rules.permits("b", ImagePurpose.SPRITE, false, true))
        assertTrue(rules.sfwOnlyPresetIds.isEmpty())
        assertFalse(ImageRoutingSettings(invalid = true).permits("a", ImagePurpose.GENERAL, false, false))
    }

    @Test fun oldDraftIsDistinguishableFromExplicitFixedAndOldRecipeRemainsFixed() {
        val legacy = ImageRecipeCodec.json.decodeFromString<GenerationDraft>("""{"taskId":"x","positive":"scene"}""")
        assertNull(legacy.automaticRouting)
        val fixed = ImageRecipeCodec.json.decodeFromString<GenerationDraft>("""{"taskId":"x","positive":"scene","automaticRouting":false}""")
        assertEquals(false, fixed.automaticRouting)
        assertFalse(ImageRecipeCodec.decode("{}")!!.automaticRouting)
        val recipe = ImageRecipe(backend = "old", seed = 1, automaticRouting = true, seedIsAutomatic = true)
        assertFalse(recipe.generationChannelRequirements().needsSeed)
        assertEquals("", recipe.generationChannelRequirements().backend)
        assertTrue(recipe.copy(seedIsAutomatic = false).generationChannelRequirements().needsSeed)
    }
}
