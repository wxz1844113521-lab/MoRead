package com.mozhi.reader.core.illustrationv2.host

import android.content.Context
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.illustrationv2.*
import com.mozhi.reader.ai.media.*
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.ModelRole
import com.mozhi.reader.core.illustrationv2.GenerationSessionStore
import com.mozhi.reader.core.illustrationv2.IllustrationSessionRepository
import com.mozhi.reader.core.illustration.vision.*
import com.mozhi.reader.core.illustration.vision.StylePreset as ArtStylePreset
import com.mozhi.reader.core.library.ImageConsistencyRepository
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.library.effectiveLookForChapter
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.IllustrationExecutionSettingsStore
import com.mozhi.reader.core.media.MaterialParts
import com.mozhi.reader.core.retrieval.ReadingScope
import com.mozhi.reader.ai.director.*
import com.mozhi.reader.ai.lorebook.*
import com.mozhi.reader.core.director.DirectorPresetStore
import com.mozhi.reader.core.lorebook.LoreRepository
import kotlinx.serialization.json.JsonPrimitive
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NovelAiIllustrationRuntime @Inject constructor(
    @ApplicationContext private val context: Context,
    val library: LibraryRepository,
    private val consistency: ImageConsistencyRepository,
    internal val database: MoReadDatabase,
    internal val apiSettings: ImageApiSettingsStore,
    internal val clients: AiClientFactory,
    media: AiMediaGenerationService,
    internal val illustrations: IllustrationRepository,
    val promptResolver: com.mozhi.reader.ai.client.IllustrationPromptClientResolver =
        com.mozhi.reader.ai.client.IllustrationPromptClientResolver.forTesting(clients),
    internal val executionSettings: IllustrationExecutionSettingsStore = IllustrationExecutionSettingsStore.inMemory()
) {
    val lore = LoreRepository.privateStorage(context)
    val visionMemory = com.mozhi.reader.core.illustration.vision.VisionMemoryStore(
        File(context.filesDir, "nai-vision/vision-memory-v1.json"))
    val promptVariables = com.mozhi.reader.core.illustration.vision.PromptVariableStore(
        File(context.filesDir, "nai-vision/prompt-vars-v1.json"))
    val promptWeights = com.mozhi.reader.core.illustration.vision.PromptWeightStore(
        File(context.filesDir, "nai-vision/prompt-weights-v1.json"))
    val stylePresets = StylePresetStore(File(context.filesDir, "nai-vision/style-presets-v1.json"))
    val storyLooks = StoryLookStore(File(context.filesDir, "nai-vision/story-look-v1.json"))
    val characterCards = CharacterCardStore(File(context.filesDir, "nai-vision/character-cards-v1.json"))
    val storyLookUpdater = StoryLookAutoUpdater(
        storyLooks, File(context.filesDir, "nai-vision/story-look-cursor-v1.json"), clients)
    val chapterLedgers = ChapterLedgerStore(File(context.filesDir, "nai-vision/chapter-ledger-v1.json"))
    val directorPresets = DirectorPresetStore(File(context.filesDir, "nai-director"))
    val stDirectorPresets = com.mozhi.reader.core.director.StDirectorPresetStore(File(context.filesDir, "nai-director"))
    val sessions = IllustrationSessionRepository(GenerationSessionStore(File(context.filesDir, "nai-sessions/sessions-v2.json")))
    val gateway = NovelAiSessionGateway(clients, media, illustrations, VisualDirectorPlanner(clients, promptResolver))
    val analysisStore = com.mozhi.reader.core.characteranalysis.CharacterAnalysisStore(
        File(context.filesDir, "nai-analysis/character-analysis-v1.json"))
    val characterProfiles = com.mozhi.reader.core.illustrationv2.host.HostCharacterProfileGateway(library, database, characterCards)
    val characterAnalysis = com.mozhi.reader.core.characteranalysis.CharacterAutoAnalysisCoordinator(
        analysisStore,
        com.mozhi.reader.ai.characteranalysis.NovelAiCharacterAnalyzer(clients),
        characterProfiles,
        minRunIntervalMs = 60_000L,
        maxChaptersPerRun = 2
    )
    private val mutableNotices = MutableStateFlow<Map<String, String>>(emptyMap())
    val sessionNotices: StateFlow<Map<String, String>> = mutableNotices
    private val environment = SessionEnvironment { session ->
        try {
            val current = currentInput(session)
            mutableNotices.value = mutableNotices.value - session.id
            SessionValidity(current, current.bodyHash == session.input.bodyHash &&
                current.stableAnchor == session.input.stableAnchor)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            mutableNotices.value = mutableNotices.value + (session.id to (error.message ?: "此会话资料无法核对，请重新选择。"))
            SessionValidity(session.input.copy(configFingerprint = "invalid-current-source"), false)
        }
    }
    val service = IllustrationSessionService(sessions, gateway, environment)
    val adoptionRecovery = HostAdoptionRecovery(illustrations, sessions, service)

    suspend fun context(bookId: Long, chapterIndex: Int, fullChapterAuthorized: Boolean = false,
        includeSoftCharacters: Boolean = false, isNsfw: Boolean = false): HostChapterContext = withContext(Dispatchers.IO) {
        val book = library.getBook(bookId) ?: error("书籍不存在。")
        require(book.removedAt == 0L) { "书籍已移除。" }
        val scope = ReadingScope.upto(chapterIndex, Int.MAX_VALUE)
        require(scope.allowsChapter(chapterIndex)) { "章节不存在或超出范围。" }
        val chapter = library.getChapter(bookId, chapterIndex) ?: error("章节不存在。")
        val body = library.readChapterTextStrict(bookId, chapter)
        val looks = consistency.looks(bookId).filter { lookWithinScope(it, scope) }
        val appearanceTags = runCatching { analysisStore.load().appearanceTagsFor(bookId) }.getOrDefault(emptyMap())
        val characters = buildHostCharacters(bookId, chapterIndex, database.novelWorkbenchDao().characters(bookId),
            looks, scope, includeSoftCharacters, storyLooks, appearanceTags, isNsfw = isNsfw,
            characterCards = characterCards)
        val outfits = database.studioLibraryDao().observeMaterials(bookId).first().filter {
            it.enabled && it.kind == MaterialParts.KIND_OUTFIT
        }.map { outfit -> HostOutfit(outfit.id, outfit.name, listOf(outfit.description, outfit.positive,
            MaterialParts.joinPartsForState(outfit.kind, MaterialParts.decodeParts(outfit.partsJson), "intact"))
            .filter(String::isNotBlank).joinToString(", ")) }
        val schemes = apiSettings.presets.first().map { preset ->
            HostScheme(preset.id, preset.name, preset.profile.model, preset.profile.size,
                preset.profile.steps, preset.profile.sampler, preset.profile.scale)
        }
        val loreSnapshot = augmentedLore(bookId, lore.snapshot(bookId))
        val director = directorPresets.resolveCurrent(activeSchemeSupportsTags())
        HostChapterContext(chapter.title, body, scope.readableEnd(chapterIndex, body), characters, outfits, schemes,
            loreSnapshot.entries, loreSnapshot.warnings, director.name, buildList {
                if (characters.isEmpty()) add("当前没有已审核、已锁定且来源可核对的角色外貌，可先生成无人物场景。")
                if (schemes.isEmpty()) add("请先在设置中保存一个生图方案。")
                addAll(loreSnapshot.warnings)
            })
    }

    /** Re-loads soft candidates only when a selection references a character missing from the locked set. */
    internal suspend fun contextForSelections(bookId: Long, chapterIndex: Int, fullChapterAuthorized: Boolean,
        selections: List<HostCharacterSelection>, isNsfw: Boolean = false): HostChapterContext {
        val base = context(bookId, chapterIndex, fullChapterAuthorized, isNsfw = isNsfw)
        return if (selections.any { selection -> base.characters.none { it.key == selection.characterKey } })
            context(bookId, chapterIndex, fullChapterAuthorized, includeSoftCharacters = true, isNsfw = isNsfw) else base
    }

    suspend fun pickChapter(bookId: Long, chapterIndex: Int, limit: Int, fullChapterAuthorized: Boolean = false,
        beforeAnalysis: suspend () -> Unit = {}, afterAnalysis: suspend () -> Unit = {}): List<SelectedPassage> =
        withContext(Dispatchers.IO) {
            val chapterNsfw = ChapterNsfwRoutingSupport.resolveChapterNsfwForBook(this@NovelAiIllustrationRuntime, bookId, chapterIndex)
            pickChapterScenes(chapterIndex, limit, { context(bookId, chapterIndex, fullChapterAuthorized, isNsfw = chapterNsfw) },
                analyze = { messages ->
                    promptResolver.runWithContentFilterFallback(isNsfw = chapterNsfw, role = ModelRole.IMAGE_PROMPT) { chat ->
                        com.mozhi.reader.ai.client.ChatStreamSupport.chatStreamingWithRetry(
                            chat.client, messages, chat.options.copy(reasoning = null)
                        )
                    }.also { afterAnalysis() }
                }, beforeAnalyze = beforeAnalysis)
        }

    suspend fun snapshot(bookId: Long, chapterIndex: Int, passages: List<SelectedPassage>,
        selections: List<HostCharacterSelection>, schemeId: String, instruction: String = "",
        fullChapterAuthorized: Boolean = false): GenerationSessionInput =
        withContext(Dispatchers.IO) {
            val current = contextForSelections(bookId, chapterIndex, fullChapterAuthorized, selections)
            val loreSnapshot = augmentedLore(bookId, lore.snapshot(bookId))
            val verified = validateHostPassages(current.body, current.readableEnd, chapterIndex, passages)
            require(selections.map { it.characterKey }.distinct().size == selections.size) { "角色选择重复。" }
            require(current.schemes.any { it.id == schemeId }) {
                if (current.schemes.isEmpty()) "请先在设置中保存一个生图方案。" else "请选择已保存的生图方案。"
            }
            val scope = ReadingScope.upto(chapterIndex, Int.MAX_VALUE)
            val authorized = linkedMapOf(chapterIndex to current.readableEnd)
            val cast = selections.map { selection ->
                val character = current.characters.firstOrNull { it.key == selection.characterKey }
                    ?: error("角色已删除或取消审核，请重新绑定。")
                val look = character.appearances.firstOrNull { it.id == selection.appearanceId }
                    ?: error("所选外貌不可用，请重新绑定。")
                verifyLookEvidence(bookId, look, scope, authorized)
                val outfit = selection.outfitId?.let { id -> current.outfits.firstOrNull { it.id == id }
                    ?: error("所选服装已删除或停用，请重新绑定。") }
                val sourceChapter = (look.attributes.mapNotNull { it.chapterIndex }.maxOrNull() ?: look.sinceChapter).coerceAtLeast(0)
                val sourceEnd = look.attributes.filter { it.chapterIndex == sourceChapter }.mapNotNull { it.end }.maxOrNull() ?: 0
                if (sourceChapter !in authorized) {
                    require(library.getChapter(bookId, sourceChapter) != null) { "角色来源章节不存在。" }
                    authorized[sourceChapter] = sourceEnd
                }
                val card = characterCards.card(bookId, character.key)
                val splitActive = CharacterAppearanceSplitter.isSplitActive(card)
                val activeOutfit = outfit?.detail?.takeIf(String::isNotBlank) ?: consistency.wardrobeOutfitPrompt(bookId, chapterIndex, character.key, character.name, verified.joinToString("\n") { it.text }, current.chapterTitle)
                CharacterSnapshot(
                    character.key, character.name, look.natural.ifBlank { look.tags },
                    activeOutfit, sourceChapter, sourceEnd,
                    if (splitActive) card?.permanentAppearance.orEmpty().trim() else "", splitActive
                )
            }
            val style = consistency.style(bookId).copy(planningInstruction = "", conversionInstruction = "",
                legacySystemInstruction = "")
            val castLooks = selections.map { selection ->
                current.characters.first { it.key == selection.characterKey }.appearances.first { it.id == selection.appearanceId }
            }
            val resolved = clients.imageGeneration(schemeId)
            val settings = requireNotNull(resolved.settings) { "生图方案缺少有效配置。" }
            // 跟随生图模型能力解析导演类型：自然语言模型不再误用 Tag 导演。
            val director = directorPresets.resolveCurrent(resolved.client.capabilities.tags)
            val activeStyle = stylePresets.activeStyleForBook(bookId)
            val generation = stylePresetGenerationParameters(activeStyle, settings)
            val presetSize = stylePresetTargetSize(activeStyle, settings)
            val referencePlan = planReferences(resolved.client.capabilities, castLooks, style)
            val baseRecipe = ImageRecipe(style = style, cast = castLooks, references = referencePlan.references,
                referenceVersions = emptyMap(), taskInstruction = instruction, size = presetSize,
                generationChannelPresetId = schemeId, automaticRouting = false, generation = generation)
            val recipe = baseRecipe.copy(referenceVersions = consistency.referenceVersions(baseRecipe))
                .withHostSelections(selections)
            GenerationSessionInput(bookId, chapterIndex, verified.first().stableAnchor, verified,
                hostHash(current.body), authorized.keys.toSet(), authorized, cast,
                loreSnapshot, recipe, schemeId, gateway.configurationFingerprint(schemeId),
                fullChapterAuthorized, applyAmbientTriggerVariable(styleAwareDirectorSnapshot(director, activeStyle), promptVariables.forBook(bookId)))
        }

    /** 当前活跃生图方案是否吃 Danbooru tags；无方案或读取异常时回退 true（保持旧行为）。 */
    private suspend fun activeSchemeSupportsTags(): Boolean = try {
        val activeId = apiSettings.activePresetId.first()
        if (activeId == null) true else clients.imageGeneration(activeId).client.capabilities.tags
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        true
    }

    /**
     * 画风预设的画师串与风格负面词由本地确定性并入导演快照的 qualityPrefix / negativePrompt，
     * 单图导演、ST 多图与内置单次多镜三条链路都会直接带上，不再依赖文本模型转抄权重语法。
     */
    internal fun styleAwareDirectorSnapshot(
        director: com.mozhi.reader.ai.director.DirectorPreset,
        activeStyle: ArtStylePreset?
    ): DirectorPresetSnapshot {
        val snapshot = DirectorPresetSnapshot.from(director)
        if (activeStyle == null) return snapshot
        val stylePositive = composeStylePrompt(activeStyle)
        val styleNegative = composeStyleNegative(activeStyle)
        return snapshot.copy(
            qualityPrefix = if (stylePositive.isBlank()) snapshot.qualityPrefix
            else ImagePromptQuality.mergeUniqueTags(snapshot.qualityPrefix, stylePositive),
            negativePrompt = if (styleNegative.isBlank()) snapshot.negativePrompt
            else ImagePromptQuality.mergeUniqueTags(snapshot.negativePrompt, styleNegative)
        )
    }

    /** 解析并保存一份 ST 对话预设为「多图导演预设」（不调用任何模型，不执行 JS）。 */
    suspend fun importStDirectorPreset(source: String): com.mozhi.reader.ai.stpreset.StPresetDocument =
        importStDirectorPreset(com.mozhi.reader.ai.stpreset.StPresetTemplateEngine.parsePreset(source))

    /** 保存已解析的 ST 多图模板预设并立即启用。 */
    suspend fun importStDirectorPreset(document: com.mozhi.reader.ai.stpreset.StPresetDocument): com.mozhi.reader.ai.stpreset.StPresetDocument = withContext(Dispatchers.IO) {
        require(document.entries.isNotEmpty()) { "ST 预设没有条目。" }
        stDirectorPresets.savePreset(document)
        stDirectorPresets.setActivePreset(document.id)
        document
    }

    fun selectStDirectorPreset(id: String?) {
        stDirectorPresets.setActivePreset(id)
    }

    fun activeStDirectorPreset(): com.mozhi.reader.ai.stpreset.StPresetDocument? = stDirectorPresets.activePreset()

    /**
     * ST 多图导演整章流程：把已读范围正文、前文窗口、任务指令、命中设定集、角色/服装快照填入预设占位符，
     * 按 entries 顺序发出多条保留 role 的消息，解析 `<images>` 回复并把 `<regex>` 锚定到同章 UTF-16 坐标，
     * 生成 N 个待审核镜头（每个镜头沿用现有 审核→生成→采用 流程）。不校验审核指纹之外的任何自动重发。
     */
    suspend fun startStDirectorChapter(bookId: Long, chapterIndex: Int, selections: List<HostCharacterSelection>,
        schemeId: String, instruction: String = "", fullChapterAuthorized: Boolean = false,
        random: kotlin.random.Random = kotlin.random.Random.Default,
        flexibleAnchors: Boolean = false,
        policy: com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy? = null): GenerationSession =
        StDirectorHostSupport.startStDirectorChapter(
            this, bookId, chapterIndex, selections, schemeId, instruction,
            fullChapterAuthorized, random, flexibleAnchors, policy = policy
        )

    /**
     * 默认（未启用 ST 预设）单次流式多镜整章规划：单次 LLM 产出整章（超长章按 floor 拆分）多镜分镜，
     * 本地确定性编译提示词并锚定到章节坐标；返回 null 表示无可用镜头，调用方可回退到 pickChapter。
     */
    suspend fun startBuiltinMultiShotChapter(bookId: Long, chapterIndex: Int,
        selections: List<HostCharacterSelection>, schemeId: String, instruction: String = "",
        fullChapterAuthorized: Boolean = false, imageLimit: Int = 4,
        maxFloorChars: Int = ChapterFloorSplitter.DEFAULT_MAX_FLOOR_CHARS,
        previousChapterSummary: String = ""): GenerationSession? = withContext(Dispatchers.IO) {
        val chapterNsfw = ChapterNsfwRoutingSupport.resolveChapterNsfwForBook(this@NovelAiIllustrationRuntime, bookId, chapterIndex)
        val effectiveSchemeId = ChapterNsfwRoutingSupport.resolveChapterSchemeId(this@NovelAiIllustrationRuntime, schemeId, chapterNsfw)
        promptResolver.runWithContentFilterFallback(isNsfw = chapterNsfw, role = ModelRole.IMAGE_PROMPT) { chat ->
            BuiltinMultiShotChapterRunner.run(this@NovelAiIllustrationRuntime, chat, bookId, chapterIndex,
                selections, effectiveSchemeId, instruction, fullChapterAuthorized, imageLimit, maxFloorChars,
                previousChapterSummary, isNsfw = chapterNsfw)
        }
    }

    suspend fun create(input: GenerationSessionInput, groups: List<List<String>>,
        selections: List<HostCharacterSelection>, proposals: List<ProposedShot>? = null): GenerationSession {
        require(input.recipe.hostSelections() == selections) { "资料选择与审核输入不一致，请重新选择。" }
        val base = snapshot(input.bookId, input.chapterIndex, input.passages, selections,
            input.schemeId, input.recipe.taskInstruction, input.fullChapterAuthorized)
        val current = ChapterNsfwRoutingSupport.applyNsfwSnapshot(base, input.recipe.nsfw)
        require(sessionFingerprint(current) == sessionFingerprint(input)) { "正文或资料已变化，请重新核对。" }
        val chapter = library.getChapter(input.bookId, input.chapterIndex) ?: error("章节不存在。")
        val body = library.readChapterTextStrict(input.bookId, chapter)
        val readableEnd = input.authorizedEndOffsets[input.chapterIndex] ?: body.length
        val windows = groups.map { ids ->
            val first = input.passages.filter { it.id in ids }.minByOrNull { it.startOffset }?.startOffset ?: 0
            LoreMatcher.windowBefore(body, first, readableEnd)
        }
        return sessions.create(current, groups, proposals, windows)
    }

    /** Completed chapters = chapters before the furthest chapter the reader has entered. */
    suspend fun completedChapters(bookId: Long): Int = library.getBook(bookId)?.maxReachedChapterIndex ?: 0

    suspend fun activeNovelAiSchemeId(schemes: List<HostScheme>): String {
        val activeId = apiSettings.activePresetId.first()
        if (activeId == null || schemes.none { it.id == activeId }) {
            val message = if (schemes.isEmpty()) {
                "请先在设置中保存一个生图方案。"
            } else {
                "请先将已保存的生图方案设为当前生图方案。"
            }
            throw NoActiveImageSchemeException(message)
        }
        return activeId
    }

    /** 自动分析不再受 Wi-Fi 或移动网络类型限制。 */
    suspend fun lockedCharacterCount(bookId: Long): Int = withContext(Dispatchers.IO) {
        database.novelWorkbenchDao().characters(bookId).count { it.confirmed && it.appearanceLocked }
    }

    private fun stylePresetLoreEntry(style: ArtStylePreset, bookId: Long): LoreEntry {
        val positive = composeStylePrompt(style)
        val negative = composeStyleNegative(style)
        val content = buildList {
            positive.takeIf { it.isNotBlank() }?.let { add("画风：$it") }
            negative.takeIf { it.isNotBlank() }?.let { add("风格负面：$it") }
            style.effectivePixelSize()?.let { add("推荐尺寸：$it") }
        }.joinToString("\n").ifBlank { "画风预设：${style.name}" }
        return LoreEntry(
            id = StylePresetStore.loreEntryId(style.id),
            title = "画风预设·${style.name}",
            scope = LoreScope.BOOK,
            bookId = bookId,
            isConstant = true,
            enabled = true,
            order = 10,
            content = content,
            source = LoreSource.MANUAL,
            sourceMetadata = mapOf(
                "stylePresetId" to JsonPrimitive(style.id),
                "stylePresetName" to JsonPrimitive(style.name),
                "styleUpdatedAt" to JsonPrimitive(style.updatedAt)
            ),
            updatedAt = style.updatedAt
        )
    }

    /** Mirrors the active style preset into the lore snapshot; vision memories, variables and weights stay off. */
    internal fun augmentedLore(
        bookId: Long,
        base: LoreSnapshot
    ): LoreSnapshot {
        val style = stylePresets.activeStyleForBook(bookId) ?: return base
        val entries = listOf(stylePresetLoreEntry(style, bookId)) + base.entries
        return base.copy(entries = entries,
            fingerprint = base.fingerprint + "+style-${style.id}-${style.updatedAt}")
    }

    suspend fun updateStoryLooks(bookId: Long, chapterIndex: Int, force: Boolean = false): StoryLookUpdateResult =
        withContext(Dispatchers.IO) {
            runCatching {
                if (bookId <= 0L || chapterIndex < 0) {
                    return@runCatching StoryLookUpdateResult(skippedReason = StoryLookAutoUpdater.REASON_INVALID)
                }
                val chapters = (maxOf(0, chapterIndex - 3)..chapterIndex).mapNotNull { index ->
                    val chapter = library.getChapter(bookId, index) ?: return@mapNotNull null
                    val text = runCatching { library.readChapterTextStrict(bookId, chapter) }.getOrNull().orEmpty()
                    if (text.isBlank()) null else StoryLookChapterText(index, chapter.title, text)
                }
                val patches = storyLooks.patchesForBook(bookId)
                val characters = database.novelWorkbenchDao().characters(bookId).filter { it.name.isNotBlank() }
                    .map { StoryLookCharacterInput(it.characterKey, it.name, it.appearance, patches[it.characterKey]) }
                if (force) storyLookUpdater.updateNow(bookId, chapterIndex, chapters, characters)
                else storyLookUpdater.updateIfDue(bookId, chapterIndex, chapters, characters)
            }.getOrElse { StoryLookUpdateResult(error = it.message ?: it.javaClass.simpleName) }
        }

    suspend fun checkCharacterAnalysis(bookId: Long, networkAllowed: Boolean): com.mozhi.reader.core.characteranalysis.AutoAnalysisOutcome =
        characterAnalysis.onProgress(bookId, completedChapters(bookId), networkAllowed)

    suspend fun resumeCharacterAnalysis(bookId: Long, networkAllowed: Boolean): com.mozhi.reader.core.characteranalysis.AutoAnalysisOutcome =
        characterAnalysis.resumeAfterReview(bookId, networkAllowed)

    suspend fun classifyCharacterRoles(bookId: Long, chapterIndex: Int): Boolean =
        withContext(Dispatchers.IO) { characterAnalysis.classifyRoles(bookId, chapterIndex) }

    fun networkAllowsAutoAnalysis(): Boolean = true

    /** 本书局部重绘蒙版固定路径；存在即表示有可用蒙版。 */
    fun maskFile(bookId: Long): File = File(context.filesDir, "nai-vision/masks/mask-book$bookId.png")

    /**
     * 用真实运行数据组装六层规则预览（不调用付费模型、不修改任何配置）：
     * 画风、世界书（含变量解析与视觉记忆命中）、锁定角色 DNA、章节状态与权重都会实际进入预览文本。
     */
    suspend fun previewPromptLayers(bookId: Long, chapterIndex: Int): PromptLayerPreview = withContext(Dispatchers.IO) {
        val current = context(bookId, chapterIndex)
        val variables = promptVariables.forBook(bookId)
        val style = consistency.style(bookId)
        val activeStyle = stylePresets.activeStyleForBook(bookId)
        val weighted = com.mozhi.reader.core.illustration.vision.PromptWeightStore.render(promptWeights.forBook(bookId))
        val styleTags = listOf(style.tags, weighted).filter { it.isNotBlank() }.joinToString(", ")
        val styleText = styleTags.ifBlank { style.natural }
        val stylePresetText = activeStyle?.let { preset ->
            buildList {
                add("画风预设：${preset.name}")
                composeStylePrompt(preset).takeIf { it.isNotBlank() }?.let { add("画风正向：$it") }
                composeStyleNegative(preset).takeIf { it.isNotBlank() }?.let { add("画风负面：$it") }
                preset.effectivePixelSize()?.let { add("推荐尺寸：$it") }
            }.joinToString("\n")
        }.orEmpty()
        val loreText = current.lore
            .filterNot { StylePresetStore.isStyleLoreEntry(it.id) }
            .joinToString("\n") { entry ->
                "[${entry.title.ifBlank { entry.id }}] ${PromptVariables.resolve(entry.content, variables)}"
            }
        val loreEntryCount = current.lore.count { !StylePresetStore.isStyleLoreEntry(it.id) }
        val characterText = current.characters.joinToString("\n") { character ->
            val look = character.appearances.firstOrNull()
            "${character.name}: ${look?.natural?.ifBlank { look.tags }.orEmpty()}"
        }
        val chapterText = current.chapterTitle.ifBlank { "第 ${chapterIndex + 1} 章" }
        val layers = listOf(
            PromptLayerInput(PromptLayer.GLOBAL, "全局规则", "内置通用规则",
                "清晰主体、完整构图、正确人体结构；避免水印、文字与多余肢体。导演预设：${current.directorName.ifBlank { "默认" }}"),
            PromptLayerInput(PromptLayer.STYLE_PRESET, "画风预设",
                if (activeStyle == null) "本书画风与标签权重" else "本书画风、画风预设与标签权重",
                listOf(
                    stylePresetText,
                    styleText.takeIf { it.isNotBlank() }?.let { "正向：$it" }.orEmpty(),
                    style.negative.takeIf { it.isNotBlank() }?.let { "负面：$it" }.orEmpty()
                ).filter { it.isNotBlank() }.joinToString("\n").ifBlank { "（尚未设置画风标签）" }),
            PromptLayerInput(PromptLayer.BOOK_LORE, "本书世界书", "已启用条目 $loreEntryCount 条（含变量与视觉记忆）",
                loreText.ifBlank { "（当前章节未命中世界书或视觉记忆）" }),
            PromptLayerInput(PromptLayer.CHARACTER_DNA, "角色 DNA", "${chapterText}生效的锁定角色 ${current.characters.size} 位",
                characterText.ifBlank { "（当前时间线没有已锁定角色）" }),
            PromptLayerInput(PromptLayer.CHAPTER_STATE, "章节状态", chapterText,
                "章节正文 ${current.body.length} 字；地点、服装变化与剧情状态会在镜头分析时从本章原文冻结。"),
            PromptLayerInput(PromptLayer.SHOT_OVERRIDE, "单张插图覆盖", "镜头分析阶段写入",
                "（尚未选择镜头：姿势、表情、构图与临时覆盖在生成镜头时写入此层）")
        )
        PromptRuleEngine.compose(layers, variables)
    }

    suspend fun currentInput(session: GenerationSession): GenerationSessionInput {
        val base = snapshot(session.input.bookId, session.input.chapterIndex, session.input.passages,
            session.input.recipe.hostSelections(), session.input.schemeId, session.input.recipe.taskInstruction,
            session.input.fullChapterAuthorized)
        val fresh = ChapterNsfwRoutingSupport.applyNsfwSnapshot(base, session.input.recipe.nsfw)
        val rawLooks = consistency.looks(session.input.bookId)
        val stabilized = preserveSilentCharacterDrift(session.input, fresh, rawLooks, storyLooks)
        return com.mozhi.reader.ai.stpreset.StPresetDirector.carryStSnapshot(session.input, stabilized)
    }

    fun hostSelections(session: GenerationSession): List<HostCharacterSelection> = session.input.recipe.hostSelections()

    suspend fun refreshInput(sessionId: String, selections: List<HostCharacterSelection>, schemeId: String,
        instruction: String): GenerationSession {
        val session = sessions.get(sessionId)
        val fresh = snapshot(session.input.bookId, session.input.chapterIndex, session.input.passages, selections,
            schemeId, instruction)
        return sessions.replaceInput(sessionId,
            com.mozhi.reader.ai.stpreset.StPresetDirector.carryStSnapshot(session.input, fresh))
    }

    private fun lookWithinScope(look: LookSpec, scope: ReadingScope): Boolean = look.attributes.all {
        if (it.chapterIndex == null) look.source == "manual" else it.end != null && it.start != null &&
            it.start >= 0 && it.end > it.start && scope.allowsPosition(it.chapterIndex, it.end)
    } && (look.source == "manual" || look.attributes.isNotEmpty())

    private suspend fun verifyLookEvidence(bookId: Long, look: LookSpec, scope: ReadingScope,
        authorized: MutableMap<Int, Int>) {
        require(lookWithinScope(look, scope)) { "外貌来源缺少可核对坐标或超出目标章节时间线。" }
        look.attributes.filter { it.chapterIndex != null }.groupBy { it.chapterIndex!! }.forEach { (index, attributes) ->
            require(scope.allowsChapter(index))
            val chapter = library.getChapter(bookId, index) ?: error("外貌来源章节不存在。")
            val text = library.readChapterTextStrict(bookId, chapter)
            val readableEnd = scope.readableEnd(index, text)
            authorized[index] = readableEnd
            attributes.forEach { attribute ->
                val start = attribute.start ?: error("外貌来源缺少起点。")
                val end = attribute.end ?: error("外貌来源缺少终点。")
                require(end <= readableEnd && attribute.quote.isNotBlank() && text.substring(start, end) == attribute.quote) {
                    "外貌来源原文已变化，请重新审核资料。"
                }
            }
        }
    }
}
