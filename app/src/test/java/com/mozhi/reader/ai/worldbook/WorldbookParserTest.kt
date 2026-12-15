package com.mozhi.reader.ai.worldbook

import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class WorldbookParserTest {
    private val source = """{
        "name":"safe fixture", "customRoot":{"keep":true},
        "entries":{
          "7":{"uid":70,"comment":"seventh","constant":true,"disable":false,"content":"{{角色}} {label}","future":{"value":[1,2]}},
          "2":{"uid":20,"comment":"disabled","constant":true,"disable":true,"enabled":true,"content":"do not render"},
          "0":{"constant":true,"disable":false,"content":"last by source, first by key"}
        }}"""

    @Test fun numericObjectKeepsSourceOrderDisableAndUnknownValues() {
        val document = WorldbookParser.parse(source, "fixture.json").document
        assertEquals(listOf("7", "2", "0"), document.entries.map { it.id })
        assertEquals(listOf(true, false, true), document.entries.map { it.sourceEnabled })
        assertEquals(Json.parseToJsonElement(source), Json.parseToJsonElement(WorldbookParser.encode(document)))
        assertEquals(Json.parseToJsonElement("{\"value\":[1,2]}"), document.entries.first().rawFields["future"])
    }

    @Test fun arraysRemainArraysAndSwitchOverrideDoesNotChangeOriginalFields() {
        val original = """{"entries":[{"uid":42,"constant":true,"disable":false,"content":"safe","alien":123}]}"""
        val document = WorldbookParser.parse(original, "array.json").document
        val edited = document.copy(entries = document.entries.map { it.copy(enabled = false) })
        val reparsed = WorldbookParser.parse(WorldbookParser.encode(edited), "array.json").document
        assertTrue(reparsed.entries.single().sourceEnabled)
        assertFalse(edited.entries.single().enabled)
        assertEquals("123", reparsed.entries.single().rawFields.getValue("alien").toString())
        assertEquals(document.entries.single().rawFields, edited.entries.single().rawFields)
    }

    @Test fun malformedInputDoesNotSilentlyDropAnEntry() {
        listOf("[]", "{}", """{"entries":{"0":null}}""", """{"entries":{"0":{"disable":"false"}}}""").forEach {
            assertThrows(WorldbookImportException::class.java) { WorldbookParser.parse(it, "invalid.json") }
        }
    }

    @Test fun defaultsNeverGuessStageFromTitleOrUseEnabledInsteadOfDisable() {
        val entry = WorldbookParser.parse("""{"entries":{"0":{"comment":"negative prompt","constant":true,"enabled":false,"content":"sample"}}}""", "safe.json")
            .document.entries.single()
        assertEquals(WorldbookStage.UNSUPPORTED, entry.stage)
        assertTrue(entry.sourceEnabled)
    }
}
