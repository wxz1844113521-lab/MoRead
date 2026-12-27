package com.mozhi.reader.ai.stpreset

/**
 * 推导互斥单选组与预设变量之间的双向联动关系（直接内联 setvar 优先，通用语义与候选值对齐兜底）。
 */
internal object StPresetMutexVariableLinker {

    private val suffixStripRegex = Regex(
        """(开关|模式|选项|切换|选择|设置|规则|互斥|方案|配置|switch|toggle|mode|option|setting|config)$""",
        RegexOption.IGNORE_CASE
    )
    private val dimensionSynonyms: List<Set<String>> = listOf(
        setOf("bubble", "bub", "气泡", "对话气泡"),
        setOf("egg", "easter", "easteregg", "彩蛋"),
        setOf("engine", "引擎"),
        setOf("carrier", "载体", "画面载体"),
        setOf("carrier_single", "single_carrier", "单格载体", "单图载体", "smode"),
        setOf("carrier_multi", "multi_carrier", "多格载体", "多图载体", "mmode"),
        setOf("mode", "creation", "创作", "创作模式"),
        setOf("style", "画风", "风格"),
        setOf("layout", "排版", "版式")
    )
    private val optionSynonyms: List<Set<String>> = listOf(
        setOf("single", "单格", "单图", "单帧"),
        setOf("multi", "多格", "多图", "连环", "分格"),
        setOf("rot", "rotate", "rotation", "轮换"),
        setOf("comic", "manga", "漫画", "条漫"),
        setOf("cg", "pure", "插画", "纯插图", "立绘"),
        setOf("on", "true", "yes", "开", "开启", "启用", "是"),
        setOf("off", "false", "no", "关", "关闭", "停用", "否")
    )

    fun attachLinks(
        groups: List<StQuickMutexGroup>,
        variables: List<StQuickVarControl>,
        allEntrySetVars: Map<String, Map<String, String>>,
        allIfValues: Map<String, Set<String>>
    ): List<StQuickMutexGroup> {
        val quickVars = variables.filter { it.kind == StQuickVarKind.TOGGLE || it.kind == StQuickVarKind.CHOICE }
        if (quickVars.isEmpty()) return groups

        val claimed = mutableSetOf<String>()
        return groups.map { group ->
            val available = quickVars.filter { it.key !in claimed }
            val linked = findDirectSetVarLink(group, available, allEntrySetVars)
                ?: findSemanticVariableLink(group, available, allIfValues)
            if (linked != null) {
                linked.linkedVariableKey?.let(claimed::add)
                linked
            } else {
                group
            }
        }
    }

    private fun findDirectSetVarLink(
        group: StQuickMutexGroup,
        quickVars: List<StQuickVarControl>,
        allEntrySetVars: Map<String, Map<String, String>>
    ): StQuickMutexGroup? {
        val quickKeys = quickVars.map { it.key }.toSet()
        val optionVarValues = group.options.associate { opt ->
            val merged = LinkedHashMap<String, String>()
            opt.entryIdentifiers.forEach { id ->
                allEntrySetVars[id].orEmpty().forEach { (k, v) ->
                    if (k in quickKeys && k !in merged) merged[k] = v
                }
            }
            opt.id to merged
        }
        val key = quickKeys.firstOrNull { candidate ->
            group.options.mapNotNull { optionVarValues[it.id]?.get(candidate) }.distinct().size >= 2
        } ?: return null

        val updated = group.options.map { opt ->
            val hint = optionVarValues[opt.id]?.get(key)
            if (hint != null) opt.copy(variableHints = opt.variableHints + (key to hint)) else opt
        }
        return group.copy(options = updated, linkedVariableKey = key)
    }

    private fun findSemanticVariableLink(
        group: StQuickMutexGroup,
        quickVars: List<StQuickVarControl>,
        allIfValues: Map<String, Set<String>>
    ): StQuickMutexGroup? {
        val groupTokens = extractDimensionTokens(group.id, group.label)
        val matchedByName = quickVars.firstOrNull { v ->
            dimensionTokensMatch(groupTokens, extractDimensionTokens(v.key, v.key))
        }
        if (matchedByName != null) {
            bindVariableToGroup(group, matchedByName, allIfValues)?.let { return it }
        }
        for (variable in quickVars) {
            if (variable.kind != StQuickVarKind.CHOICE) continue
            val pool = (variable.choiceOptions + allIfValues[variable.key].orEmpty()).distinct()
            if (pool.size < 2) continue
            val pairs = group.options.map { opt -> opt to matchOptionToChoiceValue(opt, pool) }
            val values = pairs.mapNotNull { it.second }.distinct()
            if (pairs.all { it.second != null } && values.size == group.options.size) {
                val updated = pairs.map { (opt, value) ->
                    opt.copy(variableHints = opt.variableHints + (variable.key to value!!))
                }
                return group.copy(options = updated, linkedVariableKey = variable.key)
            }
        }
        return null
    }

    private fun bindVariableToGroup(
        group: StQuickMutexGroup,
        variable: StQuickVarControl,
        allIfValues: Map<String, Set<String>>
    ): StQuickMutexGroup? {
        if (variable.kind == StQuickVarKind.TOGGLE && group.isBinaryToggle) {
            val style = variable.toggleStyle ?: return null
            val updated = group.options.map { opt ->
                val value = if (opt.togglePolarity == true) style.onValue else style.offValue
                opt.copy(variableHints = opt.variableHints + (variable.key to value))
            }
            return group.copy(options = updated, linkedVariableKey = variable.key)
        }
        if (variable.kind == StQuickVarKind.CHOICE) {
            val pool = (variable.choiceOptions + allIfValues[variable.key].orEmpty()).distinct()
            val updated = group.options.map { opt ->
                val value = matchOptionToChoiceValue(opt, pool) ?: opt.label
                opt.copy(variableHints = opt.variableHints + (variable.key to value))
            }
            if (updated.mapNotNull { it.variableHints[variable.key] }.distinct().size >= 2) {
                return group.copy(options = updated, linkedVariableKey = variable.key)
            }
        }
        return null
    }

    private fun matchOptionToChoiceValue(option: StQuickMutexOption, pool: List<String>): String? {
        if (pool.isEmpty()) return null
        val optTokens = extractOptionTokens(option.id.substringAfter("::", option.id), option.label)
        pool.firstOrNull { it.equals(option.label, ignoreCase = true) }?.let { return it }
        return pool.firstOrNull { optionTokensMatch(optTokens, extractOptionTokens(it, it)) }
    }

    private fun extractDimensionTokens(idPart: String, label: String): Set<String> {
        val tokens = linkedSetOf<String>()
        fun addWhole(raw: String) {
            val cleaned = raw.lowercase()
                .replace(Regex("""^gate:[^:]+:"""), "")
                .replace(Regex("""^named:|^custom:"""), "")
                .trim()
            if (cleaned.isEmpty()) return
            tokens += cleaned
            val stripped = cleaned.replace(suffixStripRegex, "").trim('_', '-', ' ')
            if (stripped.isNotEmpty()) tokens += stripped
        }
        addWhole(idPart)
        addWhole(label)
        return tokens
    }

    private fun extractOptionTokens(idPart: String, label: String): Set<String> {
        val tokens = linkedSetOf<String>()
        fun addParts(raw: String) {
            val cleaned = raw.lowercase().trim()
            if (cleaned.isEmpty()) return
            tokens += cleaned
            val stripped = cleaned.replace(suffixStripRegex, "").trim('_', '-', ' ')
            if (stripped.isNotEmpty()) tokens += stripped
            cleaned.split('_', '-', ' ', '·', '・').forEach { part ->
                val p = part.replace(suffixStripRegex, "").trim()
                if (p.length >= 2 || p.any { it.code > 127 }) tokens += p
            }
        }
        addParts(idPart)
        addParts(label)
        return tokens
    }

    private fun dimensionTokensMatch(a: Set<String>, b: Set<String>): Boolean =
        a.any { it in b } || a.any { ta -> b.any { tb -> dimensionSynonyms.any { ta in it && tb in it } } }

    private fun optionTokensMatch(a: Set<String>, b: Set<String>): Boolean =
        a.any { it in b } || a.any { ta ->
            b.any { tb ->
                (ta.length >= 2 && tb.length >= 2 && (ta.contains(tb) || tb.contains(ta))) ||
                    optionSynonyms.any { ta in it && tb in it }
            }
        }
}
