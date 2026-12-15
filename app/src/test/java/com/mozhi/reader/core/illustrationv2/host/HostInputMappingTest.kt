package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ai.illustrationv2.RuleStage
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.worldbook.EffectiveWorldbookRule
import com.mozhi.reader.ai.worldbook.EffectiveWorldbookSnapshot
import com.mozhi.reader.ai.worldbook.WorldbookStage
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.*
import org.junit.Test

class HostInputMappingTest {
    @Test fun importedSourceFlagIsSeparateFromEffectiveFlagAndInstructionHasPlanningStage() {
        val rule = EffectiveWorldbookRule("source-off", "显式启用", false, 0, "red sky", WorldbookStage.POSITIVE,
            emptySet(), JsonObject(mapOf("custom" to JsonPrimitive("kept"))), emptyList())
        val source = EffectiveWorldbookSnapshot("worldbook", 1, "effective", listOf(rule), emptySet(), emptyList(),
            "original", JsonObject(emptyMap()), emptyList())
        val mapped = mapHostRules(source, "只描绘当前时刻")
        assertFalse(mapped.rules.first().sourceEnabled)
        assertTrue(mapped.rules.first().effectiveEnabled)
        assertEquals("\"kept\"", mapped.rules.first().unknownFields["custom"])
        assertEquals(RuleStage.PLANNING, mapped.rules.last().stage)
        assertEquals("只描绘当前时刻", mapped.rules.last().text)
        assertNotEquals(mapped.fingerprint, mapHostRules(source, "另一要求").fingerprint)
    }

    @Test fun blockedWorldbookCannotBecomeSessionInput() {
        val blocked = EffectiveWorldbookSnapshot("worldbook", 1, "effective", emptyList(), emptySet(), emptyList(),
            "original", JsonObject(emptyMap()), listOf("请绑定变量"))
        assertTrue(runCatching { mapHostRules(blocked, "") }.isFailure)
    }

    @Test fun selectedPassagesKeepDiscreteExactCoordinatesAndRealAnchors() {
        val body = "雨停了。她回头。"
        val passages = listOf(SelectedPassage("first", 2, 0, 3, "雨停了"), SelectedPassage("second", 2, 4, 7, "她回头"))
        val verified = validateHostPassages(body, body.length, 2, passages)
        assertEquals(listOf(0, 4), verified.map { it.startOffset })
        assertTrue(verified.all { it.stableAnchor.isNotBlank() })
        assertTrue(runCatching { validateHostPassages(body, 5, 2, passages) }.isFailure)
        assertTrue(runCatching { validateHostPassages("雪停了。她回头。", body.length, 2, verified) }.isFailure)
        assertTrue(runCatching { validateHostPassages(body, body.length, 2, listOf(passages.first().copy(text = "错内容"))) }.isFailure)
    }

    @Test fun selectionMetadataIsDurableAndMissingMetadataIsNeverAssumedFresh() {
        val selections = listOf(HostCharacterSelection("alice", "reviewed-look", "red-dress"))
        val encoded = ImageRecipe().withHostSelections(selections).encode()
        val decoded = com.mozhi.reader.ai.media.ImageRecipeCodec.decode(encoded)!!
        assertEquals(selections, decoded.hostSelections())
        assertEquals(emptyList<HostCharacterSelection>(), ImageRecipe().withHostSelections(emptyList()).hostSelections())
        assertTrue(runCatching { ImageRecipe().hostSelections() }.isFailure)
    }
}
