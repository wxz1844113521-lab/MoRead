package com.mozhi.reader.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ui.components.MoReadBlock
import com.mozhi.reader.ui.components.MoReadRowDivider
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.theme.SemanticSlot

private val concurrencyOptions = listOf(1, 2, 3, 4)
internal val shotLimitOptions = listOf(0, 2, 4, 6, 8, -1)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ImageGenExecutionSettingsCard(
    imageConcurrency: Int,
    maxShotsPerChapter: Int,
    onImageConcurrencyChange: (Int) -> Unit,
    onMaxShotsPerChapterChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    MoReadSection(
        title = stringResource(R.string.v139_exec_card_title),
        icon = Icons.Outlined.Speed,
        tone = SemanticSlot.AI,
        modifier = modifier.testTag("image-gen-execution-card")
    ) {
        MoReadBlock(
            title = stringResource(R.string.v139_exec_concurrency_title),
            subtitle = stringResource(R.string.v139_exec_concurrency_hint)
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                concurrencyOptions.forEach { option ->
                    FilterChip(
                        selected = imageConcurrency == option,
                        onClick = { onImageConcurrencyChange(option) },
                        label = { Text(option.toString()) },
                        modifier = Modifier.testTag("image-gen-concurrency-$option")
                    )
                }
            }
        }
        MoReadRowDivider()
        MoReadBlock(
            title = stringResource(R.string.v139_exec_shots_title),
            subtitle = stringResource(R.string.v139_exec_shots_hint)
        ) {
            ShotLimitChips(
                selected = maxShotsPerChapter,
                onSelect = onMaxShotsPerChapterChange,
                tagPrefix = "image-gen-shot-limit"
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ShotLimitChips(
    selected: Int,
    onSelect: (Int) -> Unit,
    tagPrefix: String,
    modifier: Modifier = Modifier
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        shotLimitOptions.forEach { option ->
            FilterChip(
                selected = selected == option,
                onClick = { onSelect(option) },
                label = { Text(shotLimitLabel(option)) },
                modifier = Modifier.testTag("$tagPrefix-${shotLimitTag(option)}")
            )
        }
    }
}

@Composable
internal fun shotLimitLabel(value: Int): String = when {
    value == 0 -> stringResource(R.string.v139_exec_shot_auto)
    value == -1 -> stringResource(R.string.v139_exec_shot_unlimited)
    else -> stringResource(R.string.v139_exec_shot_count, value)
}

private fun shotLimitTag(value: Int): String = when (value) {
    0 -> "auto"
    -1 -> "unlimited"
    else -> value.toString()
}
