package com.mozhi.reader.feature.illustration

import com.mozhi.reader.R
import com.mozhi.reader.ai.media.*
import com.mozhi.reader.core.i18n.UiText
import com.mozhi.reader.core.library.randomImageSeed
import com.mozhi.reader.core.media.ImageApiSettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Runs the existing interactive slot flow and records its actual boundaries. */
internal class StudioGenerationRunner(
    private val state: MutableStateFlow<StudioState>,
    private val media: AiMediaGenerationService,
    private val settings: ImageApiSettingsStore,
    private val channels: ImageGenerationChannelResolver,
    private val buildRecipe: suspend () -> ImageRecipe,
    private val rememberPrompt: suspend (StudioState, ImageRecipe) -> Unit,
    private val onTaskStarted: (StudioState, ImageRecipe) -> Unit = { _, _ -> },
    private val onTaskFinished: () -> Unit = {}
) {
    suspend fun generate(reroll: Boolean) = execute {
        val preparation = ImageGenerationTrace().start().phase(ImageGenerationPhase.Preparing)
        state.update { it.copy(generationProgress = GenerationProgress(preparationTrace = preparation)) }
        val start = state.value
        var recipe = buildRecipe().copy(editSourceVersion = null)
        if (recipe.planStatus == ImagePlanStatus.DEGRADED_FALLBACK) state.update { it.copy(recipe = recipe) }
        if (recipe.planStatus == ImagePlanStatus.DEGRADED_FALLBACK) {
            failPreparation(UiText.of(R.string.image_planning_failed_body))
            return@execute
        }
        if (reroll && start.capabilities.seed) recipe = recipe.copy(seed = randomImageSeed())
        val dispatch = settings.currentGenerationDispatchSettings().normalized()
        val available = channels.resolve(dispatch,
            recipe.generationChannelRequirements().copy(imageToImage = start.imageToImage))
        if (available.isEmpty()) {
            failPreparation(UiText.of(R.string.image_dispatch_no_compatible_channel))
            return@execute
        }
        rememberPrompt(start, recipe)
        onTaskStarted(start, recipe)
        val variants = (0 until start.count).map { index ->
            recipe.copy(seed = recipe.seed?.let { (it + index) and 0xffffffffL })
        }
        state.update { it.copy(recipe = recipe, candidates = emptyList(), selectedCandidate = 0,
            generatedCount = 0, generationProgress = ImageGenerationStateMachine.prepare(variants)
                .copy(preparationTrace = preparation.finish())) }
        val concurrency = if (available.size > 1) dispatch.maxConcurrency.coerceAtMost(available.size) else 1
        val assigned = distributeAcrossChannels(variants.indices.toList(), available)
        val items = variants.indices.map { it to assigned[it] }
        dispatchGenerationSlots(items, concurrency,
            laneKey = { (_, channel) -> ImageGenerationLanes.identity(channel.resolved) }) { (index, channel) ->
            runSlot(start, index, channel)
        }
        finishBatch()
    }

    suspend fun retry(index: Int) = execute {
        val failed = state.value.generationProgress.slots.getOrNull(index) ?: return@execute
        val retrying = ImageGenerationStateMachine.retry(state.value.generationProgress, index) ?: return@execute
        state.update { it.copy(generationProgress = retrying) }
        try {
            val channel = failed.execution?.let { ImageGenerationChannel(failed.channelName, failed.presetId, it.resolved) }
                ?: channels.resolveOne(failed.presetId, failed.recipe.generationChannelRequirements())
            if (channel == null) {
                failSlot(index, UiText.of(R.string.image_studio_generation_channel_unavailable))
            } else runSlot(state.value, index, channel)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            failSlot(index, message(error))
        }
        finishBatch()
    }

    suspend fun revisePrompt() = execute {
        val start = state.value
        val prompt = start.promptOverride.takeIf(String::isNotBlank) ?: start.result?.prompt.orEmpty()
        if (prompt.isBlank() || start.revisionAdvice.isBlank()) {
            state.update { it.copy(error = UiText.of(if (prompt.isBlank()) R.string.image_studio_prompt_required
                else R.string.image_studio_revision_advice_required)) }
            return@execute
        }
        state.update { it.copy(generationProgress = GenerationProgress(preparationTrace =
            ImageGenerationTrace().start().phase(ImageGenerationPhase.Preparing))) }
        val revised = media.revisePrompt(prompt, start.revisionAdvice.trim(), start.recipe?.style ?: start.sessionStyle ?: start.style)
        state.update { it.copy(promptOverride = revised, promptDirty = true, imageToImage = false,
            generationProgress = ImageGenerationStateMachine.finishTrace(it.generationProgress, null)) }
    }

    private suspend fun runSlot(start: StudioState, index: Int, channel: ImageGenerationChannel) {
        state.update { it.copy(generationProgress = ImageGenerationStateMachine.requesting(
            it.generationProgress, index, GenerationStage.Preparing)) }
        try {
            val slot = state.value.generationProgress.slots.first { it.index == index }
            val context = slot.execution ?: StudioSlotExecution(start.bookId, start.chapterIndex, start.charOffset,
                start.source, start.anchor, start.inputImagePath.takeIf { start.imageToImage }, start.revisionAdvice,
                channel.resolved)
            val resolved = context.resolved
            state.update { it.copy(generationProgress = it.generationProgress.copy(slots = it.generationProgress.slots.map { current ->
                if (current.index == index) current.copy(execution = context) else current })) }
            state.update { it.copy(generationProgress = ImageGenerationStateMachine.bindChannel(
                it.generationProgress, index, resolved.presetId, channel.name, resolved.label)) }
            val billing = media.authorizeImageRequest(slot.recipe.size, automation = false, resolved = resolved)
            val recipe = if (billing.effectiveSize.isBlank()) slot.recipe else slot.recipe.copy(size = billing.effectiveSize)
            val result = withImageGenerationObserver({ event -> state.update {
                val progress = ImageGenerationStateMachine.record(it.generationProgress, index, event)
                it.copy(generationProgress = if (event !is ImageGenerationEvent.Request) progress else progress.copy(
                    slots = progress.slots.map { current -> if (current.index != index) current else current.copy(
                        recipe = event.frozenRecipe ?: recipe.copy(promptOverride = event.audit.prompt, frozenCharacterPrompts = event.audit.characterPrompts,
                            style = recipe.style.copy(negative = event.audit.negative), exactRequest = true),
                        execution = context.copy(advice = "", resolved = event.resolved ?: context.resolved)) }))
            } }) {
                media.generateIllustration(context.bookId, context.chapterIndex, context.charOffset, context.source,
                    recipe.shot.text().ifBlank { context.source }, null, context.anchor, persist = false,
                    recipe = recipe, resolvedClient = resolved,
                    inputImagePath = context.inputImagePath,
                    imageEditAdvice = context.advice.takeIf { context.inputImagePath != null }.orEmpty(),
                    beforePersist = { state.update { it.copy(generationProgress =
                        ImageGenerationStateMachine.persisted(it.generationProgress, index)) } })
            }
            state.update {
                val progress = ImageGenerationStateMachine.succeeded(it.generationProgress, index, result)
                val candidates = progress.slots.mapNotNull { slot -> slot.candidate }
                val selected = candidates.indexOfFirst { candidate -> candidate.imagePath == it.result?.imagePath }
                it.copy(generationProgress = progress, candidates = candidates, generatedCount = progress.succeeded,
                    selectedCandidate = selected.coerceAtLeast(0))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            // Record this slot immediately; other concurrent requests continue unchanged.
            failSlot(index, message(error))
        }
    }

    private fun failSlot(index: Int, message: UiText) {
        state.update { it.copy(error = message, generationProgress = ImageGenerationStateMachine.failed(
            it.generationProgress, index, (message as? UiText.Raw)?.value.orEmpty(), message.failure())) }
    }

    private fun failPreparation(message: UiText) {
        state.update { it.copy(error = message, generationProgress = ImageGenerationStateMachine.finishTrace(
            it.generationProgress, null, (message as? UiText.Raw)?.value.orEmpty(), failure = message.failure())) }
    }

    private fun finishBatch() {
        onTaskFinished()
        state.update {
            val progress = ImageGenerationStateMachine.finished(it.generationProgress)
            it.copy(generationProgress = progress, generatedCount = progress.succeeded,
                candidates = progress.slots.mapNotNull { slot -> slot.candidate })
        }
    }

    private suspend fun execute(block: suspend () -> Unit) {
        state.update { it.copy(busy = true, error = null) }
        try {
            block()
        } catch (cancelled: CancellationException) {
            state.update { it.copy(generationProgress = ImageGenerationStateMachine.cancelUnfinished(it.generationProgress)) }
            throw cancelled
        } catch (error: Exception) {
            val message = message(error)
            if (state.value.generationProgress.slots.isEmpty()) failPreparation(message)
            else state.update {
                var progress = it.generationProgress
                progress.slots.filter { slot -> slot.status == GenerationSlotStatus.Pending || slot.status == GenerationSlotStatus.Running }
                    .forEach { slot -> progress = ImageGenerationStateMachine.failed(progress, slot.index,
                        (message as? UiText.Raw)?.value.orEmpty(), message.failure()) }
                it.copy(error = message, generationProgress = ImageGenerationStateMachine.finished(progress))
            }
        } finally {
            state.update { it.copy(busy = false) }
        }
    }

    private fun message(error: Exception): UiText = error.message?.takeIf(String::isNotBlank)?.let(UiText::raw)
        ?: UiText.of(R.string.image_studio_generation_all_failed)

    private fun UiText.failure(): ImageGenerationFailure? = when ((this as? UiText.Resource)?.id) {
        R.string.image_dispatch_no_compatible_channel -> ImageGenerationFailure.NoCompatibleChannel
        R.string.image_studio_generation_channel_unavailable -> ImageGenerationFailure.ChannelUnavailable
        R.string.image_studio_generation_all_failed -> ImageGenerationFailure.GenerationFailed
        else -> null
    }
}
