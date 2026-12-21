package com.mozhi.reader.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.TimerOff
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.speech.SleepTimerPlan
import com.mozhi.reader.core.speech.SleepTimerPlanner
import com.mozhi.reader.core.speech.SleepTimerState

private enum class TimerMode { TIME, CHAPTER }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SleepTimerSheet(
    current: SleepTimerState?,
    onDismiss: () -> Unit,
    onSelect: (SleepTimerPlan?) -> Unit
) {
    var mode by remember(current?.plan) {
        mutableStateOf(
            if (current?.plan is SleepTimerPlan.Chapters || current?.plan == SleepTimerPlan.EndOfChapter) {
                TimerMode.CHAPTER
            } else {
                TimerMode.TIME
            }
        )
    }
    var selectedMinutes by remember(current?.plan) {
        val raw = (current?.plan as? SleepTimerPlan.Minutes)?.minutes ?: 30
        mutableIntStateOf(raw.coerceIn(5, 180))
    }
    var selectedChapterValue by remember(current?.plan) {
        val raw = when (val plan = current?.plan) {
            SleepTimerPlan.EndOfChapter -> 0
            is SleepTimerPlan.Chapters -> plan.chapters.coerceIn(1, 20)
            else -> 0
        }
        mutableIntStateOf(raw)
    }
    var showWheel by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val timeOptions = remember(context) {
        steppedIntWheelOptions(
            start = 5,
            endInclusive = 180,
            step = 5,
            label = { context.getString(R.string.pb_sleep_minute_option, it) }
        )
    }
    val endChapterLabel = stringResource(R.string.pb_sleep_end_of_chapter)
    val endChapterDesc = stringResource(R.string.pb_sleep_end_of_chapter_desc)
    val chapterOptions = buildList {
        add(MoReadWheelOption(0, endChapterLabel, endChapterDesc))
        (1..20).forEach { count ->
            add(
                MoReadWheelOption(
                    value = count,
                    label = stringResource(R.string.pb_sleep_chapter_option, count),
                    subtitle = stringResource(R.string.pb_sleep_chapter_option_desc, count)
                )
            )
        }
    }

    fun applyPlan(plan: SleepTimerPlan?) {
        onSelect(plan)
        onDismiss()
    }

    MoReadBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.pb_sleep_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = stringResource(R.string.pb_sleep_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            TimerStatusCard(
                current = current,
                onTurnOff = { applyPlan(null) }
            )

            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                TimerMode.entries.forEachIndexed { index, item ->
                    SegmentedButton(
                        selected = mode == item,
                        onClick = { mode = item },
                        shape = SegmentedButtonDefaults.itemShape(index, TimerMode.entries.size),
                        icon = {
                            Icon(
                                imageVector = if (item == TimerMode.TIME) {
                                    Icons.Outlined.Schedule
                                } else {
                                    Icons.AutoMirrored.Outlined.MenuBook
                                },
                                contentDescription = null,
                                modifier = Modifier.size(SegmentedButtonDefaults.IconSize)
                            )
                        },
                        label = {
                            Text(
                                stringResource(
                                    if (item == TimerMode.TIME) R.string.pb_sleep_mode_time
                                    else R.string.pb_sleep_mode_chapter
                                )
                            )
                        }
                    )
                }
            }

            val currentValueLabel = if (mode == TimerMode.TIME) {
                stringResource(R.string.pb_sleep_minute_option, selectedMinutes)
            } else {
                if (selectedChapterValue == 0) endChapterLabel
                else stringResource(R.string.pb_sleep_chapter_option, selectedChapterValue)
            }
            MoReadWheelSettingRow(
                title = stringResource(
                    if (mode == TimerMode.TIME) R.string.pb_sleep_time_label
                    else R.string.pb_sleep_chapter_label
                ),
                subtitle = stringResource(
                    if (mode == TimerMode.TIME) R.string.pb_sleep_time_desc
                    else R.string.pb_sleep_chapter_desc
                ),
                valueText = currentValueLabel,
                onClick = { showWheel = true },
                valueTestTag = "sleep-timer-value",
                modifier = Modifier.testTag("sleep-timer-picker-row")
            )

            Button(
                onClick = {
                    val plan = if (mode == TimerMode.TIME) {
                        SleepTimerPlan.Minutes(selectedMinutes)
                    } else if (selectedChapterValue == 0) {
                        SleepTimerPlan.EndOfChapter
                    } else {
                        SleepTimerPlan.Chapters(selectedChapterValue)
                    }
                    applyPlan(plan)
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().testTag("sleep-timer-start")
            ) {
                Text(stringResource(R.string.pb_sleep_start), fontWeight = FontWeight.SemiBold)
            }
        }
    }

    if (showWheel) {
        val options = if (mode == TimerMode.TIME) timeOptions else chapterOptions
        val initial = if (mode == TimerMode.TIME) {
            nearestWheelValue(timeOptions, selectedMinutes)
        } else {
            selectedChapterValue
        }
        MoReadWheelPickerSheet(
            title = stringResource(
                if (mode == TimerMode.TIME) R.string.pb_sleep_time_label
                else R.string.pb_sleep_chapter_label
            ),
            options = options,
            selectedValue = initial,
            onDismiss = { showWheel = false },
            onConfirm = { picked ->
                showWheel = false
                if (mode == TimerMode.TIME) selectedMinutes = picked
                else selectedChapterValue = picked
            }
        )
    }
}

@Composable
private fun TimerStatusCard(current: SleepTimerState?, onTurnOff: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (current == null) {
            MaterialTheme.colorScheme.surfaceContainerLow
        } else {
            MaterialTheme.colorScheme.primaryContainer
        },
        contentColor = if (current == null) {
            MaterialTheme.colorScheme.onSurfaceVariant
        } else {
            MaterialTheme.colorScheme.onPrimaryContainer
        }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = if (current == null) Icons.Outlined.TimerOff else Icons.Outlined.Schedule,
                contentDescription = null
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(
                        if (current == null) R.string.pb_sleep_status_idle
                        else R.string.pb_sleep_status_active
                    ),
                    style = MaterialTheme.typography.labelLarge
                )
                Text(
                    text = current?.let(SleepTimerPlanner::label)
                        ?: stringResource(R.string.pb_sleep_status_idle_desc),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            if (current != null) {
                TextButton(onClick = onTurnOff) {
                    Text(stringResource(R.string.pb_sleep_turn_off))
                }
            }
        }
    }
}
