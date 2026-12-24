package com.mozhi.reader.feature.listen

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import com.mozhi.reader.core.speech.TheaterAmbientScene
import com.mozhi.reader.core.speech.TheaterSettings
import com.mozhi.reader.ui.components.MoReadBottomSheet
import com.mozhi.reader.ui.components.MoReadRow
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
