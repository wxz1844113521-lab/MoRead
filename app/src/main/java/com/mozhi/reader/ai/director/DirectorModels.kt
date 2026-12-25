package com.mozhi.reader.ai.director

import com.mozhi.reader.ai.media.ImagePromptQuality
import kotlinx.serialization.Serializable

@Serializable
enum class DirectorModelType { TAG, NATURAL_LANGUAGE }

/**
 * LLM "director" preset: the instruction + sampling parameters that turn visual lorebook context and the
 * selected excerpt into the final image prompt, plus fixed positive quality prefix / negative prompt that are
 * appended locally (never sent through the LLM).
 */
@Serializable
data class DirectorPreset(
    val id: String,
    val name: String,
    val targetModelType: DirectorModelType = DirectorModelType.TAG,
    val systemPrompt: String = "",
    val prefill: String = "",
    val temperature: Float? = null,
    val topP: Float? = null,
    val maxTokens: Int? = null,
    val qualityPrefix: String = "",
    val negativePrompt: String = "",
    val builtIn: Boolean = false,
    val version: Int = 1,
    val ambientTriggersEnabled: Boolean = false,
    val promptTriggerRules: List<PromptTriggerRule> = emptyList()
)

/** Frozen copy of the active director preset stored inside a generation session for auditability. */
@Serializable
data class DirectorPresetSnapshot(
    val id: String = "",
    val name: String = "",
    val targetModelType: DirectorModelType = DirectorModelType.TAG,
    val systemPrompt: String = "",
    val prefill: String = "",
    val temperature: Float? = null,
    val topP: Float? = null,
    val maxTokens: Int? = null,
    val qualityPrefix: String = "",
    val negativePrompt: String = "",
    val version: Int = 1,
    val ambientTriggersEnabled: Boolean = false,
    val promptTriggerRules: List<PromptTriggerRule> = emptyList()
) {
    companion object {
        fun from(preset: DirectorPreset) = DirectorPresetSnapshot(
            preset.id, preset.name, preset.targetModelType, preset.systemPrompt, preset.prefill,
            preset.temperature, preset.topP, preset.maxTokens, preset.qualityPrefix, preset.negativePrompt,
            preset.version, preset.ambientTriggersEnabled, preset.promptTriggerRules
        )
    }
}

object DirectorPresets {
    const val TAG_ID = "builtin-tag"
    const val NATURAL_ID = "builtin-natural"

    private const val VISUAL_DISTILLATION_EN =
        "1. Visual distillation: keep only what is visible — subject, action, expression, clothing, key props, scars/bloodstains, rain/snow wetness, spatial placement, camera framing, lighting direction and environment. Remove inner thoughts, dialogue, narration and plot exposition. Never render figurative metaphors literally (e.g. anger 'burning inside' is not fire; 'falling into an ice cave' is not an ice cavern). Never omit explicit handheld props, weapons, injuries or weather traces stated in the excerpt."
    private const val STATE_OVERRIDE_EN =
        "2. State override: temporary clothing, injuries/damage or scene details described in the CURRENT excerpt override the default appearance from the lorebook or character notes. More specific and later details win."
    private const val TAG_SYNTAX_EN =
        "3. Model syntax: use lowercase English Danbooru tags separated by commas as the backbone (e.g. 1girl, solo, white dress, moonlight), while allowing concise 3-6 word English visual phrases for specific actions or spatial interactions (e.g. leaning against rain-streaked window) and source#/target#/mutual# interaction tags. No Chinese characters, no full prose sentences, no explanations, no markdown, no numbering, no quotes, no labels."
    private const val NATURAL_SYNTAX_EN =
        "3. Model syntax: output 2-4 fluent English sentences describing the scene naturally (subject, appearance, action, expression, framing, lighting, environment). No Chinese characters, no dialogue, no explanations, no markdown, no bullet lists."
    private const val COMPOSITION_DIVERSITY_EN =
        "4. Dynamic composition: choose cinematic framing and camera angle that match the story tension (e.g. over-the-shoulder, low angle, high angle, side profile, close-up on eyes/hands, wide environmental shot). Avoid default front-facing standing poses or staring straight at the viewer unless the excerpt explicitly describes it."

    val DEFAULT_NEGATIVE: String = ImagePromptQuality.NEGATIVE_NOVELAI_V4_SAFE
    const val DEFAULT_QUALITY_PREFIX = "masterpiece, best quality, very aesthetic, absurdres"

    fun builtIn(): List<DirectorPreset> = listOf(
        DirectorPreset(
            id = TAG_ID,
            name = "Tag 词组风格",
            targetModelType = DirectorModelType.TAG,
            systemPrompt = "You are the illustration director for a long-form novel. Read the supplied visual lorebook entries, " +
                "locked character notes, background context and target excerpt, then output ONE image prompt for a NovelAI " +
                "(Danbooru tag) image model.\n\nHard rules:\n$VISUAL_DISTILLATION_EN\n$STATE_OVERRIDE_EN\n$TAG_SYNTAX_EN\n$COMPOSITION_DIVERSITY_EN\n" +
                "Never invent characters, objects or facts not supported by the excerpt or the supplied notes. " +
                "Keep every character consistent with the locked character notes and lorebook entries. " +
                "Return only the tag list.",
            prefill = "",
            temperature = 0.4f,
            qualityPrefix = DEFAULT_QUALITY_PREFIX,
            negativePrompt = DEFAULT_NEGATIVE,
            builtIn = true
        ),
        DirectorPreset(
            id = NATURAL_ID,
            name = "自然语言长句风格",
            targetModelType = DirectorModelType.NATURAL_LANGUAGE,
            systemPrompt = "You are the illustration director for a long-form novel. Read the supplied visual lorebook entries, " +
                "locked character notes, background context and target excerpt, then write ONE English image description " +
                "for a natural-language image model.\n\nHard rules:\n$VISUAL_DISTILLATION_EN\n$STATE_OVERRIDE_EN\n$NATURAL_SYNTAX_EN\n$COMPOSITION_DIVERSITY_EN\n" +
                "Never invent characters, objects or facts not supported by the excerpt or the supplied notes. " +
                "Keep every character consistent with the locked character notes and lorebook entries. " +
                "Return only the description.",
            prefill = "A detailed illustration of ",
            temperature = 0.4f,
            qualityPrefix = "",
            negativePrompt = DEFAULT_NEGATIVE,
            builtIn = true
        )
    )

    fun defaultPreset(): DirectorPreset = builtIn().first { it.id == TAG_ID }
}
