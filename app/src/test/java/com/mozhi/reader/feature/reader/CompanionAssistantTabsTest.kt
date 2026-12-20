package com.mozhi.reader.feature.reader

import android.app.Application
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.mozhi.reader.core.database.entity.ConversationEntity
import com.mozhi.reader.core.database.entity.MessageEntity
import com.mozhi.reader.core.database.entity.PersonaChatAppearance
import com.mozhi.reader.core.database.entity.PersonaEntity
import com.mozhi.reader.core.datastore.CompanionGenUiSettings
import com.mozhi.reader.ui.theme.AppearanceSettings
import com.mozhi.reader.ui.theme.MoReadTheme
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 阅读助手顶部的「伴读 | 生图」分段切换。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN")
class CompanionAssistantTabsTest {
    @get:Rule val compose = createComposeRule()

    private val palette = ReaderPalette(
        background = Color.White, onBackground = Color.Black, muted = Color.Gray,
        glass = Color.White, glassStrong = Color.White, glassBorder = Color.LightGray,
        accent = Color.Blue, accentContainer = Color.LightGray, onAccent = Color.White,
        scrim = Color.Black, isDark = false
    )

    @Test fun tabParameterNormalizesForDeepLinks() {
        assertEquals(COMPANION_ASSISTANT_TAB_ILLUSTRATION, companionAssistantTab("illustration"))
        assertEquals(COMPANION_ASSISTANT_TAB_ILLUSTRATION, companionAssistantTab("IMAGE"))
        assertEquals(COMPANION_ASSISTANT_TAB_ILLUSTRATION, companionAssistantTab("create"))
        assertEquals(COMPANION_ASSISTANT_TAB_ILLUSTRATION, companionAssistantTab("gallery"))
        assertEquals(COMPANION_ASSISTANT_TAB_ILLUSTRATION, companionAssistantTab("worldbook"))
        assertEquals(COMPANION_ASSISTANT_TAB_COMPANION, companionAssistantTab("companion"))
        assertEquals(COMPANION_ASSISTANT_TAB_COMPANION, companionAssistantTab(null))
        assertEquals(COMPANION_ASSISTANT_TAB_COMPANION, companionAssistantTab("unknown"))
    }

    @Test fun tabsShowCompanionAndIllustrationAndSwitchOnTap() {
        var active by mutableStateOf(COMPANION_ASSISTANT_TAB_COMPANION)
        compose.setContent {
            MoReadTheme(AppearanceSettings()) {
                CompanionAssistantTabs(
                    selected = active,
                    onSelect = { active = it },
                    palette = palette
                )
            }
        }
        compose.onNodeWithTag("companion-assistant-tabs").assertIsDisplayed()
        compose.onNodeWithText("伴读").assertIsDisplayed()
        compose.onNodeWithText("生图").assertIsDisplayed()
        compose.onNodeWithTag("companion-assistant-tab-companion").assertIsDisplayed()
        compose.onNodeWithTag("companion-assistant-tab-illustration").assertIsDisplayed()

        compose.onNodeWithTag("companion-assistant-tab-illustration").performClick()
        compose.waitForIdle()
        assertEquals(COMPANION_ASSISTANT_TAB_ILLUSTRATION, active)

        compose.onNodeWithTag("companion-assistant-tab-companion").performClick()
        compose.waitForIdle()
        assertEquals(COMPANION_ASSISTANT_TAB_COMPANION, active)
    }

    @Test fun assistantTopBarHostsSegmentedTabsBelowHeader() {
        var active by mutableStateOf(COMPANION_ASSISTANT_TAB_COMPANION)
        compose.setContent {
            MoReadTheme(AppearanceSettings()) {
                CompanionAssistantTopBar(
                    embedded = false, persona = null, personas = emptyList(), bookTitle = "山河故人",
                    personaMenuExpanded = false, isStreaming = false, palette = palette,
                    activeTab = active, onSelectTab = { active = it }, onBack = {},
                    onOpenPersonaMenu = {}, onDismissPersonaMenu = {}, onSelectPersona = {},
                    onNewConversation = {}, onShowConversations = {}
                )
            }
        }
        compose.onNodeWithTag("companion-assistant-tab-illustration").assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertEquals(COMPANION_ASSISTANT_TAB_ILLUSTRATION, active)
    }
}

/** 重入路由/外部生图请求驱动阅读助手分栏切换：initialTab 更新与 incomingIllustration 到达都要落到生图栏。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w411dp-h891dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CompanionChatPaneTabSyncTest {
    @get:Rule val compose = createComposeRule()

    private val messageText = "这封旧信对林舟意味着什么？"

    private fun setPane(initialTab: () -> String, incoming: () -> ReaderIllustrationRequest?) {
        val persona = PersonaEntity(id = 3, name = "知秋", personality = "慢慢读，也慢慢聊。", isRoleplay = false, createdAt = 1)
        val conversation = ConversationEntity(id = 7, bookId = 1, personaId = 3, title = "雨夜里的灯塔", type = "COMPANION", createdAt = 1)
        val messages = listOf(
            MessageEntity(id = 1, conversationId = 7, role = "user", content = messageText, createdAt = 1),
            MessageEntity(
                id = 2, conversationId = 7, role = "assistant",
                content = "信像是一个迟到的回应，把他与过去重新连在一起。", createdAt = 2
            )
        )
        val readerState = MutableStateFlow(
            CompanionChatUiState(
                personas = listOf(persona), activePersona = persona, conversationId = 7,
                conversations = listOf(conversation), messages = messages, isLoadingMessages = false,
                appearance = PersonaChatAppearance()
            )
        )
        val reader = mockk<ReaderCompanionViewModel>(relaxed = true)
        every { reader.genUiSettings } returns MutableStateFlow(CompanionGenUiSettings())
        every { reader.uiState } returns readerState
        every { reader.chatContext } returns MutableStateFlow(CompanionChatContext("雨夜里的灯塔"))
        every { reader.events } returns emptyFlow()
        val media = mockk<ReaderSelectionMediaViewModel>(relaxed = true)

        compose.setContent {
            MoReadTheme(AppearanceSettings()) {
                CompanionChatPane(
                    bookId = 1,
                    onClose = {},
                    companionViewModel = reader,
                    mediaViewModel = media,
                    initialTab = initialTab(),
                    chapterIndex = 2,
                    incomingIllustration = incoming(),
                    embedded = true,
                    illustrationContent = { Text("illustration-stub") }
                )
            }
        }
    }

    @Test fun initialTabUpdateSwitchesActiveTabToIllustration() {
        var initialTab by mutableStateOf(COMPANION_ASSISTANT_TAB_COMPANION)
        var incoming by mutableStateOf<ReaderIllustrationRequest?>(null)
        setPane(initialTab = { initialTab }, incoming = { incoming })

        compose.onNodeWithText(messageText).assertIsDisplayed()
        compose.runOnIdle { initialTab = COMPANION_ASSISTANT_TAB_ILLUSTRATION }
        compose.waitForIdle()

        compose.onNodeWithText("illustration-stub").assertIsDisplayed()
        compose.onNodeWithText(messageText).assertDoesNotExist()
    }

    @Test fun incomingIllustrationArrivalSwitchesActiveTabToIllustration() {
        var initialTab by mutableStateOf(COMPANION_ASSISTANT_TAB_COMPANION)
        var incoming by mutableStateOf<ReaderIllustrationRequest?>(null)
        setPane(initialTab = { initialTab }, incoming = { incoming })

        compose.onNodeWithText(messageText).assertIsDisplayed()
        compose.runOnIdle {
            incoming = ReaderIllustrationRequest(bookId = 1L, chapterIndex = 2, passages = emptyList(), editHint = "雨夜")
        }
        compose.waitForIdle()

        compose.onNodeWithText("illustration-stub").assertIsDisplayed()
        compose.onNodeWithText(messageText).assertDoesNotExist()
    }
}