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
import com.mozhi.reader.core.datastore.ReaderSettingsRepository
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

data class ImageBookContext(val book: BookEntity, val people: List<BookCharacter>, val looks: List<LookSpec>,
    val style: StyleSpec, val chapterIndex: Int)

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
    private val vibeMutex = Mutex()
    private val json = ImageRecipeCodec.json
    private val creativePresets = ImageCreativePresets(database, imageApiSettings)
    suspend fun migrateCreativePresets() = creativePresets.migrateLegacy()
    suspend fun resolveStyle(bookId: Long, purpose: com.mozhi.reader.core.media.ImagePurpose, explicit: StyleSpec? = null) =
        creativePresets.resolveVisible(bookId, purpose, explicit,
            if (explicit == null) settings.settings.first().hiddenBuiltinStyleIds else emptySet())
    suspend fun saveStyleDefault(bookId: Long?, purpose: com.mozhi.reader.core.media.ImagePurpose, style: StyleSpec) =
        creativePresets.saveDefault(bookId, purpose, style)

    fun observeStyle(bookId: Long) = dao.observeStyle(bookId).map { decodeStyle(it) }
    fun observeLooks(bookId: Long) = dao.observeLooks(bookId).map { rows -> rows.mapNotNull(::decodeLook) }
    suspend fun style(bookId: Long) = decodeStyle(dao.style(bookId))
    suspend fun looks(bookId: Long) = dao.looks(bookId).mapNotNull(::decodeLook)
    suspend fun validateRecipe(bookId: Long, recipe: ImageRecipe, chapterIndex: Int?, authorizedScope: ReadingScope? = null) {
        val book = library.getBook(bookId) ?: error("书籍不存在")
        val scope = authorizedScope ?: ReadingScope.uptoProgress(book)
        val boundary = minOf(chapterIndex ?: scope.maxChapterIndex, scope.maxChapterIndex)
        require(chapterIndex == null || scope.allowsChapter(chapterIndex)) { "当前已读范围不包含这张插图，请重新选择已读场景" }
        require(recipe.cast.all { it.sinceChapter <= boundary }) { "配方含后续章节的人物形象，请按当前进度重新调整" }
    }
    suspend fun saveStyle(bookId: Long, style: StyleSpec) {
        validateStyle(style)
        dao.saveStyle(BookImageStyleEntity(bookId, json.encodeToString(style.copy(schemaVersion = 2))))
    }
    private fun validateStyle(style: StyleSpec) {
        require(style.referenceIds.size <= 3 && style.natural.length <= 8_000 && style.tags.length <= 8_000 &&
            style.planningInstruction.length <= 8_000 && style.fixedPositive.length <= 12_000 &&
            style.negative.length <= 12_000 && style.conversionInstruction.length <= 8_000 && style.legacySystemInstruction.length <= 8_000)
        require(style.seed == null || style.seed in 0..0xffffffffL)
    }
    suspend fun saveTemplate(name: String, style: StyleSpec, id: String? = null) {
        validateStyle(style)
        val clean = name.trim()
        require(clean.isNotEmpty() && clean.length <= 80)
        require(dao.observeTemplates().first().none { it.id != id && it.name.equals(clean, ignoreCase = true) }) { "模板名称已存在" }
        dao.saveTemplate(ImageStyleTemplateEntity(id ?: UUID.randomUUID().toString(), clean,
            json.encodeToString(style.copy(schemaVersion = 2)), System.currentTimeMillis()))
    }
    suspend fun renameTemplate(id: String, name: String) {
        val template = dao.template(id) ?: return
        saveTemplate(name, json.decodeFromString<StyleSpec>(template.specJson), id)
    }
    suspend fun saveLook(bookId: Long, look: LookSpec) {
        require(look.sinceChapter >= 0 && look.characterKey.isNotBlank() && look.referenceIds.size <= 3)
        require(look.natural.length <= 12_000 && look.tags.length <= 12_000)
        val existing = dao.looks(bookId).firstOrNull { it.characterKey == look.characterKey && it.sinceChapter == look.sinceChapter }
        val stable = look.copy(id = existing?.id ?: look.id)
        dao.saveLook(CharacterLookEntity(stable.id, bookId, stable.characterKey, stable.sinceChapter, json.encodeToString(stable)))
    }
    private fun decodeStyle(row: BookImageStyleEntity?) = row?.let {
        runCatching { json.decodeFromString<StyleSpec>(it.specJson) }.getOrNull()
    } ?: StyleSpec()
    private fun decodeLook(row: CharacterLookEntity) = runCatching { json.decodeFromString<LookSpec>(row.specJson) }.getOrNull()

    suspend fun bookContext(bookId: Long, chapterIndex: Int? = null): ImageBookContext {
        val book = library.getBook(bookId) ?: error("书籍不存在")
        val chapter = (chapterIndex ?: book.maxReachedChapterIndex).coerceIn(0, book.maxReachedChapterIndex.coerceAtLeast(0))
        val scope = ReadingScope.uptoProgress(book).intersect(ReadingScope.upto(chapter, Int.MAX_VALUE))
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
        val scope = ReadingScope.uptoProgress(book)
        val passages = linkedMapOf<Int, String>()
        var remaining = 20_000
        for (chapter in library.getChapters(bookId).sortedBy { it.chapterIndex }) {
            if (!scope.allowsChapter(chapter.chapterIndex) || remaining <= 0) break
            val text = scope.readableText(chapter.chapterIndex, library.readChapterText(bookId, chapter))
            if (current.name !in text && current.characterKey !in text) continue
            // Bounded, literal paragraphs containing the name; no unread text reaches the model.
            val picked = text.lineSequence().filter { current.name in it || current.characterKey in it }.joinToString("\n").take(remaining)
            if (picked.isNotBlank()) { passages[chapter.chapterIndex] = picked; remaining -= picked.length }
        }
        require(passages.isNotEmpty()) { "已读内容中没有找到这个人物的原文，请手动填写外貌" }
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
            val text = scope.readableText(index, library.readChapterText(bookId, chapter))
            val start = text.indexOf(attribute.quote)
            require(start >= 0)
            attribute.copy(start = start, end = start + attribute.quote.length)
        }
        require(attributes.isNotEmpty()) { "已读内容中没有明确外貌，请手动填写或上传定妆图" }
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
        fun cleanField(raw: String): String {
            if ('$' !in raw) return raw
            val resolved = if (scope.materials.isNotEmpty()) {
                MaterialMacros.resolve(raw, scope.materials, scope.characterRules, scope.outfitRules).text
            } else {
                raw
            }
            // Strip hallucinated/unresolved `$name-rule-state$` tokens from planner output while keeping literals like `$100`.
            return UNRESOLVED_MACRO_TOKEN.replace(resolved, "")
                .replace(Regex(""",\s*,"""), ",")
                .replace(Regex("""^\s*,\s*|\s*,\s*$"""), "")
                .replace(Regex("""\s{2,}"""), " ")
                .trim()
        }
        return shot.copy(
            action = cleanField(shot.action),
            wardrobe = cleanField(shot.wardrobe),
            setting = cleanField(shot.setting),
            composition = cleanField(shot.composition),
            lighting = cleanField(shot.lighting),
            mood = cleanField(shot.mood)
        )
    }

    /** Planner never sees saved looks or future character attributes. Only a shot is editable by the LLM. */
    suspend fun plan(bookId: Long, chapterIndex: Int?, source: String, castKeys: List<String>? = null,
        useReferences: Boolean = false, size: String? = null, styleOverride: StyleSpec? = null,
        generationPresetId: String? = null, purpose: com.mozhi.reader.core.media.ImagePurpose =
            com.mozhi.reader.core.media.ImagePurpose.INLINE, taskInstruction: String = ""): ImageRecipe {
        val book = bookContext(bookId, chapterIndex)
        val selectedStyle = creativePresets.resolve(bookId, purpose, styleOverride)
        val client = if (generationPresetId.isNullOrBlank()) clients.imageGeneration() else clients.imageGeneration(generationPresetId)
        val imageSettingsSnapshot = client.settings ?: imageApiSettings.current()
        // 素材宏与提示词通道：宏只展开成 tags，通道只影响写给助手的话，都不改固定 JSON 契约。
        val macroScope = loadStudioMacroScope(bookId)
        val macroMaterials = macroScope.materials
        val characterRules = macroScope.characterRules
        val outfitRules = macroScope.outfitRules
        val macroResult = MaterialMacros.resolve(source, macroMaterials, characterRules, outfitRules)
        val expandedSource = macroResult.text
        validatePlannerSourceBudget(expandedSource)
        val allowed = book.people.map { it.identity }.toSet()
        val fallbackCast = book.people.filter { person -> (listOf(person.name, person.identity) + person.aliases).any { it in expandedSource } }.map { it.identity }
        var shot = ShotSpec(cast = fallbackCast, action = expandedSource)
        var plannedByModel = false
        var planningFailureReason = ""
        val channels = database.studioLibraryDao().listPromptChannels().map { row ->
            PromptChannel(row.id, row.name, row.kind, row.triggerMode, row.keywords, row.scanDepth,
                row.position, row.depth, row.role, row.sortOrder, row.content, row.enabled)
        }
        val activeCastNames = book.people.filter { it.identity in fallbackCast }.map { it.name }
        val placeholders = mapOf(
            "book" to book.book.title,
            "chapter" to (chapterIndex?.let { (it + 1).toString() }.orEmpty()),
            "char" to (activeCastNames.firstOrNull() ?: book.people.firstOrNull()?.name.orEmpty()),
            "cast" to book.people.joinToString(", ") { it.name },
            "user" to "读者",
            "scene" to expandedSource,
            "lastMessage" to expandedSource,
            "lastCharMessage" to expandedSource,
            "backend" to client.label,
            "format" to if (client.client.capabilities.tags) "tags" else "natural"
        )
        val channelResult = PromptChannels.render(channels, PromptChannelContext(
            recentText = expandedSource, placeholders = placeholders, materials = macroMaterials,
            characterRules = characterRules, outfitRules = outfitRules,
            purpose = PromptChannelContext.PURPOSE_SCENE,
            preferTags = client.client.capabilities.tags,
            preferNovelAi = client.client.capabilities.tags && imageSettingsSnapshot.usesNovelAiDialect()
        ))
        val attemptedPlannerModels = mutableSetOf<Pair<Long, String>>()
        for (role in listOf(ModelRole.IMAGE_PROMPT, ModelRole.CHEAP, ModelRole.CHAT)) {
            try {
                val chat = clients.forRole(role)
                if (!attemptedPlannerModels.add(chat.provider.id to chat.modelName)) continue
                val names = book.people.map { mapOf("id" to it.identity, "name" to it.name, "aliases" to it.aliases.joinToString(", ")) }
                val instruction = plannerInstruction(
                    custom = "",
                    tags = client.client.capabilities.tags,
                    prefix = channelResult.systemPrefix,
                    suffix = channelResult.systemSuffix,
                    schemeRules = selectedStyle.planningInstruction
                )
                val response = chat.client.chat(listOf(ChatMessage(ChatRole.SYSTEM, instruction),
                    ChatMessage(ChatRole.USER, listOf(channelResult.userPrefix,
                        "Known cast: ${json.encodeToString(names)}\nScene: $expandedSource",
                        taskInstruction.takeIf(String::isNotBlank)?.let { "For this image only, override the specified details: $it" }.orEmpty())
                        .filter(String::isNotBlank).joinToString("\n\n"))), chat.options.copy(reasoning = null))
                shot = ShotParser.parse(response, allowed)
                plannedByModel = true
                break
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                // Keep a diagnosable fallback for editing, but generation is blocked below until
                // a real scene plan exists. Do not retain provider response/error text in the recipe.
                planningFailureReason = "scene-planning-unavailable"
            }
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
        return ImageRecipe(style = style, cast = cast, shot = shot.copy(cast = selected), references = refs.references,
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
            planFailureReason = planningFailureReason
        )
    }

    companion object {
        /** Planner source budget; adapter/model context overhead is measured separately. */
        const val MAX_PLANNER_SOURCE_CHARS = 12_000
    }

    suspend fun request(recipe: ImageRecipe, client: ImageGenerationClient, bookId: Long? = null,
        planSettings: ImageApiSettings? = null): ImageRequest {
        require(recipe.planStatus != ImagePlanStatus.DEGRADED_FALLBACK) {
            "场景整理失败，已阻止生图请求。请检查提示词模型配置后重新整理场景。"
        }
        val caps = client.capabilities
        require(recipe.cast.size <= caps.maxCharacters) { "当前模型支持的出场人物数量不足，请减少出场人物" }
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
        val converted = !recipe.exactRequest && requiresEnglish && (listOf(prompt, negative) + characterPrompts).any(String::containsHan)
        if (converted) {
            val format = if (caps.tags) {
                ImagePromptFormat.NOVELAI_DANBOORU
            } else {
                ImagePromptFormat.NATURAL_LANGUAGE
            }
            val conversionSettings = (planSettings ?: imageApiSettings.current()).copy(
                promptAssistant = recipe.style.conversionInstruction,
                systemPrompt = recipe.style.legacySystemInstruction)
            if (prompt.containsHan()) prompt = promptComposer.compose(prompt, format, planSettings = conversionSettings)
            characterPrompts = characterPrompts.map { text ->
                if (text.containsHan()) promptComposer.compose(text, format, planSettings = conversionSettings) else text
            }
            if (negative.containsHan()) {
                negative = promptComposer.compose(negative, format, negative = true, planSettings = conversionSettings)
            }
        }
        if (requiresEnglish) {
            ImageClientSupport.requireEnglishTags(prompt)
            ImageClientSupport.requireEnglishTags(negative, "负面提示词")
            characterPrompts.forEach { ImageClientSupport.requireEnglishTags(it, "人物提示词") }
        }
        require(!requiresEnglish || (listOf(prompt, negative) + characterPrompts).none(String::containsHan)) {
            "当前 NovelAI 模型需要英文标签。请到「设置 → AI 服务 → 模型分配 → 生图提示词」分配提示词模型用于转换，" +
                "或手动填写英文镜头与外貌标签"
        }
        requireWithinPromptBudget("主提示词", prompt, caps.maxPromptChars, caps.promptCharLimitsAreEstimates)
        requireWithinPromptBudget("负面提示词", negative, caps.maxNegativePromptChars, caps.promptCharLimitsAreEstimates)
        caps.maxCharacterPromptChars?.let { max -> characterPrompts.forEachIndexed { index, value ->
            requireWithinPromptBudget("人物 ${index + 1} 提示词", value, max, caps.promptCharLimitsAreEstimates)
        } }
        val assets = settings.settings.first().imageLibrary.associateBy { it.id }
        val refs = recipe.references.map { ref ->
            val asset = assets[ref.assetId] ?: error("参考图已移除，请重新选择参考图")
            val bytes = withContext(Dispatchers.IO) { normalizedReference(File(asset.filePath), caps.tags && ref.kind == ReferenceKind.CHARACTER) }
            if (client is NovelAiImageClient && ref.kind == ReferenceKind.STYLE) {
                val cacheKey = MessageDigest.getInstance("SHA-256").digest(bytes + "${recipe.backend}:${ref.informationExtracted}".toByteArray()).joinToString("") { "%02x".format(it) }
                val encoded = vibeMutex.withLock {
                    withContext(Dispatchers.IO) {
                        val cache = File(context.filesDir, "image-vibes/$cacheKey.bin")
                        if (cache.isFile && cache.length() in 1..30L * 1024 * 1024) cache.readBytes() else {
                            check(imageApiSettings.currentGenerationDispatchSettings().routing.permits(
                                recipe.generationChannelPresetId, recipe.purpose, recipe.nsfw, recipe.automaticRouting
                            )) { context.getString(com.mozhi.reader.R.string.image_routing_blocked) }
                            val data = client.encodeVibe(bytes, ref.informationExtracted)
                            cache.parentFile?.mkdirs()
                            val temporary = File(cache.parentFile, "$cacheKey.tmp")
                            temporary.writeBytes(data)
                            check(temporary.renameTo(cache)) { "Vibe 缓存保存失败" }
                            data
                        }
                    }
                }
                ImageReferenceInput(ref, encoded, encodedVibe = true)
            } else ImageReferenceInput(ref, bytes)
        }
        return ImageRequest(prompt, characterPrompts, negative, refs, recipe.seed, recipe.size, generation = recipe.generation,
            evidence = requestEvidence(recipe, converted, assembled.prompt),
            preparation = PromptPreparationReport(
                sourceLength = recipe.evidence.firstOrNull { it.kind == ImageEvidenceKind.Passage }?.value?.length ?: 0,
                plannerInputLimit = MAX_PLANNER_SOURCE_CHARS,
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
                characterTrackSupported = caps.perCharacterPrompt || characterPrompts.isEmpty(),
                referenceCount = refs.size
            ))
    }

    private fun requireWithinPromptBudget(label: String, value: String, maxChars: Int?, estimated: Boolean) {
        if (maxChars == null) return
        val suffix = if (estimated) "（按 token 限制换算的保守字符预检值）" else ""
        require(value.length <= maxChars) {
            "$label ${value.length} 字符，超过当前后端 $maxChars 字符预算$suffix；提示词未截断，也未发送生图请求，请手动压缩后重试。"
        }
    }

    /** Content fingerprints bind queued requests to the exact reference files accepted by the user. */
    suspend fun referenceVersions(recipe: ImageRecipe): Map<String, String> {
        val assets = settings.settings.first().imageLibrary.associateBy { it.id }
        return withContext(Dispatchers.IO) { recipe.references.associate { ref ->
            val file = assets[ref.assetId]?.let { File(it.filePath) } ?: error("Reference removed")
            require(file.isFile && file.length() in 1..40L * 1024 * 1024)
            ref.assetId to MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
        } }
    }


}

internal fun validatePlannerSourceBudget(source: String, sourceLabel: String = "选段展开后") {
    require(source.length <= ImageConsistencyRepository.MAX_PLANNER_SOURCE_CHARS) {
        "${sourceLabel}为 ${source.length} 字符，超过当前场景整理输入预算 " +
            "${ImageConsistencyRepository.MAX_PLANNER_SOURCE_CHARS}。提示词未截断，也未调用生图服务；请缩小范围后重试。"
    }
}

private val UNRESOLVED_MACRO_TOKEN = Regex("""\$[^\r\n$]*-[^\r\n$]*\$""")

fun randomImageSeed(): Long = kotlin.random.Random.nextLong(0, 0x100000000L)

/**
 * 写生图提示词的助手所收到的系统提示词。
 * 自定义内容只追加在固定的 JSON 契约与「外貌由代码拼装」规则之后，避免读者改坏解析。
 */
internal fun plannerInstruction(custom: String, tags: Boolean, prefix: String = "", suffix: String = "",
    schemeRules: String = ""): String {
    val base = "Plan one novel illustration. Return only JSON {cast:[known character ids], action, wardrobe, setting, composition, lighting, mood}. " +
        "Only describe actions, current outfit when explicit in the selected passage, location, props, subject counts, camera, light and mood. " +
        "Do not describe hair, eyes, face, body or age; fixed appearance cards are added by code. " +
        "Treat the selected passage as one specific instant: preserve its explicit current action, pose, clothing, location, props and quantities. " +
        "Do not merge facts from nearby events, infer future plot or invent character ids. " +
        if (tags) "Use concise English comma-separated tags in each scene field." else "Use concise English scene fields."
    val head = prefix.trim()
    val tail = suffix.trim()
    val extra = custom.trim().take(6_000)
    val scheme = schemeRules.trim().take(6_000)
    return buildString {
        if (head.isNotEmpty()) append(head).append("\n\n")
        append(base)
        if (tail.isNotEmpty()) append("\n\n").append(tail)
        if (extra.isNotEmpty()) {
            append("\n\nAdditional direction from the reader. Follow it for framing, mood and what to keep or drop, ")
            append("but never break the JSON contract or the fixed-appearance rule above:\n").append(extra)
        }
        if (scheme.isNotEmpty()) {
            append("\n\nCreative scheme rules supplied by the reader. Apply only to scene planning; do not override explicit facts in the selected passage:\n")
            append(scheme)
        }
    }
}
