package com.mozhi.reader.feature.workbench

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.mozhi.reader.R
import com.mozhi.reader.ai.novel.CharacterPortraitLibrary
import com.mozhi.reader.ai.novel.WorkbenchCandidate
import com.mozhi.reader.ai.novel.WorkbenchCounts
import com.mozhi.reader.ai.novel.activeWorkbenchBatches
import com.mozhi.reader.core.database.dao.WorkbenchTaskCount
import com.mozhi.reader.core.database.entity.*
import com.mozhi.reader.feature.listen.PlayGeneratedPreview
import com.mozhi.reader.ui.components.MoReadSecondaryPage
import java.io.File

@Composable
internal fun ChapterRangeDialog(
    chapters: List<ChapterEntity>, range: Pair<Int, Int>, bounded: Boolean,
    onDismiss: () -> Unit, onSave: (Int, Int, Boolean) -> Unit
) {
    val first = chapters.firstOrNull()?.chapterIndex ?: 0
    val last = chapters.lastOrNull()?.chapterIndex ?: first
    var start by remember(range, first, last) { mutableFloatStateOf(range.first.coerceIn(first, last).toFloat()) }
    var end by remember(range, first, last) { mutableFloatStateOf(range.second.coerceIn(first, last).toFloat()) }
    var readBounded by remember(bounded) { mutableStateOf(bounded) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.wb_select_range)) },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.wb_start_chapter, start.toInt() + 1))
                if (last > first) Slider(start, { start = it.coerceAtMost(end) }, valueRange = first.toFloat()..last.toFloat())
                Text(stringResource(R.string.wb_end_chapter, end.toInt() + 1))
                if (last > first) Slider(end, { end = it.coerceAtLeast(start) }, valueRange = first.toFloat()..last.toFloat())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(readBounded, { readBounded = it })
                    Text(stringResource(if (readBounded) R.string.wb_read_scope else R.string.wb_whole_book))
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(start.toInt(), end.toInt().coerceAtLeast(start.toInt()), readBounded) }) { Text(stringResource(R.string.common_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } }
    )
}

