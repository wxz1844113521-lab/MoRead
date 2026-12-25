package com.mozhi.reader.feature.listen

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.AudiobookRoleEntity
import com.mozhi.reader.core.library.AudiobookEngine
import com.mozhi.reader.core.speech.SegmentVoiceTake
import com.mozhi.reader.ui.components.MoReadBottomSheet
import com.mozhi.reader.ui.components.MoReadRow
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.components.MoReadWheelOption
import com.mozhi.reader.ui.components.MoReadWheelPickerSheet

private const val SKIP_ROLE_WHEEL_VALUE = -1

/**
 * Three-part lightweight bottom sheet for tuning & re-voicing a single dialogue line in place.
 * Supports optional hiding of "Skip (silent)" for reader/stage tap-to-speak and a compact
 * multi-take version switcher whenever >= 2 successful takes exist.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SegmentTuneSheet(
    originalText: String,
    roles: List<AudiobookRoleEntity>,
    initialRoleId: Long?,
    initialInstruction: String,
    isWorking: Boolean,
    progressLabel: String?,
    onDismiss: () -> Unit,
    onRevoice: (roleId: Long?, instruction: String) -> Unit,
    onCancelRevoice: () -> Unit,
    allowSkipRole: Boolean = true,
    takes: List<SegmentVoiceTake> = emptyList(),
    adoptedTakeIndex: Int = takes.lastIndex,
    onPreviewTake: (SegmentVoiceTake) -> Unit = {},
    onAdoptTake: (Int, SegmentVoiceTake) -> Unit = { _, _ -> },
    initialPronunciationOverride: String = "",
    onRevoiceWithPronunciation: ((roleId: Long?, instruction: String, pronunciation: String) -> Unit)? = null
) {
    MoReadBottomSheet(
        onDismissRequest = {
            if (isWorking) onCancelRevoice()
            onDismiss()
        },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        SegmentTuneContent(
            originalText = originalText,
            roles = roles,
            initialRoleId = initialRoleId,
            initialInstruction = initialInstruction,
            isWorking = isWorking,
            progressLabel = progressLabel,
            onRevoice = onRevoice,
            onCancelRevoice = onCancelRevoice,
            allowSkipRole = allowSkipRole,
            takes = takes,
            adoptedTakeIndex = adoptedTakeIndex,
            onPreviewTake = onPreviewTake,
            onAdoptTake = onAdoptTake,
            initialPronunciationOverride = initialPronunciationOverride,
            onRevoiceWithPronunciation = onRevoiceWithPronunciation
        )
    }
}

/** Reusable sheet body (also rendered directly in light/dark Robolectric UI previews). */
@Composable
fun SegmentTuneContent(
    originalText: String,
    roles: List<AudiobookRoleEntity>,
    initialRoleId: Long?,
    initialInstruction: String,
    isWorking: Boolean,
    progressLabel: String?,
    onRevoice: (roleId: Long?, instruction: String) -> Unit,
    onCancelRevoice: () -> Unit,
    allowSkipRole: Boolean = true,
    takes: List<SegmentVoiceTake> = emptyList(),
    adoptedTakeIndex: Int = takes.lastIndex,
    onPreviewTake: (SegmentVoiceTake) -> Unit = {},
    onAdoptTake: (Int, SegmentVoiceTake) -> Unit = { _, _ -> },
    initialPronunciationOverride: String = "",
    onRevoiceWithPronunciation: ((roleId: Long?, instruction: String, pronunciation: String) -> Unit)? = null
) {
    var selectedRoleId by remember(originalText, initialRoleId) { mutableStateOf(initialRoleId) }
    var instruction by remember(originalText, initialInstruction) { mutableStateOf(initialInstruction) }
    var pronunciation by remember(originalText, initialPronunciationOverride) { mutableStateOf(initialPronunciationOverride) }
    var pronunciationExpanded by remember(originalText) { mutableStateOf(initialPronunciationOverride.isNotBlank()) }
    var showSpeakerWheel by remember { mutableStateOf(false) }
    var viewingTakeIndex by remember(originalText, takes.size, adoptedTakeIndex) {
        mutableIntStateOf(adoptedTakeIndex.coerceIn(0, (takes.size - 1).coerceAtLeast(0)))
    }

    val selectedRole = roles.firstOrNull { it.id == selectedRoleId }
    val speakerLabel = selectedRole?.name
        ?: stringResource(if (allowSkipRole) R.string.theater_tune_speaker_skip else R.string.sw3_tune_speaker_unassigned)
    val speakerSub = selectedRole?.let {
        stringResource(
            if (it.engine == AudiobookEngine.AI.name) R.string.theater_tune_speaker_ai
            else R.string.theater_tune_speaker_system
        )
    } ?: stringResource(if (allowSkipRole) R.string.theater_tune_speaker_skip_desc else R.string.sw3_tune_speaker_unassigned_desc)

    val quickPresets = listOf(
        stringResource(R.string.theater_tune_quick_soft) to stringResource(R.string.theater_tune_quick_soft_prompt),
        stringResource(R.string.theater_tune_quick_excited) to stringResource(R.string.theater_tune_quick_excited_prompt),
        stringResource(R.string.theater_tune_quick_slow) to stringResource(R.string.theater_tune_quick_slow_prompt),
        stringResource(R.string.theater_tune_quick_calm) to stringResource(R.string.theater_tune_quick_calm_prompt)
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 6.dp, bottom = 22.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = stringResource(R.string.theater_tune_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold
        )

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = stringResource(R.string.theater_tune_original_label),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = originalText,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        MoReadSection {
            MoReadRow(
                title = stringResource(R.string.theater_tune_speaker_label),
                subtitle = speakerSub,
                trailing = {
                    Text(
                        text = speakerLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                },
                icon = Icons.Outlined.RecordVoiceOver,
                onClick = { if (!isWorking && (allowSkipRole || roles.isNotEmpty())) showSpeakerWheel = true }
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.theater_tune_direction_label),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            OutlinedTextField(
                value = instruction,
                onValueChange = { if (!isWorking) instruction = it },
                placeholder = { Text(stringResource(R.string.theater_tune_direction_placeholder)) },
                supportingText = { Text(stringResource(R.string.theater_tune_direction_hint)) },
                minLines = 2,
                maxLines = 4,
                enabled = !isWorking,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                quickPresets.forEach { (label, prompt) ->
                    val active = instruction.trim() == prompt
                    Surface(
                        onClick = { if (!isWorking) instruction = prompt },
                        shape = RoundedCornerShape(10.dp),
                        color = if (active) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = if (active) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(
                            0.75.dp,
                            if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp, horizontal = 4.dp)
                        )
                    }
                }
            }
        }

        // Multi-take version switcher (shown cleanly only when >= 2 takes exist)
        if (takes.size >= 2) {
            SegmentTuneTakeBar(
                takes = takes,
                viewingIndex = viewingTakeIndex,
                adoptedIndex = adoptedTakeIndex,
                enabled = !isWorking,
                onStep = { nextIdx ->
                    viewingTakeIndex = nextIdx.coerceIn(0, takes.lastIndex)
                },
                onPreview = onPreviewTake,
                onAdopt = { idx, take ->
                    viewingTakeIndex = idx
                    onAdoptTake(idx, take)
                }
            )
        }

        // Default-collapsed pronunciation override (TTS only, never mutates book text)
        Surface(
            onClick = { pronunciationExpanded = !pronunciationExpanded },
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = (if (pronunciationExpanded) "▾ " else "▸ ") + stringResource(R.string.tune_pronunciation_toggle),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
            )
        }
        if (pronunciationExpanded) {
            OutlinedTextField(
                value = pronunciation,
                onValueChange = { if (!isWorking) pronunciation = it },
                placeholder = { Text(stringResource(R.string.tune_pronunciation_placeholder)) },
                supportingText = { Text(stringResource(R.string.tune_pronunciation_hint)) },
                minLines = 1,
                maxLines = 3,
                enabled = !isWorking,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (isWorking) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    Text(
                        text = progressLabel ?: stringResource(R.string.theater_tune_progress_synthesizing),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                OutlinedButton(
                    onClick = onCancelRevoice,
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.theater_tune_cancel))
                }
            }
        } else {
            Button(
                onClick = {
                    val trimmedInst = instruction.trim()
                    val trimmedPron = pronunciation.trim()
                    if (onRevoiceWithPronunciation != null) {
                        onRevoiceWithPronunciation(selectedRoleId, trimmedInst, trimmedPron)
                    } else {
                        onRevoice(selectedRoleId, trimmedInst)
                    }
                },
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(vertical = 12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(19.dp))
                Spacer(Modifier.size(6.dp))
                Text(text = stringResource(R.string.theater_tune_revoice_play), fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(2.dp))
    }

    if (showSpeakerWheel) {
        val skipLabel = stringResource(R.string.theater_tune_speaker_skip)
        val skipDesc = stringResource(R.string.theater_tune_speaker_skip_desc)
        val aiDesc = stringResource(R.string.theater_tune_speaker_ai)
        val sysDesc = stringResource(R.string.theater_tune_speaker_system)
        val options = buildList {
            if (allowSkipRole) {
                add(MoReadWheelOption(SKIP_ROLE_WHEEL_VALUE, skipLabel, skipDesc))
            }
            roles.forEachIndexed { index, role ->
                add(
                    MoReadWheelOption(
                        value = index,
                        label = role.name,
                        subtitle = if (role.engine == AudiobookEngine.AI.name) aiDesc else sysDesc
                    )
                )
            }
        }
        val selectedIndex = selectedRoleId?.let { id -> roles.indexOfFirst { it.id == id } }
            ?.takeIf { it >= 0 }
            ?: if (allowSkipRole) SKIP_ROLE_WHEEL_VALUE else 0
        MoReadWheelPickerSheet(
            title = stringResource(R.string.theater_tune_speaker_picker_title),
            options = options,
            selectedValue = selectedIndex,
            onDismiss = { showSpeakerWheel = false },
            onConfirm = { picked ->
                showSpeakerWheel = false
                selectedRoleId = if (allowSkipRole && picked == SKIP_ROLE_WHEEL_VALUE) null else roles.getOrNull(picked)?.id
            }
        )
    }
}
