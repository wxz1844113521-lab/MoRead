package com.mozhi.reader.feature.reader

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.outlined.Close
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R

/** Chapter offsets survive pagination and scrolling; each new session starts with no selection. */
internal class ReaderImagePickState {
    var active by mutableStateOf(false)
        private set
    var paragraph by mutableStateOf(false)
        private set
    var session by mutableIntStateOf(0)
        private set
    var chapter by mutableIntStateOf(-1)
        private set
    var ranges by mutableStateOf<List<IntRange>>(emptyList())
        private set

    fun start(paragraph: Boolean = this.paragraph) {
        this.paragraph = paragraph
        active = true
        ranges = emptyList()
        chapter = -1
        session++
    }

    fun select(chapter: Int, range: IntRange) {
        if (!active || range.isEmpty()) return
        val previous = ranges.takeIf { this.chapter == chapter }.orEmpty()
        ranges = if (paragraph) {
            if (range in previous) previous.filterNot { it == range }
            else (previous + listOf(range)).sortedWith(compareBy<IntRange> { it.first }.thenBy { it.last })
        } else {
            val existing = previous.singleOrNull()
            listOf(if (existing == null) range else
                minOf(existing.first, range.first)..maxOf(existing.last, range.last))
        }
        this.chapter = chapter
    }

    fun mode(paragraph: Boolean) { this.paragraph = paragraph }

    fun cancel() {
        active = false
        ranges = emptyList()
        chapter = -1
        session++
    }
}

@Composable
internal fun ReaderImagePickOverlay(state: ReaderImagePickState, palette: ReaderPalette,
    onIllustrateChapter: () -> Unit, existingChapterIllustrations: Int = 0, complete: () -> Unit) {
    var confirmChapterReplan by remember(state.session) { mutableStateOf(false) }
    BackHandler(enabled = state.active) { state.cancel() }
    if (state.active) Box(Modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.BottomCenter) {
        ReaderImagePickBar(state, complete, palette) {
            if (existingChapterIllustrations > 0) confirmChapterReplan = true else onIllustrateChapter()
        }
    }
    if (confirmChapterReplan) {
        AlertDialog(
            onDismissRequest = { confirmChapterReplan = false },
            title = { Text(stringResource(R.string.v142_pick_replan_confirm_title)) },
            text = { Text(stringResource(R.string.v142_pick_replan_confirm_desc, existingChapterIllustrations)) },
            confirmButton = {
                TextButton(onClick = { confirmChapterReplan = false; onIllustrateChapter() }) {
                    Text(stringResource(R.string.v142_pick_replan_confirm_ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmChapterReplan = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
internal fun ReaderImagePickBar(state: ReaderImagePickState, complete: () -> Unit,
    palette: ReaderPalette = readerPalette(com.mozhi.reader.core.datastore.ReaderTheme.SYSTEM, false, MaterialTheme.colorScheme.primary),
    onIllustrateChapter: (() -> Unit)? = null) {
    Surface(color = palette.glassStrong, contentColor = palette.onBackground, shape = MaterialTheme.shapes.large,
        shadowElevation = 8.dp, tonalElevation = 2.dp) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = state::cancel) { Icon(androidx.compose.material.icons.Icons.Outlined.Close,
                stringResource(R.string.common_close)) }
            TextButton(onClick = { state.mode(!state.paragraph) }) {
                Text(stringResource(if (state.paragraph) R.string.reader_image_mode_paragraph else R.string.reader_image_mode_word), color = palette.onBackground)
            }
            Text(stringResource(if (state.paragraph) R.string.ex_selected_paragraphs else R.string.ex_selected_characters,
                if (state.paragraph) state.ranges.size else state.ranges.sumOf { it.last - it.first + 1 }),
                Modifier.weight(1f), maxLines = 1, style = MaterialTheme.typography.labelMedium, color = palette.muted)
            if (state.ranges.isEmpty() && onIllustrateChapter != null) {
                Button(onClick = onIllustrateChapter, contentPadding = PaddingValues(horizontal = 14.dp)) {
                    Text(stringResource(R.string.reader_illustrate_chapter), maxLines = 1)
                }
            } else {
                Button(onClick = complete, enabled = state.ranges.isNotEmpty(),
                    contentPadding = PaddingValues(horizontal = 14.dp)) {
                    Text(stringResource(R.string.selection_image), maxLines = 1)
                }
            }
        }
    }
}

internal fun ReaderSelectionController.selectForImagePick(
    position: androidx.compose.ui.geometry.Offset,
    paragraph: Boolean,
    state: ReaderImagePickState
): Boolean {
    val hit = imagePickAt(position, paragraph) ?: return false
    state.select(hit.first, hit.second)
    return true
}

internal fun ScrollSelectionController.selectForImagePick(
    position: androidx.compose.ui.geometry.Offset,
    paragraph: Boolean,
    state: ReaderImagePickState
): Boolean {
    val hit = imagePickAt(position, paragraph) ?: return false
    state.select(hit.first, hit.second)
    return true
}
