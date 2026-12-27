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
 * 用户自定义的互斥单选组：切换组内选项时自动开启目标条目并关闭同组其余条目。
 */
@Serializable
data class StPresetMutexGroup(
    val id: String = "",
    val label: String = "",
    val entryIdentifiers: List<String> = emptyList()
)

/**
 * 常用搭配快照：保存某一刻的启用条目集合与变量覆盖，支持一键回切。
 */
@Serializable
data class StPresetSnapshot(
    val id: String = "",
    val name: String = "",
    val enabledEntryIds: Set<String> = emptySet(),
    val variableOverrides: Map<String, String> = emptyMap(),
    val createdAt: Long = 0L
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
    val variableOverrides: Map<String, String> = emptyMap(),
    /** 对齐智绘姬的可选开关：发送前把 system 消息并入 user 再合并相邻同角色消息。 */
    val mergeSystemUser: Boolean = false,
    /** 用户手动圈选的自定义互斥单选组（可选扩展字段，默认空集合以兼容旧版 JSON）。 */
    val customMutexGroups: List<StPresetMutexGroup> = emptyList(),
    /** 用户保存的常用搭配快照（可选扩展字段，默认空集合以兼容旧版 JSON）。 */
    val snapshots: List<StPresetSnapshot> = emptyList()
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
    val triggeredLoreText: String = "",
    /** 上一章分镜产出的状态账本，填充 `{{分镜账本}}`。 */
    val prevLedger: String = "",
    /** 上两章分镜产出的状态账本，填充 `{{分镜账本_上一份}}`。 */
    val prevPrevLedger: String = "",
    /** `{{user}}` / `<user>` 占位符的默认称呼。 */
    val userName: String = "读者"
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

/** 单条预设条目在一次渲染中的最终去向，供预览与审计区分三态（发送 / 条件跳过 / 停用 / 空白）。 */
enum class StEntryRenderStatus { SENT, DISABLED, SKIPPED_CONDITION, SKIPPED_BLANK }

/** 单条预设条目在一次渲染中的结果。 */
data class StRenderedEntry(
    val identifier: String,
    val name: String,
    val role: String,
    val enabled: Boolean,
    val renderedText: String,
    val rawLength: Int,
    val status: StEntryRenderStatus = when {
        !enabled -> StEntryRenderStatus.DISABLED
        renderedText.isBlank() -> StEntryRenderStatus.SKIPPED_BLANK
        else -> StEntryRenderStatus.SENT
    },
    /** 条件触发条目实际命中的关键词；无条件条目为空。 */
    val matchedTriggerWords: List<String> = emptyList(),
    /** 条件未命中被跳过时，未匹配的关键词（用于解释跳过原因）。 */
    val skippedTriggerWords: List<String> = emptyList()
)

/** 按条目渲染后的完整结果。 */
data class StEntriesRenderResult(
    val entries: List<StRenderedEntry>,
    val messages: List<com.mozhi.reader.ai.client.ChatMessage>,
    val warnings: List<String>,
    val variables: Map<String, String>
)