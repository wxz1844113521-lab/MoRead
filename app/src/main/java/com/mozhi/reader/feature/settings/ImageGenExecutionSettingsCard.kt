package com.mozhi.reader.feature.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.mozhi.reader.R
import com.mozhi.reader.ui.components.ConcurrencyWheelPickerSheet
import com.mozhi.reader.ui.components.MoReadRow
import com.mozhi.reader.ui.components.MoReadRowDivider
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.components.PlanningConcurrencyWheelPickerSheet
import com.mozhi.reader.ui.components.ShotLimitWheelPickerSheet
import com.mozhi.reader.ui.theme.SemanticSlot

@Composable
internal fun ImageGenExecutionSettingsCard(
    imageConcurrency: Int,
    maxShotsPerChapter: Int,
    onImageConcurrencyChange: (Int) -> Unit,
    onMaxShotsPerChapterChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    planningConcurrency: Int = 1,
    onPlanningConcurrencyChange: (Int) -> Unit = {}
) {
    var showConcurrencyPicker by remember { mutableStateOf(false) }
    var showPlanningConcurrencyPicker by remember { mutableStateOf(false) }
    var showShotLimitPicker by remember { mutableStateOf(false) }

    val concurrencySubtitle = if (imageConcurrency <= 1) {
        stringResource(R.string.v139_exec_concurrency_row_sub_direct, imageConcurrency.coerceAtLeast(1))
    } else {
        stringResource(R.string.v139_exec_concurrency_row_sub_relay, imageConcurrency)
    }
    val planningSubtitle = if (planningConcurrency <= 1) {
        stringResource(R.string.v1399_exec_planning_row_sub_pipeline)
    } else {
        stringResource(R.string.v1399_exec_planning_row_sub_parallel)
    }
    val shotLimitSubtitle = when (maxShotsPerChapter) {
        0 -> stringResource(R.string.v139_exec_shots_row_sub_auto)
        -1 -> stringResource(R.string.v139_exec_shots_row_sub_unlimited)
        else -> stringResource(R.string.v139_exec_shots_row_sub_count, maxShotsPerChapter)
    }

    MoReadSection(
        title = stringResource(R.string.v139_exec_card_title),
        icon = Icons.Outlined.Speed,
        tone = SemanticSlot.AI,
        modifier = modifier.testTag("image-gen-execution-card")
    ) {
        MoReadRow(
            title = stringResource(R.string.v139_exec_concurrency_title),
            subtitle = concurrencySubtitle,
            icon = Icons.Outlined.Speed,
            onClick = { showConcurrencyPicker = true },
            modifier = Modifier.testTag("image-gen-concurrency-row")
        )
        MoReadRowDivider()
        MoReadRow(
            title = stringResource(R.string.v1399_exec_planning_title),
            subtitle = planningSubtitle,
            icon = Icons.Outlined.AutoAwesome,
            onClick = { showPlanningConcurrencyPicker = true },
            modifier = Modifier.testTag("image-gen-planning-concurrency-row")
        )
        MoReadRowDivider()
        MoReadRow(
            title = stringResource(R.string.v139_exec_shots_title),
            subtitle = shotLimitSubtitle,
            icon = Icons.Outlined.PhotoLibrary,
            onClick = { showShotLimitPicker = true },
            modifier = Modifier.testTag("image-gen-shot-limit-row")
        )
    }

    if (showConcurrencyPicker) {
        ConcurrencyWheelPickerSheet(
            current = imageConcurrency,
            onDismiss = { showConcurrencyPicker = false },
            onConfirm = { picked ->
                showConcurrencyPicker = false
                onImageConcurrencyChange(picked)
            }
        )
    }

    if (showPlanningConcurrencyPicker) {
        PlanningConcurrencyWheelPickerSheet(
            current = planningConcurrency,
            onDismiss = { showPlanningConcurrencyPicker = false },
            onConfirm = { picked ->
                showPlanningConcurrencyPicker = false
                onPlanningConcurrencyChange(picked)
            }
        )
    }

    if (showShotLimitPicker) {
        ShotLimitWheelPickerSheet(
            current = maxShotsPerChapter,
            onDismiss = { showShotLimitPicker = false },
            onConfirm = { picked ->
                showShotLimitPicker = false
                onMaxShotsPerChapterChange(picked)
            }
        )
    }
}

@Composable
internal fun shotLimitLabel(value: Int): String = when (value) {
    0 -> stringResource(R.string.v139_exec_shot_auto_short)
    -1 -> stringResource(R.string.v139_exec_shot_unlimited)
    else -> stringResource(R.string.v139_exec_shot_count, value)
}
