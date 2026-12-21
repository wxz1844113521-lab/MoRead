package com.mozhi.reader.feature.illustrationv2

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.mozhi.reader.core.datastore.AutoReadSettings
import com.mozhi.reader.core.datastore.PageMode
import com.mozhi.reader.core.datastore.ReaderTheme
import com.mozhi.reader.core.datastore.StageSettings
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.speech.TtsEngineMode
import com.mozhi.reader.core.speech.TtsSettings
import com.mozhi.reader.core.speech.TtsSynthesisGranularity
import com.mozhi.reader.feature.illustrationv2.center.ProviderPickerDialog
import com.mozhi.reader.feature.reader.AutoReadSettingsSheet
import com.mozhi.reader.feature.reader.SelectionToolbar
import com.mozhi.reader.feature.reader.novelvn.VnPlaybackSettings
import com.mozhi.reader.feature.reader.readerPalette
import com.mozhi.reader.ui.components.MoReadBackdrop
import com.mozhi.reader.ui.components.MoReadWheelPickerContent
import com.mozhi.reader.ui.components.TtsTuningActions
import com.mozhi.reader.ui.components.TtsTuningSections
import com.mozhi.reader.ui.components.steppedIntWheelOptions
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
class PriorityBUiSweepPreviewTest {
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

    private fun renderSleepTimerWheel(dark: Boolean) {
        themed(dark) {
            val palette = readerPalette(if (dark) ReaderTheme.DARK else ReaderTheme.PAPER, dark)
            Box(Modifier.fillMaxSize().background(palette.background)) {
                Surface(
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                    color = palette.glassStrong,
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                ) {
                    MoReadWheelPickerContent(
                        title = "朗读时长",
                        options = steppedIntWheelOptions(5, 180, 5, label = { "$it 分钟" }),
                        selectedValue = 30,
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
        capture(if (dark) "01-sleep-timer-wheel-dark" else "01-sleep-timer-wheel-light")
    }

    private fun renderTtsTuning(dark: Boolean) {
        val actions = TtsTuningActions(
            onEngineModeChange = {}, onAiVoiceChange = {}, onSystemRateChange = {}, onSystemPitchChange = {},
            onAiSpeedChange = {}, onAiVolumeChange = {}, onAiPitchChange = {}, onAllowAudioMixingChange = {},
            onTrimSilenceChange = {}, onGranularityChange = {}, onMaxCharsChange = {}, onConcurrencyChange = {},
            onRetryCountChange = {}, onPrefetchCountChange = {}
        )
        themed(dark) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TtsTuningSections(
                    settings = TtsSettings(
                        engineMode = TtsEngineMode.AI,
                        aiSpeed = 1.1f,
                        aiVolume = 1.0f,
                        aiPitch = 0,
                        synthesisGranularity = TtsSynthesisGranularity.PARAGRAPH,
                        maxSynthesisChars = 400,
                        synthesisConcurrency = 2,
                        retryCount = 2,
                        prefetchCount = 4
                    ),
                    actions = actions
                )
            }
        }
        capture(if (dark) "02-tts-tuning-wheel-dark" else "02-tts-tuning-wheel-light")
    }

    private fun renderAutoRead(dark: Boolean) {
        themed(dark) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                Surface(shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp), modifier = Modifier.fillMaxWidth()) {
                    AutoReadSettingsSheet(
                        initial = AutoReadSettings(mode = PageMode.SCROLL, scrollDpPerSecond = 24f, showGuide = true),
                        speechActive = false,
                        onStart = {},
                        onStop = {}
                    )
                }
            }
        }
        capture(if (dark) "03-autoread-wheel-dark" else "03-autoread-wheel-light")
    }

    private fun renderVnPlayback(dark: Boolean) {
        themed(dark) {
            Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                VnPlaybackSettings(
                    settings = StageSettings(novelTextSize = 18f, novelTypewriter = true, typingSpeed = 1f, autoSpeed = 1f),
                    onTypewriterChange = {},
                    onTypingSpeedChange = {},
                    onAutoSpeedChange = {}
                )
            }
        }
        capture(if (dark) "04-vn-playback-wheel-dark" else "04-vn-playback-wheel-light")
    }

    private fun renderProviderPicker(dark: Boolean) {
        themed(dark) {
            Box(Modifier.fillMaxSize()) {
                ProviderPickerDialog(selected = ImageApiProvider.NOVELAI, onDismiss = {}, onSelect = {})
            }
        }
        capture(if (dark) "05-provider-picker-dark" else "05-provider-picker-light")
    }

    private fun renderSelectionToolbar(dark: Boolean) {
        themed(dark) {
            val palette = readerPalette(if (dark) ReaderTheme.DARK else ReaderTheme.PAPER, dark)
            Box(Modifier.fillMaxSize().background(palette.background)) {
                SelectionToolbar(
                    palette = palette,
                    topPx = 320,
                    onParagraphTranslation = {},
                    onAi = {},
                    onAnnotation = {},
                    onTts = {},
                    onImage = {},
                    onEdit = {},
                    onCopy = {},
                    onDismiss = {}
                )
            }
        }
        capture(if (dark) "06-selection-toolbar-priority-dark" else "06-selection-toolbar-priority-light")
    }

    @Test fun render01SleepTimerWheelLight() = renderSleepTimerWheel(false)
    @Test fun render01SleepTimerWheelDark() = renderSleepTimerWheel(true)
    @Test fun render02TtsTuningLight() = renderTtsTuning(false)
    @Test fun render02TtsTuningDark() = renderTtsTuning(true)
    @Test fun render03AutoReadLight() = renderAutoRead(false)
    @Test fun render03AutoReadDark() = renderAutoRead(true)
    @Test fun render04VnPlaybackLight() = renderVnPlayback(false)
    @Test fun render04VnPlaybackDark() = renderVnPlayback(true)
    @Test fun render05ProviderPickerLight() = renderProviderPicker(false)
    @Test fun render05ProviderPickerDark() = renderProviderPicker(true)
    @Test fun render06SelectionToolbarLight() = renderSelectionToolbar(false)
    @Test fun render06SelectionToolbarDark() = renderSelectionToolbar(true)

    companion object {
        private val OUT_DIR = File("build/outputs/ui-preview/priority-b")
        private val SCREENS = listOf(
            "01-sleep-timer-wheel" to "01 · 睡眠定时纸墨数字滚轮（时间/章节）",
            "02-tts-tuning-wheel" to "02 · 听书 TTS 调参（分段 + 单行滚轮入口）",
            "03-autoread-wheel" to "03 · 自动阅读（分段 + 速度/间隔滚轮）",
            "04-vn-playback-wheel" to "04 · 视觉小说播放设置（字号/速度滚轮）",
            "05-provider-picker" to "05 · 生图服务商选择弹窗（消除胶囊墙）",
            "06-selection-toolbar-priority" to "06 · 划词工具栏新默认首排（生图/朗读前置，提问/批注收纳）"
        )

        @JvmStatic @AfterClass fun writeHtml() {
            OUT_DIR.mkdirs()
            val cards = SCREENS.joinToString("\n") { (base, title) ->
                """<section class="screen-card"><h2>$title</h2><div class="pair">""" +
                    """<figure><figcaption>日间 · 纸墨</figcaption><img src="$base-light.png"/></figure>""" +
                    """<figure><figcaption>夜间 · 墨砚</figcaption><img src="$base-dark.png"/></figure>""" +
                    """</div></section>"""
            }
            val html = """<!DOCTYPE html><html lang="zh-CN"><head><meta charset="UTF-8"/><title>MoRead Priority B 界面大扫除验收画廊</title>
<style>body{margin:0;background:#f6f2ea;color:#1e1c18;font-family:sans-serif;padding:20px}
.screen-card{background:#fffdf8;border-radius:18px;padding:16px;margin-bottom:20px}
.pair{display:grid;grid-template-columns:repeat(auto-fit,minmax(260px,1fr));gap:16px}
img{width:100%;max-width:393px;border-radius:16px;border:1px solid rgba(0,0,0,.1)}</style></head>
<body><h1>MoRead Priority B · 全 App 界面大扫除与减法</h1>$cards</body></html>"""
            File(OUT_DIR, "index.html").writeText(html, Charsets.UTF_8)
        }
    }
}
