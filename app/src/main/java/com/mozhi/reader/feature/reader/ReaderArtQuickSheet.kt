package com.mozhi.reader.feature.reader

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.feature.reader.engine.ReaderPageImage
import com.mozhi.reader.ui.components.ImageExportActions
import com.mozhi.reader.ui.components.MoReadBottomSheet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private data class QuickEditOption(
    @StringRes val labelRes: Int,
    @StringRes val hintRes: Int
)

private val quickEditOptions = listOf(
    QuickEditOption(R.string.i18n_cleanup_art_quick_redraw, R.string.i18n_cleanup_art_quick_redraw_hint),
    QuickEditOption(R.string.i18n_cleanup_art_quick_composition, R.string.i18n_cleanup_art_quick_composition_hint),
    QuickEditOption(R.string.i18n_cleanup_art_quick_expression, R.string.i18n_cleanup_art_quick_expression_hint),
    QuickEditOption(R.string.i18n_cleanup_art_quick_outfit, R.string.i18n_cleanup_art_quick_outfit_hint),
    QuickEditOption(R.string.i18n_cleanup_art_quick_style, R.string.i18n_cleanup_art_quick_style_hint),
    QuickEditOption(R.string.i18n_cleanup_redraw_local, R.string.i18n_cleanup_art_quick_inpaint_hint)
)

/** 长按正文插图后的轻量操作菜单；重操作仍交给智绘中心。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderArtQuickSheet(
    image: ReaderPageImage,
    art: IllustrationEntity?,
    palette: ReaderPalette,
    onDismiss: () -> Unit,
    onOpenViewer: () -> Unit,
    onQuickEdit: (String) -> Unit,
    onLocate: () -> Unit,
    onRemove: suspend (Boolean) -> Unit,
    onSetCover: (() -> Unit)? = null
) {
    var showPrompt by remember { mutableStateOf(false) }
    var removeConfirm by remember { mutableStateOf<Boolean?>(null) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    MoReadBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = palette.glassStrong,
        contentColor = palette.onBackground,
        scrimColor = palette.scrim
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 16.dp)
            .testTag("reader-art-quick-sheet")) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.i18n_cleanup_illustration_actions), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    val chapter = art?.chapterIndex?.plus(1) ?: (image.chapterIndex + 1)
                    Text(stringResource(R.string.i18n_cleanup_chapter_number, chapter), style = MaterialTheme.typography.bodySmall,
                        color = palette.onBackground.copy(alpha = .65f))
                }
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("reader-art-quick-close")) {
                    Icon(Icons.Outlined.Close, stringResource(R.string.i18n_cleanup_close))
                }
            }
            art?.sourceText?.takeIf { it.isNotBlank() }?.let { snippet ->
                Text(snippet, style = MaterialTheme.typography.bodySmall,
                    color = palette.onBackground.copy(alpha = .72f), maxLines = 2,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
            }
            Text(stringResource(R.string.i18n_cleanup_quick_edit), style = MaterialTheme.typography.labelMedium,
                color = palette.onBackground.copy(alpha = .65f), modifier = Modifier.padding(top = 8.dp, bottom = 6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                quickEditOptions.forEach { option ->
                    val label = stringResource(option.labelRes)
                    val hint = stringResource(option.hintRes)
                    Surface(onClick = { onDismiss(); onQuickEdit(hint) },
                        shape = RoundedCornerShape(16.dp),
                        color = palette.onBackground.copy(alpha = .07f),
                        contentColor = palette.onBackground,
                        modifier = Modifier.testTag("reader-art-quick-$label")) {
                        Text(label, style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp))
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            QuickActionRow(stringResource(R.string.i18n_cleanup_view_full_image), Icons.Outlined.ZoomIn, onOpenViewer, "reader-art-quick-viewer")
            if (!art?.prompt.isNullOrBlank()) QuickActionRow(stringResource(R.string.i18n_cleanup_view_prompt), Icons.Outlined.Description, { showPrompt = true }, "reader-art-quick-prompt")
            QuickActionRow(stringResource(R.string.i18n_cleanup_locate_in_text), Icons.AutoMirrored.Outlined.ArrowBack, { onDismiss(); onLocate() }, "reader-art-quick-locate")
            onSetCover?.let { cover -> QuickActionRow(stringResource(R.string.i18n_cleanup_set_as_cover), Icons.Outlined.Image, { onDismiss(); cover() }, "reader-art-set-cover") }
            ImageExportActions(path = image.imagePath, equalWidth = true,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { removeConfirm = false }, modifier = Modifier.testTag("reader-art-quick-detach")) {
                    Text(stringResource(R.string.i18n_cleanup_remove_from_text))
                }
                TextButton(onClick = { removeConfirm = true }, modifier = Modifier.testTag("reader-art-quick-delete")) {
                    Text(stringResource(R.string.i18n_cleanup_delete_image), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
    if (showPrompt) {
        val prompt = art?.prompt.orEmpty()
        AlertDialog(
            onDismissRequest = { showPrompt = false },
            title = { Text(stringResource(R.string.i18n_cleanup_prompt_label)) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(prompt, style = MaterialTheme.typography.bodySmall)
            } },
            confirmButton = { TextButton(onClick = { showPrompt = false }) { Text(stringResource(R.string.i18n_cleanup_close)) } }
        )
    }
    removeConfirm?.let { permanent ->
        val close = { if (!saving) { removeConfirm = null; failed = false } }
        val label = stringResource(if (permanent) R.string.i18n_cleanup_delete_image else R.string.i18n_cleanup_remove_from_text)
        AlertDialog(
            onDismissRequest = close,
            title = { Text(label) },
            text = { Text(when {
                failed -> stringResource(R.string.i18n_cleanup_operation_failed_retry)
                permanent -> stringResource(R.string.i18n_cleanup_delete_image_confirm_message)
                else -> stringResource(R.string.i18n_cleanup_remove_from_text_confirm_message)
            }) },
            confirmButton = {
                TextButton(enabled = !saving, onClick = {
                    saving = true
                    scope.launch {
                        try { onRemove(permanent); removeConfirm = null }
                        catch (cancel: CancellationException) { throw cancel }
                        catch (_: Exception) { failed = true }
                        finally { saving = false }
                    }
                }) { Text(label) }
            },
            dismissButton = { TextButton(enabled = !saving, onClick = close) { Text(stringResource(R.string.i18n_cleanup_cancel)) } }
        )
    }
}

@Composable
private fun QuickActionRow(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit, tag: String) {
    Surface(onClick = onClick, color = androidx.compose.ui.graphics.Color.Transparent,
        modifier = Modifier.fillMaxWidth().testTag(tag)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(12.dp))
            Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text("›", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}