package com.mozhi.reader.ai.media

import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.ResolvedImageGeneration
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.ImageGenerationDispatchSettings
import com.mozhi.reader.ai.novel.configurationHash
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

/** Capability requirements copied from a recipe before any paid request is made. */
data class ImageGenerationChannelRequirements(
    val backend: String = "",
    val characterCount: Int = 0,
    val referenceCount: Int = 0,
    val characterReferenceCount: Int = 0,
    val needsSeed: Boolean = false,
    val preferredPresetId: String? = null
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
        val current = resolveOne(saved.presetId, snapshot.recipe.generationChannelRequirements()) ?: return null
        if (current.configurationHash() != saved.configHash) return null
        val resolved = clients.imageGenerationForRequest(saved.presetId, snapshot)
        return ImageGenerationChannel(saved.name, saved.presetId, resolved)
    }
    suspend fun resolve(
        dispatch: ImageGenerationDispatchSettings,
        requirements: ImageGenerationChannelRequirements
    ): List<ImageGenerationChannel> {
        val savedPresets = settingsStore.presets.first()
        val presetNames = savedPresets.associate { it.id to it.name }
        val candidates = mutableListOf<ImageGenerationChannel>()

        // A retry or resumed queue row goes back to its original lane first.
        requirements.preferredPresetId?.let { preferred ->
            resolvePreset(preferred, presetNames[preferred])?.let(candidates::add)
        }

        // The current configuration can be unnamed, so resolve it independently of saved presets.
        runCatching { clients.imageGeneration() }.getOrNull()?.let { resolved ->
            candidates += ImageGenerationChannel(
                name = resolved.presetId?.let(presetNames::get) ?: resolved.label,
                presetId = resolved.presetId,
                resolved = resolved
            )
        }

        val orderedIds = LinkedHashSet<String>().apply {
            requirements.preferredPresetId?.let(::add)
            settingsStore.current().activePresetId?.let(::add)
            addAll(dispatch.presetIds)
        }
        orderedIds.forEach { id ->
            if (candidates.any { it.presetId == id }) return@forEach
            resolvePreset(id, presetNames[id])?.let(candidates::add)
        }

        return compatibleGenerationChannels(candidates, requirements)
    }

    suspend fun resolveOne(
        presetId: String?,
        requirements: ImageGenerationChannelRequirements = ImageGenerationChannelRequirements()
    ): ImageGenerationChannel? {
        if (presetId != null) {
            val saved = settingsStore.presets.first()
            resolvePreset(presetId, saved.firstOrNull { it.id == presetId }?.name)?.let { channel ->
                return compatibleGenerationChannels(listOf(channel), requirements).firstOrNull()
            }
            // An explicitly bound job must never silently move to whichever preset is active now.
            return null
        }
        return runCatching { clients.imageGeneration() }.getOrNull()?.let { resolved ->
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
}

/**
 * Applies model-family and recipe capability checks while preserving candidate order.
 * Multiple relays for the same model family are intentionally retained.
 */
internal fun compatibleGenerationChannels(
    candidates: List<ImageGenerationChannel>,
    requirements: ImageGenerationChannelRequirements
): List<ImageGenerationChannel> {
    val expectedFamily = backendFamily(requirements.backend)
        .takeIf(String::isNotBlank)
        ?: candidates.firstOrNull()?.let { backendFamily(it.resolved.label) }
    val seen = HashSet<String>()
    return candidates.filter { channel ->
        if (!seen.add(channel.identity)) return@filter false
        val capabilities = channel.resolved.client.capabilities
        val sameFamily = expectedFamily.isNullOrBlank() ||
            backendFamily(channel.resolved.label).equals(expectedFamily, ignoreCase = true)
        sameFamily &&
            capabilities.maxCharacters >= requirements.characterCount &&
            capabilities.maxReferences >= requirements.referenceCount &&
            capabilities.maxCharacterReferences >= requirements.characterReferenceCount &&
            (!requirements.needsSeed || capabilities.seed)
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
        backend = backend,
        characterCount = cast.size,
        referenceCount = references.size,
        characterReferenceCount = references.count { it.kind == ReferenceKind.CHARACTER },
        needsSeed = seed != null,
        preferredPresetId = generationChannelPresetId
    )
