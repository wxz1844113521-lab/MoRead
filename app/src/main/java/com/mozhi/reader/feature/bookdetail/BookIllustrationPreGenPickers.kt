package com.mozhi.reader.feature.bookdetail

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.automation.PreGenPacing
import com.mozhi.reader.feature.illustrationv2.center.builtInStyleDefaultName
import com.mozhi.reader.feature.illustrationv2.center.builtInStyleNameRes
import com.mozhi.reader.ui.components.MoReadWheelOption
import com.mozhi.reader.ui.components.MoReadWheelPickerSheet

internal enum class PreGenStartMode { CURRENT, FIRST, CUSTOM }

@Composable
internal fun RunningStickyFooter(state: BookIllustrationPreGenUiState, onStop: () -> Unit) {
    val todayText = if (state.activeDailyLimit > 0) {
        stringResource(R.string.v13911_pregen_today_limited, state.generatedToday, state.activeDailyLimit)
    } else {
        stringResource(R.string.v13911_pregen_today_unlimited, state.generatedToday)
    }
    val statusLine = state.activeChapterIndex?.let { idx ->
        stringResource(
            R.string.v13911_pregen_running_status,
            state.activeChapterTitle.ifBlank { stringResource(R.string.v13911_pregen_chapter_num, idx + 1) },
            todayText,
            state.remainingChapters
        )
    } ?: stringResource(R.string.v13911_pregen_running_status_plain, todayText, state.remainingChapters)

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PaperGroupCard {
            Column(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = statusLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val fraction = state.activeProgressFraction
                if (fraction != null) {
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(999.dp))
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(999.dp))
                    )
                }
            }
        }
        Button(
            onClick = onStop,
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer
            ),
            contentPadding = PaddingValues(vertical = 13.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("book-pregen-sheet-stop")
        ) {
            Text(
                text = stringResource(R.string.v13911_pregen_stop_full),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
internal fun GroupSectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
}

@Composable
internal fun PaperGroupCard(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) { content() }
    }
}

@Composable
internal fun GroupDivider() {
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
        modifier = Modifier.padding(horizontal = 14.dp)
    )
}

@Composable
internal fun SheetSettingRow(
    title: String,
    value: String,
    testTag: String,
    subtitle: String? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 172.dp)
        )
        Icon(
            imageVector = Icons.Outlined.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
internal fun StartChapterModeDialog(
    currentChapterNumber: Int,
    selected: PreGenStartMode,
    onDismiss: () -> Unit,
    onSelect: (PreGenStartMode) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.v13911_pregen_start_picker_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PickerOptionItem(
                    label = stringResource(R.string.v13911_pregen_start_opt_current),
                    desc = stringResource(R.string.v13911_pregen_start_opt_current_desc, currentChapterNumber),
                    selected = selected == PreGenStartMode.CURRENT,
                    onClick = { onSelect(PreGenStartMode.CURRENT) }
                )
                PickerOptionItem(
                    label = stringResource(R.string.v13911_pregen_start_opt_first),
                    desc = stringResource(R.string.v13911_pregen_start_opt_first_desc),
                    selected = selected == PreGenStartMode.FIRST,
                    onClick = { onSelect(PreGenStartMode.FIRST) }
                )
                PickerOptionItem(
                    label = stringResource(R.string.v13911_pregen_start_opt_custom),
                    desc = stringResource(R.string.v13911_pregen_start_opt_custom_desc),
                    selected = selected == PreGenStartMode.CUSTOM,
                    onClick = { onSelect(PreGenStartMode.CUSTOM) }
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.i18n_cleanup_cancel)) }
        }
    )
}

@Composable
internal fun PacingPickerDialog(
    selected: PreGenPacing,
    onDismiss: () -> Unit,
    onSelect: (PreGenPacing) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.v13911_pregen_pacing_picker_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PickerOptionItem(
                    label = stringResource(R.string.v13911_pregen_pacing_steady_label),
                    desc = stringResource(R.string.v13911_pregen_pacing_steady_desc),
                    selected = selected == PreGenPacing.STEADY,
                    onClick = { onSelect(PreGenPacing.STEADY) }
                )
                PickerOptionItem(
                    label = stringResource(R.string.v13911_pregen_pacing_balanced_label),
                    desc = stringResource(R.string.v13911_pregen_pacing_balanced_desc),
                    selected = selected == PreGenPacing.BALANCED,
                    onClick = { onSelect(PreGenPacing.BALANCED) }
                )
                PickerOptionItem(
                    label = stringResource(R.string.v13911_pregen_pacing_fast_label),
                    desc = stringResource(R.string.v13911_pregen_pacing_fast_desc),
                    selected = selected == PreGenPacing.FAST,
                    onClick = { onSelect(PreGenPacing.FAST) }
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.i18n_cleanup_cancel)) }
        }
    )
}

@Composable
private fun PickerOptionItem(
    label: String,
    desc: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
        else MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = desc,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (selected) {
                Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
internal fun PreGenSchemeWheelPicker(
    schemes: List<PreGenSchemeOption>,
    activeSchemeId: String?,
    rotationEnabled: Boolean,
    rotationCount: Int,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val inPoolTag = stringResource(R.string.v13911_pregen_scheme_in_pool_tag)
    val options = schemes.mapIndexed { idx, scheme ->
        val sub = buildList {
            if (scheme.model.isNotBlank()) add(scheme.model)
            if (scheme.inRotationPool) add(inPoolTag)
        }.joinToString(" · ").takeIf(String::isNotBlank)
        MoReadWheelOption(value = idx, label = scheme.name, subtitle = sub)
    }
    val selectedIdx = schemes.indexOfFirst { it.id == activeSchemeId }.coerceAtLeast(0)
    val hint = if (rotationEnabled && rotationCount >= 2) {
        stringResource(R.string.v13911_pregen_scheme_picker_hint_rotation, rotationCount)
    } else {
        stringResource(R.string.v13911_pregen_scheme_picker_hint)
    }
    MoReadWheelPickerSheet(
        title = stringResource(R.string.v13911_pregen_scheme_picker_title),
        options = options,
        selectedValue = selectedIdx,
        hint = hint,
        onDismiss = onDismiss,
        onConfirm = { idx -> schemes.getOrNull(idx)?.let { onConfirm(it.id) } }
    )
}

@Composable
internal fun PreGenDirectorWheelPicker(
    presets: List<PreGenStPresetOption>,
    activePresetId: String?,
    onDismiss: () -> Unit,
    onConfirm: (String?) -> Unit
) {
    val builtinLabel = stringResource(R.string.v13911_pregen_director_builtin)
    val builtinDesc = stringResource(R.string.v13911_pregen_director_builtin_desc)
    val stDesc = stringResource(R.string.v13911_pregen_director_st_desc)
    val options = buildList {
        add(MoReadWheelOption(value = 0, label = builtinLabel, subtitle = builtinDesc))
        presets.forEachIndexed { idx, preset ->
            add(MoReadWheelOption(value = idx + 1, label = preset.name, subtitle = stDesc))
        }
    }
    val selectedIdx = activePresetId?.let { id ->
        val pos = presets.indexOfFirst { it.id == id }
        if (pos >= 0) pos + 1 else 0
    } ?: 0
    MoReadWheelPickerSheet(
        title = stringResource(R.string.v13911_pregen_director_picker_title),
        options = options,
        selectedValue = selectedIdx,
        onDismiss = onDismiss,
        onConfirm = { idx ->
            val picked = if (idx == 0) null else presets.getOrNull(idx - 1)?.id
            onConfirm(picked)
        }
    )
}

@Composable
internal fun resolvePreGenStyleDisplayName(id: String?, storedName: String): String {
    if (id.isNullOrBlank()) return storedName.trim()
    val res = builtInStyleNameRes(id) ?: return storedName.trim()
    val defaultName = builtInStyleDefaultName(id) ?: return storedName.trim()
    return if (storedName == defaultName) stringResource(res) else storedName.trim()
}

@Composable
internal fun PreGenStyleWheelPicker(
    styles: List<PreGenStyleOption>,
    activeStyleId: String?,
    onDismiss: () -> Unit,
    onConfirm: (String?) -> Unit
) {
    val noneLabel = stringResource(R.string.v13911_pregen_style_none)
    val noneDesc = stringResource(R.string.v13911_pregen_style_none_desc)
    val itemDesc = stringResource(R.string.v13911_pregen_style_item_desc)
    val options = buildList {
        add(MoReadWheelOption(value = 0, label = noneLabel, subtitle = noneDesc))
        styles.forEachIndexed { idx, style ->
            val label = resolvePreGenStyleDisplayName(style.id, style.name).ifBlank { style.id }
            add(MoReadWheelOption(value = idx + 1, label = label, subtitle = style.note.ifBlank { itemDesc }))
        }
    }
    val selectedIdx = activeStyleId?.let { id ->
        val pos = styles.indexOfFirst { it.id == id }
        if (pos >= 0) pos + 1 else 0
    } ?: 0
    MoReadWheelPickerSheet(
        title = stringResource(R.string.v13911_pregen_style_picker_title),
        options = options,
        selectedValue = selectedIdx,
        onDismiss = onDismiss,
        onConfirm = { idx ->
            val picked = if (idx == 0) null else styles.getOrNull(idx - 1)?.id
            onConfirm(picked)
        }
    )
}
