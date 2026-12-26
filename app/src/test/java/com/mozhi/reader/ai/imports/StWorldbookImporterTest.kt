package com.mozhi.reader.ai.imports

import com.mozhi.reader.ai.lorebook.LoreScope
import com.mozhi.reader.ai.lorebook.LoreSource
import com.mozhi.reader.ai.lorebook.SelectiveLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StWorldbookImporterTest {
    @Test fun parsesObjectEntriesAndMapsSillyTavernFields() {
        val result = StWorldbookImporter.parse(
            """{"entries":{"10":{"uid":10,"comment":"主角","constant":true,"disable":false,"key":"林, 雨","keysecondary":["夜","窗"],"selectiveLogic":1,"use_regex":true,"order":7,"position":0,"content":"黑发"}}}""",
            scope = LoreScope.BOOK,
            bookId = 42
        )
        val entry = result.entries.single()
        assertEquals("主角", entry.title)
        assertEquals(listOf("林", "雨"), entry.keys)
        assertEquals(listOf("夜", "窗"), entry.secondaryKeys)
        assertEquals(SelectiveLogic.AND_ALL, entry.selectiveLogic)
        assertTrue(entry.isConstant)
        assertTrue(entry.useRegex)
        assertTrue(entry.enabled)
        assertEquals(7, entry.order)
        assertEquals(42L, entry.bookId)
        assertEquals(LoreSource.ST_IMPORT, entry.source)
        assertEquals("0", entry.sourceMetadata["position"]?.toString())
    }

    @Test fun parsesArrayEntriesAndCleansMarkupWithoutExecutingMacros() {
        val source = """{"entries":[{"uid":1,"name":"测试","disable":true,"content":"甲<!-- 注释 --><script>alert(1)</script><b>乙</b> {{char}} {@getvar::name@}"}]}"""
        val kept = StWorldbookImporter.parse(source, scope = LoreScope.GLOBAL).entries.single()
        val removed = StWorldbookImporter.parse(source, scope = LoreScope.GLOBAL, macroHandling = StMacroHandling.REMOVE).entries.single()
        assertEquals("甲 乙 {{char}} {@getvar::name@}", kept.content)
        assertEquals("甲 乙", removed.content)
        assertFalse(kept.enabled)
        assertTrue(kept.macroWarnings.isNotEmpty())
    }

    @Test fun rejectsInvalidJsonAndMissingBookScope() {
        val invalid = runCatching { StWorldbookImporter.parse("not json", scope = LoreScope.GLOBAL) }.exceptionOrNull()
        val missingBook = runCatching { StWorldbookImporter.parse("""{"entries":[]}""") }.exceptionOrNull()
        assertTrue(invalid is IllegalArgumentException)
        assertTrue(invalid?.message.orEmpty().contains("JSON"))
        assertTrue(missingBook is IllegalArgumentException)
        assertTrue(missingBook?.message.orEmpty().contains("bookId"))
    }

    @Test fun extractsStaticTextFromTavernHelperScriptPackageAndStripsScripts() {
        val fixture = """
            {
              "id": "th-fixture-1",
              "name": "合成脚本包",
              "enabled": true,
              "type": "script",
              "info": "静态说明：<b>雨夜</b>银发角色保持冷色调。<script>alert(1)</script><% code %>",
              "content": "console.log('should not run');\nconst x = `<script>evil()</script>`;",
              "button": {"enabled": true, "text": "打开"},
              "data": {"rules": "画面规则：使用柔和月光。</br><script>bad()</script>"}
            }
        """.trimIndent()
        val result = StWorldbookImporter.parse(fixture, scope = LoreScope.GLOBAL)
        assertEquals(2, result.entries.size)
        val infoEntry = result.entries.single { it.title == "合成脚本包 · 静态说明" }
        val rulesEntry = result.entries.single { it.title == "合成脚本包 · 静态规则" }
        assertTrue(infoEntry.content.contains("静态说明："))
        assertTrue(infoEntry.content.contains("雨夜"))
        assertTrue(infoEntry.content.contains("银发角色保持冷色调。"))
        assertTrue(rulesEntry.content.contains("柔和月光。"))
        result.entries.forEach { entry ->
            assertTrue(entry.isConstant)
            assertTrue(entry.enabled)
            assertEquals(LoreSource.ST_IMPORT, entry.source)
            assertTrue(entry.sourceMetadata.containsKey("tavernHelper"))
            assertFalse(entry.content.contains("script"))
            assertFalse(entry.content.contains("console"))
            assertFalse(entry.content.contains("<%"))
        }
        assertEquals("info", infoEntry.sourceMetadata["tavernHelperField"]?.toString()?.trim('"'))
        assertEquals("rules", rulesEntry.sourceMetadata["tavernHelperField"]?.toString()?.trim('"'))
        assertTrue(result.warnings.any {
            it.contains("检测到 TavernHelper 脚本包：仅安全提取了静态规则文本，所有脚本与变量自动更新逻辑不会执行")
        })
    }

    @Test fun extractsEmbeddedEntriesFromTavernHelperBundleWithoutRunningScripts() {
        val fixture = """
            {
              "name": "合成脚本合集",
              "type": "tavern_helper",
              "scripts": [
                {
                  "name": "脚本甲",
                  "type": "script",
                  "content": "throw new Error('should not execute');",
                  "info": "脚本甲说明",
                  "data": {
                    "worldbook": {
                      "entries": [
                        {"uid": 1, "comment": "内嵌规则", "key": ["雨"], "content": "内嵌正文 <script>x()</script>保持冷色"}
                      ]
                    }
                  }
                }
              ]
            }
        """.trimIndent()
        val result = StWorldbookImporter.parse(fixture, scope = LoreScope.GLOBAL)
        val embedded = result.entries.single { it.title == "内嵌规则" }
        assertTrue(embedded.isConstant)
        assertTrue(embedded.content.contains("内嵌正文"))
        assertTrue(embedded.content.contains("保持冷色"))
        assertFalse(embedded.content.contains("script"))
        assertFalse(embedded.content.contains("x()"))
        assertEquals("embeddedEntries", embedded.sourceMetadata["tavernHelperSource"]?.toString()?.trim('"'))
        assertEquals("脚本甲", embedded.sourceMetadata["tavernHelperScript"]?.toString()?.trim('"'))
        assertTrue(result.entries.any { it.title == "脚本甲 · 静态说明" && it.content == "脚本甲说明" })
        assertFalse(result.entries.any { it.content.contains("throw new Error") })
        assertTrue(result.warnings.any { it.contains("检测到 TavernHelper 脚本包") })
    }

    @Test fun pureTavernHelperScriptPackageRejectsWithClearChineseError() {
        val fixture = """
            {
              "name": "纯脚本包",
              "type": "script",
              "content": "const a = 1; function run() { return 'x'; }",
              "info": "",
              "data": {},
              "button": {"enabled": true, "text": ""}
            }
        """.trimIndent()
        val error = runCatching { StWorldbookImporter.parse(fixture, scope = LoreScope.GLOBAL) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        val message = error?.message.orEmpty()
        assertTrue(message.contains("TavernHelper 脚本包"))
        assertTrue(message.contains("不包含可直接导入的静态世界书条目"))
        assertTrue(message.contains("不会执行任何脚本"))
    }

    @Test fun extractsWorldbookNameRecursionFlagsAndDeduplicatesCollidingUids() {
        val source = """
            {
              "name": "仙侠视觉世界书",
              "description": "服装与场景",
              "entries": [
                {"uid": 1, "comment": "甲", "key": ["剑"], "preventRecursion": true, "excludeRecursion": 0, "disable": false, "content": "青锋剑"},
                {"uid": 1, "comment": "乙", "key": ["塔"], "prevent_recursion": 0, "exclude_recursion": true, "disable": true, "content": "锁妖塔"}
              ]
            }
        """.trimIndent()
        val parsed = StWorldbookImporter.parse(source, scope = LoreScope.GLOBAL, defaultWorldbookName = "fallback")
        assertEquals("仙侠视觉世界书", parsed.worldbookName)
        assertEquals("服装与场景", parsed.description)
        assertEquals(2, parsed.entries.size)
        assertEquals(2, parsed.entries.map { it.id }.distinct().size)
        assertTrue(parsed.entries[0].preventRecursion)
        assertFalse(parsed.entries[0].excludeRecursion)
        assertTrue(parsed.entries[0].enabled)
        assertFalse(parsed.entries[1].preventRecursion)
        assertTrue(parsed.entries[1].excludeRecursion)
        assertFalse(parsed.entries[1].enabled)

        val fallbackParsed = StWorldbookImporter.parse(
            """{"entries":[{"uid":2,"comment":"丙","content":"月色"}]}""",
            scope = LoreScope.GLOBAL,
            defaultWorldbookName = "文件名兜底"
        )
        assertEquals("文件名兜底", fallbackParsed.worldbookName)
    }
}
