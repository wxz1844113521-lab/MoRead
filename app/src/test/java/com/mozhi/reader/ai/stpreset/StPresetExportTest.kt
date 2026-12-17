package com.mozhi.reader.ai.stpreset

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 往返断言：[StPresetExport.toJson] 导出的 JSON 再经 [StPresetTemplateEngine.parsePreset]
 * 解析后，预设名、条目顺序、名称、角色、启用状态与正文必须一致；不使用任何真实用户预设内容。
 */
class StPresetExportTest {

    private fun sampleDocument(): StPresetDocument = StPresetDocument(
        id = "st-test-1",
        name = "合成测试预设",
        entries = listOf(
            StPresetEntry(
                identifier = "e1",
                name = "系统条目",
                role = "system",
                enabled = true,
                content = "系统提示正文\n包含 \"双引号\" 与换行符"
            ),
            StPresetEntry(
                identifier = "e2",
                name = "用户条目",
                role = "user",
                enabled = false,
                content = "被停用的用户消息"
            ),
            StPresetEntry(
                identifier = "e3",
                name = "",
                role = "assistant",
                enabled = true,
                content = "助手回复\n第二行\n第三行"
            )
        ),
        sourceSha256 = "",
        createdAt = 0,
        variableOverrides = mapOf("key" to "value")
    )

    @Test fun roundTripPreservesOrderNamesRolesEnabledAndContent() {
        val doc = sampleDocument()
        val parsed = StPresetTemplateEngine.parsePreset(StPresetExport.toJson(doc))

        assertEquals(doc.name, parsed.name)
        assertEquals(doc.entries.size, parsed.entries.size)

        doc.entries.zip(parsed.entries).forEach { (original, restored) ->
            assertEquals(original.identifier, restored.identifier)
            assertEquals(original.name, restored.name)
            assertEquals(original.role, restored.role)
            assertEquals(original.enabled, restored.enabled)
            assertEquals(original.content, restored.content)
        }

        // 长正文里的引号、换行必须原样保留。
        assertEquals("系统提示正文\n包含 \"双引号\" 与换行符", parsed.entries[0].content)
        assertEquals("助手回复\n第二行\n第三行", parsed.entries[2].content)
        assertFalse(parsed.entries[1].enabled)
        assertTrue(parsed.entries[2].enabled)
    }

    @Test fun roundTripKeepsAllThreeRoles() {
        val doc = sampleDocument()
        val parsed = StPresetTemplateEngine.parsePreset(StPresetExport.toJson(doc))

        assertEquals("system", parsed.entries[0].role)
        assertEquals("user", parsed.entries[1].role)
        assertEquals("assistant", parsed.entries[2].role)
    }

    @Test fun suggestedFileNameRemovesIllegalCharacters() {
        val doc = sampleDocument().copy(name = "预设/名:称*?\"<>|")
        assertEquals("预设名称.json", StPresetExport.suggestedFileName(doc))
    }

    @Test fun suggestedFileNameTruncatesLongName() {
        val longName = "长".repeat(80)
        val doc = sampleDocument().copy(name = longName)
        val fileName = StPresetExport.suggestedFileName(doc)
        assertEquals(60 + ".json".length, fileName.length)
        assertEquals("${"长".repeat(60)}.json", fileName)
    }

    @Test fun suggestedFileNameFallsBackForBlankName() {
        val doc = sampleDocument().copy(name = "   ")
        assertEquals("st-director-preset.json", StPresetExport.suggestedFileName(doc))
    }
}
