package com.mozhi.reader.feature.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.ComicPanelMode
import com.mozhi.reader.ai.media.ComicPanelPromptSupport

/** Restrained two-state paper-ink toggle: Direct draw (default) vs Draft-first Chinese confirm. */
@Composable
internal fun SelectionDirectGateToggle(
    mode: SelectionDirectGateMode,
    onSelect: (SelectionDirectGateMode) -> Unit,
    ink: Color,
    muted: Color,
    accent: Color,
    surfaceColor: Color,
    borderColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = surfaceColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier.fillMaxWidth().testTag("selection-direct-gate-toggle")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            GateOption(
                label = stringResource(R.string.sw2_gate_direct),
                active = mode == SelectionDirectGateMode.DIRECT,
                accent = accent,
                ink = ink,
                muted = muted,
                tag = "selection-direct-gate-direct",
                modifier = Modifier.weight(1f),
                onClick = { onSelect(SelectionDirectGateMode.DIRECT) }
            )
            GateOption(
                label = stringResource(R.string.sw2_gate_draft),
                active = mode == SelectionDirectGateMode.DRAFT_FIRST,
                accent = accent,
                ink = ink,
                muted = muted,
                tag = "selection-direct-gate-draft",
                modifier = Modifier.weight(1f),
                onClick = { onSelect(SelectionDirectGateMode.DRAFT_FIRST) }
            )
        }
    }
}

@Composable
private fun GateOption(
    label: String,
    active: Boolean,
    accent: Color,
    ink: Color,
    muted: Color,
    tag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (active) accent.copy(alpha = 0.14f) else Color.Transparent,
        border = if (active) BorderStroke(1.dp, accent.copy(alpha = 0.42f)) else null,
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .semantics { selected = active }
            .testTag(tag)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            color = if (active) accent else muted.takeIf { !active } ?: ink,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp, horizontal = 8.dp)
        )
    }
}

/** Pure state transitions for dual-gate & multi-panel draft editing (unit-testable). */
internal object SelectionDirectDraftReducer {

    fun switchPanelMode(state: SelectionDirectSheetState, nextMode: ComicPanelMode): SelectionDirectSheetState {
        if (nextMode == state.panelMode) return state
        val nextPanels = if (nextMode.isMultiPanel) {
            val source = if (state.draftPanelsZh.isNotEmpty()) {
                state.draftPanelsZh
            } else {
                ComicPanelPromptSupport.splitComicDraftPanels(state.draftChineseOverview, nextMode.panelCount)
            }
            ComicPanelPromptSupport.normalizePanelList(source, nextMode.panelCount)
        } else {
            emptyList()
        }
        val nextOverview = if (nextMode.isMultiPanel) {
            ComicPanelPromptSupport.composeComicDraftText(nextMode, nextPanels)
        } else {
            state.draftPanelsZh.filter(String::isNotBlank).joinToString("。").ifBlank { state.draftChineseOverview }
        }
        return state.copy(
            panelMode = nextMode,
            draftPanelsZh = nextPanels,
            draftChineseOverview = nextOverview
        )
    }

    fun updateChinesePanel(state: SelectionDirectSheetState, index: Int, value: String): SelectionDirectSheetState {
        val count = state.panelMode.panelCount.coerceAtLeast(1)
        val base = ComicPanelPromptSupport.normalizePanelList(
            if (state.draftPanelsZh.size == count) state.draftPanelsZh
            else ComicPanelPromptSupport.splitComicDraftPanels(state.draftChineseOverview, count),
            count
        ).toMutableList()
        if (index in base.indices) base[index] = value
        return state.copy(
            draftPanelsZh = base,
            draftChineseOverview = ComicPanelPromptSupport.composeComicDraftText(state.panelMode, base)
        )
    }

    fun updateChineseOverview(state: SelectionDirectSheetState, value: String): SelectionDirectSheetState {
        val nextPanels = if (state.panelMode.isMultiPanel) {
            ComicPanelPromptSupport.splitComicDraftPanels(value, state.panelMode.panelCount)
        } else listOf(value)
        return state.copy(
            draftChineseOverview = value,
            draftPanelsZh = nextPanels
        )
    }

    fun appendQuickModifier(state: SelectionDirectSheetState, modifierHint: String): SelectionDirectSheetState {
        val clean = modifierHint.trim()
        if (clean.isEmpty()) return state
        val merged = listOf(state.quickModifier.trim(), clean)
            .filter(String::isNotBlank)
            .distinct()
            .joinToString("；")
        return state.copy(quickModifier = merged)
    }

    fun clearBusyFlags(state: SelectionDirectSheetState): SelectionDirectSheetState =
        state.copy(isDrafting = false, isGenerating = false)
}

@Composable
internal fun HeaderTogglePill(
    label: String,
    active: Boolean,
    activeColor: Color,
    muted: Color,
    surfaceColor: Color,
    borderColor: Color,
    tag: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (active) activeColor.copy(alpha = 0.14f) else surfaceColor,
        border = BorderStroke(1.dp, if (active) activeColor.copy(alpha = 0.55f) else borderColor),
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .testTag(tag)
    ) {
        androidx.compose.foundation.layout.Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            androidx.compose.foundation.layout.Box(
                Modifier
                    .size(7.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .background(if (active) activeColor else muted.copy(alpha = 0.45f))
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (active) activeColor else muted
            )
        }
    }
}
