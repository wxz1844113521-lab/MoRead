package com.mozhi.reader.feature.reader

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R

@Composable
internal fun BoxScope.ReaderLinkPreviewOverlay(
    preview: EpubLinkPreview,
    palette: ReaderPalette,
    screenState: ReaderScreenState,
    state: ReaderUiState,
    viewModel: ReaderViewModel,
    context: Context
) {
    Surface(
        modifier = Modifier
            .align(Alignment.Center)
            .padding(24.dp)
            .widthIn(max = 340.dp),
        shape = RoundedCornerShape(18.dp),
        color = palette.glassStrong.compositeOver(palette.background),
        contentColor = palette.onBackground,
        border = BorderStroke(1.dp, palette.glassBorder),
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                preview.label.ifBlank { stringResource(R.string.i18n_cleanup_reader_inbook_link) },
                style = MaterialTheme.typography.titleMedium,
                color = palette.accent
            )
            if (preview.targetTitle.isNotBlank()) {
                Text(
                    preview.targetTitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.muted
                )
            }
            Text(
                preview.content,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 9
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = { screenState.linkPreview = null }) { Text(stringResource(R.string.i18n_cleanup_close)) }
                TextButton(onClick = {
                    val externalUrl = preview.externalUrl
                    val targetChapter = preview.targetChapterIndex
                    screenState.linkPreview = null
                    if (externalUrl != null) {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(externalUrl))
                            )
                        }
                    } else if (targetChapter != null) {
                        screenState.returnPosition = ReaderReturnPosition(
                            state.currentChapterIndex,
                            state.currentCharOffset
                        )
                        viewModel.goToEpubLink(preview)
                    }
                }) { Text(stringResource(R.string.i18n_cleanup_reader_jump)) }
            }
        }
    }
}

@Composable
internal fun BoxScope.ReaderReturnPositionChip(
    origin: ReaderReturnPosition,
    palette: ReaderPalette,
    screenState: ReaderScreenState,
    viewModel: ReaderViewModel
) {
    Surface(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(bottom = if (screenState.chromeVisible && !screenState.detailsVisible) 150.dp else 20.dp)
            .navigationBarsPadding(),
        shape = RoundedCornerShape(14.dp),
        color = palette.glassStrong.compositeOver(palette.background),
        contentColor = palette.onBackground,
        border = BorderStroke(1.dp, palette.glassBorder),
        shadowElevation = 0.dp
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = {
                viewModel.goToPosition(origin.chapterIndex, origin.charOffset)
                screenState.returnPosition = null
            }) { Text(stringResource(R.string.i18n_cleanup_reader_return_to_progress)) }
            Box(
                modifier = Modifier
                    .size(width = 1.dp, height = 22.dp)
                    .background(palette.glassBorder)
            )
            TextButton(onClick = { screenState.returnPosition = null }) { Text(stringResource(R.string.i18n_cleanup_close)) }
        }
    }
}
