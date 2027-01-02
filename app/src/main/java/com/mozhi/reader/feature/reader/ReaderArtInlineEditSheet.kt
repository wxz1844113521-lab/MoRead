package com.mozhi.reader.feature.reader

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mozhi.reader.R
import com.mozhi.reader.ai.client.containsHan
import com.mozhi.reader.ai.media.ComicPanelMode
import com.mozhi.reader.ai.media.ImageRecipeCodec
import com.mozhi.reader.ai.media.ReaderInlineArtPrompts
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.ui.components.MoReadBottomSheet

private data class InlineQuickTweak(
    @StringRes val labelRes: Int,
    @StringRes val instructionRes: Int,
    val changesStyle: Boolean = false
)

private val inlineQuickTweaks = listOf(
    InlineQuickTweak(R.string.swarm_art_quick_refine, R.string.reader_art_inline_quick_fidelity_inst),
    InlineQuickTweak(R.string.reader_art_inline_quick_comp, R.string.reader_art_inline_quick_comp_inst),
    InlineQuickTweak(R.string.reader_art_inline_quick_expr, R.string.reader_art_inline_quick_expr_inst),
    InlineQuickTweak(R.string.reader_art_inline_quick_outfit, R.string.reader_art_inline_quick_outfit_inst),
    InlineQuickTweak(R.string.reader_art_inline_quick_style, R.string.reader_art_inline_quick_style_inst, changesStyle = true)
)

/**
 * Chinese-first inline art edit sheet:
 * - Hero large-text Chinese description editor (auto-translates legacy English prompts once).
 * - Quick one-tap tweaks preserving original style & character refs (except explicit "Swap style").
 * - Advanced English positive/negative prompt section collapsed by default at the bottom.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderArtInlineEditSheet(
    art: IllustrationEntity,
    palette: ReaderPalette,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSubmitManual: (String, String, ComicPanelMode) -> Unit,
    onSubmitAi: (String, ComicPanelMode) -> Unit,
    loadChineseDescription: (suspend (IllustrationEntity) -> String)? = null,
    onSubmitChinese: ((String, String, ComicPanelMode) -> Unit)? = null,
    onQuickRefineDirect: ((ComicPanelMode) -> Unit)? = null,
    onOpenCompositionPicker: ((ComicPanelMode) -> Unit)? = null,
    onOpenExpressionPicker: ((ComicPanelMode) -> Unit)? = null,
    onOpenOutfitPicker: ((ComicPanelMode) -> Unit)? = null,
    onOpenStylePicker: ((ComicPanelMode) -> Unit)? = null,
    onSubmitChineseWithBaseline: ((String, String, String, ComicPanelMode) -> Unit)? = null
) {
    val initialPanelMode = remember(art.id) {
        ComicPanelMode.fromPanelCount(ImageRecipeCodec.decode(art.recipeJson)?.comicPanelCount ?: 1)
    }
    var panelMode by remember(art.id) { mutableStateOf(initialPanelMode) }
    var positiveEn by remember(art.id) { mutableStateOf(art.prompt) }
    var negative by remember(art.id) {
        mutableStateOf(ImageRecipeCodec.decode(art.recipeJson)?.style?.negative.orEmpty())
    }
    var chineseDraft by remember(art.id) {
        val persisted = ImageRecipeCodec.decode(art.recipeJson)?.chinesePromptSummary?.trim().orEmpty()
        val usable = persisted.takeUnless { ReaderInlineArtPrompts.isChineseSummaryTooShort(it, art.prompt) }.orEmpty()
        mutableStateOf(
            when {
                usable.isNotEmpty() -> usable
                art.prompt.containsHan() -> art.prompt
                else -> ""
            }
        )
    }
    var initialChineseDraft by remember(art.id) { mutableStateOf(chineseDraft) }
    var aiTweakDraft by remember(art.id) { mutableStateOf("") }
    var translating by remember(art.id) { mutableStateOf(false) }
    var quickInstruction by remember(art.id) { mutableStateOf("") }
    var selectedQuickChangesStyle by remember(art.id) { mutableStateOf(false) }
    var advancedExpanded by remember(art.id) { mutableStateOf(false) }

    LaunchedEffect(art.id, loadChineseDescription) {
        if (chineseDraft.isBlank() && loadChineseDescription != null && art.prompt.isNotBlank()) {
            translating = true
            val translated = runCatching { loadChineseDescription(art) }.getOrDefault(art.prompt)
            if (chineseDraft.isBlank()) {
                chineseDraft = translated
                initialChineseDraft = translated
            }
            translating = false
        }
    }

    MoReadBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = palette.glassStrong,
        contentColor = palette.onBackground,
        scrimColor = palette.scrim
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 18.dp)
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

            // Single-row equal-width quick tweak pills (zero wrapping / orphan pill at 390dp)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                inlineQuickTweaks.forEach { tweak ->
                    val label = stringResource(tweak.labelRes)
                    val value = stringResource(tweak.instructionRes)
                    val active = quickInstruction == value
                    Surface(
                        onClick = {
                            when {
                                tweak.labelRes == R.string.swarm_art_quick_refine && onQuickRefineDirect != null -> {
                                    onQuickRefineDirect(panelMode)
                                    onDismiss()
                                }
                                tweak.labelRes == R.string.reader_art_inline_quick_comp && onOpenCompositionPicker != null -> {
                                    onOpenCompositionPicker(panelMode)
                                }
                                tweak.labelRes == R.string.reader_art_inline_quick_expr && onOpenExpressionPicker != null -> {
                                    onOpenExpressionPicker(panelMode)
                                }
                                tweak.labelRes == R.string.reader_art_inline_quick_outfit && onOpenOutfitPicker != null -> {
                                    onOpenOutfitPicker(panelMode)
                                }
                                tweak.labelRes == R.string.reader_art_inline_quick_style && onOpenStylePicker != null -> {
                                    onOpenStylePicker(panelMode)
                                }
                                active -> {
                                    quickInstruction = ""
                                    selectedQuickChangesStyle = false
                                }
                                else -> {
                                    quickInstruction = value
                                    selectedQuickChangesStyle = tweak.changesStyle
                                }
                            }
                        },
                        shape = RoundedCornerShape(999.dp),
                        color = if (active) palette.accentContainer else palette.onBackground.copy(alpha = .07f),
                        contentColor = if (active) palette.accent else palette.onBackground,
                        modifier = Modifier.weight(1f).testTag("reader-art-inline-quick-$label")
                    ) {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                label,
                                style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // One-sentence AI tweak box: keeps original art style & character DNA locked while applying targeted edits
            OutlinedTextField(
                value = aiTweakDraft,
                onValueChange = { aiTweakDraft = it },
                label = { Text(stringResource(R.string.v141_inline_ai_tweak_label)) },
                placeholder = {
                    Text(
                        stringResource(R.string.v141_inline_ai_tweak_placeholder),
                        style = MaterialTheme.typography.bodyMedium
                    )
                },
                singleLine = false,
                minLines = 1,
                maxLines = 3,
                enabled = !busy,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = palette.onBackground.copy(alpha = .04f),
                    unfocusedContainerColor = palette.onBackground.copy(alpha = .04f),
                    focusedBorderColor = palette.accent.copy(alpha = .58f),
                    unfocusedBorderColor = palette.onBackground.copy(alpha = .12f),
                    focusedTextColor = palette.onBackground,
                    unfocusedTextColor = palette.onBackground,
                    cursorColor = palette.accent
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("reader-art-inline-ai-tweak")
            )

            // Chinese-first primary description editor
            OutlinedTextField(
                value = chineseDraft,
                onValueChange = { chineseDraft = it },
                label = { Text(stringResource(R.string.reader_art_inline_zh_label)) },
                placeholder = {
                    Text(
                        stringResource(
                            if (translating) R.string.reader_art_inline_zh_translating
                            else R.string.reader_art_inline_zh_placeholder
                        ),
                        style = MaterialTheme.typography.bodyMedium
                    )
                },
                supportingText = if (translating && chineseDraft.isBlank()) {
                    {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 1.8.dp,
                                color = palette.accent
                            )
                            Text(
                                stringResource(R.string.reader_art_inline_zh_translating),
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.muted
                            )
                        }
                    }
                } else null,
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 24.sp),
                minLines = 4,
                maxLines = 8,
                enabled = !busy,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = palette.onBackground.copy(alpha = .04f),
                    unfocusedContainerColor = palette.onBackground.copy(alpha = .04f),
                    focusedBorderColor = palette.accent.copy(alpha = .58f),
                    unfocusedBorderColor = palette.onBackground.copy(alpha = .12f),
                    focusedTextColor = palette.onBackground,
                    unfocusedTextColor = palette.onBackground,
                    cursorColor = palette.accent
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 128.dp)
                    .testTag("reader-art-inline-zh-description")
            )

            if (!selectedQuickChangesStyle &&
                !ReaderInlineArtPrompts.isStyleChangeInstruction(aiTweakDraft) &&
                !ReaderInlineArtPrompts.isStyleChangeInstruction(chineseDraft)
            ) {
                val hintRes = if (initialChineseDraft.isNotBlank() && chineseDraft.trim() != initialChineseDraft.trim()) {
                    R.string.v144_art_inline_delta_sync_hint
                } else {
                    R.string.reader_art_inline_style_locked_hint
                }
                Text(
                    text = stringResource(hintRes),
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.muted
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
                testTag = "inline-edit-panel-format-row"
            )

            // Primary action: One-sentence AI tweak -> quick chip -> Chinese edit
            Button(
                onClick = {
                    val aiInstruction = aiTweakDraft.trim()
                    val quick = quickInstruction.trim()
                    val zh = chineseDraft.trim()
                    when {
                        aiInstruction.isNotEmpty() -> onSubmitAi(aiInstruction, panelMode)
                        quick.isNotEmpty() -> onSubmitAi(quick, panelMode)
                        zh.isNotEmpty() && onSubmitChineseWithBaseline != null ->
                            onSubmitChineseWithBaseline(initialChineseDraft.trim(), zh, negative, panelMode)
                        zh.isNotEmpty() && onSubmitChinese != null -> onSubmitChinese(zh, negative, panelMode)
                        zh.isNotEmpty() -> onSubmitManual(zh, negative, panelMode)
                        else -> onSubmitAi("", panelMode)
                    }
                    onDismiss()
                },
                enabled = !busy,
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.accent,
                    contentColor = palette.onAccent,
                    disabledContainerColor = palette.onBackground.copy(alpha = .12f),
                    disabledContentColor = palette.muted
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("reader-art-inline-zh-submit")
            ) {
                Text(stringResource(R.string.reader_art_inline_zh_submit), fontWeight = FontWeight.SemiBold)
            }

            // Default-collapsed Advanced English prompt disclosure
            Surface(
                onClick = { advancedExpanded = !advancedExpanded },
                color = Color.Transparent,
                contentColor = palette.onBackground.copy(alpha = .75f),
                modifier = Modifier.fillMaxWidth().testTag("reader-art-inline-advanced-toggle")
            ) {
                Text(
                    text = (if (advancedExpanded) "▾ " else "▸ ") +
                        stringResource(R.string.reader_art_inline_advanced_en_toggle),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            }
            if (advancedExpanded) {
                OutlinedTextField(
                    positiveEn,
                    { positiveEn = it },
                    label = { Text(stringResource(R.string.reader_art_inline_positive_label)) },
                    minLines = 3,
                    maxLines = 6,
                    enabled = !busy,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().testTag("reader-art-inline-positive")
                )
                OutlinedTextField(
                    negative,
                    { negative = it },
                    label = { Text(stringResource(R.string.reader_art_inline_negative_label)) },
                    singleLine = true,
                    enabled = !busy,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().testTag("reader-art-inline-negative")
                )
                Button(
                    onClick = { onSubmitManual(positiveEn, negative, panelMode); onDismiss() },
                    enabled = !busy && positiveEn.isNotBlank(),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.fillMaxWidth().testTag("reader-art-inline-manual-submit")
                ) {
                    Text(stringResource(R.string.reader_art_inline_manual_submit))
                }
            }
        }
    }
}
