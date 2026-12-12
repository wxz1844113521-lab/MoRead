package com.mozhi.reader.feature.bookshelf

import com.mozhi.reader.core.database.entity.ShelfGroupEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class ShelfGroupNavigationTest {
    private val groups = listOf(
        ShelfGroupEntity(id = 1, name = "正常", createdAt = 1),
        ShelfGroupEntity(id = 3, name = "子分组", parentId = 1, createdAt = 1),
        ShelfGroupEntity(id = 2, name = "NSFW", createdAt = 1)
    )

    @Test
    fun `swipe order follows picker order including child groups`() {
        val selections = shelfGroupSelections(groups)

        assertEquals(
            listOf(
                ShelfGroupSelection(null, false),
                ShelfGroupSelection(null, true),
                ShelfGroupSelection(1, false),
                ShelfGroupSelection(3, false),
                ShelfGroupSelection(2, false)
            ),
            selections
        )
        assertEquals(3, shelfGroupSelectionIndex(selections, 3, false))
    }

    @Test
    fun `list and grid traversal reaches every picker selection and stops without wrapping`() {
        val selections = shelfGroupSelections(groups)
        var selected = selections.first()
        val forward = mutableListOf(selected)
        while (true) {
            selected = shelfGroupSwipeSelection(
                groups, selected.groupId, selected.ungroupedOnly,
                dragDistance = -120f, thresholdPx = 40f
            ) ?: break
            forward += selected
        }
        assertEquals(selections, forward)
        assertEquals(null, shelfGroupSwipeSelection(
            groups, forward.last().groupId, forward.last().ungroupedOnly,
            dragDistance = -120f, thresholdPx = 40f
        ))

        var backwardSelected = forward.last()
        val backward = mutableListOf(backwardSelected)
        while (true) {
            backwardSelected = shelfGroupSwipeSelection(
                groups, backwardSelected.groupId, backwardSelected.ungroupedOnly,
                dragDistance = 120f, thresholdPx = 40f
            ) ?: break
            backward += backwardSelected
        }
        assertEquals(selections.reversed(), backward)
        assertEquals(null, shelfGroupSwipeSelection(
            groups, backward.last().groupId, backward.last().ungroupedOnly,
            dragDistance = 120f, thresholdPx = 40f
        ))

        val child = shelfGroupSwipeSelection(
            groups, selectedGroupId = 1, ungroupedOnly = false,
            dragDistance = -120f, thresholdPx = 40f
        )
        assertEquals(ShelfGroupSelection(3, false), child)
        assertEquals("子分组", groups.first { it.id == child?.groupId }.name)
        assertEquals(3, shelfGroupSelectionIndex(selections, child!!.groupId, child.ungroupedOnly))
    }

    @Test
    fun `search selection mode short drag and empty groups do not switch`() {
        val target = { enabled: Boolean, distance: Float ->
            shelfGroupSwipeSelection(
                groups, selectedGroupId = 1, ungroupedOnly = false,
                dragDistance = distance, thresholdPx = 40f, interactionsEnabled = enabled
            )
        }
        assertEquals(null, target(false, -120f))
        assertEquals(null, target(true, -39f))
        assertEquals(ShelfGroupSelection(3, false), target(true, -40f))

        assertEquals(
            null,
            shelfGroupSwipeSelection(
                emptyList(), selectedGroupId = null, ungroupedOnly = false,
                dragDistance = -120f, thresholdPx = 40f
            )
        )
    }

    @Test
    fun `predictive release chooses one neighbor and stops at the ends`() {
        val selections = shelfGroupSelections(groups)
        val all = selections.first()
        assertEquals(selections[1], predictiveShelfGroupSelection(selections, all, -20f, -900f, 100f))
        assertNull(predictiveShelfGroupSelection(selections, all, -20f, 500f, 100f))
        assertNull(predictiveShelfGroupSelection(selections, all, -12f, 0f, 100f))
        assertNotNull(predictiveShelfGroupSelection(selections, all, -100f, 0f, 100f))
        assertNull(predictiveShelfGroupSelection(selections, selections.last(), -100f, 0f, 100f))
        assertEquals(selections[1], predictiveShelfGroupSelection(selections, all, -900f, -3_000f, 100f))
    }
}
