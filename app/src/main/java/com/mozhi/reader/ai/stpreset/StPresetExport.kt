package com.mozhi.reader.ai.stpreset

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 把已保存的 ST 多图导演预设导出为 SillyTavern 可导入的对话预设 JSON。
 *
 * 输出形态：`{"<预设名>": {"entries": [ {"uid", "name", "comment", "content", "role",
 * "disable", "enabled", "order", "identifier"}, ... ] }}`。
 *
 * 说明：解析端（[StPresetTemplateEngine.parsePreset]）读取的是 `enabled` 字段，而 ST 原生
 * 字段是 `disable`；这里两个都写，既保证往返解析不丢启用状态，也能被 ST 直接导入。
 * `variableOverrides` 属于本应用的覆盖变量，不是 ST 字段，不导出到 ST JSON。
 */
object StPresetExport {

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    private val illegalFileNameChars = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")

    /** 导出为 ST 可导入的 JSON 字符串；正文按原样保留，不做转义改写。 */
    fun toJson(doc: StPresetDocument): String {
        val entries = JsonArray(doc.entries.mapIndexed { index, entry ->
            JsonObject(
                mapOf(
                    "uid" to JsonPrimitive(index),
                    "name" to JsonPrimitive(entry.name),
                    "comment" to JsonPrimitive(entry.name),
                    "content" to JsonPrimitive(entry.content),
                    "role" to JsonPrimitive(entry.role),
                    "enabled" to JsonPrimitive(entry.enabled),
                    "disable" to JsonPrimitive(!entry.enabled),
                    "order" to JsonPrimitive(index),
                    "identifier" to JsonPrimitive(entry.identifier.ifBlank { index.toString() })
                )
            )
        })
        val presetName = doc.name.trim().ifBlank { "st-director-preset" }
        val root = JsonObject(
            mapOf(presetName to JsonObject(mapOf("entries" to entries)))
        )
        return json.encodeToString(JsonObject.serializer(), root)
    }

    /** 生成去除非法文件名字符、截断到 60 字符的 `<name>.json`。 */
    fun suggestedFileName(doc: StPresetDocument): String {
        val cleaned = doc.name.replace(illegalFileNameChars, "").trim()
        val base = cleaned.ifBlank { "st-director-preset" }.take(MAX_FILE_NAME_LENGTH)
        return "$base.json"
    }

    private const val MAX_FILE_NAME_LENGTH = 60
}
