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
        "第一章", body, end, emptyList(), emptyList(), emptyList(), null, "", emptyList()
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

    @Test fun invalidModelOutputNeverBecomesAnArbitrarySelection() = runBlocking {
        val replies = listOf("[]", "[1,1]", "[0]", "[4]", "[1,2,3]", "[1.4]", "{}", "bad json")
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

    @Test fun noModelCallOnEmptyReadScopeOrInvalidLimit() = runBlocking {
        var calls = 0
        for ((limit, end) in listOf(0 to 3, 11 to 3, 1 to 0, 1 to 1)) {
            val result = runCatching {
                pickChapterScenes(0, limit, { chapter(" 雨。", end) }) { calls++; "[1]" }
            }
            assertTrue(result.isFailure)
        }
        assertEquals(0, calls)
    }
}
