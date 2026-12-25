package com.mozhi.reader.feature.reader.stage
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import com.mozhi.reader.core.datastore.StageTextReveal
import com.mozhi.reader.core.datastore.StageLayoutMode
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.MusicOff
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mozhi.reader.R
import com.mozhi.reader.core.datastore.ReaderKeyAction
import com.mozhi.reader.core.datastore.ReaderSettings
import com.mozhi.reader.core.datastore.StageSettings
import com.mozhi.reader.core.i18n.resolve
import com.mozhi.reader.core.stage.BeatEnter
import com.mozhi.reader.core.stage.BeatKind
import com.mozhi.reader.core.stage.RevealSchedule
import com.mozhi.reader.core.stage.ScreenEffect
import com.mozhi.reader.core.stage.StageBeat
import com.mozhi.reader.core.stage.StageAtmosphere
import com.mozhi.reader.core.stage.StageEffectBudget
import com.mozhi.reader.core.stage.StageFigure
import com.mozhi.reader.core.stage.StagePresentation
import com.mozhi.reader.core.stage.StageReveal
import com.mozhi.reader.core.stage.sound.StageSoundCue
import com.mozhi.reader.feature.reader.ReaderHardwareKeyDispatcher
import com.mozhi.reader.feature.reader.ReaderLocateRequest
import com.mozhi.reader.feature.reader.ReaderSelectionMediaViewModel
import com.mozhi.reader.feature.reader.SelectionMediaEvent
import com.mozhi.reader.feature.reader.SelectionMediaUiState
import com.mozhi.reader.feature.reader.readerPalette
import com.mozhi.reader.ui.theme.MoReadSpacing
import com.mozhi.reader.ui.theme.isDarkTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
/** 全屏演出时工具栏呼出后，多久不碰就自己淡出。 */
private const val CHROME_HIDE_MILLIS = 3_000L
/** 舞台上的临时状态：自动、快进、弹层、提示与下一拍的出场方式。都不落盘。 */
@Stable
private class StageControls {
    var auto by mutableStateOf(false)
    var skipping by mutableStateOf(false)
    var backlogOpen by mutableStateOf(false)
    var catalogOpen by mutableStateOf(false)
    var settingsOpen by mutableStateOf(false)
    var imageOpen by mutableStateOf(false)
    /** 已出过图的这一屏；同一屏再点「生图」直接复看，不重复付费。 */
    var imageScreenKey by mutableStateOf<String?>(null)
    /** 当前这一镜的拍范围，供底栏「生图」取这一屏的原文。 */
    var imageFirst by mutableIntStateOf(-1)
    var imageLast by mutableIntStateOf(-1)
    var toast by mutableStateOf<String?>(null)
    /** 下一拍是否直接整句出现：后退、回看跳转、快进时为真。 */
    var nextInstant by mutableStateOf(false)
    /** 最近一次换拍的方向：1 向前、-1 向后。黑场和插图拍据此决定自动跨过的方向。 */
    var direction by mutableIntStateOf(1)
    /** 全屏演出时顶栏、底栏是否呼出；不是全屏时始终显示。 */
    var chromeShown by mutableStateOf(true)
    /** 每碰一次工具栏加一，重新开始淡出计时。 */
    var chromeTouch by mutableIntStateOf(0)
    /** 本次进入演出已经提示过「上滑呼出工具栏」。 */
    var chromeHinted by mutableStateOf(false)
    /** 本次进入演出是否已经收起过手势引导。 */
    var guideOpen by mutableStateOf(false)
}
/**
 * 演出模式：一屏一拍，点一下走一拍。屏幕上的字逐字来自原文，效果只是场记里的元数据。
 * 退出时把当前拍的原文范围交给 [onExit]，阅读页据此定位并短亮。
 */
@Composable
fun StageScreen(
    onExit: (ReaderLocateRequest?) -> Unit,
    onOpenAudiobookRoles: (Long, String) -> Unit = { _, _ -> },
    onOpenIllustrationCenter: (Long, String) -> Unit = { _, _ -> },
    viewModel: StageViewModel = hiltViewModel(),
    /** 复用阅读页的点句朗读：按「这句话是谁说的」解析音色、合成并播放。 */
    speechViewModel: ReaderSelectionMediaViewModel = hiltViewModel(),
    theaterViewModel: com.mozhi.reader.feature.listen.TheaterControlViewModel = hiltViewModel()
) {
    val theaterSettings by theaterViewModel.settings.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val speechState by speechViewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.stageSettings.collectAsStateWithLifecycle()
    val readerSettings by viewModel.readerSettings.collectAsStateWithLifecycle()
    val ttsSettings by viewModel.ttsSettings.collectAsStateWithLifecycle()
    val portraits by viewModel.portraits.collectAsStateWithLifecycle()
    val palette = stagePalette(settings.theme, readerPalette(readerSettings, isDarkTheme()))
    val fonts = rememberStageFonts(readerSettings, settings.typeface, settings.brush)
    val context = LocalContext.current
    // 演出是一屏一拍地看下去：自动播放时息屏会把节奏打断，所以演出期间保持亮屏，退出即还回系统。
    val activity = context.findStageActivity()
    DisposableEffect(activity) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    val reduceMotion = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val controls = remember { StageControls() }
    val sound = rememberStageSound()
    val voice = rememberStageVoice()
    val speechSession = rememberStageSpeechSession(voice, viewModel, speechViewModel)
    val speakingKey = remember(speechState.tapSpeak, speechState.isWorking, speechState.isPlaying) {
        speechState.tapSpeak?.takeIf { speechState.isWorking || speechState.isPlaying }
            ?.let { stageSpeakingKey(it.speaker, it.text) }
    }
    LaunchedEffect(speechViewModel, context) {
        speechViewModel.events.collect { event ->
            when (event) {
                is SelectionMediaEvent.Message -> controls.toast = event.text.resolve(context)
            }
        }
    }
    // 面板收起后图才画完：给一句提示，读者知道去哪再看。
    var imageWasWorking by remember { mutableStateOf(false) }
    LaunchedEffect(speechState.isImageWorking, speechState.imagePath, controls.imageOpen) {
        if (imageWasWorking && !speechState.isImageWorking && !controls.imageOpen && speechState.imagePath != null) {
            controls.toast = context.getString(R.string.stage_image_ready)
        }
        imageWasWorking = speechState.isImageWorking
    }
    val exit: () -> Unit = {
        controls.auto = false; controls.skipping = false; speechSession.stopAll(clearFollow = true)
        viewModel.flushProgress(); onExit(viewModel.exitRequest())
    }
    /** 舞台生图：按当前这一镜的原文取词，先停朗读免得叠音。 */
    val stageScope = rememberCoroutineScope()
    val generateStageImage: (Int, Int) -> Unit = generateImage@ { first, last ->
        controls.auto = false
        controls.skipping = false
        val source = viewModel.imageSource(first, last)
        if (source == null) {
            controls.toast = context.getString(R.string.stage_image_empty)
            return@generateImage
        }
        speechSession.stopAll(clearFollow = true)
        // 同一屏已经画过就直接复看，不必为同一段原文再付一次生成费用。
        val screenKey = "${source.chapterIndex}:${source.charOffset}:${source.selection.hashCode()}"
        // 同一屏正在画：只把面板打开看进度，不能重开一次请求再付一次费用。
        if (speechState.isImageWorking && controls.imageScreenKey == screenKey) {
            controls.imageOpen = true
            return@generateImage
        }
        if (speechState.imagePath != null && controls.imageScreenKey == screenKey) {
            controls.imageOpen = true
            return@generateImage
        }
        stageScope.launch {
            if (!speechViewModel.imageBackendReady()) {
                controls.toast = context.getString(R.string.stage_image_unavailable)
                return@launch
            }
            controls.imageScreenKey = screenKey
            speechViewModel.generateImage(
                bookId = source.bookId,
                bookTitle = source.bookTitle,
                chapterTitle = source.chapterTitle,
                chapterIndex = source.chapterIndex,
                charOffset = source.charOffset,
                textAnchorJson = source.textAnchorJson,
                selection = source.selection,
                contextText = source.contextText
            )
            // 确认后端可用后才开面板，免得没有配置时只剩一个空白框。
            controls.imageOpen = true
        }
    }
    StageSystemBars()
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.onResumed()
                Lifecycle.Event.ON_PAUSE -> { controls.auto = false; controls.skipping = false; speechSession.stopAll(clearFollow = true); viewModel.onPaused() }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) viewModel.onResumed()
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer); viewModel.onPaused(); speechSession.stopAll(clearFollow = true) }
    }
    BackHandler {
        when {
            controls.guideOpen -> { controls.guideOpen = false; viewModel.updateSettings { it.copy(guideSeen = true) } }
            speechSession.voiceCatalog != null -> speechSession.voiceCatalog = null
            speechSession.tuneRoles != null -> speechSession.tuneRoles = null
            controls.backlogOpen -> controls.backlogOpen = false
            controls.catalogOpen -> controls.catalogOpen = false
            controls.settingsOpen -> controls.settingsOpen = false
            controls.imageOpen -> {
                controls.imageOpen = false
                // 只收起面板，保留这一屏的结果：再点「生图」可直接复看，不重复付费。
            }
            else -> exit()
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(palette.background)
            .drawBehind { drawRect(palette.backdrop) }
    ) {
        val chapter = state.chapter
        if (chapter == null) {
            StageLoading(state.failed, palette, exit)
        } else {
            val soundOn = stringResource(R.string.stage_sound_on)
            val soundOff = stringResource(R.string.stage_sound_off)
            androidx.compose.runtime.CompositionLocalProvider(
                LocalStagePortraits provides if (settings.showPortraits) portraits else emptyMap()
            ) {
                StageCharacterHost(viewModel, palette, onOpen = { controls.auto = false; controls.skipping = false; speechSession.stopAll(clearFollow = true) },
                    onOpenAudiobookRoles = onOpenAudiobookRoles, onOpenIllustrationCenter = onOpenIllustrationCenter) {
                StageStage(
                    chapter, state, settings, readerSettings, palette, fonts, reduceMotion, controls, viewModel, exit,
                    onToggleSound = {
                        val next = !settings.sound
                        viewModel.updateSettings { it.copy(sound = next) }
                        controls.toast = if (next) soundOn else soundOff
                    },
                    onThunder = { delayMillis -> sound.thunder(delayMillis) }, onTitleImpact = { sound.cue(StageSoundCue.INK_DROP) },
                    onCue = sound::cue, voice = voice, speechState = speechState, speakingKey = speakingKey,
                    onGenerateImage = generateStageImage, onRerollImage = speechViewModel::rerollImage, onRewrite = speechViewModel::previewImagePrompt,
                    onCancelImage = speechViewModel::cancelOperation, onKeepImage = speechViewModel::keepCurrentImage,
                    onRetryImage = speechViewModel::retryImage, onRegenerateImage = speechViewModel::regenerateImage,
                    onSpeak = { beat -> speechSession.toggleSpeak(beat, chapter.index, speakingKey) { controls.auto = false; speechSession.liveFollowActive = false } },
                    speechSession = speechSession, speechViewModel = speechViewModel, ttsSettings = ttsSettings,
                    onOpenAudiobookRoles = { onOpenAudiobookRoles(viewModel.bookId, "") },
                    narrationStyle = theaterSettings.narrationStyle, onNarrationStyleChange = theaterViewModel::setNarrationStyle,
                    customAudioName = theaterSettings.ambientCustomAudioName,
                    onImportLocalAmbient = { uri -> theaterViewModel.importLocalAmbient(uri,
                        { n -> context.getString(R.string.theater_ambient_import_local_done, n).also { controls.toast = it } },
                        { e -> context.getString(R.string.theater_ambient_import_local_failed, e).also { controls.toast = it } }) }
                )
            }
            }
            StageSoundBinding(sound, settings, chapter, state.index, shouldDuckStageAmbience(voice.isPlaying, speakingKey != null || speechState.isPlaying), theaterSettings.ambientCustomAudioPath)
        }
        StageLightsUp()
    }
}
@Composable
private fun StageLoading(failed: Boolean, palette: StagePalette, onExit: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (failed) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.stage_load_failed), color = palette.inkSoft, fontSize = 14.sp)
                Spacer(Modifier.height(MoReadSpacing.m))
                TextButton(onClick = onExit) { Text(stringResource(R.string.stage_back_to_reading), color = palette.accent) }
            }
        } else {
            // 本地书秒开是常态：只有真慢时才转圈。
            var showSpinner by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) { delay(450); showSpinner = true }
            if (showSpinner) CircularProgressIndicator(color = palette.accent, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
        }
    }
}
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BoxScope.StageStage(
    chapter: StageChapter,
    state: StageUiState,
    settings: StageSettings,
    readerSettings: ReaderSettings,
    palette: StagePalette,
    baseFonts: StageFonts,
    reduceMotion: Boolean,
    controls: StageControls,
    viewModel: StageViewModel,
    exit: () -> Unit,
    onToggleSound: () -> Unit = {},
    onThunder: (Long) -> Unit = {},
    onTitleImpact: () -> Unit = {},
    onCue: (StageSoundCue) -> Unit = {},
    voice: StageVoiceController? = null,
    speechState: SelectionMediaUiState = SelectionMediaUiState(),
    speakingKey: String? = null,
    onGenerateImage: (Int, Int) -> Unit = { _, _ -> },
    onRerollImage: (String, String, Boolean, Float?) -> Unit = { _, _, _, _ -> },
    onRewrite: suspend (String, String) -> String = { prompt, _ -> prompt },
    onCancelImage: () -> Unit = {}, onKeepImage: () -> Unit = {},
    onRetryImage: () -> Unit = {}, onRegenerateImage: () -> Unit = {},
    onSpeak: (StageBeat) -> Unit = {},
    speechSession: StageSpeechSession? = null,
    speechViewModel: ReaderSelectionMediaViewModel? = null,
    ttsSettings: com.mozhi.reader.core.speech.TtsSettings? = null,
    onOpenAudiobookRoles: (() -> Unit)? = null,
    narrationStyle: com.mozhi.reader.core.speech.NarrationStyle? = null,
    onNarrationStyleChange: ((com.mozhi.reader.core.speech.NarrationStyle) -> Unit)? = null,
    customAudioName: String = "", onImportLocalAmbient: ((android.net.Uri) -> Unit)? = null
) {
    val bookFonts = rememberBookFonts(chapter.fonts)
    val fonts = remember(baseFonts, bookFonts) { baseFonts.copy(book = bookFonts) }
    val beats = chapter.beats
    val presentations = remember(chapter.script, settings.intensity, reduceMotion, settings.bookStyles) {
        val all = StageEffectBudget.apply(beats, settings.intensity, reduceMotion)
        // 关掉「沿用书内样式」时，行内的书内字色与字体也一并不用，不只是整拍的。
        if (settings.bookStyles) all else all.map { p -> p.copy(spans = p.spans.filter { it.ink == null }) }
    }
    val index = state.index
    val beat = beats.getOrNull(index)
    val presentation = presentations.getOrNull(index)
    val beatKey = "${state.chapterGeneration}:$index"
    val names = remember(chapter.script) { chapter.script.names.toSet() }
    val imageEmptyText = stringResource(R.string.stage_image_empty)
    // —— 揭示时钟：每拍一个；后退、跳转、快进时直接整句出现 ——
    val instant = remember(beatKey) { controls.nextInstant || controls.skipping }
    val schedule = remember(beatKey, settings.typingSpeed, settings.textReveal) {
        revealSchedule(beat, presentation, settings, instant || reduceMotion)
    }
    val clock = remember(beatKey) { StageRevealClock(schedule, instant) }
    var revealed by remember(beatKey) { mutableStateOf(instant) }
    LaunchedEffect(beatKey) {
        controls.nextInstant = false
        withTimeoutOrNull(schedule.totalMillis.toLong()) { snapshotFlow { clock.finished }.first { it } }
        clock.finished = true
        revealed = true
        if (beat != null) viewModel.onBeatRevealed(index)
    }
    val isRevealed by rememberUpdatedState(revealed)
    val advance: () -> Unit = {
        controls.direction = 1
        if (!isRevealed) {
            clock.finished = true
            revealed = true
        } else {
            viewModel.next()
        }
    }
    val goBack: () -> Unit = {
        controls.auto = false; controls.skipping = false; speechSession?.stopAll(clearFollow = true)
        if (index > 0 || chapter.index > 0) { controls.direction = -1; controls.nextInstant = true; viewModel.previous() }
    }
    // 刚打开全屏或刚呼出时先露一下工具栏，几秒不碰就淡出；弹层开着时不收。
    // 第一次收起时轻提示一次怎么叫回来，免得读者以为按钮没了。
    val chromeHint = stringResource(R.string.stage_fullscreen_toast)
    LaunchedEffect(settings.fullscreen) { controls.chromeShown = true }
    // 第一次进演出：把几个手势一次说清，看过就不再打扰。
    LaunchedEffect(Unit) { if (!settings.guideSeen) controls.guideOpen = true }
    LaunchedEffect(settings.fullscreen, controls.chromeShown, controls.chromeTouch, controls.backlogOpen, controls.catalogOpen, controls.settingsOpen, controls.imageOpen, controls.auto) {
        if (settings.fullscreen && controls.chromeShown && !controls.backlogOpen && !controls.catalogOpen && !controls.settingsOpen && !controls.imageOpen) {
            delay(CHROME_HIDE_MILLIS)
            controls.chromeShown = false
            if (!controls.chromeHinted) {
                controls.chromeHinted = true
                controls.toast = chromeHint
            }
        }
    }
    val chromeAlpha by animateFloatAsState(if (!settings.fullscreen || controls.chromeShown) 1f else 0f, tween(260), label = "stage-chrome")
    // —— 屏幕效果 ——
    val effect = presentation?.screen.takeIf { !instant }
    val dim by animateFloatAsState(if (presentation?.screen == ScreenEffect.DIM) palette.dimScrim else 0f, tween(800), label = "dim")
    val vignette by animateFloatAsState(if (presentation?.screen == ScreenEffect.VIGNETTE) 1f else 0f, tween(900), label = "vignette")
    val shake = remember { Animatable(1f) }
    val heartbeat = remember { Animatable(1f) }
    val flash = remember { Animatable(0f) }
    // 场景分隔的化开转场：0→1 墨洇开盖满，1→2 淡去露出下一场。
    val wipe = remember { Animatable(0f) }
    LaunchedEffect(beatKey) {
        if (!instant) when {
            effect == ScreenEffect.SHAKE -> onCue(StageSoundCue.IMPACT)
            effect == ScreenEffect.HEARTBEAT -> onCue(StageSoundCue.HEARTBEAT)
            beat?.kind == BeatKind.SYSTEM -> onCue(StageSoundCue.CHIME)
        }
        when (effect) {
            ScreenEffect.SHAKE -> if (beat?.kind == BeatKind.SFX) {
                // 拟声：每个拟声字砸下时轻震一下。
                schedule.clusters.forEachIndexed { i, range ->
                    if (beat.text.substring(range.first, range.last + 1).any { it.isLetter() }) launch {
                        delay(schedule.startMillis[i] + 120L)
                        shake.snapTo(0f)
                        shake.animateTo(1f, tween(220))
                    }
                }
            } else {
                shake.snapTo(0f)
                shake.animateTo(1f, tween(380))
            }
            ScreenEffect.HEARTBEAT -> {
                heartbeat.snapTo(0f)
                heartbeat.animateTo(1f, tween(2_200))
            }
            ScreenEffect.FLASH -> {
                flash.snapTo(0.85f)
                flash.animateTo(0f, tween(500))
            }
            else -> Unit
        }
    }
    // 雷雨：隔一阵闪一下电，闪电之后才滚过雷声（远近不同，间隔也不同）。
    val storm = StageAtmosphere.sceneAt(chapter.script.scenes, index)?.weather == com.mozhi.reader.core.stage.StageWeatherCue.STORM && !reduceMotion && settings.intensity != com.mozhi.reader.core.stage.StageIntensity.RESTRAINED
    LaunchedEffect(storm) {
        if (!storm) return@LaunchedEffect
        var n = 0
        while (true) {
            delay(5_000L + (StageNoise.hash(n, 501) * 9_000).toLong())
            flash.snapTo(0.42f)
            flash.animateTo(0f, tween(140))
            delay(70)
            flash.snapTo(0.6f)
            flash.animateTo(0f, tween(520))
            onThunder(400L + (StageNoise.hash(n, 502) * 1_400).toLong())
            n++
        }
    }
    // 场景分隔与暂不显示的插图拍：顺着换拍方向自动跨过；向前时先化开一下。
    // 黑场在切到下一拍后由下一拍负责淡出：切拍会取消本拍的协程，不能在这里等淡出。
    LaunchedEffect(beatKey) {
        val kind = beat?.kind
        if (beat?.isSkipped() != true) {
            if (wipe.value > 0f) {
                if (wipe.value < 1f) wipe.snapTo(1f)
                wipe.animateTo(2f, tween(760, easing = InkEasing))
                wipe.snapTo(0f)
            }
            return@LaunchedEffect
        }
        if (controls.direction < 0) {
            controls.nextInstant = true
            viewModel.previous()
            return@LaunchedEffect
        }
        if (kind == BeatKind.BREAK && !instant) {
            wipe.snapTo(0f)
            wipe.animateTo(1f, tween(if (reduceMotion) 200 else 640, easing = InkEasing))
            delay(if (chapter.script.breakArt != null) 520 else 160)
            controls.nextInstant = false
            viewModel.next()
        } else {
            controls.nextInstant = instant
            viewModel.next()
        }
    }
    // 成品配音优先（不重复扣费）；连读或自动+配音跟读无成品时实时合成并预加载后两拍。
    val speechBlocked = controls.backlogOpen || controls.catalogOpen || controls.settingsOpen || controls.imageOpen || controls.guideOpen || (speechSession?.modalOpen == true)
    val (voiceDone, hasVoice) = if (speechSession != null && voice != null && speechViewModel != null) {
        rememberStageVoiceDone(speechSession, voice, chapter, beat, index, beatKey, settings, controls.auto, controls.skipping, speechBlocked, speechState, viewModel, speechViewModel)
    } else true to false
    val skipStopped = stringResource(R.string.stage_skip_stopped)
    val nextChapterToast = stringResource(R.string.stage_next_chapter_toast)
    val followActive = controls.auto || (speechSession?.liveFollowActive == true)
    LaunchedEffect(beatKey, followActive, revealed, voiceDone, speechBlocked) {
        if (!shouldStageAutoAdvance(followActive, revealed, voiceDone, speechBlocked)) return@LaunchedEffect
        if (beat == null) {
            delay(2_000)
            if (!controls.auto && speechSession?.liveFollowActive != true) return@LaunchedEffect
            if (viewModel.hasNextChapter) { controls.toast = nextChapterToast; viewModel.nextChapter() }
            else { controls.auto = false; speechSession?.liveFollowActive = false }
        } else if (!beat.isSkipped()) {
            delay(if (hasVoice) STAGE_VOICE_TAIL_PAUSE_MS else StageReveal.autoHoldMillis(beat, settings.autoSpeed))
            if (!controls.auto && speechSession?.liveFollowActive != true) return@LaunchedEffect
            controls.direction = 1; viewModel.next()
        }
    }
    // 快进：只快进到读过的地方，未读处停下。
    LaunchedEffect(controls.skipping, beatKey) {
        if (!controls.skipping) return@LaunchedEffect
        if (beat != null && index < state.skipLimit) {
            delay(90)
            if (!controls.skipping) return@LaunchedEffect
            controls.direction = 1
            controls.nextInstant = true
            viewModel.next()
        } else {
            controls.skipping = false
            controls.toast = skipStopped
        }
    }
    LaunchedEffect(controls.toast) { if (controls.toast != null) { delay(1_800); controls.toast = null } }
    val single = settings.layout == StageLayoutMode.SINGLE
    val typography = remember(readerSettings.fontScale, readerSettings.lineHeight, readerSettings.paragraphSpacingEm, readerSettings.firstLineIndentEm, readerSettings.letterSpacingEm) {
        stageTypography(readerSettings)
    }
    val ghost = if (single && settings.ghost && beat?.isLine() == true) beats.getOrNull(index - 1)?.takeIf { it.isLine() } else null
    val backgroundPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) viewModel.importBackground(uri)
    }
    val finishedClock = remember { StageRevealClock(StageReveal.schedule("", emptyList(), typing = false).copy(totalMillis = 0), instant = true) }
    // —— 背景层：背景图、光晕、质感、泛黄、按原文的天气与气氛 ——
    val scene = remember(chapter.script, index) { StageAtmosphere.sceneAt(chapter.script.scenes, index) }
    val backgroundPath = remember(settings.backgroundImageId, readerSettings.imageLibrary) {
        settings.backgroundImageId?.let { id -> readerSettings.imageLibrary.firstOrNull { it.id == id }?.filePath }
    }
    val sceneryAnimates = !reduceMotion && settings.intensity != com.mozhi.reader.core.stage.StageIntensity.RESTRAINED
    StageBackdrop(
        settings = settings,
        palette = palette,
        imagePath = backgroundPath,
        scene = scene,
        era = chapter.script.era,
        seed = remember(chapter.index) { (viewModel.bookId * 131 + chapter.index).toInt() },
        weather = stageWeather(settings, scene, settings.intensity, reduceMotion),
        animate = sceneryAnimates
    )
    // —— 内容层：手势与按键 ——
    val focus = remember { FocusRequester() }
    val keys = remember { ReaderHardwareKeyDispatcher() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val density = LocalDensity.current
    Box(
        Modifier
            .fillMaxSize()
            .focusRequester(focus)
            .focusable()
            .onPreviewKeyEvent { event ->
                keys.dispatch(
                    event.nativeKeyEvent,
                    readerSettings.volumeKeysPageTurn,
                    !controls.backlogOpen && !controls.catalogOpen && !controls.settingsOpen,
                    readerSettings.physicalKeyBindings
                ) { action ->
                    controls.auto = false
                    if (action == ReaderKeyAction.PREVIOUS_PAGE) goBack() else advance()
                }
            }
            .graphicsLayer {
                val s = shake.value
                if (s < 1f) translationX = sin(s * PI.toFloat() * 7f) * (1f - s) * 7.dp.toPx()
                val h = heartbeat.value
                if (h < 1f) {
                    val pulse = heartbeatPulse(h)
                    scaleX = 1f + pulse * 0.02f
                    scaleY = scaleX
                }
            }
            .stageGestures(
                onAdvance = { controls.auto = false; speechSession?.stopAll(clearFollow = true); if (settings.fullscreen) controls.chromeShown = false; advance() },
                onPrevious = goBack,
                onSwipeUp = { if (settings.fullscreen && !controls.chromeShown) controls.chromeShown = true else { controls.auto = false; speechSession?.stopAll(clearFollow = true); controls.backlogOpen = true } },
                onExit = exit,
                onSkipping = { skipping -> controls.auto = false; if (skipping) speechSession?.stopAll(clearFollow = true); controls.skipping = skipping }
            )
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility.union(WindowInsets.displayCutout))
                .padding(top = 56.dp, bottom = 104.dp, start = MoReadSpacing.xl, end = MoReadSpacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            StageGhost(ghost, palette, fonts)
            BoxWithConstraints(Modifier.weight(1f).widthIn(max = StageContentMaxWidth).fillMaxWidth()) {
                val size = IntSize(constraints.maxWidth, constraints.maxHeight)
                val promoted = remember(chapter.script, settings.intensity) { StageEffectBudget.figures(beats, settings.intensity) }
                val plan = remember(chapter.script, size, typography, single, promoted) {
                    StagePlanner.plan(beats, chapter.body, stageMetrics(size, density, typography), single, promoted)
                }
                // 底栏「生图」取的是这一镜已经出现的原文；镜头由分页决定，只有这里知道范围。
                LaunchedEffect(plan, index) {
                    val shot = plan.shotAt(index)
                    if (shot != null) {
                        controls.imageFirst = shot.first
                        controls.imageLast = minOf(index, shot.last).coerceAtLeast(shot.first)
                    }
                }
                val shotIndex = if (index >= beats.size) -1 else plan.shotIndex(index)
                androidx.compose.runtime.CompositionLocalProvider(
                    LocalStageAdvance provides {
                        controls.auto = false
                        advance()
                    }
                ) { AnimatedContent(
                    targetState = shotIndex,
                    transitionSpec = {
                        val toTitle = targetState >= 0 && plan.shots.getOrNull(targetState)?.let { beats[it.first].kind == BeatKind.TITLE } == true
                        (fadeIn(tween(if (toTitle) 520 else 260, delayMillis = 90)) + slideInVertically(tween(320)) { it / 28 }) togetherWith
                            fadeOut(tween(if (toTitle) 260 else 160))
                    },
                    label = "stage-shot",
                    modifier = Modifier.fillMaxSize()
                ) { target ->
                    val shot = plan.shots.getOrNull(target)
                    if (target < 0 || shot == null) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            StageEndCard(
                                chapter.script.title,
                                palette,
                                fonts,
                                viewModel.hasNextChapter,
                                viewModel::nextChapter,
                                { controls.catalogOpen = true },
                                exit
                            )
                        }
                        return@AnimatedContent
                    }
                    // 离场中的镜头（目标已经换了）整组静止显示，不再借用当前拍的时钟。
                    val live = index in shot
                    val upTo = if (live) index else shot.last
                    val shotClock = if (live) clock else finishedClock
                    val still = instant || !live
                    when (shot.kind) {
                        StageShotKind.FLOW -> StageFlowPage(
                            shot, plan, beats, presentations, upTo, shotClock, still, settings, palette, fonts, names, typography, reduceMotion,
                            cue = live && revealed && !followActive && !controls.skipping, onSpeak = onSpeak, speakingKey = speakingKey,
                            onAdvance = { controls.auto = false; speechSession?.stopAll(clearFollow = true); advance() },
                            onTune = { target -> speechSession?.openTune(target, chapter.index) { controls.auto = false; speechSession.liveFollowActive = false } }
                        )
                        StageShotKind.FIGURE -> StageViewport {
                            if (beats[shot.first].figure == StageFigure.LADDER) {
                                StageLadder(beats, presentations, shot.first, upTo, shotClock, still, settings.textReveal, palette, fonts, typography, reduceMotion)
                            } else {
                                StageStack(beats, (shot.first..shot.last).toList(), upTo, still, palette, fonts, typography, reduceMotion)
                            }
                        }
                        StageShotKind.CONTAINER -> StageViewport {
                            StageContainerShot(chapter, presentations, shot, upTo, shotClock, still, palette, fonts, names, settings.showAsides, reduceMotion, settings.bookStyles)
                        }
                        StageShotKind.SOLO -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            val soloBeat = beats[shot.first]
                            val soloKey = stageSpeakingKey(soloBeat.speaker?.label, soloBeat.text)
                            val soloSpeakVisible = settings.showSpeakButtonFor(isNarration = soloBeat.kind == BeatKind.NARRATION)
                            StageLineVoiceWrapper(soloBeat, soloSpeakVisible, speakingKey != null && speakingKey == soloKey, palette, onSpeak,
                                { target -> speechSession?.openTune(target, chapter.index) { controls.auto = false; speechSession.liveFollowActive = false } },
                                { controls.auto = false; speechSession?.stopAll(clearFollow = true); advance() }) {
                                StageSoloBeat(soloBeat, presentations[shot.first], shotClock, still, "b:${state.chapterGeneration}:${shot.first}", palette, fonts, names, settings, typography, reduceMotion, chapter.script.titleArt, chapter.script.titleInk, onTitleImpact)
                            }
                        }
                    }
                } }
            }
        }
    }
    // —— 遮罩层 ——
    // 压暗：四周的墨向中间收拢（不再是整屏灰罩），中间的字仍然清楚。
    if (dim > 0f) {
        val inkEdge = if (palette.isDark) Color.Black else palette.sceneryInk
        Box(
            Modifier.fillMaxSize().drawBehind {
                drawRect(
                    Brush.radialGradient(
                        0.25f to Color.Transparent,
                        1f to inkEdge.copy(alpha = (dim * 3.2f).coerceAtMost(0.72f)),
                        center = Offset(size.width / 2f, size.height * 0.45f),
                        radius = size.maxDimension * 0.62f
                    )
                )
            }
        )
    }
    val pulse = if (heartbeat.value < 1f) heartbeatPulse(heartbeat.value) else 0f
    val vignetteAlpha = (vignette * 0.75f + pulse * 0.6f).coerceIn(0f, 1f)
    if (vignetteAlpha > 0f) {
        val edge = if (palette.isDark) Color.Black.copy(alpha = 0.62f) else Color(0xFF3C2814).copy(alpha = 0.28f)
        Box(
            Modifier.fillMaxSize().drawBehind {
                drawRect(
                    Brush.radialGradient(
                        0.45f to Color.Transparent,
                        1f to edge,
                        center = Offset(size.width / 2f, size.height * 0.45f),
                        radius = size.maxDimension * 0.75f
                    ),
                    alpha = vignetteAlpha
                )
            }
        )
    }
    if (flash.value > 0f) Box(Modifier.fillMaxSize().graphicsLayer { alpha = flash.value }.background(Color.White))
    if (wipe.value > 0f) {
        val wipeInk = if (palette.isDark) palette.ink else palette.sceneryInk
        StageInkWipe(wipe.value, wipeInk, seed = chapter.index * 7 + index)
        val art = chapter.script.breakArt
        if (art != null && beat?.kind == BeatKind.BREAK) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = (wipe.value.coerceAtMost(1f) * 2f - 1f).coerceIn(0f, 1f) }, contentAlignment = Alignment.Center) {
                StageBreakArt(art)
            }
        }
    }
    // —— 界面层 ——
    val directing by viewModel.directorBusy.collectAsStateWithLifecycle()
    if (chromeAlpha > 0.01f) StageTopBar(
        title = chapter.script.title,
        progress = if (beats.isEmpty()) 1f else ((index + 1).toFloat() / beats.size).coerceIn(0f, 1f),
        auto = controls.auto,
        directing = directing,
        palette = palette,
        fonts = fonts,
        onExit = exit,
        onCatalog = {
            controls.auto = false
            controls.skipping = false
            speechSession?.stopAll(clearFollow = true)
            controls.catalogOpen = true
        },
        modifier = Modifier.graphicsLayer { alpha = chromeAlpha }
    )
    if (chromeAlpha > 0.01f) StageToolbar(
        auto = controls.auto,
        skipping = controls.skipping,
        sound = settings.sound,
        imageWorking = speechState.isImageWorking,
        palette = palette,
        fonts = fonts,
        onSound = { onToggleSound() },
        onBacklog = { controls.auto = false; speechSession?.stopAll(clearFollow = true); controls.backlogOpen = true },
        onImage = {
            val first = controls.imageFirst
            val last = controls.imageLast
            if (first < 0 || last < first) {
                controls.toast = imageEmptyText
            } else {
                onGenerateImage(first, last)
            }
        },
        onAuto = { val next = !controls.auto; controls.auto = next; controls.skipping = false; if (!next) speechSession?.stopAll(clearFollow = true) },
        onSkip = {
            controls.auto = false; speechSession?.stopAll(clearFollow = true)
            when { controls.skipping -> controls.skipping = false; index < state.skipLimit -> controls.skipping = true; else -> controls.toast = skipStopped }
        },
        onMore = { controls.auto = false; speechSession?.stopAll(clearFollow = true); controls.settingsOpen = true },
        onTouched = { controls.chromeTouch++ },
        modifier = Modifier.align(Alignment.BottomCenter).graphicsLayer { alpha = chromeAlpha }
    )
    if (speechSession != null && voice != null && speechViewModel != null) {
        val overlayModel = rememberStageSpeechOverlayModel(speechSession, voice, speechState, beat)
        if (overlayModel != null) StageSpeechOverlay(
            visible = !speechBlocked, model = overlayModel, palette = palette, fonts = fonts,
            onTune = { (speechSession.pendingBeat ?: beat)?.let { speechSession.openTune(it, chapter.index) { controls.auto = false; speechSession.liveFollowActive = false } } },
            onChangeVoice = { speechSession.openVoicePicker(speechSession.pendingBeat ?: beat, chapter.index, speechState) { controls.auto = false; speechSession.liveFollowActive = false } },
            onToggleFollow = { if (speechSession.liveFollowActive) { speechSession.stopAll(clearFollow = true); controls.auto = false } else { speechSession.liveFollowActive = true; controls.auto = true; controls.skipping = false } },
            onStopOrCancel = { speechSession.stopOrCancel(speechState); controls.auto = false },
            speakNarrationButtons = settings.speakNarrationButtons,
            onToggleSpeakScope = { viewModel.updateSettings { it.copy(speakButtons = true, speakNarrationButtons = !it.speakNarrationButtons) } },
            modifier = Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility).padding(start = MoReadSpacing.l, end = MoReadSpacing.l, bottom = if (chromeAlpha > 0.01f) 92.dp else 20.dp)
        )
        StageSpeechModalHost(speechSession, speechState, speechViewModel)
    }
    controls.toast?.let { message -> StageToast(message, palette, Modifier.align(Alignment.TopCenter)) }
    if (controls.backlogOpen) {
        StageBacklogSheet(chapter, maxOf(index, state.skipLimit).coerceAtMost(beats.size - 1), index, palette, fonts,
            onJump = { target -> controls.backlogOpen = false; speechSession?.stopAll(clearFollow = true); controls.direction = 1; controls.nextInstant = true; viewModel.jumpTo(target) },
            onDismiss = { controls.backlogOpen = false })
    }
    if (controls.settingsOpen) {
        StageSettingsSheet(settings, readerSettings.imageLibrary, reduceMotion, viewModel::updateSettings, { backgroundPicker.launch("image/*") }, { controls.settingsOpen = false }, narrationStyle, onNarrationStyleChange, customAudioName, onImportLocalAmbient, ttsSettings, viewModel::setTtsSpeed, onOpenAudiobookRoles?.let { open -> { controls.settingsOpen = false; open() } })
    }
    if (controls.catalogOpen) {
        StageCatalogSheet(state.catalog, chapter.index, state.readThroughChapter, palette, fonts,
            onJump = { target -> controls.catalogOpen = false; speechSession?.stopAll(clearFollow = true); controls.direction = 1; controls.nextInstant = true; viewModel.jumpChapter(target) },
            onDismiss = { controls.catalogOpen = false })
    }
    if (controls.imageOpen) {
        StageImageSheet(
            state = speechState,
            palette = palette,
            fonts = fonts,
            onReroll = onRerollImage, onRewrite = onRewrite,
            onCancel = onCancelImage, onKeep = onKeepImage,
            onRetry = onRetryImage, onRegenerate = onRegenerateImage,
            onDismiss = {
                controls.imageOpen = false
            }
        )
    }
    if (controls.guideOpen) {
        StageGuide(
            palette = palette,
            fonts = fonts,
            reduceMotion = reduceMotion,
            onDismiss = {
                controls.guideOpen = false
                viewModel.updateSettings { it.copy(guideSeen = true) }
            }
        )
    }
}
/** 自动跨过的拍：场景分隔，以及没有可显示图片的插图占位。 */
private fun StageBeat.isSkipped(): Boolean = kind == BeatKind.BREAK || (kind == BeatKind.IMAGE && image == null)
private fun StageBeat.isLine(): Boolean =
    containerId == null && overlayOn == null && (kind == BeatKind.NARRATION || kind == BeatKind.DIALOGUE || kind == BeatKind.THOUGHT)
/** 心跳：两组双跳，第二下弱一些。 */
private fun heartbeatPulse(t: Float): Float {
    fun bump(center: Float, width: Float) = (1f - abs(t - center) / width).coerceAtLeast(0f)
    return maxOf(bump(0.14f, 0.12f), bump(0.42f, 0.12f) * 0.7f, bump(0.64f, 0.12f) * 0.9f, bump(0.90f, 0.10f) * 0.6f)
}
/** 当前拍的揭示时间表：设置为逐字时打字型逐字出，否则整句淡入或逐行浮现；容器只算最新一项。 */
private fun revealSchedule(beat: StageBeat?, presentation: StagePresentation?, settings: StageSettings, instant: Boolean): RevealSchedule {
    val empty = StageReveal.schedule("", emptyList(), typing = false)
    if (beat == null || presentation == null) return empty.copy(totalMillis = 0)
    if (instant) return StageReveal.schedule(beat.text, presentation.spans, typing = false).copy(totalMillis = 0)
    when (beat.kind) {
        BeatKind.SFX -> return sfxSchedule(beat.text, settings.typingSpeed)
        BeatKind.TITLE -> return empty.copy(totalMillis = STAGE_TITLE_MILLIS)
        BeatKind.CHAT -> return empty.copy(totalMillis = if (beat.item?.isMe == true) 420 else 860)
        BeatKind.FORUM_HEAD, BeatKind.STATUS, BeatKind.VERSE, BeatKind.NOTE -> return empty.copy(totalMillis = 600)
        BeatKind.IMAGE -> return empty.copy(totalMillis = if (beat.image != null) 900 else 0)
        BeatKind.DANMAKU -> return empty.copy(totalMillis = 520)
        BeatKind.CARD -> return empty.copy(totalMillis = 700)
        BeatKind.BREAK -> return empty.copy(totalMillis = 0)
        else -> Unit
    }
    // 直接显示：文字立刻完整出现（入场与屏幕效果照常），这一拍马上算演完。
    if (settings.textReveal == StageTextReveal.NONE) {
        return StageReveal.schedule(beat.text, presentation.spans, typing = false).copy(totalMillis = 0)
    }
    val typed = settings.textReveal == StageTextReveal.TYPE
    val base = when (beat.kind) {
        BeatKind.CAPTION -> 70f
        BeatKind.SYSTEM -> 34f
        BeatKind.FORUM -> 26f
        BeatKind.LETTER -> 70f
        else -> 46f
    }
    val schedule = StageReveal.schedule(
        beat.text,
        presentation.spans,
        typing = typed,
        baseCharMillis = base,
        paceMultiplier = presentation.paceMultiplier,
        speed = settings.typingSpeed,
        startDelayMillis = if (typed && beat.asideBefore != null) 380 else 0
    )
    val floor = when (presentation.enter) {
        BeatEnter.WHISPER -> if (typed) 1_600 else 600
        BeatEnter.FADE, BeatEnter.RISE -> if (typed) 700 else 0
        BeatEnter.SLAM -> 400
        else -> 0
    }
    val lines = if (settings.textReveal == StageTextReveal.LINES) 340 + 90 * ((beat.text.length + 15) / 16) else 0
    // 墨晕：整句从左到右洇过去，最后一个字也要收清才算演完。
    val ink = if (settings.textReveal == StageTextReveal.INK) {
        StageGlyphMotion.inkDelay(beat.text.length - 1, beat.text.length) + StageGlyphMotion.INK_MILLIS.toInt()
    } else 0
    return schedule.copy(totalMillis = maxOf(schedule.totalMillis, floor, lines, ink))
}
/** 舞台的排版参数跟随阅读页：字号倍率、行高、首行缩进与字距。 */
internal fun stageTypography(settings: ReaderSettings): StageTypography {
    val scale = settings.fontScale.takeIf { it.isFinite() }?.coerceIn(0.8f, 1.5f) ?: 1f
    return StageTypography(
        fontScale = scale,
        proseSize = (18.5f * scale).coerceIn(15f, 27f),
        lineHeightEm = (settings.lineHeight * 1.12f).coerceIn(1.6f, 2.2f),
        paragraphEm = settings.paragraphSpacingEm.coerceIn(0.3f, 1.5f),
        indentEm = settings.firstLineIndentEm.coerceIn(0f, 4f),
        letterSpacingEm = (settings.letterSpacingEm + 0.02f).coerceIn(0f, 0.2f)
    )
}
/** 版式容器镜头：容器里已出场的项，外加夹在里面的旁白或盖在上面的系统提示。 */
@Composable
private fun StageContainerShot(
    chapter: StageChapter,
    presentations: List<StagePresentation>,
    shot: StageShot,
    upTo: Int,
    clock: StageRevealClock,
    instant: Boolean,
    palette: StagePalette,
    fonts: StageFonts,
    names: Set<String>,
    showAsides: Boolean,
    reduceMotion: Boolean,
    look: Boolean
) {
    val beats = chapter.beats
    val cid = shot.containerId ?: return
    val container = chapter.script.containers.getOrNull(cid) ?: return
    val items = (shot.first..upTo).filter { beats[it].containerId == cid && !beats[it].embedded }
    val current = beats[upTo]
    val overlay = current.takeIf { it.embedded || it.overlayOn != null }
    val frame = StageContainerFrame(container, items.map { beats[it] }, if (overlay != null) -1 else items.indexOf(upTo), instant, look)
    val presentation = presentations[upTo]
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            StageContainerView(
                frame = frame,
                palette = palette,
                fonts = fonts,
                clock = clock,
                reduceMotion = reduceMotion,
                modifier = Modifier.graphicsLayer { alpha = if (overlay != null) 0.5f else 1f }
            )
            if (overlay != null && overlay.embedded) {
                Spacer(Modifier.height(MoReadSpacing.l))
                StageLineBeat(overlay, presentation, palette, fonts, clock, names, showAsides, reduceMotion)
            }
        }
        if (overlay != null && !overlay.embedded) {
            Box(Modifier.stageEnter(presentation.enter, "c:${shot.first}:${overlay.range?.start}", instant)) {
                StageSystemPanel(overlay, presentation, palette, fonts, clock, reduceMotion)
            }
        }
    }
}
/** 单拍特写：章名卡、插图、时空字幕、拟声、系统面板、小字注。 */
@Composable
private fun StageSoloBeat(
    beat: StageBeat,
    presentation: StagePresentation,
    clock: StageRevealClock,
    instant: Boolean,
    key: String,
    palette: StagePalette,
    fonts: StageFonts,
    names: Set<String>,
    settings: StageSettings,
    typography: StageTypography,
    reduceMotion: Boolean,
    titleArt: com.mozhi.reader.core.stage.StageImage?,
    titleInk: com.mozhi.reader.core.stage.StageInk? = null,
    onTitleImpact: () -> Unit = {}
) {
    if (beat.figure == StageFigure.POSTER) {
        StagePoster(beat, instant, settings.textReveal, palette, fonts, reduceMotion)
        return
    }
    Box(Modifier.stageEnter(presentation.enter, key, instant), contentAlignment = Alignment.Center) {
        when (beat.kind) {
            BeatKind.TITLE -> Box(contentAlignment = Alignment.Center) {
                if (titleArt != null) Box(Modifier.matchParentSize()) { StageTitleArt(titleArt, palette, key, instant) }
                // 开章动画点一下就收：时钟被点按置完时，章名卡直接跳到最后一帧。
                StageTitleCard(beat.text, palette, fonts, key, instant || clock.finished, withArt = titleArt != null, ink = titleInk?.takeIf { settings.bookStyles }, onImpact = onTitleImpact)
            }
            BeatKind.IMAGE -> beat.image?.let { StageImageBeat(it, palette, fonts, key, instant) } ?: Spacer(Modifier.height(1.dp))
            BeatKind.CAPTION -> StageCaption(beat, palette, fonts, clock, reduceMotion)
            BeatKind.SFX -> StageSfx(beat, palette, fonts, clock, reduceMotion)
            BeatKind.SYSTEM -> StageSystemPanel(beat, presentation, palette, fonts, clock, reduceMotion, settings.bookStyles)
            BeatKind.NOTE -> StageNote(beat, palette, fonts)
            BeatKind.BREAK -> Spacer(Modifier.height(1.dp))
            else -> StageLineBeat(beat, presentation, palette, fonts, clock, names, settings.showAsides, reduceMotion, ink = beat.ink?.takeIf { settings.bookStyles })
        }
    }
}
@Composable
private fun StageGhost(ghost: StageBeat?, palette: StagePalette, fonts: StageFonts) {
    val alpha by animateFloatAsState(if (ghost != null) 0.28f else 0f, tween(450), label = "ghost")
    var last by remember { mutableStateOf<StageBeat?>(null) }
    if (ghost != null) last = ghost
    val shown = ghost ?: last
    if (shown == null || alpha <= 0.01f) return
    val prefix = shown.speaker?.label?.let { "$it  " }.orEmpty()
    Text(
        text = prefix + shown.text,
        color = palette.ink,
        fontFamily = fonts.body,
        fontSize = 13.5.sp,
        lineHeight = 1.7.em,
        maxLines = 2,
        textAlign = TextAlign.Center,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .widthIn(max = 300.dp)
            .padding(bottom = MoReadSpacing.xxl)
            .graphicsLayer { this.alpha = alpha }
    )
}
/** 章末：一道细墨线、行书「本章完」、章名，下面三个按钮（下一章是实心墨色，目录与回到阅读是描边）。 */
@Composable
private fun StageEndCard(
    title: String,
    palette: StagePalette,
    fonts: StageFonts,
    hasNext: Boolean,
    onNext: () -> Unit,
    onCatalog: () -> Unit,
    onBack: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.stageEnter(BeatEnter.FADE, title, false)) {
        Box(Modifier.width(1.dp).height(44.dp).background(Brush.verticalGradient(listOf(Color.Transparent, palette.inkSoft))))
        Spacer(Modifier.height(MoReadSpacing.l))
        // 「本章完」用书宋：行书的「本」是草写，容易被看成别的字。
        Text(
            stringResource(R.string.stage_chapter_end),
            color = palette.ink,
            fontFamily = fonts.body,
            fontSize = 26.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.5.em
        )
        Spacer(Modifier.height(MoReadSpacing.s))
        Text(title, color = palette.inkSoft, fontFamily = fonts.body, fontSize = 12.sp, letterSpacing = 0.16.em, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 260.dp))
        Spacer(Modifier.height(MoReadSpacing.xxl))
        Row(horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.m)) {
            StagePillButton(stringResource(R.string.stage_back_to_reading), palette, fonts, primary = !hasNext, onClick = onBack)
            StagePillButton(stringResource(R.string.stage_catalog), palette, fonts, primary = false, onClick = onCatalog)
            if (hasNext) StagePillButton(stringResource(R.string.stage_next_chapter), palette, fonts, primary = true, onClick = onNext)
        }
    }
}
@Composable
private fun StagePillButton(text: String, palette: StagePalette, fonts: StageFonts, primary: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Box(
        Modifier
            .height(44.dp)
            .clip(shape)
            .then(if (primary) Modifier.background(palette.ink) else Modifier.border(1.dp, palette.inkFaint.copy(alpha = 0.6f), shape))
            .clickable(onClick = onClick)
            .padding(horizontal = MoReadSpacing.xl + 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = if (primary) palette.background else palette.ink, fontFamily = fonts.body, fontSize = 13.5.sp, letterSpacing = 0.18.em)
    }
}
/** 顶栏：左边收起，中间章名（宋体、疏朗字距），章名下一道细墨线标进度，朱砂一点是当前位置。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BoxScope.StageTopBar(title: String, progress: Float, auto: Boolean, directing: Boolean, palette: StagePalette, fonts: StageFonts, onExit: () -> Unit, onCatalog: () -> Unit, modifier: Modifier = Modifier) {
    val animatedProgress by animateFloatAsState(progress, tween(420), label = "progress")
    Box(
        modifier
            .align(Alignment.TopCenter)
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(palette.background.copy(alpha = 0.78f), palette.background.copy(alpha = 0f))))
            .windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility.union(WindowInsets.displayCutout))
            .padding(bottom = MoReadSpacing.m)
    ) {
        Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = MoReadSpacing.xs), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onExit) {
                Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.stage_exit), tint = palette.chrome, modifier = Modifier.size(20.dp))
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    title,
                    color = palette.chrome,
                    fontFamily = fonts.body,
                    fontSize = 12.sp,
                    letterSpacing = 0.22.em,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(7.dp))
                // AI 导演在读这一章时，进度线上的朱砂点轻轻呼吸。
                val breath = if (directing) {
                    val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "directing")
                    transition.animateFloat(
                        0.35f, 1f,
                        androidx.compose.animation.core.infiniteRepeatable(tween(900), androidx.compose.animation.core.RepeatMode.Reverse),
                        label = "directing-alpha"
                    ).value
                } else 1f
                Canvas(Modifier.width(120.dp).height(7.dp)) {
                    val y = size.height / 2f
                    val x = size.width * animatedProgress
                    drawLine(palette.chrome.copy(alpha = 0.28f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                    drawLine(palette.accent.copy(alpha = 0.75f), Offset(0f, y), Offset(x, y), 1.5.dp.toPx())
                    drawCircle(palette.accent.copy(alpha = breath), (if (directing) 3.2f else 2.6f).dp.toPx(), Offset(x, y))
                }
            }
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                // 目录键常在：自动播放时也不该被一个小标签顶掉，只在右上角点一颗朱砂，表示正在自动往下走。
                IconButton(onClick = onCatalog) {
                    Icon(
                        Icons.Outlined.MenuBook,
                        contentDescription = stringResource(R.string.stage_catalog),
                        tint = if (auto) palette.accent else palette.chrome,
                        modifier = Modifier.size(19.dp)
                    )
                }
                if (auto) {
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 9.dp, end = 9.dp)
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(palette.accent)
                    )
                }
            }
        }
    }
}
/** 底栏：六个低对比的小按钮（回看、自动、快进、生图、声景、设置），开着的那项染朱砂、下方一点；底下一层纸色渐隐，压在布景上也看得清。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StageToolbar(
    auto: Boolean,
    skipping: Boolean,
    sound: Boolean,
    imageWorking: Boolean,
    palette: StagePalette,
    fonts: StageFonts,
    onSound: () -> Unit,
    onBacklog: () -> Unit,
    onImage: () -> Unit,
    onAuto: () -> Unit,
    onSkip: () -> Unit,
    onMore: () -> Unit,
    onTouched: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Box(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(palette.background.copy(alpha = 0f), palette.background.copy(alpha = 0.86f))))
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
                .padding(horizontal = MoReadSpacing.l, vertical = MoReadSpacing.m)
                .padding(top = MoReadSpacing.l),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            StageToolButton(Icons.Outlined.History, stringResource(R.string.stage_backlog), false, palette, fonts) { onTouched(); onBacklog() }
            StageToolButton(if (auto) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, stringResource(R.string.stage_auto), auto, palette, fonts) { onTouched(); onAuto() }
            StageToolButton(Icons.Outlined.FastForward, stringResource(R.string.stage_skip), skipping, palette, fonts) { onTouched(); onSkip() }
            StageToolButton(
                Icons.Outlined.AutoAwesome,
                stringResource(R.string.stage_image),
                imageWorking,
                palette,
                fonts,
                busy = imageWorking,
                onClick = { onTouched(); onImage() }
            )
            StageToolButton(if (sound) Icons.Outlined.MusicNote else Icons.Outlined.MusicOff, stringResource(R.string.stage_sound), sound, palette, fonts) { onTouched(); onSound() }
            StageToolButton(Icons.Outlined.Tune, stringResource(R.string.stage_more), false, palette, fonts) { onTouched(); onMore() }
        }
    }
}
@Composable
private fun StageToolButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    palette: StagePalette,
    fonts: StageFonts,
    busy: Boolean = false,
    onClick: () -> Unit
) {
    val tint = if (active) palette.accent else palette.chrome
    Column(
        Modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = MoReadSpacing.m, vertical = MoReadSpacing.xs + 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (busy) {
            CircularProgressIndicator(color = tint, strokeWidth = 1.6.dp, modifier = Modifier.size(19.dp))
        } else {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(label, color = tint, fontFamily = fonts.body, fontSize = 10.sp, letterSpacing = 0.14.em)
        Spacer(Modifier.height(3.dp))
        Box(Modifier.size(3.dp).clip(CircleShape).background(if (active) palette.accent else Color.Transparent))
    }
}
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StageToast(message: String, palette: StagePalette, modifier: Modifier = Modifier) {
    Text(
        message,
        color = palette.ink,
        fontSize = 12.sp,
        letterSpacing = 0.06.em,
        modifier = modifier
            .windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)
            .padding(top = 72.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(palette.slip)
            .border(0.5.dp, palette.inkFaint.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
            .padding(horizontal = MoReadSpacing.l, vertical = MoReadSpacing.s)
    )
}
/** 熄灯开场：先是一片黑，舞台随后亮起。 */
@Composable
private fun StageLightsUp() {
    val lights = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        delay(120)
        lights.animateTo(0f, tween(520))
    }
    if (lights.value > 0f) Box(Modifier.fillMaxSize().graphicsLayer { alpha = lights.value }.background(Color.Black))
}
/**
 * 演出期间隐藏状态栏与导航栏，从边缘滑动可临时唤出；离开时只把导航栏交还（状态栏由阅读页自己管）。
 * 阅读页在转场结束离开组合时会还原状态栏，所以转场后与每次回到前台时再隐藏一次。
 */
@Composable
private fun StageSystemBars() {
    val activity = LocalContext.current as? android.app.Activity
    val lifecycleOwner = LocalLifecycleOwner.current
    val controller = remember(activity) { activity?.window?.let { WindowCompat.getInsetsController(it, it.decorView) } }
    fun hide() {
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
    }
    LaunchedEffect(controller) {
        hide()
        delay(450)
        hide()
    }
    DisposableEffect(controller, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) hide() }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            controller?.show(WindowInsetsCompat.Type.navigationBars())
        }
    }
}
/**
 * 第一次进演出时的一次性手势引导：一张压在舞台上的小笺，四行说清点、长按、上滑与下滑。
 * 点「知道了」或点旁边都收起，收起后写回 guideSeen，之后不再打扰。
 */
@Composable
private fun BoxScope.StageGuide(
    palette: StagePalette,
    fonts: StageFonts,
    reduceMotion: Boolean,
    onDismiss: () -> Unit
) {
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, tween(if (reduceMotion) 0 else 320)) }
    Box(
        Modifier
            .fillMaxSize()
            .background(palette.ink.copy(alpha = 0.24f * enter.value))
            .clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .graphicsLayer {
                    alpha = enter.value
                    translationY = (1f - enter.value) * 16.dp.toPx()
                }
                .widthIn(max = 292.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(palette.slip)
                .border(0.5.dp, palette.inkFaint.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
                .clickable(
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
                .padding(horizontal = MoReadSpacing.xl, vertical = MoReadSpacing.l),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                stringResource(R.string.stage_guide_title),
                color = palette.ink,
                fontFamily = fonts.body,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.3.em
            )
            Spacer(Modifier.height(MoReadSpacing.l))
            listOf(
                R.string.stage_guide_tap,
                R.string.stage_guide_swipe_left,
                R.string.stage_guide_long_press,
                R.string.stage_guide_swipe_up,
                R.string.stage_guide_swipe_down
            ).forEach { line ->
                Text(
                    stringResource(line),
                    color = palette.inkSoft,
                    fontFamily = fonts.body,
                    fontSize = 13.sp,
                    letterSpacing = 0.08.em,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                )
            }
            Spacer(Modifier.height(MoReadSpacing.l))
            StagePillButton(stringResource(R.string.stage_guide_got_it), palette, fonts, primary = true, onClick = onDismiss)
        }
    }
}
/** 从 Compose 的 Context 里找出宿主 Activity：保持亮屏的窗口标记要挂在它上面。 */
private tailrec fun Context.findStageActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findStageActivity()
    else -> null
}
