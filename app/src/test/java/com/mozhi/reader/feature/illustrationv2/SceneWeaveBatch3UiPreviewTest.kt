package com.mozhi.reader.feature.illustrationv2

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.inspector.WindowInspector
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.mozhi.reader.core.database.entity.AudiobookRoleEntity
import com.mozhi.reader.core.novel.NovelVnBeat
import com.mozhi.reader.core.novel.VnIllustrationAct
import com.mozhi.reader.core.speech.SegmentVoiceTake
import com.mozhi.reader.feature.listen.SegmentTuneContent
import com.mozhi.reader.feature.reader.novelvn.NovelVnUiState
import com.mozhi.reader.feature.reader.novelvn.VnBacklogDrawerContent
import com.mozhi.reader.feature.reader.novelvn.VnDialogueBox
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
class SceneWeaveBatch3UiPreviewTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()

    private fun writeScene(name: String, top: Int, bottom: Int, accent: Int): String {
        val w = 360
        val h = 240
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply {
            shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), top, bottom, Shader.TileMode.CLAMP)
        })
        c.drawCircle(w * 0.65f, h * 0.35f, h * 0.24f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent })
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

    private fun renderTuneMultiTake(dark: Boolean, name: String) {
        val roles = listOf(
            AudiobookRoleEntity(id = 1L, bookId = 1L, name = "旁白", kind = "NARRATOR", engine = "SYSTEM", voiceId = ""),
            AudiobookRoleEntity(id = 2L, bookId = 1L, name = "林晚", kind = "CHARACTER", engine = "AI", voiceId = "v1"),
            AudiobookRoleEntity(id = 3L, bookId = 1L, name = "沈砚", kind = "CHARACTER", engine = "AI", voiceId = "v2")
        )
        val takes = listOf(
            SegmentVoiceTake("t1", "/t1.mp3", "林晚", 2L, "平静克制，自然平稳"),
            SegmentVoiceTake("t2", "/t2.mp3", "林晚", 2L, "压低声音带一点试探，说完停顿半拍"),
            SegmentVoiceTake("t3", "/t3.mp3", "林晚", 2L, "微凉而清醒，尾音轻轻落定")
        )
        themed(dark) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                SegmentTuneContent(
                    originalText = "“你明明早就看见我站在廊下了，为什么还要等到雨停？”",
                    roles = roles,
                    initialRoleId = 2L,
                    initialInstruction = "压低声音带一点试探，说完停顿半拍",
                    isWorking = false,
                    progressLabel = null,
                    onRevoice = { _, _ -> },
                    onCancelRevoice = {},
                    allowSkipRole = false,
                    takes = takes,
                    adoptedTakeIndex = 1
                )
            }
        }
        capture(name)
    }

    private fun renderStageDialogue(dark: Boolean, narration: Boolean, name: String) {
        val beat = if (narration) {
            NovelVnBeat(
                index = 3, paragraphNo = 4, charStart = 80, charEnd = 140,
                text = "细雨落在青石阶上，檐灯把两个人的影子轻轻拉长。谁也没有先开口，唯有风声掠过竹梢。",
                speaker = null, place = "听雨廊", time = "子夜"
            )
        } else {
            NovelVnBeat(
                index = 4, paragraphNo = 5, charStart = 140, charEnd = 200,
                text = "林晚将伞沿微微抬高，目光平静地迎上他：“你明明早就看见我了，为什么一直不走？”",
                speaker = "林晚", face = "克制", place = "听雨廊", time = "子夜"
            )
        }
        themed(dark) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                androidx.compose.ui.graphics.Color(0xFF2B3F4A),
                                androidx.compose.ui.graphics.Color(0xFF1A2A32),
                                androidx.compose.ui.graphics.Color(0xFF0E171C)
                            )
                        )
                    ),
                contentAlignment = Alignment.BottomCenter
            ) {
                VnDialogueBox(
                    beat = beat,
                    visibleText = beat.text,
                    textRevealed = true,
                    currentIndex = beat.index,
                    total = 28,
                    hasNextChapter = true,
                    hasPrevChapter = false,
                    autoPlay = false,
                    onToggleAutoPlay = {},
                    onSpeak = {},
                    onPrev = {},
                    onNext = {},
                    onHideDialogue = {},
                    textSize = 16.5f,
                    textMaxHeight = 200.dp,
                    isSpeaking = !narration,
                    versionLabel = if (narration) null else "第2版",
                    onTune = {}
                )
            }
        }
        capture(name)
    }

    private fun renderBacklog(dark: Boolean, tab: Int, name: String) {
        val img1 = writeScene("act1-$name", Color.rgb(44, 62, 82), Color.rgb(122, 146, 160), Color.rgb(240, 214, 168))
        val img2 = writeScene("act2-$name", Color.rgb(74, 48, 66), Color.rgb(186, 128, 110), Color.rgb(255, 224, 178))
        val beats = listOf(
            NovelVnBeat(0, 1, 0, 30, "细雨落上青石台阶，檐灯在夜风中轻轻晃动。", place = "听雨廊", time = "子夜"),
            NovelVnBeat(1, 2, 30, 62, "“晚晚，雨太大了，先进屋吧。”", speaker = "沈砚", face = "关切", place = "听雨廊", time = "子夜"),
            NovelVnBeat(2, 3, 62, 96, "林晚站在石阶尽头，回眸望向灯火未熄的轩窗。", speaker = "林晚", face = "平静", place = "听雨廊", time = "子夜")
        )
        val acts = listOf(
            VnIllustrationAct(1, img1, 0, 0, "细雨落上青石台阶，檐灯在夜风中轻轻晃动，远处隐约传来更鼓声。"),
            VnIllustrationAct(2, img2, 2, 62, "林晚回眸望向轩窗，银白长发沾着细雨，琥珀色眼眸映着微弱暖光。")
        )
        val state = NovelVnUiState(
            loading = false,
            chapterTitle = "第一章 · 雨夜归人",
            beats = beats,
            currentBeatIndex = 2,
            illustrationActs = acts
        )
        themed(dark) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                VnBacklogDrawerContent(state = state, initialTab = tab, onBeat = {})
            }
        }
        capture(name)
    }

    @Test fun batch301TuneMultiTakeLight() = renderTuneMultiTake(false, "08_tune_multitake_light")
    @Test fun batch301TuneMultiTakeDark() = renderTuneMultiTake(true, "08_tune_multitake_dark")
    @Test fun batch302StageDialogueLight() = renderStageDialogue(false, narration = false, "09_stage_dialogue_light")
    @Test fun batch302StageDialogueDark() = renderStageDialogue(true, narration = false, "09_stage_dialogue_dark")
    @Test fun batch303StageNarrationLight() = renderStageDialogue(false, narration = true, "10_stage_narration_light")
    @Test fun batch303StageNarrationDark() = renderStageDialogue(true, narration = true, "10_stage_narration_dark")
    @Test fun batch304BacklogActsLight() = renderBacklog(false, tab = 0, "11_backlog_acts_light")
    @Test fun batch304BacklogActsDark() = renderBacklog(true, tab = 0, "11_backlog_acts_dark")
    @Test fun batch305BacklogLogLight() = renderBacklog(false, tab = 1, "12_backlog_log_light")
    @Test fun batch305BacklogLogDark() = renderBacklog(true, tab = 1, "12_backlog_log_dark")

    companion object {
        private val OUT_DIR = File("build/outputs/ui-preview/sceneweave-batch3")

        @JvmStatic @AfterClass fun writeGalleryIndex() {
            val files = OUT_DIR.listFiles { f -> f.extension == "png" }?.sortedBy { it.name }.orEmpty()
            if (files.isEmpty()) return
            val cards = files.joinToString("\n") { f ->
                "<div class='card'><h3>${f.nameWithoutExtension}</h3><img src='${f.name}'/></div>"
            }
            File(OUT_DIR, "index.html").writeText(
                "<!doctype html><html><head><meta charset='utf-8'><title>SceneWeave Batch 3 UI Preview</title>" +
                    "<style>body{font-family:system-ui;background:#f4f1ea;padding:24px}.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(300px,1fr));gap:18px}.card{background:#fff;border-radius:14px;padding:12px;box-shadow:0 2px 10px rgba(0,0,0,.06)}img{width:100%;border-radius:8px}</style>" +
                    "</head><body><h2>SceneWeave Batch 3 · Light & Dark Preview</h2><div class='grid'>$cards</div></body></html>"
            )
        }
    }
}
