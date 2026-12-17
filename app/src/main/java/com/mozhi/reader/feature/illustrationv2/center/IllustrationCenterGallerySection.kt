package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mozhi.reader.R
import com.mozhi.reader.core.database.entity.IllustrationEntity
import java.io.File

private val CAST_TOKEN = Regex("\"([^\"]+)\"")

private fun castLabels(item: IllustrationEntity): List<String> =
    CAST_TOKEN.findAll(item.castKeys).map { it.groupValues[1].trim() }.filter { it.isNotEmpty() }.toList()

@Composable
internal fun IllustrationCenterGallerySection(
    center: IllustrationCenterState,
    viewModel: IllustrationCenterViewModel
) {
    if (!center.hasBook) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.iv2_center_need_book), style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(24.dp))
        }
        return
    }
    var detailId by remember { mutableStateOf<Long?>(null) }
    var selectedChapter by remember { mutableStateOf<Int?>(null) }
    var favoritesOnly by remember { mutableStateOf(false) }
    var selectedCast by remember { mutableStateOf<String?>(null) }
    var chapterMenu by remember { mutableStateOf(false) }
    var castMenu by remember { mutableStateOf(false) }
    var manageMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var pendingBatchDelete by remember { mutableStateOf(false) }
    val chapters = remember(center.gallery) {
        center.gallery.mapNotNull { it.chapterIndex }.distinct().sorted()
    }
    val casts = remember(center.gallery) {
        center.gallery.flatMap(::castLabels).distinct().take(12)
    }
    val filtered = remember(center.gallery, selectedChapter, favoritesOnly, selectedCast) {
        center.gallery.filter { item ->
            (selectedChapter == null || item.chapterIndex == selectedChapter) &&
                (!favoritesOnly || item.favorite) &&
                (selectedCast == null || selectedCast in castLabels(item))
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(if (filtered.size == center.gallery.size) "${center.gallery.size} 张插图"
                else "${filtered.size} / ${center.gallery.size} 张插图",
                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f))
            if (center.gallery.isNotEmpty()) {
                TextButton(onClick = {
                    manageMode = !manageMode
                    selectedIds = emptySet()
                }, contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.testTag("gallery-manage-toggle")) {
                    Text(if (manageMode) "完成" else "管理", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        center.galleryNotice?.let { notice ->
            Surface(
                color = if (center.galleryNoticeIsError) MaterialTheme.colorScheme.errorContainer
                else MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                Row(Modifier.padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(notice, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f),
                        color = if (center.galleryNoticeIsError) MaterialTheme.colorScheme.onErrorContainer
                        else MaterialTheme.colorScheme.onSecondaryContainer)
                    TextButton(onClick = viewModel::clearGalleryNotice) { Text("知道了") }
                }
            }
        }
        if (center.gallery.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                GalleryChip("全部", selectedChapter == null && !favoritesOnly, "gallery-filter-all") {
                    selectedChapter = null; favoritesOnly = false
                }
                GalleryChip("收藏", favoritesOnly, "gallery-filter-favorite") { favoritesOnly = !favoritesOnly }
                Box {
                    GalleryChip(
                        label = selectedChapter?.let { "第 ${it + 1} 章 ▾" } ?: "全部章节 ▾",
                        selected = selectedChapter != null,
                        tag = "gallery-filter-chapter-menu"
                    ) { chapterMenu = true }
                    DropdownMenu(expanded = chapterMenu, onDismissRequest = { chapterMenu = false }) {
                        DropdownMenuItem(text = { Text("全部章节") }, onClick = {
                            selectedChapter = null; chapterMenu = false
                        })
                        chapters.forEach { chapter ->
                            DropdownMenuItem(text = { Text("第 ${chapter + 1} 章") }, onClick = {
                                selectedChapter = chapter; chapterMenu = false
                            }, modifier = Modifier.testTag("gallery-filter-chapter-$chapter"))
                        }
                    }
                }
            }
            if (casts.size > 1) {
                Box {
                    GalleryChip(label = selectedCast?.let { "$it ▾" } ?: "全部角色 ▾",
                        selected = selectedCast != null, tag = "gallery-cast-menu") { castMenu = true }
                    DropdownMenu(expanded = castMenu, onDismissRequest = { castMenu = false }) {
                        DropdownMenuItem(text = { Text("全部角色") }, onClick = {
                            selectedCast = null; castMenu = false
                        }, modifier = Modifier.testTag("gallery-cast-all"))
                        casts.forEach { cast ->
                            DropdownMenuItem(text = { Text(cast) }, onClick = {
                                selectedCast = cast; castMenu = false
                            }, modifier = Modifier.testTag("gallery-cast-$cast"))
                        }
                    }
                }
            }
        }
        if (filtered.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(if (center.gallery.isEmpty()) stringResource(R.string.iv2_center_gallery_empty) else "没有符合当前筛选的插图",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(24.dp))
            }
        } else {
            LazyVerticalGrid(columns = GridCells.Fixed(2), contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth().weight(1f)) {
                items(filtered, key = { it.id }) { item ->
                    GalleryCard(item, busy = center.galleryBusyId == item.id,
                        selectable = manageMode,
                        selected = item.id in selectedIds,
                        onClick = {
                            if (manageMode) {
                                selectedIds = if (item.id in selectedIds) selectedIds - item.id else selectedIds + item.id
                            } else detailId = item.id
                        },
                        onSelectChange = {
                            selectedIds = if (item.id in selectedIds) selectedIds - item.id else selectedIds + item.id
                        },
                        onToggleFavorite = { viewModel.toggleGalleryFavorite(item) })
                }
            }
            if (manageMode) {
                val targets = center.gallery.filter { it.id in selectedIds }
                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("已选 ${selectedIds.size}", style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.weight(1f))
                        TextButton(enabled = targets.isNotEmpty(), onClick = {
                            viewModel.batchSetGalleryFavorite(targets, true); selectedIds = emptySet()
                        }, contentPadding = PaddingValues(horizontal = 6.dp),
                            modifier = Modifier.testTag("gallery-batch-favorite")) { Text("收藏") }
                        TextButton(enabled = targets.isNotEmpty(), onClick = {
                            viewModel.batchSetGalleryFavorite(targets, false); selectedIds = emptySet()
                        }, contentPadding = PaddingValues(horizontal = 6.dp),
                            modifier = Modifier.testTag("gallery-batch-unfavorite")) { Text("取消收藏") }
                        TextButton(enabled = targets.isNotEmpty(), onClick = { pendingBatchDelete = true },
                            contentPadding = PaddingValues(horizontal = 6.dp),
                            modifier = Modifier.testTag("gallery-batch-delete")) {
                            Text("删除", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
    if (pendingBatchDelete) {
        val targets = center.gallery.filter { it.id in selectedIds }
        AlertDialog(onDismissRequest = { pendingBatchDelete = false },
            title = { Text("删除选中的 ${targets.size} 张插图？") },
            text = { Text("删除后无法恢复；正文中已引用的位置会保留占位。") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.batchDeleteGalleryItems(targets)
                    pendingBatchDelete = false; selectedIds = emptySet(); manageMode = false
                }, modifier = Modifier.testTag("gallery-batch-delete-confirm")) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingBatchDelete = false }) { Text("取消") }
            })
    }
    detailId?.let { id ->
        val item = center.gallery.firstOrNull { it.id == id }
        if (item != null) {
            GalleryDetailDialog(item, busy = center.galleryBusyId == id, viewModel = viewModel,
                onDismiss = { detailId = null })
        }
    }
}

@Composable
private fun GalleryChip(label: String, selected: Boolean, tag: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(16.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.testTag(tag)) {
        Text(label, style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp), maxLines = 1)
    }
}

@Composable
private fun GalleryCard(item: IllustrationEntity, busy: Boolean, onClick: () -> Unit,
    selectable: Boolean = false, selected: Boolean = false, onSelectChange: () -> Unit = {},
    onToggleFavorite: () -> Unit = {}) {
    val summary = item.displayName.trim().takeIf { it.isNotEmpty() }
        ?: item.sourceText.trim().take(24).takeIf { it.isNotEmpty() }
        ?: item.prompt.trim().take(24).takeIf { it.isNotEmpty() }
        ?: "插图"
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(if (selected) 2.dp else 1.dp,
            if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).testTag("gallery-card-${item.id}")) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(0.75f)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                val file = File(item.imagePath)
                if (file.isFile) {
                    AsyncImage(model = file, contentDescription = summary, contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize())
                }
                if (busy) {
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .45f)), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp, color = Color.White)
                    }
                } else {
                    if (selectable) {
                        Checkbox(checked = selected, onCheckedChange = { onSelectChange() },
                            modifier = Modifier.align(Alignment.TopStart).padding(2.dp)
                                .testTag("gallery-card-select-${item.id}"))
                    }
                    Surface(onClick = onToggleFavorite, shape = RoundedCornerShape(50),
                        color = Color.Black.copy(alpha = if (item.favorite) .55f else .35f),
                        modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                            .testTag("gallery-card-favorite-${item.id}")) {
                        Text(if (item.favorite) "★" else "☆",
                            color = if (item.favorite) Color(0xFFFFC857) else Color.White,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                    }
                }
            }
            Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val chapter = item.chapterIndex?.let { "第 ${it + 1} 章" } ?: stringResource(R.string.iv2_center_no_book)
                Text(chapter, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                Text(summary, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun GalleryDetailDialog(
    item: IllustrationEntity,
    busy: Boolean,
    viewModel: IllustrationCenterViewModel,
    onDismiss: () -> Unit
) {
    var confirmRepaint by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    if (confirmRepaint) {
        AlertDialog(onDismissRequest = { if (!busy) confirmRepaint = false },
            title = { Text("局部重绘") },
            text = { Text("将调用一次生图服务，以这张图为原图重绘（若在设置页保存了蒙版则按蒙版局部重绘），结果作为新插图保存。") },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    confirmRepaint = false
                    viewModel.repaintGalleryItem(item)
                    onDismiss()
                }) { Text("开始重绘") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { confirmRepaint = false }) { Text("取消") } })
    }
    if (confirmDelete) {
        AlertDialog(onDismissRequest = { confirmDelete = false },
            title = { Text("删除插图") },
            text = { Text("删除后这张插图及其文件将从图库和正文中永久移除，且无法恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    viewModel.deleteGalleryItem(item)
                    onDismiss()
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("取消") } })
    }
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() },
        title = {
            Column {
                Text(item.displayName.ifBlank { "第 ${(item.chapterIndex ?: 0) + 1} 章插图" },
                    style = MaterialTheme.typography.titleMedium)
                if (item.displayName.isNotBlank()) {
                    item.chapterIndex?.let {
                        Text("第 ${it + 1} 章", style = MaterialTheme.typography.labelSmall,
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
                    AsyncImage(model = file, contentDescription = item.displayName.ifBlank { "插图" },
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(12.dp)))
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DetailActionButton(
                            label = if (item.favorite) "★ 已收藏" else "☆ 收藏",
                            selected = item.favorite,
                            modifier = Modifier.weight(1f).testTag("gallery-detail-favorite")
                        ) { viewModel.toggleGalleryFavorite(item) }
                        DetailActionButton(
                            label = "设为封面",
                            modifier = Modifier.weight(1f).testTag("gallery-detail-cover")
                        ) { viewModel.setGalleryCover(item); onDismiss() }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DetailActionButton(
                            label = if (busy) "重绘中…" else "局部重绘",
                            modifier = Modifier.weight(1f).testTag("gallery-detail-repaint")
                        ) { if (!busy) confirmRepaint = true }
                        DetailActionButton(
                            label = "删除",
                            danger = true,
                            modifier = Modifier.weight(1f).testTag("gallery-detail-delete")
                        ) { confirmDelete = true }
                    }
                }
                val cast = castLabels(item)
                if (cast.isNotEmpty()) {
                    Text("出场角色：${cast.joinToString("、")}", style = MaterialTheme.typography.bodySmall)
                }
                if (item.sourceText.isNotBlank()) {
                    Text(stringResource(R.string.iv2_center_gallery_source), style = MaterialTheme.typography.titleSmall)
                    Text(item.sourceText, style = MaterialTheme.typography.bodySmall, maxLines = 4,
                        overflow = TextOverflow.Ellipsis)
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

@Composable
private fun DetailActionButton(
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
        border = androidx.compose.foundation.BorderStroke(1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = modifier) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = fg,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 11.dp))
    }
}