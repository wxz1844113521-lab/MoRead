package com.mozhi.reader.ui.components

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import com.mozhi.reader.R
import com.mozhi.reader.core.media.LocalImageExporter
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** State holder shared by the full export actions row and compact toolbars. */
@Stable
internal class ImageExportController(
    val enabled: Boolean,
    val working: Boolean,
    val message: String?,
    val saveGallery: () -> Unit,
    val saveDocument: () -> Unit,
    val shareImage: () -> Unit
)

@Composable
internal fun rememberImageExportController(
    path: String?,
    onResult: ((String) -> Unit)? = null
): ImageExportController {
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
    val enabled = path != null && !working && documentSource == null
    LaunchedEffect(path) { message = null }
    LaunchedEffect(message) {
        if (onResult != null) message?.let { onResult(it); message = null }
    }
    val saveGallery: () -> Unit = {
        val selected = path
        if (selected != null && !working && documentSource == null) {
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
    return ImageExportController(
        enabled = enabled,
        working = working,
        message = message,
        saveGallery = saveGallery,
        saveDocument = saveDocument,
        shareImage = shareImage
    )
}