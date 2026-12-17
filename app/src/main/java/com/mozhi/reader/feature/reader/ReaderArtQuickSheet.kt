package com.mozhi.reader.feature.reader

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.feature.reader.engine.ReaderPageImage
import com.mozhi.reader.ui.components.ImageExportActions
import com.mozhi.reader.ui.components.MoReadBottomSheet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val quickEditLabels = listOf("再画一张", "换个构图", "换个表情", "修改服装", "修改画风", "局部重绘")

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
                    Text("插图操作", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    val chapter = art?.chapterIndex?.plus(1) ?: (image.chapterIndex + 1)
                    Text("第 $chapter 章", style = MaterialTheme.typography.bodySmall,
                        color = palette.onBackground.copy(alpha = .65f))
                }
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("reader-art-quick-close")) {
                    Icon(Icons.Outlined.Close, "关闭")
                }
            }
            art?.sourceText?.takeIf { it.isNotBlank() }?.let { snippet ->
                Text(snippet, style = MaterialTheme.typography.bodySmall,
                    color = palette.onBackground.copy(alpha = .72f), maxLines = 2,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
            }
            Text("快速修改", style = MaterialTheme.typography.labelMedium,
                color = palette.onBackground.copy(alpha = .65f), modifier = Modifier.padding(top = 8.dp, bottom = 6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                quickEditLabels.forEach { label ->
                    Surface(onClick = { onDismiss(); onQuickEdit(label) },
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
            QuickActionRow("查看大图", Icons.Outlined.ZoomIn, onOpenViewer, "reader-art-quick-viewer")
            if (!art?.prompt.isNullOrBlank()) QuickActionRow("查看提示词", Icons.Outlined.Description, { showPrompt = true }, "reader-art-quick-prompt")
            QuickActionRow("定位原文", Icons.AutoMirrored.Outlined.ArrowBack, { onDismiss(); onLocate() }, "reader-art-quick-locate")
            onSetCover?.let { cover -> QuickActionRow("设为封面", Icons.Outlined.Image, { onDismiss(); cover() }, "reader-art-set-cover") }
            ImageExportActions(path = image.imagePath, equalWidth = true,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { removeConfirm = false }, modifier = Modifier.testTag("reader-art-quick-detach")) {
                    Text("从正文移除")
                }
                TextButton(onClick = { removeConfirm = true }, modifier = Modifier.testTag("reader-art-quick-delete")) {
                    Text("删除图片", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
    if (showPrompt) {
        val prompt = art?.prompt.orEmpty()
        AlertDialog(
            onDismissRequest = { showPrompt = false },
            title = { Text("提示词") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(prompt, style = MaterialTheme.typography.bodySmall)
            } },
            confirmButton = { TextButton(onClick = { showPrompt = false }) { Text("关闭") } }
        )
    }
    removeConfirm?.let { permanent ->
        val close = { if (!saving) { removeConfirm = null; failed = false } }
        val label = if (permanent) "删除图片" else "从正文移除"
        AlertDialog(
            onDismissRequest = close,
            title = { Text(label) },
            text = { Text(when {
                failed -> "操作失败，请重试"
                permanent -> "删除后这张插图将从图库和正文中永久移除。"
                else -> "这张插图会保留在图库，但不再显示在正文中。"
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
            dismissButton = { TextButton(enabled = !saving, onClick = close) { Text("取消") } }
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