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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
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
import com.mozhi.reader.ui.components.MoReadBackdrop
import com.mozhi.reader.ui.components.MoReadSegmented
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 独立「生图 API」设置页：与对话 Provider 解耦。支持 OpenAI 兼容生图端点、
 * 经 chat/completions 出图的 gpt-image 中转，以及 NovelAI；配好后优先于模型分配。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ImageGenSettingsScreen(
    onBack: () -> Unit,
    viewModel: ImageGenSettingsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    if (!state.isLoaded) {
        MoReadBackdrop {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
        return
    }
    // Recreate fields only after DataStore delivers the complete destination selection.
    // A preset/provider transition cannot reuse a field waiting for the old write echo.
    key(state.settings.activePresetId, state.settings.provider) {
        ImageGenSettingsContent(state, onBack, viewModel)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ImageGenSettingsContent(
    state: ImageGenSettingsUiState,
    onBack: () -> Unit,
    viewModel: ImageGenSettingsViewModel,
    showChrome: Boolean = true,
    extraBottomContent: (@Composable ColumnScope.() -> Unit)? = null
) {
    val settings = state.settings
    val activePreset = state.presets.firstOrNull { it.id == settings.activePresetId }
    val drafts = rememberCommittedDrafts()
    val focusManager = LocalFocusManager.current
    val baseUrlDraft = rememberCommittedTextFieldState(drafts, "baseUrl", settings.baseUrl,
        trim = true, onCommit = viewModel::setBaseUrl)
    val modelDraft = rememberCommittedTextFieldState(drafts, "model", settings.model,
        trim = true, onCommit = viewModel::setModel)
    val sizeDraft = rememberCommittedTextFieldState(drafts, "size", settings.size,
        trim = true, onCommit = viewModel::setSize)
    val positivePromptDraft = rememberCommittedTextFieldState(drafts, "positivePrompt", settings.positivePrompt,
        trim = false, onCommit = viewModel::setPositivePrompt)
    val negativePromptDraft = rememberCommittedTextFieldState(drafts, "negativePrompt", settings.negativePrompt,
        trim = false, onCommit = viewModel::setNegativePrompt)
    val promptAssistantDraft = rememberCommittedTextFieldState(drafts, "promptAssistant", settings.promptAssistant,
        trim = false, onCommit = viewModel::setPromptAssistant)
    var apiKeyInput by remember { mutableStateOf("") }
    var showPresetDialog by remember { mutableStateOf(false) }
    var showNewDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<ImageApiPreset?>(null) }
    var deleteTarget by remember { mutableStateOf<ImageApiPreset?>(null) }
    var billingConfirmationSummary by remember { mutableStateOf<String?>(null) }
    val saveGate = rememberDraftSaveGate(drafts, viewModel::flushPendingWrites, viewModel::discardFailedWrites)
    fun afterDrafts(action: () -> Unit) { saveGate.run(action = action) }
    fun leaveAfterDrafts(action: () -> Unit) { saveGate.run(navigation = true, action = action) }
    BackHandler { leaveAfterDrafts(onBack) }
    DraftSaveDialogs(saveGate)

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

    val body: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(if (showChrome) Modifier.statusBarsPadding() else Modifier)
                .imePadding()
        ) {
            if (showChrome) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { leaveAfterDrafts(onBack) }) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
                    }
                    Text(
                        "生图 API",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Medium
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
                    .padding(horizontal = 20.dp)
                    .then(if (showChrome) Modifier else Modifier.padding(top = 12.dp)),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    "每套方案独立保存参数、提示词和 API Key。同一服务商可创建多套方案，任意时刻只启用一套。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("当前正在使用", style = MaterialTheme.typography.labelMedium)
                        Text(activePreset?.name ?: "当前配置（尚未命名）", style = MaterialTheme.typography.titleMedium)
                        Text("${settings.provider.label()} · ${settings.model.ifBlank { "默认模型" }}",
                            style = MaterialTheme.typography.bodySmall)
                        Text(settings.billingSummary(), style = MaterialTheme.typography.labelMedium,
                            color = if (settings.usesNovelAiDialect() && settings.estimatedBillingTier() == ImageBillingTier.PAID_ANLAS)
                                MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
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
                            enabled = !state.isTesting
                        ) {
                            if (state.isTesting) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            else Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (state.isTesting) "正在生成…" else "测试生图")
                        }
                        state.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        state.testImagePath?.let { path ->
                            AsyncImage(model = path, contentDescription = "当前方案测试图片", contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp))
                        }
                    }
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("方案列表", style = MaterialTheme.typography.titleSmall)
                            TextButton(onClick = { showNewDialog = true }) {
                                Icon(Icons.Outlined.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("+ 新建方案")
                            }
                        }
                        if (state.presets.isEmpty()) {
                            Text(
                                "暂无命名方案。可保存当前配置，或新建一套空白方案。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                state.presets.forEach { preset ->
                                    val selected = preset.id == settings.activePresetId
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                                        border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                                        modifier = Modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton,
                                            onClick = { if (!selected) afterDrafts { viewModel.applyPreset(preset.id) } })
                                    ) {
                                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                RadioButton(selected, onClick = null)
                                                Spacer(Modifier.width(8.dp))
                                                Text(preset.name, Modifier.weight(1f), fontWeight = FontWeight.Medium)
                                                Text(if (selected) "启用中" else "切换启用", style = MaterialTheme.typography.labelSmall)
                                            }
                                            Text("${preset.provider.label()} · ${preset.profile.model.ifBlank { "默认模型" }} · ${preset.profile.size.ifBlank { "默认尺寸" }}",
                                                style = MaterialTheme.typography.bodySmall)
                                            Row {
                                                TextButton(onClick = { renameTarget = preset }) { Text("重命名") }
                                                TextButton(onClick = { deleteTarget = preset }) { Text("删除") }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                ImageDispatchSettingsCard(
                    state = state,
                    onDraftsChange = drafts::acceptExternalChanges,
                    afterDrafts = { action -> afterDrafts(action) },
                    viewModel = viewModel
                )

                Surface(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("当前方案参数编辑", style = MaterialTheme.typography.titleMedium)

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
                    TextButton(onClick = { afterDrafts {
                        apiKeyInput = ""
                        viewModel.clearApiKey()
                    } }) { Text("删除当前方案的 Key") }
                }

                OutlinedTextField(
                    value = modelDraft.value,
                    onValueChange = modelDraft::edit,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                    label = { Text("模型") },
                    supportingText = {
                        if (!settings.provider.requiresModel()) {
                            Text(stringResource(R.string.image_gen_model_local_hint))
                        } else {
                            Text(
                                when (settings.provider) {
                                    ImageApiProvider.NOVELAI ->
                                        "如 nai-diffusion-4-5-full / nai-diffusion-3"
                                    else -> "如 gpt-image-1；中转命名以其文档为准"
                                }
                            )
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().committedDraft(modelDraft)
                )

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
                        shape = RoundedCornerShape(14.dp),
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

                var advancedExpanded by remember { mutableStateOf(false) }
                Surface(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        TextButton(onClick = { advancedExpanded = !advancedExpanded }) {
                            Text(if (advancedExpanded) "收起高级提示词与助手规则" else "展开高级提示词与助手规则")
                        }
                        if (advancedExpanded) {
                            if (settings.usesNovelAiDialect() || settings.provider == ImageApiProvider.SD_WEBUI) {
                                OutlinedTextField(
                                    value = positivePromptDraft.value, onValueChange = positivePromptDraft::edit,
                                    label = { Text("固定正面前缀") }, minLines = 2,
                                    supportingText = { Text(stringResource(R.string.image_gen_positive_prompt_hint)) },
                                    modifier = Modifier.fillMaxWidth().committedDraft(positivePromptDraft)
                                )
                                OutlinedTextField(
                                    value = negativePromptDraft.value, onValueChange = negativePromptDraft::edit,
                                    label = { Text("负面提示词（可选）") }, minLines = 2,
                                    modifier = Modifier.fillMaxWidth().committedDraft(negativePromptDraft)
                                )
                            }
                            OutlinedTextField(
                                value = promptAssistantDraft.value, onValueChange = promptAssistantDraft::edit,
                                label = { Text(stringResource(R.string.image_gen_prompt_assistant_label)) },
                                supportingText = { Text(stringResource(R.string.image_gen_prompt_assistant_hint)) },
                                minLines = 4, maxLines = 10,
                                modifier = Modifier.fillMaxWidth().committedDraft(promptAssistantDraft)
                            )
                            if (promptAssistantDraft.value.text.isNotBlank()) {
                                TextButton(onClick = {
                                    afterDrafts {
                                        drafts.acceptExternalChanges()
                                        viewModel.setPromptAssistant("")
                                    }
                                }) { Text(stringResource(R.string.image_gen_prompt_assistant_reset)) }
                            }
                        }
                    }
                }
                extraBottomContent?.invoke(this)
                Spacer(Modifier.size(8.dp))
            }
            Surface(color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth().testTag("image-settings-save-bar")
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))) {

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
    if (showChrome) MoReadBackdrop { body() } else body()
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
