package com.mozhi.reader.ai.media

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext

/** Observations travel with the existing coroutine, without changing request or retry semantics. */
sealed interface ImageGenerationEvent {
    data class Phase(val phase: ImageGenerationPhase) : ImageGenerationEvent
    data class Channel(val channel: String, val model: String) : ImageGenerationEvent
    /** Runtime execution context is never serialized into trace, logs or exports. */
    data class Request(val audit: ImageRequestAudit, val frozenRecipe: ImageRecipe? = null,
        val resolved: com.mozhi.reader.ai.client.ResolvedImageGeneration? = null) : ImageGenerationEvent
    data class Serialized(val audit: ImageWireAudit) : ImageGenerationEvent
}

private class ImageGenerationObserver(
    val onEvent: suspend (ImageGenerationEvent) -> Unit
) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<ImageGenerationObserver>
}

suspend fun <T> withImageGenerationObserver(
    onEvent: suspend (ImageGenerationEvent) -> Unit,
    block: suspend () -> T
): T = withContext(ImageGenerationObserver(onEvent)) { block() }

internal suspend fun observeImageGeneration(event: ImageGenerationEvent) {
    currentCoroutineContext()[ImageGenerationObserver]?.onEvent?.invoke(event)
}

/** Capture only the safe audit emitted by the provider, while keeping the task observer attached. */
internal suspend fun <T> captureImageWire(onWire: (ImageWireAudit) -> Unit, block: suspend () -> T): T {
    val parent = currentCoroutineContext()[ImageGenerationObserver]
    return withImageGenerationObserver({ event ->
        if (event is ImageGenerationEvent.Serialized) onWire(event.audit)
        parent?.onEvent?.invoke(event)
    }, block)
}

fun ImageGenerationTrace.record(event: ImageGenerationEvent): ImageGenerationTrace = when (event) {
    is ImageGenerationEvent.Phase -> phase(event.phase)
    is ImageGenerationEvent.Channel -> bindChannel(event.channel, event.model)
    is ImageGenerationEvent.Request -> requestAudit(event.audit)
    is ImageGenerationEvent.Serialized -> wireAudit(event.audit)
}
