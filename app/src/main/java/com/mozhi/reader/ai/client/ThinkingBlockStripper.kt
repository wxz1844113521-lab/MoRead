package com.mozhi.reader.ai.client

/**
 * Strips `<think>` / `<thinking>` / `<reasoning>` reasoning blocks (including unclosed trailing
 * blocks and stray tags) before parsing structured JSON/XML/tag replies from thinking models.
 */
internal object ThinkingBlockStripper {
    private val THINK_BLOCK = Regex("(?is)<(think|thinking|reasoning)\\b[^>]*>[\\s\\S]*?</\\1\\s*>")
    private val OPEN_THINK_TAIL = Regex("(?is)<(think|thinking|reasoning)\\b[^>]*>[\\s\\S]*$")
    private val THINK_TAG = Regex("(?i)</?(?:think|thinking|reasoning)\\b[^>]*>")

    fun strip(raw: String): String {
        if (raw.isEmpty()) return raw
        var text = THINK_BLOCK.replace(raw, "")
        text = OPEN_THINK_TAIL.replace(text, "")
        text = THINK_TAG.replace(text, "")
        return text
    }
}
