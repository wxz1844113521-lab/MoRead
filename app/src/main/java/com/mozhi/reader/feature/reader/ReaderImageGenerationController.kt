package com.mozhi.reader.feature.reader

import androidx.annotation.StringRes
import com.mozhi.reader.R
import com.mozhi.reader.ai.client.AiClientException
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.ai.media.ImageGenerationPhase
import com.mozhi.reader.ai.media.ImageGenerationTrace
import com.mozhi.reader.ai.media.withImageGenerationObserver
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.i18n.UiText
import com.mozhi.reader.feature.illustration.GenerationProgress
import com.mozhi.reader.feature.illustration.ImageGenerationStateMachine
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** Executes the existing reader image flow, independently from speech jobs. */
internal class ReaderImageGenerationController(
    private val media: AiMediaGenerationService,
    private val state: MutableStateFlow<SelectionMediaUiState>,
    private val scope: CoroutineScope,
    private val stopAudio: () -> Unit,
    private val timeoutMs: Long = 180_000L,
    private val emit: suspend (UiText) -> Unit
) {
    private var imageJob: Job? = null
    private var keepJob: Job? = null
    private var epoch = 0L

    fun generate(generation: SelectionImageGeneration, prompt: String) =
        launchGeneration(generation, prompt, keepPreview = false)

    fun retry() {
        val generation = state.value.imageGeneration ?: return
        if (state.value.isImageWorking) return
        launchGeneration(generation, generation.basePrompt, keepPreview = true)
    }

    fun regenerate() {
        val original = state.value.imageGeneration ?: return
        if (state.value.isImageWorking) return
        val fresh = original.copy(effectiveSize = null, frozenRecipe = null, resolved = null,
            inputImagePath = null, imageEditAdvice = "", redrawStrength = null)
        launchGeneration(fresh, original.sourceText.ifBlank { original.basePrompt }, keepPreview = true)
    }

    fun reroll(prompt: String, improvement: String, imageToImage: Boolean, strength: Float? = null) {
        val generation = state.value.imageGeneration ?: return
        val source = state.value.imagePath ?: generation.inputImagePath
        val requested = generation.copy(
            effectiveSize = null, frozenRecipe = generation.frozenRecipe?.copy(promptOverride = prompt.trim(), exactRequest = true, editSourceVersion = null),
            redrawStrength = strength, resolved = generation.resolved, inputImagePath = source.takeIf { imageToImage },
            imageEditAdvice = improvement.takeIf { imageToImage }.orEmpty()
        )
        launchGeneration(requested, prompt.trim().ifBlank { generation.basePrompt }, keepPreview = true,
            revisionAdvice = improvement.takeUnless { imageToImage }.orEmpty())
    }

    private fun launchGeneration(
        requested: SelectionImageGeneration,
        prompt: String,
        keepPreview: Boolean,
        revisionAdvice: String = ""
    ) {
        cancel()
        keepJob?.cancel()
        val request = ++epoch
        stopAudio()
        val previous = state.value
        val oldTrace = if (keepPreview) previous.imageProgress.preparationTrace else ImageGenerationTrace()
        val progress = ImageGenerationStateMachine.phase(
            GenerationProgress(preparationTrace = oldTrace.start()), null, ImageGenerationPhase.Preparing)
        state.value = previous.copy(
            status = UiText.of(if (revisionAdvice.isBlank()) R.string.reader_image_preparing else R.string.image_edit_prompt_working),
            isWorking = true, isImageWorking = true,
            imagePath = previous.imagePath.takeIf { keepPreview },
            imagePrompt = previous.imagePrompt.takeIf { keepPreview },
            imageGeneration = requested, imageRevisionAdvice = revisionAdvice.ifBlank { requested.imageEditAdvice },
            supportsImageToImage = false, imageProgress = progress
        )
        imageJob = scope.launch(start = CoroutineStart.LAZY) {
            execute(request, requested, prompt, revisionAdvice, previous.imageCandidate)
        }.also { it.start() }
    }

    private suspend fun execute(
        request: Long,
        requested: SelectionImageGeneration,
        prompt: String,
        revisionAdvice: String,
        previousCandidate: IllustrationEntity?
    ) {
        var produced: IllustrationEntity? = null
        try {
            val completed = withTimeout(timeoutMs) {
                val revised = if (revisionAdvice.isBlank()) prompt else media.revisePrompt(prompt, revisionAdvice)
                currentCoroutineContext().ensureActive()
                if (epoch != request) throw CancellationException()
                val generation = requested.copy(basePrompt = revised, frozenRecipe = requested.frozenRecipe?.let {
                    if (revisionAdvice.isBlank()) it else it.copy(promptOverride = revised) })
                state.value = state.value.copy(imageGeneration = generation, imagePrompt = revised)
                val supported = requested.resolved?.client?.capabilities ?: media.readerImageCapabilities()
                currentCoroutineContext().ensureActive()
                if (epoch != request) throw CancellationException()
                state.value = state.value.copy(supportsImageToImage = supported.imageToImage, supportsRedrawStrength = supported.supportsRedrawStrength)
                val billing = media.authorizeImageRequest(requestedSize = generation.effectiveSize, automation = false,
                    resolved = generation.resolved)
                currentCoroutineContext().ensureActive()
                if (epoch != request) throw CancellationException()
                state.value = state.value.copy(status = UiText.of(R.string.reader_image_generating))
                val illustration = withImageGenerationObserver({ event ->
                    if (epoch == request && state.value.isImageWorking) {
                        val frozen = if (event is com.mozhi.reader.ai.media.ImageGenerationEvent.Request)
                            generation.copy(basePrompt = event.audit.prompt, frozenRecipe = event.frozenRecipe,
                                resolved = event.resolved, imageEditAdvice = "") else state.value.imageGeneration
                        state.value = state.value.copy(imageGeneration = frozen, imageProgress =
                            ImageGenerationStateMachine.record(state.value.imageProgress, null, event))
                    }
                }) {
                    media.generateIllustration(
                        bookId = generation.bookId, chapterIndex = generation.chapterIndex,
                        charOffset = generation.charOffset, sourceText = generation.sourceText,
                        prompt = revised, personaId = null, textAnchorJson = generation.textAnchorJson,
                        size = billing.effectiveSize, persist = false, recipe = generation.frozenRecipe,
                        resolvedClient = generation.resolved,
                        inputImagePath = generation.inputImagePath, imageEditAdvice = generation.imageEditAdvice, redrawStrength = generation.redrawStrength
                    ).also { produced = it }
                }
                illustration to (state.value.imageGeneration ?: generation).copy(effectiveSize = billing.effectiveSize)
            }
            currentCoroutineContext().ensureActive()
            if (epoch != request) throw CancellationException()
            val (illustration, generation) = completed
            state.value = state.value.copy(
                status = null, isWorking = false, isImageWorking = false,
                imagePath = illustration.imagePath, imagePrompt = illustration.prompt, imageCandidate = illustration,
                imageGeneration = generation,
                imageProgress = ImageGenerationStateMachine.finished(
                    ImageGenerationStateMachine.finishTrace(state.value.imageProgress, null))
            )
            produced = null
            if (previousCandidate != null && previousCandidate.imagePath != illustration.imagePath) discard(previousCandidate)
        } catch (timeout: TimeoutCancellationException) {
            fail(request, timeout, UiText.of(R.string.reader_image_timeout))
        } catch (cancelled: CancellationException) {
            if (epoch == request) finishCancelled()
            throw cancelled
        } catch (error: Throwable) {
            val message = error.userMessage(R.string.reader_image_generate_failed)
            fail(request, error, message)
        } finally {
            produced?.let { discard(it) }
            if (epoch == request) imageJob = null
        }
    }

    private suspend fun fail(request: Long, error: Throwable, message: UiText) {
        if (epoch != request) return
        state.value = state.value.copy(
            status = message, isWorking = false, isImageWorking = false,
            imageProgress = ImageGenerationStateMachine.finished(ImageGenerationStateMachine.finishTrace(
                state.value.imageProgress, null, error.message ?: error.javaClass.simpleName))
        )
        emit(message)
    }

    private fun finishCancelled() {
        state.value = state.value.copy(
            status = null, isWorking = false, isImageWorking = false,
            imageProgress = ImageGenerationStateMachine.finished(
                ImageGenerationStateMachine.finishTrace(state.value.imageProgress, null, cancelled = true))
        )
    }

    fun cancel(): Boolean {
        val running = imageJob?.takeIf { it.isActive } ?: return false
        val wasWorking = state.value.isImageWorking
        epoch++
        if (wasWorking) finishCancelled()
        imageJob = null
        running.cancel()
        return wasWorking
    }

    fun showSaved(image: IllustrationEntity) {
        val path = image.imagePath
        if (!File(path).isFile) {
            scope.launch { emit(UiText.of(R.string.reader_image_missing)) }
            return
        }
        val imageWasWorking = state.value.isImageWorking || keepJob?.isActive == true
        cancel()
        keepJob?.cancel()
        keepJob = null
        val request = ++epoch
        discardCurrentCandidate()
        state.value = state.value.copy(
            status = null, isWorking = state.value.isWorking && !imageWasWorking, isImageWorking = false,
            imagePath = path, imagePrompt = image.prompt, imageRevisionAdvice = "",
            imageGeneration = SelectionImageGeneration.fromSavedIllustration(image),
            imageCandidate = null, supportsImageToImage = false, imageProgress = GenerationProgress()
        )
        scope.launch {
            val supported = media.readerImageCapabilities()
            if (epoch == request && state.value.imagePath == path) state.value = state.value.copy(supportsImageToImage = supported.imageToImage, supportsRedrawStrength = supported.supportsRedrawStrength)
        }
    }

    fun keep() {
        val candidate = state.value.imageCandidate ?: return
        if (state.value.isImageWorking || keepJob?.isActive == true) return
        val request = epoch
        keepJob = scope.launch(start = CoroutineStart.LAZY) {
            state.value = state.value.copy(status = UiText.of(R.string.reader_image_keeping), isWorking = true)
            try {
                val saved = media.keepSelectionIllustration(candidate)
                if (epoch != request) return@launch
                state.value = state.value.copy(
                    status = null, isWorking = false, imagePath = saved.imagePath, imagePrompt = saved.prompt,
                    imageGeneration = null, imageCandidate = null, imageRevisionAdvice = "", imageProgress = GenerationProgress()
                )
                emit(UiText.of(R.string.reader_image_kept))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (epoch != request) return@launch
                val warning = error.userMessage(R.string.reader_image_keep_failed)
                state.value = state.value.copy(status = warning, isWorking = false)
                emit(warning)
            } finally {
                if (epoch == request) keepJob = null
            }
        }.also { it.start() }
    }

    fun dismiss() {
        val imageWasWorking = state.value.isImageWorking || keepJob?.isActive == true
        cancel()
        epoch++
        keepJob?.cancel()
        keepJob = null
        discardCurrentCandidate()
        state.value = state.value.copy(
            status = null, isWorking = state.value.isWorking && !imageWasWorking, isImageWorking = false,
            imagePath = null, imagePrompt = null, imageGeneration = null, imageCandidate = null, imageRevisionAdvice = "",
            supportsImageToImage = false, imageProgress = GenerationProgress()
        )
    }

    private fun discardCurrentCandidate() {
        val candidate = state.value.imageCandidate ?: return
        scope.launch { discard(candidate) }
    }

    private suspend fun discard(candidate: IllustrationEntity) = withContext(NonCancellable) {
        runCatching { media.discardSelectionCandidate(candidate.bookId, candidate.imagePath) }
        Unit
    }

    private fun Throwable.userMessage(@StringRes fallback: Int): UiText = when (this) {
        is AiClientException, is IllegalArgumentException -> message?.let(UiText::raw) ?: UiText.of(fallback)
        else -> UiText.of(fallback, message ?: javaClass.simpleName)
    }

    fun close() {
        cancel()
        epoch++
        imageJob?.cancel()
        keepJob?.cancel()
    }
}
