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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.feature.reader.engine.ReaderPageImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
                            val chapterImages = visibleIllustrations
                                .filter { it.chapterIndex == image.chapterIndex && it.imagePath.isNotBlank() }
                                .sortedBy { it.charOffset ?: 0 }
                                .map { item ->
                                    val versions = viewModel.readerArtVersions(item)
                                        .ifEmpty { listOf(item) }
                                        .map { version -> ReaderIllustrationViewerVersion(version.id.toString(), version.imagePath) }
                                    ReaderIllustrationViewerImage(item.id.toString(), versions)
                                }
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
    onOpenViewer: (Long) -> Unit,
    onOpenIllustration: (ReaderIllustrationRequest) -> Unit,
    inlineController: ReaderInlineArtController,
    redrawingIds: Set<Long> = emptySet(),
    onOpenInlineEdit: (IllustrationEntity) -> Unit = {}
) {
    val art = visibleIllustrations.firstOrNull {
        it.id == image.illustrationId && (image.illustrationId != null)
    } ?: visibleIllustrations.firstOrNull {
        it.imagePath == image.imagePath && it.chapterIndex == image.chapterIndex
    }
    var versions by remember(art?.id) { mutableStateOf(listOfNotNull(art)) }
    var stylePrefixes by remember(bookId, art?.id) { mutableStateOf<List<String>>(emptyList()) }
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
    ReaderArtQuickSheet(
        image = image,
        art = art,
        palette = palette,
        onDismiss = onDismiss,
        onOpenViewer = {
            onDismiss()
            art?.let { onOpenViewer(it.id) }
        },
        onQuickEdit = { hint ->
            if (art != null) {
                inlineController.aiTweakInPlace(bookId, art, hint)
                onDismiss()
            } else {
                onDismiss()
                onOpenIllustration(ReaderIllustrationRequest(bookId, image.chapterIndex, emptyList(), editHint = hint))
            }
        },
        onLocate = {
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
                    onDismiss()
                }
            }
        },
        onRedrawInPlace = art?.let { current -> { inlineController.redrawInPlace(bookId, current) } },
        onEditInPlace = art?.let { current -> { onOpenInlineEdit(current) } },
        onOpenStudioPolish = {
            val chapter = art?.chapterIndex ?: image.chapterIndex
            onOpenIllustration(ReaderIllustrationRequest(bookId, chapter, emptyList()))
        },
        onTranslatePrompt = { text -> viewModel.translatePromptText(context, text) },
        extraStylePrefixes = stylePrefixes
    )
}
