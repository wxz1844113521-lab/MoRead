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
        characterNegativePrompts: List<String> = emptyList(),
        collapseSingleCharWithoutCoords: Boolean = false
    ): LinkedHashMap<String, JsonElement> {
        val normalizedBase = NovelAiPromptGuard.normalizePromptDelimiters(prompt)
        val normalizedNeg = NovelAiPromptGuard.normalizePromptDelimiters(negative)
        // Drop blank character captions while keeping centers/negatives aligned to avoid native 400s.
        val keptIndices = characterPrompts.indices.filter { characterPrompts[it].isNotBlank() }
        val keptCharacters = keptIndices.map { characterPrompts[it].trim() }
        val keptRawCenters = keptIndices.map { characterCenters.getOrNull(it).orEmpty() }
        val keptNegatives = keptIndices.map { characterNegativePrompts.getOrElse(it) { "" }.trim() }
        val hasCoords = keptRawCenters.any { it.isNotEmpty() }
        val shouldCollapseSingle = collapseSingleCharWithoutCoords &&
            keptCharacters.size == 1 &&
            !hasCoords &&
            keptNegatives.all { it.isBlank() }
        val finalBase = if (shouldCollapseSingle) {
            ImagePromptQuality.mergeUniqueTags(normalizedBase, keptCharacters.single())
        } else {
            normalizedBase
        }
        val finalCharacters = if (shouldCollapseSingle) emptyList() else keptCharacters
        val effectiveCenters = if (hasCoords && finalCharacters.isNotEmpty()) {
            resolveSafeCenters(finalCharacters.size, keptRawCenters)
        } else {
            emptyList()
        }
        val fields = linkedMapOf<String, JsonElement>(
            "params_version" to JsonPrimitive(paramsVersion)
        )
        if (tagHintQt != null) fields["tag_hint_qt"] = JsonPrimitive(tagHintQt)
        fun centersJson(index: Int): JsonArray = JsonArray(
            effectiveCenters.getOrNull(index).orEmpty().map { pt ->
                val c = NovelAiPromptGuard.clampCenter(pt)
                JsonObject(mapOf("x" to JsonPrimitive(c.x), "y" to JsonPrimitive(c.y)))
            }
        )
        fields["v4_prompt"] = JsonObject(
            mapOf(
                "caption" to JsonObject(
                    mapOf(
                        "base_caption" to JsonPrimitive(finalBase),
                        "char_captions" to JsonArray(finalCharacters.mapIndexed { index, character ->
                            JsonObject(
                                mapOf(
                                    "char_caption" to JsonPrimitive(character),
                                    "centers" to centersJson(index)
                                )
                            )
                        })
                    )
                ),
                "use_coords" to JsonPrimitive(hasCoords && finalCharacters.isNotEmpty()),
                "use_order" to JsonPrimitive(true)
            )
        )
        val charNegativeCaptions = if (finalCharacters.isNotEmpty() && keptNegatives.any { it.isNotBlank() }) {
            finalCharacters.indices.map { index ->
                JsonObject(
                    mapOf(
                        "char_caption" to JsonPrimitive(keptNegatives[index]),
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
                        "base_caption" to JsonPrimitive(normalizedNeg),
                        "char_captions" to JsonArray(charNegativeCaptions)
                    )
                ),
                "legacy_uc" to JsonPrimitive(false)
            )
        )
        return fields
    }

    private fun resolveSafeCenters(count: Int, raw: List<List<SlotCenter>>): List<List<SlotCenter>> {
        val defaults = ImagePromptQuality.defaultCentersFor(count)
        val clamped = (0 until count).map { idx ->
            raw.getOrNull(idx).orEmpty().map(NovelAiPromptGuard::clampCenter)
        }
        val anyMissing = clamped.any { it.isEmpty() }
        val firstPoints = clamped.mapIndexed { idx, list ->
            list.firstOrNull() ?: NovelAiPromptGuard.clampCenter(defaults.getOrElse(idx) { SlotCenter(0.5f, 0.5f) })
        }
        val collidingIndices = mutableSetOf<Int>()
        if (count >= 2) {
            for (i in firstPoints.indices) {
                for (j in i + 1 until firstPoints.size) {
                    if (kotlin.math.abs(firstPoints[i].x - firstPoints[j].x) < 0.01f &&
                        kotlin.math.abs(firstPoints[i].y - firstPoints[j].y) < 0.01f
                    ) {
                        collidingIndices += i
                        collidingIndices += j
                    }
                }
            }
        }
        return if (!anyMissing && collidingIndices.isEmpty()) {
            clamped
        } else {
            (0 until count).map { idx ->
                val baseDefault = NovelAiPromptGuard.clampCenter(defaults.getOrElse(idx) { SlotCenter(0.5f, 0.5f) })
                val existing = clamped[idx]
                if (existing.isNotEmpty() && idx !in collidingIndices) {
                    existing
                } else {
                    val keptY = existing.firstOrNull()?.y ?: baseDefault.y
                    listOf(NovelAiPromptGuard.clampCenter(SlotCenter(baseDefault.x, keptY)))
                }
            }
        }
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