package com.mozhi.reader.feature.illustrationv2

import android.app.Application
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.mozhi.reader.ai.client.AiClientException
import com.mozhi.reader.ai.illustrationv2.shouldRetryTransientShotError
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.datastore.ReaderTheme
import com.mozhi.reader.core.illustration.automation.BookPreGenRunState
import com.mozhi.reader.core.illustration.automation.BookPreGenSessionRegistry
import com.mozhi.reader.core.illustration.automation.ChapterIllustrationLiveProgress
import com.mozhi.reader.core.illustration.automation.ChapterLiveStage
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustration.automation.IllustrationPreGenSettings
import com.mozhi.reader.core.illustration.automation.IllustrationPreGenSettingsStore
import com.mozhi.reader.core.illustration.automation.PreGenPacing
import com.mozhi.reader.core.illustration.automation.PreGenStopReason
import com.mozhi.reader.feature.illustrationautomation.ConsecutiveFailureTracker
import com.mozhi.reader.feature.illustrationautomation.PipelineTaskAction
import com.mozhi.reader.feature.illustrationautomation.effectivePreGenCooldownMillis
import com.mozhi.reader.feature.illustrationautomation.effectivePreGenImageConcurrency
import com.mozhi.reader.feature.illustrationautomation.effectivePreGenPlanningConcurrency
import com.mozhi.reader.feature.illustrationautomation.isDailyLimitReached
import com.mozhi.reader.feature.illustrationautomation.runAutomationPipeline
import com.mozhi.reader.feature.reader.QuickPanelActiveTasksStrip
import com.mozhi.reader.feature.reader.ReaderArtQuickSheet
import com.mozhi.reader.feature.reader.ReaderIllustrationQuickPanelContent
import com.mozhi.reader.feature.reader.engine.ReaderPageImage
import com.mozhi.reader.feature.reader.readerPalette
import com.mozhi.reader.ui.theme.AppearanceSettings
import com.mozhi.reader.ui.theme.MoReadTheme
import com.mozhi.reader.ui.theme.ThemeMode
import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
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
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
class V13911PreGenAndUiPolishTest {
    @get:Rule val compose = createComposeRule()

    @Test fun settingsStoreDefaultsAndNormalizationPersistInMemory() = runBlocking {
        val store = IllustrationPreGenSettingsStore.inMemory()
        val initial = store.current()
        assertEquals(10, initial.chapterCount)
        assertEquals(PreGenPacing.STEADY, initial.pacing)
        assertEquals(50, initial.dailyImageLimit)
        assertTrue(initial.circuitBreakerEnabled)

        store.setChapterCount(IllustrationPreGenSettings.REMAINING_BOOK)
        store.setPacing(PreGenPacing.FAST)
        store.setDailyImageLimit(0)
        store.setCircuitBreakerEnabled(false)
        val updated = store.current()
        assertEquals(IllustrationPreGenSettings.REMAINING_BOOK, updated.chapterCount)
        assertEquals(PreGenPacing.FAST, updated.pacing)
        assertEquals(0, updated.dailyImageLimit)
        assertFalse(updated.circuitBreakerEnabled)
    }

    @Test fun pacingGuardrailMapsSteadyBalancedFastCorrectly() {
        val steady = BookPreGenRunState(active = true, pacing = PreGenPacing.STEADY)
        assertEquals(1, effectivePreGenPlanningConcurrency(2, steady))
        assertEquals(1, effectivePreGenImageConcurrency(4, steady))
        assertEquals(3_500L, effectivePreGenCooldownMillis(0L, steady))

        val balanced = BookPreGenRunState(active = true, pacing = PreGenPacing.BALANCED)
        assertEquals(1, effectivePreGenPlanningConcurrency(2, balanced))
        assertEquals(2, effectivePreGenImageConcurrency(4, balanced))
        assertEquals(1, effectivePreGenImageConcurrency(1, balanced))
        assertEquals(1_500L, effectivePreGenCooldownMillis(0L, balanced))

        val fast = BookPreGenRunState(active = true, pacing = PreGenPacing.FAST)
        assertEquals(2, effectivePreGenPlanningConcurrency(1, fast))
        assertEquals(4, effectivePreGenImageConcurrency(4, fast))
        assertEquals(2, effectivePreGenImageConcurrency(2, fast))
        assertEquals(0L, effectivePreGenCooldownMillis(0L, fast))
    }

    @Test fun dailyLimitStopsLaunchingWithoutFailingChapters() = runBlocking {
        val registry = BookPreGenSessionRegistry()
        registry.start(bookId = 9L, pacing = PreGenPacing.STEADY, dailyImageLimit = 50, circuitBreakerEnabled = true, targetChapters = 3, startChapterIndex = 0)
        val tasks = (0..2).map { idx -> sampleTask(id = "t$idx", bookId = 9L, chapterIndex = idx, status = IllustrationAutomationTask.Status.QUEUED) }.toMutableList()
        val launched = mutableListOf<String>()
        var dailyHitCount = 0
        var usedToday = 50

        runAutomationPipeline(
            bookId = 9L,
            planningConcurrency = 1,
            loadTasks = { tasks.toList() },
            isPolicyEnabled = { true },
            prepareTask = { it },
            disablePolicyIfQueued = {},
            runTask = { task, done ->
                done()
                launched += task.id
                PipelineTaskAction.COMPLETED
            },
            clearLiveProgress = { _, _ -> },
            isDailyLimitReached = { isDailyLimitReached(usedToday, registry.activeConfig(9L)) },
            onDailyLimitReached = {
                dailyHitCount++
                registry.markStopped(9L, PreGenStopReason.STOPPED_BY_DAILY_LIMIT)
            },
            onPipelineEnded = { registry.finishIfActive(it) }
        )

        assertTrue(launched.isEmpty())
        assertEquals(1, dailyHitCount)
        assertEquals(PreGenStopReason.STOPPED_BY_DAILY_LIMIT, registry.stateFor(9L)?.stopReason)
        assertTrue(tasks.none { it.status == IllustrationAutomationTask.Status.FAILED })
    }

    @Test fun circuitBreakerTripsAfterThreeConsecutiveFailuresAndResetsOnSuccess() = runBlocking {
        val tracker = ConsecutiveFailureTracker(3)
        assertFalse(tracker.onFailed())
        assertFalse(tracker.onFailed())
        tracker.onCompleted()
        assertEquals(0, tracker.consecutiveFailures)
        assertFalse(tracker.onFailed())
        assertFalse(tracker.onFailed())
        assertTrue(tracker.onFailed())

        val tasks = (0..4).map { idx -> sampleTask(id = "c$idx", bookId = 11L, chapterIndex = idx, status = IllustrationAutomationTask.Status.QUEUED) }.toMutableList()
        val executed = mutableListOf<String>()
        var trippedReason: String? = null
        val outcomes = mapOf(
            "c0" to false, // fail #1
            "c1" to true,  // success -> reset
            "c2" to false, // fail #1
            "c3" to false, // fail #2
            "c4" to false  // fail #3 -> trip
        )

        runAutomationPipeline(
            bookId = 11L,
            planningConcurrency = 1,
            loadTasks = { tasks.toList() },
            isPolicyEnabled = { true },
            prepareTask = { it },
            disablePolicyIfQueued = {},
            runTask = { task, done ->
                done()
                executed += task.id
                val ok = outcomes[task.id] == true
                val idx = tasks.indexOfFirst { it.id == task.id }
                tasks[idx] = task.copy(
                    status = if (ok) IllustrationAutomationTask.Status.COMPLETED else IllustrationAutomationTask.Status.FAILED,
                    error = if (ok) "" else "err-${task.id}"
                )
                if (ok) PipelineTaskAction.COMPLETED else PipelineTaskAction.SINGLE_CHAPTER_TERMINAL
            },
            clearLiveProgress = { _, _ -> },
            circuitBreakerThreshold = { 3 },
            onCircuitBreakerTripped = { _, detail -> trippedReason = detail },
            isTaskFailed = { id -> tasks.firstOrNull { it.id == id && it.status == IllustrationAutomationTask.Status.FAILED }?.error }
        )

        assertEquals(listOf("c0", "c1", "c2", "c3", "c4"), executed)
        assertEquals("err-c4", trippedReason)
        assertNull(tasks.firstOrNull { it.status == IllustrationAutomationTask.Status.QUEUED })
    }

    @Test fun transientShotRetryOnlyAllowsSafeTransientErrors() {
        assertTrue(shouldRetryTransientShotError(AiClientException.Http(429, "rate limit")))
        assertTrue(shouldRetryTransientShotError(AiClientException.Http(502, "bad gateway")))
        assertTrue(shouldRetryTransientShotError(AiClientException.Http(503, "unavailable")))
        assertTrue(shouldRetryTransientShotError(AiClientException.RateLimited(5L)))
        assertTrue(shouldRetryTransientShotError(AiClientException.Network()))
        assertTrue(shouldRetryTransientShotError(IOException("broken pipe")))

        assertFalse(shouldRetryTransientShotError(AiClientException.Http(504, "gateway timeout")))
        assertFalse(shouldRetryTransientShotError(AiClientException.Timeout()))
        assertFalse(shouldRetryTransientShotError(SocketTimeoutException("read timed out")))
        assertFalse(shouldRetryTransientShotError(AiClientException.Http(400, "bad request")))
        assertFalse(shouldRetryTransientShotError(AiClientException.Http(401, "unauthorized")))
        assertFalse(shouldRetryTransientShotError(AiClientException.Http(403, "forbidden")))
        assertFalse(shouldRetryTransientShotError(AiClientException.InvalidKey(401, "bad key")))
        assertFalse(shouldRetryTransientShotError(AiClientException.ContentFiltered("nsfw")))
        assertFalse(shouldRetryTransientShotError(CancellationException("cancel")))
        assertFalse(shouldRetryTransientShotError(IllegalArgumentException("invalid")))
    }

    @Test fun quickPanelSeparatesRunningFromUnfinishedAndForwardsRetry() {
        val runningTask = sampleTask(id = "run", bookId = 1L, chapterIndex = 3, status = IllustrationAutomationTask.Status.GENERATING)
        val stalePlanned = sampleTask(
            id = "stale", bookId = 1L, chapterIndex = 2,
            status = IllustrationAutomationTask.Status.PLANNED,
            generatedImages = 1, expectedImages = 2
        )
        val failedTask = sampleTask(id = "fail", bookId = 1L, chapterIndex = 4, status = IllustrationAutomationTask.Status.FAILED)
        var retriedChapter = -1
        compose.setContent {
            MoReadTheme(AppearanceSettings(themeMode = ThemeMode.LIGHT)) {
                QuickPanelActiveTasksStrip(
                    tasks = listOf(runningTask, stalePlanned, failedTask),
                    ink = Color.Black,
                    muted = Color.Gray,
                    accent = Color.Blue,
                    surfaceColor = Color.White,
                    hairline = Color.LightGray,
                    onCancelTask = {},
                    bookId = 1L,
                    liveProgressMap = mapOf(
                        (1L to 3) to ChapterIllustrationLiveProgress(
                            bookId = 1L, chapterIndex = 3, stage = ChapterLiveStage.DRAWING,
                            completedImages = 1, totalImages = 3, inFlightImages = 1
                        )
                    ),
                    chapterTitles = mapOf(2 to "第2章 旧残章", 3 to "第3章 进行中", 4 to "第4章 失败章"),
                    nowMsOverride = 5_000L,
                    onRetryChapter = { retriedChapter = it }
                )
            }
        }
        compose.onNodeWithTag("reader-illustration-running-header").assertIsDisplayed()
        compose.onNodeWithTag("reader-illustration-unfinished-header").assertIsDisplayed()
        compose.onNodeWithText("未完成 · 已画 1/2 张").assertIsDisplayed()
        compose.onNodeWithTag("reader-illustration-retry-task-stale").performClick()
        compose.runOnIdle { assertEquals(2, retriedChapter) }
        compose.onNodeWithTag("reader-illustration-retry-task-fail").performClick()
        compose.runOnIdle { assertEquals(4, retriedChapter) }
    }

    @Test fun quickPanelBatchRowRemovesDuplicateAndConfirmsBeforeStarting() {
        val batches = mutableListOf<Int>()
        var dismissed = 0
        compose.setContent {
            MoReadTheme(AppearanceSettings(themeMode = ThemeMode.LIGHT)) {
                ReaderIllustrationQuickPanelContent(
                    chapterTitle = "第十章",
                    artEmbedded = true,
                    onDismiss = { dismissed++ },
                    onStartBatch = { batches += it }
                )
            }
        }
        compose.onNodeWithTag("reader-illustration-batch-section").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("连画 3 章").assertCountEquals(0)
        compose.onNodeWithTag("reader-illustration-batch-next-3").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("reader-illustration-batch-confirm-start").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("reader-illustration-batch-next-5").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("reader-illustration-batch-confirm-start").performClick()
        compose.runOnIdle {
            assertEquals(listOf(3, 5), batches)
            assertEquals(2, dismissed)
        }
    }

    @Test fun artQuickSheetPlacesHighFrequencyInPrimaryToolbar() {
        val art = IllustrationEntity(
            id = 7L, bookId = 1L, chapterIndex = 0, charOffset = 10,
            sourceText = "月色洒落窗台", prompt = "1girl, moonlight",
            imagePath = "/tmp/art.png", createdByPersonaId = null, createdAt = 1L
        )
        val img = ReaderPageImage(art.imagePath, 0, 10, illustrationId = 7L, sourceOffset = 10)
        compose.setContent {
            MoReadTheme(AppearanceSettings(themeMode = ThemeMode.LIGHT)) {
                ReaderArtQuickSheet(
                    image = img, art = art,
                    palette = readerPalette(ReaderTheme.PAPER, systemDark = false),
                    onDismiss = {},
                    onQuickEdit = {}, onLocate = {}, onRemove = {},
                    onSetCover = {}, onOpenStudioPolish = {}
                )
            }
        }
        compose.onNodeWithTag("reader-art-quick-prompt").assertIsDisplayed()
        compose.onNodeWithTag("reader-art-quick-locate").assertIsDisplayed()
        compose.onNodeWithTag("reader-art-open-studio-polish").assertIsDisplayed()
        compose.onNodeWithTag("reader-art-compact-save").assertIsDisplayed()
    }

    private fun sampleTask(
        id: String,
        bookId: Long,
        chapterIndex: Int,
        status: IllustrationAutomationTask.Status,
        generatedImages: Int = 0,
        expectedImages: Int = 0
    ) = IllustrationAutomationTask(
        id = id,
        bookId = bookId,
        chapterIndex = chapterIndex,
        sourceFingerprint = "fp-$id",
        mode = IllustrationAutomationMode.IMMERSIVE,
        origin = IllustrationAutomationTask.Origin.PREGENERATE,
        status = status,
        generatedImages = generatedImages,
        expectedImages = expectedImages,
        createdAt = chapterIndex.toLong(),
        updatedAt = chapterIndex.toLong()
    )
}
