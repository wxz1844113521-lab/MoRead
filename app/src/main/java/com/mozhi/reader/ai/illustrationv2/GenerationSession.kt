package com.mozhi.reader.ai.illustrationv2

import kotlinx.serialization.Serializable

@Serializable
data class SelectedPassage(
    val id: String,
    val chapterIndex: Int,
    val startOffset: Int,
    val endOffset: Int,
    val text: String,
    val stableAnchor: String = ""
)

@Serializable
data class RuleSnapshot(
    val id: String,
    val version: Int,
    val fingerprint: String,
    val rules: List<RuleEntry>,
    val warnings: List<String> = emptyList()
)

@Serializable
data class RuleEntry(
    val id: String,
    val title: String,
    val sourceEnabled: Boolean,
    val stage: RuleStage,
    val text: String,
    val unresolvedVariables: List<String> = emptyList(),
    val required: Boolean = false,
    val unknownFields: Map<String, String> = emptyMap(),
    val effectiveEnabled: Boolean = sourceEnabled
)

@Serializable
enum class RuleStage { PLANNING, POSITIVE, NEGATIVE, CHARACTER, UNSUPPORTED }

@Serializable
data class GenerationSessionInput(
    val bookId: Long,
    val chapterIndex: Int,
    val stableAnchor: String,
    val passages: List<SelectedPassage>,
    val bodyHash: String,
    val authorizedChapterIndexes: Set<Int>,
    val authorizedEndOffsets: Map<Int, Int>,
    val characterSnapshot: List<CharacterSnapshot>,
    val ruleSnapshot: RuleSnapshot,
    val recipe: com.mozhi.reader.ai.media.ImageRecipe,
    val schemeId: String,
    val configFingerprint: String
)

@Serializable
data class CharacterSnapshot(
    val key: String,
    val name: String,
    val appearance: String,
    val wardrobe: String,
    val sourceChapterIndex: Int,
    val sourceEndOffset: Int
)

@Serializable
data class FrozenPrompt(
    val recipe: com.mozhi.reader.ai.media.ImageRecipe,
    val positive: String,
    val negative: String,
    val character: List<String>,
    val rulesFingerprint: String,
    val configFingerprint: String,
    val bodyHash: String,
    val fingerprint: String,
    val approvedInputFingerprint: String = "",
    /** Planned recipe before picture controls and freezing; lets control edits re-freeze locally. */
    val baseRecipe: com.mozhi.reader.ai.media.ImageRecipe? = null
)

/** Shot-level worldbook overrides; absent entries inherit the book-wide snapshot. */
@Serializable
data class ShotRuleOverride(
    val entryEnabled: Map<String, Boolean> = emptyMap(),
    val variables: Map<String, Map<String, String>> = emptyMap()
) {
    val isEmpty: Boolean get() = entryEnabled.isEmpty() && variables.isEmpty()
}

/** AI storyboard proposal for one shot before the session snapshot is frozen. */
@Serializable
data class ProposedShot(
    val passageIds: List<String>,
    val summary: String = "",
    val suggestedFraming: String = "",
    val characterKeys: List<String> = emptyList()
)

@Serializable
enum class ShotStatus {
    UNANALYZED, REVIEW, APPROVED, QUEUED, REQUESTING, CANDIDATE, ADOPTED,
    FAILED, PAUSED, UNKNOWN, ANCHOR_EXPIRED, ADOPTING
}

@Serializable
data class ShotVersion(
    val id: String,
    val parentVersionId: String? = null,
    val frozenPrompt: FrozenPrompt,
    val status: ShotStatus = ShotStatus.REVIEW,
    val asset: SessionAsset? = null,
    val createdAt: Long,
    val error: String = "",
    val controls: PromptControls = PromptControls(),
    val manualPromptEdited: Boolean = false,
    /** All candidates generated for this redraw version; `asset` mirrors the selected one. */
    val candidates: List<SessionAsset> = emptyList(),
    val selectedCandidateIndex: Int = 0,
    val requestedCandidates: Int = 1
) {
    fun candidateAssets(): List<SessionAsset> = candidates.ifEmpty { listOfNotNull(asset) }
    fun selectedCandidate(): SessionAsset? = candidateAssets().getOrNull(selectedCandidateIndex)
}

@Serializable
data class SessionAsset(
    val path: String,
    val assetId: Long? = null,
    val mediaType: String? = null,
    val width: Int = 0,
    val height: Int = 0,
    val recipeJson: String,
    val createdAt: Long
)

@Serializable
data class PlannedShot(
    val id: String,
    val order: Int,
    val passageIds: List<String>,
    val summary: String,
    val status: ShotStatus = ShotStatus.UNANALYZED,
    val versions: List<ShotVersion> = emptyList(),
    val activeVersionId: String? = null,
    val adoptedVersionId: String? = null,
    val adoptionPendingVersionId: String? = null,
    val suggestedFraming: String = "",
    val characterKeys: List<String> = emptyList(),
    val ruleOverride: ShotRuleOverride = ShotRuleOverride(),
    val adoptedCandidateIndex: Int? = null,
    val adoptionPendingCandidateIndex: Int? = null
)

@Serializable
enum class SessionStatus { READY, RUNNING, PAUSED, INTERRUPTED, COMPLETE }

@Serializable
data class GenerationSession(
    val id: String,
    val input: GenerationSessionInput,
    val shots: List<PlannedShot>,
    val status: SessionStatus = SessionStatus.READY,
    val currentShotId: String? = null,
    val updatedAt: Long
)

@Serializable
data class GenerationIssue(val code: String, val message: String, val ruleId: String? = null)

@Serializable
data class GenerationPreview(
    val shot: PlannedShot,
    val frozenPrompt: FrozenPrompt? = null,
    val issues: List<GenerationIssue> = emptyList(),
    val mayGenerate: Boolean = false,
    val warnings: List<String> = emptyList()
)
