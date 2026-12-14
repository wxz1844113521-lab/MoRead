package com.mozhi.reader.ai.media

import com.mozhi.reader.core.library.plannerInstruction
import com.mozhi.reader.core.library.shouldApplyLegacyMacros
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImagePromptQualityTest {

    @Test
    fun mergeUniqueTagsPreservesWeightedGroupsAndDeduplicates() {
        val merged = ImagePromptQuality.mergeUniqueTags(
            "1.2::soft lighting, warm palette::, Watercolor, bad anatomy",
            "watercolor, BAD ANATOMY, masterpiece"
        )
        assertEquals("1.2::soft lighting, warm palette::, Watercolor, bad anatomy, masterpiece", merged)
    }

    @Test
    fun mergeCharacterDescriptionDropsArchiveWardrobeWhenSlotProvidesOutfit() {
        val look = LookSpec(
            id = "alice-0",
            characterKey = "alice",
            name = "Alice",
            tags = "silver hair, blue eyes, long red dress, boots"
        )
        val slot = CharacterSlot(
            characterKey = "alice",
            wardrobe = "white pajamas",
            pose = "sitting on bed, hugging knees",
            expression = "sleepy, looking down"
        )
        val merged = ImagePromptQuality.mergeCharacterDescription(look, slot, tags = true)
        assertTrue(merged.contains("silver hair"))
        assertTrue(merged.contains("blue eyes"))
        assertTrue(merged.contains("white pajamas"))
        assertTrue(merged.contains("sitting on bed"))
        assertFalse("Conflicting archive dress should be dropped", merged.contains("long red dress"))
        assertFalse("Conflicting archive boots should be dropped", merged.contains("boots"))
    }

    @Test
    fun recipeAssemblerSeparatesV4CharacterSlotsAndCenters() {
        val recipe = ImageRecipe(
            style = StyleSpec(tags = "anime illustration", negative = "text, lowres"),
            cast = listOf(
                LookSpec("a", "alice", "Alice", tags = "silver hair, blue eyes, red dress"),
                LookSpec("b", "bob", "Bob", tags = "black hair, dark eyes, trench coat")
            ),
            shot = ShotSpec(
                cast = listOf("alice", "bob"),
                count = "1girl, 1boy",
                action = "talking across table",
                setting = "rainy cafe",
                characterSlots = listOf(
                    CharacterSlot("alice", wardrobe = "white sweater", pose = "leaning forward", action = "holding teacup", center = SlotCenter(0.25f, 0.5f)),
                    CharacterSlot("bob", pose = "leaning back", expression = "smiling", center = SlotCenter(1.4f, -0.2f))
                )
            )
        )
        val caps = ImageCapabilities(
            tags = true,
            perCharacterPrompt = true,
            modelFamily = ModelFamily.NOVELAI_V4
        )
        val assembled = RecipeAssembler.assemble(recipe, caps)
        assertTrue(assembled.base.contains("1girl, 1boy"))
        assertTrue(assembled.base.contains("rainy cafe"))
        assertFalse("Per-character outfit should stay out of V4 base", assembled.base.contains("white sweater"))
        assertEquals(2, assembled.characterPrompts.size)
        assertTrue(assembled.characterPrompts[0].contains("white sweater"))
        assertFalse(assembled.characterPrompts[0].contains("red dress"))
        assertTrue(assembled.characterPrompts[1].contains("trench coat"))
        assertTrue(assembled.characterPrompts[1].contains("leaning back"))
        assertEquals(listOf(SlotCenter(0.25f, 0.5f)), assembled.characterCenters[0])
        assertEquals(listOf(SlotCenter(1.0f, 0.0f)), assembled.characterCenters[1])
        assertTrue(assembled.negative.contains("bad anatomy"))
        assertTrue(assembled.negative.contains("extra digits"))
        assertTrue(assembled.negative.contains("text"))
    }

    @Test
    fun exactRequestKeepsUserNegativeUnchanged() {
        val recipe = ImageRecipe(
            style = StyleSpec(tags = "anime", negative = "custom negative only"),
            shot = ShotSpec(action = "standing"),
            exactRequest = true
        )
        val caps = ImageCapabilities(tags = true, modelFamily = ModelFamily.NOVELAI_V4)
        val assembled = RecipeAssembler.assemble(recipe, caps)
        assertEquals("custom negative only", assembled.negative)
    }

    @Test
    fun multiCharacterWithoutExplicitCoordsGetsBalancedDefaultCenters() {
        val recipe = ImageRecipe(
            cast = listOf(
                LookSpec("a", "alice", "Alice", tags = "1girl"),
                LookSpec("b", "bob", "Bob", tags = "1boy")
            ),
            shot = ShotSpec(cast = listOf("alice", "bob"), action = "walking")
        )
        val caps = ImageCapabilities(tags = true, perCharacterPrompt = true, modelFamily = ModelFamily.NOVELAI_V4)
        val assembled = RecipeAssembler.assemble(recipe, caps)
        assertEquals(2, assembled.characterCenters.size)
        assertTrue(assembled.characterCenters[0].single().x < assembled.characterCenters[1].single().x)
    }

    @Test
    fun shotParserAcceptsBothSlotSchemaAndLegacySevenFieldJson() {
        val legacy = """{"cast":["alice"],"action":"running","wardrobe":"coat","setting":"street","composition":"wide","lighting":"dusk","mood":"tense"}"""
        val parsedLegacy = ShotParser.parse(legacy, setOf("alice"))
        assertEquals(listOf("alice"), parsedLegacy.cast)
        assertTrue(parsedLegacy.characterSlots.isEmpty())

        val modern = """{"cast":["alice"],"count":"1girl","setting":"library","characterSlots":[{"characterKey":"alice","wardrobe":"uniform","pose":"standing","center":{"x":0.4,"y":0.5}}]}"""
        val parsedModern = ShotParser.parse(modern, setOf("alice", "ghost"))
        assertEquals("1girl", parsedModern.count)
        assertEquals(1, parsedModern.characterSlots.size)
        assertEquals("uniform", parsedModern.characterSlots.single().wardrobe)
    }

    @Test
    fun legacyMacrosDefaultBypassedUnlessOptedInOrTokenPresent() {
        assertFalse(shouldApplyLegacyMacros("Alice sat by the rain-streaked window.", false))
        assertTrue(shouldApplyLegacyMacros("Alice sat by the window.", true))
        assertTrue(shouldApplyLegacyMacros("Use \$alice-outfit-casual\$ here.", false))
    }

    @Test
    fun mergeCharacterDescriptionDropsConflictingArchivePoseAndFraming() {
        val look = LookSpec(
            id = "alice-1",
            characterKey = "alice",
            name = "Alice",
            tags = "silver hair, blue eyes, standing, upper body, portrait"
        )
        val slot = CharacterSlot(
            characterKey = "alice",
            pose = "sitting on wooden chair, full body",
            expression = "smiling"
        )
        val merged = ImagePromptQuality.mergeCharacterDescription(look, slot, tags = true)
        assertTrue(merged.contains("silver hair"))
        assertTrue(merged.contains("sitting on wooden chair"))
        assertTrue(merged.contains("full body"))
        assertFalse("Conflicting archive standing pose should be dropped", merged.contains("standing"))
        assertFalse("Conflicting archive upper body framing should be dropped", merged.contains("upper body"))
        assertFalse("Conflicting archive portrait framing should be dropped", merged.contains("portrait"))
    }

    @Test
    fun plannerInstructionUsesCharacterSlotSchema() {
        val instruction = plannerInstruction(custom = "", tags = true, perCharacter = true)
        assertTrue(instruction.contains("characterSlots"))
        assertTrue(instruction.contains("\"center\""))
        assertTrue(instruction.contains("pose"))
    }
}
