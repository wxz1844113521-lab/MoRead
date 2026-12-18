package com.mozhi.reader.ai.client

import com.mozhi.reader.ai.media.SlotCenter
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Builds NovelAI v4/v5 structured prompt parameters (character captions and centers). */
internal object NovelAiPayloadSupport {
    fun structuredPromptFields(
        prompt: String,
        negative: String,
        characterPrompts: List<String>,
        characterCenters: List<List<SlotCenter>>,
        paramsVersion: Int,
        tagHintQt: Int?
    ): LinkedHashMap<String, JsonElement> {
        val hasCoords = characterCenters.any { it.isNotEmpty() }
        val fields = linkedMapOf<String, JsonElement>(
            "params_version" to JsonPrimitive(paramsVersion)
        )
        if (tagHintQt != null) fields["tag_hint_qt"] = JsonPrimitive(tagHintQt)
        fields["v4_prompt"] = JsonObject(
            mapOf(
                "caption" to JsonObject(
                    mapOf(
                        "base_caption" to JsonPrimitive(prompt),
                        "char_captions" to JsonArray(characterPrompts.mapIndexed { index, character ->
                            val centers = characterCenters.getOrNull(index).orEmpty().map { pt ->
                                val c = NovelAiPromptGuard.clampCenter(pt)
                                JsonObject(mapOf("x" to JsonPrimitive(c.x), "y" to JsonPrimitive(c.y)))
                            }
                            JsonObject(
                                mapOf(
                                    "char_caption" to JsonPrimitive(character),
                                    "centers" to JsonArray(centers)
                                )
                            )
                        })
                    )
                ),
                "use_coords" to JsonPrimitive(hasCoords),
                "use_order" to JsonPrimitive(true)
            )
        )
        fields["v4_negative_prompt"] = JsonObject(
            mapOf(
                "caption" to JsonObject(
                    mapOf(
                        "base_caption" to JsonPrimitive(negative),
                        "char_captions" to JsonArray(emptyList())
                    )
                )
            )
        )
        return fields
    }
}