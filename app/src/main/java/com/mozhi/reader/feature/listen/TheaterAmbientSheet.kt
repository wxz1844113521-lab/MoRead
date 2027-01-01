package com.mozhi.reader.feature.listen

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.mozhi.reader.core.speech.TheaterAmbientScene
import com.mozhi.reader.core.speech.TheaterSettings
import com.mozhi.reader.core.speech.VoiceDspCurves
import com.mozhi.reader.core.speech.VoiceEnhancementProfile
import com.mozhi.reader.ui.components.MoReadBottomSheet
import com.mozhi.reader.ui.components.MoReadRow
import com.mozhi.reader.ui.components.MoReadRowDivider
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.components.MoReadWheelOption
import com.mozhi.reader.ui.components.MoReadWheelPickerSheet

@Composable
fun ambientSceneLabel(scene: TheaterAmbientScene): String = when (scene) {
    TheaterAmbientScene.OFF -> stringResource(R.string.theater_ambient_scene_off)
    TheaterAmbientScene.LIGHT_RAIN -> stringResource(R.string.theater_ambient_scene_rain)
    TheaterAmbientScene.NIGHT_WIND -> stringResource(R.string.theater_ambient_scene_wind)
    TheaterAmbientScene.FIREPLACE -> stringResource(R.string.theater_ambient_scene_fireplace)
    TheaterAmbientScene.CAFE -> stringResource(R.string.theater_ambient_scene_cafe)
    TheaterAmbientScene.QUIET_STUDY -> stringResource(R.string.theater_ambient_scene_study)
    TheaterAmbientScene.SOFT_TONE -> stringResource(R.string.theater_ambient_scene_soft_tone)
    TheaterAmbientScene.LOCAL_CUSTOM -> stringResource(R.string.theater_ambient_scene_custom)
}

@Composable
private fun ambientSceneDesc(scene: TheaterAmbientScene): String = when (scene) {
    TheaterAmbientScene.OFF -> stringResource(R.string.theater_ambient_scene_off_desc)
    TheaterAmbientScene.LIGHT_RAIN -> stringResource(R.string.theater_ambient_scene_rain_desc)
    TheaterAmbientScene.NIGHT_WIND -> stringResource(R.string.theater_ambient_scene_wind_desc)
    TheaterAmbientScene.FIREPLACE -> stringResource(R.string.theater_ambient_scene_fireplace_desc)
    TheaterAmbientScene.CAFE -> stringResource(R.string.theater_ambient_scene_cafe_desc)
    TheaterAmbientScene.QUIET_STUDY -> stringResource(R.string.theater_ambient_scene_study_desc)
    TheaterAmbientScene.SOFT_TONE -> stringResource(R.string.theater_ambient_scene_soft_tone_desc)
    TheaterAmbientScene.LOCAL_CUSTOM -> stringResource(R.string.theater_ambient_scene_custom_desc)
}

/** Compact status value shown on the listen bottom panel's single ambient row. */
@Composable
fun theaterAmbientSummary(settings: TheaterSettings, activeScene: TheaterAmbientScene): String {
    val effective = if (activeScene != TheaterAmbientScene.OFF) activeScene else settings.ambientScene
    return if (effective == TheaterAmbientScene.OFF) {
        stringResource(R.string.theater_ambient_scene_off)
    } else {
        stringResource(
            R.string.theater_ambient_active_value,
            ambientSceneLabel(effective),
            settings.ambientVolumePercent
        )
    }
}

/**
 * Paper-ink bottom sheet for configuring the local looping ambient bed.
 * Uses single-line rows + vertical wheel pickers for both scene and volume.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TheaterAmbientSheet(
    settings: TheaterSettings,
    statusMessage: String?,
    onDismiss: () -> Unit,
    onSelectScene: (TheaterAmbientScene) -> Unit,
    onSelectVolumePercent: (Int) -> Unit,
    onToggleAutoSwitch: (Boolean) -> Unit,
    onImportLocalAudio: (android.net.Uri) -> Unit
) {
    var showSceneWheel by remember { mutableStateOf(false) }
    var showVolumeWheel by remember { mutableStateOf(false) }
    val audioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportLocalAudio(uri)
    }

    MoReadBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(top = 6.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.theater_ambient_sheet_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = stringResource(R.string.theater_ambient_sheet_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            MoReadSection {
                MoReadRow(
                    title = stringResource(R.string.theater_ambient_scene_label),
                    subtitle = ambientSceneDesc(settings.ambientScene),
                    trailing = {
                        Text(
                            text = ambientSceneLabel(settings.ambientScene),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    },
                    icon = Icons.Outlined.GraphicEq,
                    onClick = { showSceneWheel = true }
                )
                MoReadRow(
                    title = stringResource(R.string.theater_ambient_volume_label),
                    subtitle = stringResource(R.string.theater_ambient_volume_desc),
                    trailing = {
                        Text(
                            text = stringResource(
                                R.string.theater_ambient_volume_value,
                                settings.ambientVolumePercent
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    },
                    icon = Icons.Outlined.VolumeUp,
                    onClick = { showVolumeWheel = true }
                )
                MoReadRow(
                    title = stringResource(R.string.theater_ambient_import_local),
                    subtitle = settings.ambientCustomAudioName.ifBlank {
                        stringResource(R.string.theater_ambient_import_local_empty)
                    },
                    icon = Icons.Outlined.AudioFile,
                    onClick = { audioPicker.launch(arrayOf("audio/*")) }
                )
            }

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.theater_ambient_auto_switch_title),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(R.string.theater_ambient_auto_switch_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Switch(
                        checked = settings.ambientAutoSwitch,
                        onCheckedChange = onToggleAutoSwitch
                    )
                }
            }

            if (!statusMessage.isNullOrBlank()) {
                Text(
                    text = statusMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(Modifier.height(4.dp))
        }
    }

    if (showSceneWheel) {
        val entries = TheaterAmbientScene.entries
        val options = entries.mapIndexed { index, scene ->
            MoReadWheelOption(
                value = index,
                label = ambientSceneLabel(scene),
                subtitle = ambientSceneDesc(scene)
            )
        }
        MoReadWheelPickerSheet(
            title = stringResource(R.string.theater_ambient_scene_picker_title),
            options = options,
            selectedValue = entries.indexOf(settings.ambientScene).coerceAtLeast(0),
            onDismiss = { showSceneWheel = false },
            onConfirm = { idx ->
                showSceneWheel = false
                entries.getOrNull(idx)?.let(onSelectScene)
            }
        )
    }

    if (showVolumeWheel) {
        val volumeHint = stringResource(R.string.theater_ambient_volume_desc)
        val options = (5..100 step 5).map { pct ->
            MoReadWheelOption(
                value = pct,
                label = stringResource(R.string.theater_ambient_volume_value, pct),
                subtitle = volumeHint
            )
        }
        val snapped = ((settings.ambientVolumePercent + 2) / 5 * 5).coerceIn(5, 100)
        MoReadWheelPickerSheet(
            title = stringResource(R.string.theater_ambient_volume_picker_title),
            options = options,
            selectedValue = snapped,
            onDismiss = { showVolumeWheel = false },
            onConfirm = { pct ->
                showVolumeWheel = false
                onSelectVolumePercent(pct)
            }
        )
    }
}

@Composable
fun voiceEnhancementLabel(profile: VoiceEnhancementProfile): String = when (profile) {
    VoiceEnhancementProfile.ORIGINAL -> stringResource(R.string.dt_voice_profile_original)
    VoiceEnhancementProfile.WARM -> stringResource(R.string.dt_voice_profile_warm)
    VoiceEnhancementProfile.CRISP -> stringResource(R.string.dt_voice_profile_crisp)
    VoiceEnhancementProfile.NEAR_EAR -> stringResource(R.string.dt_voice_profile_near_ear)
}

@Composable
private fun voiceEnhancementDesc(profile: VoiceEnhancementProfile): String = when (profile) {
    VoiceEnhancementProfile.ORIGINAL -> stringResource(R.string.dt_voice_profile_original_desc)
    VoiceEnhancementProfile.WARM -> stringResource(R.string.dt_voice_profile_warm_desc)
    VoiceEnhancementProfile.CRISP -> stringResource(R.string.dt_voice_profile_crisp_desc)
    VoiceEnhancementProfile.NEAR_EAR -> stringResource(R.string.dt_voice_profile_near_ear_desc)
}

/** Compact single-line value displayed on the reader/listen voice tone entry row. */
@Composable
fun voiceEnhancementSummary(settings: TheaterSettings): String {
    val profileLabel = voiceEnhancementLabel(settings.voiceProfile)
    return if (settings.voiceLoudnessLeveling) {
        "$profileLabel · ${stringResource(R.string.dt_voice_leveling_suffix)}"
    } else {
        profileLabel
    }
}

/**
 * Minimal paper-ink bottom sheet for local voice tonal polish:
 * - 4 curated single-line profiles (no 10-band EQ or slider walls)
 * - Default-on loudness leveling switch
 * - Collapsible single-field emotion-tag blocklist input
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TheaterVoiceEnhancementSheet(
    settings: TheaterSettings,
    onDismiss: () -> Unit,
    onSelectProfile: (VoiceEnhancementProfile) -> Unit,
    onToggleLoudnessLeveling: (Boolean) -> Unit,
    onSaveTagBlocklist: (String) -> Unit
) {
    var blocklistExpanded by remember { mutableStateOf(false) }
    var blocklistDraft by remember(settings.ttsTagBlocklist) { mutableStateOf(settings.ttsTagBlocklist) }
    var savedNotice by remember { mutableStateOf(false) }
    val blockCount = remember(settings.ttsTagBlocklist) {
        VoiceDspCurves.parseTagBlocklist(settings.ttsTagBlocklist).size
    }

    MoReadBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(top = 6.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.dt_voice_sheet_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = stringResource(R.string.dt_voice_sheet_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            MoReadSection {
                VoiceEnhancementProfile.entries.forEachIndexed { index, profile ->
                    val selected = settings.voiceProfile == profile
                    MoReadRow(
                        title = voiceEnhancementLabel(profile),
                        subtitle = voiceEnhancementDesc(profile),
                        trailing = {
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Outlined.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        },
                        onClick = { onSelectProfile(profile) }
                    )
                    if (index < VoiceEnhancementProfile.entries.lastIndex) {
                        MoReadRowDivider(inset = 14.dp)
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.dt_voice_leveling_title),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(R.string.dt_voice_leveling_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Switch(
                        checked = settings.voiceLoudnessLeveling,
                        onCheckedChange = onToggleLoudnessLeveling
                    )
                }
            }

            MoReadSection {
                MoReadRow(
                    title = stringResource(R.string.dt_voice_blocklist_title),
                    icon = Icons.Outlined.Tune,
                    subtitle = if (blockCount > 0) {
                        stringResource(R.string.dt_voice_blocklist_count, blockCount)
                    } else {
                        stringResource(R.string.dt_voice_blocklist_empty)
                    },
                    trailing = {
                        Icon(
                            imageVector = if (blocklistExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    onClick = {
                        blocklistExpanded = !blocklistExpanded
                        savedNotice = false
                    }
                )
                AnimatedVisibility(visible = blocklistExpanded) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp)
                            .padding(bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = blocklistDraft,
                            onValueChange = {
                                blocklistDraft = it
                                savedNotice = false
                            },
                            singleLine = false,
                            maxLines = 3,
                            placeholder = { Text(stringResource(R.string.dt_voice_blocklist_placeholder)) },
                            supportingText = { Text(stringResource(R.string.dt_voice_blocklist_hint)) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (savedNotice) {
                                Text(
                                    text = stringResource(R.string.dt_voice_blocklist_saved),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            TextButton(
                                onClick = {
                                    onSaveTagBlocklist(blocklistDraft)
                                    savedNotice = true
                                }
                            ) {
                                Text(stringResource(R.string.dt_voice_blocklist_save))
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}
