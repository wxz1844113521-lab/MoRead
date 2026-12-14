package com.mozhi.reader.feature.illustration

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.mozhi.reader.ui.components.MoReadBottomSheet
import com.mozhi.reader.ui.theme.AppearanceSettings
import com.mozhi.reader.ui.theme.MoReadTheme
import com.mozhi.reader.ui.theme.ThemeMode
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 正文选中文字后的轻量生图面板：只保留必要项，打开面板不触发生成或模型规划。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w412dp-h892dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImageStudioReaderPanelVisualTest {
    @get:Rule val compose = createComposeRule()

    private fun liteState() = StudioState(
        bookId = 1, title = "雪夜行", progress = 30, page = StudioPage.GENERATE,
        loading = false, configured = true, backend = "NovelAI",
        source = "她推开窗，雪落在她的红围巾上，也落在楼下那人的肩头。苏晚低头看了很久，才认出那是三年前送她出城的书生。",
        chapterIndex = 11, people = emptyList(), count = 1,
        readerSelection = true, charOffset = 42, anchor = "reader-anchor",
        taskInstruction = "保持雨夜巷口的路灯光，不增加原文没有的人物。"
    )

    @OptIn(ExperimentalMaterial3Api::class)
    private fun sheet(state: () -> StudioState, actions: StudioActions) {
        compose.setContent {
            MoReadTheme(AppearanceSettings(themeMode = ThemeMode.LIGHT)) {
                MoReadBottomSheet({}, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
                    ImageGenerationPanel(state(), actions, Modifier.fillMaxWidth().fillMaxHeight(.9f))
                }
            }
        }
        compose.waitForIdle()
    }

    @Test fun readerSelectionUsesCompactPanelWithoutStudioControls() {
        var generated = 0
        sheet({ liteState() }, StudioActions(generate = { generated++ }))

        compose.onNodeWithText("当前生图：NovelAI").assertIsDisplayed()
        compose.onNodeWithText("她推开窗，雪落在她的红围巾上", substring = true).assertIsDisplayed()
        compose.onNodeWithText("本次要求（可选）").assertIsDisplayed()
        compose.onNodeWithText("生成 1 张").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithText("出场").assertDoesNotExist()
        compose.onNodeWithText("画幅").assertDoesNotExist()
        compose.onNodeWithText("高级").assertDoesNotExist()
        compose.onNodeWithText("选段").assertDoesNotExist()
        assertEquals(0, generated)
        screenshot("reader-lite-panel")
    }

    private fun screenshot(name: String) = compose.runOnIdle {
        val view = WindowInspector.getGlobalWindowViews().last { it.isShown && it.width > 0 }
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val file = File("build/outputs/image-consistency-visual/$name.png")
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
}
