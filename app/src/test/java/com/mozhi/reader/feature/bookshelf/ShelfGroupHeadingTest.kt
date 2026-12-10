package com.mozhi.reader.feature.bookshelf

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.mozhi.reader.core.database.entity.ShelfGroupEntity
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
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w393dp-h851dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShelfGroupHeadingTest {
    @get:Rule val compose = createComposeRule()
    private val groups = listOf(
        ShelfGroupEntity(id = 1, name = "科幻", createdAt = 1),
        ShelfGroupEntity(id = 2, name = "历史", createdAt = 1),
        ShelfGroupEntity(id = 3, name = "这是一个很长的分组名称，用于检查标题与胶囊边界", createdAt = 1)
    )
    private var expanded by mutableStateOf(false)
    private var selected by mutableStateOf<Long?>(1)
    private lateinit var root: View

    private fun render() {
        expanded = false
        selected = 1
        compose.mainClock.autoAdvance = false
        compose.setContent { MoReadTheme {
            root = LocalView.current.rootView
            Box(Modifier.width(353.dp)) {
                LibraryToolbar(0, false,
                    BookshelfUiState(groups = groups, filter = ShelfFilter(groupId = selected)),
                    { id, _ -> selected = id }, {}, {}, expanded)
            }
        } }
        frame()
    }
    private fun frame(ms: Long = 16) {
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(ms)
        compose.waitForIdle()
    }
    private fun width() = compose.onNodeWithTag("shelf-group-heading-surface").fetchSemanticsNode().boundsInRoot.width
    private fun countBounds() = compose.onNodeWithText("0 本").fetchSemanticsNode().boundsInRoot

    @Test fun capsuleActuallyGrowsAndShrinksWithoutMovingCountsOrOverlappingTheTitle() {
        render()
        val initial = width()
        val counts = countBounds()
        capture("heading-closed")
        compose.runOnIdle { expanded = true }; frame()
        frame(100)
        val early = width()
        capture("heading-opening-100ms")
        frame(140)
        val middle = width()
        capture("heading-opening-240ms")
        frame(300)
        val opened = width()
        assertTrue("The container must change width over several frames", initial < early && early < middle && middle < opened)
        assertEquals(counts, countBounds())
        compose.onNodeWithTag("shelf-group-heading").assertDoesNotExist()
        compose.onNodeWithTag("transient-shelf-group-bar").assertIsDisplayed()
        capture("heading-open")
        compose.runOnIdle { expanded = false }; frame(); frame(220)
        assertTrue(width() in (initial + 1)..(opened - 1))
        assertEquals(counts, countBounds())
        capture("heading-closing-220ms")
        frame(350)
        assertEquals(initial, width(), 1f)
        compose.onNodeWithTag("transient-shelf-group-bar").assertDoesNotExist()
        compose.onNodeWithTag("shelf-group-heading").assertIsDisplayed()
        capture("heading-restored")
    }

    @Test fun quickReversalAndLongSelectionKeepTheContainerInsideItsSlot() {
        render()
        compose.runOnIdle { expanded = true }; frame(); frame(240)
        val prior = width()
        compose.runOnIdle { expanded = false }; frame()
        assertTrue("Reversal must resume the current shape", kotlin.math.abs(width() - prior) < 40f)
        frame(80)
        compose.runOnIdle { expanded = true; selected = 3 }; frame(); frame(600)
        compose.onNodeWithTag("transient-shelf-group-3").assertIsSelected().assertIsDisplayed()
        compose.runOnIdle { expanded = false }; frame(); frame(600)
        val slot = compose.onNodeWithTag("shelf-group-slot").fetchSemanticsNode().boundsInRoot
        val heading = compose.onNodeWithTag("shelf-group-heading").fetchSemanticsNode().boundsInRoot
        assertTrue(heading.left >= slot.left && heading.right <= slot.right)
        assertEquals(slot.height, heading.height, 1f)
        capture("heading-long-name")
    }

    private fun capture(name: String) = compose.runOnIdle {
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        File("build/reports/shelf-heading/$name.png").apply { parentFile.mkdirs() }
            .outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
}
