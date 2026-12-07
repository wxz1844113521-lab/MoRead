package com.mozhi.reader.ai.novel

import com.mozhi.reader.ai.client.AiClientException
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatRole
import com.mozhi.reader.ai.knowledge.BookCharactersRepository
import com.mozhi.reader.core.database.dao.NovelStageDao
import com.mozhi.reader.core.database.dao.TtsVoiceDao
import com.mozhi.reader.core.database.entity.ChapterStageMarkEntity
import com.mozhi.reader.core.database.entity.ModelRole
import com.mozhi.reader.core.library.AudiobookRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.novel.NovelCastMark
import com.mozhi.reader.core.novel.NovelCastMarks
import com.mozhi.reader.core.novel.NovelChapterParagraph
import com.mozhi.reader.core.novel.NovelChapterText
import com.mozhi.reader.core.novel.NovelKnownCast
import com.mozhi.reader.core.novel.NovelMarkPrompt
import com.mozhi.reader.core.novel.NovelMarkResult
import com.mozhi.reader.core.novel.NovelMarks
import com.mozhi.reader.core.novel.NovelMarksCodec
import com.mozhi.reader.core.novel.NovelVoiceOffer
import com.mozhi.reader.core.speech.TapVoiceRoleNames
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 一章整理的结果。 */
sealed interface NovelMarkOutcome {
    data class Success(val marks: NovelMarkResult) : NovelMarkOutcome
    /** 已有可用的整理结果，未重新请求。 */
    data object Unchanged : NovelMarkOutcome
    data class Failed(val message: String) : NovelMarkOutcome
}

/**
 * 读小说的章节整理导演（移植自 CicaTavern server/novel-vn.mjs 的 markChapter，AGPL-3.0）：
 * 用廉价模型把一章读一遍，回答每处引号谁在说、什么表情，故事移到哪，新出现的人物长什么样，
 * 以及哪一幕最值得画一张 CG。结果存进 chapter_stage_marks，供叠加层与舞台使用。
 *
 * 与 Cica 一致：长章按约 12000 字切片逐片整理；一片的形状不对会再问一次；整章失败按
 * 5/15/40 秒重试三次；配置类错误（没 Key、没模型）不重试。
 */
@Singleton
class NovelMarkDirector @Inject constructor(
    private val clientFactory: dagger.Lazy<AiClientFactory>,
    private val libraryRepository: LibraryRepository,
    private val audiobookRepository: AudiobookRepository,
    private val bookCharactersRepository: BookCharactersRepository,
    private val ttsVoiceDao: TtsVoiceDao,
    private val novelStageDao: NovelStageDao
) {
    private val chapterLocks = mutableMapOf<Pair<Long, Int>, Mutex>()
    private val locksGuard = Mutex()
    private val castLocks = mutableMapOf<Long, Mutex>()
    /** 本次进程内已重试过的失败章；翻回同一章不循环请求，离开阅读器后可再试。 */
    private val failedAttempts = mutableSetOf<Pair<Long, Int>>()

    private suspend fun lockFor(bookId: Long, chapterIndex: Int): Mutex = locksGuard.withLock {
        chapterLocks.getOrPut(bookId to chapterIndex) { Mutex() }
    }

    private suspend fun castLockFor(bookId: Long): Mutex = locksGuard.withLock {
        castLocks.getOrPut(bookId) { Mutex() }
    }

    /**
     * 整理一章。[force] 为 true 时忽略已有结果重新整理（对应 Cica 的「重新整理」）。
     * 同一章串行，不同章可以并发；写角色名册时单独串行，避免覆盖彼此新增的人物。
     */
    suspend fun markChapter(bookId: Long, chapterIndex: Int, force: Boolean = false): NovelMarkOutcome =
        lockFor(bookId, chapterIndex).withLock {
            val key = bookId to chapterIndex
            if (!force && key in failedAttempts) return@withLock NovelMarkOutcome.Failed("本章此前整理失败，可重新整理")
            val outcome = markChapterLocked(bookId, chapterIndex, force)
            when (outcome) {
                is NovelMarkOutcome.Failed -> failedAttempts += key
                is NovelMarkOutcome.Success, NovelMarkOutcome.Unchanged -> failedAttempts -= key
            }
            outcome
        }

    /** 阅读器不再看这本书时清掉失败熔断，下次进入按已有结果或新请求恢复。 */
    fun resetFailures(bookId: Long) {
        failedAttempts.removeAll { it.first == bookId }
    }

    /** Workbench acquires a bounded proposal without publishing marks or changing casting. */
    suspend fun analyzeChapter(bookId: Long, chapterIndex: Int, scopeEnd: Int): NovelMarkOutcome =
        lockFor(bookId, chapterIndex).withLock {
            markChapterLocked(bookId, chapterIndex, force = true, scopeEnd = scopeEnd, publish = false)
        }

    private suspend fun markChapterLocked(
        bookId: Long, chapterIndex: Int, force: Boolean,
        scopeEnd: Int = Int.MAX_VALUE, publish: Boolean = true
    ): NovelMarkOutcome {
        val revision = runCatching { libraryRepository.bookTextRevision(bookId) }.getOrElse {
            return NovelMarkOutcome.Failed("读不到这本书的正文")
        }
        val existing = novelStageDao.getMark(bookId, chapterIndex)
        if (!force && existing != null && existing.status == STATUS_DONE && existing.sourceRevision == revision && existing.scopeEnd >= scopeEnd) {
            return NovelMarkOutcome.Unchanged
        }

        val book = libraryRepository.getBook(bookId) ?: return NovelMarkOutcome.Failed("书籍不存在")
        val chapter = libraryRepository.getChapter(bookId, chapterIndex)
            ?: return NovelMarkOutcome.Failed("没有这一章")
        val body = runCatching { libraryRepository.readChapterText(bookId, chapter) }.getOrElse {
            return NovelMarkOutcome.Failed("读不到这一章的正文")
        }
        val boundedBody = com.mozhi.reader.core.retrieval.ReadingScope.upto(chapterIndex, scopeEnd)
            .readableText(chapterIndex, body)
        val paragraphs = NovelChapterText.paragraphs(boundedBody, chapter.title)
        if (paragraphs.isEmpty()) {
            if (publish) saveMarks(bookId, chapterIndex, revision, NovelMarkResult(emptyMap(), emptyList(), emptyList(), null))
            return NovelMarkOutcome.Success(NovelMarkResult(emptyMap(), emptyList(), emptyList(), null))
        }

        val voices = voiceOffers()
        val voiceRefs = voices.map { it.ref }.toSet()
        val previousMarks = knownMarks(bookId, chapterIndex)
        val basePlaces = NovelMarks.placesBefore(previousMarks, chapterIndex)
        var baseCast = knownCast(bookId, chapterIndex)

        var marks: NovelMarkResult? = null
        var failure: String? = null
        for (attempt in 0 until TRIES) {
            try {
                baseCast = castLockFor(bookId).withLock { knownCast(bookId, chapterIndex) }
                marks = markPieces(
                    bookId, chapterIndex, book.title, chapter.title, paragraphs,
                    baseCast, basePlaces, voices, voiceRefs, syncCast = publish
                )
                break
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failure = error.message ?: "整理失败"
                if (isLasting(error)) break
                if (attempt < TRIES - 1) delay(WAITS_MS[attempt])
            }
        }

        return if (marks != null) {
            if (publish) saveMarks(bookId, chapterIndex, revision, marks)
            NovelMarkOutcome.Success(marks)
        } else {
            if (publish) saveFailure(bookId, chapterIndex, revision, existing, failure ?: "没整理成")
            NovelMarkOutcome.Failed(failure ?: "没整理成")
        }
    }

    /** 一章的各片逐片整理；片内形状不对再问一次，仍不对则整章算失败。 */
    private suspend fun markPieces(
        bookId: Long,
        chapterIndex: Int,
        bookTitle: String,
        chapterTitle: String,
        paragraphs: List<NovelChapterParagraph>,
        initialCast: List<NovelKnownCast>,
        basePlaces: List<String>,
        voices: List<NovelVoiceOffer>,
        voiceRefs: Set<String>,
        syncCast: Boolean = true
    ): NovelMarkResult {
        var baseCast = initialCast
        val resolved = clientFactory.get().forRole(ModelRole.CHEAP)
        val found = mutableListOf<NovelMarkResult>()
        // 本章前面片里新出现的人物与地点，供后面的片沿用名字。
        val chapterCast = mutableListOf<NovelCastMark>()
        val chapterPlaces = mutableListOf<String>()
        for (piece in NovelChapterText.piecesOf(paragraphs)) {
            val from = piece.first
            val to = piece.last + 1
            val known = castLockFor(bookId).withLock { knownCast(bookId, chapterIndex) }
            if (from == 0 || known != baseCast) baseCast = known
            val cast = baseCast + chapterCast.map { NovelKnownCast(it.name, it.aliases, it.pick) }
            val places = basePlaces + chapterPlaces
            val content = NovelMarkPrompt.userContent(
                bookTitle, chapterTitle, paragraphs, from, to, cast, places, voices
            )
            var pieceMarks: NovelMarkResult? = null
            for (again in 0 until 2) {
                if (pieceMarks != null) break
                val raw = resolved.client.chat(
                    listOf(
                        ChatMessage(ChatRole.SYSTEM, NovelMarkPrompt.SYSTEM),
                        ChatMessage(ChatRole.USER, content)
                    ),
                    options = resolved.options.copy(maxTokens = NovelMarkPrompt.MAX_TOKENS, reasoning = null)
                )
                pieceMarks = NovelMarks.read(raw, from, to, voiceRefs)
            }
            if (pieceMarks == null) throw NovelMarkFormatException()
            found += pieceMarks
            if (syncCast) castLockFor(bookId).withLock {
                audiobookRepository.mergeMissingRoles(bookId, pieceMarks.withCanonicalCast().cast)
            }
            chapterCast += pieceMarks.withCanonicalCast().cast
            chapterPlaces += pieceMarks.places.map { it.place }
        }
        return NovelMarks.join(found).withCanonicalCast()
    }

    /** 可挑的音色：TTS 音色库里的，ref 用「供应商:音色 id」。 */
    private suspend fun voiceOffers(): List<NovelVoiceOffer> =
        ttsVoiceDao.getVoices().take(NovelMarkPrompt.MAX_VOICES).map { voice ->
            NovelVoiceOffer(
                ref = "${voice.providerHint}:${voice.voiceId}",
                label = NovelMarks.clip("${voice.providerHint} · ${voice.displayName}", 60)
            )
        }

    /** 已认识的人物：有声书角色名册 + 全书人物档案 + 前面章节已整理出的角色。 */
    private suspend fun knownCast(
        bookId: Long,
        chapterIndex: Int
    ): List<NovelKnownCast> {
        val roles = audiobookRepository.getRoles(bookId)
            .filter { it.kind != "NARRATOR" }
            .map { role ->
                NovelKnownCast(
                    name = role.name,
                    aliases = role.aliases,
                    voiceRef = if (role.voiceId.isNotBlank()) "${role.engine}:${role.voiceId}" else ""
                )
            }
        val fromGuide = runCatching { bookCharactersRepository.currentGuide(bookId)?.characters.orEmpty() }
            .getOrDefault(emptyList())
            .filter { person -> roles.none { role -> TapVoiceRoleNames.matches(role.name, role.aliases, person.name) } }
            .map { person ->
                NovelKnownCast(
                    name = person.name,
                    aliases = person.aliases.joinToString(", "),
                    voiceRef = ""
                )
            }
        // 前面章节整理出的新人物也一并算作已认识，避免重复建档。
        val fromMarks = knownMarks(bookId, chapterIndex).values
            .flatMap { it.cast }
            .filter { mark ->
                roles.none { role -> TapVoiceRoleNames.matches(role.name, role.aliases, mark.name) } &&
                    fromGuide.none { person -> person.matches(mark.name) }
            }
            .map { mark -> NovelKnownCast(mark.name, mark.aliases, mark.pick) }
        val all = roles + fromGuide + fromMarks
        val known = mutableListOf<NovelKnownCast>()
        for (person in all) {
            if (known.none { existing -> (listOf(existing.name) + existing.aliases.names()).any { name -> person.matches(name) } }) {
                known += person
            }
        }
        return known
    }

    private fun String.names(): List<String> = split(',', '，', ';', '；').map(String::trim).filter(String::isNotEmpty)

    private fun NovelKnownCast.matches(name: String): Boolean =
        (listOf(this.name) + aliases.names()).any { TapVoiceRoleNames.matches(it, "", name) }

    private suspend fun knownMarks(bookId: Long, chapterIndex: Int): Map<Int, NovelMarkResult> {
        val revision = runCatching { libraryRepository.bookTextRevision(bookId) }.getOrNull()
        return novelStageDao.getMarksBefore(bookId, chapterIndex)
            .filter { entity -> revision != null && entity.sourceRevision == revision }
            .mapNotNull { entity -> NovelMarksCodec.decode(entity.marksJson)?.let { entity.chapterIndex to it } }
            .toMap()
    }

    private fun NovelMarkResult.withCanonicalCast(): NovelMarkResult = copy(
        cast = cast.distinctBy { NovelCastMarks.canonicalName(this, it.name) }
    )

    private suspend fun saveMarks(bookId: Long, chapterIndex: Int, revision: String, marks: NovelMarkResult) {
        val existing = novelStageDao.getMark(bookId, chapterIndex)
        val canonical = marks.withCanonicalCast()
        val encoded = NovelMarksCodec.encode(canonical)
        novelStageDao.saveMark(
            ChapterStageMarkEntity(
                bookId = bookId,
                chapterIndex = chapterIndex,
                sourceRevision = revision,
                status = STATUS_DONE,
                error = null,
                marksJson = encoded,
                cgIllustrationId = existing?.cgIllustrationId?.takeIf {
                    existing.sourceRevision == revision && existing.marksJson == encoded
                },
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    /** 重新整理失败时保留旧结果（叠加层仍显示旧的），只记下这次的错误。 */
    private suspend fun saveFailure(
        bookId: Long,
        chapterIndex: Int,
        revision: String,
        existing: ChapterStageMarkEntity?,
        message: String
    ) {
        if (existing != null && existing.status == STATUS_DONE) {
            novelStageDao.saveMark(existing.copy(error = message, updatedAt = System.currentTimeMillis()))
            return
        }
        novelStageDao.saveMark(
            ChapterStageMarkEntity(
                bookId = bookId,
                chapterIndex = chapterIndex,
                sourceRevision = revision,
                status = STATUS_FAILED,
                error = message,
                marksJson = "",
                cgIllustrationId = null,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    /** 配置类错误：重试也不会变好。 */
    private fun isLasting(error: Exception): Boolean = when (error) {
        is AiClientException.NotConfigured,
        is AiClientException.MissingKey,
        is AiClientException.InvalidKey,
        is AiClientException.ContentFiltered,
        is AiClientException.Unsupported -> true
        is AiClientException.Http -> error.code in 400..404 && error.code != 408 && error.code != 429
        is NovelMarkFormatException -> false
        else -> false
    }

    private class NovelMarkFormatException : Exception("模型没有按格式回答")

    companion object {
        const val STATUS_DONE = "DONE"
        const val STATUS_FAILED = "FAILED"
        private const val TRIES = 3
        private val WAITS_MS = longArrayOf(5_000, 15_000, 40_000)
    }
}
