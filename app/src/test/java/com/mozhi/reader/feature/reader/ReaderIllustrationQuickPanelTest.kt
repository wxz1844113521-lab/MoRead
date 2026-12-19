package com.mozhi.reader.feature.reader

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustration.vision.StylePreset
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
        compose.onNodeWithTag("reader-illustration-style-preset-row").assertDoesNotExist()
        compose.onNodeWithTag("reader-illustration-select-passage").performClick()
        compose.onNodeWithTag("reader-illustration-whole-chapter").performClick()
        compose.onNodeWithTag("reader-illustration-open-studio").performClick()
        compose.onNodeWithTag("reader-illustration-policy-section").performScrollTo().performClick()
        compose.onNodeWithTag("reader-illustration-display-switch").performScrollTo().performClick()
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
        compose.onNodeWithText("显示与自动化设置").assertIsDisplayed()
        compose.onNodeWithText("自然 · 手动 · 1 项任务").assertIsDisplayed()
        compose.onAllNodesWithText("章节配图自动化").assertCountEquals(0)
        compose.onNodeWithTag("reader-illustration-policy-section").performScrollTo().performClick()
        compose.onAllNodesWithText("章节配图自动化").assertCountEquals(0)
        compose.onNodeWithTag("automation-mode-MANUAL").performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN")
    fun batchSectionForwardsSelectedCountAndDismissesPanel() {
        var batchCount = 0
        var dismissed = 0
        render {
            ReaderIllustrationQuickPanel(
                chapterTitle = "当前章", artEmbedded = false,
                onDismiss = { dismissed++ },
                onSelectPassage = {}, onIllustrateChapter = {}, onOpenStudio = {},
                onArtEmbeddedChange = {}, onStartBatch = { batchCount = it }, chapterIndex = 2
            )
        }
        compose.onNodeWithTag("reader-illustration-batch-count-5").performScrollTo().performClick()
        compose.onNodeWithTag("reader-illustration-batch-start").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(5, batchCount)
            assertEquals(1, dismissed)
        }
    }

    @Test
    @Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN")
    fun stylePresetRowShowsNoneAndPresetsAndForwardsSelection() {
        val selections = mutableListOf<String?>()
        val presets = listOf(
            StylePreset(id = "builtin-ink-xianxia", name = "修仙水墨国风", builtIn = true),
            StylePreset(id = "custom-ink", name = "Custom Ink")
        )
        render {
            ReaderIllustrationQuickPanel(
                chapterTitle = "当前章",
                artEmbedded = false,
                onDismiss = {},
                onSelectPassage = {},
                onIllustrateChapter = {},
                onOpenStudio = {},
                onArtEmbeddedChange = {},
                stylePresets = presets,
                activeStyleId = "builtin-ink-xianxia",
                onSelectStylePreset = { selections += it }
            )
        }
        compose.onNodeWithTag("reader-illustration-style-preset-row").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("reader-illustration-style-preset-builtin-ink-xianxia").assertIsSelected()
        compose.onNodeWithTag("reader-illustration-style-preset-none").performClick()
        compose.onNodeWithTag("reader-illustration-style-preset-custom-ink").performClick()
        compose.runOnIdle { assertEquals(listOf(null, "custom-ink"), selections) }
    }

    @Test
    @Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN")
    fun retryUnfinishedButtonAppearsForFailedCurrentChapterAndForwards() {
        var retries = 0
        val failed = IllustrationAutomationTask(
            id = "failed-1", bookId = 1L, chapterIndex = 2, sourceFingerprint = "fp",
            mode = IllustrationAutomationMode.IMMERSIVE,
            origin = IllustrationAutomationTask.Origin.CURRENT,
            status = IllustrationAutomationTask.Status.FAILED, createdAt = 1L, updatedAt = 1L)
        render {
            ReaderIllustrationQuickPanel(
                chapterTitle = "当前章", artEmbedded = false, onDismiss = {},
                onSelectPassage = {}, onIllustrateChapter = {}, onOpenStudio = {},
                onArtEmbeddedChange = {}, tasks = listOf(failed), chapterIndex = 2,
                onRetryUnfinished = { retries++ }
            )
        }
        compose.onNodeWithTag("reader-illustration-retry-unfinished").performScrollTo().assertIsDisplayed()
            .performClick()
        compose.runOnIdle { assertEquals(1, retries) }
    }

    @Test
    @Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN")
    fun retryUnfinishedButtonHiddenForCompletedOrOtherChapterTasks() {
        val completed = IllustrationAutomationTask(
            id = "done-1", bookId = 1L, chapterIndex = 2, sourceFingerprint = "fp",
            mode = IllustrationAutomationMode.IMMERSIVE,
            origin = IllustrationAutomationTask.Origin.CURRENT,
            status = IllustrationAutomationTask.Status.COMPLETED, createdAt = 1L, updatedAt = 1L)
        render {
            ReaderIllustrationQuickPanel(
                chapterTitle = "当前章", artEmbedded = false, onDismiss = {},
                onSelectPassage = {}, onIllustrateChapter = {}, onOpenStudio = {},
                onArtEmbeddedChange = {}, tasks = listOf(completed), chapterIndex = 2
            )
        }
        compose.onNodeWithTag("reader-illustration-retry-unfinished").assertDoesNotExist()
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
        compose.onNodeWithTag("reader-illustration-policy-section").performScrollTo().performClick()
        compose.onNodeWithTag("reader-illustration-prefetch-quick-row").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("reader-illustration-prefetch-quick-switch").performScrollTo().performClick()
        compose.onNodeWithText("开启后台预画？").assertIsDisplayed()
        compose.onNodeWithText("授权并开启").performClick()
        compose.runOnIdle {
            assertEquals(IllustrationAutomationMode.IMMERSIVE, policy.value.mode)
            assertTrue(policy.value.immersiveAuthorized)
            assertEquals(1, policy.value.preGenerateChapters)
        }
        compose.onNodeWithTag("reader-illustration-prefetch-quick-switch").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(IllustrationAutomationMode.MANUAL, policy.value.mode)
            assertFalse(policy.value.immersiveAuthorized)
        }
    }

    @Test
    @Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN")
    fun batchSegmentsUseSolidSelectedStateWithCheckIconAndEqualWidths() {
        render {
            ReaderIllustrationQuickPanel(
                chapterTitle = "当前章", artEmbedded = false, onDismiss = {},
                onSelectPassage = {}, onIllustrateChapter = {}, onOpenStudio = {},
                onArtEmbeddedChange = {}
            )
        }
        compose.onNodeWithTag("reader-illustration-batch-count-1").assertIsSelected()
        compose.onNodeWithTag("reader-illustration-batch-count-3").assertIsNotSelected()
        compose.onNodeWithTag("reader-illustration-batch-count-1-check", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("reader-illustration-batch-count-3-check", useUnmergedTree = true).assertDoesNotExist()
        val first = compose.onNodeWithTag("reader-illustration-batch-count-1").fetchSemanticsNode().boundsInRoot
        val second = compose.onNodeWithTag("reader-illustration-batch-count-3").fetchSemanticsNode().boundsInRoot
        val third = compose.onNodeWithTag("reader-illustration-batch-count-5").fetchSemanticsNode().boundsInRoot
        assertEquals(first.width, second.width, 1f)
        assertEquals(first.width, third.width, 1f)

        compose.onNodeWithTag("reader-illustration-batch-count-3").performClick()
        compose.onNodeWithTag("reader-illustration-batch-count-3").assertIsSelected()
        compose.onNodeWithTag("reader-illustration-batch-count-1").assertIsNotSelected()
        compose.onNodeWithTag("reader-illustration-batch-count-3-check", useUnmergedTree = true).assertExists()
    }

    @Test
    @Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN")
    fun secondaryOptionsShowThemeTintAndCheckIconForSelection() {
        val active = mutableStateOf<String?>("builtin-ink-xianxia")
        val display = mutableStateOf(IllustrationDisplayMode.NATURAL)
        val presets = listOf(
            StylePreset(id = "builtin-ink-xianxia", name = "修仙水墨国风", builtIn = true),
            StylePreset(id = "custom-ink", name = "Custom Ink")
        )
        render {
            ReaderIllustrationQuickPanel(
                chapterTitle = "当前章", artEmbedded = false, onDismiss = {},
                onSelectPassage = {}, onIllustrateChapter = {}, onOpenStudio = {},
                onArtEmbeddedChange = {},
                illustrationDisplayMode = display.value,
                onIllustrationDisplayModeChange = { display.value = it },
                stylePresets = presets,
                activeStyleId = active.value,
                onSelectStylePreset = { active.value = it }
            )
        }
        compose.onNodeWithTag("reader-illustration-style-preset-builtin-ink-xianxia").assertIsSelected()
        compose.onNodeWithTag("reader-illustration-style-preset-builtin-ink-xianxia-check", useUnmergedTree = true)
            .assertExists()
        compose.onNodeWithTag("reader-illustration-style-preset-none").assertIsNotSelected()
        compose.onNodeWithTag("reader-illustration-style-preset-none-check", useUnmergedTree = true)
            .assertDoesNotExist()

        compose.onNodeWithTag("reader-illustration-style-preset-none").performClick()
        compose.onNodeWithTag("reader-illustration-style-preset-none").assertIsSelected()
        compose.onNodeWithTag("reader-illustration-style-preset-none-check", useUnmergedTree = true)
            .assertExists()
        compose.onNodeWithTag("reader-illustration-style-preset-builtin-ink-xianxia-check", useUnmergedTree = true)
            .assertDoesNotExist()

        compose.onNodeWithTag("reader-illustration-policy-section").performScrollTo().performClick()
        compose.onNodeWithTag("reader-illustration-style-natural").performScrollTo().assertIsSelected()
        compose.onNodeWithTag("reader-illustration-style-natural-check", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("reader-illustration-style-small").performScrollTo().performClick()
        compose.onNodeWithTag("reader-illustration-style-small").assertIsSelected()
        compose.onNodeWithTag("reader-illustration-style-small-check", useUnmergedTree = true).assertExists()
    }

    @Test
    @Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN")
    fun topActionsShareWidthAndStatusSummaryKeepsUnitsWithoutTruncation() {
        val tasks = (1..3).map { index ->
            IllustrationAutomationTask(
                id = "task-$index", bookId = 1L, chapterIndex = index, sourceFingerprint = "fp",
                mode = IllustrationAutomationMode.SMART_ASSISTED,
                origin = IllustrationAutomationTask.Origin.CURRENT,
                status = IllustrationAutomationTask.Status.QUEUED, createdAt = 1L, updatedAt = 1L
            )
        }
        render {
            ReaderIllustrationQuickPanel(
                chapterTitle = "当前章", artEmbedded = false, onDismiss = {},
                onSelectPassage = {}, onIllustrateChapter = {}, onOpenStudio = {},
                onArtEmbeddedChange = {}, tasks = tasks
            )
        }
        val passage = compose.onNodeWithTag("reader-illustration-select-passage").fetchSemanticsNode().boundsInRoot
        val chapter = compose.onNodeWithTag("reader-illustration-whole-chapter").fetchSemanticsNode().boundsInRoot
        assertEquals(passage.width, chapter.width, 1f)
        assertEquals(passage.height, chapter.height, 1f)
        compose.onNodeWithText("自然 · 手动 · 3 项任务").assertIsDisplayed()
        compose.onAllNodesWithText("3").assertCountEquals(0)

        compose.onNodeWithTag("reader-illustration-policy-section").performScrollTo().performClick()
        compose.onNodeWithTag("reader-illustration-policy-section").performScrollTo()
        val root = compose.onNodeWithTag("reader-illustration-quick-panel").fetchSemanticsNode().boundsInRoot
        val section = compose.onNodeWithTag("reader-illustration-policy-section").fetchSemanticsNode().boundsInRoot
        assertTrue(section.bottom <= root.bottom + 1f)
    }
}
