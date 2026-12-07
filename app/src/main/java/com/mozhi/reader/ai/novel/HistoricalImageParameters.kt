package com.mozhi.reader.ai.novel

import android.media.ExifInterface
import com.mozhi.reader.ai.media.*
import com.mozhi.reader.core.media.ImageMetadataWriter
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** Missing fields stay null: current global settings are never presented as historical facts. */
@Serializable
data class HistoricalImageParameters(
    val positive: String?, val negative: String?, val model: String?, val size: String?,
    val seed: Long?, val steps: Int?, val sampler: String?, val scale: Float?,
    val aspectRatio: String? = null, val resolution: String? = null
) {
    fun recipe() = ImageRecipe(style = StyleSpec(natural = "", tags = "", negative = negative.orEmpty()),
        promptOverride = positive.orEmpty(), backend = model.orEmpty(), size = size, seed = seed,
        generation = RecipeGenerationParameters(steps, sampler, scale, aspectRatio, resolution))

    companion object {
        fun fromRecipe(recipe: ImageRecipe?) = HistoricalImageParameters(
            recipe?.promptOverride?.takeIf(String::isNotBlank), recipe?.style?.negative,
            recipe?.backend?.takeIf(String::isNotBlank), recipe?.size, recipe?.seed,
            recipe?.generation?.steps, recipe?.generation?.sampler, recipe?.generation?.scale,
            recipe?.generation?.aspectRatio, recipe?.generation?.resolution)

        suspend fun read(path: String): HistoricalImageParameters? = withContext(Dispatchers.IO) {
            runCatching {
                val file = File(path)
                if (!file.isFile || file.length() !in 1..32L * 1024 * 1024) return@runCatching null
                val text = ImageMetadataWriter.readPngParameters(file.readBytes())
                    ?: runCatching { ExifInterface(path).getAttribute(ExifInterface.TAG_USER_COMMENT) }.getOrNull()
                    ?: return@runCatching null
                parse(text)
            }.getOrNull()
        }

        /** A1111 parameters written by MoRead and compatible exporters. No heuristic model guessing. */
        fun parse(text: String): HistoricalImageParameters? {
            if (text.length > 64_000) return null
            val lines = text.trim().lines()
            val parameterLine = lines.indexOfLast { Regex("^(Steps|Seed|Size|Model):").containsMatchIn(it) }
            if (parameterLine < 0) return null
            val fields = Regex("(?:^|, )([A-Za-z ]+): (.*?)(?=, [A-Za-z ]+: |$)")
                .findAll(lines[parameterLine]).associate { it.groupValues[1] to it.groupValues[2].trim() }
            val promptLines = lines.take(parameterLine)
            val negativeStart = promptLines.indexOfFirst { it.startsWith("Negative prompt:") }
            val positive = promptLines.take(if (negativeStart < 0) promptLines.size else negativeStart).joinToString("\n").trim().takeIf(String::isNotBlank)
            val negative = if (negativeStart < 0) null else promptLines.drop(negativeStart).joinToString("\n").removePrefix("Negative prompt:").trim()
            return HistoricalImageParameters(positive, negative, fields["Model"], fields["Size"],
                fields["Seed"]?.toLongOrNull(), fields["Steps"]?.toIntOrNull(), fields["Sampler"], fields["CFG scale"]?.toFloatOrNull())
        }
    }
}
