package com.mozhi.reader.ai.illustrationv2

data class SessionValidity(val input: GenerationSessionInput, val anchorValid: Boolean)

fun interface SessionEnvironment {
    suspend fun current(session: GenerationSession): SessionValidity
}

interface SessionGateway {
    suspend fun analyze(input: GenerationSessionInput, shot: PlannedShot): FrozenPrompt
    suspend fun validateReview(input: GenerationSessionInput, prompt: FrozenPrompt)
    suspend fun generate(input: GenerationSessionInput, shot: PlannedShot, prompt: FrozenPrompt,
        beforeSend: suspend () -> Unit, onSending: suspend () -> Unit): SessionAsset
    suspend fun adopt(input: GenerationSessionInput, shot: PlannedShot, asset: SessionAsset, replaceAssetId: Long?): SessionAsset
    suspend fun assetExists(asset: SessionAsset): Boolean
    suspend fun confirmAdoption(input: GenerationSessionInput, shot: PlannedShot, asset: SessionAsset): Boolean

    /** Re-freezes a previously planned prompt with structured picture controls, without calling a model. */
    suspend fun applyControls(input: GenerationSessionInput, prompt: FrozenPrompt, controls: PromptControls): FrozenPrompt {
        val base = prompt.baseRecipe ?: prompt.recipe.copy(promptOverride = "", exactRequest = false,
            frozenCharacterPrompts = null, savedAudit = null)
        return freezePrompt(input, applyPromptControls(base, controls), sessionCapsFallback(), baseRecipe = base)
    }

    /** Splits selected passages into storyboard proposals. Default keeps one shot per passage. */
    suspend fun split(input: GenerationSessionInput, passages: List<SelectedPassage>): List<ProposedShot> =
        passages.map { ProposedShot(listOf(it.id), it.text.take(60)) }
}

@Suppress("FunctionName")
private fun sessionCapsFallback() = com.mozhi.reader.ai.media.ImageCapabilities(tags = true, perCharacterPrompt = true, seed = true)

enum class SessionAction { ANALYZE, REVIEW, APPROVE, GENERATE, ADOPT, REDRAW, RESUME, CONFIRM_UNKNOWN, RECONCILE_ADOPTION, RESELECT }

fun PlannedShot.actions(): Set<SessionAction> = if (adoptionPendingVersionId != null) {
    setOf(SessionAction.RECONCILE_ADOPTION)
} else when (status) {
    ShotStatus.UNANALYZED -> setOf(SessionAction.ANALYZE)
    ShotStatus.REVIEW -> setOf(SessionAction.REVIEW, SessionAction.APPROVE)
    ShotStatus.APPROVED -> setOf(SessionAction.GENERATE, SessionAction.REVIEW)
    ShotStatus.CANDIDATE -> setOf(SessionAction.ADOPT, SessionAction.REDRAW)
    ShotStatus.ADOPTED, ShotStatus.FAILED -> setOf(SessionAction.REDRAW)
    ShotStatus.PAUSED -> setOf(SessionAction.RESUME)
    ShotStatus.UNKNOWN -> setOf(SessionAction.CONFIRM_UNKNOWN)
    ShotStatus.ANCHOR_EXPIRED -> setOf(SessionAction.RESELECT)
    ShotStatus.QUEUED, ShotStatus.REQUESTING, ShotStatus.ADOPTING -> emptySet()
}

internal fun PlannedShot.activeVersion(): ShotVersion = versions.first { it.id == activeVersionId }

internal fun PlannedShot.replaceVersion(version: ShotVersion): PlannedShot = copy(
    status = if (activeVersionId == version.id) version.status else status,
    versions = versions.map { if (it.id == version.id) version else it }
)

/** Applies shot-level worldbook overrides on top of the book-wide rule snapshot. */
internal fun applyShotRuleOverride(snapshot: RuleSnapshot, override: ShotRuleOverride): RuleSnapshot {
    if (override.isEmpty) return snapshot
    val rules = snapshot.rules.map { rule ->
        val enabled = override.entryEnabled[rule.id] ?: rule.effectiveEnabled
        val bindings = override.variables[rule.id].orEmpty()
        var text = rule.text
        val remaining = rule.unresolvedVariables.filter { variable ->
            val value = bindings[variable]?.trim()
            if (value.isNullOrEmpty()) return@filter true
            text = text.replace("{{$variable}}", value)
            false
        }
        rule.copy(effectiveEnabled = enabled, text = text, unresolvedVariables = remaining)
    }
    val fingerprint = fingerprint(snapshot.fingerprint + sessionJson.encodeToString(override) + sessionJson.encodeToString(rules))
    return snapshot.copy(fingerprint = fingerprint, rules = rules)
}

/** Session input with this shot's rule overrides applied; fingerprint follows the effective rules. */
fun GenerationSessionInput.forShot(shot: PlannedShot): GenerationSessionInput {
    val effective = applyShotRuleOverride(ruleSnapshot, shot.ruleOverride)
    if (effective === ruleSnapshot) return this
    return copy(ruleSnapshot = effective)
}
