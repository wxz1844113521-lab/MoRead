package com.mozhi.reader.feature.illustrationautomation

import android.app.Application
import android.app.Notification
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN")
class IllustrationAutomationNotificationTitleTest {
    private val context: Application
        get() = ApplicationProvider.getApplicationContext()

    private fun notificationText(state: AutomationForegroundState): String {
        val info = IllustrationAutomationNotification.buildForegroundInfo(context, state)
        return info.notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
    }

    @Test fun usesRealChapterTitleAcrossStages() {
        assertEquals(
            "第2章 · 新人生的第一天 · 正在准备",
            notificationText(
                AutomationForegroundState(
                    chapterIndex = 2,
                    stage = AutomationForegroundStage.PREPARING,
                    chapterTitle = "  第2章 · 新人生的第一天  "
                )
            )
        )
        assertEquals(
            "第2章 · 新人生的第一天 · 正在分析场景",
            notificationText(
                AutomationForegroundState(
                    chapterIndex = 2,
                    stage = AutomationForegroundStage.ANALYZING,
                    chapterTitle = "第2章 · 新人生的第一天"
                )
            )
        )
        assertEquals(
            "第2章 · 新人生的第一天 · 正在生图 1/3",
            notificationText(
                AutomationForegroundState(
                    chapterIndex = 2,
                    stage = AutomationForegroundStage.GENERATING,
                    generated = 1,
                    expected = 3,
                    chapterTitle = "第2章 · 新人生的第一天"
                )
            )
        )
    }

    @Test fun fallsBackToOneBasedChapterWhenTitleBlank() {
        assertEquals(
            "第 3 章 · 正在准备",
            notificationText(
                AutomationForegroundState(
                    chapterIndex = 2,
                    stage = AutomationForegroundStage.PREPARING,
                    chapterTitle = "   "
                )
            )
        )
        assertEquals(
            "第 3 章 · 正在分析场景",
            notificationText(
                AutomationForegroundState(
                    chapterIndex = 2,
                    stage = AutomationForegroundStage.ANALYZING
                )
            )
        )
        assertEquals(
            "第 3 章 · 正在生图 2/4",
            notificationText(
                AutomationForegroundState(
                    chapterIndex = 2,
                    stage = AutomationForegroundStage.GENERATING,
                    generated = 2,
                    expected = 4
                )
            )
        )
    }
}
