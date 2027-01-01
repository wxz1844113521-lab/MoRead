package com.mozhi.reader.feature.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mozhi.reader.R
import com.mozhi.reader.core.speech.NarrationStyle
import com.mozhi.reader.feature.listen.TheaterAmbientSheet
import com.mozhi.reader.feature.listen.TheaterControlViewModel
import com.mozhi.reader.feature.listen.TheaterVoiceEnhancementSheet
import com.mozhi.reader.feature.listen.theaterAmbientSummary
import com.mozhi.reader.feature.listen.voiceEnhancementSummary
import com.mozhi.reader.ui.components.MoReadWheelSettingRow

/**
 * Compact paper-ink single-line entries in Reader settings (listening area):
 * - Delivery style toggle (Natural / Theater)
 * - Unified local ambient bed entry (defaults OFF, ducks while reading/speaking)
 */
@Composable
internal fun ReaderTheaterPreferenceRows(
    palette: ReaderPalette,
    theaterViewModel: TheaterControlViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val settings by theaterViewModel.settings.collectAsStateWithLifecycle()
    val activeScene by theaterViewModel.activeAmbientScene.collectAsStateWithLifecycle()
    val statusMessage by theaterViewModel.ambientStatus.collectAsStateWithLifecycle()
    var showAmbient by remember { mutableStateOf(false) }
    var showVoiceTone by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        HorizontalDivider(color = palette.onBackground.copy(alpha = 0.08f))
        Text(
            text = stringResource(R.string.reader_listening_theater_section),
            style = MaterialTheme.typography.labelMedium,
            color = palette.muted,
            modifier = Modifier.padding(top = 4.dp)
        )
        MoReadWheelSettingRow(
            title = stringResource(R.string.theater_narration_style_label),
            valueText = stringResource(
                if (settings.narrationStyle == NarrationStyle.THEATER) R.string.theater_narration_style_theater
                else R.string.theater_narration_style_natural
            ),
            onClick = {
                theaterViewModel.setNarrationStyle(
                    if (settings.narrationStyle == NarrationStyle.NATURAL) NarrationStyle.THEATER
                    else NarrationStyle.NATURAL
                )
            }
        )
        MoReadWheelSettingRow(
            title = stringResource(R.string.dt_voice_row_label),
            valueText = voiceEnhancementSummary(settings),
            onClick = { showVoiceTone = true }
        )
        MoReadWheelSettingRow(
            title = stringResource(R.string.theater_ambient_row_label),
            valueText = theaterAmbientSummary(settings, activeScene),
            onClick = { showAmbient = true }
        )
    }

    if (showVoiceTone) {
        TheaterVoiceEnhancementSheet(
            settings = settings,
            onDismiss = { showVoiceTone = false },
            onSelectProfile = theaterViewModel::setVoiceProfile,
            onToggleLoudnessLeveling = theaterViewModel::setVoiceLoudnessLeveling,
            onSaveTagBlocklist = theaterViewModel::setTtsTagBlocklist
        )
    }

    if (showAmbient) {
        TheaterAmbientSheet(
            settings = settings,
            statusMessage = statusMessage,
            onDismiss = { showAmbient = false },
            onSelectScene = theaterViewModel::setAmbientScene,
            onSelectVolumePercent = theaterViewModel::setAmbientVolumePercent,
            onToggleAutoSwitch = theaterViewModel::setAmbientAutoSwitch,
            onImportLocalAudio = { uri ->
                theaterViewModel.importLocalAmbient(
                    uri = uri,
                    successFormat = { name -> context.getString(R.string.theater_ambient_import_local_done, name) },
                    failureFormat = { err -> context.getString(R.string.theater_ambient_import_local_failed, err) }
                )
            }
        )
    }
}

/** Headless ambient lifecycle binding for Reader (default OFF; ducks on speech, mutes on pause/exit). */
@Composable
internal fun ReaderAmbientBinding(
    speaking: Boolean,
    theaterViewModel: TheaterControlViewModel = hiltViewModel()
) {
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    val resumed = lifecycleState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
    LaunchedEffect(resumed, speaking) {
        theaterViewModel.updateReaderAmbient(active = resumed, speaking = speaking, paused = !resumed)
    }
    DisposableEffect(theaterViewModel) {
        onDispose { theaterViewModel.updateReaderAmbient(active = false, speaking = false, paused = true) }
    }
}
