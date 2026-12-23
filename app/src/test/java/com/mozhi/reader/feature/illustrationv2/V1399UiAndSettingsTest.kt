package com.mozhi.reader.feature.illustrationv2

import android.app.Application
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.mozhi.reader.core.illustration.automation.ChapterIllustrationLiveProgress
import com.mozhi.reader.core.illustration.automation.ChapterLiveStage
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.feature.reader.QuickPanelActiveTasksStrip
import com.mozhi.reader.feature.settings.ImageGenExecutionSettingsCard
import com.mozhi.reader.ui.theme.MoReadTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
class V1399UiAndSettingsTest {
    @get:Rule val compose = createComposeRule()

    private fun task(
        id: String,
        chapterIndex: Int,
        status: IllustrationAutomationTask.Status,
        expectedImages: Int = 0
    ) = IllustrationAutomationTask(
        id = id,
        bookId = 1L,
        chapterIndex = chapterIndex,
        sourceFingerprint = "fp-$chapterIndex",
        mode = IllustrationAutomationMode.IMMERSIVE,
        origin = if (chapterIndex == 147) IllustrationAutomationTask.Origin.CURRENT
        else IllustrationAutomationTask.Origin.PREGENERATE,
        status = status,
        expectedImages = expectedImages,
        createdAt = 1L,
        updatedAt = 1L
    )

    @Test
    fun queuedTaskWithoutLiveProgressHidesProgressBarWhileActiveTasksShowIt() {
        val queuedTask = task("t-queued", 148, IllustrationAutomationTask.Status.QUEUED)
        val analyzingTask = task("t-analyzing", 149, IllustrationAutomationTask.Status.ANALYZING)
        val drawingTask = task("t-drawing", 147, IllustrationAutomationTask.Status.GENERATING, expectedImages = 4)
        val liveDrawing = ChapterIllustrationLiveProgress(
            bookId = 1L,
            chapterIndex = 147,
            stage = ChapterLiveStage.DRAWING,
            inFlightImages = 1,
            completedImages = 1,
            totalImages = 4,
            adoptedImages = 1,
            stageStartedAtMs = 1_000L,
            updatedAtMs = 2_000L
        )
        compose.setContent {
            MoReadTheme {
                QuickPanelActiveTasksStrip(
                    tasks = listOf(drawingTask, queuedTask, analyzingTask),
                    ink = Color.Black,
                    muted = Color.Gray,
                    accent = Color.Blue,
                    surfaceColor = Color.White,
                    hairline = Color.LightGray,
                    onCancelTask = {},
                    bookId = 1L,
                    liveProgressMap = mapOf((1L to 147) to liveDrawing),
                    nowMsOverride = 3_000L
                )
            }
        }
        compose.onNodeWithTag("reader-illustration-task-subtitle-t-queued").assertIsDisplayed()
        compose.onNodeWithTag("reader-illustration-task-progress-t-queued").assertDoesNotExist()
        compose.onNodeWithTag("reader-illustration-task-progress-t-analyzing").assertIsDisplayed()
        compose.onNodeWithTag("reader-illustration-task-progress-t-drawing").assertIsDisplayed()
    }

    @Test
    fun executionSettingsCardDisplaysAndSwitchesPlanningConcurrency() {
        var picked = -1
        compose.setContent {
            MoReadTheme {
                ImageGenExecutionSettingsCard(
                    imageConcurrency = 2,
                    maxShotsPerChapter = 0,
                    planningConcurrency = 1,
                    onImageConcurrencyChange = {},
                    onMaxShotsPerChapterChange = {},
                    onPlanningConcurrencyChange = { picked = it }
                )
            }
        }
        compose.onNodeWithTag("image-gen-planning-concurrency-row").assertIsDisplayed()
        compose.onNodeWithText("1 路 · 流水线重叠（推荐，保持跨章账本）").assertIsDisplayed()
        compose.onNodeWithTag("image-gen-planning-concurrency-row").performClick()

        compose.onNodeWithTag("wheel-picker-sheet").assertIsDisplayed()
        compose.onNodeWithTag("wheel-picker-item-2").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("wheel-picker-confirm").performClick()
        compose.runOnIdle { assertEquals(2, picked) }
    }
}
