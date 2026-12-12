package com.mozhi.reader.feature.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mozhi.reader.R
import com.mozhi.reader.feature.illustration.GlobalImageStorageSection
import com.mozhi.reader.ui.LocalSettingsPane
import com.mozhi.reader.ui.MoReadLayoutPolicy
import com.mozhi.reader.ui.components.*
import kotlinx.coroutines.launch

/** Route arguments remain readable for older bookmarks; routing now opens the service home. */
enum class ImageApiSettingsTab(val routeArg: String) {
    CHANNELS("channels"), ROUTING("routing"), STORAGE("storage");
    companion object {
        fun fromRoute(value: String?): ImageApiSettingsTab =
            entries.firstOrNull { it.routeArg.equals(value, true) } ?: CHANNELS
    }
}

internal enum class ImageServiceDestination { HOME, ADVANCED, STORAGE }
internal enum class ImageServiceSheet { PROVIDER, MODEL, KEY }

@Composable
fun ImageGenSettingsScreen(
    onBack: () -> Unit,
    initialTab: ImageApiSettingsTab = ImageApiSettingsTab.CHANNELS,
    storageTabContent: (@Composable () -> Unit)? = { GlobalImageStorageSection() },
    viewModel: ImageGenSettingsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    if (!state.isLoaded) {
        MoReadBackdrop { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
    } else {
        ImageGenSettingsContent(state, onBack, viewModel, activeTab = initialTab, storageTabContent = storageTabContent)
    }
}

@Composable
fun ImageGenSettingsContent(
    state: ImageGenSettingsUiState,
    onBack: () -> Unit,
    viewModel: ImageGenSettingsViewModel,
    showChrome: Boolean = true,
    activeTab: ImageApiSettingsTab = ImageApiSettingsTab.CHANNELS,
    @Suppress("UNUSED_PARAMETER") onTabChange: ((ImageApiSettingsTab) -> Unit)? = null,
    storageTabContent: (@Composable () -> Unit)? = null,
    extraBottomContent: (@Composable ColumnScope.() -> Unit)? = null
) {
    var destination by rememberSaveable(activeTab) {
        mutableStateOf(if (activeTab == ImageApiSettingsTab.STORAGE) ImageServiceDestination.STORAGE else ImageServiceDestination.HOME)
    }
    // The destination survives provider changes; fields and sheets never reuse another connection's drafts.
    key(state.settings.activePresetId, state.settings.provider) {
        ImageServiceContent(state, viewModel, showChrome, destination, { destination = it }, onBack,
            storageTabContent, extraBottomContent)
    }
}

@Composable
private fun ImageServiceContent(
    state: ImageGenSettingsUiState,
    viewModel: ImageGenSettingsViewModel,
    showChrome: Boolean,
    destination: ImageServiceDestination,
    navigate: (ImageServiceDestination) -> Unit,
    onBack: () -> Unit,
    storageContent: (@Composable () -> Unit)?,
    extraContent: (@Composable ColumnScope.() -> Unit)?
) {
    val settings = state.settings
    val drafts = rememberCommittedDrafts()
    val baseUrl = rememberCommittedTextFieldState(drafts, "baseUrl", settings.baseUrl, onCommit = viewModel::setBaseUrl)
    val model = rememberCommittedTextFieldState(drafts, "model", settings.model, onCommit = viewModel::setModel)
    val size = rememberCommittedTextFieldState(drafts, "size", settings.size, onCommit = viewModel::setSize)
    val workflow = rememberCommittedTextFieldState(drafts, "workflow", settings.workflow, trim = false, onCommit = viewModel::setWorkflow)
    val gate = rememberDraftSaveGate(drafts, viewModel::flushPendingWrites, viewModel::discardFailedWrites)
    fun afterDrafts(action: () -> Unit) = gate.run(action = action)
    fun leave() = gate.run(navigation = true) {
        if (destination == ImageServiceDestination.HOME) onBack() else navigate(ImageServiceDestination.HOME)
    }
    BackHandler(onBack = ::leave)
    DraftSaveDialogs(gate)
    var sheet by remember { mutableStateOf<ImageServiceSheet?>(null) }
    var presetAction by remember { mutableStateOf<ImageServicePresetAction?>(null) }
    var capability by remember(settings.baseUrl, settings.model, state.keyRevision) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(settings.activePresetId, settings.provider, settings.baseUrl, settings.model, state.keyRevision) {
        capability = viewModel.imageToImageCapability(settings)
    }
    val scope = rememberCoroutineScope()
    val fetch = { afterDrafts { viewModel.fetchModelCatalog(settings.activePresetId, settings.provider) } }
    if (state.modelCatalog.visible) {
        ImageModelCatalogDialog(state.modelCatalog, model.value.text, onSelect = { selected ->
            model.acceptExternalChange()
            model.edit(androidx.compose.ui.text.input.TextFieldValue(selected))
            afterDrafts { viewModel.dismissModelCatalog(); sheet = null }
        }, onRetry = fetch, onDismiss = { viewModel.dismissModelCatalog(); sheet = null })
    } else when (sheet) {
        ImageServiceSheet.PROVIDER -> ImageServiceProviderSheet(state, { sheet = null },
            onSelect = { provider -> afterDrafts { sheet = null; viewModel.setProvider(provider) } },
            onPreset = { id -> afterDrafts { sheet = null; viewModel.applyPreset(id) } })
        ImageServiceSheet.MODEL -> ImageServiceModelSheet(settings, { sheet = null }, onFetch = fetch) { selected ->
            model.edit(androidx.compose.ui.text.input.TextFieldValue(selected))
            afterDrafts { sheet = null }
        }
        ImageServiceSheet.KEY -> ImageServiceKeySheet(state, { sheet = null }, onSave = { raw ->
            scope.launch { if (viewModel.saveApiKey(raw).await()) sheet = null }
        }, onDelete = { scope.launch { if (viewModel.clearApiKey().await()) sheet = null } })
        null -> Unit
    }
    ImageServicePresetDialogs(presetAction, state, { presetAction = null }, ::afterDrafts, viewModel)
    val inPane = LocalSettingsPane.current
    val body: @Composable () -> Unit = {
        Column(Modifier.widthIn(max = if (inPane) 920.dp else MoReadLayoutPolicy.FormMaxWidthDp.dp).fillMaxSize()
            .then(if (showChrome) Modifier.statusBarsPadding() else Modifier).imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally) {
            if (showChrome) Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = ::leave, modifier = Modifier.testTag("image-service-back")) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.image_service_back))
                }
                Text(stringResource(when (destination) {
                    ImageServiceDestination.HOME -> R.string.image_api_title
                    ImageServiceDestination.ADVANCED -> R.string.image_service_advanced
                    ImageServiceDestination.STORAGE -> R.string.image_api_tab_storage
                }), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            }
            Column(Modifier.weight(1f).fillMaxWidth().testTag("image-settings-form")
                .verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 12.dp)
                .then(if (destination != ImageServiceDestination.ADVANCED) Modifier.navigationBarsPadding() else Modifier),
                verticalArrangement = Arrangement.spacedBy(18.dp)) {
                when (destination) {
                    ImageServiceDestination.HOME -> ImageServiceHome(state, capability,
                        onSheet = { sheet = it }, onFreeTier = { enabled -> afterDrafts {
                            drafts.acceptExternalChanges(); viewModel.setFreeTierOnly(enabled)
                        } }, onAdvanced = { afterDrafts { navigate(ImageServiceDestination.ADVANCED) } },
                        onStorage = { afterDrafts { navigate(ImageServiceDestination.STORAGE) } })
                    ImageServiceDestination.ADVANCED -> ImageServiceAdvancedPage(state, baseUrl, model, size, workflow,
                        ::afterDrafts, drafts::acceptExternalChanges, viewModel, fetch,
                        onPresetAction = { presetAction = it })
                    ImageServiceDestination.STORAGE -> { storageContent?.invoke(); extraContent?.invoke(this) }
                }
            }
            if (destination == ImageServiceDestination.ADVANCED) Surface(
                modifier = Modifier.fillMaxWidth().testTag("image-settings-save-bar")
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Button(onClick = { afterDrafts(viewModel::saveAllSettings) }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.image_service_save_current))
                    }
                }
            }
        }
    }
    if (showChrome) MoReadBackdrop { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) { body() } }
    else body()
}
