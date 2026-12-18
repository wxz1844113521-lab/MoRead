package com.mozhi.reader.feature.reader

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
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
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReaderIllustrationStatusStripTest {
    @get:Rule val compose = createComposeRule()

    private val palette = ReaderPalette(
        background = Color.White, onBackground = Color.Black, muted = Color.Gray,
        glass = Color.White, glassStrong = Color.White, glassBorder = Color.LightGray,
        accent = Color.Blue, accentContainer = Color.LightGray, onAccent = Color.White,
        scrim = Color.Black, isDark = false
    )

    private fun render(content: @Composable () -> Unit) {
        compose.setContent { MoReadTheme { Box(Modifier.fillMaxSize()) { content() } } }
    }

    @Test fun stripIsHiddenWhenThereAreNoActiveOrFailedTasks() {
        val model = buildReaderArtStripModel(emptyList(), currentChapterIndex = 0, inPlaceRedrawing = false)
        assertNull(model)
        render {
            ReaderIllustrationStatusStripHost(
                tasks = emptyList(), currentChapterIndex = 0, visible = true, palette = palette,
                inPlaceRedrawing = false, onRetryChapter = {}, onCancelTask = {}, onStopAll = {}
            )
        }
        compose.onNodeWithTag("reader-illustration-status-strip").assertDoesNotExist()
    }

    @Test fun modelShowsCurrentChapterProgressAndQueueSummary() {
        val tasks = listOf(
            task("task-current", chapter = 0, status = IllustrationAutomationTask.Status.GENERATING,
                generated = 2, expected = 4, updatedAt = 5L),
            task("task-next", chapter = 4, status = IllustrationAutomationTask.Status.QUEUED, updatedAt = 4L)
        )
        val model = buildReaderArtStripModel(tasks, currentChapterIndex = 0, inPlaceRedrawing = false)!!
        assertEquals(ReaderArtStripCurrentKind.DRAWING, model.current?.kind)
        assertEquals(2, model.current?.generated)
        assertEquals(4, model.current?.expected)
        assertEquals(ReaderArtStripQueue(nextChapterIndex = 4, remainingChapters = 1), model.queue)
    }

    @Test fun modelMarksFailedCurrentChapterAndRedrawingTakesPriority() {
        val failed = task("task-failed", chapter = 0, status = IllustrationAutomationTask.Status.FAILED)
        assertEquals(ReaderArtStripCurrentKind.FAILED,
            buildReaderArtStripModel(listOf(failed), 0, false)?.current?.kind)
        assertEquals(ReaderArtStripCurrentKind.REDRAWING,
            buildReaderArtStripModel(listOf(failed), 0, true)?.current?.kind)
        val completed = task("task-done", chapter = 0, status = IllustrationAutomationTask.Status.COMPLETED)
        assertNull(buildReaderArtStripModel(listOf(completed), 0, false))
    }

    @Test fun stripRendersDualStateAndOpensQueueSheetWithActions() {
        val tasks = listOf(
            task("task-failed", chapter = 0, status = IllustrationAutomationTask.Status.FAILED, updatedAt = 5L),
            task("task-next", chapter = 4, status = IllustrationAutomationTask.Status.QUEUED, updatedAt = 4L)
        )
        var retried = -1
        var cancelled = ""
        var stopped = 0
        render {
            ReaderIllustrationStatusStripHost(
                tasks = tasks, currentChapterIndex = 0, visible = true, palette = palette,
                inPlaceRedrawing = false,
                onRetryChapter = { retried = it },
                onCancelTask = { cancelled = it },
                onStopAll = { stopped++ }
            )
        }
        compose.onNodeWithTag("reader-illustration-status-strip").assertIsDisplayed()
        compose.onNodeWithText("本章配图失败 · 点击重试").assertIsDisplayed()
        compose.onNodeWithText("后台预画 第5章 · 余1章").assertIsDisplayed()
        compose.onNodeWithTag("reader-illustration-status-retry-inline").assertIsDisplayed()

        compose.onNodeWithTag("reader-illustration-status-strip").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("reader-illustration-status-retry-0").performClick()
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(0, retried) }

        compose.onNodeWithTag("reader-illustration-status-strip").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("reader-illustration-status-cancel-4").performClick()
        compose.waitForIdle()
        compose.runOnIdle { assertEquals("task-next", cancelled) }

        compose.onNodeWithTag("reader-illustration-status-stop-all").performClick()
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(1, stopped) }
    }

    @Test fun modelFlagsInlineRetryOnlyForFailedPausedOrUnknownCurrentTask() {
        listOf(
            IllustrationAutomationTask.Status.FAILED,
            IllustrationAutomationTask.Status.PAUSED,
            IllustrationAutomationTask.Status.UNKNOWN_RESULT
        ).forEach { status ->
            val model = buildReaderArtStripModel(listOf(task("t", 0, status)), 0, false)!!
            assertTrue(model.current!!.canRetry)
            assertEquals(0, model.current!!.chapterIndex)
        }
        val drawing = buildReaderArtStripModel(
            listOf(task("g", 0, IllustrationAutomationTask.Status.GENERATING, generated = 1, expected = 3)), 0, false
        )!!
        assertFalse(drawing.current!!.canRetry)
    }

    @Test fun inlineRetryButtonRetriesCurrentChapterWithoutOpeningSheet() {
        var retried = -1
        render {
            ReaderIllustrationStatusStripHost(
                tasks = listOf(task("task-failed", chapter = 2, status = IllustrationAutomationTask.Status.FAILED)),
                currentChapterIndex = 2, visible = true, palette = palette,
                inPlaceRedrawing = false, onRetryChapter = { retried = it },
                onCancelTask = {}, onStopAll = {}
            )
        }
        compose.onNodeWithTag("reader-illustration-status-retry-inline").performClick()
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(2, retried) }
        compose.onNodeWithTag("reader-illustration-status-sheet").assertDoesNotExist()
    }

    @Test fun redrawingStripKeepsOldImageHintAndBreathingDot() {
        val failed = task("task-failed", chapter = 0, status = IllustrationAutomationTask.Status.FAILED)
        render {
            ReaderIllustrationStatusStripHost(
                tasks = listOf(failed), currentChapterIndex = 0, visible = true, palette = palette,
                inPlaceRedrawing = true, onRetryChapter = {}, onCancelTask = {}, onStopAll = {}
            )
        }
        compose.onNodeWithText("正在原地重画，旧图保持可见…").assertIsDisplayed()
        compose.onNodeWithTag("reader-illustration-status-dot", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("reader-illustration-status-retry-inline").assertDoesNotExist()
    }

    @Test fun inlineOverlayShowsSwitchBackHintWhenCompletionTickAdvances() {
        var tick by mutableStateOf(0L)
        render {
            ReaderInlineArtStatusOverlay(completedTick = tick, palette = palette, displayMillis = 30_000L)
        }
        compose.onNodeWithTag("reader-inline-art-done-pill").assertDoesNotExist()
        compose.runOnIdle { tick = 1L }
        compose.waitForIdle()
        compose.onNodeWithTag("reader-inline-art-done-pill", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("已切换为新版本，长按可切回旧版").assertExists()
    }

    private fun task(
        id: String,
        chapter: Int,
        status: IllustrationAutomationTask.Status,
        generated: Int = 0,
        expected: Int = 0,
        updatedAt: Long = 1L
    ) = IllustrationAutomationTask(
        id = id, bookId = 1L, chapterIndex = chapter, sourceFingerprint = "fp",
        mode = IllustrationAutomationMode.IMMERSIVE,
        origin = IllustrationAutomationTask.Origin.CURRENT,
        status = status, generatedImages = generated, expectedImages = expected,
        createdAt = 1L, updatedAt = updatedAt
    )
}