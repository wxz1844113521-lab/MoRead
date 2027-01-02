package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.CharacterAnchorResolver
import com.mozhi.reader.ai.media.CharacterAnchorStore
import com.mozhi.reader.ai.media.CharacterVisualAnchor
import com.mozhi.reader.core.database.entity.IllustrationEntity
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun IllustrationCenterGallerySection(
    center: IllustrationCenterState, viewModel: IllustrationCenterViewModel,
    onGoCreate: () -> Unit = {}, onOpenChapter: (Int) -> Unit = { onGoCreate() }
) {
    if (!center.hasBook) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.iv2_center_need_book), style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(24.dp))
        }
        return
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val favoritesStore = remember(context) { GalleryFavoritesStore.forContext(context) }
    val anchorStore = remember(context) { CharacterAnchorStore.forContext(context) }
    val anchorVersion by CharacterAnchorStore.sharedVersionFlow.collectAsState()
    val (hubCards, refreshHubCards) = rememberGalleryAnchorHubCards(center.bookId)
    var favoriteOverrides by remember(center.bookId) { mutableStateOf<Map<Long, Boolean>>(emptyMap()) }
    var bookAnchors by remember(center.bookId) { mutableStateOf<Map<String, CharacterVisualAnchor>>(emptyMap()) }
    var anchorTarget by remember { mutableStateOf<IllustrationEntity?>(null) }; var anchorNotice by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    LaunchedEffect(center.bookId, anchorVersion) {
        favoriteOverrides = withContext(Dispatchers.IO) { favoritesStore.favoritesForBook(center.bookId) }
        bookAnchors = withContext(Dispatchers.IO) { anchorStore.anchorsForBook(center.bookId) }
    }
    val activeAnchorPaths = remember(bookAnchors) { activeAnchorNormalizedPaths(bookAnchors) }
    var detailId by remember { mutableStateOf<Long?>(null) }; var filter by remember { mutableStateOf(GalleryFilterState()) }
    var manageMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var pendingBatchDelete by remember { mutableStateOf(false) }
    var pendingStaleCleanup by remember { mutableStateOf(false) }
    var viewTab by rememberSaveable { mutableStateOf(GalleryViewTab.ALL) }
    val queueBadge = remember(center.automationTasks) { queueBadgeCount(center.automationTasks) }
    val effectiveGallery = remember(center.gallery, favoriteOverrides) {
        applyFavoriteOverrides(center.gallery, favoriteOverrides)
    }
    val chapters = remember(effectiveGallery) { collectGalleryChapters(effectiveGallery) }
    val casts = remember(effectiveGallery) { collectGalleryCasts(effectiveGallery) }
    val favoriteCount = remember(effectiveGallery) { effectiveGallery.count { it.favorite } }
    val filtered = remember(effectiveGallery, filter) {
        filterGalleryItems(effectiveGallery, filter)
    }
    val staleSummary = remember(center.gallery, favoriteOverrides) {
        analyzeStaleGalleryImages(center.gallery, favoriteOverrides)
    }
    val toggleFavorite: (IllustrationEntity) -> Unit = { item ->
        val nextFavorite = !item.favorite
        favoriteOverrides = favoriteOverrides + (item.id to nextFavorite)
        scope.launch {
            withContext(Dispatchers.IO) { favoritesStore.setFavorite(center.bookId, item.id, nextFavorite) }
        }
        val raw = center.gallery.firstOrNull { it.id == item.id } ?: item
        if (raw.favorite != nextFavorite) viewModel.toggleGalleryFavorite(raw)
    }
    val batchFavorite: (List<IllustrationEntity>, Boolean) -> Unit = { targets, favorite ->
        val ids = targets.map { it.id }
        favoriteOverrides = favoriteOverrides + ids.associateWith { favorite }
        scope.launch {
            withContext(Dispatchers.IO) { favoritesStore.setFavorites(center.bookId, ids, favorite) }
        }
        val rawTargets = center.gallery.filter { it.id in ids }
        viewModel.batchSetGalleryFavorite(rawTargets, favorite)
    }
    val removeFavoritesFor: (Collection<Long>) -> Unit = { ids ->
        favoriteOverrides = favoriteOverrides - ids.toSet()
        scope.launch {
            withContext(Dispatchers.IO) { favoritesStore.removeIds(center.bookId, ids) }
        }
    }
    Column(Modifier.fillMaxSize()) {
        GallerySegmentedTabs(
            selected = viewTab,
            queueBadge = queueBadge,
            onSelect = { tab ->
                viewTab = tab
                if (tab == GalleryViewTab.QUEUE) { manageMode = false; selectedIds = emptySet() }
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
        )
        if (viewTab != GalleryViewTab.QUEUE) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(if (filtered.size == effectiveGallery.size) stringResource(R.string.i18n_cleanup_gallery_count, effectiveGallery.size)
                else stringResource(R.string.i18n_cleanup_gallery_filtered_count, filtered.size, effectiveGallery.size),
                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f))
            if (effectiveGallery.isNotEmpty()) {
                TextButton(onClick = {
                    manageMode = !manageMode
                    selectedIds = emptySet()
                }, contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.testTag("gallery-manage-toggle")) {
                    Text(stringResource(if (manageMode) R.string.i18n_cleanup_done else R.string.i18n_cleanup_manage), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        center.galleryNotice?.let { notice ->
            Surface(color = if (center.galleryNoticeIsError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                Row(Modifier.padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(notice, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f),
                        color = if (center.galleryNoticeIsError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer)
                    TextButton(onClick = viewModel::clearGalleryNotice) { Text(stringResource(R.string.i18n_cleanup_got_it)) }
                }
            }
        }
        anchorNotice?.let { (msg, isErr) ->
            GalleryAnchorNoticeBanner(msg, isErr, onDismiss = { anchorNotice = null }, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
        }
        if (viewTab != GalleryViewTab.QUEUE && effectiveGallery.isNotEmpty()) {
            GalleryOrganizerFilterBar(
                filter = filter,
                chapters = chapters,
                casts = casts,
                chapterTitles = center.chapterTitles,
                favoriteCount = favoriteCount,
                onFilterChange = { filter = it },
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
            )
            if (!staleSummary.isEmpty) {
                GalleryStaleCleanupBanner(
                    summary = staleSummary,
                    onRequestClean = { pendingStaleCleanup = true },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }
        }
        if (viewTab == GalleryViewTab.QUEUE) {
            IllustrationCenterQueueTab(center, viewModel, Modifier.fillMaxWidth().weight(1f), onOpenChapter = onOpenChapter)
        } else if (filtered.isEmpty() && effectiveGallery.isEmpty()) {
            GalleryEmptyState(
                onGoCreate = onGoCreate,
                modifier = Modifier.fillMaxWidth().weight(1f).testTag("gallery-empty-state")
            )
        } else if (filtered.isEmpty()) {
            GalleryOrganizerFilteredEmpty(
                onReset = { filter = GalleryFilterState() },
                modifier = Modifier.fillMaxWidth().weight(1f).testTag("gallery-filtered-empty")
            )
        } else {
            if (viewTab == GalleryViewTab.CHAPTERS) {
                GalleryChapterAlbum(filtered, center.chapterTitles, center.galleryBusyId, manageMode, selectedIds,
                    onCardClick = { item ->
                        if (manageMode) selectedIds = if (item.id in selectedIds) selectedIds - item.id else selectedIds + item.id
                        else detailId = item.id
                    },
                    onSelectChange = { item -> selectedIds = if (item.id in selectedIds) selectedIds - item.id else selectedIds + item.id },
                    onToggleFavorite = toggleFavorite,
                    modifier = Modifier.fillMaxWidth().weight(1f))
            } else {
                val tier = com.mozhi.reader.ui.rememberMoReadWindowSizeTier()
                val gutter = com.mozhi.reader.ui.MoReadLayoutPolicy.gridGutterDp(tier).dp
                val hPad = if (tier == com.mozhi.reader.ui.MoReadWindowSizeTier.COMPACT) 16.dp else com.mozhi.reader.ui.MoReadLayoutPolicy.contentHorizontalPaddingDp(tier).dp
                val cols = GridCells.Fixed(com.mozhi.reader.ui.MoReadLayoutPolicy.galleryColumnCount(tier))
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopCenter) {
                    LazyVerticalGrid(columns = cols, contentPadding = PaddingValues(horizontal = hPad, vertical = gutter), horizontalArrangement = Arrangement.spacedBy(gutter), verticalArrangement = Arrangement.spacedBy(gutter), modifier = Modifier.fillMaxSize().widthIn(max = com.mozhi.reader.ui.MoReadLayoutPolicy.GalleryMaxWidthDp.dp)) {
                        items(filtered, key = { it.id }) { item ->
                            GalleryCard(item, busy = center.galleryBusyId == item.id, chapterTitles = center.chapterTitles, selectable = manageMode, selected = item.id in selectedIds,
                                isAnchor = item.imagePath.isNotBlank() && CharacterAnchorStore.normalizePath(item.imagePath) in activeAnchorPaths,
                                onClick = { if (manageMode) selectedIds = if (item.id in selectedIds) selectedIds - item.id else selectedIds + item.id else detailId = item.id },
                                onSelectChange = { selectedIds = if (item.id in selectedIds) selectedIds - item.id else selectedIds + item.id },
                                onToggleFavorite = { toggleFavorite(item) })
                        }
                    }
                }
            }
            if (manageMode) {
                val targets = effectiveGallery.filter { it.id in selectedIds }
                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.i18n_cleanup_selected_count, selectedIds.size), style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.weight(1f))
                        TextButton(enabled = targets.isNotEmpty(), onClick = {
                            batchFavorite(targets, true); selectedIds = emptySet()
                        }, contentPadding = PaddingValues(horizontal = 6.dp),
                            modifier = Modifier.testTag("gallery-batch-favorite")) { Text(stringResource(R.string.i18n_cleanup_gallery_action_favorite)) }
                        TextButton(enabled = targets.isNotEmpty(), onClick = {
                            batchFavorite(targets, false); selectedIds = emptySet()
                        }, contentPadding = PaddingValues(horizontal = 6.dp),
                            modifier = Modifier.testTag("gallery-batch-unfavorite")) { Text(stringResource(R.string.i18n_cleanup_gallery_action_unfavorite)) }
                        TextButton(enabled = targets.isNotEmpty(), onClick = { pendingBatchDelete = true },
                            contentPadding = PaddingValues(horizontal = 6.dp),
                            modifier = Modifier.testTag("gallery-batch-delete")) {
                            Text(stringResource(R.string.i18n_cleanup_delete), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
    if (pendingStaleCleanup && !staleSummary.isEmpty) {
        GalleryStaleCleanupDialog(
            summary = staleSummary,
            onConfirm = {
                val targets = staleSummary.candidates
                pendingStaleCleanup = false
                removeFavoritesFor(targets.map { it.id })
                viewModel.batchDeleteGalleryItems(targets)
            },
            onDismiss = { pendingStaleCleanup = false }
        )
    }
    if (pendingBatchDelete) {
        val targets = center.gallery.filter { it.id in selectedIds }
        AlertDialog(onDismissRequest = { pendingBatchDelete = false },
            title = { Text(stringResource(R.string.i18n_cleanup_gallery_delete_selected_title, targets.size)) },
            text = { Text(stringResource(R.string.i18n_cleanup_gallery_delete_selected_message)) },
            confirmButton = {
                TextButton(onClick = {
                    removeFavoritesFor(targets.map { it.id })
                    viewModel.batchDeleteGalleryItems(targets)
                    pendingBatchDelete = false; selectedIds = emptySet(); manageMode = false
                }, modifier = Modifier.testTag("gallery-batch-delete-confirm")) {
                    Text(stringResource(R.string.i18n_cleanup_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingBatchDelete = false }) { Text(stringResource(R.string.i18n_cleanup_cancel)) }
            })
    }
    detailId?.let { id ->
        val item = effectiveGallery.firstOrNull { it.id == id }
        if (item != null) {
            GalleryDetailDialog(item, busy = center.galleryBusyId == id, viewModel = viewModel,
                chapterTitles = center.chapterTitles, onToggleFavorite = { toggleFavorite(item) },
                onSetAnchor = { anchorTarget = item },
                onDeleted = { removeFavoritesFor(listOf(id)) }, onDismiss = { detailId = null })
        }
    }
    anchorTarget?.let { target ->
        val candidates = remember(target, hubCards, bookAnchors, casts) { buildGalleryAnchorCandidates(target, hubCards, bookAnchors, casts) }
        GalleryAnchorPickerDialog(target.imagePath, candidates, onPick = { picked ->
            anchorTarget = null
            if (!CharacterAnchorResolver.isUsableImageFile(target.imagePath)) {
                anchorNotice = context.getString(R.string.v141_anchor_notice_file_missing) to true
            } else scope.launch {
                val updated = withContext(Dispatchers.IO) {
                    anchorStore.setAnchor(center.bookId, picked.characterKey, target.imagePath, picked.name, sourceLabel = "gallery")
                    anchorStore.anchorsForBook(center.bookId)
                }
                bookAnchors = updated; refreshHubCards?.invoke()
                anchorNotice = context.getString(R.string.v141_anchor_notice_locked, picked.name) to false
            }
        }, onDismiss = { anchorTarget = null })
    }
}

@Composable
internal fun GalleryCard(item: IllustrationEntity, busy: Boolean, onClick: () -> Unit,
    chapterTitles: Map<Int, String> = emptyMap(), selectable: Boolean = false, selected: Boolean = false,
    onSelectChange: () -> Unit = {}, onToggleFavorite: () -> Unit = {}, isAnchor: Boolean = false) {
    val summary = item.displayName.replace(Regex("\\s+"), " ").trim().takeIf { it.isNotEmpty() }
        ?: item.sourceText.replace(Regex("\\s+"), " ").trim().take(24).takeIf { it.isNotEmpty() }
        ?: item.prompt.replace(Regex("\\s+"), " ").trim().take(24).takeIf { it.isNotEmpty() }
        ?: stringResource(R.string.i18n_cleanup_label_illustration)
    val starCd = stringResource(
        if (item.favorite) R.string.v140_gallery_favorite_remove_cd else R.string.v140_gallery_favorite_add_cd
    )
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(if (selected) 2.dp else 1.dp,
            if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).testTag("gallery-card-${item.id}")) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(0.75f)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                val file = File(com.mozhi.reader.core.media.IllustrationThumbnailCache.resolveDisplayPath(item.imagePath))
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
                            modifier = Modifier.align(Alignment.TopStart).padding(2.dp).testTag("gallery-card-select-${item.id}"))
                    } else if (isAnchor) {
                        GalleryAnchorCardBadge(Modifier.align(Alignment.TopStart).padding(6.dp).testTag("gallery-card-anchor-${item.id}"))
                    }
                    Surface(onClick = onToggleFavorite, shape = RoundedCornerShape(50),
                        color = Color.Black.copy(alpha = if (item.favorite) .55f else .35f),
                        modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                            .semantics { contentDescription = starCd }
                            .testTag("gallery-card-favorite-${item.id}")) {
                        Text(if (item.favorite) "★" else "☆",
                            color = if (item.favorite) Color(0xFFFFC857) else Color.White,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                    }
                }
            }
            Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val chapter = item.chapterIndex?.let { index ->
                    chapterTitleLabel(chapterTitles[index]) ?: stringResource(R.string.i18n_cleanup_chapter_number, index + 1)
                } ?: stringResource(R.string.v142_gallery_uncategorized_chapter)
                Text(chapter, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                Text(summary, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun GalleryDetailDialog(
    item: IllustrationEntity, busy: Boolean, viewModel: IllustrationCenterViewModel,
    chapterTitles: Map<Int, String> = emptyMap(), onToggleFavorite: () -> Unit = { viewModel.toggleGalleryFavorite(item) },
    onSetAnchor: () -> Unit = {}, onDeleted: () -> Unit = {}, onDismiss: () -> Unit
) {
    var confirmRepaint by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    if (confirmRepaint) {
        AlertDialog(onDismissRequest = { if (!busy) confirmRepaint = false },
            title = { Text(stringResource(R.string.i18n_cleanup_redraw_local)) },
            text = { Text(stringResource(R.string.i18n_cleanup_gallery_redraw_confirm_message)) },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    confirmRepaint = false
                    viewModel.repaintGalleryItem(item)
                    onDismiss()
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
                    confirmDelete = false
                    onDeleted()
                    viewModel.deleteGalleryItem(item)
                    onDismiss()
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
                        modifier = Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(12.dp)))
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DetailActionButton(
                            label = stringResource(if (item.favorite) R.string.i18n_cleanup_gallery_favorited_badge else R.string.i18n_cleanup_gallery_favorite_badge),
                            selected = item.favorite,
                            modifier = Modifier.weight(1f).testTag("gallery-detail-favorite")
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
                }
                val cast = extractGalleryCastLabels(item)
                if (cast.isNotEmpty()) {
                    Text(stringResource(R.string.i18n_cleanup_gallery_cast_line, cast.joinToString("、")), style = MaterialTheme.typography.bodySmall)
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
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp))
    }
}