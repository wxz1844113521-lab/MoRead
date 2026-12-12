package com.mozhi.reader.ai.novel

import com.mozhi.reader.ai.knowledge.BookCharacter
import com.mozhi.reader.ai.knowledge.BookCharacterGuide
import com.mozhi.reader.ai.knowledge.BookCharactersRepository
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.ai.media.LookSpec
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
import com.mozhi.reader.core.media.ImageBillingDecision
import com.mozhi.reader.core.media.ImageBillingRisk
import com.mozhi.reader.core.novel.NovelCastMark
import com.mozhi.reader.core.novel.NovelCgMark
import com.mozhi.reader.core.novel.NovelMarkResult
import com.mozhi.reader.core.novel.NovelMarksCodec
import com.mozhi.reader.core.novel.NovelOutfitChange
import com.mozhi.reader.core.novel.NovelPlaceMark
import com.mozhi.reader.core.novel.NovelQuoteMark
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NovelStageRepositoryTest {

    /**
     * 生图服务现在先经过统一计费边界，返回的 effectiveSize 会原样回传给生成调用。
     * relaxed mock 默认会把该尺寸返回成 null，导致按尺寸/提示词写的生图桩失配；
     * 这里显式回显请求尺寸，保证测试仍校验真实的尺寸传递。
     */
    private fun billingAwareMedia(): AiMediaGenerationService {
        val media = mockk<AiMediaGenerationService>(relaxed = true)
        coEvery { media.authorizeImageRequest(any(), any(), any(), any()) } coAnswers {
            val requested = firstArg<String?>()
            ImageBillingDecision(
                risk = ImageBillingRisk.FREE_SAFE,
                effectiveSize = requested ?: "",
                effectiveSteps = 28,
                summary = "test free tier"
            )
        }
        return media
    }

    private fun createRepo(
        markDirector: NovelMarkDirector = mockk(relaxed = true),
        dao: NovelStageDao = mockk(relaxed = true),
        library: LibraryRepository = mockk(relaxed = true),
        audiobook: AudiobookRepository = mockk(relaxed = true),
        illustrations: IllustrationRepository = mockk(relaxed = true),
        media: AiMediaGenerationService = mockk(relaxed = true),
        settings: ReaderSettingsRepository = mockk(relaxed = true),
        bookCharacters: BookCharactersRepository = mockk(relaxed = true),
        imageConsistency: ImageConsistencyRepository = mockk(relaxed = true),
        imageApiSettings: com.mozhi.reader.core.media.ImageApiSettingsStore = mockk(relaxed = true),
        dispatchEnabled: Boolean = false,
        scope: CoroutineScope
    ): NovelStageRepository {
        coEvery { imageConsistency.plan(any(), any(), any(), any(), any(), any(), any(), any(), any()) } coAnswers {
            com.mozhi.reader.ai.media.ImageRecipe(
                shot = com.mozhi.reader.ai.media.ShotSpec(action = arg(2)), size = arg(5), purpose = arg(8))
        }
        coEvery { imageApiSettings.currentGenerationDispatchSettings() } returns
            com.mozhi.reader.core.media.ImageGenerationDispatchSettings(enabled = dispatchEnabled)
        return NovelStageRepository(
            markDirector, dao, library, audiobook, illustrations,
            dagger.Lazy { media }, settings, bookCharacters, imageConsistency, imageApiSettings, scope
        )
    }

    @Test fun `读者与舞台各自持有调度任务`() = runTest {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val library = mockk<LibraryRepository>(relaxed = true)
        val settings = mockk<ReaderSettingsRepository>(relaxed = true)
        val scope = CoroutineScope(SupervisorJob())
        every { settings.stageSettings } returns flowOf(StageSettings(novelMarking = true, novelAhead = 0))
        every { settings.ignoredNovelOutfits } returns flowOf(emptySet())
        coEvery { library.getChapters(7L) } coAnswers {
            started.complete(Unit)
            release.await()
            emptyList()
        }
        val repository = createRepo(library = library, settings = settings, scope = scope)

        repository.onChapterEntered(7L, 0, NovelStageRepository.OWNER_READER)
        started.await()
        repository.onChapterEntered(7L, 3, NovelStageRepository.OWNER_STAGE)
        assertTrue(repository.activeSessionCountForTest() == 2)

        repository.stop(7L, NovelStageRepository.OWNER_READER)
        assertTrue(repository.activeSessionCountForTest() == 1)

        release.complete(Unit)
        repository.stop(7L, NovelStageRepository.OWNER_STAGE)
        assertFalse(repository.hasActiveSessionForTest(7L))
        scope.cancel()
    }

    @Test fun `补图暴露逐项状态与失败原因并复用人物定妆档案`() = runTest {
        val markDirector = mockk<NovelMarkDirector>(relaxed = true)
        val dao = mockk<NovelStageDao>(relaxed = true)
        val library = mockk<LibraryRepository>(relaxed = true)
        val audiobook = mockk<AudiobookRepository>(relaxed = true)
        val illustrations = mockk<IllustrationRepository>(relaxed = true)
        val media = billingAwareMedia()
        val settings = mockk<ReaderSettingsRepository>(relaxed = true)
        val bookCharacters = mockk<BookCharactersRepository>(relaxed = true)
        val imageConsistency = mockk<ImageConsistencyRepository>(relaxed = true)
        val scope = CoroutineScope(SupervisorJob())

        val marks = NovelMarkResult(
            lines = mapOf(1 to listOf(NovelQuoteMark("林婉儿", "微笑"))),
            places = listOf(NovelPlaceMark(1, "青石茶馆", "清晨")),
            cast = emptyList(),
            cg = NovelCgMark(1, "茶馆初遇")
        )
        val markEntity = ChapterStageMarkEntity(
            bookId = 9L,
            chapterIndex = 0,
            sourceRevision = "rev-1",
            status = NovelMarkDirector.STATUS_DONE,
            marksJson = NovelMarksCodec.encode(marks),
            updatedAt = 1L
        )
        val marksFlow = MutableStateFlow(listOf(markEntity))
        val assetsFlow = MutableStateFlow<List<StageArtAssetEntity>>(emptyList())
        val imagesFlow = MutableStateFlow<List<IllustrationEntity>>(emptyList())

        every { dao.observeMarks(9L) } returns marksFlow
        every { dao.observeAssets(9L) } returns assetsFlow
        every { illustrations.observeForBook(9L) } returns imagesFlow
        coEvery { dao.getMark(9L, 0) } returns markEntity
        coEvery { library.bookTextRevision(9L) } returns "rev-1"
        coEvery { library.getChapter(9L, 0) } returns ChapterEntity(1L, 9L, 0, "第一章", "", 100)
        coEvery { library.readChapterText(9L, any()) } returns "“早安。”林婉儿微笑着说。"
        every { settings.stageSettings } returns flowOf(
            StageSettings(
                novelMarking = false,
                novelCg = true,
                novelBackgroundMode = NovelArtMode.ALWAYS,
                novelSpriteMode = NovelArtMode.ALWAYS
            )
        )
        every { settings.ignoredNovelOutfits } returns flowOf(emptySet())
        coEvery { bookCharacters.currentGuide(9L) } returns BookCharacterGuide(
            characters = listOf(
                BookCharacter(
                    name = "林婉儿",
                    evidence = emptyList(),
                    manualDescription = "black hair, white dress",
                    sourceName = "lin_waner"
                )
            ),
            scannedChapters = 1,
            sourceCharacters = 100L
        )
        coEvery { imageConsistency.looks(9L) } returns listOf(
            LookSpec(
                id = "look-1",
                characterKey = "lin_waner",
                name = "林婉儿",
                tags = "long black hair, blue eyes"
            )
        )
        coEvery {
            media.generateIllustration(
                automation = true,
                bookId = 9L,
                chapterIndex = null,
                charOffset = any(),
                sourceText = any(),
                prompt = match { it.contains("青石茶馆") },
                personaId = any(),
                textAnchorJson = any(),
                persist = any(),
                beforePaidRequest = any(),
                beforePersist = any(), recipe = any(),
                size = any(),
                castKeys = any()
            )
        } throws IllegalStateException("未配置生图 API Key")

        val spriteImage = IllustrationEntity(
            id = 101L,
            bookId = 9L,
            chapterIndex = null,
            charOffset = null,
            textAnchorJson = "",
            sourceText = "",
            prompt = "sprite",
            imagePath = "/tmp/sprite.png",
            createdAt = 1L
        )
        val cgImage = IllustrationEntity(
            id = 102L,
            bookId = 9L,
            chapterIndex = 0,
            charOffset = 0,
            textAnchorJson = "",
            sourceText = "“早安。”林婉儿微笑着说。",
            prompt = "cg",
            imagePath = "/tmp/cg.png",
            createdAt = 2L
        )
        coEvery {
            media.generateIllustration(
                automation = true,
                bookId = 9L,
                chapterIndex = null,
                charOffset = any(),
                sourceText = any(),
                prompt = match { it.contains("long black hair, blue eyes") },
                personaId = any(),
                textAnchorJson = any(),
                persist = any(),
                beforePaidRequest = any(),
                beforePersist = any(), recipe = any(),
                size = any(),
                castKeys = listOf("lin_waner")
            )
        } returns spriteImage
        coEvery {
            media.generateIllustration(
                automation = true,
                bookId = 9L,
                chapterIndex = 0,
                charOffset = any(),
                sourceText = any(),
                prompt = match { it.contains("茶馆初遇") },
                personaId = any(),
                textAnchorJson = any(),
                persist = any(),
                beforePaidRequest = any(),
                beforePersist = any(), recipe = any(),
                size = any(),
                castKeys = listOf("lin_waner")
            )
        } returns cgImage
        coEvery { illustrations.get(101L) } returns spriteImage
        coEvery { illustrations.get(102L) } returns cgImage

        val repository = createRepo(
            markDirector = markDirector,
            dao = dao,
            library = library,
            audiobook = audiobook,
            illustrations = illustrations,
            media = media,
            settings = settings,
            bookCharacters = bookCharacters,
            imageConsistency = imageConsistency,
            dispatchEnabled = true,
            scope = scope
        )

        val initial = repository.observeStatus(9L, 0).first()
        assertEquals(NovelStageArtState.PENDING, initial.cgStatus.state)
        assertEquals(listOf(NovelStageArtState.PENDING), initial.backgrounds.map { it.state })
        assertEquals(listOf(NovelStageArtState.PENDING), initial.sprites.map { it.state })

        val result = repository.refreshArt(9L, 0)
        assertEquals(2, result.generatedCount)
        assertEquals(1, result.failures.size)
        assertEquals("背景「青石茶馆」", result.failures.first().first)
        assertEquals("未配置生图 API Key", result.failures.first().second)
        coVerify(exactly = 0) { media.authorizeImageRequest(any(), any(), any(), any()) }
        coVerify(exactly = 1) {
            media.generateIllustration(automation = true, bookId = 9L, chapterIndex = 0, charOffset = any(), sourceText = any(),
                prompt = any(), personaId = any(), textAnchorJson = any(), persist = any(),
                beforePaidRequest = any(), beforePersist = any(), size = any(), castKeys = any(),
                recipe = match { it.automaticRouting && it.purpose == com.mozhi.reader.core.media.ImagePurpose.CG })
        }

        assetsFlow.value = listOf(StageArtAssetEntity(9L, NovelStageRepository.ASSET_SPRITE, "林婉儿", 101L, "sprite", 1L))
        imagesFlow.value = listOf(spriteImage, cgImage)
        val updatedMark = markEntity.copy(cgIllustrationId = 102L)
        coEvery { dao.getMark(9L, 0) } returns updatedMark
        marksFlow.value = listOf(updatedMark)

        val finalStatus = repository.observeStatus(9L, 0).first {
            it.cgStatus.state == NovelStageArtState.GENERATED && it.sprites.firstOrNull()?.state == NovelStageArtState.GENERATED
        }
        assertEquals(NovelStageArtState.FAILED, finalStatus.backgrounds.first().state)
        assertEquals("未配置生图 API Key", finalStatus.backgrounds.first().error)
        scope.cancel()
    }

    @Test fun `批量整理按范围调度并汇总失败章节`() = runTest {
        val markDirector = mockk<NovelMarkDirector>(relaxed = true)
        val dao = mockk<NovelStageDao>(relaxed = true)
        val illustrations = mockk<IllustrationRepository>(relaxed = true)
        val library = mockk<LibraryRepository>(relaxed = true)
        val settings = mockk<ReaderSettingsRepository>(relaxed = true)
        val scope = CoroutineScope(SupervisorJob())

        every { dao.observeMarks(11L) } returns flowOf(emptyList())
        every { dao.observeAssets(11L) } returns flowOf(emptyList())
        every { illustrations.observeForBook(11L) } returns flowOf(emptyList())
        every { settings.stageSettings } returns flowOf(StageSettings(novelParallel = 1))
        every { settings.ignoredNovelOutfits } returns flowOf(emptySet())
        coEvery { library.getChapters(11L) } returns (0..4).map { idx ->
            ChapterEntity(idx.toLong() + 1, 11L, idx, "第${idx + 1}章", "", 100)
        }
        coEvery { markDirector.markChapter(11L, 1, false) } returns NovelMarkOutcome.Unchanged
        coEvery { markDirector.markChapter(11L, 2, false) } returns NovelMarkOutcome.Failed("模型超限")
        coEvery { markDirector.markChapter(11L, 3, false) } returns NovelMarkOutcome.Unchanged

        val repository = createRepo(
            markDirector = markDirector,
            dao = dao,
            library = library,
            illustrations = illustrations,
            settings = settings,
            scope = scope
        )
        repository.startBatchMark(11L, startChapterIndex = 1, endChapterIndex = 3, generateArt = false)

        val done = repository.observeStatus(11L, 0).first {
            val batch = it.batchState
            batch != null && !batch.active && batch.completed == 3
        }
        assertEquals(1, done.batchState?.failed)
        assertEquals("模型超限", done.batchState?.lastError)
        coVerify(exactly = 1) { markDirector.markChapter(11L, 1, false) }
        coVerify(exactly = 1) { markDirector.markChapter(11L, 2, false) }
        coVerify(exactly = 1) { markDirector.markChapter(11L, 3, false) }
        scope.cancel()
    }

    @Test fun `普通正文阅读默认不生成背景和立绘仅视觉小说模式生成`() = runTest {
        val dao = mockk<NovelStageDao>(relaxed = true)
        val library = mockk<LibraryRepository>(relaxed = true)
        val illustrations = mockk<IllustrationRepository>(relaxed = true)
        val media = billingAwareMedia()
        val settings = mockk<ReaderSettingsRepository>(relaxed = true)
        val scope = CoroutineScope(SupervisorJob())

        val marks = NovelMarkResult(
            lines = mapOf(1 to listOf(NovelQuoteMark("林婉儿", "微笑"))),
            places = listOf(NovelPlaceMark(1, "竹林小筑", "黄昏")),
            cast = listOf(NovelCastMark("林婉儿", "", "girl", "black hair", "hanfu", "", "", "")),
            cg = NovelCgMark(1, "竹林重逢")
        )
        var storedMark = ChapterStageMarkEntity(
            bookId = 15L,
            chapterIndex = 0,
            sourceRevision = "rev-1",
            status = NovelMarkDirector.STATUS_DONE,
            marksJson = NovelMarksCodec.encode(marks),
            updatedAt = 1L
        )
        val cgImage = IllustrationEntity(
            id = 201L,
            bookId = 15L,
            chapterIndex = 0,
            charOffset = 0,
            textAnchorJson = "",
            sourceText = "“你来了。”林婉儿抬头望向竹影。",
            prompt = "cg",
            imagePath = "/tmp/cg.png",
            createdAt = 1L
        )
        val bgImage = IllustrationEntity(
            id = 202L,
            bookId = 15L,
            chapterIndex = null,
            charOffset = null,
            textAnchorJson = "",
            sourceText = "",
            prompt = "bg",
            imagePath = "/tmp/bg.png",
            createdAt = 2L
        )
        val spriteImage = IllustrationEntity(
            id = 203L,
            bookId = 15L,
            chapterIndex = null,
            charOffset = null,
            textAnchorJson = "",
            sourceText = "",
            prompt = "sprite",
            imagePath = "/tmp/sprite.png",
            createdAt = 3L
        )
        every { dao.observeMarks(15L) } returns flowOf(listOf(storedMark))
        every { dao.observeAssets(15L) } returns flowOf(emptyList())
        every { illustrations.observeForBook(15L) } returns flowOf(listOf(cgImage))
        coEvery { dao.getMark(15L, 0) } answers { storedMark }
        coEvery { dao.getMarksBefore(15L, any()) } answers { listOf(storedMark) }
        coEvery { dao.saveMark(any()) } answers { storedMark = firstArg() }
        coEvery { library.bookTextRevision(15L) } returns "rev-1"
        coEvery { library.getChapter(15L, 0) } returns ChapterEntity(1L, 15L, 0, "第一章", "", 100)
        coEvery { library.readChapterText(15L, any()) } returns "“你来了。”林婉儿抬头望向竹影。"
        every { settings.stageSettings } returns flowOf(StageSettings())
        every { settings.ignoredNovelOutfits } returns flowOf(emptySet())
        coEvery { illustrations.get(201L) } returns cgImage
        coEvery { illustrations.get(202L) } returns bgImage
        coEvery { illustrations.get(203L) } returns spriteImage
        coEvery {
            media.generateIllustration(
                automation = true,
                bookId = 15L,
                chapterIndex = 0,
                charOffset = any(),
                sourceText = any(),
                prompt = any(),
                personaId = any(),
                textAnchorJson = any(),
                persist = any(),
                beforePaidRequest = any(),
                beforePersist = any(), recipe = any(),
                size = any(),
                castKeys = any()
            )
        } returns cgImage
        coEvery {
            media.generateIllustration(
                automation = true,
                bookId = 15L,
                chapterIndex = null,
                charOffset = any(),
                sourceText = any(),
                prompt = match { it.contains("竹林小筑") },
                personaId = any(),
                textAnchorJson = any(),
                persist = any(),
                beforePaidRequest = any(),
                beforePersist = any(), recipe = any(),
                size = any(),
                castKeys = any()
            )
        } returns bgImage
        coEvery {
            media.generateIllustration(
                automation = true,
                bookId = 15L,
                chapterIndex = null,
                charOffset = any(),
                sourceText = any(),
                prompt = match { it.contains("black hair") },
                personaId = any(),
                textAnchorJson = any(),
                persist = any(),
                beforePaidRequest = any(),
                beforePersist = any(), recipe = any(),
                size = any(),
                castKeys = any()
            )
        } returns spriteImage

        val repository = createRepo(
            dao = dao,
            library = library,
            illustrations = illustrations,
            media = media,
            settings = settings,
            scope = scope
        )

        val readerResult = repository.refreshArt(15L, 0, NovelStageRepository.OWNER_READER)
        assertEquals(1, readerResult.generatedCount)
        assertTrue(readerResult.failures.isEmpty())
        coVerify(exactly = 0) {
            media.generateIllustration(
                automation = true,
                bookId = 15L,
                chapterIndex = null,
                charOffset = any(),
                sourceText = any(),
                prompt = any(),
                personaId = any(),
                textAnchorJson = any(),
                persist = any(),
                beforePaidRequest = any(),
                beforePersist = any(), recipe = any(),
                size = any(),
                castKeys = any()
            )
        }

        val vnResult = repository.refreshArt(15L, 0, NovelStageRepository.OWNER_VISUAL_NOVEL)
        assertEquals(2, vnResult.generatedCount)
        coVerify(exactly = 1) {
            media.generateIllustration(automation = true, bookId = 15L, chapterIndex = null, charOffset = any(), sourceText = any(),
                prompt = match { it.contains("竹林小筑") }, personaId = any(), textAnchorJson = any(), persist = any(),
                beforePaidRequest = any(), beforePersist = any(), size = any(), castKeys = any(),
                recipe = match { !it.automaticRouting && it.purpose == com.mozhi.reader.core.media.ImagePurpose.BACKGROUND })
        }
        scope.cancel()
    }

    @Test fun `同角色跨章别名不重复生成立绘且换装需用户确认`() = runTest {
        val dao = mockk<NovelStageDao>(relaxed = true)
        val library = mockk<LibraryRepository>(relaxed = true)
        val illustrations = mockk<IllustrationRepository>(relaxed = true)
        val media = billingAwareMedia()
        val settings = mockk<ReaderSettingsRepository>(relaxed = true)
        val scope = CoroutineScope(SupervisorJob())

        val ch0Marks = NovelMarkResult(
            lines = mapOf(1 to listOf(NovelQuoteMark("晚晚", "微笑"))),
            places = emptyList(),
            cast = listOf(NovelCastMark("林晚", "晚晚,小林", "girl", "black hair", "white dress", "", "", "")),
            cg = null
        )
        val ch1Marks = NovelMarkResult(
            lines = mapOf(1 to listOf(NovelQuoteMark("小林", "惊讶"))),
            places = emptyList(),
            cast = emptyList(),
            cg = null,
            outfits = listOf(NovelOutfitChange("晚晚", "绯红礼服", "晚宴换上绯红礼服"))
        )
        val ch0Entity = ChapterStageMarkEntity(
            bookId = 18L,
            chapterIndex = 0,
            sourceRevision = "rev-1",
            status = NovelMarkDirector.STATUS_DONE,
            marksJson = NovelMarksCodec.encode(ch0Marks),
            updatedAt = 1L
        )
        val ch1Entity = ChapterStageMarkEntity(
            bookId = 18L,
            chapterIndex = 1,
            sourceRevision = "rev-1",
            status = NovelMarkDirector.STATUS_DONE,
            marksJson = NovelMarksCodec.encode(ch1Marks),
            updatedAt = 2L
        )
        val baseSprite = IllustrationEntity(
            id = 301L,
            bookId = 18L,
            chapterIndex = null,
            charOffset = null,
            textAnchorJson = "",
            sourceText = "",
            prompt = "base",
            imagePath = "/tmp/base.png",
            createdAt = 1L
        )
        val outfitSprite = IllustrationEntity(
            id = 302L,
            bookId = 18L,
            chapterIndex = null,
            charOffset = null,
            textAnchorJson = "",
            sourceText = "",
            prompt = "outfit",
            imagePath = "/tmp/outfit.png",
            createdAt = 2L
        )
        val existingAsset = StageArtAssetEntity(18L, NovelStageRepository.ASSET_SPRITE, "林晚", 301L, "base", 1L)

        val ignoredFlow = MutableStateFlow<Set<String>>(emptySet())
        val assetsFlow = MutableStateFlow(listOf(existingAsset))
        every { dao.observeMarks(18L) } returns flowOf(listOf(ch0Entity, ch1Entity))
        every { dao.observeAssets(18L) } returns assetsFlow
        every { illustrations.observeForBook(18L) } returns flowOf(listOf(baseSprite, outfitSprite))
        coEvery { dao.getMark(18L, 1) } returns ch1Entity
        coEvery { dao.getMarksBefore(18L, any()) } returns listOf(ch0Entity, ch1Entity)
        coEvery { dao.getAssets(18L) } answers { assetsFlow.value }
        coEvery { library.bookTextRevision(18L) } returns "rev-1"
        coEvery { library.getChapter(18L, 1) } returns ChapterEntity(2L, 18L, 1, "第二章", "", 100)
        coEvery { library.readChapterText(18L, any()) } returns "“这是什么？”小林惊呼。"
        every { settings.stageSettings } returns flowOf(StageSettings(novelCg = false))
        every { settings.ignoredNovelOutfits } returns ignoredFlow
        coEvery { settings.ignoreNovelOutfit(18L, any()) } coAnswers {
            ignoredFlow.value = ignoredFlow.value + "18:${secondArg<String>()}"
        }
        coEvery { illustrations.get(301L) } returns baseSprite
        coEvery { illustrations.get(302L) } returns outfitSprite
        coEvery {
            media.generateIllustration(
                automation = true,
                bookId = 18L,
                chapterIndex = any(),
                charOffset = any(),
                sourceText = any(),
                prompt = any(),
                personaId = any(),
                textAnchorJson = any(),
                persist = any(),
                beforePaidRequest = any(),
                beforePersist = any(), recipe = any(),
                size = any(),
                castKeys = any()
            )
        } returns outfitSprite

        val repository = createRepo(
            dao = dao,
            library = library,
            illustrations = illustrations,
            media = media,
            settings = settings,
            scope = scope
        )

        // 已有本名基础立绘后，用别名说话不会自动生成第二张立绘，也不会自动画新服装。
        val runResult = repository.refreshArt(18L, 1, NovelStageRepository.OWNER_VISUAL_NOVEL)
        assertEquals(0, runResult.generatedCount)
        coVerify(exactly = 0) {
            media.generateIllustration(18L, any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), automation = true)
        }

        val statusBefore = repository.observeStatus(18L, 1).first()
        assertEquals(1, statusBefore.pendingOutfits.size)
        val pending = statusBefore.pendingOutfits.single()
        assertEquals("林晚", pending.characterName)
        assertEquals("绯红礼服", pending.outfit)

        // 确认后生成服装立绘。
        val confirmResult = repository.confirmOutfitSprite(18L, pending)
        assertEquals(1, confirmResult.generatedCount)
        coVerify(exactly = 1) { dao.saveAsset(match { it.kind == NovelStageRepository.ASSET_SPRITE_OUTFIT }) }

        // 忽略后不再出现在待确认列表里。
        repository.ignoreOutfitChange(18L, pending)
        val statusAfterIgnore = repository.observeStatus(18L, 1).first { it.pendingOutfits.isEmpty() }
        assertTrue(statusAfterIgnore.pendingOutfits.isEmpty())
        scope.cancel()
    }

    @Test fun `失败素材可单张改词重试并支持仅重试全部失败项且默认使用免费档尺寸`() = runTest {
        val dao = mockk<NovelStageDao>(relaxed = true)
        val library = mockk<LibraryRepository>(relaxed = true)
        val illustrations = mockk<IllustrationRepository>(relaxed = true)
        val media = billingAwareMedia()
        val settings = mockk<ReaderSettingsRepository>(relaxed = true)
        val scope = CoroutineScope(SupervisorJob())

        val marks = NovelMarkResult(
            lines = mapOf(1 to listOf(NovelQuoteMark("苏婉", "微笑"))),
            places = listOf(NovelPlaceMark(1, "青石巷", "黄昏")),
            cast = listOf(NovelCastMark("苏婉", "", "girl", "long hair", "coat", "", "", "")),
            cg = NovelCgMark(1, "巷口重逢")
        )
        val cgImage = IllustrationEntity(id = 401L, bookId = 22L, chapterIndex = 0, charOffset = 0, textAnchorJson = "", sourceText = "“你好。”苏婉停在巷口。", prompt = "cg", imagePath = "/tmp/cg.png", createdAt = 1L)
        val bgImage = IllustrationEntity(id = 402L, bookId = 22L, chapterIndex = null, charOffset = null, textAnchorJson = "", sourceText = "", prompt = "bg", imagePath = "/tmp/bg.png", createdAt = 2L)
        val spImage = IllustrationEntity(id = 403L, bookId = 22L, chapterIndex = null, charOffset = null, textAnchorJson = "", sourceText = "", prompt = "sp", imagePath = "/tmp/sp.png", createdAt = 3L)
        val storedMark = ChapterStageMarkEntity(
            bookId = 22L,
            chapterIndex = 0,
            sourceRevision = "rev-1",
            status = NovelMarkDirector.STATUS_DONE,
            marksJson = NovelMarksCodec.encode(marks),
            cgIllustrationId = 401L,
            updatedAt = 1L
        )
        val assetsFlow = MutableStateFlow<List<StageArtAssetEntity>>(emptyList())
        every { dao.observeMarks(22L) } returns flowOf(listOf(storedMark))
        every { dao.observeAssets(22L) } returns assetsFlow
        every { illustrations.observeForBook(22L) } returns flowOf(listOf(cgImage, bgImage, spImage))
        coEvery { dao.getMark(22L, 0) } returns storedMark
        coEvery { dao.getMarksBefore(22L, any()) } returns listOf(storedMark)
        coEvery { dao.getAssets(22L) } answers { assetsFlow.value }
        coEvery { library.bookTextRevision(22L) } returns "rev-1"
        coEvery { library.getChapter(22L, 0) } returns ChapterEntity(1L, 22L, 0, "第一章", "", 100)
        coEvery { library.readChapterText(22L, any()) } returns "“你好。”苏婉停在巷口。"
        every { settings.stageSettings } returns flowOf(StageSettings())
        every { settings.ignoredNovelOutfits } returns flowOf(emptySet())
        coEvery { illustrations.get(401L) } returns cgImage
        coEvery { illustrations.get(402L) } returns bgImage
        coEvery { illustrations.get(403L) } returns spImage

        var bgFailOnce = true
        coEvery {
            media.generateIllustration(
                automation = true,
                bookId = 22L,
                chapterIndex = null,
                charOffset = any(),
                sourceText = any(),
                prompt = match { it.contains("青石巷") || it.contains("custom alley") },
                personaId = any(),
                textAnchorJson = any(),
                persist = any(),
                beforePaidRequest = any(),
                beforePersist = any(), recipe = any(),
                size = any(),
                castKeys = any()
            )
        } coAnswers {
            if (bgFailOnce) {
                bgFailOnce = false
                throw IllegalStateException("超时")
            }
            bgImage
        }
        var spFailOnce = true
        coEvery {
            media.generateIllustration(
                automation = true,
                bookId = 22L,
                chapterIndex = null,
                charOffset = any(),
                sourceText = any(),
                prompt = match { it.contains("long hair") },
                personaId = any(),
                textAnchorJson = any(),
                persist = any(),
                beforePaidRequest = any(),
                beforePersist = any(), recipe = any(),
                size = "832x1216",
                castKeys = any()
            )
        } coAnswers {
            if (spFailOnce) {
                spFailOnce = false
                throw IllegalStateException("限流")
            }
            spImage
        }

        val repository = createRepo(
            dao = dao,
            library = library,
            illustrations = illustrations,
            media = media,
            settings = settings,
            scope = scope
        )

        val initialRun = repository.refreshArt(22L, 0, NovelStageRepository.OWNER_VISUAL_NOVEL)
        assertEquals(0, initialRun.generatedCount)
        assertEquals(2, initialRun.failures.size)

        // 先验证默认传给生图服务的是 free 档尺寸 1216x832 与 832x1216
        coVerify(exactly = 1) {
            media.generateIllustration(automation = true, bookId = 22L, chapterIndex = null, charOffset = any(), sourceText = any(), prompt = match { it.contains("青石巷") }, personaId = any(), textAnchorJson = any(), persist = any(), beforePaidRequest = any(), beforePersist = any(), recipe = any(), size = "1216x832", castKeys = any())
        }
        coVerify(exactly = 1) {
            media.generateIllustration(automation = true, bookId = 22L, chapterIndex = null, charOffset = any(), sourceText = any(), prompt = match { it.contains("long hair") }, personaId = any(), textAnchorJson = any(), persist = any(), beforePaidRequest = any(), beforePersist = any(), recipe = any(), size = "832x1216", castKeys = any())
        }

        // 只单独改词重画背景「青石巷」，不能连带重画「苏婉」或 CG
        val singleBgResult = repository.retrySingleArt(
            bookId = 22L,
            chapterIndex = 0,
            kind = NovelStageRepository.ASSET_BACKGROUND,
            name = "青石巷",
            promptOverride = "custom alley, warm lantern",
            sizeOverride = "1216x832"
        )
        assertEquals(1, singleBgResult.generatedCount)
        assetsFlow.value = listOf(StageArtAssetEntity(22L, NovelStageRepository.ASSET_BACKGROUND, "青石巷", 402L, "bg", 2L))
        coVerify(exactly = 1) {
            media.generateIllustration(automation = true, bookId = 22L, chapterIndex = null, charOffset = any(), sourceText = any(), prompt = "custom alley, warm lantern", personaId = any(), textAnchorJson = any(), persist = any(), beforePaidRequest = any(), beforePersist = any(), recipe = any(), size = "1216x832", castKeys = any())
        }
        coVerify(exactly = 1) {
            media.generateIllustration(automation = true, bookId = 22L, chapterIndex = null, charOffset = any(), sourceText = any(), prompt = match { it.contains("long hair") }, personaId = any(), textAnchorJson = any(), persist = any(), beforePaidRequest = any(), beforePersist = any(), recipe = any(), size = "832x1216", castKeys = any())
        }

        // 一键仅重试失败项：只补剩下的「苏婉」立绘
        val failedRetry = repository.retryFailedArt(22L, 0, NovelStageRepository.OWNER_VISUAL_NOVEL)
        assertEquals(1, failedRetry.generatedCount)
        assertTrue(failedRetry.failures.isEmpty())
        coVerify(exactly = 2) {
            media.generateIllustration(automation = true, bookId = 22L, chapterIndex = null, charOffset = any(), sourceText = any(), prompt = match { it.contains("long hair") }, personaId = any(), textAnchorJson = any(), persist = any(), beforePaidRequest = any(), beforePersist = any(), recipe = any(), size = "832x1216", castKeys = any())
        }
        scope.cancel()
    }
}
