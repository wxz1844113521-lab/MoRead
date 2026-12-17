package com.mozhi.reader.feature.illustrationv2.center

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreScope
import java.io.ByteArrayOutputStream
import java.util.UUID

internal fun newLoreEntry(bookId: Long) = LoreEntry(
    id = UUID.randomUUID().toString(),
    scope = LoreScope.BOOK,
    bookId = bookId,
    order = 100,
    content = ""
)

internal fun android.content.Context.readImportText(uri: Uri): String {
    val input = contentResolver.openInputStream(uri) ?: error(getString(R.string.i18n_cleanup_lore_open_file_failed))
    val output = ByteArrayOutputStream()
    input.use { stream ->
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) break
            total += count
            require(total <= 8 * 1024 * 1024) { getString(R.string.i18n_cleanup_lore_import_too_large) }
            output.write(buffer, 0, count)
        }
    }
    val bytes = output.toByteArray()
    return String(bytes, Charsets.UTF_8)
}

@Composable
internal fun LoreGroupHeader(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
internal fun LoreEntryCard(
    entry: LoreEntry,
    busy: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDuplicate: () -> Unit,
    onEnabled: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    var expanded by rememberSaveable(entry.id) { mutableStateOf(false) }
    var rowMenu by remember(entry.id) { mutableStateOf(false) }
    val title = entry.title.ifBlank { stringResource(R.string.visual_lore_unnamed) }
    val badges = buildList {
        add(stringResource(if (entry.isConstant) R.string.visual_lore_constant_badge
        else R.string.visual_lore_triggered_badge))
        add(loreScopeLabel(entry.scope))
        if (entry.useRegex) add(stringResource(R.string.visual_lore_regex_badge))
        add(stringResource(R.string.i18n_cleanup_lore_order, entry.order))
    }.joinToString(" · ")
    val contentPreview = entry.content.replace(Regex("(?m)^#{1,6}\\s*"), "")
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth().testTag("lore-card-${entry.id}")
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(badges, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary)
                }
                Switch(
                    checked = entry.enabled,
                    onCheckedChange = onEnabled,
                    enabled = !busy,
                    modifier = Modifier.testTag("lore-enabled-${entry.id}")
                )
            }
            if (entry.keys.isNotEmpty()) {
                Text(
                    stringResource(R.string.visual_lore_keys, entry.keys.joinToString(" · ")),
                    style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            if (contentPreview.isNotBlank()) {
                Text(
                    contentPreview,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (expanded) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (expanded) {
                if (entry.secondaryKeys.isNotEmpty()) {
                    Text(
                        stringResource(R.string.visual_lore_secondary_keys, entry.secondaryKeys.joinToString(" · ")),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        stringResource(R.string.visual_lore_logic_label, loreLogicLabel(entry.selectiveLogic)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (entry.macroWarnings.isNotEmpty()) {
                    Text(
                        stringResource(R.string.visual_lore_macro_warnings, entry.macroWarnings.size),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Text(
                    stringResource(R.string.visual_lore_source, loreSourceLabel(entry.source)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    enabled = !busy,
                    onClick = { expanded = !expanded },
                    contentPadding = PaddingValues(horizontal = 4.dp),
                    modifier = Modifier.testTag("lore-expand-${entry.id}")
                ) { Text(stringResource(if (expanded) R.string.i18n_cleanup_collapse_with_arrow else R.string.i18n_cleanup_expand_with_arrow), style = MaterialTheme.typography.labelMedium) }
                Spacer(Modifier.weight(1f))
                TextButton(
                    enabled = !busy,
                    onClick = onEdit,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.testTag("lore-edit-${entry.id}")
                ) { Text(stringResource(R.string.visual_lore_edit), style = MaterialTheme.typography.labelMedium) }
                Box {
                    IconButton(
                        enabled = !busy,
                        onClick = { rowMenu = true },
                        modifier = Modifier.size(36.dp).testTag("lore-more-${entry.id}")
                    ) {
                        Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(R.string.i18n_cleanup_entry_actions),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    }
                    DropdownMenu(expanded = rowMenu, onDismissRequest = { rowMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.i18n_cleanup_move_up)) },
                            enabled = !busy && canMoveUp,
                            onClick = { rowMenu = false; onMoveUp() },
                            modifier = Modifier.testTag("lore-up-${entry.id}")
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.i18n_cleanup_move_down)) },
                            enabled = !busy && canMoveDown,
                            onClick = { rowMenu = false; onMoveDown() },
                            modifier = Modifier.testTag("lore-down-${entry.id}")
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.i18n_cleanup_duplicate)) },
                            enabled = !busy,
                            onClick = { rowMenu = false; onDuplicate() },
                            modifier = Modifier.testTag("lore-duplicate-${entry.id}")
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.visual_lore_delete), color = MaterialTheme.colorScheme.error) },
                            enabled = !busy,
                            onClick = { rowMenu = false; onDelete() },
                            modifier = Modifier.testTag("lore-delete-${entry.id}")
                        )
                    }
                }
            }
        }
    }
}