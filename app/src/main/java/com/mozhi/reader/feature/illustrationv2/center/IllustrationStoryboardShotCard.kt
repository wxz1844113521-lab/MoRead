package com.mozhi.reader.feature.illustrationv2.center

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import com.mozhi.reader.feature.illustrationv2.IllustrationShotUi
import com.mozhi.reader.feature.illustrationv2.ReviewStatus
import com.mozhi.reader.feature.illustrationv2.ShotStatus
import java.io.File

@StringRes
internal fun shotStatusLabelRes(status: ShotStatus): Int = when (status) {
    ShotStatus.NOT_STARTED -> R.string.v139_studio_status_not_started
    ShotStatus.ANALYZING -> R.string.v139_studio_status_analyzing
    ShotStatus.NEEDS_REVIEW -> R.string.v139_studio_status_review
    ShotStatus.REVIEWED -> R.string.v139_studio_status_reviewed
    ShotStatus.GENERATING -> R.string.v139_studio_status_generating
    ShotStatus.CANDIDATE -> R.string.v139_studio_status_candidate
    ShotStatus.ADOPTED -> R.string.v139_studio_status_adopted
    ShotStatus.FAILED -> R.string.v139_studio_status_failed
    ShotStatus.UNKNOWN -> R.string.v139_studio_status_unknown
}

@Composable
internal fun StoryboardShotCard(
    shot: IllustrationShotUi,
    busy: Boolean,
    onOpenDetail: () -> Unit,
    onGenerate: () -> Unit,
    onRedraw: () -> Unit,
    onAdopt: (String, Int) -> Unit,
    onSelectCandidate: (String, Int) -> Unit,
    onRetry: () -> Unit,
    onSaveInlinePrompt: (String) -> Unit,
    onDelete: () -> Unit = {}
) {
    val activeVersion = shot.selectedVersion
    var promptExpanded by remember(shot.id) { mutableStateOf(false) }
    var deleteConfirmOpen by remember(shot.id) { mutableStateOf(false) }
    var promptDraft by remember(shot.id, activeVersion?.id, shot.positive) {
        mutableStateOf(shot.positive)
    }
    val okColor = Color(0xFF2E6F4E)
    val errColor = Color(0xFFB53B2C)
    val accent = MaterialTheme.colorScheme.primary
    val statusColor = when (shot.status) {
        ShotStatus.ADOPTED -> okColor
        ShotStatus.CANDIDATE, ShotStatus.GENERATING, ShotStatus.ANALYZING -> accent
        ShotStatus.FAILED, ShotStatus.UNKNOWN -> errColor
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            1.dp,
            if (shot.status == ShotStatus.FAILED) errColor.copy(alpha = 0.42f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
        ),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenDetail).testTag("storyboard-card-${shot.id}")
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(shot.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Surface(shape = CircleShape, color = statusColor.copy(alpha = 0.14f)) {
                    Row(Modifier.padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (shot.status == ShotStatus.GENERATING || shot.status == ShotStatus.ANALYZING) {
                            CircularProgressIndicator(Modifier.size(11.dp), strokeWidth = 1.5.dp, color = accent)
                        } else if (shot.status == ShotStatus.ADOPTED) {
                            Icon(Icons.Outlined.CheckCircle, null, tint = okColor, modifier = Modifier.size(12.dp))
                        } else if (shot.status == ShotStatus.FAILED) {
                            Icon(Icons.Outlined.ErrorOutline, null, tint = errColor, modifier = Modifier.size(12.dp))
                        }
                        Text(
                            stringResource(shotStatusLabelRes(shot.status)),
                            style = MaterialTheme.typography.labelSmall,
                            color = statusColor,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.testTag("storyboard-status-${shot.id}")
                        )
                    }
                }
            }
            if (shot.description.isNotBlank()) {
                Text(
                    shot.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (shot.notices.isNotEmpty() && shot.status == ShotStatus.FAILED) {
                Text(shot.notices.first().message, style = MaterialTheme.typography.labelSmall, color = errColor, maxLines = 2)
            } else if (shot.review == ReviewStatus.STALE && shot.status != ShotStatus.ADOPTED) {
                Text(stringResource(R.string.iv2_review_stale), style = MaterialTheme.typography.labelSmall, color = errColor, maxLines = 2)
            }
            if (shot.candidates.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    shot.candidates.forEach { candidate ->
                        val selected = candidate.selected
                        val thumbFile = candidate.localImagePath?.takeIf(String::isNotBlank)?.let(::File)
                            ?.takeIf { it.isFile && it.length() > 0L }
                        Box(
                            Modifier
                                .size(width = 76.dp, height = 96.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) accent.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant)
                                .border(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = if (selected) accent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable { onSelectCandidate(candidate.versionId, candidate.index) },
                            contentAlignment = Alignment.Center
                        ) {
                            if (thumbFile != null) {
                                AsyncImage(
                                    model = thumbFile,
                                    contentDescription = candidate.label,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Surface(
                                    shape = RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp),
                                    color = Color.Black.copy(alpha = 0.52f),
                                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                                ) {
                                    Text(
                                        text = candidate.label.ifBlank {
                                            stringResource(R.string.v139_studio_candidate_label, candidate.index + 1)
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            } else {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Icon(Icons.Outlined.Image, null, tint = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(
                                        candidate.label.ifBlank {
                                            stringResource(R.string.v139_studio_candidate_label, candidate.index + 1)
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (shot.positive.isNotBlank()) {
                Row(
                    modifier = Modifier.clickable { promptExpanded = !promptExpanded },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        stringResource(
                            if (promptExpanded) R.string.v139_studio_prompt_toggle_hide
                            else R.string.v139_studio_prompt_toggle_show
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = accent
                    )
                    Icon(
                        if (promptExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        null, tint = accent, modifier = Modifier.size(16.dp)
                    )
                }
                AnimatedVisibility(visible = promptExpanded) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = promptDraft,
                            onValueChange = { promptDraft = it },
                            minLines = 2, maxLines = 4,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (promptDraft != shot.positive) {
                            TextButton(onClick = { onSaveInlinePrompt(promptDraft) }) {
                                Text(stringResource(R.string.v139_char_edit_save))
                            }
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (shot.status) {
                    ShotStatus.FAILED, ShotStatus.UNKNOWN -> {
                        OutlinedButton(
                            onClick = onRetry,
                            enabled = !busy,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, errColor.copy(alpha = 0.45f)),
                            modifier = Modifier.height(36.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp)
                        ) {
                            Icon(Icons.Outlined.Refresh, null, tint = errColor, modifier = Modifier.size(14.dp))
                            Text(stringResource(R.string.v139_studio_btn_retry), Modifier.padding(start = 4.dp), color = errColor, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    ShotStatus.CANDIDATE -> {
                        Button(
                            onClick = {
                                val cand = shot.selectedCandidate
                                if (cand != null) onAdopt(cand.versionId, cand.index)
                                else activeVersion?.let { onAdopt(it.id, 0) }
                            },
                            enabled = !busy,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.height(36.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp)
                        ) {
                            Text(stringResource(R.string.v139_studio_btn_insert), style = MaterialTheme.typography.labelMedium)
                        }
                        OutlinedButton(
                            onClick = onRedraw,
                            enabled = !busy,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.height(36.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp)
                        ) {
                            Text(stringResource(R.string.v139_studio_btn_redraw), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    ShotStatus.ADOPTED -> {
                        OutlinedButton(
                            onClick = onRedraw,
                            enabled = !busy,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.height(36.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp)
                        ) {
                            Text(stringResource(R.string.v139_studio_btn_redraw), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    else -> {
                        val isStale = shot.review == ReviewStatus.STALE && shot.canAnalyze
                        val canDrawNow = !busy && (shot.canGenerate || (shot.canReview && !shot.promptDraft))
                        if (isStale && !canDrawNow) {
                            OutlinedButton(
                                onClick = onRetry,
                                enabled = !busy,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.height(36.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp)
                            ) {
                                Text(stringResource(R.string.v142_shot_stale_reanalyze), style = MaterialTheme.typography.labelMedium)
                            }
                        } else {
                            Button(
                                onClick = onGenerate,
                                enabled = canDrawNow,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.height(36.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp)
                            ) {
                                Text(stringResource(R.string.v139_studio_btn_generate), style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
                Box(Modifier.weight(1f))
                TextButton(
                    onClick = { deleteConfirmOpen = true },
                    enabled = !busy && shot.status != ShotStatus.GENERATING && shot.status != ShotStatus.ANALYZING,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(36.dp).testTag("storyboard-delete-${shot.id}")
                ) {
                    Icon(
                        Icons.Outlined.DeleteOutline,
                        null,
                        tint = errColor.copy(alpha = 0.85f),
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        stringResource(R.string.v139_studio_btn_delete),
                        Modifier.padding(start = 3.dp),
                        color = errColor.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }
    if (deleteConfirmOpen) {
        AlertDialog(
            onDismissRequest = { deleteConfirmOpen = false },
            title = { Text(stringResource(R.string.v139_studio_delete_shot_title)) },
            text = { Text(stringResource(R.string.v139_studio_delete_shot_desc)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteConfirmOpen = false
                        onDelete()
                    },
                    modifier = Modifier.testTag("storyboard-delete-confirm-${shot.id}")
                ) {
                    Text(stringResource(R.string.v139_studio_btn_delete), color = errColor)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmOpen = false }) {
                    Text(stringResource(R.string.v139_wheel_cancel))
                }
            }
        )
    }
}
