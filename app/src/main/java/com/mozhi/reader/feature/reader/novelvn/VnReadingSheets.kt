package com.mozhi.reader.feature.reader.novelvn

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ui.components.MoReadBottomSheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VnCatalogSheet(state: NovelVnUiState, onDismiss: () -> Unit, onChapter: (Int) -> Unit) {
    MoReadBottomSheet(onDismissRequest = onDismiss) {
        Text(
            stringResource(R.string.vn_catalog_title, state.bookTitle),
            Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            style = MaterialTheme.typography.titleMedium
        )
        LazyColumn(
            state = rememberLazyListState(state.chapterIndex.coerceAtMost(state.chapters.lastIndex.coerceAtLeast(0))),
            modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            itemsIndexed(state.chapters) { _, chapter ->
                if (!state.readOnlyPreview || chapter.chapterIndex == state.chapterIndex) {
                    val current = chapter.chapterIndex == state.chapterIndex
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onChapter(chapter.chapterIndex) }
                            .background(if (current) MaterialTheme.colorScheme.primaryContainer.copy(alpha = .45f) else Color.Transparent)
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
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
    MoReadBottomSheet(onDismissRequest = onDismiss) {
        VnBacklogDrawerContent(state = state, onBeat = onBeat)
    }
}
