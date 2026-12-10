package com.mozhi.reader.feature.reader.novelvn

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.inspector.WindowInspector
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import coil3.SingletonImageLoader
import com.mozhi.reader.core.datastore.StageSettings
import com.mozhi.reader.R
import com.mozhi.reader.core.novel.NovelVnActor
import com.mozhi.reader.core.novel.NovelVnBeat
import com.mozhi.reader.feature.workbench.WorkbenchVisualApplication
import com.mozhi.reader.ui.theme.MoReadTheme
import java.io.File
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = WorkbenchVisualApplication::class, qualifiers = "zh-rCN-w411dp-h891dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VnStageUiTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication() as WorkbenchVisualApplication
    private var loader: coil3.ImageLoader? = null
    @Before fun images() { loader = app.newImageLoader(app); SingletonImageLoader.setUnsafe(loader!!) }
    @After fun close() { SingletonImageLoader.reset(); loader?.shutdown() }

    private fun artwork(name: String, actor: Boolean): String {
        val bitmap = Bitmap.createBitmap(if (actor) 300 else 1000, if (actor) 1000 else 700, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        if (actor) {
            paint.color = Color.rgb(25, 34, 42); canvas.drawOval(103f, 26f, 197f, 185f, paint)
            paint.color = Color.rgb(227, 199, 173); canvas.drawOval(115f, 51f, 185f, 165f, paint)
            paint.color = if (name.endsWith("a")) Color.rgb(190, 209, 196) else Color.rgb(97, 133, 151)
            val robe = Path().apply { moveTo(116f, 161f); lineTo(65f, 260f); lineTo(32f, 636f); lineTo(268f, 636f); lineTo(235f, 260f); lineTo(184f, 161f); close() }
            canvas.drawPath(robe, paint)
            paint.color = Color.rgb(40, 57, 65); canvas.drawRect(90f, 630f, 132f, 965f, paint); canvas.drawRect(169f, 630f, 211f, 965f, paint)
            paint.color = Color.rgb(226, 214, 179); canvas.drawRect(143f, 175f, 151f, 625f, paint)
        } else {
            canvas.drawColor(Color.rgb(51, 79, 91))
            paint.color = Color.rgb(221, 208, 173); canvas.drawCircle(765f, 128f, 62f, paint)
            paint.color = Color.rgb(31, 57, 65)
            val hills = Path().apply { moveTo(0f, 520f); lineTo(180f, 220f); lineTo(390f, 460f); lineTo(650f, 270f); lineTo(1000f, 550f); lineTo(1000f, 700f); lineTo(0f, 700f); close() }
            canvas.drawPath(hills, paint)
            paint.color = Color.rgb(17, 41, 49); canvas.drawRect(0f, 570f, 1000f, 700f, paint)
            paint.color = Color.LTGRAY; paint.textSize = 15f; canvas.drawText("SYNTHETIC QA ART", 20f, 670f, paint)
        }
        val file = File(app.cacheDir, "$name.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }; bitmap.recycle()
        return file.absolutePath
    }

    private fun state(withArt: Boolean = false): NovelVnUiState {
        val actors = if (withArt) listOf(NovelVnActor("沈遥", artwork("actor-a", true), active = true),
            NovelVnActor("陆川", artwork("actor-b", true), slot = 1)) else emptyList()
        return NovelVnUiState(loading = false, bookTitle = "合成验收样书", chapterTitle = "第十二章 · 山河夜色", hasStageMarks = true,
            beats = listOf(NovelVnBeat(0, 1, 0, 34, "“山风停了。”沈遥望向远处，灯火正沿着长街一盏盏亮起。", "沈遥", "平静", "江畔长街", "入夜",
                backgroundPath = if (withArt) artwork("scene", false) else null, actors = actors)))
    }

    @Test fun toolsHideRevealAndModalOrBackgroundSuspendsTheTimer() {
        var blocked by mutableStateOf(false)
        var fullscreen by mutableStateOf(true)
        lateinit var chrome: VnChromeState
        compose.mainClock.autoAdvance = false
        compose.setContent { chrome = rememberVnChromeState(fullscreen, blocked) }
        compose.mainClock.advanceTimeBy(3_000); compose.runOnIdle { assertTrue(chrome.toolsVisible) }
        compose.mainClock.advanceTimeBy(500); compose.runOnIdle { assertFalse(chrome.toolsVisible); chrome.revealTools(); blocked = true }
        applyUiChanges()
        compose.mainClock.advanceTimeBy(6_000); compose.runOnIdle { assertTrue(chrome.toolsVisible); blocked = false }
        applyUiChanges()
        compose.mainClock.advanceTimeBy(3_500); compose.runOnIdle { assertFalse(chrome.toolsVisible); fullscreen = false }
        applyUiChanges()
        compose.mainClock.advanceTimeBy(6_000); compose.runOnIdle { assertTrue(chrome.toolsVisible) }
    }

    @Test fun hidingDialogueFirstTapRestoresWithoutAdvancingAndBackRestoresChrome() {
        val chrome = VnChromeState()
        var advanced = 0
        show(state(), chrome, onAdvance = { advanced++ })
        compose.onNodeWithTag("vn-hide-dialogue").performClick()
        compose.onNodeWithTag("vn-dialogue").assertDoesNotExist()
        compose.onNodeWithTag("vn-stage").performTouchInput { click(center) }
        compose.onNodeWithTag("vn-dialogue").assertIsDisplayed()
        assertEquals(0, advanced)
        compose.onNodeWithTag("vn-dialogue-text").performClick(); assertEquals(1, advanced)
        compose.runOnIdle { chrome.hideTools(); assertTrue(chrome.restoreBeforeExit()); assertFalse(chrome.restoreBeforeExit()) }
    }

    @Test fun portraitArtworkStaysInPlaceWhenToolsOrDialogueHide() {
        val chrome = VnChromeState()
        show(state(true), chrome)
        awaitActors()
        val bounds = compose.onNodeWithContentDescription("沈遥").getUnclippedBoundsInRoot()
        screenshot("portrait")
        compose.runOnIdle { chrome.hideTools() }
        compose.onNodeWithTag("vn-reveal-tools").performClick()
        compose.runOnIdle { chrome.hideDialogue() }
        assertEquals(bounds, compose.onNodeWithContentDescription("沈遥").getUnclippedBoundsInRoot())
        screenshot("portrait-art-only")
    }

    @Test @Config(qualifiers = "zh-rCN-w891dp-h411dp-land-mdpi")
    fun landscapeDialogueLeavesRoomForActors() {
        show(state(true), VnChromeState()); awaitActors()
        val panel = compose.onNodeWithTag("vn-dialogue").getUnclippedBoundsInRoot()
        val stage = compose.onNodeWithTag("vn-stage").getUnclippedBoundsInRoot()
        assertTrue(panel.bottom - panel.top < (stage.bottom - stage.top) * .52f)
        compose.onNodeWithTag("vn-fullscreen").assertIsDisplayed()
        screenshot("landscape")
    }

    @Test @Config(qualifiers = "w320dp-h690dp-port-mdpi")
    fun narrowUnmarkedStageKeepsEveryControlReachableWithLargeText() {
        val beat = state().currentBeat!!.copy(text = "这是一段用于验证长文本滚动的原文。".repeat(30))
        val state = state().copy(hasStageMarks = false, beats = listOf(beat, beat.copy(index = 1)))
        compose.setContent { MoReadTheme { VnReadingStage(state, StageSettings(novelMotion = false, novelTextSize = 26f), VnChromeState(),
            beat.text, true, false, false, null, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}) } }
        compose.onNodeWithContentDescription(app.getString(R.string.vn_next_line)).assertIsDisplayed()
        compose.onNodeWithTag("vn-fullscreen").assertIsDisplayed()
        compose.onNodeWithTag("vn-hide-dialogue").assertIsDisplayed()
        compose.onNodeWithTag("vn-dialogue-text").performTouchInput { swipeUp() }
        screenshot("narrow-large-text")
    }

    private fun show(state: NovelVnUiState, chrome: VnChromeState, onAdvance: () -> Unit = {}) {
        compose.setContent { MoReadTheme { VnReadingStage(state, StageSettings(novelMotion = false), chrome,
            state.currentBeat!!.text, true, false, false, null, {}, {}, onAdvance, {}, {}, {}, {}, chrome::hideDialogue, {}, {}, {}, {}) } }
    }
    private fun awaitActors() = compose.waitUntil(15_000) { compose.onAllNodesWithContentDescription("沈遥").fetchSemanticsNodes().isNotEmpty() }
    private fun applyUiChanges() {
        // With autoAdvance=false, publish external snapshots before sending a recomposition frame.
        compose.waitForIdle()
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
    }
    private fun screenshot(name: String) {
        compose.runOnIdle {
            val view = WindowInspector.getGlobalWindowViews().last { it.isShown && it.width > 0 }
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            File("build/outputs/vn-visual/$name.png").apply { parentFile.mkdirs() }.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
    }
}
