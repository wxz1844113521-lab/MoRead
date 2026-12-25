package com.mozhi.reader.feature.settings

import android.media.MediaPlayer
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Female
import androidx.compose.material.icons.outlined.Male
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.Checkbox
import androidx.compose.ui.res.stringResource
import com.mozhi.reader.core.speech.filterVoicesForProvider
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.R
import com.mozhi.reader.core.i18n.UiText
import com.mozhi.reader.core.speech.GeminiVoicePresets
import com.mozhi.reader.core.speech.VoiceDesignPreviewStore
import com.mozhi.reader.core.database.entity.TtsVoiceEntity
import com.mozhi.reader.core.speech.TtsSettingsStore
import com.mozhi.reader.core.speech.TtsVoiceRepository
import com.mozhi.reader.core.speech.VoiceArchetype
import com.mozhi.reader.ui.components.FrostedSurface
import com.mozhi.reader.ui.components.MoReadBackdrop
import com.mozhi.reader.ui.components.MoReadMenuDivider
import com.mozhi.reader.ui.components.MoReadMenuItem
import com.mozhi.reader.ui.components.MoReadRow
import com.mozhi.reader.ui.components.MoReadSection
import com.mozhi.reader.ui.components.MoReadStableDropdownMenu
import com.mozhi.reader.ui.components.asString
import com.mozhi.reader.ui.theme.MoReadTokens
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

data class TtsVoiceLibraryUiState(
    val voices: List<TtsVoiceEntity> = emptyList(),
    val totalCount: Int = 0,
    val allTags: List<String> = emptyList(),
    val search: String = "",
    val selectedTag: String? = null,
    val pinnedOnly: Boolean = false,
    val genderFilter: String? = null,
    val showAllProviders: Boolean = false,
    val activeProviderName: String = "",
    val previewingVoiceId: Long? = null,
    /** 听书当前用的 AI 音色 ID，用来在列表上标出「默认」。 */
    val defaultVoiceId: String = "",
    val message: UiText? = null
)

private data class VoiceFilters(
    val search: String,
    val selectedTag: String?,
    val pinnedOnly: Boolean,
    val genderFilter: String?,
    val showAllProviders: Boolean,
    val previewingVoiceId: Long?,
    val message: UiText?
)

@HiltViewModel
class TtsVoiceLibraryViewModel @Inject constructor(
    private val repository: TtsVoiceRepository,
    private val settingsStore: TtsSettingsStore,
    private val mediaService: AiMediaGenerationService,
    private val clientFactory: AiClientFactory,
    private val designPreviews: VoiceDesignPreviewStore
) : ViewModel() {
    private val search = MutableStateFlow("")
    private val selectedTag = MutableStateFlow<String?>(null)
    private val pinnedOnly = MutableStateFlow(false)
    private val genderFilter = MutableStateFlow<String?>(null)
    private val showAllProviders = MutableStateFlow(false)
    private val previewingVoiceId = MutableStateFlow<Long?>(null)
    private val message = MutableStateFlow<UiText?>(null)
    private var player: MediaPlayer? = null

    private val filters = combine(
        search,
        selectedTag,
        pinnedOnly,
        combine(genderFilter, showAllProviders) { g, all -> g to all },
        combine(previewingVoiceId, message) { previewing, note -> previewing to note }
    ) { query, tag, onlyPinned, (gender, allProviders), (previewing, note) ->
        VoiceFilters(query, tag, onlyPinned, gender, allProviders, previewing, note)
    }

    val uiState = combine(
        repository.voices,
        filters,
        settingsStore.settings
    ) { voices, filter, settings ->
        val providerScoped = if (filter.showAllProviders) voices
        else filterVoicesForProvider(voices, settings.aiProvider.name)
        val normalized = filter.search.trim()
        val filterArchetype = filter.selectedTag?.let(VoiceArchetype::fromTagKey)
        val filtered = providerScoped.filter { voice ->
            (!filter.pinnedOnly || voice.pinned) &&
                (filter.genderFilter == null || voice.gender == filter.genderFilter) &&
                (filter.selectedTag == null ||
                    (filterArchetype != null && VoiceArchetype.infer(voice) == filterArchetype) ||
                    voice.tagsList().any { it.equals(filter.selectedTag, true) }) &&
                (normalized.isBlank() || listOf(voice.displayName, voice.voiceId, voice.tags)
                    .any { it.contains(normalized, true) })
        }
        TtsVoiceLibraryUiState(
            voices = filtered,
            totalCount = voices.size,
            allTags = voices.flatMap { it.tagsList() }.distinct().sorted(),
            search = filter.search,
            selectedTag = filter.selectedTag,
            pinnedOnly = filter.pinnedOnly,
            genderFilter = filter.genderFilter,
            showAllProviders = filter.showAllProviders,
            activeProviderName = settings.aiProvider.name,
            previewingVoiceId = filter.previewingVoiceId,
            defaultVoiceId = settings.aiVoiceId,
            message = filter.message
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TtsVoiceLibraryUiState())

    fun setSearch(value: String) { search.value = value }
    fun setTag(value: String?) { selectedTag.value = value }
    fun setPinnedOnly(value: Boolean) { pinnedOnly.value = value }
    fun setGenderFilter(value: String?) { genderFilter.value = value }
    fun setShowAllProviders(showAll: Boolean) { showAllProviders.value = showAll }
    fun dismissMessage() { message.value = null }

    fun batchAssignArchetype(ids: Set<Long>, archetype: VoiceArchetype?) = viewModelScope.launch {
        if (ids.isEmpty()) return@launch
        val targets = repository.getVoices().filter { it.id in ids }
        targets.forEach { voice ->
            val updatedTags = VoiceArchetype.applyToTags(voice.tags, archetype)
            val updatedGender = when (archetype?.gender) {
                "MALE" -> "MALE"
                "FEMALE" -> "FEMALE"
                else -> voice.gender
            }
            repository.save(voice.copy(tags = updatedTags, gender = updatedGender))
        }
        message.value = UiText.of(R.string.tts_voice_batch_categorized, targets.size)
    }

    fun batchSetPinned(ids: Set<Long>, pinned: Boolean) = viewModelScope.launch {
        if (ids.isEmpty()) return@launch
        val targets = repository.getVoices().filter { it.id in ids }
        targets.forEach { repository.save(it.copy(pinned = pinned)) }
        message.value = UiText.of(R.string.tts_voice_batch_pinned_done, targets.size)
    }

    fun batchDelete(ids: Set<Long>) = viewModelScope.launch {
        if (ids.isEmpty()) return@launch
        val targets = repository.getVoices().filter { it.id in ids }
        targets.forEach { repository.delete(it) }
        message.value = UiText.of(R.string.tts_voice_batch_deleted_done, targets.size)
    }

    fun revealCreatedVoice(name: String) {
        search.value = name
        selectedTag.value = null
        pinnedOnly.value = false
        genderFilter.value = null
        message.value = UiText.of(R.string.tts_voice_saved_to_library)
    }

    fun save(voice: TtsVoiceEntity) = viewModelScope.launch {
        runCatching { repository.save(voice) }
            .onSuccess { message.value = UiText.of(R.string.tts_voice_saved) }
            .onFailure { message.value = it.message?.let(UiText::raw) ?: UiText.of(R.string.tts_voice_save_failed) }
    }

    fun delete(voice: TtsVoiceEntity) = viewModelScope.launch {
        repository.delete(voice)
        message.value = UiText.of(R.string.tts_voice_deleted, voice.displayName)
    }

    fun togglePinned(voice: TtsVoiceEntity) = save(voice.copy(pinned = !voice.pinned))

    /** 把这个音色设成听书 / AI TTS 的默认发声人——音色库最核心的一步。 */
    fun setAsDefault(voice: TtsVoiceEntity) = viewModelScope.launch {
        settingsStore.update { it.copy(aiVoiceId = voice.voiceId) }
        message.value = UiText.of(R.string.tts_voice_default_set, voice.displayName)
    }

    fun importPresets() = viewModelScope.launch {
        repository.importMiniMaxPresets()
        message.value = UiText.of(R.string.tts_voice_import_minimax_done)
    }

    private var importingGemini = false
    fun importGeminiPresets() = viewModelScope.launch {
        repository.importGeminiVoices(GeminiVoicePresets.voices)
        message.value = UiText.of(R.string.tts_voice_import_gemini_done)
    }

    fun importGeminiCatalog() = viewModelScope.launch {
        if (importingGemini) return@launch
        importingGemini = true
        message.value = UiText.of(R.string.tts_voice_gemini_reading)
        try {
            val voices = clientFactory.geminiTtsVoices()
            repository.importGeminiVoices(voices)
            message.value = if (voices.isEmpty()) UiText.of(R.string.tts_voice_gemini_empty)
                else UiText.of(R.string.tts_voice_gemini_imported, voices.size)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { message.value = error.message?.let(UiText::raw) ?: UiText.of(R.string.tts_voice_gemini_failed) }
        finally { importingGemini = false }
    }

    private var importingFish = false
    /** Fish 音色库按中文标签拉一批常用音色；重名不覆盖用户已改过的条目。 */
    fun importFishCatalog() = viewModelScope.launch {
        if (importingFish) return@launch
        importingFish = true
        message.value = UiText.of(R.string.tts_voice_fish_reading)
        try {
            val voices = clientFactory.fishVoiceCatalog().listVoices(language = "zh")
            repository.importProviderVoices("FISH_AUDIO", voices)
            message.value = if (voices.isEmpty()) UiText.of(R.string.tts_voice_fish_empty)
                else UiText.of(R.string.tts_voice_fish_imported, voices.size)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { message.value = error.message?.let(UiText::raw) ?: UiText.of(R.string.tts_voice_fish_failed) }
        finally { importingFish = false }
    }

    suspend fun exportJson(): String = VoiceJson.encode(repository.getVoices())

    fun importJson(raw: String) = viewModelScope.launch {
        runCatching { VoiceJson.decode(raw) }
            .onSuccess { voices ->
                voices.forEach { repository.save(it.copy(id = 0)) }
                message.value = UiText.of(R.string.tts_voice_json_imported, voices.size)
            }
            .onFailure { message.value = it.message?.let(UiText::raw) ?: UiText.of(R.string.tts_voice_json_invalid) }
    }

    fun preview(voice: TtsVoiceEntity) {
        val wasSame = previewingVoiceId.value == voice.id
        player?.release()
        player = null
        previewingVoiceId.value = null
        if (wasSame) return
        viewModelScope.launch {
            previewingVoiceId.value = voice.id
            try {
                val cachedDesign = if (voice.providerHint == "GEMINI" && voice.voiceId.startsWith("voice_")) designPreviews.find(voice.voiceId) else null
                val path = cachedDesign ?: mediaService.synthesizeSpeech(
                    bookId = 0,
                    text = PREVIEW_TEXT,
                    voiceId = voice.voiceId
                ).path
                if (previewingVoiceId.value != voice.id) return@launch
                player = MediaPlayer().apply {
                    setDataSource(path)
                    setOnPreparedListener { it.start() }
                    setOnCompletionListener {
                        it.release()
                        if (player === it) player = null
                        if (previewingVoiceId.value == voice.id) previewingVoiceId.value = null
                    }
                    setOnErrorListener { failed, _, _ ->
                        failed.release()
                        if (player === failed) player = null
                        if (previewingVoiceId.value == voice.id) previewingVoiceId.value = null
                        message.value = UiText.of(R.string.tts_voice_preview_failed)
                        true
                    }
                    prepareAsync()
                }
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                if (previewingVoiceId.value == voice.id) previewingVoiceId.value = null
                message.value = error.message?.let(UiText::raw) ?: UiText.of(R.string.tts_voice_preview_failed_config)
            }
        }
    }

    override fun onCleared() {
        player?.release()
    }

    private companion object {
        const val PREVIEW_TEXT = "“夜深了，你还在等她回来吗？”他放轻声音问道。"
    }
}

/**
 * 音色库。
 *
 * 这一页存在的理由只有一句话：**给 AI TTS 的音色 ID 起个人话名字，并挑一个当默认**。
 * 所以顶部先把这句话讲清楚，列表里标出「当前默认」，每条的主操作是试听、次操作
 * 收进三点菜单——而不是四个没有标签的图标按钮让人猜。
 */
@Composable
fun TtsVoiceLibraryScreen(
    onBack: () -> Unit,
    viewModel: TtsVoiceLibraryViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val designModel: VoiceDesignViewModel = hiltViewModel()
    var showDesign by rememberSaveable { mutableStateOf(false) }
    var editor by remember { mutableStateOf<TtsVoiceEntity?>(null) }
    var pendingDelete by remember { mutableStateOf<TtsVoiceEntity?>(null) }
    var showImport by remember { mutableStateOf(false) }
    var exportText by remember { mutableStateOf<String?>(null) }
    var topMenu by remember { mutableStateOf(false) }
    var managing by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<Long>()) }
    var showBatchDelete by remember { mutableStateOf(false) }
    var showBatchArchetype by remember { mutableStateOf(false) }

    val selectedVoices = state.voices.filter { it.id in selectedIds }
    val willBatchPin = batchShouldPin(selectedVoices.map { it.pinned })

    MoReadBackdrop {
        Box(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            if (managing) {
                VoiceBatchTopBar(
                    selectedCount = selectedIds.size,
                    onSelectAll = { selectedIds = state.voices.map { it.id }.toSet() },
                    onInvert = { selectedIds = invertVoiceSelection(state.voices.map { it.id }.toSet(), selectedIds) },
                    onDone = { managing = false; selectedIds = emptySet() }
                )
            } else Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FrostedSurface(shape = CircleShape, shadowElevation = 5.dp) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
                    }
                }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(
                        "音色库",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "共 ${state.totalCount} 个音色",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (state.totalCount > 0) {
                    TextButton(onClick = { managing = true; selectedIds = emptySet() }) {
                        Text(stringResource(R.string.tts_voice_manage), fontWeight = FontWeight.Medium)
                    }
                }
                FrostedSurface(shape = CircleShape, shadowElevation = 5.dp) {
                    IconButton(
                        onClick = { editor = TtsVoiceEntity(voiceId = "", displayName = "") }
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = "新增音色")
                    }
                }
                Spacer(Modifier.size(8.dp))
                Box {
                    FrostedSurface(shape = CircleShape, shadowElevation = 5.dp) {
                        IconButton(onClick = { topMenu = true }) {
                            Icon(Icons.Outlined.MoreVert, contentDescription = "更多操作")
                        }
                    }
                    MoReadStableDropdownMenu(
                        expanded = topMenu,
                        onDismissRequest = { topMenu = false },
                        width = 216.dp
                    ) {
                        MoReadMenuItem(
                            text = "导入 MiniMax 预设",
                            icon = Icons.Outlined.Download,
                            onClick = { topMenu = false; viewModel.importPresets() }
                        )
                        MoReadMenuDivider()
                        MoReadMenuItem(
                            text = "导入 Gemini 预设",
                            icon = Icons.Outlined.Download,
                            onClick = { topMenu = false; viewModel.importGeminiPresets() }
                        )
                        MoReadMenuItem(
                            text = "获取 Gemini 在线音色",
                            icon = Icons.Outlined.Download,
                            onClick = { topMenu = false; viewModel.importGeminiCatalog() }
                        )
                        MoReadMenuItem(
                            text = "获取 Fish 中文音色",
                            icon = Icons.Outlined.Download,
                            onClick = { topMenu = false; viewModel.importFishCatalog() }
                        )
                        MoReadMenuDivider()
                        MoReadMenuItem(
                            text = "从 JSON 导入",
                            icon = Icons.Outlined.Upload,
                            onClick = { topMenu = false; showImport = true }
                        )
                        MoReadMenuItem(
                            text = "导出为 JSON",
                            icon = Icons.Outlined.ContentCopy,
                            onClick = {
                                topMenu = false
                                scope.launch { exportText = viewModel.exportJson() }
                            }
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize().imePadding(),
                contentPadding = PaddingValues(
                    start = 20.dp,
                    end = 20.dp,
                    top = 4.dp,
                    bottom = 28.dp
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item("voice-design-entry") {
                    MoReadSection {
                        MoReadRow(title = "设计新音色", subtitle = "和 AI 助手聊聊，或自己描述声音", icon = Icons.Outlined.AutoAwesome,
                            onClick = { designModel.begin(); showDesign = true })
                    }
                }
                val defaultName = state.voices
                    .firstOrNull { it.voiceId == state.defaultVoiceId }
                    ?.displayName
                if (state.defaultVoiceId.isNotBlank()) {
                    item {
                        Surface(
                            shape = MoReadTokens.CapsuleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.TaskAlt,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    "听书默认：${defaultName ?: state.defaultVoiceId}",
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                if (state.totalCount == 0) {
                    item {
                        EmptyVoiceLibrary(
                            onImportPresets = viewModel::importPresets,
                            onCreate = {
                                editor = TtsVoiceEntity(voiceId = "", displayName = "")
                            }
                        )
                    }
                } else {
                    item {
                        OutlinedTextField(
                            value = state.search,
                            onValueChange = viewModel::setSearch,
                            placeholder = { Text("搜索名称、ID 或标签") },
                            leadingIcon = {
                                Icon(Icons.Outlined.Search, contentDescription = null)
                            },
                            singleLine = true,
                            shape = MoReadTokens.CapsuleShape,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    item {
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            SegmentedButton(
                                selected = !state.showAllProviders,
                                onClick = { viewModel.setShowAllProviders(false) },
                                shape = SegmentedButtonDefaults.itemShape(0, 2)
                            ) { Text(stringResource(R.string.tts_voice_provider_current)) }
                            SegmentedButton(
                                selected = state.showAllProviders,
                                onClick = { viewModel.setShowAllProviders(true) },
                                shape = SegmentedButtonDefaults.itemShape(1, 2)
                            ) { Text(stringResource(R.string.tts_voice_provider_all)) }
                        }
                    }
                    item {
                        VoicePoolFilterRow(
                            pinnedOnly = state.pinnedOnly,
                            genderFilter = state.genderFilter,
                            selectedTag = state.selectedTag,
                            onApplyFilter = { pinned, gender, tag ->
                                viewModel.setPinnedOnly(pinned)
                                viewModel.setGenderFilter(gender)
                                viewModel.setTag(tag)
                            }
                        )
                    }

                    if (state.voices.isEmpty()) {
                        item {
                            Text(
                                "没有符合条件的音色，换个关键词或清掉筛选试试。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 20.dp)
                            )
                        }
                    }

                    items(state.voices, key = TtsVoiceEntity::id) { voice ->
                        VoiceCard(
                            voice = voice,
                            isDefault = voice.voiceId == state.defaultVoiceId &&
                                state.defaultVoiceId.isNotBlank(),
                            previewing = state.previewingVoiceId == voice.id,
                            managing = managing,
                            selected = voice.id in selectedIds,
                            onToggleSelect = {
                                selectedIds = if (voice.id in selectedIds) selectedIds - voice.id
                                else selectedIds + voice.id
                            },
                            onEnterManage = {
                                managing = true
                                selectedIds = setOf(voice.id)
                            },
                            onPreview = { viewModel.preview(voice) },
                            onSetDefault = { viewModel.setAsDefault(voice) },
                            onTogglePinned = { viewModel.togglePinned(voice) },
                            onEdit = { editor = voice },
                            onDelete = { pendingDelete = voice }
                        )
                    }
                }

                state.message?.let { note ->
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                note.asString(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = viewModel::dismissMessage) { Text("知道了") }
                        }
                    }
                }
                item { Spacer(Modifier.height(if (managing) 76.dp else 0.dp).navigationBarsPadding()) }
            }
        }
        if (managing) {
            VoiceBatchBottomBar(
                selectedCount = selectedIds.size,
                willPin = willBatchPin,
                onCategorize = { showBatchArchetype = true },
                onTogglePin = {
                    viewModel.batchSetPinned(selectedIds, willBatchPin)
                    managing = false
                    selectedIds = emptySet()
                },
                onDelete = { showBatchDelete = true },
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
        }
    }

    if (showBatchDelete) {
        VoiceBatchDeleteDialog(
            count = selectedIds.size,
            onDismiss = { showBatchDelete = false },
            onConfirm = {
                viewModel.batchDelete(selectedIds)
                showBatchDelete = false
                managing = false
                selectedIds = emptySet()
            }
        )
    }
    if (showBatchArchetype) {
        VoiceBatchArchetypePicker(
            onDismiss = { showBatchArchetype = false },
            onConfirm = { archetype ->
                viewModel.batchAssignArchetype(selectedIds, archetype)
                managing = false
                selectedIds = emptySet()
            }
        )
    }

    if (showDesign) VoiceDesignDialog(designModel, onDismiss = { showDesign = false }, onSaved = {
        showDesign = false
        viewModel.revealCreatedVoice(designModel.state.value.name)
    })
    editor?.let { voice ->
        VoiceEditorDialogWithPool(voice, { editor = null }) {
            viewModel.save(it)
            editor = null
        }
    }
    pendingDelete?.let { voice ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            icon = { Icon(Icons.Outlined.Delete, contentDescription = null) },
            title = { Text("删除「${voice.displayName}」？", style = MaterialTheme.typography.titleMedium) },
            text = {
                Text(
                    "只从音色库移除这条记录，不影响已经合成好的音频。",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(onClick = { viewModel.delete(voice); pendingDelete = null }) {
                    Text("删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            }
        )
    }
    if (showImport) {
        VoiceJsonDialog(
            title = "导入音色 JSON",
            initial = "",
            confirmLabel = "导入",
            onDismiss = { showImport = false },
            onConfirm = { viewModel.importJson(it); showImport = false }
        )
    }
    exportText?.let { json ->
        VoiceJsonDialog(
            title = "导出音色 JSON",
            initial = json,
            confirmLabel = "复制",
            readOnly = true,
            onDismiss = { exportText = null },
            onConfirm = { clipboard.setText(AnnotatedString(it)); exportText = null }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun VoiceCard(
    voice: TtsVoiceEntity,
    isDefault: Boolean,
    previewing: Boolean,
    onPreview: () -> Unit,
    onSetDefault: () -> Unit,
    onTogglePinned: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    managing: Boolean = false,
    selected: Boolean = false,
    onToggleSelect: () -> Unit = {},
    onEnterManage: () -> Unit = {}
) {
    var menu by remember { mutableStateOf(false) }
    FrostedSurface(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = { if (managing) onToggleSelect() },
                onLongClick = { if (!managing) onEnterManage() }
            ),
        shape = RoundedCornerShape(18.dp),
        shadowElevation = 3.dp
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (managing) {
                Checkbox(checked = selected, onCheckedChange = { onToggleSelect() })
            } else {
            // 主操作就是试听：一枚实心圆钮，合成中/播放中显示停止态。
            Surface(
                onClick = onPreview,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (previewing) {
                        Icon(
                            Icons.Outlined.Stop,
                            contentDescription = "停止试听",
                            modifier = Modifier.size(20.dp)
                        )
                    } else {
                        Icon(
                            Icons.Outlined.PlayArrow,
                            contentDescription = "试听 ${voice.displayName}",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
            }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        voice.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    when (voice.gender) {
                        "MALE" -> GenderBadge(Icons.Outlined.Male, Color(0xFF4A6785))
                        "FEMALE" -> GenderBadge(Icons.Outlined.Female, Color(0xFFA84D55))
                    }
                    if (voice.pinned) {
                        Icon(
                            Icons.Outlined.PushPin,
                            contentDescription = "常用",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 6.dp).size(14.dp)
                        )
                    }
                    if (isDefault) {
                        Surface(
                            shape = MoReadTokens.CapsuleShape,
                            color = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(start = 8.dp)
                        ) {
                            Text(
                                "默认",
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Text(
                    voice.voiceId,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (voice.tags.isNotBlank()) {
                    val archLabels = VoiceArchetype.entries.associateWith { voiceArchetypeLabel(it) }
                    val displayTags = com.mozhi.reader.core.speech.formatVoiceDisplayTags(voice.tags) { arch ->
                        archLabels[arch].orEmpty()
                    }
                    if (displayTags.isNotEmpty()) {
                        Text(
                            displayTags.joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                }
            }
            if (!managing) Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Outlined.MoreVert, contentDescription = "更多操作")
                }
                MoReadStableDropdownMenu(
                    expanded = menu,
                    onDismissRequest = { menu = false },
                    width = 208.dp
                ) {
                    MoReadMenuItem(
                        text = "设为听书默认",
                        icon = Icons.Outlined.TaskAlt,
                        selected = isDefault,
                        enabled = !isDefault,
                        onClick = { menu = false; onSetDefault() }
                    )
                    MoReadMenuItem(
                        text = if (voice.pinned) "取消常用" else "标为常用",
                        icon = Icons.Outlined.PushPin,
                        onClick = { menu = false; onTogglePinned() }
                    )
                    MoReadMenuDivider()
                    MoReadMenuItem(
                        text = "编辑",
                        icon = Icons.Outlined.Edit,
                        onClick = { menu = false; onEdit() }
                    )
                    MoReadMenuItem(
                        text = "删除",
                        icon = Icons.Outlined.Delete,
                        destructive = true,
                        onClick = { menu = false; onDelete() }
                    )
                }
            }
        }
    }
}

@Composable
private fun GenderBadge(icon: androidx.compose.ui.graphics.vector.ImageVector, color: Color) {
    Icon(
        icon,
        contentDescription = null,
        tint = color,
        modifier = Modifier.padding(start = 6.dp).size(14.dp)
    )
}

private fun TtsVoiceEntity.tagsList(): List<String> = tags.split(',', '，')
    .map(String::trim)
    .filter(String::isNotBlank)
