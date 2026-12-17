package com.mozhi.reader.feature.reader

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.mozhi.reader.R
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.ChatApiClient
import com.mozhi.reader.ai.client.ChatDelta
import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatOptions
import com.mozhi.reader.ai.client.ResolvedChatClient
import com.mozhi.reader.ai.client.ToolSpec
import com.mozhi.reader.ai.lorebook.LoreScope
import com.mozhi.reader.ai.lorebook.LoreSource
import com.mozhi.reader.ai.lorebook.VisualLoreExtractor
import com.mozhi.reader.ai.lorebook.VisualLoreInput
import com.mozhi.reader.core.database.entity.ModelRole
import com.mozhi.reader.core.lorebook.LoreRepository
import io.mockk.coEvery
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ExtractLoreDialogTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val temporary = TemporaryFolder()

    private val context: Application = ApplicationProvider.getApplicationContext()

    private class FakeChatClient(responses: List<String>) : ChatApiClient {
        private val queue = ArrayDeque(responses)

        override fun chatStream(
            messages: List<ChatMessage>,
            tools: List<ToolSpec>,
            options: ChatOptions
        ): Flow<ChatDelta> = emptyFlow()

        override suspend fun chat(messages: List<ChatMessage>, options: ChatOptions): String =
            queue.removeFirstOrNull() ?: error("no scripted response")

        override suspend fun embed(texts: List<String>): List<FloatArray> = error("unused")
    }

    private fun extractor(vararg responses: String): VisualLoreExtractor {
        val client = FakeChatClient(responses.toList())
        val factory = mockk<AiClientFactory>()
        coEvery { factory.forRole(ModelRole.IMAGE_PROMPT) } returns ResolvedChatClient(
            client = client,
            options = ChatOptions.Default,
            provider = mockk(relaxed = true),
            modelName = "fake-model"
        )
        return VisualLoreExtractor(factory)
    }

    @Test fun `bridge consumes only armed action`() {
        val bridge = LoreExtractActionBridge()
        assertFalse(bridge.consume())
        bridge.arm()
        assertTrue(bridge.consume())
        assertFalse(bridge.consume())
        bridge.arm()
        bridge.disarm()
        assertFalse(bridge.consume())
    }

    @Test fun `key helpers normalize comma lists and entry mapping`() {
        assertEquals(listOf("林晚", "晚晚", "阿晚"), splitLoreKeyInput(" 林晚, 晚晚，阿晚\n；"))
        assertEquals(listOf("新标题", "晚晚"), normalizedLoreKeys(" 新标题 ", "晚晚, 新标题, "))

        val invalid = listOf(
            EditableLoreItem(title = "", keysText = "a", content = "正文"),
            EditableLoreItem(title = "标题", keysText = "b", content = "  ")
        )
        assertEquals(listOf(0, 1), invalidEditableLoreIndexes(invalid))
        assertNull(editableLoreToEntry(invalid[0], bookId = 7L, index = 0))
        assertNull(editableLoreToEntry(invalid[1], bookId = 7L, index = 1))

        val entry = editableLoreToEntry(
            EditableLoreItem(title = " 林晚 ", keysText = "晚晚，阿晚", content = " 黑色长发 ", isConstant = true),
            bookId = 7L,
            index = 2,
            id = "ai-fixed"
        )
        assertEquals("ai-fixed", entry!!.id)
        assertEquals("林晚", entry.title)
        assertEquals("黑色长发", entry.content)
        assertEquals(LoreScope.BOOK, entry.scope)
        assertEquals(7L, entry.bookId)
        assertEquals(LoreSource.AI_EXTRACT, entry.source)
        assertTrue(entry.isConstant)
        assertEquals(listOf("林晚", "晚晚", "阿晚"), entry.keys)
        assertEquals(102, entry.order)
    }

    @Test fun `dialog extracts edits and saves book scoped entries to repository`() {
        val directory = temporary.newFolder("lore-save")
        val repository = LoreRepository(directory)
        val extractor = extractor(
            """
            {"entries":[
              {"title":"林晚","keys":["林晚","晚晚"],"content":"黑色长发，月白色长裙","isConstant":true},
              {"title":"旧书店","keys":["旧书店","老店"],"content":"木质书架，午后斜阳","isConstant":false}
            ]}
            """.trimIndent()
        )
        var dismissed = false
        compose.setContent {
            MaterialTheme {
                Surface {
                    ExtractLoreDialog(
                        input = VisualLoreInput(selection = "她推门走进旧书店。", window = "林晚站在街角。"),
                        bookId = 42L,
                        extractor = extractor,
                        repository = repository,
                        onDismiss = { dismissed = true }
                    )
                }
            }
        }

        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("extract-lore-title-0").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("extract-lore-title-0").assertTextContains("林晚")

        compose.onNodeWithTag("extract-lore-title-0").performScrollTo().performTextReplacement(" 林晚（夜行） ")
        compose.onNodeWithTag("extract-lore-keys-0").performScrollTo().performTextReplacement("晚晚，阿晚")
        compose.onNodeWithTag("extract-lore-content-0").performScrollTo()
            .performTextReplacement(" 黑色长发，月白长裙，腰间铜钥 ")
        compose.onNodeWithTag("extract-lore-constant-1").performScrollTo().performClick()
        compose.onNodeWithTag("extract-lore-save").assertIsEnabled().performClick()

        val savedText = context.getString(R.string.extract_lore_saved_feedback, 2)
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(savedText).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(savedText).assertExists()

        val entries = repository.list().entries
        assertEquals(2, entries.size)
        val first = entries.single { it.title == "林晚（夜行）" }
        assertEquals(LoreScope.BOOK, first.scope)
        assertEquals(42L, first.bookId)
        assertEquals(LoreSource.AI_EXTRACT, first.source)
        assertTrue(first.enabled)
        assertTrue(first.isConstant)
        assertEquals(listOf("林晚（夜行）", "晚晚", "阿晚"), first.keys)
        assertEquals("黑色长发，月白长裙，腰间铜钥", first.content)
        assertEquals(100, first.order)
        val second = entries.single { it.title == "旧书店" }
        assertEquals(LoreScope.BOOK, second.scope)
        assertEquals(42L, second.bookId)
        assertEquals(LoreSource.AI_EXTRACT, second.source)
        assertTrue(second.isConstant)
        assertEquals(listOf("旧书店", "老店"), second.keys)
        assertEquals("木质书架，午后斜阳", second.content)
        assertEquals(101, second.order)
        assertEquals(2, LoreRepository(directory).list().entries.size)

        assertFalse(dismissed)
        compose.onNodeWithTag("extract-lore-done").performClick()
        assertTrue(dismissed)
    }

    @Test fun `dialog blocks saving until title and content are both filled`() {
        val repository = LoreRepository(temporary.newFolder("lore-validate"))
        val extractor = extractor(
            """{"entries":[{"title":"林晚","keys":["林晚"],"content":"黑色长发","isConstant":false}]}"""
        )
        compose.setContent {
            MaterialTheme {
                Surface {
                    ExtractLoreDialog(
                        input = VisualLoreInput("她站在街角。"),
                        bookId = 9L,
                        extractor = extractor,
                        repository = repository,
                        onDismiss = {}
                    )
                }
            }
        }

        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("extract-lore-title-0").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("extract-lore-title-0").performScrollTo().performTextReplacement(" ")
        compose.onNodeWithTag("extract-lore-save").assertIsNotEnabled()
        compose.onNodeWithTag("extract-lore-invalid-0").assertExists()
        compose.onNodeWithText(context.getString(R.string.extract_lore_validation_required)).assertExists()
        assertTrue(repository.list().entries.isEmpty())

        compose.onNodeWithTag("extract-lore-title-0").performScrollTo().performTextReplacement("新名字")
        compose.onNodeWithTag("extract-lore-content-0").performScrollTo().performTextReplacement(" ")
        compose.onNodeWithTag("extract-lore-save").assertIsNotEnabled()

        compose.onNodeWithTag("extract-lore-content-0").performScrollTo().performTextReplacement("新正文")
        compose.onNodeWithTag("extract-lore-save").assertIsEnabled()
    }

    @Test fun `dialog shows failure and retries with fenced json response`() {
        val repository = LoreRepository(temporary.newFolder("lore-retry"))
        val extractor = extractor(
            "not valid json",
            """
            ```json
            {"entries":[{"title":"银发少女","keys":["银发少女","少女"],"content":"银白长发，蓝色披风","isConstant":false}]}
            ```
            """.trimIndent()
        )
        compose.setContent {
            MaterialTheme {
                Surface {
                    ExtractLoreDialog(
                        input = VisualLoreInput("银发少女站在雪地里。"),
                        bookId = 11L,
                        extractor = extractor,
                        repository = repository,
                        onDismiss = {}
                    )
                }
            }
        }

        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("extract-lore-error").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("extract-lore-error").assertTextContains("JSON", substring = true)
        assertTrue(repository.list().entries.isEmpty())

        compose.onNodeWithTag("extract-lore-retry").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("extract-lore-title-0").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("extract-lore-title-0").assertTextContains("银发少女")
        compose.onNodeWithTag("extract-lore-save").assertIsEnabled().performClick()

        val savedText = context.getString(R.string.extract_lore_saved_feedback, 1)
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(savedText).fetchSemanticsNodes().isNotEmpty()
        }
        val entry = repository.list().entries.single()
        assertEquals("银发少女", entry.title)
        assertEquals("银白长发，蓝色披风", entry.content)
        assertEquals(listOf("银发少女", "少女"), entry.keys)
        assertEquals(LoreScope.BOOK, entry.scope)
        assertEquals(11L, entry.bookId)
        assertEquals(LoreSource.AI_EXTRACT, entry.source)
        assertTrue(File(temporary.root, "lore-retry/lore-v1.json").isFile)
    }
}