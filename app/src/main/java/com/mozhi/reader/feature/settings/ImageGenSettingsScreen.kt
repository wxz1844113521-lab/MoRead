package com.mozhi.reader.feature.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mozhi.reader.R
import com.mozhi.reader.ai.lorebook.isEffectivelyEnabled
import com.mozhi.reader.core.director.DirectorPresetFile
import com.mozhi.reader.core.director.StDirectorPresetFile
import com.mozhi.reader.core.illustration.vision.effectivePixelSize
import com.mozhi.reader.feature.illustrationv2.center.ApiSettingsCard
import com.mozhi.reader.feature.illustrationv2.center.IllustrationDiagnosticCard
import com.mozhi.reader.feature.illustrationv2.center.stylePixelSizeDisplay
import com.mozhi.reader.feature.illustrationv2.center.stylePresetName
import com.mozhi.reader.ui.components.MoReadBlock
import com.mozhi.reader.ui.components.MoReadBottomSheet
import com.mozhi.reader.ui.components.MoReadRow
import com.mozhi.reader.ui.components.MoReadRowDivider
import com.mozhi.reader.ui.components.MoReadSecondaryPage
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.components.MoReadSwitchRow
import com.mozhi.reader.ui.theme.SemanticSlot

/** 生图设置内部导航页：一级主页与四个纸墨二级视图。 */
internal enum class ImageGenSettingsPage { HOME, SCHEME, STYLE, DIRECTOR, LORE }

/**
 * 独立「生图设置」页：一级主页只保留三组纸墨入口（接口与默认策略、创作预设与设定集、排障与日志），
 * 其余配置全部收进二级纸墨视图，避免在主页堆叠胶囊与表单。
 */
@Composable
fun ImageGenSettingsScreen(
    onBack: () -> Unit,
    onOpenAiServices: () -> Unit = {},
    settingsViewModel: ImageGenSettingsViewModel = hiltViewModel(),
    globalViewModel: ImageGenGlobalSettingsViewModel = hiltViewModel()
) {
    val state by settingsViewModel.uiState.collectAsStateWithLifecycle()
    val global by globalViewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var directorImportTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { globalViewModel.load() }
    LaunchedEffect(
        state.settings.activePresetId,
        state.settings.provider,
        state.settings.model,
        state.settings.novelAiNativeProtocol
    ) {
        globalViewModel.refreshChannelCapabilities()
    }
    LaunchedEffect(state.message) {
        state.message?.takeIf(String::isNotBlank)?.let { snackbar.showSnackbar(it) }
    }

    val activePreset = state.presets.firstOrNull { it.id == state.settings.activePresetId }
    val schemeSummary = listOfNotNull(
        activePreset?.name?.takeIf(String::isNotBlank),
        state.settings.model.takeIf(String::isNotBlank),
        state.settings.effectiveSize.takeIf(String::isNotBlank)
    ).joinToString(" · ").ifBlank { stringResource(R.string.v134_settings_scheme_empty) }

    Box(Modifier.fillMaxWidth()) {
        ImageGenSettingsContent(
            global = global,
            loaded = state.isLoaded,
            onBack = onBack,
            apiSection = {
                ApiSettingsCard(
                    state = state,
                    viewModel = settingsViewModel,
                    stylePresets = global.styles.presets,
                    stPresets = global.stFile.presets
                )
            },
            onAnalysisEnabled = globalViewModel::setAnalysisEnabled,
            onImageConcurrencyChange = globalViewModel::setImageConcurrency,
            onMaxShotsPerChapterChange = globalViewModel::setMaxShotsPerChapter,
            onPlanningConcurrencyChange = globalViewModel::setPlanningConcurrency,
            schemeSummary = schemeSummary,
            stylePage = {
                GlobalStylePresetPageContent(
                    styles = global.styles,
                    busy = global.libraryBusy,
                    notice = global.libraryNotice,
                    noticeIsError = global.libraryNoticeIsError,
                    onSelectGlobal = globalViewModel::selectGlobalStyle,
                    onSavePreset = globalViewModel::saveStylePreset,
                    onDuplicatePreset = globalViewModel::duplicateStylePreset,
                    onDeletePreset = globalViewModel::deleteStylePreset,
                    onRestoreDefaults = globalViewModel::restoreDefaultStyles,
                    capabilities = global.activeChannelCapabilities
                )
            },
            directorPage = {
                GlobalDirectorPresetPageContent(
                    directorFile = global.directorFile,
                    stFile = global.stFile,
                    busy = global.libraryBusy,
                    notice = global.libraryNotice,
                    noticeIsError = global.libraryNoticeIsError,
                    onFollowModel = globalViewModel::setDirectorFollowModel,
                    onSelectDirector = globalViewModel::selectDirectorPreset,
                    onSaveDirector = globalViewModel::saveDirectorPreset,
                    onImportDirector = globalViewModel::importDirectorPreset,
                    onDuplicateDirector = globalViewModel::duplicateDirectorPreset,
                    onDeleteDirector = globalViewModel::deleteDirectorPreset,
                    onSelectSt = globalViewModel::selectStDirectorPreset,
                    onSaveSt = globalViewModel::saveStDirectorPreset,
                    onImportSt = globalViewModel::importStDirectorPreset,
                    onDeleteSt = globalViewModel::deleteStDirectorPreset,
                    onRenameSt = globalViewModel::renameStDirectorPreset,
                    onHideBuiltInDirector = globalViewModel::hideBuiltInDirectorPreset,
                    importTriggerTick = directorImportTick
                )
            },
            onImportDirectorAction = { directorImportTick++ },
            onRestoreBuiltInDirectors = globalViewModel::restoreBuiltInDirectorPresets,
            lorePage = {
                GlobalLoreSettingsPageContent(
                    entries = global.globalLore,
                    worldbooks = global.globalWorldbooks,
                    busy = global.libraryBusy,
                    notice = global.libraryNotice,
                    noticeIsError = global.libraryNoticeIsError,
                    onSave = globalViewModel::saveGlobalLore,
                    onDelete = globalViewModel::deleteGlobalLore,
                    onToggle = globalViewModel::setGlobalLoreEnabled,
                    onToggleConstant = globalViewModel::setGlobalLoreConstant,
                    onImport = globalViewModel::importGlobalLore,
                    onCreateWorldbook = globalViewModel::createGlobalWorldbook,
                    onImportWorldbook = { payload ->
                        globalViewModel.importGlobalWorldbook(
                            name = payload.name,
                            entries = payload.entries,
                            description = payload.description,
                            enabled = payload.enabled
                        )
                    },
                    onToggleWorldbook = globalViewModel::setGlobalWorldbookEnabled,
                    onToggleWorldbookEntries = globalViewModel::setGlobalWorldbookEntriesEnabled,
                    onRenameWorldbook = globalViewModel::renameGlobalWorldbook,
                    onDeleteWorldbook = globalViewModel::deleteGlobalWorldbook
                )
            },
            promptModelSection = {
                ImageGenPromptModelSection(
                    regularModelLabel = global.regularPromptModelLabel,
                    uncensoredSettings = global.uncensoredSettings,
                    availableModels = global.availablePromptModels,
                    directorFile = global.directorFile,
                    onSelectUncensoredModel = globalViewModel::setUncensoredModel,
                    onToggleAutoFallback = globalViewModel::setAutoFallbackOnContentFilter,
                    onSelectNsfwDirectorPreset = globalViewModel::setNsfwDirectorPresetId,
                    onSelectChapterNsfwMode = globalViewModel::setChapterNsfwMode,
                    onClickRegularModel = onOpenAiServices,
                    regularProviderId = global.regularPromptProviderId,
                    regularModelName = global.regularPromptModelName,
                    onSelectRegularModel = globalViewModel::setRegularPromptModel
                )
            }
        )
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp))
    }
}

@Composable
internal fun ImageGenSettingsContent(
    global: ImageGenGlobalState,
    loaded: Boolean,
    onBack: () -> Unit,
    apiSection: @Composable () -> Unit,
    onAnalysisEnabled: (Boolean) -> Unit,
    onImageConcurrencyChange: (Int) -> Unit = {},
    onMaxShotsPerChapterChange: (Int) -> Unit = {},
    onPlanningConcurrencyChange: (Int) -> Unit = {},
    schemeSummary: String = "",
    stylePage: @Composable () -> Unit = {},
    directorPage: @Composable () -> Unit = {},
    lorePage: @Composable () -> Unit = {},
    promptModelSection: @Composable () -> Unit = {},
    onImportDirectorAction: () -> Unit = {},
    onRestoreBuiltInDirectors: () -> Unit = {}
) {
    var pageName by rememberSaveable { mutableStateOf(ImageGenSettingsPage.HOME.name) }
    var showDiagSheet by rememberSaveable { mutableStateOf(false) }
    val homeListState = rememberLazyListState()
    val page = ImageGenSettingsPage.valueOf(pageName)
    val go: (ImageGenSettingsPage) -> Unit = { pageName = it.name }
    val backToHome: () -> Unit = { pageName = ImageGenSettingsPage.HOME.name }

    BackHandler(enabled = page != ImageGenSettingsPage.HOME) { backToHome() }

    when (page) {
        ImageGenSettingsPage.HOME -> MoReadSecondaryPage(
            title = stringResource(R.string.v132_image_gen_settings_title),
            onBack = onBack,
            subtitle = stringResource(R.string.v134_settings_subtitle),
            listState = homeListState
        ) {
            if (!loaded) {
                item {
                    Box(Modifier.fillMaxWidth().padding(vertical = 40.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            } else {
                item {
                    ImageGenSettingsHome(
                        global = global,
                        schemeSummary = schemeSummary,
                        onOpenPage = go,
                        onOpenDiagnostics = { showDiagSheet = true },
                        onAnalysisEnabled = onAnalysisEnabled,
                        onImageConcurrencyChange = onImageConcurrencyChange,
                        onMaxShotsPerChapterChange = onMaxShotsPerChapterChange,
                        onPlanningConcurrencyChange = onPlanningConcurrencyChange,
                        promptModelSection = promptModelSection
                    )
                }
            }
        }
        ImageGenSettingsPage.SCHEME -> MoReadSecondaryPage(
            title = stringResource(R.string.v134_settings_scheme_page_title),
            onBack = backToHome
        ) {
            item {
                Column(
                    Modifier.fillMaxWidth().testTag("image-gen-scheme-page"),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) { apiSection() }
            }
        }
        ImageGenSettingsPage.STYLE -> MoReadSecondaryPage(
            title = stringResource(R.string.v134_style_page_title),
            onBack = backToHome
        ) {
            item {
                Column(Modifier.fillMaxWidth().testTag("image-gen-style-page")) { stylePage() }
            }
        }
        ImageGenSettingsPage.DIRECTOR -> {
            var directorMoreOpen by remember { mutableStateOf(false) }
            MoReadSecondaryPage(
                title = stringResource(R.string.v134_director_page_title),
                onBack = backToHome,
                actions = {
                    TextButton(
                        onClick = onImportDirectorAction,
                        modifier = Modifier.testTag("global-director-import")
                    ) {
                        Text(stringResource(R.string.v1398_director_import_btn))
                    }
                    Box {
                        IconButton(
                            onClick = { directorMoreOpen = true },
                            modifier = Modifier.testTag("global-director-top-more")
                        ) {
                            Icon(Icons.Outlined.MoreVert, contentDescription = null)
                        }
                        DropdownMenu(expanded = directorMoreOpen, onDismissRequest = { directorMoreOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.v1398_director_restore_builtins)) },
                                onClick = {
                                    directorMoreOpen = false
                                    onRestoreBuiltInDirectors()
                                },
                                modifier = Modifier.testTag("global-director-restore-builtins")
                            )
                        }
                    }
                }
            ) {
                item {
                    Column(Modifier.fillMaxWidth().testTag("image-gen-director-page")) { directorPage() }
                }
            }
        }
        ImageGenSettingsPage.LORE -> MoReadSecondaryPage(
            title = stringResource(R.string.v134_lore_page_title),
            onBack = backToHome
        ) {
            item {
                Column(Modifier.fillMaxWidth().testTag("image-gen-lore-page")) { lorePage() }
            }
        }
    }

    if (page == ImageGenSettingsPage.HOME && showDiagSheet) {
        DiagnosticsSheet(onDismiss = { showDiagSheet = false })
    }
}

@Composable
private fun ImageGenSettingsHome(
    global: ImageGenGlobalState,
    schemeSummary: String,
    onOpenPage: (ImageGenSettingsPage) -> Unit,
    onOpenDiagnostics: () -> Unit,
    onAnalysisEnabled: (Boolean) -> Unit,
    onImageConcurrencyChange: (Int) -> Unit,
    onMaxShotsPerChapterChange: (Int) -> Unit,
    onPlanningConcurrencyChange: (Int) -> Unit = {},
    promptModelSection: @Composable () -> Unit = {}
) {
    Column(
        modifier = Modifier.fillMaxWidth().testTag("image-gen-settings-screen"),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        MoReadSection(
            title = stringResource(R.string.v134_settings_section_api_defaults),
            icon = Icons.Outlined.Hub,
            tone = SemanticSlot.AI
        ) {
            MoReadRow(
                icon = Icons.Outlined.Hub,
                title = stringResource(R.string.v134_settings_scheme_title),
                subtitle = schemeSummary.ifBlank { stringResource(R.string.v134_settings_scheme_empty) },
                onClick = { onOpenPage(ImageGenSettingsPage.SCHEME) },
                modifier = Modifier.testTag("image-gen-settings-scheme")
            )
            MoReadRowDivider()
            MoReadSwitchRow(
                icon = Icons.Outlined.AutoAwesome,
                title = stringResource(R.string.v134_settings_analysis_title),
                subtitle = stringResource(R.string.v134_settings_analysis_subtitle),
                checked = global.analysis.enabled,
                enabled = !global.analysisBusy,
                onCheckedChange = onAnalysisEnabled,
                modifier = Modifier.testTag("image-gen-analysis-enabled")
            )
        }

        ImageGenExecutionSettingsCard(
            imageConcurrency = global.imageConcurrency,
            maxShotsPerChapter = global.maxShotsPerChapter,
            onImageConcurrencyChange = onImageConcurrencyChange,
            onMaxShotsPerChapterChange = onMaxShotsPerChapterChange,
            planningConcurrency = global.planningConcurrency,
            onPlanningConcurrencyChange = onPlanningConcurrencyChange
        )

        promptModelSection()

        MoReadSection(
            title = stringResource(R.string.v134_settings_section_creation_presets),
            icon = Icons.Outlined.Brush,
            tone = SemanticSlot.KNOWLEDGE
        ) {
            MoReadRow(
                icon = Icons.Outlined.Palette,
                title = stringResource(R.string.v134_settings_style_title),
                subtitle = globalStyleSummary(global),
                onClick = { onOpenPage(ImageGenSettingsPage.STYLE) },
                modifier = Modifier.testTag("image-gen-settings-style")
            )
            MoReadRowDivider()
            MoReadRow(
                icon = Icons.Outlined.AutoAwesome,
                title = stringResource(R.string.v134_settings_director_title),
                subtitle = directorPresetSummary(global.directorFile, global.stFile),
                onClick = { onOpenPage(ImageGenSettingsPage.DIRECTOR) },
                modifier = Modifier.testTag("image-gen-settings-director")
            )
            MoReadRowDivider()
            val globalWbMap = remember(global.globalWorldbooks) {
                global.globalWorldbooks.associateBy { it.id }
            }
            MoReadRow(
                icon = Icons.Outlined.Brush,
                title = stringResource(R.string.v134_settings_lore_title),
                subtitle = stringResource(
                    R.string.v134_settings_lore_summary,
                    global.globalLore.count { it.isEffectivelyEnabled(globalWbMap) },
                    global.globalLore.size
                ),
                onClick = { onOpenPage(ImageGenSettingsPage.LORE) },
                modifier = Modifier.testTag("image-gen-settings-lore")
            )
        }

        MoReadSection(
            title = stringResource(R.string.v134_settings_section_diagnostics),
            icon = Icons.Outlined.BugReport
        ) {
            MoReadRow(
                icon = Icons.Outlined.BugReport,
                title = stringResource(R.string.v134_settings_diag_title),
                subtitle = stringResource(R.string.v134_settings_diag_subtitle),
                onClick = onOpenDiagnostics,
                modifier = Modifier.testTag("image-gen-settings-diag")
            )
        }
    }
}

@Composable
private fun globalStyleSummary(global: ImageGenGlobalState): String {
    val active = global.styles.globalStyleId?.let { id -> global.styles.presets.firstOrNull { it.id == id } }
        ?: return stringResource(R.string.v134_settings_style_summary_unset)
    val name = stylePresetName(active)
    val size = stylePixelSizeDisplay(active.effectivePixelSize())
        ?: stringResource(R.string.style_preset_size_follow)
    return stringResource(R.string.v134_settings_style_summary, name, size)
}

@Composable
private fun directorPresetSummary(file: DirectorPresetFile, st: StDirectorPresetFile): String {
    val single = if (file.followModelType) {
        stringResource(R.string.dual_director_follow_model)
    } else {
        file.presets.firstOrNull { it.id == file.activePresetId }?.name
            ?: stringResource(R.string.director_preset_none)
    }
    val chapter = st.presets.firstOrNull { it.id == st.activePresetId }?.name
        ?: stringResource(R.string.dual_director_st_none)
    return stringResource(R.string.v134_settings_director_summary, single, chapter)
}
