package com.mozhi.reader.feature.illustration

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mozhi.reader.R
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageBillingTier
import com.mozhi.reader.core.media.usesNovelAiDialect
import com.mozhi.reader.feature.settings.ImageGenSettingsContent
import com.mozhi.reader.feature.settings.ImageGenSettingsViewModel
import com.mozhi.reader.ui.LocalSettingsPane
import com.mozhi.reader.ui.MoReadLayoutPolicy
import com.mozhi.reader.ui.components.MoReadBackdrop
import com.mozhi.reader.ui.components.MoReadButton
import com.mozhi.reader.ui.components.MoReadButtonStyle
import com.mozhi.reader.ui.components.MoReadPill
import com.mozhi.reader.ui.components.asString
import com.mozhi.reader.ui.theme.MoReadSpacing
import com.mozhi.reader.ui.theme.fieldContainerColor
import com.mozhi.reader.ui.theme.sectionDivider

enum class DrawingWorkshopTab(val routeArg: String) {
    HOME("home"), STYLES("styles"), ADVANCED("advanced"),
    MATERIALS("materials"),
    LEXICON("lexicon"),
    PRESETS("presets"),
    API("api");

    companion object {
        fun fromRoute(value: String?): DrawingWorkshopTab =
            entries.firstOrNull { it.routeArg.equals(value, ignoreCase = true) } ?: HOME
    }
}

private enum class WorkshopMaterialSubTab { ASSETS, MACROS, CHANNELS }
private enum class WorkshopLexiconSubTab { PACKS, CUSTOM }

/** Category models, reusable generation presets, and optional advanced tools. */
@Composable
fun DrawingWorkshopScreen(
    onBack: () -> Unit,
    initialTab: DrawingWorkshopTab = DrawingWorkshopTab.HOME,
    onOpenImageApi: (() -> Unit)? = null,
    studioViewModel: ImageStudioViewModel = hiltViewModel(key = "drawing-workshop-global"),
    apiViewModel: ImageGenSettingsViewModel = hiltViewModel()
) {
    val studioState by studioViewModel.state.collectAsStateWithLifecycle()
    val apiState by apiViewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(studioViewModel) {
        studioViewModel.enter(0L, StudioEntry(page = StudioPage.GALLERY))
        studioViewModel.workbenchTab(WorkbenchTab.MATERIALS)
    }

    var activeTab by rememberSaveable(initialTab) {
        mutableStateOf(if (initialTab == DrawingWorkshopTab.API) DrawingWorkshopTab.HOME else initialTab)
    }
    var returnTab by rememberSaveable { mutableStateOf(DrawingWorkshopTab.ADVANCED) }
    val listStates = DrawingWorkshopTab.entries.associateWith { rememberLazyListState() }
    val openTab: (DrawingWorkshopTab) -> Unit = { target ->
        if (activeTab in listOf(DrawingWorkshopTab.HOME, DrawingWorkshopTab.STYLES, DrawingWorkshopTab.ADVANCED)) returnTab = activeTab
        activeTab = target
    }
    var generationBook by remember { mutableStateOf<StudioBookChoice?>(null) }
    var generationPurpose by remember { mutableStateOf(com.mozhi.reader.core.media.ImagePurpose.CG) }
    var showInlineApi by rememberSaveable(initialTab) { mutableStateOf(initialTab == DrawingWorkshopTab.API) }
    var materialSubTab by rememberSaveable { mutableStateOf(WorkshopMaterialSubTab.ASSETS) }
    var lexiconSubTab by rememberSaveable { mutableStateOf(WorkshopLexiconSubTab.PACKS) }

    val openApi: () -> Unit = {
        if (onOpenImageApi != null) onOpenImageApi() else showInlineApi = true
    }

    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val copiedToast = stringResource(R.string.drawing_workshop_copied_prompt)
    val inSettingsPane = LocalSettingsPane.current

    val isSubEditor = studioState.page == StudioPage.MATERIAL_EDITOR ||
        studioState.page == StudioPage.STYLE_EDITOR

    val navigateBack: () -> Unit = {
        when {
            showInlineApi -> showInlineApi = false
            studioState.page == StudioPage.MATERIAL_EDITOR || studioState.page == StudioPage.STYLE_EDITOR ->
                studioViewModel.back()
            activeTab == DrawingWorkshopTab.MATERIALS &&
                ((materialSubTab == WorkshopMaterialSubTab.MACROS && studioState.macroDraft != null) ||
                    (materialSubTab == WorkshopMaterialSubTab.CHANNELS && studioState.channelDraft != null)) -> {
                studioViewModel.editMacroRule(null)
                studioViewModel.editPromptChannel(null)
                studioViewModel.page(StudioPage.GALLERY)
            }
            activeTab == DrawingWorkshopTab.LEXICON &&
                lexiconSubTab == WorkshopLexiconSubTab.CUSTOM && studioState.customEntryDraft != null -> {
                studioViewModel.editCustomEntry(null)
                studioViewModel.page(StudioPage.GALLERY)
            }
            activeTab in listOf(DrawingWorkshopTab.MATERIALS, DrawingWorkshopTab.LEXICON, DrawingWorkshopTab.PRESETS) -> {
                activeTab = returnTab; studioViewModel.page(StudioPage.GALLERY)
            }
            activeTab != DrawingWorkshopTab.HOME -> { activeTab = DrawingWorkshopTab.HOME; studioViewModel.page(StudioPage.GALLERY) }
            else -> onBack()
        }
    }
    BackHandler(enabled = showInlineApi || isSubEditor || activeTab != DrawingWorkshopTab.HOME, onBack = navigateBack)

    val preferences = remember { context.getSharedPreferences("image-studio-notices", 0) }
    var uploadStyle by remember { mutableStateOf(false) }
    var rights by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { studioViewModel.importReference(it, uploadStyle) }
    }
    if (rights) AlertDialog(onDismissRequest = { rights = false },
        text = { Text(stringResource(R.string.image_studio_rights)) },
        confirmButton = { TextButton(onClick = {
            rights = false; preferences.edit().putBoolean("rights", true).apply(); picker.launch("image/*")
        }) { Text(stringResource(R.string.image_studio_continue)) } })
    val actions = rememberStudioActions(
        viewModel = studioViewModel,
        state = studioState,
        onDismiss = onBack,
        onUpload = { style ->
            uploadStyle = style
            if (preferences.getBoolean("rights", false)) picker.launch("image/*") else rights = true
        },
        onOpenSettings = {
            studioViewModel.page(StudioPage.GALLERY)
            openApi()
        },
        onOpenWorkshop = {
            showInlineApi = false
            openTab(DrawingWorkshopTab.MATERIALS)
        }
    ).copy(
        openMacroRules = {
            studioViewModel.page(StudioPage.GALLERY)
            openTab(DrawingWorkshopTab.MATERIALS)
            materialSubTab = WorkshopMaterialSubTab.MACROS
        },
        openPromptChannels = {
            studioViewModel.page(StudioPage.GALLERY)
            openTab(DrawingWorkshopTab.MATERIALS)
            materialSubTab = WorkshopMaterialSubTab.CHANNELS
        },
        openCustomLexicon = {
            studioViewModel.page(StudioPage.GALLERY)
            openTab(DrawingWorkshopTab.LEXICON)
            lexiconSubTab = WorkshopLexiconSubTab.CUSTOM
        },
        openLexicon = {
            studioViewModel.page(StudioPage.GALLERY)
            openTab(DrawingWorkshopTab.LEXICON)
            lexiconSubTab = WorkshopLexiconSubTab.PACKS
        }
    )

    generationBook?.let { book -> ImageStudio(book.id,
        StudioEntry(page = StudioPage.GENERATE, purpose = generationPurpose),
        onDismiss = { generationBook = null }) }
    if (showInlineApi) {
        com.mozhi.reader.feature.settings.ImageGenSettingsScreen(
            onBack = { showInlineApi = false; studioViewModel.refreshService() },
            storageTabContent = { GlobalImageStorageSection(studioViewModel) },
            viewModel = apiViewModel
        )
        return
    }

    MoReadBackdrop {
        Box(Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .widthIn(max = if (inSettingsPane) 920.dp else MoReadLayoutPolicy.FormMaxWidthDp.dp)
                    .fillMaxSize()
                    .statusBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IconButton(onClick = navigateBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.drawing_workshop_back))
                    }
                    Text(
                        stringResource(R.string.workshop_global_assets_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    MoReadPill(stringResource(R.string.drawing_workshop_badge))
                    Spacer(Modifier.size(4.dp))
                }

                if (!isSubEditor) {
                    WorkshopPrimaryTabBar(
                        activeTab = activeTab,
                        onSelect = { tab ->
                            activeTab = tab
                            studioViewModel.refreshService()
                        }
                    )
                }
                HorizontalDivider(color = sectionDivider())

                when {
                    studioState.page == StudioPage.MATERIAL_EDITOR -> {
                        Box(Modifier.weight(1f).fillMaxWidth().imePadding()) {
                            Column(Modifier.fillMaxSize()) {
                                LazyColumn(
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
                                    verticalArrangement = Arrangement.spacedBy(MoReadSpacing.m)
                                ) {
                                    studioState.error?.let { err ->
                                        item("editor-error") {
                                            Text(err.asString(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                    materialEditorPage(studioState, actions)
                                }
                                MoReadButton(
                                    text = stringResource(R.string.image_studio_material_save),
                                    onClick = actions.saveMaterialDraft,
                                    enabled = studioState.canSaveMaterial,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .navigationBarsPadding()
                                        .padding(horizontal = 18.dp, vertical = 10.dp)
                                )
                            }
                        }
                    }
                    studioState.page == StudioPage.STYLE_EDITOR -> {
                        Box(Modifier.weight(1f).fillMaxWidth().imePadding()) {
                            Column(Modifier.fillMaxSize()) {
                                LazyColumn(
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
                                    verticalArrangement = Arrangement.spacedBy(MoReadSpacing.m)
                                ) {
                                    studioState.error?.let { err ->
                                        item("style-editor-error") {
                                            Text(err.asString(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                    styleEditorPage(studioState, actions)
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .navigationBarsPadding()
                                        .padding(horizontal = 18.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(MoReadSpacing.m)
                                ) {
                                    MoReadButton(
                                        text = stringResource(R.string.image_studio_save_template_draft),
                                        onClick = actions.saveStyleEditor,
                                        enabled = studioState.canSaveStyleEditor,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                    else -> {
                        if (studioState.loading || studioState.busy) {
                            LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
                        }
                        if (activeTab == DrawingWorkshopTab.MATERIALS) {
                            WorkshopSubTabStrip(
                                items = listOf(
                                    WorkshopMaterialSubTab.ASSETS to stringResource(R.string.drawing_workshop_sub_assets),
                                    WorkshopMaterialSubTab.MACROS to stringResource(R.string.drawing_workshop_sub_macros),
                                    WorkshopMaterialSubTab.CHANNELS to stringResource(R.string.drawing_workshop_sub_channels)
                                ),
                                selected = materialSubTab,
                                onSelect = { materialSubTab = it }
                            )
                        } else if (activeTab == DrawingWorkshopTab.LEXICON) {
                            WorkshopSubTabStrip(
                                items = listOf(
                                    WorkshopLexiconSubTab.PACKS to stringResource(R.string.drawing_workshop_sub_lexicon),
                                    WorkshopLexiconSubTab.CUSTOM to stringResource(R.string.drawing_workshop_sub_custom_tags)
                                ),
                                selected = lexiconSubTab,
                                onSelect = { lexiconSubTab = it }
                            )
                        }

                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth().testTag("workshop-list"),
                            state = listStates.getValue(activeTab),
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(MoReadSpacing.m)
                        ) {
                            studioState.error?.let { err ->
                                item("workshop-error") {
                                    Text(err.asString(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            when (activeTab) {
                                DrawingWorkshopTab.HOME -> workshopHome(studioState, actions,
                                    { book, purpose -> generationPurpose = purpose; generationBook = book })
                                DrawingWorkshopTab.STYLES -> {
                                    item { Hint(stringResource(R.string.image_workflow_presets_hint)) }
                                    stylePage(studioState, actions.copy(applyTemplate = actions.editStyle))
                                }
                                DrawingWorkshopTab.ADVANCED -> workshopAdvanced(openTab)
                                DrawingWorkshopTab.MATERIALS -> when (materialSubTab) {
                                    WorkshopMaterialSubTab.ASSETS -> materialsPage(
                                        state = studioState,
                                        actions = actions,
                                        showBookArchiveExtract = false,
                                        showHubChips = false,
                                        isGlobalWorkshop = true,
                                        onCopyPrompt = { material ->
                                            val text = studioViewModel.materialPromptPreview(material)
                                                .ifBlank { material.positive }
                                                .ifBlank { material.tags }
                                            if (text.isNotBlank()) {
                                                clipboard.setText(AnnotatedString(text))
                                                Toast.makeText(context, copiedToast, Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    )
                                    WorkshopMaterialSubTab.MACROS -> macroRulesPage(studioState, actions)
                                    WorkshopMaterialSubTab.CHANNELS -> promptChannelsPage(studioState, actions)
                                }
                                DrawingWorkshopTab.LEXICON -> when (lexiconSubTab) {
                                    WorkshopLexiconSubTab.PACKS -> lexiconPage(studioState, actions, showCustomButton = false)
                                    WorkshopLexiconSubTab.CUSTOM -> customLexiconPage(studioState, actions)
                                }
                                DrawingWorkshopTab.PRESETS -> presetPage(studioState, actions)
                                DrawingWorkshopTab.API -> Unit
                            }
                        }

                        val subDraftButton: Pair<String, Pair<Boolean, () -> Unit>>? = when {
                            activeTab == DrawingWorkshopTab.MATERIALS &&
                                materialSubTab == WorkshopMaterialSubTab.MACROS &&
                                studioState.macroDraft != null ->
                                stringResource(R.string.image_studio_macro_save) to
                                    (studioState.canSaveMacroDraft to actions.saveMacroDraft)
                            activeTab == DrawingWorkshopTab.MATERIALS &&
                                materialSubTab == WorkshopMaterialSubTab.CHANNELS &&
                                studioState.channelDraft != null ->
                                stringResource(R.string.image_studio_channel_save) to
                                    (studioState.canSaveChannelDraft to actions.saveChannelDraft)
                            activeTab == DrawingWorkshopTab.LEXICON &&
                                lexiconSubTab == WorkshopLexiconSubTab.CUSTOM &&
                                studioState.customEntryDraft != null ->
                                stringResource(R.string.image_studio_custom_tag_save) to
                                    (studioState.canSaveCustomEntry to actions.saveCustomEntry)
                            else -> null
                        }
                        if (subDraftButton != null) {
                            val (btnLabel, pair) = subDraftButton
                            MoReadButton(
                                text = btnLabel,
                                onClick = pair.second,
                                enabled = pair.first,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .navigationBarsPadding()
                                    .padding(horizontal = 18.dp, vertical = 10.dp)
                            )
                        } else if (activeTab != DrawingWorkshopTab.HOME) {
                            WorkshopApiStatusBar(
                                apiState = apiState,
                                onClick = openApi
                            )
                        }
                    }
                }
            }
        }
    }
}
