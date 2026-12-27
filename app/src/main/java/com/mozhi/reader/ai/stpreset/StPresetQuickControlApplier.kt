package com.mozhi.reader.ai.stpreset

import java.util.UUID

/**
 * 通用 ST 预设快捷调节操作应用器：纯函数变换 [StPresetDocument]，负责：
 * 1. 互斥组选项切换（跨槽位批量启停条目 + 同步关联变量覆盖）
 * 2. 变量值修改与双态开关翻转（反向同步关联的互斥组条目开关态）
 * 3. 常用搭配快照的保存、应用、删除与匹配判定
 * 4. 自定义互斥组的创建与删除
 */
object StPresetQuickControlApplier {

    /** 切换指定互斥组到目标选项，批量启停跨槽位条目并同步关联变量。 */
    fun selectMutexOption(
        doc: StPresetDocument,
        groupId: String,
        optionId: String
    ): StPresetDocument {
        val summary = StPresetQuickControlAnalyzer.analyze(doc)
        val group = summary.mutexGroups.firstOrNull { it.id == groupId } ?: return doc
        val target = group.options.firstOrNull { it.id == optionId } ?: return doc

        val crossPrefix = group.crossGatePrefix
        val docWithEntries = if (!crossPrefix.isNullOrBlank()) {
            val dimKey = target.id.substringBefore("::")
            val optVal = target.id.substringAfter("::")
            StPresetCrossGateResolver.reconcileCrossGates(doc, crossPrefix, dimKey, optVal)
        } else {
            val enableSet = target.entryIdentifiers.toSet()
            val disableSet = group.options
                .asSequence()
                .filter { it.id != target.id }
                .flatMap { it.entryIdentifiers.asSequence() }
                .filter { it !in enableSet }
                .toSet()

            val updatedEntries = doc.entries.map { entry ->
                when (entry.identifier) {
                    in enableSet -> if (entry.enabled) entry else entry.copy(enabled = true)
                    in disableSet -> if (!entry.enabled) entry else entry.copy(enabled = false)
                    else -> entry
                }
            }
            doc.copy(entries = updatedEntries)
        }

        val updatedOverrides = docWithEntries.variableOverrides.toMutableMap()
        val linkedKey = group.linkedVariableKey
        if (!linkedKey.isNullOrBlank()) {
            val hintValue = target.variableHints[linkedKey]
            if (!hintValue.isNullOrBlank()) {
                updatedOverrides[linkedKey] = hintValue
            }
        } else {
            target.variableHints.forEach { (k, v) ->
                if (k.isNotBlank() && v.isNotBlank()) updatedOverrides[k] = v
            }
        }

        // 若交叉门控联动改变了同前缀下的其他逻辑维度（例如切「创作模式」联动切了「引擎」），同步其关联变量。
        if (!crossPrefix.isNullOrBlank()) {
            val afterSummary = StPresetQuickControlAnalyzer.analyze(docWithEntries)
            afterSummary.mutexGroups
                .filter { it.crossGatePrefix == crossPrefix && it.id != group.id }
                .forEach { sibling ->
                    val siblingKey = sibling.linkedVariableKey ?: return@forEach
                    val siblingSelected = sibling.selectedOption ?: return@forEach
                    val hintVal = siblingSelected.variableHints[siblingKey]
                    if (!hintVal.isNullOrBlank()) updatedOverrides[siblingKey] = hintVal
                }
        }

        return docWithEntries.copy(variableOverrides = updatedOverrides)
    }

    /** 设置变量值（空字符串清除覆盖），并反向同步所有关联该变量的互斥组条目。 */
    fun setVariableValue(
        doc: StPresetDocument,
        key: String,
        value: String
    ): StPresetDocument {
        val trimmedKey = key.trim()
        if (trimmedKey.isEmpty()) return doc
        val trimmedVal = value.trim()

        val summaryBefore = StPresetQuickControlAnalyzer.analyze(doc)
        val updatedOverrides = doc.variableOverrides.toMutableMap()
        if (trimmedVal.isEmpty()) {
            updatedOverrides.remove(trimmedKey)
        } else {
            updatedOverrides[trimmedKey] = trimmedVal
        }

        var updatedDoc = doc.copy(variableOverrides = updatedOverrides)
        val effectiveValue = trimmedVal.ifEmpty {
            StPresetTemplateEngine.collectSetVars(updatedDoc)
                .firstOrNull { it.key == trimmedKey }
                ?.value
                .orEmpty()
        }
        if (effectiveValue.isEmpty()) return updatedDoc

        val linkedGroups = summaryBefore.mutexGroups.filter { it.linkedVariableKey == trimmedKey }
        if (linkedGroups.isEmpty()) return updatedDoc

        val varControl = (summaryBefore.toggleVars + summaryBefore.choiceVars)
            .firstOrNull { it.key == trimmedKey }
        val targetPolarity = varControl?.toggleStyle?.let { style ->
            StPresetQuickControlAnalyzer.isToggleOnValue(effectiveValue, style)
        }

        for (group in linkedGroups) {
            val matchedOpt = group.options.firstOrNull { opt ->
                opt.variableHints[trimmedKey]?.equals(effectiveValue, ignoreCase = true) == true
            } ?: if (targetPolarity != null) {
                group.options.firstOrNull { it.togglePolarity == targetPolarity }
            } else {
                group.options.firstOrNull { it.label.equals(effectiveValue, ignoreCase = true) }
            }
            if (matchedOpt != null) {
                updatedDoc = syncEntriesForOption(updatedDoc, group, matchedOpt)
            }
        }
        return updatedDoc
    }

    /** 翻转双态开关变量（或直接切换开关型互斥组），保持变量与词条完全一致。 */
    fun toggleVariable(
        doc: StPresetDocument,
        key: String,
        checked: Boolean
    ): StPresetDocument {
        val summary = StPresetQuickControlAnalyzer.analyze(doc)
        val control = summary.toggleVars.firstOrNull { it.key == key }
        val style = control?.toggleStyle ?: StQuickToggleStyle("on", "off")
        val targetValue = if (checked) style.onValue else style.offValue
        return setVariableValue(doc, key, targetValue)
    }

    /** 翻转开关型互斥组（同时同步关联变量）。 */
    fun toggleMutexGroup(
        doc: StPresetDocument,
        groupId: String,
        checked: Boolean
    ): StPresetDocument {
        val summary = StPresetQuickControlAnalyzer.analyze(doc)
        val group = summary.mutexGroups.firstOrNull { it.id == groupId } ?: return doc
        val target = group.options.firstOrNull { it.togglePolarity == checked } ?: return doc
        return selectMutexOption(doc, groupId, target.id)
    }

    /** 将当前启用的条目集合与变量覆盖存为命名常用搭配（同名时更新原快照）。 */
    fun saveSnapshot(
        doc: StPresetDocument,
        name: String,
        nowMillis: Long = System.currentTimeMillis()
    ): StPresetDocument {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) return doc
        val enabledIds = doc.entries.filter { it.enabled }.map { it.identifier }.toSet()
        val overrides = normalizeOverrides(doc.variableOverrides)
        val existingIndex = doc.snapshots.indexOfFirst { it.name.equals(trimmedName, ignoreCase = true) }
        val snapshot = StPresetSnapshot(
            id = if (existingIndex >= 0) doc.snapshots[existingIndex].id else "snap-" + UUID.randomUUID(),
            name = trimmedName,
            enabledEntryIds = enabledIds,
            variableOverrides = overrides,
            createdAt = nowMillis
        )
        val nextSnapshots = if (existingIndex >= 0) {
            doc.snapshots.mapIndexed { idx, old -> if (idx == existingIndex) snapshot else old }
        } else {
            doc.snapshots + snapshot
        }
        return doc.copy(snapshots = nextSnapshots)
    }

    /** 一键应用指定常用搭配快照，恢复启用条目集合与变量覆盖。 */
    fun applySnapshot(doc: StPresetDocument, snapshotId: String): StPresetDocument {
        val snapshot = doc.snapshots.firstOrNull { it.id == snapshotId } ?: return doc
        val updatedEntries = doc.entries.map { entry ->
            val shouldEnable = entry.identifier in snapshot.enabledEntryIds
            if (entry.enabled == shouldEnable) entry else entry.copy(enabled = shouldEnable)
        }
        return doc.copy(
            entries = updatedEntries,
            variableOverrides = normalizeOverrides(snapshot.variableOverrides)
        )
    }

    /** 删除指定常用搭配快照。 */
    fun deleteSnapshot(doc: StPresetDocument, snapshotId: String): StPresetDocument =
        doc.copy(snapshots = doc.snapshots.filterNot { it.id == snapshotId })

    /** 判定当前预设状态是否精准匹配某个已保存的常用搭配；无匹配返回 null（自定义态）。 */
    fun findMatchedSnapshotId(doc: StPresetDocument): String? {
        if (doc.snapshots.isEmpty()) return null
        val allIds = doc.entries.map { it.identifier }.toSet()
        val currentEnabled = doc.entries.filter { it.enabled }.map { it.identifier }.toSet()
        val currentOverrides = normalizeOverrides(doc.variableOverrides)
        return doc.snapshots.firstOrNull { snap ->
            val snapEnabled = snap.enabledEntryIds.filterTo(mutableSetOf()) { it in allIds }
            snapEnabled == currentEnabled && normalizeOverrides(snap.variableOverrides) == currentOverrides
        }?.id
    }

    /** 新建自定义互斥组（至少需要 2 条有效条目）。 */
    fun addCustomMutexGroup(
        doc: StPresetDocument,
        label: String,
        entryIdentifiers: List<String>
    ): StPresetDocument {
        val trimmedLabel = label.trim()
        val validIds = doc.entries.map { it.identifier }.toSet()
        val chosen = entryIdentifiers.distinct().filter { it in validIds }
        if (trimmedLabel.isEmpty() || chosen.size < 2) return doc
        val group = StPresetMutexGroup(
            id = "custom-" + UUID.randomUUID(),
            label = trimmedLabel,
            entryIdentifiers = chosen
        )
        return doc.copy(customMutexGroups = doc.customMutexGroups + group)
    }

    /** 删除自定义互斥组。 */
    fun deleteCustomMutexGroup(doc: StPresetDocument, groupId: String): StPresetDocument =
        doc.copy(customMutexGroups = doc.customMutexGroups.filterNot { it.id == groupId })

    private fun syncEntriesForOption(
        doc: StPresetDocument,
        group: StQuickMutexGroup,
        target: StQuickMutexOption
    ): StPresetDocument {
        val crossPrefix = group.crossGatePrefix
        if (!crossPrefix.isNullOrBlank()) {
            val dimKey = target.id.substringBefore("::")
            val optVal = target.id.substringAfter("::")
            return StPresetCrossGateResolver.reconcileCrossGates(doc, crossPrefix, dimKey, optVal)
        }
        val enableSet = target.entryIdentifiers.toSet()
        val disableSet = group.options
            .asSequence()
            .filter { it.id != target.id }
            .flatMap { it.entryIdentifiers.asSequence() }
            .filter { it !in enableSet }
            .toSet()
        val updatedEntries = doc.entries.map { entry ->
            when (entry.identifier) {
                in enableSet -> if (entry.enabled) entry else entry.copy(enabled = true)
                in disableSet -> if (!entry.enabled) entry else entry.copy(enabled = false)
                else -> entry
            }
        }
        return doc.copy(entries = updatedEntries)
    }

    private fun normalizeOverrides(map: Map<String, String>): Map<String, String> =
        map.entries
            .mapNotNull { (k, v) ->
                val tk = k.trim()
                val tv = v.trim()
                if (tk.isNotEmpty() && tv.isNotEmpty()) tk to tv else null
            }
            .toMap()
}
