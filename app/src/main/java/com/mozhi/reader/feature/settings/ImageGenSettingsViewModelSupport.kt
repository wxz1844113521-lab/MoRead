package com.mozhi.reader.feature.settings

import android.content.Context
import com.mozhi.reader.R
import com.mozhi.reader.ai.media.KeyHealthSnapshot
import com.mozhi.reader.ai.media.SharedImageKeyPoolCoordinator
import com.mozhi.reader.core.director.DirectorPresetStore
import com.mozhi.reader.core.director.StDirectorPresetStore
import com.mozhi.reader.core.illustration.vision.StylePresetStore
import com.mozhi.reader.core.media.ImageApiPreset
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.LinkedDirectorModes
import com.mozhi.reader.core.media.applyLinkedPresetsForScheme
import com.mozhi.reader.core.security.ApiKeyStore
import com.mozhi.reader.core.security.ImageApiKeyPoolStore
import java.io.File

internal fun ImageApiPreset.toLiveSettings(): ImageApiSettings = ImageApiSettings(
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

internal fun applyLinkedAndFormatMessage(
    context: Context,
    preset: ImageApiPreset
): String {
    val visionDir = File(context.filesDir, "nai-vision")
    val linked = applyLinkedPresetsForScheme(
        preset = preset,
        styleStore = StylePresetStore(File(visionDir, "style-presets-v1.json")),
        stDirectorStore = StDirectorPresetStore(visionDir),
        directorStore = DirectorPresetStore(visionDir)
    )
    val extras = buildList {
        linked.appliedStyleName?.let { add(it) }
        linked.appliedDirectorName?.let { name ->
            add(if (name == LinkedDirectorModes.BUILTIN) context.getString(R.string.v139_recipe_mode_builtin) else name)
        }
    }
    return if (extras.isEmpty()) {
        context.getString(R.string.v1398_scheme_switched_plain, preset.name)
    } else {
        context.getString(R.string.v1398_scheme_switched_linked, preset.name, extras.joinToString(" / "))
    }
}

internal fun buildKeyPoolSnapshots(
    apiKeyStore: ApiKeyStore,
    presets: List<ImageApiPreset>
): Pair<Map<String, Int>, Map<String, List<KeyHealthSnapshot>>> {
    val poolStore = ImageApiKeyPoolStore(apiKeyStore)
    val counts = LinkedHashMap<String, Int>(presets.size)
    val snapshots = LinkedHashMap<String, List<KeyHealthSnapshot>>(presets.size)
    presets.forEach { preset ->
        val keys = poolStore.loadKeys(ImageApiSettingsStore.presetApiKeyAlias(preset.id))
        counts[preset.id] = keys.size
        snapshots[preset.id] = SharedImageKeyPoolCoordinator.instance.healthSnapshot(
            keys = keys,
            provider = preset.provider,
            baseUrl = preset.profile.baseUrl
        )
    }
    return counts to snapshots
}

internal suspend fun appendPoolKeysAndFormat(
    context: Context,
    store: ImageApiSettingsStore,
    apiKeyStore: ApiKeyStore,
    presetId: String?,
    rawInput: String
): String? {
    val alias = presetId?.let(ImageApiSettingsStore::presetApiKeyAlias) ?: store.current().apiKeyAlias
    val poolStore = ImageApiKeyPoolStore(apiKeyStore)
    val (updated, added) = poolStore.appendRawKeys(alias, rawInput)
    if (added == 0) {
        return if (updated.isNotEmpty() && rawInput.isNotBlank()) {
            context.getString(R.string.v1398_keypool_duplicate)
        } else null
    }
    SharedImageKeyPoolCoordinator.instance.resetTrips(updated)
    store.notePresetKeySeeded(presetId)
    return context.getString(R.string.v1398_keypool_added, added, updated.size)
}

internal suspend fun removePoolKeyAndFormat(
    context: Context,
    store: ImageApiSettingsStore,
    apiKeyStore: ApiKeyStore,
    presetId: String?,
    keyHash: String
): String {
    val alias = presetId?.let(ImageApiSettingsStore::presetApiKeyAlias) ?: store.current().apiKeyAlias
    val poolStore = ImageApiKeyPoolStore(apiKeyStore)
    val remaining = poolStore.removeKeyByHash(alias, keyHash)
    SharedImageKeyPoolCoordinator.instance.resetTrips(remaining)
    store.notePresetKeySeeded(presetId)
    return context.getString(R.string.v1398_keypool_removed, remaining.size)
}

internal suspend fun saveSchemeDraftWithPool(
    context: Context,
    store: ImageApiSettingsStore,
    apiKeyStore: ApiKeyStore,
    presetId: String?,
    name: String,
    settings: ImageApiSettings,
    newApiKey: String?,
    clearKey: Boolean,
    presets: List<ImageApiPreset>
): String {
    val targetName = name.trim().ifBlank {
        ImageApiSettingsStore.suggestedPresetName(settings.provider, presets)
    }
    val saved = store.saveNamedPreset(targetName, presetId, settings)
    val poolStore = ImageApiKeyPoolStore(apiKeyStore)
    val savedAlias = ImageApiSettingsStore.presetApiKeyAlias(saved.id)
    if (clearKey) {
        SharedImageKeyPoolCoordinator.instance.resetTrips(poolStore.loadKeys(savedAlias))
        poolStore.clearPool(savedAlias)
        if (settings.provider == com.mozhi.reader.core.media.ImageApiProvider.PIXIV) {
            com.mozhi.reader.ai.client.PixivPoolCache.shared.clear()
            com.mozhi.reader.ai.client.PixivProxyCookieSync.shared.clear()
        }
        store.notePresetKeySeeded(saved.id)
    } else if (!newApiKey.isNullOrBlank()) {
        val updated = if (settings.provider == com.mozhi.reader.core.media.ImageApiProvider.PIXIV) {
            val cleanedCookie = com.mozhi.reader.core.media.PixivCompanionSettings.sanitizePhpSessId(newApiKey)
            com.mozhi.reader.ai.client.PixivPoolCache.shared.clear()
            com.mozhi.reader.ai.client.PixivProxyCookieSync.shared.clear()
            if (cleanedCookie.isNotEmpty()) {
                poolStore.saveKeys(savedAlias, listOf(cleanedCookie))
            } else {
                poolStore.loadKeys(savedAlias)
            }
        } else {
            poolStore.appendRawKeys(savedAlias, newApiKey).first
        }
        SharedImageKeyPoolCoordinator.instance.resetTrips(updated)
        store.notePresetKeySeeded(saved.id)
    }
    return context.getString(R.string.v1398_scheme_saved, saved.name)
}

internal suspend fun clearSchemePoolAndReset(
    store: ImageApiSettingsStore,
    apiKeyStore: ApiKeyStore
) {
    val config = store.current()
    val poolStore = ImageApiKeyPoolStore(apiKeyStore)
    SharedImageKeyPoolCoordinator.instance.resetTrips(poolStore.loadKeys(config.apiKeyAlias))
    poolStore.clearPool(config.apiKeyAlias)
    if (config.provider == com.mozhi.reader.core.media.ImageApiProvider.PIXIV) {
        com.mozhi.reader.ai.client.PixivPoolCache.shared.clear()
        com.mozhi.reader.ai.client.PixivProxyCookieSync.shared.clear()
    }
    store.notePresetKeySeeded(config.activePresetId)
}
