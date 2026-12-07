package com.mozhi.reader.feature.reader.novelvn

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.mozhi.reader.ai.novel.NovelPendingOutfit
import com.mozhi.reader.R
import com.mozhi.reader.ai.novel.NovelStageArtItem
import com.mozhi.reader.ai.novel.NovelStageArtState
import com.mozhi.reader.ai.novel.NovelStageStatus
import com.mozhi.reader.core.datastore.NovelArtMode
import com.mozhi.reader.core.datastore.StageSettings
import com.mozhi.reader.core.media.SpriteCutoutCache
import com.mozhi.reader.core.novel.NovelVnBeat
import com.mozhi.reader.feature.reader.ReaderLocateRequest
import com.mozhi.reader.feature.reader.ReaderSelectionMediaViewModel
import com.mozhi.reader.ui.components.MoReadBottomSheet
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NovelVnScreen(
    onExit: (ReaderLocateRequest?) -> Unit,
    onOpenAiServices: () -> Unit = {},
    onOpenImageGenSettings: () -> Unit = {},
    viewModel: NovelVnViewModel = hiltViewModel(),
    selectionMediaViewModel: ReaderSelectionMediaViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    androidx.activity.compose.BackHandler { viewModel.flushProgress(); onExit(null) }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) viewModel.flushProgress()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer); viewModel.flushProgress() }
    }
    if (state.needsStartChoice) AlertDialog(
        onDismissRequest = { onExit(null) },
        title = { Text(stringResource(R.string.vn_start_title)) },
        text = { Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
            Text(stringResource(if (state.missingSavedChapter) R.string.vn_missing_chapter else R.string.vn_independent_hint))
            if (state.missingSavedChapter) state.chapters.forEach { chapter -> TextButton(onClick = { viewModel.chooseChapterStart(chapter.chapterIndex) }) { Text(chapter.title) } }
        } },
        confirmButton = { TextButton(onClick = { viewModel.chooseStart(true) }) { Text(stringResource(R.string.vn_start_current)) } },
        dismissButton = { Column {
            TextButton(onClick = { viewModel.chooseStart(false) }) { Text(stringResource(R.string.vn_start_beginning)) }
            TextButton(onClick = { onExit(null) }) { Text(stringResource(R.string.common_cancel)) }
        } }
    )
    val stageSettings by viewModel.stageSettings.collectAsStateWithLifecycle()
    val stageStatus by viewModel.stageStatus.collectAsStateWithLifecycle()
    val billingSummary by viewModel.artBillingSummary.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var showCatalog by remember { mutableStateOf(false) }
    var showBacklog by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var zoomImagePath by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val beat = state.currentBeat
    val pendingOutfits = stageStatus?.pendingOutfits.orEmpty()
    val context = LocalContext.current
    val rawSpritePath = beat?.spritePath
    val spritePath by produceState<String?>(initialValue = rawSpritePath, rawSpritePath, context) {
        value = rawSpritePath
        if (!rawSpritePath.isNullOrBlank()) {
            value = SpriteCutoutCache.resolvePath(context, rawSpritePath)
        }
    }

    Scaffold(
        containerColor = Color(0xFF0E1117),
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF141822), Color(0xFF0D1017), Color(0xFF07090D))
                    )
                )
        ) {
            // 1. 场景背景层：随地点切换淡入淡出
            Crossfade(
                targetState = beat?.backgroundPath,
                animationSpec = tween(420),
                label = "vn-bg"
            ) { bgPath ->
                if (!bgPath.isNullOrBlank() && File(bgPath).isFile) {
                    AsyncImage(
                        model = File(bgPath),
                        contentDescription = beat?.place,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            // 上下遮罩，确保顶栏与对话区可读性
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.Black.copy(alpha = 0.56f),
                            0.28f to Color.Transparent,
                            0.62f to Color.Black.copy(alpha = 0.25f),
                            1.0f to Color.Black.copy(alpha = 0.88f)
                        )
                    )
            )

            // 2. 点击推进区域（避开顶部与底部控件）
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(state.chapterIndex, state.beats.size) {
                        detectTapGestures { offset ->
                            if (offset.x < size.width * 0.26f) viewModel.previous()
                            else viewModel.advance()
                        }
                    }
            )

            // 3. 角色立绘层与 CG 展示（悬浮于对话框上方）
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                VnTopHud(
                    title = state.chapterTitle.ifBlank { state.bookTitle },
                    place = if (viewModel.isPreview) stringResource(R.string.wb_preview_readonly) else beat?.place.orEmpty(),
                    time = beat?.time.orEmpty(),
                    status = stageStatus,
                    pendingOutfitCount = pendingOutfits.size,
                    onBack = { onExit(viewModel.locateRequest()) },
                    onCatalog = { showCatalog = true },
                    onBacklog = { showBacklog = true },
                    onSettings = { showSettings = true }
                )
                if (state.positionEstimated) Text(stringResource(R.string.vn_position_estimated),
                    color = Color.White, modifier = Modifier.padding(14.dp), style = MaterialTheme.typography.bodySmall)

                val activeStatus = stageStatus
                val artBusy = state.artWorking || activeStatus?.generatingArtItem != null
                val failedCount = activeStatus?.failedArtItems?.size ?: 0
                if (!viewModel.isPreview && activeStatus != null && activeStatus.done && (artBusy || failedCount > 0)) {
                    val total = activeStatus.totalArtItemsCount.coerceAtLeast(1)
                    val done = activeStatus.completedArtItemsCount
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 2.dp)
                            .clickable { showSettings = true },
                        shape = RoundedCornerShape(12.dp),
                        color = if (failedCount > 0 && !artBusy) {
                            Color(0xFF4A1818).copy(alpha = 0.85f)
                        } else {
                            Color.Black.copy(alpha = 0.62f)
                        },
                        border = androidx.compose.foundation.BorderStroke(
                            0.5.dp,
                            if (failedCount > 0 && !artBusy) Color(0xFFFF8A80).copy(alpha = 0.6f)
                            else Color.White.copy(alpha = 0.22f)
                        )
                    ) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (artBusy) {
                                        "出图 $done/$total · 正在绘：${activeStatus.activeTaskLabel ?: "排队中"}"
                                    } else {
                                        "⚠ 有 $failedCount 张图片生成失败 · 点此选择补救"
                                    },
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (artBusy) {
                                    Text(
                                        text = "停止",
                                        color = Color(0xFFFFB4AB),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier
                                            .padding(start = 8.dp)
                                            .clickable { viewModel.cancelArt() }
                                    )
                                }
                            }
                            if (artBusy) {
                                LinearProgressIndicator(
                                    progress = { (done.toFloat() / total).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth().height(3.dp)
                                )
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    val spriteAlpha by animateFloatAsState(
                        targetValue = if (beat?.isSpeakerActive == true) 1f else 0.56f,
                        animationSpec = tween(240),
                        label = "sprite-alpha"
                    )
                    Crossfade(
                        targetState = spritePath,
                        animationSpec = tween(260),
                        label = "vn-sprite"
                    ) { path ->
                        if (!path.isNullOrBlank() && File(path).isFile) {
                            AsyncImage(
                                model = File(path),
                                contentDescription = beat?.speaker,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxHeight(0.92f)
                                    .widthIn(max = 380.dp)
                                    .alpha(spriteAlpha)
                            )
                        }
                    }

                    // CG 关键画面浮卡
                    val cgPath = beat?.cgPath
                    if (!cgPath.isNullOrBlank() && File(cgPath).isFile) {
                        Surface(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                                .widthIn(max = 220.dp)
                                .clickable { zoomImagePath = cgPath },
                            shape = RoundedCornerShape(14.dp),
                            color = Color.Black.copy(alpha = 0.7f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.25f))
                        ) {
                            Column {
                                AsyncImage(
                                    model = File(cgPath),
                                    contentDescription = beat.cgDescription,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(124.dp)
                                )
                                Text(
                                    text = "章节 CG · 点按放大",
                                    color = Color.White.copy(alpha = 0.9f),
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }

                // 4. 底部视觉小说对话框
                if (state.needsStartChoice) {
                    Spacer(Modifier.height(180.dp))
                } else if (state.loading) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(180.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = Color.White)
                    }
                } else if (state.failed || beat == null) {
                    VnErrorBox(
                        onRetry = { viewModel.openChapter(state.chapterIndex, 0) },
                        onExit = { onExit(viewModel.locateRequest()) }
                    )
                } else {
                    VnDialogueBox(
                        beat = beat,
                        currentIndex = state.currentBeatIndex,
                        total = state.beats.size,
                        hasNextChapter = state.hasNextChapter,
                        hasPrevChapter = state.hasPrevChapter,
                        hasMarks = state.hasStageMarks,
                        onSpeak = {
                            viewModel.currentSpeakable()?.let { (txt, speaker) ->
                                selectionMediaViewModel.speakSentence(
                                    viewModel.bookId,
                                    state.chapterIndex,
                                    txt,
                                    speaker
                                )
                            }
                        },
                        onPrev = viewModel::previous,
                        onNext = viewModel::advance,
                        onOpenSettings = { showSettings = true }
                    )
                }
            }
        }
    }

    if (showCatalog) {
        MoReadBottomSheet(onDismissRequest = { showCatalog = false }) {
            Text(
                "目录 · ${state.bookTitle}",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                itemsIndexed(state.chapters) { index, chapter ->
                    if (viewModel.isPreview && index != state.chapterIndex) return@itemsIndexed
                    val current = index == state.chapterIndex
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                showCatalog = false
                                viewModel.openChapter(index, 0)
                            }
                            .background(
                                if (current) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                else Color.Transparent
                            )
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            chapter.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.weight(1f)
                        )
                        if (current) {
                            Text("当前", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }

    if (showBacklog) {
        MoReadBottomSheet(onDismissRequest = { showBacklog = false }) {
            Text(
                "对白回顾",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
            val historyBeats = state.beats.take((state.currentBeatIndex + 1).coerceAtMost(state.beats.size))
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                itemsIndexed(historyBeats) { idx, item ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                            .clickable {
                                showBacklog = false
                                viewModel.jumpToBeat(idx)
                            }
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (!item.speaker.isNullOrBlank()) {
                            Text(
                                buildString {
                                    append(item.speaker)
                                    if (item.face.isNotBlank()) append(" · ${item.face}")
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text(item.text, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }

    if (showSettings) {
        MoReadBottomSheet(onDismissRequest = { showSettings = false }) {
            if (viewModel.isPreview) {
                Text(stringResource(R.string.wb_preview_readonly), Modifier.padding(24.dp))
            } else VnControlSheet(
                state = state,
                settings = stageSettings,
                status = stageStatus,
                billingSummary = billingSummary,
                onRefreshArt = viewModel::refreshArt,
                onRetrySingleArt = viewModel::retrySingleArt,
                onRetryFailedArt = viewModel::retryFailedArt,
                onCancelArt = viewModel::cancelArt,
                onRetryMark = viewModel::retryMark,
                onConfirmOutfit = viewModel::confirmOutfit,
                onIgnoreOutfit = viewModel::ignoreOutfit,
                onBackgroundModeChange = viewModel::setBackgroundMode,
                onSpriteModeChange = viewModel::setSpriteMode,
                onCgChange = viewModel::setCgEnabled,
                onMarkingChange = viewModel::setMarkingEnabled,
                onPregenerateChange = viewModel::setPregenerateArt,
                onBatchMark = viewModel::startBatchMark,
                onStopBatch = viewModel::stopBatchMark,
                onOpenAiServices = { showSettings = false; onOpenAiServices() },
                onOpenImageGenSettings = { showSettings = false; onOpenImageGenSettings() },
                onPreviewImage = { zoomImagePath = it }
            )
        }
    }

    zoomImagePath?.let { path ->
        Dialog(
            onDismissRequest = { zoomImagePath = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.94f))
                    .clickable { zoomImagePath = null },
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = File(path),
                    contentDescription = "CG 大图",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(16.dp)
                )
            }
        }
    }
}

@Composable
private fun VnTopHud(
    title: String,
    place: String,
    time: String,
    status: NovelStageStatus?,
    pendingOutfitCount: Int,
    onBack: () -> Unit,
    onCatalog: () -> Unit,
    onBacklog: () -> Unit,
    onSettings: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.45f))
        ) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回正文阅读", tint = Color.White)
        }

        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                color = Color.White,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val subtitle = listOfNotNull(
                place.takeIf(String::isNotBlank),
                time.takeIf(String::isNotBlank),
                status?.let { st ->
                    when {
                        st.working -> "素材生成中…"
                        !st.done -> "待整理/可补图"
                        st.missingArtCount > 0 -> "缺 ${st.missingArtCount} 项素材"
                        else -> null
                    }
                }
            ).joinToString(" · ")
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = Color.White.copy(alpha = 0.78f),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        IconButton(
            onClick = onBacklog,
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.45f))
        ) {
            Icon(Icons.Outlined.History, contentDescription = "对白回顾", tint = Color.White)
        }
        IconButton(
            onClick = onCatalog,
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.45f))
        ) {
            Icon(Icons.AutoMirrored.Outlined.FormatListBulleted, contentDescription = "目录", tint = Color.White)
        }
        BadgedBox(
            badge = {
                val badgeNum = pendingOutfitCount + (status?.failedArtItems?.size ?: 0)
                if (badgeNum > 0) {
                    Badge { Text(badgeNum.toString()) }
                }
            }
        ) {
            IconButton(
                onClick = onSettings,
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f))
            ) {
                Icon(Icons.Outlined.Tune, contentDescription = "视觉小说控制", tint = Color.White)
            }
        }
    }
}

@Composable
private fun VnDialogueBox(
    beat: NovelVnBeat,
    currentIndex: Int,
    total: Int,
    hasNextChapter: Boolean,
    hasPrevChapter: Boolean,
    hasMarks: Boolean,
    onSpeak: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        if (!beat.speaker.isNullOrBlank()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(start = 6.dp, bottom = 6.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFF2B354B).copy(alpha = 0.92f),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.22f))
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = beat.speaker,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        )
                        if (beat.face.isNotBlank()) {
                            Text(
                                text = beat.face,
                                color = Color(0xFF9EC5FF),
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = Color(0xFF121621).copy(alpha = 0.88f),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 92.dp, max = 210.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = beat.text,
                        color = Color(0xFFF3F5FA),
                        fontSize = 16.sp,
                        lineHeight = 25.sp
                    )
                }

                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        IconButton(onClick = onSpeak, modifier = Modifier.size(32.dp)) {
                            Icon(
                                Icons.AutoMirrored.Outlined.VolumeUp,
                                contentDescription = "朗读本句",
                                tint = Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        if (!hasMarks) {
                            Text(
                                text = "未整理章节（可点右上角开启或重整）",
                                color = Color(0xFFFFD580),
                                fontSize = 11.sp,
                                modifier = Modifier.clickable(onClick = onOpenSettings)
                            )
                        } else {
                            Text(
                                text = "${currentIndex + 1} / $total",
                                color = Color.White.copy(alpha = 0.62f),
                                fontSize = 11.sp
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(
                            onClick = onPrev,
                            enabled = currentIndex > 0 || hasPrevChapter,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                        ) {
                            Text("上一句", fontSize = 12.sp, color = Color.White.copy(alpha = 0.86f))
                        }
                        TextButton(
                            onClick = onNext,
                            enabled = currentIndex < total - 1 || hasNextChapter,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                        ) {
                            Text(
                                if (currentIndex >= total - 1 && hasNextChapter) "下一章" else "下一句",
                                fontSize = 12.sp,
                                color = Color(0xFF9EC5FF),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VnErrorBox(onRetry: () -> Unit, onExit: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF121621).copy(alpha = 0.9f),
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("本章正文暂时无法加载", color = Color.White, style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(onClick = onRetry) { Text("重试") }
                TextButton(onClick = onExit) { Text("返回正文阅读") }
            }
        }
    }
}

@Composable
private fun VnControlSheet(
    state: NovelVnUiState,
    settings: StageSettings,
    status: NovelStageStatus?,
    billingSummary: String,
    onRefreshArt: () -> Unit,
    onRetrySingleArt: (String, String, String?, String?) -> Unit,
    onRetryFailedArt: () -> Unit,
    onCancelArt: () -> Unit,
    onRetryMark: () -> Unit,
    onConfirmOutfit: (NovelPendingOutfit) -> Unit,
    onIgnoreOutfit: (NovelPendingOutfit) -> Unit,
    onBackgroundModeChange: (NovelArtMode) -> Unit,
    onSpriteModeChange: (NovelArtMode) -> Unit,
    onCgChange: (Boolean) -> Unit,
    onMarkingChange: (Boolean) -> Unit,
    onPregenerateChange: (Boolean) -> Unit,
    onBatchMark: (Int, Int, Boolean) -> Unit,
    onStopBatch: () -> Unit,
    onOpenAiServices: () -> Unit,
    onOpenImageGenSettings: () -> Unit,
    onPreviewImage: (String) -> Unit
) {
    var showBatchDialog by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("视觉小说控制面板", style = MaterialTheme.typography.titleMedium)

        // 待确认新服装变更（用户决定是否花额度生成）
        val outfits = status?.pendingOutfits.orEmpty()
        if (outfits.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("检测到角色更换了新服装（由你决定是否生成新立绘）", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    outfits.forEach { pending ->
                        val busy = state.handlingOutfitSignature == pending.signature
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surface)
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                "${pending.characterName}（第 ${pending.chapterIndex + 1} 章）",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(pending.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { onConfirmOutfit(pending) },
                                    enabled = state.handlingOutfitSignature == null,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                ) {
                                    Text(if (busy) "生成中…" else "生成新服装立绘", fontSize = 12.sp)
                                }
                                OutlinedButton(
                                    onClick = { onIgnoreOutfit(pending) },
                                    enabled = state.handlingOutfitSignature == null,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                ) {
                                    Text("沿用现有立绘", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 本章精细化出图进度、参数摘要与逐张重试面板
        com.mozhi.reader.feature.reader.NovelStageArtBoard(
            status = status,
            marking = settings.novelMarking,
            markingWorking = state.markingWorking,
            artWorking = state.artWorking,
            billingSummary = billingSummary,
            onRefreshArt = onRefreshArt,
            onRetrySingleArt = onRetrySingleArt,
            onRetryFailedArt = onRetryFailedArt,
            onCancelArt = onCancelArt,
            onRetryMark = onRetryMark,
            onOpenBatchDialog = { showBatchDialog = true },
            onBatchStop = onStopBatch,
            onOpenImageStudio = null,
            onOpenAiServices = onOpenAiServices,
            onOpenImageGenSettings = onOpenImageGenSettings,
            onPreviewImage = onPreviewImage
        )

        HorizontalDivider()
        Text("独立生图开关", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        VnArtModeRow("地点背景生成", settings.novelBackgroundMode, onBackgroundModeChange)
        VnArtModeRow("角色立绘生成", settings.novelSpriteMode, onSpriteModeChange)
        VnSwitchRow("章节 CG 生成", "挑出高光一幕生成并嵌进正文与图库", settings.novelCg, onCgChange)
        VnSwitchRow("自动整理章节", "进入新章或翻章时自动识别对白、地点与新服装", settings.novelMarking, onMarkingChange)
        VnSwitchRow("提前补画素材", "连同提前整理章节一起补齐缺失图片", settings.novelPregenerateArt, onPregenerateChange)

        HorizontalDivider()
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 16.dp)) {
            OutlinedButton(onClick = onOpenAiServices, modifier = Modifier.weight(1f)) {
                Text("AI 服务分配")
            }
            OutlinedButton(onClick = onOpenImageGenSettings, modifier = Modifier.weight(1f)) {
                Text("生图 API 设置")
            }
        }
    }

    if (showBatchDialog) {
        var fromText by remember { mutableStateOf("${state.chapterIndex + 1}") }
        var toText by remember { mutableStateOf("${minOf(state.chapters.size, state.chapterIndex + 5)}") }
        var withArt by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showBatchDialog = false },
            title = { Text("批量整理章节范围") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(fromText, { fromText = it.filter(Char::isDigit) }, label = { Text("起始章（1 起）") }, singleLine = true)
                    OutlinedTextField(toText, { toText = it.filter(Char::isDigit) }, label = { Text("结束章（共 ${state.chapters.size} 章）") }, singleLine = true)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = withArt, onCheckedChange = { withArt = it })
                        Text("同时补画已开启的素材开关")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val f = ((fromText.toIntOrNull() ?: 1) - 1).coerceIn(0, state.chapters.lastIndex.coerceAtLeast(0))
                    val t = ((toText.toIntOrNull() ?: (f + 1)) - 1).coerceIn(f, state.chapters.lastIndex.coerceAtLeast(0))
                    showBatchDialog = false
                    onBatchMark(f, t, withArt)
                }) { Text("开始") }
            },
            dismissButton = {
                TextButton(onClick = { showBatchDialog = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun VnArtModeRow(label: String, current: NovelArtMode, onSelect: (NovelArtMode) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            listOf(
                NovelArtMode.OFF to "关闭",
                NovelArtMode.VISUAL_NOVEL_ONLY to "仅视觉小说",
                NovelArtMode.ALWAYS to "始终生成"
            ).forEach { (mode, title) ->
                FilterChip(
                    selected = current == mode,
                    onClick = { onSelect(mode) },
                    label = { Text(title, fontSize = 11.sp) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun VnSwitchRow(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
