package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.core.datastore.ChineseConversionMode
import com.mozhi.reader.core.library.ReaderTextAnchorCodec
import com.mozhi.reader.core.library.ReaderTextAnchors
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterScenePickerTest {
    private fun chapter(body: String, end: Int = body.length) = HostChapterContext(
        chapterTitle = "第一章",
        body = body,
        readableEnd = end,
        characters = emptyList(),
        outfits = emptyList(),
        schemes = emptyList(),
        notices = emptyList()
    )

    @Test fun onlyReadableTextIsSentAndRepeatedPassagesKeepOriginalOrderAndAnchors() = runBlocking {
        val read = "　树下🪁。  \r\n\r\n雨停。\n 树下🪁。"
        val body = read + "未读情节"
        var calls = 0
        val picked = pickChapterScenes(2, 2, { chapter(body, read.length) }) { messages ->
            calls++
            assertFalse(messages.any { it.content.contains("未读情节") })
            assertEquals("[1] 树下🪁。\n[2] 雨停。\n[3] 树下🪁。", messages.last().content)
            "```json\n{\"paragraphs\":[3,1]}\n```"
        }
        assertEquals(1, calls)
        assertEquals(listOf(1, body.lastIndexOf("树下")), picked.map { it.startOffset })
        assertEquals(2, picked.distinctBy { it.id }.size)
        picked.forEach { passage ->
            assertEquals(2, passage.chapterIndex)
            assertEquals("树下🪁。", passage.text)
            assertEquals(passage.text, body.substring(passage.startOffset, passage.endOffset))
            assertEquals(ReaderTextAnchors.create(body, passage.startOffset, passage.endOffset,
                ChineseConversionMode.OFF), ReaderTextAnchorCodec.decode(passage.stableAnchor))
        }
    }

    @Test fun longParagraphDoesNotSplitASurrogateOrLoseItsTail() = runBlocking {
        val text = "雨".repeat(599) + "🪁放飞。"
        val picked = pickChapterScenes(0, 2, { chapter(text) }) { "[1,2]" }
        assertEquals(text, picked.joinToString("") { it.text })
        assertEquals("🪁放飞。", picked.last().text)
    }

    @Test fun longChapterIsFullyPresentedAcrossOverlappingWindowsAndEmptyPicksAreAllowed() = runBlocking {
        val paragraphs = (1..24).map { index -> "段落标记$index" + "正文".repeat(260) }
        val body = paragraphs.joinToString("\n\n")
        val received = mutableListOf<String>()
        val picked = pickChapterScenes(0, 3, { chapter(body) }) { messages ->
            received += messages.last().content
            "[]"
        }
        assertTrue(received.size > 1)
        paragraphs.forEach { paragraph -> assertTrue(received.any { it.contains(paragraph) }) }
        assertTrue(picked.isEmpty())
    }

    @Test fun globalLimitSamplesBeginningMiddleAndEndInsteadOfFavoringEarlyWindows() = runBlocking {
        val paragraphs = (1..121).map { index -> "场景标记${index.toString().padStart(3, '0')}" + "甲".repeat(390) }
        val body = paragraphs.joinToString("\n")
        val received = mutableListOf<String>()
        val picked = pickChapterScenes(0, 3, { chapter(body) }) { messages ->
            received += messages.last().content
            "[1]"
        }

        assertTrue(received.size >= 10)
        assertEquals(3, picked.size)
        assertEquals(listOf("场景标记021", "场景标记061", "场景标记101"),
            picked.map { Regex("场景标记\\d{3}").find(it.text)?.value })
    }

    @Test fun overlappingWindowsDeduplicateStableFragmentIdsInOrderAndCoverTheWholeChapter() = runBlocking {
        val paragraphs = (1..5).map { index -> "第${index}段" + "内容".repeat(500) }
        val body = paragraphs.joinToString("\n\n")
        var calls = 0
        val picked = pickChapterScenes(0, 10, { chapter(body) }) { messages ->
            val fragments = Regex("(?m)^\\[(\\d+)] ").findAll(messages.last().content).toList()
            calls++
            assertEquals(fragments.size, fragments.map { it.groupValues[1].toInt() }.distinct().size)
            "[${fragments.joinToString(",") { it.groupValues[1] }}]"
        }
        assertTrue(calls > 1)
        assertEquals(10, picked.size)
        assertEquals(paragraphs.joinToString(""), picked.joinToString("") { it.text })
        assertEquals(picked.map { it.startOffset }.sorted(), picked.map { it.startOffset })
        assertEquals(picked.size, picked.distinctBy { it.id }.size)
        assertEquals(picked.size, picked.distinctBy { it.stableAnchor }.size)
        picked.forEach { passage ->
            assertEquals(passage.text, body.substring(passage.startOffset, passage.endOffset))
        }
    }

    @Test fun customDensityCanSelectUpToTwentyScenes() = runBlocking {
        val paragraphs = (1..20).map { "场景$it。" }
        val body = paragraphs.joinToString("\n")
        val picked = pickChapterScenes(0, 20, { chapter(body) }) { "[${(1..20).joinToString(",")}]" }

        assertEquals(20, picked.size)
        assertEquals(paragraphs, picked.map { it.text })
    }

    @Test fun lateWindowKeepsGlobalUtf16OffsetAfterSupplementaryCharacters() = runBlocking {
        val paragraphs = (1..20).map { index -> "段$index" + "甲".repeat(400) }
        val target = "🪁尾部画面。"
        val body = paragraphs.joinToString("\n") + "\n" + target
        var calls = 0
        val picked = pickChapterScenes(0, 1, { chapter(body) }) { messages ->
            calls++
            val fragmentCount = Regex("(?m)^\\[(\\d+)] ").findAll(messages.last().content).count()
            if (messages.last().content.contains(target)) "[$fragmentCount]" else "[]"
        }
        assertTrue(calls > 1)
        assertEquals(1, picked.size)
        assertEquals(body.indexOf(target), picked.single().startOffset)
        assertEquals(target, picked.single().text)
    }

    @Test fun invalidModelOutputNeverBecomesAnArbitrarySelection() = runBlocking {
        val replies = listOf("[1,1]", "[0]", "[4]", "[1,2,3]", "[1.4]", "{}", "bad json")
        var calls = 0
        for (reply in replies) {
            val result = runCatching {
                pickChapterScenes(0, 2, { chapter("雪。\n雨。\n风。") }) { calls++; reply }
            }
            assertTrue(reply, result.exceptionOrNull() is IllegalArgumentException)
        }
        assertEquals(replies.size, calls)
    }

    @Test fun selectionFailsWhenBodyChangesOrReadBoundaryShrinks() = runBlocking {
        val original = chapter("雪。\n雨。")
        for (changed in listOf(chapter("雪。\n风。"), original.copy(readableEnd = 2))) {
            var current = original
            val result = runCatching {
                pickChapterScenes(0, 1, { current }) { current = changed; "[1]" }
            }
            assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("发生变化"))
        }
    }

    @Test fun geminiStyleFencedJsonWithSpacesAndProseIsAccepted() = runBlocking {
        val paragraphs = (1..80).map { "段落$it。" }
        assertEquals(listOf(7, 60), parseSceneSelection("```json\n{\"paragraphs\": [7, 60]}\n```", 2, paragraphs.size))
        assertEquals(listOf(3), parseSceneSelection("好的，我选了这一段。\n```json\n{\"paragraphs\":[3]}\n```\n希望满意。", 2, paragraphs.size))
        assertEquals(listOf(2, 4), parseSceneSelection("结果如下 [2, 4] 供参考", 2, paragraphs.size))
        // prose text around a fence must not widen the readable scope: only the selected passage is returned
        val body = paragraphs.joinToString("\n")
        val picked = pickChapterScenes(0, 2, { chapter(body) }) { "```json\n{\"paragraphs\": [7, 60]}\n```" }
        assertEquals(listOf("段落7。", "段落60。"), picked.map { it.text })
        picked.forEach { passage ->
            assertEquals(passage.text, body.substring(passage.startOffset, passage.endOffset))
            assertTrue(passage.endOffset <= body.length)
        }
    }

    @Test fun parseDiagnosticsAreSpecificAndNeverEchoRawOutput() {
        fun diagnostic(raw: String, limit: Int = 2, fragments: Int = 3) =
            runCatching { parseSceneSelection(raw, limit, fragments) }
                .exceptionOrNull()?.let { (it as? SceneResponseException)?.diagnostic }
        assertEquals(SceneResponseDiagnostic.EMPTY_RESPONSE, diagnostic("   "))
        assertEquals(SceneResponseDiagnostic.NO_JSON_CANDIDATE, diagnostic("没有可用的段落编号"))
        assertEquals(SceneResponseDiagnostic.INVALID_JSON, diagnostic("{paragraphs:1}"))
        assertEquals(SceneResponseDiagnostic.UNSUPPORTED_SCHEMA, diagnostic("{\"shots\":[1]}"))
        assertEquals(SceneResponseDiagnostic.UNSUPPORTED_SCHEMA, diagnostic("{\"paragraphs\":[\"a\"]}"))
        assertEquals(SceneResponseDiagnostic.UNSUPPORTED_SCHEMA, diagnostic("{\"paragraphs\":[1],\"extra\":2}"))
        assertEquals(SceneResponseDiagnostic.AMBIGUOUS_JSON, diagnostic("{\"paragraphs\":[1]} 或 {\"paragraphs\":[2]}"))
        assertEquals(SceneResponseDiagnostic.INVALID_SELECTION, diagnostic("{\"paragraphs\":[9]}"))
        assertEquals(SceneResponseDiagnostic.INVALID_SELECTION, diagnostic("{\"paragraphs\":[1,1]}"))
        assertEquals(SceneResponseDiagnostic.INVALID_SELECTION, diagnostic("{\"paragraphs\":[1,2,3]}"))

        val secret = "这是不能泄露的正文与模型原文"
        val error = runCatching { parseSceneSelection("{\"note\":\"$secret\"}", 2, 3) }.exceptionOrNull()
        assertTrue(error is SceneResponseException)
        assertFalse(error!!.message.orEmpty().contains(secret))
        assertTrue(error.message.orEmpty().contains("UNSUPPORTED_SCHEMA"))
    }

    @Test fun nonJsonProxyStatusGivesFriendlyDiagnosticWithBoundedSummary() {
        val raw = "✅ 请求已进入后台并发处理（并发路数：1），请稍后重新发送本条消息获取结果。"
        val error = runCatching { parseSceneSelection(raw, 2, 3) }.exceptionOrNull()
        assertTrue(error is SceneResponseException)
        assertEquals(SceneResponseDiagnostic.NO_JSON_CANDIDATE, (error as SceneResponseException).diagnostic)
        val message = error.message.orEmpty()
        assertTrue(message.contains("非 JSON 状态消息"))
        assertTrue(message.contains("同步直出结果的模型通道"))
        assertTrue(message.contains("原始返回摘要：✅ 请求已进入后台并发处理"))
        assertFalse(message.contains("Unexpected JSON"))
        assertFalse(message.contains("NO_JSON_CANDIDATE"))
    }

    @Test fun htmlAndOversizedNonJsonRepliesUseBoundedDiagnosticSummary() {
        val html = "<html><body>502 Bad Gateway</body></html>"
        val htmlError = runCatching { parseSceneSelection(html, 2, 3) }.exceptionOrNull()
        assertTrue(htmlError is SceneResponseException)
        assertEquals(SceneResponseDiagnostic.NO_JSON_CANDIDATE, (htmlError as SceneResponseException).diagnostic)
        assertTrue(htmlError.message.orEmpty().contains("HTML 错误页"))

        val longRaw = "排队处理中".repeat(40)
        val longError = runCatching { parseSceneSelection(longRaw, 2, 3) }.exceptionOrNull()
        assertTrue(longError is SceneResponseException)
        val summary = longError!!.message.orEmpty().substringAfter("原始返回摘要：", "")
        assertTrue(summary.isNotEmpty())
        assertTrue(summary.length <= 80)
    }

    @Test fun noModelCallOnEmptyReadScopeOrInvalidLimit() = runBlocking {
        var calls = 0
        for ((limit, end) in listOf(0 to 3, 21 to 3, 1 to 0, 1 to 1)) {
            val result = runCatching {
                pickChapterScenes(0, limit, { chapter(" 雨。", end) }) { calls++; "[1]" }
            }
            assertTrue(result.isFailure)
        }
        assertEquals(0, calls)
    }

    @Test fun sceneBeatPromptAndAdjacentSameSceneCandidatesCoalesceIntoOnePassage() = runBlocking {
        val paragraphs = listOf(
            "雨点敲打着窗棂，林晚推开酒馆的木门。",
            "她抖落肩头的雨珠，目光扫过昏暗的大厅。",
            "柜台后的老板抬起头，把一盏热茶推到她面前。",
            "远处钟楼敲响午夜，林晚握紧了袖中的短刃。"
        )
        val body = paragraphs.joinToString("\n\n")
        var systemPrompt = ""
        val picked = pickChapterScenes(0, 3, { chapter(body) }) { messages ->
            systemPrompt = messages.first().content
            "[1,2,3]"
        }

        assertTrue(systemPrompt.contains("视觉幕"))
        assertTrue(systemPrompt.contains("Scene Beat"))
        assertTrue(systemPrompt.contains("相邻"))
        assertEquals(1, picked.size)
        val passage = picked.single()
        assertEquals(body.indexOf(paragraphs.first()), passage.startOffset)
        assertEquals(body.indexOf(paragraphs[2]) + paragraphs[2].length, passage.endOffset)
        assertEquals(paragraphs.take(3).joinToString("\n\n"), passage.text)
        assertEquals(passage.text, body.substring(passage.startOffset, passage.endOffset))
        assertEquals(ReaderTextAnchors.create(body, passage.startOffset, passage.endOffset,
            ChineseConversionMode.OFF), ReaderTextAnchorCodec.decode(passage.stableAnchor))
    }

    @Test fun adjacentCandidatesAcrossSceneJumpOrSeparatorStayIndependent() = runBlocking {
        val jumpBody = "她合上书页，吹灭烛火。\n\n第二天清晨，马车停在庄园门前。"
        val jumped = pickChapterScenes(0, 2, { chapter(jumpBody) }) { "[1,2]" }
        assertEquals(listOf("她合上书页，吹灭烛火。", "第二天清晨，马车停在庄园门前。"),
            jumped.map { it.text })
        assertTrue(jumped.first().endOffset < jumped.last().startOffset)

        val separatorBody = "雨夜追逐。\n\n***\n\n清晨告别。"
        val separated = pickChapterScenes(0, 3, { chapter(separatorBody) }) { "[1,2,3]" }
        assertEquals(listOf("雨夜追逐。", "***", "清晨告别。"), separated.map { it.text })
    }

    @Test fun adjacentCandidatesOverMaxBeatCharsAndNonAdjacentCandidatesStayIndependent() = runBlocking {
        val first = "雨".repeat(500) + "。"
        val second = "风".repeat(500) + "。"
        val longBody = "$first\n\n$second"
        val longPicked = pickChapterScenes(0, 2, { chapter(longBody) }) { "[1,2]" }
        assertEquals(listOf(first, second), longPicked.map { it.text })

        val paragraphs = (1..4).map { "第${it}幕的雨声渐起，她望向窗外。" }
        val body = paragraphs.joinToString("\n\n")
        val discrete = pickChapterScenes(0, 2, { chapter(body) }) { "[1,3]" }
        assertEquals(listOf(paragraphs[0], paragraphs[2]), discrete.map { it.text })
        discrete.forEach { passage ->
            assertEquals(passage.text, body.substring(passage.startOffset, passage.endOffset))
        }
    }
}
