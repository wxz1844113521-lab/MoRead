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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.feature.reader.render.ReaderPageStyle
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

    /** 点胶囊左侧非「补画」按钮区域，打开队列抽屉。 */
    private fun clickStripBody() {
        compose.onNodeWithTag("reader-illustration-status-strip").performTouchInput {
            click(Offset(left + 6f, centerY))
        }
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
        compose.onNodeWithText("未完成").assertIsDisplayed()
        compose.onNodeWithText("·").assertIsDisplayed()
        compose.onNodeWithText("余1章").assertIsDisplayed()
        compose.onNodeWithText("补画").assertIsDisplayed()
        compose.onNodeWithText("本章配图失败 · 点击重试").assertDoesNotExist()
        compose.onNodeWithText("本章配图未完成 · 点击补画").assertDoesNotExist()
        compose.onNodeWithText("后台预画 第5章 · 余1章").assertDoesNotExist()
        compose.onNodeWithTag("reader-illustration-status-retry-inline").assertIsDisplayed()

        clickStripBody()
        compose.waitForIdle()
        compose.onNodeWithTag("reader-illustration-status-retry-0").performClick()
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(0, retried) }

        clickStripBody()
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
        compose.onNodeWithText("重画中").assertIsDisplayed()
        compose.onNodeWithTag("reader-illustration-status-dot", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("reader-illustration-status-retry-inline").assertDoesNotExist()
    }

    @Test fun stripAnchorsToTopEndBelowSafeInsetAndKeepsCompactCopyInsidePill() {
        val tasks = listOf(
            task("task-failed", chapter = 0, status = IllustrationAutomationTask.Status.FAILED, updatedAt = 5L),
            task("task-next", chapter = 4, status = IllustrationAutomationTask.Status.QUEUED, updatedAt = 4L)
        )
        render {
            ReaderIllustrationStatusStripHost(
                tasks = tasks, currentChapterIndex = 0, visible = true, palette = palette,
                inPlaceRedrawing = false, onRetryChapter = {}, onCancelTask = {}, onStopAll = {}
            )
        }
        val density = ApplicationProvider.getApplicationContext<Application>()
            .resources.displayMetrics.density
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val strip = compose.onNodeWithTag("reader-illustration-status-strip").fetchSemanticsNode().boundsInRoot
        val current = compose.onNodeWithTag("reader-illustration-status-current", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val queue = compose.onNodeWithTag("reader-illustration-status-queue", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val endGap = root.right - strip.right
        assertEquals("状态条应贴右对齐并保留 16dp 右边距", 16f * density, endGap, 1.5f)
        assertTrue("状态条不应居中撞进挖孔", strip.left > root.left + 16f * density)
        assertTrue("纤细胶囊高度必须不超过 20dp", strip.height <= 20f * density + 0.5f)
        assertTrue("纤细胶囊最大宽度必须不超过 190dp", strip.width <= 190f * density + 0.5f)
        assertTrue("顶部必须落在状态栏下方安全区内", strip.top >= 0f)
        assertTrue("当前章文案必须完整落在胶囊内", current.right <= strip.right + 0.5f)
        assertTrue("队列文案必须完整落在胶囊内", queue.right <= strip.right + 0.5f)
    }

    @Test fun stripTopPaddingAddsSafeInset() {
        val density = Density(2f)
        val withInset = readerArtStripTopPadding(topSafePx = 100f, density = density)
        val withoutInset = readerArtStripTopPadding(topSafePx = 0f, density = density)
        assertEquals(50.dp, withInset - withoutInset)
        assertTrue(withoutInset >= 0.dp)
    }

    @Test fun stripNeverCrossesHeaderBottomOrBodyStartAtAnyFontScale() {
        listOf(0.7f, 0.85f, 1f, 1.3f, 1.6f, 2f).forEach { fontScale ->
            val density = Density(2f, fontScale)
            val safePx = 96f
            val top = readerArtStripTopPadding(safePx, density)
            val headerBottom = with(density) {
                safePx.toDp() + ReaderPageStyle.HEADER_PADDING_DP.dp +
                    ReaderPageStyle.TIP_SP.sp.toDp() * 1.6f
            }
            val bodyTop = headerBottom + 0.dp
            val stripBottom = top + READER_ART_STRIP_HEIGHT
            assertTrue(
                "fontScale=$fontScale 时胶囊底部 $stripBottom 越过页眉底边 $headerBottom",
                stripBottom < headerBottom - 1.9.dp
            )
            assertTrue("胶囊底部不得侵入正文首行", stripBottom < bodyTop)
        }
    }

    @Test fun queueSheetShowsTaskErrorMessageUnderStatusLine() {
        render {
            ReaderIllustrationStatusStripHost(
                tasks = listOf(
                    task(
                        "task-failed", chapter = 0, status = IllustrationAutomationTask.Status.FAILED,
                        error = "quota exhausted"
                    )
                ),
                currentChapterIndex = 0, visible = true, palette = palette,
                inPlaceRedrawing = false, onRetryChapter = {}, onCancelTask = {}, onStopAll = {}
            )
        }
        clickStripBody()
        compose.waitForIdle()
        compose.onNodeWithTag("reader-illustration-status-error-0").assertIsDisplayed()
        compose.onNodeWithText("quota exhausted").assertIsDisplayed()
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

    @Test fun queueSheetShowsRealChapterTitleAndConsistentStatusLabels() {
        val tasks = listOf(
            task("t-plan", chapter = 6, status = IllustrationAutomationTask.Status.ANALYZING, updatedAt = 5L),
            task(
                "t-unk",
                chapter = 7,
                status = IllustrationAutomationTask.Status.UNKNOWN_RESULT,
                error = "Request outcome is unknown; a retry will create another preserved session version",
                updatedAt = 4L
            )
        )
        var cancelled = ""
        render {
            ReaderIllustrationStatusStripHost(
                tasks = tasks,
                currentChapterIndex = 6,
                visible = true,
                palette = palette,
                inPlaceRedrawing = false,
                onRetryChapter = {},
                onCancelTask = { cancelled = it },
                onStopAll = {},
                chapterTitles = mapOf(6 to "第六章 仙人抚我顶", 7 to "第七章 归来")
            )
        }
        clickStripBody()
        compose.waitForIdle()
        compose.onNodeWithText("第六章 仙人抚我顶").assertIsDisplayed()
        compose.onNodeWithText("第7章").assertDoesNotExist()
        compose.onNodeWithText("正在拆解分镜与提示词").assertIsDisplayed()
        compose.onNodeWithTag("reader-illustration-status-capsule-6", useUnmergedTree = true).assertExists()
        assertEquals(
            com.mozhi.reader.R.string.reader_illustration_strip_status_analyzing,
            taskStatusCapsule(tasks[0]).labelRes
        )
        assertEquals(
            com.mozhi.reader.R.string.reader_illustration_strip_capsule_drawing,
            taskStatusCapsule(task("t-gen", 6, IllustrationAutomationTask.Status.GENERATING)).labelRes
        )
        compose.onNodeWithText("上次请求结果未确认，重试将保留历史版本并新建一轮").assertIsDisplayed()
        compose.onNodeWithTag("reader-illustration-status-cancel-7").performClick()
        compose.runOnIdle { assertEquals("t-unk", cancelled) }
    }

    private fun task(
        id: String,
        chapter: Int,
        status: IllustrationAutomationTask.Status,
        generated: Int = 0,
        expected: Int = 0,
        updatedAt: Long = 1L,
        error: String = ""
    ) = IllustrationAutomationTask(
        id = id, bookId = 1L, chapterIndex = chapter, sourceFingerprint = "fp",
        mode = IllustrationAutomationMode.IMMERSIVE,
        origin = IllustrationAutomationTask.Origin.CURRENT,
        status = status, generatedImages = generated, expectedImages = expected,
        createdAt = 1L, updatedAt = updatedAt, error = error
    )
}
