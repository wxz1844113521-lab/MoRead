package com.mozhi.reader.feature.illustration

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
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
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w412dp-h892dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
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
        compose.onNodeWithText("生成 2 张").assertIsNotEnabled()
        assertEquals(0, generated)
        compose.runOnIdle {
            val view = WindowInspector.getGlobalWindowViews().last { it.isShown && it.width > 0 }
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            val file = File("build/outputs/image-pipeline-visual/planning-degraded-recovery.png")
            file.parentFile?.mkdirs()
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
    }
}
