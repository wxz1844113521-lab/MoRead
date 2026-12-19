package com.mozhi.reader.feature.reader

import android.app.Application
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.mozhi.reader.ui.theme.AppearanceSettings
import com.mozhi.reader.ui.theme.MoReadTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN")
class CompanionIllustrationBridgeTest {
    @get:Rule val compose = createComposeRule()

    private val palette = ReaderPalette(
        background = Color.White, onBackground = Color.Black, muted = Color.Gray,
        glass = Color.White, glassStrong = Color.White, glassBorder = Color.LightGray,
        accent = Color.Blue, accentContainer = Color.LightGray, onAccent = Color.White,
        scrim = Color.Black, isDark = false
    )

    @Test fun blankTextReturnsNull() {
        assertNull(buildCompanionIllustrationRequest(1L, 0, ""))
        assertNull(buildCompanionIllustrationRequest(1L, 0, " \n\t　 "))
    }

    @Test fun requestPassesBookChapterAndCleanedHint() {
        val request = buildCompanionIllustrationRequest(42L, 7, "  她 \n\n 推开\r\n木门  ")
        assertEquals(42L, request?.bookId)
        assertEquals(7, request?.chapterIndex)
        assertEquals(emptyList<ReaderIllustrationPassage>(), request?.passages)
        assertEquals(false, request?.chapterMode)
        assertEquals("她 推开 木门", request?.editHint)
    }

    @Test fun longTextTruncatesAtPunctuationWithEllipsis() {
        val text = "第一句话在这里结束。" + "后续内容".repeat(100)
        val hint = buildCompanionIllustrationRequest(1L, 2, text, maxHintChars = 24)?.editHint.orEmpty()
        assertEquals("第一句话在这里结束。…", hint)
        assertTrue(hint.length <= 24)
        assertFalse(hint.contains("后续"))
    }

    @Test fun longTextWithoutPunctuationHardCutsToLimit() {
        val text = "雾".repeat(500)
        val hint = buildCompanionIllustrationRequest(1L, 2, text, maxHintChars = 30)?.editHint.orEmpty()
        assertEquals(30, hint.length)
        assertTrue(hint.endsWith("…"))
    }

    @Test fun onlyCompletedAssistantTextBubblesCanIllustrate() {
        val text = ChatEntry.Bubble("a", CompanionBubblePart.Text("正文"), false)
        assertTrue(canIllustrateCompanionBubble(text, isStreaming = false))
        assertFalse(canIllustrateCompanionBubble(text, isStreaming = true))
        assertFalse(canIllustrateCompanionBubble(text.copy(streaming = true), isStreaming = false))
        assertFalse(canIllustrateCompanionBubble(text.copy(fromUser = true), isStreaming = false))
        assertFalse(canIllustrateCompanionBubble(ChatEntry.Bubble("b", CompanionBubblePart.Text("  "), false), isStreaming = false))
    }

    @Test fun footerActionRendersAndInvokesClick() {
        var clicks = 0
        compose.setContent {
            MoReadTheme(AppearanceSettings()) {
                CompanionIllustrateFooterAction(onClick = { clicks++ }, palette = palette)
            }
        }
        compose.onNodeWithTag(COMPANION_ILLUSTRATE_FOOTER_TAG).assertIsDisplayed().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("画这一幕").assertIsDisplayed()
        assertEquals(1, clicks)
    }
}