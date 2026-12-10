package com.mozhi.reader.feature.reader.novelvn

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ui.components.MoReadBottomSheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VnCatalogSheet(state: NovelVnUiState, onDismiss: () -> Unit, onChapter: (Int) -> Unit) {
    MoReadBottomSheet(onDismissRequest = onDismiss) {
        Text(stringResource(R.string.vn_catalog_title, state.bookTitle), Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.titleMedium)
        LazyColumn(state = rememberLazyListState(state.chapterIndex.coerceAtMost(state.chapters.lastIndex.coerceAtLeast(0))),
            modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            itemsIndexed(state.chapters) { _, chapter ->
                if (!state.readOnlyPreview || chapter.chapterIndex == state.chapterIndex) {
                    val current = chapter.chapterIndex == state.chapterIndex
                    Row(Modifier.fillMaxWidth().clickable { onChapter(chapter.chapterIndex) }
                        .background(if (current) MaterialTheme.colorScheme.primaryContainer.copy(alpha = .45f) else Color.Transparent)
                        .padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(chapter.title, Modifier.weight(1f), fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal)
                        if (current) Text(stringResource(R.string.vn_current), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VnBacklogSheet(state: NovelVnUiState, onDismiss: () -> Unit, onBeat: (Int) -> Unit) {
    val history = state.beats.take((state.currentBeatIndex + 1).coerceIn(0, state.beats.size))
    MoReadBottomSheet(onDismissRequest = onDismiss) {
        Text(stringResource(R.string.vn_backlog), Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.titleMedium)
        LazyColumn(state = rememberLazyListState(history.lastIndex.coerceAtLeast(0)),
            modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp).testTag("vn-backlog"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(history) { index, beat ->
                val current = index == state.currentBeatIndex
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(if (current) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .45f))
                    .clickable { onBeat(index) }.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (beat.place.isNotBlank() && (index == 0 || history[index - 1].place != beat.place)) {
                        Text(listOf(beat.place, beat.time).filter(String::isNotBlank).joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        HorizontalDivider()
                    }
                    Row {
                        Text(beat.speaker ?: stringResource(R.string.vn_narrator), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        if (current) Text(stringResource(R.string.vn_current), style = MaterialTheme.typography.labelSmall)
                    }
                    Text(beat.text, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
