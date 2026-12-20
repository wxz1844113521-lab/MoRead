package com.mozhi.reader.ai.director

import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatRole
import com.mozhi.reader.ai.lorebook.ActiveLore
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImagePromptQuality
import com.mozhi.reader.ai.media.promptWords

/** Builds the strict five-slot director request: System(preset) → System(constant) → System(triggered) → User(context+excerpt) → Assistant(prefill). */
object DirectorPromptBuilder {

    fun build(
        preset: DirectorPresetSnapshot,
        constant: List<ActiveLore>,
        triggered: List<ActiveLore>,
        characterNotes: List<Pair<String, String>> = emptyList(),
        window: String = "",
        selection: String,
        instruction: String = ""
    ): List<ChatMessage> = buildList {
        require(preset.systemPrompt.isNotBlank()) { "导演预设缺少系统指令，请重新选择预设。" }
        add(ChatMessage(ChatRole.SYSTEM, preset.systemPrompt))
        if (constant.isNotEmpty()) {
            add(ChatMessage(ChatRole.SYSTEM, "【常驻视觉设定】\n" + constant.joinToString("\n\n") { loreBlock(it) }))
        }
        if (triggered.isNotEmpty()) {
            add(ChatMessage(ChatRole.SYSTEM, "【本镜命中的视觉设定】\n" + triggered.joinToString("\n\n") { loreBlock(it) }))
        }
        if (characterNotes.isNotEmpty()) {
            add(ChatMessage(ChatRole.SYSTEM, "【已锁定角色设定，必须保持】\n" +
                characterNotes.filter { it.second.isNotBlank() }.joinToString("\n") { "${it.first}: ${it.second}" }))
        }
        val user = buildString {
            append("【前文背景｜仅用于消解代词指代，不要直接入画】\n")
            append(window.ifBlank { "（无）" })
            append("\n\n【当前需绘制的核心选段】\n")
            append(selection.trim())
            if (instruction.isNotBlank()) {
                append("\n\n【补充画面要求】\n")
                append(instruction.trim())
            }
        }
        add(ChatMessage(ChatRole.USER, user))
        if (preset.prefill.isNotBlank()) add(ChatMessage(ChatRole.ASSISTANT, preset.prefill))
    }

    private fun loreBlock(lore: ActiveLore): String =
        (if (lore.title.isNotBlank()) "${lore.title}: " else "") + lore.content.trim()

    private val THINK_BLOCK = Regex("(?is)<(think|thinking|reasoning)\\b[^>]*>[\\s\\S]*?</\\1\\s*>")
    private val OPEN_THINK_TAIL = Regex("(?is)<(think|thinking|reasoning)\\b[^>]*>[\\s\\S]*$")
    private val THINK_TAG = Regex("(?i)</?(?:think|thinking|reasoning)\\b[^>]*>")

    /** Cleans a director reply: strips reasoning blocks/fences/labels/echoed prefill and normalizes separators. */
    fun cleanOutput(preset: DirectorPresetSnapshot, raw: String): String {
        // Relay reasoning models may leak <think> blocks into the prompt; strip closed blocks first,
        // then drop an unclosed trailing block (an all-think reply becomes blank and is rejected upstream).
        var text = THINK_BLOCK.replace(raw, "")
        text = OPEN_THINK_TAIL.replace(text, "")
        text = THINK_TAG.replace(text, "").trim()
        text = text.removePrefix("```json").removePrefix("```markdown").removePrefix("```").removeSuffix("```").trim()
        val prefill = preset.prefill.trim()
        while (true) {
            val before = text
            text = text.trim().trim('"', '“', '”', '\'', '`').trim()
            text = text.replaceFirst(Regex("^(?:prompt|tags)\\s*[:：]\\s*", RegexOption.IGNORE_CASE), "").trim()
            if (prefill.isNotEmpty() && text.startsWith(prefill, ignoreCase = true)) {
                text = text.substring(prefill.length).trimStart(' ', ',', '，', ':')
            }
            if (text == before) break
        }
        return when (preset.targetModelType) {
            DirectorModelType.TAG -> normalizeTagOutput(text)
            DirectorModelType.NATURAL_LANGUAGE -> text.lines().map { it.trim() }.filter { it.isNotEmpty() }
                .joinToString(" ")
                .replace(Regex("\\s+"), " ")
                .trim()
        }
    }

    /**
     * Normalizes a TAG reply into the exact `, `-separated ASCII form the NovelAI sanitizer expects:
     * full-width/ideographic commas become `, `, isolated trailing periods are dropped, duplicates are
     * removed case-insensitively while preserving `weight::...::` blocks and original order.
     */
    private fun normalizeTagOutput(text: String): String {
        val joined = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
            .joinToString(", ")
            .replace('，', ',').replace('、', ',')
            .replace(Regex("\\s*,\\s*"), ", ")
            .replace(Regex("(?:,\\s*){2,}"), ", ")
            .trim(' ', ',')
        val withoutTrailingPeriods = promptWords(joined)
            .map { word -> word.value.trimEnd('.').trim() }
            .filter(String::isNotEmpty)
            .joinToString(", ")
        return ImagePromptQuality.mergeUniqueTags(withoutTrailingPeriods)
    }

    /** Final positive prompt = qualityPrefix + LLM scene (locally concatenated, never sent through the LLM). */
    fun composePositive(preset: DirectorPresetSnapshot, scene: String): String {
        val prefix = preset.qualityPrefix.trim().trimEnd(',').trim()
        val body = scene.trim()
        val tagMode = preset.targetModelType == DirectorModelType.TAG
        if (prefix.isEmpty() && body.isEmpty()) return ""
        if (prefix.isEmpty()) return if (tagMode) ImagePromptQuality.mergeUniqueTags(body) else body
        if (body.isEmpty()) return prefix
        if (body.startsWith(prefix, ignoreCase = true)) {
            return if (tagMode) ImagePromptQuality.mergeUniqueTags(body) else body
        }
        // TAG prompts are merged with weight-aware dedupe so a repeated `masterpiece` from the LLM never
        // trips the strict sanitizer check; natural-language prompts keep prefix + sentence verbatim.
        return if (tagMode) ImagePromptQuality.mergeUniqueTags(prefix, body) else "$prefix, $body"
    }

    /** Final negative prompt = preset negativePrompt merged with the model family default negatives. */
    fun composeNegative(preset: DirectorPresetSnapshot, capabilities: ImageCapabilities): String {
        val presetNegative = preset.negativePrompt.trim().ifBlank { DirectorPresets.DEFAULT_NEGATIVE }
        return ImagePromptQuality.mergeUniqueTags(presetNegative, ImagePromptQuality.defaultNegativeFor(capabilities.modelFamily))
    }
}
