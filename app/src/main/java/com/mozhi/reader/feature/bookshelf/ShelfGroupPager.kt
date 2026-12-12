package com.mozhi.reader.feature.bookshelf

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.flow.distinctUntilChanged

/** One real page per group. Lazy list/grid savers live under the group's stable key. */
@Composable
internal fun ShelfGroupPager(
    state: BookshelfUiState,
    searchQuery: String,
    onSelect: (Long?, Boolean) -> Unit,
    content: @Composable (BookshelfUiState) -> Unit
) {
    val choices = remember(state.groups) { shelfGroupSelections(state.groups) }
    val selection = ShelfGroupSelection(state.filter.groupId, state.filter.ungroupedOnly)
    val pager = rememberPagerState(initialPage = choices.indexOf(selection).coerceAtLeast(0)) { choices.size }
    val holder = rememberSaveableStateHolder()
    val currentSelect by rememberUpdatedState(onSelect)
    var published by remember { mutableStateOf(selection) }
    val enabled = !state.isSelectionMode && searchQuery.isBlank() && state.groups.isNotEmpty()
    LaunchedEffect(selection, choices) {
        // External group selection (including deletion) goes straight to that page.
        if (selection != published) {
            published = selection
            pager.scrollToPage(choices.indexOf(selection).coerceAtLeast(0))
        }
    }
    LaunchedEffect(pager, choices, enabled) {
        snapshotFlow { pager.settledPage to pager.isScrollInProgress }
            .distinctUntilChanged().collect { (page, scrolling) ->
                if (!scrolling && enabled) choices.getOrNull(page)?.let { landed ->
                    if (landed != published) {
                        published = landed
                        currentSelect(landed.groupId, landed.ungroupedOnly)
                    }
                }
            }
    }
    HorizontalPager(
        state = pager, key = { choices[it].storageKey }, userScrollEnabled = enabled,
        modifier = Modifier.fillMaxSize().testTag("shelf-group-pager")
    ) { index ->
        val group = choices[index]
        holder.SaveableStateProvider(group.storageKey) {
            val filter = state.filter.copy(groupId = group.groupId, ungroupedOnly = group.ungroupedOnly)
            val books = remember(state.allBooks, state.tagRefs, filter) {
                filterShelfBooks(state.allBooks, state.tagRefs, filter)
            }
            val pageState = if (group == selection || searchQuery.isNotBlank()) state
                else state.copy(filter = filter, books = books)
            content(pageState)
        }
    }
}

private val ShelfGroupSelection.storageKey: String
    get() = if (ungroupedOnly) "ungrouped" else groupId?.let { "group:$it" } ?: "all"
