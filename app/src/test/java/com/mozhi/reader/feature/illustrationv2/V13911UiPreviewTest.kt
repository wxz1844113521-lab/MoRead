package com.mozhi.reader.feature.illustrationv2

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.inspector.WindowInspector
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.datastore.ReaderTheme
import com.mozhi.reader.core.illustration.automation.ChapterIllustrationLiveProgress
import com.mozhi.reader.core.illustration.automation.ChapterLiveStage
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustration.automation.IllustrationPreGenSettings
import com.mozhi.reader.core.illustration.automation.PreGenPacing
import com.mozhi.reader.core.illustration.automation.PreGenStopReason
import com.mozhi.reader.feature.bookdetail.BookIllustrationPreGenCard
import com.mozhi.reader.feature.bookdetail.BookIllustrationPreGenSheetContent
import com.mozhi.reader.feature.bookdetail.BookIllustrationPreGenUiState
import com.mozhi.reader.feature.bookdetail.PreGenSchemeOption
import com.mozhi.reader.feature.bookdetail.PreGenStPresetOption
import com.mozhi.reader.feature.bookdetail.PreGenStyleOption
import com.mozhi.reader.feature.illustrationv2.center.IllustrationRecipeBarState
import com.mozhi.reader.feature.reader.QuickPanelShotItem
import com.mozhi.reader.feature.reader.QuickPanelShotStatus
import com.mozhi.reader.feature.reader.ReaderArtQuickSheet
import com.mozhi.reader.feature.reader.ReaderIllustrationQuickPanelContent
import com.mozhi.reader.feature.reader.ReaderIllustrationViewerContent
import com.mozhi.reader.feature.reader.ReaderIllustrationViewerPlan
import com.mozhi.reader.feature.reader.ReaderIllustrationViewerSlot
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
class V13911UiPreviewTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()

    private fun writePreviewImage(name: String, top: Int, bottom: Int, accent: Int): String {
        val w = 360
        val h = 520
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply {
            shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), top, bottom, Shader.TileMode.CLAMP)
        })
        c.drawCircle(w * 0.62f, h * 0.34f, w * 0.16f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent })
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

    private fun basePreGenState() = BookIllustrationPreGenUiState(
        bookId = 1L,
        bookTitle = "山河拳谱",
        totalChapters = 698,
        currentChapterIndex = 13,
        currentChapterTitle = "精通拳法，领取筹薪",
        illustratedChapterCount = 12,
        settings = IllustrationPreGenSettings(
            chapterCount = 10,
            pacing = PreGenPacing.BALANCED,
            dailyImageLimit = 50,
            circuitBreakerEnabled = true,
            retryUnfinishedEnabled = true
        ),
        generatedToday = 14,
        availableSchemes = listOf(
            PreGenSchemeOption("s1", "NAI 中转主线", "nai-diffusion-4-5-full", inRotationPool = true),
            PreGenSchemeOption("s2", "NAI 备用节点A", "nai-diffusion-4-5-full", inRotationPool = true),
            PreGenSchemeOption("s3", "NAI 备用节点B", "nai-diffusion-4-5-full", inRotationPool = true)
        ),
        activeSchemeId = "s1",
        activeSchemeName = "NAI 中转主线",
        rotationEnabled = true,
        rotationSchemeCount = 3,
        availableStPresets = listOf(
            PreGenStPresetOption("st1", "pri双核全体验24"),
            PreGenStPresetOption("st2", "GPT 2.6 电影质感")
        ),
        activeStPresetId = "st1",
        activeStPresetName = "pri双核全体验24",
        availableStyles = listOf(
            PreGenStyleOption("builtin-ink-xianxia", "国风玄幻水墨"),
            PreGenStyleOption("builtin-anime-impasto", "日系厚涂")
        ),
        activeStyleId = "builtin-ink-xianxia",
        activeStyleName = "国风玄幻水墨"
    )

    private fun renderPreGenCards(dark: Boolean) {
        val idle = basePreGenState()
        val running = idle.copy(
            isRunning = true,
            activeChapterIndex = 14,
            activeChapterTitle = "演武场比试",
            activeChapterIsDrawing = true,
            activeProgressFraction = 0.6f,
            remainingChapters = 8
        )
        val stopped = idle.copy(
            generatedToday = 50,
            stopReason = PreGenStopReason.STOPPED_BY_DAILY_LIMIT
        )
        val breaker = idle.copy(
            stopReason = PreGenStopReason.STOPPED_BY_CIRCUIT_BREAKER,
            stopError = "HTTP 503 服务暂不可用"
        )
        themed(dark) {
            Column(
                modifier = Modifier.fillMaxSize().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                BookIllustrationPreGenCard(idle, {}, {}, {}, {})
                BookIllustrationPreGenCard(running, {}, {}, {}, {})
                BookIllustrationPreGenCard(stopped, {}, {}, {}, {})
                BookIllustrationPreGenCard(breaker, {}, {}, {}, {})
            }
        }
        capture(if (dark) "01-pregen-cards-v13911-dark" else "01-pregen-cards-v13911-light")
    }

    private fun renderPreGenSheet(dark: Boolean) {
        val state = basePreGenState()
        themed(dark) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                Surface(
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 8.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(top = 18.dp)) {
                        BookIllustrationPreGenSheetContent(
                            state = state,
                            onDismiss = {},
                            onSelectChapterCount = {},
                            onSelectPacing = {},
                            onSelectDailyLimit = {},
                            onToggleCircuitBreaker = {},
                            onStartPreGen = { _, _ -> },
                            onStopPreGen = {}
                        )
                    }
                }
            }
        }
        compose.onNodeWithTag("book-pregen-scheme-row").assertIsDisplayed()
        compose.onNodeWithTag("book-pregen-director-row").assertIsDisplayed()
        compose.onNodeWithTag("book-pregen-style-row").assertIsDisplayed()
        capture(if (dark) "02-pregen-sheet-v13911-dark" else "02-pregen-sheet-v13911-light")
        compose.onNodeWithTag("book-pregen-retry-unfinished-switch").performScrollTo().assertIsDisplayed()
    }

    private fun renderArtQuickSheet(dark: Boolean, fromViewer: Boolean) {
        val img = writePreviewImage("art-sheet-hero", 0xFF2B2420.toInt(), 0xFFC79B71.toInt(), 0xBBFFF0CC.toInt())
        val art = IllustrationEntity(
            id = 2L, bookId = 1L, chapterIndex = 13, charOffset = 40,
            sourceText = "雨檐下她回望玄关暖灯，银发微湿",
            prompt = "1girl, silver hair, warm doorway light, rainy night",
            imagePath = img, createdByPersonaId = null, createdAt = 1000L
        )
        val pageImage = ReaderPageImage(img, 13, 40, illustrationId = art.id, sourceOffset = 40)
        val plan = ReaderIllustrationViewerPlan(
            paths = listOf(img), initialIndex = 0,
            slots = listOf(ReaderIllustrationViewerSlot("g1", "v1", 0, 1))
        )
        themed(dark) {
            val palette = readerPalette(if (dark) ReaderTheme.DARK else ReaderTheme.PAPER, dark)
            Box(Modifier.fillMaxSize()) {
                ReaderIllustrationViewerContent(plan = plan, initialChromeVisible = true)
                ReaderArtQuickSheet(
                    image = pageImage, art = art, palette = palette,
                    onDismiss = {},
                    onQuickEdit = {}, onLocate = {}, onRemove = {},
                    onSetCover = {}, onRedrawInPlace = {}, onEditInPlace = {},
                    onOpenStudioPolish = {}, chapterTitle = "第 14 章 · 精通拳法"
                )
            }
        }
        val tag = if (fromViewer) "03-art-sheet-fullscreen-v13911" else "04-art-sheet-body-v13911"
        capture(if (dark) "$tag-dark" else "$tag-light")
    }

    private fun renderQuickPanel(dark: Boolean) {
        val tasks = listOf(
            IllustrationAutomationTask(
                id = "t-run", bookId = 1L, chapterIndex = 14, sourceFingerprint = "fp1",
                mode = IllustrationAutomationMode.IMMERSIVE, origin = IllustrationAutomationTask.Origin.CURRENT,
                status = IllustrationAutomationTask.Status.GENERATING, generatedImages = 1, expectedImages = 3,
                createdAt = 1L, updatedAt = 1L
            ),
            IllustrationAutomationTask(
                id = "t-stale", bookId = 1L, chapterIndex = 12, sourceFingerprint = "fp2",
                mode = IllustrationAutomationMode.IMMERSIVE, origin = IllustrationAutomationTask.Origin.PREGENERATE,
                status = IllustrationAutomationTask.Status.PLANNED, generatedImages = 1, expectedImages = 2,
                createdAt = 2L, updatedAt = 2L
            )
        )
        themed(dark) {
            val palette = readerPalette(if (dark) ReaderTheme.DARK else ReaderTheme.PAPER, dark)
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                Surface(
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    color = palette.glassStrong,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    ReaderIllustrationQuickPanelContent(
                        chapterTitle = "第 15 章 · 演武场比试",
                        artEmbedded = true,
                        policy = IllustrationAutomationPolicy(mode = IllustrationAutomationMode.IMMERSIVE, immersiveAuthorized = true),
                        tasks = tasks,
                        bookId = 1L,
                        chapterTitles = mapOf(12 to "第 13 章 · 旧残章", 14 to "第 15 章 · 演武场比试"),
                        liveProgressMap = mapOf(
                            (1L to 14) to ChapterIllustrationLiveProgress(
                                bookId = 1L, chapterIndex = 14, stage = ChapterLiveStage.DRAWING,
                                completedImages = 1, totalImages = 3, inFlightImages = 1
                            )
                        ),
                        recipeState = IllustrationRecipeBarState(
                            modeLabel = "内置规划", styleName = "水墨淡彩", schemeName = "NAI v4.5", characterCount = 2
                        ),
                        liveShots = listOf(
                            QuickPanelShotItem(id = "s1", order = 0, status = QuickPanelShotStatus.ADOPTED, summary = "雨夜对峙")
                        ),
                        palette = palette
                    )
                }
            }
        }
        compose.onNodeWithTag("reader-illustration-batch-section").performScrollTo().performClick()
        capture(if (dark) "05-quick-panel-v13911-dark" else "05-quick-panel-v13911-light")
    }

    @Test fun render01PreGenCardsLight() = renderPreGenCards(false)
    @Test fun render01PreGenCardsDark() = renderPreGenCards(true)
    @Test fun render02PreGenSheetLight() = renderPreGenSheet(false)
    @Test fun render02PreGenSheetDark() = renderPreGenSheet(true)
    @Test fun render03ArtSheetFullscreenLight() = renderArtQuickSheet(false, fromViewer = true)
    @Test fun render03ArtSheetFullscreenDark() = renderArtQuickSheet(true, fromViewer = true)
    @Test fun render04ArtSheetBodyLight() = renderArtQuickSheet(false, fromViewer = false)
    @Test fun render04ArtSheetBodyDark() = renderArtQuickSheet(true, fromViewer = false)
    @Test fun render05QuickPanelLight() = renderQuickPanel(false)
    @Test fun render05QuickPanelDark() = renderQuickPanel(true)

    companion object {
        private val OUT_DIR = File("build/outputs/ui-preview/v13911")
        private val SCREENS = listOf(
            "01-pregen-cards-v13911" to "01 · 书籍详情「批量预画插图」入口卡（空闲/运行/日限/熔断）",
            "02-pregen-sheet-v13911" to "02 · 「批量预画」工作台底部抽屉",
            "03-art-sheet-fullscreen-v13911" to "03 · 全屏长按「插图操作」底部抽屉（四格：提示词/定位/精修/保存）",
            "04-art-sheet-body-v13911" to "04 · 正文长按「插图操作」底部抽屉（四格：提示词/定位/精修/保存）",
            "05-quick-panel-v13911" to "05 · 快捷面板（进行中/未完成分层带补画 + 去重连画 3/5 章）"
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
                """<!DOCTYPE html><html lang="zh-CN"><head><meta charset="UTF-8"/><meta name="viewport" content="width=device-width,initial-scale=1"/><title>MoRead v1.39.11 UI 真渲染画廊</title><style>body{margin:0;background:#f6f2ea;color:#1e1c18;font-family:-apple-system,"Noto Sans CJK SC",sans-serif;padding:24px}.screen-card{background:#fffdf8;border:1px solid rgba(30,28,24,.12);border-radius:18px;padding:18px;margin-bottom:20px}.pair{display:grid;grid-template-columns:repeat(auto-fit,minmax(260px,1fr));gap:16px}img{width:100%;max-width:393px;border-radius:16px;border:1px solid rgba(30,28,24,.12)}</style></head><body><h1>MoRead v1.39.11 真渲染画廊</h1>$cards</body></html>""",
                Charsets.UTF_8
            )
        }
    }
}
