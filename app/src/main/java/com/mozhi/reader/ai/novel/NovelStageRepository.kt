package com.mozhi.reader.ai.novel
import com.mozhi.reader.ai.knowledge.BookCharacter
import com.mozhi.reader.ai.knowledge.BookCharactersRepository
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.core.database.dao.NovelStageDao
import com.mozhi.reader.core.database.entity.ChapterStageMarkEntity
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.database.entity.StageArtAssetEntity
import com.mozhi.reader.core.datastore.ReaderSettingsRepository
import com.mozhi.reader.core.di.ApplicationScope
import com.mozhi.reader.core.library.AudiobookRepository
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.library.ImageConsistencyRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.novel.NovelCastMark
import com.mozhi.reader.core.novel.NovelCastMarks
import com.mozhi.reader.core.novel.NovelChapterParagraph
import com.mozhi.reader.core.novel.NovelChapterText
import com.mozhi.reader.core.novel.NovelMarkResult
import com.mozhi.reader.core.novel.NovelMarksCodec
import com.mozhi.reader.core.novel.NovelStageArtwork
import com.mozhi.reader.core.novel.NovelStagePresentation
import com.mozhi.reader.core.speech.TapVoiceRoleNames
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 单项舞台素材（CG / 背景 / 立绘）的实时生图状态。 */
enum class NovelStageArtState(val label: String) {
    PENDING("未生成"),
    GENERATING("生成中"),
    GENERATED("已生成"),
    FAILED("失败"),
    DISABLED("已关闭"),
    NOT_NEEDED("本章未选")
}

/** 单项素材的状态明细；失败时携带可展示给用户的报错原因及单张重试所需信息。 */
data class NovelStageArtItem(
    val kind: String,
    val name: String,
    val state: NovelStageArtState,
    val error: String? = null,
    val illustrationId: Long? = null,
    val key: String = name,
    val imagePath: String? = null,
    val defaultPrompt: String = "",
    val defaultSize: String = ""
)

/** 指定章节范围批量整理的实时进度。 */
data class NovelStageBatchState(
    val bookId: Long,
    val startChapterIndex: Int,
    val endChapterIndex: Int,
    val completed: Int,
    val total: Int,
    val failed: Int,
    val currentChapterIndex: Int,
    val lastError: String? = null,
    val active: Boolean = true
)

/** 一次补图操作的汇总结果，避免界面在失败时误报「完成」。 */
data class NovelStageArtRunResult(
    val generatedCount: Int,
    val failures: List<Pair<String, String>>
)

/** 一章整理后，界面可以消费的说话人、地点、CG 与出图结果。 */
data class NovelStageChapter(
    val chapterIndex: Int,
    val marks: NovelMarkResult,
    val paragraphs: List<NovelChapterParagraph>,
    val cgIllustrationId: Long?
)

/** 一种舞台图片的缺项；地点与说话人按第一次出现的段号排序，与 Cica 的 needs 一致。 */
data class NovelStageArtNeed(
    val kind: String,
    val name: String,
    val paragraphNo: Int
)

/** 整理状态查询；没有记录为 ABSENT，正文改过为 STALE。不会触发付费请求。 */
data class NovelStageMarkState(
    val chapterIndex: Int,
    val status: String,
    val error: String?,
    val isCurrentRevision: Boolean,
    val cgIllustrationId: Long?,
    val updatedAt: Long?
) {
    val done: Boolean get() = status == NovelMarkDirector.STATUS_DONE && isCurrentRevision
}

/** 检测到已有立绘的角色换穿了新服装时的待确认项；不自动生图，交由用户拍板。 */
data class NovelPendingOutfit(
    val characterKey: String,
    val characterName: String,
    val chapterIndex: Int,
    val outfit: String,
    val summary: String,
    val signature: String
)

/** 独立「视觉小说模式」一章的完整舞台数据（不依赖普通阅读叠层开关）。 */
data class NovelVnChapterData(
    val chapterIndex: Int,
    val chapterTitle: String,
    val presentation: NovelStagePresentation,
    val backgroundPaths: Map<String, String>,
    val spritePaths: Map<String, String>,
    val cgPath: String?,
    val reusedIllustrations: List<com.mozhi.reader.core.novel.ChapterIllustrationAnchor> = emptyList()
)

/** 给阅读器设置页看的当前章状态；[working] 来自调度队列与实时出图状态，不触发请求。 */
data class NovelStageStatus(
    val chapterIndex: Int,
    val status: String,
    val error: String?,
    val isCurrentRevision: Boolean,
    val cgIllustrationId: Long?,
    val generatedArtCount: Int,
    val missingArtCount: Int,
    val updatedAt: Long?,
    val working: Boolean,
    val cgStatus: NovelStageArtItem = NovelStageArtItem(
        kind = NovelStageRepository.ASSET_CG,
        name = "章节 CG",
        state = NovelStageArtState.PENDING
    ),
    val backgrounds: List<NovelStageArtItem> = emptyList(),
    val sprites: List<NovelStageArtItem> = emptyList(),
    val batchState: NovelStageBatchState? = null,
    val pendingOutfits: List<NovelPendingOutfit> = emptyList(),
    val activeTaskLabel: String? = null
) {
    val done: Boolean get() = status == NovelMarkDirector.STATUS_DONE && isCurrentRevision

    val actionableItems: List<NovelStageArtItem>
        get() = (listOf(cgStatus) + backgrounds + sprites)
            .filter { it.state != NovelStageArtState.NOT_NEEDED && it.state != NovelStageArtState.DISABLED }

    val totalArtItemsCount: Int get() = actionableItems.size
    val completedArtItemsCount: Int get() = actionableItems.count { it.state == NovelStageArtState.GENERATED }
    val failedArtItems: List<NovelStageArtItem> get() = actionableItems.filter { it.state == NovelStageArtState.FAILED }
    val generatingArtItem: NovelStageArtItem? get() = actionableItems.firstOrNull { it.state == NovelStageArtState.GENERATING }
}

/**
 * 读小说的整理与出图调度（移植自 CicaTavern server/novel-vn.mjs 的 enqueue/pump 与
 * web/vn.js 的 chapterArt，AGPL-3.0）。
 *
 * 翻到哪章，当前章插到队首，后面的章按顺序提前整理；同一本书同时最多整理
 * [com.mozhi.reader.core.datastore.StageSettings.novelParallel] 章。整理结果先落库，再合并新角色、
 * 画 CG 与缺的场景/立绘。CG 带章内锚点并进图库；背景/立绘只进图库。
 */
@Singleton
class NovelStageRepository @Inject constructor(
    private val markDirector: NovelMarkDirector,
    private val novelStageDao: NovelStageDao,
    private val libraryRepository: LibraryRepository,
    private val audiobookRepository: AudiobookRepository,
    private val illustrations: IllustrationRepository,
    private val mediaGeneration: dagger.Lazy<AiMediaGenerationService>,
    private val settingsRepository: ReaderSettingsRepository,
    private val bookCharactersRepository: BookCharactersRepository,
    private val imageConsistencyRepository: ImageConsistencyRepository,
    private val imageApiSettings: ImageApiSettingsStore,
    @ApplicationScope private val applicationScope: CoroutineScope
) {
    private val locks = mutableMapOf<Any, Mutex>()
    private val locksGuard = Mutex()
    private data class SessionKey(val bookId: Long, val owner: String)

    private data class Session(
        val chapterIndex: Int,
        val job: Job
    )

    private data class ArtRuntimeKey(val kind: String, val key: String)

    private data class BookArtRuntime(
        val activeKeys: Set<ArtRuntimeKey> = emptySet(),
        val failures: Map<ArtRuntimeKey, String> = emptyMap(),
        val activeTaskLabel: String? = null
    )

    private sealed interface ArtGenerationOutcome {
        data class Generated(val illustrationId: Long) : ArtGenerationOutcome
        data class Failed(val message: String) : ArtGenerationOutcome
        data object Skipped : ArtGenerationOutcome
    }

    private data class CastAppearanceProfile(
        val characterKey: String?,
        val spritePrompt: String
    )

    private val sessions = mutableMapOf<SessionKey, Session>()
    private val batchJobs = mutableMapOf<Long, Job>()
    private val artJobs = java.util.concurrent.ConcurrentHashMap<Long, Job>()
    private val artCancelRequested = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()
    private val artRuntimeState = MutableStateFlow<Map<Long, BookArtRuntime>>(emptyMap())
    private val batchStates = MutableStateFlow<Map<Long, NovelStageBatchState>>(emptyMap())

    private enum class LockKey { ART, CG }

    private suspend fun <T> withBookLock(key: LockKey, bookId: Long, block: suspend () -> T): T =
        lockFor("$key:$bookId").withLock { block() }

    private suspend fun <T> withChapterLock(key: LockKey, bookId: Long, chapterIndex: Int, block: suspend () -> T): T =
        lockFor("$key:$bookId:$chapterIndex").withLock { block() }

    private suspend fun lockFor(key: Any): Mutex = locksGuard.withLock {
        locks.getOrPut(key) { Mutex() }
    }

    /** 阅读器翻章入口；立即返回，整理与出图在应用级作用域里进行。 */
    fun onChapterEntered(bookId: Long, chapterIndex: Int, owner: String = OWNER_READER) {
        if (chapterIndex < 0) return
        val key = SessionKey(bookId, owner)
        synchronized(sessions) {
            val current = sessions[key]
            if (current != null && current.chapterIndex == chapterIndex && current.job.isActive) return
            current?.job?.cancel()
            markDirector.resetFailures(bookId)
            val job = applicationScope.launch {
                runCatching { prepareAround(bookId, chapterIndex, owner) }
                    .onFailure { if (it is CancellationException) throw it; logFailure("调度失败", it) }
            }
            sessions[key] = Session(chapterIndex, job)
        }
    }

    /** 停止这本书的后台整理；已落库的整理与图片保留。 */
    fun stop(bookId: Long, owner: String = OWNER_READER) {
        synchronized(sessions) {
            sessions.remove(SessionKey(bookId, owner))?.job?.cancel()
            markDirector.resetFailures(bookId)
        }
    }

    /** 停止这本书所有调用方的后台整理。 */
    fun stopAll(bookId: Long) {
        synchronized(sessions) {
            val stopped = sessions.entries.filter { it.key.bookId == bookId }
            stopped.forEach { (key, session) ->
                session.job.cancel()
                sessions.remove(key)
            }
            batchJobs.remove(bookId)?.cancel()
            markDirector.resetFailures(bookId)
        }
        batchStates.update { current ->
            val existing = current[bookId] ?: return@update current
            current + (bookId to existing.copy(active = false))
        }
    }

    /** 指定章节范围批量整理（默认只整理文本，可选同时补画当前模式启用的素材）。 */
    fun startBatchMark(
        bookId: Long,
        startChapterIndex: Int,
        endChapterIndex: Int,
        generateArt: Boolean = false,
        owner: String = OWNER_READER
    ) {
        synchronized(sessions) {
            batchJobs.remove(bookId)?.cancel()
            markDirector.resetFailures(bookId)
            val job = applicationScope.launch {
                runCatching { runBatchMark(bookId, startChapterIndex, endChapterIndex, generateArt, owner) }
                    .onFailure {
                        if (it is CancellationException) throw it
                        logFailure("批量整理失败", it)
                        batchStates.update { map ->
                            val prev = map[bookId] ?: return@update map
                            map + (bookId to prev.copy(active = false, lastError = readableArtError(it)))
                        }
                    }
            }
            batchJobs[bookId] = job
        }
    }

    /** 停止当前正在进行的批量整理。 */
    fun stopBatchMark(bookId: Long) {
        synchronized(sessions) {
            batchJobs.remove(bookId)?.cancel()
        }
        batchStates.update { current ->
            val existing = current[bookId] ?: return@update current
            current + (bookId to existing.copy(active = false))
        }
    }

    /** 一章已有的整理；没有结果或正文尚未读到时为 null，不触发付费请求。 */
    suspend fun chapter(bookId: Long, chapterIndex: Int): NovelStageChapter? {
        val entity = novelStageDao.getMark(bookId, chapterIndex)
            ?.takeIf { it.status == NovelMarkDirector.STATUS_DONE } ?: return null
        val revision = runCatching { libraryRepository.bookTextRevision(bookId) }.getOrNull()
        if (revision == null || entity.sourceRevision != revision) return null
        val marks = NovelMarksCodec.decode(entity.marksJson) ?: return null
        val chapter = libraryRepository.getChapter(bookId, chapterIndex) ?: return null
        val body = readBody(bookId, chapterIndex) ?: return null
        return NovelStageChapter(
            chapterIndex = chapterIndex,
            marks = marks,
            paragraphs = NovelChapterText.paragraphs(body, chapter.title),
            cgIllustrationId = entity.cgIllustrationId?.takeIf { id ->
                illustrations.get(id)?.let { it.bookId == bookId && it.chapterIndex == chapterIndex } == true
            }
        )
    }

    /** 给设置页/阅读器显示整理状态，不读正文、不发起请求。 */
    suspend fun markState(bookId: Long, chapterIndex: Int): NovelStageMarkState {
        val entity = novelStageDao.getMark(bookId, chapterIndex)
        val revision = runCatching { libraryRepository.bookTextRevision(bookId) }.getOrNull()
        return NovelStageMarkState(
            chapterIndex = chapterIndex,
            status = when {
                entity == null -> "ABSENT"
                revision == null || entity.sourceRevision != revision -> "STALE"
                else -> entity.status
            },
            error = entity?.error,
            isCurrentRevision = entity != null && revision != null && entity.sourceRevision == revision,
            cgIllustrationId = entity?.cgIllustrationId,
            updatedAt = entity?.updatedAt
        )
    }

    /** 当前章状态流：整理结果、素材索引、实时生图进度、三项开关与待确认换装都会自动刷新。 */
    fun observeStatus(bookId: Long, chapterIndex: Int, owner: String = OWNER_READER): Flow<NovelStageStatus> {
        val dbFlow = combine(
            novelStageDao.observeMarks(bookId),
            novelStageDao.observeAssets(bookId),
            illustrations.observeForBook(bookId),
            settingsRepository.stageSettings.map { it.normalized() }.distinctUntilChanged(),
            settingsRepository.ignoredNovelOutfits
        ) { marks, assets, images, stageSettings, ignoredOutfits ->
            StatusSnapshot(marks, assets, images, stageSettings, ignoredOutfits)
        }
        val runtimeFlow = combine(
            artRuntimeState.map { it[bookId] ?: BookArtRuntime() }.distinctUntilChanged(),
            batchStates.map { it[bookId] }.distinctUntilChanged()
        ) { runtime, batch -> runtime to batch }

        return combine(dbFlow, runtimeFlow) { db, (runtime, batch) -> Triple(db, runtime, batch) }
            .mapLatest { (db, runtime, batch) ->
                val state = markState(bookId, chapterIndex)
                val entity = db.marks.firstOrNull { it.chapterIndex == chapterIndex }
                val validImages = db.images.associateBy { it.id }
                val validAssetList = db.assets.filter { validImages.containsKey(it.illustrationId) }
                val validAssets = validAssetList.associateBy { it.kind to it.name }
                val generated = validAssetList.count { asset ->
                    asset.kind == ASSET_BACKGROUND || asset.kind == ASSET_SPRITE || asset.kind == ASSET_SPRITE_OUTFIT
                }
                val marks = if (entity?.status == NovelMarkDirector.STATUS_DONE && state.isCurrentRevision) {
                    NovelMarksCodec.decode(entity.marksJson)
                } else null
                val castProfiles = loadCastAppearanceProfiles(bookId)
                val directory = buildCastDirectory(bookId, db.marks, castProfiles)
                val backgroundEnabled = db.stageSettings.backgroundEnabledFor(owner)
                val spriteEnabled = db.stageSettings.spriteEnabledFor(owner)

                val validCgId = state.cgIllustrationId?.takeIf { id ->
                    validImages[id]?.let { it.bookId == bookId && it.chapterIndex == chapterIndex } == true
                }
                val cgKey = ArtRuntimeKey(ASSET_CG, chapterIndex.toString())
                val cgDefaultPrompt = marks?.cg?.description.orEmpty()
                val cgStatus = when {
                    marks == null -> NovelStageArtItem(
                        kind = ASSET_CG,
                        name = "章节 CG",
                        state = NovelStageArtState.PENDING,
                        key = chapterIndex.toString()
                    )
                    marks.cg == null -> NovelStageArtItem(
                        kind = ASSET_CG,
                        name = "章节 CG",
                        state = NovelStageArtState.NOT_NEEDED,
                        key = chapterIndex.toString()
                    )
                    validCgId != null -> NovelStageArtItem(
                        kind = ASSET_CG,
                        name = "章节 CG",
                        state = NovelStageArtState.GENERATED,
                        illustrationId = validCgId,
                        key = chapterIndex.toString(),
                        imagePath = validImages[validCgId]?.imagePath,
                        defaultPrompt = cgDefaultPrompt
                    )
                    !db.stageSettings.novelCg -> NovelStageArtItem(
                        kind = ASSET_CG,
                        name = "章节 CG",
                        state = NovelStageArtState.DISABLED,
                        key = chapterIndex.toString(),
                        defaultPrompt = cgDefaultPrompt
                    )
                    cgKey in runtime.activeKeys -> NovelStageArtItem(
                        kind = ASSET_CG,
                        name = "章节 CG",
                        state = NovelStageArtState.GENERATING,
                        key = chapterIndex.toString(),
                        defaultPrompt = cgDefaultPrompt
                    )
                    runtime.failures[cgKey] != null -> NovelStageArtItem(
                        kind = ASSET_CG,
                        name = "章节 CG",
                        state = NovelStageArtState.FAILED,
                        error = runtime.failures[cgKey],
                        key = chapterIndex.toString(),
                        defaultPrompt = cgDefaultPrompt
                    )
                    else -> NovelStageArtItem(
                        kind = ASSET_CG,
                        name = "章节 CG",
                        state = NovelStageArtState.PENDING,
                        key = chapterIndex.toString(),
                        defaultPrompt = cgDefaultPrompt
                    )
                }

                val backgrounds = marks?.places?.distinctBy { it.place }?.map { place ->
                    val asset = validAssets[ASSET_BACKGROUND to place.place]
                    val key = ArtRuntimeKey(ASSET_BACKGROUND, place.place)
                    val bgPrompt = backgroundPrompt(place.place)
                    when {
                        asset != null -> NovelStageArtItem(
                            kind = ASSET_BACKGROUND,
                            name = place.place,
                            state = NovelStageArtState.GENERATED,
                            illustrationId = asset.illustrationId,
                            key = place.place,
                            imagePath = validImages[asset.illustrationId]?.imagePath,
                            defaultPrompt = bgPrompt,
                            defaultSize = BACKGROUND_SIZE
                        )
                        !backgroundEnabled -> NovelStageArtItem(
                            kind = ASSET_BACKGROUND,
                            name = place.place,
                            state = NovelStageArtState.DISABLED,
                            key = place.place,
                            defaultPrompt = bgPrompt,
                            defaultSize = BACKGROUND_SIZE
                        )
                        key in runtime.activeKeys -> NovelStageArtItem(
                            kind = ASSET_BACKGROUND,
                            name = place.place,
                            state = NovelStageArtState.GENERATING,
                            key = place.place,
                            defaultPrompt = bgPrompt,
                            defaultSize = BACKGROUND_SIZE
                        )
                        runtime.failures[key] != null -> NovelStageArtItem(
                            kind = ASSET_BACKGROUND,
                            name = place.place,
                            state = NovelStageArtState.FAILED,
                            error = runtime.failures[key],
                            key = place.place,
                            defaultPrompt = bgPrompt,
                            defaultSize = BACKGROUND_SIZE
                        )
                        else -> NovelStageArtItem(
                            kind = ASSET_BACKGROUND,
                            name = place.place,
                            state = NovelStageArtState.PENDING,
                            key = place.place,
                            defaultPrompt = bgPrompt,
                            defaultSize = BACKGROUND_SIZE
                        )
                    }
                }.orEmpty()

                val seenCanonKeys = mutableSetOf<String>()
                val sprites = mutableListOf<NovelStageArtItem>()
                if (marks != null) {
                    for ((_, quotes) in marks.lines.toSortedMap()) {
                        for (quote in quotes) {
                            val speaker = quote?.who?.takeIf(String::isNotBlank) ?: continue
                            val canonical = directory.resolve(speaker, marks)
                            if (!seenCanonKeys.add(canonical.key)) continue
                            val resolvedPrompt = resolveSpritePrompt(marks, canonical.displayName, castProfiles) ?: continue
                            val asset = findOutfitAsset(validAssetList, canonical, chapterIndex)
                                ?: findBaseSpriteAsset(validAssetList, canonical)
                            val key = ArtRuntimeKey(ASSET_SPRITE, canonical.key)
                            sprites += when {
                                asset != null -> NovelStageArtItem(
                                    kind = ASSET_SPRITE,
                                    name = canonical.displayName,
                                    state = NovelStageArtState.GENERATED,
                                    illustrationId = asset.illustrationId,
                                    key = canonical.key,
                                    imagePath = validImages[asset.illustrationId]?.imagePath,
                                    defaultPrompt = resolvedPrompt.spritePrompt,
                                    defaultSize = SPRITE_SIZE
                                )
                                !spriteEnabled -> NovelStageArtItem(
                                    kind = ASSET_SPRITE,
                                    name = canonical.displayName,
                                    state = NovelStageArtState.DISABLED,
                                    key = canonical.key,
                                    defaultPrompt = resolvedPrompt.spritePrompt,
                                    defaultSize = SPRITE_SIZE
                                )
                                key in runtime.activeKeys -> NovelStageArtItem(
                                    kind = ASSET_SPRITE,
                                    name = canonical.displayName,
                                    state = NovelStageArtState.GENERATING,
                                    key = canonical.key,
                                    defaultPrompt = resolvedPrompt.spritePrompt,
                                    defaultSize = SPRITE_SIZE
                                )
                                runtime.failures[key] != null -> NovelStageArtItem(
                                    kind = ASSET_SPRITE,
                                    name = canonical.displayName,
                                    state = NovelStageArtState.FAILED,
                                    error = runtime.failures[key],
                                    key = canonical.key,
                                    defaultPrompt = resolvedPrompt.spritePrompt,
                                    defaultSize = SPRITE_SIZE
                                )
                                else -> NovelStageArtItem(
                                    kind = ASSET_SPRITE,
                                    name = canonical.displayName,
                                    state = NovelStageArtState.PENDING,
                                    key = canonical.key,
                                    defaultPrompt = resolvedPrompt.spritePrompt,
                                    defaultSize = SPRITE_SIZE
                                )
                            }
                        }
                    }
                }

                val pendingOutfits = collectPendingOutfits(
                    bookId = bookId,
                    currentChapterIndex = chapterIndex,
                    marksEntities = db.marks,
                    validAssets = validAssetList,
                    directory = directory,
                    ignoredOutfits = db.ignoredOutfits
                )

                val missing = backgrounds.count { it.state == NovelStageArtState.PENDING || it.state == NovelStageArtState.FAILED } +
                    sprites.count { it.state == NovelStageArtState.PENDING || it.state == NovelStageArtState.FAILED }

                NovelStageStatus(
                    chapterIndex = chapterIndex,
                    status = state.status,
                    error = state.error,
                    isCurrentRevision = state.isCurrentRevision,
                    cgIllustrationId = validCgId,
                    generatedArtCount = generated,
                    missingArtCount = missing,
                    updatedAt = state.updatedAt,
                    working = hasActiveSession(bookId) || runtime.activeKeys.isNotEmpty() || batch?.active == true,
                    cgStatus = cgStatus,
                    backgrounds = backgrounds,
                    sprites = sprites,
                    batchState = batch,
                    pendingOutfits = pendingOutfits,
                    activeTaskLabel = runtime.activeTaskLabel
                )
            }
            .distinctUntilChanged().flowOn(Dispatchers.Default)
    }
    private data class StatusSnapshot(
        val marks: List<ChapterStageMarkEntity>,
        val assets: List<StageArtAssetEntity>,
        val images: List<IllustrationEntity>,
        val stageSettings: com.mozhi.reader.core.datastore.StageSettings,
        val ignoredOutfits: Set<String>
    )

    private fun chapterAssets(bookId: Long, chapter: Int): Flow<List<StageArtAssetEntity>> = combine(
        novelStageDao.observeAssets(bookId), illustrations.observeUses(bookId).onStart { emit(emptyList()) }
    ) { assets, uses -> assets.mapNotNull { asset ->
        val root = "${asset.kind}:${asset.name}"
        val local = uses.filter { it.useKey == "$root:chapter:$chapter" }
        val base = uses.filter { it.useKey == root }
        val relevant = local.ifEmpty { base }
        if (relevant.isEmpty()) asset else relevant.filter { it.current }.maxByOrNull { it.updatedAt }
            ?.let { asset.copy(illustrationId = it.illustrationId) }
    } }

    /** 独立「视觉小说模式」一章的数据流（始终读取结构化标记、背景、立绘（含用户确认的换装）与 CG）。 */
    fun observeVnChapterData(bookId: Long, chapterIndex: Int): Flow<NovelVnChapterData?> = combine(
        novelStageDao.observeMarks(bookId),
        chapterAssets(bookId, chapterIndex),
        illustrations.observeForBook(bookId)
    ) { marksList, assets, images ->
        val entity = marksList.firstOrNull { it.chapterIndex == chapterIndex && it.status == NovelMarkDirector.STATUS_DONE }
            ?: return@combine null
        val revision = runCatching { libraryRepository.bookTextRevision(bookId) }.getOrNull()
            ?: return@combine null
        if (entity.sourceRevision != revision) return@combine null
        val marks = NovelMarksCodec.decode(entity.marksJson) ?: return@combine null
        val chapter = libraryRepository.getChapter(bookId, chapterIndex) ?: return@combine null
        val body = readBody(bookId, chapterIndex) ?: return@combine null
        val validImages = images.associateBy { it.id }
        val validAssets = assets.filter { validImages.containsKey(it.illustrationId) }
        val profiles = loadCastAppearanceProfiles(bookId)
        val directory = buildCastDirectory(bookId, marksList, profiles)

        val backgroundPaths = linkedMapOf<String, String>()
        val artworks = mutableListOf<NovelStageArtwork>()
        for (asset in validAssets) {
            val image = validImages[asset.illustrationId] ?: continue
            if (asset.kind == ASSET_BACKGROUND) {
                backgroundPaths[asset.name] = image.imagePath
                artworks += NovelStageArtwork(ASSET_BACKGROUND, asset.name, image.id)
            }
        }

        val spritePaths = linkedMapOf<String, String>()
        val allSpeakers = marks.lines.values.flatten().mapNotNull { it?.who?.takeIf(String::isNotBlank) } +
            marks.cast.map { it.name }
        for (speaker in allSpeakers.distinct()) {
            val canonical = directory.resolve(speaker, marks)
            val chosenAsset = findOutfitAsset(validAssets, canonical, chapterIndex)
                ?: findBaseSpriteAsset(validAssets, canonical)
                ?: continue
            val image = validImages[chosenAsset.illustrationId] ?: continue
            spritePaths[speaker] = image.imagePath
            spritePaths[canonical.displayName] = image.imagePath
            artworks += NovelStageArtwork(ASSET_SPRITE, speaker, image.id)
            artworks += NovelStageArtwork(ASSET_SPRITE, canonical.displayName, image.id)
        }

        val cgId = entity.cgIllustrationId?.takeIf { id ->
            validImages[id]?.let { it.bookId == bookId && it.chapterIndex == chapterIndex } == true
        }
        val cgPath = cgId?.let { validImages[it]?.imagePath }

        val presentation = NovelStagePresentation.resolve(
            chapterIndex = chapterIndex,
            body = body,
            title = chapter.title,
            marks = marks,
            cgIllustrationId = cgId,
            artworks = artworks
        )
        val reusedIllustrations = com.mozhi.reader.core.novel.NovelVnIllustrationReuser
            .anchorsFromEntities(images, bookId, chapterIndex)
        NovelVnChapterData(chapterIndex, chapter.title, presentation, backgroundPaths, spritePaths, cgPath, reusedIllustrations)
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    /** 整理结果变化时通知舞台重编译；只发数据库行，不读正文、不发起请求。 */
    fun observeMarks(bookId: Long): Flow<List<ChapterStageMarkEntity>> =
        novelStageDao.observeMarks(bookId)

    /** 叠加层的数据流：正文修订号、整理结果或图库资产变化时自动重算；关掉叠加层时为 null。 */
    fun observeChapterPresentation(bookId: Long, chapterIndex: Int): Flow<NovelStagePresentation?> = combine(
        settingsRepository.stageSettings.map { it.normalized().novelOverlay }.distinctUntilChanged(),
        novelStageDao.observeMarks(bookId),
        novelStageDao.observeAssets(bookId),
        illustrations.observeForBook(bookId)
    ) { overlay, marks, assets, images ->
        if (!overlay) return@combine null
        if (marks.none { it.chapterIndex == chapterIndex && it.status == NovelMarkDirector.STATUS_DONE }) return@combine null
        val entity = marks.firstOrNull { it.chapterIndex == chapterIndex } ?: return@combine null
        val revision = runCatching { libraryRepository.bookTextRevision(bookId) }.getOrNull()
            ?: return@combine null
        if (entity.sourceRevision != revision) return@combine null
        val result = NovelMarksCodec.decode(entity.marksJson) ?: return@combine null
        val chapter = libraryRepository.getChapter(bookId, chapterIndex) ?: return@combine null
        val body = readBody(bookId, chapterIndex) ?: return@combine null
        val validImages = images.associateBy { it.id }
        val artworks = assets.mapNotNull { asset ->
            validImages[asset.illustrationId]?.let { image ->
                NovelStageArtwork(asset.kind, asset.name, image.id)
            }
        }
        val cgId = entity.cgIllustrationId?.takeIf { id ->
            validImages[id]?.let { it.bookId == bookId && it.chapterIndex == chapterIndex } == true
        }
        NovelStagePresentation.resolve(
            chapterIndex = chapterIndex,
            body = body,
            title = chapter.title,
            marks = result,
            cgIllustrationId = cgId,
            artworks = artworks
        )
    }.distinctUntilChanged()

    /** 前端叠加层入口：原始正文坐标、说话人、表情、地点、CG 与背景/立绘图片 ID。 */
    suspend fun presentation(bookId: Long, chapterIndex: Int): NovelStagePresentation? {
        val entity = novelStageDao.getMark(bookId, chapterIndex)
            ?.takeIf { it.status == NovelMarkDirector.STATUS_DONE } ?: return null
        val revision = libraryRepository.bookTextRevision(bookId)
        if (entity.sourceRevision != revision) return null
        val marks = NovelMarksCodec.decode(entity.marksJson) ?: return null
        val chapter = libraryRepository.getChapter(bookId, chapterIndex) ?: return null
        val body = readBody(bookId, chapterIndex) ?: return null
        val assets = resolvedArtAssets(bookId).entries.map { (key, image) ->
            NovelStageArtwork(key.first, key.second, image.id)
        }
        val cgId = entity.cgIllustrationId?.takeIf { id ->
            illustrations.get(id)?.let { it.bookId == bookId && it.chapterIndex == chapterIndex } == true
        }
        return NovelStagePresentation.resolve(
            chapterIndex = chapterIndex,
            body = body,
            title = chapter.title,
            marks = marks,
            cgIllustrationId = cgId,
            artworks = assets
        )
    }

    /** 这本书已生成的背景与立绘索引；前端按 kind/name 到插图库取图。 */
    suspend fun artAssets(bookId: Long): List<StageArtAssetEntity> = novelStageDao.getAssets(bookId)

    /** 地点/人物 → 图库插图；图片被用户删掉后自动清掉失效索引，下次整理可补画。 */
    suspend fun resolvedArtAssets(bookId: Long): Map<Pair<String, String>, IllustrationEntity> =
        withBookLock(LockKey.ART, bookId) {
            resolvedArtAssetsLocked(bookId)
        }

    /** 当前章缺的图：地点只画第一次，人物按全书档案与别名归并后仅画一次；尊重背景/立绘模式开关。 */
    suspend fun artNeeds(bookId: Long, chapterIndex: Int, owner: String = OWNER_READER): List<NovelStageArtNeed> {
        val entity = novelStageDao.getMark(bookId, chapterIndex)
            ?.takeIf { it.status == NovelMarkDirector.STATUS_DONE } ?: return emptyList()
        val revision = runCatching { libraryRepository.bookTextRevision(bookId) }.getOrNull()
            ?: return emptyList()
        if (entity.sourceRevision != revision) return emptyList()
        val marks = NovelMarksCodec.decode(entity.marksJson) ?: return emptyList()
        val profiles = loadCastAppearanceProfiles(bookId)
        val settings = settingsRepository.stageSettings.first().normalized()
        val allMarks = novelStageDao.getMarksBefore(bookId, Int.MAX_VALUE)
        val directory = buildCastDirectory(bookId, allMarks, profiles)
        return withBookLock(LockKey.ART, bookId) {
            artNeedsLocked(marks, resolvedArtListLocked(bookId), profiles, directory, settings, owner)
        }
    }

    private fun artNeedsLocked(
        marks: NovelMarkResult,
        assets: List<StageArtAssetEntity>,
        profiles: List<ProfileIndex> = emptyList(),
        directory: CanonicalCastDirectory = CanonicalCastDirectory(emptyList()),
        settings: com.mozhi.reader.core.datastore.StageSettings = com.mozhi.reader.core.datastore.StageSettings(),
        owner: String = OWNER_READER
    ): List<NovelStageArtNeed> {
        val needs = mutableListOf<NovelStageArtNeed>()
        if (settings.backgroundEnabledFor(owner)) {
            val bgNames = assets.filter { it.kind == ASSET_BACKGROUND }.mapTo(mutableSetOf()) { it.name }
            for (place in marks.places.distinctBy { it.place }) {
                if (place.place !in bgNames) {
                    needs += NovelStageArtNeed(ASSET_BACKGROUND, place.place, place.paragraphNo)
                }
            }
        }
        if (settings.spriteEnabledFor(owner)) {
            val seenKeys = mutableSetOf<String>()
            for ((paragraphNo, quotes) in marks.lines.toSortedMap()) {
                for (quote in quotes) {
                    val speaker = quote?.who?.takeIf(String::isNotBlank) ?: continue
                    val canonical = directory.resolve(speaker, marks)
                    if (!seenKeys.add(canonical.key)) continue
                    if (findBaseSpriteAsset(assets, canonical) == null &&
                        resolveSpritePrompt(marks, canonical.displayName, profiles) != null
                    ) {
                        needs += NovelStageArtNeed(ASSET_SPRITE, canonical.displayName, paragraphNo)
                    }
                }
            }
        }
        return needs.sortedBy { it.paragraphNo }
    }

    /** 手动「重新整理」：保留旧结果直到新结果成功，出图沿用同一套补画流程。 */
    suspend fun remark(bookId: Long, chapterIndex: Int, owner: String = OWNER_READER): NovelMarkOutcome {
        clearFailure(bookId, ArtRuntimeKey(ASSET_CG, chapterIndex.toString()))
        val outcome = markDirector.markChapter(bookId, chapterIndex, force = true)
        if (outcome is NovelMarkOutcome.Success || outcome is NovelMarkOutcome.Unchanged) {
            prepareArt(bookId, chapterIndex, urgent = true, allowAnyChapter = true, owner = owner)
        }
        return outcome
    }

    /** 取消当前书进行中的补图/重绘任务。 */
    fun cancelArt(bookId: Long) {
        artCancelRequested.add(bookId)
        artJobs.remove(bookId)?.cancel()
        updateArtRuntime(bookId) {
            copy(activeKeys = emptySet(), activeTaskLabel = null)
        }
    }

    /** 已整理章节的补图入口：不重新请求文本模型，按当前模式开关补齐 CG、背景与立绘，返回真实成败。 */
    suspend fun refreshArt(bookId: Long, chapterIndex: Int, owner: String = OWNER_READER): NovelStageArtRunResult {
        artCancelRequested.remove(bookId)
        return prepareArt(bookId, chapterIndex, urgent = true, allowAnyChapter = true, owner = owner)
    }

    /** 仅重画用户选中的某一张失败或已有图片，支持自定义修改提示词与尺寸，不波及其他素材。 */
    suspend fun retrySingleArt(
        bookId: Long,
        chapterIndex: Int,
        kind: String,
        name: String,
        promptOverride: String? = null,
        sizeOverride: String? = null
    ): NovelStageArtRunResult {
        artCancelRequested.remove(bookId)
        val job = kotlin.coroutines.coroutineContext[Job]
        if (job != null) artJobs[bookId] = job
        return try {
            withBookLock(LockKey.ART, bookId) {
                val entity = novelStageDao.getMark(bookId, chapterIndex)
                    ?.takeIf { it.status == NovelMarkDirector.STATUS_DONE }
                    ?: return@withBookLock NovelStageArtRunResult(0, listOf("本章尚未完成整理" to "请先整理本章"))
                val marks = NovelMarksCodec.decode(entity.marksJson)
                    ?: return@withBookLock NovelStageArtRunResult(0, listOf("整理结果无法解析" to "请重新整理"))
                val chapter = libraryRepository.getChapter(bookId, chapterIndex)
                    ?: return@withBookLock NovelStageArtRunResult(0, listOf("章节不存在" to "无法读取正文"))
                val body = readBody(bookId, chapterIndex)
                    ?: return@withBookLock NovelStageArtRunResult(0, listOf("正文不可读" to "请检查书籍文件"))
                val paragraphs = NovelChapterText.paragraphs(body, chapter.title)
                val profiles = loadCastAppearanceProfiles(bookId)
                val allMarks = novelStageDao.getMarksBefore(bookId, Int.MAX_VALUE)
                val directory = buildCastDirectory(bookId, allMarks, profiles)

                when (kind) {
                    ASSET_CG -> {
                        val cg = marks.cg ?: return@withBookLock NovelStageArtRunResult(
                            0, listOf("章节 CG" to "本章未标记 CG 时刻")
                        )
                        val cgKey = ArtRuntimeKey(ASSET_CG, chapterIndex.toString())
                        clearFailure(bookId, cgKey)
                        val castKeys = matchedChapterCastKeys(marks, profiles)
                        val outcome = withChapterLock(LockKey.CG, bookId, chapterIndex) {
                            drawCg(
                                bookId = bookId,
                                chapterIndex = chapterIndex,
                                paragraphs = paragraphs,
                                paragraphNo = cg.paragraphNo,
                                description = cg.description,
                                castKeys = castKeys,
                                promptOverride = promptOverride,
                                sizeOverride = sizeOverride,
                                beforePaidRequest = { !artCancelRequested.contains(bookId) }
                            )
                        }
                        when (outcome) {
                            is ArtGenerationOutcome.Generated -> {
                                val latest = novelStageDao.getMark(bookId, chapterIndex) ?: entity
                                novelStageDao.saveMark(
                                    latest.copy(cgIllustrationId = outcome.illustrationId, updatedAt = System.currentTimeMillis())
                                )
                                NovelStageArtRunResult(1, emptyList())
                            }
                            is ArtGenerationOutcome.Failed -> NovelStageArtRunResult(0, listOf("章节 CG" to outcome.message))
                            ArtGenerationOutcome.Skipped -> NovelStageArtRunResult(0, emptyList())
                        }
                    }
                    ASSET_BACKGROUND -> {
                        clearFailure(bookId, ArtRuntimeKey(ASSET_BACKGROUND, name))
                        when (val res = drawBackground(
                            bookId = bookId,
                            place = name,
                            promptOverride = promptOverride,
                            sizeOverride = sizeOverride,
                            beforePaidRequest = { !artCancelRequested.contains(bookId) }
                        )) {
                            is AssetDrawResult.Saved -> {
                                novelStageDao.saveAsset(
                                    StageArtAssetEntity(
                                        bookId = bookId,
                                        kind = res.asset.kind,
                                        name = res.asset.name,
                                        illustrationId = res.asset.illustrationId,
                                        prompt = res.asset.prompt,
                                        createdAt = System.currentTimeMillis()
                                    )
                                )
                                NovelStageArtRunResult(1, emptyList())
                            }
                            is AssetDrawResult.Failed -> NovelStageArtRunResult(0, listOf("背景「$name」" to res.message))
                            AssetDrawResult.Skipped -> NovelStageArtRunResult(0, emptyList())
                        }
                    }
                    ASSET_SPRITE -> {
                        val canonical = directory.resolve(name, marks)
                        clearFailure(bookId, ArtRuntimeKey(ASSET_SPRITE, canonical.key))
                        val resolved = resolveSpritePrompt(marks, canonical.displayName, profiles)
                            ?: return@withBookLock NovelStageArtRunResult(
                                0, listOf("立绘「$name」" to "未找到角色外观描述")
                            )
                        val effectiveResolved = if (!promptOverride.isNullOrBlank()) {
                            resolved.copy(spritePrompt = promptOverride.trim())
                        } else resolved
                        when (val res = drawSprite(
                            bookId = bookId,
                            canonicalKey = canonical.key,
                            canonicalName = canonical.displayName,
                            resolved = effectiveResolved,
                            sizeOverride = sizeOverride,
                            beforePaidRequest = { !artCancelRequested.contains(bookId) }
                        )) {
                            is AssetDrawResult.Saved -> {
                                novelStageDao.saveAsset(
                                    StageArtAssetEntity(
                                        bookId = bookId,
                                        kind = res.asset.kind,
                                        name = res.asset.name,
                                        illustrationId = res.asset.illustrationId,
                                        prompt = res.asset.prompt,
                                        createdAt = System.currentTimeMillis()
                                    )
                                )
                                NovelStageArtRunResult(1, emptyList())
                            }
                            is AssetDrawResult.Failed -> NovelStageArtRunResult(0, listOf("立绘「${canonical.displayName}」" to res.message))
                            AssetDrawResult.Skipped -> NovelStageArtRunResult(0, emptyList())
                        }
                    }
                    else -> NovelStageArtRunResult(0, listOf(name to "不支持的素材类型"))
                }
            }
        } finally {
            if (job != null) artJobs.remove(bookId, job)
        }
    }

    /** 一键仅重试当前章处于「失败」状态的素材（不动已成功或未勾选开关的项）。 */
    suspend fun retryFailedArt(bookId: Long, chapterIndex: Int, owner: String = OWNER_READER): NovelStageArtRunResult {
        artCancelRequested.remove(bookId)
        val snapshot = observeStatus(bookId, chapterIndex, owner).first()
        val failedItems = snapshot.failedArtItems
        if (failedItems.isEmpty()) return NovelStageArtRunResult(0, emptyList())
        var generated = 0
        val failures = mutableListOf<Pair<String, String>>()
        for (item in failedItems) {
            if (artCancelRequested.contains(bookId)) break
            val r = retrySingleArt(bookId, chapterIndex, item.kind, item.name)
            generated += r.generatedCount
            failures += r.failures
        }
        return NovelStageArtRunResult(generated, failures)
    }

    /** 用户确认「生成新服装立绘」后执行单次人物换装生图，绝不在整理阶段自动触发。 */
    suspend fun confirmOutfitSprite(bookId: Long, pending: NovelPendingOutfit): NovelStageArtRunResult =
        withBookLock(LockKey.ART, bookId) {
            val existing = resolvedArtListLocked(bookId)
            if (hasOutfitVariant(existing, pending.signature)) {
                return@withBookLock NovelStageArtRunResult(0, emptyList())
            }
            val profiles = loadCastAppearanceProfiles(bookId)
            val allMarks = novelStageDao.getMarksBefore(bookId, Int.MAX_VALUE)
            val directory = buildCastDirectory(bookId, allMarks, profiles)
            val canonical = directory.resolve(pending.characterName)
            val profile = profiles.firstOrNull {
                TapVoiceRoleNames.matches(it.name, it.aliases, canonical.displayName) ||
                    it.characterKey == canonical.key
            }
            val looksPart = canonical.looksPrompt.ifBlank { profile?.appearance.orEmpty() }
            val prompt = listOf(looksPart, pending.outfit, SPRITE_SCENE)
                .filter(String::isNotBlank)
                .joinToString(", ")
            val artKey = ArtRuntimeKey(ASSET_SPRITE_OUTFIT, pending.signature)
            when (val outcome = generateArtTracked(
                bookId = bookId,
                artKey = artKey,
                chapterIndex = null,
                charOffset = null,
                sourceText = "",
                prompt = prompt,
                size = SPRITE_SIZE,
                castKeys = profile?.characterKey?.let(::listOf),
                beforePaidRequest = { true }
            )) {
                is ArtGenerationOutcome.Generated -> {
                    novelStageDao.saveAsset(
                        StageArtAssetEntity(
                            bookId = bookId,
                            kind = ASSET_SPRITE_OUTFIT,
                            name = "${pending.characterKey}@${pending.chapterIndex}#${pending.signature}",
                            illustrationId = outcome.illustrationId,
                            prompt = "${pending.chapterIndex}|${pending.signature}|${pending.outfit}",
                            createdAt = System.currentTimeMillis()
                        )
                    )
                    NovelStageArtRunResult(1, emptyList())
                }
                is ArtGenerationOutcome.Failed ->
                    NovelStageArtRunResult(0, listOf("新服装立绘「${pending.characterName}」" to outcome.message))
                ArtGenerationOutcome.Skipped -> NovelStageArtRunResult(0, emptyList())
            }
        }

    /** 用户选择「沿用现有立绘」后记录忽略标记，后续不再对同一套服装重复提示。 */
    suspend fun ignoreOutfitChange(bookId: Long, pending: NovelPendingOutfit) {
        settingsRepository.ignoreNovelOutfit(bookId, pending.signature)
    }

    /** 一键将当前积压的待确认新服装全部标记为沿用现有立绘，返回实际清空的去重数量。 */
    suspend fun ignoreAllPendingOutfits(bookId: Long, outfits: Collection<NovelPendingOutfit>): Int =
        outfits.map { it.signature }.distinct().onEach { settingsRepository.ignoreNovelOutfit(bookId, it) }.size

    private suspend fun runBatchMark(
        bookId: Long,
        startChapterIndex: Int,
        endChapterIndex: Int,
        generateArt: Boolean,
        owner: String = OWNER_READER
    ) {
        val chapters = runCatching { libraryRepository.getChapters(bookId) }.getOrDefault(emptyList())
        if (chapters.isEmpty()) return
        val last = chapters.lastIndex
        val from = startChapterIndex.coerceIn(0, last)
        val to = endChapterIndex.coerceIn(from, last)
        val indices = (from..to).toList()
        val settings = settingsRepository.stageSettings.first().normalized()
        batchStates.update { map ->
            map + (
                bookId to NovelStageBatchState(
                    bookId = bookId,
                    startChapterIndex = from,
                    endChapterIndex = to,
                    completed = 0,
                    total = indices.size,
                    failed = 0,
                    currentChapterIndex = from,
                    active = true
                )
            )
        }
        val queue = ArrayDeque(indices)
        try {
            coroutineScope {
                repeat(minOf(settings.novelParallel, queue.size)) {
                    launch {
                        while (true) {
                            val chapterIndex = synchronized(queue) {
                                if (queue.isEmpty()) null else queue.removeFirst()
                            } ?: break
                            batchStates.update { map ->
                                val prev = map[bookId] ?: return@update map
                                map + (bookId to prev.copy(currentChapterIndex = chapterIndex))
                            }
                            var chapterError: String? = null
                            try {
                                val outcome = markDirector.markChapter(bookId, chapterIndex)
                                if (outcome is NovelMarkOutcome.Failed) {
                                    chapterError = outcome.message
                                } else if (generateArt) {
                                    val artResult = prepareArt(bookId, chapterIndex, urgent = false, allowAnyChapter = true, owner = owner)
                                    if (artResult.failures.isNotEmpty()) {
                                        val first = artResult.failures.first()
                                        chapterError = "${first.first}：${first.second}"
                                    }
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                chapterError = readableArtError(error)
                            }
                            batchStates.update { map ->
                                val prev = map[bookId] ?: return@update map
                                map + (
                                    bookId to prev.copy(
                                        completed = prev.completed + 1,
                                        failed = prev.failed + if (chapterError != null) 1 else 0,
                                        lastError = chapterError ?: prev.lastError
                                    )
                                )
                            }
                        }
                    }
                }
            }
        } finally {
            batchStates.update { map ->
                val prev = map[bookId] ?: return@update map
                map + (bookId to prev.copy(active = false))
            }
        }
    }

    private suspend fun prepareAround(bookId: Long, current: Int, owner: String = OWNER_READER) {
        val settings = settingsRepository.stageSettings.first().normalized()
        val last = runCatching { libraryRepository.getChapters(bookId).lastIndex }.getOrDefault(-1)
        if (current > last) return
        if (!settings.novelMarking) {
            prepareArt(bookId, current, urgent = true, owner = owner)
            return
        }

        val ahead = minOf(last, current + settings.novelAhead)
        val queue = ArrayDeque<Int>()
        queue.addLast(current)
        for (chapterIndex in current + 1..ahead) queue.addLast(chapterIndex)
        val currentReady = CompletableDeferred<Unit>()
        coroutineScope {
            repeat(minOf(settings.novelParallel, queue.size)) {
                launch {
                    while (true) {
                        val chapterIndex = synchronized(queue) {
                            if (queue.isEmpty()) null else queue.removeFirst()
                        } ?: break
                        val urgent = chapterIndex == current
                        try {
                            markChapter(bookId, chapterIndex)
                            if (urgent || settings.novelPregenerateArt) {
                                if (!urgent) currentReady.await()
                                prepareArt(bookId, chapterIndex, urgent = urgent, owner = owner)
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            logFailure("第 ${chapterIndex + 1} 章整理或出图失败", error)
                        } finally {
                            if (urgent) currentReady.complete(Unit)
                        }
                    }
                }
            }
        }
    }

    private suspend fun markChapter(bookId: Long, chapterIndex: Int) {
        val outcome = markDirector.markChapter(bookId, chapterIndex)
        if (outcome is NovelMarkOutcome.Failed) {
            logFailure("第 ${chapterIndex + 1} 章整理失败：${outcome.message}", null)
        }
    }

    /** 新角色、CG、场景与立绘都在整理成功后按模式与开关处理；立绘跨章按唯一身份去重。 */
    private suspend fun prepareArt(
        bookId: Long,
        chapterIndex: Int,
        urgent: Boolean,
        allowAnyChapter: Boolean = false,
        owner: String = OWNER_READER
    ): NovelStageArtRunResult = withBookLock(LockKey.ART, bookId) {
        val entity = novelStageDao.getMark(bookId, chapterIndex)
            ?.takeIf { it.status == NovelMarkDirector.STATUS_DONE }
            ?: return@withBookLock NovelStageArtRunResult(0, emptyList())
        val marks = NovelMarksCodec.decode(entity.marksJson)
            ?: return@withBookLock NovelStageArtRunResult(0, emptyList())
        val chapter = libraryRepository.getChapter(bookId, chapterIndex)
            ?: return@withBookLock NovelStageArtRunResult(0, emptyList())
        val body = readBody(bookId, chapterIndex)
            ?: return@withBookLock NovelStageArtRunResult(0, emptyList())
        val paragraphs = NovelChapterText.paragraphs(body, chapter.title)
        val revision = runCatching { libraryRepository.bookTextRevision(bookId) }.getOrNull()
            ?: return@withBookLock NovelStageArtRunResult(0, emptyList())
        if (entity.sourceRevision != revision) return@withBookLock NovelStageArtRunResult(0, emptyList())

        runCatching { audiobookRepository.mergeMissingRoles(bookId, marks.cast) }
            .onFailure { if (it is CancellationException) throw it; logFailure("合并角色失败", it) }

        val profiles = loadCastAppearanceProfiles(bookId)
        val allMarks = novelStageDao.getMarksBefore(bookId, Int.MAX_VALUE)
        val directory = buildCastDirectory(bookId, allMarks, profiles)
        val settings = settingsRepository.stageSettings.first().normalized()
        var generatedCount = 0
        val failures = mutableListOf<Pair<String, String>>()

        if (urgent || settings.novelPregenerateArt) {
            val assets = resolvedArtListLocked(bookId)
            for (need in artNeedsLocked(marks, assets, profiles, directory, settings, owner)) {
                if (urgent && !allowAnyChapter && !isCurrentChapter(bookId, chapterIndex)) break
                val stillNeeded: suspend () -> Boolean = {
                    val current = novelStageDao.getMark(bookId, chapterIndex)
                    current?.status == NovelMarkDirector.STATUS_DONE &&
                        current.sourceRevision == revision &&
                        current.marksJson == entity.marksJson &&
                        (!urgent || allowAnyChapter || isCurrentChapter(bookId, chapterIndex))
                }
                val assetResult = when (need.kind) {
                    ASSET_BACKGROUND -> drawAsset(bookId, ASSET_BACKGROUND, need.name, stillNeeded) {
                        drawBackground(bookId, need.name, beforePaidRequest = stillNeeded)
                    }
                    ASSET_SPRITE -> {
                        val canonical = directory.resolve(need.name, marks)
                        val latestAssets = resolvedArtListLocked(bookId)
                        if (findBaseSpriteAsset(latestAssets, canonical) != null) {
                            AssetDrawResult.Skipped
                        } else {
                            resolveSpritePrompt(marks, canonical.displayName, profiles)?.let { resolved ->
                                drawSprite(bookId, canonical.key, canonical.displayName, resolved, beforePaidRequest = stillNeeded)
                            }
                        }
                    }
                    else -> null
                }
                when (assetResult) {
                    is AssetDrawResult.Saved -> {
                        novelStageDao.saveAsset(
                            StageArtAssetEntity(
                                bookId = bookId,
                                kind = assetResult.asset.kind,
                                name = assetResult.asset.name,
                                illustrationId = assetResult.asset.illustrationId,
                                prompt = assetResult.asset.prompt,
                                createdAt = System.currentTimeMillis()
                            )
                        )
                        generatedCount++
                    }
                    is AssetDrawResult.Failed -> {
                        val label = if (need.kind == ASSET_BACKGROUND) "背景「${need.name}」" else "立绘「${need.name}」"
                        failures += label to assetResult.message
                    }
                    AssetDrawResult.Skipped, null -> Unit
                }
            }
        }

        val cg = marks.cg
        val latest = novelStageDao.getMark(bookId, chapterIndex)
            ?: return@withBookLock NovelStageArtRunResult(generatedCount, failures)
        if (latest.cgIllustrationId != null && !isValidCg(bookId, chapterIndex, latest.cgIllustrationId)) {
            novelStageDao.saveMark(latest.copy(cgIllustrationId = null, updatedAt = System.currentTimeMillis()))
        }
        val cgId = latest.cgIllustrationId?.takeIf { id ->
            isValidCg(bookId, chapterIndex, id)
        }
        if (settings.novelCg && cg != null && cgId == null) {
            val valid = novelStageDao.getMark(bookId, chapterIndex)?.let {
                it.status == NovelMarkDirector.STATUS_DONE &&
                    it.sourceRevision == revision &&
                    it.marksJson == entity.marksJson
            } == true
            if (valid && (allowAnyChapter || isCurrentChapter(bookId, chapterIndex)) &&
                paragraphs.getOrNull(cg.paragraphNo - 1) != null
            ) {
                val cgOutcome = withChapterLock(LockKey.CG, bookId, chapterIndex) {
                    val before = novelStageDao.getMark(bookId, chapterIndex) ?: return@withChapterLock ArtGenerationOutcome.Skipped
                    if (before.cgIllustrationId?.let { id -> isValidCg(bookId, chapterIndex, id) } == true ||
                        before.marksJson != entity.marksJson ||
                        before.sourceRevision != revision
                    ) return@withChapterLock ArtGenerationOutcome.Skipped
                    val stillCurrent: suspend () -> Boolean = {
                        val now = novelStageDao.getMark(bookId, chapterIndex)
                        now?.status == NovelMarkDirector.STATUS_DONE &&
                            now.sourceRevision == revision &&
                            now.marksJson == before.marksJson &&
                            (allowAnyChapter || isCurrentChapter(bookId, chapterIndex))
                    }
                    val castKeys = matchedChapterCastKeys(marks, profiles)
                    val outcome = drawCg(
                        bookId, chapterIndex, paragraphs, cg.paragraphNo, cg.description, castKeys, beforePaidRequest = stillCurrent
                    )
                    val after = novelStageDao.getMark(bookId, chapterIndex) ?: return@withChapterLock outcome
                    if (outcome is ArtGenerationOutcome.Generated &&
                        after.status == NovelMarkDirector.STATUS_DONE &&
                        after.sourceRevision == revision &&
                        after.marksJson == before.marksJson
                    ) {
                        novelStageDao.saveMark(
                            after.copy(cgIllustrationId = outcome.illustrationId, updatedAt = System.currentTimeMillis())
                        )
                    }
                    outcome
                }
                when (cgOutcome) {
                    is ArtGenerationOutcome.Generated -> {
                        generatedCount++
                        runCatching { android.util.Log.i(TAG, "第 ${chapterIndex + 1} 章 CG 已生成：${cgOutcome.illustrationId}") }
                    }
                    is ArtGenerationOutcome.Failed -> failures += "章节 CG" to cgOutcome.message
                    ArtGenerationOutcome.Skipped -> Unit
                }
            }
        }
        NovelStageArtRunResult(generatedCount, failures)
    }

    private sealed interface AssetDrawResult {
        data class Saved(val asset: GeneratedAsset) : AssetDrawResult
        data class Failed(val message: String) : AssetDrawResult
        data object Skipped : AssetDrawResult
    }

    private suspend fun drawAsset(
        bookId: Long,
        kind: String,
        name: String,
        beforePaidRequest: suspend () -> Boolean,
        draw: suspend () -> AssetDrawResult
    ): AssetDrawResult {
        val existing = novelStageDao.getAsset(bookId, kind, name)
        if (existing != null) {
            val image = illustrations.get(existing.illustrationId)
            if (image != null && image.bookId == bookId) return AssetDrawResult.Skipped
            novelStageDao.deleteAsset(bookId, kind, name)
        }
        if (!beforePaidRequest()) return AssetDrawResult.Skipped
        return draw()
    }

    private suspend fun drawBackground(
        bookId: Long,
        place: String,
        promptOverride: String? = null,
        sizeOverride: String? = null,
        beforePaidRequest: suspend () -> Boolean
    ): AssetDrawResult {
        val prompt = promptOverride?.takeIf(String::isNotBlank)?.trim() ?: backgroundPrompt(place)
        return when (val outcome = generateArtTracked(
            bookId = bookId,
            artKey = ArtRuntimeKey(ASSET_BACKGROUND, place),
            taskLabel = "背景「$place」",
            chapterIndex = null,
            charOffset = null,
            sourceText = "",
            prompt = prompt,
            size = sizeOverride?.takeIf(String::isNotBlank) ?: BACKGROUND_SIZE,
            castKeys = null,
            beforePaidRequest = beforePaidRequest
        )) {
            is ArtGenerationOutcome.Generated -> AssetDrawResult.Saved(
                GeneratedAsset(ASSET_BACKGROUND, place, outcome.illustrationId, prompt)
            )
            is ArtGenerationOutcome.Failed -> AssetDrawResult.Failed(outcome.message)
            ArtGenerationOutcome.Skipped -> AssetDrawResult.Skipped
        }
    }

    private suspend fun drawSprite(
        bookId: Long,
        canonicalKey: String,
        canonicalName: String,
        resolved: CastAppearanceProfile,
        sizeOverride: String? = null,
        beforePaidRequest: suspend () -> Boolean
    ): AssetDrawResult {
        val prompt = resolved.spritePrompt
        return when (val outcome = generateArtTracked(
            bookId = bookId,
            artKey = ArtRuntimeKey(ASSET_SPRITE, canonicalKey),
            taskLabel = "立绘「$canonicalName」",
            chapterIndex = null,
            charOffset = null,
            sourceText = "",
            prompt = prompt,
            size = sizeOverride?.takeIf(String::isNotBlank) ?: SPRITE_SIZE,
            castKeys = resolved.characterKey?.let(::listOf),
            beforePaidRequest = beforePaidRequest
        )) {
            is ArtGenerationOutcome.Generated -> AssetDrawResult.Saved(
                GeneratedAsset(ASSET_SPRITE, canonicalName, outcome.illustrationId, prompt)
            )
            is ArtGenerationOutcome.Failed -> AssetDrawResult.Failed(outcome.message)
            ArtGenerationOutcome.Skipped -> AssetDrawResult.Skipped
        }
    }

    private suspend fun drawCg(
        bookId: Long,
        chapterIndex: Int,
        paragraphs: List<NovelChapterParagraph>,
        paragraphNo: Int,
        description: String,
        castKeys: List<String>?,
        promptOverride: String? = null,
        sizeOverride: String? = null,
        beforePaidRequest: suspend () -> Boolean
    ): ArtGenerationOutcome {
        if (paragraphs.getOrNull(paragraphNo - 1) == null) return ArtGenerationOutcome.Skipped
        val paragraph = paragraphs[paragraphNo - 1]
        val moment = NovelChapterText.momentOf(paragraphs, paragraphNo)
        val prompt = promptOverride?.takeIf(String::isNotBlank)?.trim()?.let { "$it\n\n$moment" }
            ?: "$description\n\n$moment"
        return generateArtTracked(
            bookId = bookId,
            artKey = ArtRuntimeKey(ASSET_CG, chapterIndex.toString()),
            taskLabel = "第 ${chapterIndex + 1} 章 CG",
            chapterIndex = chapterIndex,
            charOffset = paragraph.start,
            sourceText = moment,
            prompt = prompt,
            size = sizeOverride?.takeIf(String::isNotBlank),
            castKeys = castKeys,
            beforePaidRequest = beforePaidRequest
        )
    }

    private fun backgroundPrompt(place: String): String =
        "A visual novel background of $place: the empty place, a wide eye-level view, soft natural light. No people."

    private suspend fun generateArtTracked(
        bookId: Long,
        artKey: ArtRuntimeKey,
        chapterIndex: Int?,
        charOffset: Int?,
        sourceText: String,
        prompt: String,
        size: String?,
        castKeys: List<String>?,
        taskLabel: String? = null,
        beforePaidRequest: suspend () -> Boolean
    ): ArtGenerationOutcome {
        if (artCancelRequested.contains(bookId) || !beforePaidRequest()) return ArtGenerationOutcome.Skipped
        val displayLabel = taskLabel ?: when (artKey.kind) {
            ASSET_CG -> "章节 CG"
            ASSET_BACKGROUND -> "背景「${artKey.key}」"
            ASSET_SPRITE, ASSET_SPRITE_OUTFIT -> "立绘"
            else -> artKey.key
        }
        updateArtRuntime(bookId) {
            copy(
                activeKeys = activeKeys + artKey,
                failures = failures - artKey,
                activeTaskLabel = displayLabel
            )
        }
        return try {
            val purpose = com.mozhi.reader.core.media.ImagePurpose.fromTask(artKey.kind); val dispatch = imageApiSettings.currentGenerationDispatchSettings()
            val modelId = if (dispatch.enabled) null else imageApiSettings.categoryPresetId(purpose)
            val recipe = imageConsistencyRepository.plan(bookId, chapterIndex, prompt, castKeys = castKeys,
                size = size, generationPresetId = modelId, purpose = purpose).copy(automaticRouting = dispatch.enabled)
            val entity = mediaGeneration.get().generateIllustration(
                bookId = bookId,
                chapterIndex = chapterIndex,
                charOffset = charOffset,
                sourceText = sourceText,
                prompt = prompt,
                personaId = null,
                textAnchorJson = "",
                persist = true,
                beforePaidRequest = { !artCancelRequested.contains(bookId) && beforePaidRequest() },
                recipe = recipe,
                size = size,
                castKeys = castKeys,
                automation = true
            )
            ArtGenerationOutcome.Generated(entity.id)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val message = readableArtError(error)
            logFailure("出图失败（${artKey.kind}:${artKey.key}）：$message", error)
            updateArtRuntime(bookId) {
                copy(failures = failures + (artKey to message))
            }
            ArtGenerationOutcome.Failed(message)
        } finally {
            updateArtRuntime(bookId) {
                val remaining = activeKeys - artKey
                copy(
                    activeKeys = remaining,
                    activeTaskLabel = if (remaining.isEmpty()) null else activeTaskLabel
                )
            }
        }
    }

    private fun updateArtRuntime(bookId: Long, transform: BookArtRuntime.() -> BookArtRuntime) {
        artRuntimeState.update { current ->
            val prev = current[bookId] ?: BookArtRuntime()
            current + (bookId to prev.transform())
        }
    }

    private fun clearFailure(bookId: Long, artKey: ArtRuntimeKey) {
        updateArtRuntime(bookId) { copy(failures = failures - artKey) }
    }

    private fun readableArtError(error: Throwable): String =
        error.message?.trim()?.takeIf { it.isNotEmpty() } ?: error.javaClass.simpleName

    private suspend fun loadCastAppearanceProfiles(bookId: Long): List<ProfileIndex> {
        val guideCharacters = runCatching { bookCharactersRepository.currentGuide(bookId)?.characters.orEmpty() }
            .getOrDefault(emptyList())
        val looks = runCatching { imageConsistencyRepository.looks(bookId) }
            .getOrDefault(emptyList())
        val lookByKey = looks.groupBy { it.characterKey }
        val profiles = mutableListOf<ProfileIndex>()
        for (person in guideCharacters) {
            val personLooks = lookByKey[person.identity].orEmpty()
            val latestLook = personLooks.maxByOrNull { it.sinceChapter }
            val appearance = listOfNotNull(
                latestLook?.tags?.takeIf(String::isNotBlank),
                latestLook?.natural?.takeIf(String::isNotBlank),
                person.manualDescription?.takeIf(String::isNotBlank),
                person.attributes.mapNotNull { it.value.takeIf(String::isNotBlank) }.joinToString(", ").takeIf(String::isNotBlank)
            ).firstOrNull().orEmpty()
            profiles += ProfileIndex(
                characterKey = person.identity,
                name = person.name,
                aliases = person.aliases.joinToString(","),
                appearance = appearance
            )
        }
        for (look in looks) {
            if (profiles.none { it.characterKey == look.characterKey }) {
                val appearance = look.tags.ifBlank { look.natural }
                profiles += ProfileIndex(
                    characterKey = look.characterKey,
                    name = look.name,
                    aliases = "",
                    appearance = appearance
                )
            }
        }
        return profiles
    }

    private data class ProfileIndex(
        val characterKey: String,
        val name: String,
        val aliases: String,
        val appearance: String
    )

    private fun resolveSpritePrompt(
        marks: NovelMarkResult,
        canonicalName: String,
        profiles: List<ProfileIndex>
    ): CastAppearanceProfile? {
        val cast = matchesCast(marks, canonicalName)
        val profile = profiles.firstOrNull { TapVoiceRoleNames.matches(it.name, it.aliases, canonicalName) }
        val castPrompt = cast?.let {
            listOf(it.looks, it.outfit).filter(String::isNotBlank).joinToString(", ")
        }.orEmpty()
        val appearance = castPrompt.ifBlank { profile?.appearance.orEmpty() }
        if (appearance.isBlank()) return null
        return CastAppearanceProfile(
            characterKey = profile?.characterKey,
            spritePrompt = listOf(appearance, SPRITE_SCENE).filter(String::isNotBlank).joinToString(", ")
        )
    }

    private fun matchedChapterCastKeys(
        marks: NovelMarkResult,
        profiles: List<ProfileIndex>
    ): List<String>? {
        if (profiles.isEmpty()) return null
        val speakers = marks.lines.values.flatten().mapNotNull { it?.who?.takeIf(String::isNotBlank) } +
            marks.cast.map { it.name }
        val keys = speakers.mapNotNull { speaker ->
            val canonical = NovelCastMarks.canonicalName(marks, speaker)
            profiles.firstOrNull { TapVoiceRoleNames.matches(it.name, it.aliases, canonical) }?.characterKey
        }.distinct()
        return keys.takeIf { it.isNotEmpty() }
    }

    private suspend fun readBody(bookId: Long, chapterIndex: Int): String? {
        val chapter = libraryRepository.getChapter(bookId, chapterIndex) ?: return null
        return withContext(Dispatchers.IO) {
            runCatching { libraryRepository.readChapterText(bookId, chapter) }.getOrNull()
        }
    }

    private fun isCurrentChapter(bookId: Long, chapterIndex: Int): Boolean =
        synchronized(sessions) {
            sessions.entries.any { (key, session) -> key.bookId == bookId && session.chapterIndex == chapterIndex }
        }

    private fun hasActiveSession(bookId: Long): Boolean = synchronized(sessions) {
        sessions.entries.any { (key, session) -> key.bookId == bookId && session.job.isActive }
    }

    private suspend fun isValidCg(bookId: Long, chapterIndex: Int, illustrationId: Long): Boolean =
        illustrations.get(illustrationId)?.let {
            it.bookId == bookId && it.chapterIndex == chapterIndex
        } == true

    private suspend fun resolvedArtListLocked(bookId: Long): List<StageArtAssetEntity> {
        val valid = mutableListOf<StageArtAssetEntity>()
        for (asset in novelStageDao.getAssets(bookId)) {
            val image = illustrations.get(asset.illustrationId)
            if (image == null || image.bookId != bookId) {
                novelStageDao.deleteAsset(bookId, asset.kind, asset.name)
            } else {
                valid += asset
            }
        }
        return valid
    }

    private suspend fun resolvedArtAssetsLocked(bookId: Long): Map<Pair<String, String>, IllustrationEntity> {
        val resolved = mutableMapOf<Pair<String, String>, IllustrationEntity>()
        for (asset in novelStageDao.getAssets(bookId)) {
            val image = illustrations.get(asset.illustrationId)
            if (image == null || image.bookId != bookId) {
                novelStageDao.deleteAsset(bookId, asset.kind, asset.name)
            } else {
                resolved[asset.kind to asset.name] = image
            }
        }
        return resolved
    }

    private data class CanonicalCharacter(
        val key: String,
        val displayName: String,
        val aliases: Set<String>,
        val looksPrompt: String,
        val baseOutfitPrompt: String
    ) {
        val aliasesCsv: String get() = aliases.joinToString(",")
    }

    private class CanonicalCastDirectory(private val entries: List<CanonicalCharacter>) {
        fun resolve(speaker: String, chapterMarks: NovelMarkResult? = null): CanonicalCharacter {
            val chapterCanonical = chapterMarks?.let { NovelCastMarks.canonicalName(it, speaker) } ?: speaker
            val hit = entries.firstOrNull { char ->
                TapVoiceRoleNames.matches(char.displayName, char.aliasesCsv, speaker) ||
                    TapVoiceRoleNames.matches(char.displayName, char.aliasesCsv, chapterCanonical)
            }
            if (hit != null) return hit
            val castEntry = chapterMarks?.cast?.firstOrNull {
                TapVoiceRoleNames.matches(it.name, it.aliases, speaker) ||
                    TapVoiceRoleNames.matches(it.name, it.aliases, chapterCanonical)
            }
            val aliases = (castEntry?.aliases.orEmpty().split(',', '，', ';', '；') + listOf(speaker, chapterCanonical))
                .map(String::trim)
                .filter(String::isNotEmpty)
                .toSet()
            return CanonicalCharacter(
                key = chapterCanonical,
                displayName = chapterCanonical,
                aliases = aliases,
                looksPrompt = castEntry?.looks.orEmpty(),
                baseOutfitPrompt = castEntry?.outfit.orEmpty()
            )
        }
    }

    private suspend fun buildCastDirectory(
        bookId: Long,
        markEntities: List<ChapterStageMarkEntity>,
        profiles: List<ProfileIndex>
    ): CanonicalCastDirectory = withContext(Dispatchers.Default) {
        val merged = mutableListOf<CanonicalCharacter>()
        fun upsert(key: String, name: String, aliasesRaw: String, looks: String, outfit: String) {
            val aliasSet = (aliasesRaw.split(',', '，', ';', '；') + listOf(name))
                .map(String::trim)
                .filter(String::isNotEmpty)
                .toSet()
            val idx = merged.indexOfFirst { existing ->
                existing.key == key ||
                    aliasSet.any { candidate -> TapVoiceRoleNames.matches(existing.displayName, existing.aliasesCsv, candidate) }
            }
            if (idx < 0) {
                merged += CanonicalCharacter(key, name, aliasSet, looks, outfit)
            } else {
                val prev = merged[idx]
                merged[idx] = prev.copy(
                    aliases = prev.aliases + aliasSet,
                    looksPrompt = prev.looksPrompt.ifBlank { looks },
                    baseOutfitPrompt = prev.baseOutfitPrompt.ifBlank { outfit }
                )
            }
        }
        for (p in profiles) {
            upsert(p.characterKey, p.name, p.aliases, p.appearance, "")
        }
        runCatching { audiobookRepository.getRoles(bookId) }.getOrDefault(emptyList())
            .filter { it.kind != "NARRATOR" }
            .forEach { role -> upsert(role.name, role.name, role.aliases, "", "") }
        for (entity in markEntities.sortedBy { it.chapterIndex }) {
            if (entity.status != NovelMarkDirector.STATUS_DONE) continue
            val decoded = NovelMarksCodec.decode(entity.marksJson) ?: continue
            for (entry in decoded.cast) {
                upsert(entry.name, entry.name, entry.aliases, entry.looks, entry.outfit)
            }
        }
        CanonicalCastDirectory(merged)
    }

    private fun findBaseSpriteAsset(assets: List<StageArtAssetEntity>, canonical: CanonicalCharacter): StageArtAssetEntity? =
        assets.firstOrNull { asset ->
            asset.kind == ASSET_SPRITE && (
                asset.name == canonical.key ||
                    asset.name == canonical.displayName ||
                    TapVoiceRoleNames.matches(canonical.displayName, canonical.aliasesCsv, asset.name)
                )
        }

    private fun findOutfitAsset(
        assets: List<StageArtAssetEntity>,
        canonical: CanonicalCharacter,
        chapterIndex: Int
    ): StageArtAssetEntity? {
        val prefix = "${canonical.key}@"
        return assets.filter { it.kind == ASSET_SPRITE_OUTFIT && it.name.startsWith(prefix) }
            .mapNotNull { asset ->
                val since = asset.prompt.substringBefore('|').toIntOrNull() ?: return@mapNotNull null
                if (since <= chapterIndex) since to asset else null
            }
            .maxWithOrNull(compareBy<Pair<Int, StageArtAssetEntity>> { it.first }.thenBy { it.second.createdAt })
            ?.second
    }

    private fun hasOutfitVariant(assets: List<StageArtAssetEntity>, signature: String): Boolean =
        assets.any { it.kind == ASSET_SPRITE_OUTFIT && it.name.endsWith("#$signature") }

    private fun collectPendingOutfits(
        bookId: Long,
        currentChapterIndex: Int,
        marksEntities: List<ChapterStageMarkEntity>,
        validAssets: List<StageArtAssetEntity>,
        directory: CanonicalCastDirectory,
        ignoredOutfits: Set<String>
    ): List<NovelPendingOutfit> {
        val result = mutableListOf<NovelPendingOutfit>()
        val seenSignatures = mutableSetOf<String>()
        val ordered = marksEntities
            .filter { it.status == NovelMarkDirector.STATUS_DONE }
            .sortedWith(
                compareBy<ChapterStageMarkEntity> { if (it.chapterIndex == currentChapterIndex) 0 else 1 }
                    .thenBy { kotlin.math.abs(it.chapterIndex - currentChapterIndex) }
            )
        for (entity in ordered) {
            val marks = NovelMarksCodec.decode(entity.marksJson) ?: continue
            for (change in marks.outfits) {
                val canonical = directory.resolve(change.name, marks)
                // 只对已经存在基础立绘的角色提示新服装选择；还没基础立绘的先画基础立绘即可。
                val baseSprite = findBaseSpriteAsset(validAssets, canonical) ?: continue
                if (sameOutfitDescription(canonical.baseOutfitPrompt, change.outfit) ||
                    sameOutfitDescription(baseSprite.prompt, change.outfit)
                ) continue
                val signature = outfitSignature(canonical.key, change.outfit)
                if (!seenSignatures.add(signature)) continue
                if ("$bookId:$signature" in ignoredOutfits) continue
                if (hasOutfitVariant(validAssets, signature)) continue
                result += NovelPendingOutfit(
                    characterKey = canonical.key,
                    characterName = canonical.displayName,
                    chapterIndex = entity.chapterIndex,
                    outfit = change.outfit,
                    summary = change.summary.ifBlank { change.outfit },
                    signature = signature
                )
            }
        }
        return result
    }

    private fun sameOutfitDescription(basePromptOrOutfit: String, newOutfit: String): Boolean {
        val baseTokens = normalizeOutfitTokens(basePromptOrOutfit)
        val newTokens = normalizeOutfitTokens(newOutfit)
        if (baseTokens.isEmpty() || newTokens.isEmpty()) return false
        return newTokens.all { it in baseTokens }
    }

    private fun normalizeOutfitTokens(raw: String): Set<String> =
        raw.lowercase()
            .split(',', '，', ';')
            .map { it.trim().replace('_', ' ') }
            .filter { it.length >= 2 }
            .toSet()

    private fun outfitSignature(canonicalKey: String, outfit: String): String {
        val normalized = normalizeOutfitTokens(outfit).sorted().joinToString(",")
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest("$canonicalKey|$normalized".toByteArray())
            .take(8)
            .joinToString("") { "%02x".format(it) }
        return digest
    }

    private fun matchesCast(marks: NovelMarkResult, speaker: String): NovelCastMark? =
        marks.cast.firstOrNull { TapVoiceRoleNames.matches(it.name, it.aliases, speaker) }

    internal fun activeSessionCountForTest(): Int = synchronized(sessions) { sessions.size }

    internal fun hasActiveSessionForTest(bookId: Long): Boolean = synchronized(sessions) {
        sessions.entries.any { (key, session) -> key.bookId == bookId && session.job.isActive }
    }

    private data class GeneratedAsset(
        val kind: String,
        val name: String,
        val illustrationId: Long,
        val prompt: String
    )

    private fun logFailure(message: String, error: Throwable?) {
        runCatching {
            if (error == null) android.util.Log.w(TAG, message)
            else android.util.Log.w(TAG, "$message：${error.javaClass.simpleName}")
        }
    }

    companion object {
        const val OWNER_READER = "reader"
        const val OWNER_STAGE = "stage"
        const val OWNER_VISUAL_NOVEL = com.mozhi.reader.core.datastore.StageSettings.OWNER_VISUAL_NOVEL
        const val ASSET_CG = "CG"
        const val ASSET_BACKGROUND = "BACKGROUND"
        const val ASSET_SPRITE = "SPRITE"
        const val ASSET_SPRITE_OUTFIT = "SPRITE_OUTFIT"
        private const val BACKGROUND_SIZE = "1216x832"
        private const val SPRITE_SIZE = "832x1216"
        private const val SPRITE_SCENE = "solo, upper body, cowboy shot, looking at viewer, standing, simple background, white background, full color"
        private const val TAG = "NovelStage"
    }
}
