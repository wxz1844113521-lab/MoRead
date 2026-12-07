package com.mozhi.reader.core.library

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImagePlannerInstructionTest {
    @Test fun blankCustomDirectionKeepsBuiltInInstruction() {
        val instruction = plannerInstruction("   ", tags = false)
        assertTrue(instruction.startsWith("Plan one novel illustration."))
        assertFalse(instruction.contains("Additional direction"))
        assertTrue(instruction.endsWith("Use concise English scene fields."))
    }

    @Test fun customDirectionIsAppendedWithoutDroppingJsonContractOrAppearanceRule() {
        val instruction = plannerInstruction("Prefer a low camera and cold rain.", tags = true)
        assertTrue(instruction.startsWith("Plan one novel illustration. Return only JSON"))
        assertTrue(instruction.contains("NEVER describe hair, eyes, face, body, age, clothing or visual style"))
        assertTrue(instruction.contains("Additional direction from the reader."))
        assertTrue(instruction.contains("Prefer a low camera and cold rain."))
        assertTrue(instruction.contains("Use concise English comma-separated tags in each scene field."))
    }

    @Test fun customDirectionIsBounded() {
        val instruction = plannerInstruction("x".repeat(10_000), tags = false)
        assertTrue(instruction.contains("x".repeat(6_000)))
        assertFalse(instruction.contains("x".repeat(6_001)))
    }
}
