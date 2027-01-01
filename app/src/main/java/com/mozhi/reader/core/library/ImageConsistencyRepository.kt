package com.mozhi.reader.core.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Matrix
import android.media.ExifInterface
import android.graphics.RectF
import com.mozhi.reader.ai.client.*
import com.mozhi.reader.ai.knowledge.*
import com.mozhi.reader.ai.media.*
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.*
import androidx.room.withTransaction
import com.mozhi.reader.core.datastore.ReaderSettingsRepository
import com.mozhi.reader.core.illustration.vision.DnaCharacter
import com.mozhi.reader.core.illustration.vision.planCharacterMerge
import com.mozhi.reader.core.illustration.vision.splitAliasTokens
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.MaterialMacros
import com.mozhi.reader.core.media.MacroMaterial
import com.mozhi.reader.core.media.MaterialMacroRule
import kotlinx.serialization.builtins.serializer
import com.mozhi.reader.core.media.MaterialParts
import com.mozhi.reader.core.media.PromptChannel
import com.mozhi.reader.core.media.PromptChannelContext
import com.mozhi.reader.core.media.PromptChannels
import com.mozhi.reader.core.media.usesNovelAiDialect
import com.mozhi.reader.core.retrieval.ReadingScope
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.Serializable
data class ImageBookContext(val book: BookEntity, val people: List<BookCharacter>, val looks: List<LookSpec>, val style: StyleSpec, val chapterIndex: Int)
@Serializable private data class AppearanceDraft(val natural: String = "", val tags: String = "", val attributes: List<LookAttribute> = emptyList())
@Singleton
class ImageConsistencyRepository @Inject constructor(
    private val database: MoReadDatabase,
    private val library: LibraryRepository,
    private val characters: BookCharactersRepository,
    private val settings: ReaderSettingsRepository,
    private val clients: AiClientFactory,
    private val imageApiSettings: ImageApiSettingsStore,
    private val promptComposer: ImagePromptComposer,
    @ApplicationContext private val context: Context
) {
    val dao get() = database.imageConsistencyDao()
    fun taskFilesDir(): File = File(context.filesDir, "image-tasks")
    private val vibeMutex = Mutex()
    private val json = ImageRecipeCodec.json
    private val creativePresets = ImageCreativePresets(database, imageApiSettings)
    suspend fun migrateCreativePresets() = creativePresets.migrateLegacy()
    suspend fun resolveStyle(bookId: Long, purpose: com.mozhi.reader.core.media.ImagePurpose, explicit: StyleSpec? = null) =
        creativePresets.resolveVisible(bookId, purpose, explicit, if (explicit == null) settings.settings.first().hiddenBuiltinStyleIds else emptySet())
    suspend fun saveStyleDefault(bookId: Long?, purpose: com.mozhi.reader.core.media.ImagePurpose, style: StyleSpec) = creativePresets.saveDefault(bookId, purpose, style)
    fun observeStyle(bookId: Long) = dao.observeStyle(bookId).map { decodeStyle(it) }
    fun observeLooks(bookId: Long) = dao.observeLooks(bookId).map { rows -> rows.mapNotNull(::decodeLook) }
    suspend fun style(bookId: Long) = decodeStyle(dao.style(bookId))
    suspend fun looks(bookId: Long) = dao.looks(bookId).mapNotNull(::decodeLook)
    suspend fun validateRecipe(bookId: Long, recipe: ImageRecipe, chapterIndex: Int?, authorizedScope: ReadingScope? = null) {
        library.getBook(bookId) ?: error("书籍不存在")
        // 阅读前预生成：不再以已读进度限制章节，只保证人物造型不早于/晚于目标章节时间线。
        val scope = authorizedScope ?: chapterIndex?.let { ReadingScope.upto(it, Int.MAX_VALUE) } ?: ReadingScope.WholeBook
        val boundary = minOf(chapterIndex ?: scope.maxChapterIndex, scope.maxChapterIndex)
        require(chapterIndex == null || scope.allowsChapter(chapterIndex)) { "当前章节不存在或超出范围" }
        require(recipe.cast.all { it.sinceChapter <= boundary }) { "配方含晚于目标章节的人物形象，请按章节时间线重新调整" }
    }
    suspend fun saveStyle(bookId: Long, style: StyleSpec) {
        validateImageStyle(style)
        dao.saveStyle(BookImageStyleEntity(bookId, json.encodeToString(style.copy(schemaVersion = 2))))
    }
    suspend fun saveTemplate(name: String, style: StyleSpec, id: String? = null) {
        validateImageStyle(style)
        val clean = name.trim()
        require(clean.isNotEmpty() && clean.length <= 80)
        require(dao.observeTemplates().first().none { it.id != id && it.name.equals(clean, ignoreCase = true) }) { "模板名称已存在" }
        dao.saveTemplate(ImageStyleTemplateEntity(id ?: UUID.randomUUID().toString(), clean, json.encodeToString(style.copy(schemaVersion = 2)), System.currentTimeMillis()))
    }
    suspend fun renameTemplate(id: String, name: String) {
        val template = dao.template(id) ?: return; saveTemplate(name, json.decodeFromString<StyleSpec>(template.specJson), id)
    }
    suspend fun saveLook(bookId: Long, look: LookSpec) {
        require(look.sinceChapter >= 0 && look.characterKey.isNotBlank() && look.referenceIds.size <= 3)
        require(look.natural.length <= 12_000 && look.tags.length <= 12_000)
        val existing = dao.looks(bookId).firstOrNull { it.characterKey == look.characterKey && it.sinceChapter == look.sinceChapter }
        val stable = look.copy(id = existing?.id ?: look.id)
        dao.saveLook(CharacterLookEntity(stable.id, bookId, stable.characterKey, stable.sinceChapter, json.encodeToString(stable)))
    }
    private fun decodeStyle(row: BookImageStyleEntity?) = row?.let { runCatching { json.decodeFromString<StyleSpec>(it.specJson) }.getOrNull() } ?: StyleSpec()
    private fun decodeLook(row: CharacterLookEntity) = runCatching { json.decodeFromString<LookSpec>(row.specJson) }.getOrNull()
    suspend fun bookContext(bookId: Long, chapterIndex: Int? = null): ImageBookContext {
        val book = library.getBook(bookId) ?: error("书籍不存在")
        val chapter = (chapterIndex ?: book.maxReachedChapterIndex).coerceIn(0, book.maxReachedChapterIndex.coerceAtLeast(0))
        val scope = ReadingScope.upto(chapter, Int.MAX_VALUE)
        val people = characters.observe(bookId).first().saved?.guide?.characters.orEmpty().mapNotNull { person ->
            val evidence = person.evidence.filter { scope.allowsPosition(it.chapterIndex, it.fact.end) }
            val attributes = person.attributes.filter { scope.allowsPosition(it.evidence.chapterIndex, it.evidence.fact.end) }
            if (evidence.isEmpty() && attributes.isEmpty() && person.manualDescription == null) null
            else person.copy(evidence = evidence, attributes = attributes, relationships = emptyList())
        }
        return ImageBookContext(book, people, looks(bookId), style(bookId), chapter)
    }
    fun initialLook(person: BookCharacter, chapterIndex: Int): LookSpec {
        val attributes = person.attributes.filter { it.kind == CharacterAttributeKind.APPEARANCE && it.evidence.chapterIndex <= chapterIndex }
            .map { LookAttribute("", it.value, it.evidence.chapterIndex, it.evidence.fact.start, it.evidence.fact.end, it.evidence.fact.quote) }
        return LookSpec(UUID.randomUUID().toString(), person.identity, person.name, sinceChapter = attributes.maxOfOrNull { it.chapterIndex ?: 0 } ?: 0,
            natural = attributes.joinToString("; ") { it.value }, attributes = attributes,
            source = if (attributes.isEmpty()) "manual" else "text")
    }
    suspend fun translateLook(look: LookSpec, subject: String = "appearance"): LookSpec {
        if (look.tags.isNotBlank() || look.natural.isBlank()) return look
        if (look.natural.none { it in '\u3400'..'\u9FFF' }) return look.copy(tags = look.natural)
        val attemptedTranslationModels = mutableSetOf<Pair<Long, String>>()
        for (role in listOf(ModelRole.IMAGE_PROMPT, ModelRole.CHEAP, ModelRole.CHAT)) {
            try {
                val model = clients.forRole(role)
                if (!attemptedTranslationModels.add(model.provider.id to model.modelName)) continue
                val result = model.client.chat(listOf(ChatMessage(ChatRole.SYSTEM,
                    "Translate this fixed $subject description into concise comma-separated English tags. Do not add or omit details. Output tags only."),
                    ChatMessage(ChatRole.USER, look.natural)), model.options.copy(reasoning = null))
                val tags = ImagePromptComposer.normalizeDanbooruTags(result)
                require(tags.isNotBlank() && tags.none { it in '\u3400'..'\u9FFF' })
                return look.copy(tags = tags)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { }
        }
        error("无法生成英文外貌标签，请配置生图提示词模型或手动填写 NovelAI 标签")
    }
    /** Explicit user action. Every extracted attribute must quote a readable source passage. */
    suspend fun extractLook(bookId: Long, current: LookSpec): LookSpec {
        val book = library.getBook(bookId)?.takeIf { it.removedAt == 0L } ?: error("书籍正文已移除")
        // 允许为未读章节提前建立角色视觉档案。
        val scope = ReadingScope.WholeBook
        val passages = linkedMapOf<Int, String>()
        var remaining = 20_000
        for (chapter in library.getChapters(bookId).sortedBy { it.chapterIndex }) {
            if (remaining <= 0) break
            val text = library.readChapterText(bookId, chapter)
            if (current.name !in text && current.characterKey !in text) continue
            // Bounded, literal paragraphs containing the name; no unread text reaches the model.
            val picked = text.lineSequence().filter { current.name in it || current.characterKey in it }.joinToString("\n").take(remaining)
            if (picked.isNotBlank()) { passages[chapter.chapterIndex] = picked; remaining -= picked.length }
        }
        require(passages.isNotEmpty()) { "书中没有找到这个人物的原文，请手动填写外貌" }
        val model = try { clients.forRole(ModelRole.CHEAP) } catch (_: Exception) { clients.forRole(ModelRole.CHAT) }
        val response = model.client.chat(listOf(ChatMessage(ChatRole.SYSTEM,
            "Extract ONLY explicit physical appearance of the named character. Return JSON {natural: concise description, tags: English comma-separated appearance tags, attributes:[{label,value,chapterIndex,quote}]}. " +
                "Each quote must be an exact verbatim substring of its supplied chapter. Do not infer ethnicity, age, clothing or colors. Omit unknown facts. Chapter indices are zero based."),
            ChatMessage(ChatRole.USER, "Character: ${current.name}\n${json.encodeToString(passages)}")), model.options.copy(reasoning = null))
        val clean = response.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val draft = json.decodeFromString<AppearanceDraft>(clean)
        val attributes = draft.attributes.map { attribute ->
            val index = attribute.chapterIndex ?: error("外貌依据缺少章节")
            require(attribute.quote.isNotBlank() && attribute.quote in passages[index].orEmpty()) { "外貌依据未通过原文核对" }
            val chapter = library.getChapter(bookId, index) ?: error("原文章节已变化")
            val text = library.readChapterText(bookId, chapter)
            val start = text.indexOf(attribute.quote)
            require(start >= 0)
            attribute.copy(start = start, end = start + attribute.quote.length)
        }
        require(attributes.isNotEmpty()) { "书中没有明确外貌描写，请手动填写或上传定妆图" }
        // Existing manual fields win; extracted evidence stays separately inspectable.
        val keepManual = current.source == "manual" && current.natural.isNotBlank()
        return current.copy(natural = if (keepManual) current.natural else attributes.joinToString("; ") { it.value },
            sinceChapter = maxOf(current.sinceChapter, attributes.maxOf { it.chapterIndex ?: 0 }),
            tags = if (keepManual) current.tags else draft.tags, attributes = attributes,
            source = if (keepManual) "manual" else "text")
    }
    private data class StudioMacroScope(
        val materials: List<MacroMaterial>,
        val characterRules: List<MaterialMacroRule>,
        val outfitRules: List<MaterialMacroRule>
    )
    private suspend fun loadStudioMacroScope(bookId: Long?): StudioMacroScope {
        val dao = database.studioLibraryDao()
        val rows = if (bookId != null) dao.observeMaterials(bookId).first() else dao.allMaterials()
        val macroMaterials = rows.filter { it.enabled }.map { row ->
            MacroMaterial(
                id = row.id, kind = row.kind, name = row.name,
                aliases = row.aliases.split(',', '，', '|', '｜').map(String::trim).filter(String::isNotEmpty),
                description = row.description, trigger = row.trigger,
                parts = MaterialParts.decodeParts(row.partsJson)
            )
        }
        val characterRules = dao.listMacroRules(MaterialParts.KIND_CHARACTER)
            .mapNotNull { row ->
                runCatching {
                    MaterialMacroRule(
                        row.name, row.description,
                        ImageRecipeCodec.json.decodeFromString(
                            kotlinx.serialization.builtins.ListSerializer(String.serializer()),
                            row.targetPartsJson
                        )
                    )
                }.getOrNull()
            }.ifEmpty { MaterialMacros.CHARACTER_RULES }
        val outfitRules = dao.listMacroRules(MaterialParts.KIND_OUTFIT)
            .mapNotNull { row ->
                runCatching {
                    MaterialMacroRule(
                        row.name, row.description,
                        ImageRecipeCodec.json.decodeFromString(
                            kotlinx.serialization.builtins.ListSerializer(String.serializer()),
                            row.targetPartsJson
                        )
                    )
                }.getOrNull()
            }.ifEmpty { MaterialMacros.OUTFIT_RULES }
        return StudioMacroScope(macroMaterials, characterRules, outfitRules)
    }
    private fun resolveShotMacros(shot: ShotSpec, scope: StudioMacroScope): ShotSpec {
        fun clean(raw: String): String {
            if ('$' !in raw) return raw
            val resolved = if (scope.materials.isNotEmpty()) MaterialMacros.resolve(raw, scope.materials, scope.characterRules, scope.outfitRules).text else raw
            return unresolvedMacroToken.replace(resolved, "")
                .replace(Regex(""",\s*,"""), ",").replace(Regex("""^\s*,\s*|\s*,\s*$"""), "").replace(Regex("""\s{2,}"""), " ").trim()
        }
        return shot.copy(count = clean(shot.count), action = clean(shot.action), wardrobe = clean(shot.wardrobe),
            setting = clean(shot.setting), composition = clean(shot.composition), lighting = clean(shot.lighting), mood = clean(shot.mood),
            characterSlots = shot.characterSlots.map { it.copy(appearanceDelta = clean(it.appearanceDelta),
                wardrobe = clean(it.wardrobe), pose = clean(it.pose), action = clean(it.action), expression = clean(it.expression)) })
    }
    /** Planner never sees saved looks or future character attributes. Only a shot is editable by the LLM. */
    suspend fun plan(bookId: Long, chapterIndex: Int?, source: String, castKeys: List<String>? = null,
        useReferences: Boolean = false, size: String? = null, styleOverride: StyleSpec? = null,
        generationPresetId: String? = null, purpose: com.mozhi.reader.core.media.ImagePurpose =
            com.mozhi.reader.core.media.ImagePurpose.INLINE, taskInstruction: String = "",
        useAdvancedRules: Boolean = false): ImageRecipe {
        val book = bookContext(bookId, chapterIndex)
        val client = if (generationPresetId.isNullOrBlank()) clients.imageGeneration() else clients.imageGeneration(generationPresetId)
        val imageSettingsSnapshot = client.settings ?: imageApiSettings.current()
        val isPixiv = PixivSearchPromptSupport.isPixivProvider(imageSettingsSnapshot.provider) || client.client.capabilities.pixivTagSearch
        val selectedStyle = if (isPixiv) PixivSearchPromptSupport.EMPTY_PIXIV_STYLE else creativePresets.resolve(bookId, purpose, styleOverride)
        // 素材宏与提示词通道默认旁路：仅在用户显式开启高级规则或文本包含 `$...$` 时展开。
        val applyMacros = shouldApplyLegacyMacros(source, useAdvancedRules)
        val macroScope = if (applyMacros) loadStudioMacroScope(bookId)
        else StudioMacroScope(emptyList(), MaterialMacros.CHARACTER_RULES, MaterialMacros.OUTFIT_RULES)
        val macroResult = if (applyMacros && macroScope.materials.isNotEmpty()) {
            MaterialMacros.resolve(source, macroScope.materials, macroScope.characterRules, macroScope.outfitRules)
        } else {
            com.mozhi.reader.core.media.MacroExpansion(source)
        }
        val expandedSource = macroResult.text
        val allowed = book.people.map { it.identity }.toSet()
        val fallbackCast = book.people.filter { person -> (listOf(person.name, person.identity) + person.aliases).any { it in expandedSource } }.map { it.identity }
        val namesJson = json.encodeToString(book.people.map { mapOf("id" to it.identity, "name" to it.name, "aliases" to it.aliases.joinToString(", ")) })
        val channels = if (useAdvancedRules) database.studioLibraryDao().listPromptChannels().map { row ->
            PromptChannel(row.id, row.name, row.kind, row.triggerMode, row.keywords, row.scanDepth,
                row.position, row.depth, row.role, row.sortOrder, row.content, row.enabled)
        } else emptyList()
        val activeCastNames = book.people.filter { it.identity in fallbackCast }.map { it.name }
        val placeholders = mapOf("book" to book.book.title, "chapter" to (chapterIndex?.let { (it + 1).toString() }.orEmpty()),
            "char" to (activeCastNames.firstOrNull() ?: book.people.firstOrNull()?.name.orEmpty()),
            "cast" to book.people.joinToString(", ") { it.name }, "user" to "读者",
            "scene" to expandedSource.take(4_000), "lastMessage" to expandedSource.take(4_000), "lastCharMessage" to expandedSource.take(4_000),
            "backend" to client.label, "format" to if (client.client.capabilities.tags) "tags" else "natural")
        val channelResult = if (useAdvancedRules && channels.isNotEmpty()) PromptChannels.render(channels, PromptChannelContext(
            recentText = expandedSource.take(4_000), placeholders = placeholders, materials = macroScope.materials,
            characterRules = macroScope.characterRules, outfitRules = macroScope.outfitRules,
            purpose = PromptChannelContext.PURPOSE_SCENE, preferTags = client.client.capabilities.tags,
            preferNovelAi = client.client.capabilities.tags && imageSettingsSnapshot.usesNovelAiDialect()
        )) else com.mozhi.reader.core.media.PromptChannelResult()
        val baseInstruction = plannerInstruction(custom = "", tags = client.client.capabilities.tags,
            prefix = channelResult.systemPrefix, suffix = channelResult.systemSuffix,
            schemeRules = selectedStyle.planningInstruction, perCharacter = true, pixivSearchMode = isPixiv)
        val adaptiveBudget = computeAdaptivePlannerBudget(
            overheadChars = baseInstruction.length + namesJson.length + channelResult.userPrefix.length + taskInstruction.length
        )
        var sourceWindow = windowPromptSource(expandedSource, adaptiveBudget)
        var plannerSource = sourceWindow.plannerInput
        var shot = ShotSpec(cast = fallbackCast, action = plannerSource)
        var plannedByModel = false
        var planningFailureReason = ""
        val attemptedPlannerModels = mutableSetOf<Pair<Long, String>>()
        for (role in listOf(ModelRole.IMAGE_PROMPT, ModelRole.CHEAP, ModelRole.CHAT)) {
            try {
                val chat = clients.forRole(role)
                if (!attemptedPlannerModels.add(chat.provider.id to chat.modelName)) continue
                if (expandedSource.length > adaptiveBudget) {
                    val chunks = splitPassageIntoChunks(expandedSource, adaptiveBudget)
                    if (chunks.size > 1) {
                        val beats = summarizeChunksToVisualBeats(chunks) { idx, total, chunk ->
                            chat.client.chat(listOf(
                                ChatMessage(ChatRole.SYSTEM, "Extract ONLY explicit visual facts (characters present, outfits, poses, actions, setting, props) from part $idx/$total in concise English."),
                                ChatMessage(ChatRole.USER, chunk)
                            ), chat.options.copy(reasoning = null))
                        }
                        if (beats.isNotBlank()) {
                            val covered = chunks.sumOf(String::length).coerceAtMost(expandedSource.length)
                            plannerSource = beats.take(adaptiveBudget)
                            sourceWindow = PromptSourceWindow(expandedSource.length, plannerSource, plannerSource.length,
                                covered, (expandedSource.length - covered).coerceAtLeast(0), chunks.size, true, covered < expandedSource.length)
                        }
                    }
                }
                val response = chat.client.chat(listOf(ChatMessage(ChatRole.SYSTEM, baseInstruction),
                    ChatMessage(ChatRole.USER, listOf(channelResult.userPrefix,
                        "Known cast: $namesJson\nScene: $plannerSource",
                        taskInstruction.takeIf(String::isNotBlank)?.let { "For this image only, override the specified details: $it" }.orEmpty())
                        .filter(String::isNotBlank).joinToString("\n\n"))), chat.options.copy(reasoning = null))
                shot = ShotParser.parse(response, allowed)
                plannedByModel = true
                break
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { planningFailureReason = "scene-planning-unavailable" }
        }
        if (!plannedByModel && taskInstruction.isNotBlank()) shot = shot.copy(action = "${shot.action}\nRequested change: $taskInstruction")
        shot = resolveShotMacros(shot, macroScope)
        val selected = (castKeys ?: shot.cast).filter { it in allowed }.distinct()
        val cast = selected.mapNotNull { key ->
            val existing = visibleLook(book.looks, key, book.chapterIndex)
            var look = existing ?: book.people.firstOrNull { it.identity == key }?.let { initialLook(it, book.chapterIndex) }
            if (look != null && client.client.capabilities.tags && !client.client.capabilities.multilingual) look = translateLook(look)
            if (look != null && look != existing && (look.natural.isNotBlank() || look.tags.isNotBlank())) saveLook(bookId, look)
            look
        }
        var style = selectedStyle
        if (client.client.capabilities.tags && !client.client.capabilities.multilingual && style.tags.isBlank() && style.natural.isNotBlank()) {
            style = style.copy(tags = translateLook(LookSpec("style", "style", "", natural = style.natural), "visual style").tags)
        }
        val refs = planReferences(client.client.capabilities, cast, style, useReferences)
        val planned = ImageRecipe(style = style, cast = cast, shot = shot.copy(cast = selected), references = refs.references,
            seed = if (client.client.capabilities.seed) style.seed ?: randomImageSeed() else null,
            size = size ?: style.size ?: client.client.defaultImageSize, backend = client.label, generation = style.generation,
            seedIsAutomatic = style.seed == null, promptDialectTags = client.client.capabilities.tags,
            generationChannelPresetId = generationPresetId, purpose = purpose,
            evidence = buildList {
                add(ImageGenerationEvidence(ImageEvidenceKind.Passage, "selected-text", source))
                add(ImageGenerationEvidence(ImageEvidenceKind.ModelShot, "planner", shot.text(),
                    if (plannedByModel) ImageEvidenceStatus.Applied else ImageEvidenceStatus.Unknown,
                    if (plannedByModel) "model-output" else "original-text-fallback"))
                add(ImageGenerationEvidence(ImageEvidenceKind.Style, style.sourceTemplateId ?: style.presetId, style.natural))
                add(ImageGenerationEvidence(ImageEvidenceKind.FixedPositive, style.sourceTemplateId ?: "preset", style.fixedPositive))
                add(ImageGenerationEvidence(ImageEvidenceKind.Negative, style.sourceTemplateId ?: "preset", style.negative))
                cast.forEach { add(ImageGenerationEvidence(ImageEvidenceKind.Character, it.id, it.natural,
                    reason = it.source)) }
                macroResult.resolved.forEach { add(ImageGenerationEvidence(ImageEvidenceKind.Macro, it, reason = "resolved")) }
                macroResult.unresolved.forEach { add(ImageGenerationEvidence(ImageEvidenceKind.Macro, it,
                    status = ImageEvidenceStatus.Skipped, reason = "unresolved")) }
                if (macroResult.resolved.isEmpty() && macroResult.unresolved.isEmpty()) add(ImageGenerationEvidence(
                    ImageEvidenceKind.Macro, "passage", status = ImageEvidenceStatus.Skipped, reason = "not-referenced"))
                channels.forEach { add(ImageGenerationEvidence(ImageEvidenceKind.Channel, it.name,
                    status = if (it.name in channelResult.matched) ImageEvidenceStatus.Applied else ImageEvidenceStatus.Skipped,
                    reason = if (!it.enabled) "disabled" else if (it.name in channelResult.matched) "matched"
                    else "condition-dialect-or-duplicate")) }
            },
            planStatus = if (plannedByModel) ImagePlanStatus.READY else ImagePlanStatus.DEGRADED_FALLBACK,
            planFailureReason = planningFailureReason,
            plannerInputLength = sourceWindow.plannerInputLength,
            plannerSourceCovered = sourceWindow.coveredChars,
            plannerSourceUncovered = sourceWindow.uncoveredChars,
            plannerSourceSegments = sourceWindow.paragraphCount,
            plannerSourceCompressed = sourceWindow.compressed,
            useAdvancedRules = useAdvancedRules
        )
        return WardrobeInlineArtBridge.applyToPlannedRecipe(database, settings, bookId, book.chapterIndex, source, planned, client.client.capabilities.tags)
    }
    internal suspend fun wardrobeOutfitPrompt(bookId: Long, chapterIndex: Int, key: String, name: String, source: String, title: String) = WardrobeInlineArtBridge.resolveOutfitPromptForSnapshot(database, settings, bookId, chapterIndex, key, name, source, title)
    companion object {
        /** Planner source budget; adapter/model context overhead is measured separately. */
        const val MAX_PLANNER_SOURCE_CHARS = 12_000
    }
    suspend fun request(recipe: ImageRecipe, client: ImageGenerationClient, bookId: Long? = null,
        planSettings: ImageApiSettings? = null, allowVibeTransfers: Boolean = true): ImageRequest {
        require(recipe.planStatus != ImagePlanStatus.DEGRADED_FALLBACK) {
            "场景整理失败，已阻止生图请求。请检查提示词模型配置后重新整理场景。"
        }
        val caps = client.capabilities
        require(recipe.cast.isEmpty() || (caps.maxCharacters > 0 && (recipe.cast.size <= caps.maxCharacters || !caps.perCharacterPrompt))) { "当前模型支持的出场人物数量不足，请减少出场人物" }
        val assembled = RecipeAssembler.assemble(recipe, caps)
        var prompt = assembled.prompt
        var characterPrompts = assembled.characterPrompts
        var negative = assembled.negative
        var macroResolved = false
        if (!recipe.exactRequest && ('$' in prompt || characterPrompts.any { '$' in it } || '$' in negative)) {
            val scope = loadStudioMacroScope(bookId)
            if (scope.materials.isNotEmpty()) {
                macroResolved = true
                prompt = MaterialMacros.resolve(prompt, scope.materials, scope.characterRules, scope.outfitRules).text
                characterPrompts = characterPrompts.map {
                    MaterialMacros.resolve(it, scope.materials, scope.characterRules, scope.outfitRules).text
                }
                negative = MaterialMacros.resolve(negative, scope.materials, scope.characterRules, scope.outfitRules).text
            }
        }
        val requiresEnglish = !caps.multilingual
        // 已关闭二次盲翻：不再对已组装的 prompt / 角色词 / 负向词逐段调用 promptComposer.compose()，
        // 避免破坏 NovelAI 权重语法（::）、词序并额外消耗多轮模型费用。残留汉字时直接明确拦截。
        val converted = false
        if (requiresEnglish) {
            ImageClientSupport.requireEnglishTags(prompt)
            ImageClientSupport.requireEnglishTags(negative, "负面提示词")
            characterPrompts.forEach { ImageClientSupport.requireEnglishTags(it, "人物提示词") }
        }
        require(!requiresEnglish || (listOf(prompt, negative) + characterPrompts).none(String::containsHan)) {
            "当前模型要求英文提示词，但最终请求中仍有中文；已停止发送且未做二次改写。请重新整理场景或手动编辑英文提示词后重试。"
        }
        requireImagePromptWithinBudget("主提示词", prompt, caps.maxPromptChars, caps.promptCharLimitsAreEstimates)
        requireImagePromptWithinBudget("负面提示词", negative, caps.maxNegativePromptChars, caps.promptCharLimitsAreEstimates)
        caps.maxCharacterPromptChars?.let { max -> characterPrompts.forEachIndexed { index, value ->
            requireImagePromptWithinBudget("人物 ${index + 1} 提示词", value, max, caps.promptCharLimitsAreEstimates)
        } }
        val characterNegatives = if (caps.perCharacterPrompt && characterPrompts.isNotEmpty() &&
            assembled.characterNegativePrompts.any { it.isNotBlank() }
        ) {
            assembled.characterNegativePrompts.map {
                if (requiresEnglish) ImageClientSupport.sanitizeEnglishTags(it, "人物负面提示词") else it
            }
        } else emptyList()
        val missingRefError = "参考图已移除，请重新选择参考图"
        val assets = settings.settings.first().imageLibrary.associateBy { it.id }
        val anchorStore = CharacterAnchorStore.forContext(context)
        val anchorRes = if (recipe.exactRequest) CharacterAnchorV2Support.resolveForExactRequest(bookId, recipe, caps, anchorStore, prompt)
            else CharacterAnchorResolver.applyToReferences(bookId, recipe, caps, anchorStore, prompt, wardrobeSwap = recipe.wardrobeSwap)
        val refs = anchorRes.references.mapNotNull { ref ->
            val path = anchorRes.anchorAssetPaths[ref.assetId] ?: assets[ref.assetId]?.filePath ?: error(missingRefError)
            val bytes = withContext(Dispatchers.IO) { runCatching { normalizedReference(File(path), caps.tags && ref.kind == ReferenceKind.CHARACTER) }.getOrNull() }
                ?: return@mapNotNull if (CharacterAnchorResolver.isAnchorAssetId(ref.assetId)) null else error(missingRefError)
            if (client is NovelAiImageClient && ref.kind == ReferenceKind.STYLE) encodeNovelAiStyleVibe(context, imageApiSettings, vibeMutex, recipe, ref, bytes, client) else ImageReferenceInput(ref, bytes)
        }
        val vibeTransfers = withContext(Dispatchers.IO) {
            val anchorVibe = anchorRes.vibeAnchor?.takeIf { allowVibeTransfers && caps.vibe }?.let { anchor ->
                runCatching { normalizedReference(anchor.file, precise = false) }.getOrNull()?.takeIf(ByteArray::isNotEmpty)?.let { listOf(VibeTransferInput(it, 1f, anchor.strength)) }
            }
            anchorVibe ?: loadBookVibeTransferInputs(context, bookId, recipe.copy(references = anchorRes.references), caps, assets.mapValues { it.value.filePath }, allowVibeTransfers)
        }
        return ImageRequest(prompt, characterPrompts, negative, refs, recipe.seed, recipe.size, generation = recipe.generation,
            characterCenters = assembled.characterCenters, vibeTransfers = vibeTransfers, characterNegativePrompts = characterNegatives,
            nsfw = recipe.nsfw, purpose = recipe.purpose,
            evidence = CharacterAnchorResolver.appendEvidence(requestEvidence(recipe, converted, assembled.prompt), anchorRes),
            preparation = PromptPreparationReport(sourceLength = recipe.evidence.firstOrNull { it.kind == ImageEvidenceKind.Passage }?.value?.length ?: 0,
                plannerInputLimit = MAX_PLANNER_SOURCE_CHARS,
                plannerInputLength = recipe.plannerInputLength,
                plannerSourceCovered = recipe.plannerSourceCovered,
                plannerSourceUncovered = recipe.plannerSourceUncovered,
                plannerSourceSegments = recipe.plannerSourceSegments,
                plannerSourceCompressed = recipe.plannerSourceCompressed,
                planStatus = recipe.planStatus,
                planFailureReason = recipe.planFailureReason,
                promptLength = prompt.length,
                promptLimit = caps.maxPromptChars,
                negativeLength = negative.length,
                negativeLimit = caps.maxNegativePromptChars,
                characterPromptLengths = characterPrompts.map(String::length),
                characterPromptLimit = caps.maxCharacterPromptChars,
                limitsAreEstimates = caps.promptCharLimitsAreEstimates,
                macroResolved = macroResolved,
                translatedToEnglish = converted,
                characterTrackSupported = caps.perCharacterPrompt || (
                    recipe.frozenCharacterPrompts.isNullOrEmpty() && characterPrompts.isEmpty() && recipe.cast.isEmpty() && recipe.evidence.none { it.source == "characterTrackSupported" && it.reason.contains("拍平") }
                ),
                referenceCount = refs.size
            ))
    }
    /** Content fingerprints bind queued requests to the exact reference files accepted by the user. */
    suspend fun referenceVersions(recipe: ImageRecipe): Map<String, String> = referenceVersionsForBook(recipe, null)
    internal suspend fun referenceVersionsForBook(recipe: ImageRecipe, bookId: Long?): Map<String, String> {
        val paths = settings.settings.first().imageLibrary.associate { it.id to it.filePath }
        return withContext(Dispatchers.IO) { CharacterAnchorV2Support.computeReferenceVersions(recipe, bookId, paths, CharacterAnchorStore.forContext(context)) }
    }
    /** Merges [sourceKey] into [targetKey]: target keeps aliases/appearance, source looks migrate, source row is removed. */
    suspend fun mergeCharacters(bookId: Long, sourceKey: String, targetKey: String): Boolean {
        if (sourceKey == targetKey) return false
        val workbenchDao = database.novelWorkbenchDao(); val rows = workbenchDao.characters(bookId)
        val source = rows.firstOrNull { it.characterKey == sourceKey } ?: return false
        val target = rows.firstOrNull { it.characterKey == targetKey } ?: return false
        val looks = dao.looks(bookId); val plan = planCharacterMerge(
            DnaCharacter(source.characterKey, source.name, splitAliasTokens(source.aliases), source.appearance, source.appearanceLocked),
            DnaCharacter(target.characterKey, target.name, splitAliasTokens(target.aliases), target.appearance, target.appearanceLocked))
        database.withTransaction {
            workbenchDao.saveCharacter(target.copy(aliases = plan.aliases.joinToString("，"), appearance = plan.appearance, updatedAt = System.currentTimeMillis(),
                appearanceLocked = plan.appearanceLocked, confirmed = target.confirmed || (plan.inheritedAppearance && plan.appearanceLocked)))
            val occupied = looks.filter { it.characterKey == targetKey }.mapTo(mutableSetOf()) { it.sinceChapter }
            looks.filter { it.characterKey == sourceKey }.forEach { row ->
                val moved = if (row.sinceChapter in occupied) null else decodeLook(row)?.copy(characterKey = targetKey, name = target.name)
                if (moved == null) dao.deleteLook(row.id)
                else { dao.saveLook(row.copy(characterKey = targetKey, specJson = json.encodeToString(moved))); occupied += row.sinceChapter }
            }
            workbenchDao.deleteCharacter(bookId, sourceKey)
        }
        return true
    }
}
