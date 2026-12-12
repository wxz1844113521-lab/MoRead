package com.mozhi.reader.feature.illustration

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.ImageGenerationPhase
import com.mozhi.reader.ui.theme.MoReadSpacing
import com.mozhi.reader.ui.theme.moReadMetrics

@Composable
internal fun ImageGenerationTaskSummary(
    tasks: List<ImageGenerationTask>,
    onDetails: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    if (tasks.isEmpty()) return
    val current = tasks.firstOrNull { it.active } ?: tasks.firstOrNull {
        it.status == GenerationSlotStatus.Pending
    } ?: tasks.firstOrNull {
        it.status == GenerationSlotStatus.Failed
    } ?: tasks.first()
    val working = tasks.any { it.active }
    val waiting = tasks.any { it.status == GenerationSlotStatus.Pending }
    val unfinished = working || waiting
    val failed = tasks.any { it.status == GenerationSlotStatus.Failed }
    val succeeded = tasks.count { it.status == GenerationSlotStatus.Succeeded }
    Column(modifier.fillMaxWidth().testTag("image-task-summary")
        .clickable { onDetails(current.id) }, verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(when {
                working -> R.string.image_task_generating
                waiting -> R.string.image_task_waiting
                failed -> R.string.image_task_failed
                tasks.all { it.status == GenerationSlotStatus.Cancelled } -> R.string.image_task_cancelled
                else -> R.string.image_task_finished
            }), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                color = if (!unfinished && failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            TextButton(onClick = { onDetails(current.id) }) {
                Text(stringResource(if (!unfinished && failed) R.string.image_task_view_reason else R.string.image_task_view_details))
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(16.dp))
            }
        }
        if (tasks.size > 1) Text(stringResource(R.string.image_task_completed_count, succeeded, tasks.size),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("image-task-batch-count"))
        val phases = current.visiblePhases()
        if (phases.isNotEmpty()) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
            phases.forEach { phase ->
                val record = current.trace.current?.phases?.lastOrNull { it.phase == phase }
                val running = current.active && record != null && record.endedAt == null
                val complete = record?.endedAt != null && !((current.status == GenerationSlotStatus.Failed ||
                    current.status == GenerationSlotStatus.Cancelled) && current.trace.current?.phases?.lastOrNull()?.phase == phase)
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(MoReadSpacing.s)) {
                    SegmentLine(complete, running, Modifier.fillMaxWidth().testTag("image-task-segment-${phase.name}"))
                    Text(stringResource(phase.labelResource()), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
            }
        }
        val preview = current.sourceImagePath ?: current.resultImagePath
        if (preview != null) Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .testTag("image-task-image-entry").clickable { onDetails(current.id) },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.m)) {
            AsyncImage(preview, null, contentScale = ContentScale.Crop,
                modifier = Modifier.size(width = 64.dp, height = 44.dp).clip(moReadMetrics().fieldShape))
            Text(stringResource(if (current.sourceImagePath != null) R.string.image_task_source_image else R.string.image_task_result_image),
                Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SegmentLine(complete: Boolean, running: Boolean, modifier: Modifier) {
    val alpha = if (running) {
        val transition = rememberInfiniteTransition(label = "image-stage-pulse")
        val value by transition.animateFloat(.45f, .85f,
            infiniteRepeatable(tween(1_100), RepeatMode.Reverse), label = "image-stage-alpha")
        value
    } else 1f
    Box(modifier.height(5.dp).clip(CircleShape).background(when {
        complete -> MaterialTheme.colorScheme.primary
        running -> MaterialTheme.colorScheme.primary.copy(alpha = alpha)
        else -> MaterialTheme.colorScheme.onSurface.copy(alpha = .12f)
    }))
}

internal fun ImageGenerationPhase.labelResource(): Int = when (this) {
    ImageGenerationPhase.Preparing -> R.string.image_task_phase_preparing
    ImageGenerationPhase.Requesting -> R.string.image_task_phase_requesting
    ImageGenerationPhase.Persisting -> R.string.image_task_phase_persisting
}

internal fun GenerationSlotStatus.labelResource(): Int = when (this) {
    GenerationSlotStatus.Pending -> R.string.image_task_waiting
    GenerationSlotStatus.Running -> R.string.image_task_running
    GenerationSlotStatus.Succeeded -> R.string.image_task_finished
    GenerationSlotStatus.Failed -> R.string.image_task_failed
    GenerationSlotStatus.Cancelled -> R.string.image_task_cancelled
}
