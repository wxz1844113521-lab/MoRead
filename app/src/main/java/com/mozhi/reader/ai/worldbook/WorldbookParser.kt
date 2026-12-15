package com.mozhi.reader.ai.worldbook

import java.security.MessageDigest
import kotlinx.serialization.json.*

object WorldbookParser {
    private val json = Json

    fun parse(text: String, sourceName: String): WorldbookParseResult {
        val root = runCatching { json.parseToJsonElement(text.removePrefix("\uFEFF")) as? JsonObject }
            .getOrElse { throw WorldbookImportException("JSON 解析失败；请选择有效的世界书 JSON") }
            ?: throw WorldbookImportException("世界书根节点必须是对象")
        val elements = when (val entries = root["entries"]) {
            is JsonObject -> entries.entries.map { it.key to it.value }
            is JsonArray -> entries.mapIndexed { index, value -> index.toString() to value }
            else -> throw WorldbookImportException("entries 必须是数字键对象或数组")
        }
        val warnings = mutableListOf<String>()
        val parsedEntries = elements.map { (sourceKey, element) ->
            val fields = element as? JsonObject
                ?: throw WorldbookImportException("条目 $sourceKey 必须是对象；导入已取消，未丢弃条目")
            if (sourceKey.toLongOrNull() == null) warnings += "条目键 $sourceKey 不是数字，仍按源顺序保留"
            val content = fields["content"]?.let {
                (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content
                    ?: throw WorldbookImportException("条目 $sourceKey 的 content 必须是字符串")
            }.orEmpty()
            val disabled = fields["disable"]?.let {
                (it as? JsonPrimitive)?.takeUnless(JsonPrimitive::isString)?.booleanOrNull
                    ?: throw WorldbookImportException("条目 $sourceKey 的 disable 必须是布尔值")
            } ?: false
            val title = fields.stringValue("comment").ifBlank { fields.stringValue("name") }
                .ifBlank { "规则 $sourceKey" }
            WorldbookEntry(
                id = sourceKey,
                title = title,
                sourceEnabled = !disabled,
                content = content,
                stage = WorldbookStage.UNSUPPORTED,
                rawFields = fields,
                warnings = compatibilityWarnings(fields, content)
            )
        }
        if (parsedEntries.isEmpty()) warnings += "规则集没有条目"
        if (root.keys.any { it != "entries" }) warnings += "附件顶层字段原样保留，不作为可执行配置"
        val fingerprint = sha256(text)
        val document = WorldbookDocument(
            id = fingerprint.take(24),
            name = root.stringValue("name").ifBlank { root.stringValue("title") }.ifBlank { sourceName },
            sourceName = sourceName,
            sourceFingerprint = fingerprint,
            entries = parsedEntries,
            sourceRoot = root,
            importWarnings = warnings,
            unknownFields = JsonObject(root.filterKeys { it != "entries" })
        )
        return WorldbookParseResult(document, warnings)
    }

    fun encode(document: WorldbookDocument): String {
        return document.sourceRoot.toString()
    }

    private fun compatibilityWarnings(fields: JsonObject, content: String): List<String> = buildList {
        if (content.isBlank()) add("规则正文为空")
        if ((fields["constant"] as? JsonPrimitive)?.booleanOrNull != true) {
            add("非 constant 条目的关键词/条件触发尚未支持；启用后需显式确认常驻使用")
        }
        val preserved = fields.keys - setOf("content", "comment", "name", "uid", "id", "disable", "constant")
        if (preserved.isNotEmpty()) add("其余源字段仅保留，未模拟酒馆的匹配、位置、递归、概率或脚本行为")
    }

    private fun JsonObject.stringValue(key: String): String =
        (this[key] as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content.orEmpty()
}

internal fun sha256(text: String): String = MessageDigest.getInstance("SHA-256")
    .digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
