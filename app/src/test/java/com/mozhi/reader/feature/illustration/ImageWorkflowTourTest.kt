package com.mozhi.reader.feature.illustration

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.filter
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.compose.ui.unit.dp
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.core.database.entity.ImageStyleTemplateEntity
import com.mozhi.reader.core.media.ImageApiPreset
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageCategoryModels
import com.mozhi.reader.core.media.ImageModelCategory
import com.mozhi.reader.core.media.ImageProviderProfile
import com.mozhi.reader.ai.media.ImageRecipeCodec
import com.mozhi.reader.feature.reader.ReaderImageDockButton
import com.mozhi.reader.feature.reader.ReaderPalette
import com.mozhi.reader.ui.theme.MoReadTheme
import java.io.File
import kotlinx.serialization.encodeToString
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w411dp-h891dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImageWorkflowTourTest {
    @get:Rule val compose = createComposeRule()
    private val models = listOf(
        ImageApiPreset("nai", "NovelAI 主渠道", ImageApiProvider.NOVELAI,
            ImageProviderProfile(model = "nai-diffusion-4-5-full")),
        ImageApiPreset("relay", "备用中转 · 速度优先", ImageApiProvider.NOVELAI,
            ImageProviderProfile(model = "nai-diffusion-4-5-full")))

    @Test fun schemePickerShowsModelsAndUnifiedPresets() {
        val saved = StyleSpec(natural = "水彩晕染，柔和纸张质感", tags = "white robe, silver sash",
            negative = "blurry, extra people", referenceIds = listOf("ref-1"))
        compose.setContent { MoReadTheme { ImageSchemePicker(
            StudioState(apiPresets = models, bookId = 1, promptDirty = true,
                categoryModels = ImageCategoryModels(mapOf(ImageModelCategory.CG to "nai")),
                styleTemplates = listOf(ImageStyleTemplateEntity("legacy", "我的水彩方案",
                    ImageRecipeCodec.json.encodeToString(saved), 1))),
            {}, {}, initialSection = 1) } }
        compose.waitForIdle()
        screenshot("scheme-picker")
    }

    @Test fun categoryDefaultModelDialogIsPerCategory() {
        compose.setContent { MoReadTheme { LazyColumn(Modifier.width(411.dp)) {
            workshopHome(StudioState(loading = false, apiPresets = models,
                books = listOf(StudioBookChoice(1, "雪夜行")),
                categoryModels = ImageCategoryModels(mapOf(ImageModelCategory.SPRITE to "nai"))),
                StudioActions()) { _, _ -> }
        } } }
        screenshot("workshop-home-books")
        compose.onNodeWithText("人物立绘").performClick()
        compose.onNodeWithText("分类默认模型").performClick()
        compose.waitForIdle()
        screenshot("category-model-dialog")
    }

    @Test fun readerDockLongPressShowsWordAndParagraphModes() {
        val palette = ReaderPalette(Color(0xFFF7F3EA), Color(0xFF33302C), Color(0xFF8C8780),
            Color(0xFFFDFBF5), Color(0xFFF2EDE3), Color(0x1F000000), Color(0xFF6D4C41),
            Color(0xFFE7DED0), Color.White, Color(0x66000000), false)
        compose.setContent { MoReadTheme {
            Box(Modifier.fillMaxSize().background(palette.background)) {
                Column(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    repeat(9) {
                        Text("她推开窗，雪落在红围巾上，也落在楼下那人的肩头。" +
                            "苏晚低头看了很久，才认出那是三年前送她伞的人。",
                            style = MaterialTheme.typography.bodyLarge, color = palette.onBackground)
                    }
                }
                Row(Modifier.align(Alignment.BottomCenter).width(411.dp).padding(16.dp),
                    horizontalArrangement = Arrangement.End) {
                    ReaderImageDockButton(palette, false, {}, {}, Modifier.width(64.dp))
                }
            }
        } }
        compose.onNodeWithText("生图").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("选字").assertIsDisplayed()
        compose.onNodeWithText("选段").assertIsDisplayed()
        screenshot("reader-dock-menu")
    }

    @Test fun builtinPresetMenuOffersEditAndDelete() {
        compose.setContent { MoReadTheme { LazyColumn(Modifier.width(411.dp)) {
            stylePage(StudioState(loading = false), StudioActions())
        } } }
        compose.onNodeWithTag("style-builtin-watercolor").onChildren()
            .filter(hasContentDescription("更多操作")).onFirst().performClick()
        compose.onNodeWithText("编辑生图预设").assertIsDisplayed()
        compose.onNodeWithText("删除画风").assertIsDisplayed()
        screenshot("builtin-presets")
    }

    private fun screenshot(name: String) = compose.runOnIdle {
        val view = WindowInspector.getGlobalWindowViews().last { it.isShown && it.width > 0 }
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val file = File("build/outputs/image-workflow-tour-visual/$name.png")
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
}
