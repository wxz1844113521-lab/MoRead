package com.mozhi.reader.feature.reader

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mozhi.reader.R
import com.mozhi.reader.core.illustration.vision.InlineArtTweakKind
import com.mozhi.reader.core.illustration.vision.InlineArtTweakPreset
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.ui.components.MoReadBottomSheet
import java.util.Locale

private data class DefaultTweakTagSpec(@StringRes val labelRes: Int, @StringRes val instructionRes: Int)

private val defaultCompositionTags = listOf(
    DefaultTweakTagSpec(R.string.v139_quick_tweak_comp_tag_closeup, R.string.v139_quick_tweak_comp_inst_closeup),
    DefaultTweakTagSpec(R.string.v139_quick_tweak_comp_tag_medium, R.string.v139_quick_tweak_comp_inst_medium),
    DefaultTweakTagSpec(R.string.v139_quick_tweak_comp_tag_wide, R.string.v139_quick_tweak_comp_inst_wide),
    DefaultTweakTagSpec(R.string.v139_quick_tweak_comp_tag_high_angle, R.string.v139_quick_tweak_comp_inst_high_angle),
    DefaultTweakTagSpec(R.string.v139_quick_tweak_comp_tag_low_angle, R.string.v139_quick_tweak_comp_inst_low_angle),
    DefaultTweakTagSpec(R.string.v139_quick_tweak_comp_tag_backlight, R.string.v139_quick_tweak_comp_inst_backlight)
)

private val defaultExpressionTags = listOf(
    DefaultTweakTagSpec(R.string.v139_quick_tweak_expr_tag_smile, R.string.v139_quick_tweak_expr_inst_smile),
    DefaultTweakTagSpec(R.string.v139_quick_tweak_expr_tag_cold, R.string.v139_quick_tweak_expr_inst_cold),
    DefaultTweakTagSpec(R.string.v139_quick_tweak_expr_tag_startled, R.string.v139_quick_tweak_expr_inst_startled),
    DefaultTweakTagSpec(R.string.v139_quick_tweak_expr_tag_tearful, R.string.v139_quick_tweak_expr_inst_tearful),
    DefaultTweakTagSpec(R.string.v139_quick_tweak_expr_tag_shy, R.string.v139_quick_tweak_expr_inst_shy),
    DefaultTweakTagSpec(R.string.v139_quick_tweak_expr_tag_angry, R.string.v139_quick_tweak_expr_inst_angry)
)

internal const val MAX_CUSTOM_TWEAK_NAME_CHARS = 24
internal const val MAX_CUSTOM_TWEAK_DESC_CHARS = 200
internal const val MAX_CUSTOM_TWEAK_NOTE_CHARS = 300

internal enum class CustomTweakInputError { EMPTY_NAME, NAME_TOO_LONG, DUPLICATE_NAME }

internal data class CustomTweakInputValidation(
    val name: String = "",
    val instruction: String = "",
    val error: CustomTweakInputError? = null
) {
    val isValid: Boolean get() = error == null
}

/** Validates and normalizes custom composition/expression preset input against empty, overlong and duplicate entries. */
internal fun validateCustomTweakPresetInput(
    rawName: String,
    rawInstruction: String,
    existingNames: Collection<String>
): CustomTweakInputValidation {
    val cleanName = rawName.trim()
    if (cleanName.isEmpty()) return CustomTweakInputValidation(error = CustomTweakInputError.EMPTY_NAME)
    if (cleanName.length > MAX_CUSTOM_TWEAK_NAME_CHARS) {
        return CustomTweakInputValidation(error = CustomTweakInputError.NAME_TOO_LONG)
    }
    if (existingNames.any { it.trim().equals(cleanName, ignoreCase = true) }) {
        return CustomTweakInputValidation(error = CustomTweakInputError.DUPLICATE_NAME)
    }
    val cleanInst = rawInstruction.trim().take(MAX_CUSTOM_TWEAK_DESC_CHARS).ifEmpty { cleanName }
    return CustomTweakInputValidation(name = cleanName, instruction = cleanInst)
}

/** Paper-ink bottom sheet for one-tap art-style preset switching with an AI free-swap fallback. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderStylePresetPickerSheet(
    presets: List<StylePreset>,
    activeStyleId: String?,
    palette: ReaderPalette,
    busy: Boolean = false,
    onDismiss: () -> Unit,
    onSelectPreset: (StylePreset) -> Unit,
    onAiFreeSwap: () -> Unit
) {
    MoReadBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = palette.glassStrong,
        contentColor = palette.onBackground,
        scrimColor = palette.scrim
    ) {
        ReaderStylePresetPickerContent(
            presets = presets, activeStyleId = activeStyleId, palette = palette, busy = busy,
            onDismiss = onDismiss, onSelectPreset = onSelectPreset, onAiFreeSwap = onAiFreeSwap,
            modifier = Modifier.navigationBarsPadding()
        )
    }
}

@Composable
internal fun ReaderStylePresetPickerContent(
    presets: List<StylePreset>,
    activeStyleId: String?,
    palette: ReaderPalette,
    busy: Boolean = false,
    onDismiss: () -> Unit,
    onSelectPreset: (StylePreset) -> Unit,
    onAiFreeSwap: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 16.dp)
            .testTag("reader-style-preset-picker-sheet"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        PickerSheetHeader(
            title = stringResource(R.string.v139_quick_style_title),
            subtitle = stringResource(R.string.v139_quick_style_subtitle),
            closeDesc = stringResource(R.string.v139_quick_style_close),
            closeTag = "reader-style-picker-close",
            palette = palette,
            onDismiss = onDismiss
        )
        if (busy) {
            Text(
                stringResource(R.string.v139_quick_style_busy),
                style = MaterialTheme.typography.labelMedium,
                color = palette.accent,
                modifier = Modifier.testTag("reader-style-picker-busy")
            )
        }
        if (presets.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = palette.onBackground.copy(alpha = if (palette.isDark) 0.05f else 0.035f),
                border = BorderStroke(0.5.dp, palette.glassBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Outlined.Palette, null, tint = palette.muted, modifier = Modifier.size(20.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(stringResource(R.string.v139_quick_style_empty_title), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = palette.onBackground)
                        Text(stringResource(R.string.v139_quick_style_empty_desc), style = MaterialTheme.typography.bodySmall, color = palette.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(presets, key = { it.id }) { preset ->
                    StylePresetPickerRow(preset, preset.id == activeStyleId, palette, !busy) { onSelectPreset(preset) }
                }
            }
        }
        HorizontalDivider(color = palette.glassBorder.copy(alpha = 0.6f))
        Surface(
            onClick = onAiFreeSwap, enabled = !busy, shape = RoundedCornerShape(16.dp),
            color = palette.accentContainer.copy(alpha = if (palette.isDark) 0.72f else 0.85f),
            border = BorderStroke(0.75.dp, palette.accent.copy(alpha = 0.35f)),
            contentColor = palette.onBackground,
            modifier = Modifier.fillMaxWidth().testTag("reader-style-picker-ai-free")
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier.size(32.dp).clip(RoundedCornerShape(10.dp))
                        .background(palette.accent.copy(alpha = if (palette.isDark) 0.22f else 0.14f)),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Outlined.AutoAwesome, null, tint = palette.accent, modifier = Modifier.size(17.dp)) }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(stringResource(R.string.v139_quick_style_ai_free_title), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = palette.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(stringResource(R.string.v139_quick_style_ai_free_desc), style = MaterialTheme.typography.labelSmall, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(Icons.Outlined.ChevronRight, null, tint = palette.accent, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** Paper-ink bottom sheet for quick composition or expression tweaks with built-in & custom presets. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderTweakTagPickerSheet(
    kind: InlineArtTweakKind,
    customPresets: List<InlineArtTweakPreset>,
    palette: ReaderPalette,
    busy: Boolean = false,
    onDismiss: () -> Unit,
    onSelectTag: (label: String, instruction: String) -> Unit,
    onSubmitCustomNote: (note: String) -> Unit,
    onFreeRoll: () -> Unit,
    onAddCustomPreset: (name: String, instruction: String) -> Unit,
    onDeleteCustomPreset: (id: String) -> Unit,
    initialAddFormExpanded: Boolean = false
) {
    MoReadBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = palette.glassStrong,
        contentColor = palette.onBackground,
        scrimColor = palette.scrim
    ) {
        ReaderTweakTagPickerContent(
            kind = kind, customPresets = customPresets, palette = palette, busy = busy,
            onDismiss = onDismiss, onSelectTag = onSelectTag, onSubmitCustomNote = onSubmitCustomNote,
            onFreeRoll = onFreeRoll, onAddCustomPreset = onAddCustomPreset,
            onDeleteCustomPreset = onDeleteCustomPreset, initialAddFormExpanded = initialAddFormExpanded,
            modifier = Modifier.navigationBarsPadding()
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReaderTweakTagPickerContent(
    kind: InlineArtTweakKind,
    customPresets: List<InlineArtTweakPreset>,
    palette: ReaderPalette,
    busy: Boolean = false,
    onDismiss: () -> Unit,
    onSelectTag: (label: String, instruction: String) -> Unit,
    onSubmitCustomNote: (note: String) -> Unit,
    onFreeRoll: () -> Unit,
    onAddCustomPreset: (name: String, instruction: String) -> Unit,
    onDeleteCustomPreset: (id: String) -> Unit,
    initialAddFormExpanded: Boolean = false,
    modifier: Modifier = Modifier
) {
    var addFormExpanded by remember(kind, initialAddFormExpanded) { mutableStateOf(initialAddFormExpanded) }
    var customName by remember(kind) { mutableStateOf("") }
    var customDesc by remember(kind) { mutableStateOf("") }
    var noteDraft by remember(kind) { mutableStateOf("") }
    val isComp = kind == InlineArtTweakKind.COMPOSITION
    val defaultTags = if (isComp) defaultCompositionTags else defaultExpressionTags
    val canSubmitNote = !busy && noteDraft.trim().isNotEmpty()
    val submitNote = {
        val clean = noteDraft.trim()
        if (clean.isNotEmpty()) {
            onSubmitCustomNote(clean)
            noteDraft = ""
        }
    }

    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 14.dp)
            .testTag("reader-tweak-picker-${kind.name.lowercase(Locale.ROOT)}"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        PickerSheetHeader(
            title = stringResource(if (isComp) R.string.v139_quick_tweak_comp_title else R.string.v139_quick_tweak_expr_title),
            subtitle = stringResource(if (isComp) R.string.v139_quick_tweak_comp_subtitle else R.string.v139_quick_tweak_expr_subtitle),
            closeDesc = stringResource(R.string.v139_quick_tweak_close),
            closeTag = "reader-tweak-picker-close",
            palette = palette,
            onDismiss = onDismiss
        )
        if (busy) {
            Text(stringResource(R.string.v139_quick_tweak_busy), style = MaterialTheme.typography.labelMedium, color = palette.accent, modifier = Modifier.testTag("reader-tweak-picker-busy"))
        }
        Column(
            modifier = Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                defaultTags.chunked(3).forEachIndexed { rowIndex, rowItems ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        rowItems.forEachIndexed { colIndex, spec ->
                            val index = rowIndex * 3 + colIndex
                            val label = stringResource(spec.labelRes)
                            val instruction = stringResource(spec.instructionRes)
                            Surface(
                                onClick = { onSelectTag(label, instruction) }, enabled = !busy,
                                shape = RoundedCornerShape(12.dp),
                                color = palette.onBackground.copy(alpha = if (palette.isDark) 0.06f else 0.04f),
                                border = BorderStroke(0.5.dp, palette.glassBorder),
                                contentColor = palette.onBackground,
                                modifier = Modifier.weight(1f).testTag("tweak-default-tag-$index")
                            ) {
                                Box(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 9.dp), contentAlignment = Alignment.Center) {
                                    Text(label, style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp), fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                customPresets.forEach { preset ->
                    TweakCustomTagChip(
                        preset = preset, palette = palette, enabled = !busy,
                        onSelect = { onSelectTag(preset.name, preset.instruction.ifBlank { preset.name }) },
                        onDelete = { onDeleteCustomPreset(preset.id) }
                    )
                }
                Surface(
                    onClick = { addFormExpanded = !addFormExpanded }, enabled = !busy, shape = RoundedCornerShape(999.dp),
                    color = if (addFormExpanded) palette.accentContainer.copy(alpha = if (palette.isDark) 0.55f else 0.7f) else Color.Transparent,
                    border = BorderStroke(0.85.dp, if (addFormExpanded) palette.accent.copy(alpha = 0.6f) else palette.onBackground.copy(alpha = 0.24f)),
                    modifier = Modifier.testTag("tweak-picker-add-custom")
                ) {
                    Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(Icons.Outlined.Add, null, tint = palette.accent, modifier = Modifier.size(14.dp))
                        Text(stringResource(R.string.v139_quick_tweak_add_custom), style = MaterialTheme.typography.labelMedium, color = palette.accent, maxLines = 1)
                    }
                }
            }
            if (addFormExpanded) {
                val existingNames = customPresets.map { it.name }
                TweakInlineAddForm(
                    kind = kind, name = customName, description = customDesc, palette = palette, enabled = !busy,
                    onNameChange = { customName = it.take(MAX_CUSTOM_TWEAK_NAME_CHARS) },
                    onDescriptionChange = { customDesc = it.take(MAX_CUSTOM_TWEAK_DESC_CHARS) },
                    onCancel = { customName = ""; customDesc = ""; addFormExpanded = false },
                    onSave = {
                        val check = validateCustomTweakPresetInput(customName, customDesc, existingNames)
                        if (check.isValid) {
                            onAddCustomPreset(check.name, check.instruction)
                            customName = ""; customDesc = ""; addFormExpanded = false
                        }
                    }
                )
            }
        }
        HorizontalDivider(color = palette.glassBorder.copy(alpha = 0.6f))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = noteDraft, onValueChange = { noteDraft = it.take(MAX_CUSTOM_TWEAK_NOTE_CHARS) }, enabled = !busy, singleLine = true,
                placeholder = { Text(stringResource(if (isComp) R.string.v139_quick_tweak_note_hint_comp else R.string.v139_quick_tweak_note_hint_expr), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { if (canSubmitNote) submitNote() }),
                shape = RoundedCornerShape(14.dp), colors = quickPickerTextFieldColors(palette),
                textStyle = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f).testTag("tweak-picker-note-input")
            )
            Surface(
                onClick = submitNote, enabled = canSubmitNote, shape = RoundedCornerShape(14.dp),
                color = if (canSubmitNote) palette.accent else palette.onBackground.copy(alpha = 0.08f),
                contentColor = if (canSubmitNote) palette.onAccent else palette.muted,
                modifier = Modifier.size(48.dp).testTag("tweak-picker-note-submit")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Outlined.Send, stringResource(R.string.v139_quick_tweak_note_submit_cd), modifier = Modifier.size(18.dp))
                }
            }
        }
        Surface(
            onClick = onFreeRoll, enabled = !busy, shape = RoundedCornerShape(14.dp),
            color = palette.accentContainer.copy(alpha = if (palette.isDark) 0.72f else 0.85f),
            border = BorderStroke(0.75.dp, palette.accent.copy(alpha = 0.35f)),
            contentColor = palette.onBackground,
            modifier = Modifier.fillMaxWidth().testTag("tweak-picker-free-roll")
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.AutoAwesome, null, tint = palette.accent, modifier = Modifier.size(16.dp))
                Text(stringResource(R.string.v139_quick_tweak_free_roll), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = palette.onBackground, modifier = Modifier.padding(start = 6.dp))
            }
        }
        Text(
            text = stringResource(R.string.v139_quick_tweak_lock_hint),
            style = MaterialTheme.typography.labelSmall,
            color = palette.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun PickerSheetHeader(
    title: String,
    subtitle: String,
    closeDesc: String,
    closeTag: String,
    palette: ReaderPalette,
    onDismiss: () -> Unit
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = palette.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = palette.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = onDismiss, modifier = Modifier.testTag(closeTag)) {
            Icon(Icons.Outlined.Close, closeDesc, tint = palette.onBackground)
        }
    }
}
