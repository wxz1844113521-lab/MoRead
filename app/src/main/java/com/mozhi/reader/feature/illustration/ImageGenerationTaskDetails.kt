package com.mozhi.reader.feature.illustration

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.ImageGenerationAttempt
import com.mozhi.reader.ai.media.ImageGenerationFailure
import com.mozhi.reader.ai.media.ImageRequestAudit
import com.mozhi.reader.ui.components.MoReadButton
import com.mozhi.reader.ui.components.MoReadButtonStyle
import com.mozhi.reader.ui.components.MoReadPageDialog
import com.mozhi.reader.ui.components.MoReadSecondaryPage
import com.mozhi.reader.ui.theme.MoReadSpacing
import com.mozhi.reader.ui.theme.fieldContainerColor
import com.mozhi.reader.ui.theme.moReadMetrics
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.delay

@Composable
internal fun ImageGenerationTaskDetails(
    tasks: List<ImageGenerationTask>,
    initialTaskId: String? = null,
    onDismiss: () -> Unit,
    onCancel: (() -> Unit)? = null,
    onRetry: ((String) -> Unit)? = null,
    onRegenerate: ((String) -> Unit)? = null
) {
    if (tasks.isEmpty()) return
    var selectedId by remember(initialTaskId) { mutableStateOf(initialTaskId) }
    val selected = tasks.firstOrNull { it.id == selectedId } ?: tasks.firstOrNull { it.active }
        ?: tasks.firstOrNull { it.status == GenerationSlotStatus.Pending } ?: tasks.first()
    var zoomPath by remember { mutableStateOf<String?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(tasks.any { it.active }) {
        while (tasks.any { it.active }) { now = System.currentTimeMillis(); delay(1_000) }
    }
    MoReadPageDialog(onDismiss) {
        MoReadSecondaryPage(
            title = stringResource(R.string.image_task_details_title), onBack = onDismiss,
            modifier = Modifier.testTag("image-task-details"), itemSpacing = MoReadSpacing.l,
            bottomBar = if (onCancel != null && tasks.any { it.active || it.status == GenerationSlotStatus.Pending }) ({
                Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(MoReadSpacing.xl)) {
                    MoReadButton(stringResource(R.string.image_task_cancel_action), onCancel,
                        Modifier.fillMaxWidth(), style = MoReadButtonStyle.Tonal)
                }
            }) else null
        ) {
            if (tasks.size > 1) item("task-picker") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                    items(tasks, key = { it.id }) { task ->
                        FilterChip(selected = task.id == selected.id, onClick = { selectedId = task.id },
                            label = { Text(stringResource(R.string.image_task_image_number,
                                tasks.indexOf(task) + 1)) })
                    }
                }
            }
            item("preview-${selected.id}") {
                val path = selected.resultImagePath ?: selected.sourceImagePath
                if (path != null) Box(Modifier.fillMaxWidth().heightIn(min = 100.dp, max = 300.dp)
                    .clip(moReadMetrics().cardShape).background(fieldContainerColor())
                    .clickable { zoomPath = path }.testTag("image-task-preview")) {
                    AsyncImage(path, stringResource(R.string.image_view_fullscreen),
                        contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp))
                    Icon(Icons.Outlined.ZoomIn, null, Modifier.align(Alignment.BottomEnd)
                        .padding(MoReadSpacing.m).size(24.dp), tint = MaterialTheme.colorScheme.onSurface)
                }
            }
            item("status-${selected.id}") { TaskStatus(selected, now) }
            item("phases-${selected.id}") { TaskPhases(selected, now) }
            if (selected.status == GenerationSlotStatus.Failed) item("failure-${selected.id}") {
                Column(verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                    Text(stringResource(R.string.image_task_current_failure), style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.error)
                    selected.currentAttempt()?.phases?.lastOrNull()?.phase?.let { phase ->
                        Text(stringResource(R.string.image_task_failed_phase, stringResource(phase.labelResource())),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    val currentError = failureText(selected.currentAttempt(), selected.error)
                    Text(currentError.ifBlank { stringResource(R.string.image_task_no_error_record) },
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("image-task-current-error"))
                    if (onRetry != null) TextButton(onClick = { onRetry(selected.id) },
                        enabled = tasks.none { it.active }) { Text(stringResource(R.string.image_task_retry_original)) }
                    if (onRegenerate != null) TextButton(onClick = { onRegenerate(selected.id) },
                        enabled = tasks.none { it.active }) { Text(stringResource(R.string.image_task_regenerate_scheme)) }
                }
            }
            (selected.trace.current?.requestAudit ?: selected.savedAudit)?.let { audit -> item("evidence-${selected.id}") {
                TaskDisclosure(stringResource(R.string.image_task_evidence), "image-task-evidence", selected.id) {
                    if (audit.evidence.isEmpty()) Text(stringResource(R.string.image_task_unrecorded))
                    audit.evidence.forEach { entry ->
                        Text("${entry.kind.name} · ${entry.source} · ${entry.status.name}", style = MaterialTheme.typography.labelMedium)
                        if (entry.value.isNotBlank()) Text(entry.value, style = MaterialTheme.typography.bodySmall)
                        if (entry.reason.isNotBlank()) Text(entry.reason, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } }
            (selected.trace.current?.requestAudit ?: selected.savedAudit)?.let { audit -> item("request-audit-${selected.id}") {
                TaskDisclosure(stringResource(R.string.image_task_actual_request), "image-task-request-audit", selected.id) {
                    RequestAuditContent(audit)
                }
            } }
            if (selected.resultImagePath != null && selected.trace.current?.requestAudit == null && selected.savedAudit == null) item {
                DetailValue(stringResource(R.string.image_task_actual_request), stringResource(R.string.image_task_unrecorded))
            }
            val history = (if (selected.status == GenerationSlotStatus.Pending) selected.trace.attempts
                else selected.trace.attempts.dropLast(1)).filter { attempt ->
                attempt.error.isNotBlank() || attempt.failure != null ||
                    (selected.status == GenerationSlotStatus.Pending && attempt.endedAt == null)
            }
            if (history.isNotEmpty()) item("history-${selected.id}") { TaskHistory(history, selected.id) }
            if (selected.prompt.isNotBlank() || selected.advice.isNotBlank()) item("prompt-${selected.id}") {
                TaskDisclosure(stringResource(R.string.image_task_prompt_and_advice), "image-task-prompt-toggle", selected.id) {
                    if (selected.prompt.isNotBlank()) {
                        Text(stringResource(R.string.image_task_prompt_label), style = MaterialTheme.typography.labelMedium)
                        Text(selected.prompt, style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.testTag("image-task-prompt-content"))
                    }
                    if (selected.advice.isNotBlank()) {
                        Text(stringResource(R.string.image_edit_advice), style = MaterialTheme.typography.labelMedium)
                        Text(selected.advice, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
    zoomPath?.let { path -> ImageZoomDialog(path) { zoomPath = null } }
}

@Composable
private fun TaskStatus(task: ImageGenerationTask, now: Long) {
    val attempt = task.currentAttempt()
    Column(verticalArrangement = Arrangement.spacedBy(MoReadSpacing.m)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(task.status.labelResource()), Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
                color = if (task.status == GenerationSlotStatus.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        }
        val channel = attempt?.channel.orEmpty().ifBlank { task.channel }
        val model = attempt?.model.orEmpty().ifBlank { task.model }
        if (channel.isNotBlank()) DetailValue(stringResource(R.string.image_task_channel), channel)
        if (model.isNotBlank()) DetailValue(stringResource(R.string.image_task_model), model)
        HorizontalDivider()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.xl)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(MoReadSpacing.xs)) {
                Text(stringResource(R.string.image_task_started_at), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(attempt?.startedAt?.let { DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date(it)) }
                    ?: stringResource(R.string.image_task_unrecorded), style = MaterialTheme.typography.bodyMedium)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(MoReadSpacing.xs)) {
                Text(stringResource(R.string.image_task_elapsed), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                val end = attempt?.endedAt ?: now.takeIf { task.active }
                Text(if (attempt != null && end != null) elapsedText(attempt.startedAt, end)
                    else stringResource(R.string.image_task_unrecorded), style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag("image-task-elapsed"))
            }
        }
    }
}

@Composable
private fun RequestAuditContent(audit: ImageRequestAudit) {
    Column(verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
        audit.preparation?.let { PromptPreparationContent(it) }
        if (!audit.serializedByProvider) {
            Text(stringResource(R.string.image_task_before_serialization), style = MaterialTheme.typography.labelLarge)
            AuditValue(stringResource(R.string.image_task_positive), audit.prompt)
            if (audit.negative.isNotBlank()) AuditValue(stringResource(R.string.image_task_negative), audit.negative)
            audit.characterPrompts.forEachIndexed { index, prompt -> AuditValue(stringResource(R.string.image_task_character_prompt, index + 1), prompt) }
            audit.size?.takeIf(String::isNotBlank)?.let { AuditValue(stringResource(R.string.image_task_size), it) }
            audit.seed?.let { AuditValue(stringResource(R.string.image_task_seed), it.toString()) }
        }
        audit.references.forEach { reference ->
            AuditValue(stringResource(R.string.image_task_reference_source),
                "${reference.assetId} · ${reference.kind.name} · ${reference.strength}")
        }
        if (audit.imageToImageInput) Text(stringResource(R.string.image_task_input_image_sent),
            style = MaterialTheme.typography.bodySmall)
        if (audit.serializedByProvider) {
            AuditValue(stringResource(R.string.image_task_wire_provider), audit.wireProvider)
            val attempts = audit.wireAttempts
            if (attempts.isEmpty()) {
                showWireFields(audit.wireFields, audit.wireTruncatedFieldLengths)
            } else {
                attempts.forEachIndexed { index, wire ->
                    Text(stringResource(R.string.image_task_serialized_attempt, index + 1, attempts.size),
                        style = MaterialTheme.typography.labelLarge)
                    if (wire.provider.startsWith("NovelAI")) {
                        val sent = wire.fields["input"] ?: wire.fields["prompt"]
                        if (sent != null && sent != audit.prompt) Text(stringResource(R.string.image_task_prompt_transformed))
                    }
                    showWireFields(wire.fields, wire.truncatedFieldLengths)
                }
            }
        } else Text(stringResource(R.string.image_task_wire_unknown),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(stringResource(R.string.image_task_request_serialization_note),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PromptPreparationContent(report: com.mozhi.reader.ai.media.PromptPreparationReport) {
    Column(Modifier.testTag("image-task-prompt-preparation"), verticalArrangement = Arrangement.spacedBy(MoReadSpacing.xs)) {
        Text(stringResource(R.string.image_task_prompt_preparation), style = MaterialTheme.typography.labelLarge)
        Text(stringResource(
            R.string.image_task_prompt_length,
            stringResource(R.string.image_task_source),
            report.sourceLength,
            report.plannerInputLimit?.toString() ?: stringResource(R.string.image_task_unrecorded)
        ), style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("image-task-source-budget"))
        if (report.plannerSourceCompressed) Text(
            stringResource(
                R.string.image_task_source_coverage,
                report.sourceLength,
                report.plannerInputLength,
                report.plannerSourceUncovered,
                report.plannerSourceSegments
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.testTag("image-task-source-coverage")
        )
        Text(stringResource(
            R.string.image_task_prompt_length,
            stringResource(R.string.image_task_positive),
            report.promptLength,
            report.promptLimit?.toString() ?: stringResource(R.string.image_task_unrecorded)
        ), style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("image-task-positive-budget"))
        Text(stringResource(
            R.string.image_task_prompt_length,
            stringResource(R.string.image_task_negative),
            report.negativeLength,
            report.negativeLimit?.toString() ?: stringResource(R.string.image_task_unrecorded)
        ), style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("image-task-negative-budget"))
        if (report.characterPromptLengths.isNotEmpty()) Text(
            stringResource(
                R.string.image_task_character_prompt_budget,
                report.characterPromptLengths.joinToString(", "),
                report.characterPromptLimit?.toString() ?: stringResource(R.string.image_task_unrecorded)
            ),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.testTag("image-task-character-budget")
        )
        val within = report.withinPromptBudget && report.withinNegativeBudget && report.withinCharacterBudget
        Text(stringResource(if (within) R.string.image_task_budget_within else R.string.image_task_budget_over),
            style = MaterialTheme.typography.bodySmall,
            color = if (within) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
        if (report.limitsAreEstimates) Text(stringResource(R.string.image_task_budget_estimate),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (report.translatedToEnglish) Text(stringResource(R.string.image_task_plan_translated), style = MaterialTheme.typography.bodySmall)
        if (report.macroResolved) Text(stringResource(R.string.image_task_plan_macros), style = MaterialTheme.typography.bodySmall)
        if (!report.characterTrackSupported) Text(stringResource(R.string.image_task_plan_no_character_track),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (report.referenceCount > 0) Text(stringResource(R.string.image_task_plan_references, report.referenceCount),
            style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun showWireFields(fields: Map<String, String>, truncatedFieldLengths: Map<String, Int>) {
    fields.forEach { (field, value) ->
        AuditValue(field, value)
        truncatedFieldLengths[field]?.let { fullLength ->
            Text(stringResource(R.string.image_task_audit_copy_truncated, fullLength),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun AuditValue(label: String, value: String) {
    Text(label, style = MaterialTheme.typography.labelMedium)
    Text(value, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun TaskPhases(task: ImageGenerationTask, now: Long) {
    val records = task.currentAttempt()?.phases.orEmpty()
    val displayed = records.map { it.phase to it } + task.visiblePhases()
        .filter { phase -> records.none { it.phase == phase } }.map { it to null }
    Column(verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
        Text(stringResource(R.string.image_task_stage_records), style = MaterialTheme.typography.titleSmall)
        if (displayed.isEmpty()) Text(stringResource(R.string.image_task_unrecorded),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        displayed.forEachIndexed { index, (phase, phaseRecord) ->
            val last = index == records.lastIndex
            val status = when {
                phaseRecord == null && (task.status == GenerationSlotStatus.Failed || task.status == GenerationSlotStatus.Cancelled) -> R.string.image_task_phase_not_reached
                phaseRecord == null -> R.string.image_task_waiting
                last && task.status == GenerationSlotStatus.Failed -> R.string.image_task_failed
                last && task.status == GenerationSlotStatus.Cancelled -> R.string.image_task_cancelled
                phaseRecord.endedAt != null -> R.string.image_task_phase_finished
                task.active -> R.string.image_task_running
                else -> R.string.image_task_unrecorded
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(phase.labelResource()), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Column(horizontalAlignment = Alignment.End) {
                    Text(stringResource(status), style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    phaseRecord?.let {
                        val end = it.endedAt ?: task.currentAttempt()?.endedAt ?: now.takeIf { task.active }
                        val clock = DateFormat.getTimeInstance(DateFormat.MEDIUM)
                        Text(listOfNotNull(clock.format(Date(it.startedAt)), it.endedAt?.let { stamp -> clock.format(Date(stamp)) })
                            .joinToString(" – "), style = MaterialTheme.typography.labelSmall)
                        Text(if (end != null) elapsedText(it.startedAt, end) else stringResource(R.string.image_task_unrecorded),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("image-task-phase-elapsed-$index"))
                    }
                }
            }
            HorizontalDivider()
        }
    }
}

@Composable
private fun TaskHistory(attempts: List<ImageGenerationAttempt>, taskId: String) {
    TaskDisclosure(stringResource(R.string.image_task_previous_errors, attempts.size), "image-task-history-toggle", taskId) {
        Text(stringResource(R.string.image_task_history_explanation), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        attempts.forEach { attempt ->
            Text(DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date(attempt.startedAt)),
                style = MaterialTheme.typography.labelMedium)
            attempt.phases.lastOrNull()?.phase?.let { phase -> Text(stringResource(phase.labelResource()),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Text(failureText(attempt).ifBlank { stringResource(R.string.image_task_no_error_record) }, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag("image-task-history-error"))
        }
    }
}

@Composable
private fun failureText(attempt: ImageGenerationAttempt?, fallback: String = ""): String =
    attempt?.error?.takeIf(String::isNotBlank) ?: attempt?.failure?.let { failure ->
        stringResource(when (failure) {
            ImageGenerationFailure.NoCompatibleChannel -> R.string.image_dispatch_no_compatible_channel
            ImageGenerationFailure.ChannelUnavailable -> R.string.image_studio_generation_channel_unavailable
            ImageGenerationFailure.GenerationFailed -> R.string.image_studio_generation_all_failed
        })
    } ?: fallback

@Composable
internal fun TaskDisclosure(title: String, tag: String, resetKey: Any? = null, content: @Composable ColumnScope.() -> Unit) {
    var expanded by remember(resetKey) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(tag).clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Icon(if (expanded) Icons.Outlined.ExpandMore else Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                stringResource(if (expanded) R.string.image_task_collapse else R.string.image_task_expand), Modifier.size(20.dp))
        }
        if (expanded) content()
        HorizontalDivider()
    }
}

private fun ImageGenerationTask.currentAttempt(): ImageGenerationAttempt? =
    trace.current.takeUnless { status == GenerationSlotStatus.Pending }

@Composable
private fun DetailValue(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.m)) {
        Text(label, Modifier.width(72.dp), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall)
    }
}

internal fun elapsedText(start: Long, end: Long): String {
    val seconds = (end - start).coerceAtLeast(0) / 1_000
    return if (seconds < 3_600) "%02d:%02d".format(seconds / 60, seconds % 60)
    else "%d:%02d:%02d".format(seconds / 3_600, seconds / 60 % 60, seconds % 60)
}
