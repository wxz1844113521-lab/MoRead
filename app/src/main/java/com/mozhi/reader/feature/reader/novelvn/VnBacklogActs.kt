package com.mozhi.reader.feature.reader.novelvn

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mozhi.reader.R
import com.mozhi.reader.core.novel.VnIllustrationAct
import com.mozhi.reader.ui.components.MoReadSegmented
import java.io.File

/**
 * Reusable two-tab backlog drawer content:
 * - Tab 0: "By Scene" film-strip cards built from reused chapter illustrations (tap jumps straight to beat).
 * - Tab 1: "Script Log" line-by-line history with speaker & emotion metadata.
 */
@Composable
internal fun VnBacklogDrawerContent(
    state: NovelVnUiState,
    initialTab: Int = 0,
    onBeat: (Int) -> Unit
) {
    var tab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 1)) }
    val history = state.beats.take((state.currentBeatIndex + 1).coerceIn(0, state.beats.size))
    val tabLabels = listOf(
        stringResource(R.string.sw3_backlog_tab_acts),
        stringResource(R.string.sw3_backlog_tab_log)
    )

    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                stringResource(R.string.vn_backlog),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            if (state.chapterTitle.isNotBlank()) {
                Text(
                    state.chapterTitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        MoReadSegmented(
            options = listOf(0, 1),
            selected = tab,
            onSelect = { tab = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 6.dp)
                .testTag("vn-backlog-tabs")
        ) { tabLabels[it] }

        if (tab == 0) {
            VnIllustrationActsList(
                acts = state.illustrationActs,
                currentBeatIndex = state.currentBeatIndex,
                onJump = onBeat
            )
        } else {
            LazyColumn(
                state = rememberLazyListState(history.lastIndex.coerceAtLeast(0)),
                modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp).testTag("vn-backlog"),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(history) { index, beat ->
                    val current = index == state.currentBeatIndex
                    val speakerLabel = beat.speaker ?: stringResource(R.string.vn_narrator)
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (current) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                            )
                            .clickable { onBeat(index) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (beat.place.isNotBlank() && (index == 0 || history[index - 1].place != beat.place)) {
                            Text(
                                listOf(beat.place, beat.time).filter(String::isNotBlank).joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                speakerLabel,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (beat.face.isNotBlank()) {
                                Text(
                                    " · ${beat.face}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            if (current) {
                                Text(
                                    stringResource(R.string.vn_current),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        Text(
                            beat.text,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/** Shared film-strip list used by both `VnBacklogSheet` and `StageBacklogSheet`. */
@Composable
internal fun VnIllustrationActsList(
    acts: List<VnIllustrationAct>,
    currentBeatIndex: Int,
    onJump: (Int) -> Unit,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    inkColor: Color = MaterialTheme.colorScheme.onSurface,
    softInkColor: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    if (acts.isEmpty()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, tint = softInkColor.copy(alpha = 0.65f), modifier = Modifier.size(30.dp))
            Text(
                stringResource(R.string.sw3_backlog_acts_empty),
                style = MaterialTheme.typography.bodySmall,
                color = softInkColor
            )
        }
        return
    }
    Column(Modifier.fillMaxWidth()) {
        Text(
            stringResource(R.string.sw3_backlog_acts_hint),
            style = MaterialTheme.typography.labelSmall,
            color = softInkColor,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
        )
        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).testTag("vn-backlog-acts"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(acts, key = { "${it.actIndex}_${it.imagePath}" }) { act ->
                val nextActStart = acts.firstOrNull { it.anchorBeatIndex > act.anchorBeatIndex }?.anchorBeatIndex ?: Int.MAX_VALUE
                val active = currentBeatIndex in act.anchorBeatIndex until nextActStart
                val file = remember(act.imagePath) { File(act.imagePath) }
                Surface(
                    onClick = { onJump(act.anchorBeatIndex) },
                    shape = RoundedCornerShape(12.dp),
                    color = if (active) accentColor.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(
                        if (active) 1.dp else 0.5.dp,
                        if (active) accentColor.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f)
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("vn-act-card-${act.actIndex}")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 84.dp, height = 58.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            contentAlignment = Alignment.Center
                        ) {
                            if (file.isFile) {
                                AsyncImage(
                                    model = file,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, tint = softInkColor.copy(alpha = 0.5f), modifier = Modifier.size(20.dp))
                            }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    stringResource(R.string.sw3_backlog_act_title, act.actIndex, act.anchorBeatIndex + 1),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (active) accentColor else inkColor,
                                    maxLines = 1
                                )
                                if (active) {
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        stringResource(R.string.vn_current),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = accentColor
                                    )
                                }
                            }
                            Text(
                                act.excerpt,
                                style = MaterialTheme.typography.bodySmall,
                                color = softInkColor,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}
