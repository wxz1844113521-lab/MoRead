package com.mozhi.reader.ai.director

import com.mozhi.reader.ai.client.ChatRole
import com.mozhi.reader.ai.lorebook.ActiveLore
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ModelFamily
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectorPromptBuilderTest {
    @Test fun buildUsesStrictSlotOrderAndOmitsOptionalSlotsWhenEmpty() {
        val preset = snapshot(
            prompt = "PRESET",
            prefill = "A detailed illustration of "
        )
        val messages = DirectorPromptBuilder.build(
            preset = preset,
            constant = listOf(ActiveLore("constant", "常驻", 10, "silver pendant", constant = true)),
            triggered = listOf(ActiveLore("triggered", "命中", 20, "rainy street", constant = false,
                matchedKeys = listOf("雨"), matchedInWindow = true)),
            characterNotes = listOf("Alice" to "red dress", "Ignored" to " "),
            window = "前文",
            selection = "当前选段",
            instruction = "看向左边"
        )

        assertEquals(
            listOf(ChatRole.SYSTEM, ChatRole.SYSTEM, ChatRole.SYSTEM, ChatRole.SYSTEM, ChatRole.USER, ChatRole.ASSISTANT),
            messages.map { it.role }
        )
        assertEquals("PRESET", messages[0].content)
        assertTrue(messages[1].content.contains("【常驻视觉设定】"))
        assertTrue(messages[1].content.contains("常驻: silver pendant"))
        assertTrue(messages[2].content.contains("【本镜命中的视觉设定】"))
        assertTrue(messages[2].content.contains("命中: rainy street"))
        assertTrue(messages[3].content.contains("Alice: red dress"))
        assertFalse(messages[3].content.contains("Ignored"))
        assertTrue(messages[4].content.contains("前文"))
        assertTrue(messages[4].content.contains("当前选段"))
        assertTrue(messages[4].content.contains("看向左边"))
        assertEquals("A detailed illustration of ", messages[5].content)

        val minimal = DirectorPromptBuilder.build(
            preset = snapshot(prompt = "ONLY", prefill = ""),
            constant = emptyList(),
            triggered = emptyList(),
            selection = "只有选段"
        )
        assertEquals(listOf(ChatRole.SYSTEM, ChatRole.USER), minimal.map { it.role })
        assertTrue(minimal[1].content.contains("（无）"))
        assertFalse(minimal[1].content.contains("补充画面要求"))
    }

    @Test fun builtInPresetsContainTheThreeHardConstraints() {
        val presets = DirectorPresets.builtIn()
        assertEquals(
            setOf(DirectorPresets.TAG_ID, DirectorPresets.NATURAL_ID, DirectorPresets.ACTION_MULTICHAR_ID),
            presets.map { it.id }.toSet()
        )
        presets.forEach { preset ->
            assertTrue(preset.builtIn)
            assertTrue(preset.systemPrompt.contains("1. Visual distillation:"))
            assertTrue(preset.systemPrompt.contains("2. State override:"))
            assertTrue(preset.systemPrompt.contains("3. Model syntax:"))
            assertTrue(preset.negativePrompt.isNotBlank())
        }
        val tag = presets.first { it.id == DirectorPresets.TAG_ID }
        val natural = presets.first { it.id == DirectorPresets.NATURAL_ID }
        assertEquals(DirectorModelType.TAG, tag.targetModelType)
        assertTrue(tag.qualityPrefix.isNotBlank())
        assertEquals(DirectorModelType.NATURAL_LANGUAGE, natural.targetModelType)
        assertTrue(natural.prefill.isNotBlank())
    }

    @Test fun cleanOutputRemovesFencesLabelsAndEchoedPrefillAndNormalizesSeparators() {
        val tagPreset = snapshot(prompt = "TAG", prefill = "Tags: ")
        val raw = "```json\nTags:   \"1girl,   solo,,  Silver Hair\"  \n```"

        assertEquals(
            "1girl, solo, Silver Hair",
            DirectorPromptBuilder.cleanOutput(tagPreset, raw)
        )

        val naturalPreset = snapshot(
            prompt = "NATURAL",
            type = DirectorModelType.NATURAL_LANGUAGE,
            prefill = "A detailed illustration of "
        )
        assertEquals(
            "a quiet river.",
            DirectorPromptBuilder.cleanOutput(
                naturalPreset,
                "Prompt: A detailed illustration of\n  a quiet   river."
            )
        )
    }

    @Test fun composePositiveAddsPrefixOnceAndComposeNegativeDeduplicates() {
        val preset = snapshot(
            prompt = "PRESET",
            qualityPrefix = "masterpiece, best quality",
            negative = "lowres, bad hands, watermark"
        )

        assertEquals(
            "masterpiece, best quality, 1girl, solo",
            DirectorPromptBuilder.composePositive(preset, "1girl, solo")
        )
        assertEquals(
            "Masterpiece, best quality, 1girl",
            DirectorPromptBuilder.composePositive(preset, "Masterpiece, best quality, 1girl")
        )
        assertEquals("masterpiece, best quality", DirectorPromptBuilder.composePositive(preset, ""))

        val negative = DirectorPromptBuilder.composeNegative(
            preset,
            ImageCapabilities(tags = true, modelFamily = ModelFamily.NOVELAI_V4)
        )
        val tokens = negative.split(", ").filter(String::isNotBlank)
        assertEquals(tokens.size, tokens.map { it.lowercase() }.distinct().size)
        assertTrue(tokens.contains("lowres"))
        assertTrue(tokens.contains("bad hands"))
        assertTrue(tokens.contains("watermark"))
    }

    @Test fun buildRejectsBlankPresetInstruction() {
        val error = runCatching {
            DirectorPromptBuilder.build(snapshot(prompt = " "), emptyList(), emptyList(), selection = "选段")
        }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertTrue(error!!.message.orEmpty().contains("导演预设缺少系统指令"))
    }

    private fun snapshot(
        prompt: String,
        type: DirectorModelType = DirectorModelType.TAG,
        prefill: String = "",
        qualityPrefix: String = "",
        negative: String = ""
    ) = DirectorPresetSnapshot(
        id = "test",
        name = "Test",
        targetModelType = type,
        systemPrompt = prompt,
        prefill = prefill,
        qualityPrefix = qualityPrefix,
        negativePrompt = negative
    )
}
