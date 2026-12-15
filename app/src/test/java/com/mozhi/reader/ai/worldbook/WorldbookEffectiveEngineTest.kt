package com.mozhi.reader.ai.worldbook

import org.junit.Assert.*
import org.junit.Test

class WorldbookEffectiveEngineTest {
    private fun document() = WorldbookParser.parse("""{"entries":{
        "0":{"constant":true,"disable":true,"content":"{{hidden}}"},
        "7":{"constant":true,"disable":false,"content":"{{角色}} / {{服装}} {tag} <script>safe fixture</script>","script":"never execute"}
    }}""", "safe.json").document

    @Test fun localPreviewKeepsFullTextSingleBracesAndLiteralScript() {
        val document = document().let { it.copy(entries = it.entries.map { rule -> rule.copy(stage = WorldbookStage.POSITIVE) }) }
        val preview = WorldbookEffectiveEngine.preview(document, 1, true, mapOf("角色" to "black hair", "服装" to "coat"))
        assertEquals(listOf("7"), preview.rules.map { it.id })
        assertEquals(1, preview.rules.single().sourceOrder)
        assertEquals("black hair / coat {tag} <script>safe fixture</script>", preview.rules.single().renderedText)
        assertTrue(preview.unresolvedVariables.isEmpty())
        assertTrue(preview.canGenerate)
    }

    @Test fun unresolvedAndUnmappedRulesBlockWithFixGuidance() {
        val preview = WorldbookEffectiveEngine.preview(document(), 1, true)
        assertEquals(setOf("角色", "服装"), preview.unresolvedVariables)
        assertFalse(preview.canGenerate)
        assertEquals(2, preview.blockers.size)
        assertFalse(preview.unresolvedVariables.contains("hidden"))
    }

    @Test fun importDoesNotMountAndMountDoesNotEnableDisabledRules() {
        val preview = WorldbookEffectiveEngine.preview(document(), 1, false)
        assertTrue(preview.rules.isEmpty())
        assertFalse(preview.canGenerate)
    }

    @Test fun fingerprintChangesWithBindingsSwitchStageAndUnknownFields() {
        val original = document()
        fun fingerprint(document: WorldbookDocument = original, bindings: Map<String, String> = emptyMap()) =
            WorldbookEffectiveEngine.preview(document, 1, true, bindings).fingerprint
        assertEquals(fingerprint(), fingerprint())
        assertNotEquals(fingerprint(), fingerprint(bindings = mapOf("角色" to "blue eyes")))
        assertNotEquals(fingerprint(), fingerprint(original.copy(entries = original.entries.map { it.copy(enabled = false) })))
        assertNotEquals(fingerprint(), fingerprint(original.copy(entries = original.entries.map { it.copy(stage = WorldbookStage.CHARACTER) })))
    }

    @Test fun variableSubstitutionIsLiteralAndNonRecursive() {
        val document = document()
        val preview = WorldbookEffectiveEngine.preview(document, 1, true,
            mapOf("角色" to "${'$'}1\\literal {{nested}}", "服装" to "coat"))
        assertTrue(preview.rules.single().renderedText.startsWith("${'$'}1\\literal {{nested}}"))
        assertEquals(setOf("nested"), preview.unresolvedVariables)
    }

    @Test fun conditionalRulesRequireExplicitConstantAcknowledgement() {
        val document = WorldbookParser.parse("""{"entries":{"0":{"constant":false,"content":"safe"}}}""", "safe.json").document
            .let { it.copy(entries = it.entries.map { rule -> rule.copy(stage = WorldbookStage.PLANNING) }) }
        assertFalse(WorldbookEffectiveEngine.preview(document, 1, true).canGenerate)
        val acknowledged = document.copy(entries = document.entries.map { it.copy(useAsConstant = true) })
        assertTrue(WorldbookEffectiveEngine.preview(acknowledged, 1, true).canGenerate)
    }
}
