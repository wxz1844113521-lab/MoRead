package com.mozhi.reader.feature.reader

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.feature.reader.engine.ReaderPageImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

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
                        val chapterImages = visibleIllustrations
                            .filter { it.chapterIndex == image.chapterIndex && it.imagePath.isNotBlank() }
                            .sortedBy { it.charOffset ?: 0 }
                            .map { item ->
                                val versionId = item.id.toString()
                                ReaderIllustrationViewerImage(
                                    versionId,
                                    listOf(ReaderIllustrationViewerVersion(versionId, item.imagePath))
                                )
                            }
                        if (chapterImages.isNotEmpty()) {
                            onViewerChange(
                                ReaderIllustrationViewerState(
                                    chapterImages, art.id.toString(), art.id.toString()
                                )
                            )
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
    onOpenIllustration: (ReaderIllustrationRequest) -> Unit
) {
    val art = visibleIllustrations.firstOrNull {
        it.id == image.illustrationId && (image.illustrationId != null)
    } ?: visibleIllustrations.firstOrNull {
        it.imagePath == image.imagePath && it.chapterIndex == image.chapterIndex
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
            onDismiss()
            val chapter = art?.chapterIndex ?: image.chapterIndex
            onOpenIllustration(ReaderIllustrationRequest(bookId, chapter, emptyList(), editHint = hint))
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
        }
    )
}
