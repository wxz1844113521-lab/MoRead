package com.mozhi.reader.feature.illustrationautomation

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationMode
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationTask
import com.mozhi.reader.core.illustration.automation.IllustrationDensity

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun IllustrationAutomationPolicyCard(
    policy: IllustrationAutomationPolicy,
    onPolicyChange: (IllustrationAutomationPolicy) -> Unit,
    tasks: List<IllustrationAutomationTask> = emptyList(),
    onOpenTasks: () -> Unit = {},
    onCancelTask: (IllustrationAutomationTask) -> Unit = {},
    onCancelAllTasks: (List<IllustrationAutomationTask>) -> Unit = {},
    showTitle: Boolean = true,
    modifier: Modifier = Modifier
) {
    var confirmation by remember { mutableStateOf<ImmersiveConfirmation?>(null) }
    Column(
        modifier = modifier.fillMaxWidth().testTag("illustration-automation-policy-card"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (showTitle) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.illustration_automation_title),
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.illustration_automation_summary),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider()
        }
        Text(stringResource(R.string.illustration_automation_mode_heading),
            style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            IllustrationAutomationMode.entries.forEach { mode ->
                val (title, _) = mode.copyText()
                PolicyChoiceChip(
                    text = stringResource(title),
                    selected = policy.mode == mode,
                    tag = "automation-mode-${mode.name}",
                    onClick = { selectMode(mode, policy, onPolicyChange) { confirmation = it } }
                )
            }
        }
        Text(stringResource(policy.mode.copyText().second),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (policy.mode == IllustrationAutomationMode.IMMERSIVE && policy.immersiveAuthorized) {
            Text(stringResource(R.string.illustration_automation_immersive_authorized),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.testTag("automation-immersive-authorized"))
        }
        Text(stringResource(R.string.illustration_automation_density_heading),
            style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            IllustrationDensity.entries.forEach { density ->
                val (title, _) = density.copyText()
                PolicyChoiceChip(
                    text = stringResource(title),
                    selected = policy.density == density,
                    tag = "automation-density-${density.name}",
                    onClick = { onPolicyChange(policy.copy(density = density)) }
                )
            }
        }
        Text(stringResource(policy.density.copyText().second),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (policy.density == IllustrationDensity.CUSTOM) {
            PolicyCounter(
                title = stringResource(R.string.illustration_automation_custom_count_title),
                detail = stringResource(R.string.illustration_automation_custom_count_detail),
                value = stringResource(R.string.illustration_automation_custom_count_value, policy.customImageCount),
                decreaseTag = "automation-custom-count-decrease",
                increaseTag = "automation-custom-count-increase",
                onDecrease = { onPolicyChange(policy.copy(customImageCount = (policy.customImageCount - 1).coerceAtLeast(1))) },
                onIncrease = { onPolicyChange(policy.copy(customImageCount = (policy.customImageCount + 1).coerceAtMost(20))) }
            )
        }
        PolicyCounter(
            title = stringResource(R.string.illustration_automation_prefetch_title),
            detail = stringResource(R.string.illustration_automation_prefetch_detail),
            value = stringResource(R.string.illustration_automation_prefetch_value, policy.preGenerateChapters),
            decreaseTag = "automation-prefetch-decrease",
            increaseTag = "automation-prefetch-increase",
            onDecrease = { onPolicyChange(policy.copy(preGenerateChapters = (policy.preGenerateChapters - 1).coerceAtLeast(0))) },
            onIncrease = { onPolicyChange(policy.copy(preGenerateChapters = (policy.preGenerateChapters + 1).coerceAtMost(10))) }
        )
        Text(
            stringResource(R.string.illustration_automation_background_disclaimer),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("automation-background-disclaimer")
        )
        HorizontalDivider()
        AutomationTaskProgress(tasks = tasks, onOpenTasks = onOpenTasks, onCancelTask = onCancelTask,
            onCancelAllTasks = onCancelAllTasks)
    }
    confirmation?.let { step ->
        ImmersiveConfirmationDialog(
            step = step,
            onDismiss = { confirmation = null },
            onContinue = {
                if (step == ImmersiveConfirmation.BACKGROUND_GENERATION) {
                    confirmation = ImmersiveConfirmation.AUTOMATIC_ADOPTION
                } else {
                    onPolicyChange(policy.copy(mode = IllustrationAutomationMode.IMMERSIVE, immersiveAuthorized = true))
                    confirmation = null
                }
            }
        )
    }
}

@Composable
private fun PolicyChoiceChip(text: String, selected: Boolean, tag: String, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer
        else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer
        else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.testTag(tag).semantics { this.selected = selected }.clickable(onClick = onClick)
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp))
    }
}

@Composable
private fun AutomationTaskProgress(
    tasks: List<IllustrationAutomationTask>,
    onOpenTasks: () -> Unit,
    onCancelTask: (IllustrationAutomationTask) -> Unit,
    onCancelAllTasks: (List<IllustrationAutomationTask>) -> Unit = {}
) {
    var showAll by remember { mutableStateOf(false) }
    val activeAll = tasks.filter { it.status in ACTIVE_TASK_STATUSES }.sortedBy { it.chapterIndex }
    val recentAll = if (activeAll.isEmpty()) tasks.sortedByDescending { it.updatedAt } else activeAll
    val recent = if (showAll) recentAll else recentAll.take(4)
    val cancellable = activeAll.filter { it.status in CANCELLABLE_TASK_STATUSES }
    Column(Modifier.fillMaxWidth().testTag("automation-task-progress"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.illustration_automation_tasks_title),
                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (cancellable.isNotEmpty()) {
                    TextButton(onClick = { onCancelAllTasks(cancellable) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.testTag("automation-task-cancel-all")) {
                        Text(stringResource(R.string.i18n_cleanup_cancel_all), style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = onOpenTasks, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.testTag("automation-task-open-center")) {
                    Text(stringResource(R.string.illustration_automation_task_navigation_open_creation),
                        style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        if (recent.isEmpty()) {
            Text(stringResource(R.string.illustration_automation_tasks_empty),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else recent.forEach { task ->
            Row(Modifier.fillMaxWidth().testTag("automation-task-${task.id}"),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(R.string.illustration_automation_task_chapter_status,
                        task.chapterIndex + 1, stringResource(task.status.displayText())),
                        style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    if (task.expectedImages > 0 || task.generatedImages > 0) {
                        Text(stringResource(R.string.illustration_automation_task_image_counts,
                            task.generatedImages, task.expectedImages, task.adoptedImages),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    task.error.takeIf(String::isNotBlank)?.let { error ->
                        val localized = when (error) {
                            "CHAPTER_AUTHORIZATION_MISSING" -> stringResource(R.string.illustration_automation_error_auth)
                            "CHAPTER_CHANGED" -> stringResource(R.string.illustration_automation_error_changed)
                            "NO_VISUAL_SCENES" -> stringResource(R.string.illustration_automation_error_no_scenes)
                            else -> error
                        }
                        Text(localized, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
                if (task.status in CANCELLABLE_TASK_STATUSES) {
                    TextButton(
                        onClick = { onCancelTask(task) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.testTag("automation-task-cancel-${task.id}")
                    ) { Text(stringResource(R.string.illustration_automation_task_cancel)) }
                }
            }
        }
        if (recentAll.size > 4) {
            TextButton(onClick = { showAll = !showAll },
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                modifier = Modifier.testTag("automation-task-toggle-all")) {
                Text(if (showAll) stringResource(R.string.i18n_cleanup_collapse) else stringResource(R.string.i18n_cleanup_expand_all_items, recentAll.size), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

private val ACTIVE_TASK_STATUSES = setOf(
    IllustrationAutomationTask.Status.QUEUED,
    IllustrationAutomationTask.Status.ANALYZING,
    IllustrationAutomationTask.Status.PLANNED,
    IllustrationAutomationTask.Status.GENERATING,
    IllustrationAutomationTask.Status.WAITING_FOR_READER,
    IllustrationAutomationTask.Status.PAUSED,
    IllustrationAutomationTask.Status.UNKNOWN_RESULT
)

private val CANCELLABLE_TASK_STATUSES = setOf(
    IllustrationAutomationTask.Status.QUEUED,
    IllustrationAutomationTask.Status.PLANNED,
    IllustrationAutomationTask.Status.WAITING_FOR_READER,
    IllustrationAutomationTask.Status.PAUSED
)

@StringRes
private fun IllustrationAutomationTask.Status.displayText(): Int = when (this) {
    IllustrationAutomationTask.Status.QUEUED -> R.string.illustration_automation_status_queued
    IllustrationAutomationTask.Status.ANALYZING -> R.string.illustration_automation_status_analyzing
    IllustrationAutomationTask.Status.PLANNED -> R.string.illustration_automation_status_planned
    IllustrationAutomationTask.Status.GENERATING -> R.string.illustration_automation_status_generating
    IllustrationAutomationTask.Status.WAITING_FOR_READER -> R.string.illustration_automation_status_waiting_reader
    IllustrationAutomationTask.Status.COMPLETED -> R.string.illustration_automation_status_completed
    IllustrationAutomationTask.Status.PAUSED -> R.string.illustration_automation_status_paused
    IllustrationAutomationTask.Status.UNKNOWN_RESULT -> R.string.illustration_automation_status_unknown
    IllustrationAutomationTask.Status.FAILED -> R.string.illustration_automation_status_failed
    IllustrationAutomationTask.Status.CANCELLED -> R.string.illustration_automation_status_cancelled
}

@Composable
private fun PolicyCounter(
    title: String,
    detail: String,
    value: String,
    decreaseTag: String,
    increaseTag: String,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = onDecrease, modifier = Modifier.testTag(decreaseTag),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) { Text("−") }
                Text(value, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center,
                    modifier = Modifier.width(64.dp))
                OutlinedButton(onClick = onIncrease, modifier = Modifier.testTag(increaseTag),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) { Text("+") }
            }
        }
        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ImmersiveConfirmationDialog(
    step: ImmersiveConfirmation,
    onDismiss: () -> Unit,
    onContinue: () -> Unit
) {
    val adoption = step == ImmersiveConfirmation.AUTOMATIC_ADOPTION
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (adoption) R.string.illustration_automation_auth_adoption_title else R.string.illustration_automation_auth_generation_title)) },
        text = {
            Text(stringResource(if (adoption) R.string.illustration_automation_auth_adoption_message else R.string.illustration_automation_auth_generation_message))
        },
        confirmButton = { TextButton(onClick = onContinue) { Text(stringResource(if (adoption) R.string.illustration_automation_auth_adoption_confirm else R.string.illustration_automation_auth_generation_confirm)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}

private enum class ImmersiveConfirmation {
    BACKGROUND_GENERATION,
    AUTOMATIC_ADOPTION
}

private fun selectMode(
    mode: IllustrationAutomationMode,
    policy: IllustrationAutomationPolicy,
    onPolicyChange: (IllustrationAutomationPolicy) -> Unit,
    onAskImmersiveConfirmation: (ImmersiveConfirmation) -> Unit
) {
    if (mode == IllustrationAutomationMode.IMMERSIVE) {
        if (policy.mode == mode && policy.immersiveAuthorized) return
        onAskImmersiveConfirmation(ImmersiveConfirmation.BACKGROUND_GENERATION)
    } else {
        onPolicyChange(policy.copy(mode = mode, immersiveAuthorized = false))
    }
}

private fun IllustrationAutomationMode.copyText(): Pair<Int, Int> = when (this) {
    IllustrationAutomationMode.MANUAL -> R.string.illustration_automation_mode_manual to R.string.illustration_automation_mode_manual_detail
    IllustrationAutomationMode.SMART_ASSISTED -> R.string.illustration_automation_mode_smart to R.string.illustration_automation_mode_smart_detail
    IllustrationAutomationMode.AUTO_ILLUSTRATION -> R.string.illustration_automation_mode_auto to R.string.illustration_automation_mode_auto_detail
    IllustrationAutomationMode.IMMERSIVE -> R.string.illustration_automation_mode_immersive to R.string.illustration_automation_mode_immersive_detail
}

private fun IllustrationDensity.copyText(): Pair<Int, Int> = when (this) {
    IllustrationDensity.ADAPTIVE -> R.string.illustration_automation_density_adaptive to R.string.illustration_automation_density_adaptive_detail
    IllustrationDensity.MINIMAL -> R.string.illustration_automation_density_minimal to R.string.illustration_automation_density_minimal_detail
    IllustrationDensity.STANDARD -> R.string.illustration_automation_density_standard to R.string.illustration_automation_density_standard_detail
    IllustrationDensity.RICH -> R.string.illustration_automation_density_rich to R.string.illustration_automation_density_rich_detail
    IllustrationDensity.COMIC -> R.string.illustration_automation_density_comic to R.string.illustration_automation_density_comic_detail
    IllustrationDensity.CUSTOM -> R.string.illustration_automation_density_custom to R.string.illustration_automation_density_custom_detail
}