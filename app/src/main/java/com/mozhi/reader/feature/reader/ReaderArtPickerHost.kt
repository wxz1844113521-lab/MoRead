package com.mozhi.reader.feature.reader

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.ComicPanelMode
import com.mozhi.reader.ai.media.WardrobeInlineArtBridge
import com.mozhi.reader.ai.novel.CharacterWardrobeEntry
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.illustration.vision.InlineArtTweakKind
import com.mozhi.reader.core.illustration.vision.InlineArtTweakPreset
import com.mozhi.reader.core.illustration.vision.InlineArtTweakPresetStore
import com.mozhi.reader.core.illustration.vision.StylePresetState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class ReaderArtSubPicker {
    OUTFIT,
    STYLE,
    COMPOSITION,
    EXPRESSION
}

/**
 * Shared sub-picker host for the 4 layered quick-tweak pickers (outfit, style, composition, expression),
 * reused by both the long-press quick sheet and the inline art edit sheet.
 */
@Composable
internal fun ReaderArtSubPickerHost(
    picker: ReaderArtSubPicker,
    bookId: Long,
    art: IllustrationEntity,
    panelMode: ComicPanelMode,
    palette: ReaderPalette,
    busy: Boolean,
    viewModel: ReaderViewModel,
    inlineController: ReaderInlineArtController,
    scope: CoroutineScope,
    context: Context,
    orderedWardrobe: List<CharacterWardrobeEntry>,
    matchedCharacterKeys: Set<String>,
    onDismissAll: () -> Unit
) {
    when (picker) {
        ReaderArtSubPicker.OUTFIT -> {
            val outfitHint = stringResource(R.string.i18n_cleanup_art_quick_outfit_hint)
            ReaderWardrobeOutfitPickerSheet(
                entries = orderedWardrobe,
                matchedCharacterKeys = matchedCharacterKeys,
                palette = palette,
                busy = busy,
                onDismiss = onDismissAll,
                onAiFreeSwap = {
                    inlineController.aiTweakInPlace(bookId, art, outfitHint, panelMode)
                    onDismissAll()
                },
                onSelectOutfit = { item ->
                    inlineController.swapWardrobeOutfitInPlace(bookId, art, item, panelMode)
                    onDismissAll()
                }
            )
        }

        ReaderArtSubPicker.STYLE -> {
            val styleHint = stringResource(R.string.i18n_cleanup_art_quick_style_hint)
            var styleState by remember(bookId, art.id) { mutableStateOf<StylePresetState?>(null) }
            LaunchedEffect(bookId, art.id) {
                val runtime = viewModel.illustrationRuntime()
                styleState = withContext(Dispatchers.IO) {
                    runCatching { runtime.stylePresets.load() }.getOrDefault(StylePresetState())
                }
            }
            val loaded = styleState
            ReaderStylePresetPickerSheet(
                presets = loaded?.presets.orEmpty(),
                activeStyleId = loaded?.activeStyleForBook(bookId)?.id,
                palette = palette,
                busy = busy,
                onDismiss = onDismissAll,
                onSelectPreset = { preset ->
                    val runtime = viewModel.illustrationRuntime()
                    inlineController.swapStylePresetInPlace(bookId, art, preset, panelMode) {
                        runtime.stylePresets.setBookStyle(bookId, preset.id)
                    }
                    onDismissAll()
                },
                onAiFreeSwap = {
                    inlineController.aiTweakInPlace(bookId, art, styleHint, panelMode)
                    onDismissAll()
                }
            )
        }

        ReaderArtSubPicker.COMPOSITION, ReaderArtSubPicker.EXPRESSION -> {
            val kind = if (picker == ReaderArtSubPicker.COMPOSITION) {
                InlineArtTweakKind.COMPOSITION
            } else {
                InlineArtTweakKind.EXPRESSION
            }
            val freeRollHint = stringResource(
                if (kind == InlineArtTweakKind.COMPOSITION) {
                    R.string.i18n_cleanup_art_quick_composition_hint
                } else {
                    R.string.i18n_cleanup_art_quick_expression_hint
                }
            )
            val store = remember(context) { InlineArtTweakPresetStore.forContext(context) }
            var customPresets by remember(kind, store) { mutableStateOf<List<InlineArtTweakPreset>>(emptyList()) }
            LaunchedEffect(kind, store) {
                customPresets = withContext(Dispatchers.IO) {
                    runCatching { store.customPresets(kind) }.getOrDefault(emptyList())
                }
            }
            ReaderTweakTagPickerSheet(
                kind = kind,
                customPresets = customPresets,
                palette = palette,
                busy = busy,
                onDismiss = onDismissAll,
                onSelectTag = { label, instruction ->
                    inlineController.tweakCompositionOrExpressionInPlace(
                        bookId = bookId,
                        art = art,
                        kind = kind,
                        label = label,
                        instruction = instruction,
                        panelMode = panelMode
                    )
                    onDismissAll()
                },
                onSubmitCustomNote = { note ->
                    val trimmed = note.trim()
                    if (trimmed.isNotEmpty()) {
                        inlineController.tweakCompositionOrExpressionInPlace(
                            bookId = bookId,
                            art = art,
                            kind = kind,
                            label = trimmed,
                            instruction = trimmed,
                            panelMode = panelMode
                        )
                        onDismissAll()
                    }
                },
                onFreeRoll = {
                    inlineController.aiTweakInPlace(bookId, art, freeRollHint, panelMode)
                    onDismissAll()
                },
                onAddCustomPreset = { name, instruction ->
                    scope.launch {
                        val updated = withContext(Dispatchers.IO) {
                            runCatching {
                                val current = store.customPresets(kind)
                                val check = validateCustomTweakPresetInput(name, instruction, current.map { it.name })
                                if (check.isValid) {
                                    store.addCustom(kind, check.name, check.instruction)
                                }
                                store.customPresets(kind)
                            }.getOrNull()
                        }
                        if (updated != null) customPresets = updated
                    }
                },
                onDeleteCustomPreset = { id ->
                    scope.launch {
                        val updated = withContext(Dispatchers.IO) {
                            runCatching {
                                store.deleteCustom(id)
                                store.customPresets(kind)
                            }.getOrNull()
                        }
                        if (updated != null) customPresets = updated
                    }
                }
            )
        }
    }
}

/**
 * Shared read-only merged wardrobe loader for both the inline edit sheet and the long-press
 * quick art sheet so Studio Library outfits and VN wardrobe stay identical across both entries.
 */
@Composable
internal fun rememberMergedWardrobeForArt(
    bookId: Long,
    art: IllustrationEntity?,
    viewModel: ReaderViewModel
): Pair<List<CharacterWardrobeEntry>, Set<String>> {
    val stageStatus by viewModel.novelStageStatus.collectAsStateWithLifecycle()
    val studioGroupTitle = stringResource(R.string.v145_wardrobe_studio_group)
    var studioMaterials by remember(bookId) {
        mutableStateOf<List<com.mozhi.reader.core.database.entity.StudioMaterialEntity>>(emptyList())
    }
    androidx.compose.runtime.LaunchedEffect(bookId) {
        studioMaterials = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { viewModel.illustrationRuntime().database.studioLibraryDao().allMaterials() }
                .getOrDefault(emptyList())
                .filter { it.bookId == null || it.bookId == bookId }
        }
    }
    return remember(
        stageStatus?.wardrobeCharacters, studioMaterials, studioGroupTitle,
        art?.id, art?.recipeJson, art?.castKeys, art?.sourceText, art?.prompt
    ) {
        val merged = com.mozhi.reader.ai.media.UnifiedOutfitReader.merge(
            stageStatus?.wardrobeCharacters.orEmpty(), studioMaterials, studioGroupTitle
        )
        WardrobeInlineArtBridge.orderWardrobeEntriesForArt(merged, art)
    }
}

/**
 * Coordinates the inline art edit sheet together with the 4 layered quick-tweak sub-pickers
 * and direct one-tap refine action.
 */
@Composable
internal fun ReaderScreenInlineEditHost(
    art: IllustrationEntity,
    bookId: Long,
    palette: ReaderPalette,
    viewModel: ReaderViewModel,
    inlineController: ReaderInlineArtController,
    redrawingIds: Set<Long>,
    scope: CoroutineScope,
    context: Context,
    onDismiss: () -> Unit
) {
    val (orderedWardrobe, matchedCharacterKeys) = rememberMergedWardrobeForArt(bookId, art, viewModel)
    var activePicker by remember(art.id) { mutableStateOf<ReaderArtSubPicker?>(null) }
    var activePanelMode by remember(art.id) { mutableStateOf(ComicPanelMode.SINGLE) }
    val refineHint = stringResource(R.string.reader_art_inline_quick_fidelity_inst)
    val outfitHint = stringResource(R.string.i18n_cleanup_art_quick_outfit_hint)

    activePicker?.let { picker ->
        ReaderArtSubPickerHost(
            picker = picker,
            bookId = bookId,
            art = art,
            panelMode = activePanelMode,
            palette = palette,
            busy = art.id in redrawingIds,
            viewModel = viewModel,
            inlineController = inlineController,
            scope = scope,
            context = context,
            orderedWardrobe = orderedWardrobe,
            matchedCharacterKeys = matchedCharacterKeys,
            onDismissAll = {
                activePicker = null
                onDismiss()
            }
        )
        return
    }

    ReaderArtInlineEditSheet(
        art = art,
        palette = palette,
        busy = art.id in redrawingIds,
        onDismiss = onDismiss,
        onSubmitManual = { positive, negative, panelMode ->
            inlineController.editPromptInPlace(bookId, art, positive, negative, panelMode)
            onDismiss()
        },
        onSubmitAi = { instruction, panelMode ->
            inlineController.aiTweakInPlace(bookId, art, instruction, panelMode)
            onDismiss()
        },
        loadChineseDescription = inlineController::loadOrTranslateChineseDescription,
        onSubmitChinese = { zh, neg, panelMode ->
            inlineController.editChineseInPlace(bookId, art, zh, neg, panelMode)
            onDismiss()
        },
        onSubmitChineseWithBaseline = { initialZh, zh, neg, panelMode ->
            inlineController.editChineseInPlace(bookId, art, zh, neg, panelMode, initialChineseDescription = initialZh)
            onDismiss()
        },
        onQuickRefineDirect = { panelMode ->
            inlineController.aiTweakInPlace(bookId, art, refineHint, panelMode)
        },
        onOpenCompositionPicker = { panelMode ->
            activePanelMode = panelMode
            activePicker = ReaderArtSubPicker.COMPOSITION
        },
        onOpenExpressionPicker = { panelMode ->
            activePanelMode = panelMode
            activePicker = ReaderArtSubPicker.EXPRESSION
        },
        onOpenOutfitPicker = { panelMode ->
            // Always open the outfit picker so the user chooses explicitly (never silent paid redraw).
            activePanelMode = panelMode
            activePicker = ReaderArtSubPicker.OUTFIT
        },
        onOpenStylePicker = { panelMode ->
            activePanelMode = panelMode
            activePicker = ReaderArtSubPicker.STYLE
        }
    )
}
