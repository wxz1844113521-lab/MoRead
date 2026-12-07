package com.mozhi.reader.feature.illustration

import android.widget.Toast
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
    MATERIALS("materials"),
    LEXICON("lexicon"),
    PRESETS("presets"),
    API("api");

    companion object {
        fun fromRoute(value: String?): DrawingWorkshopTab =
            entries.firstOrNull { it.routeArg.equals(value, ignoreCase = true) } ?: MATERIALS
    }
}

private enum class WorkshopMaterialSubTab { ASSETS, MACROS, CHANNELS }
private enum class WorkshopLexiconSubTab { PACKS, CUSTOM, STYLES }

/**
 * 全局「绘画助手工坊」：采用 4 主页签 + 2 级子分段 + 底部常驻 API 状态栏的紧凑结构，
 * 把跨书复用的素材/宏规则/通道、Danbooru 词库与画风模板、预设包、以及生图 API & 存储配置
 * 收拢到一个统一工作台，避免在书籍插图页或 AI 伴读页多处分散重复。
 */
@Composable
fun DrawingWorkshopScreen(
    onBack: () -> Unit,
    initialTab: DrawingWorkshopTab = DrawingWorkshopTab.MATERIALS,
    studioViewModel: ImageStudioViewModel = hiltViewModel(key = "drawing-workshop-global"),
    apiViewModel: ImageGenSettingsViewModel = hiltViewModel()
) {
    val studioState by studioViewModel.state.collectAsStateWithLifecycle()
    val apiState by apiViewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(studioViewModel) {
        studioViewModel.enter(0L, StudioEntry(page = StudioPage.GALLERY))
        studioViewModel.workbenchTab(WorkbenchTab.MATERIALS)
    }

    var activeTab by rememberSaveable(initialTab) { mutableStateOf(initialTab) }
    var materialSubTab by rememberSaveable { mutableStateOf(WorkshopMaterialSubTab.ASSETS) }
    var lexiconSubTab by rememberSaveable { mutableStateOf(WorkshopLexiconSubTab.PACKS) }

    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val copiedToast = stringResource(R.string.drawing_workshop_copied_prompt)
    val inSettingsPane = LocalSettingsPane.current

    val isSubEditor = studioState.page == StudioPage.MATERIAL_EDITOR ||
        studioState.page == StudioPage.STYLE_EDITOR

    val navigateBack: () -> Unit = {
        when {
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
            activeTab == DrawingWorkshopTab.API -> {
                scope.launch {
                    apiViewModel.flushPendingWrites()
                    onBack()
                }
            }
            else -> onBack()
        }
    }
    if (activeTab != DrawingWorkshopTab.API || isSubEditor) {
        BackHandler(onBack = navigateBack)
    }

    val actions = rememberStudioActions(
        viewModel = studioViewModel,
        state = studioState,
        onDismiss = onBack,
        onOpenSettings = {
            studioViewModel.page(StudioPage.GALLERY)
            activeTab = DrawingWorkshopTab.API
        },
        onOpenWorkshop = { activeTab = DrawingWorkshopTab.MATERIALS }
    ).copy(
        openMacroRules = {
            studioViewModel.page(StudioPage.GALLERY)
            activeTab = DrawingWorkshopTab.MATERIALS
            materialSubTab = WorkshopMaterialSubTab.MACROS
        },
        openPromptChannels = {
            studioViewModel.page(StudioPage.GALLERY)
            activeTab = DrawingWorkshopTab.MATERIALS
            materialSubTab = WorkshopMaterialSubTab.CHANNELS
        },
        openCustomLexicon = {
            studioViewModel.page(StudioPage.GALLERY)
            activeTab = DrawingWorkshopTab.LEXICON
            lexiconSubTab = WorkshopLexiconSubTab.CUSTOM
        },
        openLexicon = {
            studioViewModel.page(StudioPage.GALLERY)
            activeTab = DrawingWorkshopTab.LEXICON
            lexiconSubTab = WorkshopLexiconSubTab.PACKS
        }
    )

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
                        stringResource(R.string.drawing_workshop_title),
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
                            if (tab == DrawingWorkshopTab.API) {
                                scope.launch { apiViewModel.flushPendingWrites() }
                            } else {
                                studioViewModel.refreshService()
                            }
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
                                        text = stringResource(R.string.image_studio_sample),
                                        onClick = actions.sample,
                                        style = MoReadButtonStyle.Tonal,
                                        icon = Icons.Outlined.AutoAwesome,
                                        enabled = !studioState.busy && studioState.configured && studioState.hasStyleEditorContent
                                    )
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
                    activeTab == DrawingWorkshopTab.API -> {
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            if (!apiState.isLoaded) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator()
                                }
                            } else {
                                androidx.compose.runtime.key(apiState.settings.activePresetId, apiState.settings.provider) {
                                    ImageGenSettingsContent(
                                        state = apiState,
                                        onBack = onBack,
                                        viewModel = apiViewModel,
                                        showChrome = false,
                                        extraBottomContent = {
                                            StorageQualitySection(studioState, actions)
                                        }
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
                                    WorkshopLexiconSubTab.CUSTOM to stringResource(R.string.drawing_workshop_sub_custom_tags),
                                    WorkshopLexiconSubTab.STYLES to stringResource(R.string.drawing_workshop_sub_styles)
                                ),
                                selected = lexiconSubTab,
                                onSelect = { lexiconSubTab = it }
                            )
                        }

                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth().testTag("workshop-list"),
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(MoReadSpacing.m)
                        ) {
                            studioState.error?.let { err ->
                                item("workshop-error") {
                                    Text(err.asString(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            when (activeTab) {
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
                                    WorkshopLexiconSubTab.STYLES -> stylePage(studioState, actions)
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
                        } else {
                            WorkshopApiStatusBar(
                                apiState = apiState,
                                onClick = { activeTab = DrawingWorkshopTab.API }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkshopPrimaryTabBar(
    activeTab: DrawingWorkshopTab,
    onSelect: (DrawingWorkshopTab) -> Unit
) {
    val tabs = listOf(
        DrawingWorkshopTab.MATERIALS to stringResource(R.string.drawing_workshop_tab_materials),
        DrawingWorkshopTab.LEXICON to stringResource(R.string.drawing_workshop_tab_lexicon),
        DrawingWorkshopTab.PRESETS to stringResource(R.string.drawing_workshop_tab_presets),
        DrawingWorkshopTab.API to stringResource(R.string.drawing_workshop_tab_api)
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .testTag("workshop-primary-tabs"),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        tabs.forEach { (tab, label) ->
            val selected = tab == activeTab
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (selected) MaterialTheme.colorScheme.primaryContainer
                        else fieldContainerColor()
                    )
                    .then(
                        if (selected) Modifier.border(
                            1.dp,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                            RoundedCornerShape(10.dp)
                        ) else Modifier
                    )
                    .clickable { onSelect(tab) }
                    .padding(vertical = 8.dp, horizontal = 4.dp)
                    .testTag("workshop-tab-${tab.routeArg}"),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun <T> WorkshopSubTabStrip(
    items: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items.forEach { (item, label) ->
            val active = item == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(
                        if (active) MaterialTheme.colorScheme.secondaryContainer
                        else fieldContainerColor()
                    )
                    .clickable { onSelect(item) }
                    .padding(vertical = 7.dp, horizontal = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (active) MaterialTheme.colorScheme.onSecondaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun WorkshopApiStatusBar(
    apiState: com.mozhi.reader.feature.settings.ImageGenSettingsUiState,
    onClick: () -> Unit
) {
    val settings = apiState.settings
    val configured = apiState.isLoaded && (apiState.hasApiKey || settings.provider == ImageApiProvider.SD_WEBUI)
    val dotColor = when {
        !configured -> MaterialTheme.colorScheme.error
        settings.usesNovelAiDialect() && settings.estimatedBillingTier() == ImageBillingTier.PAID_ANLAS ->
            MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.primary
    }
    val statusText = if (!configured) {
        stringResource(R.string.drawing_workshop_status_unconfigured)
    } else {
        stringResource(
            R.string.drawing_workshop_status_active,
            settings.provider.labelShort(),
            settings.model.ifBlank { settings.effectiveSize }
        )
    }
    Surface(
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("workshop-status-bar")
    ) {
        Column {
            HorizontalDivider(color = sectionDivider())
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ImageApiProvider.labelShort(): String = stringResource(
    when (this) {
        ImageApiProvider.OPENAI_IMAGES -> R.string.image_gen_provider_openai_images
        ImageApiProvider.OPENAI_CHAT -> R.string.image_gen_provider_openai_chat
        ImageApiProvider.NOVELAI -> R.string.image_gen_provider_novelai
        ImageApiProvider.SD_WEBUI -> R.string.image_gen_provider_sd_webui
        ImageApiProvider.GEMINI -> R.string.image_gen_provider_gemini
        ImageApiProvider.GROK -> R.string.image_gen_provider_grok
        ImageApiProvider.COMFYUI -> R.string.image_gen_provider_comfyui
    }
)
