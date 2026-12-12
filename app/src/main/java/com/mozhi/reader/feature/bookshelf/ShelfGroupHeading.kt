package com.mozhi.reader.feature.bookshelf

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R

/** A stable heading, rather than a second navigation bar appearing during every swipe. */
@Composable
internal fun ShelfGroupHeading(
    state: BookshelfUiState,
    expanded: Boolean,
    motion: ShelfGroupMotionState? = null,
    onOpenMenu: () -> Unit,
    onSelectGroup: (Long?, Boolean) -> Unit
) {
    val title = when {
        state.filter.ungroupedOnly -> stringResource(R.string.sidebar_ungrouped)
        state.filter.groupId == null -> stringResource(R.string.shelf_group_all)
        else -> state.selectedGroupName
    }
    Row(
        Modifier.heightIn(min = 48.dp).widthIn(max = 280.dp)
            .clickable(onClick = onOpenMenu).testTag("shelf-group-heading"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        Icon(Icons.Outlined.ExpandMore, stringResource(R.string.shelf_group_choose),
            modifier = Modifier.padding(start = 4.dp))
    }
}
