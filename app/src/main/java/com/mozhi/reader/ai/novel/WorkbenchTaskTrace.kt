package com.mozhi.reader.ai.novel

import com.mozhi.reader.ai.media.ImageGenerationTrace
import com.mozhi.reader.ai.media.ImageRecipeCodec
import com.mozhi.reader.core.database.entity.NovelWorkbenchTaskEntity
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement

/** Trace-only JSON preserves legacy automatic requests without inventing a frozen route. */
internal fun NovelWorkbenchTaskEntity.generationTrace(): ImageGenerationTrace = runCatching {
    val value = (ImageRecipeCodec.json.parseToJsonElement(requestSnapshotJson) as JsonObject)["trace"]
        ?: return@runCatching ImageGenerationTrace()
    ImageRecipeCodec.json.decodeFromJsonElement(ImageGenerationTrace.serializer(), value)
}.getOrDefault(ImageGenerationTrace())

internal fun NovelWorkbenchTaskEntity.withGenerationTrace(trace: ImageGenerationTrace): NovelWorkbenchTaskEntity {
    val fields = runCatching { ImageRecipeCodec.json.parseToJsonElement(requestSnapshotJson) as JsonObject }
        .getOrNull().orEmpty()
    val value = ImageRecipeCodec.json.encodeToJsonElement(ImageGenerationTrace.serializer(), trace)
    return copy(requestSnapshotJson = JsonObject(fields + ("trace" to value)).toString())
}

internal fun NovelWorkbenchTaskEntity.hasFrozenGenerationRequest(): Boolean = requestSnapshotJson.isNotBlank() &&
    runCatching {
        val value = ImageRecipeCodec.json.parseToJsonElement(requestSnapshotJson) as JsonObject
        value.keys != setOf("trace")
    }.getOrDefault(true)

/** The process death time is unknown: preserve observed times, do not fabricate an end time. */
internal fun NovelWorkbenchTaskEntity.interruptedGenerationTrace(error: String): NovelWorkbenchTaskEntity {
    val trace = generationTrace()
    val attempt = trace.current ?: return this
    return withGenerationTrace(trace.copy(attempts = trace.attempts.dropLast(1) + attempt.copy(
        error = attempt.error.ifBlank { error }
    )))
}
