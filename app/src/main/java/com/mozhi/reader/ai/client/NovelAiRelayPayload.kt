package com.mozhi.reader.ai.client

import com.mozhi.reader.ai.media.ImagePromptQuality
import com.mozhi.reader.ai.media.RecipeGenerationParameters
import java.util.Random
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Builds best-effort NovelAI relay request bodies.
 *
 * Five compatibility keys stay untouched for generic relays (`model`, `prompt`, `size`, `n`,
 * `response_format`). Extra NAI parameters are only added when non-empty / meaningful so strict
 * relays ignore them harmlessly while NAI-aware relays can honor them. `wireFields` captures them
 * verbatim from the serialized JSON.
 */
internal object NovelAiRelayPayload {
    const val DEFAULT_FREE_STEPS = 28

    fun build(
        model: String,
        prompt: String,
        negative: String,
        size: String,
        generation: RecipeGenerationParameters?,
        freeTierOnly: Boolean,
        seed: Long?,
        random: Random = Random(),
        defaultSteps: Int = 28,
        defaultScale: Float = 5f,
        defaultSampler: String = ""
    ): LinkedHashMap<String, JsonElement> {
        val requestedSteps = generation?.steps ?: defaultSteps
        val effectiveSteps = if (freeTierOnly) requestedSteps.coerceIn(1, DEFAULT_FREE_STEPS) else requestedSteps.coerceIn(1, 50)
        val effectiveScale = (generation?.scale ?: defaultScale).coerceIn(0f, 10f)
        val effectiveSampler = (generation?.sampler ?: defaultSampler).trim()
            .ifBlank { NovelAiImageClient.DEFAULT_SAMPLER }
        val effectiveSeed = (seed ?: random.nextInt(Int.MAX_VALUE)).toLong() and 0xffffffffL

        val cleanPrompt = NovelAiPromptGuard.normalizePromptDelimiters(prompt)
        val cleanNegative = NovelAiPromptGuard.normalizePromptDelimiters(negative)
        val fields = LinkedHashMap<String, JsonElement>()
        // Required compatibility keys (keep existing 5 keys unchanged for plain relays).
        fields["model"] = JsonPrimitive(model)
        fields["prompt"] = JsonPrimitive(cleanPrompt)
        fields["size"] = JsonPrimitive(size)
        fields["n"] = JsonPrimitive(1)
        fields["response_format"] = JsonPrimitive("b64_json")

        // Best-effort optional extensions: only written when non-empty / non-null.
        if (cleanNegative.isNotBlank()) fields["negative_prompt"] = JsonPrimitive(cleanNegative)
        if (effectiveSteps > 0) fields["steps"] = JsonPrimitive(effectiveSteps)
        if (effectiveScale.isFinite()) fields["scale"] = JsonPrimitive(effectiveScale)
        if (effectiveSampler.isNotBlank()) fields["sampler"] = JsonPrimitive(effectiveSampler)
        fields["seed"] = JsonPrimitive(effectiveSeed)
        fields["n_samples"] = JsonPrimitive(1)

        if (isV4FamilyModel(model) && cleanPrompt.isNotBlank()) {
            val structured = NovelAiPayloadSupport.structuredPromptFields(
                prompt = cleanPrompt,
                negative = cleanNegative,
                characterPrompts = emptyList(),
                characterCenters = emptyList(),
                paramsVersion = 3,
                tagHintQt = null
            )
            (structured["v4_prompt"] as? JsonObject)?.let { fields["v4_prompt"] = it }
            if (cleanNegative.isNotBlank()) {
                (structured["v4_negative_prompt"] as? JsonObject)?.let { fields["v4_negative_prompt"] = it }
            }
        }
        return fields
    }

    fun resolveNegative(
        requestNegative: String,
        clientNegativePrompt: String,
        exactPrompts: Boolean,
        modelFamilyIsV4: Boolean
    ): String {
        val clientDefault = if (clientNegativePrompt.isBlank()) {
            if (modelFamilyIsV4) NovelAiImageClient.DEFAULT_NEGATIVE_PROMPT
            else ImagePromptQuality.defaultNegativeFor(
                if (modelFamilyIsV4) com.mozhi.reader.ai.media.ModelFamily.NOVELAI_V4
                else com.mozhi.reader.ai.media.ModelFamily.NOVELAI_LEGACY
            )
        } else {
            clientNegativePrompt.trim()
        }
        val base = if (exactPrompts) requestNegative.trim() else ImagePromptQuality.mergeUniqueTags(clientDefault, requestNegative)
        return ImageClientSupport.sanitizeEnglishTags(base, "负面提示词")
    }

    fun isV4FamilyModel(model: String): Boolean =
        model.startsWith("nai-diffusion-4") || model.startsWith("nai-diffusion-5")

    fun isRetryableTokenLimitError(error: Throwable): Boolean {
        val http = error as? AiClientException.Http ?: return false
        if (http.code != 400) return false
        return NovelAiTokenBudget.isTokenLimitDetail(http.detail)
    }

    fun tokenLimitErrorFrom(error: Throwable): NovelAiTokenBudget.TokenLimitError? {
        val http = error as? AiClientException.Http ?: return null
        return NovelAiTokenBudget.parseTokenLimitError(http.detail)
    }
}
