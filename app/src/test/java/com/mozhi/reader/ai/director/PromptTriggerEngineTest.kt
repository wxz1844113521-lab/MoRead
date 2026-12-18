package com.mozhi.reader.ai.director

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptTriggerEngineTest {
    @Test
    fun emptyRulesLeavePromptAndNegativeUntouched() {
        val result = PromptTriggerEngine.apply("1girl, rainy street", "lowres")
        assertEquals("1girl, rainy street", result.positive)
        assertEquals("lowres", result.negative)
        assertTrue(result.matchedRuleIds.isEmpty())
    }

    @Test
    fun keywordRulePrependsAppendsAndRemovesTriggerMarker() {
        val rule = PromptTriggerRule(
            id = "mood-rain",
            keywords = listOf("TRIGGER_RAIN"),
            prependPositive = listOf("cinematic"),
            appendPositive = listOf("wet ground"),
            appendNegative = listOf("sunny"),
            removeMatchedPattern = true
        )

        val result = PromptTriggerEngine.apply(
            positive = "1girl, trigger_rain, street",
            negative = "lowres",
            rules = listOf(rule)
        )

        assertEquals("cinematic, 1girl, street, wet ground", result.positive)
        assertEquals("lowres, sunny", result.negative)
        assertEquals(listOf("mood-rain"), result.matchedRuleIds)
    }

    @Test
    fun regexRuleWithAllScopeMatchesNegativeAndRemovesBothSides() {
        val rule = PromptTriggerRule(
            id = "sfx",
            pattern = """TRIGGER_[A-Z]+""",
            scope = PromptTriggerScope.ALL,
            appendPositive = listOf("dramatic"),
            removeMatchedPattern = true
        )

        val result = PromptTriggerEngine.apply(
            positive = "1girl, TRIGGER_BOOM, street",
            negative = "lowres, TRIGGER_NOISE",
            rules = listOf(rule)
        )

        assertEquals("1girl, street, dramatic", result.positive)
        assertEquals("lowres", result.negative)
        assertEquals(listOf("sfx"), result.matchedRuleIds)
    }

    @Test
    fun positiveScopeDoesNotTriggerOnNegativeOnlyMatch() {
        val rule = PromptTriggerRule(
            id = "only-positive",
            keywords = listOf("sunset"),
            appendPositive = listOf("warm lighting")
        )
        val result = PromptTriggerEngine.apply(
            positive = "1girl, night",
            negative = "lowres, sunset",
            rules = listOf(rule)
        )
        assertTrue(result.matchedRuleIds.isEmpty())
        assertEquals("1girl, night", result.positive)
        assertEquals("lowres, sunset", result.negative)
    }

    @Test
    fun unsafeOrMalformedRegexIsIgnoredWithoutThrowing() {
        val unsafe = PromptTriggerRule(id = "unsafe", pattern = "(a+)+$", appendPositive = listOf("boom"))
        val malformed = PromptTriggerRule(id = "malformed", pattern = "[unclosed", appendPositive = listOf("boom"))
        val result = PromptTriggerEngine.apply("aaaa", "", listOf(unsafe, malformed))
        assertTrue(result.matchedRuleIds.isEmpty())
        assertEquals("aaaa", result.positive)
    }

    @Test
    fun defaultAmbientRulesAreOptIn() {
        val disabled = PromptTriggerEngine.apply("1girl, rainy street, night")
        assertTrue(disabled.matchedRuleIds.isEmpty())
        assertEquals("1girl, rainy street, night", disabled.positive)

        val enabled = PromptTriggerEngine.apply(
            positive = "1girl, rainy street, night",
            negative = "lowres",
            includeDefaultRules = true
        )
        assertTrue(enabled.matchedRuleIds.contains("ambient-rain"))
        assertTrue(enabled.matchedRuleIds.contains("ambient-night"))
        assertTrue(enabled.positive.contains("wet ground"))
        assertTrue(enabled.positive.contains("moonlight"))
        assertTrue(enabled.negative.contains("daylight"))
        assertFalse(enabled.positive.contains("1girl, 1girl"))
    }
}