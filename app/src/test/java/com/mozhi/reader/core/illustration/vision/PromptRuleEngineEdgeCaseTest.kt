package com.mozhi.reader.core.illustration.vision

import com.mozhi.reader.ai.director.PromptLayer
import com.mozhi.reader.ai.director.PromptLayerInput
import com.mozhi.reader.ai.director.PromptRuleEngine
import com.mozhi.reader.ai.director.PromptVariables
import com.mozhi.reader.ai.lorebook.LoreEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure offline edge-case coverage for six-layer prompt composition and conflict detection. */
class PromptRuleEngineEdgeCaseTest {

    private fun layer(
        layer: PromptLayer,
        content: String,
        title: String = layer.name,
        source: String = "test",
        enabled: Boolean = true,
        priority: Int = 100,
        facts: Map<String, String> = emptyMap()
    ) = PromptLayerInput(
        layer = layer, title = title, source = source, content = content,
        enabled = enabled, priority = priority, facts = facts
    )

    private fun lore(
        id: String,
        title: String,
        content: String = "content",
        enabled: Boolean = true,
        constant: Boolean = false,
        keys: List<String> = emptyList()
    ) = LoreEntry(
        id = id, title = title, isConstant = constant, enabled = enabled, keys = keys, content = content
    )

    @Test
    fun composeSortsAllSixLayersBroadToSpecificAndPriorityWithinLayer() {
        val preview = PromptRuleEngine.compose(
            listOf(
                layer(PromptLayer.SHOT_OVERRIDE, "shot {{mood}}", priority = 1),
                layer(PromptLayer.CHARACTER_DNA, "dna"),
                layer(PromptLayer.GLOBAL, "global-low", priority = 10),
                layer(PromptLayer.BOOK_LORE, "lore"),
                layer(PromptLayer.GLOBAL, "global-high", priority = 50),
                layer(PromptLayer.CHAPTER_STATE, "chapter"),
                layer(PromptLayer.STYLE_PRESET, "style")
            ),
            mapOf("mood" to "rainy")
        )
        assertEquals(
            listOf(
                PromptLayer.GLOBAL, PromptLayer.GLOBAL, PromptLayer.STYLE_PRESET, PromptLayer.BOOK_LORE,
                PromptLayer.CHARACTER_DNA, PromptLayer.CHAPTER_STATE, PromptLayer.SHOT_OVERRIDE
            ),
            preview.layers.map { it.layer }
        )
        assertEquals(listOf(50, 10), preview.layers.take(2).map { it.priority })
        assertEquals(
            "global-high\n\nglobal-low\n\nstyle\n\nlore\n\ndna\n\nchapter\n\nshot rainy",
            preview.resolvedPrompt
        )
        assertTrue(preview.unresolvedVariables.isEmpty())
        assertTrue(preview.conflicts.isEmpty())
    }

    @Test
    fun composeFiltersDisabledBlankDuplicatesAndReportsUnresolvedVariablesDistinctly() {
        val preview = PromptRuleEngine.compose(
            listOf(
                layer(PromptLayer.GLOBAL, "disabled layer", enabled = false),
                layer(PromptLayer.GLOBAL, "   "),
                layer(PromptLayer.GLOBAL, "{{blank}}"),
                layer(PromptLayer.STYLE_PRESET, "shared {{known}}"),
                layer(PromptLayer.BOOK_LORE, "shared {{known}}"),
                layer(PromptLayer.CHARACTER_DNA, "needs {{missing}} and {{missing=fallback}} and {{absent}}"),
                layer(PromptLayer.CHAPTER_STATE, "default {{color:blue}} value {{tone=warm}} {{missing}}"),
                layer(PromptLayer.SHOT_OVERRIDE, "   ", facts = mapOf("outfit" to "black coat"))
            ),
            mapOf("known" to "v", "blank" to "   ", "missing" to "", "absent" to "")
        )
        assertEquals(
            listOf(
                PromptLayer.STYLE_PRESET, PromptLayer.BOOK_LORE, PromptLayer.CHARACTER_DNA,
                PromptLayer.CHAPTER_STATE, PromptLayer.SHOT_OVERRIDE
            ),
            preview.layers.map { it.layer }
        )
        assertEquals(
            listOf(
                "shared v",
                "needs {{missing}} and fallback and {{absent}}",
                "default blue value warm {{missing}}"
            ),
            preview.resolvedPrompt.split("\n\n")
        )
        assertEquals(listOf("missing", "absent"), preview.unresolvedVariables)
        val factOnly = preview.layers.last()
        assertEquals("", factOnly.content)
        assertEquals(mapOf("outfit" to "black coat"), factOnly.facts)
        assertTrue(preview.conflicts.isEmpty())
    }

    @Test
    fun promptVariablesResolvesValuesAndDefaultsForBothSeparators() {
        val text = "{{name}}/{{name=fallback}}/{{tone:warm}}/{{ blank=spaced}}/{{a.b-c_1}}/{{required}}/{{unicode中文}}/{{}}"
        assertEquals(
            listOf("name", "tone", "blank", "a.b-c_1", "required"),
            PromptVariables.keys(text)
        )
        val values = mapOf("name" to "Lynn", "blank" to "", "a.b-c_1" to "v1")
        assertEquals(
            "Lynn/Lynn/warm/spaced/v1/{{required}}/{{unicode中文}}/{{}}",
            PromptVariables.resolve(text, values)
        )
        assertEquals(listOf("required"), PromptVariables.unresolved(text, values))
        assertEquals(listOf("name"), PromptVariables.unresolved("{{name}} {{name=default}}", emptyMap()))
        assertTrue(PromptVariables.unresolved("plain text", emptyMap()).isEmpty())
        assertTrue(PromptVariables.keys("").isEmpty())
        assertEquals("", PromptVariables.resolve("", emptyMap()))
    }

    @Test
    fun promptVariablesAssignmentsParseAndFormat() {
        val raw = """
            # comment=ignored
            outfit = white shirt

            =missingKey
            no-equals-line
            hair=black
            tint = # no comment stripping in values
            outfit=black coat
        """.trimIndent()
        val parsed = PromptVariables.parseAssignments(raw)
        assertEquals(
            mapOf(
                "outfit" to "black coat",
                "hair" to "black",
                "tint" to "# no comment stripping in values"
            ),
            parsed
        )
        assertEquals(
            "hair=black\noutfit=black coat\ntint=# no comment stripping in values",
            PromptVariables.formatAssignments(parsed)
        )
        assertEquals("", PromptVariables.formatAssignments(emptyMap()))
        assertTrue(PromptVariables.parseAssignments("").isEmpty())
        assertEquals(mapOf("k" to "a=b=c"), PromptVariables.parseAssignments("k = a=b=c"))
    }

    @Test
    fun detectConflictsReportsMismatchedFactsAcrossLayersCaseInsensitively() {
        val global = layer(
            PromptLayer.GLOBAL, "g",
            facts = mapOf("outfit" to "White Shirt", "hair" to "black")
        )
        val shot = layer(
            PromptLayer.SHOT_OVERRIDE, "s",
            facts = mapOf("outfit" to "black coat", "hair" to "BLACK", "pose" to "running")
        )
        val chapter = layer(PromptLayer.CHAPTER_STATE, "c", facts = mapOf("pose" to "standing"))
        val conflicts = PromptRuleEngine.detectConflicts(listOf(global, shot, chapter))
        assertEquals(2, conflicts.size)
        val outfit = conflicts.single { it.fact == "outfit" }
        assertEquals(PromptLayer.GLOBAL, outfit.layerA)
        assertEquals(PromptLayer.SHOT_OVERRIDE, outfit.layerB)
        assertEquals("White Shirt", outfit.valueA)
        assertEquals("black coat", outfit.valueB)
        assertEquals(
            "单张插图覆盖「black coat」与全局规则「White Shirt」在 outfit 上不一致",
            outfit.description
        )
        val pose = conflicts.single { it.fact == "pose" }
        assertEquals(PromptLayer.SHOT_OVERRIDE, pose.layerA)
        assertEquals(PromptLayer.CHAPTER_STATE, pose.layerB)
        assertFalse(conflicts.any { it.fact == "hair" })

        val sameLayer = PromptRuleEngine.detectConflicts(
            listOf(
                layer(PromptLayer.CHAPTER_STATE, "c1", facts = mapOf("pose" to "standing")),
                layer(PromptLayer.CHAPTER_STATE, "c2", facts = mapOf("pose" to "sitting"))
            )
        )
        assertTrue(sameLayer.isEmpty())
    }

    @Test
    fun composeDetectsConflictsAfterLayerOrderingAndIgnoresDisabledLayers() {
        val preview = PromptRuleEngine.compose(
            listOf(
                layer(PromptLayer.SHOT_OVERRIDE, "shot", facts = mapOf("outfit" to "black coat")),
                layer(PromptLayer.GLOBAL, "global", facts = mapOf("outfit" to "white shirt")),
                layer(
                    PromptLayer.STYLE_PRESET, "disabled style",
                    enabled = false, facts = mapOf("outfit" to "red dress")
                ),
                layer(PromptLayer.CHAPTER_STATE, "chapter", facts = mapOf("outfit" to "WHITE SHIRT"))
            )
        )
        assertEquals(
            listOf(PromptLayer.GLOBAL, PromptLayer.CHAPTER_STATE, PromptLayer.SHOT_OVERRIDE),
            preview.layers.map { it.layer }
        )
        assertEquals(2, preview.conflicts.size)
        assertEquals(
            setOf(PromptLayer.GLOBAL, PromptLayer.CHAPTER_STATE),
            preview.conflicts.map { it.layerA }.toSet()
        )
        assertTrue(preview.conflicts.all { it.layerB == PromptLayer.SHOT_OVERRIDE })
        assertTrue(preview.conflicts.all { it.fact == "outfit" })
        assertFalse(preview.conflicts.any { it.layerA == PromptLayer.STYLE_PRESET })
        assertEquals(PromptLayer.CHAPTER_STATE, preview.layers[1].layer)
        assertEquals("WHITE SHIRT", preview.layers[1].facts["outfit"])
    }

    @Test
    fun detectLoreConflictsFindsDuplicateTitlesAndSharedTriggerKeys() {
        val entries = listOf(
            lore("1", "主角", constant = true, keys = listOf("雨")),
            lore("2", " 主角 ", content = "other", constant = true),
            lore("3", "雨夜", keys = listOf("Rain", " ")),
            lore("4", "窗边", keys = listOf("rain", "RAIN")),
            lore("5", "停用重复", enabled = false),
            lore("6", "停用重复", enabled = false),
            lore("7", "只出现一次", keys = listOf("solo", "solo")),
            lore("8", "常驻含雨", constant = true, keys = listOf("rain")),
            lore("idA", "", keys = listOf("Shared")),
            lore("idB", "  ", keys = listOf("shared"))
        )
        val issues = PromptRuleEngine.detectLoreConflicts(entries)
        assertEquals(
            listOf(
                "同名条目「主角」存在 2 条",
                "触发词「rain」同时属于：雨夜、窗边",
                "触发词「shared」同时属于：idA、idB"
            ),
            issues
        )
    }

    @Test
    fun emptyAndFilteredInputsReturnEmptyPreviewsAndNoConflicts() {
        val empty = PromptRuleEngine.compose(emptyList())
        assertTrue(empty.layers.isEmpty())
        assertEquals("", empty.resolvedPrompt)
        assertTrue(empty.unresolvedVariables.isEmpty())
        assertTrue(empty.conflicts.isEmpty())

        val filtered = PromptRuleEngine.compose(
            listOf(
                layer(PromptLayer.GLOBAL, "hidden", enabled = false),
                layer(PromptLayer.STYLE_PRESET, "   ")
            )
        )
        assertTrue(filtered.layers.isEmpty())
        assertEquals("", filtered.resolvedPrompt)
        assertTrue(filtered.unresolvedVariables.isEmpty())
        assertTrue(filtered.conflicts.isEmpty())

        assertTrue(PromptRuleEngine.detectConflicts(emptyList()).isEmpty())
        assertTrue(PromptRuleEngine.detectConflicts(listOf(layer(PromptLayer.GLOBAL, "a"))).isEmpty())
        assertTrue(
            PromptRuleEngine.detectConflicts(
                listOf(layer(PromptLayer.GLOBAL, "a"), layer(PromptLayer.SHOT_OVERRIDE, "b"))
            ).isEmpty()
        )
        assertTrue(PromptRuleEngine.detectLoreConflicts(emptyList()).isEmpty())
        assertTrue(
            PromptRuleEngine.detectLoreConflicts(
                listOf(
                    lore("a", "", enabled = false, keys = listOf("x")),
                    lore("b", "无触发词", keys = listOf(" ", ""))
                )
            ).isEmpty()
        )
    }
}