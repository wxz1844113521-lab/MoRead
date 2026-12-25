package com.mozhi.reader.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.mozhi.reader.core.datastore.ReaderTheme
import com.mozhi.reader.core.datastore.StageSettings
import com.mozhi.reader.core.datastore.StageTheme
import com.mozhi.reader.core.speech.NarrationStyle
import com.mozhi.reader.core.speech.TtsEngineMode
import com.mozhi.reader.core.speech.TtsSettings
import com.mozhi.reader.feature.reader.readerPalette
import com.mozhi.reader.feature.reader.stage.StageFonts
import com.mozhi.reader.feature.reader.stage.StageSpeechOverlayCard
import com.mozhi.reader.feature.reader.stage.StageSpeechOverlayModel
import com.mozhi.reader.feature.reader.stage.StageTabSound
import com.mozhi.reader.feature.reader.stage.stagePalette
import com.mozhi.reader.ui.components.MoReadBackdrop
import com.mozhi.reader.ui.theme.AppearanceSettings
import com.mozhi.reader.ui.theme.MoReadTheme
import com.mozhi.reader.ui.theme.ThemeMode
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StageVoiceFusionUiPreviewTest {
    @get:Rule val compose = createComposeRule()

    private fun capture(name: String) {
        compose.waitForIdle()
        Thread.sleep(120)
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

    private fun renderOverlay(dark: Boolean, name: String) {
        val stageTheme = if (dark) StageTheme.THEATER else StageTheme.XUAN
        val readerTheme = if (dark) ReaderTheme.DARK else ReaderTheme.LIGHT
        themed(dark) {
            val palette = stagePalette(stageTheme, readerPalette(readerTheme, dark))
            val fonts = StageFonts(FontFamily.Default)
            Box(
                Modifier
                    .fillMaxSize()
                    .background(palette.background)
                    .padding(horizontal = 20.dp, vertical = 32.dp)
            ) {
                Column(
                    modifier = Modifier.align(Alignment.BottomCenter),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    StageSpeechOverlayCard(
                        model = StageSpeechOverlayModel(
                            speakerLabel = "林玄言",
                            voiceLabel = "清冷青年",
                            statusLabel = "正在朗读",
                            isPlaying = true,
                            isFollowActive = false,
                            versionTag = "第 2 版"
                        ),
                        palette = palette,
                        fonts = fonts
                    )
                    StageSpeechOverlayCard(
                        model = StageSpeechOverlayModel(
                            speakerLabel = "旁白",
                            voiceLabel = "沉稳叙事",
                            statusLabel = "正在合成…",
                            isWorking = true,
                            isPlaying = false,
                            isFollowActive = true
                        ),
                        palette = palette,
                        fonts = fonts
                    )
                }
            }
        }
        compose.onAllNodesWithText("调教").assertCountEquals(2)
        compose.onAllNodesWithText("换声线").assertCountEquals(2)
        compose.onNodeWithText("林玄言 · 清冷青年").assertIsDisplayed()
        compose.onNodeWithText("旁白 · 沉稳叙事").assertIsDisplayed()
        compose.onNodeWithText("第 2 版").assertIsDisplayed()
        compose.onNodeWithText("连读").assertIsDisplayed()
        compose.onNodeWithText("停止").assertIsDisplayed()
        compose.onNodeWithText("停连读").assertIsDisplayed()
        compose.onNodeWithText("取消").assertIsDisplayed()
        capture(name)
    }

    private fun renderSoundTab(dark: Boolean, name: String) {
        themed(dark) {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 24.dp)
            ) {
                StageTabSound(
                    settings = StageSettings(sound = true, voiceOver = true, speakButtons = true),
                    onChange = {},
                    narrationStyle = NarrationStyle.THEATER,
                    onNarrationStyleChange = {},
                    customAudioName = "",
                    onImportLocalAmbient = {},
                    ttsSettings = TtsSettings(engineMode = TtsEngineMode.AI, aiSpeed = 1.1f),
                    onTtsSpeedChange = {},
                    onOpenAudiobookRoles = {}
                )
                Spacer(Modifier.height(24.dp))
            }
        }
        compose.onNodeWithText("朗读语速").assertIsDisplayed()
        compose.onNodeWithText("1.1×").assertIsDisplayed()
        compose.onNodeWithText("本书角色声线").assertIsDisplayed()
        compose.onNodeWithText("剧场").assertIsDisplayed()
        capture(name)
    }

    @Test fun stageSpeechOverlayLight() = renderOverlay(dark = false, name = "stage_speech_overlay_light")
    @Test fun stageSpeechOverlayDark() = renderOverlay(dark = true, name = "stage_speech_overlay_dark")
    @Test fun stageSoundTabLight() = renderSoundTab(dark = false, name = "stage_sound_tab_light")
    @Test fun stageSoundTabDark() = renderSoundTab(dark = true, name = "stage_sound_tab_dark")

    companion object {
        private val OUT_DIR = File("build/outputs/ui-preview/stage-voice-fusion")
    }
}
