package com.mozhi.reader.ai.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImagePromptComposerTest {
    @Test
    fun novelAiInstructionRequiresDanbooruTags() {
        val instruction = ImagePromptComposer.systemInstruction(ImagePromptFormat.NOVELAI_DANBOORU)
        assertTrue(instruction.contains("Danbooru"))
        assertTrue(instruction.contains("No Chinese"))
    }

    @Test
    fun normalizesModelOutputIntoCommaSeparatedTags() {
        val tags = ImagePromptComposer.normalizeDanbooruTags(
            "```\nTags: masterpiece, 1girl\nreading_book, warm light.\n```"
        )
        assertEquals("masterpiece, 1girl, reading_book, warm light", tags)
        assertFalse(tags.contains("```"))
    }

    @Test
    fun customAssistantDirectionIsAppendedWithoutReplacingOutputContract() {
        val instruction = ImagePromptComposer.systemInstruction(
            format = ImagePromptFormat.NOVELAI_DANBOORU,
            custom = "Prefer muted colors and rainy atmosphere."
        )

        assertTrue(instruction.contains("Output only comma-separated tags"))
        assertTrue(instruction.contains("never change the required output format"))
        assertTrue(instruction.contains("Prefer muted colors and rainy atmosphere."))
    }

    @Test
    fun novelAiPlanSystemPromptIsAddedWithoutReplacingTagOutputContract() {
        val instruction = ImagePromptComposer.systemInstruction(
            format = ImagePromptFormat.NOVELAI_DANBOORU,
            backendSystemPrompt = "Favor cinematic framing and quiet moods."
        )

        assertTrue(instruction.contains("Output only comma-separated tags"))
        assertTrue(instruction.contains("Additional system prompt for this NovelAI image plan"))
        assertTrue(instruction.contains("Favor cinematic framing and quiet moods."))
    }

    @Test
    fun negativePromptUsesNegativeOnlyContract() {
        val instruction = ImagePromptComposer.systemInstruction(
            format = ImagePromptFormat.NOVELAI_DANBOORU,
            negative = true
        )

        assertTrue(instruction.contains("negative tags"))
        assertFalse(instruction.contains("Convert the supplied novel scene"))
    }
}
