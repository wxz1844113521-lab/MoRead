package com.mozhi.reader.feature.illustrationv2

import com.mozhi.reader.ai.illustrationv2.FrozenLoreHit
import com.mozhi.reader.ai.illustrationv2.FrozenPromptSource

enum class ShotStatus { NOT_STARTED, ANALYZING, NEEDS_REVIEW, REVIEWED, GENERATING, CANDIDATE, ADOPTED, FAILED, UNKNOWN }
enum class ReviewStatus { MISSING, CURRENT, STALE }
data class IllustrationNotice(val message: String, val blocking: Boolean = true)
data class IllustrationRulesSummary(
    val title: String = "",
    val detail: String = "",
    val warnings: List<IllustrationNotice> = emptyList()
)
data class GenerationSettingsSummary(
    val scheme: String = "",
    val model: String = "",
    val dimensions: String = "",
    val candidatesPerShot: Int = 1,
    val advanced: List<Pair<String, String>> = emptyList(),
    val advancedExpanded: Boolean = false,
    val configured: Boolean = false
)
data class IllustrationReaderState(
    val sourceExcerpts: List<String> = emptyList(),
    val castSummary: String = "",
    val instruction: String = "",
    val rules: IllustrationRulesSummary = IllustrationRulesSummary(),
    val settings: GenerationSettingsSummary = GenerationSettingsSummary(),
    val notices: List<IllustrationNotice> = emptyList(),
    val busy: Boolean = false,
    val analysisAllowed: Boolean = false,
    val splitProposals: List<SplitProposalUi> = emptyList(),
    val pendingSuggestions: Int = 0,
    val analysisPaused: Boolean = false
) {
    val canAnalyze: Boolean get() = analysisAllowed && !busy && settings.configured &&
        sourceExcerpts.any(String::isNotBlank) && (notices + rules.warnings).none { it.blocking } && splitProposals.isEmpty()
    val canConfirmSplit: Boolean get() = splitProposals.isNotEmpty() && !busy && splitProposals.all { it.passageIds.isNotEmpty() }
}

/** One editable AI storyboard proposal before the session snapshot is frozen. */
data class SplitProposalUi(
    val id: String,
    val passageIds: List<String>,
    val passagePreview: String,
    val summary: String,
    val suggestedFraming: String,
    val characterNames: String
)
data class IllustrationVersionUi(
    val id: String,
    val label: String,
    val localImagePath: String? = null,
    val assetAvailable: Boolean = false,
    val adopted: Boolean = false
)
data class IllustrationCandidateUi(
    val versionId: String,
    val index: Int,
    val label: String,
    val localImagePath: String? = null,
    val assetAvailable: Boolean = false,
    val selected: Boolean = false,
    val adopted: Boolean = false
)
data class IllustrationFrozenParameters(
    val dimensions: String?, val seed: Long?, val steps: Int?, val sampler: String?,
    val scale: Float?, val channel: String
)
data class IllustrationShotUi(
    val id: String,
    val title: String,
    val anchorLabel: String,
    val description: String = "",
    val status: ShotStatus = ShotStatus.NOT_STARTED,
    val review: ReviewStatus = ReviewStatus.MISSING,
    val versions: List<IllustrationVersionUi> = emptyList(),
    val selectedVersionId: String? = null,
    val positive: String = "",
    val negative: String = "",
    val characterFields: List<Pair<String, String>> = emptyList(),
    val recipeFingerprint: String = "",
    val notices: List<IllustrationNotice> = emptyList(),
    val canReview: Boolean = false,
    val generationAllowed: Boolean = false,
    val adoptionAllowed: Boolean = false,
    val canAnalyze: Boolean = false,
    val canRedraw: Boolean = false,
    val canEditPrompt: Boolean = false,
    val pendingAdoption: Boolean = false,
    val frozenParameters: IllustrationFrozenParameters? = null,
    val candidates: List<IllustrationCandidateUi> = emptyList(),
    val manualPromptEdited: Boolean = false,
    val suggestedFraming: String = "",
    val promptSources: List<FrozenPromptSource> = emptyList(),
    /** 本次冻结提示词生效的导演预设名称（普通导演预设或 ST 多图导演预设）。 */
    val directorPresetName: String = "",
    /** 本次冻结提示词命中的蓝灯/绿灯视觉设定条目，供镜头详情审计展示。 */
    val loreHits: List<FrozenLoreHit> = emptyList(),
    /** True when the active prompt is an English-rewrite-failed draft that must be edited before review. */
    val promptDraft: Boolean = false
) {
    val selectedVersion: IllustrationVersionUi? get() = versions.firstOrNull { it.id == selectedVersionId }
    val busy: Boolean get() = status == ShotStatus.ANALYZING || status == ShotStatus.GENERATING
    val canGenerate: Boolean get() = generationAllowed && !busy &&
        status in setOf(ShotStatus.NOT_STARTED, ShotStatus.REVIEWED) &&
        review == ReviewStatus.CURRENT && notices.none { it.blocking }
    val canAdopt: Boolean get() = adoptionAllowed && !busy && selectedVersion?.let {
        it.assetAvailable && !it.localImagePath.isNullOrBlank() && !it.adopted
    } == true
    val selectedCandidate: IllustrationCandidateUi? get() = candidates.firstOrNull { it.selected }
    val hasSelectedAdoptableCandidate: Boolean get() = candidates.any {
        it.selected && it.assetAvailable && !it.localImagePath.isNullOrBlank() && !it.adopted
    }
}
data class IllustrationStoryboardState(
    val chapterTitle: String = "",
    val shots: List<IllustrationShotUi> = emptyList(),
    val castSummary: String = "",
    val settings: GenerationSettingsSummary = GenerationSettingsSummary(),
    val rules: IllustrationRulesSummary = IllustrationRulesSummary(),
    val notices: List<IllustrationNotice> = emptyList(),
    val running: Boolean = false,
    val canPause: Boolean = false,
    val resumeAllowed: Boolean = false,
    val candidateCount: Int = 1,
    val pendingSuggestions: Int = 0,
    val analysisPaused: Boolean = false,
    val adopting: Boolean = false
) {
    val canResume: Boolean get() = resumeAllowed && !running && settings.configured &&
        shots.any { it.canGenerate } &&
        (notices + rules.warnings).none { it.blocking }
    val reviewableCount: Int get() = shots.count { it.canReview && it.review == ReviewStatus.CURRENT }
    val canApproveAll: Boolean get() = reviewableCount > 0 && !running
    val adoptableShots: List<IllustrationShotUi> get() = shots.filter { it.hasSelectedAdoptableCandidate }
    val canAdoptSelected: Boolean get() = adoptableShots.isNotEmpty() && !running && !adopting
}
data class CharacterAppearanceUi(val id: String, val name: String, val detail: String, val locked: Boolean)
data class CharacterOutfitUi(val id: String, val name: String, val detail: String)
data class IllustrationCharacterUi(
    val id: String,
    val name: String,
    val selected: Boolean = false,
    val appearances: List<CharacterAppearanceUi> = emptyList(),
    val selectedAppearanceId: String? = null,
    val outfits: List<CharacterOutfitUi> = emptyList(),
    val currentOutfitId: String? = null
)
data class IllustrationCharactersState(
    val chapterTitle: String = "",
    val characters: List<IllustrationCharacterUi> = emptyList(),
    val notices: List<IllustrationNotice> = emptyList(),
    val editable: Boolean = false
)
interface IllustrationActions {
    fun onManageCharacterLibrary() {}
    fun onResolvePendingAdoption(shotId: String) {}
    fun onAnalyzeShot(shotId: String) {}
    fun onRedraw(shotId: String) {}
    fun onEditPrompt(shotId: String) {}
    fun onBack()
    fun onOpenStoryboard()
    fun onOpenCharacters()
    fun onOpenSettings()
    fun onOpenRules()
    fun onInstructionChange(value: String)
    fun onAnalyze()
    fun onOpenShot(shotId: String)
    fun onSelectVersion(shotId: String, versionId: String)
    fun onReview(shotId: String)
    fun onGenerate(shotId: String)
    fun onAdopt(shotId: String, versionId: String)
    fun onPause()
    fun onResumeNotStarted()
    fun onRetryUnknown(shotId: String) {}
    fun onCharacterSelected(characterId: String, selected: Boolean)
    fun onAppearanceSelected(characterId: String, appearanceId: String)
    fun onOutfitSelected(characterId: String, outfitId: String)
    fun onAdvancedExpanded(expanded: Boolean)
    fun onSplitRemove(index: Int) {}
    fun onSplitMoveUp(index: Int) {}
    fun onSplitMergePrevious(index: Int) {}
    fun onConfirmSplit() {}
    fun onDiscardSplit() {}
    fun onApproveAll() {}
    fun onCandidateSelected(shotId: String, versionId: String, index: Int) {}
    fun onAdoptSelected() {}
    fun onCandidateCountChange(count: Int) {}
    fun onOpenCharacterInbox() {}
}
