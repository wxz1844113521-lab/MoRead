package com.mozhi.reader.feature.reader

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.ui.theme.MoReadTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReaderIllustrationQuickPanelTest {
    @get:Rule val compose = createComposeRule()

    private fun render(content: @Composable () -> Unit) {
        compose.setContent { MoReadTheme { Box(Modifier.fillMaxSize()) { content() } } }
    }

    @Test fun panelOffersPassageChapterStudioAndDisplayControls() {
        var passage = 0
        var chapter = 0
        var studio = 0
        var display = 0
        render {
            ReaderIllustrationQuickPanel(
                chapterTitle = "第十二章 雪夜",
                artEmbedded = true,
                onDismiss = {},
                onSelectPassage = { passage++ },
                onIllustrateChapter = { chapter++ },
                onOpenStudio = { studio++ },
                onArtEmbeddedChange = { display++ }
            )
        }
        compose.onNodeWithTag("reader-illustration-quick-panel").assertIsDisplayed()
        compose.onNodeWithTag("reader-illustration-select-passage").performClick()
        compose.onNodeWithTag("reader-illustration-whole-chapter").performClick()
        compose.onNodeWithTag("reader-illustration-open-studio").performClick()
        compose.onNodeWithTag("reader-illustration-display-switch").performClick()
        compose.runOnIdle {
            assertEquals(1, passage)
            assertEquals(1, chapter)
            assertEquals(1, studio)
            assertEquals(1, display)
        }
    }

    @Test fun panelEmbedsPolicyCardAndForwardsPolicyChanges() {
        var policy = IllustrationAutomationPolicy()
        render {
            ReaderIllustrationQuickPanel(
                chapterTitle = "当前章",
                artEmbedded = false,
                onDismiss = {},
                onSelectPassage = {},
                onIllustrateChapter = {},
                onOpenStudio = {},
                onArtEmbeddedChange = {},
                policy = policy,
                onPolicyChange = { policy = it }
            )
        }
        compose.onNodeWithTag("reader-illustration-policy-section").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithTag("automation-mode-SMART_ASSISTED").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(IllustrationAutomationMode.SMART_ASSISTED, policy.mode) }
    }

    @Test
    @Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN")
    fun policyFoldSummaryShowsTaskCountWithoutDuplicatingTitle() {
        val task = IllustrationAutomationTask(
            id = "task-1", bookId = 1L, chapterIndex = 0, sourceFingerprint = "fp",
            mode = IllustrationAutomationMode.SMART_ASSISTED,
            origin = IllustrationAutomationTask.Origin.CURRENT,
            status = IllustrationAutomationTask.Status.QUEUED, createdAt = 1L, updatedAt = 1L)
        render {
            ReaderIllustrationQuickPanel(
                chapterTitle = "当前章", artEmbedded = false, onDismiss = {},
                onSelectPassage = {}, onIllustrateChapter = {}, onOpenStudio = {},
                onArtEmbeddedChange = {}, tasks = listOf(task)
            )
        }
        compose.onNodeWithText("1 项任务", substring = true).assertIsDisplayed()
        compose.onAllNodesWithText("章节配图自动化").assertCountEquals(1)
        compose.onNodeWithTag("reader-illustration-policy-section").performScrollTo().performClick()
        compose.onAllNodesWithText("章节配图自动化").assertCountEquals(1)
        compose.onNodeWithTag("automation-mode-MANUAL").performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN")
    fun prefetchQuickSwitchConfirmsOnceThenTogglesOffDirectly() {
        val policy = mutableStateOf(IllustrationAutomationPolicy(preGenerateChapters = 0))
        render {
            ReaderIllustrationQuickPanel(
                chapterTitle = "当前章",
                artEmbedded = false,
                onDismiss = {},
                onSelectPassage = {},
                onIllustrateChapter = {},
                onOpenStudio = {},
                onArtEmbeddedChange = {},
                policy = policy.value,
                onPolicyChange = { policy.value = it }
            )
        }
        compose.onNodeWithTag("reader-illustration-prefetch-quick-row").assertIsDisplayed()
        compose.onNodeWithTag("reader-illustration-prefetch-quick-switch").performClick()
        compose.onNodeWithText("开启后台预画？").assertIsDisplayed()
        compose.onNodeWithText("授权并开启").performClick()
        compose.runOnIdle {
            assertEquals(IllustrationAutomationMode.IMMERSIVE, policy.value.mode)
            assertTrue(policy.value.immersiveAuthorized)
            assertEquals(1, policy.value.preGenerateChapters)
        }
        compose.onNodeWithTag("reader-illustration-prefetch-quick-switch").performClick()
        compose.runOnIdle {
            assertEquals(IllustrationAutomationMode.MANUAL, policy.value.mode)
            assertFalse(policy.value.immersiveAuthorized)
        }
    }
}
