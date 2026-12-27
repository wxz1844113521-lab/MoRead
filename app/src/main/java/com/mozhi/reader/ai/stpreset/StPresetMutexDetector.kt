package com.mozhi.reader.ai.stpreset

/**
 * 通用互斥单选组识别器：合并用户自定义互斥组、跨槽门控前缀模式（含交叉门控矩阵收敛）
 * 与通用命名互斥模式（如 `[#02·互斥4选1｜电影二次元] 画面基调：...`），再交由 [StPresetMutexVariableLinker] 建立变量联动。
 */
internal object StPresetMutexDetector {

    private val asciiGatePrefixRegex = Regex("""^[a-zA-Z][a-zA-Z0-9]{1,20}$""")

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
        val (gateGroups, gateCoveredIds) = detectGateGroups(doc, coveredIds)
        coveredIds += gateCoveredIds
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
            val rawOptionLabels = LinkedHashMap<String, String>()
            validEntries.forEach { entry ->
                val cleaned = StPresetMutexLabelCleaner.cleanOptionLabel(entry.name)
                rawOptionLabels[entry.identifier] = cleaned.ifBlank { entry.name.ifBlank { entry.identifier } }
            }
            val finalLabels = StPresetMutexLabelCleaner.deduplicateOptionLabels(rawOptionLabels)
            val options = validEntries.map { entry ->
                val label = finalLabels[entry.identifier] ?: entry.name.ifBlank { entry.identifier }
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
                label = StPresetMutexLabelCleaner.cleanGroupLabel(custom.label)
                    .ifBlank { custom.label.trim() }
                    .ifBlank { validEntries.first().name.ifBlank { custom.id } },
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

    private fun detectGateGroups(
        doc: StPresetDocument,
        excludedIds: Set<String>
    ): Pair<List<StQuickMutexGroup>, Set<String>> {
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
        val coveredIds = mutableSetOf<String>()

        byPrefix.forEach { (prefix, items) ->
            // 先收敛交叉门控矩阵（如 s_egg_on / m_egg_off / smode_rot_bub_on），避免拆出纯编号残行或重复开关。
            val cross = StPresetCrossGateResolver.detectIfCrossMatrix(
                doc = doc,
                prefix = prefix,
                entries = items.map { it.entry }
            )
            val remainingItems = if (cross != null) {
                result += cross.groups
                coveredIds += cross.coveredEntryIds
                items.filterNot { it.entry.identifier in cross.coveredEntryIds }
            } else {
                items
            }
            if (remainingItems.size < 2) return@forEach

            val groupedByDim = LinkedHashMap<String, MutableList<Pair<String, StPresetEntry>>>()
            resolveGateDimensions(remainingItems).forEach { (dim, opt, entry) ->
                groupedByDim.getOrPut(dim) { mutableListOf() }.add(opt to entry)
            }
            groupedByDim.forEach { (dimKey, optEntries) ->
                val byOption = LinkedHashMap<String, MutableList<StPresetEntry>>()
                optEntries.forEach { (optKey, entry) -> byOption.getOrPut(optKey) { mutableListOf() }.add(entry) }
                if (byOption.size < 2) return@forEach

                val labels = extractReadableLabels(dimKey, byOption)
                val options = byOption.entries.map { (optKey, entries) ->
                    val label = labels.optionLabels[optKey] ?: StPresetMutexLabelCleaner.readableGateToken(optKey)
                    StQuickMutexOption(
                        id = "$dimKey::$optKey",
                        label = label,
                        entryIdentifiers = entries.map { it.identifier },
                        togglePolarity = inferTogglePolarity(label, optKey)
                    )
                }
                val (selectedId, isMixed) = resolveSelection(options, byId)
                coveredIds += options.flatMap { it.entryIdentifiers }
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
        return result to coveredIds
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
        val parsed = StPresetMutexLabelCleaner.parseEntryTitle(entry.name) ?: return null
        val optionLabel = parsed.optionLabel
        if (optionLabel.isBlank()) return null

        val groupKey = when {
            parsed.groupLabel.isNotBlank() -> parsed.groupLabel
            parsed.hasExplicitMutex && parsed.slotToken.isNotBlank() -> parsed.slotToken
            else -> return null
        }
        val displayLabel = parsed.groupLabel.ifBlank { parsed.slotToken }
        return NamedCandidate(groupKey, displayLabel, optionLabel, parsed.hasExplicitMutex, entry)
    }

    private data class ReadableLabels(val groupLabel: String, val optionLabels: Map<String, String>)

    private fun extractReadableLabels(dimKey: String, byOption: Map<String, List<StPresetEntry>>): ReadableLabels {
        val groupLabelCandidates = mutableListOf<String>()
        val rawOptionLabels = LinkedHashMap<String, String>()
        byOption.forEach { (optKey, entries) ->
            val optCandidates = mutableListOf<String>()
            for (entry in entries) {
                if (entry.name.isBlank()) continue
                val parsed = StPresetMutexLabelCleaner.parseEntryTitle(entry.name) ?: continue
                if (parsed.groupLabel.isNotBlank() && !StPresetMutexLabelCleaner.isPureSlotLabel(parsed.groupLabel)) {
                    groupLabelCandidates += parsed.groupLabel
                }
                val preferredOpt = parsed.bracketOptionHint?.takeIf(String::isNotBlank) ?: parsed.optionLabel
                if (preferredOpt.isNotBlank() && !StPresetMutexLabelCleaner.isPureSlotLabel(preferredOpt)) {
                    optCandidates += preferredOpt
                }
            }
            val bestOpt = optCandidates.minByOrNull { it.length }
            rawOptionLabels[optKey] = bestOpt ?: StPresetMutexLabelCleaner.readableGateToken(optKey)
        }
        val dedupedOptions = StPresetMutexLabelCleaner.deduplicateOptionLabels(rawOptionLabels)
        val groupLabel = groupLabelCandidates
            .filter { it.length <= 14 }
            .groupingBy { it }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key
            ?: StPresetMutexLabelCleaner.readableGateToken(dimKey)
        return ReadableLabels(groupLabel, dedupedOptions)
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
