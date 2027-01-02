package com.mozhi.reader.feature.listen

import com.mozhi.reader.ui.components.MoReadBottomSheet
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.FastRewind
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.mozhi.reader.R
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import com.mozhi.reader.ai.listen.ListenEngine
import com.mozhi.reader.ai.listen.ListenPlaybackMode
import com.mozhi.reader.core.database.entity.BookEntity
import com.mozhi.reader.core.database.entity.ChapterEntity
import com.mozhi.reader.core.library.AudiobookChapterState
import com.mozhi.reader.core.library.AudiobookRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.speech.SleepTimerPlan
import com.mozhi.reader.core.speech.SleepTimerPlanner
import com.mozhi.reader.core.speech.SleepTimerState
import com.mozhi.reader.core.speech.TtsEngineMode
import com.mozhi.reader.ui.bookIdOrNull
import com.mozhi.reader.ui.components.MoReadButton
import com.mozhi.reader.ui.components.MoReadButtonStyle
import com.mozhi.reader.ui.components.SleepTimerSheet
import com.mozhi.reader.ui.theme.MoReadSpacing
import com.mozhi.reader.ui.theme.moReadMetrics
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class ListenPlayerViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val engine: ListenEngine,
    private val libraryRepository: LibraryRepository,
    private val audiobookRepository: AudiobookRepository
) : ViewModel() {
    val bookId = savedStateHandle.bookIdOrNull() ?: 0L
    val playbackMode = if (savedStateHandle.get<String>("source") == "produced") {
        ListenPlaybackMode.PRODUCED
    } else {
        ListenPlaybackMode.STANDARD
    }
    val listenState = engine.state
    val sleepTimer = engine.sleepTimer
    val book = libraryRepository.observeBook(bookId).stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        null
    )
    val chapters = libraryRepository.observeChapters(bookId).stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        emptyList()
    )

    init {
        viewModelScope.launch {
            if (bookId > 0 && !engine.isListening(bookId, playbackMode)) {
                libraryRepository.getBook(bookId)?.let { current ->
                    if (playbackMode == ListenPlaybackMode.PRODUCED) {
                        val ready = audiobookRepository.getChapters(bookId)
                            .filter { it.state == AudiobookChapterState.READY.name }
                            .map { it.chapterIndex }
                            .sorted()
                        val start = ready.firstOrNull { it >= current.lastReadChapterIndex }
                            ?: ready.firstOrNull()
                        if (start != null) engine.start(bookId, start, 0, playbackMode)
                    } else {
                        engine.start(
                            bookId,
                            current.lastReadChapterIndex,
                            current.lastReadCharOffset,
                            playbackMode
                        )
                    }
                }
            }
        }
    }

    fun toggle() = engine.toggle()
    fun stop() = engine.stop()
    fun previousSegment() = engine.prevSentence()
    fun nextSegment() = engine.nextSentence()
    fun previousChapter() = engine.prevChapter()
    fun nextChapter() = engine.nextChapter()
    fun selectChapter(chapterIndex: Int) = engine.seekTo(chapterIndex, 0)
    fun seek(fraction: Float) = engine.seekToChapterFraction(fraction)
    fun setSleepTimer(plan: SleepTimerPlan?) = engine.setSleepTimer(plan)
}

/**
 * 沉浸听书播放页。
 *
 * 满屏一张模糊封面当底（画到状态栏之上，不留白条），上面只放三件事：封面、
 * 在读什么、怎么控制。**不显示正文**——正文有阅读页，沉浸页要的是闭眼也能用。
 * 参数与定时收进玻璃胶囊 / 折叠面板，不占版面。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListenPlayerScreen(
    bookId: Long,
    onBack: () -> Unit,
    onOpenVoiceLibrary: () -> Unit,
    onOpenRoleAssignments: (Long) -> Unit,
    viewModel: ListenPlayerViewModel = hiltViewModel(),
    tuningViewModel: TtsTuningViewModel = hiltViewModel(),
    theaterViewModel: TheaterControlViewModel = hiltViewModel()
) {
    val listenState by viewModel.listenState.collectAsStateWithLifecycle()
    val sleepTimer by viewModel.sleepTimer.collectAsStateWithLifecycle()
    val book by viewModel.book.collectAsStateWithLifecycle()
    val chapters by viewModel.chapters.collectAsStateWithLifecycle()
    val tuningState by tuningViewModel.uiState.collectAsStateWithLifecycle()
    val theaterSettings by theaterViewModel.settings.collectAsStateWithLifecycle()
    val activeAmbientScene by theaterViewModel.activeAmbientScene.collectAsStateWithLifecycle()
    val ambientStatus by theaterViewModel.ambientStatus.collectAsStateWithLifecycle()
    val current = listenState?.takeIf { it.bookId == bookId }
    var showTimer by remember { mutableStateOf(false) }
    var showSpeed by remember { mutableStateOf(false) }
    var showChapters by remember { mutableStateOf(false) }
    var showAmbient by remember { mutableStateOf(false) }
    var showVoiceTone by remember { mutableStateOf(false) }
    var sliderValue by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(current?.chapterProgress, dragging) {
        if (!dragging) sliderValue = current?.chapterProgress ?: 0f
    }

    val coverFile = book?.coverPath?.takeIf { it.isNotBlank() }?.let(::File)?.takeIf(File::isFile)
    val playing = current?.isPlaying == true
    val palette = rememberListenPlayerPalette()

    // 沉浸底：夜间保持深墨氛围模糊封面；日间切为温润宣纸底 + 极淡柔光封面氛围幕。
    Box(Modifier.fillMaxSize().background(palette.backdropBase)) {
        if (coverFile != null) {
            AsyncImage(
                model = coverFile,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(46.dp)
                    .scale(1.18f)
                    .alpha(palette.coverBlurAlpha)
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(palette.scrimColors))
        )

        CompositionLocalProvider(LocalContentColor provides palette.ink) {
            com.mozhi.reader.ui.components.MoReadDetailLayout(centerSummary = true, header = {
                Box(Modifier.statusBarsPadding().padding(horizontal = 22.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GlassCircleButton(Icons.Outlined.ExpandMore, "收起播放页", palette, onBack)
                    Spacer(Modifier.weight(1f))
                    GlassPill(
                        icon = Icons.AutoMirrored.Outlined.MenuBook,
                        label = "目录",
                        palette = palette,
                        onClick = { showChapters = true }
                    )
                }

                }
            }, summary = {
                Column(Modifier.fillMaxWidth().padding(vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    CoverArtwork(book = book, playing = playing, palette = palette)
                }
            }) { split ->
            BoxWithConstraints(Modifier.fillMaxSize()) {
            val minViewportHeight = maxHeight
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = minViewportHeight)
                    .verticalScroll(rememberScrollState())
                    .then(if (split) Modifier else Modifier.statusBarsPadding())
                    .navigationBarsPadding()
                    .padding(horizontal = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = if (split) Arrangement.Center else Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // ── 顶栏：收起 + 目录；避免与左上角返回正文的入口重复。
                    if (!split) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GlassCircleButton(Icons.Outlined.ExpandMore, "收起播放页", palette, onBack)
                            Spacer(Modifier.weight(1f))
                            GlassPill(
                                icon = Icons.AutoMirrored.Outlined.MenuBook,
                                label = "目录",
                                palette = palette,
                                onClick = { showChapters = true }
                            )
                        }
                    }
                    Spacer(Modifier.height(if (split) 0.dp else 14.dp))

                    if (!split) CoverArtwork(book = book, playing = playing, palette = palette)

                    Spacer(Modifier.height(14.dp))

                Text(
                    text = current?.chapterTitle?.takeIf { it.isNotBlank() } ?: "正在准备听书",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.ink,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = buildString {
                        append(current?.bookTitle ?: book?.title.orEmpty())
                        current?.let { append(" · 第 ${it.chapterIndex + 1}/${it.chapterCount} 章") }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Surface(
                    shape = CircleShape,
                    color = if (viewModel.playbackMode == ListenPlaybackMode.PRODUCED) {
                        palette.producedBadgeBg
                    } else {
                        palette.glassBg
                    },
                    border = BorderStroke(
                        1.dp,
                        if (viewModel.playbackMode == ListenPlaybackMode.PRODUCED) {
                            palette.producedBadgeBorder
                        } else {
                            palette.glassBorder
                        }
                    ),
                    contentColor = if (viewModel.playbackMode == ListenPlaybackMode.PRODUCED) {
                        palette.producedBadgeText
                    } else {
                        palette.ink.copy(alpha = 0.78f)
                    },
                    modifier = Modifier.padding(top = 12.dp)
                ) {
                    Text(
                        text = if (viewModel.playbackMode == ListenPlaybackMode.PRODUCED) {
                            "多角色成品 · 仅播放已制作章节"
                        } else {
                            "普通听书 · ${current?.engineMode?.label() ?: "TTS"}"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }

                // 成品模式：额外显示当前说话角色和角色色。
                AnimatedVisibility(
                    visible = current?.scripted == true,
                    enter = fadeIn(tween(180)),
                    exit = fadeOut(tween(140))
                ) {
                    val roleColor = current?.currentRoleColor.toRoleColor(palette.roleFallback)
                    Surface(
                        shape = CircleShape,
                        color = roleColor.copy(alpha = if (palette.isDark) 0.18f else 0.12f),
                        border = BorderStroke(1.dp, roleColor.copy(alpha = if (palette.isDark) 0.55f else 0.42f)),
                        contentColor = roleColor,
                        modifier = Modifier.padding(top = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Outlined.RecordVoiceOver,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = current?.currentRoleName ?: "旁白",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1
                            )
                        }
                    }
                }
                }

                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {

                // ── 本章进度
                Slider(
                    value = sliderValue.coerceIn(0f, 1f),
                    onValueChange = { dragging = true; sliderValue = it },
                    onValueChangeFinished = { dragging = false; viewModel.seek(sliderValue) },
                    colors = SliderDefaults.colors(
                        thumbColor = palette.sliderActive,
                        activeTrackColor = palette.sliderActive,
                        inactiveTrackColor = palette.sliderInactive
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "本章 ${(sliderValue * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.inkMuted
                    )
                    Text(
                        text = current?.status ?: if (playing) "正在朗读" else "已暂停",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 190.dp)
                    )
                }

                Spacer(Modifier.height(8.dp))

                // ── 五键传输控制
                ListenTransportControls(
                    playing = playing,
                    onPreviousChapter = viewModel::previousChapter,
                    onPreviousSegment = viewModel::previousSegment,
                    onToggle = viewModel::toggle,
                    onNextSegment = viewModel::nextSegment,
                    onNextChapter = viewModel::nextChapter,
                    palette = palette
                )

                Spacer(Modifier.height(10.dp))

                // ── 演播风格双态切换（自然 / 剧场）+ 人声听感 + 本地氛围音轨单行入口
                TheaterListenBottomRows(
                    settings = theaterSettings,
                    activeAmbientScene = activeAmbientScene,
                    onStyleChange = theaterViewModel::setNarrationStyle,
                    onOpenAmbient = { showAmbient = true },
                    onOpenVoiceTone = { showVoiceTone = true }
                )

                Spacer(Modifier.height(8.dp))

                // ── 快捷胶囊排：倍速 / 定时 / 多角色（底部留足呼吸边距，避开手势条）
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GlassPill(
                        icon = Icons.Outlined.Speed,
                        label = "${currentSpeed(tuningState.settings)}×",
                        palette = palette,
                        onClick = { showSpeed = true }
                    )
                    GlassPill(
                        icon = Icons.Outlined.Bedtime,
                        label = sleepTimer?.let(SleepTimerPlanner::label) ?: "定时",
                        highlighted = sleepTimer != null,
                        palette = palette,
                        onClick = { showTimer = true }
                    )
                    GlassPill(
                        icon = Icons.Outlined.RecordVoiceOver,
                        label = current?.currentRoleName ?: "多角色",
                        highlighted = current?.currentRoleName != null,
                        palette = palette,
                        onClick = {
                            viewModel.stop()
                            onOpenRoleAssignments(bookId)
                        }
                    )
                }
                }
            }
            }
            }
        }
    }

    if (showTimer) {
        SleepTimerSheet(
            current = sleepTimer,
            onDismiss = { showTimer = false },
            onSelect = viewModel::setSleepTimer
        )
    }
    if (showSpeed) {
        MoReadBottomSheet(
            onDismissRequest = { showSpeed = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            ListenSpeedSheet(
                settings = tuningState.settings,
                onEngineChange = tuningViewModel::setEngineMode,
                onSystemRateChange = tuningViewModel::setSystemRate,
                onAiSpeedChange = tuningViewModel::setAiSpeed,
                onOpenVoiceLibrary = onOpenVoiceLibrary
            )
        }
    }
    if (showChapters) {
        MoReadBottomSheet(
            onDismissRequest = { showChapters = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            ListenChapterSheet(
                chapters = chapters,
                currentChapterIndex = current?.chapterIndex,
                onChapterClick = { chapterIndex ->
                    viewModel.selectChapter(chapterIndex)
                    showChapters = false
                }
            )
        }
    }
    if (showVoiceTone) {
        TheaterVoiceEnhancementSheet(
            settings = theaterSettings,
            onDismiss = { showVoiceTone = false },
            onSelectProfile = theaterViewModel::setVoiceProfile,
            onToggleLoudnessLeveling = theaterViewModel::setVoiceLoudnessLeveling,
            onSaveTagBlocklist = theaterViewModel::setTtsTagBlocklist
        )
    }
    if (showAmbient) {
        val context = androidx.compose.ui.platform.LocalContext.current
        TheaterAmbientSheet(
            settings = theaterSettings,
            statusMessage = ambientStatus,
            onDismiss = { showAmbient = false },
            onSelectScene = theaterViewModel::setAmbientScene,
            onSelectVolumePercent = theaterViewModel::setAmbientVolumePercent,
            onToggleAutoSwitch = theaterViewModel::setAmbientAutoSwitch,
            onImportLocalAudio = { uri ->
                theaterViewModel.importLocalAmbient(
                    uri = uri,
                    successFormat = { name -> context.getString(R.string.theater_ambient_import_local_done, name) },
                    failureFormat = { err -> context.getString(R.string.theater_ambient_import_local_failed, err) }
                )
            }
        )
    }
}

/** 大封面：播放时缓慢呼吸；无封面时退化成一枚声波纹章。 */
@Composable
private fun CoverArtwork(
    book: BookEntity?,
    playing: Boolean,
    palette: ListenPlayerPalette
) {
    val transition = rememberInfiniteTransition(label = "listen-cover")
    val breath by transition.animateFloat(
        initialValue = 1f,
        targetValue = if (playing) 1.028f else 1f,
        animationSpec = infiniteRepeatable(tween(3_200), repeatMode = RepeatMode.Reverse),
        label = "listen-cover-breath"
    )
    val settle by animateFloatAsState(
        targetValue = if (playing) 1f else 0.94f,
        animationSpec = tween(420),
        label = "listen-cover-settle"
    )
    val cover = book?.coverPath?.takeIf { it.isNotBlank() }?.let(::File)?.takeIf(File::isFile)
    Surface(
        shape = RoundedCornerShape(26.dp),
        color = palette.coverPlaceholderBg,
        border = BorderStroke(1.dp, palette.coverPlaceholderBorder),
        shadowElevation = if (palette.isDark) 0.dp else 4.dp,
        modifier = Modifier
            .fillMaxWidth(0.48f)
            .heightIn(max = 248.dp)
            .aspectRatio(0.72f)
            .scale(breath * settle)
    ) {
        if (cover != null) {
            AsyncImage(
                model = cover,
                contentDescription = book.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Outlined.GraphicEq,
                    contentDescription = null,
                    tint = palette.coverPlaceholderTint,
                    modifier = Modifier.size(64.dp)
                )
            }
        }
    }
}

@Composable
internal fun ListenTransportControls(
    playing: Boolean,
    onPreviousChapter: () -> Unit,
    onPreviousSegment: () -> Unit,
    onToggle: () -> Unit,
    onNextSegment: () -> Unit,
    onNextChapter: () -> Unit,
    palette: ListenPlayerPalette = rememberListenPlayerPalette()
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TransportButton(Icons.Outlined.SkipPrevious, "上一章", palette, onPreviousChapter, Modifier.weight(1f))
        MoReadButton("上一段", onPreviousSegment, Modifier.weight(1f),
            style = MoReadButtonStyle.Tonal, icon = Icons.Outlined.FastRewind, iconOnly = true,
            colors = listenTransportButtonColors(palette, primary = false), iconSize = 30.dp)
        MoReadButton(if (playing) "暂停" else "播放", onToggle,
            Modifier.size(moReadMetrics().buttonHeight + MoReadSpacing.xxl),
            icon = if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, iconOnly = true,
            colors = listenTransportButtonColors(palette, primary = true), iconSize = 34.dp)
        MoReadButton("下一段", onNextSegment, Modifier.weight(1f),
            style = MoReadButtonStyle.Tonal, icon = Icons.Outlined.FastForward, iconOnly = true,
            colors = listenTransportButtonColors(palette, primary = false), iconSize = 30.dp)
        TransportButton(Icons.Outlined.SkipNext, "下一章", palette, onNextChapter, Modifier.weight(1f))
    }
}

@Composable
private fun TransportButton(
    icon: ImageVector,
    description: String,
    palette: ListenPlayerPalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = Color.Transparent,
        contentColor = palette.secondaryButtonContent,
        modifier = modifier.height(moReadMetrics().buttonHeight)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = description, modifier = Modifier.size(26.dp))
        }
    }
}

@Composable
private fun GlassCircleButton(
    icon: ImageVector,
    description: String,
    palette: ListenPlayerPalette,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = palette.glassBg,
        border = BorderStroke(1.dp, palette.glassBorder),
        contentColor = palette.ink,
        modifier = Modifier.size(40.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = description, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun GlassPill(
    icon: ImageVector,
    label: String,
    palette: ListenPlayerPalette,
    highlighted: Boolean = false,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (highlighted) palette.glassBgActive else palette.glassBg,
        border = BorderStroke(
            1.dp,
            if (highlighted) palette.glassBorderActive else palette.glassBorder
        ),
        contentColor = palette.ink
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun currentSpeed(settings: com.mozhi.reader.core.speech.TtsSettings): String =
    "%.1f".format(
        if (settings.engineMode == com.mozhi.reader.core.speech.TtsEngineMode.SYSTEM) {
            settings.systemRate
        } else {
            settings.aiSpeed
        }
    )

private fun String?.toRoleColor(fallback: Color): Color =
    runCatching { Color(android.graphics.Color.parseColor(this)) }.getOrDefault(fallback)

private fun com.mozhi.reader.core.speech.TtsEngineMode.label(): String = when (this) {
    com.mozhi.reader.core.speech.TtsEngineMode.SYSTEM -> "系统 TTS"
    com.mozhi.reader.core.speech.TtsEngineMode.AI -> "AI TTS"
}
