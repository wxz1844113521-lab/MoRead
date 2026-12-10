package com.mozhi.reader.feature.bookshelf

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import com.mozhi.reader.core.database.entity.ShelfGroupEntity
import kotlin.math.abs

/** Ordered exactly like the bookshelf group picker: all, ungrouped, then groups top to bottom. */
internal data class ShelfGroupSelection(val groupId: Long?, val ungroupedOnly: Boolean)

internal fun shelfGroupSelections(groups: List<ShelfGroupEntity>): List<ShelfGroupSelection> = buildList {
    add(ShelfGroupSelection(groupId = null, ungroupedOnly = false))
    add(ShelfGroupSelection(groupId = null, ungroupedOnly = true))
    groups.filter { it.parentId == null }.forEach { parent ->
        add(ShelfGroupSelection(groupId = parent.id, ungroupedOnly = false))
        groups.filter { it.parentId == parent.id }.forEach { child ->
            add(ShelfGroupSelection(groupId = child.id, ungroupedOnly = false))
        }
    }
}

internal fun shelfGroupSelectionIndex(
    selections: List<ShelfGroupSelection>,
    groupId: Long?,
    ungroupedOnly: Boolean
): Int = selections.indexOfFirst { it.groupId == groupId && it.ungroupedOnly == ungroupedOnly }

/** Shared list/grid gesture resolution. Edges stop instead of wrapping, and search/selection disable switching. */
internal fun shelfGroupSwipeSelection(
    groups: List<ShelfGroupEntity>,
    selectedGroupId: Long?,
    ungroupedOnly: Boolean,
    dragDistance: Float,
    thresholdPx: Float,
    interactionsEnabled: Boolean = true
): ShelfGroupSelection? {
    if (!interactionsEnabled || abs(dragDistance) < thresholdPx) return null
    val selections = shelfGroupSelections(groups)
    if (groups.isEmpty() || selections.isEmpty()) return null
    val current = shelfGroupSelectionIndex(selections, selectedGroupId, ungroupedOnly).coerceAtLeast(0)
    val next = current + if (dragDistance < 0f) 1 else -1
    if (next !in selections.indices) return null
    return selections[next]
}

internal fun Modifier.shelfGroupSwipe(
    groups: List<ShelfGroupEntity>,
    selectedGroupId: Long?,
    ungroupedOnly: Boolean,
    selectionMode: Boolean,
    searchQuery: String,
    thresholdPx: Float,
    onSelectGroup: (Long?, Boolean) -> Unit,
    onSwipeActivity: (Boolean) -> Unit
): Modifier = pointerInput(groups, selectedGroupId, ungroupedOnly, selectionMode, searchQuery, thresholdPx) {
    if (selectionMode || searchQuery.isNotBlank()) return@pointerInput
    var dragDistance = 0f
    detectHorizontalDragGestures(
        onDragStart = { dragDistance = 0f; onSwipeActivity(true) },
        onDragEnd = {
            shelfGroupSwipeSelection(groups, selectedGroupId, ungroupedOnly, dragDistance, thresholdPx)
                ?.let { onSelectGroup(it.groupId, it.ungroupedOnly) }
            onSwipeActivity(false)
        },
        onDragCancel = { dragDistance = 0f; onSwipeActivity(false) }
    ) { _, delta -> dragDistance += delta }
}
