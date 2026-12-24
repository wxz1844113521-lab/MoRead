package com.mozhi.reader.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.TtsVoiceEntity
import com.mozhi.reader.core.speech.VoiceArchetype
import com.mozhi.reader.ui.components.MoReadRow
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.components.MoReadWheelOption
import com.mozhi.reader.ui.components.MoReadWheelPickerSheet

/** Special filter keys encoded into the voice library single-line wheel selector. */
object VoicePoolFilterKeys {
    const val ALL = "ALL"
    const val PINNED = "PINNED"
    const val MALE_ALL = "MALE_ALL"
    const val FEMALE_ALL = "FEMALE_ALL"
}

@Composable
fun voiceArchetypeLabel(archetype: VoiceArchetype): String = when (archetype) {
    VoiceArchetype.MALE_CHILD -> stringResource(R.string.theater_voice_arch_male_child)
    VoiceArchetype.MALE_TEEN -> stringResource(R.string.theater_voice_arch_male_teen)
    VoiceArchetype.MALE_YOUTH -> stringResource(R.string.theater_voice_arch_male_youth)
    VoiceArchetype.MALE_MIDDLE -> stringResource(R.string.theater_voice_arch_male_middle)
    VoiceArchetype.MALE_ELDER -> stringResource(R.string.theater_voice_arch_male_elder)
    VoiceArchetype.FEMALE_CHILD -> stringResource(R.string.theater_voice_arch_female_child)
    VoiceArchetype.FEMALE_TEEN -> stringResource(R.string.theater_voice_arch_female_teen)
    VoiceArchetype.FEMALE_YOUTH -> stringResource(R.string.theater_voice_arch_female_youth)
    VoiceArchetype.FEMALE_MIDDLE -> stringResource(R.string.theater_voice_arch_female_middle)
    VoiceArchetype.FEMALE_ELDER -> stringResource(R.string.theater_voice_arch_female_elder)
    VoiceArchetype.NEUTRAL_NARRATOR -> stringResource(R.string.theater_voice_arch_neutral_narrator)
}

@Composable
private fun voiceArchetypeDesc(archetype: VoiceArchetype): String = when (archetype) {
    VoiceArchetype.MALE_CHILD -> stringResource(R.string.theater_voice_arch_male_child_desc)
    VoiceArchetype.MALE_TEEN -> stringResource(R.string.theater_voice_arch_male_teen_desc)
    VoiceArchetype.MALE_YOUTH -> stringResource(R.string.theater_voice_arch_male_youth_desc)
    VoiceArchetype.MALE_MIDDLE -> stringResource(R.string.theater_voice_arch_male_middle_desc)
    VoiceArchetype.MALE_ELDER -> stringResource(R.string.theater_voice_arch_male_elder_desc)
    VoiceArchetype.FEMALE_CHILD -> stringResource(R.string.theater_voice_arch_female_child_desc)
    VoiceArchetype.FEMALE_TEEN -> stringResource(R.string.theater_voice_arch_female_teen_desc)
    VoiceArchetype.FEMALE_YOUTH -> stringResource(R.string.theater_voice_arch_female_youth_desc)
    VoiceArchetype.FEMALE_MIDDLE -> stringResource(R.string.theater_voice_arch_female_middle_desc)
    VoiceArchetype.FEMALE_ELDER -> stringResource(R.string.theater_voice_arch_female_elder_desc)
    VoiceArchetype.NEUTRAL_NARRATOR -> stringResource(R.string.theater_voice_arch_neutral_narrator_desc)
}

/**
 * Replaces the horizontal scrolling chip wall with a single-line category entry + vertical wheel picker
 * covering All / Pinned / All Male / All Female and all 11 canonical voice archetypes.
 */
@Composable
fun VoicePoolFilterRow(
    pinnedOnly: Boolean,
    genderFilter: String?,
    selectedTag: String?,
    onApplyFilter: (pinnedOnly: Boolean, genderFilter: String?, selectedTag: String?) -> Unit
) {
    var showWheel by remember { mutableStateOf(false) }

    val selectedArchetype = selectedTag?.let(VoiceArchetype::fromTagKey)
    val currentLabel = when {
        selectedArchetype != null -> voiceArchetypeLabel(selectedArchetype)
        pinnedOnly -> stringResource(R.string.theater_voice_filter_pinned)
        genderFilter == "MALE" -> stringResource(R.string.theater_voice_filter_male_all)
        genderFilter == "FEMALE" -> stringResource(R.string.theater_voice_filter_female_all)
        !selectedTag.isNullOrBlank() -> selectedTag
        else -> stringResource(R.string.theater_voice_filter_all)
    }

    MoReadSection {
        MoReadRow(
            title = stringResource(R.string.theater_voice_filter_label),
            trailing = {
                Text(
                    text = currentLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            },
            icon = Icons.Outlined.Tune,
            onClick = { showWheel = true }
        )
    }

    if (showWheel) {
        val entries = buildList {
            add(Triple(VoicePoolFilterKeys.ALL, stringResource(R.string.theater_voice_filter_all), stringResource(R.string.theater_voice_filter_all_desc)))
            add(Triple(VoicePoolFilterKeys.PINNED, stringResource(R.string.theater_voice_filter_pinned), stringResource(R.string.theater_voice_filter_pinned_desc)))
            add(Triple(VoicePoolFilterKeys.MALE_ALL, stringResource(R.string.theater_voice_filter_male_all), stringResource(R.string.theater_voice_filter_male_all_desc)))
            add(Triple(VoicePoolFilterKeys.FEMALE_ALL, stringResource(R.string.theater_voice_filter_female_all), stringResource(R.string.theater_voice_filter_female_all_desc)))
            VoiceArchetype.entries.forEach { arch ->
                add(Triple(arch.tagKey, voiceArchetypeLabel(arch), voiceArchetypeDesc(arch)))
            }
        }
        val currentKey = when {
            selectedArchetype != null -> selectedArchetype.tagKey
            pinnedOnly -> VoicePoolFilterKeys.PINNED
            genderFilter == "MALE" -> VoicePoolFilterKeys.MALE_ALL
            genderFilter == "FEMALE" -> VoicePoolFilterKeys.FEMALE_ALL
            else -> VoicePoolFilterKeys.ALL
        }
        val currentIndex = entries.indexOfFirst { it.first == currentKey }.coerceAtLeast(0)
        val options = entries.mapIndexed { idx, (_, label, desc) ->
            MoReadWheelOption(value = idx, label = label, subtitle = desc)
        }
        MoReadWheelPickerSheet(
            title = stringResource(R.string.theater_voice_filter_picker_title),
            options = options,
            selectedValue = currentIndex,
            onDismiss = { showWheel = false },
            onConfirm = { idx ->
                showWheel = false
                val picked = entries.getOrNull(idx)?.first ?: VoicePoolFilterKeys.ALL
                when (picked) {
                    VoicePoolFilterKeys.ALL -> onApplyFilter(false, null, null)
                    VoicePoolFilterKeys.PINNED -> onApplyFilter(true, null, null)
                    VoicePoolFilterKeys.MALE_ALL -> onApplyFilter(false, "MALE", null)
                    VoicePoolFilterKeys.FEMALE_ALL -> onApplyFilter(false, "FEMALE", null)
                    else -> onApplyFilter(false, null, picked)
                }
            }
        )
    }
}

/** Voice editor dialog supporting the 11 canonical pool tags via a single-line wheel picker. */
@Composable
fun VoiceEditorDialogWithPool(
    initial: TtsVoiceEntity,
    onDismiss: () -> Unit,
    onSave: (TtsVoiceEntity) -> Unit
) {
    var voice by remember(initial) { mutableStateOf(initial) }
    var showArchetypeWheel by remember { mutableStateOf(false) }
    val currentArchetype = VoiceArchetype.explicitOf(voice)
    val archetypeLabel = currentArchetype?.let { voiceArchetypeLabel(it) }
        ?: stringResource(R.string.theater_voice_archetype_unset)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (initial.id == 0L) stringResource(R.string.theater_voice_editor_add_title)
                else stringResource(R.string.theater_voice_editor_edit_title),
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    voice.displayName,
                    { voice = voice.copy(displayName = it) },
                    label = { Text(stringResource(R.string.theater_voice_editor_display_name)) },
                    supportingText = { Text(stringResource(R.string.theater_voice_editor_display_name_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    voice.voiceId,
                    { voice = voice.copy(voiceId = it) },
                    label = { Text(stringResource(R.string.theater_voice_editor_voice_id)) },
                    supportingText = { Text(stringResource(R.string.theater_voice_editor_voice_id_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                MoReadSection {
                    MoReadRow(
                        title = stringResource(R.string.theater_voice_archetype_label),
                        trailing = {
                            Text(
                                text = archetypeLabel,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        },
                        onClick = { showArchetypeWheel = true }
                    )
                }
                OutlinedTextField(
                    voice.tags,
                    { voice = voice.copy(tags = it) },
                    label = { Text(stringResource(R.string.theater_voice_editor_tags)) },
                    supportingText = { Text(stringResource(R.string.theater_voice_editor_tags_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    stringResource(R.string.theater_voice_editor_gender),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    listOf(
                        "UNSPECIFIED" to stringResource(R.string.theater_voice_editor_gender_any),
                        "MALE" to stringResource(R.string.theater_voice_editor_gender_male),
                        "FEMALE" to stringResource(R.string.theater_voice_editor_gender_female)
                    )
                        .forEachIndexed { index, (value, label) ->
                            SegmentedButton(
                                selected = voice.gender == value,
                                onClick = { voice = voice.copy(gender = value) },
                                shape = SegmentedButtonDefaults.itemShape(index = index, count = 3)
                            ) {
                                Text(label, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                }
                OutlinedTextField(
                    voice.providerHint,
                    { voice = voice.copy(providerHint = it) },
                    label = { Text(stringResource(R.string.theater_voice_editor_provider_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    voice.extraJson,
                    { voice = voice.copy(extraJson = it) },
                    label = { Text(stringResource(R.string.theater_voice_editor_extra_json)) },
                    supportingText = { Text(stringResource(R.string.theater_voice_editor_extra_json_hint)) },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(voice) },
                enabled = voice.voiceId.isNotBlank() && voice.displayName.isNotBlank()
            ) { Text(stringResource(R.string.theater_common_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.theater_common_cancel)) } }
    )

    if (showArchetypeWheel) {
        val all = VoiceArchetype.entries
        val options = buildList {
            add(
                MoReadWheelOption(
                    value = -1,
                    label = stringResource(R.string.theater_voice_archetype_unset),
                    subtitle = stringResource(R.string.theater_voice_archetype_unset_desc)
                )
            )
            all.forEachIndexed { idx, arch ->
                add(MoReadWheelOption(idx, voiceArchetypeLabel(arch), voiceArchetypeDesc(arch)))
            }
        }
        val selected = currentArchetype?.let { all.indexOf(it) } ?: -1
        MoReadWheelPickerSheet(
            title = stringResource(R.string.theater_voice_archetype_picker_title),
            options = options,
            selectedValue = selected,
            onDismiss = { showArchetypeWheel = false },
            onConfirm = { picked ->
                showArchetypeWheel = false
                val archetype = all.getOrNull(picked)
                val updatedTags = VoiceArchetype.applyToTags(voice.tags, archetype)
                val updatedGender = when (archetype?.gender) {
                    "MALE" -> "MALE"
                    "FEMALE" -> "FEMALE"
                    else -> voice.gender
                }
                voice = voice.copy(tags = updatedTags, gender = updatedGender)
            }
        )
    }
}
