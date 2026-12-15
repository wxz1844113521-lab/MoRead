package com.mozhi.reader.ai.worldbook

import kotlinx.serialization.json.*

object WorldbookEffectiveEngine {
    // Android 的 ICU 正则不接受未转义的 `}`，必须写成 `\}\}`。
    private val variablePattern = Regex("(?<!\\{)\\{\\{([^{}]+)\\}\\}(?!\\})")

    fun variables(text: String): Set<String> = variablePattern.findAll(text)
        .mapTo(linkedSetOf()) { it.groupValues[1].trim() }

    fun preview(
        document: WorldbookDocument,
        version: Long,
        mounted: Boolean,
        bindings: Map<String, String> = emptyMap()
    ): EffectiveWorldbookSnapshot {
        val rules = if (!mounted) emptyList() else document.entries.mapIndexedNotNull { index, entry ->
            if (!entry.enabled) return@mapIndexedNotNull null
            val values = bindings + entry.variableBindings
            val unresolved = linkedSetOf<String>()
            val rendered = variablePattern.replace(entry.content) { match ->
                val key = match.groupValues[1].trim()
                values[key]?.also { unresolved.addAll(variables(it)) } ?: run {
                    unresolved += key
                    match.value
                }
            }
            val warnings = buildList {
                addAll(entry.warnings)
                if (entry.stage == WorldbookStage.UNSUPPORTED) add("尚未映射规则阶段；此条不会注入生成字段")
                if (unresolved.isNotEmpty()) add("请在变量绑定中补齐：${unresolved.joinToString("、")}")
            }
            EffectiveWorldbookRule(entry.id, entry.title, entry.sourceEnabled, index, rendered, entry.stage,
                unresolved, entry.rawFields, warnings)
        }
        val unresolved = rules.flatMapTo(linkedSetOf()) { it.unresolvedVariables }
        val blockers = buildList {
            if (!mounted) add("请先显式挂载一份规则集")
            if (unresolved.isNotEmpty()) add("请绑定变量：${unresolved.joinToString("、")}")
            rules.filter { it.stage == WorldbookStage.UNSUPPORTED }.forEach {
                add("请为规则“${it.title}”映射阶段，或关闭该规则")
            }
            if (mounted) document.entries.filter { it.enabled && !it.useAsConstant &&
                (it.rawFields["constant"] as? JsonPrimitive)?.booleanOrNull != true }.forEach {
                add("规则“${it.title}”的条件触发未支持；请关闭，或显式同意作为常驻规则")
            }
        }
        val warnings = document.importWarnings + rules.flatMap { rule -> rule.warnings.map { "${rule.title}：$it" } }
        val fingerprint = sha256(buildJsonObject {
            put("document", Json.encodeToJsonElement(WorldbookDocument.serializer(), document))
            put("mounted", mounted)
            put("bindings", JsonObject(bindings.toSortedMap().mapValues { JsonPrimitive(it.value) }))
            put("rendered", JsonArray(rules.map { JsonPrimitive(it.renderedText) }))
        }.toString())
        return EffectiveWorldbookSnapshot(document.id, version, fingerprint, rules, unresolved, warnings,
            document.sourceFingerprint, document.unknownFields, blockers)
    }
}
