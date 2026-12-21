package com.mozhi.reader.feature.reader

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.datastore.AutoReadSettings
import com.mozhi.reader.core.datastore.PageMode
import com.mozhi.reader.ui.components.MoReadBottomSheet
import com.mozhi.reader.ui.components.MoReadSegmented
import com.mozhi.reader.ui.components.MoReadWheelOption
import com.mozhi.reader.ui.components.MoReadWheelPickerSheet
import com.mozhi.reader.ui.components.MoReadWheelSettingRow
import com.mozhi.reader.ui.components.factorWheelOptions
import com.mozhi.reader.ui.components.floatToHundredths
import com.mozhi.reader.ui.components.formatDecimalFactor
import com.mozhi.reader.ui.components.nearestWheelValue

/** Observe rather than consume: the same touch still selects text or opens the intended menu. */
internal fun Modifier.pauseAutoReadOnTouch(session: AutoReadSession): Modifier = pointerInput(session) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.any { it.changedToDownIgnoreConsumed() }) session.pause(AutoReadPauseReason.TOUCH)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderAutoReadSheet(
    initial: AutoReadSettings,
    speechActive: Boolean,
    companionPaneVisible: Boolean,
    palette: ReaderPalette,
    onDismiss: () -> Unit,
    onStart: (AutoReadSettings) -> Unit,
    onStop: () -> Unit
) {
    MoReadBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = palette.glassStrong,
        contentColor = palette.onBackground,
        scrimColor = palette.scrim
    ) {
        AutoReadSettingsSheet(initial, speechActive, onStart, onStop, companionPaneVisible)
    }
}

@Composable
internal fun AutoReadSettingsSheet(
    initial: AutoReadSettings,
    speechActive: Boolean,
    onStart: (AutoReadSettings) -> Unit,
    onStop: () -> Unit,
    companionPaneVisible: Boolean = false
) {
    var draft by remember { mutableStateOf(initial.normalized()) }
    var showSpeedWheel by remember { mutableStateOf(false) }
    var showIntervalWheel by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scrollLabel = stringResource(R.string.pb_autoread_mode_scroll)
    val paginatedLabel = stringResource(R.string.pb_autoread_mode_paginated)
    val scrollSpeedValues = listOf(40, 60, 80, 100, 120, 150, 180, 200, 250, 300, 350, 400)
    val intervalValues = listOf(3, 5, 8, 10, 12, 15, 20, 25, 30, 40, 45, 60, 90, 120)

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(stringResource(R.string.pb_autoread_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.pb_autoread_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        MoReadSegmented(
            options = listOf(PageMode.SCROLL, PageMode.PAGINATED),
            selected = draft.mode,
            onSelect = { draft = draft.copy(mode = it) },
            label = { mode -> if (mode == PageMode.SCROLL) scrollLabel else paginatedLabel }
        )
        if (draft.mode == PageMode.SCROLL) {
            val speedFactor = draft.scrollDpPerSecond / 24f
            MoReadWheelSettingRow(
                title = stringResource(R.string.pb_autoread_scroll_speed),
                valueText = stringResource(
                    R.string.pb_autoread_scroll_speed_value,
                    formatDecimalFactor(floatToHundredths(speedFactor))
                ),
                onClick = { showSpeedWheel = true },
                modifier = Modifier.testTag("autoread-speed-row")
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.pb_autoread_guide_line),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium
                )
                Switch(checked = draft.showGuide, onCheckedChange = { draft = draft.copy(showGuide = it) })
            }
        } else {
            MoReadWheelSettingRow(
                title = stringResource(R.string.pb_autoread_page_interval),
                valueText = stringResource(R.string.pb_autoread_page_interval_value, draft.pageIntervalSeconds),
                onClick = { showIntervalWheel = true },
                modifier = Modifier.testTag("autoread-interval-row")
            )
        }
        if (speechActive) {
            Text(stringResource(R.string.pb_autoread_pause_tts_first), color = MaterialTheme.colorScheme.error)
        }
        if (companionPaneVisible) {
            Text(stringResource(R.string.pb_autoread_close_companion_first), color = MaterialTheme.colorScheme.error)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onStop) {
                Text(stringResource(R.string.pb_autoread_close))
            }
            Button(
                enabled = !speechActive && !companionPaneVisible,
                onClick = { onStart(draft.normalized()) }
            ) {
                Text(stringResource(R.string.pb_autoread_start))
            }
        }
    }

    if (showSpeedWheel) {
        val speedDesc = stringResource(R.string.pb_autoread_scroll_speed_desc)
        val opts = remember(context, speedDesc) {
            factorWheelOptions(
                valuesHundredths = scrollSpeedValues,
                formatLabel = { context.getString(R.string.pb_autoread_scroll_speed_value, it) },
                subtitle = speedDesc
            )
        }
        MoReadWheelPickerSheet(
            title = stringResource(R.string.pb_autoread_scroll_speed),
            options = opts,
            selectedValue = nearestWheelValue(opts, floatToHundredths(draft.scrollDpPerSecond / 24f)),
            onDismiss = { showSpeedWheel = false },
            onConfirm = { scaled ->
                showSpeedWheel = false
                draft = draft.copy(scrollDpPerSecond = (scaled / 100f) * 24f)
            }
        )
    }

    if (showIntervalWheel) {
        val opts = intervalValues.map { sec ->
            MoReadWheelOption(
                value = sec,
                label = stringResource(R.string.pb_autoread_page_interval_value, sec),
                subtitle = stringResource(R.string.pb_autoread_page_interval_desc, sec)
            )
        }
        MoReadWheelPickerSheet(
            title = stringResource(R.string.pb_autoread_page_interval),
            options = opts,
            selectedValue = nearestWheelValue(opts, draft.pageIntervalSeconds),
            onDismiss = { showIntervalWheel = false },
            onConfirm = { sec ->
                showIntervalWheel = false
                draft = draft.copy(pageIntervalSeconds = sec)
            }
        )
    }
}

@Composable
internal fun AutoReadControls(
    session: AutoReadSession,
    palette: ReaderPalette,
    onConfigure: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(modifier, shape = RoundedCornerShape(24.dp), color = palette.glassStrong, contentColor = palette.onBackground) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                when (session.phase) {
                    AutoReadPhase.RUNNING -> stringResource(R.string.pb_autoread_running)
                    AutoReadPhase.PREPARING -> stringResource(R.string.pb_autoread_preparing)
                    else -> session.reason?.label ?: stringResource(R.string.pb_autoread_paused)
                },
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.weight(1f, fill = false).padding(start = 8.dp)
            )
            TextButton(onClick = onConfigure) {
                Text(
                    stringResource(
                        if (session.engaged) R.string.pb_autoread_action_pause_settings
                        else R.string.pb_autoread_action_resume_settings
                    ),
                    color = palette.accent
                )
            }
            TextButton(onClick = session::stop) {
                Text(stringResource(R.string.pb_autoread_exit), color = palette.muted)
            }
        }
    }
}

@Composable
internal fun AutoReadGuide(palette: ReaderPalette) {
    Canvas(Modifier.fillMaxSize()) {
        val y = size.height * 0.36f
        drawLine(palette.accent.copy(alpha = 0.5f), Offset(20.dp.toPx(), y), Offset(size.width - 20.dp.toPx(), y), 1.dp.toPx())
    }
}
