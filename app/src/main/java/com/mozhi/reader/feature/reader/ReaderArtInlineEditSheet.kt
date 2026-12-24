package com.mozhi.reader.feature.reader

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import com.mozhi.reader.ai.media.ImageRecipeCodec
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.ui.components.MoReadBottomSheet

private enum class InlineEditTab { AI, MANUAL }

private data class InlineQuickTweak(
    @StringRes val labelRes: Int,
    @StringRes val instructionRes: Int
)

private val inlineQuickTweaks = listOf(
    InlineQuickTweak(R.string.reader_art_inline_quick_closeup, R.string.reader_art_inline_quick_closeup_instruction),
    InlineQuickTweak(R.string.reader_art_inline_quick_expression, R.string.reader_art_inline_quick_expression_instruction),
    InlineQuickTweak(R.string.reader_art_inline_quick_lighting, R.string.reader_art_inline_quick_lighting_instruction),
    InlineQuickTweak(R.string.reader_art_inline_quick_action, R.string.reader_art_inline_quick_action_instruction)
)

/** 阅读页「原地微调」纸页风弹层：双段 Tab 分开 AI 一句话改与手动编辑提示词。 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ReaderArtInlineEditSheet(
    art: IllustrationEntity,
    palette: ReaderPalette,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSubmitManual: (String, String, ComicPanelMode) -> Unit,
    onSubmitAi: (String, ComicPanelMode) -> Unit
) {
    val initialPanelMode = remember(art.id) {
        ComicPanelMode.fromPanelCount(ImageRecipeCodec.decode(art.recipeJson)?.comicPanelCount ?: 1)
    }
    var panelMode by remember(art.id) { mutableStateOf(initialPanelMode) }
    var tab by remember(art.id) { mutableStateOf(InlineEditTab.AI) }
    var positive by remember(art.id) { mutableStateOf(art.prompt) }
    var negative by remember(art.id) {
        mutableStateOf(ImageRecipeCodec.decode(art.recipeJson)?.style?.negative.orEmpty())
    }
    var negativeExpanded by remember(art.id) { mutableStateOf(false) }
    var instruction by remember(art.id) { mutableStateOf("") }
    MoReadBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = palette.glassStrong,
        contentColor = palette.onBackground,
        scrimColor = palette.scrim
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 16.dp)
                .testTag("reader-art-inline-edit-sheet"),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.reader_art_inline_edit_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("reader-art-inline-edit-close")) {
                    Icon(Icons.Outlined.Close, stringResource(R.string.i18n_cleanup_close))
                }
            }
            if (busy) {
                Text(
                    stringResource(R.string.reader_art_inline_redrawing),
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.accent,
                    modifier = Modifier.testTag("reader-art-inline-edit-busy")
                )
            }
            // Paper-ink segmented control with two tabs.
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = palette.onBackground.copy(alpha = .06f),
                contentColor = palette.onBackground,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    Modifier.padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    InlineEditTabButton(
                        label = stringResource(R.string.reader_art_inline_tab_ai),
                        selected = tab == InlineEditTab.AI,
                        tag = "reader-art-inline-tab-ai",
                        palette = palette,
                        modifier = Modifier.weight(1f)
                    ) { tab = InlineEditTab.AI }
                    InlineEditTabButton(
                        label = stringResource(R.string.reader_art_inline_tab_manual),
                        selected = tab == InlineEditTab.MANUAL,
                        tag = "reader-art-inline-tab-manual",
                        palette = palette,
                        modifier = Modifier.weight(1f)
                    ) { tab = InlineEditTab.MANUAL }
                }
            }
            if (tab == InlineEditTab.AI) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    inlineQuickTweaks.forEach { tweak ->
                        val label = stringResource(tweak.labelRes)
                        val value = stringResource(tweak.instructionRes)
                        val active = instruction == value
                        Surface(
                            onClick = { instruction = value },
                            shape = RoundedCornerShape(999.dp),
                            color = if (active) palette.accentContainer else palette.onBackground.copy(alpha = .07f),
                            contentColor = if (active) palette.accent else palette.onBackground,
                            modifier = Modifier.testTag("reader-art-inline-quick-$label")
                        ) {
                            Text(
                                label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
                OutlinedTextField(
                    instruction,
                    { instruction = it },
                    placeholder = {
                        Text(
                            stringResource(R.string.reader_art_inline_ai_placeholder),
                            style = MaterialTheme.typography.bodySmall
                        )
                    },
                    minLines = 3,
                    maxLines = 5,
                    enabled = !busy,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = palette.onBackground.copy(alpha = .04f),
                        unfocusedContainerColor = palette.onBackground.copy(alpha = .04f),
                        disabledContainerColor = palette.onBackground.copy(alpha = .04f),
                        focusedBorderColor = palette.accent.copy(alpha = .55f),
                        unfocusedBorderColor = palette.onBackground.copy(alpha = .10f),
                        disabledBorderColor = palette.onBackground.copy(alpha = .08f),
                        focusedTextColor = palette.onBackground,
                        unfocusedTextColor = palette.onBackground,
                        disabledTextColor = palette.onBackground.copy(alpha = .55f),
                        cursorColor = palette.accent,
                        focusedPlaceholderColor = palette.onBackground.copy(alpha = .45f),
                        unfocusedPlaceholderColor = palette.onBackground.copy(alpha = .45f),
                        disabledPlaceholderColor = palette.onBackground.copy(alpha = .35f)
                    ),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp)
                        .testTag("reader-art-inline-instruction")
                )
                ComicPanelSettingRow(
                    mode = panelMode,
                    onSelect = { panelMode = it },
                    ink = palette.onBackground,
                    muted = palette.muted,
                    accent = palette.accent,
                    surfaceColor = palette.onBackground.copy(alpha = 0.045f),
                    borderColor = palette.onBackground.copy(alpha = 0.10f),
                    pickerContainerColor = palette.glassStrong,
                    testTag = "inline-edit-panel-format-row"
                )
                Button(
                    onClick = { onSubmitAi(instruction, panelMode); onDismiss() },
                    enabled = !busy,
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.accent,
                        contentColor = palette.onAccent,
                        disabledContainerColor = palette.onBackground.copy(alpha = .12f),
                        disabledContentColor = palette.muted
                    ),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .testTag("reader-art-inline-ai-submit")
                ) {
                    Text(stringResource(R.string.reader_art_inline_ai_submit), fontWeight = FontWeight.SemiBold)
                }
            } else {
                OutlinedTextField(
                    positive,
                    { positive = it },
                    label = { Text(stringResource(R.string.reader_art_inline_positive_label)) },
                    minLines = 3,
                    maxLines = 6,
                    enabled = !busy,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.accent.copy(alpha = .65f),
                        focusedLabelColor = palette.accent,
                        cursorColor = palette.accent
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("reader-art-inline-positive")
                )
                Text(
                    stringResource(R.string.reader_art_inline_manual_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.onBackground.copy(alpha = .65f)
                )
                Surface(
                    onClick = { negativeExpanded = !negativeExpanded },
                    color = Color.Transparent,
                    contentColor = palette.onBackground.copy(alpha = .75f),
                    modifier = Modifier.fillMaxWidth().testTag("reader-art-inline-negative-toggle")
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            (if (negativeExpanded) "▾ " else "▸ ") +
                                stringResource(R.string.reader_art_inline_negative_toggle),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
                if (negativeExpanded) {
                    OutlinedTextField(
                        negative,
                        { negative = it },
                        label = { Text(stringResource(R.string.reader_art_inline_negative_label)) },
                        singleLine = true,
                        enabled = !busy,
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.accent.copy(alpha = .65f),
                            focusedLabelColor = palette.accent,
                            cursorColor = palette.accent
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("reader-art-inline-negative")
                    )
                }
                ComicPanelSettingRow(
                    mode = panelMode,
                    onSelect = { panelMode = it },
                    ink = palette.onBackground,
                    muted = palette.muted,
                    accent = palette.accent,
                    surfaceColor = palette.onBackground.copy(alpha = 0.045f),
                    borderColor = palette.onBackground.copy(alpha = 0.10f),
                    pickerContainerColor = palette.glassStrong,
                    testTag = "inline-edit-manual-panel-format-row"
                )
                Button(
                    onClick = { onSubmitManual(positive, negative, panelMode); onDismiss() },
                    enabled = !busy && positive.isNotBlank(),
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.accent,
                        contentColor = palette.onAccent,
                        disabledContainerColor = palette.onBackground.copy(alpha = .12f),
                        disabledContentColor = palette.muted
                    ),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .testTag("reader-art-inline-manual-submit")
                ) {
                    Text(stringResource(R.string.reader_art_inline_manual_submit), fontWeight = FontWeight.SemiBold)
                }
            }
            if (busy) {
                Text(
                    stringResource(R.string.reader_art_inline_working),
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.onBackground.copy(alpha = .65f)
                )
            }
        }
    }
}

@Composable
private fun InlineEditTabButton(
    label: String,
    selected: Boolean,
    tag: String,
    palette: ReaderPalette,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = if (selected) palette.accentContainer else Color.Transparent,
        contentColor = if (selected) palette.accent else palette.onBackground.copy(alpha = .7f),
        modifier = modifier.testTag(tag).semantics { this.selected = selected }
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 9.dp)
        )
    }
}