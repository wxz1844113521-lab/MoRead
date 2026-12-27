package com.mozhi.reader.ai.stpreset

/**
 * 通用互斥单选组识别器：合并用户自定义互斥组、跨槽门控前缀模式（如 `zhjgate__<维度>_<选项>__<槽位>`）
 * 与通用命名互斥模式（如 `[#NN·互斥N选1｜选项名]`），再交由 [StPresetMutexVariableLinker] 建立变量联动。
 */
internal object StPresetMutexDetector {

    private val asciiGatePrefixRegex = Regex("""^[a-zA-Z][a-zA-Z0-9]{1,20}$""")
    private val explicitMutexRegex = Regex(
        """互斥|\d+\s*选\s*1|单选|二选一|三选一|四选一|mutex|exclusive""",
        RegexOption.IGNORE_CASE
    )
    private val slotTokenRegex = Regex(
        """(?:^|[\s·・\-|/])(?:#\d+|槽位\s*\d+|slot\s*\d+|S\d{1,3})(?=$|[\s·・\-|/:：])""",
        RegexOption.IGNORE_CASE
    )

    fun detectAndLink(
        doc: StPresetDocument,
        variables: List<StQuickVarControl>,
        allEntrySetVars: Map<String, Map<String, String>>,
        allIfValues: Map<String, Set<String>>
    ): List<StQuickMutexGroup> {
        val customGroups = buildCustomGroups(doc)
        val coveredIds = customGroups.flatMapTo(mutableSetOf()) { g ->
            g.options.flatMap { it.entryIdentifiers }
        }
        val gateGroups = detectGateGroups(doc, coveredIds)
        coveredIds += gateGroups.flatMap { g -> g.options.flatMap { it.entryIdentifiers } }
        val namedGroups = detectNamedGroups(doc, coveredIds)
        return StPresetMutexVariableLinker.attachLinks(
            groups = customGroups + gateGroups + namedGroups,
            variables = variables,
            allEntrySetVars = allEntrySetVars,
            allIfValues = allIfValues
        )
    }

    private fun buildCustomGroups(doc: StPresetDocument): List<StQuickMutexGroup> {
        val byId = doc.entries.associateBy { it.identifier }
        return doc.customMutexGroups.mapNotNull { custom ->
            val validEntries = custom.entryIdentifiers.distinct().mapNotNull { byId[it] }
            if (validEntries.size < 2) return@mapNotNull null
            val options = validEntries.map { entry ->
                val label = entry.name.ifBlank { entry.identifier }
                StQuickMutexOption(
                    id = entry.identifier,
                    label = label,
                    entryIdentifiers = listOf(entry.identifier),
                    togglePolarity = inferTogglePolarity(label, entry.identifier)
                )
            }
            val (selectedId, isMixed) = resolveSelection(options, byId)
            StQuickMutexGroup(
                id = custom.id.ifBlank { "custom:${validEntries.first().identifier}" },
                label = custom.label.trim().ifBlank { validEntries.first().name.ifBlank { custom.id } },
                source = StMutexGroupSource.CUSTOM,
                options = options,
                selectedOptionId = selectedId,
                isMixed = isMixed
            )
        }
    }

    private data class ParsedGate(
        val entry: StPresetEntry,
        val prefix: String,
        val body: String,
        val explicitDim: String?,
        val explicitOpt: String?
    )

    private fun detectGateGroups(doc: StPresetDocument, excludedIds: Set<String>): List<StQuickMutexGroup> {
        val parsed = doc.entries.mapNotNull { entry ->
            if (entry.identifier in excludedIds) return@mapNotNull null
            val parts = entry.identifier.split("__")
            when {
                parts.size == 3 && asciiGatePrefixRegex.matches(parts[0]) &&
                    parts[1].isNotBlank() && parts[2].isNotBlank() ->
                    ParsedGate(entry, parts[0], parts[1], null, null)
                parts.size == 4 && asciiGatePrefixRegex.matches(parts[0]) &&
                    parts[1].isNotBlank() && parts[2].isNotBlank() && parts[3].isNotBlank() ->
                    ParsedGate(entry, parts[0], "${parts[1]}_${parts[2]}", parts[1], parts[2])
                else -> null
            }
        }
        val byPrefix = parsed.groupBy { it.prefix }.filterValues { it.size >= 2 }
        val byId = doc.entries.associateBy { it.identifier }
        val result = mutableListOf<StQuickMutexGroup>()

        byPrefix.forEach { (prefix, items) ->
            val groupedByDim = LinkedHashMap<String, MutableList<Pair<String, StPresetEntry>>>()
            resolveGateDimensions(items).forEach { (dim, opt, entry) ->
                groupedByDim.getOrPut(dim) { mutableListOf() }.add(opt to entry)
            }
            groupedByDim.forEach { (dimKey, optEntries) ->
                val byOption = LinkedHashMap<String, MutableList<StPresetEntry>>()
                optEntries.forEach { (optKey, entry) -> byOption.getOrPut(optKey) { mutableListOf() }.add(entry) }
                if (byOption.size < 2) return@forEach

                val labels = extractReadableLabels(dimKey, byOption)
                val options = byOption.entries.map { (optKey, entries) ->
                    val label = labels.optionLabels[optKey] ?: formatToken(optKey)
                    StQuickMutexOption(
                        id = "$dimKey::$optKey",
                        label = label,
                        entryIdentifiers = entries.map { it.identifier },
                        togglePolarity = inferTogglePolarity(label, optKey)
                    )
                }
                val (selectedId, isMixed) = resolveSelection(options, byId)
                result += StQuickMutexGroup(
                    id = "gate:$prefix:$dimKey",
                    label = labels.groupLabel,
                    source = StMutexGroupSource.AUTO_GATE,
                    options = options,
                    selectedOptionId = selectedId,
                    isMixed = isMixed
                )
            }
        }
        return result
    }

    private fun resolveGateDimensions(items: List<ParsedGate>): List<Triple<String, String, StPresetEntry>> {
        val refined = mutableListOf<Triple<String, String, StPresetEntry>>()
        val threePart = mutableListOf<Triple<String, String, StPresetEntry>>()
        items.forEach { item ->
            if (item.explicitDim != null && item.explicitOpt != null) {
                refined += Triple(item.explicitDim, item.explicitOpt, item.entry)
            } else if (item.body.contains('_')) {
                val head = item.body.substringBefore('_')
                val tail = item.body.substringAfter('_')
                if (head.isNotBlank() && tail.isNotBlank()) threePart += Triple(head, tail, item.entry)
            }
        }
        threePart.groupBy { it.first }.forEach { (head, group) ->
            val allHaveSub = group.all { it.second.contains('_') }
            val subBuckets = if (allHaveSub) {
                group.groupBy { it.second.substringBefore('_') }
                    .mapValues { (_, list) -> list.map { it.second.substringAfter('_') }.toSet() }
            } else emptyMap()
            val shouldSplitSub = allHaveSub && subBuckets.size >= 2 && subBuckets.values.all { it.size >= 2 }
            group.forEach { (_, tail, entry) ->
                if (shouldSplitSub) {
                    refined += Triple("${head}_${tail.substringBefore('_')}", tail.substringAfter('_'), entry)
                } else {
                    refined += Triple(head, tail, entry)
                }
            }
        }
        return refined
    }

    private data class NamedCandidate(
        val groupKey: String,
        val groupLabel: String,
        val optionLabel: String,
        val explicitMutex: Boolean,
        val entry: StPresetEntry
    )

    private fun detectNamedGroups(doc: StPresetDocument, excludedIds: Set<String>): List<StQuickMutexGroup> {
        val candidates = doc.entries.mapNotNull { entry ->
            if (entry.identifier in excludedIds || entry.name.isBlank()) return@mapNotNull null
            parseNamedCandidate(entry)
        }
        val byId = doc.entries.associateBy { it.identifier }
        val grouped = LinkedHashMap<String, MutableList<NamedCandidate>>()
        candidates.forEach { grouped.getOrPut(it.groupKey) { mutableListOf() }.add(it) }

        val result = mutableListOf<StQuickMutexGroup>()
        grouped.forEach { (groupKey, items) ->
            val byOption = LinkedHashMap<String, MutableList<StPresetEntry>>()
            items.forEach { byOption.getOrPut(it.optionLabel) { mutableListOf() }.add(it.entry) }
            if (byOption.size < 2) return@forEach
            val isExplicit = items.any { it.explicitMutex }
            val options = byOption.entries.map { (optLabel, entries) ->
                StQuickMutexOption(
                    id = "named:$groupKey::$optLabel",
                    label = optLabel,
                    entryIdentifiers = entries.map { it.identifier },
                    togglePolarity = inferTogglePolarity(optLabel, optLabel)
                )
            }
            val (selectedId, isMixed) = resolveSelection(options, byId)
            if (!isExplicit && (selectedId == null || isMixed)) return@forEach
            val label = items.firstNotNullOfOrNull { it.groupLabel.takeIf(String::isNotBlank) } ?: groupKey
            result += StQuickMutexGroup(
                id = "named:$groupKey",
                label = label,
                source = StMutexGroupSource.AUTO_NAMED,
                options = options,
                selectedOptionId = selectedId,
                isMixed = isMixed
            )
        }
        return result
    }

    private fun parseNamedCandidate(entry: StPresetEntry): NamedCandidate? {
        val raw = entry.name.trim()
        val hasMutex = explicitMutexRegex.containsMatchIn(raw)
        val split = splitGroupAndOption(unwrapOuterBrackets(raw)) ?: return null
        val optionLabel = split.second.trim().trimEnd(']', '】', ')', '）').trim()
        if (optionLabel.isBlank()) return null

        val slotMatch = slotTokenRegex.find(split.first)?.value?.trim(' ', '·', '・', '-', '|', '/').orEmpty()
        val cleanedLeft = cleanGroupLabel(split.first)
        val groupKey = when {
            cleanedLeft.isNotBlank() -> cleanedLeft
            hasMutex && slotMatch.isNotBlank() -> slotMatch
            else -> return null
        }
        return NamedCandidate(groupKey, cleanedLeft.ifBlank { slotMatch }, optionLabel, hasMutex, entry)
    }

    private data class ReadableLabels(val groupLabel: String, val optionLabels: Map<String, String>)

    private fun extractReadableLabels(dimKey: String, byOption: Map<String, List<StPresetEntry>>): ReadableLabels {
        val groupLabelCandidates = mutableListOf<String>()
        val optionLabels = LinkedHashMap<String, String>()
        byOption.forEach { (optKey, entries) ->
            var bestOpt: String? = null
            for (entry in entries) {
                if (entry.name.isBlank()) continue
                val split = splitGroupAndOption(unwrapOuterBrackets(entry.name.trim())) ?: continue
                val leftClean = cleanGroupLabel(split.first)
                val rightClean = split.second.trim().trimEnd(']', '】', ')', '）').trim()
                if (leftClean.isNotBlank()) groupLabelCandidates += leftClean
                if (rightClean.isNotBlank() && bestOpt == null) bestOpt = rightClean
            }
            optionLabels[optKey] = bestOpt ?: formatToken(optKey)
        }
        val groupLabel = groupLabelCandidates.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
            ?: formatToken(dimKey)
        return ReadableLabels(groupLabel, optionLabels)
    }

    private fun resolveSelection(
        options: List<StQuickMutexOption>,
        byId: Map<String, StPresetEntry>
    ): Pair<String?, Boolean> {
        val fullOn = options.filter { opt ->
            opt.entryIdentifiers.isNotEmpty() && opt.entryIdentifiers.all { byId[it]?.enabled == true }
        }
        val anyOn = options.filter { opt -> opt.entryIdentifiers.any { byId[it]?.enabled == true } }
        return when {
            anyOn.isEmpty() -> null to false
            fullOn.size == 1 && anyOn.size == 1 -> fullOn.first().id to false
            else -> {
                val primary = fullOn.firstOrNull()
                    ?: anyOn.maxByOrNull { opt -> opt.entryIdentifiers.count { byId[it]?.enabled == true } }
                primary?.id to true
            }
        }
    }

    private fun unwrapOuterBrackets(text: String): String {
        val trimmed = text.trim()
        return when {
            trimmed.startsWith("[") && trimmed.endsWith("]") -> trimmed.substring(1, trimmed.length - 1).trim()
            trimmed.startsWith("【") && trimmed.endsWith("】") -> trimmed.substring(1, trimmed.length - 1).trim()
            else -> trimmed
        }
    }

    private fun splitGroupAndOption(text: String): Pair<String, String>? {
        val barIdx = maxOf(text.lastIndexOf('｜'), text.lastIndexOf('|'))
        if (barIdx in 1 until text.lastIndex) {
            val left = text.substring(0, barIdx).trim()
            val right = text.substring(barIdx + 1).trim()
            val colonInRight = maxOf(right.indexOf('：'), right.indexOf(':'))
            if (colonInRight in 1 until right.lastIndex) {
                val subGroup = right.substring(0, colonInRight).trim()
                val subOpt = right.substring(colonInRight + 1).trim()
                val mergedLeft = if (cleanGroupLabel(left).isBlank()) subGroup else "$left $subGroup"
                return mergedLeft to subOpt
            }
            return left to right
        }
        val bracketIdx = maxOf(text.lastIndexOf('】'), text.lastIndexOf(']'))
        if (bracketIdx in 1 until text.lastIndex) {
            return text.substring(0, bracketIdx + 1).trim() to text.substring(bracketIdx + 1).trim()
        }
        val colonIdx = maxOf(text.lastIndexOf('：'), text.lastIndexOf(':'))
        if (colonIdx in 1 until text.lastIndex) {
            return text.substring(0, colonIdx).trim() to text.substring(colonIdx + 1).trim()
        }
        val dashIdx = text.lastIndexOf(" - ")
        if (dashIdx in 1 until text.length - 3) {
            return text.substring(0, dashIdx).trim() to text.substring(dashIdx + 3).trim()
        }
        return null
    }

    private fun cleanGroupLabel(raw: String): String {
        val out = raw
            .replace(slotTokenRegex, " ")
            .replace(explicitMutexRegex, " ")
            .replace(Regex("""[\[\]【】()（）·・|｜:：\-_/]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        return if (out.matches(Regex("""^\d+$"""))) "" else out
    }

    private fun formatToken(raw: String): String = raw.replace('_', ' ').trim()

    private fun inferTogglePolarity(label: String, token: String): Boolean? {
        val candidates = listOf(label.trim().lowercase(), token.trim().lowercase())
        for (c in candidates) {
            if (c in StPresetQuickControlAnalyzer.onTokens) return true
            if (c in StPresetQuickControlAnalyzer.offTokens) return false
        }
        val combined = candidates.joinToString(" ")
        val hasOn = combined.endsWith("开") || combined.endsWith("开启") || combined.endsWith("启用") ||
            combined.endsWith("_on") || combined.endsWith(" on")
        val hasOff = combined.endsWith("关") || combined.endsWith("关闭") || combined.endsWith("停用") ||
            combined.endsWith("_off") || combined.endsWith(" off")
        return when {
            hasOn && !hasOff -> true
            hasOff && !hasOn -> false
            else -> null
        }
    }
}
