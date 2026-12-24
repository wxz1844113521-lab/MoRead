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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.AudiobookRoleEntity
import com.mozhi.reader.core.library.AudiobookEngine
import com.mozhi.reader.ui.components.MoReadBottomSheet
import com.mozhi.reader.ui.components.MoReadRow
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.components.MoReadWheelOption
import com.mozhi.reader.ui.components.MoReadWheelPickerSheet

private const val SKIP_ROLE_WHEEL_VALUE = -1

/**
 * Three-part lightweight bottom sheet for tuning & re-voicing a single dialogue line in place:
 * 1) Top: original sentence (immutable, never rewritten) + single-line speaker wheel picker.
 * 2) Middle: free-form performance direction input + 4 quick-tune buttons (Soft / Excited / Slow pause / Calm).
 * 3) Bottom: primary "Re-voice & preview" button with live progress and one-tap clean cancel.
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
    onCancelRevoice: () -> Unit
) {
    var selectedRoleId by remember(originalText, initialRoleId) { mutableStateOf(initialRoleId) }
    var instruction by remember(originalText, initialInstruction) { mutableStateOf(initialInstruction) }
    var showSpeakerWheel by remember { mutableStateOf(false) }

    val selectedRole = roles.firstOrNull { it.id == selectedRoleId }
    val speakerLabel = selectedRole?.name ?: stringResource(R.string.theater_tune_speaker_skip)
    val speakerSub = selectedRole?.let {
        stringResource(
            if (it.engine == AudiobookEngine.AI.name) R.string.theater_tune_speaker_ai
            else R.string.theater_tune_speaker_system
        )
    } ?: stringResource(R.string.theater_tune_speaker_skip_desc)

    val softLabel = stringResource(R.string.theater_tune_quick_soft)
    val softPrompt = stringResource(R.string.theater_tune_quick_soft_prompt)
    val excitedLabel = stringResource(R.string.theater_tune_quick_excited)
    val excitedPrompt = stringResource(R.string.theater_tune_quick_excited_prompt)
    val slowLabel = stringResource(R.string.theater_tune_quick_slow)
    val slowPrompt = stringResource(R.string.theater_tune_quick_slow_prompt)
    val calmLabel = stringResource(R.string.theater_tune_quick_calm)
    val calmPrompt = stringResource(R.string.theater_tune_quick_calm_prompt)

    MoReadBottomSheet(
        onDismissRequest = {
            if (isWorking) onCancelRevoice()
            onDismiss()
        },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 6.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = stringResource(R.string.theater_tune_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )

            // Part 1: Original line (never rewritten) + single-line speaker wheel entry
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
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
                        maxLines = 5,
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
                    onClick = { if (!isWorking) showSpeakerWheel = true }
                )
            }

            // Part 2: Free-form performance prompt input + 4 quick-tune buttons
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
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        softLabel to softPrompt,
                        excitedLabel to excitedPrompt,
                        slowLabel to slowPrompt,
                        calmLabel to calmPrompt
                    ).forEach { (label, prompt) ->
                        val active = instruction.trim() == prompt
                        Surface(
                            onClick = { if (!isWorking) instruction = prompt },
                            shape = RoundedCornerShape(12.dp),
                            color = if (active) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = if (active) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onSurface,
                            border = BorderStroke(
                                1.dp,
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
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 9.dp, horizontal = 4.dp)
                            )
                        }
                    }
                }
            }

            // Part 3: Primary re-voice button with live progress and one-tap clean cancel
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
                        androidx.compose.material3.Icon(
                            Icons.Outlined.Close,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.size(6.dp))
                        Text(stringResource(R.string.theater_tune_cancel))
                    }
                }
            } else {
                Button(
                    onClick = { onRevoice(selectedRoleId, instruction.trim()) },
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(vertical = 13.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    androidx.compose.material3.Icon(
                        Icons.Outlined.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(19.dp)
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(
                        text = stringResource(R.string.theater_tune_revoice_play),
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
        }
    }

    if (showSpeakerWheel) {
        val skipLabel = stringResource(R.string.theater_tune_speaker_skip)
        val skipDesc = stringResource(R.string.theater_tune_speaker_skip_desc)
        val aiDesc = stringResource(R.string.theater_tune_speaker_ai)
        val sysDesc = stringResource(R.string.theater_tune_speaker_system)
        val options = buildList {
            add(MoReadWheelOption(SKIP_ROLE_WHEEL_VALUE, skipLabel, skipDesc))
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
            ?.takeIf { it >= 0 } ?: SKIP_ROLE_WHEEL_VALUE
        MoReadWheelPickerSheet(
            title = stringResource(R.string.theater_tune_speaker_picker_title),
            options = options,
            selectedValue = selectedIndex,
            onDismiss = { showSpeakerWheel = false },
            onConfirm = { picked ->
                showSpeakerWheel = false
                selectedRoleId = if (picked == SKIP_ROLE_WHEEL_VALUE) null else roles.getOrNull(picked)?.id
            }
        )
    }
}
