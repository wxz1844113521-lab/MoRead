package com.mozhi.reader.feature.illustrationv2.center

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.mozhi.reader.R
import com.mozhi.reader.core.illustrationv2.host.HostChapterContext
import com.mozhi.reader.core.illustrationv2.host.HostScheme
import com.mozhi.reader.feature.illustrationv2.host.IllustrationHostState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ChapterPlanDialogTest {
    @get:Rule val compose = createComposeRule()

    private val context: Application = ApplicationProvider.getApplicationContext()

    @Test fun busyChapterShowsLoadingAndKeepsStartBlockedWithoutChangingOptions() {
        val hostState = IllustrationHostState(chapter = chapter(), schemeId = "scheme", busy = true)
        assertBlocked(hostState, R.string.iv2_center_loading)
    }

    @Test fun missingChapterShowsCurrentErrorAndKeepsStartBlocked() {
        val hostState = IllustrationHostState(error = "章节资料尚未加载", schemeId = "scheme")
        assertBlocked(hostState, text = "章节资料尚未加载")
    }

    @Test fun unreadChapterShowsEmptyReasonAndKeepsStartBlocked() {
        val hostState = IllustrationHostState(chapter = chapter(readableEnd = 0), schemeId = "scheme")
        assertBlocked(hostState, R.string.chapter_plan_empty)
    }

    @Test fun missingSavedSchemeShowsReasonAndKeepsStartBlocked() {
        val hostState = IllustrationHostState(chapter = chapter(schemes = emptyList()), schemeId = "scheme")
        assertBlocked(hostState, R.string.chapter_plan_scheme)
    }

    @Test fun validChapterStartsWithCurrentLimitAndPrepareChoice() {
        val hostState = IllustrationHostState(chapter = chapter(), schemeId = "scheme")
        val limit = mutableStateOf(5)
        val prepare = mutableStateOf(false)
        var starts = 0
        var startedLimit = 0
        var startedPrepare = false
        compose.setContent {
            MaterialTheme {
                Surface {
                    ChapterPlanDialog(
                        state = hostState,
                        limit = limit.value,
                        onLimitChange = { limit.value = it },
                        prepare = prepare.value,
                        onPrepareChange = { prepare.value = it },
                        onDismiss = {},
                        onStart = { selectedLimit, selectedPrepare ->
                            starts++
                            startedLimit = selectedLimit
                            startedPrepare = selectedPrepare
                        }
                    )
                }
            }
        }

        compose.onNodeWithTag("chapter-start").assertIsEnabled()
        compose.onNodeWithTag("chapter-prepare").performClick()
        compose.onNodeWithTag("chapter-start").performClick()

        assertEquals(1, starts)
        assertEquals(5, startedLimit)
        assertEquals(true, startedPrepare)
    }

    private fun assertBlocked(hostState: IllustrationHostState, reason: Int) {
        assertBlocked(hostState, context.getString(reason))
    }

    private fun assertBlocked(hostState: IllustrationHostState, text: String) {
        val limit = mutableStateOf(5)
        val prepare = mutableStateOf(false)
        var starts = 0
        compose.setContent {
            MaterialTheme {
                Surface {
                    ChapterPlanDialog(
                        state = hostState,
                        limit = limit.value,
                        onLimitChange = { limit.value = it },
                        prepare = prepare.value,
                        onPrepareChange = { prepare.value = it },
                        onDismiss = {},
                        onStart = { _, _ -> starts++ }
                    )
                }
            }
        }

        compose.onNodeWithText(text).assertIsDisplayed()
        compose.onNodeWithTag("chapter-start").assertIsNotEnabled()
        assertEquals(5, limit.value)
        assertFalse(prepare.value)
        assertEquals(0, starts)
    }

    private fun chapter(
        readableEnd: Int = 100,
        schemes: List<HostScheme> = listOf(
            HostScheme("scheme", "水彩方案", "nai-diffusion-4-5-full", "832×1216", 28, "k_euler", 6.0f)
        )
    ) = HostChapterContext(
        chapterTitle = "第十章",
        body = "正文".repeat(50),
        readableEnd = readableEnd,
        characters = emptyList(),
        outfits = emptyList(),
        schemes = schemes,
        lore = emptyList(),
        loreWarnings = emptyList(),
        directorName = "Tag 词组风格",
        notices = emptyList()
    )
}
