package com.mozhi.reader.feature.illustrationv2.center

import com.mozhi.reader.feature.illustrationv2.FoldSection

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.illustrationv2.FrozenLoreHit
import com.mozhi.reader.ai.illustrationv2.FrozenPromptSource
import com.mozhi.reader.ai.illustrationv2.PromptSourceKind
import com.mozhi.reader.feature.illustrationv2.IllustrationImage
import com.mozhi.reader.feature.illustrationv2.IllustrationNotices
import com.mozhi.reader.feature.illustrationv2.IllustrationShotUi
import com.mozhi.reader.feature.illustrationv2.IllustrationStatus
import com.mozhi.reader.feature.illustrationv2.IllustrationVersionUi
import com.mozhi.reader.feature.illustrationv2.ReviewStatus
import com.mozhi.reader.feature.illustrationv2.ShotStatus

@Composable
internal fun IllustrationCenterShotDetail(
    shot: IllustrationShotUi,
    busy: Boolean,
    onBack: () -> Unit,
    onSelectVersion: (String) -> Unit,
    onCandidateSelected: (String, Int) -> Unit,
    onAnalyze: () -> Unit,
    onRedraw: () -> Unit,
    onApprove: () -> Unit,
    onEditPrompt: () -> Unit,
    onGenerate: () -> Unit,
    onAdopt: (String, Int?) -> Unit,
    onRetryUnknown: () -> Unit,
    onResolvePending: () -> Unit
) {
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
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
        LazyColumn(Modifier.weight(1f).testTag("center-shot-detail-list"), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    IllustrationImage(shot.selectedVersion, Modifier.fillMaxWidth().height(220.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        IllustrationStatus(shot)
                        if (shot.candidates.isNotEmpty()) Text(stringResource(R.string.i18n_cleanup_shot_candidates_count, shot.candidates.size),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                        TextButton(onClick = onRetryUnknown, enabled = !busy,
                            modifier = Modifier.testTag("iv2-retry-unknown-new-version")) {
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
            if (shot.description.isNotBlank()) item {
                Surface(shape = RoundedCornerShape(12.dp), tonalElevation = 1.dp) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.iv2_description), style = MaterialTheme.typography.titleSmall)
                        Text(shot.description, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            if (shot.notices.isNotEmpty()) item { IllustrationNotices(shot.notices) }
            if (shot.promptSources.isNotEmpty() || shot.loreHits.isNotEmpty() ||
                shot.directorPresetName.isNotBlank()) item { PromptSourcesCard(shot) }
            if (shot.promptDraft) item {
                Text(stringResource(R.string.iv2_host_prompt_draft_hint),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.testTag("iv2-prompt-draft-hint"))
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.iv2_review_title), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.iv2_review_note), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (shot.review != ReviewStatus.CURRENT) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            when {
                                shot.review == ReviewStatus.STALE && !shot.canAnalyze -> stringResource(R.string.i18n_cleanup_shot_review_stale)
                                shot.review == ReviewStatus.STALE -> stringResource(R.string.iv2_review_stale)
                                else -> stringResource(R.string.iv2_review_missing)
                            },
                            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f))
                        if (shot.canAnalyze) TextButton(onClick = onAnalyze, enabled = !busy,
                            modifier = Modifier.testTag("iv2-review-stale-analyze")) { Text(stringResource(R.string.i18n_cleanup_reanalyze)) }
                    }
                    FoldSection(
                        title = stringResource(R.string.i18n_cleanup_actual_sent_content),
                        summary = buildString {
                            append(stringResource(R.string.i18n_cleanup_shot_send_directions))
                            if (shot.characterFields.isNotEmpty()) {
                                append(" · ")
                                append(stringResource(R.string.i18n_cleanup_shot_send_character_fields, shot.characterFields.size))
                            }
                            append(" · ")
                            append(stringResource(R.string.i18n_cleanup_shot_send_fingerprint, shot.recipeFingerprint.take(8)))
                        },
                        initiallyExpanded = false,
                        testTag = "shot-send-content"
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            DetailField(stringResource(R.string.iv2_positive), shot.positive)
                            DetailField(stringResource(R.string.iv2_negative), shot.negative)
                            if (shot.characterFields.isEmpty()) Text(stringResource(R.string.iv2_no_character_fields),
                                style = MaterialTheme.typography.bodySmall)
                            shot.characterFields.forEach { (name, value) -> DetailField(name, value) }
                            Text(stringResource(R.string.i18n_cleanup_recipe_fingerprint, shot.recipeFingerprint.take(8)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            shot.frozenParameters?.let { parameters ->
                item {
                    val missing = stringResource(R.string.iv2_host_parameter_missing)
                    FoldSection(
                        title = stringResource(R.string.iv2_host_frozen_parameters),
                        summary = listOf(
                            parameters.dimensions?.takeIf(String::isNotBlank) ?: missing,
                            stringResource(R.string.i18n_cleanup_shot_steps, parameters.steps?.toString() ?: missing),
                            parameters.sampler?.takeIf(String::isNotBlank) ?: missing
                        ).joinToString(" · "),
                        initiallyExpanded = false,
                        testTag = "shot-frozen-parameters"
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
            val primaryActions = listOfNotNull(
                "generate".takeIf { shot.canGenerate },
                "adopt".takeIf { shot.canAdopt },
                "review".takeIf { shot.canReview },
                "analyze".takeIf { shot.canAnalyze }
            )
            val overflow = primaryActions.drop(2)
            if (primaryActions.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    primaryActions.take(2).forEach { action ->
                        ShotPrimaryAction(
                            action = action,
                            busy = busy,
                            modifier = Modifier.weight(1f),
                            onAnalyze = onAnalyze,
                            onApprove = onApprove,
                            onGenerate = onGenerate,
                            onAdopt = { shot.selectedVersion?.let { onAdopt(it.id, null) } }
                        )
                    }
                }
            }
            if (overflow.isNotEmpty() || shot.canRedraw || shot.canEditPrompt) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().testTag("center-shot-secondary-actions")) {
                    overflow.forEach { action ->
                        ShotSecondaryAction(action, busy, onAnalyze, onApprove, onGenerate,
                            onAdopt = { shot.selectedVersion?.let { onAdopt(it.id, null) } })
                    }
                    if (shot.canRedraw) TextButton(onClick = onRedraw, enabled = !busy,
                        modifier = Modifier.testTag("center-shot-redraw")) {
                        Text(stringResource(R.string.iv2_host_new_version))
                    }
                    if (shot.canEditPrompt) TextButton(onClick = onEditPrompt, enabled = !busy,
                        modifier = Modifier.testTag("center-shot-edit-prompt")) {
                        Text(stringResource(R.string.iv2_host_edit_prompt))
                    }
                }
            }
            if (shot.canAdopt || shot.canGenerate) Text(
                stringResource(R.string.iv2_adopt_note), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun shotActionTag(action: String): String = when (action) {
    "generate" -> "iv2-generate"
    "adopt" -> "iv2-adopt"
    "review" -> "iv2-review"
    else -> "center-shot-analyze"
}

private fun shotActionLabel(action: String): Int = when (action) {
    "generate" -> R.string.iv2_host_generate_shot
    "adopt" -> R.string.iv2_adopt
    "review" -> R.string.iv2_review_confirm
    else -> R.string.iv2_host_analyze_shot
}

private fun shotActionClick(action: String, onAnalyze: () -> Unit, onApprove: () -> Unit,
    onGenerate: () -> Unit, onAdopt: () -> Unit): () -> Unit = when (action) {
    "generate" -> onGenerate
    "adopt" -> onAdopt
    "review" -> onApprove
    else -> onAnalyze
}

@Composable
private fun ShotPrimaryAction(action: String, busy: Boolean, modifier: Modifier = Modifier,
    onAnalyze: () -> Unit, onApprove: () -> Unit, onGenerate: () -> Unit, onAdopt: () -> Unit) {
    val onClick = shotActionClick(action, onAnalyze, onApprove, onGenerate, onAdopt)
    val tagged = modifier.testTag(shotActionTag(action))
    if (action == "analyze") {
        OutlinedButton(onClick = onClick, enabled = !busy, modifier = tagged) {
            Text(stringResource(shotActionLabel(action)))
        }
    } else {
        Button(onClick = onClick, enabled = !busy, modifier = tagged) {
            Text(stringResource(shotActionLabel(action)))
        }
    }
}

@Composable
private fun ShotSecondaryAction(action: String, busy: Boolean, onAnalyze: () -> Unit,
    onApprove: () -> Unit, onGenerate: () -> Unit, onAdopt: () -> Unit) {
    val onClick = shotActionClick(action, onAnalyze, onApprove, onGenerate, onAdopt)
    TextButton(onClick = onClick, enabled = !busy,
        modifier = Modifier.testTag(shotActionTag(action))) {
        Text(stringResource(shotActionLabel(action)))
    }
}

@Composable
private fun PromptSourcesCard(shot: IllustrationShotUi) {
    var expanded by remember(shot.id) { mutableStateOf(false) }
    val visibleSources = if (expanded) shot.promptSources else shot.promptSources.take(2)
    val constantCount = shot.loreHits.count { it.constant }
    val triggeredCount = shot.loreHits.size - constantCount
    val totalSourceCount = promptSourceTotalCount(shot.promptSources, shot.loreHits)
    val presetName = shot.directorPresetName.trim()
        .ifBlank { stringResource(R.string.iv2_center_prompt_effective_preset_unknown) }
    FoldSection(
        title = stringResource(R.string.iv2_center_prompt_sources),
        summary = stringResource(R.string.iv2_center_prompt_sources_summary, totalSourceCount),
        count = totalSourceCount,
        initiallyExpanded = true,
        testTag = "shot-prompt-sources"
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.iv2_center_prompt_effective_preset, presetName),
                style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium,
                modifier = Modifier.testTag("center-prompt-effective-preset"))
            Text(stringResource(R.string.iv2_center_prompt_lore_hits_title, constantCount, triggeredCount),
                style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium,
                modifier = Modifier.testTag("center-prompt-lore-hits"))
            if (shot.loreHits.isEmpty()) {
                Text(stringResource(R.string.iv2_center_prompt_lore_hits_empty),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                shot.loreHits.forEach { hit ->
                    Column(Modifier.fillMaxWidth().testTag("center-lore-hit-${hit.id}"),
                        verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Surface(shape = RoundedCornerShape(6.dp),
                                color = if (hit.constant) MaterialTheme.colorScheme.secondaryContainer
                                else MaterialTheme.colorScheme.tertiaryContainer) {
                                Text(stringResource(if (hit.constant) R.string.iv2_prompt_source_lore_constant
                                    else R.string.iv2_prompt_source_lore_triggered),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (hit.constant) MaterialTheme.colorScheme.onSecondaryContainer
                                    else MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp))
                            }
                            Text(hit.title.ifBlank { hit.id }, style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f))
                        }
                        if (hit.matchedKeys.isNotEmpty()) {
                            Text(stringResource(R.string.iv2_center_prompt_lore_hit_keys,
                                hit.matchedKeys.joinToString(" / ")),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (hit.contentPreview.isNotBlank()) {
                            Text(hit.contentPreview, style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = if (expanded) 4 else 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            if (shot.promptSources.isNotEmpty()) {
                Text(stringResource(R.string.iv2_center_prompt_sources_list_title, shot.promptSources.size),
                    style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                Text(stringResource(R.string.iv2_center_prompt_sources_note), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                visibleSources.forEach { source ->
                    Column(Modifier.fillMaxWidth().testTag("center-prompt-source-${source.id}"),
                        verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                                Text(promptKindLabel(source.kind), style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp))
                            }
                            Text(source.label.removePrefix(stringResource(R.string.i18n_cleanup_director_preset_colon)).trim(),
                                style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        }
                        val details = buildList {
                            add(promptFieldLabel(source.field))
                            if (source.tags.isNotEmpty()) add(source.tags.joinToString(", "))
                        }.joinToString(" · ")
                        Text(details, style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = if (expanded) 12 else 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable { expanded = !expanded })
                    }
                }
                if (shot.promptSources.size > 2) {
                    TextButton(onClick = { expanded = !expanded },
                        modifier = Modifier.testTag("center-prompt-sources-toggle")) {
                        Text((if (expanded) stringResource(R.string.i18n_cleanup_prompt_sources_collapse)
                            else stringResource(R.string.i18n_cleanup_prompt_sources_expand, shot.promptSources.size)) +
                            if (expanded) " ▴" else " ▾")
                    }
                }
            }
        }
    }
}

/**
 * Counts distinct prompt sources: lore hits already represented by `LORE_CONSTANT` /
 * `LORE_TRIGGERED` entries in [promptSources] are not counted a second time.
 */
internal fun promptSourceTotalCount(
    promptSources: List<FrozenPromptSource>,
    loreHits: List<FrozenLoreHit>
): Int {
    val representedLoreIds = promptSources.asSequence()
        .filter { it.kind == PromptSourceKind.LORE_CONSTANT || it.kind == PromptSourceKind.LORE_TRIGGERED }
        .map { it.id.removePrefix("lore:") }
        .toSet()
    return promptSources.size + loreHits.count { it.id !in representedLoreIds }
}

@Composable
private fun promptKindLabel(kind: com.mozhi.reader.ai.illustrationv2.PromptSourceKind): String = stringResource(
    when (kind) {
        com.mozhi.reader.ai.illustrationv2.PromptSourceKind.DIRECTOR_PRESET -> R.string.iv2_center_prompt_kind_director
        com.mozhi.reader.ai.illustrationv2.PromptSourceKind.LORE_CONSTANT -> R.string.iv2_center_prompt_kind_lore_constant
        com.mozhi.reader.ai.illustrationv2.PromptSourceKind.LORE_TRIGGERED -> R.string.iv2_center_prompt_kind_lore_triggered
        com.mozhi.reader.ai.illustrationv2.PromptSourceKind.CHARACTER_SNAPSHOT -> R.string.iv2_center_prompt_kind_character
        com.mozhi.reader.ai.illustrationv2.PromptSourceKind.QUALITY_PREFIX -> R.string.iv2_center_prompt_kind_quality
        com.mozhi.reader.ai.illustrationv2.PromptSourceKind.NEGATIVE_PRESET -> R.string.iv2_center_prompt_kind_negative
        com.mozhi.reader.ai.illustrationv2.PromptSourceKind.USER_OVERRIDE -> R.string.iv2_center_prompt_kind_user
        com.mozhi.reader.ai.illustrationv2.PromptSourceKind.MODEL_DEFAULT -> R.string.iv2_center_prompt_kind_model
    })

@Composable
private fun promptFieldLabel(field: com.mozhi.reader.ai.illustrationv2.PromptSourceField): String = stringResource(
    when (field) {
        com.mozhi.reader.ai.illustrationv2.PromptSourceField.POSITIVE -> R.string.iv2_center_prompt_field_positive
        com.mozhi.reader.ai.illustrationv2.PromptSourceField.NEGATIVE -> R.string.iv2_center_prompt_field_negative
        com.mozhi.reader.ai.illustrationv2.PromptSourceField.CHARACTER -> R.string.iv2_center_prompt_field_character
    })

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
