package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.feature.illustrationv2.host.IllustrationHostState
import com.mozhi.reader.ui.components.MoReadWheelOption
import com.mozhi.reader.ui.components.MoReadWheelPickerSheet
import com.mozhi.reader.ui.components.MoReadWheelSettingRow

@Composable
internal fun ChapterPlanButton(state: IllustrationHostState, onChapter: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.End) {
        OutlinedButton(
            onClick = onChapter,
            enabled = !state.busy,
            contentPadding = PaddingValues(horizontal = 10.dp),
            modifier = Modifier.height(34.dp).testTag("chapter-plan")
        ) {
            Text(
                stringResource(if (state.pickingChapter) R.string.chapter_plan_progress else R.string.chapter_plan_title),
                style = MaterialTheme.typography.labelMedium
            )
        }
        if (state.pickingChapter) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
    }
}

@Composable
internal fun ChapterPlanDialog(
    state: IllustrationHostState,
    limit: Int,
    onLimitChange: (Int) -> Unit,
    prepare: Boolean,
    onPrepareChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onStart: (Int, Boolean) -> Unit
) {
    val chapter = state.chapter
    var limitPickerOpen by remember { mutableStateOf(false) }
    val normalizedLimit = limit.coerceIn(1, 20)
    val issue = when {
        state.busy -> stringResource(R.string.iv2_center_loading)
        chapter == null -> state.error ?: stringResource(R.string.iv2_center_loading)
        chapter.readableEnd <= 0 -> stringResource(R.string.chapter_plan_empty)
        chapter.schemes.none { it.id == state.schemeId } -> stringResource(R.string.chapter_plan_scheme)
        else -> null
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.chapter_plan_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (issue != null) Text(issue, color = MaterialTheme.colorScheme.error,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("chapter-plan-issue"))
                if (chapter != null) {
                    Text(chapter.chapterTitle, style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(if (chapter.readableEnd < chapter.body.length) R.string.chapter_plan_partial
                        else R.string.chapter_plan_full, chapter.readableEnd))
                }
                MoReadWheelSettingRow(
                    title = stringResource(R.string.v139_exec_shots_title),
                    subtitle = stringResource(R.string.chapter_plan_limit),
                    valueText = stringResource(R.string.chapter_plan_count, normalizedLimit),
                    onClick = { limitPickerOpen = true },
                    valueTestTag = "chapter-plan-limit-value",
                    modifier = Modifier.testTag("chapter-plan-limit-row")
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = prepare, onCheckedChange = onPrepareChange, modifier = Modifier.testTag("chapter-prepare"))
                    Text(stringResource(R.string.chapter_plan_prepare))
                }
                Text(stringResource(R.string.chapter_plan_cost, if (prepare) normalizedLimit + 1 else 1),
                    style = MaterialTheme.typography.bodySmall)
                if (state.drafts.isNotEmpty()) Text(stringResource(R.string.chapter_plan_replace),
                    color = MaterialTheme.colorScheme.primary)
            }
        }, confirmButton = {
            Button(enabled = issue == null, onClick = { onStart(normalizedLimit, prepare) }, modifier = Modifier.testTag("chapter-start")) {
                Text(stringResource(R.string.chapter_plan_start))
            }
        }, dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } })
    if (limitPickerOpen) {
        val options = (1..20).map { count ->
            MoReadWheelOption(count, stringResource(R.string.chapter_plan_count, count))
        }
        MoReadWheelPickerSheet(
            title = stringResource(R.string.v139_exec_shots_title),
            options = options,
            selectedValue = normalizedLimit,
            onDismiss = { limitPickerOpen = false },
            onConfirm = { picked ->
                limitPickerOpen = false
                onLimitChange(picked)
            }
        )
    }
}
