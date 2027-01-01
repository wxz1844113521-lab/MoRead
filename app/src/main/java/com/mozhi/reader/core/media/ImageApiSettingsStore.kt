package com.mozhi.reader.core.media

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.mozhi.reader.core.security.ApiKeyStore
import com.mozhi.reader.core.security.ImageApiKeyPoolStore
import java.net.URI
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.sqrt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

@Singleton
class ImageApiSettingsStore @Inject constructor(
    private val dataStore: DataStore<Preferences>
) {
    val settings: Flow<ImageApiSettings> = dataStore.data.map(::readFrom)

    val profilesByProvider: Flow<Map<ImageApiProvider, ImageProviderProfile>> = dataStore.data.map(::readProfiles)

    val presets: Flow<List<ImageApiPreset>> = dataStore.data.map(::readPresets)

    /** The one preset currently supplying the live settings, if the user selected a saved preset. */
    val activePresetId: Flow<String?> = dataStore.data.map { it[KEY_ACTIVE_PRESET_ID] }

    /** Read the selection, parameters and cards from a single DataStore emission. */
    val snapshot: Flow<ImageApiSettingsSnapshot> = dataStore.data.map {
        val presets = readPresets(it)
        ImageApiSettingsSnapshot(readFrom(it), presets, readProfiles(it), ImageCategoryModels.read(it, presets))
    }

    val generationDispatchSettings: Flow<ImageGenerationDispatchSettings> = dataStore.data.map {
        readGenerationDispatchSettings(it)
    }

    val pixivCompanionSettings: Flow<PixivCompanionSettings> = dataStore.data.map {
        PixivCompanionSettings.readFrom(it)
    }

    suspend fun currentPixivCompanionSettings(): PixivCompanionSettings =
        pixivCompanionSettings.first()

    suspend fun updatePixivCompanionSettings(
        transform: (PixivCompanionSettings) -> PixivCompanionSettings
    ) {
        dataStore.edit { prefs ->
            PixivCompanionSettings.writeTo(prefs, transform(PixivCompanionSettings.readFrom(prefs)))
        }
    }

    /**
     * Moves the old shared key into the active provider alias, infers the legacy selected preset
     * once, and keeps backfilling legacy provider keys into presets that never received their own
     * `image-preset-key-<id>` credential. Existing per-preset keys are never overwritten.
     */
    suspend fun migrateCredentials(keys: ApiKeyStore) {
        dataStore.edit { prefs ->
            val storedSettings = readFrom(prefs)
            val presets = readPresets(prefs)
            val migrated = prefs[KEY_CREDENTIALS_MIGRATED] == true
            val current = if (migrated) {
                storedSettings
            } else {
                val activePreset = storedSettings.activePresetId
                    ?.let { id -> presets.firstOrNull { it.id == id } }
                    ?: if (storedSettings.activePresetId == null) {
                        presets.firstOrNull { it.matchesLegacySelection(storedSettings) }
                    } else null
                storedSettings.copy(activePresetId = activePreset?.id).also { resolved ->
                    writeCurrent(prefs, resolved)
                    syncActivePreset(prefs, resolved)
                }
            }
            keys.migrateAlias(API_KEY_ALIAS, apiKeyAlias(current.provider))
            val seeded = prefs[KEY_PRESET_KEYS_SEEDED]?.toMutableSet() ?: mutableSetOf()
            var seededChanged = false
            presets.forEach { preset ->
                if (preset.id !in seeded) {
                    // copyAlias returns the existing preset key untouched, copies a legacy provider
                    // key when the preset has none, or returns null when no key exists yet.
                    val key = keys.copyAlias(apiKeyAlias(preset.provider), presetApiKeyAlias(preset.id))
                    if (!key.isNullOrBlank()) {
                        seeded.add(preset.id)
                        seededChanged = true
                    }
                }
            }
            if (seededChanged) prefs[KEY_PRESET_KEYS_SEEDED] = seeded
            if (!migrated) prefs[KEY_CREDENTIALS_MIGRATED] = true
        }
    }

    /** Pins a preset as explicitly handled so legacy provider keys never overwrite its state. */
    suspend fun notePresetKeySeeded(presetId: String?) {
        if (presetId == null) return
        dataStore.edit { prefs -> markPresetKeySeeded(prefs, presetId) }
    }

    /** Saves the key for the current scheme/draft and pins presets that now own a credential. */
    suspend fun saveCredential(keys: ApiKeyStore, rawKey: String) {
        val key = rawKey.trim()
        if (key.isEmpty()) return
        migrateCredentials(keys)
        val config = current()
        keys.put(config.apiKeyAlias, key)
        notePresetKeySeeded(config.activePresetId)
    }

    /** Clears only the current scheme/draft key; a cleared preset never re-inherits a legacy key. */
    suspend fun clearCredential(keys: ApiKeyStore) {
        migrateCredentials(keys)
        val config = current()
        ImageApiKeyPoolStore(keys).clearPool(config.apiKeyAlias)
        notePresetKeySeeded(config.activePresetId)
    }

    /** Removes one preset's isolated key and lets its id be recycled without stale inheritance state. */
    suspend fun forgetPresetCredential(keys: ApiKeyStore, presetId: String) {
        ImageApiKeyPoolStore(keys).forgetPool(presetApiKeyAlias(presetId))
        dataStore.edit { prefs ->
            val seeded = prefs[KEY_PRESET_KEYS_SEEDED]?.toMutableSet() ?: return@edit
            if (seeded.remove(presetId)) prefs[KEY_PRESET_KEYS_SEEDED] = seeded
        }
    }

    private fun markPresetKeySeeded(prefs: MutablePreferences, presetId: String) {
        val seeded = prefs[KEY_PRESET_KEYS_SEEDED]?.toMutableSet() ?: mutableSetOf()
        if (seeded.add(presetId)) prefs[KEY_PRESET_KEYS_SEEDED] = seeded
    }

    suspend fun current(): ImageApiSettings = settings.first()

    suspend fun categoryPresetId(purpose: ImagePurpose): String? = snapshot.first().categoryModels.presetId(purpose)

    /** Only this category changes; the active API configuration and credentials remain untouched. */
    suspend fun setCategoryModel(category: ImageModelCategory, presetId: String?) {
        dataStore.edit { prefs ->
            require(presetId == null || readPresets(prefs).any { it.id == presetId })
            ImageCategoryModels.write(prefs, category, presetId)
        }
    }

    suspend fun globalStyleTemplateId(purpose: ImagePurpose): String? =
        dataStore.data.first()[styleDefaultKey(ImageModelCategory.forPurpose(purpose))]

    suspend fun bookStyleTemplateId(bookId: Long, purpose: ImagePurpose): String? =
        dataStore.data.first()[bookStyleDefaultKey(bookId, ImageModelCategory.forPurpose(purpose))]

    suspend fun setGlobalStyleTemplateId(purpose: ImagePurpose, templateId: String?) {
        dataStore.edit { prefs ->
            val key = styleDefaultKey(ImageModelCategory.forPurpose(purpose))
            if (templateId == null) prefs.remove(key) else prefs[key] = templateId
        }
    }

    suspend fun setBookStyleTemplateId(bookId: Long, purpose: ImagePurpose, templateId: String?) {
        dataStore.edit { prefs ->
            val key = bookStyleDefaultKey(bookId, ImageModelCategory.forPurpose(purpose))
            if (templateId == null) prefs.remove(key) else prefs[key] = templateId
        }
    }

    /** Called only after the old fixed words have been copied into a recoverable creative preset. */
    suspend fun retireLegacyFixedPrompts() {
        dataStore.edit { prefs ->
            val current = readFrom(prefs)
            writeCurrent(prefs, current.copy(positivePrompt = "", negativePrompt = "", userMessagePrefix = ""))
            val profiles = readProfiles(prefs).mapValues { (_, profile) -> profile.copy(
                positivePrompt = "", negativePrompt = "", userMessagePrefix = "") }
            prefs[KEY_PROFILES_JSON] = profileJson.encodeToString(
                MapSerializer(String.serializer(), ImageProviderProfile.serializer()), profiles.mapKeys { it.key.name })
            val presets = readPresets(prefs).map { preset -> preset.copy(profile = preset.profile.copy(
                positivePrompt = "", negativePrompt = "", userMessagePrefix = "")) }
            prefs[KEY_PRESETS_JSON] = profileJson.encodeToString(ListSerializer(ImageApiPreset.serializer()), presets)
        }
    }

    private fun styleDefaultKey(category: ImageModelCategory) = stringPreferencesKey("image_style_default_${category.name.lowercase()}")
    private fun bookStyleDefaultKey(bookId: Long, category: ImageModelCategory) =
        stringPreferencesKey("image_book_style_default_${bookId}_${category.name.lowercase()}")

    suspend fun settingsForPreset(presetId: String): ImageApiSettings? =
        presets.first().firstOrNull { it.id == presetId }?.toSettings()

    suspend fun legacyCreativeConfigurations(): List<Triple<String, String, ImageApiSettings>> {
        val prefs = dataStore.data.first()
        val active = readFrom(prefs)
        val named = readPresets(prefs)
        val profiles = readProfiles(prefs)
        return buildList {
            add(Triple("legacy-original-active", "我的原配置", active))
            named.forEach { add(Triple("legacy-original-preset-${it.id}", "我的原配置 · ${it.name}", it.toSettings())) }
            profiles.forEach { (provider, profile) ->
                add(Triple("legacy-original-provider-${provider.name.lowercase()}", "我的原配置 · ${provider.name}",
                    active.copy(provider = provider, activePresetId = null, baseUrl = profile.baseUrl,
                        model = profile.model, size = profile.size, positivePrompt = profile.positivePrompt,
                        negativePrompt = profile.negativePrompt, sampler = profile.sampler, steps = profile.steps,
                        scale = profile.scale, freeTierOnly = profile.freeTierOnly, aspectRatio = profile.aspectRatio,
                        resolution = profile.resolution, workflow = profile.workflow, promptAssistant = profile.promptAssistant,
                        systemPrompt = profile.systemPrompt, userMessagePrefix = profile.userMessagePrefix,
                        sfwOnly = profile.sfwOnly, novelAiNativeProtocol = profile.novelAiNativeProtocol,
                        linkedStylePresetId = profile.linkedStylePresetId,
                        linkedDirectorMode = profile.linkedDirectorMode,
                        linkedStPresetId = profile.linkedStPresetId,
                        linkedDirectorPresetId = profile.linkedDirectorPresetId)))
            }
        }.distinctBy { it.first }
    }

    suspend fun currentGenerationDispatchSettings(): ImageGenerationDispatchSettings =
        generationDispatchSettings.first().normalized()

    suspend fun updateGenerationDispatchSettings(
        transform: (ImageGenerationDispatchSettings) -> ImageGenerationDispatchSettings
    ) {
        dataStore.edit { prefs ->
            val next = transform(readGenerationDispatchSettings(prefs)).normalized()
            prefs[KEY_DISPATCH_ENABLED] = next.enabled
            prefs[KEY_DISPATCH_PRESET_IDS] = profileJson.encodeToString(
                ListSerializer(String.serializer()),
                next.presetIds.toList()
            )
            prefs[KEY_DISPATCH_CONCURRENCY] = next.maxConcurrency
            prefs[KEY_ROUTING_JSON] = profileJson.encodeToString(ImageRoutingSettings.serializer(), next.routing)
        }
    }

    suspend fun update(transform: (ImageApiSettings) -> ImageApiSettings) {
        dataStore.edit { prefs ->
            val next = transform(readFrom(prefs))
            writeCurrent(prefs, next)
            syncActivePreset(prefs, next)
        }
    }

    /** 切换服务商时自动保存当前配置并恢复目标服务商的历史设置（首次切换则填官方默认值）。 */
    suspend fun switchProvider(nextProvider: ImageApiProvider) {
        dataStore.edit { prefs ->
            val current = readFrom(prefs)
            if (nextProvider == current.provider) return@edit
            writeCurrent(prefs, current)
            val targetId = readProviderSelections(prefs)[nextProvider.name]
            val targetPreset = readPresets(prefs).firstOrNull {
                it.id == targetId && it.provider == nextProvider
            }
            if (targetPreset != null) {
                writeCurrent(prefs, targetPreset.toSettings())
                return@edit
            }
            val profiles = readProfiles(prefs)
            val targetProfile = profiles[nextProvider] ?: ImageProviderProfile(
                baseUrl = nextProvider.defaultBaseUrl(),
                model = nextProvider.defaultModel(),
                steps = DEFAULT_SAFE_STEPS,
                freeTierOnly = true
            )
            val next = current.copy(
                activePresetId = null,
                provider = nextProvider,
                baseUrl = targetProfile.baseUrl.ifBlank { nextProvider.defaultBaseUrl() },
                model = targetProfile.model.ifBlank { nextProvider.defaultModel() },
                size = targetProfile.size,
                positivePrompt = targetProfile.positivePrompt,
                negativePrompt = targetProfile.negativePrompt,
                sampler = targetProfile.sampler,
                steps = targetProfile.steps,
                scale = targetProfile.scale,
                freeTierOnly = targetProfile.freeTierOnly,
                aspectRatio = targetProfile.aspectRatio,
                resolution = targetProfile.resolution,
                workflow = targetProfile.workflow,
                promptAssistant = targetProfile.promptAssistant,
                systemPrompt = targetProfile.systemPrompt,
                userMessagePrefix = targetProfile.userMessagePrefix,
                sfwOnly = targetProfile.sfwOnly,
                novelAiNativeProtocol = targetProfile.novelAiNativeProtocol,
                linkedStylePresetId = targetProfile.linkedStylePresetId,
                linkedDirectorMode = targetProfile.linkedDirectorMode,
                linkedStPresetId = targetProfile.linkedStPresetId,
                linkedDirectorPresetId = targetProfile.linkedDirectorPresetId
            )
            writeCurrent(prefs, next)
        }
    }

    suspend fun saveNamedPreset(
        name: String,
        presetId: String? = null,
        settings: ImageApiSettings? = null
    ): ImageApiPreset {
        val requestedName = name.trim().ifBlank { "未命名方案" }
        var created: ImageApiPreset? = null
        dataStore.edit { prefs ->
            val current = settings ?: readFrom(prefs)
            val list = readPresets(prefs).toMutableList()
            val existingIdx = presetId?.let { id -> list.indexOfFirst { it.id == id } } ?: -1
            val id = if (existingIdx >= 0) list[existingIdx].id else presetId ?: UUID.randomUUID().toString()
            val uniqueName = uniquePresetName(requestedName, list, exceptId = id)
            val preset = ImageApiPreset(
                id = id,
                name = uniqueName,
                provider = current.provider,
                profile = current.toProfile()
            )
            if (existingIdx >= 0) list[existingIdx] = preset else list.add(0, preset)
            prefs[KEY_PRESETS_JSON] = profileJson.encodeToString(ListSerializer(ImageApiPreset.serializer()), list)
            writeCurrent(prefs, current.copy(activePresetId = preset.id))
            created = preset
        }
        return created!!
    }

    suspend fun renamePreset(presetId: String, name: String): ImageApiPreset? {
        val requestedName = name.trim().ifBlank { return null }
        var renamed: ImageApiPreset? = null
        dataStore.edit { prefs ->
            val list = readPresets(prefs).toMutableList()
            val index = list.indexOfFirst { it.id == presetId }
            if (index < 0) return@edit
            val current = list[index]
            val next = current.copy(name = uniquePresetName(requestedName, list, exceptId = presetId))
            list[index] = next
            prefs[KEY_PRESETS_JSON] = profileJson.encodeToString(ListSerializer(ImageApiPreset.serializer()), list)
            renamed = next
        }
        return renamed
    }

    suspend fun applyPreset(presetId: String): ImageApiPreset? {
        var applied: ImageApiPreset? = null
        dataStore.edit { prefs ->
            val preset = readPresets(prefs).firstOrNull { it.id == presetId } ?: return@edit
            val current = readFrom(prefs)
            writeCurrent(prefs, current)
            writeCurrent(prefs, preset.toSettings())
            applied = preset
        }
        return applied
    }

    suspend fun deletePreset(presetId: String) {
        dataStore.edit { prefs ->
            val current = readFrom(prefs)
            val presets = readPresets(prefs)
            val deletedIndex = presets.indexOfFirst { it.id == presetId }
            if (deletedIndex < 0) return@edit
            val list = presets.filterNot { it.id == presetId }
            prefs[KEY_PRESETS_JSON] = profileJson.encodeToString(ListSerializer(ImageApiPreset.serializer()), list)
            prefs[KEY_PROVIDER_SELECTIONS] = profileJson.encodeToString(
                MapSerializer(String.serializer(), String.serializer()),
                readProviderSelections(prefs).filterValues { it != presetId }
            )
            val dispatch = readGenerationDispatchSettings(prefs)
            prefs[KEY_ROUTING_JSON] = profileJson.encodeToString(ImageRoutingSettings.serializer(), dispatch.routing.remove(presetId))
            if (presetId in dispatch.presetIds) {
                val nextDispatch = dispatch.copy(presetIds = dispatch.presetIds - presetId)
                prefs[KEY_DISPATCH_PRESET_IDS] = profileJson.encodeToString(
                    ListSerializer(String.serializer()),
                    nextDispatch.presetIds.toList()
                )
            }
            if (current.activePresetId == presetId) {
                val next = list.getOrNull(deletedIndex) ?: list.firstOrNull()
                if (next != null) {
                    writeCurrent(prefs, next.toSettings())
                } else {
                    writeCurrent(prefs, ImageApiSettings(provider = current.provider))
                }
            }
            ImageModelCategory.entries.forEach { category ->
                if (prefs[category.key] == presetId) prefs.remove(category.key)
            }
        }
    }

    private fun syncActivePreset(
        prefs: MutablePreferences,
        settings: ImageApiSettings
    ) {
        val activeId = prefs[KEY_ACTIVE_PRESET_ID] ?: return
        val list = readPresets(prefs).toMutableList()
        val index = list.indexOfFirst { it.id == activeId }
        if (index < 0) {
            prefs.remove(KEY_ACTIVE_PRESET_ID)
            return
        }
        list[index] = list[index].copy(
            provider = settings.provider,
            profile = settings.toProfile()
        )
        prefs[KEY_PRESETS_JSON] = profileJson.encodeToString(ListSerializer(ImageApiPreset.serializer()), list)
    }

    private fun uniquePresetName(requested: String, presets: List<ImageApiPreset>, exceptId: String? = null): String {
        val occupied = presets.asSequence()
            .filterNot { it.id == exceptId }
            .map { it.name }
            .toSet()
        if (requested !in occupied) return requested
        var suffix = 2
        while ("$requested ($suffix)" in occupied) suffix++
        return "$requested ($suffix)"
    }

    private fun writeCurrent(prefs: MutablePreferences, next: ImageApiSettings) {
        writeSettings(prefs, next)
        val profiles = readProfiles(prefs).toMutableMap().apply { this[next.provider] = next.toProfile() }
        prefs[KEY_PROFILES_JSON] = profileJson.encodeToString(
            MapSerializer(String.serializer(), ImageProviderProfile.serializer()),
            profiles.mapKeys { it.key.name }
        )
        val selections = readProviderSelections(prefs).toMutableMap()
        if (next.activePresetId == null) selections.remove(next.provider.name)
        else selections[next.provider.name] = next.activePresetId
        prefs[KEY_PROVIDER_SELECTIONS] = profileJson.encodeToString(
            MapSerializer(String.serializer(), String.serializer()), selections
        )
    }

    private fun readProviderSelections(prefs: Preferences): Map<String, String> = runCatching {
        profileJson.decodeFromString(
            MapSerializer(String.serializer(), String.serializer()),
            prefs[KEY_PROVIDER_SELECTIONS] ?: "{}"
        )
    }.getOrDefault(emptyMap())

    private fun writeSettings(prefs: androidx.datastore.preferences.core.MutablePreferences, next: ImageApiSettings) {
        if (next.activePresetId == null) prefs.remove(KEY_ACTIVE_PRESET_ID)
        else prefs[KEY_ACTIVE_PRESET_ID] = next.activePresetId
        prefs[KEY_PROVIDER] = next.provider.name
        prefs[KEY_BASE_URL] = next.baseUrl
        prefs[KEY_MODEL] = next.model
        prefs[KEY_SIZE] = next.size
        prefs[KEY_POSITIVE] = next.positivePrompt
        prefs[KEY_NEGATIVE] = next.negativePrompt
        prefs[KEY_SAMPLER] = next.sampler
        prefs[KEY_STEPS] = next.steps
        prefs[KEY_SCALE] = next.scale
        prefs[KEY_FREE_TIER_ONLY] = next.freeTierOnly
        prefs[KEY_SFW_ONLY] = next.sfwOnly
        val nativeProtocol = next.novelAiNativeProtocol
        if (nativeProtocol == null) prefs.remove(KEY_NOVELAI_NATIVE_PROTOCOL)
        else prefs[KEY_NOVELAI_NATIVE_PROTOCOL] = nativeProtocol.toString()
        prefs.putOptionalString(KEY_LINKED_STYLE_ID, next.linkedStylePresetId)
        prefs.putOptionalString(KEY_LINKED_DIRECTOR_MODE, next.linkedDirectorMode)
        prefs.putOptionalString(KEY_LINKED_ST_ID, next.linkedStPresetId)
        prefs.putOptionalString(KEY_LINKED_DIRECTOR_ID, next.linkedDirectorPresetId)
        prefs[KEY_ASPECT_RATIO] = next.aspectRatio
        prefs[KEY_RESOLUTION] = next.resolution
        prefs[KEY_WORKFLOW] = next.workflow
        prefs[KEY_PROMPT_ASSISTANT] = next.promptAssistant
        prefs[KEY_SYSTEM_PROMPT] = next.systemPrompt
        prefs[KEY_USER_MESSAGE_PREFIX] = next.userMessagePrefix
    }

    private fun readFrom(prefs: Preferences): ImageApiSettings = ImageApiSettings(
        provider = prefs[KEY_PROVIDER]
            ?.let { raw -> ImageApiProvider.entries.firstOrNull { it.name == raw } }
            ?: ImageApiProvider.OPENAI_IMAGES,
        baseUrl = prefs[KEY_BASE_URL].orEmpty(),
        model = prefs[KEY_MODEL].orEmpty(),
        size = prefs[KEY_SIZE].orEmpty(),
        positivePrompt = prefs[KEY_POSITIVE].orEmpty(),
        negativePrompt = prefs[KEY_NEGATIVE].orEmpty(),
        sampler = prefs[KEY_SAMPLER].orEmpty(),
        steps = prefs[KEY_STEPS] ?: DEFAULT_SAFE_STEPS,
        scale = prefs[KEY_SCALE] ?: 5f,
        freeTierOnly = prefs[KEY_FREE_TIER_ONLY] ?: true,
        sfwOnly = prefs[KEY_SFW_ONLY] ?: false,
        novelAiNativeProtocol = prefs[KEY_NOVELAI_NATIVE_PROTOCOL]?.toBooleanStrictOrNull(),
        linkedStylePresetId = prefs[KEY_LINKED_STYLE_ID],
        linkedDirectorMode = prefs[KEY_LINKED_DIRECTOR_MODE],
        linkedStPresetId = prefs[KEY_LINKED_ST_ID],
        linkedDirectorPresetId = prefs[KEY_LINKED_DIRECTOR_ID],
        aspectRatio = prefs[KEY_ASPECT_RATIO].orEmpty(),
        resolution = prefs[KEY_RESOLUTION].orEmpty(),
        workflow = prefs[KEY_WORKFLOW].orEmpty(),
        promptAssistant = prefs[KEY_PROMPT_ASSISTANT].orEmpty(),
        systemPrompt = prefs[KEY_SYSTEM_PROMPT].orEmpty(),
        userMessagePrefix = prefs[KEY_USER_MESSAGE_PREFIX].orEmpty(),
        activePresetId = prefs[KEY_ACTIVE_PRESET_ID]
    )

    private fun readProfiles(prefs: Preferences): Map<ImageApiProvider, ImageProviderProfile> {
        val raw = prefs[KEY_PROFILES_JSON].orEmpty()
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            profileJson.decodeFromString(MapSerializer(String.serializer(), ImageProviderProfile.serializer()), raw)
                .mapNotNull { (key, value) ->
                    ImageApiProvider.entries.firstOrNull { it.name == key }?.let { it to value }
                }
                .toMap()
        }.getOrDefault(emptyMap())
    }

    private fun readPresets(prefs: Preferences): List<ImageApiPreset> {
        val raw = prefs[KEY_PRESETS_JSON].orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            profileJson.decodeFromString(ListSerializer(ImageApiPreset.serializer()), raw)
        }.getOrDefault(emptyList())
    }

    private fun readGenerationDispatchSettings(prefs: Preferences): ImageGenerationDispatchSettings {
        val ids = runCatching {
            profileJson.decodeFromString(
                ListSerializer(String.serializer()),
                prefs[KEY_DISPATCH_PRESET_IDS].orEmpty()
            )
        }.getOrDefault(emptyList()).toSet()
        return ImageGenerationDispatchSettings(
            enabled = prefs[KEY_DISPATCH_ENABLED] ?: false,
            presetIds = ids,
            maxConcurrency = (prefs[KEY_DISPATCH_CONCURRENCY] ?: 2).coerceIn(2, 3),
            routing = prefs[KEY_ROUTING_JSON]?.let { raw -> runCatching {
                profileJson.decodeFromString(ImageRoutingSettings.serializer(), raw)
            }.getOrElse { ImageRoutingSettings(invalid = true) } } ?: ImageRoutingSettings()
        )
    }

    private fun ImageApiSettings.toProfile(): ImageProviderProfile = ImageProviderProfile(
        baseUrl = baseUrl,
        model = model,
        size = size,
        positivePrompt = positivePrompt,
        negativePrompt = negativePrompt,
        sampler = sampler,
        steps = steps,
        scale = scale,
        freeTierOnly = freeTierOnly,
        aspectRatio = aspectRatio,
        resolution = resolution,
        workflow = workflow,
        promptAssistant = promptAssistant,
        systemPrompt = systemPrompt,
        userMessagePrefix = userMessagePrefix,
        sfwOnly = sfwOnly,
        novelAiNativeProtocol = novelAiNativeProtocol,
        linkedStylePresetId = linkedStylePresetId,
        linkedDirectorMode = linkedDirectorMode,
        linkedStPresetId = linkedStPresetId,
        linkedDirectorPresetId = linkedDirectorPresetId
    )

    /** The old settings page highlighted presets by these five fields. */
    private fun ImageApiPreset.matchesLegacySelection(settings: ImageApiSettings): Boolean =
        provider == settings.provider &&
            profile.baseUrl == settings.baseUrl &&
            profile.model == settings.model &&
            profile.steps == settings.steps &&
            profile.freeTierOnly == settings.freeTierOnly

    private fun ImageApiPreset.toSettings(): ImageApiSettings = ImageApiSettings(
        provider = provider,
        baseUrl = profile.baseUrl,
        model = profile.model,
        size = profile.size,
        positivePrompt = profile.positivePrompt,
        negativePrompt = profile.negativePrompt,
        sampler = profile.sampler,
        steps = profile.steps,
        scale = profile.scale,
        freeTierOnly = profile.freeTierOnly,
        aspectRatio = profile.aspectRatio,
        resolution = profile.resolution,
        workflow = profile.workflow,
        promptAssistant = profile.promptAssistant,
        systemPrompt = profile.systemPrompt,
        userMessagePrefix = profile.userMessagePrefix,
        activePresetId = id,
        sfwOnly = profile.sfwOnly,
        novelAiNativeProtocol = profile.novelAiNativeProtocol,
        linkedStylePresetId = profile.linkedStylePresetId,
        linkedDirectorMode = profile.linkedDirectorMode,
        linkedStPresetId = profile.linkedStPresetId,
        linkedDirectorPresetId = profile.linkedDirectorPresetId
    )

    private fun MutablePreferences.putOptionalString(key: Preferences.Key<String>, value: String?) {
        val clean = value?.trim()?.takeIf(String::isNotEmpty)
        if (clean == null) remove(key) else this[key] = clean
    }

    companion object {
        /** 独立生图 API Key 在 EncryptedSharedPreferences 里的旧共享别名（向各服务商平滑迁移）。 */
        const val API_KEY_ALIAS = "standalone-image-api"
        const val API_KEY_PRESET_ALIAS_PREFIX = "image-preset-key-"
        const val DEFAULT_SAFE_STEPS = 23
        const val FREE_TIER_MAX_STEPS = 28
        /** NovelAI 免费档（free）总像素上限 1024x1024 = 1,048,576。 */
        const val FREE_TIER_MAX_PIXEL_AREA = 1024L * 1024L

        fun apiKeyAlias(provider: ImageApiProvider): String =
            "standalone-image-api-${provider.name.lowercase()}"

        fun presetApiKeyAlias(presetId: String): String = "$API_KEY_PRESET_ALIAS_PREFIX$presetId"

        fun suggestedPresetName(provider: ImageApiProvider, presets: List<ImageApiPreset>): String {
            val providerName = when (provider) {
                ImageApiProvider.OPENAI_IMAGES -> "OpenAI Images"
                ImageApiProvider.OPENAI_CHAT -> "OpenAI Chat"
                ImageApiProvider.NOVELAI -> "NovelAI"
                ImageApiProvider.SD_WEBUI -> "SD WebUI"
                ImageApiProvider.GEMINI -> "Gemini"
                ImageApiProvider.GROK -> "Grok"
                ImageApiProvider.COMFYUI -> "ComfyUI"
                ImageApiProvider.PIXIV -> "Pixiv 伴读"
            }
            val prefix = "$providerName 方案"
            val existingNumbers = presets.asSequence()
                .filter { it.name.startsWith(prefix) }
                .mapNotNull { it.name.removePrefix(prefix).trim().toIntOrNull() }
                .toSet()
            var number = 1
            while (number in existingNumbers) number++
            return "$prefix $number"
        }

        fun pixelAreaOf(rawSize: String): Long? {
            val parts = rawSize.lowercase().split('x', '×')
            val w = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: return null
            val h = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: return null
            if (w <= 0 || h <= 0) return null
            return w.toLong() * h
        }

        /** 将超额分辨率按比例收回到 NovelAI 免费档上限（1536x1024 -> 1216x832，1024x1536 -> 832x1216）。 */
        fun clampToNovelAiFreeTier(rawSize: String): String {
            val parts = rawSize.lowercase().split('x', '×')
            val width = parts.getOrNull(0)?.trim()?.toIntOrNull()
            val height = parts.getOrNull(1)?.trim()?.toIntOrNull()
            if (width == null || height == null || width <= 0 || height <= 0) return "832x1216"
            if (width == 1536 && height == 1024) return "1216x832"
            if (width == 1024 && height == 1536) return "832x1216"
            if (width == height && width.toLong() * height > FREE_TIER_MAX_PIXEL_AREA) return "1024x1024"
            fun align(value: Int): Int = (value / 64 * 64).coerceIn(64, 1280)
            var w = align(width)
            var h = align(height)
            while (w.toLong() * h > FREE_TIER_MAX_PIXEL_AREA) {
                val factor = sqrt(FREE_TIER_MAX_PIXEL_AREA.toDouble() / (w.toLong() * h)).toFloat() * 0.99f
                val nextW = align((w * factor).toInt())
                val nextH = align((h * factor).toInt())
                if (nextW == w && nextH == h) break
                w = nextW
                h = nextH
            }
            return "${w}x$h"
        }

        private val profileJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        private val KEY_PROVIDER = stringPreferencesKey("image_api_provider")
        private val KEY_BASE_URL = stringPreferencesKey("image_api_base_url")
        private val KEY_MODEL = stringPreferencesKey("image_api_model")
        private val KEY_SIZE = stringPreferencesKey("image_api_size")
        private val KEY_POSITIVE = stringPreferencesKey("image_api_positive")
        private val KEY_NEGATIVE = stringPreferencesKey("image_api_negative")
        private val KEY_SAMPLER = stringPreferencesKey("image_api_sampler")
        private val KEY_STEPS = intPreferencesKey("image_api_steps")
        private val KEY_SCALE = floatPreferencesKey("image_api_scale")
        private val KEY_FREE_TIER_ONLY = booleanPreferencesKey("image_api_free_tier_only")
        private val KEY_SFW_ONLY = booleanPreferencesKey("image_api_sfw_only")
        private val KEY_NOVELAI_NATIVE_PROTOCOL = stringPreferencesKey("image_api_novelai_native_protocol")
        private val KEY_LINKED_STYLE_ID = stringPreferencesKey("image_api_linked_style_id")
        private val KEY_LINKED_DIRECTOR_MODE = stringPreferencesKey("image_api_linked_director_mode")
        private val KEY_LINKED_ST_ID = stringPreferencesKey("image_api_linked_st_id")
        private val KEY_LINKED_DIRECTOR_ID = stringPreferencesKey("image_api_linked_director_id")
        private val KEY_ASPECT_RATIO = stringPreferencesKey("image_api_aspect_ratio")
        private val KEY_RESOLUTION = stringPreferencesKey("image_api_resolution")
        private val KEY_WORKFLOW = stringPreferencesKey("image_api_workflow")
        private val KEY_PROMPT_ASSISTANT = stringPreferencesKey("image_api_prompt_assistant")
        private val KEY_SYSTEM_PROMPT = stringPreferencesKey("image_api_system_prompt")
        private val KEY_USER_MESSAGE_PREFIX = stringPreferencesKey("image_api_user_message_prefix")
        private val KEY_PROFILES_JSON = stringPreferencesKey("image_api_provider_profiles")
        private val KEY_PRESETS_JSON = stringPreferencesKey("image_api_presets")
        private val KEY_ACTIVE_PRESET_ID = stringPreferencesKey("image_api_active_preset_id")
        private val KEY_PROVIDER_SELECTIONS = stringPreferencesKey("image_api_provider_active_presets")
        private val KEY_DISPATCH_ENABLED = booleanPreferencesKey("image_api_dispatch_enabled")
        private val KEY_DISPATCH_PRESET_IDS = stringPreferencesKey("image_api_dispatch_preset_ids")
        private val KEY_DISPATCH_CONCURRENCY = intPreferencesKey("image_api_dispatch_concurrency")
        private val KEY_ROUTING_JSON = stringPreferencesKey("image_api_routing_v1")
        private val KEY_CREDENTIALS_MIGRATED = booleanPreferencesKey("image_api_preset_keys_migrated_v1")
        private val KEY_PRESET_KEYS_SEEDED = stringSetPreferencesKey("image_api_preset_keys_seeded_v1")
    }
}
