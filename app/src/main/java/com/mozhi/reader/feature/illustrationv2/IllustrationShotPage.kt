package com.mozhi.reader.feature.illustrationv2

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.illustrationv2.PromptSourceField
import com.mozhi.reader.ai.illustrationv2.PromptSourceKind
import com.mozhi.reader.ui.components.MoReadSecondaryPage
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.components.MoReadTextField

@Composable
fun IllustrationShotPage(shot: IllustrationShotUi, actions: IllustrationActions,
    modifier: Modifier = Modifier) {
    MoReadSecondaryPage(title = shot.title, subtitle = shot.anchorLabel,
        onBack = actions::onBack, modifier = modifier, bottomBar = {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { actions.onGenerate(shot.id) }, enabled = shot.canGenerate,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("iv2-generate")) {
                        Text(stringResource(R.string.iv2_host_generate_shot))
                    }
                    Button(onClick = { shot.selectedVersion?.let { actions.onAdopt(shot.id, it.id) } },
                        enabled = shot.canAdopt,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("iv2-adopt")) {
                        Text(stringResource(R.string.iv2_adopt))
                    }
                }
                Text(stringResource(R.string.iv2_adopt_note), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                IllustrationImage(shot.selectedVersion, Modifier.fillMaxWidth().height(220.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IllustrationStatus(shot)
                    shot.selectedVersion?.let { Text(it.label, style = MaterialTheme.typography.labelMedium) }
                }
                if (shot.pendingAdoption) {
                    Text(stringResource(R.string.iv2_host_pending_note), color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { actions.onResolvePendingAdoption(shot.id) }, modifier = Modifier.testTag("iv2-pending-inspect")) {
                        Text(stringResource(R.string.iv2_host_reconcile))
                    }
                } else if (shot.status == ShotStatus.UNKNOWN) {
                    Text(stringResource(R.string.iv2_unknown_note), color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { actions.onRetryUnknown(shot.id) }, enabled = !shot.busy,
                        modifier = Modifier.testTag("iv2-retry-unknown-new-version")) {
                        Text(stringResource(R.string.iv2_unknown_action))
                    }
                }
            }
        }
        if (shot.versions.isNotEmpty()) item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.iv2_versions), style = MaterialTheme.typography.titleSmall)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(shot.versions, key = { it.id }) { version ->
                        Column(Modifier.width(128.dp).clickable { actions.onSelectVersion(shot.id, version.id) }
                            .testTag("iv2-version-${version.id}"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            IllustrationImage(version, Modifier.width(128.dp).height(80.dp))
                            Text(version.label, style = MaterialTheme.typography.labelMedium,
                                color = if (version.id == shot.selectedVersionId) MaterialTheme.colorScheme.tertiary
                                    else MaterialTheme.colorScheme.onSurface)
                            if (version.adopted) Text(stringResource(R.string.iv2_body_version),
                                style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
        if (shot.candidates.isNotEmpty()) item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.iv2_candidates_title), style = MaterialTheme.typography.titleSmall)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(shot.candidates, key = { "${it.versionId}-${it.index}" }) { candidate ->
                        val border = if (candidate.selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary,
                            RoundedCornerShape(12.dp)) else Modifier
                        Column((Modifier.width(128.dp).then(border)
                            .clickable { actions.onCandidateSelected(shot.id, candidate.versionId, candidate.index) })
                            .testTag("iv2-candidate-${candidate.versionId}-${candidate.index}"),
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            IllustrationImage(IllustrationVersionUi("${candidate.versionId}-${candidate.index}",
                                candidate.label, candidate.localImagePath, candidate.assetAvailable),
                                Modifier.width(128.dp).height(80.dp))
                            Text(candidate.label, style = MaterialTheme.typography.labelMedium,
                                color = if (candidate.selected) MaterialTheme.colorScheme.tertiary
                                    else MaterialTheme.colorScheme.onSurface)
                            if (candidate.adopted) Text(stringResource(R.string.iv2_body_version),
                                style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
        item {
            MoReadSection(title = stringResource(R.string.iv2_description)) {
                Text(shot.description, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (shot.notices.isNotEmpty()) item { IllustrationNotices(shot.notices) }
        if (shot.promptDraft) item {
            Text(stringResource(R.string.iv2_host_prompt_draft_hint),
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag("iv2-prompt-draft-hint"))
        }
        if (shot.review == ReviewStatus.STALE) item {
            TextButton(onClick = actions::onOpenSettings) { Text(stringResource(R.string.iv2_host_update_snapshot)) }
        }
        if (shot.canAnalyze || shot.canRedraw || shot.canEditPrompt) item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (shot.canAnalyze) TextButton(onClick = { actions.onAnalyzeShot(shot.id) }) {
                    Text(stringResource(R.string.iv2_host_analyze_shot))
                }
                if (shot.canRedraw) TextButton(onClick = { actions.onRedraw(shot.id) }) {
                    Text(stringResource(R.string.iv2_host_new_version))
                }
                if (shot.canEditPrompt) TextButton(onClick = { actions.onEditPrompt(shot.id) }) {
                    Text(stringResource(R.string.iv2_host_edit_prompt))
                }
            }
        }
        shot.frozenParameters?.let { parameters -> item {
            MoReadSection(title = stringResource(R.string.iv2_host_frozen_parameters),
                footer = stringResource(R.string.iv2_host_frozen_parameters_note)) {
                val missing = stringResource(R.string.iv2_host_parameter_missing)
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FrozenParameter(stringResource(R.string.iv2_host_dimensions), parameters.dimensions?.takeIf(String::isNotBlank) ?: missing)
                    FrozenParameter(stringResource(R.string.iv2_host_fixed_seed), parameters.seed?.toString() ?: missing)
                    FrozenParameter(stringResource(R.string.iv2_host_steps), parameters.steps?.toString() ?: missing)
                    FrozenParameter(stringResource(R.string.iv2_host_sampler), parameters.sampler?.takeIf(String::isNotBlank) ?: missing)
                    FrozenParameter(stringResource(R.string.iv2_host_scale), parameters.scale?.toString() ?: missing)
                    FrozenParameter(stringResource(R.string.iv2_host_frozen_channel), parameters.channel.ifBlank { missing })
                }
            }
        } }
        if (shot.promptSources.isNotEmpty() || shot.loreHits.isNotEmpty() || shot.directorPresetName.isNotBlank()) item {
            MoReadSection(title = stringResource(R.string.iv2_prompt_source_title),
                footer = stringResource(R.string.iv2_prompt_source_scope)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val presetName = shot.directorPresetName.trim()
                        .ifBlank { stringResource(R.string.iv2_center_prompt_effective_preset_unknown) }
                    Text(stringResource(R.string.iv2_center_prompt_effective_preset, presetName),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.testTag("center-prompt-effective-preset"))
                    Text(stringResource(R.string.iv2_center_prompt_lore_hits_title,
                        shot.loreHits.count { it.constant }, shot.loreHits.count { !it.constant }),
                        style = MaterialTheme.typography.bodySmall)
                    if (shot.loreHits.isEmpty()) {
                        Text(stringResource(R.string.iv2_center_prompt_lore_hits_empty),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        shot.loreHits.forEach { hit ->
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp),
                                modifier = Modifier.testTag("center-lore-hit-${hit.id}")) {
                                Text(stringResource(if (hit.constant) R.string.iv2_prompt_source_lore_constant
                                    else R.string.iv2_prompt_source_lore_triggered),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary)
                                Text(hit.title.ifBlank { hit.id }, style = MaterialTheme.typography.bodySmall)
                                if (hit.matchedKeys.isNotEmpty()) Text(stringResource(
                                    R.string.iv2_center_prompt_lore_hit_keys, hit.matchedKeys.joinToString(" / ")),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (hit.contentPreview.isNotBlank()) Text(hit.contentPreview,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    if (shot.promptSources.isNotEmpty()) {
                        Text(stringResource(R.string.iv2_center_prompt_sources_list_title, shot.promptSources.size),
                            style = MaterialTheme.typography.bodySmall)
                        shot.promptSources.forEach { source ->
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(promptSourceKindLabel(source.kind), style = MaterialTheme.typography.titleSmall)
                                Text(source.label, style = MaterialTheme.typography.bodySmall)
                                Text(stringResource(R.string.iv2_prompt_source_id, source.id),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(promptSourceFieldLabel(source.field), style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary)
                                Text(source.tags.joinToString(", "), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
        item {
            MoReadSection(title = stringResource(R.string.iv2_review_title),
                footer = stringResource(R.string.iv2_review_note)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (shot.review != ReviewStatus.CURRENT) Text(
                        stringResource(if (shot.review == ReviewStatus.STALE) R.string.iv2_review_stale else R.string.iv2_review_missing),
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    FrozenField(stringResource(R.string.iv2_positive), shot.positive)
                    FrozenField(stringResource(R.string.iv2_negative), shot.negative)
                    if (shot.characterFields.isEmpty()) Text(stringResource(R.string.iv2_no_character_fields),
                        style = MaterialTheme.typography.bodySmall)
                    shot.characterFields.forEach { (name, value) -> FrozenField(name, value) }
                    Text(stringResource(R.string.iv2_fingerprint, shot.recipeFingerprint),
                        style = MaterialTheme.typography.labelSmall)
                    OutlinedButton(onClick = { actions.onReview(shot.id) }, enabled = shot.canReview && !shot.busy,
                        modifier = Modifier.fillMaxWidth().testTag("iv2-review")) {
                        Text(stringResource(R.string.iv2_review_confirm))
                    }
                }
            }
        }
    }
}

@Composable
private fun promptSourceKindLabel(kind: PromptSourceKind): String = stringResource(when (kind) {
    PromptSourceKind.DIRECTOR_PRESET -> R.string.iv2_prompt_source_director
    PromptSourceKind.LORE_CONSTANT -> R.string.iv2_prompt_source_lore_constant
    PromptSourceKind.LORE_TRIGGERED -> R.string.iv2_prompt_source_lore_triggered
    PromptSourceKind.CHARACTER_SNAPSHOT -> R.string.iv2_prompt_source_appearance
    PromptSourceKind.QUALITY_PREFIX -> R.string.iv2_prompt_source_quality
    PromptSourceKind.NEGATIVE_PRESET -> R.string.iv2_prompt_source_negative
    PromptSourceKind.USER_OVERRIDE -> R.string.iv2_prompt_source_user
    PromptSourceKind.MODEL_DEFAULT -> R.string.iv2_prompt_source_model_default
})

@Composable
private fun promptSourceFieldLabel(field: PromptSourceField): String = stringResource(when (field) {
    PromptSourceField.POSITIVE -> R.string.iv2_prompt_source_positive
    PromptSourceField.NEGATIVE -> R.string.iv2_prompt_source_negative
    PromptSourceField.CHARACTER -> R.string.iv2_prompt_source_character
})

@Composable
private fun FrozenParameter(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(1.5f), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun FrozenField(title: String, value: String) {
    MoReadTextField(value = value, onValueChange = {}, label = title, readOnly = true,
        singleLine = false, minLines = 2)
}
