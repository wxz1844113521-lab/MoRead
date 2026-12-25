package com.mozhi.reader.feature.reader

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.ComicPanelMode
import com.mozhi.reader.ai.media.WardrobeInlineArtBridge
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.feature.reader.engine.ReaderPageImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class ReaderArtQuickSheetRequest(
    val image: ReaderPageImage,
    val fromViewer: Boolean = false,
    val artOverride: IllustrationEntity? = null
)

internal suspend fun buildChapterViewerImages(
    visibleIllustrations: List<IllustrationEntity>,
    chapterIndex: Int,
    loadVersions: suspend (IllustrationEntity) -> List<IllustrationEntity>
): List<ReaderIllustrationViewerImage> {
    val chapterItems = visibleIllustrations
        .filter { it.chapterIndex == chapterIndex && it.imagePath.isNotBlank() }
        .sortedWith(compareBy({ it.chapterIndex ?: Int.MAX_VALUE }, { it.charOffset ?: 0 }))
    return chapterItems.map { item ->
        val versions = runCatching { loadVersions(item) }.getOrDefault(emptyList())
            .filter { it.imagePath.isNotBlank() }
            .ifEmpty { listOf(item) }
            .map { version -> ReaderIllustrationViewerVersion(version.id.toString(), version.imagePath) }
        ReaderIllustrationViewerImage(item.id.toString(), versions)
    }
}

@Composable
internal fun ReaderScreenIllustrationViewerHost(
    viewer: ReaderIllustrationViewerState,
    visibleIllustrations: List<IllustrationEntity>,
    bookId: Long,
    currentChapterIndex: Int,
    inPlaceRedrawingIds: Set<Long>,
    inPlaceCompletedTick: Long,
    viewModel: ReaderViewModel,
    scope: CoroutineScope,
    onViewerChange: (ReaderIllustrationViewerState?) -> Unit,
    onLongPressArt: (ReaderArtQuickSheetRequest) -> Unit,
    activeSlot: Pair<String, String>?,
    onCurrentSlotChanged: (imageId: String, versionId: String) -> Unit
) {
    val redrawingKeys = remember(inPlaceRedrawingIds) {
        inPlaceRedrawingIds.mapTo(mutableSetOf()) { it.toString() }
    }
    val latestViewer by rememberUpdatedState(viewer)
    val latestActiveSlot by rememberUpdatedState(activeSlot)
    LaunchedEffect(visibleIllustrations, inPlaceCompletedTick, currentChapterIndex) {
        val nextImages = buildChapterViewerImages(
            visibleIllustrations = visibleIllustrations,
            chapterIndex = currentChapterIndex,
            loadVersions = viewModel::readerArtVersions
        )
        if (nextImages.isEmpty()) {
            onViewerChange(null)
            return@LaunchedEffect
        }
        val current = latestViewer
        if (nextImages == current.images) return@LaunchedEffect
        val targetImageId = latestActiveSlot?.first ?: current.initialImageId
        val targetVersionId = latestActiveSlot?.second ?: current.initialVersionId
        val selection = resolveRefreshedViewerSelection(
            newImages = nextImages,
            activeImageId = targetImageId,
            activeVersionId = targetVersionId,
            previousImages = current.images
        ) ?: return@LaunchedEffect
        onViewerChange(
            ReaderIllustrationViewerState(
                images = nextImages,
                initialImageId = selection.first,
                initialVersionId = selection.second
            )
        )
    }
    val adoptedVersionIds = remember(visibleIllustrations) {
        visibleIllustrations.associate { it.id.toString() to it.id.toString() }
    }
    ReaderIllustrationViewer(
        state = viewer,
        onDismiss = { onViewerChange(null) },
        onSwitchVersion = { imageId, versionId ->
            val groupId = imageId.toLongOrNull()
            val targetId = versionId.toLongOrNull()
            if (groupId != null && targetId != null) {
                scope.launch {
                    viewModel.switchReaderArtVersionByIds(bookId, groupId, targetId)
                }
            }
        },
        onLongPressImage = { imageId, versionId, path ->
            scope.launch {
                val (pageImage, resolvedArt) = resolveViewerTargetArt(
                    visibleIllustrations = visibleIllustrations,
                    imageId = imageId,
                    versionId = versionId,
                    path = path,
                    fallbackChapterIndex = currentChapterIndex,
                    loadVersions = viewModel::readerArtVersions
                )
                onLongPressArt(
                    ReaderArtQuickSheetRequest(
                        image = pageImage,
                        fromViewer = true,
                        artOverride = resolvedArt
                    )
                )
            }
        },
        redrawingIds = redrawingKeys,
        onCurrentSlotChanged = onCurrentSlotChanged,
        newVersionReadyTick = inPlaceCompletedTick,
        adoptedVersionIds = adoptedVersionIds,
        onDeleteVersion = { imageId, versionId, path ->
            scope.launch {
                val (_, resolvedArt) = resolveViewerTargetArt(
                    visibleIllustrations = visibleIllustrations,
                    imageId = imageId,
                    versionId = versionId,
                    path = path,
                    fallbackChapterIndex = currentChapterIndex,
                    loadVersions = viewModel::readerArtVersions
                )
                val target = resolvedArt ?: return@launch
                val groupId = imageId.toLongOrNull()
                if (groupId != null && visibleIllustrations.any { it.id == target.id }) {
                    val replacement = runCatching { viewModel.readerArtVersions(target) }
                        .getOrDefault(emptyList())
                        .firstOrNull { it.id != target.id }
                    if (replacement != null) {
                        viewModel.switchReaderArtVersionByIds(bookId, groupId, replacement.id)
                    }
                }
                viewModel.removeReaderArt(target, delete = true)
            }
        }
    )
}

@Composable
internal fun ReaderScreenEpubImageHost(
    image: ReaderPageImage,
    visibleIllustrations: List<IllustrationEntity>,
    bookId: Long,
    currentChapterIndex: Int,
    viewModel: ReaderViewModel,
    scope: CoroutineScope,
    context: Context,
    snackbarHostState: SnackbarHostState,
    onOpenIllustration: (ReaderIllustrationRequest) -> Unit,
    onViewerChange: (ReaderIllustrationViewerState) -> Unit,
    onDismiss: () -> Unit
) {
    ReaderEpubImageDialog(
        image = image,
        artTools = {
            visibleIllustrations.firstOrNull {
                it.id == image.illustrationId && it.chapterIndex == image.chapterIndex &&
                    it.charOffset == image.sourceOffset && it.imagePath == image.imagePath
            }?.let { art ->
                Column {
                    TextButton(onClick = {
                        scope.launch {
                            val chapterImages = buildChapterViewerImages(
                                visibleIllustrations = visibleIllustrations,
                                chapterIndex = image.chapterIndex,
                                loadVersions = viewModel::readerArtVersions
                            )
                            if (chapterImages.isNotEmpty()) {
                                onViewerChange(
                                    ReaderIllustrationViewerState(
                                        chapterImages, art.id.toString(), art.id.toString()
                                    )
                                )
                            }
                        }
                    }, modifier = Modifier.testTag("reader-art-open-viewer")) {
                        Text(stringResource(R.string.i18n_cleanup_reader_fullscreen_chapter_art))
                    }
                    ReaderArtTools(onEdit = {
                        onDismiss()
                        onOpenIllustration(
                            ReaderIllustrationRequest(
                                bookId, art.chapterIndex ?: currentChapterIndex, emptyList()
                            )
                        )
                    }, onRemove = { delete ->
                        viewModel.removeReaderArt(art, delete)
                        onDismiss()
                    }, onSetCover = {
                        viewModel.setReaderArtAsCover(art.imagePath)
                        onDismiss()
                    })
                }
            }
        },
        onDismiss = onDismiss,
        onLocate = {
            scope.launch {
                // The layout anchor is in display coordinates (conversion may change length).
                val sourceOffset = viewModel.sourceOffsetForDisplayed(image.chapterIndex, image.charOffset)
                if (sourceOffset != null) {
                    onDismiss()
                    viewModel.goToPosition(image.chapterIndex, sourceOffset)
                } else snackbarHostState.showSnackbar(
                    context.getString(R.string.i18n_cleanup_reader_source_position_unavailable)
                )
            }
        }
    )
}

@Composable
internal fun ReaderScreenArtQuickSheetHost(
    image: ReaderPageImage,
    visibleIllustrations: List<IllustrationEntity>,
    bookId: Long,
    palette: ReaderPalette,
    viewModel: ReaderViewModel,
    scope: CoroutineScope,
    context: Context,
    snackbarHostState: SnackbarHostState,
    onDismiss: () -> Unit,
    onOpenIllustration: (ReaderIllustrationRequest) -> Unit,
    inlineController: ReaderInlineArtController,
    redrawingIds: Set<Long> = emptySet(),
    onOpenInlineEdit: (IllustrationEntity) -> Unit = {},
    fromViewer: Boolean = false,
    artOverride: IllustrationEntity? = null,
    onCloseViewer: (() -> Unit)? = null,
    onViewerVersionSwitched: ((Long) -> Unit)? = null,
    chapterTitles: Map<Int, String> = emptyMap()
) {
    val art = artOverride?.let { override ->
        visibleIllustrations.firstOrNull { it.id == override.id } ?: override
    } ?: visibleIllustrations.firstOrNull {
        it.id == image.illustrationId && (image.illustrationId != null)
    } ?: visibleIllustrations.firstOrNull {
        it.imagePath == image.imagePath && it.chapterIndex == image.chapterIndex
    }
    var versions by remember(bookId, art?.id) { mutableStateOf(listOfNotNull(art)) }
    var stylePrefixes by remember(bookId, art?.id) { mutableStateOf<List<String>>(emptyList()) }
    var activePicker by remember(bookId, art?.id) { mutableStateOf<ReaderArtSubPicker?>(null) }
    val stageStatus by viewModel.novelStageStatus.collectAsStateWithLifecycle()
    val (orderedWardrobe, matchedCharacterKeys) = remember(
        stageStatus?.wardrobeCharacters, art?.id, art?.recipeJson, art?.castKeys, art?.sourceText, art?.prompt
    ) {
        WardrobeInlineArtBridge.orderWardrobeEntriesForArt(stageStatus?.wardrobeCharacters.orEmpty(), art)
    }
    LaunchedEffect(art?.id) {
        art?.let { current -> versions = viewModel.readerArtVersions(current).ifEmpty { listOf(current) } }
    }
    LaunchedEffect(bookId, art?.id) {
        val runtime = viewModel.illustrationRuntime()
        stylePrefixes = withContext(Dispatchers.IO) {
            buildList {
                runCatching {
                    runtime.stylePresets.activeStyleForBook(bookId)?.let { preset ->
                        add(com.mozhi.reader.core.illustration.vision.composeStylePrompt(preset))
                    }
                }
                runCatching {
                    add(runtime.directorPresets.resolveCurrent(imageModelSupportsTags = true).qualityPrefix)
                    add(runtime.directorPresets.resolveCurrent(imageModelSupportsTags = false).qualityPrefix)
                }
                runCatching {
                    add(runtime.apiSettings.current().positivePrompt)
                }
            }.filter(String::isNotBlank)
        }
    }
    val currentPicker = activePicker
    if (currentPicker != null && art != null) {
        ReaderArtSubPickerHost(
            picker = currentPicker,
            bookId = bookId,
            art = art,
            panelMode = ComicPanelMode.SINGLE,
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
    ReaderArtQuickSheet(
        image = image,
        art = art,
        palette = palette,
        onDismiss = onDismiss,
        onQuickEdit = { hint ->
            if (art != null) {
                inlineController.aiTweakInPlace(bookId, art, hint)
                onDismiss()
            } else {
                if (fromViewer) onCloseViewer?.invoke()
                onDismiss()
                onOpenIllustration(ReaderIllustrationRequest(bookId, image.chapterIndex, emptyList(), editHint = hint))
            }
        },
        onLocate = {
            if (fromViewer) onCloseViewer?.invoke()
            scope.launch {
                val sourceOffset = viewModel.sourceOffsetForDisplayed(image.chapterIndex, image.charOffset)
                if (sourceOffset != null) viewModel.goToPosition(image.chapterIndex, sourceOffset)
                else snackbarHostState.showSnackbar(
                    context.getString(R.string.i18n_cleanup_reader_source_position_unavailable)
                )
            }
        },
        onRemove = { delete ->
            if (art != null) viewModel.removeReaderArt(art, delete)
            if (fromViewer) onCloseViewer?.invoke()
            onDismiss()
        },
        onSetCover = art?.let { current ->
            { viewModel.setReaderArtAsCover(current.imagePath); onDismiss() }
        },
        versions = versions,
        redrawing = art != null && art.id in redrawingIds,
        onSwitchVersion = { target ->
            art?.let { current ->
                scope.launch {
                    viewModel.switchReaderArtVersion(current, target)
                    if (fromViewer) onViewerVersionSwitched?.invoke(target.id)
                    onDismiss()
                }
            }
        },
        onRedrawInPlace = art?.let { current -> { inlineController.redrawInPlace(bookId, current) } },
        onEditInPlace = art?.let { current -> { onOpenInlineEdit(current) } },
        onOpenStudioPolish = {
            if (fromViewer) onCloseViewer?.invoke()
            val chapter = art?.chapterIndex ?: image.chapterIndex
            onOpenIllustration(ReaderIllustrationRequest(bookId, chapter, emptyList()))
        },
        onTranslatePrompt = { text -> viewModel.translatePromptText(context, text) },
        extraStylePrefixes = stylePrefixes,
        chapterTitle = chapterTitles[art?.chapterIndex ?: image.chapterIndex]?.trim().orEmpty(),
        onOpenCompositionPicker = art?.let { { activePicker = ReaderArtSubPicker.COMPOSITION } },
        onOpenExpressionPicker = art?.let { { activePicker = ReaderArtSubPicker.EXPRESSION } },
        onOpenOutfitPicker = if (art != null && orderedWardrobe.isNotEmpty()) ({ activePicker = ReaderArtSubPicker.OUTFIT }) else null,
        onOpenStylePicker = art?.let { { activePicker = ReaderArtSubPicker.STYLE } }
    )
}
