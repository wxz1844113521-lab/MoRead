package com.mozhi.reader.feature.illustrationv2.center

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.media.AdoptedIllustrationAlbumItem
import com.mozhi.reader.core.media.IllustrationAlbumExporter
import com.mozhi.reader.core.media.IllustrationAlbumSelection
import com.mozhi.reader.ui.components.rememberImageExportController
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Save / Export / Share action row embedded inside the gallery detail dialog. */
@Composable
internal fun GalleryDetailExportRow(
    imagePath: String,
    modifier: Modifier = Modifier
) {
    val export = rememberImageExportController(File(imagePath).absolutePath)
    Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val saveAction = if (Build.VERSION.SDK_INT >= 29) export.saveGallery else export.saveDocument
        GalleryExportChip(
            label = stringResource(R.string.v1394_viewer_save),
            enabled = export.enabled,
            modifier = Modifier.weight(1f).testTag("gallery-detail-save"),
            onClick = saveAction
        )
        GalleryExportChip(
            label = stringResource(R.string.v1394_viewer_export),
            enabled = export.enabled,
            modifier = Modifier.weight(1f).testTag("gallery-detail-export"),
            onClick = export.saveDocument
        )
        GalleryExportChip(
            label = stringResource(R.string.v1394_viewer_share),
            enabled = export.enabled,
            modifier = Modifier.weight(1f).testTag("gallery-detail-share"),
            onClick = export.shareImage
        )
    }
}

@Composable
private fun GalleryExportChip(
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = modifier
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp)
        )
    }
}

/** Compact header button exporting the current book's gallery illustrations as a ZIP album. */
@Composable
internal fun GalleryAlbumExportButton(
    bookTitle: String,
    items: List<IllustrationEntity>,
    chapterTitles: Map<Int, String>,
    onResult: (message: String, isError: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var exporting by remember { mutableStateOf(false) }
    val safeBookTitle = bookTitle.ifBlank { "MoRead" }.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(40)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null || exporting) return@rememberLauncherForActivityResult
        exporting = true
        scope.launch {
            try {
                val outcome = runCatching {
                    exportGalleryItemsToZip(context, safeBookTitle, items, chapterTitles, uri)
                }
                if (outcome.isSuccess) {
                    onResult(context.getString(R.string.book_export_album_success), false)
                } else {
                    onResult(context.getString(R.string.v145_gallery_export_album_failed), true)
                }
            } finally {
                exporting = false
            }
        }
    }
    TextButton(
        onClick = { if (!exporting) launcher.launch("$safeBookTitle-illustrations.zip") },
        enabled = !exporting,
        contentPadding = PaddingValues(horizontal = 6.dp),
        modifier = modifier.testTag("gallery-export-album")
    ) {
        if (exporting) {
            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
        } else {
            Icon(Icons.Outlined.Archive, contentDescription = null, modifier = Modifier.size(16.dp))
        }
        Text(
            stringResource(if (exporting) R.string.v146_gallery_exporting_album else R.string.v145_gallery_export_album),
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(start = 4.dp)
        )
    }
}

private suspend fun exportGalleryItemsToZip(
    context: Context,
    bookTitle: String,
    items: List<IllustrationEntity>,
    chapterTitles: Map<Int, String>,
    destination: Uri
) = withContext(Dispatchers.IO) {
    val albumItems = items.mapNotNull { entity ->
        val file = File(entity.imagePath)
        if (!file.isFile || file.length() <= 0L) return@mapNotNull null
        val chapter = entity.chapterIndex ?: 0
        val mime = entity.mediaType?.takeIf { it.startsWith("image/") } ?: inferMimeFromPath(entity.imagePath)
        AdoptedIllustrationAlbumItem(
            id = entity.id.toString(),
            displayName = entity.displayName.ifBlank { "Illustration-${entity.id}" },
            chapterIndex = chapter,
            chapterTitle = chapterTitles[chapter].orEmpty(),
            charOffset = entity.charOffset ?: 0,
            imageFile = file,
            mediaType = mime,
            adoptedAt = entity.createdAt
        )
    }
    val selection = IllustrationAlbumSelection.fromAdopted(albumItems)
    val tempZip = File.createTempFile("moread-album-", ".zip", context.cacheDir)
    try {
        IllustrationAlbumExporter.export(selection, bookTitle, tempZip)
        context.contentResolver.openOutputStream(destination)?.use { out ->
            tempZip.inputStream().use { input -> input.copyTo(out) }
        } ?: error(context.getString(R.string.v145_gallery_export_album_failed))
    } finally {
        tempZip.delete()
    }
}

private fun inferMimeFromPath(path: String): String = when (File(path).extension.lowercase()) {
    "jpg", "jpeg" -> "image/jpeg"
    "webp" -> "image/webp"
    else -> "image/png"
}

@Composable
internal fun DetailActionButton(
    label: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    val bg = when {
        danger -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
        selected -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val fg = when {
        danger -> MaterialTheme.colorScheme.error
        selected -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    Surface(onClick = onClick, shape = RoundedCornerShape(12.dp), color = bg,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = modifier) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = fg,
            textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 11.dp))
    }
}

@Composable
internal fun GalleryDetailDialog(
    item: IllustrationEntity, busy: Boolean, viewModel: IllustrationCenterViewModel,
    chapterTitles: Map<Int, String> = emptyMap(), onToggleFavorite: () -> Unit = { viewModel.toggleGalleryFavorite(item) },
    onSetAnchor: () -> Unit = {}, onOpenFullscreen: (() -> Unit)? = null,
    onDeleted: () -> Unit = {}, onDismiss: () -> Unit
) {
    var confirmRepaint by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    if (confirmRepaint) {
        AlertDialog(onDismissRequest = { if (!busy) confirmRepaint = false },
            title = { Text(stringResource(R.string.i18n_cleanup_redraw_local)) },
            text = { Text(stringResource(R.string.i18n_cleanup_gallery_redraw_confirm_message)) },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    confirmRepaint = false; viewModel.repaintGalleryItem(item); onDismiss()
                }) { Text(stringResource(R.string.i18n_cleanup_start_redraw)) }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { confirmRepaint = false }) { Text(stringResource(R.string.i18n_cleanup_cancel)) } })
    }
    if (confirmDelete) {
        AlertDialog(onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.i18n_cleanup_delete_illustration)) },
            text = { Text(stringResource(R.string.i18n_cleanup_gallery_delete_one_message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false; onDeleted(); viewModel.deleteGalleryItem(item); onDismiss()
                }) { Text(stringResource(R.string.i18n_cleanup_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.i18n_cleanup_cancel)) } })
    }
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() },
        title = {
            Column {
                Text(item.displayName.ifBlank { stringResource(R.string.i18n_cleanup_gallery_item_chapter_illustration, (item.chapterIndex ?: 0) + 1) },
                    style = MaterialTheme.typography.titleMedium)
                if (item.displayName.isNotBlank()) {
                    item.chapterIndex?.let {
                        Text(chapterTitleLabel(chapterTitles[it])
                            ?: stringResource(R.string.i18n_cleanup_chapter_number, it + 1), style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val file = File(item.imagePath)
                if (file.isFile) {
                    AsyncImage(model = file, contentDescription = item.displayName.ifBlank { stringResource(R.string.i18n_cleanup_label_illustration) },
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(12.dp))
                            .then(if (onOpenFullscreen != null) Modifier.clickable(onClick = onOpenFullscreen) else Modifier)
                            .testTag("gallery-detail-preview-image"))
                }
                if (onOpenFullscreen != null) {
                    DetailActionButton(label = stringResource(R.string.v146_gallery_open_fullscreen),
                        modifier = Modifier.fillMaxWidth().testTag("gallery-detail-fullscreen")) { onOpenFullscreen() }
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DetailActionButton(
                            label = stringResource(if (item.favorite) R.string.i18n_cleanup_gallery_favorited_badge else R.string.i18n_cleanup_gallery_favorite_badge),
                            selected = item.favorite, modifier = Modifier.weight(1f).testTag("gallery-detail-favorite")
                        ) { onToggleFavorite() }
                        DetailActionButton(
                            label = stringResource(R.string.i18n_cleanup_set_as_cover),
                            modifier = Modifier.weight(1f).testTag("gallery-detail-cover")
                        ) { viewModel.setGalleryCover(item); onDismiss() }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DetailActionButton(label = stringResource(if (busy) R.string.i18n_cleanup_redrawing else R.string.i18n_cleanup_redraw_local),
                            modifier = Modifier.weight(1f).testTag("gallery-detail-repaint")) { if (!busy) confirmRepaint = true }
                        DetailActionButton(label = stringResource(R.string.i18n_cleanup_delete), danger = true,
                            modifier = Modifier.weight(1f).testTag("gallery-detail-delete")) { confirmDelete = true }
                    }
                    DetailActionButton(label = stringResource(R.string.v141_anchor_gallery_action),
                        modifier = Modifier.fillMaxWidth().testTag("gallery-detail-set-anchor")) { onSetAnchor() }
                    GalleryDetailExportRow(item.imagePath)
                }
                val cast = extractGalleryCastLabels(item)
                if (cast.isNotEmpty()) {
                    Text(stringResource(R.string.i18n_cleanup_gallery_cast_line, cast.joinToString("、")), style = MaterialTheme.typography.bodySmall)
                }
                if (item.sourceText.isNotBlank()) {
                    Text(stringResource(R.string.iv2_center_gallery_source), style = MaterialTheme.typography.titleSmall)
                    Text(item.sourceText, style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
                if (item.prompt.isNotBlank()) {
                    Text(stringResource(R.string.iv2_center_gallery_prompt), style = MaterialTheme.typography.titleSmall)
                    Text(item.prompt, style = MaterialTheme.typography.bodySmall, maxLines = 3,
                        overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.iv2_center_close)) } })
}
