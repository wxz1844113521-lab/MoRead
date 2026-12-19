package com.mozhi.reader.feature.reader

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.mozhi.reader.ui.theme.AppearanceSettings
import com.mozhi.reader.ui.theme.MoReadTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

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