package com.mozhi.reader.core.illustrationv2.host

import android.content.Context
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.illustrationv2.*
import com.mozhi.reader.ai.media.*
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.ModelRole
import com.mozhi.reader.core.illustrationv2.GenerationSessionStore
import com.mozhi.reader.core.illustrationv2.IllustrationSessionRepository
import com.mozhi.reader.core.library.ImageConsistencyRepository
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.MaterialParts
import com.mozhi.reader.core.media.isNovelAiDialectModel
import com.mozhi.reader.core.retrieval.ReadingScope
import com.mozhi.reader.core.worldbook.WorldbookRepository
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
    private val database: MoReadDatabase,
    private val apiSettings: ImageApiSettingsStore,
    private val clients: AiClientFactory,
    media: AiMediaGenerationService,
    illustrations: IllustrationRepository
) {
    val worldbooks = WorldbookRepository.privateStorage(context)
    val sessions = IllustrationSessionRepository(GenerationSessionStore(File(context.filesDir, "nai-sessions/sessions-v1.json")))
    val gateway = NovelAiSessionGateway(clients, media, illustrations)
    val analysisStore = com.mozhi.reader.core.characteranalysis.CharacterAnalysisStore(
        File(context.filesDir, "nai-analysis/character-analysis-v1.json"))
    val characterProfiles = com.mozhi.reader.core.illustrationv2.host.HostCharacterProfileGateway(library, database)
    val characterAnalysis = com.mozhi.reader.core.characteranalysis.CharacterAutoAnalysisCoordinator(
        analysisStore, com.mozhi.reader.ai.characteranalysis.NovelAiCharacterAnalyzer(clients), characterProfiles)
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

    suspend fun context(bookId: Long, chapterIndex: Int): HostChapterContext = withContext(Dispatchers.IO) {
        val book = library.getBook(bookId) ?: error("书籍不存在。")
        require(book.removedAt == 0L) { "书籍已移除。" }
        val scope = ReadingScope.uptoProgress(book).intersect(ReadingScope.upto(chapterIndex, Int.MAX_VALUE))
        require(scope.allowsChapter(chapterIndex)) { "本章超过已读范围。" }
        val chapter = library.getChapter(bookId, chapterIndex) ?: error("章节不存在。")
        val body = library.readChapterTextStrict(bookId, chapter)
        val looks = consistency.looks(bookId)
        val characters = database.novelWorkbenchDao().characters(bookId).filter {
            it.confirmed && it.appearanceLocked && it.appearance.isNotBlank() && scope.allowsPosition(it.sinceChapter, 0)
        }.map { character ->
            val appearances = looks.filter { it.characterKey == character.characterKey && it.natural.ifBlank { it.tags }.isNotBlank() &&
                scope.allowsPosition(it.sinceChapter, 0) && lookWithinScope(it, scope) }
            HostCharacter(character.characterKey, character.name, appearances, true)
        }.filter { it.appearances.isNotEmpty() }
        val outfits = database.studioLibraryDao().observeMaterials(bookId).first().filter {
            it.enabled && it.kind == MaterialParts.KIND_OUTFIT
        }.map { outfit -> HostOutfit(outfit.id, outfit.name, listOf(outfit.description, outfit.positive,
            MaterialParts.joinPartsForState(outfit.kind, MaterialParts.decodeParts(outfit.partsJson), "intact"))
            .filter(String::isNotBlank).joinToString(", ")) }
        val schemes = apiSettings.presets.first().filter {
            it.provider == ImageApiProvider.NOVELAI && isNovelAiDialectModel(it.profile.model)
        }.map { preset -> HostScheme(preset.id, preset.name, preset.profile.model, preset.profile.size,
            preset.profile.steps, preset.profile.sampler, preset.profile.scale) }
        val worldbookLibrary = worldbooks.list()
        val mounted = worldbookLibrary.mountedByBook[bookId.toString()]?.let { id ->
            worldbookLibrary.documents.firstOrNull { it.id == id } }
        val rules = mounted?.let { worldbooks.preview(bookId.toString(), it.id) }
        HostChapterContext(chapter.title, body, scope.readableEnd(chapterIndex, body), characters, outfits, schemes,
            rules, mounted?.name.orEmpty(), buildList {
                if (characters.isEmpty()) add("当前没有已审核、已锁定且来源可核对的角色外貌，可先生成无人物场景。")
                if (schemes.isEmpty()) add("请先保存一个 NovelAI 原生协议方案。")
                if (mounted == null) add("请先为本书挂载一份世界书，完成规则设置后才能生成。")
                worldbookLibrary.warning?.let(::add)
                addAll(rules?.warnings.orEmpty())
                addAll(rules?.blockers.orEmpty())
            })
    }

    suspend fun pickChapter(bookId: Long, chapterIndex: Int, limit: Int): List<SelectedPassage> =
        withContext(Dispatchers.IO) {
            pickChapterScenes(chapterIndex, limit, { context(bookId, chapterIndex) }) { messages ->
                val chat = clients.forRole(ModelRole.IMAGE_PROMPT)
                chat.client.chat(messages, chat.options.copy(reasoning = null))
            }
        }

    suspend fun snapshot(bookId: Long, chapterIndex: Int, passages: List<SelectedPassage>,
        selections: List<HostCharacterSelection>, schemeId: String, instruction: String = ""): GenerationSessionInput =
        withContext(Dispatchers.IO) {
            val current = context(bookId, chapterIndex)
            require(current.rules != null) { "请先为本书挂载一份世界书，再创建配图会话。" }
            val verified = validateHostPassages(current.body, current.readableEnd, chapterIndex, passages)
            require(selections.map { it.characterKey }.distinct().size == selections.size) { "角色选择重复。" }
            require(current.schemes.any { it.id == schemeId }) { "请选择已保存的 NovelAI 原生方案。" }
            val book = library.getBook(bookId) ?: error("书籍不存在。")
            val scope = ReadingScope.uptoProgress(book).intersect(ReadingScope.upto(chapterIndex, Int.MAX_VALUE))
            val authorized = linkedMapOf(chapterIndex to current.readableEnd)
            val cast = selections.map { selection ->
                val character = current.characters.firstOrNull { it.key == selection.characterKey }
                    ?: error("角色已删除、取消审核或超出已读范围，请重新绑定。")
                val look = character.appearances.firstOrNull { it.id == selection.appearanceId }
                    ?: error("所选外貌不可用，请重新绑定。")
                require(look.referenceIds.isEmpty()) { "首版不支持角色参考图，请选择纯文字外貌。" }
                verifyLookEvidence(bookId, look, scope, authorized)
                val outfit = selection.outfitId?.let { id -> current.outfits.firstOrNull { it.id == id }
                    ?: error("所选服装已删除或停用，请重新绑定。") }
                val sourceChapter = look.attributes.mapNotNull { it.chapterIndex }.maxOrNull() ?: look.sinceChapter
                val sourceEnd = look.attributes.filter { it.chapterIndex == sourceChapter }.mapNotNull { it.end }.maxOrNull() ?: 0
                if (sourceChapter !in authorized) {
                    require(library.getChapter(bookId, sourceChapter) != null) { "角色来源章节不存在。" }
                    authorized[sourceChapter] = sourceEnd
                }
                CharacterSnapshot(character.key, character.name, look.natural.ifBlank { look.tags },
                    outfit?.detail.orEmpty(), sourceChapter, sourceEnd)
            }
            val style = consistency.style(bookId)
            require(style.referenceIds.isEmpty()) { "首版不支持画风参考图或 Vibe，请先移除。" }
            val recipe = ImageRecipe(style = style.copy(planningInstruction = "", conversionInstruction = "",
                legacySystemInstruction = ""), taskInstruction = instruction,
                generationChannelPresetId = schemeId, automaticRouting = false).withHostSelections(selections)
            GenerationSessionInput(bookId, chapterIndex, verified.first().stableAnchor, verified,
                hostHash(current.body), authorized.keys.toSet(), authorized, cast,
                mapHostRules(current.rules, instruction), recipe, schemeId, gateway.configurationFingerprint(schemeId))
        }

    suspend fun create(input: GenerationSessionInput, groups: List<List<String>>,
        selections: List<HostCharacterSelection>, proposals: List<ProposedShot>? = null): GenerationSession {
        require(input.recipe.hostSelections() == selections) { "资料选择与审核输入不一致，请重新选择。" }
        val current = snapshot(input.bookId, input.chapterIndex, input.passages, selections,
            input.schemeId, input.recipe.taskInstruction)
        require(sessionFingerprint(current) == sessionFingerprint(input)) { "正文或资料已变化，请重新核对。" }
        return sessions.create(current, groups, proposals)
    }

    /** Completed chapters = chapters before the furthest chapter the reader has entered. */
    suspend fun completedChapters(bookId: Long): Int = library.getBook(bookId)?.maxReachedChapterIndex ?: 0

    /** Auto analysis runs on Wi-Fi or mobile data only when the book/global policy allows it. */
    suspend fun checkCharacterAnalysis(bookId: Long, networkAllowed: Boolean): com.mozhi.reader.core.characteranalysis.AutoAnalysisOutcome =
        characterAnalysis.onProgress(bookId, completedChapters(bookId), networkAllowed)

    suspend fun resumeCharacterAnalysis(bookId: Long, networkAllowed: Boolean): com.mozhi.reader.core.characteranalysis.AutoAnalysisOutcome =
        characterAnalysis.resumeAfterReview(bookId, networkAllowed)

    fun networkAllowsAutoAnalysis(): Boolean = try {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager ?: return false
        val network = manager.activeNetwork ?: return false
        val caps = manager.getNetworkCapabilities(network) ?: return false
        caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            (caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ||
                !caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR))
    } catch (error: SecurityException) {
        false
    }

    suspend fun currentInput(session: GenerationSession): GenerationSessionInput = snapshot(session.input.bookId,
        session.input.chapterIndex, session.input.passages, session.input.recipe.hostSelections(),
        session.input.schemeId, session.input.recipe.taskInstruction)

    fun hostSelections(session: GenerationSession): List<HostCharacterSelection> = session.input.recipe.hostSelections()

    suspend fun refreshInput(sessionId: String, selections: List<HostCharacterSelection>, schemeId: String,
        instruction: String): GenerationSession {
        val session = sessions.get(sessionId)
        return sessions.replaceInput(sessionId, snapshot(session.input.bookId, session.input.chapterIndex,
            session.input.passages, selections, schemeId, instruction))
    }

    private fun lookWithinScope(look: LookSpec, scope: ReadingScope): Boolean = look.attributes.all {
        if (it.chapterIndex == null) look.source == "manual" else it.end != null && it.start != null &&
            it.start >= 0 && it.end > it.start && scope.allowsPosition(it.chapterIndex, it.end)
    } && (look.source == "manual" || look.attributes.isNotEmpty())

    private suspend fun verifyLookEvidence(bookId: Long, look: LookSpec, scope: ReadingScope,
        authorized: MutableMap<Int, Int>) {
        require(lookWithinScope(look, scope)) { "外貌来源超过已读范围或缺少可核对坐标。" }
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
