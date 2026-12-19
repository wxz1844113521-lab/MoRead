package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.illustrationv2.GenerationSession
import com.mozhi.reader.ai.illustrationv2.SessionStatus
import com.mozhi.reader.feature.illustrationv2.FoldSection
import com.mozhi.reader.feature.illustrationv2.SplitProposalUi
import com.mozhi.reader.feature.illustrationv2.host.IllustrationHostState

@Composable
internal fun DraftStage(
    state: IllustrationHostState,
    splitUi: List<SplitProposalUi>,
    castSummary: String,
    schemeSummary: String,
    loreSummary: String,
    error: String?,
    notices: List<String>,
    blockers: List<String>,
    canAnalyze: Boolean,
    onChapter: () -> Unit,
    onEdit: (String) -> Unit,
    onRemove: (String) -> Unit,
    onMoveUp: (String) -> Unit,
    onOpenCast: () -> Unit,
    onOpenSection: (IllustrationCenterSection) -> Unit,
    onSelectSession: (String) -> Unit,
    onDeleteSession: (String) -> Unit,
    onAnalyze: () -> Unit,
    onGoSplit: () -> Unit,
    splitMergedCount: Int = 0,
    onMergeDrafts: () -> Unit = {},
    onSplitDrafts: () -> Unit = {},
    onClearDrafts: () -> Unit = {},
    onDirectGenerate: () -> Unit = {}
) {
    var pendingDeleteSession by remember { mutableStateOf<GenerationSession?>(null) }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.weight(1f)) {
                        CenterStageHeader(stringResource(R.string.iv2_center_drafts_title), state.drafts.size)
                    }
                    if (state.drafts.isNotEmpty()) {
                        TextButton(enabled = !state.busy, onClick = onClearDrafts,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            modifier = Modifier.testTag("single-shot-clear")) {
                            Text(stringResource(R.string.single_shot_clear))
                        }
                    }
                    ChapterPlanButton(state, onChapter)
                }
            }
            if (state.drafts.size > 1 || splitMergedCount > 1) item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (state.drafts.size > 1) {
                        TextButton(enabled = !state.busy, onClick = onMergeDrafts,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            modifier = Modifier.testTag("single-shot-merge")) {
                            Text(stringResource(R.string.single_shot_merge_to_one))
                        }
                    } else if (splitMergedCount > 1) {
                        TextButton(enabled = !state.busy, onClick = onSplitDrafts,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            modifier = Modifier.testTag("single-shot-split")) {
                            Text(stringResource(R.string.single_shot_split_to_paragraphs, splitMergedCount))
                        }
                    }
                }
            }
            if (state.drafts.isEmpty()) item {
                Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth().testTag("center-create-empty")) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.AutoStories, contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                            modifier = Modifier.size(36.dp))
                        Text(stringResource(R.string.v133_center_create_empty_title),
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(stringResource(R.string.v133_center_create_empty_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                        OutlinedButton(onClick = onChapter,
                            modifier = Modifier.testTag("center-empty-chapter-plan")) {
                            Text(stringResource(R.string.v133_center_create_empty_action))
                        }
                    }
                }
            }
            itemsIndexed(state.drafts, key = { _, passage -> passage.id }) { index, passage ->
                Surface(shape = RoundedCornerShape(14.dp), tonalElevation = 1.dp) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.iv2_host_shot_number, index + 1),
                                style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            TextButton(enabled = index > 0 && !state.busy, onClick = { onMoveUp(passage.id) }) {
                                Text(stringResource(R.string.iv2_host_reorder_up))
                            }
                            TextButton(enabled = !state.busy, onClick = { onRemove(passage.id) }) {
                                Text(stringResource(R.string.iv2_host_remove_draft))
                            }
                        }
                        Text(passage.text, style = MaterialTheme.typography.bodyMedium, maxLines = 3,
                            overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            item {
                OutlinedTextField(value = state.instruction, onValueChange = onEdit,
                    label = { Text(stringResource(R.string.iv2_instruction)) }, enabled = !state.busy,
                    shape = RoundedCornerShape(12.dp), textStyle = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.fillMaxWidth().testTag("center-instruction"), minLines = 1, maxLines = 3)
            }
            item {
                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        CenterSummaryRow(stringResource(R.string.iv2_center_summary_scheme),
                            schemeSummary.ifBlank { stringResource(R.string.iv2_not_configured) }) {
                            onOpenSection(IllustrationCenterSection.SETTINGS)
                        }
                        CenterSummaryRow(stringResource(R.string.iv2_center_summary_lore), loreSummary) {
                            onOpenSection(IllustrationCenterSection.LORE)
                        }
                        if (castSummary.isNotBlank()) {
                            CenterSummaryRow(stringResource(R.string.iv2_center_summary_characters), castSummary) { onOpenCast() }
                        } else {
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable { onOpenSection(IllustrationCenterSection.CHARACTERS) }
                                    .padding(horizontal = 10.dp, vertical = 7.dp)
                                    .testTag("center-cast-unlocked"),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(stringResource(R.string.v133_center_cast_unlocked),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f))
                                Text("›", style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            if (error != null || blockers.isNotEmpty() || notices.isNotEmpty()) {
                item {
                    DraftWarnings(error, blockers, notices)
                }
            }
            if (state.pendingSuggestions > 0) item {
                Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                    modifier = Modifier.testTag("center-pending-suggestions-banner")) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.iv2_pending_suggestions_banner, state.pendingSuggestions),
                            Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        TextButton({ onOpenSection(IllustrationCenterSection.CHARACTERS) }) {
                            Text(stringResource(R.string.iv2_pending_suggestions_action))
                        }
                    }
                }
            }
            if (splitUi.isNotEmpty()) item {
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(12.dp)) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.iv2_split_title), Modifier.weight(1f),
                            style = MaterialTheme.typography.titleSmall)
                        TextButton(onClick = onGoSplit) { Text(stringResource(R.string.iv2_split_confirm)) }
                    }
                }
            }
            if (state.sessions.isNotEmpty()) item {
                FoldSection(
                    title = stringResource(R.string.iv2_center_sessions_title),
                    summary = stringResource(R.string.i18n_cleanup_sessions_count, state.sessions.size),
                    count = state.sessions.size,
                    initiallyExpanded = state.sessions.size <= 2,
                    testTag = "center-sessions-section"
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        state.sessions.forEachIndexed { index, saved ->
                            val current = state.session?.id == saved.id
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Surface(onClick = { onSelectSession(saved.id) }, enabled = !state.busy,
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (current) MaterialTheme.colorScheme.secondaryContainer
                                    else MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(1.dp, if (current)
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                                    modifier = Modifier.weight(1f).testTag("center-session-$index")) {
                                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        Text(stringResource(R.string.iv2_center_session_open, index + 1, saved.shots.size),
                                            style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                                            modifier = Modifier.weight(1f))
                                        if (current) {
                                            Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.primary) {
                                                Text(stringResource(R.string.i18n_cleanup_session_in_use), style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onPrimary,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                            }
                                        } else Text("›", style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                TextButton(enabled = !state.busy && saved.status != SessionStatus.RUNNING,
                                    onClick = { pendingDeleteSession = saved },
                                    contentPadding = PaddingValues(horizontal = 6.dp),
                                    modifier = Modifier.testTag("center-session-delete-$index")) {
                                    Text(stringResource(R.string.i18n_cleanup_delete), style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }
        CenterBottomBar {
            when {
                splitUi.isNotEmpty() -> Button(onClick = onGoSplit, enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("center-go-split")) {
                    Text(stringResource(R.string.iv2_split_title))
                }
                state.drafts.isEmpty() -> OutlinedButton(onClick = onChapter,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("center-empty-start")) {
                    Text(stringResource(R.string.v133_center_create_empty_action))
                }
                state.drafts.size == 1 -> {
                    Button(onClick = onAnalyze, enabled = canAnalyze,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("single-shot-ai-split")) {
                        Text(stringResource(R.string.v133_center_create_primary_split))
                    }
                    OutlinedButton(onClick = onDirectGenerate, enabled = canAnalyze,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("single-shot-direct-generate")) {
                        Text(stringResource(R.string.v133_center_create_skip_split))
                    }
                    Text(stringResource(R.string.v133_center_create_skip_split_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth())
                }
                else -> {
                    Button(onClick = onAnalyze, enabled = canAnalyze,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("iv2-analyze")) {
                        Text(stringResource(R.string.v133_center_create_primary_split))
                    }
                    Text(stringResource(R.string.v133_center_create_primary_split_cost),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
    pendingDeleteSession?.let { saved ->
        AlertDialog(onDismissRequest = { pendingDeleteSession = null },
            title = { Text(stringResource(R.string.i18n_cleanup_delete_session_title)) },
            text = { Text(stringResource(R.string.i18n_cleanup_delete_session_message)) },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteSession(saved.id); pendingDeleteSession = null
                }, modifier = Modifier.testTag("center-session-delete-confirm")) {
                    Text(stringResource(R.string.i18n_cleanup_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteSession = null }) { Text(stringResource(R.string.i18n_cleanup_cancel)) }
            })
    }
}
