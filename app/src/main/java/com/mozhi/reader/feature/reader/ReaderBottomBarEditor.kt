package com.mozhi.reader.feature.reader

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.datastore.ReaderBottomBarItems

internal fun readerActionLabel(id: String): Int = when (id) {
    "contents" -> R.string.toc_tab_contents
    "bookmarks" -> R.string.toc_tab_bookmarks
    "layout" -> R.string.reader_dock_layout
    "tts" -> R.string.reader_dock_tts
    "companion" -> R.string.nav_companion
    "image" -> R.string.selection_image
    else -> R.string.reader_menu_search
}
internal fun readerActionIcon(id: String) = when (id) {
    "contents" -> Icons.AutoMirrored.Outlined.MenuBook
    "bookmarks" -> Icons.Outlined.Bookmarks
    "layout" -> Icons.Outlined.FormatSize
    "tts" -> Icons.Outlined.Headphones
    "companion" -> Icons.Outlined.AutoAwesome
    "image" -> Icons.Outlined.Image
    else -> Icons.Outlined.Search
}

@Composable
internal fun ReaderBottomBarEditor(initial: List<String>, palette: ReaderPalette,
    onDismiss: () -> Unit, onSave: (List<String>) -> Unit) {
    var draft by rememberSaveable { mutableStateOf(ReaderBottomBarItems.normalize(initial)) }
    var replacing by remember { mutableStateOf<String?>(null) }
    val threshold = with(LocalDensity.current) { 56.dp.toPx() }
    ReaderToolDialog(onDismiss) {
        ReaderToolPage(stringResource(R.string.ex_edit_bottom_bar), onDismiss) {
            item {
                Surface(color = palette.glassStrong, contentColor = palette.onBackground, shape = MaterialTheme.shapes.large) {
                    Row(Modifier.fillMaxWidth().padding(4.dp).testTag("reader-bottom-preview")) {
                        draft.forEach { id -> ReaderDockButton(readerActionIcon(id), stringResource(readerActionLabel(id)), palette, {}, modifier = Modifier.weight(1f)) }
                        ReaderDockButton(Icons.Outlined.MoreVert, stringResource(R.string.ex_more), palette, {}, modifier = Modifier.weight(1f))
                    }
                }
            }
            item { Text(stringResource(R.string.ex_dock_hint), style = MaterialTheme.typography.bodySmall) }
            items(draft, key = { it }) { id ->
                var drag by remember { mutableFloatStateOf(0f) }
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("dock-edit-$id"), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.DragHandle, stringResource(R.string.ex_drag), Modifier.padding(12.dp).pointerInput(id) {
                        detectDragGesturesAfterLongPress(onDragStart = { drag = 0f }, onDrag = { change, amount ->
                            change.consume(); drag += amount.y
                            if (kotlin.math.abs(drag) >= threshold) {
                                val from = draft.indexOf(id); val to = (from + if (drag > 0) 1 else -1).coerceIn(0, draft.lastIndex)
                                if (from != to) draft = draft.toMutableList().apply { add(to, removeAt(from)) }
                                drag = 0f
                            }
                        })
                    })
                    Text(stringResource(readerActionLabel(id)), Modifier.weight(1f))
                    IconButton({ replacing = id }) { Icon(Icons.Outlined.SwapHoriz, stringResource(R.string.ex_replace)) }
                    IconButton({ draft = draft - id }) { Icon(Icons.Outlined.RemoveCircleOutline, stringResource(R.string.ex_move_more)) }
                }
            }
            item { Text(stringResource(R.string.ex_more), style = MaterialTheme.typography.titleSmall) }
            items(ReaderBottomBarItems.ALL.filterNot { it in draft }) { id ->
                TextButton(onClick = { if (draft.size < 5) draft = draft + id else replacing = draft.last() }, Modifier.fillMaxWidth()) {
                    Text(stringResource(readerActionLabel(id)), Modifier.weight(1f)); Icon(Icons.Outlined.Add, null)
                }
            }
            item { TextButton(onClick = { draft = ReaderBottomBarItems.DEFAULT }) { Text(stringResource(R.string.ex_restore)) } }
            item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onDismiss, Modifier.weight(1f)) { Text(stringResource(R.string.common_cancel)) }
                Button({ onSave(draft) }, Modifier.weight(1f).testTag("dock-save")) { Text(stringResource(R.string.common_save)) }
            } }
        }
        replacing?.let { old -> AlertDialog(onDismissRequest = { replacing = null }, title = { Text(stringResource(R.string.ex_replace)) },
            text = { Column { ReaderBottomBarItems.ALL.filterNot { it in draft }.forEach { id ->
                TextButton({ draft = draft.map { if (it == old) id else it }; replacing = null }) { Text(stringResource(readerActionLabel(id))) }
            } } }, confirmButton = { TextButton({ replacing = null }) { Text(stringResource(R.string.common_cancel)) } }) }
    }
}
