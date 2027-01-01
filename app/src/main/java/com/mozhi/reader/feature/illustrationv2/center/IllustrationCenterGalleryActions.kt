package com.mozhi.reader.feature.illustrationv2.center

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
    val safeBookTitle = bookTitle.ifBlank { "MoRead" }.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(40)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val outcome = runCatching {
                exportGalleryItemsToZip(context, safeBookTitle, items, chapterTitles, uri)
            }
            if (outcome.isSuccess) {
                onResult(context.getString(R.string.book_export_album_success), false)
            } else {
                onResult(
                    outcome.exceptionOrNull()?.message?.takeIf(String::isNotBlank)
                        ?: context.getString(R.string.v145_gallery_export_album_failed),
                    true
                )
            }
        }
    }
    TextButton(
        onClick = { launcher.launch("$safeBookTitle-illustrations.zip") },
        contentPadding = PaddingValues(horizontal = 6.dp),
        modifier = modifier.testTag("gallery-export-album")
    ) {
        Icon(Icons.Outlined.Archive, contentDescription = null, modifier = Modifier.size(16.dp))
        Text(
            stringResource(R.string.v145_gallery_export_album),
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(start = 2.dp)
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
