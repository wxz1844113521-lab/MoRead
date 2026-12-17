package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mozhi.reader.R
import com.mozhi.reader.core.illustrationv2.host.HostCharacterSelection
import com.mozhi.reader.feature.illustrationv2.IllustrationShotUi
import com.mozhi.reader.feature.illustrationv2.host.GenerateConfirmCoordinator
import com.mozhi.reader.feature.illustrationv2.host.GenerateConfirmLoreChip
import com.mozhi.reader.feature.illustrationv2.host.GenerateConfirmShotState
import com.mozhi.reader.feature.illustrationv2.host.GenerateConfirmState
import com.mozhi.reader.feature.illustrationv2.host.IllustrationHostState
import com.mozhi.reader.feature.illustrationv2.host.IllustrationPromptEditor
import com.mozhi.reader.feature.illustrationv2.host.NovelAiIllustrationViewModel
import kotlinx.coroutines.launch

/** Host wrapper so callers can keep a nullable coordinator without duplicating dialog wiring. */
@Composable
internal fun GenerateConfirmDialogHost(
    coordinator: GenerateConfirmCoordinator?,
    skipGenerateConfirm: Boolean,
    onSkipGenerateConfirmChange: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    coordinator?.let {
        GenerateConfirmDialog(
            coordinator = it,
            skipGenerateConfirm = skipGenerateConfirm,
            onSkipGenerateConfirmChange = onSkipGenerateConfirmChange,
            onDismiss = onDismiss
        )
    }
}

@Composable
internal fun GenerateConfirmDialog(
    coordinator: GenerateConfirmCoordinator,
    skipGenerateConfirm: Boolean,
    onSkipGenerateConfirmChange: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val state by coordinator.state.collectAsState()
    val scope = rememberCoroutineScope()
    val busy = state.polishing || state.confirming
    Dialog(
        onDismissRequest = { if (!state.confirming) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            tonalElevation = 4.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
                .fillMaxHeight(0.9f)
                .testTag("generate-confirm-dialog")
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(R.string.generate_confirm_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = stringResource(
                        R.string.generate_confirm_scope,
                        state.shots.size,
                        state.expectedImages
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (state.shots.size > 1) {
                    Text(
                        text = stringResource(R.string.generate_confirm_target_title),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        state.shots.forEach { shot ->
                            FilterChip(
                                selected = shot.target.shotId == state.activeShotId,
                                enabled = !busy,
                                onClick = { coordinator.selectTarget(shot.target.shotId) },
                                label = { Text(shot.target.title, maxLines = 1) },
                                modifier = Modifier.testTag("generate-confirm-target-${shot.target.shotId}")
                            )
                        }
                    }
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    state.active?.let { shot ->
                        PresetSection(state, shot, busy, coordinator)
                        PromptSection(shot, busy, coordinator)
                        LoreSection(shot, busy, coordinator)
                    }
                }
                state.error?.let { message ->
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier
                                .padding(8.dp)
                                .testTag("generate-confirm-error")
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { scope.launch { coordinator.repolish() } },
                        enabled = state.canRepolish,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("generate-confirm-repolish")
                    ) {
                        Text(
                            text = stringResource(
                                if (state.polishing) R.string.generate_confirm_repolishing
                                else R.string.generate_confirm_repolish
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Button(
                        onClick = {
                            scope.launch { if (coordinator.confirm()) onDismiss() }
                        },
                        enabled = state.canConfirm,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("generate-confirm-submit")
                    ) {
                        Text(
                            text = stringResource(
                                if (state.confirming) R.string.generate_confirm_submitting
                                else R.string.generate_confirm_submit
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = skipGenerateConfirm,
                        onCheckedChange = onSkipGenerateConfirmChange,
                        modifier = Modifier.testTag("generate-confirm-skip-next")
                    )
                    Text(
                        text = stringResource(R.string.generate_confirm_skip_next),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun PresetSection(
    state: GenerateConfirmState,
    shot: GenerateConfirmShotState,
    busy: Boolean,
    coordinator: GenerateConfirmCoordinator
) {
    Text(
        text = stringResource(R.string.generate_confirm_preset_title),
        style = MaterialTheme.typography.titleSmall
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        state.presets.forEach { preset ->
            FilterChip(
                selected = shot.presetId == preset.id,
                enabled = !busy,
                onClick = { coordinator.selectPreset(preset.id) },
                label = { Text(preset.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                modifier = Modifier.testTag("generate-confirm-preset-${preset.id}")
            )
        }
    }
    if (shot.needsRepolish) {
        Surface(
            color = MaterialTheme.colorScheme.tertiaryContainer,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = stringResource(R.string.generate_confirm_repolish_needed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier
                    .padding(8.dp)
                    .testTag("generate-confirm-dirty-hint")
            )
        }
    } else if (shot.repolished) {
        Text(
            text = stringResource(R.string.generate_confirm_repolished),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.testTag("generate-confirm-repolished-hint")
        )
    }
}

@Composable
private fun LoreSection(
    shot: GenerateConfirmShotState,
    busy: Boolean,
    coordinator: GenerateConfirmCoordinator
) {
    Text(
        text = stringResource(
            R.string.generate_confirm_lore_title,
            shot.chips.count { it.selected },
            shot.chips.size
        ),
        style = MaterialTheme.typography.titleSmall
    )
    if (shot.chips.isEmpty()) {
        Text(
            text = stringResource(R.string.generate_confirm_lore_empty),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        return
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        shot.chips.forEach { chip ->
            val label = chipLabel(chip)
            FilterChip(
                selected = chip.selected,
                enabled = !busy,
                onClick = { coordinator.toggleChip(chip.id) },
                label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                modifier = Modifier.testTag("generate-confirm-chip-${chip.id}")
            )
        }
    }
}

@Composable
private fun chipLabel(chip: GenerateConfirmLoreChip): String = when {
    chip.constant && chip.hit -> stringResource(R.string.generate_confirm_chip_constant, chip.title)
    !chip.constant && chip.hit -> stringResource(R.string.generate_confirm_chip_triggered, chip.title)
    chip.constant -> stringResource(R.string.generate_confirm_chip_constant_manual, chip.title)
    else -> stringResource(R.string.generate_confirm_chip_triggered_manual, chip.title)
}

@Composable
private fun PromptSection(
    shot: GenerateConfirmShotState,
    busy: Boolean,
    coordinator: GenerateConfirmCoordinator
) {
    Text(
        text = stringResource(R.string.generate_confirm_prompt_title),
        style = MaterialTheme.typography.titleSmall
    )
    if (shot.promptChanged) {
        Text(
            text = stringResource(R.string.generate_confirm_prompt_changed),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.testTag("generate-confirm-prompt-changed")
        )
    }
    OutlinedTextField(
        value = shot.positive,
        onValueChange = coordinator::editPositive,
        enabled = !busy,
        label = { Text(stringResource(R.string.generate_confirm_positive)) },
        minLines = 2,
        maxLines = 5,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("generate-confirm-positive")
    )
    OutlinedTextField(
        value = shot.negative,
        onValueChange = coordinator::editNegative,
        enabled = !busy,
        label = { Text(stringResource(R.string.generate_confirm_negative)) },
        minLines = 2,
        maxLines = 4,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("generate-confirm-negative")
    )
}

@Composable
internal fun CastDialog(
    chapter: com.mozhi.reader.core.illustrationv2.host.HostChapterContext?,
    selections: List<HostCharacterSelection>,
    onToggle: (String, Boolean) -> Unit,
    onAppearance: (String, String) -> Unit,
    onOutfit: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.iv2_center_cast_title)) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (chapter == null || chapter.characters.isEmpty()) {
                    Text(stringResource(R.string.iv2_center_cast_empty))
                }
                chapter?.characters.orEmpty().forEach { character ->
                    val selection = selections.firstOrNull { it.characterKey == character.key }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = selection != null, onCheckedChange = { onToggle(character.key, it) })
                        Text(character.name, style = MaterialTheme.typography.titleSmall)
                    }
                    if (selection != null) {
                        character.appearances.forEach { look ->
                            FilterChip(selected = selection.appearanceId == look.id,
                                onClick = { onAppearance(character.key, look.id) },
                                label = { Text(look.name) })
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = selection.outfitId == null,
                                onClick = { onOutfit(character.key, "") },
                                label = { Text(stringResource(R.string.iv2_host_no_outfit)) })
                            chapter?.outfits.orEmpty().forEach { outfit ->
                                FilterChip(selected = selection.outfitId == outfit.id,
                                    onClick = { onOutfit(character.key, outfit.id) },
                                    label = { Text(outfit.name) })
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.iv2_center_close)) } })
}

@Composable
internal fun CenterShotDialogs(
    state: IllustrationHostState,
    shots: List<IllustrationShotUi>,
    viewModel: NovelAiIllustrationViewModel,
    confirmation: CenterConfirmation?,
    onDismissConfirmation: () -> Unit,
    editingShotId: String?,
    onDismissEdit: () -> Unit,
    reconcilingShotId: String?,
    onDismissReconcile: () -> Unit
) {
    confirmation?.let { pending ->
        val plan = pending.generation
        val valid = plan == null || plan == centerGenerationPlan(state.session, shots, state.candidateCount)
            ?.selected(plan.ids.toSet())
        AlertDialog(onDismissRequest = onDismissConfirmation,
            text = {
                Text(when {
                    !valid -> stringResource(R.string.iv2_generation_changed)
                    plan != null -> stringResource(pending.message, plan.ids.size, plan.total)
                    pending.message == R.string.iv2_host_adopt_selected_confirm -> stringResource(pending.message,
                        shots.count { it.hasSelectedAdoptableCandidate })
                    else -> stringResource(pending.message)
                })
            },
            confirmButton = {
                TextButton(onClick = { onDismissConfirmation(); pending.action() }, enabled = !state.busy && valid) {
                    Text(stringResource(if (pending.unknown) R.string.iv2_host_confirm_not_completed else R.string.iv2_host_confirm))
                }
            },
            dismissButton = { TextButton(onClick = onDismissConfirmation) { Text(stringResource(R.string.iv2_host_cancel)) } })
    }
    editingShotId?.let { id ->
        shots.firstOrNull { it.id == id }?.let { shot ->
            IllustrationPromptEditor(shot, onDismissEdit) { positive, negative, characters ->
                onDismissEdit(); viewModel.editPrompt(id, positive, negative, characters)
            }
        }
    }
    reconcilingShotId?.let { id ->
        AlertDialog(onDismissRequest = onDismissReconcile,
            title = { Text(stringResource(R.string.iv2_host_reconcile)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.iv2_host_pending_note))
                    if (state.pendingOptions.isEmpty()) Text(stringResource(R.string.iv2_host_no_formal_match))
                    state.pendingOptions.forEachIndexed { index, asset ->
                        coil3.compose.AsyncImage(model = java.io.File(asset.path), contentDescription = null,
                            modifier = Modifier.fillMaxWidth().height(160.dp))
                        TextButton(onClick = {
                            asset.assetId?.let { viewModel.resolvePending(id, it) }
                            onDismissReconcile()
                        }, enabled = !state.busy, modifier = Modifier.testTag("iv2-pending-option-${asset.assetId}")) {
                            Text(stringResource(R.string.iv2_host_formal_match, index + 1))
                        }
                    }
                    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = { TextButton(onClick = onDismissReconcile) { Text(stringResource(R.string.iv2_host_cancel)) } })
    }
}
