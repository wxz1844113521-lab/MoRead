package com.mozhi.reader.ai.media

import kotlinx.serialization.Serializable

/** Sources describe observable inputs and decisions, never an invented influence percentage. */
@Serializable
enum class ImageEvidenceKind { Passage, ModelShot, Character, Style, FixedPositive, Negative, Macro, Channel, Conversion, ExactRequest }
@Serializable
enum class ImageEvidenceStatus { Applied, Skipped, Unknown }
@Serializable
data class ImageGenerationEvidence(val kind: ImageEvidenceKind, val source: String, val value: String = "",
    val status: ImageEvidenceStatus = ImageEvidenceStatus.Applied, val reason: String = "")

internal fun requestEvidence(recipe: ImageRecipe, conversion: Boolean, prompt: String) = recipe.evidence + listOf(
    ImageGenerationEvidence(ImageEvidenceKind.ExactRequest, "recipe", status = if (recipe.exactRequest)
        ImageEvidenceStatus.Applied else ImageEvidenceStatus.Skipped, reason = if (recipe.exactRequest) "frozen-request" else "planned-request"),
    ImageGenerationEvidence(ImageEvidenceKind.Conversion, "preset", status = if (conversion)
        ImageEvidenceStatus.Applied else ImageEvidenceStatus.Skipped, reason = if (conversion) "model-conversion" else "not-required"),
    ImageGenerationEvidence(ImageEvidenceKind.Macro, "request", status = if (!recipe.exactRequest && '$' in prompt)
        ImageEvidenceStatus.Unknown else ImageEvidenceStatus.Skipped, reason = if (recipe.exactRequest) "frozen-request"
        else if ('$' !in prompt) "not-referenced" else "see-final-request"))
