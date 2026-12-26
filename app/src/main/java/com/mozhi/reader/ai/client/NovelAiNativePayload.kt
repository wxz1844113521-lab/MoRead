package com.mozhi.reader.ai.client

import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ReferenceKind
import java.util.Base64
import kotlin.random.Random
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal data class NativeTokenBudgets(
    val base: Int = NovelAiTokenBudget.BASE_TOKEN_BUDGET,
    val negative: Int = NovelAiTokenBudget.NEGATIVE_TOKEN_BUDGET,
    val character: Int = NovelAiTokenBudget.CHARACTER_TOKEN_BUDGET,
    val allowAggressiveDrop: Boolean = false
)

/** Builds native `/ai/generate-image` `parameters` object (extracted to keep client file small). */
internal object NovelAiNativePayload {
    private val SINGLE_SOLO_REGEX = Regex("""\bsolo\b""", RegexOption.IGNORE_CASE)

    fun nextTighterBudgets(detail: String?, payload: JsonObject, current: NativeTokenBudgets): NativeTokenBudgets {
        val parsed = NovelAiTokenBudget.parseTokenLimitError(detail)
        val limit = parsed?.limitTokens ?: 512
        val target = parsed?.targetField ?: NovelAiTokenBudget.PromptTarget.POSITIVE
        val params = payload["parameters"] as? JsonObject
        val sentBase = (params?.get("v4_prompt") as? JsonObject)
            ?.let { it["caption"] as? JsonObject }
            ?.get("base_caption")?.jsonPrimitive?.contentOrNull
            ?: payload["input"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val sentNeg = params?.get("negative_prompt")?.jsonPrimitive?.contentOrNull.orEmpty()
        val estBase = NovelAiTokenBudget.estimateTokens(sentBase)
        val estNeg = NovelAiTokenBudget.estimateTokens(sentNeg)
        val reportedActual = parsed?.actualTokens ?: maxOf(estBase, estNeg)
        fun shrink(currentEst: Int, currentBudget: Int): Int {
            val computed = NovelAiTokenBudget.tighterRetryBudget(limit, maxOf(currentEst, reportedActual))
            val guaranteedShorter = if (currentEst > 96) (currentEst * 0.72).toInt().coerceAtLeast(80) else computed
            return minOf(computed, guaranteedShorter, currentBudget).coerceIn(80, NovelAiTokenBudget.BASE_TOKEN_BUDGET)
        }
        val nextBase = if (target != NovelAiTokenBudget.PromptTarget.NEGATIVE) shrink(estBase, current.base) else current.base
        val nextNeg = if (target != NovelAiTokenBudget.PromptTarget.POSITIVE) shrink(estNeg, current.negative) else current.negative
        val nextChar = if (target != NovelAiTokenBudget.PromptTarget.NEGATIVE) {
            minOf(current.character, NovelAiTokenBudget.tighterCharacterRetryBudget(limit))
        } else current.character
        return NativeTokenBudgets(base = nextBase, negative = nextNeg, character = nextChar, allowAggressiveDrop = true)
    }

    /** Ensures a collapsed single-character base_caption stays within [budgets].base. */
    fun finalizeMergedBase(
        parameters: LinkedHashMap<String, JsonElement>,
        budgetedPrompt: String,
        budgets: NativeTokenBudgets
    ): String {
        val v4 = parameters["v4_prompt"] as? JsonObject ?: return budgetedPrompt
        val caption = v4["caption"] as? JsonObject ?: return budgetedPrompt
        val rawBase = caption["base_caption"]?.jsonPrimitive?.contentOrNull ?: return budgetedPrompt
        if (rawBase == budgetedPrompt || NovelAiTokenBudget.estimateTokens(rawBase) <= budgets.base) return rawBase
        val trimmed = NovelAiTokenBudget.enforceBudget(
            rawBase, budgets.base, "主提示词", allowAggressiveDrop = budgets.allowAggressiveDrop
        )
        val updatedCaption = JsonObject(caption + ("base_caption" to JsonPrimitive(trimmed)))
        parameters["v4_prompt"] = JsonObject(v4 + ("caption" to updatedCaption))
        return trimmed
    }

    fun parameters(
        request: ImageRequest,
        width: Int,
        height: Int,
        budgetedPrompt: String,
        budgetedNegative: String,
        preparedCharacters: List<String>,
        preparedCharacterNegatives: List<String>,
        defaultSteps: Int,
        defaultScale: Float,
        defaultSampler: String,
        isV4: Boolean,
        isV5: Boolean,
        capabilities: ImageCapabilities,
        freeTierOnly: Boolean,
        isMultilingual: Boolean,
        isThirdPartyNative: Boolean = false
    ): LinkedHashMap<String, JsonElement> {
        val requestedSteps = request.generation?.steps ?: defaultSteps
        val effectiveSteps = if (freeTierOnly) requestedSteps.coerceIn(1, NovelAiPromptGuard.FREE_TIER_MAX_STEPS)
            else requestedSteps.coerceIn(1, 50)
        val effectiveSampler = (request.generation?.sampler ?: defaultSampler).trim()
            .ifBlank { NovelAiImageClient.DEFAULT_SAMPLER }
        val parameters = linkedMapOf<String, JsonElement>(
            "width" to JsonPrimitive(width),
            "height" to JsonPrimitive(height),
            "scale" to JsonPrimitive((request.generation?.scale ?: defaultScale).coerceIn(0f, 10f)),
            "sampler" to JsonPrimitive(effectiveSampler),
            "steps" to JsonPrimitive(effectiveSteps),
            "n_samples" to JsonPrimitive(1),
            "ucPreset" to JsonPrimitive(3),
            "qualityToggle" to JsonPrimitive(false),
            "dynamic_thresholding" to JsonPrimitive(false),
            "legacy_uc" to JsonPrimitive(false),
            "cfg_rescale" to JsonPrimitive(0),
            "negative_prompt" to JsonPrimitive(budgetedNegative)
        )
        if (effectiveSampler != "ddim_v3") {
            parameters["noise_schedule"] = JsonPrimitive("karras")
        }
        request.seed?.let { parameters["seed"] = JsonPrimitive(it and 0xffffffffL) }
        request.mask?.let { mask ->
            require(request.imageToImage) { "局部重绘需要一张原图" }
            require(mask.isNotEmpty()) { "局部重绘蒙版不能为空" }
            validateInfillMask(
                mask = mask,
                targetWidth = width,
                targetHeight = height,
                reference = request.references.singleOrNull()?.bytes
            )
        }
        if (request.imageToImage) {
            require(request.references.size == 1) { "图生图需要一张原图" }
            parameters["image"] = JsonPrimitive(Base64.getEncoder().encodeToString(request.references.single().bytes))
            parameters["strength"] = JsonPrimitive(request.redrawStrength.coerceIn(0f, 1f))
            parameters["noise"] = JsonPrimitive(0f)
            parameters["extra_noise_seed"] = JsonPrimitive(request.seed?.and(0xffffffffL) ?: Random.nextLong(0x100000000L))
            request.mask?.let { mask -> parameters["mask"] = JsonPrimitive(Base64.getEncoder().encodeToString(mask)) }
        }
        val referenceInputs = request.references.takeUnless { request.imageToImage }.orEmpty()
        val characterRefs = referenceInputs.filter { it.spec.kind == ReferenceKind.CHARACTER }
        val styleRefs = referenceInputs.filter { it.spec.kind == ReferenceKind.STYLE }
        require(characterRefs.size <= capabilities.maxCharacterReferences)
        require(characterRefs.isEmpty() || styleRefs.isEmpty()) { "角色参考不能与 Vibe 同时使用" }
        if (characterRefs.isNotEmpty()) {
            parameters.putAll(novelAiCharacterReferenceParameters(characterRefs, isV5))
        }
        if (styleRefs.isNotEmpty()) {
            require(capabilities.vibe && styleRefs.all { it.encodedVibe })
            parameters["reference_image_multiple"] = JsonArray(styleRefs.map { JsonPrimitive(Base64.getEncoder().encodeToString(it.bytes)) })
            parameters["reference_information_extracted_multiple"] = JsonArray(styleRefs.map { JsonPrimitive(1f) })
            parameters["reference_strength_multiple"] = JsonArray(styleRefs.map { JsonPrimitive(it.spec.strength.coerceIn(0f, 1f)) })
        }
        parameters.putAll(
            NovelAiPayloadSupport.vibeTransferFields(
                request.vibeTransfers, capabilities, freeTierOnly,
                hasCharRefs = characterRefs.isNotEmpty(), hasStyleRefs = styleRefs.isNotEmpty()
            )
        )
        if (isV4) {
            val isSingleSoloNoCoords = preparedCharacters.size == 1 &&
                request.characterCenters.all { it.isEmpty() } &&
                preparedCharacterNegatives.all { it.isBlank() } &&
                SINGLE_SOLO_REGEX.containsMatchIn("$budgetedPrompt, ${preparedCharacters.first()}")
            parameters.putAll(
                NovelAiPayloadSupport.structuredPromptFields(
                    budgetedPrompt, budgetedNegative, preparedCharacters, request.characterCenters,
                    paramsVersion = if (isMultilingual) 4 else 3,
                    tagHintQt = if (isMultilingual) 1 else null,
                    characterNegativePrompts = preparedCharacterNegatives,
                    collapseSingleCharWithoutCoords = isThirdPartyNative || isSingleSoloNoCoords
                )
            )
        }
        val isV4OrV5 = capabilities.modelFamily == com.mozhi.reader.ai.media.ModelFamily.NOVELAI_V4
        if ((isV4 || isV4OrV5) && effectiveSampler == NovelAiImageClient.DEFAULT_SAMPLER) {
            parameters["prefer_brownian"] = JsonPrimitive(true)
            parameters["deliberate_euler_ancestral_bug"] = JsonPrimitive(false)
        }
        return parameters
    }
}
