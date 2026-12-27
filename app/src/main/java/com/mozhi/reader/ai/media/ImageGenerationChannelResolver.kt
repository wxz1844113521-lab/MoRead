package com.mozhi.reader.ai.media

import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.ResolvedImageGeneration
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.ImageGenerationDispatchSettings
import com.mozhi.reader.core.media.isSfwOnly
import com.mozhi.reader.core.media.permitsInActiveRotation
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/** One usable image-generation lane. [presetId] is a configuration identifier, never a credential. */
data class ImageGenerationChannel(
    val name: String,
    val presetId: String?,
    val resolved: ResolvedImageGeneration
) {
    internal val identity: String
        get() = presetId ?: resolved.settings?.baseUrl?.takeIf(String::isNotBlank) ?: resolved.label
}

internal fun ResolvedImageGeneration.configurationHash(): String = MessageDigest.getInstance("SHA-256")
    .digest((label + "|" + settings.toString() + "|" + configurationIdentity).toByteArray())
    .joinToString("") { "%02x".format(it) }

/** Accepts queued 1.29 snapshots created before per-plan prompt fields were added. */
internal fun ResolvedImageGeneration.matchesSavedConfigurationHash(savedHash: String): Boolean =
    configurationHash() == savedHash || legacyConfigurationHash() == savedHash ||
        preNativeProtocolConfigurationHash() == savedHash

/** Snapshot hashes created before `novelAiNativeProtocol` existed default to null. */
private fun ResolvedImageGeneration.preNativeProtocolConfigurationHash(): String {
    val current = settings ?: return configurationHash()
    if (current.novelAiNativeProtocol != null) return configurationHash()
    val previousShape = current.toString().replace(", novelAiNativeProtocol=null", "")
    return MessageDigest.getInstance("SHA-256")
        .digest((label + "|" + previousShape + "|" + configurationIdentity).toByteArray())
        .joinToString("") { "%02x".format(it) }
}

private fun ResolvedImageGeneration.legacyConfigurationHash(): String {
    val current = settings ?: return configurationHash()
    val previousShape = LegacyImageApiSettings(
        current.provider, current.baseUrl, current.model, current.size, current.positivePrompt,
        current.negativePrompt, current.sampler, current.steps, current.scale, current.freeTierOnly,
        current.aspectRatio, current.resolution, current.workflow, current.promptAssistant,
        current.activePresetId, current.sfwOnly
    ).toString().replaceFirst("LegacyImageApiSettings(", "ImageApiSettings(")
    return MessageDigest.getInstance("SHA-256")
        .digest((label + "|" + previousShape + "|" + configurationIdentity).toByteArray())
        .joinToString("") { "%02x".format(it) }
}

/** Field order mirrors the pre-prompt ImageApiSettings data class for existing queue hashes. */
private data class LegacyImageApiSettings(
    val provider: com.mozhi.reader.core.media.ImageApiProvider,
    val baseUrl: String,
    val model: String,
    val size: String,
    val positivePrompt: String,
    val negativePrompt: String,
    val sampler: String,
    val steps: Int,
    val scale: Float,
    val freeTierOnly: Boolean,
    val aspectRatio: String,
    val resolution: String,
    val workflow: String,
    val promptAssistant: String,
    val activePresetId: String?,
    val sfwOnly: Boolean
)

internal fun ImageGenerationChannel.configurationHash(): String = resolved.configurationHash()

/** Capability requirements copied from a recipe before any paid request is made. */
data class ImageGenerationChannelRequirements(
    val backend: String = "",
    val characterCount: Int = 0,
    val referenceCount: Int = 0,
    val characterReferenceCount: Int = 0,
    val needsSeed: Boolean = false,
    val preferredPresetId: String? = null,
    val purpose: com.mozhi.reader.core.media.ImagePurpose = com.mozhi.reader.core.media.ImagePurpose.GENERAL,
    val nsfw: Boolean = false,
    val automatic: Boolean = true,
    val promptDialectTags: Boolean? = null,
    val imageToImage: Boolean = false
)

/**
 * Resolves the active channel plus named dispatch presets into a stable, compatible lane list.
 *
 * Presets are tried by their saved configuration only. The factory still owns credential lookup,
 * so unavailable keys are skipped here and can never leak into diagnostics or persisted recipes.
 */
@Singleton
class ImageGenerationChannelResolver @Inject constructor(
    private val clients: AiClientFactory,
    private val settingsStore: ImageApiSettingsStore
) {
    suspend fun resolveSnapshot(snapshot: com.mozhi.reader.ai.novel.GenerationRequestSnapshot, slot: Int): ImageGenerationChannel? {
        val saved = snapshot.channels.getOrNull(slot % snapshot.channels.size.coerceAtLeast(1)) ?: return null
        val recipe = saved.recipe ?: snapshot.recipe
        val current = resolveOne(saved.presetId, recipe.generationChannelRequirements()) ?: return null
        if (!current.resolved.matchesSavedConfigurationHash(saved.configHash)) return null
        val effective = if (saved.recipe == null) snapshot else snapshot.copy(recipe = recipe,
            steps = recipe.generation?.steps ?: snapshot.steps, sampler = recipe.generation?.sampler.orEmpty(),
            scale = recipe.generation?.scale ?: snapshot.scale,
            aspectRatio = recipe.generation?.aspectRatio.orEmpty(), resolution = recipe.generation?.resolution.orEmpty())
        val resolved = clients.imageGenerationForRequest(saved.presetId, effective)
        return ImageGenerationChannel(saved.name, saved.presetId, resolved)
    }
    suspend fun resolve(
        dispatch: ImageGenerationDispatchSettings,
        requirements: ImageGenerationChannelRequirements
    ): List<ImageGenerationChannel> {
        if (!dispatch.enabled || !requirements.automatic) {
            val fixedRequirements = requirements.copy(automatic = false)
            return listOfNotNull(resolveOne(fixedRequirements.preferredPresetId, fixedRequirements)).filter {
                dispatch.routing.permits(
                    it.presetId, requirements.purpose, requirements.nsfw,
                    automatic = false, presetSfwOnly = it.resolved.settings?.isSfwOnly
                )
            }
        }
        val savedPresets = settingsStore.presets.first()
        val presetNames = savedPresets.associate { it.id to it.name }
        val candidates = mutableListOf<ImageGenerationChannel>()

        // A retry or resumed queue row goes back to its original lane first.
        requirements.preferredPresetId?.let { preferred ->
            resolvePreset(preferred, presetNames[preferred])?.let(candidates::add)
        }

        // The current configuration can be unnamed, so resolve it independently of saved presets.
        resolveCurrentChannel()?.let { resolved ->
            candidates += ImageGenerationChannel(
                name = resolved.presetId?.let(presetNames::get) ?: resolved.label,
                presetId = resolved.presetId,
                resolved = resolved
            )
        }

        val activePresetId = settingsStore.current().activePresetId
        val orderedIds = LinkedHashSet<String>().apply {
            requirements.preferredPresetId?.let(::add)
            activePresetId?.let(::add)
            addAll(dispatch.presetIds)
            dispatch.routing.purposes[requirements.purpose]?.takeIf { it.enabled }?.presetIds?.let(::addAll)
        }
        orderedIds.forEach { id ->
            if (candidates.any { it.presetId == id }) return@forEach
            resolvePreset(id, presetNames[id])?.let(candidates::add)
        }

        return compatibleGenerationChannels(candidates.filter {
            dispatch.permitsInActiveRotation(
                it.presetId, requirements.purpose, requirements.nsfw, requirements.automatic,
                presetSfwOnly = it.resolved.settings?.isSfwOnly,
                activePresetId = activePresetId
            )
        }, requirements)
    }

    suspend fun resolveOne(
        presetId: String?,
        requirements: ImageGenerationChannelRequirements = ImageGenerationChannelRequirements()
    ): ImageGenerationChannel? {
        val routing = if (requirements.nsfw) settingsStore.currentGenerationDispatchSettings().routing else null
        if (presetId != null) {
            val saved = settingsStore.presets.first()
            resolvePreset(presetId, saved.firstOrNull { it.id == presetId }?.name)?.let { channel ->
                if (routing?.permits(
                        channel.presetId, requirements.purpose, requirements.nsfw,
                        automatic = false, presetSfwOnly = channel.resolved.settings?.isSfwOnly
                    ) == false
                ) return null
                return compatibleGenerationChannels(listOf(channel), requirements).firstOrNull()
            }
            // An explicitly bound job must never silently move to whichever preset is active now.
            return null
        }
        return resolveCurrentChannel()?.let { resolved ->
            if (routing?.permits(
                    resolved.presetId, requirements.purpose, requirements.nsfw,
                    automatic = false, presetSfwOnly = resolved.settings?.isSfwOnly
                ) == false
            ) return null
            compatibleGenerationChannels(
                listOf(ImageGenerationChannel(resolved.label, resolved.presetId, resolved)),
                requirements
            ).firstOrNull()
        }
    }

    private suspend fun resolvePreset(presetId: String, name: String?): ImageGenerationChannel? =
        try {
            val resolved = clients.imageGeneration(presetId)
            ImageGenerationChannel(
                name = name ?: resolved.label,
                presetId = presetId,
                resolved = resolved
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }

    private suspend fun resolveCurrentChannel(): ResolvedImageGeneration? =
        try {
            clients.imageGeneration()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
}

/**
 * Applies model-family and recipe capability checks while preserving candidate order.
 * Multiple relays for the same model family are intentionally retained.
 */
internal fun compatibleGenerationChannels(
    candidates: List<ImageGenerationChannel>,
    requirements: ImageGenerationChannelRequirements
): List<ImageGenerationChannel> {
    val expectedFamily = backendFamily(requirements.backend).takeIf(String::isNotBlank)
    val naturalLanguagePool = requirements.promptDialectTags == false
    val seen = HashSet<String>()
    return candidates.filter { channel ->
        if (!seen.add(channel.identity)) return@filter false
        val capabilities = channel.resolved.client.capabilities
        val dialectMatches = requirements.promptDialectTags == null || capabilities.tags == requirements.promptDialectTags
        val sameFamily = if (naturalLanguagePool) {
            !capabilities.tags
        } else {
            expectedFamily.isNullOrBlank() ||
                backendFamily(channel.resolved.label).equals(expectedFamily, ignoreCase = true)
        }
        !(requirements.nsfw && channel.resolved.settings?.isSfwOnly == true) && sameFamily && dialectMatches &&
            capabilities.maxCharacters >= requirements.characterCount &&
            capabilities.maxReferences >= requirements.referenceCount &&
            capabilities.maxCharacterReferences >= requirements.characterReferenceCount &&
            (!requirements.needsSeed || capabilities.seed) &&
            (!requirements.imageToImage || capabilities.imageToImage)
    }
}

/**
 * Label families are the existing backend compatibility boundary. For example,
 * "NovelAI nai-diffusion-4-5-full" keeps its model family while allowing different relay URLs.
 */
internal fun backendFamily(label: String): String =
    label.trim().substringBefore(' ').takeIf(String::isNotBlank).orEmpty()

fun ImageRecipe.generationChannelRequirements(): ImageGenerationChannelRequirements =
    ImageGenerationChannelRequirements(
        backend = if (automaticRouting) "" else backend,
        characterCount = cast.size,
        referenceCount = references.size,
        characterReferenceCount = references.count { it.kind == ReferenceKind.CHARACTER },
        needsSeed = seed != null && !seedIsAutomatic,
        preferredPresetId = generationChannelPresetId,
        purpose = purpose, nsfw = nsfw, automatic = automaticRouting,
        promptDialectTags = promptDialectTags,
        imageToImage = false
    )

/** UI & scheduler summary of how many checked rotation schemes can actually execute in parallel. */
data class RotationCompatibilitySummary(
    val selectedCount: Int,
    val compatibleCount: Int,
    val incompatibleCount: Int,
    val sfwOnlyCount: Int
)

/**
 * Pure heuristic mirroring [compatibleGenerationChannels] for UI transparency:
 * evaluates active scheme + checked rotation presets by prompt dialect & backend family.
 */
fun analyzeRotationCompatibility(
    activeSettings: com.mozhi.reader.core.media.ImageApiSettings,
    presets: List<com.mozhi.reader.core.media.ImageApiPreset>,
    dispatch: ImageGenerationDispatchSettings
): RotationCompatibilitySummary {
    val checkedPresets = presets.filter { it.id in dispatch.presetIds }
    if (checkedPresets.isEmpty()) {
        return RotationCompatibilitySummary(selectedCount = 0, compatibleCount = 0, incompatibleCount = 0, sfwOnlyCount = 0)
    }
    val activeFamily = presetBackendFamily(activeSettings.provider, activeSettings.model)
    val activeUsesTags = presetUsesTagDialect(activeSettings.provider, activeSettings.model)

    val effectivePool = linkedMapOf<String, com.mozhi.reader.core.media.ImageApiPreset>()
    activeSettings.activePresetId?.let { activeId ->
        presets.firstOrNull { it.id == activeId }?.let { effectivePool[it.id] = it }
    }
    checkedPresets.forEach { effectivePool[it.id] = it }

    var compatible = 0
    var incompatible = 0
    var sfwOnly = 0
    effectivePool.values.forEach { preset ->
        val family = presetBackendFamily(preset.provider, preset.profile.model)
        val tags = presetUsesTagDialect(preset.provider, preset.profile.model)
        val sameFamily = if (!activeUsesTags) true else {
            activeFamily.isBlank() || family.equals(activeFamily, ignoreCase = true)
        }
        val isCompatible = sameFamily && tags == activeUsesTags
        if (isCompatible) {
            compatible++
            if (preset.profile.sfwOnly) sfwOnly++
        } else if (preset.id in dispatch.presetIds) {
            incompatible++
        }
    }
    return RotationCompatibilitySummary(
        selectedCount = checkedPresets.size,
        compatibleCount = compatible,
        incompatibleCount = incompatible,
        sfwOnlyCount = sfwOnly
    )
}

private fun presetUsesTagDialect(
    provider: com.mozhi.reader.core.media.ImageApiProvider,
    model: String
): Boolean = provider in setOf(
    com.mozhi.reader.core.media.ImageApiProvider.NOVELAI,
    com.mozhi.reader.core.media.ImageApiProvider.SD_WEBUI,
    com.mozhi.reader.core.media.ImageApiProvider.COMFYUI
) || com.mozhi.reader.core.media.isNovelAiDialectModel(model)

private fun presetBackendFamily(
    provider: com.mozhi.reader.core.media.ImageApiProvider,
    model: String
): String = when {
    provider == com.mozhi.reader.core.media.ImageApiProvider.NOVELAI ||
        com.mozhi.reader.core.media.isNovelAiDialectModel(model) -> "NovelAI"
    provider == com.mozhi.reader.core.media.ImageApiProvider.SD_WEBUI -> "SD-WebUI"
    provider == com.mozhi.reader.core.media.ImageApiProvider.GEMINI -> "Gemini"
    provider == com.mozhi.reader.core.media.ImageApiProvider.GROK -> "Grok"
    provider == com.mozhi.reader.core.media.ImageApiProvider.COMFYUI -> "ComfyUI"
    else -> backendFamily(model)
}
