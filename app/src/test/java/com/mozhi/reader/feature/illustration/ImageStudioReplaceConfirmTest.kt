package com.mozhi.reader.feature.illustration

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.inspector.WindowInspector
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.imageDecoderEnabled
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.ui.components.MoReadBottomSheet
import com.mozhi.reader.ui.theme.AppearanceSettings
import com.mozhi.reader.ui.theme.MoReadTheme
import com.mozhi.reader.ui.theme.ThemeMode
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = ReplaceConfirmApplication::class, qualifiers = "zh-rCN-w412dp-h892dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImageStudioReplaceConfirmTest {
    @get:Rule val compose = createComposeRule()

    private lateinit var imageLoader: ImageLoader
    private lateinit var original: IllustrationEntity
    private lateinit var fresh: IllustrationEntity

    @Before fun setUpImages() {
        val application = ApplicationProvider.getApplicationContext<Application>()
        imageLoader = ImageLoader.Builder(application).imageDecoderEnabled(false).build()
        SingletonImageLoader.setUnsafe(imageLoader)
        val oldFile = fixture("old-gate.png", Color.rgb(31, 55, 82), Color.rgb(205, 226, 240))
        val newFile = fixture("new-gate.png", Color.rgb(74, 38, 60), Color.rgb(248, 201, 167))
        original = IllustrationEntity(
            id = 5, bookId = 1, chapterIndex = 2, charOffset = 40,
            sourceText = "她推开门，雪落在肩上。", prompt = "old rainy gate",
            imagePath = oldFile.absolutePath, createdAt = 1
        )
        fresh = IllustrationEntity(
            id = 0, bookId = 1, chapterIndex = 2, charOffset = 40,
            sourceText = original.sourceText, prompt = "new rainy gate",
            imagePath = newFile.absolutePath, createdAt = 2
        )
    }

    @After fun closeImageLoader() {
        SingletonImageLoader.reset()
        imageLoader.shutdown()
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Test fun replacingInBookImageRequiresSideBySideConfirmation() {
        var kept = 0
        val state = StudioState(
            bookId = 1, title = "雪夜行", page = StudioPage.GENERATE,
            loading = false, configured = true, backend = "NovelAI",
            source = original.sourceText, chapterIndex = 2, count = 1,
            replaceIllustration = original, candidates = listOf(fresh), selectedCandidate = 0,
            recipe = ImageRecipe()
        )
        compose.setContent {
            MoReadTheme(AppearanceSettings(themeMode = ThemeMode.LIGHT)) {
                MoReadBottomSheet({}, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
                    ImageGenerationPanel(state, StudioActions(keep = { kept++ }),
                        Modifier.fillMaxWidth().fillMaxHeight(.9f))
                }
            }
        }
        compose.waitForIdle()

        // 底部主按钮不是「直接保存」，而是先进入对比确认。
        compose.onNodeWithText("替换正文图").assertIsDisplayed().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("替换正文插图？").assertIsDisplayed()
        compose.onNodeWithText("原图").assertIsDisplayed()
        compose.onNodeWithText("新图").assertIsDisplayed()
        compose.onNodeWithContentDescription("原图").assertIsDisplayed()
        compose.onNodeWithContentDescription("新图").assertIsDisplayed()
        // 只有确认后才会真正调用替换。
        assertEquals(0, kept)
        compose.runOnIdle {
            val view = WindowInspector.getGlobalWindowViews().last { it.isShown && it.width > 0 }
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            val file = File("build/outputs/image-pipeline-visual/replace-in-book-confirm.png")
            file.parentFile?.mkdirs()
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
        compose.onNodeWithTag("replace-confirm").performClick()
        compose.waitForIdle()
        assertEquals(1, kept)
    }

    private fun fixture(name: String, sky: Int, light: Int): File {
        val application = ApplicationProvider.getApplicationContext<Application>()
        val file = File(application.cacheDir, name)
        val bitmap = Bitmap.createBitmap(320, 220, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(sky)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = light
        canvas.drawRect(80f, 62f, 220f, 220f, paint)
        paint.color = Color.rgb(19, 26, 35)
        canvas.drawRect(144f, 112f, 196f, 220f, paint)
        paint.color = Color.WHITE
        listOf(28f to 32f, 270f to 45f, 248f to 168f, 46f to 188f, 140f to 26f)
            .forEach { (x, y) -> canvas.drawCircle(x, y, 4f, paint) }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        return file
    }
}

class ReplaceConfirmApplication : Application(), SingletonImageLoader.Factory {
    override fun newImageLoader(context: android.content.Context): ImageLoader =
        ImageLoader.Builder(context).imageDecoderEnabled(false).build()
}
