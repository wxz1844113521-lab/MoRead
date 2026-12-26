package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ui.components.MoReadRow

@Composable
internal fun BookLoreEntryRow(
    entry: LoreEntry,
    groupEnabled: Boolean,
    busy: Boolean,
    onToggle: (String, Boolean) -> Unit,
    onToggleConstant: () -> Unit,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember(entry.id) { mutableStateOf(false) }
    val title = entry.title.ifBlank { stringResource(R.string.v135_book_lore_unnamed) }
    val badge = if (entry.isConstant) {
        stringResource(R.string.v135_book_lore_constant_badge)
    } else {
        stringResource(R.string.v135_book_lore_trigger_badge, entry.keys.size)
    }
    val preview = entry.content.replace(Regex("\\s+"), " ").trim().take(60)
    val dimmed = !groupEnabled || !entry.enabled
    MoReadRow(
        title = title,
        subtitle = if (preview.isBlank()) badge else "$badge · $preview",
        onClick = if (!busy) onEdit else null,
        trailing = {
            WorldbookLightBadge(
                isConstant = entry.isConstant,
                dimmed = dimmed,
                busy = busy,
                onToggle = onToggleConstant,
                modifier = Modifier.testTag("book-lore-light-${entry.id}")
            )
            Switch(
                checked = entry.enabled,
                onCheckedChange = { onToggle(entry.id, it) },
                enabled = !busy,
                modifier = Modifier.testTag("book-lore-enabled-${entry.id}")
            )
            Box {
                IconButton(
                    enabled = !busy,
                    onClick = { menuOpen = true },
                    modifier = Modifier.size(36.dp).testTag("book-lore-more-${entry.id}")
                ) {
                    Icon(
                        Icons.Outlined.MoreVert,
                        contentDescription = stringResource(R.string.i18n_cleanup_entry_actions),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.v135_book_lore_duplicate)) },
                        enabled = !busy,
                        onClick = { menuOpen = false; onDuplicate() },
                        modifier = Modifier.testTag("book-lore-duplicate-${entry.id}")
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(R.string.v135_book_lore_delete),
                                color = MaterialTheme.colorScheme.error
                            )
                        },
                        enabled = !busy,
                        onClick = { menuOpen = false; onDelete() },
                        modifier = Modifier.testTag("book-lore-delete-${entry.id}")
                    )
                }
            }
        },
        modifier = Modifier
            .alpha(if (groupEnabled) 1f else 0.6f)
            .testTag("book-lore-row-${entry.id}")
    )
}
