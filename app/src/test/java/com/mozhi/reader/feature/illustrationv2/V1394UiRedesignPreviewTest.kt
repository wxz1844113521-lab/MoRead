package com.mozhi.reader.feature.illustrationv2

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.inspector.WindowInspector
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.mozhi.reader.ai.media.PromptBreakdown
import com.mozhi.reader.core.characteranalysis.CharacterRole
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.database.entity.NovelWorkbenchCharacterEntity
import com.mozhi.reader.core.datastore.ReaderTheme
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.vision.StoryLookPatch
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.feature.illustrationv2.center.IllustrationRecipeBarState
import com.mozhi.reader.feature.illustrationv2.center.MinimalCharacterCard
import com.mozhi.reader.feature.reader.QuickPanelShotItem
import com.mozhi.reader.feature.reader.QuickPanelShotStatus
import com.mozhi.reader.feature.reader.ReaderArtQuickSheet
import com.mozhi.reader.feature.reader.ReaderIllustrationQuickPanelContent
import com.mozhi.reader.feature.reader.ReaderIllustrationViewerContent
import com.mozhi.reader.feature.reader.ReaderIllustrationViewerPlan
import com.mozhi.reader.feature.reader.ReaderIllustrationViewerSlot
import com.mozhi.reader.feature.reader.ReaderPromptDetailDialogContent
import com.mozhi.reader.feature.reader.engine.ReaderPageImage
import com.mozhi.reader.feature.reader.readerPalette
import com.mozhi.reader.ui.components.MoReadBackdrop
import com.mozhi.reader.ui.theme.AppearanceSettings
import com.mozhi.reader.ui.theme.MoReadTheme
import com.mozhi.reader.ui.theme.ThemeMode
import java.io.File
import org.junit.AfterClass
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V1394UiRedesignPreviewTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()

    private fun writePreviewImage(name: String, top: Int, bottom: Int, accent: Int, w: Int = 240, h: Int = 340): String {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply {
            shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), top, bottom, Shader.TileMode.CLAMP)
        })
        c.drawCircle(w * 0.62f, h * 0.34f, w * 0.16f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent })
        c.drawRect(0f, h * 0.72f, w.toFloat(), h.toFloat(), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x331E1C18 })
        return File(tmp.root, "$name.png").also { out ->
            out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 95, it) }
            bmp.recycle()
        }.absolutePath
    }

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

    private fun renderQuickPanel(dark: Boolean) {
        val thumb1 = writePreviewImage("qp-1", 0xFF3E3530.toInt(), 0xFFDCC3A1.toInt(), 0x99FFF3D6.toInt(), 160, 210)
        val thumb2 = writePreviewImage("qp-2", 0xFF283445.toInt(), 0xFF8AA1B8.toInt(), 0x88FFE6B3.toInt(), 160, 210)
        val shots = listOf(
            QuickPanelShotItem("s1", 0, QuickPanelShotStatus.ADOPTED, "雨檐下纱雾回望玄关暖灯，银发微湿", imagePath = thumb1),
            QuickPanelShotItem("s2", 1, QuickPanelShotStatus.CANDIDATE, "床头灯柔光映着攥紧衣角的指尖", imagePath = thumb2),
            QuickPanelShotItem("s3", 2, QuickPanelShotStatus.FAILED, "雨夜长街远景与湿润青石倒影", error = "HTTP 502")
        )
        themed(dark) {
            val palette = readerPalette(if (dark) ReaderTheme.DARK else ReaderTheme.PAPER, dark)
            Box(Modifier.fillMaxSize().background(palette.background)) {
                Surface(
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                    color = palette.glassStrong,
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                ) {
                    ReaderIllustrationQuickPanelContent(
                        chapterTitle = "第13章 不要走",
                        artEmbedded = true,
                        policy = IllustrationAutomationPolicy(mode = IllustrationAutomationMode.IMMERSIVE, preGenerateChapters = 3, immersiveAuthorized = true),
                        stylePresets = listOf(StylePreset("anime", "日式轻小说柔光")),
                        activeStyleId = "anime",
                        palette = palette,
                        recipeState = IllustrationRecipeBarState(isStPresetMode = true, styleName = "日式轻小说柔光", schemeName = "NovelAI4.5", characterCount = 2),
                        liveShots = shots,
                        maxShotsPerChapter = 4
                    )
                }
            }
        }
        capture(if (dark) "01-quick-panel-v1394-dark" else "01-quick-panel-v1394-light")
    }

    private fun renderPromptDialog(dark: Boolean) {
        val breakdown = PromptBreakdown(
            scenePrompt = "over-the-shoulder, rainy balcony, warm bedside lantern glow, wet cobblestone street below, dramatic depth of field",
            characterPrompts = listOf("1girl, silver hair, blue eyes, slight blush, glancing back over shoulder"),
            stylePrefix = "masterpiece, best quality, 3::artist:foo::, watercolor, very aesthetic",
            negativePrompt = "lowres, worst quality, bad anatomy, extra digits, watermark",
            modelLabel = "NovelAI 4.5",
            sizeLabel = "832x1216",
            seedLabel = "20261222"
        )
        themed(dark) {
            Box(Modifier.fillMaxSize()) {
                ReaderPromptDetailDialogContent(
                    breakdown = breakdown,
                    translations = mapOf(
                        "scene" to "过肩视角，雨夜阳台，温暖的床头提灯光晕，脚下是湿润的青石板街，富有戏剧张力的景深",
                        "char-0" to "一名少女，银色长发，蓝色眼瞳，脸颊微红，回头过肩望向身后"
                    )
                )
            }
        }
        capture(if (dark) "02-prompt-dialog-v1394-dark" else "02-prompt-dialog-v1394-light")
    }

    private fun renderFullscreenViewer(dark: Boolean) {
        val img = writePreviewImage("viewer-hero", 0xFF2B2420.toInt(), 0xFFC79B71.toInt(), 0xBBFFF0CC.toInt(), 540, 820)
        val plan = ReaderIllustrationViewerPlan(
            paths = listOf(img, img),
            initialIndex = 1,
            slots = listOf(
                ReaderIllustrationViewerSlot("g1", "v1", 0, 2),
                ReaderIllustrationViewerSlot("g1", "v2", 1, 2)
            )
        )
        themed(dark) {
            ReaderIllustrationViewerContent(plan = plan, initialChromeVisible = true)
        }
        capture(if (dark) "03-fullscreen-viewer-v1394-dark" else "03-fullscreen-viewer-v1394-light")
    }

    private fun renderMinimalCharacterPage(dark: Boolean) {
        themed(dark) {
            Column(
                Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "有 2 条待确认角色建议 · 点击查看",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
                MinimalCharacterCard(
                    character = NovelWorkbenchCharacterEntity(
                        bookId = 7L, characterKey = "sagiri", name = "纱雾",
                        appearance = "银白色长发，蓝宝石般眼瞳，肌肤白皙，神情略带羞怯",
                        appearanceLocked = true, confirmed = true, updatedAt = 10L
                    ),
                    role = CharacterRole.PROTAGONIST,
                    storyLook = StoryLookPatch("sagiri", note = "发梢微湿")
                )
                MinimalCharacterCard(
                    character = NovelWorkbenchCharacterEntity(
                        bookId = 7L, characterKey = "hime7", name = "姬七",
                        appearance = "黑色短发，温和沉稳的黑瞳，身形清瘦",
                        appearanceLocked = false, confirmed = true, updatedAt = 9L
                    ),
                    role = CharacterRole.SUPPORTING
                )
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "次要与未完善角色 (3)",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
            }
        }
        capture(if (dark) "04-character-minimal-v1394-dark" else "04-character-minimal-v1394-light")
    }

    private fun renderViewerQuickSheet(dark: Boolean) {
        val img = writePreviewImage("viewer-sheet-hero", 0xFF2B2420.toInt(), 0xFFC79B71.toInt(), 0xBBFFF0CC.toInt(), 540, 820)
        val plan = ReaderIllustrationViewerPlan(
            paths = listOf(img, img),
            initialIndex = 1,
            slots = listOf(
                ReaderIllustrationViewerSlot("g1", "v1", 0, 2),
                ReaderIllustrationViewerSlot("g1", "v2", 1, 2)
            )
        )
        val art = IllustrationEntity(
            id = 2L,
            bookId = 7L,
            chapterIndex = 12,
            charOffset = 40,
            sourceText = "雨檐下纱雾回望玄关暖灯，银发微湿",
            prompt = "1girl, silver hair, warm doorway light, rainy night",
            imagePath = img,
            createdByPersonaId = null,
            createdAt = 1000L
        )
        val pageImage = ReaderPageImage(
            imagePath = img,
            chapterIndex = 12,
            charOffset = 40,
            illustrationId = art.id,
            sourceOffset = 40
        )
        themed(dark) {
            val palette = readerPalette(if (dark) ReaderTheme.DARK else ReaderTheme.PAPER, dark)
            Box(Modifier.fillMaxSize()) {
                ReaderIllustrationViewerContent(plan = plan, initialChromeVisible = true, redrawingIds = setOf("v2"))
                ReaderArtQuickSheet(
                    image = pageImage,
                    art = art,
                    palette = palette,
                    onDismiss = {},
                    onOpenViewer = null,
                    onQuickEdit = {},
                    onLocate = {},
                    onRemove = {},
                    onSetCover = {},
                    onRedrawInPlace = {},
                    onEditInPlace = {},
                    onOpenStudioPolish = {}
                )
            }
        }
        capture(if (dark) "05-viewer-quick-sheet-v1397-dark" else "05-viewer-quick-sheet-v1397-light")
    }

    @Test fun render01QuickPanelLight() = renderQuickPanel(false)
    @Test fun render01QuickPanelDark() = renderQuickPanel(true)
    @Test fun render02PromptDialogLight() = renderPromptDialog(false)
    @Test fun render02PromptDialogDark() = renderPromptDialog(true)
    @Test fun render03ViewerLight() = renderFullscreenViewer(false)
    @Test fun render03ViewerDark() = renderFullscreenViewer(true)
    @Test fun render04CharacterLight() = renderMinimalCharacterPage(false)
    @Test fun render04CharacterDark() = renderMinimalCharacterPage(true)
    @Test fun render05ViewerQuickSheetLight() = renderViewerQuickSheet(false)
    @Test fun render05ViewerQuickSheetDark() = renderViewerQuickSheet(true)

    companion object {
        private val OUT_DIR = File("build/outputs/ui-preview/v1394")
        private val SCREENS = listOf(
            "01-quick-panel-v1394" to "01 · 新版「本章配图」快捷面板（首屏直达分镜）",
            "02-prompt-dialog-v1394" to "02 · 分类提示词 + 自动中文翻译弹窗",
            "03-fullscreen-viewer-v1394" to "03 · 沉浸纯黑全屏插图查看器",
            "04-character-minimal-v1394" to "04 · 精简版「角色档案」页",
            "05-viewer-quick-sheet-v1397" to "05 · 全屏长按「插图操作」底部抽屉（隐藏全屏格）"
        )
        @JvmStatic @AfterClass fun writeHtmlGallery() {
            OUT_DIR.mkdirs()
            val cards = SCREENS.joinToString("\n") { (base, title) ->
                """<section class="screen-card"><h2>$title</h2><div class="pair">""" +
                    """<figure class="shot light"><figcaption>日间 · 纸墨</figcaption><img src="$base-light.png" /></figure>""" +
                    """<figure class="shot dark"><figcaption>夜间 · 墨砚</figcaption><img src="$base-dark.png" /></figure>""" +
                    """</div></section>"""
            }
            File(OUT_DIR, "index.html").writeText(
                """<!DOCTYPE html><html lang="zh-CN"><head><meta charset="UTF-8"/><meta name="viewport" content="width=device-width,initial-scale=1"/><title>MoRead v1.39.4 UI 真渲染画廊</title><style>body{margin:0;background:#f6f2ea;color:#1e1c18;font-family:-apple-system,"Noto Sans CJK SC",sans-serif;padding:24px}.screen-card{background:#fffdf8;border:1px solid rgba(30,28,24,.12);border-radius:18px;padding:18px;margin-bottom:20px}.pair{display:grid;grid-template-columns:repeat(auto-fit,minmax(260px,1fr));gap:16px}img{width:100%;max-width:393px;border-radius:16px;border:1px solid rgba(30,28,24,.12)}</style></head><body><h1>MoRead v1.39.4 真渲染画廊</h1>$cards</body></html>""",
                Charsets.UTF_8
            )
        }
    }
}
