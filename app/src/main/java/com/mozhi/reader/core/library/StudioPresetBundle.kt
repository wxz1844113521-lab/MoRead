package com.mozhi.reader.core.library

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 生图工作台的整包预设。
 *
 * 只保存「怎么写提示词」的资料：素材、宏规则、提示词通道、词库（含词条）、
 * 画风模板和提示词库。插图原图、参考图二进制、API Key 都不在包内。
 *
 * 包内不保存任何数据库主键与 bookId：导入时全部重新生成，素材与提示词一律
 * 变成通用条目，避免在另一台设备上指向不存在的书或图片。
 */
@Serializable
data class StudioPresetBundle(
    val format: String = StudioPresetCodec.FORMAT,
    val version: Int = StudioPresetCodec.VERSION,
    val exportedAt: Long = 0,
    val materials: List<PresetMaterial> = emptyList(),
    val macroRules: List<PresetMacroRule> = emptyList(),
    val promptChannels: List<PresetPromptChannel> = emptyList(),
    val lexiconPacks: List<PresetLexiconPack> = emptyList(),
    val styleTemplates: List<PresetStyleTemplate> = emptyList(),
    val prompts: List<PresetPrompt> = emptyList()
) {
    val isEmpty: Boolean
        get() = materials.isEmpty() && macroRules.isEmpty() && promptChannels.isEmpty() &&
            lexiconPacks.isEmpty() && styleTemplates.isEmpty() && prompts.isEmpty()
}

@Serializable
data class PresetMaterial(
    val name: String,
    val category: String = "OTHER",
    val kind: String = "OTHER",
    val partsJson: String = "{}",
    val trigger: String = "",
    val aliases: String = "",
    val description: String = "",
    /** 包内素材名，导入时按名称重映射为新的素材 id。 */
    val boundOutfitNames: List<String> = emptyList(),
    val triggerMode: String = "ALWAYS",
    val enabled: Boolean = true,
    val positive: String = "",
    val negative: String = "",
    val notes: String = "",
    val tags: String = "",
    /** 共享图片库的图片 ID；同一台设备恢复时仍可用，跨设备时可能失效。 */
    val referenceIds: List<String> = emptyList(),
    val favorite: Boolean = false
)

@Serializable
data class PresetMacroRule(
    val kind: String,
    val name: String,
    val description: String = "",
    val targetPartsJson: String = "[]",
    val sortOrder: Int = 0
)

@Serializable
data class PresetPromptChannel(
    val name: String,
    val kind: String = "STORY",
    val triggerMode: String = "ALWAYS",
    val keywords: String = "",
    val scanDepth: Int = 2,
    val position: Int = 1,
    val depth: Int = 0,
    val role: Int = 0,
    val sortOrder: Int = 10,
    val content: String = "",
    val enabled: Boolean = true
)

@Serializable
data class PresetLexiconPack(
    val name: String,
    val category: String = "CUSTOM",
    val sourceName: String = "",
    val enabled: Boolean = true,
    val entries: List<PresetLexiconEntry> = emptyList()
)

@Serializable
data class PresetLexiconEntry(
    val tag: String,
    val label: String = "",
    val aliases: String = "",
    val category: String = "CUSTOM",
    val weight: Int = 0
)

@Serializable
data class PresetStyleTemplate(
    val name: String,
    val specJson: String
)

@Serializable
data class PresetPrompt(
    val title: String = "",
    val positive: String,
    val negative: String = "",
    val kind: String = "CUSTOM",
    val sourceText: String = "",
    /** 包内画风模板名，导入时按名称重映射；空表示没有关联模板。 */
    val styleTemplateName: String = "",
    val recipeJson: String = "",
    val useCount: Int = 0
)

/** 导入结果计数；skipped 记录名称或标签为空、无法落库的条目。 */
data class PresetImportSummary(
    val materials: Int = 0,
    val macroRules: Int = 0,
    val promptChannels: Int = 0,
    val lexiconPacks: Int = 0,
    val lexiconEntries: Int = 0,
    val styleTemplates: Int = 0,
    val prompts: Int = 0,
    val skipped: Int = 0
)

object StudioPresetCodec {
    const val FORMAT = "moread-presets"
    const val VERSION = 1

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    fun encode(bundle: StudioPresetBundle): String = json.encodeToString(StudioPresetBundle.serializer(), bundle)

    fun decode(text: String): StudioPresetBundle {
        require(text.isNotBlank()) { "预设文件为空" }
        val bundle = runCatching { json.decodeFromString(StudioPresetBundle.serializer(), text) }
            .getOrElse { error -> throw IllegalArgumentException("无法解析预设文件：${error.message.orEmpty().take(120)}") }
        require(bundle.format == FORMAT) { "这不是 MoRead 预设文件" }
        require(bundle.version in 1..VERSION) { "预设文件版本过新，请先升级 MoRead" }
        return bundle
    }
}

/**
 * 重名追加序号：`人物 (2)`、`人物 (3)`…… 已有同名时继续往后找。
 * 比较统一转小写，避免「Character」和「character」在导入后变成两条。
 */
internal fun uniquePresetName(base: String, existing: Set<String>): String {
    if (base.lowercase() !in existing) return base
    var index = 2
    while ("${base} ($index)".lowercase() in existing) index += 1
    return "$base ($index)"
}
