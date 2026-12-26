package com.mozhi.reader.ai.novel

import com.mozhi.reader.ai.media.*
import com.mozhi.reader.core.media.*

/** Freeze effective parameters for each candidate before the user-authorized request can start. */
internal suspend fun automaticGenerationPlan(
    task: com.mozhi.reader.core.database.entity.NovelWorkbenchTaskEntity,
    draft: GenerationDraft,
    historical: ImageRecipe?,
    selected: ImageGenerationChannel?,
    dispatch: ImageGenerationDispatchSettings,
    resolver: ImageGenerationChannelResolver,
    rotation: ImageChannelRotation,
    seedOffset: Int,
    billingConfirmed: Boolean,
    text: (Int) -> String
): GenerationRequestSnapshot {
    val purpose = ImagePurpose.fromTask(task.kind)
    val requirements = ImageGenerationChannelRequirements(
        referenceCount = historical?.references?.size ?: 0,
        characterReferenceCount = historical?.references?.count { it.kind == ReferenceKind.CHARACTER } ?: 0,
        needsSeed = draft.seed != null, purpose = purpose, nsfw = draft.nsfw,
        promptDialectTags = historical?.promptDialectTags ?: selected?.resolved?.client?.capabilities?.tags ?: false
    )
    val rawCandidates = resolver.resolve(dispatch, requirements).filter {
        draft.allowedPresetIds.isEmpty() || it.presetId in draft.allowedPresetIds
    }.filter { lane -> lane.resolved.client.capabilities.multilingual ||
        (draft.positive + draft.negative).none { it in '\u3400'..'\u9FFF' }
    }
    val usedFallback = rawCandidates.isEmpty()
    val candidates = rawCandidates.ifEmpty {
        val fallback = selected ?: resolver.resolveOne(null)
        if (fallback != null) {
            require(!draft.nsfw || fallback.resolved.settings?.isSfwOnly != true) {
                text(com.mozhi.reader.R.string.image_routing_sfw_blocked)
            }
            listOf(fallback)
        } else {
            emptyList()
        }
    }
    require(candidates.isNotEmpty()) { text(com.mozhi.reader.R.string.image_dispatch_no_compatible_channel) }
    val snapshots = candidates.map { lane ->
        val cfg = requireNotNull(lane.resolved.settings) { text(com.mozhi.reader.R.string.image_routing_save_preset) }
        val supportedSize = cfg.workbenchSize(draft.size)
        val size = supportedSize.ifBlank { cfg.workbenchSize(cfg.provider.workbenchAssetSize(task.kind)) }
        require(cfg.provider in setOf(ImageApiProvider.GEMINI, ImageApiProvider.GROK, ImageApiProvider.PIXIV) || size.isNotBlank()) { text(com.mozhi.reader.R.string.wb_size_invalid) }
        val ratio = draft.aspectRatio.takeIf { it in cfg.provider.aspectRatioOptions() }
            ?: cfg.provider.workbenchAssetRatio(task.kind)
        val resolution = draft.resolution.takeIf { it in cfg.provider.resolutionOptions() } ?: cfg.resolution
        val decision = cfg.copy(aspectRatio = ratio, resolution = resolution).billingDecision(size)
        val recipe = (historical ?: ImageRecipe()).copy(
            cast = emptyList(), style = (draft.creativeStyle ?: historical?.style ?: StyleSpec()).copy(negative = draft.negative),
            promptOverride = draft.positive.trim(),
            seed = if (lane.resolved.client.capabilities.seed) draft.seed?.let { (it + seedOffset) and 0xFFFFFFFFL }
                ?: kotlin.random.Random.nextLong(0x1_0000_0000L) else null,
            seedIsAutomatic = draft.seed == null, size = decision.effectiveSize,
            backend = lane.resolved.label, generationChannelPresetId = lane.presetId,
            exactRequest = true, automaticRouting = !usedFallback, purpose = purpose, nsfw = draft.nsfw,
            generationChannelBound = true,
            generationChannelConfigHash = "",
            promptDialectTags = requirements.promptDialectTags,
            generation = RecipeGenerationParameters(decision.effectiveSteps, cfg.sampler, cfg.scale, ratio, resolution)
        )
        GenerationChannelSnapshot(lane.presetId, lane.name, lane.resolved.label, lane.configurationHash(), recipe)
    }
    val slot = rotation.nextSlot(candidates)
    val recipe = snapshots[slot].recipe!!
    return GenerationRequestSnapshot(recipe, snapshots, recipe.generation?.steps ?: 23,
        recipe.generation?.sampler.orEmpty(), recipe.generation?.scale ?: 5f,
        recipe.generation?.aspectRatio.orEmpty(), recipe.generation?.resolution.orEmpty(), billingConfirmed,
        channelSlot = slot)
}
