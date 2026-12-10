package com.mozhi.reader.core.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MaterialMacroTest {
    private val character = MacroMaterial(
        id = "c1",
        kind = MaterialParts.KIND_CHARACTER,
        name = "爱丽丝",
        aliases = listOf("Alice", "alice"),
        description = "金发少女",
        trigger = "alice_(oc), blonde_hair",
        parts = mapOf(
            "hair" to "blonde_hair, long_hair",
            "face" to "blue_eyes",
            "breasts" to "medium_breasts|[exposed]cleavage|[nude]nipples"
        )
    )
    private val outfit = MacroMaterial(
        id = "o1",
        kind = MaterialParts.KIND_OUTFIT,
        name = "女仆装",
        aliases = listOf("maid"),
        trigger = "maid_outfit",
        parts = mapOf(
            "top" to "white_shirt|[disheveled]open_shirt",
            "bottom" to "black_skirt"
        )
    )
    private val materials = listOf(character, outfit)

    @Test fun macroExpandsOnlySelectedPartsForState() {
        val result = MaterialMacros.resolve("\$爱丽丝-closeup-covered\$", materials)

        assertEquals("alice_(oc), blonde_hair, long_hair, blue_eyes", result.text)
        assertEquals(listOf("爱丽丝-closeup-covered"), result.resolved)
        assertTrue(result.unresolved.isEmpty())
    }

    @Test fun aliasInvocationMatchesSameMaterial() {
        val result = MaterialMacros.resolve("\$Alice-closeup-covered\$", materials)

        assertTrue(result.text.contains("blue_eyes"))
        assertEquals(listOf("Alice-closeup-covered"), result.resolved)
    }

    @Test fun unknownSuffixClearsToken() {
        val result = MaterialMacros.resolve("head \$爱丽丝-closeup-badstate\$ tail", materials)

        assertEquals("head  tail", result.text)
        assertEquals(listOf("爱丽丝-closeup-badstate"), result.unresolved)
    }

    @Test fun plainMaterialNameExpandsTriggerOnly() {
        val result = MaterialMacros.resolve("\$爱丽丝\$", materials)

        assertEquals("alice_(oc), blonde_hair", result.text)
    }

    @Test fun numericTokenIsKeptUntouched() {
        val result = MaterialMacros.resolve("$100$", materials)

        assertEquals("$100$", result.text)
        assertTrue(result.resolved.isEmpty())
    }

    @Test fun outfitMacroUsesOutfitStates() {
        val result = MaterialMacros.resolve("\$女仆装-upper-disheveled\$", materials)

        assertEquals("maid_outfit, white_shirt, open_shirt", result.text)
    }

    @Test fun unknownMaterialIsClearedNotEchoed() {
        val result = MaterialMacros.resolve("\$不存在-closeup-covered\$", materials)

        assertEquals("", result.text)
        assertEquals(listOf("不存在-closeup-covered"), result.unresolved)
    }

    @Test fun inspectReportsReasonAndExpansion() {
        val diagnostics = MaterialMacros.inspect(
            "\$爱丽丝-closeup-covered\$ \$爱丽丝-closeup-bad\$ \$未知-closeup-covered\$",
            materials
        )

        assertEquals(3, diagnostics.size)
        assertTrue(diagnostics[0].valid)
        assertTrue(diagnostics[0].expandedTags.contains("blue_eyes"))
        assertFalse(diagnostics[1].valid)
        assertEquals(listOf("bad"), diagnostics[1].unknownSuffixes)
        assertFalse(diagnostics[2].valid)
        assertTrue(diagnostics[2].reason.isNotBlank())
    }

    @Test fun suggestionsOfferRulesThenStates() {
        val rules = MaterialMacros.suggest("\$爱丽丝-", materials)
        assertTrue(rules.any { it.insertText == "\$爱丽丝-closeup-covered\$" })

        val states = MaterialMacros.suggest("\$爱丽丝-closeup-", materials)
        assertEquals(
            listOf("covered", "exposed", "nude"),
            states.filter { it.badge.endsWith("状态") }.map { it.label.removePrefix("-") }
        )
    }

    @Test fun validateMacroKeyRejectsReservedAndDuplicateNames() {
        assertEquals("宏名不能为空", MaterialMacros.validateMacroKey("", MaterialParts.KIND_CHARACTER, emptyList()))
        assertTrue(MaterialMacros.validateMacroKey("Bad Name", MaterialParts.KIND_CHARACTER, emptyList())!!.isNotBlank())
        assertTrue(MaterialMacros.validateMacroKey("hair", MaterialParts.KIND_CHARACTER, emptyList())!!.isNotBlank())
        assertTrue(MaterialMacros.validateMacroKey("nude", MaterialParts.KIND_CHARACTER, emptyList())!!.isNotBlank())
        assertTrue(MaterialMacros.validateMacroKey("upper", MaterialParts.KIND_CHARACTER, listOf("upper"))!!.isNotBlank())
        assertEquals(null, MaterialMacros.validateMacroKey("upper", MaterialParts.KIND_CHARACTER, listOf("upper"), "upper"))
    }

    @Test fun nestedMacroTokensAreStrippedButNumbersKept() {
        assertEquals("a, $100$", MaterialMacros.stripNestedMacroTokens("a, \$爱丽丝\$, $100$"))
    }
}
