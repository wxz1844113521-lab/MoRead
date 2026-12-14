package com.mozhi.reader.feature.illustration

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.ImageGenerationAttempt
import com.mozhi.reader.ai.media.ImageGenerationFailure
import com.mozhi.reader.ai.media.ImageGenerationPhase
import com.mozhi.reader.ai.media.ImageGenerationPhaseRecord
import com.mozhi.reader.ai.media.ImageGenerationTrace
import com.mozhi.reader.ai.media.ImageRequestAudit
import com.mozhi.reader.ai.media.PromptPreparationReport
import com.mozhi.reader.ui.theme.MoReadTheme
import com.mozhi.reader.feature.reader.ReaderGeneratedImageDialog
import com.mozhi.reader.feature.reader.ReaderPalette
import com.mozhi.reader.feature.reader.SelectionImageGeneration
import com.mozhi.reader.feature.reader.SelectionMediaUiState
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImageGenerationTaskUiTest {
    @get:Rule val compose = createComposeRule()
    private val started = 1_700_000_000_000L
    private fun phase(phase: ImageGenerationPhase, start: Long = started, end: Long? = null) =
        ImageGenerationPhaseRecord(phase, start, end)
    private fun running() = ImageGenerationTask("0", GenerationSlotStatus.Running,
        ImageGenerationTrace(listOf(ImageGenerationAttempt(startedAt = started, phases = listOf(
            phase(ImageGenerationPhase.Preparing, end = started + 3_000),
            phase(ImageGenerationPhase.Requesting, started + 3_000)), channel = "NovelAI", model = "model-4.5"))),
        prompt = "A misty mountain valley", advice = "Keep the composition", sourceImagePath = "/tmp/missing.png")

    @Test fun summaryHasSegmentLineAndNoTimesOrExpandedErrors() {
        var opened: String? = null
        val oldFailure = ImageGenerationAttempt(startedAt = started - 10_000,
            endedAt = started - 5_000, error = "previous timeout")
        val current = running()
        val task = current.copy(trace = ImageGenerationTrace(listOf(oldFailure) + current.trace.attempts))
        compose.setContent { MoReadTheme { ImageGenerationTaskSummary(listOf(task), { opened = it }) } }
        compose.onNodeWithText("正在生成图片").assertIsDisplayed()
        compose.onNodeWithTag("image-task-segment-Preparing", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("image-task-segment-Requesting", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("image-task-segment-Persisting", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("开始时间").assertDoesNotExist()
        compose.onNodeWithText("previous timeout").assertDoesNotExist()
        screenshot("summary")
        compose.onNodeWithText("查看详情").performClick()
        assertEquals("0", opened)
        opened = null
        compose.onNodeWithTag("image-task-image-entry").performClick()
        assertEquals("0", opened)
        opened = null
        compose.onNodeWithTag("image-task-summary").performClick()
        assertEquals("0", opened)
    }

    @Test fun noRecordedPhaseCreatesNoInventedStageLine() {
        val task = running().copy(trace = ImageGenerationTrace())
        compose.setContent { MoReadTheme { ImageGenerationTaskSummary(listOf(task), {}) } }
        compose.onNodeWithTag("image-task-segment-Preparing", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("image-task-segment-Requesting", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("image-task-segment-Persisting", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun batchSummaryCountsSuccessfulImagesWhileOthersKeepRunning() {
        val done = running().copy(id = "1", status = GenerationSlotStatus.Succeeded)
        compose.setContent { MoReadTheme { ImageGenerationTaskSummary(listOf(done, running()), {}) } }
        compose.onNodeWithText("已完成 1 / 2 张").assertIsDisplayed()
        compose.onNodeWithText("正在生成图片").assertIsDisplayed()
    }

    @Test fun pendingBatchSummaryShowsWaitingAndOpensPendingTask() {
        val complete = running().copy(id = "0", status = GenerationSlotStatus.Succeeded)
        val pending = running().copy(id = "1", status = GenerationSlotStatus.Pending,
            trace = ImageGenerationTrace(), sourceImagePath = null)
        var opened: String? = null
        compose.setContent { MoReadTheme {
            ImageGenerationTaskSummary(listOf(complete, pending), { opened = it })
        } }
        compose.onNodeWithText("等待").assertIsDisplayed()
        compose.onNodeWithText("已完成 1 / 2 张").assertIsDisplayed()
        compose.onNodeWithText("正在生成图片").assertDoesNotExist()
        compose.onNodeWithText("查看详情").performClick()
        assertEquals("1", opened)
    }

    @Test fun pendingDetailsDefaultToPendingTaskWithoutInventedElapsedTime() {
        val complete = running().copy(id = "0", status = GenerationSlotStatus.Succeeded)
        val pending = running().copy(id = "1", status = GenerationSlotStatus.Pending,
            trace = ImageGenerationTrace(), sourceImagePath = null)
        compose.setContent { MoReadTheme { ImageGenerationTaskDetails(listOf(complete, pending), null, {}) } }
        compose.onNodeWithText("等待").assertIsDisplayed()
        compose.onNodeWithTag("image-task-elapsed").assertTextEquals("未记录")
    }

    @Test fun readerHidesOldImageRevisionControlsOnlyWhileRegenerationRuns() {
        val progress = ImageGenerationTrace(listOf(ImageGenerationAttempt(startedAt = started,
            phases = listOf(phase(ImageGenerationPhase.Requesting)))))
        var state by mutableStateOf(SelectionMediaUiState(
            isImageWorking = true, imagePath = "/tmp/previous-result.png", imagePrompt = "current prompt",
            imageGeneration = SelectionImageGeneration(1, 0, 10, "{}", "selected passage", "base prompt",
                inputImagePath = "/tmp/source.png"),
            imageProgress = com.mozhi.reader.feature.illustration.GenerationProgress(slots = listOf(
                GenerationSlot(0, ImageRecipe(), GenerationSlotStatus.Running, trace = progress)))
        ))
        val palette = ReaderPalette(Color.Black, Color.White, Color.Gray, Color.DarkGray, Color.DarkGray,
            Color.DarkGray, Color.White, Color.DarkGray, Color.Black, Color.Black, true)
        compose.setContent { MoReadTheme {
            ReaderGeneratedImageDialog(state, palette, {}, { _, _, _, _ -> }, {}, {})
        } }
        compose.onNodeWithText("正在生成图片").assertIsDisplayed()
        compose.onNodeWithTag("image-task-revision-controls").assertDoesNotExist()
        compose.runOnIdle { state = state.copy(isImageWorking = false) }
        compose.onNodeWithTag("image-task-revision-controls").assertIsDisplayed()
    }

    @Test fun failedSummaryOnlyOffersBriefReasonEntry() {
        val task = running().copy(status = GenerationSlotStatus.Failed, error = "specific provider failure")
        compose.setContent { MoReadTheme { ImageGenerationTaskSummary(listOf(task), {}) } }
        compose.onNodeWithText("生成失败").assertIsDisplayed()
        compose.onNodeWithText("查看原因").assertIsDisplayed()
        compose.onNodeWithText("specific provider failure").assertDoesNotExist()
    }

    @Test fun detailsUseActualElapsedTimeAndCollapsePromptAndPriorError() {
        val old = ImageGenerationAttempt(startedAt = started - 10_000, endedAt = started - 9_000,
            phases = listOf(phase(ImageGenerationPhase.Requesting, started - 10_000, started - 9_000)),
            error = "prior request timeout")
        val current = ImageGenerationAttempt(startedAt = started, endedAt = started + 8_000,
            phases = listOf(phase(ImageGenerationPhase.Requesting, end = started + 8_000)),
            channel = "NovelAI", model = "model-4.5")
        val task = running().copy(status = GenerationSlotStatus.Succeeded,
            trace = ImageGenerationTrace(listOf(old, current)), sourceImagePath = null)
        compose.setContent { MoReadTheme { ImageGenerationTaskDetails(listOf(task), "0", {}) } }
        compose.onNodeWithTag("image-task-details").assertIsDisplayed()
        compose.onNodeWithText("NovelAI").assertIsDisplayed()
        compose.onNodeWithText("model-4.5").assertIsDisplayed()
        compose.onAllNodesWithText("00:08").assertCountEquals(2)
        compose.onNodeWithText("prior request timeout").assertDoesNotExist()
        compose.onNodeWithTag("image-task-prompt-content").assertDoesNotExist()
        compose.onNodeWithTag("image-task-current-error").assertDoesNotExist()
        screenshot("details-collapsed")
        compose.onNodeWithTag("secondary-page-list").performScrollToNode(hasTestTag("image-task-history-toggle"))
        compose.onNodeWithTag("image-task-history-toggle").performClick()
        compose.onNodeWithTag("secondary-page-list").performScrollToNode(hasText("prior request timeout"))
        compose.onNodeWithText("prior request timeout").assertIsDisplayed()
        compose.onNodeWithTag("secondary-page-list").performScrollToNode(hasTestTag("image-task-prompt-toggle"))
        compose.onNodeWithTag("image-task-prompt-toggle").performClick()
        compose.onNodeWithTag("secondary-page-list").performScrollToNode(hasTestTag("image-task-prompt-content"))
        compose.onNodeWithText(task.prompt).assertIsDisplayed()
    }

    @Test fun failedDetailsIdentifyCurrentPhaseAndErrorWithoutShowingHistoryAsCurrent() {
        val previous = ImageGenerationAttempt(startedAt = started - 4_000, endedAt = started - 2_000,
            error = "previous failed request")
        val current = ImageGenerationAttempt(startedAt = started, endedAt = started + 2_000,
            phases = listOf(phase(ImageGenerationPhase.Persisting, end = started + 2_000)),
            error = "disk write failed")
        val task = running().copy(status = GenerationSlotStatus.Failed, sourceImagePath = null,
            trace = ImageGenerationTrace(listOf(previous, current)))
        compose.setContent { MoReadTheme { ImageGenerationTaskDetails(listOf(task), "0", {}) } }
        compose.onNodeWithTag("secondary-page-list").performScrollToNode(hasTestTag("image-task-current-error"))
        compose.onNodeWithText("失败阶段：保存").assertIsDisplayed()
        compose.onNodeWithText("disk write failed").assertIsDisplayed()
        compose.onNodeWithText("previous failed request").assertDoesNotExist()
        screenshot("details-failed")
    }

    @Test fun detailsPreviewOpensFullscreenAndExposesOnlyOneCancel() {
        var cancelled = 0
        compose.setContent { MoReadTheme {
            ImageGenerationTaskDetails(listOf(running()), "0", {}, { cancelled++ })
        } }
        compose.onAllNodesWithText("取消任务").assertCountEquals(1)
        compose.onNodeWithTag("image-task-preview").performClick()
        compose.onNodeWithContentDescription("关闭").assertIsDisplayed().performClick()
        compose.onNodeWithText("取消任务").performClick()
        assertEquals(1, cancelled)
    }

    @Test fun finishedTaskWithoutRecordedEndDoesNotKeepTimingOrClaimRunningPhase() {
        val task = running().copy(status = GenerationSlotStatus.Succeeded, sourceImagePath = null)
        compose.setContent { MoReadTheme { ImageGenerationTaskDetails(listOf(task), "0", {}) } }
        compose.onNodeWithTag("image-task-elapsed").assertTextEquals("未记录")
        compose.onNodeWithTag("image-task-phase-elapsed-0").assertTextEquals("00:03")
        compose.onNodeWithTag("image-task-phase-elapsed-1").assertTextEquals("未记录")
        compose.onNodeWithText("处理中").assertDoesNotExist()
        compose.mainClock.advanceTimeBy(5_000)
        compose.onNodeWithTag("image-task-elapsed").assertTextEquals("未记录")
        compose.onNodeWithTag("image-task-phase-elapsed-1").assertTextEquals("未记录")
        screenshot("details-unrecorded")
    }

    @Test fun taskWithoutTraceShowsUnrecordedTimesAndStages() {
        val task = ImageGenerationTask("unknown", GenerationSlotStatus.Succeeded, ImageGenerationTrace())
        compose.setContent { MoReadTheme { ImageGenerationTaskDetails(listOf(task), "unknown", {}) } }
        compose.onNodeWithTag("image-task-elapsed").assertTextEquals("未记录")
        compose.onNodeWithTag("image-task-phase-elapsed-0").assertDoesNotExist()
        compose.onNodeWithText("处理中").assertDoesNotExist()
    }

    @Test fun pendingTaskDoesNotTreatItsLastOldAttemptAsCurrentOrKeepTiming() {
        val old = ImageGenerationAttempt(startedAt = started - 30_000, phases = listOf(
            phase(ImageGenerationPhase.Requesting, started - 30_000)), error = "previous attempt timed out",
            failure = ImageGenerationFailure.GenerationFailed)
        val pending = running().copy(status = GenerationSlotStatus.Pending, sourceImagePath = null,
            trace = ImageGenerationTrace(listOf(old)))
        compose.setContent { MoReadTheme { ImageGenerationTaskDetails(listOf(pending), "0", {}) } }
        compose.onNodeWithText("等待").assertIsDisplayed()
        compose.onNodeWithTag("image-task-elapsed").assertTextEquals("未记录")
        compose.onNodeWithText("处理中").assertDoesNotExist()
        compose.onNodeWithTag("image-task-current-error").assertDoesNotExist()
        compose.onNodeWithTag("image-task-phase-elapsed-0").assertDoesNotExist()
        openDisclosure("image-task-history-toggle")
        compose.onNodeWithTag("secondary-page-list").performScrollToNode(hasTestTag("image-task-history-error"))
        compose.onNodeWithTag("image-task-history-error").assertTextEquals("previous attempt timed out")
        compose.mainClock.advanceTimeBy(5_000)
        compose.onNodeWithTag("image-task-elapsed").assertTextEquals("未记录")
    }

    @Test fun switchingTasksResetsPromptAndHistoryDisclosures() {
        val old = ImageGenerationAttempt(startedAt = started - 4_000,
            endedAt = started - 2_000, error = "old request failure")
        val current = ImageGenerationAttempt(startedAt = started, endedAt = started + 2_000,
            phases = listOf(phase(ImageGenerationPhase.Requesting, end = started + 2_000)))
        val first = running().copy(status = GenerationSlotStatus.Succeeded, sourceImagePath = null,
            trace = ImageGenerationTrace(listOf(old, current)))
        val second = first.copy(id = "1", prompt = "Second picture prompt",
            trace = ImageGenerationTrace(listOf(current)))
        compose.setContent { MoReadTheme { ImageGenerationTaskDetails(listOf(first, second), "0", {}) } }
        openDisclosure("image-task-history-toggle")
        compose.onNodeWithText("old request failure").assertExists()
        openDisclosure("image-task-prompt-toggle")
        compose.onNodeWithTag("image-task-prompt-content").assertExists()
        compose.onNodeWithTag("secondary-page-list").performScrollToIndex(0)
        compose.onNodeWithText("第 2 张").performClick()
        compose.onNodeWithText("old request failure").assertDoesNotExist()
        compose.onNodeWithTag("image-task-prompt-content").assertDoesNotExist()
        compose.onNodeWithTag("secondary-page-list").performScrollToNode(hasTestTag("image-task-prompt-toggle"))
        compose.onNodeWithTag("image-task-prompt-toggle").performClick()
        compose.onNodeWithText("Second picture prompt").assertIsDisplayed()
        compose.onNodeWithTag("secondary-page-list").performScrollToIndex(0)
        compose.onNodeWithText("第 1 张").performClick()
        compose.onNodeWithTag("image-task-prompt-content").assertDoesNotExist()
        compose.onNodeWithText("old request failure").assertDoesNotExist()
    }

    @Test fun preparationOnlyTaskOmitsUnusedGenerationAndSaveStages() {
        val task = running().copy(status = GenerationSlotStatus.Succeeded, sourceImagePath = null,
            trace = ImageGenerationTrace(listOf(ImageGenerationAttempt(startedAt = started,
                endedAt = started + 3_000, phases = listOf(phase(ImageGenerationPhase.Preparing, end = started + 3_000))))))
        compose.setContent { MoReadTheme { ImageGenerationTaskSummary(listOf(task), {}) } }
        compose.onNodeWithTag("image-task-segment-Preparing", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("image-task-segment-Requesting", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("image-task-segment-Persisting", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun resourceFailureKeepsLocalizedReasonInHistoryAfterManualRetry() {
        val failure = ImageGenerationAttempt(startedAt = started, endedAt = started + 1_000,
            phases = listOf(phase(ImageGenerationPhase.Requesting, end = started + 1_000)),
            failure = ImageGenerationFailure.ChannelUnavailable)
        var task by mutableStateOf(running().copy(status = GenerationSlotStatus.Failed,
            sourceImagePath = null, trace = ImageGenerationTrace(listOf(failure))))
        var retries = 0
        compose.setContent { MoReadTheme {
            ImageGenerationTaskDetails(listOf(task), "0", {}, onRetry = {
                retries++
                task = task.copy(status = GenerationSlotStatus.Succeeded,
                    trace = ImageGenerationTrace(task.trace.attempts + ImageGenerationAttempt(
                        startedAt = started + 2_000, endedAt = started + 5_000,
                        phases = listOf(phase(ImageGenerationPhase.Requesting, started + 2_000, started + 5_000)))))
            })
        } }
        val reason = resource(R.string.image_studio_generation_channel_unavailable)
        compose.onNodeWithTag("secondary-page-list").performScrollToNode(hasTestTag("image-task-current-error"))
        compose.onNodeWithTag("image-task-current-error").assertTextEquals(reason)
        assertEquals(0, retries)
        compose.onNodeWithText(resource(R.string.image_task_retry_original)).performClick()
        assertEquals(1, retries)
        compose.onNodeWithTag("image-task-current-error").assertDoesNotExist()
        compose.onNodeWithText(reason).assertDoesNotExist()
        openDisclosure("image-task-history-toggle")
        compose.onNodeWithTag("secondary-page-list").performScrollToNode(hasTestTag("image-task-history-error"))
        compose.onNodeWithTag("image-task-history-error").assertTextEquals(reason).assertIsDisplayed()
        screenshot("details-resource-failure-history")
    }

    @Test fun promptPreparationShowsEveryBudgetIncludingNegativePrompt() {
        val preparation = PromptPreparationReport(
            sourceLength = 9_800,
            plannerInputLimit = 12_000,
            promptLength = 980,
            promptLimit = 1_000,
            negativeLength = 120,
            negativeLimit = 1_000,
            characterPromptLengths = listOf(240, 310),
            characterPromptLimit = 1_000,
            translatedToEnglish = true,
            referenceCount = 2
        )
        val audit = ImageRequestAudit(
            prompt = "misty mountain",
            negative = "text, watermark",
            preparation = preparation
        )
        val task = running().copy(
            status = GenerationSlotStatus.Succeeded,
            sourceImagePath = null,
            trace = ImageGenerationTrace(listOf(ImageGenerationAttempt(
                startedAt = started,
                endedAt = started + 8_000,
                requestAudit = audit
            )))
        )
        compose.setContent { MoReadTheme { ImageGenerationTaskDetails(listOf(task), "0", {}) } }

        openDisclosure("image-task-request-audit")
        compose.onNodeWithTag("secondary-page-list")
            .performScrollToNode(hasTestTag("image-task-negative-budget"))
        compose.onNodeWithTag("image-task-source-budget").assertTextEquals("原文 · 9800 / 12000 字符")
        compose.onNodeWithTag("image-task-positive-budget").assertTextEquals("正向提示词 · 980 / 1000 字符")
        compose.onNodeWithTag("image-task-negative-budget").assertTextEquals("负向提示词 · 120 / 1000 字符")
        compose.onNodeWithTag("image-task-character-budget").assertTextEquals("人物提示词 · 240, 310 / 1000 字符")
        screenshot("details-prompt-preparation")
    }

    @Test fun typedFailuresRenderTheirLocalizedReasonsWithoutRawErrorStrings() {
        val failures = listOf(
            ImageGenerationFailure.NoCompatibleChannel to R.string.image_dispatch_no_compatible_channel,
            ImageGenerationFailure.ChannelUnavailable to R.string.image_studio_generation_channel_unavailable,
            ImageGenerationFailure.GenerationFailed to R.string.image_studio_generation_all_failed)
        var failure by mutableStateOf(failures.first().first)
        compose.setContent { MoReadTheme {
            ImageGenerationTaskDetails(listOf(running().copy(status = GenerationSlotStatus.Failed,
                sourceImagePath = null, trace = ImageGenerationTrace(listOf(ImageGenerationAttempt(
                    startedAt = started, endedAt = started + 1_000, failure = failure))))), "0", {})
        } }
        failures.forEach { (value, message) ->
            compose.runOnIdle { failure = value }
            compose.onNodeWithTag("secondary-page-list").performScrollToNode(hasTestTag("image-task-current-error"))
            compose.onNodeWithTag("image-task-current-error").assertTextEquals(resource(message))
        }
    }

    private fun resource(id: Int) = ApplicationProvider.getApplicationContext<Application>().getString(id)

    private fun openDisclosure(tag: String) {
        compose.onNodeWithTag("secondary-page-list").performScrollToNode(hasTestTag(tag))
        compose.onNodeWithTag(tag).performClick()
    }

    private fun screenshot(name: String) = compose.runOnIdle {
        val view = WindowInspector.getGlobalWindowViews().last { it.isShown && it.width > 0 }
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val file = File("build/outputs/image-progress-visual/$name.png")
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
}
