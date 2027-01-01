package com.mozhi.reader.feature.reader

import android.content.Context
import androidx.lifecycle.ViewModel
import com.mozhi.reader.R
import com.mozhi.reader.ai.client.containsHan
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.ai.media.ComicPanelMode
import com.mozhi.reader.ai.media.ComicPanelPromptSupport
import com.mozhi.reader.ai.media.ImagePromptComposer
import com.mozhi.reader.ai.media.ImagePromptQuality
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.ImageRecipeCodec
import com.mozhi.reader.ai.media.NsfwPromptSanitizer
import com.mozhi.reader.ai.media.ReaderInlineArtPrompts
import com.mozhi.reader.ai.media.WardrobeInlineArtBridge
import com.mozhi.reader.ai.novel.CharacterWardrobeItem
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.di.ApplicationScope
import com.mozhi.reader.core.i18n.UiText
import com.mozhi.reader.core.illustration.vision.InlineArtTweakKind
import com.mozhi.reader.core.illustration.vision.StylePreset
import com.mozhi.reader.core.illustration.vision.StylePresetStore
import com.mozhi.reader.core.illustration.vision.composeStyleNegative
import com.mozhi.reader.core.illustration.vision.composeStylePrompt
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.usesNovelAiDialect
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class BlankInlinePromptException : IllegalArgumentException()

/**
 * 正文插图「原地微操」协调器：重画 / 改提示词 / AI 一句话改都在后台完成并原地替换正文引用，
 * 旧图经 [IllustrationRepository.keepStudioCandidate] 自动保留在历史版本中可切回。
 */
@Singleton
class ReaderInlineArtController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val media: AiMediaGenerationService,
    private val illustrations: IllustrationRepository,
    private val settingsStore: ImageApiSettingsStore,
    private val promptComposer: ImagePromptComposer,
    @ApplicationScope private val scope: CoroutineScope
) {
    private val _inPlaceRedrawingIds = MutableStateFlow<Set<Long>>(emptySet())
    val inPlaceRedrawingIds: StateFlow<Set<Long>> = _inPlaceRedrawingIds.asStateFlow()

    private val _inPlaceCompletedTick = MutableStateFlow(0L)
    val inPlaceCompletedTick: StateFlow<Long> = _inPlaceCompletedTick.asStateFlow()

    private val _messages = MutableSharedFlow<UiText>(extraBufferCapacity = 8)
    val messages: SharedFlow<UiText> = _messages.asSharedFlow()

    private val jobs = ConcurrentHashMap<Long, Job>()
    private val zhDraftCache = ConcurrentHashMap<String, String>()

    /** Returns usable persisted Chinese summary, or translates style-stripped English prompt via uncensored-first model. */
    suspend fun loadOrTranslateChineseDescription(art: IllustrationEntity): String {
        val raw = art.prompt.trim()
        val persisted = ImageRecipeCodec.decode(art.recipeJson)?.chinesePromptSummary?.trim().orEmpty()
        if (persisted.isNotEmpty() && !ReaderInlineArtPrompts.isChineseSummaryTooShort(persisted, raw)) return persisted
        if (raw.isEmpty()) return persisted
        if (raw.containsHan()) return raw
        val key = ReaderInlineArtPrompts.chineseDraftCacheKey(art)
        zhDraftCache[key]?.takeUnless { ReaderInlineArtPrompts.isChineseSummaryTooShort(it, raw) }?.let { return it }
        val displaySource = ReaderInlineArtPrompts.stripLockedStylePrefixForDisplay(raw, art, activeBookStylePreset(art.bookId))
        val translated = runCatching { promptComposer.translateToChinese(displaySource, preferUncensored = true) }
            .getOrNull()?.trim().orEmpty()
        if (translated.isNotEmpty()) {
            zhDraftCache[key] = translated
            return translated
        }
        return persisted.ifEmpty { raw }
    }

    /** Cancels all active in-place redraw jobs and immediately clears the redrawing status state. */
    fun cancelAll(): Int {
        val cancelledJobs = synchronized(jobs) {
            val snapshot = jobs.values.toList()
            jobs.clear()
            snapshot
        }
        cancelledJobs.forEach { it.cancel() }
        _inPlaceRedrawingIds.value = emptySet()
        return cancelledJobs.size
    }

    /** Cancels a single active in-place redraw job by illustration ID. */
    fun cancel(artId: Long): Boolean {
        val removed = synchronized(jobs) { jobs.remove(artId) }
        removed?.cancel()
        _inPlaceRedrawingIds.update { it - artId }
        return removed != null
    }

    /** Submits edited Chinese text: unchanged skips LLM; edited applies delta sync against original English. */
    fun editChineseInPlace(
        bookId: Long, art: IllustrationEntity, chineseDescription: String, editedNegative: String,
        panelMode: ComicPanelMode = ComicPanelMode.SINGLE, initialChineseDescription: String = ""
    ) = launchInPlace(art) {
        performChineseEdit(bookId, art, initialChineseDescription, chineseDescription, editedNegative, panelMode)
    }

    internal suspend fun performChineseEdit(
        bookId: Long, art: IllustrationEntity, initialChinese: String, editedChinese: String,
        editedNegative: String, panelMode: ComicPanelMode = ComicPanelMode.SINGLE
    ) {
        val clean = editedChinese.trim()
        val baseline = initialChinese.trim()
        if (clean.isEmpty()) throw BlankInlinePromptException()
        zhDraftCache[ReaderInlineArtPrompts.chineseDraftCacheKey(art)] = clean
        val preserveStyle = !ReaderInlineArtPrompts.isStyleChangeInstruction(clean)
        val settings = settingsStore.current()
        val basePrompt = art.prompt.trim()
        if (baseline.isNotEmpty() && clean == baseline && basePrompt.isNotBlank()) {
            val neg = normalizePrompt(editedNegative, settings, negative = true)
            generateAndReplace(bookId, art, basePrompt, neg.takeIf(String::isNotBlank), panelMode, preserveStyle, chineseSummary = clean)
            return
        }
        if (baseline.isNotEmpty() && clean != baseline && basePrompt.isNotBlank() && !basePrompt.containsHan()) {
            val panelAdvice = panelAdviceFor(panelMode, settings)
            val deltaAdvice = ReaderInlineArtPrompts.buildChineseDeltaSyncAdvice(baseline, clean) + panelAdvice
            val synced = ReaderInlineArtPrompts.stripFullWidthNotes(
                promptComposer.revise(basePrompt, deltaAdvice, planSettings = settings, preferUncensored = true)
            )
            if (synced.isBlank()) throw BlankInlinePromptException()
            val neg = normalizePrompt(editedNegative, settings, negative = true)
            generateAndReplace(bookId, art, synced, neg.takeIf(String::isNotBlank), panelMode, preserveStyle, chineseSummary = clean)
            return
        }
        performPromptEdit(bookId, art, clean, editedNegative, panelMode, preserveStyleAndRefs = preserveStyle, chineseSummary = clean)
    }

    fun redrawInPlace(bookId: Long, art: IllustrationEntity) = launchInPlace(art) {
        performRedraw(bookId, art)
    }

    fun editPromptInPlace(
        bookId: Long,
        art: IllustrationEntity,
        editedPositive: String,
        editedNegative: String,
        panelMode: ComicPanelMode = ComicPanelMode.SINGLE
    ) = launchInPlace(art) {
        performPromptEdit(bookId, art, editedPositive, editedNegative, panelMode)
    }

    fun aiTweakInPlace(
        bookId: Long,
        art: IllustrationEntity,
        userInstruction: String,
        panelMode: ComicPanelMode = ComicPanelMode.SINGLE
    ) = launchInPlace(art) {
        performAiTweak(bookId, art, userInstruction, panelMode)
    }

    /** Swaps an illustration's outfit to a chosen wardrobe item while strictly locking style and face refs. */
    fun swapWardrobeOutfitInPlace(
        bookId: Long,
        art: IllustrationEntity,
        item: CharacterWardrobeItem,
        panelMode: ComicPanelMode = ComicPanelMode.SINGLE
    ) = launchInPlace(art) {
        performWardrobeSwap(bookId, art, item, panelMode)
    }

    /** Switches book style preset via [onSwitchPreset] and immediately redraws [art] in that style. */
    fun swapStylePresetInPlace(
        bookId: Long,
        art: IllustrationEntity,
        preset: StylePreset,
        panelMode: ComicPanelMode = ComicPanelMode.SINGLE,
        onSwitchPreset: (() -> Unit)? = null
    ) = launchInPlace(art) {
        performStylePresetSwap(bookId, art, preset, panelMode, onSwitchPreset)
    }

    /** Applies a quick composition or expression tweak while strictly locking style and all refs. */
    fun tweakCompositionOrExpressionInPlace(
        bookId: Long,
        art: IllustrationEntity,
        kind: InlineArtTweakKind,
        label: String,
        instruction: String,
        panelMode: ComicPanelMode = ComicPanelMode.SINGLE
    ) = launchInPlace(art) {
        performLockedPartialTweak(bookId, art, kind, label, instruction, panelMode)
    }

    private fun launchInPlace(art: IllustrationEntity, block: suspend () -> Unit) {
        val id = art.id
        synchronized(jobs) {
            if (jobs.containsKey(id)) {
                _messages.tryEmit(UiText.of(R.string.reader_art_inline_busy))
                return
            }
            jobs[id] = scope.launch {
                val currentJob = coroutineContext[Job]
                _inPlaceRedrawingIds.update { it + id }
                try {
                    block()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: BlankInlinePromptException) {
                    _messages.tryEmit(UiText.of(R.string.reader_art_inline_blank_prompt))
                } catch (error: Exception) {
                    val detail = error.message?.trim()?.take(120).orEmpty()
                    _messages.tryEmit(
                        if (detail.isNotEmpty()) UiText.of(R.string.reader_art_inline_failed_detail, detail)
                        else UiText.of(R.string.reader_art_inline_failed)
                    )
                } finally {
                    synchronized(jobs) {
                        if (jobs[id] === currentJob) {
                            jobs.remove(id)
                            _inPlaceRedrawingIds.update { it - id }
                        }
                    }
                }
            }
        }
    }

    /** 直接基于原图提示词与配方在当前激活方案下重画 1 张，成功后原地替换。 */
    internal suspend fun performRedraw(bookId: Long, art: IllustrationEntity) {
        val settings = settingsStore.current()
        val positive = normalizePrompt(art.prompt, settings, negative = false)
        if (positive.isBlank()) throw BlankInlinePromptException()
        val savedNegative = ImageRecipeCodec.decode(art.recipeJson)?.style?.negative.orEmpty()
        val negative = normalizePrompt(savedNegative, settings, negative = true)
        generateAndReplace(bookId, art, positive, negative.takeIf(String::isNotBlank))
    }

    /** 「自己改」：剥离全角括号备注；非 V5 且含中文时先经 IMAGE_PROMPT 翻译为英文标签再出图，默认硬锁原画风。 */
    internal suspend fun performPromptEdit(
        bookId: Long, art: IllustrationEntity, editedPositive: String, editedNegative: String,
        panelMode: ComicPanelMode = ComicPanelMode.SINGLE, preserveStyleAndRefs: Boolean = true,
        chineseSummary: String? = null
    ) {
        val settings = settingsStore.current()
        val positive = normalizePrompt(editedPositive, settings, negative = false)
        if (positive.isBlank()) throw BlankInlinePromptException()
        val negative = normalizePrompt(editedNegative, settings, negative = true)
        generateAndReplace(bookId, art, positive, negative.takeIf(String::isNotBlank), panelMode, preserveStyleAndRefs, chineseSummary = chineseSummary)
    }

    /** 「AI 一句话改」：基于原提示词 + 用户指令（空指令附原文）改写提示词后直接后台出图。 */
    internal suspend fun performAiTweak(
        bookId: Long, art: IllustrationEntity, userInstruction: String, panelMode: ComicPanelMode = ComicPanelMode.SINGLE
    ) {
        val settings = settingsStore.current()
        val rewritten = revisePromptForTweak(art, userInstruction, panelMode, settings)
        val preserveStyle = !ReaderInlineArtPrompts.isStyleChangeInstruction(userInstruction)
        val negative = resolveNegativePrompt(art, extraNegative = "", promptForNsfw = rewritten, settings = settings)
        generateAndReplace(bookId, art, rewritten, negative, panelMode, preserveStyle)
    }

    /** One-tap wardrobe outfit swap: ALWAYS locks original style preset, refs, and bound channel. */
    internal suspend fun performWardrobeSwap(
        bookId: Long, art: IllustrationEntity, item: CharacterWardrobeItem, panelMode: ComicPanelMode = ComicPanelMode.SINGLE
    ) {
        val settings = settingsStore.current()
        val rewritten = revisePromptForTweak(art, WardrobeInlineArtBridge.buildWardrobeSwapInstruction(item), panelMode, settings)
        val savedNegative = ImageRecipeCodec.decode(art.recipeJson)?.style?.negative.orEmpty()
        val normalizedNegative = normalizePrompt(savedNegative, settings, negative = true)
        generateAndReplace(bookId, art, rewritten, normalizedNegative.takeIf(String::isNotBlank), panelMode, true, wardrobeLockedSwap = true)
    }

    /** Switches the book preset via [onSwitchPreset], rewrites prompt for [preset], and redraws in place. */
    internal suspend fun performStylePresetSwap(
        bookId: Long,
        art: IllustrationEntity,
        preset: StylePreset,
        panelMode: ComicPanelMode = ComicPanelMode.SINGLE,
        onSwitchPreset: (() -> Unit)? = null
    ) {
        onSwitchPreset?.invoke()
        val settings = settingsStore.current()
        val swapInstruction = ReaderInlineArtPrompts.buildStylePresetSwapInstruction(preset)
        val rewritten = revisePromptForTweak(art, swapInstruction, panelMode, settings)
        val stylePrompt = composeStylePrompt(preset)
        val mergedPositive = if (stylePrompt.isBlank()) rewritten else ImagePromptQuality.mergeUniqueTags(stylePrompt, rewritten)
        val negative = resolveNegativePrompt(art, composeStyleNegative(preset), mergedPositive, settings)
        val finalPositive = injectComicPrompt(mergedPositive, panelMode, settings)
        val recipe = ReaderInlineArtPrompts.buildStylePresetSwapRecipe(
            art = art,
            preset = preset,
            positive = finalPositive,
            negativeOverride = negative,
            settings = settings,
            panelMode = panelMode
        )
        generateAndReplaceWithRecipe(bookId, art, finalPositive, recipe)
    }

    /** One-tap composition/expression tweak with strict style, character, and reference lock. */
    internal suspend fun performLockedPartialTweak(
        bookId: Long,
        art: IllustrationEntity,
        kind: InlineArtTweakKind,
        label: String,
        instruction: String,
        panelMode: ComicPanelMode = ComicPanelMode.SINGLE
    ) {
        val settings = settingsStore.current()
        val lockedInstruction = ReaderInlineArtPrompts.buildLockedPartialTweakInstruction(kind, label, instruction)
        val rewritten = revisePromptForTweak(art, lockedInstruction, panelMode, settings)
        val negative = resolveNegativePrompt(art, extraNegative = "", promptForNsfw = rewritten, settings = settings)
        generateAndReplace(bookId, art, rewritten, negative, panelMode, preserveStyleAndRefs = true)
    }

    internal suspend fun normalizePrompt(raw: String, settings: ImageApiSettings, negative: Boolean): String {
        val stripped = ReaderInlineArtPrompts.stripFullWidthNotes(raw)
        if (stripped.isBlank()) return ""
        if (!ReaderInlineArtPrompts.requiresTranslation(settings, stripped)) return stripped
        return ReaderInlineArtPrompts.stripFullWidthNotes(
            promptComposer.compose(stripped, negative = negative, planSettings = settings)
        )
    }

    private fun panelAdviceFor(panelMode: ComicPanelMode, settings: ImageApiSettings): String =
        if (panelMode.isMultiPanel) "\n" + ComicPanelPromptSupport.buildComicInstructionBlock(
            mode = panelMode, useTags = !settings.model.contains("gpt", ignoreCase = true)
        ) else ""

    private suspend fun revisePromptForTweak(
        art: IllustrationEntity, instruction: String, panelMode: ComicPanelMode, settings: ImageApiSettings
    ): String {
        val basePrompt = art.prompt.trim()
        if (basePrompt.isBlank()) throw BlankInlinePromptException()
        val advice = ReaderInlineArtPrompts.tweakAdvice(
            instruction, art.sourceText, includeSourceText = instruction.isBlank()
        ) + panelAdviceFor(panelMode, settings)
        val rewritten = ReaderInlineArtPrompts.stripFullWidthNotes(
            promptComposer.revise(basePrompt, advice, planSettings = settings, preferUncensored = true)
        )
        if (rewritten.isBlank()) throw BlankInlinePromptException()
        return rewritten
    }

    private suspend fun resolveNegativePrompt(
        art: IllustrationEntity,
        extraNegative: String,
        promptForNsfw: String,
        settings: ImageApiSettings
    ): String? {
        val decoded = ImageRecipeCodec.decode(art.recipeJson)
        val savedNegative = decoded?.style?.negative.orEmpty()
        val rawMerged = if (extraNegative.isBlank()) savedNegative else ImagePromptQuality.mergeUniqueTags(extraNegative, savedNegative)
        val normalized = normalizePrompt(rawMerged, settings, negative = true)
        val isNsfw = WardrobeInlineArtBridge.isIntimateOrNsfw(
            explicitNsfw = decoded?.nsfw == true,
            sourceText = art.sourceText,
            prompt = promptForNsfw
        )
        val sanitized = if (isNsfw) NsfwPromptSanitizer.sanitizeNegativePrompt(normalized) else normalized
        return sanitized.takeIf(String::isNotBlank)
    }

    private fun modelUsesTags(settings: ImageApiSettings): Boolean =
        settings.provider in setOf(
            com.mozhi.reader.core.media.ImageApiProvider.NOVELAI,
            com.mozhi.reader.core.media.ImageApiProvider.SD_WEBUI,
            com.mozhi.reader.core.media.ImageApiProvider.COMFYUI
        ) || settings.usesNovelAiDialect()

    private fun injectComicPrompt(positive: String, panelMode: ComicPanelMode, settings: ImageApiSettings): String =
        ComicPanelPromptSupport.injectComicPromptStructure(
            basePrompt = positive,
            mode = panelMode,
            useTags = modelUsesTags(settings),
            novelAiV5 = ComicPanelPromptSupport.isNovelAiV5(settings)
        )

    private suspend fun activeBookStylePreset(bookId: Long): StylePreset? {
        val dir = runCatching { context.filesDir }.getOrNull() ?: return null
        val dirPath = runCatching { dir.path }.getOrNull().orEmpty()
        if (dirPath.isBlank()) return null
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val file = File(dir, "nai-vision/style-presets-v1.json")
                if (!file.isFile) null else StylePresetStore(file).activeStyleForBook(bookId)
            }.getOrNull()
        }
    }

    private suspend fun generateAndReplace(
        bookId: Long,
        art: IllustrationEntity,
        positive: String,
        negative: String?,
        panelMode: ComicPanelMode = ComicPanelMode.SINGLE,
        preserveStyleAndRefs: Boolean = true,
        wardrobeLockedSwap: Boolean = false,
        chineseSummary: String? = null
    ) {
        val settings = settingsStore.current()
        val activeStyle = if (preserveStyleAndRefs) activeBookStylePreset(bookId) else null
        val styleLockedPositive = ReaderInlineArtPrompts.enforceLockedStylePrompt(
            positive = positive,
            art = art,
            activeBookStyle = activeStyle,
            preserveStyleAndRefs = preserveStyleAndRefs,
            useTags = modelUsesTags(settings)
        )
        val styleNegative = activeStyle?.let(::composeStyleNegative)?.trim().orEmpty()
        val mergedNegative = if (preserveStyleAndRefs && styleNegative.isNotBlank()) {
            val baseNeg = negative.orEmpty()
            val merged = ImagePromptQuality.mergeUniqueTags(styleNegative, baseNeg)
            val decoded = ImageRecipeCodec.decode(art.recipeJson)
            val isNsfw = WardrobeInlineArtBridge.isIntimateOrNsfw(decoded?.nsfw == true, art.sourceText, styleLockedPositive)
            (if (isNsfw) NsfwPromptSanitizer.sanitizeNegativePrompt(merged) else merged).takeIf(String::isNotBlank)
        } else {
            negative
        }
        val finalPositive = injectComicPrompt(styleLockedPositive, panelMode, settings)
        val lockedStylePrefix = activeStyle?.let(::composeStylePrompt)?.trim()?.takeIf(String::isNotBlank)
        val recipe = if (wardrobeLockedSwap) {
            WardrobeInlineArtBridge.buildWardrobeSwapRecipe(art, finalPositive, mergedNegative, panelMode)
        } else {
            ReaderInlineArtPrompts.inlineRecipeFor(
                art = art,
                positive = finalPositive,
                negativeOverride = mergedNegative,
                panelMode = panelMode,
                preserveStyleAndRefs = preserveStyleAndRefs,
                chineseSummaryOverride = chineseSummary,
                lockedStylePositiveOverride = lockedStylePrefix
            )
        }
        generateAndReplaceWithRecipe(bookId, art, finalPositive, recipe)
    }

    private suspend fun generateAndReplaceWithRecipe(
        bookId: Long,
        art: IllustrationEntity,
        finalPositive: String,
        recipe: ImageRecipe
    ) {
        val candidate = media.generateIllustration(
            bookId = bookId,
            chapterIndex = art.chapterIndex,
            charOffset = art.charOffset,
            sourceText = art.sourceText,
            prompt = finalPositive,
            personaId = art.createdByPersonaId,
            textAnchorJson = art.textAnchorJson,
            persist = false,
            recipe = recipe,
            size = recipe.size
        )
        try {
            illustrations.keepStudioCandidate(candidate, discardSourceAfterSave = true, replace = art)
        } catch (error: Throwable) {
            runCatching { media.discardSelectionCandidate(bookId, candidate.imagePath) }
            throw error
        }
        _inPlaceCompletedTick.update { it + 1L }
        _messages.tryEmit(UiText.of(R.string.reader_art_inline_done))
    }
}

@HiltViewModel
class ReaderInlineArtViewModel @Inject constructor(
    val controller: ReaderInlineArtController
) : ViewModel()