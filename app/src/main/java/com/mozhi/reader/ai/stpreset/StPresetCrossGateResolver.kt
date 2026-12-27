package com.mozhi.reader.ai.stpreset

/**
 * 通用交叉门控槽位收敛器：
 * 当预设使用跨槽门控前缀（如 `zhjgate__s_egg_on__06`、`zhjgate__m_egg_off__06`、
 * `zhjgate__smode_rot_bub_on__42`、`zhjgate__smode_bub_off__14`）表达「引擎 × 模式 × 气泡 × 彩蛋」的
 * 笛卡尔交叉槽位时，自动将其收敛为干净的逻辑维度（引擎、创作模式、气泡开关、彩蛋开关），
 * 并在任一逻辑维度切换时联动打开唯一匹配的交叉槽位、关闭同槽位其余互斥条目。
 */
internal object StPresetCrossGateResolver {

    internal const val DIM_ENGINE = "engine"
    internal const val DIM_MODE = "mode"
    internal const val DIM_BUBBLE = "bubble"
    internal const val DIM_EGG = "egg"

    private val asciiGatePrefixRegex = Regex("""^[a-zA-Z][a-zA-Z0-9]{1,20}$""")

    private val singleTokens = setOf("s", "single")
    private val multiTokens = setOf("m", "multi")
    private val bubbleKeyTokens = setOf("bub", "bubble")
    private val eggKeyTokens = setOf("egg", "easter")
    private val onTokens = setOf("on", "yes", "true")
    private val offTokens = setOf("off", "no", "false")
    private val modeFlavorTokens = setOf(
        "rot", "rotate", "rotation", "carousel", "auto",
        "cg", "pure", "purecg", "illus", "illustration",
        "comic", "manga", "strip", "poster", "mixed", "mix"
    )

    internal data class GateEntrySpec(
        val entry: StPresetEntry,
        val prefix: String,
        val body: String,
        val slot: String,
        val factors: Map<String, String>
    ) {
        val isCross: Boolean get() = factors.size >= 2
    }

    internal data class CrossGateDetection(
        val groups: List<StQuickMutexGroup>,
        val coveredEntryIds: Set<String>
    )

    /** 扫描同一前缀下是否存在交叉门控槽位；若不存在则返回 null 交回常规门控分组器处理。 */
    fun detectIfCrossMatrix(
        doc: StPresetDocument,
        prefix: String,
        entries: List<StPresetEntry>
    ): CrossGateDetection? {
        val specs = entries.mapNotNull { parseGateSpec(it, prefix) }
        val crossSpecs = specs.filter { it.isCross }
        if (crossSpecs.isEmpty()) return null

        val crossDims = crossSpecs.flatMapTo(linkedSetOf()) { it.factors.keys }
        // 仅接管参与交叉矩阵（或其纯维度属于交叉维度集合）的条目，保留独立的非交叉维度给常规检测器。
        val participating = specs.filter { spec ->
            spec.isCross || (spec.factors.size == 1 && spec.factors.keys.first() in crossDims)
        }
        if (participating.size < 2) return null

        val byId = doc.entries.associateBy { it.identifier }
        val logicalState = inferLogicalState(participating, byId)
        val dimOrder = listOf(DIM_ENGINE, DIM_MODE, DIM_BUBBLE, DIM_EGG)
        val groups = mutableListOf<StQuickMutexGroup>()

        for (dim in dimOrder) {
            val allValues = participating.mapNotNull { it.factors[dim] }.distinct()
            if (allValues.size < 2) continue

            val rawLabels = LinkedHashMap<String, String>()
            val optionEntries = LinkedHashMap<String, List<String>>()
            for (optVal in allValues) {
                val pureIds = participating
                    .filter { !it.isCross && it.factors[dim] == optVal }
                    .map { it.entry.identifier }
                val relatedSpecs = participating.filter { it.factors[dim] == optVal }
                optionEntries[optVal] = pureIds.ifEmpty { relatedSpecs.map { it.entry.identifier } }
                rawLabels[optVal] = extractOptionLabel(dim, optVal, relatedSpecs)
            }
            val finalLabels = StPresetMutexLabelCleaner.deduplicateOptionLabels(rawLabels) { optKey ->
                readableDimOption(dim, optKey)
            }
            val options = allValues.map { optVal ->
                val label = finalLabels[optVal] ?: readableDimOption(dim, optVal)
                StQuickMutexOption(
                    id = "$dim::$optVal",
                    label = label,
                    entryIdentifiers = optionEntries[optVal].orEmpty(),
                    togglePolarity = inferPolarity(dim, optVal)
                )
            }
            val currentVal = logicalState[dim]
            val selectedId = currentVal?.let { "$dim::$it" }?.takeIf { id -> options.any { it.id == id } }
            val isMixed = isDimensionMixed(dim, participating, byId, currentVal)
            groups += StQuickMutexGroup(
                id = "gate:$prefix:$dim",
                label = defaultGroupLabel(dim, participating),
                source = StMutexGroupSource.AUTO_GATE,
                options = options,
                selectedOptionId = selectedId,
                isMixed = isMixed,
                crossGatePrefix = prefix
            )
        }

        if (groups.isEmpty()) return null
        return CrossGateDetection(
            groups = groups,
            coveredEntryIds = participating.mapTo(mutableSetOf()) { it.entry.identifier }
        )
    }

    /**
     * 切换某个逻辑维度（如 engine / mode / bubble / egg）后，统一重算并同步该前缀下所有纯槽位与交叉槽位：
     * 每个槽位内仅启用与当前逻辑维度组合完全匹配的那一条，关闭其余互斥条。
     */
    fun reconcileCrossGates(
        doc: StPresetDocument,
        prefix: String,
        changedDimension: String,
        newOptionValue: String
    ): StPresetDocument {
        val specs = doc.entries.mapNotNull { parseGateSpec(it, prefix) }
        val crossDims = specs.filter { it.isCross }.flatMapTo(linkedSetOf()) { it.factors.keys }
        if (crossDims.isEmpty() || changedDimension !in crossDims) return doc

        val participating = specs.filter { spec ->
            spec.isCross || (spec.factors.size == 1 && spec.factors.keys.first() in crossDims)
        }
        val byId = doc.entries.associateBy { it.identifier }
        val state = inferLogicalState(participating, byId).toMutableMap()
        state[changedDimension] = newOptionValue

        // 若模式选项带有引擎前缀（如 single_rot / multi_rot），与 engine 维度保持双向一致。
        if (changedDimension == DIM_MODE) {
            impliedEngineFromMode(newOptionValue)?.let { state[DIM_ENGINE] = it }
        } else if (changedDimension == DIM_ENGINE) {
            val currentMode = state[DIM_MODE]
            val modeValues = participating.mapNotNull { it.factors[DIM_MODE] }.distinct()
            if (currentMode != null && impliedEngineFromMode(currentMode) != null &&
                impliedEngineFromMode(currentMode) != newOptionValue
            ) {
                val flavor = currentMode.substringAfter('_', "")
                val matchingForEngine = modeValues.firstOrNull {
                    impliedEngineFromMode(it) == newOptionValue && it.substringAfter('_', "") == flavor
                } ?: modeValues.firstOrNull { impliedEngineFromMode(it) == newOptionValue }
                if (matchingForEngine != null) state[DIM_MODE] = matchingForEngine
            }
        }

        // 确保每个交叉维度都有明确值（兜底取首个可用值），避免切完后交叉槽全关。
        for (dim in crossDims) {
            if (state[dim] == null) {
                participating.firstNotNullOfOrNull { it.factors[dim] }?.let { state[dim] = it }
            }
        }

        val targetEnabledIds = mutableSetOf<String>()
        val targetDisabledIds = mutableSetOf<String>()

        participating.groupBy { it.slot }.values.forEach { slotSpecs ->
            val matching = slotSpecs.filter { spec ->
                spec.factors.all { (dim, value) -> state[dim] == value }
            }
            if (matching.isNotEmpty()) {
                val winnerIds = matching.mapTo(mutableSetOf()) { it.entry.identifier }
                slotSpecs.forEach { spec ->
                    if (spec.entry.identifier in winnerIds) {
                        targetEnabledIds += spec.entry.identifier
                    } else {
                        targetDisabledIds += spec.entry.identifier
                    }
                }
            }
        }

        if (targetEnabledIds.isEmpty() && targetDisabledIds.isEmpty()) return doc
        val updatedEntries = doc.entries.map { entry ->
            when (entry.identifier) {
                in targetEnabledIds -> if (entry.enabled) entry else entry.copy(enabled = true)
                in targetDisabledIds -> if (!entry.enabled) entry else entry.copy(enabled = false)
                else -> entry
            }
        }
        return doc.copy(entries = updatedEntries)
    }

    internal fun parseGateSpec(entry: StPresetEntry, expectedPrefix: String? = null): GateEntrySpec? {
        val parts = entry.identifier.split("__")
        if (parts.size !in 3..4) return null
        val prefix = parts[0]
        if (!asciiGatePrefixRegex.matches(prefix)) return null
        if (expectedPrefix != null && prefix != expectedPrefix) return null
        val body = if (parts.size == 4) "${parts[1]}_${parts[2]}" else parts[1]
        val slot = parts.last()
        if (body.isBlank() || slot.isBlank()) return null
        val factors = factorizeGateBody(body)
        if (factors.isEmpty()) return null
        return GateEntrySpec(entry, prefix, body, slot, factors)
    }

    /** 将 `s_egg_on`、`m_egg_off`、`smode_rot_bub_on`、`engine_single` 等拆解为逻辑维度键值。 */
    internal fun factorizeGateBody(body: String): Map<String, String> {
        val tokens = body.lowercase().split('_').filter(String::isNotBlank)
        if (tokens.size < 2) return emptyMap()
        val factors = LinkedHashMap<String, String>()
        var i = 0
        var modeEnginePrefix: String? = null
        val pendingModeTokens = mutableListOf<String>()

        while (i < tokens.size) {
            val t = tokens[i]
            val next = tokens.getOrNull(i + 1)
            when {
                t == "engine" && next != null && (next in singleTokens || next in multiTokens) -> {
                    factors[DIM_ENGINE] = if (next in singleTokens) "single" else "multi"
                    i += 2
                }
                t == "smode" -> {
                    factors[DIM_ENGINE] = "single"
                    modeEnginePrefix = "single"
                    i++
                }
                t == "mmode" -> {
                    factors[DIM_ENGINE] = "multi"
                    modeEnginePrefix = "multi"
                    i++
                }
                t in singleTokens && i == 0 -> {
                    factors[DIM_ENGINE] = "single"
                    i++
                }
                t in multiTokens && i == 0 -> {
                    factors[DIM_ENGINE] = "multi"
                    i++
                }
                t in bubbleKeyTokens && next != null && (next in onTokens || next in offTokens) -> {
                    factors[DIM_BUBBLE] = if (next in onTokens) "on" else "off"
                    i += 2
                }
                t in eggKeyTokens && next != null && (next in onTokens || next in offTokens) -> {
                    factors[DIM_EGG] = if (next in onTokens) "on" else "off"
                    i += 2
                }
                t == "mode" && next != null -> {
                    pendingModeTokens += next
                    i += 2
                }
                t in modeFlavorTokens -> {
                    pendingModeTokens += t
                    i++
                }
                modeEnginePrefix != null && t !in bubbleKeyTokens && t !in eggKeyTokens &&
                    t !in onTokens && t !in offTokens -> {
                    pendingModeTokens += t
                    i++
                }
                else -> {
                    // 遇到未知片段时放弃交叉因子判定，留给常规门控器（如 carrier_single_cg）处理。
                    return emptyMap()
                }
            }
        }
        if (pendingModeTokens.isNotEmpty()) {
            val flavor = pendingModeTokens.joinToString("_")
            factors[DIM_MODE] = if (modeEnginePrefix != null) "${modeEnginePrefix}_$flavor" else flavor
        }
        return factors
    }

    private fun inferLogicalState(
        specs: List<GateEntrySpec>,
        byId: Map<String, StPresetEntry>
    ): Map<String, String> {
        val state = LinkedHashMap<String, String>()
        val dims = listOf(DIM_ENGINE, DIM_MODE, DIM_BUBBLE, DIM_EGG)
        for (dim in dims) {
            val pureEnabled = specs.filter { !it.isCross && it.factors[dim] != null && byId[it.entry.identifier]?.enabled == true }
            val pureValues = pureEnabled.mapNotNull { it.factors[dim] }.distinct()
            if (pureValues.size == 1) {
                state[dim] = pureValues.first()
                continue
            }
            val crossEnabled = specs.filter { it.isCross && it.factors[dim] != null && byId[it.entry.identifier]?.enabled == true }
            val crossVal = crossEnabled.mapNotNull { it.factors[dim] }
                .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
            if (crossVal != null) {
                state[dim] = crossVal
            } else if (pureValues.isNotEmpty()) {
                state[dim] = pureValues.first()
            }
        }
        return state
    }

    private fun isDimensionMixed(
        dim: String,
        specs: List<GateEntrySpec>,
        byId: Map<String, StPresetEntry>,
        selectedVal: String?
    ): Boolean {
        if (selectedVal == null) return false
        val enabledVals = specs
            .filter { it.factors[dim] != null && byId[it.entry.identifier]?.enabled == true }
            .mapNotNull { it.factors[dim] }
            .distinct()
        return enabledVals.size > 1
    }

    private fun extractOptionLabel(dim: String, optVal: String, specs: List<GateEntrySpec>): String {
        if (dim == DIM_BUBBLE || dim == DIM_EGG) return readableDimOption(dim, optVal)
        // 优先从纯单维条目的方括号 `｜` 右侧提取短选项名
        val pureSpecs = specs.filter { !it.isCross }
        val candidates = (pureSpecs.ifEmpty { specs }).mapNotNull { spec ->
            val parsed = StPresetMutexLabelCleaner.parseEntryTitle(spec.entry.name) ?: return@mapNotNull null
            val hint = parsed.bracketOptionHint?.takeIf { it.isNotBlank() && it.length <= 16 }
            hint ?: parsed.optionLabel.takeIf { it.isNotBlank() && it.length <= 12 }
        }.filterNot { StPresetMutexLabelCleaner.isPureSlotLabel(it) }
        return if (dim == DIM_MODE && impliedEngineFromMode(optVal) != null) {
            val best = candidates.firstOrNull { it.contains("单格") || it.contains("多格") }
            best ?: readableDimOption(dim, optVal)
        } else {
            candidates.minByOrNull { it.length } ?: readableDimOption(dim, optVal)
        }
    }

    private fun defaultGroupLabel(dim: String, specs: List<GateEntrySpec>): String {
        val fromPure = specs.filter { !it.isCross && dim in it.factors }
            .mapNotNull { StPresetMutexLabelCleaner.parseEntryTitle(it.entry.name)?.groupLabel }
            .filter { it.isNotBlank() && !StPresetMutexLabelCleaner.isPureSlotLabel(it) && it.length <= 10 }
            .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
        if (!fromPure.isNullOrBlank()) return fromPure
        return StPresetMutexLabelCleaner.readableGateToken(dim)
    }

    private fun readableDimOption(dim: String, optVal: String): String = when (dim) {
        DIM_BUBBLE, DIM_EGG -> if (optVal == "on") "开启" else "关闭"
        DIM_ENGINE -> if (optVal == "single") "单格" else "多格"
        else -> StPresetMutexLabelCleaner.readableGateToken(optVal)
    }

    private fun inferPolarity(dim: String, optVal: String): Boolean? = when {
        dim == DIM_BUBBLE || dim == DIM_EGG -> when (optVal) {
            "on" -> true
            "off" -> false
            else -> null
        }
        else -> null
    }

    private fun impliedEngineFromMode(modeVal: String): String? = when {
        modeVal.startsWith("single_") -> "single"
        modeVal.startsWith("multi_") -> "multi"
        else -> null
    }
}
