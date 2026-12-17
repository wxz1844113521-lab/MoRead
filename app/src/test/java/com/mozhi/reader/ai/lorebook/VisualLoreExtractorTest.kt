package com.mozhi.reader.ai.lorebook

import com.mozhi.reader.ai.client.AiClientException
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.ChatApiClient
import com.mozhi.reader.ai.client.ChatDelta
import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatOptions
import com.mozhi.reader.ai.client.ResolvedChatClient
import com.mozhi.reader.ai.client.ToolSpec
import com.mozhi.reader.core.database.entity.ModelRole
import com.mozhi.reader.feature.reader.buildVisualLoreChapterInput
import com.mozhi.reader.feature.reader.buildVisualLoreSelectionInput
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VisualLoreExtractorTest {

    private class FakeChatClient(responses: List<String>) : ChatApiClient {
        private val queue = ArrayDeque(responses)
        val requests = mutableListOf<List<ChatMessage>>()

        override fun chatStream(
            messages: List<ChatMessage>,
            tools: List<ToolSpec>,
            options: ChatOptions
        ): Flow<ChatDelta> = emptyFlow()

        override suspend fun chat(messages: List<ChatMessage>, options: ChatOptions): String {
            requests += messages
            return queue.removeFirstOrNull() ?: error("no scripted response")
        }

        override suspend fun embed(texts: List<String>): List<FloatArray> = error("unused")
    }

    private fun fixture(vararg responses: String): Pair<VisualLoreExtractor, FakeChatClient> {
        val client = FakeChatClient(responses.toList())
        val factory = mockk<AiClientFactory>()
        coEvery { factory.forRole(ModelRole.IMAGE_PROMPT) } returns ResolvedChatClient(
            client = client,
            options = ChatOptions.Default,
            provider = mockk(relaxed = true),
            modelName = "fake-model"
        )
        return VisualLoreExtractor(factory) to client
    }

    @Test fun `extracts structured visual entries from plain json`() = runTest {
        val (extractor, client) = fixture(
            """
            {"entries":[
              {"title":"林晚","keys":["林晚","晚晚",""],"content":"  黑色长发，常穿月白色长裙  ","isConstant":true},
              {"name":"旧书店","aliases":["书店","老店"],"content":"木质书架，午后斜阳","isConstant":false}
            ]}
            """.trimIndent()
        )

        val items = extractor.extract(VisualLoreInput(selection = "她推门走进旧书店。", window = "林晚站在街角。"))

        assertEquals(2, items.size)
        val first = items[0]
        assertEquals("林晚", first.title)
        assertEquals(listOf("林晚", "晚晚"), first.keys)
        assertEquals("黑色长发，常穿月白色长裙", first.content)
        assertTrue(first.isConstant)
        val second = items[1]
        assertEquals("旧书店", second.title)
        assertEquals(listOf("旧书店", "书店", "老店"), second.keys)
        assertEquals("木质书架，午后斜阳", second.content)
        assertFalse(second.isConstant)

        assertEquals(1, client.requests.size)
        val messages = client.requests.single()
        assertEquals(2, messages.size)
        assertTrue(messages[0].content.contains("JSON"))
        assertTrue(messages[1].content.contains("林晚站在街角。"))
        assertTrue(messages[1].content.contains("她推门走进旧书店。"))
    }

    @Test fun `strips markdown code fences and surrounding prose`() = runTest {
        val (extractor, _) = fixture(
            """
            好的，以下是提取结果：
            ```json
            {
              "entries": [
                {"title": "银发少女", "keys": ["银发少女", "少女"], "content": "银白长发，蓝色披风", "isConstant": false}
              ]
            }
            ```
            希望对你有帮助。
            """.trimIndent()
        )

        val items = extractor.extract(VisualLoreInput("正文"))

        assertEquals(1, items.size)
        assertEquals("银发少女", items.single().title)
        assertEquals(listOf("银发少女", "少女"), items.single().keys)
        assertEquals("银白长发，蓝色披风", items.single().content)
    }

    @Test fun `handles multiple entries root array and cleans blank fields`() {
        val raw = """
            [
              {"title": "", "keys": ["", "  "], "content": "   "},
              {"title": " 铜制钥匙 ", "keys": ["钥匙", " 铜制钥匙 ", ""], "content": " 泛绿的铜钥匙，挂在腰间 "},
              {"title": "铜制钥匙", "keys": ["铜制钥匙"], "content": "泛绿的铜钥匙，挂在腰间"},
              {"name": "旧码头", "keys": "码头，港口", "content": "潮湿的木板码头，夜雾弥漫", "isConstant": "true"}
            ]
        """.trimIndent()

        val items = VisualLoreExtractor.parseResponse(raw)

        assertEquals(2, items.size)
        assertEquals("铜制钥匙", items[0].title)
        assertEquals(listOf("铜制钥匙", "钥匙"), items[0].keys)
        assertEquals("泛绿的铜钥匙，挂在腰间", items[0].content)
        assertFalse(items[0].isConstant)
        assertEquals("旧码头", items[1].title)
        assertEquals(listOf("旧码头", "码头", "港口"), items[1].keys)
        assertTrue(items[1].isConstant)
    }

    @Test fun `handles single object and entry without title using first key`() {
        val single = VisualLoreExtractor.parseResponse(
            """{"title":"雾港","keys":["雾港"],"content":"终年被灰雾笼罩的港口","isConstant":true}"""
        )
        assertEquals(1, single.size)
        assertEquals("雾港", single.single().title)

        val aliased = VisualLoreExtractor.parseResponse(
            """{"name":"","aliases":["阿澈"],"content":"短黑发，左耳戴银环"}"""
        )
        assertEquals(1, aliased.size)
        assertEquals("阿澈", aliased.single().title)
        assertEquals(listOf("阿澈"), aliased.single().keys)
    }

    @Test fun `invalid json throws a readable chinese error without crashing`() = runTest {
        val (extractor, _) = fixture("抱歉，我无法输出 JSON。")
        val error = try {
            extractor.extract(VisualLoreInput("正文"))
            null
        } catch (failure: VisualLoreExtractionException) {
            failure
        }
        assertNotNull(error)
        assertTrue(error!!.message.orEmpty().contains("JSON"))

        val direct = try {
            VisualLoreExtractor.parseResponse("{broken json")
            null
        } catch (failure: VisualLoreExtractionException) {
            failure
        }
        assertNotNull(direct)
        assertTrue(direct!!.message.orEmpty().contains("不是有效 JSON"))
    }

    @Test fun `empty or entry-less json reports readable errors`() = runTest {
        val (blankExtractor, _) = fixture("   ")
        val blankError = try {
            blankExtractor.extract(VisualLoreInput("正文"))
            null
        } catch (failure: VisualLoreExtractionException) {
            failure
        }
        assertNotNull(blankError)
        assertTrue(blankError!!.message.orEmpty().contains("为空"))

        val (noEntryExtractor, _) = fixture("""{"foo":"bar"}""")
        val noEntryError = try {
            noEntryExtractor.extract(VisualLoreInput("正文"))
            null
        } catch (failure: VisualLoreExtractionException) {
            failure
        }
        assertNotNull(noEntryError)
        assertTrue(noEntryError!!.message.orEmpty().contains("设定条目"))

        val emptyInputError = try {
            blankExtractor.extract(VisualLoreInput("  "))
            null
        } catch (failure: VisualLoreExtractionException) {
            failure
        }
        assertNotNull(emptyInputError)
        assertTrue(emptyInputError!!.message.orEmpty().contains("没有可提取的正文"))
    }

    @Test fun `wraps ai client failures into readable message and uses image prompt role`() = runTest {
        val factory = mockk<AiClientFactory>()
        coEvery { factory.forRole(ModelRole.IMAGE_PROMPT) } throws AiClientException.MissingKey("测试渠道")
        val extractor = VisualLoreExtractor(factory)

        val error = try {
            extractor.extract(VisualLoreInput("正文"))
            null
        } catch (failure: VisualLoreExtractionException) {
            failure
        }
        assertNotNull(error)
        assertTrue(error!!.message.orEmpty().contains("测试渠道"))
        coVerify(exactly = 1) { factory.forRole(ModelRole.IMAGE_PROMPT) }
    }

    @Test fun `selection input builder uses window before and merges image placeholder`() {
        val body = "第一段：林晚站在街角，黑色长发被风吹起。\n第二段：她推门走进旧书店。\n第三段：店里很安静。"
        val start = body.indexOf("她推门")
        val end = start + "她推门".length - 1
        val input = buildVisualLoreSelectionInput(body, start..end)

        assertEquals("她推门", input.selection)
        assertEquals(LoreMatcher.windowBefore(body, start), input.window)
        assertTrue(input.window.contains("林晚站在街角"))

        val fallback = buildVisualLoreSelectionInput(null, 0..0, selected = " fallback ")
        assertEquals("fallback", fallback.selection)
        assertEquals("", fallback.window)

        val placeholder = buildVisualLoreSelectionInput("前文\uFFFC后文", 2..2)
        assertEquals("［图片］", placeholder.selection)
        assertTrue(placeholder.window.contains("前文"))
    }

    @Test fun `chapter input builder prefers chapter body and falls back to page text`() {
        val fromChapter = buildVisualLoreChapterInput(" 第一章正文\uFFFC继续 ", fallbackPage = "当前页")
        assertEquals("第一章正文 继续", fromChapter.selection)
        assertEquals("", fromChapter.window)

        val fromPage = buildVisualLoreChapterInput(null, fallbackPage = " 当前页文本 ")
        assertEquals("当前页文本", fromPage.selection)
    }
}