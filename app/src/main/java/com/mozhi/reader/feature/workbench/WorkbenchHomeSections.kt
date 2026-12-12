package com.mozhi.reader.feature.workbench

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.BookEntity

@Composable
internal fun WorkbenchProjectHeader(book: BookEntity?, range: Pair<Int, Int>, bounded: Boolean,
    onProject: () -> Unit, onRange: () -> Unit, onPreview: () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(book?.title ?: stringResource(R.string.wb_select_book), style = MaterialTheme.typography.titleLarge,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                book?.author?.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            IconButton(onProject, Modifier.testTag("workbench-project-switch")) {
                Icon(Icons.Outlined.SwapHoriz, stringResource(R.string.wb_project))
            }
            IconButton(onPreview, enabled = book != null) { Icon(Icons.Outlined.Visibility, stringResource(R.string.wb_preview)) }
        }
        TextButton(onRange, enabled = book != null, modifier = Modifier.testTag("workbench-range-edit"), contentPadding = PaddingValues(0.dp)) {
            Icon(Icons.Outlined.Tune, null, Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.wb_range_badge, range.first + 1, range.second + 1), maxLines = 1)
            Text(" · " + stringResource(if (bounded) R.string.wb_read_scope else R.string.wb_whole_book), maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun WorkbenchWorkspaceGrid(titles: List<String>, summaries: List<String>, actions: List<() -> Unit>) {
    val icons = listOf(Icons.Outlined.MenuBook, Icons.Outlined.Group, Icons.Outlined.Palette, Icons.Outlined.PendingActions)
    val tags = listOf("chapters", "characters", "art", "tasks")
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        (0..3).chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { i ->
                    Surface(onClick = actions[i], shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.weight(1f).fillMaxHeight().testTag("workbench-hub-${tags[i]}")) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(icons[i], null, tint = MaterialTheme.colorScheme.primary)
                            Text(titles[i], style = MaterialTheme.typography.titleMedium)
                            Text(summaries[i], style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}
