package com.mozhi.reader.feature.reader

import android.content.Context
import androidx.lifecycle.ViewModel
import com.mozhi.reader.R
import com.mozhi.reader.ai.client.containsHan
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.ai.media.ComicPanelMode
import com.mozhi.reader.ai.media.ComicPanelPromptSupport
import com.mozhi.reader.ai.media.ImagePromptComposer
import com.mozhi.reader.ai.media.ImageRecipeCodec
import com.mozhi.reader.ai.media.NsfwPromptSanitizer
import com.mozhi.reader.ai.media.ReaderInlineArtPrompts
import com.mozhi.reader.ai.media.WardrobeInlineArtBridge
import com.mozhi.reader.ai.novel.CharacterWardrobeItem
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.di.ApplicationScope
import com.mozhi.reader.core.i18n.UiText
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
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

    /** Returns cached Chinese description, or translates legacy English prompts once and caches the result. */
    suspend fun loadOrTranslateChineseDescription(art: IllustrationEntity): String {
        val raw = art.prompt.trim()
        if (raw.isEmpty()) return ""
        if (raw.containsHan()) return raw
        val key = ReaderInlineArtPrompts.chineseDraftCacheKey(art)
        zhDraftCache[key]?.let { return it }
        val translated = runCatching { promptComposer.translateToChinese(raw) }.getOrNull()?.trim().orEmpty()
        if (translated.isNotEmpty()) {
            zhDraftCache[key] = translated
            return translated
        }
        return raw
    }

    /** Submits a user-edited Chinese description: sends directly to V5 or translates silently for English models. */
    fun editChineseInPlace(
        bookId: Long,
        art: IllustrationEntity,
        chineseDescription: String,
        editedNegative: String,
        panelMode: ComicPanelMode = ComicPanelMode.SINGLE
    ) = launchInPlace(art) {
        val clean = chineseDescription.trim()
        if (clean.isNotEmpty()) {
            zhDraftCache[ReaderInlineArtPrompts.chineseDraftCacheKey(art)] = clean
        }
        performPromptEdit(bookId, art, clean, editedNegative, panelMode)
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

    private fun launchInPlace(art: IllustrationEntity, block: suspend () -> Unit) {
        val id = art.id
        synchronized(jobs) {
            if (jobs.containsKey(id)) {
                _messages.tryEmit(UiText.of(R.string.reader_art_inline_busy))
                return
            }
            jobs[id] = scope.launch {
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
                    _inPlaceRedrawingIds.update { it - id }
                    synchronized(jobs) { jobs.remove(id) }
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

    /** 「自己改」：剥离全角括号备注；非 V5 且含中文时先经 IMAGE_PROMPT 翻译为英文标签再出图。 */
    internal suspend fun performPromptEdit(
        bookId: Long,
        art: IllustrationEntity,
        editedPositive: String,
        editedNegative: String,
        panelMode: ComicPanelMode = ComicPanelMode.SINGLE
    ) {
        val settings = settingsStore.current()
        val positive = normalizePrompt(editedPositive, settings, negative = false)
        if (positive.isBlank()) throw BlankInlinePromptException()
        val negative = normalizePrompt(editedNegative, settings, negative = true)
        generateAndReplace(bookId, art, positive, negative.takeIf(String::isNotBlank), panelMode)
    }

    /** 「AI 一句话改」：基于原提示词 + 原文语境 + 用户指令改写提示词后直接后台出图。 */
    internal suspend fun performAiTweak(
        bookId: Long,
        art: IllustrationEntity,
        userInstruction: String,
        panelMode: ComicPanelMode = ComicPanelMode.SINGLE
    ) {
        val settings = settingsStore.current()
        val basePrompt = art.prompt.trim()
        if (basePrompt.isBlank()) throw BlankInlinePromptException()
        val panelAdvice = if (panelMode.isMultiPanel) {
            "\n" + ComicPanelPromptSupport.buildComicInstructionBlock(
                mode = panelMode,
                useTags = !settings.model.contains("gpt", ignoreCase = true)
            )
        } else ""
        val advice = ReaderInlineArtPrompts.tweakAdvice(userInstruction, art.sourceText) + panelAdvice
        val rewritten = ReaderInlineArtPrompts.stripFullWidthNotes(
            promptComposer.revise(basePrompt, advice, planSettings = settings)
        )
        if (rewritten.isBlank()) throw BlankInlinePromptException()
        val preserveStyle = !ReaderInlineArtPrompts.isStyleChangeInstruction(userInstruction)
        val decoded = ImageRecipeCodec.decode(art.recipeJson)
        val savedNegative = decoded?.style?.negative.orEmpty()
        val isNsfw = WardrobeInlineArtBridge.isIntimateOrNsfw(
            explicitNsfw = decoded?.nsfw == true,
            sourceText = art.sourceText,
            prompt = basePrompt
        )
        val normalizedNegative = normalizePrompt(savedNegative, settings, negative = true)
        val negative = if (isNsfw) NsfwPromptSanitizer.sanitizeNegativePrompt(normalizedNegative) else normalizedNegative
        generateAndReplace(bookId, art, rewritten, negative.takeIf(String::isNotBlank), panelMode, preserveStyle)
    }

    /**
     * One-tap wardrobe outfit swap: ALWAYS locks original style preset, `fixedPositive`, generation
     * params, character/style references, and bound channel preset (`preserveStyleAndRefs = true`).
     */
    internal suspend fun performWardrobeSwap(
        bookId: Long,
        art: IllustrationEntity,
        item: CharacterWardrobeItem,
        panelMode: ComicPanelMode = ComicPanelMode.SINGLE
    ) {
        val settings = settingsStore.current()
        val basePrompt = art.prompt.trim()
        if (basePrompt.isBlank()) throw BlankInlinePromptException()
        val swapInstruction = WardrobeInlineArtBridge.buildWardrobeSwapInstruction(item)
        val panelAdvice = if (panelMode.isMultiPanel) {
            "\n" + ComicPanelPromptSupport.buildComicInstructionBlock(
                mode = panelMode,
                useTags = !settings.model.contains("gpt", ignoreCase = true)
            )
        } else ""
        val advice = ReaderInlineArtPrompts.tweakAdvice(swapInstruction, art.sourceText) + panelAdvice
        val rewritten = ReaderInlineArtPrompts.stripFullWidthNotes(
            promptComposer.revise(basePrompt, advice, planSettings = settings)
        )
        if (rewritten.isBlank()) throw BlankInlinePromptException()
        val decoded = ImageRecipeCodec.decode(art.recipeJson)
        val savedNegative = decoded?.style?.negative.orEmpty()
        val normalizedNegative = normalizePrompt(savedNegative, settings, negative = true)
        generateAndReplace(
            bookId = bookId,
            art = art,
            positive = rewritten,
            negative = normalizedNegative.takeIf(String::isNotBlank),
            panelMode = panelMode,
            preserveStyleAndRefs = true,
            wardrobeLockedSwap = true
        )
    }

    internal suspend fun normalizePrompt(raw: String, settings: ImageApiSettings, negative: Boolean): String {
        val stripped = ReaderInlineArtPrompts.stripFullWidthNotes(raw)
        if (stripped.isBlank()) return ""
        if (!ReaderInlineArtPrompts.requiresTranslation(settings, stripped)) return stripped
        return ReaderInlineArtPrompts.stripFullWidthNotes(
            promptComposer.compose(
                stripped,
                negative = negative,
                planSettings = settings
            )
        )
    }

    private suspend fun generateAndReplace(
        bookId: Long,
        art: IllustrationEntity,
        positive: String,
        negative: String?,
        panelMode: ComicPanelMode = ComicPanelMode.SINGLE,
        preserveStyleAndRefs: Boolean = true,
        wardrobeLockedSwap: Boolean = false
    ) {
        val settings = settingsStore.current()
        val finalPositive = ComicPanelPromptSupport.injectComicPromptStructure(
            basePrompt = positive,
            mode = panelMode,
            useTags = !settings.model.contains("gpt", ignoreCase = true) && !settings.model.contains("gemini", ignoreCase = true),
            novelAiV5 = ComicPanelPromptSupport.isNovelAiV5(settings)
        )
        val recipe = if (wardrobeLockedSwap) {
            WardrobeInlineArtBridge.buildWardrobeSwapRecipe(art, finalPositive, negative, panelMode)
        } else {
            ReaderInlineArtPrompts.inlineRecipeFor(art, finalPositive, negative, panelMode, preserveStyleAndRefs)
        }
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