package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.ai.client.ChatStreamSupport
import com.mozhi.reader.ai.client.IllustrationPromptClientResolver
import com.mozhi.reader.ai.client.PixivSearchPromptSupport
import com.mozhi.reader.ai.client.UncensoredModelUnavailableException
import com.mozhi.reader.ai.client.containsHan
import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.director.DirectorPromptBuilder
import com.mozhi.reader.ai.illustrationv2.DirectorPlan
import com.mozhi.reader.ai.illustrationv2.FrozenPrompt
import com.mozhi.reader.ai.illustrationv2.GenerationSessionInput
import com.mozhi.reader.ai.illustrationv2.IllustrationSessionService
import com.mozhi.reader.ai.illustrationv2.ProposedShot
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ai.illustrationv2.SessionAsset
import com.mozhi.reader.ai.illustrationv2.SessionEnvironment
import com.mozhi.reader.ai.illustrationv2.SessionValidity
import com.mozhi.reader.ai.illustrationv2.ShotStatus
import com.mozhi.reader.ai.illustrationv2.ShotVersion
import com.mozhi.reader.ai.illustrationv2.VisualDirectorPlanner
import com.mozhi.reader.ai.illustrationv2.buildDirectedRewriteRequest
import com.mozhi.reader.ai.illustrationv2.cleanDirectedRewrite
import com.mozhi.reader.ai.illustrationv2.fingerprint
import com.mozhi.reader.ai.illustrationv2.freezeDirectedPrompt
import com.mozhi.reader.ai.illustrationv2.sessionFingerprint
import com.mozhi.reader.ai.lorebook.LoreMatcher
import com.mozhi.reader.ai.media.ComicPanelMode
import com.mozhi.reader.ai.media.ComicPanelPromptSupport
import com.mozhi.reader.ai.media.NsfwPromptSanitizer
import com.mozhi.reader.core.database.entity.ModelRole
import com.mozhi.reader.core.illustration.vision.StylePresetStore
import com.mozhi.reader.core.media.ImageApiPreset
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.UncensoredPromptSettingsStore
import com.mozhi.reader.core.media.isSfwOnly
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** Per-invocation temporary overrides for the reader "Selection Direct" illustration flow. */
data class SelectionDirectOverrides(
    val isNsfw: Boolean = false,
    val useUncensoredModel: Boolean = isNsfw,
    val highFidelity: Boolean = false,
    val schemeId: String? = null,
    val stylePresetId: String? = null,
    val directorPresetId: String? = null,
    val selectedCharacterKeys: Set<String>? = null,
    val extraInstruction: String = "",
    val panelMode: ComicPanelMode = ComicPanelMode.SINGLE,
    val panelDrafts: List<String> = emptyList(),
    val preferChineseDraft: Boolean = false,
    val quickModifier: String = ""
)

data class SelectionDirectDraft(
    val sessionId: String,
    val shotId: String,
    val bookId: Long,
    val chapterIndex: Int,
    val passageIds: List<String>,
    val excerpt: String,
    val positive: String,
    val negative: String,
    val characterPrompts: List<String>,
    val matchedCharacterKeys: List<String>,
    val schemeId: String,
    val schemeName: String,
    val stylePresetId: String?,
    val stylePresetName: String?,
    val directorName: String,
    val promptModelLabel: String,
    val isNsfw: Boolean,
    val highFidelity: Boolean = false,
    val draftWarning: String? = null,
    val panelMode: ComicPanelMode = ComicPanelMode.SINGLE,
    val chineseDescription: String = "",
    val panelDescriptionsZh: List<String> = emptyList()
)

data class SelectionDirectResult(
    val sessionId: String,
    val shotId: String,
    val asset: SessionAsset,
    val draft: SelectionDirectDraft
)

/**
 * Unified "Selection Direct" engine built on top of [NovelAiIllustrationRuntime],
 * [IllustrationSessionService], [NovelAiSessionGateway] and [IllustrationPromptClientResolver].
 * Replaces the isolated legacy `ImageConsistencyRepository.plan()` path so style presets,
 * character English DNA, lorebook, director/ST presets, NSFW sanitization and version history
 * work identically across the whole app.
 */
@Singleton
class SelectionDirectIllustrationEngine @Inject constructor(
    private val runtime: NovelAiIllustrationRuntime,
    private val apiSettings: ImageApiSettingsStore,
    private val uncensoredSettings: UncensoredPromptSettingsStore,
    private val promptResolver: IllustrationPromptClientResolver
) {
    /**
     * Service using the shared session store & gateway, with a session validator that preserves
     * per-request temporary overrides (NSFW flag, temporary style/director, stripped cast) while
     * still enforcing chapter body hash, anchor integrity and image channel configuration hash.
     */
    private val directService by lazy {
        IllustrationSessionService(
            repository = runtime.sessions,
            gateway = runtime.gateway,
            environment = SessionEnvironment { session ->
                try {
                    val chapter = runtime.library.getChapter(session.input.bookId, session.input.chapterIndex)
                        ?: error("章节不存在。")
                    val body = runtime.library.readChapterTextStrict(session.input.bookId, chapter)
                    val liveHash = hostHash(body)
                    val liveConfigHash = runtime.gateway.configurationFingerprint(session.input.schemeId)
                    val updatedInput = session.input.copy(
                        bodyHash = liveHash,
                        configFingerprint = liveConfigHash
                    )
                    val anchorValid = liveHash == session.input.bodyHash &&
                        session.input.passages.all { p ->
                            p.startOffset >= 0 && p.endOffset <= body.length &&
                                body.substring(p.startOffset, p.endOffset) == p.text
                        }
                    SessionValidity(updatedInput, anchorValid)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    SessionValidity(session.input.copy(configFingerprint = "invalid-direct-source"), false)
                }
            }
        )
    }

    /**
     * Phase 1 ("先写词再画"): resolves the effective recipe & prompt model (routing NSFW to the
     * uncensored model and stripping everyday outfits), generates editable positive/negative/character
     * prompt drafts without sending any image generation request.
     */
    suspend fun draftPrompt(
        bookId: Long,
        chapterIndex: Int,
        passages: List<SelectedPassage>,
        overrides: SelectionDirectOverrides = SelectionDirectOverrides()
    ): SelectionDirectDraft = withContext(Dispatchers.IO) {
        require(passages.isNotEmpty()) { "请先选择正文选段。" }
        val enforceUncensored = ChapterNsfwRoutingSupport.enforceUncensoredModel(overrides.isNsfw, overrides.useUncensoredModel)
        if (enforceUncensored && overrides.isNsfw) {
            promptResolver.resolveUncensoredClientOrNull()
                ?: throw UncensoredModelUnavailableException()
        }
        val presets = apiSettings.presets.first()
        val effectiveSchemeId = resolveSchemeId(overrides, presets)
        val schemeName = presets.firstOrNull { it.id == effectiveSchemeId }?.name ?: effectiveSchemeId
        val chapterContext = runtime.context(
            bookId = bookId,
            chapterIndex = chapterIndex,
            fullChapterAuthorized = false,
            includeSoftCharacters = true,
            isNsfw = overrides.isNsfw
        )
        val selectionText = passages.joinToString("\n\n") { it.text.trim() }
        val selections = resolveCharacterSelections(chapterContext, selectionText, overrides.selectedCharacterKeys)
        val resolvedImage = runtime.clients.imageGeneration(effectiveSchemeId)
        val baseInput = runtime.snapshot(
            bookId = bookId,
            chapterIndex = chapterIndex,
            passages = passages,
            selections = selections,
            schemeId = effectiveSchemeId,
            instruction = "",
            fullChapterAuthorized = false
        )
        val settingsApi = resolvedImage.settings
        val isPixiv = PixivSearchPromptSupport.isPixivProvider(settingsApi?.provider) || resolvedImage.client.capabilities.pixivTagSearch
        val effectiveCaps = PixivSearchPromptSupport.effectiveCapabilities(settingsApi?.provider, resolvedImage.client.capabilities)
        val preservePermanentOnly = overrides.isNsfw || baseInput.characterSnapshot.any { it.outfitSplitActive && it.wardrobe.isBlank() }
        val effectiveInstruction = if (isPixiv) PixivSearchPromptSupport.buildSelectionInstruction(overrides.isNsfw, overrides.quickModifier, overrides.extraInstruction)
        else SelectionDirectComicSupport.buildEffectiveInstruction(overrides, effectiveCaps.tags, preservePermanentOnly)
        val stylePreset = if (isPixiv) null else overrides.stylePresetId?.let { id -> runtime.stylePresets.load().presets.firstOrNull { it.id == id } } ?: runtime.stylePresets.activeStyleForBook(bookId)
        val uncensoredConfig = uncensoredSettings.current()
        val allDirectors = runtime.directorPresets.load().presets
        val directorPreset = overrides.directorPresetId?.takeIf(String::isNotBlank)?.let { id -> allDirectors.firstOrNull { it.id == id } }
            ?: if (overrides.isNsfw && !uncensoredConfig.nsfwDirectorPresetId.isNullOrBlank()) {
                allDirectors.firstOrNull { it.id == uncensoredConfig.nsfwDirectorPresetId } ?: runtime.directorPresets.resolveCurrent(effectiveCaps.tags)
            } else runtime.directorPresets.resolveCurrent(effectiveCaps.tags)
        val directorSnapshot = if (isPixiv) PixivSearchPromptSupport.pixivDirectorSnapshot(DirectorPresetSnapshot.from(directorPreset), overrides.isNsfw)
        else buildDirectorSnapshot(directorPreset, stylePreset, overrides.isNsfw)
        val styleSize = SelectionDirectComicSupport.resolveSizeForPanelMode(
            overrides.panelMode,
            settingsApi?.let { stylePresetTargetSize(stylePreset, it) } ?: baseInput.recipe.size
        )
        val baseStyleGen = settingsApi?.let { stylePresetGenerationParameters(stylePreset, it) } ?: baseInput.recipe.generation
        val styleGen = if (overrides.highFidelity && settingsApi != null) {
            HighFidelityPromptSupport.enhanceGenerationParameters(baseStyleGen, settingsApi)
        } else baseStyleGen
        val overriddenInput = ChapterNsfwRoutingSupport.applyNsfwSnapshot(
            baseInput.copy(
                recipe = baseInput.recipe.copy(
                    nsfw = overrides.isNsfw,
                    size = styleSize,
                    generation = styleGen,
                    taskInstruction = effectiveInstruction,
                    comicPanelCount = overrides.panelMode.panelCount
                ),
                director = directorSnapshot
            ),
            overrides.isNsfw
        )
        val survivingCharacterKeys = overriddenInput.characterSnapshot.map { it.key }
        val summary = passages.joinToString(" … ") { it.text.trim() }.take(160)
        val window = if (overrides.highFidelity) {
            LoreMatcher.windowBefore(
                chapterContext.body,
                passages.minOf { it.startOffset },
                chapterContext.readableEnd,
                windowChars = HighFidelityPromptSupport.CONTEXT_WINDOW_CHARS,
                maxParagraphs = HighFidelityPromptSupport.CONTEXT_MAX_PARAGRAPHS
            )
        } else {
            LoreMatcher.windowBefore(chapterContext.body, passages.minOf { it.startOffset }, chapterContext.readableEnd)
        }
        val session = directService.repository.create(
            input = overriddenInput,
            groups = listOf(passages.map { it.id }),
            proposals = listOf(ProposedShot(passageIds = passages.map { it.id }, summary = summary, characterKeys = survivingCharacterKeys)),
            windows = listOf(window)
        )
        val shot = session.shots.first()
        var promptModelLabel = ""
        val visibleLore = overriddenInput.lore.entries.filterNot { StylePresetStore.isStyleLoreEntry(it.id) }
        val hits = LoreMatcher.match(visibleLore, selectionText, window)
        val characterNotes = overriddenInput.characterSnapshot.map { ch ->
            val desc = when {
                overrides.isNsfw && ch.outfitSplitActive -> ch.permanentAppearance.ifBlank { ch.appearance }
                overrides.isNsfw -> ch.appearance
                else -> listOf(ch.appearance, ch.wardrobe).filter(String::isNotBlank).joinToString(", ")
            }
            ch.name.ifBlank { ch.key } to desc
        }
        val messages = DirectorPromptBuilder.build(
            overriddenInput.director, hits.constant, hits.triggered,
            characterNotes, window, selectionText, overriddenInput.recipe.taskInstruction
        )
        val scene = promptResolver.runWithContentFilterFallback(
            isNsfw = overrides.isNsfw, role = ModelRole.IMAGE_PROMPT, preferUncensored = enforceUncensored
        ) { chat ->
            promptModelLabel = "${chat.provider.name} · ${chat.modelName}"
            val opts = chat.options.copy(
                temperature = overriddenInput.director.temperature ?: chat.options.temperature,
                topP = overriddenInput.director.topP ?: chat.options.topP,
                maxTokens = overriddenInput.director.maxTokens ?: chat.options.maxTokens,
                reasoning = null
            )
            val rawReply = ChatStreamSupport.chatStreamingWithRetry(chat.client, messages, opts)
            if (isPixiv) PixivSearchPromptSupport.cleanDirectorOutput(rawReply)
            else DirectorPromptBuilder.cleanOutput(overriddenInput.director, rawReply)
        }
        val basePlan = DirectorPlan(
            recipe = overriddenInput.recipe.copy(
                style = overriddenInput.recipe.style.copy(tags = "", natural = "", fixedPositive = "", negative = ""),
                cast = emptyList(), frozenCharacterPrompts = null, characterCenters = emptyList(),
                promptOverride = "", exactRequest = false, savedAudit = null,
                automaticRouting = false, useAdvancedRules = false
            ),
            scene = scene, hits = hits
        )
        val frozen = freezeDirectedPrompt(
            input = overriddenInput,
            plan = basePlan,
            capabilities = effectiveCaps,
            novelAiProtocol = resolvedImage.settings?.provider == ImageApiProvider.NOVELAI
        ) { rewriteMessages ->
            promptResolver.runWithContentFilterFallback(
                isNsfw = overrides.isNsfw,
                role = ModelRole.IMAGE_PROMPT,
                preferUncensored = enforceUncensored
            ) { chat ->
                ChatStreamSupport.chatStreamingWithRetry(chat.client, rewriteMessages, chat.options.copy(reasoning = null))
            }
        }
        val sanitizedNegative = if (isPixiv) "" else if (overrides.isNsfw) NsfwPromptSanitizer.sanitizeNegativePrompt(frozen.negative) else frozen.negative
        val panelPositive = if (isPixiv) frozen.positive else SelectionDirectComicSupport.injectPanelStructure(
            positive = frozen.positive,
            mode = overrides.panelMode,
            panelDescriptions = overrides.panelDrafts,
            useTags = effectiveCaps.tags,
            novelAiV5 = ComicPanelPromptSupport.isNovelAiV5(settingsApi)
        )
        val multiChar = if (isPixiv) SplitMultiCharResult(emptyList(), emptyList(), emptyList())
        else SelectionDirectMultiCharSupport.split(scene, overriddenInput.characterSnapshot, effectiveCaps, overrides.isNsfw, effectiveCaps.tags)
        val boundRecipe = with(runtime.gateway) {
            frozen.recipe.copy(
                nsfw = overrides.isNsfw, comicPanelCount = overrides.panelMode.panelCount, promptOverride = panelPositive,
                frozenCharacterPrompts = multiChar.characterPrompts, characterCenters = multiChar.characterCenters,
                characterNegativePrompts = multiChar.characterNegativePrompts, style = frozen.recipe.style.copy(negative = sanitizedNegative)
            ).bindGenerationParameters(overriddenInput, resolvedImage)
        }
        val (zhOverview, zhPanels) = if (overrides.preferChineseDraft) generateChineseDraft(selectionText, overrides, characterNotes) else "" to emptyList()
        val finalFrozen = frozen.copy(
            positive = panelPositive, negative = sanitizedNegative,
            character = multiChar.characterPrompts, characterNegativePrompts = multiChar.characterNegativePrompts,
            recipe = boundRecipe, baseRecipe = boundRecipe, approvedInputFingerprint = sessionFingerprint(overriddenInput),
            fingerprint = fingerprint(sessionFingerprint(overriddenInput) + boundRecipe.encode())
        )
        val version = ShotVersion(
            id = UUID.randomUUID().toString(),
            frozenPrompt = finalFrozen,
            status = ShotStatus.REVIEW,
            createdAt = System.currentTimeMillis()
        )
        directService.repository.update(session.id) { current ->
            current.copy(
                shots = current.shots.map {
                    if (it.id == shot.id) it.copy(status = ShotStatus.REVIEW, versions = it.versions + version, activeVersionId = version.id) else it
                }
            )
        }
        SelectionDirectDraft(
            sessionId = session.id,
            shotId = shot.id,
            bookId = bookId,
            chapterIndex = chapterIndex,
            passageIds = passages.map { it.id },
            excerpt = selectionText,
            positive = finalFrozen.positive,
            negative = finalFrozen.negative,
            characterPrompts = finalFrozen.character,
            matchedCharacterKeys = survivingCharacterKeys,
            schemeId = effectiveSchemeId,
            schemeName = schemeName,
            stylePresetId = stylePreset?.id,
            stylePresetName = stylePreset?.name,
            directorName = directorPreset.name,
            promptModelLabel = promptModelLabel,
            isNsfw = overrides.isNsfw,
            highFidelity = overrides.highFidelity,
            draftWarning = if (finalFrozen.draft) "提示词需编辑修正为有效英文后方可出图" else null,
            panelMode = overrides.panelMode,
            chineseDescription = zhOverview,
            panelDescriptionsZh = zhPanels
        )
    }

    /**
     * Phase 2 ("直接出图" / "确认草稿出图"): freezes any user edits, generates via [NovelAiSessionGateway],
     * and embeds the resulting illustration in-place into the reader + version history.
     */
    suspend fun generateAndEmbed(
        draft: SelectionDirectDraft,
        editedPositive: String = draft.positive,
        editedNegative: String = draft.negative,
        editedCharacterPrompts: List<String> = draft.characterPrompts
    ): SelectionDirectResult = withContext(Dispatchers.IO) {
        val edited = editedPositive.trim() != draft.positive.trim() ||
            editedNegative.trim() != draft.negative.trim() ||
            editedCharacterPrompts != draft.characterPrompts
        if (edited) {
            directService.editPrompt(
                sessionId = draft.sessionId,
                shotId = draft.shotId,
                positive = editedPositive,
                negative = editedNegative,
                characters = editedCharacterPrompts
            )
        }
        val reviewedShot = directService.repository.get(draft.sessionId).shots.first { it.id == draft.shotId }
        val activeVersion = reviewedShot.versions.first { it.id == reviewedShot.activeVersionId }
        directService.approve(draft.sessionId, draft.shotId, activeVersion.frozenPrompt.fingerprint)
        directService.generateApproved(draft.sessionId, listOf(draft.shotId), candidatesPerShot = 1)
        val generatedShot = directService.repository.get(draft.sessionId).shots.first { it.id == draft.shotId }
        val candidateVersion = generatedShot.versions.first { it.id == generatedShot.activeVersionId }
        if (candidateVersion.status !in setOf(ShotStatus.CANDIDATE, ShotStatus.ADOPTED, ShotStatus.PAUSED) &&
            candidateVersion.error.isNotBlank()
        ) {
            throw IllegalStateException(candidateVersion.error)
        }
        val asset = directService.adopt(draft.sessionId, draft.shotId, candidateVersion.id, 0)
        SelectionDirectResult(
            sessionId = draft.sessionId,
            shotId = draft.shotId,
            asset = asset,
            draft = draft.copy(
                positive = candidateVersion.frozenPrompt.positive,
                negative = candidateVersion.frozenPrompt.negative,
                characterPrompts = candidateVersion.frozenPrompt.character
            )
        )
    }

    /** Convenience one-shot entry ("直接出图"): plans prompt and immediately generates & embeds. */
    suspend fun generateDirect(
        bookId: Long,
        chapterIndex: Int,
        passages: List<SelectedPassage>,
        overrides: SelectionDirectOverrides = SelectionDirectOverrides()
    ): SelectionDirectResult {
        val draft = draftPrompt(bookId, chapterIndex, passages, overrides)
        return generateAndEmbed(draft)
    }

    internal suspend fun resolveSchemeId(overrides: SelectionDirectOverrides, presets: List<ImageApiPreset>): String {
        val current = apiSettings.current()
        val sfwOnlyIds = runCatching {
            apiSettings.generationDispatchSettings.first().routing.sfwOnlyPresetIds
        }.getOrDefault(emptySet())
        val requestedId = overrides.schemeId ?: current.activePresetId
        val requestedPreset = requestedId?.let { id -> presets.firstOrNull { it.id == id } }
        if (!overrides.isNsfw) {
            return requestedId?.takeIf { requestedPreset != null }
                ?: presets.firstOrNull()?.id
                ?: throw NoActiveImageSchemeException("请先在设置中保存一个生图方案。")
        }
        fun allowsNsfw(preset: ImageApiPreset) = !preset.profile.isSfwOnly && preset.id !in sfwOnlyIds
        if (requestedPreset != null && allowsNsfw(requestedPreset)) {
            return requestedPreset.id
        }
        val nsfwCapable = presets.firstOrNull {
            allowsNsfw(it) && it.provider == ImageApiProvider.NOVELAI
        } ?: presets.firstOrNull(::allowsNsfw)
        return nsfwCapable?.id
            ?: throw IllegalStateException("当前生图方案仅限全年龄（sfwOnly），请新增或切换非全年龄方案（如 NovelAI）。")
    }

    private fun resolveCharacterSelections(
        context: HostChapterContext,
        selectionText: String,
        explicitKeys: Set<String>?
    ): List<HostCharacterSelection> {
        val matched = if (explicitKeys != null) {
            context.characters.filter { it.key in explicitKeys }
        } else {
            context.characters.filter { ch ->
                (listOf(ch.name, ch.key) + ch.aliases).map(String::trim).filter(String::isNotEmpty)
                    .any { token -> selectionText.contains(token, ignoreCase = true) }
            }
        }
        return matched.mapNotNull { ch -> ch.appearances.firstOrNull()?.let { HostCharacterSelection(ch.key, it.id) } }
    }

    private fun buildDirectorSnapshot(
        director: com.mozhi.reader.ai.director.DirectorPreset,
        style: com.mozhi.reader.core.illustration.vision.StylePreset?,
        isNsfw: Boolean
    ): DirectorPresetSnapshot = runtime.styleAwareDirectorSnapshot(director, style).let { base ->
        if (!isNsfw) base else base.copy(negativePrompt = NsfwPromptSanitizer.sanitizeNegativePrompt(base.negativePrompt))
    }

    private suspend fun generateChineseDraft(
        excerpt: String,
        overrides: SelectionDirectOverrides,
        characterNotes: List<Pair<String, String>>
    ): Pair<String, List<String>> = runCatching {
        val messages = SelectionDirectComicSupport.buildChineseDraftMessages(
            excerpt, overrides.panelMode, characterNotes, overrides.extraInstruction, overrides.isNsfw, overrides.quickModifier
        )
        val raw = promptResolver.runWithContentFilterFallback(
            isNsfw = overrides.isNsfw,
            role = ModelRole.IMAGE_PROMPT,
            preferUncensored = ChapterNsfwRoutingSupport.enforceUncensoredModel(overrides.isNsfw, overrides.useUncensoredModel)
        ) { chat -> ChatStreamSupport.chatStreamingWithRetry(chat.client, messages, chat.options.copy(reasoning = null)) }
        SelectionDirectComicSupport.parseChineseDraftReply(raw, overrides.panelMode)
    }.getOrElse { cancelled ->
        if (cancelled is CancellationException) throw cancelled
        SelectionDirectComicSupport.fallbackChineseDraft(excerpt, overrides.panelMode)
    }

    /** Syncs edited Chinese draft into final English/V5 prompt before generation. */
    suspend fun compileChineseDraftPrompt(
        draft: SelectionDirectDraft,
        editedChineseOverview: String,
        editedPanels: List<String>,
        panelMode: ComicPanelMode
    ): String = withContext(Dispatchers.IO) {
        SelectionDirectComicSupport.compileChineseDraftPrompt(
            runtime, promptResolver, draft, editedChineseOverview, editedPanels, panelMode
        )
    }
}
