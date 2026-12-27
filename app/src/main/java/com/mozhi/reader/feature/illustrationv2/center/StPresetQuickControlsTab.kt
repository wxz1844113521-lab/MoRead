package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.stpreset.StMutexGroupSource
import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.ai.stpreset.StPresetQuickControlApplier
import com.mozhi.reader.ai.stpreset.StQuickControlSummary
import com.mozhi.reader.ai.stpreset.StQuickVarControl
import com.mozhi.reader.feature.illustrationv2.FoldSection
import com.mozhi.reader.ui.components.MoReadRowDivider
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.theme.SemanticSlot

internal enum class StEditorModeTab { QUICK, ENTRIES }

/** 与全局导演页 `DirectorSegmentedSwitcher` 同款的纸墨二段胶囊切换条。 */
@Composable
internal fun StEditorModeSwitcher(
    selectedTab: StEditorModeTab,
    onSelect: (StEditorModeTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = modifier.fillMaxWidth().testTag("st-editor-mode-switcher")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            EditorTabPill(
                label = stringResource(R.string.st_quick_tab_quick),
                isSelected = selectedTab == StEditorModeTab.QUICK,
                tag = "st-editor-tab-quick",
                onClick = { onSelect(StEditorModeTab.QUICK) },
                modifier = Modifier.weight(1f)
            )
            EditorTabPill(
                label = stringResource(R.string.st_quick_tab_entries),
                isSelected = selectedTab == StEditorModeTab.ENTRIES,
                tag = "st-editor-tab-entries",
                onClick = { onSelect(StEditorModeTab.ENTRIES) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun EditorTabPill(
    label: String,
    isSelected: Boolean,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = if (isSelected) MaterialTheme.colorScheme.surface else Color.Transparent,
        border = if (isSelected) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        } else null,
        tonalElevation = if (isSelected) 1.dp else 0.dp,
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .semantics { selected = isSelected }
            .clickable(onClick = onClick)
            .testTag(tag)
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * 预设快捷调节页：清爽纸墨单行条目 + 竖向滚轮 / Switch，
 * 顶部常用搭配、中间互斥组与快捷参数、底部默认折叠的高级长文本参数。
 */
@Composable
internal fun StPresetQuickControlsTab(
    doc: StPresetDocument,
    summary: StQuickControlSummary,
    busy: Boolean,
    onWorkingChange: (StPresetDocument) -> Unit
) {
    var activePicker by remember(doc.id) { mutableStateOf<QuickPickerState?>(null) }
    var showSaveSnapshot by remember(doc.id) { mutableStateOf(false) }
    var editingChoiceVar by remember(doc.id) { mutableStateOf<StQuickVarControl?>(null) }

    val wheelMutexGroups = remember(summary) { summary.mutexGroups.filterNot { it.isBinaryToggle } }
    val binaryMutexGroups = remember(summary) { summary.mutexGroups.filter { it.isBinaryToggle } }
    val linkedKeys = remember(summary) { summary.linkedVariableKeys }
    val standaloneToggles = remember(summary, linkedKeys) { summary.toggleVars.filter { it.key !in linkedKeys } }
    val standaloneChoices = remember(summary, linkedKeys) { summary.choiceVars.filter { it.key !in linkedKeys } }

    Column(
        modifier = Modifier.fillMaxWidth().testTag("st-quick-controls-tab"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SnapshotSection(
            summary = summary,
            busy = busy,
            onOpenPicker = { if (summary.snapshots.isNotEmpty()) activePicker = QuickPickerState.Snapshot },
            onSaveSnapshot = { showSaveSnapshot = true },
            onDeleteMatched = {
                summary.matchedSnapshotId?.let { id ->
                    onWorkingChange(StPresetQuickControlApplier.deleteSnapshot(doc, id))
                }
            }
        )

        if (wheelMutexGroups.isNotEmpty()) {
            MoReadSection(
                title = stringResource(R.string.st_quick_mutex_section_title),
                tone = SemanticSlot.KNOWLEDGE,
                modifier = Modifier.testTag("st-quick-mutex-section")
            ) {
                wheelMutexGroups.forEachIndexed { index, group ->
                    if (index > 0) MoReadRowDivider(inset = 14.dp)
                    val valueLabel = when {
                        group.isMixed -> stringResource(R.string.st_quick_mutex_mixed)
                        group.selectedOption != null -> group.selectedOption!!.label
                        else -> stringResource(R.string.st_quick_mutex_none)
                    }
                    val subtitle = if (group.source == StMutexGroupSource.CUSTOM) {
                        stringResource(R.string.st_quick_mutex_custom_tag)
                    } else null
                    QuickValueRow(
                        title = group.label,
                        value = valueLabel,
                        subtitle = subtitle,
                        enabled = !busy,
                        onClick = { activePicker = QuickPickerState.Mutex(group) },
                        modifier = Modifier.testTag("st-quick-mutex-${group.id}")
                    )
                }
            }
        }

        val hasParamRows = binaryMutexGroups.isNotEmpty() || standaloneToggles.isNotEmpty() ||
            summary.numberVars.isNotEmpty() || standaloneChoices.isNotEmpty()
        if (hasParamRows) {
            MoReadSection(
                title = stringResource(R.string.st_quick_vars_section_title),
                tone = SemanticSlot.KNOWLEDGE,
                modifier = Modifier.testTag("st-quick-vars-section")
            ) {
                var rowIndex = 0
                binaryMutexGroups.forEach { group ->
                    if (rowIndex++ > 0) MoReadRowDivider(inset = 14.dp)
                    QuickSwitchRow(
                        title = group.label,
                        checked = group.selectedOption?.togglePolarity == true,
                        enabled = !busy,
                        onCheckedChange = {
                            onWorkingChange(StPresetQuickControlApplier.toggleMutexGroup(doc, group.id, it))
                        },
                        modifier = Modifier.testTag("st-quick-toggle-mutex-${group.id}")
                    )
                }
                standaloneToggles.forEach { control ->
                    if (rowIndex++ > 0) MoReadRowDivider(inset = 14.dp)
                    QuickSwitchRow(
                        title = control.key,
                        checked = control.isToggleOn == true,
                        enabled = !busy,
                        onCheckedChange = {
                            onWorkingChange(StPresetQuickControlApplier.toggleVariable(doc, control.key, it))
                        },
                        modifier = Modifier.testTag("st-quick-toggle-var-${control.key}")
                    )
                }
                summary.numberVars.forEach { control ->
                    if (rowIndex++ > 0) MoReadRowDivider(inset = 14.dp)
                    QuickValueRow(
                        title = control.key,
                        value = control.currentValue,
                        enabled = !busy,
                        onClick = { activePicker = QuickPickerState.NumberVar(control) },
                        modifier = Modifier.testTag("st-quick-number-var-${control.key}")
                    )
                }
                standaloneChoices.forEach { control ->
                    if (rowIndex++ > 0) MoReadRowDivider(inset = 14.dp)
                    QuickValueRow(
                        title = control.key,
                        value = control.currentValue.ifBlank { stringResource(R.string.st_quick_var_empty_value) },
                        enabled = !busy,
                        onClick = {
                            if (control.choiceOptions.size >= 2) {
                                activePicker = QuickPickerState.ChoiceVar(control)
                            } else {
                                editingChoiceVar = control
                            }
                        },
                        modifier = Modifier.testTag("st-quick-choice-var-${control.key}")
                    )
                }
            }
        }

        if (summary.advancedVars.isNotEmpty()) {
            FoldSection(
                title = stringResource(R.string.st_quick_advanced_title),
                summary = stringResource(R.string.st_quick_advanced_summary, summary.advancedVars.size),
                initiallyExpanded = false,
                bordered = true,
                testTag = "st-quick-advanced-section"
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    summary.advancedVars.forEach { control ->
                        AdvancedVariableRow(
                            control = control,
                            override = doc.variableOverrides[control.key],
                            onOverride = { value ->
                                onWorkingChange(StPresetQuickControlApplier.setVariableValue(doc, control.key, value))
                            }
                        )
                    }
                }
            }
        }
    }

    QuickPickerHost(
        picker = activePicker,
        doc = doc,
        summary = summary,
        onDismiss = { activePicker = null },
        onApplyDoc = { updated ->
            activePicker = null
            onWorkingChange(updated)
        },
        onManualInputChoice = { target ->
            activePicker = null
            editingChoiceVar = target
        }
    )

    if (showSaveSnapshot) {
        SaveStSnapshotDialog(
            initialName = summary.matchedSnapshot?.name.orEmpty(),
            busy = busy,
            onDismiss = { showSaveSnapshot = false },
            onConfirm = { name ->
                showSaveSnapshot = false
                onWorkingChange(StPresetQuickControlApplier.saveSnapshot(doc, name))
            }
        )
    }

    editingChoiceVar?.let { target ->
        EditQuickVarDialog(
            control = target,
            busy = busy,
            onDismiss = { editingChoiceVar = null },
            onConfirm = { value ->
                editingChoiceVar = null
                onWorkingChange(StPresetQuickControlApplier.setVariableValue(doc, target.key, value))
            }
        )
    }
}
