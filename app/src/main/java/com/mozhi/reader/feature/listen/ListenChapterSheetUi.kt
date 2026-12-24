package com.mozhi.reader.feature.listen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.ChapterEntity
import com.mozhi.reader.core.speech.TtsEngineMode
import com.mozhi.reader.core.speech.TtsSettings

@Composable
internal fun ListenChapterSheet(
    chapters: List<ChapterEntity>,
    currentChapterIndex: Int?,
    onChapterClick: (Int) -> Unit
) {
    val rows = remember(chapters) {
        groupListenChapters(chapters).flatMapIndexed { groupIndex, group ->
            listOf(ListenChapterRow.Volume(groupIndex, group.title, group.headerChapterIndex)) +
                group.chapters.map(ListenChapterRow::Chapter)
        }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(rows, currentChapterIndex) {
        val currentRow = rows.indexOfFirst { row ->
            when (row) {
                is ListenChapterRow.Volume -> row.headerChapterIndex == currentChapterIndex
                is ListenChapterRow.Chapter -> row.item.chapter.chapterIndex == currentChapterIndex
            }
        }
        if (currentRow >= 0) listState.scrollToItem(currentRow)
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxWidth().navigationBarsPadding(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            start = 18.dp,
            end = 18.dp,
            bottom = 24.dp
        )
    ) {
        items(rows, key = { row -> row.key }) { row ->
            when (row) {
                is ListenChapterRow.Volume -> Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (row.headerChapterIndex == currentChapterIndex) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 6.dp)
                ) {
                    Text(
                        text = row.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
                is ListenChapterRow.Chapter -> Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(2.dp, 34.dp)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.28f), CircleShape)
                    )
                    Spacer(Modifier.size(8.dp))
                    Surface(
                        onClick = { onChapterClick(row.item.chapter.chapterIndex) },
                        shape = RoundedCornerShape(14.dp),
                        color = if (row.item.chapter.chapterIndex == currentChapterIndex) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            Color.Transparent
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = row.item.displayTitle.ifBlank {
                                stringResource(R.string.v13911_pregen_chapter_num, row.item.chapter.chapterIndex + 1)
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (row.item.chapter.chapterIndex == currentChapterIndex) {
                                FontWeight.SemiBold
                            } else {
                                FontWeight.Normal
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                        )
                    }
                }
            }
        }
    }
}

private sealed interface ListenChapterRow {
    val key: String

    data class Volume(
        val index: Int,
        val title: String,
        val headerChapterIndex: Int?
    ) : ListenChapterRow {
        override val key: String = "volume:$index:$title"
    }

    data class Chapter(val item: ListenChapterItem) : ListenChapterRow {
        override val key: String = "chapter:${item.chapter.id}:${item.chapter.chapterIndex}"
    }
}

@Composable
internal fun ListenSpeedSheet(
    settings: TtsSettings,
    onEngineChange: (TtsEngineMode) -> Unit,
    onSystemRateChange: (Float) -> Unit,
    onAiSpeedChange: (Float) -> Unit,
    onOpenVoiceLibrary: () -> Unit
) {
    val speed = if (settings.engineMode == TtsEngineMode.SYSTEM) settings.systemRate else settings.aiSpeed
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 22.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                stringResource(R.string.theater_speed_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                stringResource(R.string.theater_speed_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(
                TtsEngineMode.SYSTEM to stringResource(R.string.theater_speed_system_label),
                TtsEngineMode.AI to stringResource(R.string.theater_speed_ai_label)
            )
                .forEach { (mode, label) ->
                    Surface(
                        onClick = { onEngineChange(mode) },
                        shape = RoundedCornerShape(16.dp),
                        color = if (settings.engineMode == mode) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 13.dp)) {
                            Text(label, style = MaterialTheme.typography.titleSmall)
                            Text(
                                stringResource(
                                    if (mode == TtsEngineMode.SYSTEM) R.string.theater_speed_system_desc
                                    else R.string.theater_speed_ai_desc
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
        }
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        stringResource(
                            R.string.theater_speed_rate_label,
                            stringResource(
                                if (settings.engineMode == TtsEngineMode.SYSTEM) R.string.theater_speed_narrator
                                else R.string.theater_speed_dialogue
                            )
                        )
                    )
                    Text(
                        "%.1f×".format(speed),
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                }
                Slider(
                    value = speed.coerceIn(0.5f, 2f),
                    onValueChange = {
                        if (settings.engineMode == TtsEngineMode.SYSTEM) onSystemRateChange(it)
                        else onAiSpeedChange(it)
                    },
                    valueRange = 0.5f..2f,
                    steps = 14
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0.8f, 1f, 1.25f, 1.5f).forEach { preset ->
                        Surface(
                            onClick = {
                                if (settings.engineMode == TtsEngineMode.SYSTEM) onSystemRateChange(preset)
                                else onAiSpeedChange(preset)
                            },
                            shape = CircleShape,
                            color = if (kotlin.math.abs(speed - preset) < 0.03f) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                "${preset}×",
                                textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(vertical = 9.dp)
                            )
                        }
                    }
                }
            }
        }
        if (settings.engineMode == TtsEngineMode.AI) {
            OutlinedButton(
                onClick = onOpenVoiceLibrary,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Outlined.RecordVoiceOver, contentDescription = null)
                Text(stringResource(R.string.theater_speed_manage_ai_voices), modifier = Modifier.padding(start = 8.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}
