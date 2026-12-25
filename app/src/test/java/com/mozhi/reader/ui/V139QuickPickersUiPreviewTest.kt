package com.mozhi.reader.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.illustration.vision.InlineArtTweakKind
import com.mozhi.reader.core.illustration.vision.InlineArtTweakPreset
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.illustration.vision.StylePresetStore
import com.mozhi.reader.feature.reader.ReaderArtQuickSheet
import com.mozhi.reader.feature.reader.ReaderPalette
import com.mozhi.reader.feature.reader.ReaderStylePresetPickerSheet
import com.mozhi.reader.feature.reader.ReaderTweakTagPickerSheet
import com.mozhi.reader.feature.reader.engine.ReaderPageImage
import com.mozhi.reader.ui.components.MoReadBackdrop
import com.mozhi.reader.ui.theme.AppearanceSettings
import com.mozhi.reader.ui.theme.MoReadTheme
import com.mozhi.reader.ui.theme.ThemeMode
import java.io.File
import kotlin.math.abs
import org.junit.AfterClass
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V139QuickPickersUiPreviewTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication()

    private fun capture(name: String) {
        compose.waitForIdle()
        Thread.sleep(160)
        compose.waitForIdle()
        compose.runOnIdle {
            val views = WindowInspector.getGlobalWindowViews().filter { it.isShown && it.width > 0 && it.height > 0 }
            val base = views.first()
            val bitmap = Bitmap.createBitmap(base.width, base.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val baseLoc = IntArray(2)
            base.getLocationOnScreen(baseLoc)
            val loc = IntArray(2)
            views.forEach { view ->
                view.getLocationOnScreen(loc)
                canvas.save()
                canvas.translate((loc[0] - baseLoc[0]).toFloat(), (loc[1] - baseLoc[1]).toFloat())
                view.draw(canvas)
                canvas.restore()
            }
            OUT_DIR.mkdirs()
            val file = File(OUT_DIR, "$name.png")
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            assertTrue("Expected non-empty screenshot: ${file.name}", file.length() > 0)
        }
    }

    private fun themed(dark: Boolean, content: @Composable () -> Unit) {
        compose.setContent {
            MoReadTheme(AppearanceSettings(themeMode = if (dark) ThemeMode.DARK else ThemeMode.LIGHT)) {
                MoReadBackdrop { content() }
            }
        }
    }

    private fun readerPalette(dark: Boolean) = ReaderPalette(
        background = if (dark) Color(0xFF151618) else Color(0xFFF6F2EA),
        onBackground = if (dark) Color(0xFFECE8DF) else Color(0xFF23201C),
        muted = if (dark) Color(0xFF9E988E) else Color(0xFF70685D),
        glass = if (dark) Color(0xFF1F2124) else Color(0xFFFFFFFF),
        glassStrong = if (dark) Color(0xFF1D1F22) else Color(0xFFFAF7F2),
        glassBorder = if (dark) Color(0xFF33363A) else Color(0xFFE0D9CC),
        accent = if (dark) Color(0xFFD6B985) else Color(0xFF6B5335),
        accentContainer = if (dark) Color(0xFF332C22) else Color(0xFFE9DFCE),
        onAccent = if (dark) Color(0xFF1A1610) else Color(0xFFFFFFFF),
        scrim = Color.Black.copy(alpha = 0.45f),
        isDark = dark
    )

    private fun assertSingleHorizontalRow(tags: List<String>, groupLabel: String) {
        val bounds = tags.map { tag ->
            val node = compose.onNodeWithTag(tag)
            node.assertIsDisplayed()
            tag to node.getUnclippedBoundsInRoot()
        }
        val baseTop = bounds.first().second.top.value
        val baseBottom = bounds.first().second.bottom.value
        var prevRight = -1f
        bounds.forEach { (tag, rect) ->
            assertTrue(
                "$groupLabel: $tag wrapped onto another row (top=${rect.top}, base=$baseTop)",
                abs(rect.top.value - baseTop) < 1.5f
            )
            assertTrue(
                "$groupLabel: $tag height mismatch (bottom=${rect.bottom}, base=$baseBottom)",
                abs(rect.bottom.value - baseBottom) < 1.5f
            )
            assertTrue(
                "$groupLabel: $tag overlapped previous (left=${rect.left}, prevRight=$prevRight)",
                rect.left.value > prevRight
            )
            prevRight = rect.right.value
        }
    }

    private fun sampleStylePresets(): List<StylePreset> = StylePresetStore.BUILT_IN_PRESETS + StylePreset(
        id = "custom-paper-watercolor",
        name = "纸墨淡彩水彩",
        artistTags = "watercolor illustration, delicate ink lineart, soft wash",
        styleTags = "warm rice paper texture, translucent pigment, serene ambient light",
        negativeTags = "3d render, neon, harsh contrast, text, watermark",
        note = "适合古风日常、庭院慢叙与温润人像氛围",
        boundSize = "832x1216",
        builtIn = false,
        updatedAt = 1_700_000_000_100L
    )

    private fun sampleCompPresets(): List<InlineArtTweakPreset> = listOf(
        InlineArtTweakPreset(
            id = "custom-comp-wide",
            kind = InlineArtTweakKind.COMPOSITION,
            name = "电影宽幅留白",
            instruction = "cinematic widescreen framing, generous negative space, off-center subject",
            builtIn = false,
            updatedAt = 1_700_000_000_201L
        ),
        InlineArtTweakPreset(
            id = "custom-comp-ots",
            kind = InlineArtTweakKind.COMPOSITION,
            name = "过肩对话视角",
            instruction = "over-the-shoulder shot, blurred foreground silhouette, shallow depth of field",
            builtIn = false,
            updatedAt = 1_700_000_000_202L
        )
    )

    private fun sampleExprPresets(): List<InlineArtTweakPreset> = listOf(
        InlineArtTweakPreset(
            id = "custom-expr-wry",
            kind = InlineArtTweakKind.EXPRESSION,
            name = "微醺浅笑",
            instruction = "tipsy gentle smile, soft flushed cheeks, relaxed half-lidded eyes",
            builtIn = false,
            updatedAt = 1_700_000_000_301L
        )
    )

    private fun renderQuickSheet(dark: Boolean, name: String) {
        val art = IllustrationEntity(
            id = 1,
            bookId = 1,
            chapterIndex = 11,
            sourceText = "细雨微凉的长廊下，银发少女手提暖灯回眸，檐角水珠轻落。",
            imagePath = "x.png",
            prompt = "1girl, silver hair, lantern corridor, gentle rain",
            recipeJson = "{}",
            createdAt = 1
        )
        val image = ReaderPageImage(imagePath = "x.png", chapterIndex = 11, charOffset = 0, illustrationId = 1)
        themed(dark) {
            Box(Modifier.fillMaxSize()) {
                ReaderArtQuickSheet(
                    image = image,
                    art = art,
                    palette = readerPalette(dark),
                    onDismiss = {},
                    onQuickEdit = {},
                    onLocate = {},
                    onRemove = { _ -> },
                    onRedrawInPlace = {},
                    onEditInPlace = {},
                    onOpenStudioPolish = {},
                    chapterTitle = "第十二章 · 山河夜色",
                    onOpenOutfitPicker = {},
                    onOpenCompositionPicker = {},
                    onOpenExpressionPicker = {},
                    onOpenStylePicker = {}
                )
            }
        }
        compose.onNodeWithTag("reader-art-quick-viewer").assertDoesNotExist()
        assertSingleHorizontalRow(
            listOf(
                "reader-art-quick-prompt",
                "reader-art-quick-locate",
                "reader-art-open-studio-polish",
                "reader-art-compact-save"
            ),
            "4-cell toolbar"
        )
        val quickLabels = listOf(
            R.string.swarm_art_quick_refine,
            R.string.i18n_cleanup_art_quick_composition,
            R.string.i18n_cleanup_art_quick_expression,
            R.string.i18n_cleanup_art_quick_outfit,
            R.string.i18n_cleanup_art_quick_style
        ).map { app.getString(it) }
        assertSingleHorizontalRow(quickLabels.map { "reader-art-quick-$it" }, "5-button quick row")
        capture(name)
    }

    private fun renderStylePicker(dark: Boolean, name: String) {
        val presets = sampleStylePresets()
        themed(dark) {
            Box(Modifier.fillMaxSize()) {
                ReaderStylePresetPickerSheet(
                    presets = presets,
                    activeStyleId = "builtin-ink-xianxia",
                    palette = readerPalette(dark),
                    busy = false,
                    onDismiss = {},
                    onSelectPreset = {},
                    onAiFreeSwap = {}
                )
            }
        }
        compose.onNodeWithTag("reader-style-preset-picker-sheet").assertIsDisplayed()
        compose.onNodeWithTag("reader-style-preset-builtin-ink-xianxia").assertIsDisplayed()
        compose.onNodeWithTag("reader-style-preset-custom-paper-watercolor").assertExists()
        val aiFreeNode = compose.onNodeWithTag("reader-style-picker-ai-free")
        aiFreeNode.assertIsDisplayed()
        val semantics = aiFreeNode.fetchSemanticsNode()
        val clippedHeightPx = semantics.boundsInRoot.height
        val fullHeightPx = semantics.size.height.toFloat()
        assertTrue(
            "Bottom AI free button appears vertically truncated (clipped=$clippedHeightPx, full=$fullHeightPx)",
            fullHeightPx > 0f && clippedHeightPx >= fullHeightPx - 2f
        )
        val unclipped = aiFreeNode.getUnclippedBoundsInRoot()
        assertTrue(
            "Bottom AI free button extends past 844dp viewport (bottom=${unclipped.bottom})",
            unclipped.bottom.value <= 844.5f && (unclipped.bottom - unclipped.top).value >= 36f
        )
        capture(name)
    }

    private fun renderCompPicker(dark: Boolean, name: String) {
        val customPresets = sampleCompPresets()
        themed(dark) {
            Box(Modifier.fillMaxSize()) {
                ReaderTweakTagPickerSheet(
                    kind = InlineArtTweakKind.COMPOSITION,
                    customPresets = customPresets,
                    palette = readerPalette(dark),
                    busy = false,
                    onDismiss = {},
                    onSelectTag = { _, _ -> },
                    onSubmitCustomNote = {},
                    onFreeRoll = {},
                    onAddCustomPreset = { _, _ -> },
                    onDeleteCustomPreset = {}
                )
            }
        }
        compose.onNodeWithTag("reader-tweak-picker-composition").assertIsDisplayed()
        (0..5).forEach { idx ->
            compose.onNodeWithTag("tweak-default-tag-$idx").assertIsDisplayed()
        }
        customPresets.forEach { preset ->
            compose.onNodeWithTag("tweak-custom-tag-${preset.id}").assertIsDisplayed()
            compose.onNodeWithTag("tweak-preset-delete-${preset.id}").assertIsDisplayed()
        }
        compose.onNodeWithTag("tweak-picker-add-custom").assertIsDisplayed()
        compose.onNodeWithTag("tweak-picker-note-input").assertIsDisplayed()
        compose.onNodeWithTag("tweak-picker-free-roll").assertIsDisplayed()
        capture(name)
    }

    private fun renderExprPickerCustomForm(dark: Boolean, name: String) {
        val customPresets = sampleExprPresets()
        themed(dark) {
            Box(Modifier.fillMaxSize()) {
                ReaderTweakTagPickerSheet(
                    kind = InlineArtTweakKind.EXPRESSION,
                    customPresets = customPresets,
                    palette = readerPalette(dark),
                    busy = false,
                    onDismiss = {},
                    onSelectTag = { _, _ -> },
                    onSubmitCustomNote = {},
                    onFreeRoll = {},
                    onAddCustomPreset = { _, _ -> },
                    onDeleteCustomPreset = {},
                    initialAddFormExpanded = true
                )
            }
        }
        compose.onNodeWithTag("reader-tweak-picker-expression").assertIsDisplayed()
        compose.onNodeWithTag("tweak-default-tag-0").assertIsDisplayed()
        compose.onNodeWithTag("tweak-custom-name-input").assertIsDisplayed()
        compose.onNodeWithTag("tweak-custom-desc-input").assertIsDisplayed()
        compose.onNodeWithTag("tweak-custom-save-btn").assertIsDisplayed()
        compose.onNodeWithTag("tweak-picker-note-input").assertIsDisplayed()
        compose.onNodeWithTag("tweak-picker-free-roll").assertIsDisplayed()
        capture(name)
    }

    @Test fun quickPickers01QuickSheet4CellLight() = renderQuickSheet(false, "01_quick_sheet_4cell_light")
    @Test fun quickPickers02QuickSheet4CellDark() = renderQuickSheet(true, "02_quick_sheet_4cell_dark")
    @Test fun quickPickers03StylePickerLight() = renderStylePicker(false, "03_style_picker_light")
    @Test fun quickPickers04StylePickerDark() = renderStylePicker(true, "04_style_picker_dark")
    @Test fun quickPickers05CompPickerLight() = renderCompPicker(false, "05_comp_picker_light")
    @Test fun quickPickers06CompPickerDark() = renderCompPicker(true, "06_comp_picker_dark")
    @Test fun quickPickers07ExprPickerCustomFormLight() = renderExprPickerCustomForm(false, "07_expr_picker_custom_form_light")
    @Test fun quickPickers08ExprPickerCustomFormDark() = renderExprPickerCustomForm(true, "08_expr_picker_custom_form_dark")

    companion object {
        private val OUT_DIR = File("build/outputs/ui-preview/v139-quick-pickers")

        @JvmStatic @AfterClass fun writeGalleryIndex() {
            val files = OUT_DIR.listFiles { f -> f.extension == "png" }?.sortedBy { it.name }.orEmpty()
            if (files.isEmpty()) return
            val cards = files.joinToString("\n") { f ->
                "<div class='card'><h3>${f.nameWithoutExtension}</h3><img src='${f.name}'/></div>"
            }
            File(OUT_DIR, "index.html").writeText(
                "<!doctype html><html><head><meta charset='utf-8'><title>v1.39 Quick Pickers UI Preview</title>" +
                    "<style>body{font-family:system-ui;background:#f5f1e8;padding:24px}.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(300px,1fr));gap:18px}.card{background:#fff;border-radius:14px;padding:12px;box-shadow:0 2px 10px rgba(0,0,0,.06)}img{width:100%;border-radius:8px}</style>" +
                    "</head><body><h2>MoRead v1.39 · 4-Cell Quick Sheet &amp; Quick Pickers (Light / Dark)</h2><div class='grid'>$cards</div></body></html>"
            )
        }
    }
}
