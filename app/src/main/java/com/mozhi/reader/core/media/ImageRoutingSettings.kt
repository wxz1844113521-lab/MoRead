package com.mozhi.reader.core.media

import kotlinx.serialization.Serializable

@Serializable
enum class ImagePurpose { GENERAL, BACKGROUND, SPRITE, CG, INLINE;
    companion object {
        fun fromTask(kind: String): ImagePurpose = entries.firstOrNull { it.name == kind.substringBefore('_') } ?: GENERAL
    }
}

/** An enabled empty pool intentionally blocks that purpose. IDs contain no credentials. */
@Serializable
data class ImagePurposeRule(val enabled: Boolean = false, val presetIds: Set<String> = emptySet())

@Serializable
data class ImageRoutingSettings(
    val purposes: Map<ImagePurpose, ImagePurposeRule> = emptyMap(),
    /** Deprecated legacy allowlist retained only for backward-compatible JSON deserialization. */
    val nsfwPresetIds: Set<String> = emptySet(),
    /** Explicit SFW-only blacklist; normal channels (e.g. NovelAI) are permitted unless marked SFW-only. */
    val sfwOnlyPresetIds: Set<String> = emptySet(),
    val invalid: Boolean = false
) {
    fun permits(
        presetId: String?,
        purpose: ImagePurpose,
        nsfw: Boolean,
        automatic: Boolean,
        presetSfwOnly: Boolean? = null,
        bypassPurposeAllowlist: Boolean = false
    ): Boolean {
        if (invalid) return false
        if (nsfw && (presetSfwOnly == true || (presetId != null && presetId in sfwOnlyPresetIds))) {
            return false
        }
        if (bypassPurposeAllowlist) return true
        val rule = purposes[purpose]
        return !automatic || rule?.enabled != true || presetId in rule.presetIds
    }

    fun remove(presetId: String) = copy(
        purposes = purposes.mapValues { (_, rule) -> rule.copy(presetIds = rule.presetIds - presetId) },
        nsfwPresetIds = nsfwPresetIds - presetId,
        sfwOnlyPresetIds = sfwOnlyPresetIds - presetId
    )
}

/**
 * Evaluates routing permissions while allowing presets in the active multi-scheme rotation pool
 * (`dispatch.presetIds` or [activePresetId]) to bypass legacy static `purposes` allowlists.
 * Invalid routing configs and SFW-only NSFW protections are always strictly enforced.
 */
fun ImageGenerationDispatchSettings.permitsInActiveRotation(
    presetId: String?,
    purpose: ImagePurpose,
    nsfw: Boolean,
    automatic: Boolean,
    presetSfwOnly: Boolean? = null,
    activePresetId: String? = null
): Boolean {
    val inRotationPool = enabled && presetIds.isNotEmpty() && presetId != null &&
        (presetId in presetIds || presetId == activePresetId)
    return routing.permits(
        presetId = presetId,
        purpose = purpose,
        nsfw = nsfw,
        automatic = automatic,
        presetSfwOnly = presetSfwOnly,
        bypassPurposeAllowlist = inRotationPool
    )
}
