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
import com.mozhi.reader.ai.lorebook.LoreScope
import com.mozhi.reader.feature.illustrationv2.host.NovelAiIllustrationViewModel
import com.mozhi.reader.feature.illustrationv2.host.createWorldbook
import com.mozhi.reader.feature.illustrationv2.host.deleteWorldbook
import com.mozhi.reader.feature.illustrationv2.host.importWorldbook
import com.mozhi.reader.feature.illustrationv2.host.renameWorldbook
import com.mozhi.reader.feature.illustrationv2.host.setLoreConstant
import com.mozhi.reader.feature.illustrationv2.host.setWorldbookEnabled
import com.mozhi.reader.feature.illustrationv2.host.setWorldbookEntriesEnabled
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
    embeddedInAssistant: Boolean = false,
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
    val initialSectionParsed = remember(initialSection) {
        IllustrationCenterSection.fromRoute(initialSection)
    }
    val legacySettingsEntry = initialSectionParsed == IllustrationCenterSection.SETTINGS
    val legacyLoreEntry = initialSectionParsed == IllustrationCenterSection.LORE
    val legacyRedirect = legacySettingsEntry || legacyLoreEntry
    // 中心只剩 3 个内容 Tab：settings/worldbook/lore 等旧深链落回创作页，
    // 本书设置自动弹出，设定集（已外移）直接跳转全局生图设置，避免留下空壳。
    var section by rememberSaveable(bookId) {
        mutableStateOf(if (legacyRedirect) IllustrationCenterSection.CREATE else initialSectionParsed)
    }
    var bookSettingsOpen by rememberSaveable(bookId) { mutableStateOf(legacySettingsEntry) }
    var bookLoreOpen by rememberSaveable(bookId) { mutableStateOf(false) }
    LaunchedEffect(bookId, legacyLoreEntry) {
        if (legacyLoreEntry) onOpenGlobalSettings()
    }
    var detailOpen by remember { mutableStateOf(false) }
    var wizardDismissed by rememberSaveable(bookId) { mutableStateOf(false) }
    var chapterDialog by rememberSaveable(bookId, chapterIndex) { mutableStateOf(false) }
    var chapterPlanLimit by rememberSaveable(bookId, chapterIndex) { mutableIntStateOf(5) }
    var chapterPlanPrepare by rememberSaveable(bookId, chapterIndex) { mutableStateOf(false) }
    var characterAnalysisRequest by remember { mutableIntStateOf(0) }
    var focusSelectionKey by remember { mutableStateOf<String?>(null) }

    var hasSeenFirstResume by remember(bookId, chapterIndex) { mutableStateOf(false) }
    var lastResumeReloadAtMs by remember(bookId, chapterIndex) { mutableStateOf(0L) }

    LaunchedEffect(bookId, chapterIndex) {
        centerViewModel.open(bookId, chapterIndex)
        if (bookId > 0L && chapterIndex >= 0) {
            createViewModel.open(bookId, chapterIndex)
            characterViewModel.open(bookId, chapterIndex)
        }
    }
    // 选段请求可能早于中心解析出书籍与章节到达：必须等中心就绪、两个宿主 ViewModel 绑定完再接收，
    // 否则 accept() 会因 bookId/chapterIndex 不匹配而丢掉刚选的段落。
    LaunchedEffect(center.ready, center.bookId, center.chapterIndex, incomingSelection) {
        if (!center.hasBook) return@LaunchedEffect
        createViewModel.open(center.bookId, center.chapterIndex)
        characterViewModel.open(center.bookId, center.chapterIndex)
        incomingSelection?.let { request ->
            val normalized = normalizeIllustrationRequest(request, center.bookId, center.chapterIndex)
                ?: return@let
            val unknownChapter = request.chapterIndex < 0
            if (unknownChapter || normalized.chapterMode || normalized.passages.isNotEmpty() ||
                !normalized.editHint.isNullOrBlank()) {
                section = IllustrationCenterSection.CREATE
            }
            if (!normalized.editHint.isNullOrBlank()) focusSelectionKey = normalized.editHint
            if (normalized.chapterMode) chapterDialog = true else createViewModel.accept(normalized)
            onSelectionConsumed(request)
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val now = System.currentTimeMillis()
        if (!hasSeenFirstResume) {
            hasSeenFirstResume = true
            lastResumeReloadAtMs = now
            return@LifecycleEventEffect
        }
        val shouldReload = shouldReloadOnResume(
            hasSeenFirstResume = true,
            isBusy = create.busy,
            elapsedSinceLastReloadMs = now - lastResumeReloadAtMs
        )
        if (shouldReload && center.hasBook) {
            lastResumeReloadAtMs = now
            createViewModel.reload()
        }
    }

    MoReadBackdrop {
        Column(Modifier.fillMaxSize()) {
            if (!(detailOpen && section == IllustrationCenterSection.CREATE)) {
                if (embeddedInAssistant) {
                    CenterEmbeddedTabBar(
                        selected = section,
                        showBookSettings = center.hasBook,
                        onSelect = {
                            section = it
                            detailOpen = false
                            if (it == IllustrationCenterSection.CREATE) createViewModel.reload()
                        },
                        onOpenBookSettings = { bookSettingsOpen = true }
                    )
                } else {
                    CenterTopBar(center, onBack, onOpenBookSettings = { bookSettingsOpen = true })
                    CenterTabBar(section) {
                        section = it
                        detailOpen = false
                        if (it == IllustrationCenterSection.CREATE) createViewModel.reload()
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (!center.ready) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                } else when (section) {
                    // SETTINGS/LORE 已从 Tab 栏移除：旧状态一律按创作页渲染，避免留下空壳分支。
                    IllustrationCenterSection.CREATE, IllustrationCenterSection.SETTINGS,
                    IllustrationCenterSection.LORE ->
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
                                    // 方案设置与视觉设定集都已外移到全局「生图设置」。
                                    IllustrationCenterSection.SETTINGS,
                                    IllustrationCenterSection.LORE -> onOpenGlobalSettings()
                                    IllustrationCenterSection.CHARACTERS -> {
                                        characterAnalysisRequest++
                                        section = target
                                    }
                                    else -> section = target
                                }
                            },
                            focusSelectionKey = focusSelectionKey,
                            onFocusSelectionConsumed = { focusSelectionKey = null },
                            onDetailOpenChange = { detailOpen = it }, embedded = embeddedInAssistant,
                            onCancelAutomationTask = centerViewModel::cancelAutomationTask)
                    IllustrationCenterSection.GALLERY -> IllustrationCenterGallerySection(
                        center, centerViewModel,
                        onGoCreate = { section = IllustrationCenterSection.CREATE; createViewModel.reload() },
                        onOpenChapter = { targetChapter ->
                            centerViewModel.open(center.bookId, targetChapter)
                            createViewModel.open(center.bookId, targetChapter)
                            characterViewModel.open(center.bookId, targetChapter)
                            section = IllustrationCenterSection.CREATE
                            detailOpen = false
                        }
                    )
                    IllustrationCenterSection.CHARACTERS -> IllustrationCenterCharacterSection(
                        center, characters, characterViewModel,
                        analysisExpandSignal = characterAnalysisRequest)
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
                    if (target == IllustrationCenterSection.SETTINGS || target == IllustrationCenterSection.LORE) {
                        onOpenGlobalSettings()
                    } else {
                        section = target
                    }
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
                onSaveAsDefault = centerViewModel::saveCurrentPolicyAsDefault,
                bookLoreEntries = create.lore.entries.filter {
                    it.scope == LoreScope.BOOK && it.bookId == center.bookId
                },
                bookWorldbooks = create.lore.worldbooks.filter {
                    it.scope == LoreScope.BOOK && it.bookId == center.bookId
                },
                onOpenBookLore = {
                    bookSettingsOpen = false
                    bookLoreOpen = true
                },
                onSavePolicy = { nextPolicy ->
                    centerViewModel.saveVisionSetup(
                        nextPolicy,
                        center.activeDirectorPresetId,
                        center.directorFollowModel
                    )
                }
            )
        }
        if (center.hasBook && bookLoreOpen) {
            BookLoreSettingsSheet(
                bookId = center.bookId,
                entries = create.lore.entries,
                worldbooks = create.lore.worldbooks,
                busy = create.busy,
                error = create.error,
                onSave = createViewModel::saveLore,
                onDelete = createViewModel::deleteLore,
                onToggle = createViewModel::setLoreEnabled,
                onToggleConstant = createViewModel::setLoreConstant,
                onDuplicate = { entry -> createViewModel.duplicateLore(entry, entry.order + 1) },
                onImport = createViewModel::importLore,
                onCreateWorldbook = { name ->
                    createViewModel.createWorldbook(name = name, scope = LoreScope.BOOK, bookId = center.bookId)
                },
                onImportWorldbook = { payload ->
                    createViewModel.importWorldbook(
                        name = payload.name,
                        scope = LoreScope.BOOK,
                        bookId = center.bookId,
                        entries = payload.entries,
                        description = payload.description,
                        enabled = payload.enabled
                    )
                },
                onToggleWorldbook = createViewModel::setWorldbookEnabled,
                onToggleWorldbookEntries = createViewModel::setWorldbookEntriesEnabled,
                onRenameWorldbook = createViewModel::renameWorldbook,
                onDeleteWorldbook = createViewModel::deleteWorldbook,
                onDismiss = { bookLoreOpen = false }
            )
        }
    }
}

internal const val RESUME_RELOAD_DEBOUNCE_MS = 1_500L

internal fun shouldReloadOnResume(
    hasSeenFirstResume: Boolean,
    isBusy: Boolean,
    elapsedSinceLastReloadMs: Long,
    minIntervalMs: Long = RESUME_RELOAD_DEBOUNCE_MS
): Boolean = hasSeenFirstResume && !isBusy && elapsedSinceLastReloadMs >= minIntervalMs

/**
 * 跨章/未知章（chapterIndex < 0）的选段请求在进入中心时按已解析章节补齐；
 * 其他书或明确落在别的章节的请求保持原有丢弃语义（返回 null）。
 */
internal fun normalizeIllustrationRequest(
    request: ReaderIllustrationRequest,
    bookId: Long,
    chapterIndex: Int
): ReaderIllustrationRequest? {
    if (request.bookId != bookId) return null
    if (request.chapterIndex < 0) return request.copy(chapterIndex = chapterIndex)
    return request.takeIf { it.chapterIndex == chapterIndex }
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
            val hasBookOverride = center.automationPolicy != null
            IconButton(
                onClick = onOpenBookSettings,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (hasBookOverride) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                        else Color.Transparent
                    )
                    .testTag("center-open-book-settings")
            ) {
                Icon(Icons.Outlined.Settings,
                    contentDescription = stringResource(R.string.v132_center_book_settings_open),
                    tint = if (hasBookOverride) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp))
            }
        }
    }
}

/** 嵌入阅读助手时的紧凑顶栏：3 个内容 Tab + 右上齿轮，不再重复大返回顶栏。 */
@Composable
internal fun CenterEmbeddedTabBar(
    selected: IllustrationCenterSection,
    showBookSettings: Boolean,
    onSelect: (IllustrationCenterSection) -> Unit,
    onOpenBookSettings: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.weight(1f)) { CenterTabBar(selected, onSelect) }
        if (showBookSettings) {
            IconButton(
                onClick = onOpenBookSettings,
                modifier = Modifier.testTag("center-open-book-settings")
            ) {
                Icon(
                    Icons.Outlined.Settings,
                    contentDescription = stringResource(R.string.v132_center_book_settings_open),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
internal fun CenterTabBar(selected: IllustrationCenterSection, onSelect: (IllustrationCenterSection) -> Unit) {
    val tabs = listOf(
        Triple(IllustrationCenterSection.CREATE, R.string.iv2_center_tab_create, Icons.Outlined.AutoAwesome),
        Triple(IllustrationCenterSection.GALLERY, R.string.iv2_center_tab_gallery, Icons.Outlined.PhotoLibrary),
        Triple(IllustrationCenterSection.CHARACTERS, R.string.iv2_center_tab_characters, Icons.Outlined.Person)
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
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, color = tint,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
        }
        Box(
            Modifier.padding(top = 6.dp).fillMaxWidth(0.42f).height(2.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
        )
    }
}
