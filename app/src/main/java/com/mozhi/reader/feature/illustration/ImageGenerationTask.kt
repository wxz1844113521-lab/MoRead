package com.mozhi.reader.feature.illustration

import com.mozhi.reader.ai.media.ImageGenerationPhase
import com.mozhi.reader.ai.media.ImageGenerationTrace

/** Read-only presentation of existing slot state and its recorded attempts. */
data class ImageGenerationTask(
    val id: String,
    val status: GenerationSlotStatus,
    val trace: ImageGenerationTrace,
    val prompt: String = "",
    val advice: String = "",
    val sourceImagePath: String? = null,
    val resultImagePath: String? = null,
    val error: String = "",
    val channel: String = "",
    val model: String = "",
    val savedAudit: com.mozhi.reader.ai.media.ImageRequestAudit? = null
)

internal fun GenerationProgress.imageGenerationTasks(
    busy: Boolean,
    prompt: String = "",
    advice: String = "",
    sourceImagePath: String? = null,
    resultImagePath: String? = null,
    error: String = "",
    channel: String = ""
): List<ImageGenerationTask> {
    if (slots.isNotEmpty()) return slots.map { slot ->
        val trace = preparationTrace.mergedWith(slot.trace)
        ImageGenerationTask(
            id = slot.index.toString(), status = slot.status, trace = trace,
            prompt = slot.candidate?.prompt ?: prompt.ifBlank { slot.recipe.promptOverride },
            advice = advice, sourceImagePath = sourceImagePath,
            resultImagePath = slot.candidate?.imagePath ?: resultImagePath.takeIf { slots.size == 1 },
            error = slot.error.ifBlank { error.takeIf { slot.status == GenerationSlotStatus.Failed }.orEmpty() },
            channel = slot.channelName.ifBlank { channel }
        )
    }
    val attempt = preparationTrace.current
    if (!busy && attempt == null && resultImagePath == null && error.isBlank()) return emptyList()
    val status = when {
        busy -> GenerationSlotStatus.Running
        error.isNotBlank() || !attempt?.error.isNullOrBlank() || attempt?.failure != null -> GenerationSlotStatus.Failed
        attempt?.cancelled == true -> GenerationSlotStatus.Cancelled
        else -> GenerationSlotStatus.Succeeded
    }
    return listOf(ImageGenerationTask("preparing", status, preparationTrace, prompt, advice,
        sourceImagePath, resultImagePath, error, channel))
}

internal val ImageGenerationTask.active: Boolean
    get() = status == GenerationSlotStatus.Running

internal fun ImageGenerationTask.visiblePhases(): List<ImageGenerationPhase> {
    if (status == GenerationSlotStatus.Pending) return emptyList()
    val recorded = trace.current?.phases.orEmpty().map { it.phase }.distinct()
    if (recorded.isEmpty()) return emptyList()
    return if (active || ImageGenerationPhase.Requesting in recorded) ImageGenerationPhase.entries.filter {
        it in recorded || it != ImageGenerationPhase.Preparing
    } else recorded
}
