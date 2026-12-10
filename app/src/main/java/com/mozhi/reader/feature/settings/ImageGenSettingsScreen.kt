package com.mozhi.reader.feature.settings

import com.mozhi.reader.ui.components.committedDraft
import com.mozhi.reader.ui.components.rememberCommittedTextFieldState
import com.mozhi.reader.ui.components.rememberCommittedDrafts
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.platform.LocalFocusManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import androidx.compose.ui.res.stringResource
import com.mozhi.reader.R
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiPreset
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.ImageBillingTier
import com.mozhi.reader.core.media.NOVELAI_SAMPLERS
import com.mozhi.reader.core.media.aspectRatioOptions
import com.mozhi.reader.core.media.requiresApiKey
import com.mozhi.reader.core.media.requiresModel
import com.mozhi.reader.core.media.resolutionOptions
import com.mozhi.reader.core.media.sizeOptions
import com.mozhi.reader.core.media.usesNovelAiDialect
import com.mozhi.reader.core.media.usesPassThroughRelay
import com.mozhi.reader.feature.illustration.GlobalImageStorageSection
import com.mozhi.reader.ui.LocalSettingsPane
import com.mozhi.reader.ui.MoReadLayoutPolicy
import com.mozhi.reader.ui.components.MoReadBackdrop
import com.mozhi.reader.ui.components.MoReadBlock
import com.mozhi.reader.ui.components.MoReadDisclosureRow
import com.mozhi.reader.ui.components.MoReadRowDivider
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.components.MoReadSegmented
import com.mozhi.reader.ui.theme.SemanticSlot
import com.mozhi.reader.ui.theme.fieldContainerColor
import com.mozhi.reader.ui.theme.sectionDivider
import java.util.Locale
import kotlin.math.roundToInt

enum class ImageApiSettingsTab(val routeArg: String) {
    CHANNELS("channels"),
    ROUTING("routing"),
    STORAGE("storage");

    companion object {
        fun fromRoute(value: String?): ImageApiSettingsTab =
            entries.firstOrNull { it.routeArg.equals(value, ignoreCase = true) } ?: CHANNELS
    }
}

/**
 * 独立「生图 API 与存储」设置页：拆为「渠道与参数 / 多用途分流 / 存储与画质」三个页签，
 * 全部采用 MoReadSection 素面卡片与工作台对齐。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ImageGenSettingsScreen(
    onBack: () -> Unit,
    initialTab: ImageApiSettingsTab = ImageApiSettingsTab.CHANNELS,
    storageTabContent: (@Composable () -> Unit)? = { GlobalImageStorageSection() },
    viewModel: ImageGenSettingsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    if (!state.isLoaded) {
        MoReadBackdrop {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
        return
    }
    var activeTab by rememberSaveable(initialTab) { mutableStateOf(initialTab) }
    // Recreate fields only after DataStore delivers the complete destination selection.
    // A preset/provider transition cannot reuse a field waiting for the old write echo.
    key(state.settings.activePresetId, state.settings.provider) {
        ImageGenSettingsContent(
            state = state,
            onBack = onBack,
            viewModel = viewModel,
            activeTab = activeTab,
            onTabChange = { activeTab = it },
            storageTabContent = storageTabContent
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ImageGenSettingsContent(
    state: ImageGenSettingsUiState,
    onBack: () -> Unit,
    viewModel: ImageGenSettingsViewModel,
    showChrome: Boolean = true,
    activeTab: ImageApiSettingsTab = ImageApiSettingsTab.CHANNELS,
    onTabChange: ((ImageApiSettingsTab) -> Unit)? = null,
    storageTabContent: (@Composable () -> Unit)? = null,
    extraBottomContent: (@Composable ColumnScope.() -> Unit)? = null
) {
    val settings = state.settings
    val activePreset = state.presets.firstOrNull { it.id == settings.activePresetId }
    val drafts = rememberCommittedDrafts()
    val focusManager = LocalFocusManager.current
    val baseUrlDraft = rememberCommittedTextFieldState(drafts, "baseUrl", settings.baseUrl,
        trim = true, onCommit = { viewModel.setBaseUrl(it) })
    val modelDraft = rememberCommittedTextFieldState(drafts, "model", settings.model,
        trim = true, onCommit = viewModel::setModel)
    val sizeDraft = rememberCommittedTextFieldState(drafts, "size", settings.size,
        trim = true, onCommit = viewModel::setSize)
    var apiKeyInput by remember { mutableStateOf("") }
    var showPresetDialog by remember { mutableStateOf(false) }
    var showPresetPicker by remember { mutableStateOf(false) }
    var showNewDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<ImageApiPreset?>(null) }
    var deleteTarget by remember { mutableStateOf<ImageApiPreset?>(null) }
    var billingConfirmationSummary by remember { mutableStateOf<String?>(null) }
    val saveGate = rememberDraftSaveGate(drafts, viewModel::flushPendingWrites, viewModel::discardFailedWrites)
    fun afterDrafts(action: () -> Unit) { saveGate.run(action = action) }
    fun leaveAfterDrafts(action: () -> Unit) { saveGate.run(navigation = true, action = action) }
    BackHandler { leaveAfterDrafts(onBack) }
    DraftSaveDialogs(saveGate)

    if (state.modelCatalog.visible) {
        ImageModelCatalogDialog(state.modelCatalog, modelDraft.value.text,
            onSelect = { model ->
                modelDraft.acceptExternalChange()
                modelDraft.edit(androidx.compose.ui.text.input.TextFieldValue(model))
                modelDraft.commit()
                viewModel.dismissModelCatalog()
            },
            onRetry = { afterDrafts { viewModel.fetchModelCatalog(settings.activePresetId, settings.provider) } },
            onDismiss = viewModel::dismissModelCatalog)
    }

    if (showPresetDialog || showNewDialog) {
        PresetNameDialog(
            title = if (showNewDialog) "新建生图方案" else "另存为新方案",
            initialName = ImageApiSettingsStore.suggestedPresetName(settings.provider, state.presets),
            initialProvider = settings.provider,
            chooseProvider = showNewDialog,
            onDismiss = { showPresetDialog = false; showNewDialog = false },
            onConfirm = { name, provider ->
                val createBlank = showNewDialog
                showPresetDialog = false
                showNewDialog = false
                afterDrafts {
                    if (createBlank) viewModel.newPreset(provider, name) else viewModel.savePreset(name)
                }
            }
        )
    }
    if (showPresetPicker) {
        ImagePresetListDialog(
            presets = state.presets,
            activePresetId = settings.activePresetId,
            providerLabel = { it.label() },
            onActivate = { preset ->
                showPresetPicker = false
                afterDrafts { viewModel.applyPreset(preset.id) }
            },
            onEdit = { preset ->
                showPresetPicker = false
                afterDrafts { viewModel.applyPreset(preset.id) }
            },
            onRename = { renameTarget = it },
            onDelete = { deleteTarget = it },
            onDismiss = { showPresetPicker = false }
        )
    }
    renameTarget?.let { target ->
        PresetNameDialog("重命名方案", target.name, target.provider, false,
            onDismiss = { renameTarget = null },
            onConfirm = { name, _ ->
                renameTarget = null
                afterDrafts { viewModel.renamePreset(target.id, name) }
            })
    }
    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除「${target.name}」？") },
            text = { Text("此方案的参数和独立 Key 会一并删除。删除正在启用的方案后，将启用列表中的下一套方案；列表为空时清空当前配置。") },
            confirmButton = { TextButton(onClick = {
                deleteTarget = null
                afterDrafts { viewModel.deletePreset(target.id) }
            }) { Text("删除") } },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("取消") } }
        )
    }
    billingConfirmationSummary?.let { summary ->
        AlertDialog(
            onDismissRequest = { billingConfirmationSummary = null },
            title = { Text(stringResource(R.string.image_billing_confirm_title)) },
            text = {
                Text(stringResource(R.string.image_billing_confirm_message, summary))
            },
            confirmButton = {
                TextButton(onClick = {
                    billingConfirmationSummary = null
                    viewModel.testGenerate(allowPaidRequest = true)
                }) {
                    Text(stringResource(R.string.image_billing_confirm_continue))
                }
            },
            dismissButton = {
                TextButton(onClick = { billingConfirmationSummary = null }) {
                    Text(stringResource(R.string.image_billing_confirm_cancel))
                }
            }
        )
    }

    var localTab by rememberSaveable { mutableStateOf(activeTab) }
    val selectedTab = if (onTabChange != null) activeTab else localTab
    val selectTab: (ImageApiSettingsTab) -> Unit = { tab ->
        if (onTabChange != null) onTabChange(tab) else localTab = tab
    }
    val inSettingsPane = LocalSettingsPane.current
    val fieldShape = RoundedCornerShape(12.dp)

    val body: @Composable () -> Unit = {
        Box(Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .widthIn(max = if (inSettingsPane) 920.dp else MoReadLayoutPolicy.FormMaxWidthDp.dp)
                    .fillMaxSize()
                    .then(if (showChrome) Modifier.statusBarsPadding() else Modifier)
                    .imePadding()
            ) {
                if (showChrome) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { leaveAfterDrafts(onBack) }) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
                        }
                        Text(
                            stringResource(R.string.image_api_title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .testTag("image-settings-form")
                        // 二级页不进 Scaffold 的 contentPadding；让滚动区跟随输入法收缩，
                        // 固定底栏由外层 imePadding 一次性抬到键盘上方。
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 10.dp)
                        .then(if (selectedTab == ImageApiSettingsTab.STORAGE) Modifier.navigationBarsPadding() else Modifier),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    if (showChrome || storageTabContent != null) {
                        ImageApiTabBar(
                            selected = selectedTab,
                            showStorage = storageTabContent != null || extraBottomContent != null,
                            onSelect = selectTab
                        )
                    }
                    when (selectedTab) {
                        ImageApiSettingsTab.CHANNELS -> {
                        MoReadSection(
                            title = stringResource(R.string.image_api_section_active),
                            icon = Icons.Outlined.AutoAwesome,
                            tone = SemanticSlot.AI,
                            footer = "每套方案独立保存参数、提示词和 API Key。同一服务商可创建多套方案，任意时刻只启用一套。"
                        ) {
                            MoReadBlock {
                                Text("当前正在使用", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(activePreset?.name ?: "当前配置（尚未命名）", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${settings.provider.label()} · ${settings.model.ifBlank { "默认模型" }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    settings.billingSummary(),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (settings.usesNovelAiDialect() && settings.estimatedBillingTier() == ImageBillingTier.PAID_ANLAS)
                                        MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                                )
                                OutlinedButton(
                                    onClick = {
                                        afterDrafts {
                                            val billing = settings.billingDecision()
                                            if (billing.requiresManualConfirmation) {
                                                billingConfirmationSummary = billing.summary
                                            } else {
                                                viewModel.testGenerate()
                                            }
                                        }
                                    },
                                    enabled = !state.isTesting,
                                    shape = fieldShape
                                ) {
                                    if (state.isTesting) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                    else Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (state.isTesting) "正在生成…" else "测试生图")
                                }
                                state.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                                state.testImagePath?.let { path ->
                                    AsyncImage(
                                        model = path,
                                        contentDescription = "当前方案测试图片",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp).clip(fieldShape)
                                    )
                                }
                            }
                        }

                        ImagePresetSection(
                            activeName = activePreset?.name ?: settings.provider.label(),
                            presetCount = state.presets.size,
                            onOpen = { showPresetPicker = true },
                            onCreate = { showNewDialog = true }
                        )

                        MoReadSection(
                            title = stringResource(R.string.image_api_section_editor),
                            icon = Icons.Outlined.Tune,
                            tone = SemanticSlot.READING
                        ) {
                            MoReadBlock {
                                Text("当前方案参数编辑", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)

                                var providerMenuExpanded by remember { mutableStateOf(false) }
                                ExposedDropdownMenuBox(
                                    expanded = providerMenuExpanded,
                                    onExpandedChange = { providerMenuExpanded = it }
                                ) {
                                    OutlinedTextField(
                                        value = settings.provider.label(),
                                        onValueChange = {},
                                        readOnly = true,
                                        label = { Text("服务商") },
                                        shape = fieldShape,
                                        trailingIcon = {
                                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = providerMenuExpanded)
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .menuAnchor()
                                    )
                                    ExposedDropdownMenu(
                                        expanded = providerMenuExpanded,
                                        onDismissRequest = { providerMenuExpanded = false }
                                    ) {
                                        ImageApiProvider.entries.forEach { provider ->
                                            val badges = buildList {
                                                if (provider in state.savedProviders) add("已填配置")
                                                if (provider in state.savedKeyProviders) add("已存Key")
                                            }.joinToString("·")
                                            DropdownMenuItem(
                                                text = {
                                                    Text(if (badges.isBlank()) provider.label() else "${provider.label()}（$badges）")
                                                },
                                                onClick = {
                                                    providerMenuExpanded = false
                                                    afterDrafts { viewModel.setProvider(provider) }
                                                }
                                            )
                                        }
                                    }
                                }

                                OutlinedTextField(
                                    value = baseUrlDraft.value,
                                    onValueChange = baseUrlDraft::edit,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                                    label = { Text("Base URL") },
                                    shape = fieldShape,
                                    supportingText = {
                                        Text(
                                            when (settings.provider) {
                                                ImageApiProvider.NOVELAI -> "官方为 https://image.novelai.net"
                                                else -> "OpenAI 官方或任意兼容中转，如 https://api.openai.com/v1"
                                            }
                                        )
                                    },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth().committedDraft(baseUrlDraft)
                                )

                                OutlinedTextField(
                                    value = apiKeyInput,
                                    onValueChange = { apiKeyInput = it },
                                    label = { Text("当前方案 API Key") },
                                    shape = fieldShape,
                                    visualTransformation = PasswordVisualTransformation(),
                                    supportingText = {
                                        Text(
                                            when {
                                                !settings.provider.requiresApiKey() ->
                                                    stringResource(R.string.image_gen_key_optional)
                                                state.hasApiKey -> stringResource(R.string.image_gen_key_saved)
                                                else -> stringResource(R.string.image_gen_key_missing)
                                            }
                                        )
                                    },
                                    singleLine = true,
                                    trailingIcon = {
                                        TextButton(
                                            onClick = {
                                                val pendingKey = apiKeyInput
                                                afterDrafts {
                                                    viewModel.saveApiKey(pendingKey)
                                                    if (apiKeyInput == pendingKey) apiKeyInput = ""
                                                }
                                            },
                                            enabled = apiKeyInput.isNotBlank()
                                        ) { Text("保存") }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                if (state.hasApiKey) {
                                    TextButton(onClick = {
                                        afterDrafts {
                                            apiKeyInput = ""
                                            viewModel.clearApiKey()
                                        }
                                    }) { Text("删除当前方案的 Key") }
                                }

                                ImageModelField(settings, modelDraft, state.modelCatalog.loading) {
                                    val pendingKey = apiKeyInput
                                    afterDrafts {
                                        if (pendingKey.isNotBlank()) {
                                            viewModel.saveApiKey(pendingKey)
                                            if (apiKeyInput == pendingKey) apiKeyInput = ""
                                        }
                                        viewModel.fetchModelCatalog(settings.activePresetId, settings.provider)
                                    }
                                }

                                val sizeOptions = settings.sizeOptions()
                                if (sizeOptions.isNotEmpty()) {
                                    var sizeMenuExpanded by remember { mutableStateOf(false) }
                                    Box {
                                        OutlinedTextField(
                                            value = sizeDraft.value,
                                            onValueChange = sizeDraft::edit,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
                                            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                                            label = { Text("图片尺寸") },
                                            shape = fieldShape,
                                            placeholder = { Text(settings.effectiveSize) },
                                            supportingText = {
                                                Text(
                                                    if (settings.usesPassThroughRelay()) {
                                                        stringResource(R.string.image_gen_passthrough_hint)
                                                    } else if (settings.provider == ImageApiProvider.NOVELAI) {
                                                        "宽x高可自定义，会自动对齐 64 的倍数；留空用 ${sizeOptions.first()}"
                                                    } else {
                                                        "留空用 ${sizeOptions.first()}"
                                                    }
                                                )
                                            },
                                            singleLine = true,
                                            trailingIcon = {
                                                IconButton(onClick = { sizeMenuExpanded = true }) {
                                                    Icon(Icons.Outlined.ExpandMore, contentDescription = "常用尺寸")
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth().committedDraft(sizeDraft)
                                        )
                                        DropdownMenu(
                                            expanded = sizeMenuExpanded,
                                            onDismissRequest = { sizeMenuExpanded = false }
                                        ) {
                                            sizeOptions.forEach { option ->
                                                val sizeTag = if (settings.usesNovelAiDialect()) {
                                                    val px = ImageApiSettingsStore.pixelAreaOf(option)
                                                    if (px != null && px > ImageApiSettingsStore.FREE_TIER_MAX_PIXEL_AREA) {
                                                        "$option（⚠️ 高清 · anlas 扣费）"
                                                    } else {
                                                        "$option（常规 · free 免费档）"
                                                    }
                                                } else option
                                                DropdownMenuItem(
                                                    text = { Text(sizeTag) },
                                                    onClick = {
                                                        sizeMenuExpanded = false
                                                        afterDrafts { drafts.acceptExternalChanges(); viewModel.setSize(option) }
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }

                                if (settings.usesNovelAiDialect()) {
                                    val tier = settings.estimatedBillingTier()
                                    val isPaid = tier == ImageBillingTier.PAID_ANLAS
                                    Surface(
                                        shape = fieldShape,
                                        color = if (isPaid) {
                                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                                        } else {
                                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                                        },
                                        border = BorderStroke(
                                            0.5.dp,
                                            if (isPaid) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(Modifier.weight(1f)) {
                                                    Text("免费档省钱锁（推荐开启）", style = MaterialTheme.typography.titleSmall)
                                                    Text(
                                                        "自动锁定分辨率 <= 1048576 像素（如 832x1216 / 1216x832）且步数 <= 28，避免掉入 anlas 高额扣费档",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                Switch(
                                                    checked = settings.freeTierOnly,
                                                    onCheckedChange = { enabled ->
                                                        afterDrafts {
                                                            drafts.acceptExternalChanges()
                                                            viewModel.setFreeTierOnly(enabled)
                                                        }
                                                    }
                                                )
                                            }
                                            Text(
                                                text = "当前命中预估：${settings.billingSummary()}",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (isPaid) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                }

                                if (settings.provider == ImageApiProvider.COMFYUI) {
                                    Text(
                                        stringResource(R.string.image_gen_comfyui_unsupported),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }

                                val aspectOptions = settings.provider.aspectRatioOptions()
                                if (aspectOptions.isNotEmpty()) {
                                    var aspectMenuExpanded by remember { mutableStateOf(false) }
                                    ExposedDropdownMenuBox(
                                        expanded = aspectMenuExpanded,
                                        onExpandedChange = { aspectMenuExpanded = it }
                                    ) {
                                        OutlinedTextField(
                                            value = settings.aspectRatio.ifBlank { aspectOptions.first() },
                                            onValueChange = {},
                                            readOnly = true,
                                            label = { Text(stringResource(R.string.image_gen_aspect_ratio)) },
                                            shape = fieldShape,
                                            trailingIcon = {
                                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = aspectMenuExpanded)
                                            },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .menuAnchor()
                                        )
                                        ExposedDropdownMenu(
                                            expanded = aspectMenuExpanded,
                                            onDismissRequest = { aspectMenuExpanded = false }
                                        ) {
                                            aspectOptions.forEach { option ->
                                                DropdownMenuItem(
                                                    text = { Text(option) },
                                                    onClick = {
                                                        aspectMenuExpanded = false
                                                        afterDrafts { viewModel.setAspectRatio(option) }
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }

                                val resolutionOptions = settings.provider.resolutionOptions()
                                if (resolutionOptions.isNotEmpty()) {
                                    var resolutionMenuExpanded by remember { mutableStateOf(false) }
                                    ExposedDropdownMenuBox(
                                        expanded = resolutionMenuExpanded,
                                        onExpandedChange = { resolutionMenuExpanded = it }
                                    ) {
                                        OutlinedTextField(
                                            value = settings.resolution.ifBlank {
                                                stringResource(R.string.image_gen_resolution_default)
                                            },
                                            onValueChange = {},
                                            readOnly = true,
                                            label = { Text(stringResource(R.string.image_gen_resolution)) },
                                            shape = fieldShape,
                                            trailingIcon = {
                                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = resolutionMenuExpanded)
                                            },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .menuAnchor()
                                        )
                                        ExposedDropdownMenu(
                                            expanded = resolutionMenuExpanded,
                                            onDismissRequest = { resolutionMenuExpanded = false }
                                        ) {
                                            resolutionOptions.forEach { option ->
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(
                                                            option.ifBlank {
                                                                stringResource(R.string.image_gen_resolution_default)
                                                            }
                                                        )
                                                    },
                                                    onClick = {
                                                        resolutionMenuExpanded = false
                                                        afterDrafts { viewModel.setResolution(option) }
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }

                                if (settings.usesNovelAiDialect()) {
                                    if (settings.usesPassThroughRelay()) {
                                        Text(
                                            stringResource(R.string.image_gen_passthrough_hint),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else {
                                        var samplerMenuExpanded by remember { mutableStateOf(false) }
                                        ExposedDropdownMenuBox(
                                            expanded = samplerMenuExpanded,
                                            onExpandedChange = { samplerMenuExpanded = it }
                                        ) {
                                            OutlinedTextField(
                                                value = settings.sampler.ifBlank { "k_euler_ancestral（默认）" },
                                                onValueChange = {},
                                                readOnly = true,
                                                label = { Text("采样器") },
                                                shape = fieldShape,
                                                trailingIcon = {
                                                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = samplerMenuExpanded)
                                                },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .menuAnchor()
                                            )
                                            ExposedDropdownMenu(
                                                expanded = samplerMenuExpanded,
                                                onDismissRequest = { samplerMenuExpanded = false }
                                            ) {
                                                NOVELAI_SAMPLERS.forEach { option ->
                                                    DropdownMenuItem(
                                                        text = { Text(option) },
                                                        onClick = {
                                                            samplerMenuExpanded = false
                                                            afterDrafts { viewModel.setSampler(option) }
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                        Column {
                                            val maxSliderSteps = if (settings.usesSafeSizeLock()) {
                                                ImageApiSettingsStore.FREE_TIER_MAX_STEPS
                                            } else 50
                                            val shownSteps = settings.effectiveSteps()
                                            Text(
                                                "采样步数：$shownSteps（推荐 23 · 免费档上限 $maxSliderSteps）",
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                            Slider(
                                                value = shownSteps.toFloat().coerceIn(10f, maxSliderSteps.toFloat()),
                                                onValueChange = { viewModel.setSteps(it.roundToInt()) },
                                                valueRange = 10f..maxSliderSteps.toFloat(),
                                                steps = (maxSliderSteps - 11).coerceAtLeast(0)
                                            )
                                        }
                                        Column {
                                            Text(
                                                "提示词相关度：${String.format(Locale.ROOT, "%.1f", settings.scale)}",
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                            Slider(
                                                value = settings.scale,
                                                onValueChange = { viewModel.setScale((it * 2).roundToInt() / 2f) },
                                                valueRange = 1f..10f
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        ImageGenPromptSettingsCard(settings, drafts, ::afterDrafts, viewModel)

                        if (onTabChange == null && !showChrome) {
                            // Standalone legacy callers without tab bar
                            ImageDispatchSettingsCard(
                                state = state,
                                onDraftsChange = drafts::acceptExternalChanges,
                                afterDrafts = { action -> afterDrafts(action) },
                                viewModel = viewModel
                            )
                        }
                        extraBottomContent?.invoke(this)
                        Spacer(Modifier.size(8.dp))
                        }

                        ImageApiSettingsTab.ROUTING -> {
                            ImageDispatchSettingsCard(
                                state = state,
                                onDraftsChange = drafts::acceptExternalChanges,
                                afterDrafts = { action -> afterDrafts(action) },
                                viewModel = viewModel
                            )
                            Spacer(Modifier.size(8.dp))
                        }

                        ImageApiSettingsTab.STORAGE -> {
                            storageTabContent?.invoke()
                            extraBottomContent?.invoke(this)
                            Spacer(Modifier.size(8.dp))
                        }
                    }
                }

                if (selectedTab != ImageApiSettingsTab.STORAGE) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth().testTag("image-settings-save-bar")
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(onClick = { afterDrafts(viewModel::saveAllSettings) }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Outlined.Save, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("保存当前方案")
                            }
                            OutlinedButton(onClick = { showPresetDialog = true }, modifier = Modifier.weight(1f)) {
                                Text("另存为新方案")
                            }
                        }
                    }
                }
            }
        }
    }
    if (showChrome) MoReadBackdrop { body() } else body()
}

@Composable
private fun ImageApiTabBar(
    selected: ImageApiSettingsTab,
    showStorage: Boolean,
    onSelect: (ImageApiSettingsTab) -> Unit
) {
    val tabs = buildList {
        add(ImageApiSettingsTab.CHANNELS to stringResource(R.string.image_api_tab_channels))
        add(ImageApiSettingsTab.ROUTING to stringResource(R.string.image_api_tab_routing))
        if (showStorage) add(ImageApiSettingsTab.STORAGE to stringResource(R.string.image_api_tab_storage))
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .testTag("image-api-tabs"),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        tabs.forEach { (tab, label) ->
            val active = tab == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (active) MaterialTheme.colorScheme.primaryContainer
                        else fieldContainerColor()
                    )
                    .then(
                        if (active) Modifier.border(
                            1.dp,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                            RoundedCornerShape(10.dp)
                        ) else Modifier
                    )
                    .clickable { onSelect(tab) }
                    .padding(vertical = 8.dp, horizontal = 4.dp)
                    .testTag("image-api-tab-${tab.routeArg}"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (active) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ImageDispatchSettingsCard(
    state: ImageGenSettingsUiState,
    onDraftsChange: () -> Unit,
    afterDrafts: (() -> Unit) -> Unit,
    viewModel: ImageGenSettingsViewModel
) {
    val dispatch = state.dispatchSettings.normalized()
    val otherPresets = state.presets.filterNot { it.id == state.settings.activePresetId }
    val selectedCount = otherPresets.count { it.id in dispatch.presetIds }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.3f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().testTag("image-dispatch-settings")
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Speed, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.image_dispatch_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        stringResource(R.string.image_dispatch_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = dispatch.enabled,
                    onCheckedChange = { enabled ->
                        afterDrafts {
                            onDraftsChange()
                            viewModel.setDispatchEnabled(enabled)
                        }
                    },
                    modifier = Modifier.testTag("image-dispatch-enabled")
                )
            }
            ImageRoutingSettingsCard(state, viewModel, afterDrafts)
            if (dispatch.enabled) {
                if (state.presets.isEmpty()) {
                    Text(
                        stringResource(R.string.image_dispatch_no_presets),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                } else {
                    Text(
                        stringResource(
                            R.string.image_dispatch_active_summary,
                            state.presets.firstOrNull { it.id == state.settings.activePresetId }?.name
                                ?: stringResource(R.string.image_dispatch_unnamed_current),
                            selectedCount
                        ),
                        style = MaterialTheme.typography.labelMedium
                    )
                    otherPresets.forEach { preset ->
                        val selected = preset.id in dispatch.presetIds
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            else MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                Modifier.fillMaxWidth()
                                    .selectable(
                                        selected = selected,
                                        role = Role.Checkbox,
                                        onClick = { afterDrafts { viewModel.toggleDispatchPreset(preset.id) } }
                                    )
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                                    .testTag("image-dispatch-preset-${preset.id}"),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(selected, onCheckedChange = null)
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(preset.name, style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        "${preset.provider.label()} · ${preset.profile.model.ifBlank { stringResource(R.string.image_dispatch_default_model) }}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    if (otherPresets.isEmpty()) {
                        Text(
                            stringResource(R.string.image_dispatch_need_another_preset),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val concurrencyLabels = mapOf(
                            2 to stringResource(R.string.image_dispatch_parallel_count, 2),
                            3 to stringResource(R.string.image_dispatch_parallel_count, 3)
                        )
                        Text(
                            stringResource(R.string.image_dispatch_concurrency),
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        MoReadSegmented(
                            listOf(2, 3),
                            dispatch.maxConcurrency,
                            { value ->
                                afterDrafts {
                                    onDraftsChange()
                                    viewModel.setDispatchConcurrency(value)
                                }
                            },
                            modifier = Modifier.width(156.dp).testTag("image-dispatch-concurrency")
                        ) { count ->
                            concurrencyLabels.getValue(count)
                        }
                    }
                    Text(
                        stringResource(R.string.image_dispatch_compatibility_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun ImageApiProvider.label(): String = stringResource(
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

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun PresetNameDialog(
    title: String,
    initialName: String,
    initialProvider: ImageApiProvider,
    chooseProvider: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (name: String, provider: ImageApiProvider) -> Unit
) {
    var name by remember(title, initialName) { mutableStateOf(initialName) }
    var provider by remember(title, initialProvider) { mutableStateOf(initialProvider) }
    var providerExpanded by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("方案名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (chooseProvider) {
                    ExposedDropdownMenuBox(
                        expanded = providerExpanded,
                        onExpandedChange = { providerExpanded = it }
                    ) {
                        OutlinedTextField(
                            value = provider.label(),
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("初始服务商") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(providerExpanded) },
                            modifier = Modifier.fillMaxWidth().menuAnchor()
                        )
                        ExposedDropdownMenu(
                            expanded = providerExpanded,
                            onDismissRequest = { providerExpanded = false }
                        ) {
                            ImageApiProvider.entries.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(option.label()) },
                                    onClick = { provider = option; providerExpanded = false }
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name.trim(), provider) },
                enabled = name.isNotBlank()
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
