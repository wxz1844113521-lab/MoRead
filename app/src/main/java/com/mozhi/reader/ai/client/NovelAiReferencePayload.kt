package com.mozhi.reader.ai.client

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.Base64

/**
 * Builds NovelAI Precise Reference fields for character references. V4.5 keeps its original
 * 0..1 strength / fidelity values and "character" caption; V5 maps strength to 1..5, zeroes
 * secondary strength and uses the V5 any-outfit caption.
 */
internal fun novelAiCharacterReferenceParameters(
    characterRefs: List<ImageReferenceInput>,
    isV5: Boolean
): LinkedHashMap<String, JsonElement> {
    val caption = if (isV5) NovelAiV5ReferenceScaler.v5ReferenceCaption("character&style") else "character"
    return linkedMapOf(
        "director_reference_images" to JsonArray(characterRefs.map { reference ->
            val bytes = if (isV5) NovelAiV5ReferenceScaler.scaleForV5(reference.bytes) else reference.bytes
            JsonPrimitive(Base64.getEncoder().encodeToString(bytes))
        }),
        "director_reference_descriptions" to JsonArray(characterRefs.map {
            JsonObject(
                mapOf(
                    "caption" to JsonObject(
                        mapOf(
                            "base_caption" to JsonPrimitive(caption),
                            "char_captions" to JsonArray(emptyList())
                        )
                    )
                )
            )
        }),
        "director_reference_information_extracted" to JsonArray(characterRefs.map { JsonPrimitive(1f) }),
        "director_reference_strength_values" to JsonArray(characterRefs.map {
            if (isV5) JsonPrimitive(NovelAiV5ReferenceScaler.mapV5Strength(it.spec.strength))
            else JsonPrimitive(it.spec.strength.coerceIn(0f, 1f))
        }),
        "director_reference_secondary_strength_values" to JsonArray(characterRefs.map {
            if (isV5) JsonPrimitive(0f) else JsonPrimitive(it.spec.fidelity.coerceIn(0f, 1f))
        })
    )
}