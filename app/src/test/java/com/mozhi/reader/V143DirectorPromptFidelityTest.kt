package com.mozhi.reader

import com.mozhi.reader.ai.client.ChatRole
import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.director.DirectorPresets
import com.mozhi.reader.ai.director.DirectorPromptBuilder
import com.mozhi.reader.ai.illustrationv2.BuiltinMultiShotPlanner
import com.mozhi.reader.ai.illustrationv2.BuiltinPlanRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class V143DirectorPromptFidelityTest {

    @Test
    fun builtinPlannerTagAndNaturalModesIncludeFidelityGuardrails() {
        val tagMessages = BuiltinMultiShotPlanner.buildMessages(
            BuiltinPlanRequest(text = "她紧握短刃站在雨夜窗前，心里燃起怒火。", imageLimit = 2, useTags = true)
        )
        val naturalMessages = BuiltinMultiShotPlanner.buildMessages(
            BuiltinPlanRequest(text = "她紧握短刃站在雨夜窗前，心里燃起怒火。", imageLimit = 2, useTags = false)
        )

        listOf(tagMessages, naturalMessages).forEach { messages ->
            val system = messages.first { it.role == ChatRole.SYSTEM }.content
            assertTrue("literal metaphor guard missing", system.contains("never render figurative metaphors"))
            assertTrue("explicit props/traces rule missing", system.contains("handheld items, weapons/objects, scars or bloodstains, rain/snow wetness"))
            assertTrue("state override rule missing", system.contains("must override the candidate's default \"outfit\""))
            assertTrue("actor-first ordering rule missing", system.contains("actor/initiator first and the recipient or target"))
            assertTrue("visual settings consistency rule missing", system.contains("consistent with the supplied visual settings"))
        }

        val tagSystem = tagMessages.first { it.role == ChatRole.SYSTEM }.content
        assertTrue(tagSystem.contains("3-6 word English visual phrases"))
        assertTrue(tagSystem.contains("source#"))
        assertTrue(tagSystem.contains("target#"))
        assertTrue(tagSystem.contains("mutual#"))

        val naturalSystem = naturalMessages.first { it.role == ChatRole.SYSTEM }.content
        assertTrue(naturalSystem.contains("natural-language"))
        assertFalse(naturalSystem.contains("English Danbooru-style tags"))
    }

    @Test
    fun builtInDirectorPresetsUseLowerTemperatureAndHybridTagSyntax() {
        val presets = DirectorPresets.builtIn()
        val tag = presets.first { it.id == DirectorPresets.TAG_ID }
        val natural = presets.first { it.id == DirectorPresets.NATURAL_ID }

        assertEquals(0.4f, requireNotNull(tag.temperature), 0.0001f)
        assertEquals(0.4f, requireNotNull(natural.temperature), 0.0001f)

        listOf(tag, natural).forEach { preset ->
            assertTrue(preset.systemPrompt.contains("Never render figurative metaphors literally"))
            assertTrue(preset.systemPrompt.contains("scars/bloodstains"))
            assertTrue(preset.systemPrompt.contains("rain/snow wetness"))
            assertTrue(preset.systemPrompt.contains("Never omit explicit handheld props"))
        }

        assertTrue(tag.systemPrompt.contains("3-6 word English visual phrases"))
        assertTrue(tag.systemPrompt.contains("source#/target#/mutual#"))
        assertTrue(tag.systemPrompt.contains("No Chinese characters"))
        assertTrue(tag.systemPrompt.contains("no full prose sentences"))
        assertTrue(natural.systemPrompt.contains("2-4 fluent English sentences"))
    }

    @Test
    fun directorPromptBuilderInheritsOngoingSceneStateWithoutRedrawingPastActions() {
        val preset = DirectorPresetSnapshot.from(DirectorPresets.defaultPreset())
        val messages = DirectorPromptBuilder.build(
            preset = preset,
            constant = emptyList(),
            triggered = emptyList(),
            window = "雨夜里她披着黑斗篷走进破旧酒馆。",
            selection = "她冷冷抬眼。",
            instruction = ""
        )

        val user = messages.first { it.role == ChatRole.USER }.content
        assertTrue(
            user.contains("【前文背景｜用于消解代词指代，并继承当前仍在持续的地点、时间天气与人物衣着状态；不要重画前文已过去的动作】")
        )
        assertFalse(user.contains("不要直接入画"))
    }
}
