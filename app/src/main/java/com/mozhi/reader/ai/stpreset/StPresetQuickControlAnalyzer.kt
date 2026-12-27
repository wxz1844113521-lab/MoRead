package com.mozhi.reader.ai.stpreset

/**
 * 通用 ST 预设快捷调节分析器：不写死任何社区预设名称，将预设变量自动分流为
 * 开关 / 数字 / 短选项 / 高级长文本，并协同 [StPresetMutexDetector] 构建快捷控制摘要。
 */
object StPresetQuickControlAnalyzer {

    private const val MAX_SHORT_CHOICE_LENGTH = 24
    private val integerRegex = Regex("""^-?\d{1,4}$""")
    private val pureAsciiSnakeRegex = Regex("""^[a-zA-Z][a-zA-Z0-9]*_[a-zA-Z0-9_]+$""")
    private val pureAsciiNameRegex = Regex("""^[a-zA-Z0-9_.-]+$""")
    private val ifCompareRegex = Regex(
        """\{@if\s+(?:\{@get(?:global)?var::([^{}@]+?)@\}|\{\{get(?:global)?var::([^{}]+?)\}\}|([^\s=!@{}]+))\s*(?:==|!=)\s*["']?([^"'@}]+?)["']?\s*@\}""",
        RegexOption.IGNORE_CASE
    )
    private val setVarLineRegex = Regex(
        """(?:\{@(?:set|setglobal)var::|\{\{(?:set|setglobal)var::)([^{}@:]+?)::""",
        RegexOption.IGNORE_CASE
    )
    private val parenGroupRegex = Regex("""（([^（）]{2,120})）|\(([^()]{2,120})\)""")
    private val bracketNoteRegex = Regex("""\[[^\[\]]*]|【[^【】]*】""")
    private val enumLeadingIndexRegex = Regex("""^(?:\d+[.、)）]|[①②③④⑤⑥⑦⑧⑨⑩]|[-•·])\s*""")
    private val toggleNameHints = listOf("开关", "启用", "开启", "关闭", "switch", "toggle", "enable")
    private val techKeyKeywords = listOf(
        "后缀", "前缀", "括号", "勿动", "内部", "协议", "命令", "路径", "占位", "宏",
        "标签名", "分隔符", "工作区", "编译器", "拼接", "包装"
    )
    private val asciiTechTokens = setOf(
        "tag", "xml", "json", "cmd", "command", "path", "dir", "workspace", "compiler",
        "payload", "hidden", "think", "cot", "macro", "prefix", "suffix", "bracket",
        "internal", "proto", "protocol", "debug", "raw", "regex", "tpl", "template",
        "placeholder", "header", "footer", "wrapper", "schema", "token", "delimiter", "marker"
    )
    private val togglePairs = listOf(
        StQuickToggleStyle("开", "关"),
        StQuickToggleStyle("开启", "关闭"),
        StQuickToggleStyle("启用", "停用"),
        StQuickToggleStyle("是", "否"),
        StQuickToggleStyle("on", "off"),
        StQuickToggleStyle("true", "false"),
        StQuickToggleStyle("yes", "no")
    )
    internal val onTokens = setOf("开", "开启", "启用", "是", "on", "true", "yes", "enable", "enabled", "open")
    internal val offTokens = setOf("关", "关闭", "停用", "否", "off", "false", "no", "disable", "disabled", "close")

    /** 分析整份预设文档，输出快捷调节摘要。 */
    fun analyze(doc: StPresetDocument): StQuickControlSummary {
        val allEntrySetVars = collectAllEntrySetVars(doc.entries)
        val allIfValues = collectAllIfCandidateValues(doc.entries)
        val commentCandidates = collectCommentCandidateValues(doc.entries)
        val variables = classifyVariables(doc, allEntrySetVars, allIfValues, commentCandidates)
        val mutexGroups = StPresetMutexDetector.detectAndLink(
            doc = doc,
            variables = variables,
            allEntrySetVars = allEntrySetVars,
            allIfValues = allIfValues
        )

        val toggleVars = variables.filter { it.kind == StQuickVarKind.TOGGLE }
        val numberVars = variables.filter { it.kind == StQuickVarKind.NUMBER }
        val choiceVars = variables.filter { it.kind == StQuickVarKind.CHOICE }
        val advancedVars = variables.filter { it.kind == StQuickVarKind.ADVANCED_LONG_TEXT }
        val matchedSnapshotId = StPresetQuickControlApplier.findMatchedSnapshotId(doc)

        val hasQuickControls = mutexGroups.isNotEmpty() ||
            toggleVars.isNotEmpty() ||
            numberVars.isNotEmpty() ||
            choiceVars.isNotEmpty() ||
            doc.snapshots.isNotEmpty()

        return StQuickControlSummary(
            hasQuickControls = hasQuickControls,
            mutexGroups = mutexGroups,
            toggleVars = toggleVars,
            numberVars = numberVars,
            choiceVars = choiceVars,
            advancedVars = advancedVars,
            snapshots = doc.snapshots,
            matchedSnapshotId = matchedSnapshotId
        )
    }

    internal fun isToggleOnValue(value: String, style: StQuickToggleStyle): Boolean {
        val lower = value.trim().lowercase()
        if (lower == style.onValue.lowercase()) return true
        if (lower == style.offValue.lowercase()) return false
        return lower in onTokens || lower == "1"
    }

    private fun classifyVariables(
        doc: StPresetDocument,
        allEntrySetVars: Map<String, Map<String, String>>,
        allIfValues: Map<String, Set<String>>,
        commentCandidates: Map<String, Set<String>>
    ): List<StQuickVarControl> {
        val defaults = StPresetTemplateEngine.collectSetVars(doc)
        val seenKeys = mutableSetOf<String>()
        val items = mutableListOf<Triple<String, String, String>>()
        defaults.forEach { def ->
            seenKeys += def.key
            items += Triple(def.key, def.value, def.entryName)
        }
        doc.variableOverrides.forEach { (key, value) ->
            val trimmedKey = key.trim()
            if (trimmedKey.isNotEmpty() && trimmedKey !in seenKeys && value.isNotBlank()) {
                seenKeys += trimmedKey
                items += Triple(trimmedKey, "", "")
            }
        }

        val allValuesByKey = mutableMapOf<String, LinkedHashSet<String>>()
        allEntrySetVars.values.forEach { map ->
            map.forEach { (k, v) ->
                if (isShortChoiceValue(v)) allValuesByKey.getOrPut(k) { linkedSetOf() }.add(v)
            }
        }
        allIfValues.forEach { (k, values) ->
            values.filter(::isShortChoiceValue).forEach { v ->
                allValuesByKey.getOrPut(k) { linkedSetOf() }.add(v)
            }
        }
        commentCandidates.forEach { (k, values) ->
            values.filter(::isShortChoiceValue).forEach { v ->
                allValuesByKey.getOrPut(k) { linkedSetOf() }.add(v)
            }
        }

        return items.map { (key, defaultVal, entryName) ->
            val overrideVal = doc.variableOverrides[key]?.trim()?.takeIf { it.isNotEmpty() }
            val currentVal = overrideVal ?: defaultVal
            val isOverridden = overrideVal != null && overrideVal != defaultVal
            classifySingleVariable(
                key = key,
                defaultValue = defaultVal,
                currentValue = currentVal,
                isOverridden = isOverridden,
                entryName = entryName,
                candidateValues = allValuesByKey[key].orEmpty()
            )
        }
    }

    private fun classifySingleVariable(
        key: String,
        defaultValue: String,
        currentValue: String,
        isOverridden: Boolean,
        entryName: String,
        candidateValues: Set<String>
    ): StQuickVarControl {
        if (isLongOrTemplateText(defaultValue) ||
            isLongOrTemplateText(currentValue) ||
            isTechnicalOrEmptyVariable(key, defaultValue, currentValue, entryName)
        ) {
            return StQuickVarControl(
                key = key,
                defaultValue = defaultValue,
                currentValue = currentValue,
                isOverridden = isOverridden,
                entryName = entryName,
                kind = StQuickVarKind.ADVANCED_LONG_TEXT
            )
        }

        val toggle = detectToggleStyle(key, currentValue) ?: detectToggleStyle(key, defaultValue)
        if (toggle != null) {
            return StQuickVarControl(
                key = key,
                defaultValue = defaultValue,
                currentValue = currentValue,
                isOverridden = isOverridden,
                entryName = entryName,
                kind = StQuickVarKind.TOGGLE,
                toggleStyle = toggle,
                isToggleOn = isToggleOnValue(currentValue, toggle)
            )
        }

        val number = currentValue.trim().takeIf { integerRegex.matches(it) }?.toIntOrNull()
        val defaultIsNumericOrEmpty = defaultValue.isBlank() || integerRegex.matches(defaultValue.trim())
        if (number != null && defaultIsNumericOrEmpty) {
            return StQuickVarControl(
                key = key,
                defaultValue = defaultValue,
                currentValue = currentValue,
                isOverridden = isOverridden,
                entryName = entryName,
                kind = StQuickVarKind.NUMBER,
                numberValue = number,
                suggestedRange = buildNumberRange(number)
            )
        }

        val choices = linkedSetOf<String>()
        if (defaultValue.isNotBlank() && isShortChoiceValue(defaultValue)) choices += defaultValue.trim()
        if (currentValue.isNotBlank() && isShortChoiceValue(currentValue)) choices += currentValue.trim()
        candidateValues.forEach { if (it.isNotBlank()) choices += it.trim() }

        return StQuickVarControl(
            key = key,
            defaultValue = defaultValue,
            currentValue = currentValue,
            isOverridden = isOverridden,
            entryName = entryName,
            kind = StQuickVarKind.CHOICE,
            choiceOptions = choices.toList()
        )
    }

    /** 将底层技术字段、拼接辅助词、勿动条目辅助值及空值变量降噪进「高级参数」。 */
    internal fun isTechnicalOrEmptyVariable(
        key: String,
        defaultValue: String,
        currentValue: String,
        entryName: String
    ): Boolean {
        val trimmedKey = key.trim()
        if (defaultValue.isBlank() && currentValue.isBlank()) return true
        if (pureAsciiSnakeRegex.matches(trimmedKey)) return true
        if (pureAsciiNameRegex.matches(trimmedKey)) {
            val tokens = trimmedKey.lowercase().split('_', '-', '.').filter(String::isNotBlank)
            if (tokens.any { it in asciiTechTokens }) return true
        }
        if (techKeyKeywords.any { trimmedKey.contains(it) }) return true
        if (entryName.contains("勿动")) {
            val isUserToggle = detectToggleStyle(trimmedKey, currentValue) != null ||
                detectToggleStyle(trimmedKey, defaultValue) != null
            val isUserNumber = currentValue.trim().let { it.isNotEmpty() && integerRegex.matches(it) } &&
                (defaultValue.isBlank() || integerRegex.matches(defaultValue.trim()))
            if (!isUserToggle && !isUserNumber && looksLikeConcatHelper(defaultValue, currentValue)) {
                return true
            }
        }
        return false
    }

    private fun looksLikeConcatHelper(defaultValue: String, currentValue: String): Boolean {
        val sample = currentValue.ifBlank { defaultValue }
        if (sample.isBlank()) return true
        if (sample.first().isWhitespace() || sample.last().isWhitespace()) return true
        if (sample.any { it in "()[]{}<>|;\\/" }) return true
        if (sample.startsWith(",") || sample.startsWith("，") || sample.endsWith(",") || sample.endsWith("，")) return true
        if (pureAsciiNameRegex.matches(sample.trim()) || sample.all { it.code < 128 }) return true
        return false
    }

    private fun isLongOrTemplateText(value: String): Boolean {
        if (value.isEmpty()) return false
        if (value.contains('\n') || value.contains('\r')) return true
        if (value.length > MAX_SHORT_CHOICE_LENGTH) return true
        if (value.contains("{@") || value.contains("{{")) return true
        if (value.contains('<') && value.contains('>')) return true
        return false
    }

    private fun isShortChoiceValue(value: String): Boolean =
        value.isNotBlank() && !isLongOrTemplateText(value.trim())

    private fun detectToggleStyle(key: String, rawValue: String): StQuickToggleStyle? {
        val trimmed = rawValue.trim()
        if (trimmed.isEmpty()) return null
        val lower = trimmed.lowercase()
        for (pair in togglePairs) {
            if (lower == pair.onValue.lowercase() || lower == pair.offValue.lowercase()) {
                val upperCase = trimmed.any(Char::isLetter) && trimmed == trimmed.uppercase()
                return if (upperCase) {
                    StQuickToggleStyle(pair.onValue.uppercase(), pair.offValue.uppercase())
                } else {
                    pair
                }
            }
        }
        val keyLower = key.lowercase()
        if ((trimmed == "0" || trimmed == "1") && toggleNameHints.any { keyLower.contains(it) }) {
            return StQuickToggleStyle("1", "0")
        }
        return null
    }

    private fun buildNumberRange(current: Int): IntRange = when {
        current < 0 -> (current - 10)..maxOf(10, current + 10)
        current <= 20 -> 0..maxOf(12, current + 5)
        current <= 50 -> 0..maxOf(50, current + 10)
        else -> maxOf(0, current - 20)..(current + 20)
    }

    private fun collectAllEntrySetVars(entries: List<StPresetEntry>): Map<String, Map<String, String>> {
        val map = LinkedHashMap<String, Map<String, String>>()
        entries.forEach { entry ->
            val vars = LinkedHashMap<String, String>()
            StChatu8Compat.collectSetVars(entry.content) { key, value ->
                if (key.isNotEmpty() && key !in vars) vars[key] = value
            }
            if (vars.isNotEmpty()) map[entry.identifier] = vars
        }
        return map
    }

    private fun collectAllIfCandidateValues(entries: List<StPresetEntry>): Map<String, Set<String>> {
        val map = mutableMapOf<String, LinkedHashSet<String>>()
        entries.forEach { entry ->
            ifCompareRegex.findAll(entry.content).forEach { match ->
                val key = listOf(match.groupValues[1], match.groupValues[2], match.groupValues[3])
                    .firstOrNull { it.isNotBlank() }?.trim().orEmpty()
                val value = match.groupValues[4].trim()
                if (key.isNotEmpty() && value.isNotEmpty()) {
                    map.getOrPut(key) { linkedSetOf() }.add(value)
                }
            }
        }
        return map
    }

    /**
     * 从定义变量的条目原文注释与相邻说明行中提取括号内斜杠分隔的枚举候选值，
     * 如 `拍立得三档款式状态（轻小表情[现款默认] / 浓Emo贴纸 / 纯净无字）` -> `[轻小表情, 浓Emo贴纸, 纯净无字]`。
     */
    internal fun collectCommentCandidateValues(entries: List<StPresetEntry>): Map<String, Set<String>> {
        val map = mutableMapOf<String, LinkedHashSet<String>>()
        entries.forEach { entry ->
            val lines = entry.content.lines()
            for (idx in lines.indices) {
                val line = lines[idx]
                val matches = setVarLineRegex.findAll(line).toList()
                if (matches.isEmpty()) continue
                val key = matches.first().groupValues[1].trim()
                if (key.isEmpty()) continue

                val sameLineValues = extractSlashEnums(line)
                if (sameLineValues.size >= 2) {
                    map.getOrPut(key) { linkedSetOf() }.addAll(sameLineValues)
                    continue
                }
                // 回溯紧邻的 1~2 行注释/说明（遇到另一条 setvar 立即停止，防止串行误绑）
                var lookback = idx - 1
                var inspected = 0
                while (lookback >= 0 && inspected < 2) {
                    val prev = lines[lookback].trim()
                    if (prev.isEmpty()) {
                        lookback--
                        continue
                    }
                    if (setVarLineRegex.containsMatchIn(prev)) break
                    val extracted = extractSlashEnums(prev)
                    if (extracted.size >= 2) {
                        map.getOrPut(key) { linkedSetOf() }.addAll(extracted)
                        break
                    }
                    inspected++
                    lookback--
                }
            }
        }
        return map
    }

    internal fun extractSlashEnums(text: String): List<String> {
        val results = linkedSetOf<String>()
        parenGroupRegex.findAll(text).forEach { match ->
            val inner = (match.groupValues[1].ifBlank { match.groupValues[2] }).trim()
            val sep = when {
                inner.contains('/') -> '/'
                inner.contains('／') -> '／'
                inner.contains('｜') -> '｜'
                inner.contains('|') -> '|'
                else -> return@forEach
            }
            val parsed = inner.split(sep).mapNotNull { rawItem ->
                val cleaned = rawItem
                    .replace(bracketNoteRegex, "")
                    .trim()
                    .replace(enumLeadingIndexRegex, "")
                    .trim(' ', '"', '\'', '「', '」', '“', '”', '‘', '’')
                cleaned.takeIf { isShortChoiceValue(it) && it.length <= 18 }
            }
            if (parsed.size >= 2) results.addAll(parsed)
        }
        return results.toList()
    }
}
