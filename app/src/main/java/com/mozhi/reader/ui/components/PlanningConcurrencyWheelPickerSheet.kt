package com.mozhi.reader.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.mozhi.reader.R

/** Builds planning-concurrency wheel options: 1 (pipeline overlap) or 2 (dual-chapter planning). */
@Composable
fun planningConcurrencyWheelOptions(): List<MoReadWheelOption> = listOf(
    MoReadWheelOption(
        value = 1,
        label = stringResource(R.string.v1399_exec_planning_opt_1_label),
        subtitle = stringResource(R.string.v1399_exec_planning_opt_1_desc)
    ),
    MoReadWheelOption(
        value = 2,
        label = stringResource(R.string.v1399_exec_planning_opt_2_label),
        subtitle = stringResource(R.string.v1399_exec_planning_opt_2_desc)
    )
)

@Composable
fun PlanningConcurrencyWheelPickerSheet(
    current: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    MoReadWheelPickerSheet(
        title = stringResource(R.string.v1399_exec_planning_title),
        options = planningConcurrencyWheelOptions(),
        selectedValue = current.coerceIn(1, 2),
        hint = stringResource(R.string.v1399_exec_planning_picker_hint),
        onDismiss = onDismiss,
        onConfirm = onConfirm
    )
}
