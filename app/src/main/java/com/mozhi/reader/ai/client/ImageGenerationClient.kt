package com.mozhi.reader.ai.client

import com.mozhi.reader.ai.media.ImageGenerationEvent
import com.mozhi.reader.ai.media.ImageWireAudit
import com.mozhi.reader.ai.media.observeImageGeneration
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** 生图客户端抽象：OpenAI 兼容（images / chat 两种端点）与 NovelAI 各自实现。 */
interface ImageGenerationClient {
    val defaultImageSize: String? get() = null
    val capabilities: com.mozhi.reader.ai.media.ImageCapabilities
        get() = com.mozhi.reader.ai.media.ImageCapabilities()

    suspend fun generateImages(request: ImageRequest): List<GeneratedImage> =
        generateImages(request.prompt, request.count, request.size)

    suspend fun generateImages(
        prompt: String,
        count: Int = 1,
        size: String? = null
    ): List<GeneratedImage>

    /** URL 型结果立即取回字节，避免临时链接过期后插图丢失。 */
    suspend fun materializeImage(image: GeneratedImage): ByteArray
}

/** Bytes are normalized local assets, loaded only for an explicitly initiated generation. */
data class ImageReferenceInput(
    val spec: com.mozhi.reader.ai.media.ReferenceSpec,
    val bytes: ByteArray,
    val mediaType: String = "image/png",
    val encodedVibe: Boolean = false
)

/**
 * Optional explicit Vibe Transfer input. [bytes] are base64-encoded verbatim into
 * `reference_image_multiple`; both weights are clamped to 0..1 before serialization.
 */
data class VibeTransferInput(
    val bytes: ByteArray,
    val informationExtracted: Float = 1f,
    val referenceStrength: Float = 0.6f
)

data class ImageRequest(
    val prompt: String,
    val characterPrompts: List<String> = emptyList(),
    val negative: String = "",
    val references: List<ImageReferenceInput> = emptyList(),
    val seed: Long? = null,
    val size: String? = null,
    val count: Int = 1,
    val imageToImage: Boolean = false,
    val generation: com.mozhi.reader.ai.media.RecipeGenerationParameters? = null,
    val redrawStrength: Float = 0.6f,
    val evidence: List<com.mozhi.reader.ai.media.ImageGenerationEvidence> = emptyList(),
    val preparation: com.mozhi.reader.ai.media.PromptPreparationReport? = null,
    val characterCenters: List<List<com.mozhi.reader.ai.media.SlotCenter>> = emptyList(),
    /** Optional inpainting mask (white = repaint); requires [imageToImage] with exactly one reference image. */
    val mask: ByteArray? = null,
    /** Optional Vibe Transfer inputs; empty leaves the legacy reference payload completely untouched. */
    val vibeTransfers: List<VibeTransferInput> = emptyList(),
    /** Optional per-character negative prompts aligned 1:1 with [characterPrompts] for NovelAI v4/v5. */
    val characterNegativePrompts: List<String> = emptyList(),
    /** Whether the planned shot is intimate/NSFW; used by Pixiv companion for R-18 red-line checks. */
    val nsfw: Boolean = false,
    /** Planned illustration purpose (e.g. BACKGROUND / CG); used by Pixiv companion purification. */
    val purpose: com.mozhi.reader.core.media.ImagePurpose = com.mozhi.reader.core.media.ImagePurpose.GENERAL,
    /** Optional raw source passage snippet for bilingual tag extraction fallback. */
    val sourceText: String = ""
)

// Accept known generation fields only. Arbitrary provider overrides can contain private account data.
private val auditFieldNames = """model input prompt negative_prompt action parameters params_version tag_hint_qt width height scale sampler
    steps n_samples ucPreset qualityToggle dynamic_thresholding legacy_uc cfg_rescale noise_schedule prefer_brownian
    deliberate_euler_ancestral_bug seed strength noise extra_noise_seed v4_negative_prompt v4_prompt caption base_caption
    char_captions char_caption centers x y use_coords use_order director_reference_descriptions director_reference_images
    director_reference_information_extracted director_reference_secondary_strength_values director_reference_strength_values
    information_extracted reference_image_multiple reference_information_extracted_multiple reference_strength_multiple
    response_format n size image image[] image_url init_images contents parts inlineData text role content messages type
    mask
    generationConfig imageConfig aspectRatio imageSize responseModalities aspect_ratio resolution input_fidelity modalities
    stream batch_size cfg_scale denoising_strength sampler_name n_iter quality output_format background""".split(Regex("\\s+")).toSet()

/** Records sanitized payload fields immediately before HTTP serialization. Binary images and credentials are omitted. */
internal suspend fun observeSerializedImageRequest(provider: String, payload: JsonObject) {
    val fields = linkedMapOf<String, String>()
    val truncatedFieldLengths = linkedMapOf<String, Int>()
    fun visit(prefix: String, value: JsonElement) {
        when (value) {
            is JsonObject -> value.forEach { (key, child) ->
                val path = if (prefix.isEmpty()) key else "$prefix.$key"
                if (path == "override_settings" && child is JsonObject) {
                    (child["sd_model_checkpoint"] as? JsonPrimitive)?.let { visit("$path.sd_model_checkpoint", it) }
                    return@forEach
                }
                if (key !in auditFieldNames) return@forEach
                if (key.equals("image", true) || key.equals("init_images", true) || key.equals("inlineData", true) ||
                    key.equals("image_url", true) || key.equals("b64_json", true) || key.equals("image[]", true) || key.equals("reference_image_multiple", true) ||
                    key.equals("director_reference_images", true) || key.equals("mask", true)) {
                    fields[path] = "[image payload omitted]"
                } else visit(path, child)
            }
            is JsonArray -> value.forEachIndexed { index, child -> visit("$prefix[$index]", child) }
            is JsonPrimitive -> fields[prefix] = value.contentOrNull.orEmpty().let {
                if (it.startsWith("data:image/", true)) "[image payload omitted]" else {
                    if (it.length > MAX_WIRE_AUDIT_FIELD_CHARS) truncatedFieldLengths[prefix] = it.length
                    it.take(MAX_WIRE_AUDIT_FIELD_CHARS)
                }
            }
        }
    }
    visit("", payload)
    observeImageGeneration(ImageGenerationEvent.Serialized(ImageWireAudit(
        provider = provider.take(80), fields = fields, truncatedFieldLengths = truncatedFieldLengths
    )))
}

private const val MAX_WIRE_AUDIT_FIELD_CHARS = 8_000
