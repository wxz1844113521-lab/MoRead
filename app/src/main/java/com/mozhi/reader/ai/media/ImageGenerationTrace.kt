package com.mozhi.reader.ai.media

import kotlinx.serialization.Serializable

/** A factual, append-only record of one or more generation attempts. */
@Serializable
enum class ImageGenerationPhase { Preparing, Requesting, Persisting }

/** Stable local failure codes are localized only when displayed. */
@Serializable
enum class ImageGenerationFailure { NoCompatibleChannel, ChannelUnavailable, GenerationFailed }

@Serializable
data class ImageGenerationPhaseRecord(
    val phase: ImageGenerationPhase,
    val startedAt: Long,
    val endedAt: Long? = null
)

@Serializable
data class ImageRequestAudit(
    val prompt: String,
    val negative: String,
    val characterPrompts: List<String> = emptyList(),
    val size: String? = null,
    val seed: Long? = null,
    val references: List<ImageReferenceAudit> = emptyList(),
    val imageToImageInput: Boolean = false,
    val serializedByProvider: Boolean = false,
    val wireProvider: String = "",
    val wireFields: Map<String, String> = emptyMap(),
    val evidence: List<ImageGenerationEvidence> = emptyList()
)

@Serializable
data class ImageWireAudit(val provider: String, val fields: Map<String, String>)

@Serializable
data class ImageReferenceAudit(val assetId: String, val kind: ReferenceKind, val strength: Float)

@Serializable
data class ImageGenerationAttempt(
    val startedAt: Long,
    val endedAt: Long? = null,
    val phases: List<ImageGenerationPhaseRecord> = emptyList(),
    val error: String = "",
    val cancelled: Boolean = false,
    val channel: String = "",
    val model: String = "",
    val failure: ImageGenerationFailure? = null,
    val requestAudit: ImageRequestAudit? = null
)

@Serializable
data class ImageGenerationTrace(val attempts: List<ImageGenerationAttempt> = emptyList()) {
    val current: ImageGenerationAttempt? get() = attempts.lastOrNull()

    fun start(now: Long = System.currentTimeMillis()): ImageGenerationTrace =
        copy(attempts = attempts + ImageGenerationAttempt(startedAt = now))

    fun phase(phase: ImageGenerationPhase, now: Long = System.currentTimeMillis()): ImageGenerationTrace {
        if (current?.endedAt != null) return start(now).phase(phase, now)
        val attempt = current ?: ImageGenerationAttempt(now)
        if (attempt.phases.lastOrNull()?.let { it.phase == phase && it.endedAt == null } == true) return this
        val closed = attempt.phases.map { record ->
            if (record.endedAt == null && record.phase != phase) record.copy(endedAt = now) else record
        }
        val next = attempt.copy(phases = closed + ImageGenerationPhaseRecord(phase, now))
        return copy(attempts = if (current == null) listOf(next) else attempts.dropLast(1) + next)
    }

    fun bindChannel(channel: String, model: String): ImageGenerationTrace {
        val attempt = current ?: return this
        return copy(attempts = attempts.dropLast(1) + attempt.copy(channel = channel, model = model))
    }

    fun requestAudit(audit: ImageRequestAudit): ImageGenerationTrace {
        val attempt = current ?: return this
        return copy(attempts = attempts.dropLast(1) + attempt.copy(requestAudit = audit))
    }

    fun wireAudit(audit: ImageWireAudit): ImageGenerationTrace {
        val attempt = current ?: return this
        return copy(attempts = attempts.dropLast(1) + attempt.copy(requestAudit =
            (attempt.requestAudit ?: ImageRequestAudit("", "")).copy(
                serializedByProvider = true,
                wireProvider = audit.provider.take(80),
                wireFields = audit.fields.mapValues { (_, value) -> value.take(8_000) }.toMap()
            )))
    }

    fun closePhase(now: Long = System.currentTimeMillis()): ImageGenerationTrace {
        val attempt = current ?: return this
        return copy(attempts = attempts.dropLast(1) + attempt.copy(phases = attempt.phases.map {
            if (it.endedAt == null) it.copy(endedAt = now) else it
        }))
    }

    fun finish(error: String = "", cancelled: Boolean = false, now: Long = System.currentTimeMillis(),
        failure: ImageGenerationFailure? = null): ImageGenerationTrace {
        val attempt = current ?: return this
        if (attempt.endedAt != null) return this
        val phases = attempt.phases.map { record ->
            if (record.endedAt == null) record.copy(endedAt = now) else record
        }
        return copy(attempts = attempts.dropLast(1) + attempt.copy(
            endedAt = now, phases = phases, error = error, cancelled = cancelled, failure = failure
        ))
    }

    /** Shared preparation belongs to the first slot attempt, never to its manual retries. */
    fun mergedWith(other: ImageGenerationTrace): ImageGenerationTrace {
        val left = current ?: return other
        val right = other.attempts.firstOrNull() ?: return this
        val first = right.copy(
            startedAt = minOf(left.startedAt, right.startedAt),
            phases = left.phases + right.phases,
            channel = right.channel.ifBlank { left.channel },
            model = right.model.ifBlank { left.model }
        )
        return ImageGenerationTrace(listOf(first) + other.attempts.drop(1))
    }
}
