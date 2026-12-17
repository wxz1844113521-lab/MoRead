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
        enabled: Boolean = true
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
        content = content
    )
}
