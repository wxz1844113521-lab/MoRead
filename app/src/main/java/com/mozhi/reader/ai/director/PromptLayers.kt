package com.mozhi.reader.ai.director

import com.mozhi.reader.ai.lorebook.LoreEntry

/** Six rule layers from broadest to most specific; later layers win when facts conflict. */
enum class PromptLayer(val label: String) {
    GLOBAL("全局规则"),
    STYLE_PRESET("画风预设"),
    BOOK_LORE("视觉设定集（全局与本书）"),
    CHARACTER_DNA("角色 DNA"),
    CHAPTER_STATE("章节状态"),
    SHOT_OVERRIDE("单张插图覆盖")
}

data class PromptLayerInput(
    val layer: PromptLayer,
    val title: String,
    val source: String,
    val content: String,
    val enabled: Boolean = true,
    val priority: Int = 100,
    /** Explicit facts (e.g. "outfit" -> "white shirt") used to detect contradictions between layers. */
    val facts: Map<String, String> = emptyMap()
)

data class PromptConflict(val layerA: PromptLayer, val layerB: PromptLayer, val fact: String, val valueA: String, val valueB: String) {
    val description: String get() = "${layerB.label}「$valueB」与${layerA.label}「$valueA」在 $fact 上不一致"
}

data class PromptLayerPreview(
    val layers: List<PromptLayerInput>,
    val resolvedPrompt: String,
    val unresolvedVariables: List<String>,
    val conflicts: List<PromptConflict>
)

/** Resolves `{{name}}` / `{{name=default}}` / `{{name:default}}` variables in prompt text. */
object PromptVariables {
    private val PATTERN = Regex("""\{\{\s*([A-Za-z0-9_\-.]+)\s*(?:[=:]\s*([^}]*))?\}\}""")

    fun keys(text: String): List<String> = PATTERN.findAll(text).map { it.groupValues[1] }.distinct().toList()

    fun resolve(text: String, values: Map<String, String>): String =
        PATTERN.replace(text) { match ->
            val name = match.groupValues[1]
            val fallback = match.groupValues[2]
            values[name]?.takeIf { it.isNotEmpty() } ?: fallback.ifEmpty { match.value }
        }

    fun unresolved(text: String, values: Map<String, String>): List<String> = PATTERN.findAll(text)
        .filter { match ->
            val name = match.groupValues[1]
            val fallback = match.groupValues[2]
            values[name].isNullOrEmpty() && fallback.isEmpty()
        }
        .map { it.groupValues[1] }
        .distinct()
        .toList()

    /** Parses a user-edited `key=value` per line block; blank lines and `#` comments are ignored. */
    fun parseAssignments(raw: String): Map<String, String> = raw.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .mapNotNull { line ->
            val index = line.indexOf('=')
            if (index <= 0) null else line.substring(0, index).trim() to line.substring(index + 1).trim()
        }
        .filter { it.first.isNotEmpty() }
        .toMap()

    fun formatAssignments(values: Map<String, String>): String =
        values.entries.sortedBy { it.key }.joinToString("\n") { "${it.key}=${it.value}" }
}

object PromptRuleEngine {
    /** Resolves variables, drops disabled/blank layers, orders broad→specific and joins the prompt. */
    fun compose(layers: List<PromptLayerInput>, variables: Map<String, String> = emptyMap()): PromptLayerPreview {
        val active = layers.filter { it.enabled }
            .map { it.copy(content = PromptVariables.resolve(it.content, variables).trim()) }
            .filter { it.content.isNotEmpty() || it.facts.isNotEmpty() }
            .sortedWith(compareBy<PromptLayerInput> { it.layer.ordinal }.thenByDescending { it.priority })
        val unresolved = active.flatMap { PromptVariables.unresolved(it.content, variables) }.distinct()
        val conflicts = detectConflicts(active)
        return PromptLayerPreview(
            layers = active,
            resolvedPrompt = active.map { it.content }.filter { it.isNotEmpty() }.distinct().joinToString("\n\n"),
            unresolvedVariables = unresolved,
            conflicts = conflicts
        )
    }

    /** A fact (outfit / hair colour / location …) declared differently by two enabled layers conflicts. */
    fun detectConflicts(layers: List<PromptLayerInput>): List<PromptConflict> {
        val conflicts = mutableListOf<PromptConflict>()
        for (i in layers.indices) {
            for (j in i + 1 until layers.size) {
                val a = layers[i]
                val b = layers[j]
                if (a.layer == b.layer) continue
                a.facts.forEach { (fact, valueA) ->
                    val valueB = b.facts[fact] ?: return@forEach
                    if (!valueA.equals(valueB, ignoreCase = true)) {
                        conflicts += PromptConflict(a.layer, b.layer, fact, valueA, valueB)
                    }
                }
            }
        }
        return conflicts
    }

    /** Cheap lorebook sanity check: duplicate titles or trigger keys shared by different enabled entries. */
    fun detectLoreConflicts(entries: List<LoreEntry>): List<String> {
        val enabled = entries.filter { it.enabled }
        val issues = mutableListOf<String>()
        enabled.groupBy { it.title.trim() }.filter { it.key.isNotEmpty() && it.value.size > 1 }
            .forEach { (title, group) -> issues += "同名条目「$title」存在 ${group.size} 条" }
        val keyOwners = mutableMapOf<String, MutableSet<String>>()
        enabled.filter { !it.isConstant }.forEach { entry ->
            entry.keys.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.forEach { key ->
                keyOwners.getOrPut(key) { mutableSetOf() } += entry.title.ifBlank { entry.id }
            }
        }
        keyOwners.filter { it.value.size > 1 }.forEach { (key, owners) ->
            issues += "触发词「$key」同时属于：${owners.joinToString("、")}"
        }
        return issues
    }
}