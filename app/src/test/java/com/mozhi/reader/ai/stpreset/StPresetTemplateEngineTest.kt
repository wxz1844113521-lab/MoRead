package com.mozhi.reader.ai.stpreset

import com.mozhi.reader.ai.client.ChatRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class StPresetTemplateEngineTest {

    private fun entry(
        id: String,
        role: String,
        enabled: Boolean,
        content: String,
        name: String = id
    ) = StPresetEntry(
        identifier = id,
        name = name,
        role = role,
        enabled = enabled,
        content = content,
        order = 0
    )

    private fun vars(
        context: String = "",
        body: String = "",
        userRequest: String = "",
        worldbookTrigger: String = "",
        characters: String = "",
        genericCharacters: String = "",
        genericOutfits: String = "",
        constantLoreText: String = "",
        triggeredLoreText: String = ""
    ) = StDirectorVariables(
        context = context,
        body = body,
        userRequest = userRequest,
        worldbookTrigger = worldbookTrigger,
        characters = characters,
        genericCharacters = genericCharacters,
        genericOutfits = genericOutfits,
        constantLoreText = constantLoreText,
        triggeredLoreText = triggeredLoreText
    )

    @Test fun parsesNestedPresetObjectPreservingOrderAndRoles() {
        val source = """
        {
          " 导演预设 ": {
            "entries": [
              {"id":"a","name":"首条","role":"system","enabled":true,"content":"系统提示"},
              {"id":"b","role":"user","enabled":false,"content":"被关闭"},
              {"id":"c","role":"assistant","enabled":true,"content":"助手回复"}
            ]
          }
        }
        """.trimIndent()
        val doc = StPresetTemplateEngine.parsePreset(source)
        assertEquals("导演预设", doc.name)
        assertEquals(3, doc.entries.size)
        assertEquals("a", doc.entries[0].identifier)
        assertEquals("system", doc.entries[0].role)
        assertEquals("user", doc.entries[1].role)
        assertEquals("assistant", doc.entries[2].role)
        assertTrue(doc.sourceSha256.matches(Regex("[0-9a-f]{64}")))

        val result = StPresetTemplateEngine.render(doc, vars())
        assertEquals(2, result.messages.size)
        assertEquals(ChatRole.SYSTEM, result.messages[0].role)
        assertEquals("系统提示", result.messages[0].content)
        assertEquals(ChatRole.ASSISTANT, result.messages[1].role)
        assertEquals("助手回复", result.messages[1].content)
        assertTrue(result.warnings.any { it.contains("关闭") })
        assertFalse(result.messages.any { it.content == "被关闭" })
    }

    @Test fun parsesEntriesAsNumericKeyObject() {
        val source = """{"entries":{"7":{"identifier":"x","role":"user","content":"对象条目"}}}"""
        val doc = StPresetTemplateEngine.parsePreset(source)
        assertEquals("x", doc.entries.first().identifier)
        val result = StPresetTemplateEngine.render(doc, vars())
        assertEquals(1, result.messages.size)
        assertEquals("对象条目", result.messages.first().content)
        assertEquals(ChatRole.USER, result.messages.first().role)
    }

    @Test fun setvarIsVisibleToLaterEntriesViaGetvar() {
        val doc = StPresetDocument(
            entries = listOf(
                entry("e1", "system", true, "{@setvar::主角::林晚@}"),
                entry("e2", "system", true, "主角是 {@getvar::主角@}")
            )
        )
        val result = StPresetTemplateEngine.render(doc, vars())
        // 仅含 setvar 的条目渲染后为空，不会作为消息发出，但变量对后续条目可见
        assertEquals(1, result.messages.size)
        assertEquals("主角是 林晚", result.messages[0].content)
        assertEquals("林晚", result.variables["主角"])
    }

    @Test fun ifKeepsTrueBranchAndDropsFalseBranch() {
        val trueDoc = StPresetDocument(
            entries = listOf(entry(
                "t", "system", true,
                "{@setvar::k::yes@}{@if k@}保留内容{@/if@}"
            ))
        )
        val trueResult = StPresetTemplateEngine.render(trueDoc, vars())
        assertTrue(trueResult.messages.first().content.contains("保留内容"))

        val falseDoc = StPresetDocument(
            entries = listOf(entry("f", "system", true, "{@if k@}不应出现{@/if@}"))
        )
        val falseResult = StPresetTemplateEngine.render(falseDoc, vars())
        assertTrue(falseResult.messages.isEmpty())
    }

    @Test fun supportsNestedIfAndInequalityComparison() {
        val doc = StPresetDocument(
            entries = listOf(entry(
                "n", "system", true,
                "{@setvar::level::3@}{@if level != 1@}外层{@if level == 3@}内层{@/if@}{@/if@}"
            ))
        )
        val result = StPresetTemplateEngine.render(doc, vars())
        assertEquals("外层内层", result.messages.first().content)
    }

    @Test fun falseBranchDoesNotExecuteSetvarInside() {
        val doc = StPresetDocument(
            entries = listOf(
                entry("x", "system", true, "{@if k@}{@setvar::later::1@}{@/if@}"),
                entry("y", "system", true, "值={@getvar::later@}")
            )
        )
        val result = StPresetTemplateEngine.render(doc, vars())
        assertTrue(result.warnings.any { it.contains("later") })
        assertEquals(1, result.messages.size)
        assertEquals("值=", result.messages[0].content)
    }

    @Test fun rollIsDeterministicWithFixedSeedAndWithinRange() {
        val doc = StPresetDocument(
            entries = listOf(entry("r", "system", true, "掷骰 {{roll 2d20}}"))
        )
        val a = StPresetTemplateEngine.render(doc, vars(), Random(42))
        val b = StPresetTemplateEngine.render(doc, vars(), Random(42))
        assertEquals(a.messages.first().content, b.messages.first().content)
        val n = a.messages.first().content.removePrefix("掷骰 ").toInt()
        assertTrue(n in 2..40)
    }

    @Test fun replacesAllHostPlaceholders() {
        val doc = StPresetDocument(
            entries = listOf(entry(
                "h", "system", true,
                "上下文={{上下文}} 正文={{正文}} 用户需求={{用户需求}} 世界书={{世界书触发}} " +
                    "角色={{角色启用列表}} 通用角色={{通用角色启用列表}} 通用服装={{通用服装启用列表}}"
            ))
        )
        val v = vars(
            context = "ctx", body = "body", userRequest = "req", worldbookTrigger = "wb",
            characters = "A, B", genericCharacters = "G1, G2", genericOutfits = "O1"
        )
        val content = StPresetTemplateEngine.render(doc, v).messages.first().content
        assertTrue(content.contains("上下文=ctx"))
        assertTrue(content.contains("正文=body"))
        assertTrue(content.contains("用户需求=req"))
        assertTrue(content.contains("世界书=wb"))
        assertTrue(content.contains("角色=A, B"))
        assertTrue(content.contains("通用角色=G1, G2"))
        assertTrue(content.contains("通用服装=O1"))
    }

    @Test fun genericCharacterAliasMapsToSameVariable() {
        val doc = StPresetDocument(
            entries = listOf(entry("g", "system", true, "{{通用角色列表}}"))
        )
        val result = StPresetTemplateEngine.render(doc, vars(genericCharacters = "通用角色"))
        assertEquals("通用角色", result.messages.first().content)
    }

    @Test fun unknownPlaceholderKeptAsTextWithWarning() {
        val doc = StPresetDocument(
            entries = listOf(entry("u", "system", true, "未知={{chathistory}} 保留"))
        )
        val result = StPresetTemplateEngine.render(doc, vars())
        assertTrue(result.messages.first().content.contains("{{chathistory}}"))
        assertTrue(result.warnings.any { it.contains("chathistory") })
    }

    @Test fun roleCallMarkersStayUntouched() {
        val marker = "${'$'}角色调用${'$'} 与 ${'$'}服装调用${'$'} 与 ${'$'}调用${'$'}"
        val doc = StPresetDocument(
            entries = listOf(entry("c", "system", true, marker))
        )
        val result = StPresetTemplateEngine.render(doc, vars())
        assertEquals(marker, result.messages.first().content)
    }

    @Test fun rejectsUnclosedIfBlock() {
        val doc = StPresetDocument(
            entries = listOf(entry("z", "system", true, "{@if k@}没有结束"))
        )
        val thrown = runCatching { StPresetTemplateEngine.render(doc, vars()) }.exceptionOrNull()
        assertTrue(thrown is IllegalArgumentException)
    }

    @Test fun rejectsOversizedTotalInsteadOfTruncating() {
        val doc = StPresetDocument(
            entries = listOf(entry("big", "system", true, "a".repeat(1_000)))
        )
        val thrown = runCatching {
            StPresetTemplateEngine.render(doc, vars(), maxTotalChars = 100)
        }.exceptionOrNull()
        assertTrue(thrown is IllegalArgumentException)
        assertTrue(thrown?.message.orEmpty().contains("100"))
    }

    @Test fun rejectsInvalidBlankAndEntrylessSourceJson() {
        val invalid = runCatching { StPresetTemplateEngine.parsePreset("{not json") }.exceptionOrNull()
        assertTrue(invalid is IllegalArgumentException)
        val empty = runCatching { StPresetTemplateEngine.parsePreset("") }.exceptionOrNull()
        assertTrue(empty is IllegalArgumentException)
        val noEntries = runCatching { StPresetTemplateEngine.parsePreset("{}") }.exceptionOrNull()
        assertTrue(noEntries is IllegalArgumentException)
    }

    @Test fun initialVariablesTakePriorityOverSetvar() {
        val doc = StPresetDocument(
            entries = listOf(
                entry("a", "system", true, "{@setvar::生图数量::1@}{@setvar::彩蛋开关::on@}"),
                entry("b", "system", true, "数量={@getvar::生图数量@} 彩蛋={@getvar::彩蛋开关@}")
            )
        )
        val result = StPresetTemplateEngine.render(
            doc, vars(), initialVariables = mapOf("生图数量" to "4")
        )
        assertEquals("数量=4 彩蛋=on", result.messages[0].content)
        assertEquals("4", result.variables["生图数量"])
        assertEquals("on", result.variables["彩蛋开关"])
    }

    @Test fun collectSetVarsFindsDefaultsInOrderAndDedupes() {
        val doc = StPresetDocument(
            entries = listOf(
                entry("s1", "system", true,
                    "{@setvar::生图数量::1@}{@if 开关@}{@setvar::彩蛋开关::on@}{@/if@}"),
                entry("s2", "system", true, "{@setvar::生图数量::9@}"),
                entry("off", "system", false, "{@setvar::停用键::x@}")
            )
        )
        val collected = StPresetTemplateEngine.collectSetVars(doc)
        assertEquals(2, collected.size)
        assertEquals("生图数量", collected[0].key)
        assertEquals("1", collected[0].value)
        assertEquals(0, collected[0].entryIndex)
        assertEquals("s1", collected[0].entryName)
        assertEquals("彩蛋开关", collected[1].key)
        assertEquals("on", collected[1].value)
        assertEquals(0, collected[1].entryIndex)
        assertFalse(collected.any { it.key == "停用键" })
    }

    @Test fun renderEntriesReturnsAllEntriesPreservingOrderRoleAndRawLength() {
        val doc = StPresetDocument(
            entries = listOf(
                entry("e1", "system", true, "系统提示"),
                entry("e2", "user", false, "{@setvar::停用键::x@} 停用内容"),
                entry("e3", "assistant", true, "")
            )
        )
        val result = StPresetTemplateEngine.renderEntries(doc, vars())
        assertEquals(3, result.entries.size)

        val first = result.entries[0]
        assertEquals("e1", first.identifier)
        assertEquals("system", first.role)
        assertTrue(first.enabled)
        assertEquals("系统提示", first.renderedText)
        assertEquals(4, first.rawLength)

        val disabled = result.entries[1]
        assertEquals("user", disabled.role)
        assertFalse(disabled.enabled)
        assertEquals("", disabled.renderedText)

        val blank = result.entries[2]
        assertTrue(blank.enabled)
        assertEquals("", blank.renderedText)

        assertEquals(1, result.messages.size)
        assertEquals(ChatRole.SYSTEM, result.messages[0].role)
        assertFalse(result.variables.containsKey("停用键"))
    }

    @Test fun renderLoreContentExpandsGetvarAndNestedIfFromSnapshot() {
        val warnings = mutableListOf<String>()
        val lore = "A{@getvar::画风@}B{{getvar::画风}}C" +
            "{@if 画风 == \"水彩\"@}水彩{@if 模式@}开启{@/if@}{@/if@}" +
            "{@if 开关@}不应出现{@/if@}"
        val rendered = StPresetTemplateEngine.renderLoreContent(
            lore,
            mapOf("画风" to "水彩", "模式" to "精细", "开关" to "关"),
            warnings
        )
        assertEquals("A水彩B水彩C水彩开启", rendered)
        assertTrue(warnings.isEmpty())
    }

    @Test fun presetPlaceholdersEvaluateLoreWithCurrentVariablesSnapshot() {
        val doc = StPresetDocument(
            entries = listOf(
                entry("s", "system", true, "{@setvar::画风::水彩@}"),
                entry("m", "system", true, "蓝={{worldInfoBefore}}|绿={{worldInfoAfter}}|合={{世界书触发}}")
            )
        )
        val v = vars(
            constantLoreText = "常:{@getvar::画风@}",
            triggeredLoreText = "触:{{getvar::画风}}",
            worldbookTrigger = "{@if 画风 == \"水彩\"@}合:水彩{@/if@}"
        )
        val result = StPresetTemplateEngine.render(doc, v)
        assertEquals("蓝=常:水彩|绿=触:水彩|合=合:水彩", result.messages.single().content)
        assertEquals("水彩", result.variables["画风"])
    }

    @Test fun loreEvaluationHonorsVariableOverrides() {
        val doc = StPresetDocument(
            entries = listOf(
                entry("s", "system", true, "{@setvar::画风::水彩@}"),
                entry("m", "system", true, "{{worldInfoBefore}}")
            ),
            variableOverrides = mapOf("画风" to "油画")
        )
        val v = vars(constantLoreText = "{@getvar::画风@}/{{getvar::画风}}")
        val result = StPresetTemplateEngine.renderEntries(doc, v, initialVariables = doc.variableOverrides)
        assertEquals("油画/油画", result.messages.single().content)
        assertEquals("油画", result.variables["画风"])
    }

    @Test fun loreSetvarNeverExecutesOrPollutesPresetVariables() {
        val doc = StPresetDocument(
            entries = listOf(
                entry("s", "system", true, "{@setvar::画风::水彩@}"),
                entry("m", "system", true, "{{worldInfoBefore}}|{@getvar::画风@}")
            )
        )
        val v = vars(constantLoreText = "A{@setvar::画风::被篡改@}B")
        val result = StPresetTemplateEngine.render(doc, v)
        assertEquals("AB|水彩", result.messages.single().content)
        assertEquals("水彩", result.variables["画风"])
        assertTrue(result.warnings.any { it.contains("视觉设定中的写变量指令不会执行") })
    }

    @Test fun loreUndefinedVariablesAndUnknownPlaceholdersHandleSafely() {
        val warnings = mutableListOf<String>()
        val text = "值={@getvar::缺失@};空={{getvar::也没有}};未知={{chathistory}};指令={@unknown@}"
        val rendered = StPresetTemplateEngine.renderLoreContent(text, mapOf("画风" to "水彩"), warnings)
        assertEquals("值=;空=;未知={{chathistory}};指令={@unknown@}", rendered)
        assertTrue(warnings.any { it.contains("缺失") })
        assertTrue(warnings.any { it.contains("也没有") })
        assertTrue(warnings.any { it.contains("chathistory") })
        assertTrue(warnings.any { it.contains("unknown") })
    }

    @Test fun loreUnclosedBlocksAndMalformedDirectivesAreControlled() {
        val warnings = mutableListOf<String>()
        val unclosed = StPresetTemplateEngine.renderLoreContent(
            "前{@if 画风@}未闭合{{getvar::画风}}", mapOf("画风" to "水彩"), warnings
        )
        assertTrue(unclosed.startsWith("前"))
        assertTrue(unclosed.contains("{@if 画风@}"))
        assertTrue(warnings.any { it.contains("未闭合") })

        val extraWarnings = mutableListOf<String>()
        assertEquals("AB", StPresetTemplateEngine.renderLoreContent("A{@/if@}B", emptyMap(), extraWarnings))
        assertTrue(extraWarnings.any { it.contains("多余的") })

        val scriptWarnings = mutableListOf<String>()
        val script = StPresetTemplateEngine.renderLoreContent(
            "<script>alert(1)</script><% evil %>正文", emptyMap(), scriptWarnings
        )
        assertTrue(script.contains("<script>alert(1)</script>"))
        assertTrue(scriptWarnings.any { it.contains("脚本") || it.contains("EJS") })

        val falseBranch = StPresetTemplateEngine.renderLoreContent(
            "{@if 关@}{@setvar::k::v@}{@/if@}保留", emptyMap(), mutableListOf()
        )
        assertEquals("保留", falseBranch)
    }
}
