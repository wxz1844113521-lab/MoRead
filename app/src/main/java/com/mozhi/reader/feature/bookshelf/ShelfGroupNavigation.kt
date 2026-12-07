package com.mozhi.reader.feature.bookshelf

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
