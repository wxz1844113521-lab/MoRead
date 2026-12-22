package com.mozhi.reader.feature.reader

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.datastore.ReaderTheme
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.feature.reader.engine.ReaderPageImage
import com.mozhi.reader.ui.theme.AppearanceSettings
import com.mozhi.reader.ui.theme.MoReadTheme
import com.mozhi.reader.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
class QuickPanelActiveTasksChapterTitleTest {
    @get:Rule val compose = createComposeRule()

    private fun task(
        id: String = "task-1",
        chapterIndex: Int = 2,
        status: IllustrationAutomationTask.Status = IllustrationAutomationTask.Status.GENERATING
    ) = IllustrationAutomationTask(
        id = id,
        bookId = 1L,
        chapterIndex = chapterIndex,
        sourceFingerprint = "fp",
        mode = IllustrationAutomationMode.IMMERSIVE,
        origin = IllustrationAutomationTask.Origin.CURRENT,
        status = status,
        createdAt = 1L,
        updatedAt = 1L
    )

    @Test fun activeTasksStripPrefersRealChapterTitleOverIndexPlusOne() {
        val activeTask = task(id = "task-ch2", chapterIndex = 2)
        compose.setContent {
            MoReadTheme(AppearanceSettings(themeMode = ThemeMode.LIGHT)) {
                QuickPanelActiveTasksStrip(
                    tasks = listOf(activeTask),
                    ink = Color.Black,
                    muted = Color.Gray,
                    accent = Color.Blue,
                    surfaceColor = Color.White,
                    hairline = Color.LightGray,
                    onCancelTask = {},
                    chapterTitles = mapOf(2 to "  第2章 · 新人生的第一天  ")
                )
            }
        }
        compose.onNodeWithText("第2章 · 新人生的第一天").assertIsDisplayed()
        compose.onNodeWithText("第 3 章").assertDoesNotExist()
        compose.onNodeWithTag("reader-illustration-cancel-task-task-ch2").assertIsDisplayed()
    }

    @Test fun activeTasksStripFallsBackToOneBasedChapterWhenTitleMissingOrBlank() {
        val missingTask = task(id = "task-missing", chapterIndex = 2)
        val blankTask = task(id = "task-blank", chapterIndex = 4)
        compose.setContent {
            MoReadTheme(AppearanceSettings(themeMode = ThemeMode.LIGHT)) {
                QuickPanelActiveTasksStrip(
                    tasks = listOf(missingTask, blankTask),
                    ink = Color.Black,
                    muted = Color.Gray,
                    accent = Color.Blue,
                    surfaceColor = Color.White,
                    hairline = Color.LightGray,
                    onCancelTask = {},
                    chapterTitles = mapOf(4 to "   ")
                )
            }
        }
        compose.onNodeWithText("第 3 章").assertIsDisplayed()
        compose.onNodeWithText("第 5 章").assertIsDisplayed()
    }

    @Test fun activeTasksStripKeepsCancelButtonVisibleWithLongChapterTitle() {
        val longTitle = "第2章 · 非常非常非常非常非常长的新人生第一天标题用来验证不会挤出取消按钮"
        val activeTask = task(id = "task-long", chapterIndex = 2)
        var cancelledId = ""
        compose.setContent {
            MoReadTheme(AppearanceSettings(themeMode = ThemeMode.LIGHT)) {
                Box(Modifier.width(260.dp)) {
                    QuickPanelActiveTasksStrip(
                        tasks = listOf(activeTask),
                        ink = Color.Black,
                        muted = Color.Gray,
                        accent = Color.Blue,
                        surfaceColor = Color.White,
                        hairline = Color.LightGray,
                        onCancelTask = { cancelledId = it.id },
                        chapterTitles = mapOf(2 to longTitle)
                    )
                }
            }
        }
        val titleBounds = compose.onNodeWithText(longTitle).fetchSemanticsNode().boundsInRoot
        val cancelBounds = compose.onNodeWithTag("reader-illustration-cancel-task-task-long")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        assertTrue("Title must not overlap cancel button", titleBounds.right <= cancelBounds.left + 1f)
        compose.onNodeWithTag("reader-illustration-cancel-task-task-long").performClick()
        compose.runOnIdle { assertEquals("task-long", cancelledId) }
    }

    @Test fun artQuickSheetPrefersRealChapterTitleAndFallsBackWhenBlank() {
        val art = IllustrationEntity(
            id = 10L,
            bookId = 1L,
            chapterIndex = 2,
            charOffset = 20,
            sourceText = "雨檐下她回望玄关灯光",
            prompt = "1girl, silver hair",
            imagePath = "/tmp/viewer-1.png",
            createdByPersonaId = null,
            createdAt = 1000L
        )
        val image = ReaderPageImage(
            imagePath = art.imagePath,
            chapterIndex = 2,
            charOffset = 20,
            illustrationId = art.id,
            sourceOffset = 20
        )
        compose.setContent {
            MoReadTheme(AppearanceSettings(themeMode = ThemeMode.LIGHT)) {
                ReaderArtQuickSheet(
                    image = image,
                    art = art,
                    palette = readerPalette(ReaderTheme.PAPER, systemDark = false),
                    onDismiss = {},
                    onQuickEdit = {},
                    onLocate = {},
                    onRemove = {},
                    chapterTitle = "第2章 · 新人生的第一天"
                )
            }
        }
        compose.onNodeWithText("插图操作 · 第2章 · 新人生的第一天").assertIsDisplayed()
        compose.onNodeWithText("插图操作 · 第 3 章").assertDoesNotExist()
    }

    @Test fun artQuickSheetFallsBackToIndexPlusOneWhenChapterTitleBlank() {
        val art = IllustrationEntity(
            id = 11L,
            bookId = 1L,
            chapterIndex = 2,
            charOffset = 20,
            sourceText = "雨檐下她回望玄关灯光",
            prompt = "1girl, silver hair",
            imagePath = "/tmp/viewer-2.png",
            createdByPersonaId = null,
            createdAt = 1000L
        )
        val image = ReaderPageImage(
            imagePath = art.imagePath,
            chapterIndex = 2,
            charOffset = 20,
            illustrationId = art.id,
            sourceOffset = 20
        )
        compose.setContent {
            MoReadTheme(AppearanceSettings(themeMode = ThemeMode.LIGHT)) {
                ReaderArtQuickSheet(
                    image = image,
                    art = art,
                    palette = readerPalette(ReaderTheme.PAPER, systemDark = false),
                    onDismiss = {},
                    onQuickEdit = {},
                    onLocate = {},
                    onRemove = {},
                    chapterTitle = "  "
                )
            }
        }
        compose.onNodeWithText("插图操作 · 第 3 章").assertIsDisplayed()
    }
}
