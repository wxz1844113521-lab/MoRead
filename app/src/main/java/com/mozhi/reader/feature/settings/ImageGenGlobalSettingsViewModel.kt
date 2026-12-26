package com.mozhi.reader.feature.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mozhi.reader.R
import com.mozhi.reader.ai.director.DirectorPreset
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreScope
import com.mozhi.reader.ai.lorebook.LoreWorldbook
import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.core.characteranalysis.AutoAnalysisSettings
import com.mozhi.reader.core.database.dao.AiProviderDao
import com.mozhi.reader.core.database.entity.AiModelType
import com.mozhi.reader.core.database.entity.ModelAssignmentEntity
import com.mozhi.reader.core.database.entity.ModelRole
import com.mozhi.reader.core.director.DirectorPresetFile
import com.mozhi.reader.core.director.StDirectorPresetFile
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationDefaultsStore
import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.illustration.vision.StylePresetState
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import com.mozhi.reader.core.media.ChapterNsfwMode
import com.mozhi.reader.core.media.UncensoredPromptSettings
import com.mozhi.reader.core.media.UncensoredPromptSettingsStore
import com.mozhi.reader.core.media.IllustrationExecutionSettingsStore
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
class ImageGenGlobalSettingsViewModel @Inject constructor(
    private val defaults: IllustrationAutomationDefaultsStore,
    private val runtime: NovelAiIllustrationRuntime,
    private val uncensoredSettings: UncensoredPromptSettingsStore,
    private val executionSettings: IllustrationExecutionSettingsStore,
    private val providerDao: AiProviderDao,
    @ApplicationContext private val context: Context
) : ViewModel() {
    private val mutable = MutableStateFlow(ImageGenGlobalState())
    val state = mutable.asStateFlow()

    fun load() {
        if (mutable.value.loaded) return
        viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                runCatching {
                    val exec = executionSettings.current()
                    val regular = loadRegularPromptInfo()
                    val lorePair = loadGlobalLoreData()
                    ImageGenGlobalSnapshot(
                        policy = defaults.configuredDefaultPolicy(),
                        analysis = runtime.characterAnalysis.document().settings,
                        styles = loadStyles(),
                        directorFile = loadDirectors(),
                        stFile = loadStPresets(),
                        globalWorldbooks = lorePair.first,
                        globalLore = lorePair.second,
                        regularPromptModelLabel = regular.first,
                        regularPromptProviderId = regular.second,
                        regularPromptModelName = regular.third,
                        uncensoredSettings = uncensoredSettings.current(),
                        availablePromptModels = loadAvailablePromptModels(),
                        imageConcurrency = exec.imageConcurrency,
                        maxShotsPerChapter = exec.maxShotsPerChapter,
                        planningConcurrency = exec.planningConcurrency
                    )
                }.getOrNull()
            }
            val capabilities = resolveAuditCapabilitiesSafely {
                runtime.clients.imageGeneration().client.capabilities
            }
            mutable.value = (snapshot?.let { loaded ->
                mutable.value.copy(
                    configuredPolicy = loaded.policy,
                    analysis = loaded.analysis,
                    styles = loaded.styles,
                    directorFile = loaded.directorFile,
                    stFile = loaded.stFile,
                    globalWorldbooks = loaded.globalWorldbooks,
                    globalLore = loaded.globalLore,
                    regularPromptModelLabel = loaded.regularPromptModelLabel,
                    regularPromptProviderId = loaded.regularPromptProviderId,
                    regularPromptModelName = loaded.regularPromptModelName,
                    uncensoredSettings = loaded.uncensoredSettings,
                    availablePromptModels = loaded.availablePromptModels,
                    imageConcurrency = loaded.imageConcurrency,
                    maxShotsPerChapter = loaded.maxShotsPerChapter,
                    planningConcurrency = loaded.planningConcurrency
                )
            } ?: mutable.value).copy(
                loaded = true,
                activeChannelCapabilities = capabilities
            )
        }
    }

    /** Refreshes local channel capability metadata for live style-preset audit observability. */
    fun refreshChannelCapabilities() {
        viewModelScope.launch {
            val capabilities = resolveAuditCapabilitiesSafely {
                runtime.clients.imageGeneration().client.capabilities
            }
            mutable.value = mutable.value.copy(activeChannelCapabilities = capabilities)
        }
    }

    fun setRegularPromptModel(modelId: Long?, providerId: Long?, modelName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val resolvedId = modelId?.takeIf { it > 0L }
                ?: if (providerId != null && modelName.isNotBlank()) {
                    providerDao.findModel(providerId, modelName, AiModelType.CHAT)?.id
                } else null
            providerDao.upsertAssignment(ModelAssignmentEntity(ModelRole.IMAGE_PROMPT, resolvedId))
            val info = loadRegularPromptInfo()
            mutable.value = mutable.value.copy(
                regularPromptModelLabel = info.first,
                regularPromptProviderId = info.second,
                regularPromptModelName = info.third
            )
        }
    }

    fun setUncensoredModel(providerId: Long?, modelName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            uncensoredSettings.setUncensoredModel(providerId, modelName)
            val updated = uncensoredSettings.current()
            mutable.value = mutable.value.copy(uncensoredSettings = updated)
        }
    }

    fun setAutoFallbackOnContentFilter(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            uncensoredSettings.setAutoFallbackOnContentFilter(enabled)
            val updated = uncensoredSettings.current()
            mutable.value = mutable.value.copy(uncensoredSettings = updated)
        }
    }

    fun setNsfwDirectorPresetId(presetId: String?) {
        viewModelScope.launch(Dispatchers.IO) {
            uncensoredSettings.setNsfwDirectorPresetId(presetId)
            val updated = uncensoredSettings.current()
            mutable.value = mutable.value.copy(uncensoredSettings = updated)
        }
    }

    fun setChapterNsfwMode(mode: ChapterNsfwMode) {
        viewModelScope.launch(Dispatchers.IO) {
            uncensoredSettings.setChapterNsfwMode(mode)
            val updated = uncensoredSettings.current()
            mutable.value = mutable.value.copy(uncensoredSettings = updated)
        }
    }

    fun setImageConcurrency(value: Int) {
        val normalized = value.coerceIn(1, 4)
        val previous = mutable.value.imageConcurrency
        mutable.value = mutable.value.copy(imageConcurrency = normalized)
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { executionSettings.setImageConcurrency(normalized) }
                .onFailure { mutable.value = mutable.value.copy(imageConcurrency = previous) }
        }
    }

    fun setPlanningConcurrency(value: Int) {
        val normalized = value.coerceIn(1, 2)
        val previous = mutable.value.planningConcurrency
        mutable.value = mutable.value.copy(planningConcurrency = normalized)
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { executionSettings.setPlanningConcurrency(normalized) }
                .onFailure { mutable.value = mutable.value.copy(planningConcurrency = previous) }
        }
    }

    fun setMaxShotsPerChapter(value: Int) {
        val previous = mutable.value.maxShotsPerChapter
        mutable.value = mutable.value.copy(maxShotsPerChapter = value)
        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching { executionSettings.setMaxShotsPerChapter(value) }
            if (result.isSuccess) {
                mutable.value = mutable.value.copy(
                    maxShotsPerChapter = executionSettings.current().maxShotsPerChapter
                )
            } else {
                mutable.value = mutable.value.copy(maxShotsPerChapter = previous)
            }
        }
    }

    fun saveDefaultPolicy(policy: IllustrationAutomationPolicy) {
        if (mutable.value.saving) return
        mutable.value = mutable.value.copy(saving = true, notice = null)
        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) { defaults.saveDefaultPolicy(policy) }
            }
            mutable.value = result.fold(
                onSuccess = {
                    mutable.value.copy(
                        saving = false,
                        configuredPolicy = policy,
                        notice = context.getString(R.string.vision_settings_default_saved),
                        noticeIsError = false
                    )
                },
                onFailure = { error ->
                    mutable.value.copy(
                        saving = false,
                        notice = error.message ?: context.getString(R.string.vision_settings_default_save_failed),
                        noticeIsError = true
                    )
                }
            )
        }
    }

    fun setAnalysisEnabled(enabled: Boolean) {
        if (mutable.value.analysisBusy) return
        val previous = mutable.value.analysis
        mutable.value = mutable.value.copy(analysisBusy = true, analysis = previous.copy(enabled = enabled))
        viewModelScope.launch {
            val ok = runCatching {
                withContext(Dispatchers.IO) {
                    runtime.characterAnalysis.updateSettings(
                        global = AutoAnalysisSettings(enabled, previous.allowMobileNetwork)
                    )
                }
            }.isSuccess
            mutable.value = mutable.value.copy(
                analysisBusy = false,
                analysis = if (ok) previous.copy(enabled = enabled) else previous
            )
        }
    }

    fun selectGlobalStyle(id: String?) =
        libraryOp(R.string.v134_style_selected) { runtime.stylePresets.setGlobalStyle(id) }

    fun saveStylePreset(preset: StylePreset) =
        libraryOp(R.string.v134_style_saved) { runtime.stylePresets.savePreset(preset) }

    fun duplicateStylePreset(preset: StylePreset) {
        val copyName = context.getString(R.string.style_preset_copy_name, preset.name)
        libraryOp(R.string.v134_style_saved) { runtime.stylePresets.duplicatePreset(preset.id, copyName) }
    }

    fun deleteStylePreset(id: String) =
        libraryOp(R.string.v134_style_deleted) { runtime.stylePresets.deletePreset(id) }

    fun restoreDefaultStyles() =
        libraryOp(R.string.v134_style_default_restored) { runtime.stylePresets.restoreDefaultPresets() }

    fun selectDirectorPreset(id: String?) =
        libraryOp(R.string.v134_director_selected) { runtime.directorPresets.setActivePreset(id) }

    fun setDirectorFollowModel(follow: Boolean) =
        libraryOp(R.string.v134_director_selected) { runtime.directorPresets.setFollowModelType(follow) }

    fun saveDirectorPreset(preset: DirectorPreset) =
        libraryOp(R.string.v134_director_saved) { runtime.directorPresets.savePreset(preset) }

    fun importDirectorPreset(preset: DirectorPreset) =
        libraryOp(R.string.v134_director_saved) {
            runtime.directorPresets.savePreset(preset)
            runtime.directorPresets.setActivePreset(preset.id)
        }

    fun duplicateDirectorPreset(preset: DirectorPreset) {
        val copy = preset.copy(
            id = "custom-${UUID.randomUUID()}",
            name = context.getString(R.string.v134_director_duplicate_name, preset.name),
            builtIn = false
        )
        libraryOp(R.string.v134_director_saved) {
            runtime.directorPresets.savePreset(copy)
            runtime.directorPresets.setActivePreset(copy.id)
        }
    }

    fun deleteDirectorPreset(id: String) =
        libraryOp(R.string.v134_director_deleted) { runtime.directorPresets.deletePreset(id) }

    fun hideBuiltInDirectorPreset(id: String) =
        libraryOp(R.string.v1398_director_hidden_notice) { runtime.directorPresets.hideBuiltInPreset(id) }

    fun restoreBuiltInDirectorPresets() =
        libraryOp(R.string.v1398_director_restored_notice) { runtime.directorPresets.restoreBuiltInPresets() }

    fun selectStDirectorPreset(id: String?) =
        libraryOp(if (id == null) R.string.v134_st_disabled else R.string.v134_st_selected) {
            runtime.stDirectorPresets.setActivePreset(id)
        }

    fun saveStDirectorPreset(document: StPresetDocument) =
        libraryOp(R.string.v134_st_saved) { runtime.stDirectorPresets.savePreset(document) }

    fun importStDirectorPreset(document: StPresetDocument) =
        libraryOp(R.string.v134_st_imported) { runtime.importStDirectorPreset(document) }

    fun deleteStDirectorPreset(id: String) =
        libraryOp(R.string.v134_st_deleted) { runtime.stDirectorPresets.deletePreset(id) }

    fun renameStDirectorPreset(id: String, name: String) =
        libraryOp(R.string.v134_st_renamed) { runtime.stDirectorPresets.renamePreset(id, name) }

    fun saveGlobalLore(entry: LoreEntry) =
        libraryOp(R.string.v134_lore_saved) {
            runtime.lore.upsert(entry.copy(scope = LoreScope.GLOBAL, bookId = null))
        }

    fun deleteGlobalLore(id: String) =
        libraryOp(R.string.v134_lore_deleted) { runtime.lore.delete(id) }

    fun setGlobalLoreEnabled(id: String, enabled: Boolean) =
        libraryOp(R.string.v134_lore_saved) { runtime.lore.setEnabled(id, enabled) }

    fun setGlobalLoreConstant(id: String, isConstant: Boolean) =
        libraryOp(R.string.v134_lore_saved) { runtime.lore.setConstant(id, isConstant) }

    fun createGlobalWorldbook(name: String) =
        libraryOp(R.string.worldbook_notice_created) {
            runtime.lore.createWorldbook(name = name, scope = LoreScope.GLOBAL)
        }

    fun importGlobalWorldbook(
        name: String,
        entries: List<LoreEntry>,
        description: String = "",
        enabled: Boolean = true
    ) {
        val resolvedName = name.trim().ifBlank { context.getString(R.string.worldbook_unnamed) }
        val message = context.getString(R.string.worldbook_notice_imported, resolvedName, entries.size)
        libraryOp(message) {
            runtime.lore.importWorldbook(
                name = resolvedName,
                scope = LoreScope.GLOBAL,
                bookId = null,
                entries = entries,
                description = description,
                enabled = enabled
            )
        }
    }

    fun setGlobalWorldbookEnabled(worldbookId: String, enabled: Boolean) =
        libraryOp(R.string.worldbook_notice_toggled) {
            runtime.lore.setWorldbookEnabled(worldbookId, enabled)
        }

    fun setGlobalWorldbookEntriesEnabled(worldbookId: String, enabled: Boolean) =
        libraryOp(R.string.worldbook_notice_toggled) {
            runtime.lore.setWorldbookEntriesEnabled(worldbookId, enabled)
        }

    fun renameGlobalWorldbook(worldbookId: String, name: String) =
        libraryOp(R.string.worldbook_notice_renamed) {
            runtime.lore.renameWorldbook(worldbookId, name)
        }

    fun deleteGlobalWorldbook(worldbookId: String) =
        libraryOp(R.string.worldbook_notice_deleted) {
            runtime.lore.deleteWorldbook(worldbookId)
        }

    fun importGlobalLore(entries: List<LoreEntry>) {
        val message = context.getString(R.string.v134_lore_imported, entries.size)
        libraryOp(message) {
            withContext(Dispatchers.IO) {
                val existingIds = runtime.lore.list().entries.mapTo(mutableSetOf()) { it.id }
                val prepared = entries.map { entry ->
                    val converted = entry.copy(scope = LoreScope.GLOBAL, bookId = null)
                    if (converted.id in existingIds) converted.copy(id = "${converted.id}-${UUID.randomUUID()}") else converted
                }
                runtime.lore.importEntries(prepared)
            }
        }
    }

    private fun libraryOp(successNotice: Int, action: suspend () -> Unit) {
        if (mutable.value.libraryBusy) return
        val message = context.getString(successNotice)
        libraryOp(message, action)
    }

    private fun libraryOp(successMessage: String, action: suspend () -> Unit) {
        if (mutable.value.libraryBusy) return
        mutable.value = mutable.value.copy(libraryBusy = true, libraryNotice = null, libraryNoticeIsError = false)
        viewModelScope.launch {
            val result = runCatching { withContext(Dispatchers.IO) { action() } }
            if (result.isSuccess) refreshLibrary()
            mutable.value = result.fold(
                onSuccess = {
                    mutable.value.copy(
                        libraryBusy = false,
                        libraryNotice = successMessage,
                        libraryNoticeIsError = false
                    )
                },
                onFailure = { error ->
                    mutable.value.copy(
                        libraryBusy = false,
                        libraryNotice = context.getString(
                            R.string.v134_lore_op_failed,
                            error.message ?: error.javaClass.simpleName
                        ),
                        libraryNoticeIsError = true
                    )
                }
            )
        }
    }

    private suspend fun refreshLibrary() {
        val refreshed = withContext(Dispatchers.IO) {
            runCatching {
                Triple(loadStyles(), loadDirectors(), loadStPresets()) to loadGlobalLoreData()
            }.getOrNull()
        } ?: return
        mutable.value = mutable.value.copy(
            styles = refreshed.first.first,
            directorFile = refreshed.first.second,
            stFile = refreshed.first.third,
            globalWorldbooks = refreshed.second.first,
            globalLore = refreshed.second.second
        )
    }

    private fun loadStyles(): StylePresetState = runCatching { runtime.stylePresets.load() }
        .getOrDefault(StylePresetState())

    private fun loadDirectors(): DirectorPresetFile = runCatching { runtime.directorPresets.load() }
        .getOrDefault(DirectorPresetFile())

    private fun loadStPresets(): StDirectorPresetFile = runCatching { runtime.stDirectorPresets.load() }
        .getOrDefault(StDirectorPresetFile())

    private fun loadGlobalLoreData(): Pair<List<LoreWorldbook>, List<LoreEntry>> = runCatching {
        val library = runtime.lore.list()
        val worldbooks = library.worldbooks
            .filter { it.scope == LoreScope.GLOBAL }
            .sortedWith(compareBy({ it.createdAt }, { it.id }))
        val entries = library.entries
            .filter { it.scope == LoreScope.GLOBAL }
            .sortedWith(compareBy({ it.order }, { it.id }))
        worldbooks to entries
    }.getOrDefault(emptyList<LoreWorldbook>() to emptyList())

    private suspend fun loadRegularPromptInfo(): Triple<String, Long?, String> = runCatching {
        val assignment = providerDao.getAssignment(ModelRole.IMAGE_PROMPT)
            ?: providerDao.getAssignment(ModelRole.CHAT)
            ?: return@runCatching Triple("", null, "")
        val model = assignment.modelId?.let { providerDao.getModel(it) }
            ?: return@runCatching Triple("", null, "")
        val provider = providerDao.getProvider(model.providerId)
        val label = if (provider != null) "${provider.name} · ${model.modelName}" else model.modelName
        Triple(label, model.providerId, model.modelName)
    }.getOrDefault(Triple("", null, ""))

    private suspend fun loadAvailablePromptModels(): List<PromptModelOption> = runCatching {
        val providers = providerDao.observeProviders().first().associateBy { it.id }
        providerDao.observeModels().first()
            .filter { it.type == AiModelType.CHAT }
            .mapNotNull { model ->
                val provider = providers[model.providerId] ?: return@mapNotNull null
                PromptModelOption(provider.id, provider.name, model.modelName, model.id)
            }
    }.getOrDefault(emptyList())
}
