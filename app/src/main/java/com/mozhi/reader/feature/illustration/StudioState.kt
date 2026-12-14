package com.mozhi.reader.feature.illustration

import com.mozhi.reader.ai.knowledge.BookCharacter
import com.mozhi.reader.ai.media.*
import com.mozhi.reader.core.database.entity.*
import com.mozhi.reader.core.datastore.*
import com.mozhi.reader.core.library.*
import com.mozhi.reader.core.media.*
import com.mozhi.reader.core.i18n.UiText
import com.mozhi.reader.core.speech.SentenceSpan

enum class StudioPage {
    GALLERY, STYLE, STYLE_EDITOR, PEOPLE, LOOK, GENERATE, QUEUE, PROMPTS,
    MATERIAL_EDITOR, LEXICON, MACRO_RULES, PROMPT_CHANNELS, CUSTOM_LEXICON
}

/** 自定义词条的编辑草稿；空 id 表示新建。 */
data class CustomLexiconDraft(
    val id: Long = 0,
    val tag: String = "",
    val label: String = "",
    val aliases: String = "",
    val weight: Int = 0
)

data class StudioEntry(val page: StudioPage = StudioPage.GALLERY, val characterKey: String? = null,
    val source: String = "", val chapterIndex: Int? = null, val charOffset: Int? = null,
    val anchor: String = "", val purpose: ImagePurpose = ImagePurpose.INLINE, val illustration: IllustrationEntity? = null, val imagePath: String? = null, val readerSelection: Boolean = false,
    val editInline: Boolean = false)

data class StudioBookChoice(val id: Long, val title: String)

data class StudioState(
    val books: List<StudioBookChoice> = emptyList(),
    val bookId: Long = 0, val title: String = "", val progress: Int = 0,
    val page: StudioPage = StudioPage.GALLERY, val returnPage: StudioPage = StudioPage.GALLERY,
    val loading: Boolean = true, val busy: Boolean = false, val error: UiText? = null,
    val capabilities: ImageCapabilities = ImageCapabilities(), val backend: String = "", val billingSummary: String = "", val configured: Boolean = false,
    val apiPresets: List<ImageApiPreset> = emptyList(), val categoryModels: ImageCategoryModels = ImageCategoryModels(),
    val selectedModelPresetId: String? = null,
    val modelSelectionExplicit: Boolean = false, val sessionStyle: StyleSpec? = null,
    val people: List<BookCharacter> = emptyList(), val looks: List<LookSpec> = emptyList(),
    val style: StyleSpec = StyleSpec(), val styleDraft: StyleSpec = StyleSpec(), val lookDraft: LookSpec? = null,
    val styleTemplates: List<ImageStyleTemplateEntity> = emptyList(),
    val hiddenBuiltinStyleIds: Set<String> = emptySet(),
    val styleEditorDraft: StyleSpec = StyleSpec(presetId = "custom", natural = "", tags = ""),
    val styleEditorName: String = "", val styleEditorTemplateId: String? = null,
    val styleEditorReturn: StudioPage = StudioPage.STYLE, val stylePreviewOrigin: StudioPage? = null,
    /** 从画廊、形象页等打开的生成面板，关闭后回到这里，而不是退出整个插图工作室。 */
    val panelReturn: StudioPage? = null,
    /** Long-running generation can be tucked away while the reader remains interactive. */
    val generationPanelMinimized: Boolean = false,
    /** Editing a saved/result image keeps the previous result available as a back target. */
    val adjustmentMode: Boolean = false,
    /** Replace the existing reader occurrence only after a new result is explicitly accepted. */
    val replaceIllustration: IllustrationEntity? = null,
    val assets: List<ReaderImageAsset> = emptyList(), val gallery: List<IllustrationEntity> = emptyList(),
    val personas: List<PersonaEntity> = emptyList(),
    val source: String = "", val chapterIndex: Int = 0, val charOffset: Int? = null, val anchor: String = "",
    val inputImagePath: String? = null,
    val selectedCast: List<String> = emptyList(), val useReferences: Boolean = false,
    val count: Int = 1, val sizeIndex: Int = 0, val recipe: ImageRecipe? = null,
    val candidates: List<IllustrationEntity> = emptyList(), val selectedCandidate: Int = 0,
    val generatedCount: Int = 0, val portrait: Boolean = false, val promptOverride: String = "", val promptChineseDraft: String = "",
    val promptEditMode: PromptEditMode = PromptEditMode.SCENE,
    /** 场景微调只描述动作、服装、构图等画面事实，不关闭画风与人物组装。 */
    val sceneDirection: String = "",
    val editStrength: Float = 0.6f, val taskInstruction: String = "", val readerSelection: Boolean = false,
    val revisionAdvice: String = "", val imageToImage: Boolean = false, val zoomPath: String? = null,
    val imagePurpose: com.mozhi.reader.core.media.ImagePurpose = com.mozhi.reader.core.media.ImagePurpose.INLINE,
    val nsfw: Boolean = false,
    val generationProgress: GenerationProgress = GenerationProgress(),
    val negativeOverride: String = "", val promptDirty: Boolean = false, val negativeDirty: Boolean = false,
    val sceneDirty: Boolean = false,
    val regenerateConfirm: Boolean = false,
    val selectMode: StudioSelectMode = StudioSelectMode.CHARACTER,
    val chapterBody: String = "", val paragraphs: List<SentenceSpan> = emptyList(),
    val selectedParagraphs: Set<Int> = emptySet(),
    val promptLibrary: List<ImagePromptEntity> = emptyList(), val promptQuery: String = "",
    val promptFilter: String = "ALL", val promptDraft: ImagePromptEntity? = null,
    val queue: List<IllustrationQueueEntity> = emptyList(), val queuePreview: List<IllustrationQueueEntity> = emptyList(),
    val queueRunning: Boolean = false,
    val queueGuard: IllustrationQueueGuardState? = null,
    val interruptedTask: ImageStudioTaskCheckpoint? = null,
    val workbenchTab: WorkbenchTab = WorkbenchTab.WORKS,
    val storageSettings: ImageStorageSettings = ImageStorageSettings(),
    val storageNotice: UiText? = null,
    val materials: List<StudioMaterialEntity> = emptyList(),
    val materialQuery: String = "",
    /** ALL 或 StudioMaterialCategory 的 name。 */
    val materialCategory: String = "ALL",
    val materialDraft: StudioMaterialEntity? = null,
    val materialNotice: UiText? = null,
    /** 从当前章正文提取出的待导入档案；为空时不显示候选区。 */
    val archiveCandidates: List<MaterialArchiveExtractor.Archive> = emptyList(),
    val lexiconPacks: List<StudioLexiconPackEntity> = emptyList(),
    val lexiconQuery: String = "",
    val lexiconNotice: UiText? = null,
    val lexiconReturn: StudioPage = StudioPage.GALLERY,
    val tagSuggestions: List<StudioLexiconEntryEntity> = emptyList(),
    val macroRules: List<StudioMacroRuleEntity> = emptyList(),
    val macroDraft: StudioMacroRuleEntity? = null,
    val macroQuery: String = "",
    val promptChannels: List<StudioPromptChannelEntity> = emptyList(),
    val channelDraft: StudioPromptChannelEntity? = null,
    val channelQuery: String = "",
    val customEntries: List<StudioLexiconEntryEntity> = emptyList(),
    val customEntryDraft: CustomLexiconDraft? = null,
    val customEntryQuery: String = "",
    val libraryNotice: UiText? = null,
    /** 正在批量安装的内置词库分片名；空表示没有安装任务。 */
    val lexiconInstalling: String = "",
    val galleryQuery: String = "",
    val galleryFilter: WorkbenchFilter = WorkbenchFilter.ALL,
    val gallerySort: WorkbenchSort = WorkbenchSort.NEWEST,
    val galleryChapterFilter: Int? = null,
    val galleryBackendFilter: String? = null,
    /** 仍被正文、CG 或历史引用指向的图片；清理时永远跳过，避免误删正文插图。 */
    val galleryReferencedIds: Set<Long> = emptySet(),
    val batchMode: Boolean = false,
    val selectedIllustrations: Set<Long> = emptySet(),
    /** 工作台里打开的作品详情；只保存记录快照，打开生成面板时不会丢失。 */
    val workbenchDetail: IllustrationEntity? = null,
    /** 全屏灯箱里正在看的那张作品；与详情互斥，打开详情会先关灯箱。 */
    val workbenchLightbox: IllustrationEntity? = null,
    /** 清理、导出等操作的非错误反馈。 */
    val workbenchNotice: UiText? = null,
    /** 预设整包导出/导入的反馈；与作品页提示分开，避免切页时串台。 */
    val presetNotice: UiText? = null
) {
    val currentLooks: List<LookSpec> get() = selectedCast.mapNotNull { key ->
        visibleLook(looks, key, chapterIndex) ?: people.firstOrNull { it.identity == key }?.let {
            LookSpec("text-$key", key, it.name)
        }
    }
    val referencePlan get() = planReferences(capabilities, currentLooks, recipe?.style ?: sessionStyle ?: style, useReferences)
    val result get() = candidates.getOrNull(selectedCandidate)
    val duplicateStyleName get() = styleTemplates.any { it.id != styleEditorTemplateId && it.name.equals(styleEditorName.trim(), ignoreCase = true) }
    val hasStyleEditorContent get() = with(styleEditorDraft) { listOf(natural, tags, negative, fixedPositive, planningInstruction, conversionInstruction, legacySystemInstruction).any(String::isNotBlank) || referenceIds.isNotEmpty() || generation != null || size != null }
    val canSaveStyleEditor get() = styleEditorName.isNotBlank() && !duplicateStyleName && hasStyleEditorContent && !busy && !loading
    val canSaveMaterial get() = materialDraft?.let { draft ->
        draft.name.isNotBlank() &&
            (draft.positive.isNotBlank() || draft.negative.isNotBlank() ||
                draft.notes.isNotBlank() ||
                MaterialParts.decodeParts(draft.partsJson).isNotEmpty() ||
                StudioWorkbench.materialReferenceIds(draft.referenceIds).isNotEmpty())
    } == true && !busy && !loading
    val canSaveMacroDraft get() = macroDraft?.let { draft ->
        draft.name.isNotBlank() && draft.targetPartsJson.length > 2
    } == true && !busy
    val canSaveChannelDraft get() = channelDraft?.let { draft ->
        draft.name.isNotBlank() && draft.content.isNotBlank()
    } == true && !busy
    val canSaveCustomEntry get() = customEntryDraft?.let { it.tag.isNotBlank() } == true && !busy
    val hasManualPrompt get() = promptDirty || negativeDirty || sceneDirty
    val selectedSource get() = StudioSegmentSelection.assemble(chapterBody, paragraphs, selectedParagraphs)
    /** 生成面板是浮在页面上的弹层；这里是它下面应当继续显示的页面。 */
    val basePage: StudioPage get() = if (page == StudioPage.GENERATE) stylePreviewOrigin ?: panelReturn ?: StudioPage.GENERATE else page
}

