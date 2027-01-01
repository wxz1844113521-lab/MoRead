package com.mozhi.reader.ai.illustrationv2

import com.mozhi.reader.ai.client.AiClientException
import com.mozhi.reader.ai.client.isRetryableImageFailure
import com.mozhi.reader.ai.director.DirectorModelType
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.CancellationException

internal data class ShotFailureDisposition(
    val versionStatus: ShotStatus,
    val abortSession: Boolean,
    val sessionStatus: SessionStatus?
)

/**
 * Decides per-shot failure handling (E4-2):
 * explicit server rejections (HTTP 4xx/5xx, invalid key, rate limit, unsupported, content filter,
 * malformed/empty payload, Recaptcha) transition to [ShotStatus.FAILED] for direct retry;
 * only genuine transport interruptions, timeouts, or abrupt process aborts become [ShotStatus.UNKNOWN].
 */
internal fun shotFailureDisposition(
    error: Exception,
    persisted: ShotVersion,
    sending: Boolean,
    continueOnShotFailure: Boolean
): ShotFailureDisposition {
    val status = when {
        persisted.status == ShotStatus.CANDIDATE && persisted.candidateAssets().isNotEmpty() -> ShotStatus.CANDIDATE
        error is SessionInvalidException -> error.status
        error is SessionPausedException -> ShotStatus.PAUSED
        isExplicitServerRejection(error) -> ShotStatus.FAILED
        sending || persisted.status == ShotStatus.REQUESTING -> ShotStatus.UNKNOWN
        error is CancellationException -> ShotStatus.PAUSED
        else -> ShotStatus.FAILED
    }
    val abort = !continueOnShotFailure || error is SessionPausedException ||
        error is SessionInvalidException || error is CancellationException
    return ShotFailureDisposition(
        versionStatus = status,
        abortSession = abort,
        sessionStatus = when {
            !abort -> null
            error is SessionPausedException -> SessionStatus.PAUSED
            else -> SessionStatus.INTERRUPTED
        }
    )
}

internal fun isExplicitServerRejection(error: Throwable, depth: Int = 0): Boolean {
    if (depth >= 6) return false
    return when (error) {
        is AiClientException.Timeout,
        is AiClientException.Network,
        is AiClientException.Cancelled,
        is SocketTimeoutException,
        is TimeoutException,
        is IOException -> false
        is AiClientException.FallbackExhausted -> {
            val second = error.fallback
            isExplicitServerRejection(error.original, depth + 1) &&
                (second == null || isExplicitServerRejection(second, depth + 1))
        }
        is AiClientException.PromptPreparation -> isExplicitServerRejection(error.cause ?: return false, depth + 1)
        is AiClientException.Http,
        is AiClientException.InvalidKey,
        is AiClientException.RateLimited,
        is AiClientException.Unsupported,
        is AiClientException.ContentFiltered,
        is AiClientException.Malformed,
        is AiClientException.Empty -> true
        is IllegalArgumentException -> true
        else -> error.cause?.let { isExplicitServerRejection(it, depth + 1) } ?: false
    }
}

/**
 * Returns true when a single-shot image failure is worth 1 lightweight automatic retry
 * (transient HTTP 429/500/502/503, rate limit, or pre-request network blip).
 * Timeouts (request may already have been billed upstream) and deterministic rejections
 * (400/401/402/403, content filter, invalid key, Han rejection, unsupported, malformed,
 * cancellation) are never retried blindly.
 */
internal fun shouldRetryTransientShotError(error: Throwable, depth: Int = 0): Boolean {
    if (depth >= 6) return false
    return when (error) {
        is CancellationException,
        is SessionPausedException,
        is SessionInvalidException,
        is AiClientException.Cancelled,
        is AiClientException.InvalidKey,
        is AiClientException.ContentFiltered,
        is AiClientException.Unsupported,
        is AiClientException.Malformed,
        is AiClientException.Empty,
        is AiClientException.Timeout,
        is SocketTimeoutException,
        is TimeoutException,
        is IllegalArgumentException -> false
        is AiClientException.RateLimited -> true
        is AiClientException.Network -> error.cause?.let { !isTimeoutThrowable(it) } ?: true
        is IOException -> !isTimeoutThrowable(error)
        is AiClientException.Http -> error.code != 504 && isRetryableImageFailure(error.code, error.message)
        is AiClientException.PromptPreparation -> error.cause?.let { shouldRetryTransientShotError(it, depth + 1) } ?: false
        else -> error.cause?.let { shouldRetryTransientShotError(it, depth + 1) } ?: false
    }
}

private fun isTimeoutThrowable(error: Throwable): Boolean =
    generateSequence(error) { it.cause }.take(6).any {
        it is AiClientException.Timeout ||
            it is SocketTimeoutException ||
            it is TimeoutException ||
            it is kotlinx.coroutines.TimeoutCancellationException
    }

/** REVIEW shots whose frozen prompt still matches the current snapshot, split into approvable and draft shots. */
internal data class ReviewApprovalCandidates(
    val approvable: List<PlannedShot>,
    val drafts: List<PlannedShot>
)

/**
 * Selects batch-approval candidates: stale shots (fingerprint mismatch, pending adoption, missing
 * active version) are ignored, and over-budget draft prompts stay in REVIEW so the user can edit
 * and shorten them instead of blocking the whole chapter.
 */
internal fun GenerationSession.reviewApprovalCandidates(): ReviewApprovalCandidates {
    val matched = shots.filter { shot ->
        shot.status == ShotStatus.REVIEW && shot.adoptionPendingVersionId == null &&
            shot.versions.any { it.id == shot.activeVersionId }
    }.filter { shot ->
        val prompt = shot.activeVersion().frozenPrompt
        prompt.approvedInputFingerprint == sessionFingerprint(input) && prompt.bodyHash == input.bodyHash &&
            prompt.loreFingerprint == input.lore.fingerprint && prompt.configFingerprint == input.configFingerprint
    }
    val (drafts, approvable) = matched.partition { it.activeVersion().frozenPrompt.draft }
    return ReviewApprovalCandidates(approvable = approvable, drafts = drafts)
}

/** True when a later shot in [orderedShotIds] still needs an actual image request (not cached/complete). */
internal fun GenerationSession.hasPendingGenerationAfter(orderedShotIds: List<String>, currentIndex: Int): Boolean {
    if (currentIndex >= orderedShotIds.lastIndex) return false
    val laterIds = orderedShotIds.subList(currentIndex + 1, orderedShotIds.size).toSet()
    return shots.any { shot ->
        if (shot.id !in laterIds) return@any false
        val version = shot.versions.firstOrNull { it.id == shot.activeVersionId } ?: return@any false
        version.status !in TERMINAL_GENERATION_STATUSES &&
            version.candidateAssets().size < version.requestedCandidates.coerceAtLeast(1)
    }
}

private val TERMINAL_GENERATION_STATUSES = setOf(
    ShotStatus.CANDIDATE, ShotStatus.ADOPTED, ShotStatus.FAILED, ShotStatus.UNKNOWN
)

/** Hand-edited prompt fields after syntax-aware normalization. */
internal data class EditedPromptFields(
    val positive: String,
    val negative: String,
    val characters: List<String>,
    val promptSources: List<FrozenPromptSource>
)

/**
 * Normalizes manually edited prompt fields without corrupting syntax that is not comma-separated tags:
 * ST multi-image presets keep `1.3::…::` weights and natural-language presets keep sentences/punctuation.
 */
internal fun normalizeEditedPromptFields(
    input: GenerationSessionInput,
    current: FrozenPrompt,
    positive: String,
    negative: String,
    characters: List<String>
): EditedPromptFields {
    val hasWeightSyntax = { s: String -> "::" in s || '{' in s || '[' in s }
    val preserveSyntax = input.stDirector != null ||
        current.targetModelType == DirectorModelType.NATURAL_LANGUAGE ||
        hasWeightSyntax(positive) || hasWeightSyntax(negative) || characters.any(hasWeightSyntax)
    val clean: (String) -> String = if (preserveSyntax) ::normalizeEditedPlainText else ::normalizeEditedTags
    val cleanPositive = clean(positive)
    val cleanNegative = clean(negative)
    val cleanCharacters = characters.map(clean).filter(String::isNotBlank)
    return EditedPromptFields(
        positive = cleanPositive,
        negative = cleanNegative,
        characters = cleanCharacters,
        promptSources = editedPromptSources(cleanPositive, cleanNegative, cleanCharacters, preserveSyntax)
    )
}

/** Safe trim for ST weight syntax and natural-language prompts: never splits commas or rewrites sentences. */
internal fun normalizeEditedPlainText(text: String): String = text.trim()

private fun editedPromptSources(
    positive: String,
    negative: String,
    characters: List<String>,
    preserveSyntax: Boolean
): List<FrozenPromptSource> = buildList {
    addAll(userOverridePromptSources(positive, negative))
    characters.forEachIndexed { index, text ->
        val tags = if (preserveSyntax) listOf(text)
        else text.split(',', '\n').map(String::trim).filter(String::isNotBlank).distinct()
        if (tags.isNotEmpty()) add(FrozenPromptSource(
            id = "user:manual-character:$index",
            kind = PromptSourceKind.USER_OVERRIDE,
            label = "手动编辑角色槽位 ${index + 1}",
            field = PromptSourceField.CHARACTER,
            tags = tags
        ))
    }
}

/** Re-freezes identity fields after a manual edit, keeping recipe and frozen character slots identical. */
internal fun FrozenPrompt.withEditedFields(
    input: GenerationSessionInput,
    edited: EditedPromptFields
): FrozenPrompt {
    val keepNegatives = if (edited.characters.size == recipe.characterNegativePrompts.size) {
        recipe.characterNegativePrompts
    } else {
        emptyList()
    }
    val updatedRecipe = recipe.copy(
        promptOverride = edited.positive,
        style = recipe.style.copy(negative = edited.negative),
        frozenCharacterPrompts = edited.characters,
        characterNegativePrompts = keepNegatives,
        exactRequest = true,
        savedAudit = null
    )
    return copy(
        recipe = updatedRecipe,
        positive = edited.positive,
        negative = edited.negative,
        character = edited.characters,
        characterNegativePrompts = keepNegatives,
        fingerprint = fingerprint(sessionFingerprint(input) + updatedRecipe.encode()),
        approvedInputFingerprint = sessionFingerprint(input),
        promptSources = edited.promptSources,
        draft = false
    )
}

internal sealed interface ShotCandidateStep {
    data object Paused : ShotCandidateStep
    data object Ready : ShotCandidateStep
    data class Send(
        val input: GenerationSessionInput,
        val shot: PlannedShot,
        val version: ShotVersion,
        val requested: Int,
        val requestKey: String
    ) : ShotCandidateStep
}

internal data class AdoptClaim(
    val input: GenerationSessionInput,
    val shot: PlannedShot,
    val asset: SessionAsset,
    val index: Int,
    val replaceId: Long?,
    val alreadyAdopted: SessionAsset?
)

internal suspend fun recoverSessionShots(
    session: GenerationSession,
    validity: SessionValidity,
    assetExists: suspend (SessionAsset) -> Boolean
): List<PlannedShot> {
    val changed = sessionFingerprint(validity.input) != sessionFingerprint(session.input)
    return session.shots.map { shot ->
        val historicalAssetsLost = shot.versions.any { version ->
            version.candidateAssets().any { it.assetId != null && !assetExists(it) }
        }
        val version = shot.versions.firstOrNull { it.id == shot.activeVersionId } ?: return@map shot
        val status = when {
            shot.adoptionPendingVersionId != null -> ShotStatus.UNKNOWN
            historicalAssetsLost -> ShotStatus.UNKNOWN
            version.status in setOf(ShotStatus.REQUESTING, ShotStatus.ADOPTING) -> ShotStatus.UNKNOWN
            version.asset != null && !assetExists(version.asset) -> ShotStatus.UNKNOWN
            !validity.anchorValid -> ShotStatus.ANCHOR_EXPIRED
            changed && version.status !in setOf(ShotStatus.CANDIDATE, ShotStatus.ADOPTED, ShotStatus.UNKNOWN) -> ShotStatus.REVIEW
            version.status == ShotStatus.QUEUED -> ShotStatus.PAUSED
            else -> version.status
        }
        shot.replaceVersion(version.copy(status = status))
    }
}

internal fun applyApprovedGenerationStart(
    current: GenerationSession,
    shotIds: List<String>,
    candidatesPerShot: Int
): GenerationSession = current.copy(
    status = SessionStatus.RUNNING,
    shots = current.shots.map { shot ->
        if (shot.id !in shotIds) shot else {
            val active = shot.activeVersion()
            val existing = active.candidateAssets()
            val requested = if (shot.status == ShotStatus.APPROVED) candidatesPerShot
            else active.requestedCandidates.coerceIn(1, 4)
            shot.replaceVersion(
                active.copy(
                    status = ShotStatus.QUEUED,
                    requestedCandidates = requested,
                    candidates = existing,
                    selectedCandidateIndex = active.selectedCandidateIndex.coerceIn(0, maxOf(existing.lastIndex, 0))
                )
            )
        }
    }
)

internal fun applyCompletedGenerationSession(current: GenerationSession): GenerationSession =
    current.copy(
        currentShotId = null,
        status = if (current.status != SessionStatus.RUNNING) current.status
        else if (current.shots.all { it.status in setOf(ShotStatus.CANDIDATE, ShotStatus.ADOPTED) }) SessionStatus.COMPLETE
        else SessionStatus.READY
    )

internal fun applyInterruptedGenerationCleanup(current: GenerationSession): GenerationSession {
    val unfinished = current.shots.any { it.status == ShotStatus.QUEUED }
    return current.copy(
        currentShotId = null,
        status = if (current.status == SessionStatus.RUNNING) SessionStatus.INTERRUPTED else current.status,
        shots = if (!unfinished) current.shots else current.shots.map { shot ->
            if (shot.status == ShotStatus.QUEUED) shot.replaceVersion(shot.activeVersion().copy(status = ShotStatus.PAUSED))
            else shot
        }
    )
}

internal fun applyAdoptedShotVersion(
    current: GenerationSession,
    shotId: String,
    versionId: String,
    index: Int,
    adopted: SessionAsset
): GenerationSession = current.copy(
    shots = current.shots.map { item ->
        if (item.id != shotId) item else {
            val currentVersion = item.versions.first { it.id == versionId }
            val list = currentVersion.candidateAssets().mapIndexed { i, candidate ->
                if (i == index) adopted else candidate
            }
            item.replaceVersion(
                currentVersion.copy(
                    status = ShotStatus.ADOPTED,
                    asset = adopted,
                    candidates = list,
                    selectedCandidateIndex = index
                )
            ).copy(
                adoptedVersionId = versionId,
                adoptedCandidateIndex = index,
                adoptionPendingVersionId = null,
                adoptionPendingCandidateIndex = null
            )
        }
    }
)