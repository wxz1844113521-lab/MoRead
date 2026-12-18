package com.mozhi.reader.ui.components

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R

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
    val controller = rememberImageExportController(path, onResult)
    var menuExpanded by remember { mutableStateOf(false) }
    val enabled = controller.enabled
    val working = controller.working
    val message = controller.message
    // Keep the launcher and pending source outside the popup so closing it never loses a save.
    if (menuTrigger != null) {
        Box(modifier) {
            menuTrigger(enabled, working) { menuExpanded = true }
            MoReadDropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                if (android.os.Build.VERSION.SDK_INT >= 29) MoReadMenuItem(
                    text = stringResource(R.string.i18n_cleanup_save_to_gallery),
                    icon = Icons.Outlined.PhotoLibrary, enabled = enabled,
                    onClick = { menuExpanded = false; controller.saveGallery() }
                )
                MoReadMenuItem(
                    text = stringResource(R.string.i18n_cleanup_export_file),
                    icon = Icons.Outlined.FolderOpen, enabled = enabled,
                    onClick = { menuExpanded = false; controller.saveDocument() }
                )
                MoReadMenuItem(
                    text = stringResource(R.string.i18n_cleanup_share),
                    icon = Icons.Outlined.PhotoLibrary, enabled = enabled,
                    onClick = { menuExpanded = false; controller.shareImage() }
                )
            }
        }
        return
    }
    val colors = if (contentColor == Color.Unspecified) ButtonDefaults.textButtonColors()
        else ButtonDefaults.textButtonColors(contentColor = contentColor)
    Column(modifier) {
        if (equalWidth) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (android.os.Build.VERSION.SDK_INT >= 29) TextButton(
                    enabled = enabled, onClick = controller.saveGallery,
                    colors = colors, modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.PhotoLibrary, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.i18n_cleanup_save_to_gallery), maxLines = 1)
                }
                TextButton(
                    enabled = enabled, onClick = controller.saveDocument,
                    colors = colors, modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.FolderOpen, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.i18n_cleanup_export_file), maxLines = 1)
                }
                TextButton(
                    enabled = enabled, onClick = controller.shareImage,
                    colors = colors, modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.i18n_cleanup_share), maxLines = 1)
                }
            }
        } else {
            FlowRow {
                if (android.os.Build.VERSION.SDK_INT >= 29) TextButton(
                    enabled = enabled, onClick = controller.saveGallery, colors = colors
                ) { Text(stringResource(R.string.i18n_cleanup_save_to_gallery)) }
                TextButton(enabled = enabled, onClick = controller.saveDocument, colors = colors) {
                    Text(stringResource(R.string.i18n_cleanup_export_file))
                }
                TextButton(enabled = enabled, onClick = controller.shareImage, colors = colors) {
                    Text(stringResource(R.string.i18n_cleanup_share))
                }
            }
        }
        val labelColor = if (contentColor == Color.Unspecified) MaterialTheme.colorScheme.onSurfaceVariant else contentColor
        if (working) Text(stringResource(R.string.i18n_cleanup_saving), style = MaterialTheme.typography.labelSmall, color = labelColor)
        message?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = labelColor,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
    }
}