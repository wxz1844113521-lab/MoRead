package com.mozhi.reader.feature.settings

import android.content.Context
import com.mozhi.reader.core.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mozhi.reader.R
import com.mozhi.reader.ai.client.AiClientException
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.ai.provider.ImageModelCatalogFetcher
import com.mozhi.reader.core.media.ImageApiPreset
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.ImageGenerationDispatchSettings
import com.mozhi.reader.core.media.ImageProviderProfile
import com.mozhi.reader.core.media.ModelSamplingMemoryStore
import com.mozhi.reader.core.media.ModelSamplingSnapshot
import com.mozhi.reader.core.media.defaultBaseUrl
import com.mozhi.reader.core.media.defaultModel
import com.mozhi.reader.core.media.usesNovelAiDialect
import com.mozhi.reader.core.media.isSfwOnly
import com.mozhi.reader.core.media.isKnownSfwImageEndpoint
import com.mozhi.reader.core.security.ApiKeyStore
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ImageGenSettingsUiState(
    val isLoaded: Boolean = false,
    val settings: ImageApiSettings = ImageApiSettings(),
    val presets: List<ImageApiPreset> = emptyList(),
    val dispatchSettings: ImageGenerationDispatchSettings = ImageGenerationDispatchSettings(),
    val savedProviders: Set<ImageApiProvider> = emptySet(),
    val savedKeyProviders: Set<ImageApiProvider> = emptySet(),
    val hasApiKey: Boolean = false,
    val keyCountsByPresetId: Map<String, Int> = emptyMap(),
    val keyPoolByPresetId: Map<String, List<com.mozhi.reader.ai.media.KeyHealthSnapshot>> = emptyMap(),
    val keyRevision: Int = 0,
    val isTesting: Boolean = false,
    val testImagePath: String? = null,
    val message: String? = null,
    val modelCatalog: ImageModelCatalogState = ImageModelCatalogState()
)

@HiltViewModel
class ImageGenSettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: ImageApiSettingsStore,
    private val apiKeyStore: ApiKeyStore,
    private val clientFactory: AiClientFactory,
    private val mediaGeneration: AiMediaGenerationService,
    @ApplicationScope private val applicationScope: CoroutineScope,
    catalogFetcher: ImageModelCatalogFetcher
) : ViewModel() {

    private val keyRevision = MutableStateFlow(0)
    private val testing = MutableStateFlow(false)
    private val testImage = MutableStateFlow<String?>(null)
    private val message = MutableStateFlow<String?>(null)
    private val modelCatalog = ImageModelCatalogController(viewModelScope, catalogFetcher)
    private val samplingMemory: ModelSamplingMemoryStore by lazy {
        ModelSamplingMemoryStore(File(context.filesDir, "nai-vision/model-params-v1.json"))
    }
    private val writes = SettingsWriteQueue(
        CoroutineScope(applicationScope.coroutineContext + Dispatchers.Main.immediate)
    ) { error -> message.value = "保存失败：${error.message ?: "请重试"}" }

    suspend fun flushPendingWrites(retry: Boolean = false): Boolean {
        if (retry) writes.retryFailed()
        val saved = writes.flush()
        if (saved && message.value?.startsWith("保存失败") == true) message.value = null
        return saved
    }

    fun discardFailedWrites() { writes.discardFailures() }

    private val storeSnapshot = flow {
        store.migrateCredentials(apiKeyStore)
        emitAll(store.snapshot)
    }

    val uiState = combine(
        storeSnapshot,
        store.generationDispatchSettings,
        keyRevision,
        testing,
        testImage,
        message,
        modelCatalog.state
    ) { values ->
        val (settings, presets, profiles) = values[0] as com.mozhi.reader.core.media.ImageApiSettingsSnapshot
        val dispatchSettings = values[1] as ImageGenerationDispatchSettings
        val isTesting = values[3] as Boolean
        val imagePath = values[4] as String?
        val msg = values[5] as String?
        val currentKey = apiKeyStore.get(settings.apiKeyAlias)
        val keyProviders = ImageApiProvider.entries.filterTo(mutableSetOf()) { provider ->
            !apiKeyStore.get(ImageApiSettingsStore.apiKeyAlias(provider)).isNullOrBlank() ||
                presets.any { it.provider == provider &&
                    !apiKeyStore.get(ImageApiSettingsStore.presetApiKeyAlias(it.id)).isNullOrBlank() }
        }
        val configuredProviders = profiles.filterValues { p: ImageProviderProfile ->
            p.baseUrl.isNotBlank() || p.model.isNotBlank()
        }.keys
        val (keyCounts, keyPools) = buildKeyPoolSnapshots(apiKeyStore, presets)
        ImageGenSettingsUiState(
            isLoaded = true,
            settings = settings,
            presets = presets,
            dispatchSettings = dispatchSettings.normalized(),
            savedProviders = configuredProviders,
            savedKeyProviders = keyProviders,
            hasApiKey = !currentKey.isNullOrBlank() || (settings.activePresetId?.let { (keyCounts[it] ?: 0) > 0 } == true),
            keyCountsByPresetId = keyCounts,
            keyPoolByPresetId = keyPools,
            keyRevision = values[2] as Int,
            isTesting = isTesting,
            testImagePath = imagePath,
            message = msg,
            modelCatalog = (values[6] as ImageModelCatalogState).let {
                if (it.matches(settings)) it else ImageModelCatalogState()
            }
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ImageGenSettingsUiState()
    )

    fun setProvider(provider: ImageApiProvider) {
        modelCatalog.dismiss()
        writes.enqueue("switchProvider") {
            store.migrateCredentials(apiKeyStore)
            store.switchProvider(provider)
            testImage.value = null
            keyRevision.value++
        }
    }

    /** Resolving a client reads local configuration only; it never sends a generation request. */
    suspend fun imageToImageCapability(expected: ImageApiSettings): Boolean? {
        if (!writes.flush() || store.current() != expected) return null
        return try {
            val supported = clientFactory.imageGeneration().client.capabilities.imageToImage
            supported.takeIf { store.current() == expected }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Keep credentials and raw client exceptions out of the capability row.
            null
        }
    }

    fun setBaseUrl(value: String): Deferred<Boolean> {
        modelCatalog.dismiss()
        return update("setBaseUrl") { it.copy(baseUrl = value) }
    }
    fun dismissModelCatalog() = modelCatalog.dismiss()

    fun fetchModelCatalog(expectedPresetId: String?, expectedProvider: ImageApiProvider) {
        val request = modelCatalog.prepareRequest()
        viewModelScope.launch {
            if (!writes.flush()) return@launch
            store.migrateCredentials(apiKeyStore)
            val config = store.current()
            if (!modelCatalog.isCurrentRequest(request)) return@launch
            if (config.activePresetId != expectedPresetId || config.provider != expectedProvider) return@launch
            modelCatalog.fetch(config, resolveDraftApiKeyForCatalog(null, config, config.activePresetId, apiKeyStore))
        }
    }

    /** 未保存草稿态直接拉取模型目录：使用编辑器当前表单配置与未保存 Key（为空回退密钥池/默认 Key）。 */
    fun fetchModelCatalogForDraft(draftSettings: ImageApiSettings, draftRawApiKey: String?, presetId: String?) {
        val request = modelCatalog.prepareRequest()
        viewModelScope.launch {
            if (!writes.flush()) return@launch
            store.migrateCredentials(apiKeyStore)
            if (!modelCatalog.isCurrentRequest(request)) return@launch
            val effective = draftSettings.copy(activePresetId = presetId ?: draftSettings.activePresetId)
            val key = resolveDraftApiKeyForCatalog(draftRawApiKey, effective, effective.activePresetId, apiKeyStore)
            modelCatalog.fetch(effective, key, isDraft = true)
        }
    }
    fun setModel(value: String) = update("setModel") { current ->
        val previous = current.model
        val recalled = if (previous.isNotBlank() && value.isNotBlank() &&
            ModelSamplingMemoryStore.normalizeModel(previous) != ModelSamplingMemoryStore.normalizeModel(value)) {
            runCatching {
                samplingMemory.recallOnSwitch(
                    previous, value,
                    ModelSamplingSnapshot(current.steps, current.scale, current.sampler)
                )
            }.getOrNull()
        } else null
        val renamed = current.copy(model = value)
        if (recalled == null) renamed else {
            val maxSteps = if (renamed.usesSafeSizeLock()) ImageApiSettingsStore.FREE_TIER_MAX_STEPS else 50
            renamed.copy(
                steps = recalled.steps.coerceIn(1, maxSteps),
                scale = recalled.scale.coerceIn(0f, 10f),
                sampler = recalled.sampler.ifBlank { renamed.sampler }
            )
        }
    }
    fun setSfwOnly(value: Boolean) = update("setSfwOnly") {
        it.copy(sfwOnly = value || isKnownSfwImageEndpoint(it.baseUrl))
    }
    fun setSize(value: String) = update("setSize") { it.copy(size = value) }
    fun setAspectRatio(value: String) = update("setAspectRatio") { it.copy(aspectRatio = value) }
    fun setResolution(value: String) = update("setResolution") { it.copy(resolution = value) }
    fun setWorkflow(value: String) = update("setWorkflow") {
        it.copy(workflow = value.take(MAX_WORKFLOW_CHARS))
    }
    fun setPositivePrompt(value: String) = update("setPositivePrompt") { it.copy(positivePrompt = value) }
    fun setNegativePrompt(value: String) = update("setNegativePrompt") { it.copy(negativePrompt = value) }
    fun setSampler(value: String) = update("setSampler") { it.copy(sampler = value) }
    fun setSteps(value: Int) = update("setSteps") {
        val maxSteps = if (it.usesSafeSizeLock()) ImageApiSettingsStore.FREE_TIER_MAX_STEPS else 50
        it.copy(steps = value.coerceIn(1, maxSteps))
    }
    fun setScale(value: Float) = update("setScale") { it.copy(scale = value.coerceIn(0f, 10f)) }
    fun setFreeTierOnly(enabled: Boolean) = update("setFreeTierOnly") { current ->
        if (!enabled) current.copy(freeTierOnly = false)
        else current.copy(
            freeTierOnly = true,
            steps = current.steps.coerceIn(1, ImageApiSettingsStore.FREE_TIER_MAX_STEPS),
            size = if (current.size.isNotBlank() && current.usesNovelAiDialect()) {
                ImageApiSettingsStore.clampToNovelAiFreeTier(current.size)
            } else {
                current.size
            }
        )
    }
    fun setNovelAiNativeProtocol(enabled: Boolean?) = update("setNovelAiNativeProtocol") {
        it.copy(novelAiNativeProtocol = enabled)
    }
    fun setPromptAssistant(value: String) = update("setPromptAssistant") {
        it.copy(promptAssistant = value.take(MAX_PROMPT_ASSISTANT_CHARS))
    }

    fun setSystemPrompt(value: String) = update("setSystemPrompt") {
        it.copy(systemPrompt = value.take(6_000))
    }
    fun setUserMessagePrefix(value: String) = update("setUserMessagePrefix") {
        it.copy(userMessagePrefix = value.take(500))
    }

    fun saveApiKey(raw: String): Deferred<Boolean> {
        modelCatalog.dismiss()
        return writes.enqueue("apiKey") {
        val key = raw.trim()
        if (key.isEmpty()) return@enqueue
        store.migrateCredentials(apiKeyStore)
        val config = store.current()
        apiKeyStore.put(config.apiKeyAlias, key)
        store.notePresetKeySeeded(config.activePresetId)
        keyRevision.value++
        message.value = "当前方案的 API Key 已保存"
        }
    }

    fun addKeysToPool(rawInput: String, presetId: String? = null) = writes.enqueue("keyPoolAdd") {
        store.migrateCredentials(apiKeyStore)
        appendPoolKeysAndFormat(context, store, apiKeyStore, presetId, rawInput)?.let { message.value = it }
        keyRevision.value++
    }
    fun removeKeyFromPool(keyHash: String, presetId: String? = null) = writes.enqueue("keyPoolRemove") {
        store.migrateCredentials(apiKeyStore)
        message.value = removePoolKeyAndFormat(context, store, apiKeyStore, presetId, keyHash)
        keyRevision.value++
    }
    fun clearApiKey(): Deferred<Boolean> {
        modelCatalog.dismiss()
        return writes.enqueue("apiKey") {
            store.migrateCredentials(apiKeyStore)
            clearSchemePoolAndReset(store, apiKeyStore)
            keyRevision.value++
            message.value = "已删除当前方案的 API Key"
        }
    }

    fun saveAllSettings() {
        writes.enqueue("savePreset") {
            val current = store.current()
            val active = store.presets.first().firstOrNull { it.id == current.activePresetId }
            if (active == null) createPreset("")
            else store.saveNamedPreset(active.name, active.id)
            message.value = "已保存当前方案"
        }
    }

    fun savePreset(name: String) {
        writes.enqueue("savePreset") {
            val saved = createPreset(name)
            message.value = "已保存预设「${saved.name}」"
        }
    }

    fun applyPreset(presetId: String) {
        modelCatalog.dismiss()
        writes.enqueue("applyPreset") {
            store.migrateCredentials(apiKeyStore)
            val applied = store.applyPreset(presetId)
            testImage.value = null
            keyRevision.value++
            if (applied != null) {
                message.value = applyLinkedAndFormatMessage(context, applied)
            }
        }
    }

    fun duplicatePreset(presetId: String) = writes.enqueue("duplicatePreset") {
        store.migrateCredentials(apiKeyStore)
        val source = store.presets.first().firstOrNull { it.id == presetId } ?: return@enqueue
        val copy = createPreset(context.getString(R.string.v1398_scheme_copy_name, source.name), source.toLiveSettings(), copyKey = false)
        com.mozhi.reader.core.security.ImageApiKeyPoolStore(apiKeyStore).copyPool(
            ImageApiSettingsStore.presetApiKeyAlias(source.id), ImageApiSettingsStore.presetApiKeyAlias(copy.id)
        )
        keyRevision.value++
        message.value = context.getString(R.string.v1398_scheme_duplicated, copy.name)
    }

    /** Unified save for the redesigned scheme editor (settings + optional new/cleared API Key). */
    fun saveSchemeDraft(presetId: String?, name: String, settings: ImageApiSettings, newApiKey: String?, clearKey: Boolean = false) =
        writes.enqueue("saveSchemeDraft") {
            store.migrateCredentials(apiKeyStore)
            message.value = saveSchemeDraftWithPool(context, store, apiKeyStore, presetId, name, settings, newApiKey, clearKey, store.presets.first())
            keyRevision.value++
        }

    fun deletePreset(presetId: String) {
        writes.enqueue("deletePreset") {
            store.migrateCredentials(apiKeyStore)
            store.deletePreset(presetId)
            com.mozhi.reader.core.security.ImageApiKeyPoolStore(apiKeyStore).forgetPool(ImageApiSettingsStore.presetApiKeyAlias(presetId))
            store.forgetPresetCredential(apiKeyStore, presetId)
            keyRevision.value++
            testImage.value = null
            message.value = "已删除预设"
        }
    }

    fun setDispatchEnabled(enabled: Boolean) = writes.enqueue("dispatchEnabled") {
        store.updateGenerationDispatchSettings { it.copy(enabled = enabled) }
    }

    fun toggleDispatchPreset(presetId: String) = writes.enqueue("dispatchPreset") {
        store.updateGenerationDispatchSettings { current ->
            current.copy(
                presetIds = if (presetId in current.presetIds) {
                    current.presetIds - presetId
                } else {
                    current.presetIds + presetId
                }
            )
        }
    }

    fun setDispatchConcurrency(concurrency: Int) = writes.enqueue("dispatchConcurrency") {
        store.updateGenerationDispatchSettings { it.copy(maxConcurrency = concurrency) }
    }

    fun setPurposeEnabled(purpose: com.mozhi.reader.core.media.ImagePurpose, enabled: Boolean) = updateRouting {
        val rule = it.purposes[purpose] ?: com.mozhi.reader.core.media.ImagePurposeRule()
        it.copy(purposes = it.purposes + (purpose to rule.copy(enabled = enabled)))
    }
    fun togglePurposePreset(purpose: com.mozhi.reader.core.media.ImagePurpose, id: String) = updateRouting {
        val rule = it.purposes[purpose] ?: com.mozhi.reader.core.media.ImagePurposeRule()
        it.copy(purposes = it.purposes + (purpose to rule.copy(presetIds =
            if (id in rule.presetIds) rule.presetIds - id else rule.presetIds + id)))
    }
    fun toggleNsfwPreset(id: String) = writes.enqueue("routing") {
        val eligible = store.settingsForPreset(id)?.isSfwOnly == false
        store.updateGenerationDispatchSettings { current ->
            val routing = current.routing
            val next = if (id in routing.sfwOnlyPresetIds && eligible) routing.sfwOnlyPresetIds - id else routing.sfwOnlyPresetIds + id
            current.copy(routing = routing.copy(sfwOnlyPresetIds = next, invalid = false))
        }
    }
    private fun updateRouting(transform: (com.mozhi.reader.core.media.ImageRoutingSettings) -> com.mozhi.reader.core.media.ImageRoutingSettings) =
        writes.enqueue("routing") { store.updateGenerationDispatchSettings { it.copy(routing = transform(it.routing).copy(invalid = false)) } }

    fun renamePreset(presetId: String, name: String) {
        writes.enqueue("renamePreset") {
            val saved = store.renamePreset(presetId, name)
            if (saved != null) message.value = "已重命名为「${saved.name}」"
        }
    }

    fun newPreset(provider: ImageApiProvider, name: String) {
        modelCatalog.dismiss()
        writes.enqueue("newPreset") {
            val defaults = ImageApiSettings(
                provider = provider,
                baseUrl = provider.defaultBaseUrl(),
                model = provider.defaultModel()
            )
            createPreset(name, defaults, copyKey = false)
            testImage.value = null
            message.value = "已新建方案，请填写当前方案的 API Key"
        }
    }

    private suspend fun createPreset(
        name: String,
        config: ImageApiSettings? = null,
        copyKey: Boolean = true
    ): ImageApiPreset {
        store.migrateCredentials(apiKeyStore)
        val source = config ?: store.current()
        val id = UUID.randomUUID().toString()
        if (copyKey) apiKeyStore.copyAlias(source.apiKeyAlias, ImageApiSettingsStore.presetApiKeyAlias(id))
        val resolvedName = name.ifBlank { ImageApiSettingsStore.suggestedPresetName(source.provider, store.presets.first()) }
        val saved = store.saveNamedPreset(resolvedName, id, source)
        // A scheme created after the one-shot upgrade must still be able to claim a historical
        // provider-level single key, without ever touching keys already owned by other presets.
        store.migrateCredentials(apiKeyStore)
        keyRevision.value++
        return saved
    }

    /** 测试当前生效的生图出口（独立配置优先，未配置则回落模型分配）。 */
    fun testGenerate() {
        if (testing.value) return
        viewModelScope.launch {
            if (!writes.flush() || testing.value) return@launch
            testing.value = true
            message.value = null
            try {
                val billing = mediaGeneration.authorizeImageRequest(
                    requestedSize = store.current().effectiveSize,
                    automation = false
                )
                val resolved = clientFactory.imageGeneration()
                val prompt = if (resolved.client.capabilities.tags) {
                    TEST_NOVELAI_PROMPT
                } else {
                    TEST_PROMPT
                }
                val bytes = com.mozhi.reader.ai.media.ImageGenerationSerialGate.withPermit {
                    val generated = resolved.client.generateImages(prompt, size = billing.effectiveSize).first()
                    resolved.client.materializeImage(generated)
                }
                val path = withContext(Dispatchers.IO) {
                    val directory = File(context.cacheDir, "image-api-test").apply { mkdirs() }
                    directory.listFiles()?.forEach(File::delete)
                    val output = File(directory, "test-${System.currentTimeMillis()}.png")
                    output.writeBytes(bytes)
                    output.absolutePath
                }
                testImage.value = path
                message.value = "测试成功：${resolved.label} · ${billing.summary}"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                message.value = when (error) {
                    is AiClientException -> error.message ?: "生成失败"
                    is IllegalArgumentException -> error.message ?: "生成失败"
                    else -> "生成失败:${error.message ?: error.javaClass.simpleName}"
                }
            } finally {
                testing.value = false
            }
        }
    }

    private fun update(key: String, transform: (ImageApiSettings) -> ImageApiSettings) =
        writes.enqueue(key) { store.update(transform) }

    private companion object {
        const val MAX_PROMPT_ASSISTANT_CHARS = 6_000
        const val MAX_WORKFLOW_CHARS = 200_000
        const val TEST_PROMPT = "a quiet study corner, an open thread-bound book under a warm desk lamp, Chinese ink-wash illustration, no text"
        const val TEST_NOVELAI_PROMPT = "masterpiece, best quality, absurdres, 1girl, reading, book, indoors, study, warm_lighting, detailed_background"
    }
}
