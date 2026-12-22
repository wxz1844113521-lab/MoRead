package com.mozhi.reader.feature.reader

import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Share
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.feature.illustrationv2.FoldSection
import com.mozhi.reader.feature.reader.engine.ReaderPageImage
import com.mozhi.reader.ui.components.MoReadBottomSheet
import com.mozhi.reader.ui.components.MoReadDropdownMenu
import com.mozhi.reader.ui.components.MoReadMenuItem
import com.mozhi.reader.ui.components.rememberImageExportController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private data class QuickEditOption(
    @StringRes val labelRes: Int,
    @StringRes val hintRes: Int
)

private val quickEditOptions = listOf(
    QuickEditOption(R.string.v139_art_quick_high_fidelity, R.string.v139_art_quick_high_fidelity_hint),
    QuickEditOption(R.string.i18n_cleanup_art_quick_composition, R.string.i18n_cleanup_art_quick_composition_hint),
    QuickEditOption(R.string.i18n_cleanup_art_quick_expression, R.string.i18n_cleanup_art_quick_expression_hint),
    QuickEditOption(R.string.i18n_cleanup_art_quick_outfit, R.string.i18n_cleanup_art_quick_outfit_hint),
    QuickEditOption(R.string.i18n_cleanup_art_quick_style, R.string.i18n_cleanup_art_quick_style_hint)
)

/** 长按正文插图后的轻量操作菜单；重操作仍交给智绘中心。 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
    onSetCover: (() -> Unit)? = null,
    versions: List<IllustrationEntity> = emptyList(),
    redrawing: Boolean = false,
    onSwitchVersion: (IllustrationEntity) -> Unit = {},
    onRedrawInPlace: (() -> Unit)? = null,
    onEditInPlace: (() -> Unit)? = null,
    onOpenStudioPolish: (() -> Unit)? = null
) {
    var showPrompt by remember { mutableStateOf(false) }
    var removeConfirm by remember { mutableStateOf<Boolean?>(null) }
    var saveMenu by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val export = rememberImageExportController(image.imagePath)
    val chapter = art?.chapterIndex?.plus(1) ?: (image.chapterIndex + 1)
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
            // Header: title with chapter, close button and a two-line source excerpt.
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.reader_art_quick_title, chapter),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("reader-art-quick-close")) {
                    Icon(Icons.Outlined.Close, stringResource(R.string.i18n_cleanup_close))
                }
            }
            art?.sourceText?.takeIf { it.isNotBlank() }?.let { snippet ->
                Text(snippet, style = MaterialTheme.typography.bodySmall,
                    color = palette.onBackground.copy(alpha = .72f), maxLines = 2,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp))
            }
            if (redrawing) {
                Text(
                    stringResource(R.string.reader_art_inline_redrawing),
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.accent,
                    modifier = Modifier.padding(top = 4.dp).testTag("reader-art-quick-redrawing")
                )
            }
            if (art != null && versions.size >= 2) {
                val versionIndex = versions.indexOfFirst { it.id == art.id }.coerceAtLeast(0)
                Row(
                    Modifier.fillMaxWidth().padding(top = 6.dp).testTag("reader-art-version-bar"),
                    horizontalArrangement = Arrangement.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = palette.onBackground.copy(alpha = .07f),
                        contentColor = palette.onBackground
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            VersionStepButton(
                                symbol = "‹",
                                enabled = versionIndex > 0 && !redrawing,
                                color = palette.onBackground,
                                tag = "reader-art-version-prev",
                                onClick = { onSwitchVersion(versions[versionIndex - 1]) }
                            )
                            Text(
                                stringResource(R.string.reader_art_version_bar, versionIndex + 1, versions.size),
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 6.dp).testTag("reader-art-version-label")
                            )
                            VersionStepButton(
                                symbol = "›",
                                enabled = versionIndex < versions.lastIndex && !redrawing,
                                color = palette.onBackground,
                                tag = "reader-art-version-next",
                                onClick = { onSwitchVersion(versions[versionIndex + 1]) }
                            )
                        }
                    }
                }
            }

            // Core actions: two prominent side-by-side buttons.
            if (onRedrawInPlace != null || onEditInPlace != null) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    onRedrawInPlace?.let { redraw ->
                        Surface(
                            onClick = { if (!redrawing) { onDismiss(); redraw() } },
                            shape = RoundedCornerShape(18.dp),
                            color = palette.accent,
                            contentColor = palette.onAccent,
                            modifier = Modifier.weight(1f).heightIn(min = 50.dp)
                                .testTag("reader-art-inline-redraw")
                        ) {
                            Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 13.dp),
                                contentAlignment = Alignment.Center) {
                                Text(
                                    stringResource(R.string.reader_art_inline_redraw),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                    onEditInPlace?.let { edit ->
                        Surface(
                            onClick = { onDismiss(); edit() },
                            shape = RoundedCornerShape(18.dp),
                            color = palette.onBackground.copy(alpha = .08f),
                            contentColor = palette.onBackground,
                            modifier = Modifier.weight(1f).heightIn(min = 50.dp)
                                .testTag("reader-art-inline-edit")
                        ) {
                            Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 13.dp),
                                contentAlignment = Alignment.Center) {
                                Text(
                                    stringResource(R.string.reader_art_inline_edit),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }

            // Quick tweaks: four non-duplicated high-frequency pills.
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                quickEditOptions.forEach { option ->
                    val label = stringResource(option.labelRes)
                    val hint = stringResource(option.hintRes)
                    Surface(onClick = { onDismiss(); onQuickEdit(hint) },
                        shape = RoundedCornerShape(999.dp),
                        color = palette.onBackground.copy(alpha = .07f),
                        contentColor = palette.onBackground,
                        modifier = Modifier.testTag("reader-art-quick-$label")) {
                        Text(label, style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                    }
                }
            }

            // Compact four-cell icon toolbar reusing the shared export controller.
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CompactToolCell(
                    icon = Icons.Outlined.ZoomIn,
                    label = stringResource(R.string.reader_art_toolbar_fullscreen),
                    tag = "reader-art-quick-viewer",
                    palette = palette,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenViewer
                )
                Box(Modifier.weight(1f)) {
                    CompactToolCell(
                        icon = Icons.Outlined.SaveAlt,
                        label = stringResource(R.string.reader_art_toolbar_save),
                        tag = "reader-art-compact-save",
                        palette = palette,
                        enabled = export.enabled,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { saveMenu = true }
                    )
                    MoReadDropdownMenu(
                        expanded = saveMenu,
                        onDismissRequest = { saveMenu = false },
                        containerColor = palette.glassStrong,
                        contentColor = palette.onBackground,
                        borderColor = palette.glassBorder
                    ) {
                        if (Build.VERSION.SDK_INT >= 29) MoReadMenuItem(
                            text = stringResource(R.string.i18n_cleanup_save_to_gallery),
                            icon = Icons.Outlined.PhotoLibrary,
                            enabled = export.enabled,
                            onClick = { saveMenu = false; export.saveGallery() }
                        )
                        MoReadMenuItem(
                            text = stringResource(R.string.i18n_cleanup_export_file),
                            icon = Icons.Outlined.FolderOpen,
                            enabled = export.enabled,
                            onClick = { saveMenu = false; export.saveDocument() }
                        )
                    }
                }
                CompactToolCell(
                    icon = Icons.Outlined.Share,
                    label = stringResource(R.string.i18n_cleanup_share),
                    tag = "reader-art-compact-share",
                    palette = palette,
                    enabled = export.enabled,
                    modifier = Modifier.weight(1f),
                    onClick = export.shareImage
                )
                onSetCover?.let { cover ->
                    CompactToolCell(
                        icon = Icons.Outlined.Image,
                        label = stringResource(R.string.i18n_cleanup_set_as_cover),
                        tag = "reader-art-set-cover",
                        palette = palette,
                        modifier = Modifier.weight(1f),
                        onClick = { onDismiss(); cover() }
                    )
                }
            }
            if (export.working) {
                Text(
                    stringResource(R.string.i18n_cleanup_saving),
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.onBackground.copy(alpha = .65f),
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            export.message?.let { message ->
                Text(
                    message,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.onBackground.copy(alpha = .65f),
                    modifier = Modifier.padding(top = 6.dp)
                )
            }

            // Low-frequency actions folded by default.
            FoldSection(
                title = stringResource(R.string.reader_art_more_actions),
                initiallyExpanded = false,
                bordered = true,
                testTag = "reader-art-more-section",
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
            ) {
                Column {
                    QuickActionRow(
                        stringResource(R.string.i18n_cleanup_locate_in_text),
                        Icons.AutoMirrored.Outlined.ArrowBack,
                        { onDismiss(); onLocate() },
                        "reader-art-quick-locate"
                    )
                    if (!art?.prompt.isNullOrBlank()) QuickActionRow(
                        stringResource(R.string.i18n_cleanup_view_prompt),
                        Icons.Outlined.Description,
                        { showPrompt = true },
                        "reader-art-quick-prompt"
                    )
                    onOpenStudioPolish?.let { polish -> QuickActionRow(
                        stringResource(R.string.reader_art_open_studio_polish),
                        Icons.Outlined.Description,
                        { onDismiss(); polish() },
                        "reader-art-open-studio-polish"
                    ) }
                }
            }

            // Bottom danger / detach zone.
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { removeConfirm = false }, modifier = Modifier.testTag("reader-art-quick-detach")) {
                    Text(stringResource(R.string.i18n_cleanup_remove_from_text), color = palette.onBackground)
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
private fun VersionStepButton(symbol: String, enabled: Boolean, color: Color, tag: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(999.dp),
        color = Color.Transparent,
        contentColor = color.copy(alpha = if (enabled) 1f else 0.35f),
        modifier = Modifier.testTag(tag)
    ) {
        Text(
            symbol,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun CompactToolCell(
    icon: ImageVector,
    label: String,
    tag: String,
    palette: ReaderPalette,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val content = palette.onBackground.copy(alpha = if (enabled) 0.9f else 0.38f)
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        color = palette.onBackground.copy(alpha = .05f),
        contentColor = content,
        modifier = modifier.heightIn(min = 52.dp).testTag(tag)
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = content)
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                color = content
            )
        }
    }
}

@Composable
private fun QuickActionRow(label: String, icon: ImageVector, onClick: () -> Unit, tag: String) {
    Surface(onClick = onClick, color = Color.Transparent,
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