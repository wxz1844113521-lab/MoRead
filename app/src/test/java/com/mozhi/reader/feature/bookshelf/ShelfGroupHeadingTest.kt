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
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w353dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShelfGroupHeadingTest {
    @get:Rule val compose = createComposeRule()
    private var selected by mutableStateOf<Long?>(1)
    private var transient by mutableStateOf(false)
    private lateinit var root: View
    private val groups = listOf(ShelfGroupEntity(id = 1, name = "科幻", createdAt = 1),
        ShelfGroupEntity(id = 2, name = "一个很长的分组名称用于检查窄屏标题边界", createdAt = 1))

    private fun render() = compose.setContent { MoReadTheme {
        root = LocalView.current.rootView
        Box(Modifier.width(320.dp)) {
            LibraryToolbar(6, false, BookshelfUiState(groups = groups, filter = ShelfFilter(groupId = selected)),
                { id, _ -> selected = id }, {}, {}, transient)
        }
    } }

    @Test fun headingRemainsCompactWhenPagerIsSwiped() {
        render()
        val initial = compose.onNodeWithTag("shelf-group-heading").fetchSemanticsNode().boundsInRoot
        compose.runOnIdle { transient = true }
        compose.onNodeWithTag("shelf-group-heading").assertIsDisplayed()
        assertEquals(initial, compose.onNodeWithTag("shelf-group-heading").fetchSemanticsNode().boundsInRoot)
        compose.onNodeWithTag("shelf-group-heading-surface").assertDoesNotExist()
        compose.onNodeWithTag("transient-shelf-group-bar").assertDoesNotExist()
        capture("shelf-heading")
    }

    @Test fun longTitleFitsNarrowScreenAndGroupMenuRemainsReachable() {
        render()
        compose.runOnIdle { selected = 2 }
        val bounds = compose.onNodeWithTag("shelf-group-heading").fetchSemanticsNode().boundsInRoot
        assertTrue(bounds.width <= 280f)
        compose.onNodeWithTag("shelf-group-heading").performClick()
        compose.onAllNodesWithText("科幻").onFirst().assertIsDisplayed()
        capture("shelf-group-menu")
    }

    private fun capture(name: String) = compose.runOnIdle {
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        File("build/outputs/painpoints-redesign/$name.png").apply { parentFile.mkdirs() }
            .outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
}
