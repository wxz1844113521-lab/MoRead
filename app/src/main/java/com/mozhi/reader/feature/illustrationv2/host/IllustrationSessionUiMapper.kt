package com.mozhi.reader.feature.illustrationv2.host

import com.mozhi.reader.ai.illustrationv2.GenerationSession
import com.mozhi.reader.ai.illustrationv2.GenerationSessionInput
import com.mozhi.reader.ai.illustrationv2.PlannedShot
import com.mozhi.reader.ai.illustrationv2.ShotStatus as SessionShotStatus
import com.mozhi.reader.ai.illustrationv2.sessionFingerprint
import com.mozhi.reader.feature.illustrationv2.*
import java.io.File

internal fun PlannedShot.toIllustrationUi(
    session: GenerationSession,
    selectedVersion: String? = null,
    liveInput: GenerationSessionInput? = null,
    busy: Boolean = false,
    title: String,
    anchorLabel: String,
    candidateLabel: (Int) -> String = { it.toString() },
    forceStale: Boolean = false
): IllustrationShotUi {
    val active = versions.firstOrNull { it.id == activeVersionId }
    val selected = versions.firstOrNull { it.id == selectedVersion } ?: active
    val current = !forceStale && liveInput != null && sessionFingerprint(liveInput) == sessionFingerprint(session.input)
    val bodyMatches = liveInput != null && liveInput.bodyHash == session.input.bodyHash
    val shotInput = session.input
    val frozenCurrent = current && selected?.frozenPrompt?.approvedInputFingerprint == sessionFingerprint(shotInput) &&
        selected.frozenPrompt.bodyHash == shotInput.bodyHash &&
        selected.frozenPrompt.loreFingerprint == shotInput.lore.fingerprint &&
        selected.frozenPrompt.configFingerprint == shotInput.configFingerprint
    val prompt = selected?.frozenPrompt
    val uiStatus = when (status) {
        SessionShotStatus.UNANALYZED, SessionShotStatus.PAUSED -> ShotStatus.NOT_STARTED
        SessionShotStatus.REVIEW, SessionShotStatus.ANCHOR_EXPIRED -> ShotStatus.NEEDS_REVIEW
        SessionShotStatus.APPROVED -> ShotStatus.REVIEWED
        SessionShotStatus.QUEUED, SessionShotStatus.REQUESTING, SessionShotStatus.ADOPTING -> ShotStatus.GENERATING
        SessionShotStatus.CANDIDATE -> ShotStatus.CANDIDATE
        SessionShotStatus.ADOPTED -> ShotStatus.ADOPTED
        SessionShotStatus.FAILED -> ShotStatus.FAILED
        SessionShotStatus.UNKNOWN -> ShotStatus.UNKNOWN
    }
    val actionable = !busy && adoptionPendingVersionId == null
    val candidateAssets = selected?.candidateAssets().orEmpty()
    val selectedIndex = selected?.selectedCandidateIndex ?: 0
    val adoptedIndex = adoptedCandidateIndex ?: 0
    val selectedCandidateAdopted = selected != null && selected.id == adoptedVersionId && adoptedIndex == selectedIndex
    val candidates = selected?.let { version ->
        version.candidateAssets().mapIndexed { index, asset ->
            IllustrationCandidateUi(
                versionId = version.id, index = index, label = candidateLabel(index + 1),
                localImagePath = asset.path, assetAvailable = File(asset.path).isFile,
                selected = index == selectedIndex,
                adopted = version.id == adoptedVersionId && adoptedIndex == index
            )
        }
    }.orEmpty()
    val selectedAsset = candidateAssets.getOrNull(selectedIndex)
    val selectedAssetAvailable = selectedAsset?.let { asset -> File(asset.path).isFile && asset.path.isNotBlank() } == true
    val promptDraft = prompt?.draft == true
    return IllustrationShotUi(
        id = id, title = title, anchorLabel = anchorLabel, description = summary,
        status = if (busy && status == SessionShotStatus.UNANALYZED) ShotStatus.ANALYZING else uiStatus,
        review = when {
            prompt == null -> ReviewStatus.MISSING
            frozenCurrent && status in setOf(SessionShotStatus.APPROVED, SessionShotStatus.PAUSED,
                SessionShotStatus.CANDIDATE, SessionShotStatus.ADOPTED) -> ReviewStatus.CURRENT
            !current -> ReviewStatus.STALE
            else -> ReviewStatus.MISSING
        },
        versions = versions.mapIndexed { index, version -> IllustrationVersionUi(
            version.id, "${index + 1}", version.asset?.path,
            version.asset?.path?.let { File(it).isFile } == true, version.id == adoptedVersionId
        ) },
        selectedVersionId = selected?.id,
        positive = prompt?.positive.orEmpty(), negative = prompt?.negative.orEmpty(),
        characterFields = run {
            val snapshotByKey = session.input.characterSnapshot.associateBy { it.key.trim().lowercase() }
            prompt?.character.orEmpty().mapIndexed { index, text ->
                val key = characterKeys.getOrNull(index)?.trim().orEmpty()
                val matchedName = key.takeIf(String::isNotBlank)?.let { snapshotByKey[it.lowercase()]?.name }
                (matchedName?.takeIf(String::isNotBlank) ?: "#${index + 1}") to text
            }
        },
        recipeFingerprint = prompt?.fingerprint?.take(16).orEmpty(),
        notices = listOfNotNull(selected?.error?.takeIf(String::isNotBlank)?.let { IllustrationNotice(it) }),
        canReview = actionable && current && status == SessionShotStatus.REVIEW && selected?.id == activeVersionId && !promptDraft,
        generationAllowed = actionable && frozenCurrent && selected?.id == activeVersionId &&
            status in setOf(SessionShotStatus.APPROVED, SessionShotStatus.PAUSED),
        adoptionAllowed = actionable && current && frozenCurrent && selected != null &&
            selected.status in setOf(SessionShotStatus.CANDIDATE, SessionShotStatus.ADOPTED, SessionShotStatus.PAUSED) &&
            selectedAssetAvailable && !selectedCandidateAdopted,
        canAnalyze = actionable && (
            (current && status in setOf(SessionShotStatus.UNANALYZED, SessionShotStatus.REVIEW)) ||
            (!current && bodyMatches && prompt != null && status in setOf(
                SessionShotStatus.REVIEW,
                SessionShotStatus.APPROVED,
                SessionShotStatus.PAUSED,
                SessionShotStatus.FAILED
            ))
        ),
        canRedraw = actionable && current && status in setOf(SessionShotStatus.CANDIDATE, SessionShotStatus.ADOPTED, SessionShotStatus.FAILED),
        canEditPrompt = actionable && current && status == SessionShotStatus.REVIEW && selected?.id == activeVersionId,
        pendingAdoption = adoptionPendingVersionId != null,
        frozenParameters = prompt?.recipe?.let { recipe -> IllustrationFrozenParameters(
            recipe.size, recipe.seed, recipe.generation?.steps, recipe.generation?.sampler,
            recipe.generation?.scale, recipe.backend)
        },
        candidates = candidates,
        manualPromptEdited = selected?.manualPromptEdited == true,
        suggestedFraming = suggestedFraming,
        promptSources = prompt?.promptSources.orEmpty(),
        directorPresetName = prompt?.directorPresetName?.takeIf(String::isNotBlank)
            ?: prompt?.promptSources?.firstOrNull { it.kind == com.mozhi.reader.ai.illustrationv2.PromptSourceKind.DIRECTOR_PRESET }
                ?.label.orEmpty().substringAfter('：', "").substringBefore('·').trim(),
        loreHits = prompt?.loreHits.orEmpty(),
        promptDraft = promptDraft
    )
}
