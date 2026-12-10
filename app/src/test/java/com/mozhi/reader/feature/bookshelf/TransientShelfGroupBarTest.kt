package com.mozhi.reader.feature.bookshelf

import android.app.Application
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.*
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.mozhi.reader.core.database.entity.ShelfGroupEntity
import com.mozhi.reader.ui.theme.MoReadTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h740dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TransientShelfGroupBarTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun barShowsCurrentSelectionAndSelectsNeighboringGroup() {
        val groups = listOf(
            ShelfGroupEntity(id = 1, name = "科幻", createdAt = 1),
            ShelfGroupEntity(id = 2, name = "历史", createdAt = 1)
        )
        var selected: Pair<Long?, Boolean>? = null
        compose.setContent {
            MoReadTheme {
                TransientShelfGroupBar(
                    groups = groups,
                    selectedGroupId = 1,
                    ungroupedOnly = false,
                    onSelect = { id, ungrouped -> selected = id to ungrouped }
                )
            }
        }

        compose.onNodeWithTag("transient-shelf-group-bar").assertExists()
        compose.onNodeWithTag("transient-shelf-group-1").assertIsSelected()
        compose.onNodeWithTag("transient-shelf-group-2").performClick()
        assertEquals(2L to false, selected)
    }

    @Test
    fun barWaitsForSwipeToFinishThenHidesAfterPause() {
        compose.mainClock.autoAdvance = false
        val groups = listOf(ShelfGroupEntity(id = 1, name = "科幻", createdAt = 1))
        lateinit var motion: ShelfGroupMotionState
        compose.setContent {
            MoReadTheme {
                motion = rememberShelfGroupMotion(groups, selectedGroupId = null, ungroupedOnly = false)
            }
        }
        compose.waitForIdle()
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()

        compose.runOnIdle { motion.onSwipeActivity(active = true) }
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_600)
        compose.waitForIdle()
        assertTrue(compose.runOnIdle { motion.barVisible })

        compose.runOnIdle { motion.onSwipeActivity(active = false) }
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_300)
        compose.waitForIdle()
        assertTrue(compose.runOnIdle { motion.barVisible })
        compose.mainClock.advanceTimeBy(120)
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        assertFalse(compose.runOnIdle { motion.barVisible })
    }

    @Test
    fun transientBarOccupiesCurrentGroupHeadingInsteadOfAddingASecondRow() {
        val state = BookshelfUiState(
            groups = listOf(ShelfGroupEntity(id = 1, name = "科幻", createdAt = 1)),
            filter = ShelfFilter(ungroupedOnly = true)
        )
        compose.setContent {
            MoReadTheme {
                LibraryToolbar(
                    bookCount = 0,
                    searching = false,
                    state = state,
                    onSelectGroup = { _, _ -> },
                    onToggleTagFilter = {},
                    onOpenShelfGroups = {},
                    transientGroupBarVisible = true
                )
            }
        }
        compose.waitForIdle()

        val slot = compose.onNodeWithTag("shelf-group-slot").fetchSemanticsNode().boundsInRoot
        val bar = compose.onNodeWithTag("transient-shelf-group-bar").fetchSemanticsNode().boundsInRoot
        val count = compose.onNodeWithTag("shelf-group-counts").fetchSemanticsNode().boundsInRoot
        assertTrue(slot.width >= bar.width)
        assertEquals(slot.top, bar.top, 1f)
        assertEquals(slot.bottom, bar.bottom, 1f)
        assertTrue(bar.bottom < count.top)
    }
}
