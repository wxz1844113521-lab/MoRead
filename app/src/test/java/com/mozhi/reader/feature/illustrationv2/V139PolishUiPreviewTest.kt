package com.mozhi.reader.feature.illustrationv2

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.database.entity.TtsVoiceEntity
import com.mozhi.reader.core.novel.NovelVnBeat
import com.mozhi.reader.core.speech.NarrationStyle
import com.mozhi.reader.core.speech.TheaterAmbientScene
import com.mozhi.reader.core.speech.TheaterSettings
import com.mozhi.reader.core.speech.TtsApiProvider
import com.mozhi.reader.core.speech.TtsEngineMode
import com.mozhi.reader.core.speech.TtsSettings
import com.mozhi.reader.feature.characters.UnifiedCharacterCard
import com.mozhi.reader.feature.characters.UnifiedCharacterCardRow
import com.mozhi.reader.feature.characters.UnifiedCharacterHeader
import com.mozhi.reader.feature.listen.ListenTransportControls
import com.mozhi.reader.feature.listen.TheaterListenBottomRows
import com.mozhi.reader.feature.reader.ReaderArtInlineEditSheet
import com.mozhi.reader.feature.reader.ReaderPalette
import com.mozhi.reader.feature.reader.novelvn.VnDialogueBox
import com.mozhi.reader.feature.settings.TtsSettingsContent
import com.mozhi.reader.feature.settings.TtsSettingsUiState
import com.mozhi.reader.feature.settings.VoiceBatchBottomBar
import com.mozhi.reader.feature.settings.VoiceBatchTopBar
import com.mozhi.reader.feature.settings.VoiceCard
import com.mozhi.reader.ui.components.MoReadBackdrop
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
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class V139PolishUiPreviewTest {
    @get:Rule val compose = createComposeRule()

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

    private fun renderVnBar(dark: Boolean, name: String) {
        val beat = NovelVnBeat(
            index = 4, paragraphNo = 5, charStart = 80, charEnd = 140,
            text = "林晚抬眸望向檐下：“雨还没停，你当真打算就这么走？”",
            speaker = "林晚", face = "平静"
        )
        themed(dark) {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(Color(0xFF283A44), Color(0xFF142128), Color(0xFF0C1418)))
                ),
                contentAlignment = Alignment.BottomCenter
            ) {
                VnDialogueBox(
                    beat = beat, visibleText = beat.text, textRevealed = true,
                    currentIndex = 4, total = 24, hasNextChapter = true, hasPrevChapter = true,
                    autoPlay = false, onToggleAutoPlay = {}, onSpeak = {}, onPrev = {}, onNext = {},
                    onHideDialogue = {}, textSize = 17f, textMaxHeight = 200.dp,
                    isSpeaking = true, versionLabel = "第2版", onTune = {}
                )
            }
        }
        capture(name)
    }

    private fun renderListenCompact(dark: Boolean, name: String) {
        themed(dark) {
            Column(
                Modifier.fillMaxSize().background(Color(0xFF141517)).padding(horizontal = 22.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(Modifier.height(16.dp))
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = Color.White.copy(alpha = 0.08f),
                        modifier = Modifier.size(width = 178.dp, height = 246.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.GraphicEq, null, tint = Color.White.copy(alpha = 0.5f), modifier = Modifier.size(56.dp))
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Text("第十二章 · 山河夜色", style = MaterialTheme.typography.titleLarge, color = Color(0xFFF3F1EC))
                    Text("雪夜长灯 · 第 12/48 章", style = MaterialTheme.typography.bodySmall, color = Color(0xFFF3F1EC).copy(alpha = 0.65f))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ListenTransportControls(playing = true, {}, {}, {}, {}, {})
                    TheaterListenBottomRows(
                        settings = TheaterSettings(narrationStyle = NarrationStyle.THEATER, ambientScene = TheaterAmbientScene.LIGHT_RAIN, ambientVolumePercent = 25),
                        activeAmbientScene = TheaterAmbientScene.LIGHT_RAIN,
                        onStyleChange = {},
                        onOpenAmbient = {}
                    )
                    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
                        listOf(Icons.Outlined.Speed to "1.0×", Icons.Outlined.Bedtime to "定时", Icons.Outlined.RecordVoiceOver to "多角色").forEach { (icon, label) ->
                            Surface(shape = RoundedCornerShape(999.dp), color = Color.White.copy(alpha = 0.12f), contentColor = Color(0xFFF3F1EC)) {
                                Row(Modifier.padding(horizontal = 13.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(icon, null, Modifier.size(16.dp))
                                    Text(label, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }
        }
        capture(name)
    }

    private fun renderTtsSettings(dark: Boolean, name: String) {
        themed(dark) {
            TtsSettingsContent(
                state = TtsSettingsUiState(
                    settings = TtsSettings(
                        engineMode = TtsEngineMode.AI,
                        aiProvider = TtsApiProvider.FISH_AUDIO,
                        aiBaseUrl = "https://api.fish.audio/v1",
                        aiModel = "s3-pro",
                        aiVoiceId = "gentle-narrator"
                    ),
                    hasApiKey = true
                ),
                voiceCount = 24,
                theaterSettings = TheaterSettings(narrationStyle = NarrationStyle.THEATER, ambientScene = TheaterAmbientScene.LIGHT_RAIN),
                ambientSummary = "微雨 · 25%",
                onBack = {}, onEngineModeChange = {}, onOpenConnection = {}, onOpenVoicePicker = {},
                onPreview = {}, onOpenVoiceLibrary = {}, onToggleNarrationStyle = {}, onOpenAmbient = {},
                onOpenWheel = {}, onOpenSpeechCache = {}, onResetTuning = {}
            )
        }
        capture(name)
    }

    private fun renderVoiceBatch(dark: Boolean, name: String) {
        val voices = listOf(
            TtsVoiceEntity(id = 1, voiceId = "v1", displayName = "林间清风", gender = "MALE", tags = "pool:male_youth,温柔", pinned = true),
            TtsVoiceEntity(id = 2, voiceId = "v2", displayName = "暮雪轻语", gender = "FEMALE", tags = "pool:female_youth,清冷"),
            TtsVoiceEntity(id = 3, voiceId = "v3", displayName = "沉稳旁白", gender = "UNSPECIFIED", tags = "pool:neutral_narrator")
        )
        themed(dark) {
            Box(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    VoiceBatchTopBar(selectedCount = 2, onSelectAll = {}, onInvert = {}, onDone = {})
                    voices.forEachIndexed { idx, voice ->
                        VoiceCard(
                            voice = voice, isDefault = idx == 0, previewing = false,
                            onPreview = {}, onSetDefault = {}, onTogglePinned = {}, onEdit = {}, onDelete = {},
                            managing = true, selected = idx < 2
                        )
                    }
                }
                VoiceBatchBottomBar(
                    selectedCount = 2, willPin = true, onCategorize = {}, onTogglePin = {}, onDelete = {},
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
        }
        capture(name)
    }

    private fun renderInlineArtZh(dark: Boolean, name: String) {
        val palette = ReaderPalette(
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
        val art = IllustrationEntity(
            id = 1, bookId = 1, imagePath = "x.png",
            prompt = "1girl, silver hair, lantern corridor, gentle rain",
            recipeJson = "{}", createdAt = 1
        )
        themed(dark) {
            Box(Modifier.fillMaxSize()) {
                ReaderArtInlineEditSheet(
                    art = art, palette = palette, busy = false, onDismiss = {},
                    onSubmitManual = { _, _, _ -> }, onSubmitAi = { _, _ -> },
                    loadChineseDescription = { "细雨微凉的长廊下，银发少女手提暖灯回眸，衣袂沾湿。" }
                )
            }
        }
        capture(name)
    }

    private fun renderCharactersPolish(dark: Boolean, name: String) {
        val cast = listOf(
            UnifiedCharacterCard(
                characterKey = "c1", name = "林晚", aliases = "晚晚", gender = "FEMALE",
                permanentAppearance = "裙摆下可见白色绸丝凤纹绣鞋", defaultOutfit = "裙摆下可见白色绸丝凤纹绣鞋",
                outfitCleared = false, legacyAppearance = "", appearanceLocked = true, confirmed = true,
                sinceChapter = 0, referenceIds = emptyList(), primaryImagePath = null, looksCount = 2,
                voiceEngine = "AI", voiceId = "v1", voiceLabel = "暮雪轻语", audiobookRoleId = 1L
            ),
            UnifiedCharacterCard(
                characterKey = "c2", name = "沈砚", aliases = "", gender = "MALE",
                permanentAppearance = "1boy, dark hair, ink robe", defaultOutfit = "",
                outfitCleared = false, legacyAppearance = "", appearanceLocked = false, confirmed = true,
                sinceChapter = 0, referenceIds = emptyList(), primaryImagePath = null, looksCount = 0,
                voiceEngine = "AI", voiceId = "", voiceLabel = "未绑定声线", audiobookRoleId = 2L,
                localizedSummary = "玄衣黑发男子，眉目冷峻沉稳"
            )
        )
        themed(dark) {
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                UnifiedCharacterHeader(
                    count = cast.size, pendingAnalysisCount = 2, lockableCount = 1, outfitCount = 2, busy = false,
                    onAddNew = {}, onExtractChapters = {}, onAutoFillVoices = {}, onImportPack = {}, onExportPack = {}
                )
                cast.forEach { card ->
                    UnifiedCharacterCardRow(card = card, onClick = {}, onPreviewVoice = {}, onBindVoice = {})
                }
            }
        }
        capture(name)
    }

    @Test fun polish01VnDialogueLight() = renderVnBar(false, "01_vn_dialogue_light")
    @Test fun polish01VnDialogueDark() = renderVnBar(true, "01_vn_dialogue_dark")
    @Test fun polish02ListenCompactLight() = renderListenCompact(false, "02_listen_player_light")
    @Test fun polish02ListenCompactDark() = renderListenCompact(true, "02_listen_player_dark")
    @Test fun polish03TtsSettingsLight() = renderTtsSettings(false, "03_tts_settings_light")
    @Test fun polish03TtsSettingsDark() = renderTtsSettings(true, "03_tts_settings_dark")
    @Test fun polish04VoiceBatchLight() = renderVoiceBatch(false, "04_voice_batch_light")
    @Test fun polish04VoiceBatchDark() = renderVoiceBatch(true, "04_voice_batch_dark")
    @Test fun polish05InlineArtZhLight() = renderInlineArtZh(false, "05_inline_art_zh_light")
    @Test fun polish05InlineArtZhDark() = renderInlineArtZh(true, "05_inline_art_zh_dark")
    @Test fun polish06CharactersLight() = renderCharactersPolish(false, "06_characters_polish_light")
    @Test fun polish06CharactersDark() = renderCharactersPolish(true, "06_characters_polish_dark")

    companion object {
        private val OUT_DIR = File("build/outputs/ui-preview/v139-polish")

        @JvmStatic @AfterClass fun writeGalleryIndex() {
            val files = OUT_DIR.listFiles { f -> f.extension == "png" }?.sortedBy { it.name }.orEmpty()
            if (files.isEmpty()) return
            val cards = files.joinToString("\n") { f ->
                "<div class='card'><h3>${f.nameWithoutExtension}</h3><img src='${f.name}'/></div>"
            }
            File(OUT_DIR, "index.html").writeText(
                "<!doctype html><html><head><meta charset='utf-8'><title>v1.39 Polish UI Preview</title>" +
                    "<style>body{font-family:system-ui;background:#f4f1ea;padding:24px}.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(300px,1fr));gap:18px}.card{background:#fff;border-radius:14px;padding:12px;box-shadow:0 2px 10px rgba(0,0,0,.06)}img{width:100%;border-radius:8px}</style>" +
                    "</head><body><h2>MoRead v1.39 Polish · Light & Dark Preview</h2><div class='grid'>$cards</div></body></html>"
            )
        }
    }
}
