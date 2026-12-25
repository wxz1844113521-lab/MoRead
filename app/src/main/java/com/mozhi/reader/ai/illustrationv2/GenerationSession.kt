package com.mozhi.reader.ai.illustrationv2

import com.mozhi.reader.ai.director.DirectorModelType
import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.lorebook.LoreSnapshot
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
data class GenerationSessionInput(
    val bookId: Long,
    val chapterIndex: Int,
    val stableAnchor: String,
    val passages: List<SelectedPassage>,
    val bodyHash: String,
    val authorizedChapterIndexes: Set<Int>,
    val authorizedEndOffsets: Map<Int, Int>,
    val characterSnapshot: List<CharacterSnapshot>,
    val lore: LoreSnapshot = LoreSnapshot.EMPTY,
    val recipe: com.mozhi.reader.ai.media.ImageRecipe,
    val schemeId: String,
    val configFingerprint: String,
    val fullChapterAuthorized: Boolean = false,
    val director: DirectorPresetSnapshot = DirectorPresetSnapshot(),
    /** Non-null only for the ST multi-image director route: frozen `<image>` blocks from the chapter-level reply. */
    val stDirector: com.mozhi.reader.ai.stpreset.StDirectorSnapshot? = null
)

@Serializable
data class CharacterSnapshot(
    val key: String,
    val name: String,
    val appearance: String,
    val wardrobe: String,
    val sourceChapterIndex: Int,
    val sourceEndOffset: Int,
    val permanentAppearance: String = "",
    val outfitSplitActive: Boolean = false
)

/** One lorebook entry that contributed to a frozen prompt (kept for the audit/preview UI). */
@Serializable
data class FrozenLoreHit(
    val id: String,
    val title: String,
    val constant: Boolean,
    val matchedKeys: List<String> = emptyList(),
    val contentPreview: String = ""
)

@Serializable
data class FrozenPrompt(
    val recipe: com.mozhi.reader.ai.media.ImageRecipe,
    val positive: String,
    val negative: String,
    val character: List<String>,
    val loreFingerprint: String,
    val configFingerprint: String,
    val bodyHash: String,
    val fingerprint: String,
    val approvedInputFingerprint: String = "",
    /** Planned recipe before directed prompt freezing; lets prompt edits re-freeze locally. */
    val baseRecipe: com.mozhi.reader.ai.media.ImageRecipe? = null,
    val promptSources: List<FrozenPromptSource> = emptyList(),
    /**
     * True when the director returned non-English prompt text and one automatic English rewrite did not pass.
     * The draft stays editable and rejects review/generation until the user edits it into English.
     */
    val draft: Boolean = false,
    val directorPresetId: String = "",
    val directorPresetName: String = "",
    val targetModelType: DirectorModelType = DirectorModelType.TAG,
    val loreHits: List<FrozenLoreHit> = emptyList(),
    val qualityPrefix: String = "",
    val characterNegativePrompts: List<String> = emptyList(),
    /** Non-fatal ST/freeze audit warnings (macro misses, flattened character track, etc.). */
    val warnings: List<String> = emptyList()
)

@Serializable
enum class PromptSourceKind {
    DIRECTOR_PRESET, LORE_CONSTANT, LORE_TRIGGERED, CHARACTER_SNAPSHOT,
    QUALITY_PREFIX, NEGATIVE_PRESET, USER_OVERRIDE, MODEL_DEFAULT
}

@Serializable
enum class PromptSourceField { POSITIVE, NEGATIVE, CHARACTER }

@Serializable
data class FrozenPromptSource(
    val id: String,
    val kind: PromptSourceKind,
    val label: String,
    val field: PromptSourceField,
    val tags: List<String>
)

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
    val adoptedCandidateIndex: Int? = null,
    val adoptionPendingCandidateIndex: Int? = null,
    /** Sliding context window (≤400 chars / ≤3 paragraphs) before this shot's first passage, bounded by the read scope. */
    val loreWindow: String = ""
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
