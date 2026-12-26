package com.mozhi.reader.ai.lorebook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoreMatcherTest {
    @Test fun windowKeepsLastThreeParagraphsAndStopsAtReadableBoundary() {
        val body = "第一段\n第二段\n第三段\n第四段\n第五段\n选段"
        val selectionStart = body.indexOf("选段")

        assertEquals(
            "第三段\n第四段\n第五段",
            LoreMatcher.windowBefore(body, selectionStart)
        )

        val readableEnd = body.indexOf("第五段")
        assertEquals(
            "第二段\n第三段\n第四段",
            LoreMatcher.windowBefore(body, selectionStart, readableEnd)
        )
    }

    @Test fun windowClipsCharactersWithoutStartingInTheMiddleOfAnEarlierParagraph() {
        val paragraphs = listOf("甲".repeat(120), "乙".repeat(120), "丙".repeat(120), "丁".repeat(120))
        val body = paragraphs.joinToString("\n") + "\n选段"
        val window = LoreMatcher.windowBefore(body, body.indexOf("选段"), windowChars = 300)

        assertEquals("${paragraphs[2]}\n${paragraphs[3]}", window)
        assertTrue(window.length <= 300)
    }

    @Test fun windowKeepsTheTailOfOneLongParagraph() {
        val body = "甲".repeat(500) + "选段"

        assertEquals("甲".repeat(100), LoreMatcher.windowBefore(body, 500, windowChars = 100))
    }

    @Test fun substringMatchIsCaseInsensitiveAndReportsWindowOnlyHits() {
        val entries = listOf(
            entry("direct", order = 5, keys = listOf("抬头"), content = "direct hit"),
            entry("context", order = 10, keys = listOf("Silver Fox"), content = "window hit"),
            entry("constant", order = 20, content = "always", isConstant = true)
        )

        val hits = LoreMatcher.match(entries, selection = "她抬头", window = "The silver fox waits.")

        assertEquals(listOf("constant"), hits.constant.map { it.id })
        assertEquals(listOf("direct", "context"), hits.triggered.map { it.id })
        assertFalse(hits.triggered.first().matchedInWindow)
        assertEquals(listOf("抬头"), hits.triggered.first().matchedKeys)
        assertTrue(hits.triggered.last().matchedInWindow)
        assertEquals(listOf("Silver Fox"), hits.triggered.last().matchedKeys)
        assertTrue(hits.warnings.isEmpty())
    }

    @Test fun disabledAndKeylessEntriesAreIgnoredWhileConstantsSortByOrderThenId() {
        val entries = listOf(
            entry("constant-b", order = 20, content = "b", isConstant = true),
            entry("constant-a", order = 10, content = "a", isConstant = true),
            entry("disabled", order = 1, keys = listOf("触发"), content = "off", enabled = false),
            entry("no-keys", order = 2, content = "no keys")
        )

        val hits = LoreMatcher.match(entries, selection = "触发")

        assertEquals(listOf("constant-a", "constant-b"), hits.constant.map { it.id })
        assertTrue(hits.triggered.isEmpty())
    }

    @Test fun secondaryKeysImplementAllFourSelectiveLogicModes() {
        val entries = listOf(
            entry("and-any", keys = listOf("trigger"), secondaryKeys = listOf("红", "蓝"),
                selectiveLogic = SelectiveLogic.AND_ANY, content = "mode"),
            entry("and-all", keys = listOf("trigger"), secondaryKeys = listOf("红", "蓝"),
                selectiveLogic = SelectiveLogic.AND_ALL, content = "mode"),
            entry("not-any", keys = listOf("trigger"), secondaryKeys = listOf("红", "蓝"),
                selectiveLogic = SelectiveLogic.NOT_ANY, content = "mode"),
            entry("not-all", keys = listOf("trigger"), secondaryKeys = listOf("红", "蓝"),
                selectiveLogic = SelectiveLogic.NOT_ALL, content = "mode")
        )

        assertEquals(
            setOf("and-any", "not-all"),
            LoreMatcher.match(entries, selection = "trigger 红").triggered.map { it.id }.toSet()
        )
        assertEquals(
            setOf("and-any", "and-all"),
            LoreMatcher.match(entries, selection = "trigger 红 蓝").triggered.map { it.id }.toSet()
        )
        assertEquals(
            setOf("not-any", "not-all"),
            LoreMatcher.match(entries, selection = "trigger 无").triggered.map { it.id }.toSet()
        )
    }

    @Test fun regexMatchIsCaseInsensitiveAndInvalidPatternWarnsOnce() {
        val entries = listOf(
            entry("regex", keys = listOf("silver\\s+fox"), content = "regex hit", useRegex = true),
            entry("invalid", title = "坏正则", keys = listOf("["), content = "never", useRegex = true)
        )

        val hits = LoreMatcher.match(entries, selection = "SILVER   FOX")

        assertEquals(listOf("regex"), hits.triggered.map { it.id })
        assertEquals(1, hits.warnings.size)
        assertTrue(hits.warnings.single().contains("坏正则"))
        assertTrue(hits.warnings.single().contains("正则无效"))
        assertTrue(LoreMatcher.validate(entries).single().contains("正则无效"))
    }

    @Test fun recursiveMatchChainsEntriesAndRespectsPreventAndExcludeFlags() {
        val entries = listOf(
            entry("a", order = 1, keys = listOf("长剑"), content = "青云宗制式佩剑"),
            entry("b", order = 2, keys = listOf("青云宗"), content = "白衣剑修制服"),
            entry("c", order = 3, keys = listOf("白衣剑修"), content = "银丝云纹发冠"),
            entry("excluded", order = 4, keys = listOf("青云宗"), content = "仅正文触发", excludeRecursion = true),
            entry("stopped-parent", order = 5, keys = listOf("长剑"), content = "暗影徽记", preventRecursion = true),
            entry("stopped-child", order = 6, keys = listOf("暗影徽记"), content = "不会被父条目递归触发")
        )

        val hits = LoreMatcher.match(entries, selection = "他拔出长剑")

        assertEquals(listOf("a", "b", "c", "stopped-parent"), hits.triggered.map { it.id })
        assertFalse(hits.triggered.first { it.id == "a" }.matchedByRecursion)
        assertTrue(hits.triggered.first { it.id == "b" }.matchedByRecursion)
        assertTrue(hits.triggered.first { it.id == "c" }.matchedByRecursion)
        assertFalse(hits.triggered.any { it.id == "excluded" })
        assertFalse(hits.triggered.any { it.id == "stopped-child" })

        val noRecursion = LoreMatcher.match(entries, selection = "他拔出长剑", maxRecursionDepth = 0)
        assertEquals(listOf("a", "stopped-parent"), noRecursion.triggered.map { it.id })
    }

    @Test fun constantEntriesCanTriggerRecursivelyAndCyclesTerminateSafely() {
        val entries = listOf(
            entry("const-1", order = 1, content = "故事发生在霜雪城", isConstant = true),
            entry("cycle-a", order = 2, keys = listOf("霜雪城", "回路乙"), content = "城中矗立回路甲高塔"),
            entry("cycle-b", order = 3, keys = listOf("回路甲"), content = "回路乙铭文闪烁")
        )

        val hits = LoreMatcher.match(entries, selection = "无关键词正文")

        assertEquals(listOf("const-1"), hits.constant.map { it.id })
        assertEquals(listOf("cycle-a", "cycle-b"), hits.triggered.map { it.id })
        assertTrue(hits.triggered.all { it.matchedByRecursion })
    }

    private fun entry(
        id: String,
        title: String = id,
        order: Int = 100,
        keys: List<String> = emptyList(),
        secondaryKeys: List<String> = emptyList(),
        selectiveLogic: SelectiveLogic = SelectiveLogic.AND_ANY,
        useRegex: Boolean = false,
        content: String,
        isConstant: Boolean = false,
        enabled: Boolean = true,
        preventRecursion: Boolean = false,
        excludeRecursion: Boolean = false
    ) = LoreEntry(
        id = id,
        title = title,
        scope = LoreScope.BOOK,
        bookId = 7,
        isConstant = isConstant,
        enabled = enabled,
        keys = keys,
        secondaryKeys = secondaryKeys,
        selectiveLogic = selectiveLogic,
        useRegex = useRegex,
        order = order,
        content = content,
        preventRecursion = preventRecursion,
        excludeRecursion = excludeRecursion
    )
}
