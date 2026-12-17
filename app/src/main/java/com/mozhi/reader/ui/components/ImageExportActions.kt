package com.mozhi.reader.ui.components

import android.os.Build
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.graphics.Color
import androidx.core.content.FileProvider
import java.io.File
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.mozhi.reader.R
import com.mozhi.reader.core.media.LocalImageExporter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class ImageDocumentRequest(val name: String, val mimeType: String)
internal class ImageDocumentContract : ActivityResultContract<ImageDocumentRequest, Uri?>() {
    override fun createIntent(context: Context, input: ImageDocumentRequest): Intent =
        Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(input.mimeType).putExtra(Intent.EXTRA_TITLE, input.name)
    override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
        intent?.data?.takeIf { resultCode == Activity.RESULT_OK }
}

@Composable
fun ImageExportActions(
    path: String?,
    modifier: Modifier = Modifier,
    onResult: ((String) -> Unit)? = null,
    contentColor: Color = Color.Unspecified,
    menuTrigger: (@Composable (enabled: Boolean, working: Boolean, onClick: () -> Unit) -> Unit)? = null,
    equalWidth: Boolean = false
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    // Capture the source before opening the system picker; a reroll must not change it.
    var documentSource by rememberSaveable { mutableStateOf<String?>(null) }
    val document = rememberLauncherForActivityResult(ImageDocumentContract()) { uri ->
        val source = documentSource
        documentSource = null
        if (uri != null && source != null) scope.launch {
            working = true
            try {
                LocalImageExporter.saveToDocument(context, source, uri)
                message = context.getString(R.string.i18n_cleanup_export_image_done)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { message = error.message ?: context.getString(R.string.i18n_cleanup_export_failed_retry) }
            finally { working = false }
        }
    }
    var menuExpanded by remember { mutableStateOf(false) }
    val enabled = path != null && !working && documentSource == null
    LaunchedEffect(path) { message = null }
    LaunchedEffect(message) {
        if (onResult != null) message?.let { onResult(it); message = null }
    }
    val saveGallery: () -> Unit = {
        val selected = path
        if (selected != null && !working && documentSource == null) {
            menuExpanded = false
            working = true
            scope.launch {
                try {
                    LocalImageExporter.saveToGallery(context, selected)
                    message = context.getString(R.string.i18n_cleanup_save_to_gallery_done)
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (error: Exception) { message = error.message ?: context.getString(R.string.i18n_cleanup_save_failed_retry) }
                finally { working = false }
            }
        }
    }
    val saveDocument: () -> Unit = {
        val selected = path
        if (selected != null && !working && documentSource == null) {
            menuExpanded = false
            working = true
            scope.launch {
                try {
                    val source = withContext(Dispatchers.IO) { LocalImageExporter.source(context, selected) }
                    documentSource = selected
                    document.launch(ImageDocumentRequest(source.suggestedName, source.mimeType))
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (error: Exception) { documentSource = null; message = error.message ?: context.getString(R.string.i18n_cleanup_cannot_export_image) }
                finally { working = false }
            }
        }
    }
    val shareImage: () -> Unit = {
        val selected = path
        if (selected != null && !working && documentSource == null) {
            menuExpanded = false
            working = true
            scope.launch {
                try {
                    val uri = withContext(Dispatchers.IO) {
                        val sourceFile = File(selected)
                        require(sourceFile.isFile) { context.getString(R.string.i18n_cleanup_image_file_missing) }
                        val dir = File(context.cacheDir, "export").apply { mkdirs() }
                        val suffix = sourceFile.extension.takeIf { it.isNotBlank() } ?: "png"
                        val shared = File(dir, "moread-share-${System.currentTimeMillis()}.$suffix")
                        sourceFile.copyTo(shared, overwrite = true)
                        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", shared)
                    }
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "image/*"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(send, context.getString(R.string.i18n_cleanup_share_illustration)))
                    message = context.getString(R.string.i18n_cleanup_share_ready)
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (error: Exception) { message = error.message ?: context.getString(R.string.i18n_cleanup_share_failed_retry) }
                finally { working = false }
            }
        }
    }
    // Keep the launcher and pending source outside the popup so closing it never loses a save.
    if (menuTrigger != null) {
        Box(modifier) {
            menuTrigger(enabled, working) { menuExpanded = true }
            MoReadDropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                if (Build.VERSION.SDK_INT >= 29) MoReadMenuItem(text = stringResource(R.string.i18n_cleanup_save_to_gallery),
                    icon = Icons.Outlined.PhotoLibrary, enabled = enabled, onClick = saveGallery)
                MoReadMenuItem(text = stringResource(R.string.i18n_cleanup_export_file), icon = Icons.Outlined.FolderOpen,
                    enabled = enabled, onClick = saveDocument)
                MoReadMenuItem(text = stringResource(R.string.i18n_cleanup_share), icon = Icons.Outlined.PhotoLibrary,
                    enabled = enabled, onClick = shareImage)
            }
        }
        return
    }
    val colors = if (contentColor == Color.Unspecified) ButtonDefaults.textButtonColors()
        else ButtonDefaults.textButtonColors(contentColor = contentColor)
    Column(modifier) {
        if (equalWidth) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                if (Build.VERSION.SDK_INT >= 29) TextButton(enabled = enabled, onClick = saveGallery,
                    colors = colors, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Outlined.PhotoLibrary, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.i18n_cleanup_save_to_gallery), maxLines = 1)
                }
                TextButton(enabled = enabled, onClick = saveDocument, colors = colors, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Outlined.FolderOpen, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.i18n_cleanup_export_file), maxLines = 1)
                }
                TextButton(enabled = enabled, onClick = shareImage, colors = colors, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Outlined.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.i18n_cleanup_share), maxLines = 1)
                }
            }
        } else {
            FlowRow {
                if (Build.VERSION.SDK_INT >= 29) TextButton(enabled = enabled, onClick = saveGallery, colors = colors) {
                    Text(stringResource(R.string.i18n_cleanup_save_to_gallery))
                }
                TextButton(enabled = enabled, onClick = saveDocument, colors = colors) { Text(stringResource(R.string.i18n_cleanup_export_file)) }
                TextButton(enabled = enabled, onClick = shareImage, colors = colors) { Text(stringResource(R.string.i18n_cleanup_share)) }
            }
        }
        val labelColor = if (contentColor == Color.Unspecified) MaterialTheme.colorScheme.onSurfaceVariant else contentColor
        if (working) Text(stringResource(R.string.i18n_cleanup_saving), style = MaterialTheme.typography.labelSmall, color = labelColor)
        message?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = labelColor,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
    }
}
