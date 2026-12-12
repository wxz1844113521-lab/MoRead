package com.mozhi.reader.feature.bookshelf

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.core.database.entity.label
import com.mozhi.reader.R

@Composable
internal fun LibraryToolbar(
    bookCount: Int,
    searching: Boolean,
    state: BookshelfUiState,
    onSelectGroup: (Long?, Boolean) -> Unit,
    onToggleTagFilter: (Long) -> Unit,
    onOpenShelfGroups: () -> Unit,
    transientGroupBarVisible: Boolean = false,
    onTransientGroupBarSelected: () -> Unit = {},
    groupMotion: ShelfGroupMotionState? = null,
) {
    var groupMenuExpanded by remember { mutableStateOf(false) }
    val filter = state.filter
    val countLabel = pluralStringResource(
        if (searching) R.plurals.shelf_group_search_count else R.plurals.shelf_group_book_count,
        bookCount, bookCount)
    val sortLabel = stringResource(if (state.readingOrderAffectsShelf)
        R.string.shelf_group_recent_order else R.string.shelf_group_manual_order)
    Column(
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box {
                Column {
                    ShelfGroupHeading(
                        state = state,
                        motion = groupMotion,
                        expanded = transientGroupBarVisible && !searching,
                        onOpenMenu = { groupMenuExpanded = true },
                        onSelectGroup = { groupId, ungrouped ->
                            onSelectGroup(groupId, ungrouped)
                            onTransientGroupBarSelected()
                        }
                    )
                    Text(
                        text = buildString {
                            append(countLabel)
                            filter.readState?.let { append(" · ").append(it.label()) }
                            if (!searching && !filter.isActive) {
                                append(" · ").append(sortLabel)
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp).testTag("shelf-group-counts")
                    )
                }
                ShelfGroupDropdown(
                    expanded = groupMenuExpanded,
                    onDismiss = { groupMenuExpanded = false },
                    groups = state.groups,
                    groupCounts = state.groupCounts,
                    selectedGroupId = filter.groupId,
                    ungroupedOnly = filter.ungroupedOnly,
                    onSelect = onSelectGroup,
                    onCreate = { groupMenuExpanded = false; onOpenShelfGroups() },
                    onManage = { groupMenuExpanded = false; onOpenShelfGroups() }
                )
            }
        }
        ShelfTagIndex(
            tags = state.tags.filter { it.id in filter.tagIds },
            selectedTagIds = filter.tagIds,
            onToggle = onToggleTagFilter,
            onClear = { filter.tagIds.forEach(onToggleTagFilter) },
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

