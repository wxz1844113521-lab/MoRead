package com.mozhi.reader.feature.illustrationv2

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import com.mozhi.reader.ai.media.ComicPanelMode
import com.mozhi.reader.feature.illustrationv2.center.IllustrationRecipeBarState
import com.mozhi.reader.feature.reader.ReaderSelectionDirectContent
import com.mozhi.reader.feature.reader.SelectionDirectCharacterChip
import com.mozhi.reader.feature.reader.SelectionDirectDraftConfirmContent
import com.mozhi.reader.feature.reader.SelectionDirectGateMode
import com.mozhi.reader.feature.reader.SelectionDirectSheetState
import com.mozhi.reader.feature.reader.autoComicStrategyWheelOptions
import com.mozhi.reader.ui.components.MoReadBackdrop
import com.mozhi.reader.ui.components.MoReadWheelPickerContent
import com.mozhi.reader.ui.theme.AppearanceSettings
import com.mozhi.reader.ui.theme.MoReadTheme
import com.mozhi.reader.ui.theme.ThemeMode
import java.io.File
import org.junit.AfterClass
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SceneWeaveBatch2UiPreviewTest {
    @get:Rule val compose = createComposeRule()

    private fun capture(name: String) {
        compose.waitForIdle()
        Thread.sleep(200)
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

    private fun sampleSelectionState() = SelectionDirectSheetState(
        excerpt = "细雨落上青石台阶，林晚回眸时，廊灯的光刚好掠过她眼角那颗淡痣。沈砚停在三步之外，指节微紧。",
        recipe = IllustrationRecipeBarState(styleName = "水墨古风", schemeName = "NovelAI V5"),
        characters = listOf(
            SelectionDirectCharacterChip("linwan", "林晚", selected = true),
            SelectionDirectCharacterChip("shenyan", "沈砚", selected = true)
        ),
        gateMode = SelectionDirectGateMode.DRAFT_FIRST,
        panelMode = ComicPanelMode.SINGLE,
        draftConfirmOpen = true,
        draftChineseOverview = "雨夜青石廊下，远景先铺开檐灯微光与湿润石阶。\n\n画面焦点落在林晚微侧的回眸上，银白长发沾着细雨，琥珀色眼眸平静中带着一丝试探，月白色立领长衫被晚风轻轻吹动。\n\n三步外沈砚立于阴影边缘，肩背微绷，指尖无声收紧在袖口里。冷雨青灰与廊灯暖黄形成细腻的明暗反差。",
        draftPositive = "1girl, 1boy, rainy courtyard, lantern light, silver hair, amber eyes, dramatic chiaroscuro",
        draftNegative = "lowres, bad anatomy, text, watermark"
    )

    private fun renderSelectionDirect(dark: Boolean, name: String) {
        themed(dark) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                ReaderSelectionDirectContent(state = sampleSelectionState())
            }
        }
        capture(name)
    }

    private fun renderDraftSingle(dark: Boolean, name: String) {
        themed(dark) {
            SelectionDirectDraftConfirmContent(state = sampleSelectionState())
        }
        capture(name)
    }

    private fun renderDraftMultiPanel(dark: Boolean, name: String) {
        val multi = sampleSelectionState().copy(
            panelMode = ComicPanelMode.THREE_PANEL,
            draftPanelsZh = listOf(
                "远景构图：细雨中的古宅回廊，檐角铜灯在夜风中摇晃，湿润青石反射出淡淡暖光，林晚独站在廊柱旁。",
                "中景反打：林晚撑着油纸伞缓缓回眸，银色长发被雨雾浸湿贴在颊边，左眼角泪痣在微光下若隐若现。",
                "近景特写：沈砚立在三步外的暗处，视线落在她脸上，垂在袖边的手指微微攥紧，气氛骤然紧绷。"
            )
        )
        themed(dark) {
            SelectionDirectDraftConfirmContent(state = multi)
        }
        capture(name)
    }

    private fun renderStrategyWheel(dark: Boolean, name: String) {
        themed(dark) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                MoReadWheelPickerContent(
                    title = androidx.compose.ui.res.stringResource(com.mozhi.reader.R.string.sw2_comic_strategy_title),
                    options = autoComicStrategyWheelOptions(),
                    selectedValue = 1,
                    hint = androidx.compose.ui.res.stringResource(com.mozhi.reader.R.string.sw2_comic_strategy_hint),
                    onDismiss = {},
                    onConfirm = {}
                )
            }
        }
        capture(name)
    }

    @Test fun batch201SelectionDirectLight() = renderSelectionDirect(false, "04_selection_direct_light")
    @Test fun batch201SelectionDirectDark() = renderSelectionDirect(true, "04_selection_direct_dark")
    @Test fun batch202DraftSingleLight() = renderDraftSingle(false, "05_draft_single_light")
    @Test fun batch202DraftSingleDark() = renderDraftSingle(true, "05_draft_single_dark")
    @Test fun batch203DraftMultiPanelLight() = renderDraftMultiPanel(false, "06_draft_multipanel_light")
    @Test fun batch203DraftMultiPanelDark() = renderDraftMultiPanel(true, "06_draft_multipanel_dark")
    @Test fun batch204ComicStrategyWheelLight() = renderStrategyWheel(false, "07_comic_strategy_wheel_light")
    @Test fun batch204ComicStrategyWheelDark() = renderStrategyWheel(true, "07_comic_strategy_wheel_dark")

    companion object {
        private val OUT_DIR = File("build/outputs/ui-preview/sceneweave-batch2")

        @JvmStatic @AfterClass fun writeGalleryIndex() {
            val files = OUT_DIR.listFiles { f -> f.extension == "png" }?.sortedBy { it.name }.orEmpty()
            if (files.isEmpty()) return
            val cards = files.joinToString("\n") { f ->
                "<div class='card'><h3>${f.nameWithoutExtension}</h3><img src='${f.name}'/></div>"
            }
            File(OUT_DIR, "index.html").writeText(
                "<!doctype html><html><head><meta charset='utf-8'><title>SceneWeave Batch 2 UI Preview</title>" +
                    "<style>body{font-family:system-ui;background:#f4f1ea;padding:24px}.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(300px,1fr));gap:18px}.card{background:#fff;border-radius:14px;padding:12px;box-shadow:0 2px 10px rgba(0,0,0,.06)}img{width:100%;border-radius:8px}</style>" +
                    "</head><body><h2>SceneWeave Batch 2 · Light & Dark Preview</h2><div class='grid'>$cards</div></body></html>"
            )
        }
    }
}
