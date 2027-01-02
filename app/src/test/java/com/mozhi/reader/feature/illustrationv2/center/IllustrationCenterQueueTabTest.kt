package com.mozhi.reader.feature.illustrationv2.center

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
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
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IllustrationCenterQueueTabTest {
    @get:Rule val compose = createComposeRule()

    private fun render(content: @Composable () -> Unit) {
        compose.setContent { MoReadTheme { Box(Modifier.fillMaxSize()) { content() } } }
    }

    private fun task(
        id: String,
        chapter: Int,
        status: IllustrationAutomationTask.Status,
        generated: Int = 0,
        expected: Int = 0,
        error: String = "",
        updatedAt: Long = 1L
    ) = IllustrationAutomationTask(
        id = id, bookId = 1L, chapterIndex = chapter, sourceFingerprint = "fp",
        mode = IllustrationAutomationMode.IMMERSIVE,
        origin = IllustrationAutomationTask.Origin.CURRENT,
        status = status, generatedImages = generated, expectedImages = expected,
        error = error, createdAt = 1L, updatedAt = updatedAt
    )

    @Test fun queueHelpersFilterByStatusAndSortActiveReviewThenFailedByChapter() {
        val tasks = listOf(
            task("done", 1, IllustrationAutomationTask.Status.COMPLETED),
            task("cancel", 2, IllustrationAutomationTask.Status.CANCELLED),
            task("planned", 3, IllustrationAutomationTask.Status.PLANNED),
            task("paused", 5, IllustrationAutomationTask.Status.PAUSED),
            task("gen", 4, IllustrationAutomationTask.Status.GENERATING, generated = 2, expected = 4),
            task("failed", 2, IllustrationAutomationTask.Status.FAILED, updatedAt = 8L),
            task("queued", 3, IllustrationAutomationTask.Status.QUEUED)
        )
        val queue = queueTasks(tasks)
        assertEquals(listOf("queued", "gen", "planned", "failed", "paused"), queue.map { it.id })
        assertEquals(5, queueBadgeCount(tasks))
        assertEquals(2, queueActiveCount(tasks))
        assertEquals(2, queueFailedCount(tasks))
        assertEquals(IllustrationQueueGroup.ACTIVE, queueGroup(IllustrationAutomationTask.Status.QUEUED))
        assertEquals(IllustrationQueueGroup.REVIEW, queueGroup(IllustrationAutomationTask.Status.PLANNED))
        assertEquals(IllustrationQueueGroup.FAILED, queueGroup(IllustrationAutomationTask.Status.UNKNOWN_RESULT))
        assertEquals(R.string.v132_queue_status_drawing,
            queueStatusLabelRes(IllustrationAutomationTask.Status.GENERATING))
        assertEquals(R.string.v132_queue_status_planning,
            queueStatusLabelRes(IllustrationAutomationTask.Status.ANALYZING))
        assertEquals(R.string.v132_queue_status_queued,
            queueStatusLabelRes(IllustrationAutomationTask.Status.QUEUED))
        assertEquals(R.string.v146_queue_status_review,
            queueStatusLabelRes(IllustrationAutomationTask.Status.PLANNED))
        assertEquals(R.string.v132_queue_status_failed,
            queueStatusLabelRes(IllustrationAutomationTask.Status.UNKNOWN_RESULT))
    }

    @Test fun queueRendersSummaryGroupsCardsAndDispatchesActions() {
        val tasks = listOf(
            task("gen", 2, IllustrationAutomationTask.Status.GENERATING, generated = 2, expected = 4),
            task("analyze", 3, IllustrationAutomationTask.Status.ANALYZING),
            task("queued", 4, IllustrationAutomationTask.Status.QUEUED),
            task("failed", 2, IllustrationAutomationTask.Status.FAILED, error = "模型超时"),
            task("paused", 5, IllustrationAutomationTask.Status.PAUSED),
            task("done", 1, IllustrationAutomationTask.Status.COMPLETED)
        )
        var retryAll = 0
        var stopAll = 0
        var retriedChapter = -1
        var cancelledId = ""
        render {
            IllustrationCenterQueueContent(
                tasks = tasks,
                chapterTitles = mapOf(2 to "雨夜"),
                onRetryAll = { retryAll++ },
                onStopAll = { stopAll++ },
                onRetryChapter = { retriedChapter = it },
                onCancelTask = { cancelledId = it }
            )
        }
        compose.onNodeWithText("进行中 3").assertIsDisplayed()
        compose.onNodeWithText("失败/待补 2").assertIsDisplayed()
        compose.onNodeWithTag("queue-retry-all").performClick()
        compose.onNodeWithTag("queue-stop-all").performClick()
        compose.runOnIdle {
            assertEquals(1, retryAll)
            assertEquals(1, stopAll)
        }

        val list = compose.onNodeWithTag("queue-list")
        list.performScrollToNode(hasTestTag("queue-task-failed"))
        compose.onNodeWithTag("queue-task-failed").assertExists()
        compose.onNodeWithTag("queue-task-status-gen").assertExists()
        compose.onNodeWithText("2/4 张").assertIsDisplayed()
        compose.onNodeWithText("模型超时").assertIsDisplayed()
        compose.onNodeWithText("绘图中").assertIsDisplayed()
        compose.onNodeWithTag("queue-task-retry-failed").performClick()
        compose.runOnIdle { assertEquals(2, retriedChapter) }
        compose.onNodeWithTag("queue-task-cancel-gen").performClick()
        compose.runOnIdle { assertEquals("gen", cancelledId) }

        list.performScrollToNode(hasTestTag("queue-task-paused"))
        compose.onNodeWithTag("queue-task-status-paused").assertExists()
        compose.onNodeWithTag("queue-task-retry-paused").performClick()
        compose.runOnIdle { assertEquals(5, retriedChapter) }
    }

    @Test fun queueShowsEmptyStateAndDisablesBulkButtons() {
        render {
            IllustrationCenterQueueContent(
                tasks = listOf(task("done", 1, IllustrationAutomationTask.Status.COMPLETED)),
                chapterTitles = emptyMap(),
                onRetryAll = {},
                onStopAll = {},
                onRetryChapter = {},
                onCancelTask = {}
            )
        }
        compose.onNodeWithText("暂无进行中或失败的生图任务").assertIsDisplayed()
        compose.onNodeWithText("进行中 0").assertIsDisplayed()
        compose.onNodeWithText("失败/待补 0").assertIsDisplayed()
        compose.onNodeWithTag("queue-retry-all").assertIsNotEnabled()
        compose.onNodeWithTag("queue-stop-all").assertIsNotEnabled()
    }

    @Test fun segmentedTabsShowQueueBadgeAndSwitchViews() {
        var selected by mutableStateOf(GalleryViewTab.ALL)
        render {
            GallerySegmentedTabs(
                selected = selected,
                queueBadge = 3,
                onSelect = { selected = it }
            )
        }
        compose.onNodeWithText("全部图片").assertIsDisplayed()
        compose.onNodeWithText("按章相册").assertIsDisplayed()
        compose.onNodeWithText("生图队列").assertIsDisplayed()
        compose.onNodeWithTag("gallery-tab-queue-badge", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("3", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("gallery-tab-chapters").performClick()
        compose.runOnIdle { assertEquals(GalleryViewTab.CHAPTERS, selected) }
        compose.onNodeWithTag("gallery-tab-queue").performClick()
        compose.runOnIdle { assertEquals(GalleryViewTab.QUEUE, selected) }
    }

    @Test fun segmentedTabsHideBadgeWhenQueueIsEmpty() {
        render {
            GallerySegmentedTabs(selected = GalleryViewTab.QUEUE, queueBadge = 0, onSelect = {})
        }
        compose.onNodeWithTag("gallery-tab-queue-badge").assertDoesNotExist()
        assertTrue(queueTasks(emptyList()).isEmpty())
        assertFalse(queueBadgeCount(emptyList()) > 0)
    }

    @Test fun queueCardUsesRealChapterTitleWithoutOffsetPrefixAndLocalizesUnknownError() {
        val unknown = task(
            id = "unk",
            chapter = 6,
            status = IllustrationAutomationTask.Status.UNKNOWN_RESULT,
            error = "Request outcome is unknown; a retry will create another preserved session version"
        )
        var cancelledId = ""
        render {
            IllustrationCenterQueueContent(
                tasks = listOf(unknown),
                chapterTitles = mapOf(6 to "第六章 仙人抚我顶"),
                onRetryAll = {},
                onStopAll = {},
                onRetryChapter = {},
                onCancelTask = { cancelledId = it }
            )
        }
        compose.onNodeWithText("第六章 仙人抚我顶").assertIsDisplayed()
        compose.onNodeWithText("第 7 章 · 第六章 仙人抚我顶").assertDoesNotExist()
        compose.onNodeWithText("上次请求结果未确认，重试将保留历史版本并新建一轮").assertIsDisplayed()
        compose.onNodeWithTag("queue-task-cancel-unk").performClick()
        compose.runOnIdle { assertEquals("unk", cancelledId) }
    }
}