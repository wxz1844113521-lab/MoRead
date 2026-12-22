package com.mozhi.reader.feature.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R

/** Lightweight expandable section whose summary wraps instead of truncating. */
@Composable
internal fun QuickPanelFoldSection(
    title: String,
    summary: String,
    testTag: String,
    ink: Color,
    muted: Color,
    hairline: Color,
    content: @Composable ColumnScope.() -> Unit
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, hairline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().testTag(testTag)
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold, color = ink)
                    if (summary.isNotBlank()) {
                        Text(summary, style = MaterialTheme.typography.labelSmall, color = muted)
                    }
                }
                Icon(
                    if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = stringResource(
                        if (expanded) R.string.i18n_cleanup_collapse else R.string.i18n_cleanup_expand
                    ),
                    tint = muted
                )
            }
            if (expanded) {
                HorizontalDivider(color = hairline)
                Column(Modifier.fillMaxWidth().padding(12.dp), content = content)
            }
        }
    }
}

/** Primary-action segmented pill: the selected segment is solid accent with an on-accent check. */
@Composable
internal fun BatchCountPill(
    selected: Boolean,
    label: String,
    tag: String,
    accent: Color,
    onAccent: Color,
    idle: Color,
    muted: Color,
    hairline: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) accent else idle,
        contentColor = if (selected) onAccent else muted,
        border = if (selected) null else BorderStroke(1.dp, hairline),
        modifier = modifier.testTag(tag).semantics { this.selected = selected }
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selected) {
                Icon(
                    Icons.Outlined.Check,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp).testTag("$tag-check")
                )
                androidx.compose.foundation.layout.Spacer(Modifier.size(4.dp))
            }
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1
            )
        }
    }
}

/** Secondary option chip: theme-tinted container plus an explicit check icon when selected. */
@Composable
internal fun ReaderSelectableChip(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = if (selected) {
            {
                Icon(
                    Icons.Outlined.Check,
                    contentDescription = null,
                    modifier = Modifier.size(FilterChipDefaults.IconSize).testTag("$tag-check")
                )
            }
        } else null,
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
            selectedLeadingIconColor = MaterialTheme.colorScheme.onSecondaryContainer
        ),
        modifier = modifier.testTag(tag)
    )
}

@Composable
internal fun QuickPanelActiveTasksStrip(
    tasks: List<com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask>,
    ink: Color,
    muted: Color,
    accent: Color,
    surfaceColor: Color,
    hairline: Color,
    onCancelTask: (com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask) -> Unit,
    chapterTitles: Map<Int, String> = emptyMap()
) {
    val active = tasks.filter {
        it.status == com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask.Status.QUEUED ||
            it.status == com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask.Status.ANALYZING ||
            it.status == com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask.Status.PLANNED ||
            it.status == com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask.Status.GENERATING
    }
    if (active.isEmpty()) return
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = surfaceColor,
        border = BorderStroke(1.dp, hairline),
        modifier = Modifier.fillMaxWidth().testTag("reader-illustration-active-tasks")
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                stringResource(R.string.v139_quick_tasks_running, active.size),
                style = MaterialTheme.typography.labelMedium,
                color = muted,
                fontWeight = FontWeight.Medium
            )
            active.take(3).forEach { task ->
                val chapterLabel = chapterTitles[task.chapterIndex]?.trim()?.takeIf(String::isNotBlank)
                    ?: stringResource(R.string.v139_quick_task_chapter, task.chapterIndex + 1)
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        chapterLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    androidx.compose.material3.TextButton(
                        onClick = { onCancelTask(task) },
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.testTag("reader-illustration-cancel-task-${task.id}")
                    ) {
                        Text(
                            stringResource(R.string.v139_quick_task_cancel),
                            style = MaterialTheme.typography.labelSmall,
                            color = accent
                        )
                    }
                }
            }
        }
    }
}