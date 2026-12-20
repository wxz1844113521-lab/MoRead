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
    /** Actual field lengths whose diagnostic copy is capped to avoid oversized task records. */
    val wireTruncatedFieldLengths: Map<String, Int> = emptyMap(),
    /** Every provider serialization attempt, including explicit compatibility retries. */
    val wireAttempts: List<ImageWireAudit> = emptyList(),
    /** Pre-send diagnostics; unlike [wireFields], these are not provider payload previews. */
    val preparation: PromptPreparationReport? = null,
    val evidence: List<ImageGenerationEvidence> = emptyList(),
    val characterNegativePrompts: List<String> = emptyList()
)

/** A compact, non-sensitive account of how the source became the submitted prompt. */
@Serializable
data class PromptPreparationReport(
    val sourceLength: Int,
    val plannerInputLimit: Int? = null,
    /** Characters of the (macro-expanded) source actually sent to the scene planner. */
    val plannerInputLength: Int = 0,
    /** Source characters covered by the bounded planner window; 0 for legacy records. */
    val plannerSourceCovered: Int = 0,
    /** Source characters omitted from the planner window when the passage exceeded budget. */
    val plannerSourceUncovered: Int = 0,
    /** Natural paragraphs included in the bounded planner window. */
    val plannerSourceSegments: Int = 0,
    /** True when the passage exceeded the planner budget and only a head+tail window was sent. */
    val plannerSourceCompressed: Boolean = false,
    val planStatus: ImagePlanStatus = ImagePlanStatus.READY,
    val planFailureReason: String = "",
    val promptLength: Int,
    val promptLimit: Int? = null,
    val negativeLength: Int,
    val negativeLimit: Int? = null,
    val characterPromptLengths: List<Int> = emptyList(),
    val characterPromptLimit: Int? = null,
    val limitsAreEstimates: Boolean = false,
    val macroResolved: Boolean = false,
    val translatedToEnglish: Boolean = false,
    val characterTrackSupported: Boolean = true,
    val referenceCount: Int = 0
) {
    val withinPromptBudget: Boolean get() = promptLimit?.let { promptLength <= it } != false
    val withinNegativeBudget: Boolean get() = negativeLimit?.let { negativeLength <= it } != false
    val withinCharacterBudget: Boolean get() =
        characterPromptLimit?.let { limit -> characterPromptLengths.all { it <= limit } } != false
}

@Serializable
data class ImageWireAudit(
    val provider: String,
    val fields: Map<String, String>,
    /** Full source length for any field whose stored diagnostic preview is truncated. */
    val truncatedFieldLengths: Map<String, Int> = emptyMap()
)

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
                wireFields = audit.fields.mapValues { (_, value) -> value.take(MAX_AUDIT_FIELD_CHARS) }.toMap(),
                wireTruncatedFieldLengths = audit.truncatedFieldLengths,
                wireAttempts = (attempt.requestAudit?.wireAttempts.orEmpty() + audit).takeLast(MAX_WIRE_ATTEMPTS)
            )))
    }

    internal companion object {
        const val MAX_AUDIT_FIELD_CHARS = 8_000
        const val MAX_WIRE_ATTEMPTS = 4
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
