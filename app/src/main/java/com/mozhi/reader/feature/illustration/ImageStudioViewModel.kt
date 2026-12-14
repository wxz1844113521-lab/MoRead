package com.mozhi.reader.feature.illustration

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.knowledge.BookCharacter
import com.mozhi.reader.ai.media.*
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.*
import com.mozhi.reader.core.datastore.*
import com.mozhi.reader.core.library.*
import com.mozhi.reader.core.media.MacroMaterial
import com.mozhi.reader.core.media.MaterialMacroRule
import com.mozhi.reader.core.media.MaterialMacros
import com.mozhi.reader.core.media.ArchiveMergeStrategy
import com.mozhi.reader.core.media.MaterialArchiveExtractor
import com.mozhi.reader.core.media.MaterialArchiveMerge
import com.mozhi.reader.core.media.MaterialParts
import com.mozhi.reader.core.media.PromptChannel
import com.mozhi.reader.core.media.ImageStorageQuality
import com.mozhi.reader.core.media.ImageStorageSettings
import com.mozhi.reader.core.media.ImageStorageSettingsStore
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.ImageModelCategory
import com.mozhi.reader.core.media.usesNovelAiDialect
import com.mozhi.reader.core.datastore.ChineseConversionMode
import com.mozhi.reader.core.i18n.UiText
import com.mozhi.reader.core.speech.SentenceSpan
import com.mozhi.reader.R
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer

@HiltViewModel
class ImageStudioViewModel @Inject constructor(
    private val repository: ImageConsistencyRepository,
    private val library: LibraryRepository,
    private val illustrations: IllustrationRepository,
    private val importer: ReaderImageImporter,
    private val settings: ReaderSettingsRepository,
    private val clients: AiClientFactory,
    private val media: AiMediaGenerationService,
    private val queueService: IllustrationQueue,
    private val database: MoReadDatabase,
    private val studioLibrary: StudioLibraryRepository,
    private val storageSettings: ImageStorageSettingsStore,
    private val imageApiSettings: ImageApiSettingsStore,
    private val channelResolver: ImageGenerationChannelResolver
) : ViewModel() {
    private val mutable = MutableStateFlow(StudioState())
    val state: StateFlow<StudioState> = mutable.asStateFlow()
    private val mutableResultSaved = MutableSharedFlow<IllustrationEntity>()
    val resultSaved = mutableResultSaved.asSharedFlow()
    private var binding: Job? = null
    private var operation: Job? = null
    private var lastEntry: StudioEntry? = null
    private var suggestionJob: Job? = null
    private var adjustmentSnapshot: StudioState? = null

    fun enter(bookId: Long, entry: StudioEntry) {
        if (state.value.bookId == bookId && !state.value.loading && (lastEntry == entry || state.value.busy)) return
        lastEntry = entry
        adjustmentSnapshot = null
        binding?.cancel()
        operation?.cancel()
        mutable.value = StudioState(bookId = bookId, page = entry.page, readerSelection = entry.readerSelection, source = entry.source, imagePurpose = entry.purpose,
            charOffset = entry.charOffset, anchor = entry.anchor, inputImagePath = entry.imagePath,
            useReferences = entry.page != StudioPage.GENERATE, count = if (entry.page == StudioPage.GENERATE) 1 else 2,
            replaceIllustration = entry.illustration.takeIf { entry.editInline })
        entry.chapterIndex?.let { chapterIndex ->
            mutable.update { it.copy(galleryChapterFilter = chapterIndex) }
        }
        binding = viewModelScope.launch {
            try {
                repository.migrateCreativePresets()
                launch {
                    imageApiSettings.snapshot.collect { snapshot ->
                        mutable.update { current -> current.copy(
                            apiPresets = snapshot.presets,
                            categoryModels = snapshot.categoryModels
                        ) }
                    }
                }
                val resolved = try {
                    val id = imageApiSettings.categoryPresetId(state.value.imagePurpose)
                    if (id == null) clients.imageGeneration() else clients.imageGeneration(id)
                } catch (_: Exception) { null }
                val personas = database.personaDao().getPersonas()
                if (bookId <= 0L) {
                    launch { library.observeBooks().collect { books ->
                        mutable.update { it.copy(books = books.map { book -> StudioBookChoice(book.id, book.title) }) }
                    } }
                    mutable.update {
                        it.copy(
                            title = "",
                            people = emptyList(),
                            looks = emptyList(),
                            style = StyleSpec(),
                            styleDraft = StyleSpec(),
                            progress = 0,
                            chapterIndex = 0,
                            loading = false,
                            backend = resolved?.label.orEmpty(),
                            billingSummary = resolved?.billingSummary.orEmpty(),
                            configured = resolved != null,
                            capabilities = resolved?.client?.capabilities ?: ImageCapabilities(),
                            selectedCast = emptyList(),
                            personas = personas
                        )
                    }
                    launch { settings.settings.collect { preferences ->
                        mutable.update { it.copy(hiddenBuiltinStyleIds = preferences.hiddenBuiltinStyleIds, assets = preferences.imageLibrary) }
                    } }
                    launch { repository.dao.observeTemplates().collect { templates ->
                        mutable.update { it.copy(styleTemplates = templates) }
                    } }
                    launch { studioLibrary.observeMaterials(0L).collect { materials ->
                        mutable.update { it.copy(materials = materials) }
                    } }
                    launch { studioLibrary.observeLexiconPacks().collect { packs ->
                        mutable.update { it.copy(lexiconPacks = packs) }
                    } }
                    launch { studioLibrary.observeMacroRules().collect { rules ->
                        mutable.update { it.copy(macroRules = rules) }
                    } }
                    launch { studioLibrary.observePromptChannels().collect { channels ->
                        mutable.update { it.copy(promptChannels = channels) }
                    } }
                    launch { storageSettings.settings.collect { stored ->
                        mutable.update { it.copy(storageSettings = stored) }
                    } }
                    launch {
                        runCatching { studioLibrary.ensureDefaults() }
                        refreshCustomEntries()
                    }
                    return@launch
                }
                val context = repository.bookContext(bookId, entry.chapterIndex).let {
                    it.copy(style = repository.resolveStyle(bookId, entry.purpose)) }
                mutable.update { it.copy(title = context.book.title, people = context.people, looks = context.looks,
                    style = context.style, styleDraft = context.style, progress = context.book.maxReachedChapterIndex,
                    chapterIndex = context.chapterIndex, loading = false, backend = resolved?.label.orEmpty(),
                    billingSummary = resolved?.billingSummary.orEmpty(),
                    configured = resolved != null, capabilities = resolved?.client?.capabilities ?: ImageCapabilities(),
                    selectedCast = context.people.filter { p -> (listOf(p.name, p.identity) + p.aliases).any { it in entry.source } }.map { it.identity },
                    personas = personas) }
                entry.characterKey?.let(::openLook)
                entry.illustration?.let(::openResult)
                entry.imagePath?.let { path ->
                    val saved = database.illustrationDao().getForBook(bookId).firstOrNull { it.imagePath == path }
                    val sidecar = withContext(Dispatchers.IO) {
                        val file = File("$path.recipe.json")
                        if (file.isFile) runCatching { ImageRecipeCodec.decode(file.readText()) }.getOrNull() else null
                    }
                    openResult(saved ?: IllustrationEntity(bookId = bookId, imagePath = path,
                        prompt = sidecar?.shot?.text().orEmpty(), recipeJson = sidecar?.encode().orEmpty(), createdAt = 0))
                }
                launch { combine(repository.observeStyle(bookId), repository.observeLooks(bookId),
                    illustrations.observeForBook(bookId), settings.settings) { style, looks, gallery, preferences ->
                        mutable.update { current ->
                            val detail = current.workbenchDetail
                            val lightbox = current.workbenchLightbox
                            current.copy(style = style, looks = looks, gallery = gallery,
                                hiddenBuiltinStyleIds = preferences.hiddenBuiltinStyleIds, assets = preferences.imageLibrary,
                                // 收藏状态变化后详情要跟着刷新，避免详情页显示旧星标。
                                workbenchDetail = detail?.let { open ->
                                    gallery.firstOrNull { it.id == open.id } ?: open
                                },
                                // 灯箱同理；记录被删除时直接关闭，不留一张点不开的图。
                                workbenchLightbox = lightbox?.let { open ->
                                    gallery.firstOrNull { it.id == open.id }
                                })
                        }
                    }.collect() }
                    launch { combine(illustrations.observeUses(bookId), repository.dao.observeQueue(bookId)) { uses, queue ->
                        uses.mapTo(hashSetOf()) { use -> use.illustrationId } + queue.mapNotNull { it.illustrationId }
                    }.collect { refs ->
                        mutable.update { current -> current.copy(galleryReferencedIds = refs) }
                    } }
                val guardFlow = runCatching { queueService.guardStates }.getOrElse { flowOf(emptyMap()) }
                launch { combine(repository.dao.observeQueue(bookId), queueService.running, guardFlow) { queue, running, guards ->
                    Triple(queue, bookId in running, guards[bookId] ?: runCatching { queueService.guardState(bookId) }.getOrNull())
                }.collect { (queue, running, guard) ->
                    mutable.update { it.copy(queue = queue, queueRunning = running, queueGuard = guard) }
                } }
                runCatching { repository.taskFilesDir() }.getOrNull()?.let { dir ->
                    val recoverable = ImageStudioTaskStore(dir).loadRecoverable(bookId, android.os.Process.myPid())
                    if (recoverable != null) mutable.update { it.copy(interruptedTask = recoverable) }
                }
                launch { repository.dao.observeTemplates().collect { templates -> mutable.update { it.copy(styleTemplates = templates) } } }
                launch { database.studioKnowledgeDao().observePrompts(bookId).collect { prompts ->
                    mutable.update { it.copy(promptLibrary = prompts) }
                } }
                launch { studioLibrary.observeMaterials(bookId).collect { materials ->
                    mutable.update { it.copy(materials = materials) }
                } }
                launch { studioLibrary.observeLexiconPacks().collect { packs ->
                    mutable.update { it.copy(lexiconPacks = packs) }
                } }
                launch { studioLibrary.observeMacroRules().collect { rules ->
                    mutable.update { it.copy(macroRules = rules) }
                } }
                launch { studioLibrary.observePromptChannels().collect { channels ->
                    mutable.update { it.copy(promptChannels = channels) }
                } }
                launch { storageSettings.settings.collect { stored ->
                    mutable.update { it.copy(storageSettings = stored) }
                } }
                // 内置宏与提示词通道只在首次进入时写入；用户改过的内容不会被覆盖。
                launch {
                    runCatching { studioLibrary.ensureDefaults() }
                    refreshCustomEntries()
                }
                if (entry.page == StudioPage.GENERATE) loadChapterBody()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { mutable.update { it.copy(loading = false, error = error.message?.let(UiText::raw)) } }
        }
    }

    fun page(page: StudioPage) { mutable.update { it.copy(page = page, error = null) } }
    fun back() {
        when (state.value.page) {
            StudioPage.LOOK -> mutable.update {
                it.copy(page = StudioPage.GALLERY, workbenchTab = WorkbenchTab.PEOPLE, lookDraft = null, error = null)
            }
            else -> page(when (state.value.page) {
                StudioPage.STYLE -> state.value.returnPage
                StudioPage.STYLE_EDITOR -> state.value.styleEditorReturn
                StudioPage.PROMPTS -> StudioPage.GENERATE
                StudioPage.MATERIAL_EDITOR -> StudioPage.GALLERY
                StudioPage.LEXICON -> state.value.lexiconReturn
                StudioPage.MACRO_RULES -> state.value.lexiconReturn
                StudioPage.PROMPT_CHANNELS -> state.value.lexiconReturn
                StudioPage.CUSTOM_LEXICON -> state.value.lexiconReturn
                else -> StudioPage.GALLERY
            })
        }
    }
    fun openStyle() { mutable.update { it.copy(returnPage = it.page, page = StudioPage.STYLE, styleDraft = it.style) } }
    fun style(value: StyleSpec) { mutable.update { it.copy(styleDraft = value) } }
    fun newStyle() { mutable.update { it.copy(page = StudioPage.STYLE_EDITOR, styleEditorReturn = it.page,
        styleEditorDraft = StyleSpec(presetId = "custom", natural = "", tags = ""),
        styleEditorName = "", styleEditorTemplateId = null, error = null) } }
    fun copyStyle() { mutable.update { it.copy(page = StudioPage.STYLE_EDITOR, styleEditorReturn = it.page,
        styleEditorDraft = it.styleDraft.copy(presetId = "custom"), styleEditorName = "", styleEditorTemplateId = null, error = null) } }
    fun editStyle(template: ImageStyleTemplateEntity) = work {
        val draft = ImageRecipeCodec.json.decodeFromString<StyleSpec>(template.specJson)
        mutable.update { it.copy(page = StudioPage.STYLE_EDITOR, styleEditorReturn = it.page,
            styleEditorDraft = draft.copy(presetId = "custom"), styleEditorName = template.name, styleEditorTemplateId = template.id) }
    }
    fun styleEditor(value: StyleSpec) { mutable.update { it.copy(styleEditorDraft = value.copy(presetId = "custom")) } }
    fun styleEditorName(value: String) { mutable.update { it.copy(styleEditorName = value.take(80)) } }
    fun importLegacyPlannerRules(selected: String) = mutable.update { state ->
        val style = state.styleEditorDraft
        val rules = listOf(style.planningInstruction.trim(), selected.trim()).filter(String::isNotBlank).distinct()
        state.copy(styleEditorDraft = style.copy(planningInstruction = rules.joinToString("\n\n").take(8_000)))
    }
    fun saveStyleEditor() {
        if (!state.value.canSaveStyleEditor) return
        work {
            val s = state.value
            val draft = if (s.styleEditorTemplateId?.startsWith("builtin:") == true) s.styleEditorDraft.copy(sourceTemplateId = s.styleEditorTemplateId) else s.styleEditorDraft
            repository.saveTemplate(s.styleEditorName.trim(), draft, s.styleEditorTemplateId ?: UUID.randomUUID().toString())
            mutable.update { it.copy(styleDraft = draft,
                page = if (it.page == StudioPage.STYLE_EDITOR) it.styleEditorReturn else it.page) }
        }
    }
    fun applyTemplate(template: ImageStyleTemplateEntity) = work {
        val style = ImageRecipeCodec.json.decodeFromString<StyleSpec>(template.specJson)
        mutable.update { it.copy(styleDraft = style) }
    }
    fun editBuiltinStyle(id: String, name: String) {
        val preset = IMAGE_STYLE_PRESETS.firstOrNull { it.id == id } ?: return
        val existing = state.value.styleTemplates.firstOrNull { it.id == "builtin:$id" }
        if (existing != null) { editStyle(existing); return }
        val spec = builtinStyleSpec(preset)
        mutable.update { it.copy(page = StudioPage.STYLE_EDITOR, styleEditorReturn = it.page,
            styleEditorDraft = spec.copy(presetId = "custom"), styleEditorName = name, styleEditorTemplateId = "builtin:$id") }
    }
    fun hideBuiltin(id: String) = work {
        settings.hideBuiltinStyle(id, true)
        fallbackDeletedStyle(id, "builtin:$id")
    }
    fun restoreBuiltin(id: String) = work {
        repository.dao.deleteTemplate("builtin:$id")
        settings.hideBuiltinStyle(id, false)
    }
    private suspend fun fallbackDeletedStyle(presetId: String?, templateId: String) {
        val current = state.value
        val deleted = current.styleTemplates.firstOrNull { it.id == templateId }?.let {
            runCatching { ImageRecipeCodec.json.decodeFromString<StyleSpec>(it.specJson) }.getOrNull() }
        fun matches(style: StyleSpec) = style.sourceTemplateId == templateId ||
            (presetId != null && style.presetId == presetId) || (deleted != null && style == deleted)
        val fallback = StyleSpec(presetId = "custom", natural = "", tags = "", negative = "")
        if (matches(current.style)) repository.saveStyle(current.bookId, fallback)
        mutable.update { it.copy(style = if (matches(it.style)) fallback else it.style,
            styleDraft = if (matches(it.styleDraft)) fallback else it.styleDraft,
            sessionStyle = it.sessionStyle?.let { v -> if (matches(v)) fallback else v }) }
    }
    fun deleteTemplate(id: String) = work {
        fallbackDeletedStyle(null, id)
        repository.dao.deleteTemplate(id)
    }
    fun saveStyle() = work {
        repository.saveStyle(state.value.bookId, state.value.styleDraft)
        mutable.update { it.copy(style = it.styleDraft,
            page = if (it.page == StudioPage.STYLE) it.returnPage else it.page, recipe = null) }
    }
    fun openLook(key: String) {
        val s = state.value
        val person = s.people.firstOrNull { it.identity == key } ?: return
        val look = visibleLook(s.looks, key, s.progress) ?: repository.initialLook(person, s.progress)
        mutable.update { it.copy(page = StudioPage.LOOK, lookDraft = look, error = null) }
    }
    fun look(value: LookSpec) { mutable.update { it.copy(lookDraft = value) } }
    fun newLookVersion(sinceChapter: Int = state.value.progress) { state.value.lookDraft?.let {
        look(it.copy(id = UUID.randomUUID().toString(), sinceChapter = sinceChapter.coerceIn(0, state.value.progress)))
    } }
    fun saveLook() = work {
        val s = state.value
        val look = s.lookDraft ?: return@work
        repository.saveLook(s.bookId, look)
        val updated = repository.looks(s.bookId)
        mutable.update { it.copy(looks = updated, lookDraft = visibleLook(updated, look.characterKey, it.progress), recipe = null) }
        if (state.value.lookDraft == null) openLook(look.characterKey)
    }
    fun importReference(uri: Uri, style: Boolean) = work {
        val s = state.value
        val styleDraft = if (s.page == StudioPage.STYLE_EDITOR) s.styleEditorDraft else s.styleDraft
        val ids = if (style) styleDraft.referenceIds else s.lookDraft?.referenceIds ?: return@work
        if (ids.size >= 3) { mutable.update { it.copy(error = UiText.of(R.string.image_studio_reference_full)) }; return@work }
        val asset = importer.importImage(uri, purpose = if (style) ReaderImagePurpose.STYLE_REF else ReaderImagePurpose.CHARACTER_REF, ownerBookId = s.bookId)
        if (style && s.page == StudioPage.STYLE_EDITOR) styleEditor(styleDraft.copy(referenceIds = ids + asset.id))
        else if (style) this.style(styleDraft.copy(referenceIds = ids + asset.id))
        else look(s.lookDraft!!.copy(referenceIds = ids + asset.id))
    }
    fun cast(key: String) { mutable.update { it.copy(selectedCast = if (key in it.selectedCast) it.selectedCast - key else it.selectedCast + key, recipe = null) } }
    fun source(value: String) { mutable.update { it.copy(source = value).invalidatePrompt() } }
    fun count(value: Int) { mutable.update { it.copy(count = value.coerceIn(1, 4)) } }
    fun size(index: Int) { mutable.update { it.copy(sizeIndex = index, recipe = null) } }
    fun references(value: Boolean) { mutable.update { it.copy(useReferences = value, recipe = null) } }
    fun prompt(value: String) {
        mutable.update { it.copy(promptOverride = value, promptEditMode = PromptEditMode.EXACT, promptDirty = true) }
        suggestTags(value)
    }
    fun promptEditMode(value: PromptEditMode) {
        mutable.update { current ->
            val preview = current.recipe?.let { RecipeAssembler.assemble(it, current.capabilities).prompt }.orEmpty()
            current.copy(
                promptEditMode = value,
                promptOverride = if (value == PromptEditMode.EXACT && current.promptOverride.isBlank()) preview
                    else current.promptOverride
            )
        }
    }
    fun sceneDirection(value: String) {
        mutable.update { it.copy(promptEditMode = PromptEditMode.SCENE, sceneDirection = value.take(4_000), sceneDirty = true) }
    }
    fun chinesePrompt(value: String) { mutable.update { it.copy(promptChineseDraft = value) } }
    fun composeChinesePrompt() = work {
        val s = state.value
        val chinese = s.promptChineseDraft.trim()
        if (chinese.isBlank()) {
            mutable.update { it.copy(error = UiText.of(R.string.image_studio_prompt_required)) }
            return@work
        }
        val style = s.recipe?.style ?: s.sessionStyle ?: s.style
        val english = media.composeImagePrompt(chinese, style)
        mutable.update { it.copy(promptOverride = english, promptEditMode = PromptEditMode.EXACT,
            promptDirty = true, recipe = null, error = null) }
    }
    fun translateEnglishPrompt() = work {
        val current = state.value
        val english = current.promptOverride.ifBlank {
            current.recipe?.let { RecipeAssembler.assemble(it, current.capabilities).prompt }
                ?: current.result?.prompt.orEmpty()
        }
        if (english.isBlank()) {
            mutable.update { it.copy(error = UiText.of(R.string.image_studio_prompt_required)) }
            return@work
        }
        val chinese = media.translateImagePrompt(english)
        mutable.update { it.copy(promptChineseDraft = chinese, error = null) }
    }
    fun negative(value: String) {
        mutable.update { it.copy(negativeOverride = value, negativeDirty = true) }
    }
    fun dismissRegenerateConfirm() { mutable.update { it.copy(regenerateConfirm = false) } }
    fun select(index: Int) { mutable.update { it.copy(selectedCandidate = index,
        promptOverride = it.candidates.getOrNull(index)?.prompt.orEmpty(), promptEditMode = PromptEditMode.EXACT,
        promptDirty = false, revisionAdvice = "", imageToImage = false) } }

    /** 读取当前章正文，供段落模式点选。只读正文，不写任何内容。 */
    private suspend fun loadChapterBody() {
        val s = state.value
        val chapter = runCatching { library.getChapter(s.bookId, s.chapterIndex) }.getOrNull() ?: return
        val body = runCatching { library.readChapterText(s.bookId, chapter) }.getOrNull() ?: return
        val paragraphs = StudioSegmentSelection.paragraphs(body)
        // 从阅读页带入选区时，把落在选区内的段落预先勾上，便于用户继续加选。
        val preSelected = if (s.source.isBlank()) emptySet() else paragraphs.indices.filter { index ->
            val span = paragraphs[index]
            s.charOffset?.let { offset -> span.start >= offset && span.end <= offset + s.source.length } == true
        }.toSet()
        mutable.update { it.copy(chapterBody = body, paragraphs = paragraphs, selectedParagraphs = preSelected) }
    }

    fun selectMode(mode: StudioSelectMode) {
        val s = state.value
        if (mode == s.selectMode) return
        if (mode == StudioSelectMode.SEGMENT) {
            // 选字 → 选段：保留用户已有的手动选区，同时把重叠段落标为已选。
            mutable.update { it.copy(selectMode = mode, error = null) }
            if (s.source.isNotBlank() && s.selectedParagraphs.isEmpty()) {
                val covered = s.paragraphs.indices.filter { index ->
                    val span = s.paragraphs[index]
                    val offset = s.charOffset
                    if (offset == null) s.source.contains(s.chapterBody.substring(span.start, span.end))
                    else span.start >= offset && span.end <= offset + s.source.length
                }.toSet()
                mutable.update { it.copy(selectedParagraphs = covered) }
            }
        } else {
            // 选段 → 选字：把已选段落合并成一段精确选区，不静默丢弃。
            val assembled = try {
                s.selectedSource
            } catch (overflow: SourceBudgetExceededException) {
                mutable.update { it.copy(error = UiText.of(R.string.image_studio_source_too_long, overflow.length, overflow.limit)) }
                return
            }
            if (assembled.isNotBlank() && assembled != s.source) {
                val range = StudioSegmentSelection.range(s.paragraphs, s.selectedParagraphs)
                mutable.update { it.copy(selectMode = mode, source = assembled,
                    charOffset = range?.first ?: s.charOffset,
                    anchor = range?.let { r -> anchorFor(r.first, r.last + 1) } ?: s.anchor).invalidatePrompt() }
            } else mutable.update { it.copy(selectMode = mode) }
        }
    }

    fun toggleParagraph(index: Int) {
        val s = state.value
        if (index !in s.paragraphs.indices) return
        val selected = if (index in s.selectedParagraphs) s.selectedParagraphs - index else s.selectedParagraphs + index
        val assembled = try {
            StudioSegmentSelection.assemble(s.chapterBody, s.paragraphs, selected)
        } catch (overflow: SourceBudgetExceededException) {
            mutable.update { it.copy(error = UiText.of(R.string.image_studio_source_too_long, overflow.length, overflow.limit)) }
            return
        }
        val range = StudioSegmentSelection.range(s.paragraphs, selected)
        mutable.update { it.copy(selectedParagraphs = selected, source = assembled,
            charOffset = range?.first ?: it.charOffset,
            anchor = range?.let { r -> anchorFor(r.first, r.last + 1) } ?: it.anchor).invalidatePrompt() }
    }

    fun clearParagraphs() {
        mutable.update { it.copy(selectedParagraphs = emptySet(), source = "", charOffset = null,
            anchor = "").invalidatePrompt() }
    }

    private fun anchorFor(start: Int, end: Int): String {
        val body = state.value.chapterBody
        if (body.isEmpty()) return state.value.anchor
        return ReaderTextAnchorCodec.encode(ReaderTextAnchors.create(body, start, end, ChineseConversionMode.OFF))
    }

    fun newGeneration() {
        adjustmentSnapshot = null
        mutable.update { it.copy(page = StudioPage.GENERATE, panelReturn = it.page.takeIf { page -> page != StudioPage.GENERATE }, source = "", recipe = null,
            candidates = emptyList(), portrait = false, useReferences = true, promptOverride = "", negativeOverride = "",
            promptEditMode = PromptEditMode.SCENE, sceneDirection = "", sceneDirty = false,
            imagePurpose = com.mozhi.reader.core.media.ImagePurpose.INLINE, nsfw = false,
            generationProgress = GenerationProgress(), generationPanelMinimized = false, adjustmentMode = false,
            promptDirty = false, negativeDirty = false, regenerateConfirm = false,
            selectMode = StudioSelectMode.CHARACTER, selectedParagraphs = emptySet(), chapterBody = "", paragraphs = emptyList(),
            selectedCast = emptyList(), count = 2, stylePreviewOrigin = null, sessionStyle = null, modelSelectionExplicit = false, selectedModelPresetId = null) }
        refreshService()
        // 选段模式需要当前章正文；从画廊新开一张时也要能直接点段落。
        viewModelScope.launch { loadChapterBody() }
    }

    /** 提示词库是工作台的一个页签，生成面板只负责跳过去，不再复制一份独立入口。 */
    fun openPrompts() {
        mutable.update {
            it.copy(page = StudioPage.GALLERY, workbenchTab = WorkbenchTab.PROMPTS,
                workbenchDetail = null, error = null)
        }
    }

    fun portrait() = work {
        mutable.update { it.copy(imagePurpose = com.mozhi.reader.core.media.ImagePurpose.SPRITE,
            sessionStyle = null, modelSelectionExplicit = false, selectedModelPresetId = null) }
        generationScheme.refresh()
        val s = state.value
        val draft = s.lookDraft ?: return@work
        val look = if (s.capabilities.tags && !s.capabilities.multilingual) repository.translateLook(draft) else draft
        repository.saveLook(s.bookId, look)
        val style = if (s.capabilities.tags && !s.capabilities.multilingual && s.style.tags.isBlank()) s.style.copy(tags =
            repository.translateLook(LookSpec("style", "style", "", natural = s.style.natural), "visual style").tags) else s.style
        if (style != s.style) repository.saveStyle(s.bookId, style)
        val recipe = ImageRecipe(style = style, cast = listOf(look), backend = s.backend,
            size = if (s.capabilities.tags) "832x1216" else "1024x1536",
            shot = ShotSpec(listOf(look.characterKey), "standing, neutral pose", "plain background",
                "multiple views, turnaround, reference sheet, full body, face close-up in corner, no text"),
            seed = if (s.capabilities.seed) randomImageSeed() else null,
            references = planReferences(s.capabilities, listOf(look), style).references,
            seedIsAutomatic = true, promptDialectTags = s.capabilities.tags,
            purpose = com.mozhi.reader.core.media.ImagePurpose.SPRITE,
            automaticRouting = false, generationChannelPresetId = imageApiSettings.categoryPresetId(s.imagePurpose))
        mutable.update { it.copy(page = StudioPage.GENERATE, panelReturn = StudioPage.LOOK, portrait = true, selectedCast = listOf(look.characterKey),
            chapterIndex = maxOf(s.chapterIndex, look.sinceChapter),
            source = recipe.shot.text(), recipe = recipe, count = 4, candidates = emptyList(),
            imagePurpose = recipe.purpose, nsfw = recipe.nsfw,
            generationProgress = GenerationProgress(),
            promptOverride = "", promptEditMode = PromptEditMode.SCENE, sceneDirection = "",
            negativeOverride = recipe.style.negative, promptDirty = false, negativeDirty = false, sceneDirty = false) }
    }

    fun extractAppearance() = work {
        val s = state.value
        val draft = s.lookDraft ?: return@work
        val extracted = repository.extractLook(s.bookId, draft)
        mutable.update { it.copy(lookDraft = extracted) }
    }
    fun translateAppearance() = work {
        val draft = state.value.lookDraft ?: return@work
        val translated = repository.translateLook(draft.copy(tags = ""))
        mutable.update { it.copy(lookDraft = translated) }
    }

    private val generationScheme by lazy { StudioGenerationScheme(mutable, clients, imageApiSettings) }
    fun refreshService() = work { generationScheme.refresh() }
    internal fun applyScheme(selection: ImageSchemeSelection) = work {
        val original = state.value
        generationScheme.apply(selection)
        if (state.value.bookId == original.bookId && state.value.imagePurpose == original.imagePurpose) {
            if (selection.saveBookStyleDefault && original.bookId > 0)
                repository.saveStyleDefault(original.bookId, original.imagePurpose, selection.style)
            if (selection.saveGlobalStyleDefault)
                repository.saveStyleDefault(null, original.imagePurpose, selection.style)
        }
    }

    fun preparePrompt() = work {
        // 「编排」同样会用模型结果替换输入框，手改过时走与重新生成一致的确认流程。
        if (state.value.hasManualPrompt) {
            mutable.update { it.copy(regenerateConfirm = true) }
            return@work
        }
        val recipe = buildRecipe()
        mutable.update { it.copy(recipe = recipe,
            promptOverride = "", promptEditMode = PromptEditMode.SCENE,
            negativeOverride = recipe.style.negative, sceneDirty = false) }
    }

    /** 重新编排提示词：先清掉旧配方，让 plan() 重新走一次模型编排。 */
    fun regeneratePrompt() = work {
        if (state.value.hasManualPrompt) {
            mutable.update { it.copy(regenerateConfirm = true) }
            return@work
        }
        mutable.update { it.copy(recipe = null) }
        val recipe = buildRecipe()
        mutable.update { it.copy(recipe = recipe,
            promptOverride = "", promptEditMode = PromptEditMode.SCENE,
            negativeOverride = recipe.style.negative,
            promptDirty = false, negativeDirty = false, sceneDirty = false) }
    }

    fun sample() = work {
        val s = state.value
        val previewStyle = if (s.page == StudioPage.STYLE_EDITOR) s.styleEditorDraft else s.styleDraft
        val book = library.getBook(s.bookId) ?: return@work
        val chapter = library.getChapter(s.bookId, s.chapterIndex) ?: return@work
        val source = com.mozhi.reader.core.retrieval.ReadingScope.uptoProgress(book)
            .readableText(chapter.chapterIndex, library.readChapterText(s.bookId, chapter))
        val modelId = imageApiSettings.categoryPresetId(com.mozhi.reader.core.media.ImagePurpose.INLINE)
        val recipe = repository.plan(s.bookId, s.chapterIndex, source, useReferences = true,
            styleOverride = previewStyle, generationPresetId = modelId)
        val resolved = modelId?.let { clients.imageGeneration(it) } ?: clients.imageGeneration()
        mutable.update { it.copy(source = source, page = StudioPage.GENERATE, count = 1, stylePreviewOrigin = s.page,
            candidates = emptyList(), generationProgress = GenerationProgress(), recipe = recipe, portrait = false,
            sessionStyle = previewStyle, selectedModelPresetId = modelId, modelSelectionExplicit = true,
            capabilities = resolved.client.capabilities, backend = resolved.label,
            imagePurpose = recipe.purpose, nsfw = recipe.nsfw,
            promptOverride = "", promptEditMode = PromptEditMode.SCENE, sceneDirection = "",
            negativeOverride = recipe.style.negative,
            promptDirty = false, negativeDirty = false, sceneDirty = false, useReferences = true,
            selectedCast = recipe.cast.map { look -> look.characterKey }) }
        loadChapterBody()
    }
    fun minimizeGenerationPanel() { mutable.update { it.copy(generationPanelMinimized = true) } }
    fun resumeGenerationPanel() { mutable.update { it.copy(page = StudioPage.GENERATE, generationPanelMinimized = false) } }
    fun openFullStudio() { mutable.update { it.copy(readerSelection = false, error = null) } }
    fun restoreInterruptedTask() {
        val checkpoint = state.value.interruptedTask ?: return
        val restoredRecipe = ImageRecipeCodec.decode(checkpoint.recipeJson)
        runCatching { repository.taskFilesDir() }.getOrNull()?.let { ImageStudioTaskStore(it).clear() }
        mutable.update { current ->
            current.copy(
                interruptedTask = null,
                page = StudioPage.GENERATE,
                chapterIndex = checkpoint.chapterIndex,
                charOffset = checkpoint.charOffset ?: current.charOffset,
                anchor = checkpoint.anchor.ifBlank { current.anchor },
                source = checkpoint.source.ifBlank { current.source },
                taskInstruction = checkpoint.taskInstruction,
                recipe = restoredRecipe ?: current.recipe,
                selectedCast = restoredRecipe?.cast?.map { it.characterKey } ?: current.selectedCast,
                promptOverride = restoredRecipe?.promptOverride.orEmpty(),
                negativeOverride = restoredRecipe?.style?.negative ?: current.negativeOverride
            )
        }
    }
    fun dismissInterruptedTask() {
        runCatching { repository.taskFilesDir() }.getOrNull()?.let { ImageStudioTaskStore(it).clear() }
        mutable.update { it.copy(interruptedTask = null) }
    }
    fun restoreAdjustment() {
        val snapshot = adjustmentSnapshot ?: return
        adjustmentSnapshot = null
        mutable.value = snapshot.copy(adjustmentMode = false, generationPanelMinimized = false)
    }
    fun leavePanel() { adjustmentSnapshot = null; mutable.update { it.copy(page = it.panelReturn ?: StudioPage.GALLERY, panelReturn = null,
        sessionStyle = null, modelSelectionExplicit = false, selectedModelPresetId = null,
        candidates = emptyList(), generationProgress = GenerationProgress(), recipe = null, portrait = false, promptOverride = "", negativeOverride = "",
        promptEditMode = PromptEditMode.SCENE, sceneDirection = "",
        imagePurpose = com.mozhi.reader.core.media.ImagePurpose.INLINE, nsfw = false,
        promptDirty = false, negativeDirty = false, sceneDirty = false, regenerateConfirm = false,
        selectedParagraphs = emptySet()) } }
    fun leaveStylePreview() { mutable.update { it.copy(page = it.stylePreviewOrigin ?: StudioPage.STYLE,
        stylePreviewOrigin = null, sessionStyle = null, modelSelectionExplicit = false, selectedModelPresetId = null, candidates = emptyList(), generationProgress = GenerationProgress(), recipe = null) } }

    private suspend fun buildRecipe(): ImageRecipe {
        val s = state.value
        val purpose = if (s.portrait) com.mozhi.reader.core.media.ImagePurpose.SPRITE else s.imagePurpose
        val modelPresetId = if (s.modelSelectionExplicit) s.selectedModelPresetId else imageApiSettings.categoryPresetId(purpose)
        val resolved = modelPresetId?.let { clients.imageGeneration(it) } ?: clients.imageGeneration()
        val caps = resolved.client.capabilities
        mutable.update { it.copy(backend = resolved.label, capabilities = caps, configured = true) }
        val size = if (caps.tags) listOf("832x1216", "1024x1024", "1216x832")[s.sizeIndex]
            else listOf("1024x1536", "1024x1024", "1536x1024")[s.sizeIndex]
        val previewStyle = s.sessionStyle ?: when (s.stylePreviewOrigin) { StudioPage.STYLE_EDITOR -> s.styleEditorDraft; StudioPage.STYLE -> s.styleDraft; else -> null }
        val base = s.recipe ?: repository.plan(s.bookId, s.chapterIndex, s.source, s.selectedCast, s.useReferences,
            size, previewStyle, modelPresetId, purpose, s.taskInstruction)
        return base.copy(shot = base.shot.copy(userDirection = s.sceneDirection))
            .applyPromptEditing(s.promptEditMode, s.sceneDirection, s.promptOverride, s.negativeOverride).copy(
            purpose = purpose, editStrength = s.editStrength, taskInstruction = s.taskInstruction,
            generationChannelPresetId = modelPresetId,
            backend = resolved.label,
            nsfw = s.nsfw || base.nsfw,
            promptDialectTags = caps.tags
        ).forInteractiveGeneration(false)
    }
    fun imagePurpose(value: com.mozhi.reader.core.media.ImagePurpose) { mutable.update { it.copy(imagePurpose = value,
        selectedModelPresetId = null, modelSelectionExplicit = false, sessionStyle = null, recipe = null) }; refreshService() }
    fun setCategoryModel(category: ImageModelCategory, presetId: String?) = work {
        imageApiSettings.setCategoryModel(category, presetId)
        mutable.update { it.copy(
            categoryModels = it.categoryModels.copy(presetIds = if (presetId == null) it.categoryModels.presetIds - category
                else it.categoryModels.presetIds + (category to presetId)), recipe = null) }
    }
    fun nsfw(value: Boolean) { mutable.update { it.copy(nsfw = value, recipe = it.recipe?.copy(nsfw = value)) } }
    fun generate(reroll: Boolean = false) = launchGeneration(reroll)
    fun generateCurrentScheme() { mutable.update { it.copy(recipe = null, promptOverride = "", negativeOverride = "",
        promptEditMode = PromptEditMode.SCENE, sceneDirection = "", promptDirty = false, negativeDirty = false,
        sceneDirty = false) }; launchGeneration(false) }

    fun editStrength(value: Float) { mutable.update { it.copy(editStrength = value.coerceIn(0f, 1f)) } }
    fun taskInstruction(value: String) { mutable.update { it.copy(taskInstruction = value.take(2000), recipe = null) } }
    fun revisionAdvice(value: String) { mutable.update { it.copy(revisionAdvice = value.take(2_000)) } }
    fun openZoom(path: String) { mutable.update { it.copy(zoomPath = path) } }
    fun closeZoom() { mutable.update { it.copy(zoomPath = null) } }

    fun revisePrompt() = launchImageOperation { generationRunner.revisePrompt() }

    fun editMode(image: Boolean) { if (image) editFromImage() else mutable.update { it.copy(imageToImage = false) } }

    fun editFromImage() {
        val s = state.value
        val source = s.result?.imagePath ?: s.candidates.getOrNull(s.selectedCandidate)?.imagePath
            ?: s.inputImagePath
        if (source.isNullOrBlank() || !File(source).isFile) {
            mutable.update { it.copy(error = UiText.of(R.string.image_edit_source_missing)) }
            return
        }
        if (!s.capabilities.imageToImage) {
            mutable.update { it.copy(error = UiText.of(R.string.image_edit_unavailable)) }
            return
        }
        mutable.update { it.copy(inputImagePath = source, imageToImage = true,
            selectedCandidate = 0, generatedCount = 0, page = StudioPage.GENERATE) }
    }

    private val generationRunner by lazy {
        StudioGenerationRunner(
            mutable, media, imageApiSettings, channelResolver, ::buildRecipe, ::rememberPrompt,
            onTaskStarted = { start, recipe ->
                runCatching { repository.taskFilesDir() }.getOrNull()?.let { dir ->
                    ImageStudioTaskStore(dir).saveRunning(
                        ImageStudioTaskCheckpoint(
                            taskId = UUID.randomUUID().toString(),
                            bookId = start.bookId,
                            chapterIndex = start.chapterIndex,
                            charOffset = start.charOffset,
                            anchor = start.anchor,
                            source = start.source,
                            taskInstruction = start.taskInstruction,
                            recipeJson = recipe.encode(),
                            processId = android.os.Process.myPid(),
                            startedAt = System.currentTimeMillis()
                        )
                    )
                }
            },
            onTaskFinished = {
                runCatching { repository.taskFilesDir() }.getOrNull()?.let { ImageStudioTaskStore(it).markCompleted() }
            }
        )
    }

    private fun launchGeneration(reroll: Boolean) = launchImageOperation { generationRunner.generate(reroll) }

    /** A manual retry keeps the original slot, seed and channel. */
    fun retryGenerationSlot(index: Int) = launchImageOperation { generationRunner.retry(index) }

    private fun launchImageOperation(block: suspend () -> Unit) {
        if (state.value.busy) return
        operation = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try { block() } finally { operation = null }
        }.also { it.start() }
    }

    /** 提交前留一份历史提示词，并清掉脏标记：用户看到的就是已经送进 API 的内容。 */
    private suspend fun rememberPrompt(s: StudioState, recipe: ImageRecipe) {
        val positive = recipe.promptOverride.ifBlank { RecipeAssembler.assemble(recipe, s.capabilities).prompt }
        if (positive.isBlank()) return
        val now = System.currentTimeMillis()
        val dao = database.studioKnowledgeDao()
        val existing = dao.observePrompts(s.bookId).first().firstOrNull {
            it.kind == "HISTORY" && it.positive == positive && it.negative == recipe.style.negative
        }
        if (existing != null) {
            dao.touchPrompt(existing.id, now)
        } else {
            dao.savePrompt(ImagePromptEntity(id = UUID.randomUUID().toString(), bookId = s.bookId,
                title = s.title, positive = positive, negative = recipe.style.negative, kind = "HISTORY",
                sourceText = s.source.take(4_000), stylePresetId = recipe.style.presetId,
                recipeJson = recipe.encode(), createdAt = now, updatedAt = now))
        }
        mutable.update { it.copy(promptDirty = false, negativeDirty = false, sceneDirty = false) }
    }

    /** 手改过提示词时的二次确认：保留原内容，或采用重新生成的结果。 */
    fun confirmRegenerate(adoptNew: Boolean) = work {
        if (!adoptNew) {
            mutable.update { it.copy(regenerateConfirm = false) }
            return@work
        }
        mutable.update { it.copy(regenerateConfirm = false, recipe = null, promptDirty = false,
            negativeDirty = false, sceneDirty = false) }
        val recipe = buildRecipe()
        mutable.update { it.copy(recipe = recipe,
            promptOverride = "", promptEditMode = PromptEditMode.SCENE,
            negativeOverride = recipe.style.negative) }
    }

    fun savePromptToLibrary(favorite: Boolean) = work {
        val s = state.value
        val recipe = buildRecipe()
        val positive = recipe.promptOverride.ifBlank { RecipeAssembler.assemble(recipe, s.capabilities).prompt }
        if (positive.isBlank()) return@work
        val now = System.currentTimeMillis()
        database.studioKnowledgeDao().savePrompt(ImagePromptEntity(id = UUID.randomUUID().toString(),
            bookId = s.bookId, title = s.title, positive = positive, negative = recipe.style.negative,
            kind = if (favorite) "FAVORITE" else "CUSTOM", sourceText = s.source.take(4_000),
            stylePresetId = recipe.style.presetId, recipeJson = recipe.encode(),
            imagePath = s.result?.imagePath.orEmpty(), createdAt = now, updatedAt = now))
    }

    fun usePrompt(prompt: ImagePromptEntity) = work {
        mutable.update { it.copy(promptOverride = prompt.positive, negativeOverride = prompt.negative,
            promptEditMode = PromptEditMode.EXACT, sceneDirection = "",
            promptDirty = prompt.positive.isNotBlank(), negativeDirty = prompt.negative.isNotBlank(),
            page = StudioPage.GENERATE, panelReturn = StudioPage.GALLERY, stylePreviewOrigin = null) }
        database.studioKnowledgeDao().touchPrompt(prompt.id, System.currentTimeMillis())
    }

    fun deletePrompt(prompt: ImagePromptEntity) = work {
        database.studioKnowledgeDao().deletePrompt(prompt.id)
    }

    fun newPrompt() {
        val now = System.currentTimeMillis()
        mutable.update { it.copy(promptDraft = ImagePromptEntity(id = UUID.randomUUID().toString(),
            bookId = it.bookId, positive = "", kind = "CUSTOM", createdAt = now, updatedAt = now)) }
    }

    fun editPrompt(prompt: ImagePromptEntity) { mutable.update { it.copy(promptDraft = prompt) } }
    fun promptDraft(value: ImagePromptEntity) { mutable.update { it.copy(promptDraft = value) } }
    fun closePromptEditor() { mutable.update { it.copy(promptDraft = null) } }

    /** 保存前只校验正向词：标题和图片都可以后补，空提示词进不了生图请求。 */
    fun savePromptDraft() = work {
        val draft = state.value.promptDraft ?: return@work
        val positive = draft.positive.trim()
        if (positive.isBlank()) return@work
        database.studioKnowledgeDao().savePrompt(draft.copy(positive = positive,
            negative = draft.negative.trim(), title = draft.title.trim().take(80),
            updatedAt = System.currentTimeMillis()))
        mutable.update { it.copy(promptDraft = null) }
    }

    fun promptQuery(value: String) { mutable.update { it.copy(promptQuery = value.take(80)) } }
    fun promptFilter(value: String) { mutable.update { it.copy(promptFilter = value) } }

    /* ============================== 素材库 ============================== */

    fun materialQuery(value: String) { mutable.update { it.copy(materialQuery = value.take(80)) } }
    fun materialCategory(value: String) { mutable.update { it.copy(materialCategory = value) } }
    fun clearMaterialNotice() { mutable.update { it.copy(materialNotice = null) } }

    /**
     * 扫描当前章正文里的 `<character>` / `<outfit>` 档案。
     *
     * 只读正文，不自动写入素材；用户在候选卡片上选择导入方式后才落库。
     * 正文上限 20k 字符，避免把整本长书一次性读进内存。
     */
    fun extractArchives() = work {
        val current = state.value
        if (current.chapterBody.isBlank()) loadChapterBody()
        val body = state.value.chapterBody
        if (body.isBlank()) {
            mutable.update {
                it.copy(
                    archiveCandidates = emptyList(),
                    materialNotice = UiText.of(R.string.image_studio_material_extract_empty)
                )
            }
            return@work
        }
        val archives = MaterialArchiveExtractor.extract(body.take(ARCHIVE_SCAN_LIMIT))
        mutable.update {
            it.copy(
                archiveCandidates = archives,
                materialNotice = UiText.of(
                    if (archives.isEmpty()) R.string.image_studio_material_extract_empty
                    else R.string.image_studio_material_extract_done,
                    archives.size
                )
            )
        }
    }

    fun clearArchiveCandidates() {
        mutable.update { it.copy(archiveCandidates = emptyList()) }
    }

    /**
     * 把一条档案合并进素材库。
     *
     * 同名素材按名称忽略大小写匹配；新建素材必须带当前 bookId，否则会变成全局素材。
     * 角色档案里的服装名称在当前素材中按名称解析成 id，解析不到的保持为空。
     */
    fun mergeArchive(archive: MaterialArchiveExtractor.Archive, strategy: ArchiveMergeStrategy) = work {
        val current = state.value
        val existing = current.materials.firstOrNull {
            it.name.trim().equals(archive.name.trim(), ignoreCase = true)
        }
        val merged = MaterialArchiveMerge.merge(existing, archive, strategy)
        val boundOutfits = if (archive.kind == MaterialParts.KIND_CHARACTER && archive.boundOutfits.isNotEmpty()) {
            archive.boundOutfits.mapNotNull { name ->
                current.materials.firstOrNull { material ->
                    material.kind == MaterialParts.KIND_OUTFIT &&
                        material.name.trim().equals(name.trim(), ignoreCase = true)
                }?.id
            }
        } else emptyList()
        val saved = merged.copy(
            bookId = existing?.bookId ?: current.bookId,
            boundOutfitIds = if (boundOutfits.isEmpty()) merged.boundOutfitIds
            else studioLibrary.encodeReferenceIds(
                (studioLibrary.decodeReferenceIds(merged.boundOutfitIds) + boundOutfits).distinct()
            )
        )
        studioLibrary.saveMaterial(saved)
        mutable.update {
            it.copy(
                archiveCandidates = it.archiveCandidates.filterNot { candidate ->
                    candidate.kind == archive.kind &&
                        candidate.name.equals(archive.name, ignoreCase = true)
                },
                materialNotice = UiText.of(
                    if (existing == null) R.string.image_studio_material_archive_imported
                    else R.string.image_studio_material_archive_updated,
                    archive.name
                )
            )
        }
    }

    fun newMaterial() {
        val now = System.currentTimeMillis()
        mutable.update {
            it.copy(
                materialDraft = StudioMaterialEntity(
                    id = UUID.randomUUID().toString(),
                    bookId = it.bookId.takeIf { id -> id > 0L },
                    name = "",
                    createdAt = now,
                    updatedAt = now
                ),
                page = StudioPage.MATERIAL_EDITOR,
                materialNotice = null,
                error = null
            )
        }
    }

    fun editMaterial(material: StudioMaterialEntity) {
        mutable.update { it.copy(materialDraft = material, page = StudioPage.MATERIAL_EDITOR, error = null) }
    }

    fun materialDraft(value: StudioMaterialEntity) {
        mutable.update { it.copy(materialDraft = value.copy(name = value.name.take(80),
            positive = value.positive.take(16_000), negative = value.negative.take(8_000),
            notes = value.notes.take(4_000), tags = value.tags.take(400),
            trigger = value.trigger.take(4_000), aliases = value.aliases.take(600),
            description = value.description.take(2_000))) }
    }

    fun saveMaterialDraft() = work {
        val draft = state.value.materialDraft ?: return@work
        val name = draft.name.trim()
        if (name.isBlank()) {
            mutable.update { it.copy(error = UiText.of(R.string.image_studio_material_name)) }
            return@work
        }
        val referenceIds = studioLibrary.decodeReferenceIds(draft.referenceIds)
        val parts = MaterialParts.decodeParts(draft.partsJson)
        if (draft.positive.isBlank() && draft.negative.isBlank() && referenceIds.isEmpty() &&
            draft.notes.isBlank() && parts.isEmpty()
        ) {
            mutable.update { it.copy(error = UiText.of(R.string.image_studio_material_need_content)) }
            return@work
        }
        val now = System.currentTimeMillis()
        studioLibrary.saveMaterial(draft.copy(
            name = name,
            positive = draft.positive.trim(),
            negative = draft.negative.trim(),
            notes = draft.notes.trim(),
            tags = draft.tags.trim(),
            referenceIds = studioLibrary.encodeReferenceIds(referenceIds),
            updatedAt = now
        ))
        mutable.update {
            it.copy(
                materialDraft = null,
                page = StudioPage.GALLERY,
                workbenchTab = WorkbenchTab.MATERIALS,
                materialNotice = UiText.of(R.string.image_studio_material_saved)
            )
        }
    }

    fun deleteMaterial(material: StudioMaterialEntity) = work {
        studioLibrary.deleteMaterial(material.id)
        mutable.update {
            it.copy(
                materialDraft = it.materialDraft?.takeIf { draft -> draft.id != material.id },
                page = if (it.page == StudioPage.MATERIAL_EDITOR) StudioPage.GALLERY else it.page,
                workbenchTab = WorkbenchTab.MATERIALS,
                materialNotice = UiText.of(R.string.image_studio_material_deleted)
            )
        }
    }

    fun toggleMaterialFavorite(material: StudioMaterialEntity) = work {
        studioLibrary.saveMaterial(material.copy(
            favorite = !material.favorite,
            updatedAt = System.currentTimeMillis()
        ))
    }

    fun importMaterialImage(uri: Uri) = work {
        val s = state.value
        val draft = s.materialDraft ?: return@work
        val ids = studioLibrary.decodeReferenceIds(draft.referenceIds)
        if (ids.size >= MAX_MATERIAL_REFERENCES) {
            mutable.update { it.copy(error = UiText.of(R.string.image_studio_material_reference_full)) }
            return@work
        }
        val asset = importer.importImage(uri, purpose = ReaderImagePurpose.GENERAL, ownerBookId = s.bookId)
        mutable.update {
            it.copy(materialDraft = it.materialDraft?.copy(
                referenceIds = studioLibrary.encodeReferenceIds(ids + asset.id)
            ))
        }
    }

    fun removeMaterialImage(id: String) {
        mutable.update { current ->
            val draft = current.materialDraft ?: return@update current
            val ids = studioLibrary.decodeReferenceIds(draft.referenceIds).filterNot { it == id }
            current.copy(materialDraft = draft.copy(referenceIds = studioLibrary.encodeReferenceIds(ids)))
        }
    }

    /** 把素材追加到当前提示词，而不是覆盖用户已经写好的内容。 */
    fun applyMaterial(material: StudioMaterialEntity) = work {
        val current = state.value
        val positive = appendPrompt(current.promptOverride, materialPromptText(current, material), separator = ", ")
        val negative = appendPrompt(current.negativeOverride, material.negative, separator = ", ")
        mutable.update {
            it.copy(
                promptOverride = positive,
                negativeOverride = negative,
                promptDirty = positive.isNotBlank(),
                negativeDirty = negative.isNotBlank(),
                page = StudioPage.GENERATE,
                panelReturn = current.page.takeIf { page -> page != StudioPage.GENERATE } ?: StudioPage.GALLERY,
                tagSuggestions = emptyList()
            )
        }
        studioLibrary.touchMaterial(material.id)
    }

    /** 供全局工坊查看或复制素材展开后的正向提示词。 */
    fun materialPromptPreview(material: StudioMaterialEntity): String =
        materialPromptText(state.value, material)

    /**
     * 分层素材按默认状态展开成标签；扁平素材仍用 [StudioMaterialEntity.positive]。
     * 这里只读当前启用的宏规则，和生成时 [ImageConsistencyRepository.plan] 的展开保持一致。
     */
    private fun materialPromptText(state: StudioState, material: StudioMaterialEntity): String {
        val parts = MaterialParts.decodeParts(material.partsJson)
        if (parts.isEmpty()) return material.positive
        val rules = macroRulesFor(state, material.kind)
        val full = rules.firstOrNull { it.name == "full" }
            ?: MaterialMacros.defaultRules(material.kind).firstOrNull { it.name == "full" }
        val defaultState = if (material.kind == MaterialParts.KIND_OUTFIT) "intact" else "covered"
        val tags = MaterialParts.joinPartsForState(material.kind, parts, defaultState, full?.targetParts)
        return MaterialParts.dedupeCommaTags(listOf(material.trigger, tags))
    }

    private fun macroRulesFor(state: StudioState, kind: String): List<MaterialMacroRule> {
        val rows = state.macroRules.filter { it.kind == kind }
        if (rows.isEmpty()) return MaterialMacros.defaultRules(kind)
        return rows.sortedBy { it.sortOrder }.mapNotNull { row ->
            val parts = studioLibrary.decodeMacroParts(row.targetPartsJson)
            if (parts.isEmpty()) return@mapNotNull null
            MaterialMacroRule(row.name, row.description, parts)
        }.ifEmpty { MaterialMacros.defaultRules(kind) }
    }

    /* ============================== 词库 ============================== */

    fun lexiconQuery(value: String) { mutable.update { it.copy(lexiconQuery = value.take(80)) } }
    fun clearLexiconNotice() { mutable.update { it.copy(lexiconNotice = null) } }

    fun openLexicon() {
        mutable.update {
            it.copy(lexiconReturn = if (it.page == StudioPage.LEXICON) it.lexiconReturn else it.page,
                page = StudioPage.LEXICON, lexiconNotice = null)
        }
    }

    fun importLexicons(uris: List<Uri>) = work {
        if (uris.isEmpty()) return@work
        var importedPacks = 0
        var importedEntries = 0
        val failures = ArrayList<String>()
        uris.forEach { uri ->
            val outcome = runCatching { studioLibrary.importLexicon(uri) }
                .onSuccess { result ->
                    importedPacks += 1
                    importedEntries += result.imported
                }
                .exceptionOrNull()
            if (outcome != null) failures += outcome.message.orEmpty()
        }
        val notice = when {
            importedPacks == 0 -> UiText.of(R.string.image_studio_lexicon_import_failed,
                failures.firstOrNull().orEmpty().ifBlank { "?" })
            failures.isEmpty() -> UiText.of(R.string.image_studio_lexicon_import_done,
                importedPacks, importedEntries)
            else -> UiText.of(R.string.image_studio_lexicon_import_partial,
                importedPacks, importedEntries, failures.size)
        }
        mutable.update { it.copy(lexiconNotice = notice, tagSuggestions = emptyList()) }
    }

    fun toggleLexiconPack(pack: StudioLexiconPackEntity) = work {
        studioLibrary.setLexiconPackEnabled(pack.id, !pack.enabled)
        mutable.update { it.copy(tagSuggestions = emptyList()) }
    }

    fun deleteLexiconPack(pack: StudioLexiconPackEntity) = work {
        studioLibrary.deleteLexiconPack(pack.id)
        mutable.update {
            it.copy(lexiconNotice = UiText.of(R.string.image_studio_lexicon_deleted, pack.name),
                tagSuggestions = emptyList())
        }
    }

    /** 安装随 APK 打包的 10 个分片；已安装的分片按名字跳过，可重复点击补齐。 */
    fun installBuiltinLexicons() {
        if (state.value.busy || state.value.lexiconInstalling.isNotBlank()) return
        operation = viewModelScope.launch {
            mutable.update { it.copy(busy = true, error = null, lexiconInstalling = "") }
            try {
                var installed = 0
                var labels = 0
                val count = studioLibrary.installBuiltinLexicons { name ->
                    mutable.update { it.copy(lexiconInstalling = name) }
                }
                // 安装结果只回报数量，具体分片列表由 observeLexiconPacks 刷新。
                studioLibrary.observeLexiconPacks().first().forEach { labels += it.entryCount }
                installed = count
                mutable.update {
                    it.copy(
                        lexiconInstalling = "",
                        lexiconNotice = when {
                            installed == 0 -> UiText.of(R.string.image_studio_lexicon_builtin_ready)
                            else -> UiText.of(R.string.image_studio_lexicon_builtin_done, installed, labels)
                        },
                        tagSuggestions = emptyList()
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                mutable.update {
                    it.copy(lexiconInstalling = "", error = error.message?.let(UiText::raw)
                        ?: UiText.of(R.string.image_studio_operation_failed))
                }
            } finally {
                mutable.update { it.copy(busy = false) }
            }
        }
    }

    fun openMacroRules() {
        mutable.update {
            it.copy(lexiconReturn = if (it.page == StudioPage.MACRO_RULES) it.lexiconReturn else it.page,
                page = StudioPage.MACRO_RULES, macroDraft = null, libraryNotice = null)
        }
    }

    fun openPromptChannels() {
        mutable.update {
            it.copy(lexiconReturn = if (it.page == StudioPage.PROMPT_CHANNELS) it.lexiconReturn else it.page,
                page = StudioPage.PROMPT_CHANNELS, channelDraft = null, libraryNotice = null)
        }
    }

    fun openCustomLexicon() {
        mutable.update { it.copy(lexiconReturn = if (it.page == StudioPage.CUSTOM_LEXICON) it.lexiconReturn else it.page,
            page = StudioPage.CUSTOM_LEXICON, customEntryDraft = null, libraryNotice = null) }
        operation = viewModelScope.launch { refreshCustomEntries() }
    }

    fun macroQuery(value: String) { mutable.update { it.copy(macroQuery = value.take(60)) } }
    fun channelQuery(value: String) { mutable.update { it.copy(channelQuery = value.take(60)) } }
    fun customEntryQuery(value: String) { mutable.update { it.copy(customEntryQuery = value.take(60)) } }
    fun clearLibraryNotice() { mutable.update { it.copy(libraryNotice = null) } }

    fun editMacroRule(rule: StudioMacroRuleEntity?) {
        val now = System.currentTimeMillis()
        mutable.update {
            it.copy(
                macroDraft = rule ?: StudioMacroRuleEntity(
                    id = UUID.randomUUID().toString(),
                    kind = MaterialParts.KIND_CHARACTER,
                    name = "",
                    description = "",
                    targetPartsJson = studioLibrary.encodeMacroParts(emptyList()),
                    sortOrder = (it.macroRules.maxOfOrNull { row -> row.sortOrder } ?: 0) + 10,
                    builtin = false,
                    createdAt = now,
                    updatedAt = now
                ),
                libraryNotice = null,
                error = null
            )
        }
    }

    fun macroDraft(value: StudioMacroRuleEntity) {
        mutable.update { it.copy(macroDraft = value.copy(name = value.name.take(40).lowercase(),
            description = value.description.take(400))) }
    }

    fun toggleMacroDraftParts(key: String) {
        val draft = state.value.macroDraft ?: return
        val parts = studioLibrary.decodeMacroParts(draft.targetPartsJson)
        val next = if (key in parts) parts - key else parts + key
        mutable.update {
            it.copy(macroDraft = draft.copy(targetPartsJson = studioLibrary.encodeMacroParts(next)))
        }
    }

    fun saveMacroDraft() = work {
        val draft = state.value.macroDraft ?: return@work
        val parts = studioLibrary.decodeMacroParts(draft.targetPartsJson)
        if (draft.name.isBlank() || parts.isEmpty()) {
            mutable.update { it.copy(error = UiText.of(R.string.image_studio_macro_need_parts)) }
            return@work
        }
        val problem = MaterialMacros.validateMacroKey(draft.name, draft.kind,
            state.value.macroRules.filter { it.kind == draft.kind && it.id != draft.id }.map { it.name },
            currentKey = state.value.macroRules.firstOrNull { it.id == draft.id }?.name)
        if (problem != null) {
            mutable.update { it.copy(error = UiText.raw(problem)) }
            return@work
        }
        studioLibrary.saveMacroRule(draft.copy(name = draft.name.trim().lowercase(),
            description = draft.description.trim(), updatedAt = System.currentTimeMillis()))
        mutable.update {
            it.copy(macroDraft = null, libraryNotice = UiText.of(R.string.image_studio_macro_saved))
        }
    }

    fun deleteMacroRule(rule: StudioMacroRuleEntity) = work {
        studioLibrary.deleteMacroRule(rule.id)
        mutable.update {
            it.copy(macroDraft = it.macroDraft?.takeIf { draft -> draft.id != rule.id },
                libraryNotice = UiText.of(R.string.image_studio_macro_deleted, rule.name))
        }
    }

    fun restoreDefaultMacros() = work {
        studioLibrary.restoreDefaultMacros()
        mutable.update {
            it.copy(macroDraft = null, libraryNotice = UiText.of(R.string.image_studio_macro_restored))
        }
    }

    fun editPromptChannel(channel: StudioPromptChannelEntity?) {
        val now = System.currentTimeMillis()
        mutable.update {
            it.copy(
                channelDraft = channel ?: StudioPromptChannelEntity(
                    id = UUID.randomUUID().toString(),
                    name = "",
                    kind = PromptChannel.KIND_STORY,
                    triggerMode = PromptChannel.TRIGGER_ALWAYS,
                    sortOrder = (it.promptChannels.maxOfOrNull { row -> row.sortOrder } ?: 0) + 10,
                    content = "",
                    createdAt = now,
                    updatedAt = now
                ),
                libraryNotice = null,
                error = null
            )
        }
    }

    fun channelDraft(value: StudioPromptChannelEntity) {
        mutable.update { it.copy(channelDraft = value.copy(name = value.name.take(60),
            keywords = value.keywords.take(600), content = value.content.take(12_000),
            scanDepth = value.scanDepth.coerceIn(0, 40))) }
    }

    fun saveChannelDraft() = work {
        val draft = state.value.channelDraft ?: return@work
        if (draft.name.isBlank() || draft.content.isBlank()) {
            mutable.update { it.copy(error = UiText.of(R.string.image_studio_channel_need_content)) }
            return@work
        }
        studioLibrary.savePromptChannel(draft.copy(name = draft.name.trim(),
            content = draft.content.trim(), keywords = draft.keywords.trim(),
            updatedAt = System.currentTimeMillis()))
        mutable.update {
            it.copy(channelDraft = null, libraryNotice = UiText.of(R.string.image_studio_channel_saved))
        }
    }

    fun togglePromptChannel(channel: StudioPromptChannelEntity) = work {
        studioLibrary.savePromptChannel(channel.copy(enabled = !channel.enabled,
            updatedAt = System.currentTimeMillis()))
    }

    fun deletePromptChannel(channel: StudioPromptChannelEntity) = work {
        studioLibrary.deletePromptChannel(channel.id)
        mutable.update {
            it.copy(channelDraft = it.channelDraft?.takeIf { draft -> draft.id != channel.id },
                libraryNotice = UiText.of(R.string.image_studio_channel_deleted, channel.name))
        }
    }

    fun restoreDefaultChannels() = work {
        studioLibrary.restoreDefaultChannels()
        mutable.update {
            it.copy(channelDraft = null, libraryNotice = UiText.of(R.string.image_studio_channel_restored))
        }
    }

    fun editCustomEntry(entry: StudioLexiconEntryEntity?) {
        mutable.update {
            it.copy(
                customEntryDraft = if (entry == null) CustomLexiconDraft()
                else CustomLexiconDraft(entry.id, entry.tag, entry.label, entry.aliases, entry.weight),
                libraryNotice = null,
                error = null
            )
        }
    }

    fun customEntryDraft(value: CustomLexiconDraft) {
        mutable.update { it.copy(customEntryDraft = value.copy(tag = value.tag.take(160),
            label = value.label.take(80), aliases = value.aliases.take(320),
            weight = value.weight.coerceIn(0, 1_000_000))) }
    }

    fun saveCustomEntry() = work {
        val draft = state.value.customEntryDraft ?: return@work
        val tag = draft.tag.trim()
        if (tag.isBlank()) {
            mutable.update { it.copy(error = UiText.of(R.string.image_studio_custom_tag_need)) }
            return@work
        }
        if (draft.id != 0L) studioLibrary.deleteCustomEntry(draft.id)
        studioLibrary.addCustomEntry(tag, draft.label, draft.aliases, draft.weight)
        refreshCustomEntries()
        mutable.update {
            it.copy(customEntryDraft = null, tagSuggestions = emptyList(),
                libraryNotice = UiText.of(R.string.image_studio_custom_tag_saved))
        }
    }

    fun deleteCustomEntry(entry: StudioLexiconEntryEntity) = work {
        studioLibrary.deleteCustomEntry(entry.id)
        refreshCustomEntries()
        mutable.update {
            it.copy(customEntryDraft = it.customEntryDraft?.takeIf { draft -> draft.id != entry.id },
                tagSuggestions = emptyList(),
                libraryNotice = UiText.of(R.string.image_studio_custom_tag_deleted, entry.tag))
        }
    }

    private suspend fun refreshCustomEntries() {
        val entries = runCatching { studioLibrary.customEntries() }.getOrDefault(emptyList())
        mutable.update { it.copy(customEntries = entries) }
    }

    /** 只在当前输入片段上做前缀补全；词库本身不会进入生图请求。输入 `$` 时补全启用素材宏。 */
    fun suggestTags(value: String) {
        suggestionJob?.cancel()
        val prefix = tagPrefix(value)
        if (prefix.startsWith("$")) {
            val hits = macroSuggestions(prefix)
            mutable.update { it.copy(tagSuggestions = hits) }
            return
        }
        if (prefix.length < 2) {
            if (state.value.tagSuggestions.isNotEmpty()) {
                mutable.update { it.copy(tagSuggestions = emptyList()) }
            }
            return
        }
        suggestionJob = viewModelScope.launch {
            delay(160)
            val hits = runCatching { studioLibrary.suggestions(prefix, MAX_TAG_SUGGESTIONS) }
                .getOrDefault(emptyList())
            mutable.update { it.copy(tagSuggestions = hits) }
        }
    }

    private fun macroSuggestions(prefix: String): List<StudioLexiconEntryEntity> {
        val current = state.value
        val materials = current.materials.filter { it.enabled }.map { row ->
            MacroMaterial(
                id = row.id,
                kind = row.kind,
                name = row.name,
                aliases = row.aliases.split(',', '，', '|', '｜').map(String::trim).filter(String::isNotEmpty),
                description = row.description,
                trigger = row.trigger,
                parts = MaterialParts.decodeParts(row.partsJson)
            )
        }
        if (materials.isEmpty()) return emptyList()
        val characterRules = current.macroRules.filter { it.kind == MaterialParts.KIND_CHARACTER }
            .mapNotNull { row ->
                runCatching {
                    MaterialMacroRule(
                        row.name,
                        row.description,
                        ImageRecipeCodec.json.decodeFromString(ListSerializer(String.serializer()), row.targetPartsJson)
                    )
                }.getOrNull()
            }.ifEmpty { MaterialMacros.CHARACTER_RULES }
        val outfitRules = current.macroRules.filter { it.kind == MaterialParts.KIND_OUTFIT }
            .mapNotNull { row ->
                runCatching {
                    MaterialMacroRule(
                        row.name,
                        row.description,
                        ImageRecipeCodec.json.decodeFromString(ListSerializer(String.serializer()), row.targetPartsJson)
                    )
                }.getOrNull()
            }.ifEmpty { MaterialMacros.OUTFIT_RULES }
        return MaterialMacros.suggest(
            rawToken = prefix,
            materials = materials,
            characterRules = characterRules,
            outfitRules = outfitRules,
            limit = MAX_TAG_SUGGESTIONS
        ).mapIndexed { index, suggestion ->
            StudioLexiconEntryEntity(
                id = -(index.toLong() + 1L),
                packId = "macro",
                tag = suggestion.insertText,
                label = suggestion.subLabel.ifBlank { suggestion.label },
                category = suggestion.badge
            )
        }
    }

    fun insertTag(tag: String) {
        val clean = tag.trim()
        if (clean.isBlank()) return
        mutable.update {
            val current = it.promptOverride
            val boundary = maxOf(current.lastIndexOf(','), current.lastIndexOf('\n'))
            val base = current.substring(0, boundary + 1).trimEnd()
            val next = when {
                base.isBlank() -> clean
                base.endsWith(",") -> "$base $clean"
                else -> "$base, $clean"
            }
            it.copy(promptOverride = next, promptDirty = true, tagSuggestions = emptyList())
        }
    }

    private fun tagPrefix(value: String): String {
        val tail = value.substringAfterLast(',').substringAfterLast('\n').trim()
        return tail.takeLast(48).replace("%", "")
    }

    private fun appendPrompt(current: String, addition: String, separator: String): String {
        val extra = addition.trim()
        if (extra.isBlank()) return current
        val base = current.trimEnd()
        if (base.isBlank()) return extra
        val joiner = when {
            base.endsWith(",") -> " "
            base.endsWith("\n") -> ""
            else -> separator
        }
        return "$base$joiner$extra"
    }

    fun saveResult() = work {
        val s = state.value
        val result = s.result ?: return@work
        if (s.portrait) {
            val character = ImageRecipeCodec.decode(result.recipeJson)?.cast?.firstOrNull() ?: return@work
            val pending = importer.prepareFile(File(result.imagePath))
            val asset = importer.confirm(pending, character.name, purpose = ReaderImagePurpose.CHARACTER_REF, ownerBookId = s.bookId)
            repository.saveLook(s.bookId, character.copy(referenceIds = listOf(asset.id) + character.referenceIds.take(2)))
            val updated = repository.looks(s.bookId)
            adjustmentSnapshot = null
            mutable.update { it.copy(page = StudioPage.LOOK, panelReturn = null, portrait = false, adjustmentMode = false, looks = updated,
                lookDraft = visibleLook(updated, character.characterKey, s.progress)) }
        } else if (result.id == 0L || s.replaceIllustration != null) {
            val anchored = if (result.chapterIndex != null && result.charOffset == null && s.chapterBody.isNotBlank()) {
                result.copy(
                    charOffset = s.paragraphs.firstOrNull()?.start ?: 0,
                    createdAt = System.currentTimeMillis()
                )
            } else {
                result.copy(createdAt = System.currentTimeMillis())
            }
            val saved = illustrations.keepStudioCandidate(anchored, replace = s.replaceIllustration)
            adjustmentSnapshot = null
            mutable.update { it.copy(adjustmentMode = false,
                replaceIllustration = null,
                candidates = it.candidates.map { item -> if (item.imagePath == result.imagePath) saved else item }) }
            mutableResultSaved.emit(saved)
        }
    }
    fun openResult(result: IllustrationEntity) {
        val recipe = ImageRecipeCodec.decode(result.recipeJson)
        mutable.update { it.copy(page = StudioPage.GENERATE, panelReturn = it.page.takeIf { page -> page != StudioPage.GENERATE },
            candidates = listOf(result), selectedCandidate = 0, generationProgress = GenerationProgress(),
            recipe = recipe, sessionStyle = recipe?.style, selectedModelPresetId = recipe?.generationChannelPresetId,
            modelSelectionExplicit = recipe != null, source = result.sourceText.ifBlank { result.prompt }, chapterIndex = result.chapterIndex ?: it.progress,
            imagePurpose = recipe?.purpose ?: com.mozhi.reader.core.media.ImagePurpose.INLINE, nsfw = recipe?.nsfw ?: false,
            charOffset = result.charOffset, anchor = result.textAnchorJson, selectedCast = recipe?.cast?.map { c -> c.characterKey }.orEmpty(),
            portrait = false, count = 1, useReferences = recipe?.references?.isNotEmpty() == true,
            sizeIndex = when (recipe?.size) { "1024x1024" -> 1; "1536x1024", "1216x832" -> 2; else -> 0 },
            promptOverride = result.prompt, promptEditMode = PromptEditMode.EXACT, sceneDirection = "",
            inputImagePath = result.imagePath,
            promptChineseDraft = "",
            negativeOverride = recipe?.style?.negative.orEmpty(),
            promptDirty = false, negativeDirty = false, sceneDirty = false) }
    }
    fun adjust() {
        val s = state.value
        val source = s.result?.imagePath ?: s.candidates.getOrNull(s.selectedCandidate)?.imagePath
        if (!s.adjustmentMode) adjustmentSnapshot = s
        mutable.update { it.copy(inputImagePath = source ?: it.inputImagePath, imageToImage = false, adjustmentMode = true,
            candidates = emptyList(), generationProgress = GenerationProgress()) }
    }
    fun useResultAsStyle() = work {
        val s = state.value
        val result = s.result ?: return@work
        if (s.style.referenceIds.size >= 3) { mutable.update { it.copy(error = UiText.of(R.string.image_studio_reference_full)) }; return@work }
        val asset = importer.confirm(importer.prepareFile(File(result.imagePath)), s.title, purpose = ReaderImagePurpose.STYLE_REF, ownerBookId = s.bookId)
        repository.saveStyle(s.bookId, s.style.copy(referenceIds = s.style.referenceIds + asset.id))
    }
    fun useResultAsLook(key: String) = work {
        val s = state.value
        val person = s.people.firstOrNull { it.identity == key } ?: return@work
        val result = s.result ?: return@work
        val look = visibleLook(s.looks, key, s.chapterIndex) ?: repository.initialLook(person, s.chapterIndex)
        val asset = importer.confirm(importer.prepareFile(File(result.imagePath)), person.name, purpose = ReaderImagePurpose.CHARACTER_REF, ownerBookId = s.bookId)
        repository.saveLook(s.bookId, look.copy(referenceIds = listOf(asset.id) + look.referenceIds.take(2)))
    }
    fun useAsCover(path: String) = work {
        val asset = importer.confirm(importer.prepareFile(File(path)), state.value.title, purpose = ReaderImagePurpose.COVER)
        library.replaceBookCover(state.value.bookId, asset.filePath)
    }
    fun useAsAvatar(path: String, personaId: Long) = work {
        val asset = importer.confirm(importer.prepareFile(File(path)), state.value.title)
        val persona = database.personaDao().getPersona(personaId) ?: return@work
        database.personaDao().update(persona.copy(avatarPath = asset.filePath))
    }
    fun delete(result: IllustrationEntity) = work {
        illustrations.delete(result)
        mutable.update { it.copy(candidates = it.candidates.filterNot { item -> item.id == result.id && item.imagePath == result.imagePath },
            selectedCandidate = 0, selectedIllustrations = it.selectedIllustrations - result.id,
            workbenchDetail = it.workbenchDetail?.takeIf { open -> open.id != result.id },
            workbenchLightbox = it.workbenchLightbox?.takeIf { open -> open.id != result.id }) }
    }

    fun workbenchTab(value: WorkbenchTab) { mutable.update {
        it.copy(workbenchTab = value, workbenchDetail = null, workbenchLightbox = null,
            workbenchNotice = null, error = null)
    } }
    fun storageQuality(value: ImageStorageQuality) {
        viewModelScope.launch {
            storageSettings.update { it.copy(quality = value) }
            mutable.update { it.copy(storageNotice = UiText.Resource(R.string.image_studio_storage_quality_saved)) }
        }
    }
    fun storageWriteParameters(value: Boolean) {
        viewModelScope.launch {
            storageSettings.update { it.copy(writeParameters = value) }
            mutable.update { it.copy(storageNotice = UiText.Resource(
                if (value) R.string.image_studio_storage_params_on else R.string.image_studio_storage_params_off)) }
        }
    }
    fun clearStorageNotice() { mutable.update { it.copy(storageNotice = null) } }
    fun galleryQuery(value: String) { mutable.update { it.copy(galleryQuery = value.take(80)) } }
    fun galleryFilter(value: WorkbenchFilter) { mutable.update { it.copy(galleryFilter = value) } }
    fun gallerySort(value: WorkbenchSort) { mutable.update { it.copy(gallerySort = value) } }
    fun galleryChapter(value: Int?) { mutable.update { it.copy(galleryChapterFilter = value) } }
    fun galleryBackend(value: String?) { mutable.update { it.copy(galleryBackendFilter = value) } }

    fun openDetail(result: IllustrationEntity) {
        mutable.update { it.copy(workbenchDetail = result, workbenchLightbox = null,
            workbenchNotice = null, error = null) }
    }

    fun closeDetail() { mutable.update { it.copy(workbenchDetail = null) } }

    fun openLightbox(result: IllustrationEntity) {
        mutable.update { it.copy(workbenchLightbox = result, workbenchDetail = null, error = null) }
    }

    fun closeLightbox() { mutable.update { it.copy(workbenchLightbox = null) } }

    fun lightboxSelect(result: IllustrationEntity) {
        mutable.update { it.copy(workbenchLightbox = result) }
    }

    fun clearWorkbenchNotice() { mutable.update { it.copy(workbenchNotice = null) } }

    fun clearPresetNotice() { mutable.update { it.copy(presetNotice = null) } }

    /** 导出整包预设；返回 JSON 文本交给界面写进用户选的文件。 */
    suspend fun exportPresetBundle(): String = studioLibrary.exportPresetBundle()

    fun importPresetBundle(uri: Uri) = work {
        val summary = studioLibrary.importPresetBundle(uri)
        val notice = UiText.of(
            R.string.image_studio_preset_import_done,
            summary.materials, summary.lexiconPacks, summary.lexiconEntries,
            summary.styleTemplates, summary.prompts, summary.skipped
        )
        mutable.update { it.copy(presetNotice = notice) }
    }

    fun exportPresetDone() {
        mutable.update { it.copy(presetNotice = UiText.of(R.string.image_studio_preset_export_done)) }
    }

    fun exportPresetFailed(message: String) {
        mutable.update { it.copy(presetNotice = UiText.raw(message)) }
    }

    /** 安装一组内置预设；同名条目跳过，不覆盖用户改过的内容。 */
    fun installBuiltinPreset(packId: String) = work {
        val summary = studioLibrary.installBuiltinPreset(packId)
        val notice = if (summary.total == 0 && summary.skipped == 0) {
            UiText.of(R.string.image_studio_builtin_ready)
        } else {
            UiText.of(
                R.string.image_studio_builtin_installed,
                summary.channels, summary.materials, summary.styles, summary.skipped
            )
        }
        mutable.update { it.copy(presetNotice = notice) }
    }

    fun deleteDetail(result: IllustrationEntity) = work {
        try {
            illustrations.delete(result)
        } catch (error: Exception) {
            mutable.update { it.copy(error = UiText.of(R.string.image_studio_workbench_delete_failed)) }
            return@work
        }
        mutable.update {
            it.copy(workbenchDetail = null,
                workbenchLightbox = it.workbenchLightbox?.takeIf { open -> open.id != result.id },
                selectedIllustrations = it.selectedIllustrations - result.id,
                workbenchNotice = UiText.of(R.string.image_studio_workbench_delete_done, 1))
        }
    }

    fun toggleBatch() { mutable.update {
        if (it.batchMode) it.copy(batchMode = false, selectedIllustrations = emptySet())
        else it.copy(batchMode = true)
    } }

    fun toggleIllustrationSelection(id: Long) {
        if (id == 0L) return
        mutable.update {
            val selected = if (id in it.selectedIllustrations) it.selectedIllustrations - id else it.selectedIllustrations + id
            it.copy(batchMode = true, selectedIllustrations = selected)
        }
    }

    fun selectAllVisible() {
        val s = state.value
        val visible = StudioWorkbench.filterAndSort(s.gallery, s.galleryQuery, s.galleryFilter,
            s.gallerySort, s.galleryChapterFilter, s.galleryBackendFilter)
        mutable.update { it.copy(batchMode = true, selectedIllustrations = StudioWorkbench.selectAllVisible(visible)) }
    }

    fun clearSelection() { mutable.update { it.copy(selectedIllustrations = emptySet()) } }

    fun toggleFavorite(result: IllustrationEntity) = work {
        illustrations.setFavorite(result.id, !result.favorite)
        mutable.update { current ->
            current.copy(workbenchDetail = current.workbenchDetail?.let { open ->
                if (open.id == result.id) open.copy(favorite = !result.favorite) else open
            }, workbenchLightbox = current.workbenchLightbox?.let { open ->
                if (open.id == result.id) open.copy(favorite = !result.favorite) else open
            })
        }
    }

    fun deleteSelected() = work {
        val s = state.value
        val selected = s.gallery.filter { it.id in s.selectedIllustrations }
        if (selected.isEmpty()) return@work
        val removedIds = selected.mapTo(hashSetOf()) { it.id }
        var failed = 0
        selected.forEach { item ->
            runCatching { illustrations.delete(item) }.onFailure { failed++ }
        }
        mutable.update { it.copy(selectedIllustrations = emptySet(), batchMode = false,
            candidates = it.candidates.filterNot { candidate -> candidate.id in removedIds },
            workbenchDetail = it.workbenchDetail?.takeIf { open -> open.id !in removedIds },
            workbenchLightbox = it.workbenchLightbox?.takeIf { open -> open.id !in removedIds },
            error = if (failed > 0) UiText.of(R.string.image_studio_workbench_delete_partial, failed) else null,
            workbenchNotice = if (failed == 0) UiText.of(R.string.image_studio_workbench_delete_done, selected.size) else null) }
    }

    /**
     * 工作台存储清理。删除仍交给 [IllustrationRepository]，因此只会移除应用内原图和记录；
     * 清理全部也不会碰提示词、人物资料、队列记录或已导出的副本。
     */
    fun cleanupIllustrations(unfavoritedOnly: Boolean) = work {
        val s = state.value
        if (s.queueRunning) {
            mutable.update { it.copy(error = UiText.of(R.string.image_studio_workbench_cleanup_queue_running)) }
            return@work
        }
        val targets = StudioWorkbench.cleanupTargets(s.gallery, unfavoritedOnly, s.galleryReferencedIds)
        if (targets.isEmpty()) return@work
        val removedIds = targets.mapTo(hashSetOf()) { it.id }
        var failed = 0
        targets.forEach { item ->
            runCatching { illustrations.delete(item) }.onFailure { failed++ }
        }
        val removed = targets.size - failed
        mutable.update { current ->
            current.copy(
                selectedIllustrations = current.selectedIllustrations - removedIds,
                batchMode = current.batchMode && (current.selectedIllustrations - removedIds).isNotEmpty(),
                workbenchDetail = current.workbenchDetail?.takeIf { open -> open.id !in removedIds },
                workbenchLightbox = current.workbenchLightbox?.takeIf { open -> open.id !in removedIds },
                error = if (failed > 0) {
                    UiText.of(R.string.image_studio_workbench_cleanup_partial, failed)
                } else null,
                workbenchNotice = if (removed > 0) {
                    UiText.of(R.string.image_studio_workbench_cleanup_done, removed)
                } else null
            )
        }
    }

    fun planQueue(first: Int, last: Int) = work {
        val rows = queueService.prepare(state.value.bookId, first, last)
        mutable.update { it.copy(queuePreview = rows) }
    }
    fun removeQueuePreview(id: String) { mutable.update { it.copy(queuePreview = it.queuePreview.filterNot { row -> row.id == id }) } }
    fun updateQueueRecipe(id: String, recipe: ImageRecipe) { mutable.update { it.copy(queuePreview = it.queuePreview.map { row ->
        if (row.id == id) row.copy(recipeJson = recipe.encode()) else row }) } }
    fun startQueue() = work {
        val s = state.value
        if (s.queuePreview.isNotEmpty()) queueService.enqueue(s.queuePreview)
        mutable.update { it.copy(queuePreview = emptyList()) }
        queueService.start(s.bookId)
    }
    fun trialQueue() = work {
        val s = state.value
        if (s.queuePreview.isNotEmpty()) queueService.enqueue(s.queuePreview)
        mutable.update { it.copy(queuePreview = emptyList()) }
        queueService.start(s.bookId, trialLimit = IllustrationQueueGuardStore.DEFAULT_TRIAL_LIMIT)
    }
    fun resumeResetQueueGuard() = work {
        queueService.resetGuard(state.value.bookId)
        queueService.start(state.value.bookId)
    }
    fun pauseQueue() = queueService.pause(state.value.bookId)
    fun retry(row: IllustrationQueueEntity) = work { queueService.retry(row) }
    fun retryFailedQueue() = work { queueService.retryFailed(state.value.bookId) }
    fun removeQueue(row: IllustrationQueueEntity) = work { queueService.remove(row) }
    fun clearError() { mutable.update { it.copy(error = null) } }
    fun cancel() {
        val active = operation
        if (active != null) active.cancel() else mutable.update { it.copy(busy = false) }
    }

    private fun work(block: suspend () -> Unit) {
        if (state.value.busy) return
        operation = viewModelScope.launch {
            mutable.update { it.copy(busy = true, error = null) }
            try { block() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { mutable.update { it.copy(error = error.message?.let(UiText::raw) ?: UiText.of(R.string.image_studio_operation_failed)) } }
            finally { mutable.update { it.copy(busy = false) } }
        }
    }

    private companion object {
        const val MAX_MATERIAL_REFERENCES = 6
        const val MAX_TAG_SUGGESTIONS = 8
        const val ARCHIVE_SCAN_LIMIT = 20_000
    }
}
