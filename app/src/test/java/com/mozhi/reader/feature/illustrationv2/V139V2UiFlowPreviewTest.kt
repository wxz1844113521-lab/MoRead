package com.mozhi.reader.feature.illustrationv2

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mozhi.reader.core.datastore.ReaderTheme
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.feature.illustrationv2.center.IllustrationCenterQueueContent
import com.mozhi.reader.feature.reader.readerPalette
import com.mozhi.reader.ui.AdaptiveNavDock
import com.mozhi.reader.ui.DockAction
import com.mozhi.reader.ui.RootDestination
import com.mozhi.reader.ui.components.MoReadBackdrop
import com.mozhi.reader.ui.components.MoReadWheelPickerContent
import com.mozhi.reader.ui.components.shotLimitWheelOptions
import com.mozhi.reader.ui.theme.AppearanceSettings
import com.mozhi.reader.ui.theme.MoReadTheme
import com.mozhi.reader.ui.theme.ThemeMode
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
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
class V139V2UiFlowPreviewTest {
    @get:Rule val compose = createComposeRule()

    private fun capture(name: String) {
        compose.waitForIdle()
        Thread.sleep(220)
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

    private fun renderWheelPicker(dark: Boolean) {
        themed(dark) {
            val palette = readerPalette(if (dark) ReaderTheme.DARK else ReaderTheme.PAPER, dark)
            Box(Modifier.fillMaxSize().background(palette.background)) {
                Surface(
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                    color = palette.glassStrong,
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                ) {
                    MoReadWheelPickerContent(
                        title = "每章最大镜头数",
                        options = shotLimitWheelOptions(),
                        selectedValue = 7,
                        onDismiss = {},
                        onConfirm = {},
                        containerColor = palette.glassStrong,
                        contentColor = palette.onBackground,
                        mutedColor = palette.muted,
                        accentColor = palette.accent
                    )
                }
            }
        }
        capture(if (dark) "09-wheel-picker-shot-limit-dark" else "09-wheel-picker-shot-limit-light")
    }

    private fun renderQueueFixed(dark: Boolean) {
        val m = IllustrationAutomationMode.IMMERSIVE
        val o = IllustrationAutomationTask.Origin.CURRENT
        val tasks = listOf(
            IllustrationAutomationTask("t1", 1L, 6, "fp1", m, o, IllustrationAutomationTask.Status.GENERATING, generatedImages = 2, expectedImages = 4, createdAt = 1L, updatedAt = 5L),
            IllustrationAutomationTask("t2", 1L, 7, "fp2", m, IllustrationAutomationTask.Origin.PREGENERATE, IllustrationAutomationTask.Status.ANALYZING, createdAt = 2L, updatedAt = 4L),
            IllustrationAutomationTask("t3", 1L, 8, "fp3", m, IllustrationAutomationTask.Origin.PREGENERATE, IllustrationAutomationTask.Status.UNKNOWN_RESULT, error = "Request outcome is unknown; a retry will create another preserved session version", createdAt = 3L, updatedAt = 3L)
        )
        val titles = mapOf(6 to "第六章 仙人抚我顶", 7 to "第七章 归来", 8 to "第八章 大雪与小剑")
        themed(dark) {
            IllustrationCenterQueueContent(
                tasks = tasks,
                chapterTitles = titles,
                onRetryAll = {},
                onStopAll = {},
                onRetryChapter = {},
                onCancelTask = {}
            )
        }
        capture(if (dark) "10-queue-real-titles-dark" else "10-queue-real-titles-light")
    }

    private fun renderBookshelfDock(dark: Boolean) {
        val titles = listOf("雪中悍刀行", "剑来", "大道朝天", "诡秘之主", "凡人修仙传", "择天记", "【切入】", "庆余年", "将夜")
        themed(dark) {
            val hazeState = rememberHazeState()
            Box(Modifier.fillMaxSize()) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 124.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    modifier = Modifier.fillMaxSize().hazeSource(hazeState)
                ) {
                    items(titles.size) { idx ->
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(0.69f)
                                    .background(
                                        Brush.linearGradient(
                                            if (dark) listOf(Color(0xFF2B2F36), Color(0xFF474E5A))
                                            else listOf(Color(0xFFDCC9B0), Color(0xFF9C7B5C))
                                        ),
                                        RoundedCornerShape(10.dp)
                                    )
                            )
                            Text(titles[idx], style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium, maxLines = 1)
                        }
                    }
                }
                AdaptiveNavDock(
                    hazeState = hazeState,
                    vertical = false,
                    selectedRoute = RootDestination.Bookshelf.route,
                    trailing = DockAction.Search(query = "", onQueryChange = {}),
                    onSelect = {},
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
        }
        capture(if (dark) "11-bookshelf-floating-dock-dark" else "11-bookshelf-floating-dock-light")
    }

    @Test fun render09WheelPickerLight() = renderWheelPicker(false)
    @Test fun render09WheelPickerDark() = renderWheelPicker(true)
    @Test fun render10QueueRealTitlesLight() = renderQueueFixed(false)
    @Test fun render10QueueRealTitlesDark() = renderQueueFixed(true)
    @Test fun render11BookshelfFloatingDockLight() = renderBookshelfDock(false)
    @Test fun render11BookshelfFloatingDockDark() = renderBookshelfDock(true)

    companion object {
        private val OUT_DIR = File("build/outputs/ui-preview/v139")
        private val SCREENS = listOf(
            "09-wheel-picker-shot-limit" to "09 · 纸墨上下滑动数字滚轮（自动/不限/1..20）",
            "10-queue-real-titles" to "10 · 队列卡片（真实章节名 + 状态一致 + 错误友好化）",
            "11-bookshelf-floating-dock" to "11 · 书架底部纤薄悬浮导航栏 + 渐隐遮罩"
        )

        @JvmStatic @AfterClass fun writeHtml() {
            OUT_DIR.mkdirs()
            val cards = SCREENS.joinToString("\n") { (base, title) ->
                """<section class="screen-card"><h2>$title</h2><div class="pair">""" +
                    """<figure><figcaption>日间 · 纸墨</figcaption><img src="$base-light.png"/></figure>""" +
                    """<figure><figcaption>夜间 · 墨砚</figcaption><img src="$base-dark.png"/></figure>""" +
                    """</div></section>"""
            }
            val html = """<!DOCTYPE html><html lang="zh-CN"><head><meta charset="UTF-8"/><title>MoRead v1.39.2 增量 UI 验收画廊</title>
<style>body{margin:0;background:#f6f2ea;color:#1e1c18;font-family:sans-serif;padding:20px}
.screen-card{background:#fffdf8;border-radius:18px;padding:16px;margin-bottom:20px}
.pair{display:grid;grid-template-columns:repeat(auto-fit,minmax(260px,1fr));gap:16px}
img{width:100%;max-width:393px;border-radius:16px;border:1px solid rgba(0,0,0,.1)}</style></head>
<body><h1>MoRead v1.39.2 · 真机反馈修复画廊</h1>$cards</body></html>"""
            File(OUT_DIR, "v1392.html").writeText(html, Charsets.UTF_8)
        }
    }
}
