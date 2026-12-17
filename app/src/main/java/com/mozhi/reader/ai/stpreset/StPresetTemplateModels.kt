package com.mozhi.reader.ai.stpreset

import kotlinx.serialization.Serializable

/**
 * One entry of a SillyTavern chat-completion preset used as a multi-image "director".
 * Order preserved from the source file; disabled entries stay in the model for auditability.
 */
@Serializable
data class StPresetEntry(
    val identifier: String,
    val name: String = "",
    val role: String = "system",
    val enabled: Boolean = true,
    val content: String = "",
    val order: Int = 0,
    val triggerMode: String = "always",
    val triggerWords: List<String> = emptyList(),
    val andTriggerWords: List<String> = emptyList()
)

/**
 * Persisted ST multi-image director preset. Kept separate from [com.mozhi.reader.ai.director.DirectorPreset]
 * because its message list is multi-turn and its reply is an <images> XML payload, not one tag line.
 */
@Serializable
data class StPresetDocument(
    val id: String = "",
    val name: String = "",
    val entries: List<StPresetEntry> = emptyList(),
    val sourceSha256: String = "",
    val createdAt: Long = 0,
    /** User-edited values for `{@setvar::key::value@}` variables (e.g. 生图数量 / 彩蛋开关); these win over setvar. */
    val variableOverrides: Map<String, String> = emptyMap()
) {
    val enabledEntries: List<StPresetEntry>
        get() = entries.filter { it.enabled && it.content.isNotBlank() }
}

/** Values filled into the host placeholders of an ST preset before messages are sent. */
data class StDirectorVariables(
    val context: String = "",
    val body: String = "",
    val userRequest: String = "",
    val worldbookTrigger: String = "",
    val characters: String = "",
    val genericCharacters: String = "",
    val genericOutfits: String = "",
    /** 蓝灯常驻视觉设定，填充 `{{worldInfoBefore}}` / `{{world_info_before}}`。 */
    val constantLoreText: String = "",
    /** 绿灯触发视觉设定，填充 `{{worldInfoAfter}}` / `{{world_info_after}}`。 */
    val triggeredLoreText: String = ""
) {
    /** 本次命中的完整视觉设定：优先使用拆分后的蓝灯/绿灯文本，缺失时回退到合并的 `世界书触发` 文本。 */
    val mergedLoreText: String
        get() = listOf(constantLoreText.trim(), triggeredLoreText.trim())
            .filter { it.isNotEmpty() }
            .joinToString("\n\n")
            .ifBlank { worldbookTrigger.trim() }
}

/** Result of rendering an ST preset into role-preserving chat messages. */
data class StRenderResult(
    val messages: List<com.mozhi.reader.ai.client.ChatMessage>,
    val warnings: List<String> = emptyList(),
    val variables: Map<String, String> = emptyMap()
)