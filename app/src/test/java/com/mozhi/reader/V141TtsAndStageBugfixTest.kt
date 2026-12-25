package com.mozhi.reader

import com.mozhi.reader.ai.audiobook.PerformanceDirector
import com.mozhi.reader.ai.client.AiClientException
import com.mozhi.reader.ai.listen.shouldStartPreparedCustomPlayer
import com.mozhi.reader.ai.novel.NovelMarkDirector
import com.mozhi.reader.ai.novel.NovelStageArtState
import com.mozhi.reader.ai.novel.NovelStageRepository
import com.mozhi.reader.ai.novel.resolvePreferredOutfitAsset
import com.mozhi.reader.ai.knowledge.BookCharacter
import com.mozhi.reader.ai.knowledge.BookCharacterGuide
import com.mozhi.reader.ai.knowledge.BookCharactersRepository
import com.mozhi.reader.ai.stage.StageDirectorParser
import com.mozhi.reader.core.database.dao.NovelStageDao
import com.mozhi.reader.core.database.entity.ChapterEntity
import com.mozhi.reader.core.database.entity.ChapterStageMarkEntity
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.database.entity.StageArtAssetEntity
import com.mozhi.reader.core.datastore.NovelArtMode
import com.mozhi.reader.core.datastore.ReaderSettingsRepository
import com.mozhi.reader.core.datastore.StageSettings
import com.mozhi.reader.core.library.AudiobookRepository
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.library.ImageConsistencyRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.novel.NovelCastMark
import com.mozhi.reader.core.novel.NovelCastMarks
import com.mozhi.reader.core.novel.NovelMarkResult
import com.mozhi.reader.core.novel.NovelMarksCodec
import com.mozhi.reader.core.novel.NovelMarksJson
import com.mozhi.reader.core.novel.NovelQuoteMark
import com.mozhi.reader.core.novel.NovelVnIllustrationReuser
import com.mozhi.reader.core.speech.NarrationStyle
import com.mozhi.reader.core.speech.SentenceSegmenter
import com.mozhi.reader.core.speech.SentenceSpan
import com.mozhi.reader.core.speech.TtsPlaybackGuard
import com.mozhi.reader.core.stage.StageDirections
import com.mozhi.reader.core.stage.StageSetting
import com.mozhi.reader.core.stage.StageTime
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class V141TtsAndStageBugfixTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `下一句在章标题处跳过标题而非无限重读`() {
        val spans = listOf(SentenceSpan(0, 12), SentenceSpan(12, 24))
        val fromTitle = TtsPlaybackGuard.resolveNextSentenceSeek(
            chapterIndex = 2,
            sentenceStart = 0,
            sentenceEnd = 0,
            isChapterTitle = true,
            spans = spans
        )
        assertEquals(2, fromTitle.chapterIndex)
        assertEquals(0, fromTitle.charOffset)
        assertTrue(fromTitle.skipChapterTitle)

        val emptyChapter = TtsPlaybackGuard.resolveNextSentenceSeek(
            chapterIndex = 2,
            sentenceStart = 0,
            sentenceEnd = 0,
            isChapterTitle = true,
            spans = emptyList()
        )
        assertEquals(3, emptyChapter.chapterIndex)
        assertEquals(0, emptyChapter.charOffset)
        assertFalse(emptyChapter.skipChapterTitle)

        val normal = TtsPlaybackGuard.resolveNextSentenceSeek(
            chapterIndex = 2,
            sentenceStart = 0,
            sentenceEnd = 12,
            isChapterTitle = false,
            spans = spans
        )
        assertEquals(12, normal.charOffset)
        assertTrue(normal.skipChapterTitle)
    }

    @Test
    fun `TTS重试策略跳过确定性错误并尊重429等待时间与上限`() {
        assertFalse(TtsPlaybackGuard.isRetryableTtsError(AiClientException.InvalidKey(401)))
        assertFalse(TtsPlaybackGuard.isRetryableTtsError(AiClientException.MissingKey("fish")))
        assertFalse(TtsPlaybackGuard.isRetryableTtsError(AiClientException.NotConfigured("TTS")))
        assertFalse(TtsPlaybackGuard.isRetryableTtsError(AiClientException.ContentFiltered()))
        assertFalse(TtsPlaybackGuard.isRetryableTtsError(AiClientException.Http(400, "bad param")))
        assertFalse(TtsPlaybackGuard.isRetryableTtsError(AiClientException.Http(404, "not found")))
        assertFalse(TtsPlaybackGuard.isRetryableTtsError(IllegalArgumentException("empty")))

        assertTrue(TtsPlaybackGuard.isRetryableTtsError(AiClientException.RateLimited()))
        assertTrue(TtsPlaybackGuard.isRetryableTtsError(AiClientException.Timeout()))
        assertTrue(TtsPlaybackGuard.isRetryableTtsError(AiClientException.Network()))
        assertTrue(TtsPlaybackGuard.isRetryableTtsError(AiClientException.Http(503, "busy")))
        assertTrue(TtsPlaybackGuard.isRetryableTtsError(AiClientException.Http(429, "limit")))

        assertEquals(
            4_000L,
            TtsPlaybackGuard.retryDelayMillis(AiClientException.RateLimited(retryAfterSeconds = 4), 0, 400L)
        )
        assertEquals(
            15_000L,
            TtsPlaybackGuard.retryDelayMillis(AiClientException.RateLimited(retryAfterSeconds = 99), 0, 400L)
        )
        assertEquals(
            1_000L,
            TtsPlaybackGuard.retryDelayMillis(AiClientException.RateLimited(), 0, 400L)
        )
        assertEquals(
            800L,
            TtsPlaybackGuard.retryDelayMillis(AiClientException.Timeout(), 1, 400L)
        )
    }

    @Test
    fun `零字节损坏音频文件不被判定为可播放`() {
        val emptyFile = tempFolder.newFile("broken.mp3")
        assertFalse(TtsPlaybackGuard.isPlayableAudioFile(emptyFile.absolutePath))
        assertFalse(TtsPlaybackGuard.isPlayableAudioFile(null))
        assertFalse(TtsPlaybackGuard.isPlayableAudioFile(""))
        assertFalse(TtsPlaybackGuard.isPlayableAudioFile("${tempFolder.root.absolutePath}/missing.mp3"))

        val validFile = tempFolder.newFile("ok.mp3").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        assertTrue(TtsPlaybackGuard.isPlayableAudioFile(validFile.absolutePath))
    }

    @Test
    fun `长句与系统分片不会腰斩UTF16代理对且拒绝非正上限`() {
        val emoji = "\uD83D\uDE00" // 😀
        val text = "甲乙丙${emoji}丁戊己"
        val spans = SentenceSegmenter.segment(text, maxChars = 4)
        spans.forEach { span ->
            val chunk = text.substring(span.start, span.end)
            assertFalse("Split high surrogate in '$chunk'", chunk.last().isHighSurrogate())
            assertFalse("Split low surrogate in '$chunk'", chunk.first().isLowSurrogate())
        }
        assertEquals(text, spans.joinToString("") { text.substring(it.start, it.end) })

        val sysChunks = TtsPlaybackGuard.chunkPreservingSurrogates(text, maxUnits = 4)
        sysChunks.forEach { chunk ->
            assertFalse(chunk.last().isHighSurrogate())
            assertFalse(chunk.first().isLowSurrogate())
        }
        assertEquals(text, sysChunks.joinToString(""))

        val rejected = runCatching { SentenceSegmenter.segment("你好。", maxChars = 0) }.exceptionOrNull()
        assertTrue(rejected is IllegalArgumentException)
    }

    @Test
    fun `纯标点与分隔线被识别为不可发音文本`() {
        assertFalse(SentenceSegmenter.hasSpeakableContent("……"))
        assertFalse(SentenceSegmenter.hasSpeakableContent("———"))
        assertFalse(SentenceSegmenter.hasSpeakableContent("***"))
        assertFalse(SentenceSegmenter.hasSpeakableContent("「」"))
        assertTrue(SentenceSegmenter.hasSpeakableContent("你好。"))
        assertTrue(SentenceSegmenter.hasSpeakableContent("A!"))
        assertTrue(SentenceSegmenter.hasSpeakableContent("2026"))
    }

    @Test
    fun `表演导演清洗全角括号换行与重复前导style标签`() {
        val dirtySpoken = "  [style:THEATER] [style:NATURAL] 你好，世界。"
        assertEquals("你好，世界。", PerformanceDirector.sanitizeSpokenText(dirtySpoken))

        val encoded = PerformanceDirector.encodeWithStyle("（语气低沉）\n【略带冷意】", NarrationStyle.THEATER)
        val tags = PerformanceDirector.toFishTags("中性", encoded, legacyModel = false, emotionMap = emptyMap())
        assertTrue(tags.isNotEmpty())
        tags.forEach { tag ->
            assertFalse("Tag must not contain newline: $tag", tag.contains('\n'))
            assertFalse("Tag must not contain fullwidth brackets: $tag", tag.any { it in "【】（）《》「」『』" })
        }
    }

    @Test
    fun `氛围音过期准备回调不会触发幽灵播放`() {
        assertTrue(shouldStartPreparedCustomPlayer(isCurrentPlayer = true, active = true, paused = false, yieldedToStage = false))
        assertFalse(shouldStartPreparedCustomPlayer(isCurrentPlayer = false, active = true, paused = false, yieldedToStage = false))
        assertFalse(shouldStartPreparedCustomPlayer(isCurrentPlayer = true, active = false, paused = false, yieldedToStage = false))
        assertFalse(shouldStartPreparedCustomPlayer(isCurrentPlayer = true, active = true, paused = true, yieldedToStage = false))
        assertFalse(shouldStartPreparedCustomPlayer(isCurrentPlayer = true, active = true, paused = false, yieldedToStage = true))
    }

    @Test
    fun `JSON解析容忍外围方括号或花括号说明文字`() {
        val marksRaw = "说明：[key:value] 以下为整理结果\n{\"lines\":[[1,\"林晚/微笑\"]],\"places\":[],\"cast\":[],\"cg\":null}\n[完成]"
        val parsedMarks = NovelMarksJson.parse(marksRaw)?.jsonObject
        assertNotNull(parsedMarks)
        assertEquals(1, parsedMarks!!["lines"]!!.jsonArray.size)

        val paragraphs = StageDirections.paragraphs("推开木门。\n\n雨夜街道。")
        val directorRaw = "提示：{format}\n{\"scenes\":[{\"p\":0,\"setting\":\"INTERIOR\",\"time\":\"NIGHT\"}],\"key\":[]}\n备注：{ok}"
        val parsedDirector = StageDirectorParser.parse(directorRaw, 0..1, paragraphs)
        assertNotNull(parsedDirector)
        assertEquals(StageSetting.INTERIOR, parsedDirector!!.directions.single().setting)
        assertEquals(StageTime.NIGHT, parsedDirector.directions.single().time)
    }

    @Test
    fun `VN插图复用过滤零字节损坏图片`() {
        val broken = tempFolder.newFile("broken_bg.png")
        val valid = tempFolder.newFile("valid_bg.png").apply { writeBytes(byteArrayOf(9, 8, 7)) }
        val entities = listOf(
            IllustrationEntity(id = 1L, bookId = 9L, chapterIndex = 0, charOffset = 0, textAnchorJson = "", sourceText = "", prompt = "", imagePath = broken.absolutePath, createdAt = 1L),
            IllustrationEntity(id = 2L, bookId = 9L, chapterIndex = 0, charOffset = 10, textAnchorJson = "", sourceText = "", prompt = "", imagePath = valid.absolutePath, createdAt = 2L)
        )
        val anchors = NovelVnIllustrationReuser.anchorsFromEntities(entities, bookId = 9L, chapterIndex = 0)
        assertEquals(listOf(2L), anchors.map { it.id })
    }

    @Test
    fun `角色合并保留后片补充的外观服装与别名`() {
        val merged = NovelCastMarks.canonical(
            NovelMarkResult(
                lines = emptyMap(),
                places = emptyList(),
                cast = listOf(
                    NovelCastMark("林晚", "晚晚", "girl", "", "", "少女", "", ""),
                    NovelCastMark("晚晚", "林姑娘", "girl", "black hair", "blue dress", "", "", "fish:v1")
                ),
                cg = null
            )
        )
        assertEquals(1, merged.size)
        assertEquals("林晚", merged.single().name)
        assertEquals("black hair", merged.single().looks)
        assertEquals("blue dress", merged.single().outfit)
        assertEquals("fish:v1", merged.single().pick)
        assertTrue(merged.single().aliases.contains("林姑娘"))
    }

    @Test
    fun `状态流遵循衣柜首选换装与强制常服设置`() = runTest {
        val bookId = 42L
        val dao = mockk<NovelStageDao>(relaxed = true)
        val library = mockk<LibraryRepository>(relaxed = true)
        val audiobook = mockk<AudiobookRepository>(relaxed = true)
        val illustrations = mockk<IllustrationRepository>(relaxed = true)
        val settings = mockk<ReaderSettingsRepository>(relaxed = true)
        val characters = mockk<BookCharactersRepository>(relaxed = true)
        val consistency = mockk<ImageConsistencyRepository>(relaxed = true)
        val marks = NovelMarkResult(
            lines = mapOf(1 to listOf(NovelQuoteMark("林晚", "微笑"))),
            places = emptyList(),
            cast = listOf(NovelCastMark("林晚", "", "girl", "black hair", "white shirt", "", "", "")),
            cg = null
        )
        val entity = ChapterStageMarkEntity(
            bookId = bookId, chapterIndex = 1, sourceRevision = "rev-1",
            status = NovelMarkDirector.STATUS_DONE, marksJson = NovelMarksCodec.encode(marks), updatedAt = 1L
        )
        val baseImg = IllustrationEntity(id = 10L, bookId = bookId, chapterIndex = null, charOffset = null, textAnchorJson = "", sourceText = "", prompt = "base", imagePath = "/tmp/base.png", createdAt = 1L)
        val outfitImg = IllustrationEntity(id = 11L, bookId = bookId, chapterIndex = null, charOffset = null, textAnchorJson = "", sourceText = "", prompt = "outfit", imagePath = "/tmp/outfit.png", createdAt = 2L)
        val baseAsset = StageArtAssetEntity(bookId, NovelStageRepository.ASSET_SPRITE, "char_lin", baseImg.id, "base", 1L)
        val outfitAsset = StageArtAssetEntity(bookId, NovelStageRepository.ASSET_SPRITE_OUTFIT, "char_lin@1#sig1", outfitImg.id, "1|sig1|red dress", 2L)
        val preferredChoice = mapOf("$bookId:char_lin" to StageSettings.BASE_OUTFIT_CHOICE)

        every { dao.observeMarks(bookId) } returns flowOf(listOf(entity))
        every { dao.observeAssets(bookId) } returns flowOf(listOf(baseAsset, outfitAsset))
        every { illustrations.observeForBook(bookId) } returns flowOf(listOf(baseImg, outfitImg))
        every { settings.stageSettings } returns flowOf(
            StageSettings(novelSpriteMode = NovelArtMode.ALWAYS, novelPreferredOutfits = preferredChoice)
        )
        every { settings.ignoredNovelOutfits } returns flowOf(emptySet())
        coEvery { dao.getMark(bookId, 1) } returns entity
        coEvery { library.bookTextRevision(bookId) } returns "rev-1"
        coEvery { library.getChapter(bookId, 1) } returns ChapterEntity(1L, bookId, 1, "第二章", "", 100)
        coEvery { library.readChapterText(bookId, any()) } returns "“你好。”林晚说。"
        coEvery { audiobook.getRoles(bookId) } returns emptyList()
        coEvery { characters.currentGuide(bookId) } returns BookCharacterGuide(
            characters = listOf(BookCharacter(name = "林晚", evidence = emptyList(), manualDescription = "black hair", sourceName = "char_lin")),
            scannedChapters = 1, sourceCharacters = 100L
        )
        coEvery { consistency.looks(bookId) } returns emptyList()

        val repo = NovelStageRepository(
            mockk(relaxed = true), dao, library, audiobook, illustrations,
            dagger.Lazy { mockk(relaxed = true) }, settings, characters, consistency, mockk(relaxed = true), backgroundScope
        )
        val status = repo.observeStatus(bookId, 1).first()
        val sprite = status.sprites.single()
        assertEquals(NovelStageArtState.GENERATED, sprite.state)
        assertEquals(baseImg.id, sprite.illustrationId)
        assertEquals("/tmp/base.png", sprite.imagePath)

        // 对照：未强制常服且首选 sig1 时命中新装
        assertEquals(outfitAsset, resolvePreferredOutfitAsset(listOf(baseAsset, outfitAsset), "char_lin", 0, "sig1"))
    }
}
