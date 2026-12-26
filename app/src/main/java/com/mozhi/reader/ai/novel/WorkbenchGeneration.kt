package com.mozhi.reader.ai.novel

import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.ImageGenerationTrace
import com.mozhi.reader.ai.media.ImageRecipeCodec
import com.mozhi.reader.core.media.*
import kotlinx.serialization.Serializable

@Serializable
data class GenerationDraft(
    val taskId: String, val positive: String, val negative: String = "", val presetId: String? = null,
    val allowedPresetIds: List<String> = emptyList(), val size: String = "832x1216", val count: Int = 1,
    val seed: Long? = null, val aspectRatio: String = "", val resolution: String = "", val skipped: Boolean = false, val knownHistory: Boolean = true,
    val original: HistoricalImageParameters? = null, val assetOrientedSize: Boolean = false,
    val automaticRouting: Boolean? = null, val nsfw: Boolean = false,
    val sourceImagePath: String? = null, val imageToImage: Boolean = false,
    val revisionAdvice: String = "",
    val creativeStyle: com.mozhi.reader.ai.media.StyleSpec? = null, val editStrength: Float = 0.6f
)

@Serializable
data class GenerationChannelSnapshot(val presetId: String?, val name: String, val model: String, val configHash: String,
    val recipe: ImageRecipe? = null)

@Serializable
data class GenerationRequestSnapshot(
    val recipe: ImageRecipe, val channels: List<GenerationChannelSnapshot>, val steps: Int,
    val sampler: String, val scale: Float, val aspectRatio: String, val resolution: String,
    /** Legacy snapshot field retained so persisted tasks from earlier app versions still decode. */
    val billingConfirmed: Boolean, val referenceVersions: Map<String, String> = emptyMap(), val channelSlot: Int = 0,
    val inputImagePath: String? = null, val imageEditAdvice: String = "",
    val trace: ImageGenerationTrace = ImageGenerationTrace(), val editPromptResolved: Boolean = false
) {
    fun encode() = ImageRecipeCodec.json.encodeToString(serializer(), this)
    companion object {
        fun decode(raw: String): GenerationRequestSnapshot? = runCatching {
            ImageRecipeCodec.json.decodeFromString<GenerationRequestSnapshot>(raw)
        }.getOrNull()
    }
}

data class GenerationPlanItem(val task: com.mozhi.reader.core.database.entity.NovelWorkbenchTaskEntity, val draft: GenerationDraft)

/** A fresh draft uses recoverable source content; retry keeps the original snapshot instead. */
internal fun com.mozhi.reader.core.database.entity.NovelWorkbenchTaskEntity.forCurrentScheme() = copy(
    id = java.util.UUID.randomUUID().toString(), sourceTaskId = id,
    prompt = ImageRecipeCodec.decode(recipeJson)?.shot?.text()?.takeIf(String::isNotBlank)
        ?: sourceText.takeIf(String::isNotBlank) ?: label,
    recipeJson = "", requestSnapshotJson = "", candidateJson = "", illustrationId = null,
    status = "PENDING", error = "", channelName = ""
)

/** Matches the pixel alignment applied by the actual provider client, before user confirmation. */
internal fun ImageApiSettings.workbenchSize(requested: String): String {
    if (provider in setOf(ImageApiProvider.GEMINI, ImageApiProvider.GROK, ImageApiProvider.PIXIV)) return ""
    val raw = requested.ifBlank { effectiveSize }
    val parts = raw.lowercase().split('x', '×')
    val width = parts.getOrNull(0)?.trim()?.toIntOrNull()?.takeIf { it > 0 } ?: return ""
    val height = parts.getOrNull(1)?.trim()?.toIntOrNull()?.takeIf { it > 0 } ?: return ""
    if (provider == ImageApiProvider.NOVELAI || isNovelAiDialectModel(model)) {
        if (freeTierOnly) return effectiveSizeFor("${width}x${height}")
        fun align(value: Int) = (value / 64 * 64).coerceIn(64, 2048)
        var w = align(width); var h = align(height)
        val max = com.mozhi.reader.ai.client.NovelAiImageClient.MAX_PIXEL_AREA
        while (w.toLong() * h > max) {
            val scale = kotlin.math.sqrt(max.toDouble() / (w.toLong() * h)).toFloat() * 0.99f
            val nextW = align((w * scale).toInt()); val nextH = align((h * scale).toInt())
            if (nextW == w && nextH == h) break
            w = nextW; h = nextH
        }
        return "${w}x${h}"
    }
    if (provider == ImageApiProvider.SD_WEBUI) return "${(width / 8 * 8).coerceIn(64,4096)}x${(height / 8 * 8).coerceIn(64,4096)}"
    return "${width}x${height}".takeIf { it in sizeOptions() }.orEmpty()
}

/** Initial suggestions only; explicit saved defaults and recorded recipes take precedence. */
internal fun ImageApiProvider.workbenchAssetSize(kind: String): String = when {
    this in setOf(ImageApiProvider.OPENAI_IMAGES, ImageApiProvider.OPENAI_CHAT) ->
        if (kind.startsWith("SPRITE")) "1024x1536" else "1536x1024"
    else -> if (kind.startsWith("SPRITE")) "832x1216" else "1216x832"
}

internal fun ImageApiProvider.workbenchAssetRatio(kind: String): String =
    (if (kind.startsWith("SPRITE")) "2:3" else "3:2").takeIf { it in aspectRatioOptions() }.orEmpty()
