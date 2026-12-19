package com.mozhi.reader.feature.illustrationv2.center

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mozhi.reader.R
import com.mozhi.reader.feature.illustrationv2.host.NovelAiIllustrationViewModel
import com.mozhi.reader.feature.reader.ReaderIllustrationRequest
import com.mozhi.reader.feature.reader.characters.ReaderCharacterLibraryViewModel
import com.mozhi.reader.feature.settings.ImageGenSettingsScreen
import com.mozhi.reader.feature.settings.ImageGenSettingsViewModel
import com.mozhi.reader.ui.components.MoReadBackdrop

@Composable
fun IllustrationCenterScreen(
    bookId: Long,
    chapterIndex: Int,
    initialSection: String? = null,
    incomingSelection: ReaderIllustrationRequest? = null,
    onSelectionConsumed: (ReaderIllustrationRequest) -> Unit = {},
    onBack: () -> Unit,
    onOpenGlobalSettings: () -> Unit = {},
    centerViewModel: IllustrationCenterViewModel = hiltViewModel(),
    createViewModel: NovelAiIllustrationViewModel = hiltViewModel(),
    characterViewModel: ReaderCharacterLibraryViewModel = hiltViewModel(),
    settingsViewModel: ImageGenSettingsViewModel = hiltViewModel()
) {
    // 旧深链会以 bookId=0 + section=settings 借壳打开一个 5 个空 Tab 的智绘中心：直接给独立生图设置页。
    if (bookId <= 0L) {
        ImageGenSettingsScreen(onBack = onBack)
        return
    }
    val center by centerViewModel.state.collectAsStateWithLifecycle()
    val create by createViewModel.state.collectAsStateWithLifecycle()
    val characters by characterViewModel.state.collectAsStateWithLifecycle()
    val settings by settingsViewModel.uiState.collectAsStateWithLifecycle()
    val legacySettingsEntry = remember(initialSection) {
        IllustrationCenterSection.fromRoute(initialSection) == IllustrationCenterSection.SETTINGS
    }
    // 中心只剩 4 个内容 Tab：section=settings 落回创作页，并自动弹出右上角「本书设置」。
    var section by rememberSaveable(bookId) {
        mutableStateOf(
            if (legacySettingsEntry) IllustrationCenterSection.CREATE
            else IllustrationCenterSection.fromRoute(initialSection)
        )
    }
    var bookSettingsOpen by rememberSaveable(bookId) { mutableStateOf(legacySettingsEntry) }
    var detailOpen by remember { mutableStateOf(false) }
    var wizardDismissed by rememberSaveable(bookId) { mutableStateOf(false) }
    var chapterDialog by rememberSaveable(bookId, chapterIndex) { mutableStateOf(false) }
    var chapterPlanLimit by rememberSaveable(bookId, chapterIndex) { mutableIntStateOf(5) }
    var chapterPlanPrepare by rememberSaveable(bookId, chapterIndex) { mutableStateOf(false) }
    var characterAnalysisRequest by remember { mutableIntStateOf(0) }
    var focusSelectionKey by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(bookId, chapterIndex) { centerViewModel.open(bookId, chapterIndex) }
    // 选段请求可能早于中心解析出书籍与章节到达：必须等中心就绪、两个宿主 ViewModel 绑定完再接收，
    // 否则 accept() 会因 bookId/chapterIndex 不匹配而丢掉刚选的段落。
    LaunchedEffect(center.ready, center.bookId, center.chapterIndex, incomingSelection) {
        if (!center.hasBook) return@LaunchedEffect
        createViewModel.open(center.bookId, center.chapterIndex)
        characterViewModel.open(center.bookId, center.chapterIndex)
        incomingSelection?.let { request ->
            if (request.bookId != center.bookId || request.chapterIndex != center.chapterIndex) return@let
            if (request.chapterMode || request.passages.isNotEmpty() || !request.editHint.isNullOrBlank()) {
                section = IllustrationCenterSection.CREATE
            }
            if (!request.editHint.isNullOrBlank()) focusSelectionKey = request.editHint
            if (request.chapterMode) chapterDialog = true else createViewModel.accept(request)
            onSelectionConsumed(request)
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (center.hasBook) {
            createViewModel.reload()
            createViewModel.checkAutoAnalysis()
        }
    }

    MoReadBackdrop {
        Column(Modifier.fillMaxSize()) {
            if (!(detailOpen && section == IllustrationCenterSection.CREATE)) {
                CenterTopBar(center, onBack, onOpenBookSettings = { bookSettingsOpen = true })
                CenterTabBar(section) {
                    section = it
                    detailOpen = false
                    if (it == IllustrationCenterSection.CREATE) createViewModel.reload()
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (!center.ready) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                } else when (section) {
                    // SETTINGS 已从 Tab 栏移除：旧状态一律按创作页渲染，避免留下空壳分支。
                    IllustrationCenterSection.CREATE, IllustrationCenterSection.SETTINGS ->
                        IllustrationCenterCreateSection(
                            center = center, state = create, viewModel = createViewModel,
                            characterViewModel = characterViewModel, chapterDialog = chapterDialog,
                            chapterPlanLimit = chapterPlanLimit,
                            onChapterPlanLimit = { chapterPlanLimit = it },
                            chapterPlanPrepare = chapterPlanPrepare,
                            onChapterPlanPrepare = { chapterPlanPrepare = it },
                            onChapterDialog = { chapterDialog = it },
                            onOpenSection = { target ->
                                when (target) {
                                    // 中心内所有「去配置生图方案」都直达外部独立设置页。
                                    IllustrationCenterSection.SETTINGS -> onOpenGlobalSettings()
                                    IllustrationCenterSection.CHARACTERS -> {
                                        characterAnalysisRequest++
                                        section = target
                                    }
                                    else -> section = target
                                }
                            },
                            focusSelectionKey = focusSelectionKey,
                            onFocusSelectionConsumed = { focusSelectionKey = null },
                            onDetailOpenChange = { detailOpen = it })
                    IllustrationCenterSection.GALLERY -> IllustrationCenterGallerySection(
                        center, centerViewModel,
                        onGoCreate = { section = IllustrationCenterSection.CREATE; createViewModel.reload() }
                    )
                    IllustrationCenterSection.CHARACTERS -> IllustrationCenterCharacterSection(
                        center, characters, characterViewModel,
                        analysisExpandSignal = characterAnalysisRequest)
                    IllustrationCenterSection.LORE -> IllustrationCenterLoreSection(center, create, createViewModel)
                }
            }
        }
        if (center.hasBook && !center.visionSetupDone && !wizardDismissed) {
            IllustrationCenterSetupWizard(
                state = center,
                onConfirm = { policy, presetId, followModel ->
                    centerViewModel.saveVisionSetup(policy, presetId, followModel)
                },
                onDismiss = { wizardDismissed = true; centerViewModel.dismissVisionSetup() },
                onOpenSection = { target ->
                    if (target == IllustrationCenterSection.SETTINGS) onOpenGlobalSettings() else section = target
                }
            )
        }
        if (center.hasBook && bookSettingsOpen) {
            BookIllustrationSettingsSheet(
                center = center,
                settings = settings,
                characterState = characters,
                onApplyPreset = settingsViewModel::applyPreset,
                onSetBookAnalysisOverride = { useOverride, enabled ->
                    characterViewModel.setBookOverride(useOverride, enabled, true)
                },
                onDismiss = { bookSettingsOpen = false },
                onOpenGlobalSettings = { bookSettingsOpen = false; onOpenGlobalSettings() },
                onReconfigure = {
                    bookSettingsOpen = false
                    wizardDismissed = false
                    centerViewModel.reopenVisionSetup()
                },
                onSaveAsDefault = centerViewModel::saveCurrentPolicyAsDefault
            )
        }
    }
}

@Composable
internal fun CenterTopBar(
    center: IllustrationCenterState,
    onBack: () -> Unit,
    onOpenBookSettings: () -> Unit
) {
    val subtitle = when {
        center.error != null -> center.error
        center.hasBook -> listOf(center.bookTitle, center.chapterTitle).filter(String::isNotBlank).joinToString(" · ")
        center.ready -> stringResource(R.string.iv2_center_no_book)
        else -> stringResource(R.string.iv2_center_loading)
    }
    Row(
        modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack, modifier = Modifier.testTag("center-back")) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.iv2_center_close))
        }
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            Text(stringResource(R.string.iv2_center_title), style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold)
            Text(subtitle.orEmpty(), style = MaterialTheme.typography.labelMedium,
                color = if (center.error != null) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (center.hasBook) {
            IconButton(
                onClick = onOpenBookSettings,
                modifier = Modifier.testTag("center-open-book-settings")
            ) {
                Icon(Icons.Outlined.Settings,
                    contentDescription = stringResource(R.string.v132_center_book_settings_open),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
internal fun CenterTabBar(selected: IllustrationCenterSection, onSelect: (IllustrationCenterSection) -> Unit) {
    val tabs = listOf(
        Triple(IllustrationCenterSection.CREATE, R.string.iv2_center_tab_create, Icons.Outlined.AutoAwesome),
        Triple(IllustrationCenterSection.GALLERY, R.string.iv2_center_tab_gallery, Icons.Outlined.PhotoLibrary),
        Triple(IllustrationCenterSection.CHARACTERS, R.string.iv2_center_tab_characters, Icons.Outlined.Person),
        Triple(IllustrationCenterSection.LORE, R.string.iv2_center_tab_lore, Icons.AutoMirrored.Outlined.MenuBook)
    )
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            tabs.forEach { (section, label, icon) ->
                CenterTabItem(section, stringResource(label), icon, section == selected) { onSelect(section) }
            }
        }
        androidx.compose.material3.HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), thickness = 1.dp)
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.CenterTabItem(
    section: IllustrationCenterSection,
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    val tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = Modifier.weight(1f).clickable(onClick = onClick).padding(top = 10.dp)
            .testTag("center-tab-${section.routeArg}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, color = tint,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
        }
        Box(
            Modifier.padding(top = 5.dp).fillMaxWidth(0.42f).height(2.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
        )
    }
}
