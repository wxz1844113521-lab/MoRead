package com.mozhi.reader.core.media

import com.mozhi.reader.ai.media.*
import com.mozhi.reader.ai.novel.GenerationDraft
import org.junit.Assert.*
import org.junit.Test

class ImageRoutingSettingsTest {
    @Test fun purposeAndNsfwIntersectAndFixedRequestsStillRequireNsfwPermission() {
        val rules = ImageRoutingSettings(mapOf(ImagePurpose.BACKGROUND to ImagePurposeRule(true, setOf("a", "b"))), setOf("b", "c"))
        assertTrue(rules.permits("a", ImagePurpose.BACKGROUND, false, true))
        assertFalse(rules.permits("a", ImagePurpose.BACKGROUND, true, true))
        assertTrue(rules.permits("b", ImagePurpose.BACKGROUND, true, true))
        assertFalse(rules.permits("c", ImagePurpose.BACKGROUND, true, true))
        assertTrue(rules.permits("c", ImagePurpose.BACKGROUND, true, false))
        assertFalse(rules.permits(null, ImagePurpose.BACKGROUND, true, false))
        assertFalse(ImageRoutingSettings().permits("a", ImagePurpose.GENERAL, true, false))
    }
    @Test fun deletingLastPresetAndCorruptSettingsNeverWidenPool() {
        val rules = ImageRoutingSettings(mapOf(ImagePurpose.SPRITE to ImagePurposeRule(true, setOf("a"))), setOf("a")).remove("a")
        assertTrue(rules.purposes.getValue(ImagePurpose.SPRITE).enabled)
        assertFalse(rules.permits("b", ImagePurpose.SPRITE, false, true))
        assertFalse(rules.permits("a", ImagePurpose.SPRITE, true, false))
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
