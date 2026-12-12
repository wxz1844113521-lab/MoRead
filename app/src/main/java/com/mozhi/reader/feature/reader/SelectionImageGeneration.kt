package com.mozhi.reader.feature.reader

import com.mozhi.reader.core.database.entity.IllustrationEntity

data class SelectionImageGeneration(
    val bookId: Long,
    val chapterIndex: Int,
    val charOffset: Int?,
    val textAnchorJson: String,
    val sourceText: String,
    val basePrompt: String,
    val effectiveSize: String? = null,
    val inputImagePath: String? = null,
    val imageEditAdvice: String = "",
    /** Only retained for this live task's exact retry; never exported as reading metadata. */
    val frozenRecipe: com.mozhi.reader.ai.media.ImageRecipe? = null,
    val redrawStrength: Float? = null,
    val resolved: com.mozhi.reader.ai.client.ResolvedImageGeneration? = null
) {
    companion object {
        fun fromSavedIllustration(image: IllustrationEntity) = SelectionImageGeneration(
            bookId = image.bookId,
            chapterIndex = image.chapterIndex ?: 0,
            charOffset = image.charOffset,
            textAnchorJson = image.textAnchorJson,
            sourceText = image.sourceText,
            basePrompt = image.prompt,
            inputImagePath = image.imagePath,
            frozenRecipe = com.mozhi.reader.ai.media.ImageRecipeCodec.decode(image.recipeJson)?.takeIf { it.savedAudit != null }
        )
    }
}
