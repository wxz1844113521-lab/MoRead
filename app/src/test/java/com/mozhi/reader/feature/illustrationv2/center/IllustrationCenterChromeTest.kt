package com.mozhi.reader.feature.illustrationv2.center

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 智绘中心外壳：4 个内容 Tab + 右上角齿轮「本书设置」。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w412dp-h1600dp-mdpi")
class IllustrationCenterChromeTest {
    @get:Rule val compose = createComposeRule()

    @Suppress("unused")
    private val context: Application = ApplicationProvider.getApplicationContext()

    @Test fun tabBarShowsFourContentTabsAndNoSettingsTab() {
        compose.setContent { MaterialTheme { Surface { CenterTabBar(IllustrationCenterSection.CREATE) {} } } }

        listOf("create", "gallery", "characters", "lore").forEach { route ->
            compose.onNodeWithTag("center-tab-$route").assertIsDisplayed()
        }
        compose.onNodeWithTag("center-tab-settings").assertDoesNotExist()
    }

    @Test fun gearIsOnlyShownForARealBookAndOpensBookSettings() {
        var opened = 0
        compose.setContent {
            MaterialTheme {
                Surface {
                    CenterTopBar(
                        IllustrationCenterState(
                            ready = true, bookId = 7L, chapterIndex = 2,
                            bookTitle = "山河故人", chapterTitle = "第三章"
                        ),
                        onBack = {},
                        onOpenBookSettings = { opened++ }
                    )
                }
            }
        }

        compose.onNodeWithTag("center-open-book-settings").assertIsDisplayed().performClick()
        assertEquals(1, opened)
    }

    @Test fun gearIsHiddenWithoutABook() {
        compose.setContent {
            MaterialTheme {
                Surface {
                    CenterTopBar(IllustrationCenterState(ready = true), onBack = {}, onOpenBookSettings = {})
                }
            }
        }

        compose.onNodeWithTag("center-open-book-settings").assertDoesNotExist()
    }
}