package com.mozhi.reader.core.library

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImagePlannerInstructionTest {
    @Test fun blankCustomDirectionKeepsBuiltInInstruction() {
        val instruction = plannerInstruction("   ", tags = false)
        assertTrue(instruction.startsWith("Plan one novel illustration. Return only JSON"))
        assertTrue(instruction.contains("\"characterSlots\""))
        assertTrue(instruction.contains("Do not invent character ids or merge facts from nearby events."))
        assertFalse(instruction.contains("Additional direction"))
        assertTrue(instruction.endsWith("Use concise English phrases in every field."))
    }

    @Test fun customDirectionIsAppendedWithoutDroppingJsonContractOrAppearanceRule() {
        val instruction = plannerInstruction("Prefer a low camera and cold rain.", tags = true)
        assertTrue(instruction.startsWith("Plan one novel illustration. Return only JSON"))
        assertTrue(instruction.contains("assign each character's own wardrobe, pose, action, expression"))
        assertTrue(instruction.contains("Do not repeat fixed archive traits like hair color, eye color or face shape"))
        assertTrue(instruction.contains("Do not invent character ids or merge facts from nearby events."))
        assertTrue(instruction.contains("Additional direction from the reader."))
        assertTrue(instruction.contains("Prefer a low camera and cold rain."))
        assertTrue(instruction.contains("Use concise English comma-separated Danbooru-style tags in every field."))
        assertTrue(
            instruction.indexOf("Use concise English comma-separated Danbooru-style tags")
                < instruction.indexOf("Additional direction from the reader.")
        )
    }

    @Test fun customDirectionIsBounded() {
        val instruction = plannerInstruction("x".repeat(10_000), tags = false)
        assertTrue(instruction.contains("x".repeat(6_000)))
        assertFalse(instruction.contains("x".repeat(6_001)))
    }

    @Test fun selectedSchemeRulesAreScopedToPlanningAndBounded() {
        val instruction = plannerInstruction("", tags = false, schemeRules = "Keep the exact number of objects.")
        assertTrue(instruction.contains("Creative scheme rules supplied by the reader."))
        assertTrue(instruction.contains("do not override explicit facts in the selected passage"))
        assertTrue(instruction.contains("Keep the exact number of objects."))
        assertFalse(instruction.contains("Bearer "))
        assertFalse(plannerInstruction("", tags = false, schemeRules = "z".repeat(6_001))
            .contains("z".repeat(6_001)))
    }
}
