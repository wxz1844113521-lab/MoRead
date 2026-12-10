package com.mozhi.reader.core.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptChannelTest {
    private fun channel(
        id: String,
        mode: String = PromptChannel.TRIGGER_ALWAYS,
        keywords: String = "",
        scanDepth: Int = 2,
        position: Int = 1,
        sortOrder: Int = 10,
        content: String = "content-$id",
        enabled: Boolean = true
    ) = PromptChannel(id = id, name = id, triggerMode = mode, keywords = keywords,
        scanDepth = scanDepth, position = position, sortOrder = sortOrder,
        content = content, enabled = enabled)

    private val context = PromptChannelContext(
        recentText = "第一段\n少女推开木门\n她看见雨中的古堡",
        materials = listOf(
            MacroMaterial(id = "c", kind = MaterialParts.KIND_CHARACTER, name = "爱丽丝",
                aliases = listOf("Alice"), description = "金发少女", trigger = "alice_(oc)",
                parts = mapOf("hair" to "blonde_hair"))
        )
    )

    @Test fun alwaysChannelMatchesUnlessDisabledOrEmpty() {
        assertTrue(PromptChannels.matches(channel("a"), context))
        assertFalse(PromptChannels.matches(channel("a", enabled = false), context))
        assertFalse(PromptChannels.matches(channel("a", content = " "), context))
    }

    @Test fun keywordChannelOnlyScansRecentLines() {
        assertTrue(PromptChannels.matches(channel("k", PromptChannel.TRIGGER_KEYWORD, "古堡"), context))
        assertFalse(PromptChannels.matches(channel("k", PromptChannel.TRIGGER_KEYWORD, "第一段"), context))
        assertTrue(PromptChannels.matches(channel("k", PromptChannel.TRIGGER_KEYWORD, "第一段", scanDepth = 3), context))
    }

    @Test fun regexChannelSupportsSlashFormAndInvalidPatterns() {
        assertTrue(PromptChannels.matches(channel("r", PromptChannel.TRIGGER_REGEX, "/雨.*古堡/"), context))
        assertFalse(PromptChannels.matches(channel("r", PromptChannel.TRIGGER_REGEX, "/([unclosed/"), context))
    }

    @Test fun renderBucketsByPositionAndSortOrder() {
        val result = PromptChannels.render(
            listOf(
                channel("suffix-b", position = 1, sortOrder = 20),
                channel("prefix", position = 0, sortOrder = 10),
                channel("user", position = 2, sortOrder = 10),
                channel("suffix-a", position = 1, sortOrder = 10)
            ),
            context
        )

        assertEquals("content-prefix", result.systemPrefix)
        assertEquals("content-suffix-a\n\ncontent-suffix-b", result.systemSuffix)
        assertEquals("content-user", result.userPrefix)
        assertEquals(listOf("prefix", "suffix-a", "suffix-b", "user"), result.matched)
    }

    @Test fun renderSkipsUnmatchedChannelsAndReportsThem() {
        val result = PromptChannels.render(
            listOf(channel("hit", PromptChannel.TRIGGER_KEYWORD, "古堡"),
                channel("miss", PromptChannel.TRIGGER_KEYWORD, "沙漠")),
            context
        )

        assertEquals(listOf("hit"), result.matched)
        assertEquals(listOf("miss"), result.skipped)
    }

    @Test fun placeholdersAreReplacedIncludingMaterialLists() {
        val rendered = PromptChannels.renderContent(
            "已知：{{书名}}\n{{角色启用列表}}\n{{角色可用宏列表}}",
            context.copy(placeholders = mapOf("书名" to "雨夜"))
        )

        assertTrue(rendered.contains("已知：雨夜"))
        assertTrue(rendered.contains("爱丽丝"))
        assertTrue(rendered.contains("别名: Alice"))
        assertTrue(rendered.contains("-closeup-"))
    }

    @Test fun unknownPlaceholderIsKeptForDiagnostics() {
        assertEquals("{{不存在}}", PromptChannels.renderContent("{{不存在}}", context))
    }

    @Test fun emptyMaterialListsRenderExplicitPlaceholder() {
        val rendered = PromptChannels.renderContent("{{服装启用列表}}", PromptChannelContext())

        assertEquals("（暂无）", rendered)
    }
}
