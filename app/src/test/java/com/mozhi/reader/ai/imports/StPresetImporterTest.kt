package com.mozhi.reader.ai.imports

import com.mozhi.reader.ai.director.DirectorModelType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StPresetImporterTest {
    @Test fun respectsPromptOrderFiltersMarkersAndMapsSamplingParameters() {
        val source = """{"name":"Sample","temperature":0.8,"top_p":0.9,"max_tokens":2048,"prompts":[{"identifier":"second","role":"user","enabled":true,"content":"second text"},{"identifier":"chatHistory","marker":true,"enabled":true,"content":"history marker"},{"identifier":"first","role":"system","enabled":true,"content":"first text"},{"identifier":"disabled","role":"system","enabled":false,"content":"disabled text"}],"prompt_order":[{"identifier":"first","enabled":true},{"identifier":"chatHistory","enabled":true},{"identifier":"second","enabled":true},{"identifier":"disabled","enabled":true}]}"""
        val result = StPresetImporter.parse(source)
        assertEquals("Sample", result.preset.name)
        assertEquals(DirectorModelType.TAG, result.preset.targetModelType)
        assertEquals(0.8f, result.preset.temperature)
        assertEquals(0.9f, result.preset.topP)
        assertEquals(2048, result.preset.maxTokens)
        assertTrue(result.preset.systemPrompt.indexOf("first text") < result.preset.systemPrompt.indexOf("second text"))
        assertFalse(result.preset.systemPrompt.contains("history marker"))
        assertFalse(result.preset.systemPrompt.contains("disabled text"))
        assertTrue(result.warnings.isNotEmpty())
    }

    @Test fun importsNestedEntriesButReplacesUnsupportedMacrosForEditing() {
        val source = """{"preset":{"name":"nested","entries":[{"id":1,"role":"assistant","enabled":true,"content":"Shot {{roll 1d4}} {@getvar::count@}"}]}}"""
        val result = StPresetImporter.parse(source)
        assertEquals("nested", result.preset.name)
        assertTrue(result.preset.systemPrompt.contains("[assistant instruction]"))
        assertTrue(result.preset.systemPrompt.contains("[不支持的 SillyTavern 宏]"))
        assertFalse(result.preset.systemPrompt.contains("{{roll"))
        assertTrue(result.warnings.any { it.contains("宏") })
    }

    @Test fun warnsWhenSourceUsesUnsupportedConditionalTriggers() {
        val source = """{"entries":[{"id":1,"role":"system","enabled":true,"triggerMode":"keyword","triggerWords":["rain"],"content":"visual note"}]}"""
        val result = StPresetImporter.parse(source)

        assertTrue(result.preset.systemPrompt.contains("visual note"))
        assertTrue(result.warnings.any { it.contains("条件触发") })
    }

    @Test fun rejectsInvalidJsonAndOversizedSourceFile() {
        val invalid = runCatching { StPresetImporter.parse("{}") }.exceptionOrNull()
        assertTrue(invalid is IllegalArgumentException)

        val oversizedSource = "x".repeat(8 * 1024 * 1024 + 1)
        val tooLarge = runCatching { StPresetImporter.parse(oversizedSource) }.exceptionOrNull()
        assertTrue(tooLarge is IllegalArgumentException)
        assertTrue(tooLarge?.message.orEmpty().contains("8 MB"))
    }

    @Test fun importsLongPromptWithoutTwelveThousandCharLimitOrTruncation() {
        val first = "a".repeat(12_001)
        val second = "b".repeat(20_000)
        val source = "{\"name\":\"长预设\",\"entries\":[" +
            "{\"role\":\"system\",\"enabled\":true,\"content\":\"$first\"}," +
            "{\"role\":\"user\",\"enabled\":true,\"content\":\"$second\"}]}"
        val result = StPresetImporter.parse(source)
        assertEquals("长预设", result.preset.name)
        val expected = first + "\n\n[user instruction]\n" + second
        assertEquals(expected, result.preset.systemPrompt)
        assertTrue(result.preset.systemPrompt.length > 12_000)
        assertFalse(result.preset.systemPrompt.contains("12,000"))
    }
}
