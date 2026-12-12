package com.mozhi.reader.feature.bookshelf

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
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
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShelfGroupPagerTest {
    @get:Rule val compose = createComposeRule()
    private var state by mutableStateOf(BookshelfUiState(groups = (1L..3L).map {
        ShelfGroupEntity(it, "分组 $it", createdAt = 1)
    }))
    private var search by mutableStateOf("")
    private val positions = mutableMapOf<String, LazyListState>()
    private fun render() = compose.setContent { MoReadTheme {
        ShelfGroupPager(state, search, { id, ungrouped ->
            state = state.copy(filter = state.filter.copy(groupId = id, ungroupedOnly = ungrouped))
        }) { page ->
            val key = if (page.filter.ungroupedOnly) "ungrouped" else page.filter.groupId?.toString() ?: "all"
            val list = rememberLazyListState()
            SideEffect { positions[key] = list }
            LazyColumn(state = list, modifier = Modifier.fillMaxSize().testTag("page-$key")) {
                items(60) { Text("$key · 书籍 $it", Modifier.fillMaxWidth().height(64.dp)) }
            }
        }
    } }

    @Test fun realAdjacentPageFollowsFingerAndGroupsRestoreIndependentVerticalPositions() {
        render()
        compose.onNodeWithTag("page-all").performScrollToIndex(12)
        compose.onNodeWithTag("shelf-group-pager").performTouchInput {
            down(center); moveBy(Offset(-220f, 0f), 300)
        }
        compose.onNodeWithTag("page-ungrouped").assertIsDisplayed()
        capture()
        compose.onNodeWithTag("shelf-group-pager").performTouchInput { up() }
        compose.waitUntil { state.filter.ungroupedOnly }
        compose.onNodeWithTag("page-ungrouped").performScrollToIndex(5)
        compose.onNodeWithTag("shelf-group-pager").performTouchInput { swipeLeft() }
        compose.waitUntil { state.filter.groupId == 1L }
        compose.onNodeWithTag("shelf-group-pager").performTouchInput { swipeRight() }
        compose.waitUntil { state.filter.ungroupedOnly }
        compose.runOnIdle { assertEquals(5, positions.getValue("ungrouped").firstVisibleItemIndex) }
        compose.onNodeWithTag("shelf-group-pager").performTouchInput { swipeRight() }
        compose.waitUntil { state.filter.groupId == null && !state.filter.ungroupedOnly }
        compose.runOnIdle { assertEquals(12, positions.getValue("all").firstVisibleItemIndex) }
    }

    @Test fun searchAndSelectionBlockHorizontalPagingWhileVerticalListStillScrolls() {
        render()
        compose.runOnIdle { search = "book" }
        compose.onNodeWithTag("shelf-group-pager").performTouchInput { swipeLeft() }
        assertFalse(state.filter.ungroupedOnly)
        compose.runOnIdle { search = ""; state = state.copy(selectionActive = true, selectedBookIds = setOf(1L)) }
        compose.onNodeWithTag("shelf-group-pager").performTouchInput { swipeLeft() }
        assertFalse(state.filter.ungroupedOnly)
        compose.onNodeWithTag("page-all").performTouchInput { swipeUp() }
        compose.runOnIdle { assertTrue(positions.getValue("all").firstVisibleItemIndex > 0) }
    }

    private fun capture() = compose.runOnIdle {
        val view = WindowInspector.getGlobalWindowViews().last { it.isShown && it.width > 0 }
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        File("build/outputs/painpoints-redesign/02-shelf-group-pager.png").apply { parentFile.mkdirs() }
            .outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
}
