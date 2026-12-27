package com.mozhi.reader.ai.stpreset

/**
 * 预设变量的自动分流类别：把写给用户调的轻量开关/数字/短选项与写给 AI 看的长文本规则分开。
 */
enum class StQuickVarKind {
    TOGGLE,
    NUMBER,
    CHOICE,
    ADVANCED_LONG_TEXT
}

/** 互斥单选组的识别来源。 */
enum class StMutexGroupSource {
    AUTO_GATE,
    AUTO_NAMED,
    CUSTOM
}

/** 双态开关的开/关字面量风格（保留原预设使用的中英文真假写法）。 */
data class StQuickToggleStyle(
    val onValue: String,
    val offValue: String
)

/** 自动分流后的单个预设变量控件模型。 */
data class StQuickVarControl(
    val key: String,
    val defaultValue: String,
    val currentValue: String,
    val isOverridden: Boolean,
    val entryName: String,
    val kind: StQuickVarKind,
    val toggleStyle: StQuickToggleStyle? = null,
    val isToggleOn: Boolean? = null,
    val numberValue: Int? = null,
    val suggestedRange: IntRange? = null,
    val choiceOptions: List<String> = emptyList()
)

/** 互斥单选组内的单个逻辑选项（可跨多个槽位聚合多条条目）。 */
data class StQuickMutexOption(
    val id: String,
    val label: String,
    val entryIdentifiers: List<String>,
    /** 选中该选项时同步写入关联变量的推荐值（key -> value）。 */
    val variableHints: Map<String, String> = emptyMap(),
    /** 若该选项对应双态开关的开/关，标记其布尔极性以便与开关变量双向联动。 */
    val togglePolarity: Boolean? = null
)

/** 一个逻辑互斥单选组。 */
data class StQuickMutexGroup(
    val id: String,
    val label: String,
    val source: StMutexGroupSource,
    val options: List<StQuickMutexOption>,
    val selectedOptionId: String?,
    val isMixed: Boolean = false,
    /** 与该互斥组双向联动的变量 key（可为空）。 */
    val linkedVariableKey: String? = null,
    /** 交叉门控矩阵所属前缀（非空时切换选项由 [StPresetCrossGateResolver] 联动所有交叉槽位）。 */
    val crossGatePrefix: String? = null
) {
    val selectedOption: StQuickMutexOption?
        get() = options.firstOrNull { it.id == selectedOptionId }

    /** 是否为正好 2 个选项且明确对应开/关极性的开关型互斥组。 */
    val isBinaryToggle: Boolean
        get() = options.size == 2 &&
            options.any { it.togglePolarity == true } &&
            options.any { it.togglePolarity == false }
}

/** 对整份 [StPresetDocument] 进行通用快捷调节分析后的汇总结果。 */
data class StQuickControlSummary(
    val hasQuickControls: Boolean,
    val mutexGroups: List<StQuickMutexGroup>,
    val toggleVars: List<StQuickVarControl>,
    val numberVars: List<StQuickVarControl>,
    val choiceVars: List<StQuickVarControl>,
    val advancedVars: List<StQuickVarControl>,
    val snapshots: List<StPresetSnapshot>,
    val matchedSnapshotId: String?
) {
    val matchedSnapshot: StPresetSnapshot?
        get() = snapshots.firstOrNull { it.id == matchedSnapshotId }

    /** 已被互斥组双向接管的变量键，避免在快捷调节界面里重复展示同一调节项。 */
    val linkedVariableKeys: Set<String>
        get() = mutexGroups.mapNotNull { it.linkedVariableKey }.toSet()
}
