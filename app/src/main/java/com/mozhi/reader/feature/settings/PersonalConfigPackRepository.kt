package com.mozhi.reader.feature.settings

import android.content.Context
import com.mozhi.reader.core.database.entity.TtsVoiceEntity
import com.mozhi.reader.core.illustration.vision.CharacterCardMeta
import com.mozhi.reader.core.illustration.vision.CharacterCardStore
import com.mozhi.reader.core.illustration.vision.InlineArtTweakPreset
import com.mozhi.reader.core.illustration.vision.InlineArtTweakPresetStore
import com.mozhi.reader.core.illustration.vision.StoryLookPatch
import com.mozhi.reader.core.illustration.vision.StoryLookStore
import com.mozhi.reader.core.illustration.vision.StylePresetStore
import com.mozhi.reader.core.illustrationv2.AtomicFileStore
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.security.ApiKeyStore
import com.mozhi.reader.core.speech.TtsApiProvider
import com.mozhi.reader.core.speech.TtsSettingsStore
import com.mozhi.reader.core.speech.TtsVoiceRepository
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Bridges [PersonalConfigPack] with MoRead's live file stores, DataStores, Room voice table and keystore. */
internal class PersonalConfigPackRepository(
    private val context: Context,
    private val ttsSettingsStore: TtsSettingsStore,
    private val ttsVoiceRepository: TtsVoiceRepository,
    private val imageApiSettingsStore: ImageApiSettingsStore,
    private val apiKeyStore: ApiKeyStore
) {
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true; prettyPrint = true }
    private val styleFile = File(context.filesDir, "nai-vision/style-presets-v1.json")
    private val tweakFile = File(context.filesDir, "nai-vision/inline-art-tweak-presets-v1.json")
    private val cardsFile = File(context.filesDir, "nai-vision/character-cards-v1.json")
    private val looksFile = File(context.filesDir, "nai-vision/story-look-v1.json")

    @Serializable
    private data class CharacterCardFileDto(
        val schemaVersion: Int = 1,
        val books: Map<String, Map<String, CharacterCardMeta>> = emptyMap()
    )

    @Serializable
    private data class StoryLookFileDto(
        val schemaVersion: Int = 1,
        val books: Map<String, Map<String, StoryLookPatch>> = emptyMap()
    )

    @Serializable
    private data class TweakStoreDto(
        val schemaVersion: Int = 1,
        val presets: List<InlineArtTweakPreset> = emptyList()
    )

    suspend fun collect(includeSecrets: Boolean): PersonalConfigPack {
        val styleState = StylePresetStore(styleFile).load()
        val tweaks = InlineArtTweakPresetStore.forFile(tweakFile).loadAll().filterNot { it.builtIn }
        val cards = runCatching {
            AtomicFileStore.readWithRecovery(cardsFile) { target ->
                json.decodeFromString(CharacterCardFileDto.serializer(), target.readText(Charsets.UTF_8))
            }?.value?.books.orEmpty()
        }.getOrDefault(emptyMap())
        val looks = runCatching {
            AtomicFileStore.readWithRecovery(looksFile) { target ->
                json.decodeFromString(StoryLookFileDto.serializer(), target.readText(Charsets.UTF_8))
            }?.value?.books.orEmpty()
        }.getOrDefault(emptyMap())
        val voices = ttsVoiceRepository.getVoices().map { v ->
            PersonalVoiceEntry(
                voiceId = v.voiceId,
                displayName = v.displayName,
                tags = v.tags,
                gender = v.gender,
                providerHint = v.providerHint,
                extraJson = v.extraJson,
                pinned = v.pinned,
                sortOrder = v.sortOrder
            )
        }
        val ttsPrefs = with(PersonalConfigPackCodec) { ttsSettingsStore.current().toPackPreferences() }
        val imageSnap = imageApiSettingsStore.snapshot.first()
        val imagePresets = imageSnap.presets.map { PersonalImagePresetEntry(it.id, it.name, it.provider, it.profile) }
        val secrets = if (includeSecrets) {
            collectSecrets(imagePresets.filterNot { it.provider == ImageApiProvider.PIXIV }.map { it.id })
        } else null
        return PersonalConfigPackCodec.sanitize(
            PersonalConfigPack(
                exportedAt = System.currentTimeMillis(),
                includesSecrets = includeSecrets,
                stylePresets = StylePresetPackSection(
                    globalStyleId = styleState.globalStyleId,
                    bookStyleOverrides = styleState.bookStyleOverrides.mapKeys { it.key.toString() },
                    presets = styleState.presets
                ),
                customTweakTags = tweaks,
                characterCards = cards,
                storyLooks = looks,
                voices = voices,
                ttsPreferences = ttsPrefs,
                imagePresets = imagePresets,
                activeImagePresetId = imageSnap.settings.activePresetId,
                apiSecrets = secrets
            ),
            includeSecrets = includeSecrets
        )
    }

    suspend fun exportToShareFile(includeSecrets: Boolean): Pair<File, PersonalConfigSummary> {
        val pack = collect(includeSecrets)
        val dir = File(context.cacheDir, "export").apply { mkdirs() }
        val file = File(dir, PersonalConfigPackCodec.defaultFileName(includeSecrets))
        AtomicFileStore.writeText(file, PersonalConfigPackCodec.encode(pack, includeSecrets))
        return file to PersonalConfigPackCodec.summarize(pack)
    }

    suspend fun importMerge(rawIncoming: PersonalConfigPack): PersonalConfigSummary {
        val incoming = PersonalConfigPackCodec.sanitize(rawIncoming, includeSecrets = rawIncoming.includesSecrets)
        incoming.stylePresets?.let { section ->
            val store = StylePresetStore(styleFile)
            section.presets.forEach { preset -> runCatching { store.savePreset(preset) } }
            section.globalStyleId?.takeIf(String::isNotBlank)?.let { runCatching { store.setGlobalStyle(it) } }
            section.bookStyleOverrides.forEach { (rawId, styleId) ->
                if (styleId.isNotBlank()) rawId.toLongOrNull()?.let { runCatching { store.setBookStyle(it, styleId) } }
            }
        }
        if (incoming.customTweakTags.isNotEmpty()) {
            AtomicFileStore.withFileLock(tweakFile) {
                val current = runCatching {
                    AtomicFileStore.readWithRecovery(tweakFile) { f ->
                        json.decodeFromString(TweakStoreDto.serializer(), f.readText(Charsets.UTF_8))
                    }?.value
                }.getOrNull() ?: TweakStoreDto()
                val merged = linkedMapOf<String, InlineArtTweakPreset>().apply {
                    current.presets.forEach { put(it.id, it) }
                    incoming.customTweakTags.forEach { put(it.id, it.copy(builtIn = false)) }
                }.values.toList()
                val encoded = json.encodeToString(TweakStoreDto.serializer(), TweakStoreDto(1, merged))
                AtomicFileStore.writeText(tweakFile, encoded)
            }
        }
        val cardStore = CharacterCardStore(cardsFile)
        incoming.characterCards.forEach { (rawId, entries) ->
            val bookId = rawId.toLongOrNull() ?: return@forEach
            entries.values.forEach { meta -> runCatching { cardStore.saveCard(bookId, meta) } }
        }
        val lookStore = StoryLookStore(looksFile)
        incoming.storyLooks.forEach { (rawId, entries) ->
            val bookId = rawId.toLongOrNull() ?: return@forEach
            entries.values.forEach { patch -> runCatching { lookStore.savePatch(bookId, patch) } }
        }
        if (incoming.voices.isNotEmpty()) {
            val existingByKey = ttsVoiceRepository.getVoices().associateBy {
                it.providerHint.lowercase() to it.voiceId.lowercase()
            }
            incoming.voices.filter { it.voiceId.isNotBlank() }.forEach { entry ->
                val existing = existingByKey[entry.providerHint.lowercase() to entry.voiceId.lowercase()]
                val entity = TtsVoiceEntity(
                    id = existing?.id ?: 0L,
                    voiceId = entry.voiceId,
                    displayName = entry.displayName,
                    tags = entry.tags,
                    gender = entry.gender,
                    providerHint = entry.providerHint,
                    extraJson = entry.extraJson,
                    pinned = entry.pinned,
                    sortOrder = entry.sortOrder
                )
                runCatching { ttsVoiceRepository.save(entity) }
            }
        }
        incoming.ttsPreferences?.let { prefs ->
            ttsSettingsStore.update { current -> with(PersonalConfigPackCodec) { prefs.applyTo(current) } }
        }
        if (incoming.imagePresets.isNotEmpty()) {
            val prev = imageApiSettingsStore.current()
            val savedIds = mutableSetOf<String>()
            incoming.imagePresets.forEach { entry ->
                if (entry.id.isBlank() || entry.name.isBlank()) return@forEach
                val p = entry.profile
                val settings = prev.copy(
                    provider = entry.provider, baseUrl = p.baseUrl, model = p.model, size = p.size,
                    positivePrompt = p.positivePrompt, negativePrompt = p.negativePrompt,
                    sampler = p.sampler, steps = p.steps, scale = p.scale, freeTierOnly = p.freeTierOnly,
                    aspectRatio = p.aspectRatio, resolution = p.resolution, workflow = p.workflow,
                    promptAssistant = p.promptAssistant, systemPrompt = p.systemPrompt,
                    userMessagePrefix = p.userMessagePrefix, activePresetId = entry.id,
                    sfwOnly = p.sfwOnly, novelAiNativeProtocol = p.novelAiNativeProtocol,
                    linkedStylePresetId = p.linkedStylePresetId, linkedDirectorMode = p.linkedDirectorMode,
                    linkedStPresetId = p.linkedStPresetId, linkedDirectorPresetId = p.linkedDirectorPresetId
                )
                runCatching {
                    imageApiSettingsStore.saveNamedPreset(entry.name, presetId = entry.id, settings = settings)
                    savedIds += entry.id
                }
            }
            val targetId = incoming.activeImagePresetId?.takeIf { it in savedIds }
                ?: prev.activePresetId?.takeIf { it.isNotBlank() }
            if (targetId != null) runCatching { imageApiSettingsStore.applyPreset(targetId) }
            else imageApiSettingsStore.update { prev }
        }
        if (incoming.includesSecrets) {
            incoming.apiSecrets.orEmpty().forEach { (alias, secret) ->
                if (alias.isNotBlank() && secret.isNotBlank()) apiKeyStore.put(alias, secret)
            }
        }
        return PersonalConfigPackCodec.summarize(incoming)
    }

    private fun collectSecrets(imagePresetIds: List<String>): Map<String, String> {
        val out = linkedMapOf<String, String>()
        val imageAliases = buildList {
            ImageApiProvider.entries
                .filterNot { it == ImageApiProvider.PIXIV }
                .forEach { add(ImageApiSettingsStore.apiKeyAlias(it)) }
            imagePresetIds.forEach { add(ImageApiSettingsStore.presetApiKeyAlias(it)) }
        }
        val aliases = buildList {
            add(TtsSettingsStore.API_KEY_ALIAS)
            TtsApiProvider.entries.forEach { add(TtsSettingsStore.apiKeyAlias(it)) }
            imageAliases.forEach { alias ->
                add(alias)
                add(com.mozhi.reader.core.security.ImageApiKeyPoolStore.poolAlias(alias))
            }
        }
        aliases.distinct().forEach { alias ->
            apiKeyStore.get(alias)?.takeIf(String::isNotBlank)?.let { out[alias] = it }
        }
        return out
    }
}
