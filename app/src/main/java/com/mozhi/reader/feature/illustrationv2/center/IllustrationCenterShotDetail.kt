package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.illustrationv2.PromptControls
import com.mozhi.reader.feature.illustrationv2.IllustrationImage
import com.mozhi.reader.feature.illustrationv2.IllustrationNotices
import com.mozhi.reader.feature.illustrationv2.IllustrationShotUi
import com.mozhi.reader.feature.illustrationv2.IllustrationStatus
import com.mozhi.reader.feature.illustrationv2.IllustrationVersionUi
import com.mozhi.reader.feature.illustrationv2.PromptControlsPanel
import com.mozhi.reader.feature.illustrationv2.ReviewStatus
import com.mozhi.reader.feature.illustrationv2.ShotStatus

@Composable
internal fun IllustrationCenterShotDetail(
    shot: IllustrationShotUi,
    busy: Boolean,
    onBack: () -> Unit,
    onSelectVersion: (String) -> Unit,
    onCandidateSelected: (String, Int) -> Unit,
    onControlsChanged: (PromptControls) -> Unit,
    onOpenRuleOverride: () -> Unit,
    onAnalyze: () -> Unit,
    onRedraw: () -> Unit,
    onApprove: () -> Unit,
    onEditPrompt: () -> Unit,
    onGenerate: () -> Unit,
    onAdopt: (String, Int?) -> Unit,
    onResolveUnknown: () -> Unit,
    onResolvePending: () -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("center-shot-back")) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.iv2_center_step_prev))
            }
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Text(shot.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(shot.anchorLabel, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IllustrationStatus(shot)
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    IllustrationImage(shot.selectedVersion, Modifier.fillMaxWidth().height(220.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        IllustrationStatus(shot)
                        shot.selectedVersion?.let { Text(it.label, style = MaterialTheme.typography.labelMedium) }
                    }
                    if (shot.pendingAdoption) {
                        Text(stringResource(R.string.iv2_host_pending_note), color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = onResolvePending, enabled = !busy,
                            modifier = Modifier.testTag("iv2-pending-inspect")) {
                            Text(stringResource(R.string.iv2_host_reconcile))
                        }
                    } else if (shot.status == ShotStatus.UNKNOWN) {
                        Text(stringResource(R.string.iv2_unknown_note), color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = onResolveUnknown, enabled = !busy) {
                            Text(stringResource(R.string.iv2_unknown_action))
                        }
                    }
                }
            }
            if (shot.versions.size > 1) item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.iv2_versions), style = MaterialTheme.typography.titleSmall)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(shot.versions, key = { it.id }) { version ->
                            VersionCard(version, version.id == shot.selectedVersionId) { onSelectVersion(version.id) }
                        }
                    }
                }
            }
            if (shot.candidates.isNotEmpty()) item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.iv2_candidates_title), style = MaterialTheme.typography.titleSmall)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(shot.candidates, key = { "${it.versionId}-${it.index}" }) { candidate ->
                            val border = if (candidate.selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary,
                                RoundedCornerShape(12.dp)) else Modifier
                            Column(Modifier.width(124.dp).then(border).clip(RoundedCornerShape(12.dp))
                                .clickable { onCandidateSelected(candidate.versionId, candidate.index) }
                                .padding(4.dp)
                                .testTag("iv2-candidate-${candidate.versionId}-${candidate.index}"),
                                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                IllustrationImage(IllustrationVersionUi("${candidate.versionId}-${candidate.index}",
                                    candidate.label, candidate.localImagePath, candidate.assetAvailable),
                                    Modifier.fillMaxWidth().height(84.dp))
                                Text(candidate.label, style = MaterialTheme.typography.labelSmall,
                                    color = if (candidate.selected) MaterialTheme.colorScheme.tertiary
                                    else MaterialTheme.colorScheme.onSurface)
                                if (candidate.adopted) Text(stringResource(R.string.iv2_body_version),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary)
                            }
                        }
                    }
                }
            }
            item {
                PromptControlsPanel(shot.controls, enabled = shot.canEditControls && !shot.busy,
                    manualEdited = shot.manualPromptEdited, onChange = onControlsChanged)
            }
            item {
                Surface(shape = RoundedCornerShape(12.dp), tonalElevation = 1.dp) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = onOpenRuleOverride, enabled = !busy,
                            modifier = Modifier.testTag("iv2-rule-override")) {
                            Text(stringResource(R.string.iv2_rule_override))
                        }
                        if (shot.ruleOverrideCount > 0) Text(
                            stringResource(R.string.iv2_rule_override_count, shot.ruleOverrideCount),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                    }
                }
            }
            if (shot.description.isNotBlank()) item {
                Surface(shape = RoundedCornerShape(12.dp), tonalElevation = 1.dp) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.iv2_description), style = MaterialTheme.typography.titleSmall)
                        Text(shot.description, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            if (shot.notices.isNotEmpty()) item { IllustrationNotices(shot.notices) }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.iv2_review_title), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.iv2_review_note), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (shot.review != ReviewStatus.CURRENT) Text(
                        stringResource(if (shot.review == ReviewStatus.STALE) R.string.iv2_review_stale else R.string.iv2_review_missing),
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    DetailField(stringResource(R.string.iv2_positive), shot.positive)
                    DetailField(stringResource(R.string.iv2_negative), shot.negative)
                    if (shot.characterFields.isEmpty()) Text(stringResource(R.string.iv2_no_character_fields),
                        style = MaterialTheme.typography.bodySmall)
                    shot.characterFields.forEach { (name, value) -> DetailField(name, value) }
                    Text(stringResource(R.string.iv2_fingerprint, shot.recipeFingerprint),
                        style = MaterialTheme.typography.labelSmall)
                }
            }
            shot.frozenParameters?.let { parameters ->
                item {
                    val missing = stringResource(R.string.iv2_host_parameter_missing)
                    Surface(shape = RoundedCornerShape(12.dp), tonalElevation = 1.dp) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(stringResource(R.string.iv2_host_frozen_parameters), style = MaterialTheme.typography.titleSmall)
                            ParamRow(stringResource(R.string.iv2_host_dimensions),
                                parameters.dimensions?.takeIf(String::isNotBlank) ?: missing)
                            ParamRow(stringResource(R.string.iv2_host_fixed_seed), parameters.seed?.toString() ?: missing)
                            ParamRow(stringResource(R.string.iv2_host_steps), parameters.steps?.toString() ?: missing)
                            ParamRow(stringResource(R.string.iv2_host_sampler), parameters.sampler?.takeIf(String::isNotBlank) ?: missing)
                            ParamRow(stringResource(R.string.iv2_host_scale), parameters.scale?.toString() ?: missing)
                        }
                    }
                }
            }
        }
        CenterBottomBar {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                if (shot.canAnalyze) OutlinedButton(onClick = onAnalyze, enabled = !busy,
                    modifier = Modifier.weight(1f).testTag("center-shot-analyze")) {
                    Text(stringResource(R.string.iv2_host_analyze_shot))
                }
                if (shot.canReview) Button(onClick = onApprove, enabled = !busy,
                    modifier = Modifier.weight(1f).testTag("iv2-review")) {
                    Text(stringResource(R.string.iv2_review_confirm))
                }
                if (shot.canGenerate) Button(onClick = onGenerate, enabled = !busy,
                    modifier = Modifier.weight(1f).testTag("iv2-generate")) {
                    Text(stringResource(R.string.iv2_host_generate_shot))
                }
                if (shot.canAdopt) Button(onClick = { shot.selectedVersion?.let { onAdopt(it.id, null) } },
                    enabled = !busy, modifier = Modifier.weight(1f).testTag("iv2-adopt")) {
                    Text(stringResource(R.string.iv2_adopt))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                if (shot.canRedraw) TextButton(onClick = onRedraw, enabled = !busy) {
                    Text(stringResource(R.string.iv2_host_new_version))
                }
                if (shot.canEditPrompt) TextButton(onClick = onEditPrompt, enabled = !busy) {
                    Text(stringResource(R.string.iv2_host_edit_prompt))
                }
                if (shot.canAdopt || shot.canGenerate) Text(
                    stringResource(R.string.iv2_adopt_note), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun VersionCard(version: IllustrationVersionUi, selected: Boolean, onClick: () -> Unit) {
    val border = if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp)) else Modifier
    Column(Modifier.width(124.dp).then(border).clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick)
        .padding(4.dp).testTag("iv2-version-${version.id}"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        IllustrationImage(version, Modifier.fillMaxWidth().height(84.dp))
        Text(version.label, style = MaterialTheme.typography.labelSmall,
            color = if (selected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface)
        if (version.adopted) Text(stringResource(R.string.iv2_body_version),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
    }
}

@Composable
private fun DetailField(title: String, value: String) {
    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.bodySmall, maxLines = 6, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ParamRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(1.4f), style = MaterialTheme.typography.bodySmall)
    }
}
