package com.mozhi.reader.ai.illustrationv2

import com.mozhi.reader.ai.media.ImageRecipe
import kotlinx.serialization.Serializable

/**
 * Structured picture controls edited before review. Only whitelisted keys are mapped to English tags;
 * unknown values are ignored so user input can never inject arbitrary prompt text.
 */
@Serializable
data class PromptControls(
    val framing: String = "",
    val angle: String = "",
    val timeOfDay: String = "",
    val lighting: String = "",
    val mood: String = "",
    val negativeFlags: List<String> = emptyList()
) {
    val isEmpty: Boolean
        get() = framing.isBlank() && angle.isBlank() && timeOfDay.isBlank() &&
            lighting.isBlank() && mood.isBlank() && negativeFlags.isEmpty()

    fun normalized(): PromptControls = copy(
        framing = framing.takeIf { it in PromptControlOptions.framing }.orEmpty(),
        angle = angle.takeIf { it in PromptControlOptions.angle }.orEmpty(),
        timeOfDay = timeOfDay.takeIf { it in PromptControlOptions.timeOfDay }.orEmpty(),
        lighting = lighting.takeIf { it in PromptControlOptions.lighting }.orEmpty(),
        mood = mood.takeIf { it in PromptControlOptions.mood }.orEmpty(),
        negativeFlags = negativeFlags.distinct().filter { it in PromptControlOptions.negativeFlags }
    )
}

object PromptControlOptions {
    val framing = listOf("close_up", "upper_body", "full_body", "wide_shot")
    val angle = listOf("eye_level", "from_above", "from_below")
    val timeOfDay = listOf("day", "dusk", "night")
    val lighting = listOf("natural_light", "backlight", "dim")
    val mood = listOf("quiet", "tense", "warm", "cold")
    val negativeFlags = listOf("text", "watermark", "lowres", "extra_fingers", "bad_anatomy")

    private val tags = mapOf(
        "framing.close_up" to "close-up", "framing.upper_body" to "upper body",
        "framing.full_body" to "full body", "framing.wide_shot" to "wide shot",
        "angle.eye_level" to "eye level", "angle.from_above" to "from above", "angle.from_below" to "from below",
        "timeOfDay.day" to "day", "timeOfDay.dusk" to "dusk", "timeOfDay.night" to "night",
        "lighting.natural_light" to "natural light", "lighting.backlight" to "backlight", "lighting.dim" to "dim lighting",
        "mood.quiet" to "quiet atmosphere", "mood.tense" to "tense atmosphere",
        "mood.warm" to "warm atmosphere", "mood.cold" to "cold atmosphere",
        "negative.text" to "text", "negative.watermark" to "watermark", "negative.lowres" to "lowres",
        "negative.extra_fingers" to "extra fingers", "negative.bad_anatomy" to "bad anatomy"
    )

    fun tag(group: String, key: String): String = tags["$group.$key"].orEmpty()
}

internal fun mergePromptTags(base: String, additions: List<String>): String {
    val result = base.split(',').map(String::trim).filter(String::isNotEmpty).toMutableList()
    additions.filter(String::isNotBlank).forEach { tag ->
        if (result.none { it.equals(tag, ignoreCase = true) }) result += tag
    }
    return result.joinToString(", ")
}

/** Applies whitelisted picture controls on top of a planned recipe without calling any model. */
fun applyPromptControls(recipe: ImageRecipe, controls: PromptControls): ImageRecipe {
    val clean = controls.normalized()
    val shot = recipe.shot
    val composition = mergePromptTags(shot.composition, listOfNotNull(
        PromptControlOptions.tag("framing", clean.framing).takeIf(String::isNotBlank),
        PromptControlOptions.tag("angle", clean.angle).takeIf(String::isNotBlank)))
    val lighting = mergePromptTags(shot.lighting, listOfNotNull(
        PromptControlOptions.tag("timeOfDay", clean.timeOfDay).takeIf(String::isNotBlank),
        PromptControlOptions.tag("lighting", clean.lighting).takeIf(String::isNotBlank)))
    val mood = mergePromptTags(shot.mood, listOf(
        PromptControlOptions.tag("mood", clean.mood)).filter(String::isNotBlank))
    val negative = mergePromptTags(recipe.style.negative,
        clean.negativeFlags.map { PromptControlOptions.tag("negative", it) }.filter(String::isNotBlank))
    return recipe.copy(
        shot = shot.copy(composition = composition, lighting = lighting, mood = mood),
        style = recipe.style.copy(negative = negative)
    )
}
