package com.mozhi.reader.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.datastore.StageSettings
import com.mozhi.reader.core.novel.NovelVnBeat
import com.mozhi.reader.core.speech.NarrationStyle
import com.mozhi.reader.core.speech.TheaterAmbientScene
import com.mozhi.reader.core.speech.TheaterSettings
import com.mozhi.reader.feature.listen.ListenTransportControls
import com.mozhi.reader.feature.listen.TheaterListenBottomRows
import com.mozhi.reader.feature.listen.listenPlayerPalette
import com.mozhi.reader.feature.reader.ReaderArtInlineEditSheet
import com.mozhi.reader.feature.reader.ReaderArtQuickSheet
import com.mozhi.reader.feature.reader.ReaderPalette
import com.mozhi.reader.feature.reader.engine.ReaderPageImage
import com.mozhi.reader.feature.reader.novelvn.NovelVnUiState
import com.mozhi.reader.feature.reader.novelvn.VnChromeState
import com.mozhi.reader.feature.reader.novelvn.VnReadingStage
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
class V139DayNightAndArtRowUiPreviewTest {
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

    private fun renderListenPlayer(dark: Boolean, name: String) {
        val palette = listenPlayerPalette(dark)
        themed(dark) {
            Box(Modifier.fillMaxSize().background(palette.backdropBase)) {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(palette.scrimColors)))
                Column(
                    Modifier.fillMaxSize().padding(horizontal = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 18.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = palette.glassBg,
                                border = BorderStroke(1.dp, palette.glassBorder),
                                contentColor = palette.ink,
                                modifier = Modifier.size(40.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Outlined.ExpandMore, null, Modifier.size(20.dp))
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            Surface(
                                shape = CircleShape,
                                color = palette.glassBg,
                                border = BorderStroke(1.dp, palette.glassBorder),
                                contentColor = palette.ink
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.AutoMirrored.Outlined.MenuBook, null, Modifier.size(16.dp))
                                    Text("目录", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                        Spacer(Modifier.height(22.dp))
                        Surface(
                            shape = RoundedCornerShape(26.dp),
                            color = palette.coverPlaceholderBg,
                            border = BorderStroke(1.dp, palette.coverPlaceholderBorder),
                            shadowElevation = if (dark) 0.dp else 4.dp,
                            modifier = Modifier.size(width = 176.dp, height = 244.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Outlined.GraphicEq, null, tint = palette.coverPlaceholderTint, modifier = Modifier.size(64.dp))
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        Text("第十二章 · 山河夜色", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = palette.ink)
                        Spacer(Modifier.height(6.dp))
                        Text("雪夜长灯 · 第 12/48 章", style = MaterialTheme.typography.bodySmall, color = palette.inkMuted)
                        Surface(
                            shape = CircleShape,
                            color = palette.glassBg,
                            border = BorderStroke(1.dp, palette.glassBorder),
                            contentColor = palette.ink.copy(alpha = 0.78f),
                            modifier = Modifier.padding(top = 12.dp)
                        ) {
                            Text("普通听书 · AI TTS", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp))
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Slider(
                            value = 0.42f,
                            onValueChange = {},
                            colors = SliderDefaults.colors(
                                thumbColor = palette.sliderActive,
                                activeTrackColor = palette.sliderActive,
                                inactiveTrackColor = palette.sliderInactive
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("本章 42%", style = MaterialTheme.typography.labelSmall, color = palette.inkMuted)
                            Text("正在朗读", style = MaterialTheme.typography.labelSmall, color = palette.inkMuted)
                        }
                        Spacer(Modifier.height(8.dp))
                        ListenTransportControls(playing = true, {}, {}, {}, {}, {}, palette = palette)
                        Spacer(Modifier.height(10.dp))
                        TheaterListenBottomRows(
                            settings = TheaterSettings(
                                narrationStyle = NarrationStyle.THEATER,
                                ambientScene = TheaterAmbientScene.LIGHT_RAIN,
                                ambientVolumePercent = 25
                            ),
                            activeAmbientScene = TheaterAmbientScene.LIGHT_RAIN,
                            onStyleChange = {},
                            onOpenAmbient = {}
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            Modifier.fillMaxWidth().padding(bottom = 24.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                        ) {
                            listOf(Icons.Outlined.Speed to "1.0×", Icons.Outlined.Bedtime to "定时", Icons.Outlined.RecordVoiceOver to "多角色").forEach { (icon, label) ->
                                Surface(
                                    shape = CircleShape,
                                    color = palette.glassBg,
                                    border = BorderStroke(1.dp, palette.glassBorder),
                                    contentColor = palette.ink
                                ) {
                                    Row(
                                        Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(icon, null, Modifier.size(16.dp))
                                        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        capture(name)
    }

    private fun renderVnStage(dark: Boolean, name: String) {
        val beat = NovelVnBeat(
            index = 4, paragraphNo = 5, charStart = 80, charEnd = 140,
            text = "林晚抬眸望向檐下：“雨还没停，你当真打算就这么走？”",
            speaker = "林晚", face = "平静", place = "江畔长廊", time = "入夜"
        )
        val state = NovelVnUiState(
            loading = false, bookTitle = "雪夜长灯", chapterTitle = "第十二章 · 山河夜色",
            hasStageMarks = true, beats = List(24) { beat.copy(index = it) }, currentBeatIndex = 4
        )
        themed(dark) {
            VnReadingStage(
                state = state, settings = StageSettings(novelMotion = false), chrome = VnChromeState(),
                visibleText = beat.text, textRevealed = true, autoPlay = false, motion = false, artNotice = null,
                onExit = {}, onPrevious = {}, onAdvance = {}, onCatalog = {}, onBacklog = {}, onSettings = {},
                onFullscreen = {}, onHideDialogue = {}, onToggleAuto = {}, onSpeak = {}, onRetry = {}, onCg = {},
                isSpeaking = true, versionLabel = "第2版", onTune = {}
            )
        }
        listOf(
            compose.onNodeWithTag("vn-hide-dialogue"),
            compose.onNodeWithTag("vn-speak-wave"),
            compose.onNodeWithTag("vn-tune-line"),
            compose.onNodeWithContentDescription(app.getString(R.string.vn_previous_line)),
            compose.onNodeWithContentDescription(app.getString(R.string.vn_next_line))
        ).forEach { node ->
            val bounds = node.getUnclippedBoundsInRoot()
            assertTrue("Expected VN action height >= 42dp, got ${bounds.bottom - bounds.top}", (bounds.bottom - bounds.top).value >= 41.5f)
        }
        capture(name)
    }

    private fun assertSingleRowFiveButtons(tags: List<String>) {
        val bounds = tags.map { tag -> tag to compose.onNodeWithTag(tag).getUnclippedBoundsInRoot() }
        val baseTop = bounds.first().second.top.value
        val baseBottom = bounds.first().second.bottom.value
        var prevRight = -1f
        bounds.forEach { (tag, rect) ->
            assertTrue("Button $tag wrapped onto another row (top=${rect.top}, base=$baseTop)", abs(rect.top.value - baseTop) < 1f)
            assertTrue("Button $tag height mismatch (bottom=${rect.bottom}, base=$baseBottom)", abs(rect.bottom.value - baseBottom) < 1f)
            assertTrue("Button $tag overlapped previous (left=${rect.left}, prevRight=$prevRight)", rect.left.value > prevRight)
            prevRight = rect.right.value
        }
    }

    private fun renderInlineArt(dark: Boolean, name: String) {
        val art = IllustrationEntity(
            id = 1, bookId = 1, imagePath = "x.png",
            prompt = "1girl, silver hair, lantern corridor, gentle rain",
            recipeJson = "{}", createdAt = 1
        )
        themed(dark) {
            Box(Modifier.fillMaxSize()) {
                ReaderArtInlineEditSheet(
                    art = art, palette = readerPalette(dark), busy = false, onDismiss = {},
                    onSubmitManual = { _, _, _ -> }, onSubmitAi = { _, _ -> },
                    loadChineseDescription = { "细雨微凉的长廊下，银发少女手提暖灯回眸，衣袂沾湿。" }
                )
            }
        }
        val labels = listOf(
            R.string.swarm_art_quick_refine,
            R.string.reader_art_inline_quick_comp,
            R.string.reader_art_inline_quick_expr,
            R.string.reader_art_inline_quick_outfit,
            R.string.reader_art_inline_quick_style
        ).map { app.getString(it) }
        assertSingleRowFiveButtons(labels.map { "reader-art-inline-quick-$it" })
        capture(name)
    }

    private fun renderArtQuickSheet(dark: Boolean, name: String) {
        val art = IllustrationEntity(
            id = 1, bookId = 1, chapterIndex = 11, sourceText = "细雨微凉的长廊下，银发少女手提暖灯回眸。",
            imagePath = "x.png", prompt = "1girl, silver hair, lantern corridor, gentle rain",
            recipeJson = "{}", createdAt = 1
        )
        val image = ReaderPageImage(imagePath = "x.png", chapterIndex = 11, charOffset = 0, illustrationId = 1)
        themed(dark) {
            Box(Modifier.fillMaxSize()) {
                ReaderArtQuickSheet(
                    image = image, art = art, palette = readerPalette(dark), onDismiss = {},
                    onOpenViewer = {}, onQuickEdit = {}, onLocate = {}, onRemove = { _ -> },
                    onRedrawInPlace = {}, onEditInPlace = {}, onOpenStudioPolish = {},
                    chapterTitle = "第十二章 · 山河夜色"
                )
            }
        }
        val labels = listOf(
            R.string.swarm_art_quick_refine,
            R.string.i18n_cleanup_art_quick_composition,
            R.string.i18n_cleanup_art_quick_expression,
            R.string.i18n_cleanup_art_quick_outfit,
            R.string.i18n_cleanup_art_quick_style
        ).map { app.getString(it) }
        assertSingleRowFiveButtons(labels.map { "reader-art-quick-$it" })
        capture(name)
    }

    @Test fun dayNight01ListenPlayerLight() = renderListenPlayer(false, "01_listen_player_light")
    @Test fun dayNight01ListenPlayerDark() = renderListenPlayer(true, "01_listen_player_dark")
    @Test fun dayNight02VnStageLight() = renderVnStage(false, "02_vn_stage_light")
    @Test fun dayNight02VnStageDark() = renderVnStage(true, "02_vn_stage_dark")
    @Test fun dayNight03ArtInlineEditLight() = renderInlineArt(false, "03_art_inline_edit_light")
    @Test fun dayNight03ArtInlineEditDark() = renderInlineArt(true, "03_art_inline_edit_dark")
    @Test fun dayNight04ArtQuickSheetLight() = renderArtQuickSheet(false, "04_art_quick_sheet_light")
    @Test fun dayNight04ArtQuickSheetDark() = renderArtQuickSheet(true, "04_art_quick_sheet_dark")

    companion object {
        private val OUT_DIR = File("build/outputs/ui-preview/v139-swarm-ui")

        @JvmStatic @AfterClass fun writeGalleryIndex() {
            val files = OUT_DIR.listFiles { f -> f.extension == "png" }?.sortedBy { it.name }.orEmpty()
            if (files.isEmpty()) return
            val cards = files.joinToString("\n") { f ->
                "<div class='card'><h3>${f.nameWithoutExtension}</h3><img src='${f.name}'/></div>"
            }
            File(OUT_DIR, "index.html").writeText(
                "<!doctype html><html><head><meta charset='utf-8'><title>v1.39 Swarm UI Preview</title>" +
                    "<style>body{font-family:system-ui;background:#f5f1e8;padding:24px}.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(300px,1fr));gap:18px}.card{background:#fff;border-radius:14px;padding:12px;box-shadow:0 2px 10px rgba(0,0,0,.06)}img{width:100%;border-radius:8px}</style>" +
                    "</head><body><h2>MoRead v1.39 Swarm Agent 1 · Day/Night &amp; Five-Button Row</h2><div class='grid'>$cards</div></body></html>"
            )
        }
    }
}
