package com.mozhi.reader.ai.client

import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImagePromptQuality
import com.mozhi.reader.ai.media.RecipeGenerationParameters
import com.mozhi.reader.ai.media.ReferenceKind
import com.mozhi.reader.ai.media.SlotCenter
import java.util.Base64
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
        tagHintQt: Int?,
        characterNegativePrompts: List<String> = emptyList()
    ): LinkedHashMap<String, JsonElement> {
        val hasCoords = characterCenters.any { it.isNotEmpty() }
        val fields = linkedMapOf<String, JsonElement>(
            "params_version" to JsonPrimitive(paramsVersion)
        )
        if (tagHintQt != null) fields["tag_hint_qt"] = JsonPrimitive(tagHintQt)
        fun centersJson(index: Int): JsonArray = JsonArray(
            characterCenters.getOrNull(index).orEmpty().map { pt ->
                val c = NovelAiPromptGuard.clampCenter(pt)
                JsonObject(mapOf("x" to JsonPrimitive(c.x), "y" to JsonPrimitive(c.y)))
            }
        )
        fields["v4_prompt"] = JsonObject(
            mapOf(
                "caption" to JsonObject(
                    mapOf(
                        "base_caption" to JsonPrimitive(prompt),
                        "char_captions" to JsonArray(characterPrompts.mapIndexed { index, character ->
                            JsonObject(
                                mapOf(
                                    "char_caption" to JsonPrimitive(character),
                                    "centers" to centersJson(index)
                                )
                            )
                        })
                    )
                ),
                "use_coords" to JsonPrimitive(hasCoords),
                "use_order" to JsonPrimitive(true)
            )
        )
        val charNegativeCaptions = if (characterPrompts.isNotEmpty() && characterNegativePrompts.any { it.isNotBlank() }) {
            characterPrompts.indices.map { index ->
                JsonObject(
                    mapOf(
                        "char_caption" to JsonPrimitive(characterNegativePrompts.getOrElse(index) { "" }),
                        "centers" to centersJson(index)
                    )
                )
            }
        } else {
            emptyList()
        }
        fields["v4_negative_prompt"] = JsonObject(
            mapOf(
                "caption" to JsonObject(
                    mapOf(
                        "base_caption" to JsonPrimitive(negative),
                        "char_captions" to JsonArray(charNegativeCaptions)
                    )
                ),
                "legacy_uc" to JsonPrimitive(false)
            )
        )
        return fields
    }

    fun vibeTransferFields(
        vibeTransfers: List<VibeTransferInput>,
        capabilities: ImageCapabilities,
        freeTierOnly: Boolean,
        hasCharRefs: Boolean,
        hasStyleRefs: Boolean
    ): LinkedHashMap<String, JsonElement> {
        val effective = if (freeTierOnly) vibeTransfers.take(NovelAiPromptGuard.FREE_TIER_MAX_VIBES) else vibeTransfers
        if (effective.isEmpty()) return linkedMapOf()
        require(capabilities.vibe) { "当前 NovelAI 模型或渠道不支持 Vibe Transfer" }
        require(effective.size <= NovelAiImageClient.MAX_VIBE_TRANSFERS) {
            "Vibe Transfer 参考图最多 ${NovelAiImageClient.MAX_VIBE_TRANSFERS} 张"
        }
        require(effective.all { it.bytes.isNotEmpty() }) { "Vibe Transfer 参考图不能为空" }
        require(!hasCharRefs) { "角色参考不能与 Vibe 同时使用" }
        require(!hasStyleRefs) { "Vibe Transfer 不能与风格参考同时提交" }
        fun clampWeight(value: Float, fallback: Float): Float =
            if (value.isFinite()) value.coerceIn(0f, 1f) else fallback
        return linkedMapOf(
            "reference_image_multiple" to JsonArray(effective.map { JsonPrimitive(Base64.getEncoder().encodeToString(it.bytes)) }),
            "reference_information_extracted_multiple" to JsonArray(effective.map { JsonPrimitive(clampWeight(it.informationExtracted, 1f)) }),
            "reference_strength_multiple" to JsonArray(effective.map { JsonPrimitive(clampWeight(it.referenceStrength, 0.6f)) })
        )
    }
}