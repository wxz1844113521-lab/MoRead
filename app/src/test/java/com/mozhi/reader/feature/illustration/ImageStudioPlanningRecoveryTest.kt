package com.mozhi.reader.feature.illustration

import android.app.Application
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.mozhi.reader.ai.media.ImagePlanStatus
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ui.components.MoReadBottomSheet
import com.mozhi.reader.ui.theme.AppearanceSettings
import com.mozhi.reader.ui.theme.MoReadTheme
import com.mozhi.reader.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w412dp-h892dp-mdpi")
class ImageStudioPlanningRecoveryTest {
    @get:Rule val compose = createComposeRule()

    @OptIn(ExperimentalMaterial3Api::class)
    @Test fun planningFailureShowsRecoveryCardWithoutPaidGeneration() {
        var generated = 0
        val state = StudioState(bookId = 1, title = "雪夜行", page = StudioPage.GENERATE,
            loading = false, configured = true, backend = "NovelAI",
            source = "她推开窗，雪落在她的红围巾上。", chapterIndex = 11, count = 2,
            recipe = ImageRecipe(planStatus = ImagePlanStatus.DEGRADED_FALLBACK))
        compose.setContent {
            MoReadTheme(AppearanceSettings(themeMode = ThemeMode.LIGHT)) {
                MoReadBottomSheet({}, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
                    ImageGenerationPanel(state, StudioActions(generate = { generated++ }),
                        Modifier.fillMaxWidth().fillMaxHeight(.9f))
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("planning-recovery-card").assertIsDisplayed()
        assertEquals(0, generated)
    }
}
