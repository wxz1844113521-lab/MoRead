package com.mozhi.reader.feature.reader

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.mozhi.reader.core.datastore.*
import com.mozhi.reader.ui.theme.MoReadTheme
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReaderExperienceUiTest {
    @get:Rule val compose = createComposeRule()
    private val pick = ReaderImagePickState().apply { start(true); select(0, 0..9); select(0, 30..49) }
    private val palette = readerPalette(ReaderTheme.DARK, true, androidx.compose.ui.graphics.Color(0xFFB85E42))

    private fun render(content: @Composable () -> Unit) = compose.setContent { MoReadTheme {
        Box(Modifier.fillMaxSize().background(palette.background)) {
            Text("雪夜行\n\n窗外落着细雪。她推开窗，望向街角的灯火。\n\n选择的段落可以跨页保留。",
                color = palette.onBackground, modifier = Modifier.padding(24.dp))
            Box(Modifier.align(Alignment.BottomCenter)) { content() }
        }
    } }

    @Test fun compactSelectionShowsDiscreteCountAndModeDoesNotClearSelection() {
        render { ReaderImagePickBar(pick, {}, palette) }
        compose.onNodeWithText("已选 2 段").assertIsDisplayed()
        compose.onNodeWithText("选段").performClick()
        assertEquals(listOf(0..9, 30..49), pick.ranges)
        compose.onNodeWithText("选字").performClick()
        capture("03-reader-selection-bar")
        compose.onNodeWithContentDescription("关闭").performClick()
        assertFalse(pick.active)
    }

    @Test fun emptyPickOffersWholeChapterAndSelectionRestoresManualAction() {
        pick.start(true)
        var chapters = 0
        var selections = 0
        render { ReaderImagePickBar(pick, { selections++ }, palette) { chapters++ } }
        compose.onNodeWithText("整章配图").assertIsDisplayed().performClick()
        assertEquals(1, chapters)
        assertEquals(0, selections)
        compose.runOnIdle { pick.select(2, 3..9) }
        compose.onNodeWithText("整章配图").assertDoesNotExist()
        compose.onNodeWithText("生图").performClick()
        assertEquals(1, selections)
        assertEquals(1, chapters)
    }

    private fun bar(ids: List<String> = ReaderBottomBarItems.DEFAULT, imageClick: () -> Unit = {}, search: () -> Unit = {},
        chapter: (() -> Unit)? = null) {
        render { ReaderBottomBar(.26f, "12 / 42 页", palette, {}, {}, {}, {}, {}, {}, {}, {},
            pick, imageClick, { pick.mode(it) }, ids = ids, onSearch = search, onIllustrateChapter = chapter) }
    }

    @Test fun imageMenuLaunchesWholeChapterWithoutStartingManualSelection() {
        pick.cancel()
        var chapters = 0
        bar(imageClick = { pick.start() }, chapter = { chapters++ })
        compose.onNodeWithTag("reader-image-button").performTouchInput { longClick() }
        compose.onNodeWithTag("reader-image-chapter").assertIsDisplayed().performClick()
        compose.onNodeWithTag("reader-image-mode-menu").assertDoesNotExist()
        assertEquals(1, chapters)
        assertFalse(pick.active)
    }

    @Test fun hiddenActionsRemainInMoreAndDarkSurfacesAreOpaque() {
        var searched = 0
        bar(search = { searched++ })
        assertEquals(1f, palette.glass.alpha)
        assertEquals(1f, palette.glassStrong.alpha)
        compose.onNodeWithText("更多").performClick()
        compose.onNodeWithText("书内搜索").assertIsDisplayed().performClick()
        assertEquals(1, searched)
        compose.onNodeWithText("更多").performClick()
        capture("04-reader-dark-toolbar")
    }

    @Test fun longPressOpensCenteredMenuWithoutClickOrSelectionMutation() {
        var clicked = 0
        bar(imageClick = { clicked++ })
        val before = pick.ranges
        compose.onNodeWithTag("reader-image-button").performTouchInput { longClick() }
        assertEquals(0, clicked)
        compose.onNodeWithTag("reader-image-mode-true").assertIsSelected()
        val bounds = compose.onNodeWithTag("reader-image-mode-menu").fetchSemanticsNode().boundsInRoot
        assertTrue(bounds.width <= 320f)
        capture("07-image-mode-menu")
        compose.onNodeWithTag("reader-image-mode-false").performClick()
        assertEquals(before, pick.ranges)
        assertFalse(pick.paragraph)
        compose.onNodeWithTag("reader-image-button").performClick()
        assertEquals(1, clicked)
    }

    @Test fun editorDraftCancelsAndOnlyExplicitSaveCommitsAtLargeFont() {
        var saved: List<String>? = null
        var dismissed = 0
        compose.setContent { MoReadTheme {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.4f)) {
                ReaderBottomBarEditor(ReaderBottomBarItems.DEFAULT, palette, { dismissed++ }, { saved = it })
            }
        } }
        compose.onAllNodesWithContentDescription("移入更多").onFirst().performClick()
        assertNull(saved)
        compose.onNodeWithTag("secondary-page-list").performScrollToNode(hasText("取消"))
        compose.onNodeWithText("取消").performClick()
        assertEquals(1, dismissed)
        assertNull(saved)
        compose.onNodeWithTag("secondary-page-list").performScrollToNode(hasText("恢复默认"))
        compose.onNodeWithText("恢复默认").performClick()
        capture("06-bottom-bar-editor")
        compose.onNodeWithTag("secondary-page-list").performScrollToNode(hasTestTag("dock-save"))
        compose.onNodeWithTag("dock-save").performClick()
        assertEquals(ReaderBottomBarItems.DEFAULT, saved)
    }

    private fun capture(name: String) = compose.runOnIdle {
        val view = WindowInspector.getGlobalWindowViews().last { it.isShown && it.width > 0 }
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        File("build/outputs/painpoints-redesign/$name.png").apply { parentFile.mkdirs() }
            .outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
}
