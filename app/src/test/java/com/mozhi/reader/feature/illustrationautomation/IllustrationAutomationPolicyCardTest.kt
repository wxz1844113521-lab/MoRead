package com.mozhi.reader.feature.illustrationautomation

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationDensity
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.ui.theme.MoReadTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IllustrationAutomationPolicyCardTest {
    @get:Rule val compose = createComposeRule()

    private fun render(content: @Composable () -> Unit) {
        compose.setContent { MoReadTheme { Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) { content() } } }
    }

    @Test fun manualDefaultsAndPolicyOptionsReportThroughCallback() {
        render {
            val policy = remember { mutableStateOf(IllustrationAutomationPolicy()) }
            IllustrationAutomationPolicyCard(policy.value, onPolicyChange = { policy.value = it })
        }
        compose.onNodeWithTag("automation-mode-MANUAL").assertIsDisplayed()
        compose.onNodeWithTag("automation-mode-MANUAL").assertIsSelected()
        compose.onNodeWithTag("automation-limit-increase").assertDoesNotExist()
        compose.onNodeWithText("每日图片上限").assertDoesNotExist()
        compose.onNodeWithTag("automation-mode-SMART_ASSISTED").performClick()
        compose.onNodeWithTag("automation-density-RICH").performScrollTo().performClick()
        compose.onNodeWithTag("automation-prefetch-increase").performScrollTo().performClick()
        compose.onNodeWithText("后台任务由 Android 调度，并会在通知栏显示前台进度以尽量保持运行。系统省电、厂商后台限制或进程被结束时，任务仍可能延后或暂停；请在系统设置中允许后台运行。本设置不保证锁屏后持续运行。")
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("automation-mode-SMART_ASSISTED").assertIsSelected()
        compose.onNodeWithTag("automation-density-RICH").assertIsSelected()
    }

    @Test fun immersiveModeNeedsSeparateGenerationAndAdoptionConfirmations() {
        var emitted: IllustrationAutomationPolicy? = null
        render {
            val policy = remember { mutableStateOf(IllustrationAutomationPolicy()) }
            IllustrationAutomationPolicyCard(policy.value, onPolicyChange = {
                emitted = it
                policy.value = it
            })
        }
        compose.onNodeWithTag("automation-mode-IMMERSIVE").performScrollTo().performClick()
        compose.onNodeWithText("继续到自动采用确认").assertIsDisplayed().performClick()
        assertEquals(null, emitted)
        compose.onNodeWithText("授权并启用沉浸模式").assertIsDisplayed()
        compose.onNodeWithText("取消").performClick()
        assertEquals(null, emitted)
        compose.onNodeWithTag("automation-mode-IMMERSIVE").performScrollTo().performClick()
        compose.onNodeWithText("继续到自动采用确认").performClick()
        compose.onNodeWithText("授权并启用沉浸模式").performClick()
        assertEquals(IllustrationAutomationMode.IMMERSIVE, emitted?.mode)
        assertEquals(true, emitted?.immersiveAuthorized)
    }

    @Test fun customDensityShowsAndUpdatesPerChapterTarget() {
        var emitted: IllustrationAutomationPolicy? = null
        render {
            val policy = remember { mutableStateOf(IllustrationAutomationPolicy(density = IllustrationDensity.CUSTOM)) }
            IllustrationAutomationPolicyCard(policy.value, onPolicyChange = {
                emitted = it
                policy.value = it
            })
        }

        compose.onNodeWithTag("automation-density-CUSTOM").assertIsSelected()
        compose.onNodeWithTag("automation-custom-count-increase").performScrollTo().performClick()
        assertEquals(5, emitted?.customImageCount)
        compose.onNodeWithTag("automation-custom-count-decrease").performScrollTo().performClick()
        assertEquals(4, emitted?.customImageCount)
        compose.onNodeWithText("每章目标插图数").performScrollTo().assertIsDisplayed()
    }

    @Test fun showTitleFalseHidesEmbeddedHeading() {
        render {
            IllustrationAutomationPolicyCard(IllustrationAutomationPolicy(), onPolicyChange = {},
                showTitle = false)
        }
        compose.onNodeWithText("章节配图自动化").assertDoesNotExist()
        compose.onNodeWithTag("automation-mode-MANUAL").assertIsDisplayed()
    }

    @Test fun taskProgressShowsChapterCountsAndRequestStatus() {
        val task = IllustrationAutomationTask(
            id = "task-1", bookId = 9L, chapterIndex = 4, sourceFingerprint = "fingerprint",
            mode = IllustrationAutomationMode.AUTO_ILLUSTRATION,
            origin = IllustrationAutomationTask.Origin.CURRENT,
            status = IllustrationAutomationTask.Status.UNKNOWN_RESULT,
            expectedImages = 4, generatedImages = 2, adoptedImages = 1,
            error = "结果未知；重试会创建新版本",
            createdAt = 1L, updatedAt = 2L
        )
        render {
            IllustrationAutomationPolicyCard(
                policy = IllustrationAutomationPolicy(),
                onPolicyChange = {},
                tasks = listOf(task)
            )
        }

        compose.onNodeWithText("第 5 章 · 请求结果未知（可重试）").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("已生成 2 / 4 张 · 已采用 1 张").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("结果未知；重试会创建新版本").performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(sdk = [35], application = Application::class, qualifiers = "en-rUS")
    fun automationFailureCodesAreLocalizedInEnglish() {
        val tasks = listOf(
            taskWithError("auth", "CHAPTER_AUTHORIZATION_MISSING"),
            taskWithError("changed", "CHAPTER_CHANGED"),
            taskWithError("scenes", "NO_VISUAL_SCENES")
        )
        render {
            IllustrationAutomationPolicyCard(
                policy = IllustrationAutomationPolicy(),
                onPolicyChange = {},
                tasks = tasks
            )
        }

        compose.onNodeWithText("The task has no full-chapter authorization snapshot; automatic processing stopped.")
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Chapter text changed; the old task will not be resent automatically.")
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("AI found no suitable illustration scenes in this chapter.")
            .performScrollTo().assertIsDisplayed()
    }

    @Test fun automationFailureCodesAreLocalizedInChinese() {
        val tasks = listOf(
            taskWithError("auth", "CHAPTER_AUTHORIZATION_MISSING"),
            taskWithError("changed", "CHAPTER_CHANGED"),
            taskWithError("scenes", "NO_VISUAL_SCENES")
        )
        render {
            IllustrationAutomationPolicyCard(
                policy = IllustrationAutomationPolicy(),
                onPolicyChange = {},
                tasks = tasks
            )
        }

        compose.onNodeWithText("任务没有完整章节授权快照，已停止自动处理。")
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("章节正文已经变化，旧任务不会自动重发。")
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("AI 判断本章没有适合生成插图的场景。")
            .performScrollTo().assertIsDisplayed()
    }

    private fun taskWithError(id: String, error: String) = IllustrationAutomationTask(
        id = id,
        bookId = 9L,
        chapterIndex = 1,
        sourceFingerprint = "fingerprint-$id",
        mode = IllustrationAutomationMode.AUTO_ILLUSTRATION,
        origin = IllustrationAutomationTask.Origin.CURRENT,
        status = IllustrationAutomationTask.Status.PLANNED,
        error = error,
        createdAt = 1L,
        updatedAt = 2L
    )
}
