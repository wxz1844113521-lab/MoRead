package com.mozhi.reader.feature.reader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.mozhi.reader.R
import com.mozhi.reader.ui.components.MoReadWheelPickerSheet
import com.mozhi.reader.ui.components.MoReadWheelSettingRow
import com.mozhi.reader.ui.components.chapterCountWheelOptions
import com.mozhi.reader.ui.components.steppedIntWheelOptions

@Composable
internal fun NovelStageChoiceRow(
    title: String,
    summary: String,
    value: Int,
    palette: ReaderPalette,
    from: Int = 0,
    to: Int = 3,
    isChapterCount: Boolean = false,
    onChange: (Int) -> Unit
) {
    var pickerOpen by remember { mutableStateOf(false) }
    val clamped = value.coerceIn(from, to)
    val valueText = if (isChapterCount && clamped == 0) {
        stringResource(R.string.pb_wheel_chapters_zero)
    } else {
        stringResource(R.string.pb_wheel_chapters_value, clamped)
    }
    MoReadWheelSettingRow(
        title = title,
        subtitle = summary,
        valueText = valueText,
        onClick = { pickerOpen = true },
        containerColor = palette.glass,
        borderColor = palette.glassBorder,
        inkColor = palette.onBackground,
        mutedColor = palette.muted
    )
    if (pickerOpen) {
        val options = if (isChapterCount) {
            chapterCountWheelOptions(from..to)
        } else {
            steppedIntWheelOptions(
                start = from,
                endInclusive = to,
                step = 1,
                label = { "$it" }
            )
        }
        MoReadWheelPickerSheet(
            title = title,
            options = options,
            selectedValue = clamped,
            onDismiss = { pickerOpen = false },
            onConfirm = { picked ->
                pickerOpen = false
                onChange(picked)
            },
            containerColor = palette.glassStrong,
            contentColor = palette.onBackground,
            mutedColor = palette.muted,
            accentColor = palette.accent
        )
    }
}
