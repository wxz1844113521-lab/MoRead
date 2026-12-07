package com.mozhi.reader.ai.novel

import android.app.Application
import android.graphics.Bitmap
import androidx.room.Room
import com.mozhi.reader.ai.client.*
import com.mozhi.reader.ai.media.*
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.*
import com.mozhi.reader.core.datastore.ReaderSettingsRepository
import com.mozhi.reader.core.library.*
import com.mozhi.reader.core.media.*
import com.mozhi.reader.core.novel.*
import com.mozhi.reader.core.speech.TtsSettingsStore
import com.mozhi.reader.core.speech.TtsSettings
import io.mockk.*
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class NovelWorkbenchRepositoryTest {
    private lateinit var db: MoReadDatabase
    private lateinit var repository: NovelWorkbenchRepository
    private val library = mockk<LibraryRepository>()
    private val director = mockk<NovelMarkDirector>()
    private val consistency = mockk<ImageConsistencyRepository>()
    private val audiobook = mockk<AudiobookRepository>()
    private val media = mockk<AiMediaGenerationService>()
    private val settings = mockk<ImageApiSettingsStore>()
    private val channels = mockk<ImageGenerationChannelResolver>()
    private val tts = mockk<TtsSettingsStore>(relaxed = true)
    private val readerSettings = mockk<ReaderSettingsRepository>(relaxed = true)
    private val context get() = RuntimeEnvironment.getApplication()
    private val book = BookEntity(1, "Book", "", null, "", BookSourceType.TXT, 1, totalChapters = 3,
        maxReachedChapterIndex = 1, maxReachedCharOffset = 6)
    private val chapters = (0..2).map { ChapterEntity(bookId = 1, chapterIndex = it, title = "Chapter ${it + 1}", href = "", charCount = 12) }
    private val channel = ImageGenerationChannel("Local fake", "fake", ResolvedImageGeneration(mockk(), "fake", presetId = "fake"))
    private val emptyMarks = NovelMarkResult(emptyMap(), emptyList(), emptyList(), null)

    @Before fun setup() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(context, MoReadDatabase::class.java).build()
        db.bookDao().insertBook(book)
        coEvery { library.getBook(1) } returns book
        coEvery { library.getChapters(1) } returns chapters
        coEvery { library.readChapterText(1, any()) } returns "readabletext"
        coEvery { library.bookTextRevision(1) } returns "revision"
        coEvery { settings.currentGenerationDispatchSettings() } returns ImageGenerationDispatchSettings()
        coEvery { channels.resolve(any(), any()) } returns listOf(channel)
        coEvery { channels.resolveOne("fake", any()) } returns channel
        coEvery { consistency.style(1) } returns StyleSpec()
        coEvery { consistency.looks(1) } returns emptyList()
        coEvery { tts.current() } returns TtsSettings()
        coEvery { media.authorizeImageRequest(any(), any(), any(), any()) } returns
            ImageBillingDecision(ImageBillingRisk.FREE_SAFE, "1216x832", 28, "safe")
        mockkObject(NovelWorkbenchWorker.Companion)
        every { NovelWorkbenchWorker.enqueue(any(), any()) } just Runs
        repository = NovelWorkbenchRepository(context, db, library, director,
            IllustrationRepository(context, db.illustrationDao(), readerSettings), consistency, audiobook, media, settings, channels, tts)
    }
    @After fun teardown() { db.close(); unmockkObject(NovelWorkbenchWorker.Companion) }
    private fun task(id: String, kind: String = "MARK", status: String = "PENDING", chapter: Int = 1) =
        NovelWorkbenchTaskEntity(id, 1, chapter, kind, if (kind == "CG") chapter.toString() else id,
            "scene", prompt = "scene", scopeEnd = 6, sourceRevision = "revision", status = status, createdAt = 1, updatedAt = 1)

    @Test fun initialDraftFramingFollowsAssetTypeAndExplicitDefaultsAndHistoryWin() = runBlocking {
        var config = ImageApiSettings(provider = ImageApiProvider.GEMINI, activePresetId = "fake", aspectRatio = "auto")
        val client = mockk<ImageGenerationClient>()
        every { client.capabilities } returns ImageCapabilities()
        coEvery { settings.current() } answers { config }
        coEvery { channels.resolveOne("fake", any()) } answers {
            ImageGenerationChannel("Local fake", "fake", ResolvedImageGeneration(client, "fake", settings = config, presetId = "fake"))
        }
        val sprite = task("sprite", "SPRITE")
        val background = task("bg", "BACKGROUND")
        val initial = repository.drafts(listOf(sprite, background)).map { it.draft }
        assertEquals(listOf("2:3", "3:2"), initial.map { it.aspectRatio })
        config = config.copy(provider = ImageApiProvider.SD_WEBUI)
        assertEquals(listOf("832x1216", "1216x832"), repository.drafts(listOf(sprite, background)).map { it.draft.size })
        config = config.copy(provider = ImageApiProvider.OPENAI_IMAGES)
        assertEquals(listOf("1024x1536", "1536x1024"), repository.drafts(listOf(sprite, background)).map { it.draft.size })
        config = config.copy(provider = ImageApiProvider.GEMINI)
        repository.saveDefault(1, "BOOK", initial.first().copy(aspectRatio = "1:1"))
        assertEquals("1:1", repository.drafts(listOf(background)).single().draft.aspectRatio)
        repository.saveDefault(1, "BACKGROUND", initial.last().copy(aspectRatio = "16:9"))
        assertEquals("16:9", repository.drafts(listOf(background)).single().draft.aspectRatio)
        val recorded = background.copy(recipeJson = ImageRecipe(generationChannelPresetId = "fake", promptOverride = "recorded scene",
            generation = RecipeGenerationParameters(aspectRatio = "4:3")).encode())
        assertEquals("4:3", repository.drafts(listOf(recorded)).single().draft.aspectRatio)
    }

    @Test fun planningClampsBoundaryAndDeduplicatesWithoutReadingUnreadChapters() = runBlocking {
        assertEquals(2, repository.planChapters(1, 0, 2, readBounded = true))
        assertEquals(listOf(12, 6), db.novelWorkbenchDao().tasks(1).sortedBy { it.chapterIndex }.map { it.scopeEnd })
        assertEquals(0, repository.planChapters(1, 0, 2, readBounded = true))
        coVerify(exactly = 0) { library.readChapterText(1, chapters[2]) }
        coVerify(exactly = 0) { director.analyzeChapter(any(), any(), any()) }
    }
    @Test fun chapterResultsRemainCandidatesUntilAdoptedAndKeepExistingCg() = runBlocking {
        db.novelStageDao().saveMark(ChapterStageMarkEntity(1, 1, "revision", "DONE", marksJson = "previous",
            cgIllustrationId = 99, updatedAt = 1, scopeEnd = 3))
        db.novelWorkbenchDao().saveTask(task("mark"))
        coEvery { director.analyzeChapter(1, 1, 6) } returns NovelMarkOutcome.Success(emptyMarks)
        repository.run(1)
        assertEquals("REVIEW", db.novelWorkbenchDao().task("mark")!!.status)
        assertEquals("previous", db.novelStageDao().getMark(1, 1)!!.marksJson)
        assertTrue(db.novelWorkbenchDao().characters(1).isEmpty())
        repository.adopt("mark")
        assertEquals("DONE", db.novelWorkbenchDao().task("mark")!!.status)
        assertEquals(emptyMarks, NovelMarksCodec.decode(db.novelStageDao().getMark(1, 1)!!.marksJson))
        assertEquals(6, db.novelStageDao().getMark(1, 1)!!.scopeEnd)
        assertEquals(99L, db.novelStageDao().getMark(1, 1)!!.cgIllustrationId)
    }
    @Test fun pauseFinishesCurrentRequestButDoesNotClaimNextAndUnknownIsNotReplayed() = runBlocking {
        db.novelWorkbenchDao().saveTask(task("one"))
        db.novelWorkbenchDao().saveTask(task("two", chapter = 0))
        db.novelWorkbenchDao().saveTask(task("interrupted", status = "RUNNING"))
        coEvery { director.analyzeChapter(1, 1, 6) } coAnswers {
            repository.pause(1)
            NovelMarkOutcome.Success(emptyMarks)
        }
        repository.run(1)
        assertEquals("REVIEW", db.novelWorkbenchDao().task("one")!!.status)
        assertEquals("PAUSED", db.novelWorkbenchDao().task("two")!!.status)
        assertEquals("UNKNOWN", db.novelWorkbenchDao().task("interrupted")!!.status)
        repository.run(1)
        coVerify(exactly = 1) { director.analyzeChapter(any(), any(), any()) }
        repository.resume(1)
        assertEquals("PENDING", db.novelWorkbenchDao().task("two")!!.status)
        assertEquals("UNKNOWN", db.novelWorkbenchDao().task("interrupted")!!.status)
    }
    @Test fun bulkRetryOnlyRequeuesExplicitFailures() = runBlocking {
        listOf("FAILED", "UNKNOWN", "DONE", "REVIEW").forEach { db.novelWorkbenchDao().saveTask(task(it, status = it)) }
        repository.retry(1)
        assertEquals("PENDING", db.novelWorkbenchDao().task("FAILED")!!.status)
        assertEquals("UNKNOWN", db.novelWorkbenchDao().task("UNKNOWN")!!.status)
        assertEquals("DONE", db.novelWorkbenchDao().task("DONE")!!.status)
        repository.retry(1, "UNKNOWN")
        assertEquals("PENDING", db.novelWorkbenchDao().task("UNKNOWN")!!.status)
    }
    @Test fun retryAndNewTasksRemainWaitingWhilePaused() = runBlocking {
        repository.pause(1)
        db.novelWorkbenchDao().saveTask(task("failed", status = "FAILED"))
        repository.retry(1)
        assertEquals("PAUSED", db.novelWorkbenchDao().task("failed")!!.status)
        repository.planChapters(1, 0, 0, true)
        repository.run(1)
        coVerify(exactly = 0) { director.analyzeChapter(any(), any(), any()) }
    }
    @Test fun historyCleanupRetainsFormalImagesMultipleUsesAndDoesNotRegenerateExistingPortrait() = runBlocking {
        val imageId = db.illustrationDao().insert(IllustrationEntity(bookId = 1, prompt = "portrait", imagePath = "saved.png", recipeJson = "{\"seed\":7}", createdAt = 1))
        db.novelWorkbenchDao().saveCharacter(NovelWorkbenchCharacterEntity(1, "hero", "Hero", appearance = "white coat", confirmed = true, appearanceLocked = true, updatedAt = 1))
        db.novelStageDao().saveAsset(StageArtAssetEntity(1, "SPRITE", "hero", imageId, "portrait", 1))
        db.novelWorkbenchDao().saveTask(task("done", "SPRITE", "DONE").copy(illustrationId = imageId))
        db.novelWorkbenchDao().saveTask(task("review", "BACKGROUND", "REVIEW"))
        repository.linkImage(imageId, 0)
        repository.linkImage(imageId, 1)
        repository.clearHistory(1)
        assertNull(db.novelWorkbenchDao().task("done"))
        assertNotNull(db.novelWorkbenchDao().task("review"))
        assertEquals(2, db.workbenchRefinementDao().uses(1).size)
        assertEquals("{\"seed\":7}", db.illustrationDao().get(imageId)!!.recipeJson)
        assertTrue(repository.proposeArt(1, 0, 2, "hero").isEmpty())
        assertEquals(1, repository.proposeArt(1, 0, 2, "hero", force = true).size)
    }
    @Test fun submittedSnapshotUsesEditedPromptsFixedSeedAndOnlySelectedModel() = runBlocking {
        val client = mockk<ImageGenerationClient>()
        every { client.capabilities } returns ImageCapabilities(seed = true, multilingual = true)
        val cfg = ImageApiSettings(ImageApiProvider.SD_WEBUI, "http://localhost:7860", "model-a", steps = 20)
        val lane = ImageGenerationChannel("Exact", "fake", ResolvedImageGeneration(client, "model-a", presetId = "fake", settings = cfg))
        coEvery { channels.resolveOne("fake", any()) } returns lane
        coEvery { channels.resolveSnapshot(any(), any()) } returns lane
        coEvery { settings.current() } returns cfg
        val proposed = task("draft", "BACKGROUND")
        val draft = GenerationDraft("draft", "edited composition", "no watermark", "fake", size = "1216x832", count = 2, seed = 99)
        repository.submit(listOf(GenerationPlanItem(proposed, draft)), true)
        repository.submit(listOf(GenerationPlanItem(proposed, draft)), true)
        val tasks = db.novelWorkbenchDao().tasks(1)
        assertEquals(2, tasks.size)
        assertEquals(setOf(99L, 100L), tasks.map { ImageRecipeCodec.decode(it.recipeJson)!!.seed }.toSet())
        assertTrue(tasks.all { it.batchId.isNotBlank() })
        val snapshot = GenerationRequestSnapshot.decode(tasks.first().requestSnapshotJson)!!
        assertEquals("edited composition", snapshot.recipe.promptOverride)
        assertEquals("no watermark", snapshot.recipe.style.negative)
        assertEquals("model-a", snapshot.channels.single().model)
        coEvery { channels.resolveSnapshot(any(), any()) } returns null
        repository.run(1)
        assertTrue(db.novelWorkbenchDao().tasks(1).all { it.status == "BLOCKED" })
        coVerify(exactly = 0) { media.generateIllustration(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) }
    }
    @Test fun channelPoolRejectsDifferentConcreteModelsBeforePersistingOrRequesting() = runBlocking {
        val client = mockk<ImageGenerationClient>()
        every { client.capabilities } returns ImageCapabilities(multilingual = true)
        coEvery { channels.resolveOne("a", any()) } returns ImageGenerationChannel("A", "a", ResolvedImageGeneration(client, "NovelAI model-a"))
        coEvery { channels.resolveOne("b", any()) } returns ImageGenerationChannel("B", "b", ResolvedImageGeneration(client, "NovelAI model-b"))
        try {
            repository.submit(listOf(GenerationPlanItem(task("draft", "BACKGROUND"),
                GenerationDraft("draft", "landscape", presetId = "a", allowedPresetIds = listOf("a", "b")))), true)
            fail("different exact models must be rejected")
        } catch (_: IllegalArgumentException) { }
        assertTrue(db.novelWorkbenchDao().tasks(1).isEmpty())
    }
    @Test fun imageFailureDoesNotStopNextCandidateAndSnapshotKeepsSeed() = runBlocking {
        db.novelWorkbenchDao().saveTask(task("one", "BACKGROUND"))
        db.novelWorkbenchDao().saveTask(task("two", "BACKGROUND"))
        var requests = 0
        coEvery { media.generateIllustration(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } coAnswers {
            requests++
            if (requests == 1) throw AiClientException.Timeout()
            IllustrationEntity(bookId = 1, prompt = "scene", imagePath = "candidate.png", createdAt = 1)
        }
        repository.run(1)
        assertEquals(2, requests)
        assertEquals("UNKNOWN", db.novelWorkbenchDao().task("one")!!.status)
        assertEquals("REVIEW", db.novelWorkbenchDao().task("two")!!.status)
        val recipe = ImageRecipeCodec.decode(db.novelWorkbenchDao().task("one")!!.recipeJson)!!
        assertNotNull(recipe.seed)
        assertEquals("fake", recipe.generationChannelPresetId)
        repository.retry(1, "one")
        repository.run(1)
        assertEquals(recipe, ImageRecipeCodec.decode(db.novelWorkbenchDao().task("one")!!.recipeJson))
        assertEquals(3, requests)
        assertTrue(db.illustrationDao().getForBook(1).isEmpty())
    }
    @Test fun imageAdoptionPromotesPngAndPublishesStageReferenceOnlyOnce() = runBlocking {
        val dir = File(context.filesDir, "illustrations/1/annotations").apply { mkdirs() }
        val png = File(dir, "workbench-test.png")
        png.outputStream().use { Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
        File("${png.path}.recipe.json").writeText("{\"seed\":7}")
        val candidate = IllustrationEntity(bookId = 1, prompt = "portrait", imagePath = png.path, mediaType = "image/png", createdAt = 1)
        db.novelWorkbenchDao().saveTask(task("portrait", "SPRITE", "REVIEW").copy(candidateJson = WorkbenchCandidate.from(candidate).encode()))
        assertTrue(db.novelStageDao().getAssets(1).isEmpty())
        assertTrue(db.illustrationDao().getForBook(1).isEmpty())
        repository.adopt("portrait")
        repository.adopt("portrait")
        val saved = db.illustrationDao().getForBook(1).single()
        assertTrue(File(saved.imagePath).isFile)
        assertTrue(File("${saved.imagePath}.recipe.json").isFile)
        assertFalse(png.exists())
        assertEquals(saved.id, db.novelStageDao().getAssets(1).single().illustrationId)
        assertEquals("DONE", db.novelWorkbenchDao().task("portrait")!!.status)
        coVerify(exactly = 0) { readerSettings.setArtEmbedded(any(), any()) }
    }
    @Test fun stageCgBackfillDoesNotCreateAnInlineDuplicateAndUnlinkSurvivesReopen() = runBlocking {
        val id = db.illustrationDao().insert(IllustrationEntity(bookId = 1, chapterIndex = 1, charOffset = 4,
            sourceText = "text", prompt = "CG", imagePath = "cg.png", createdAt = 1))
        db.novelStageDao().saveMark(ChapterStageMarkEntity(1, 1, "revision", "DONE",
            marksJson = NovelMarksCodec.encode(emptyMarks), cgIllustrationId = id, updatedAt = 1))
        repository.backfillUses(1)
        val use = db.workbenchRefinementDao().uses(1).single()
        assertEquals("CG", use.purpose)
        repository.unlink(use)
        repository.backfillUses(1)
        assertTrue(db.workbenchRefinementDao().uses(1).none { it.current })
    }
    @Test fun adoptingRegeneratedSharedImageReplacesAllUsesAndKeepsOldVersion() = runBlocking {
        val old = db.illustrationDao().insert(IllustrationEntity(bookId = 1, prompt = "old", imagePath = "old.png", createdAt = 1))
        repository.linkImage(old, 0)
        repository.linkImage(old, 1)
        val png = File(context.filesDir, "illustrations/1/annotations/replacement.png").apply {
            parentFile!!.mkdirs()
            outputStream().use { Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        File("${png.path}.recipe.json").writeText("{\"seed\":42}")
        val candidate = IllustrationEntity(bookId = 1, chapterIndex = 0, sourceText = "readable", prompt = "new", imagePath = png.path, createdAt = 2)
        val replacement = repository.regenerate(old).copy(status = "REVIEW", candidateJson = WorkbenchCandidate.from(candidate).encode())
        db.novelWorkbenchDao().saveTask(replacement)
        repository.adopt(replacement.id)
        val images = db.illustrationDao().getForBook(1)
        val saved = images.single { it.id != old }
        val uses = db.workbenchRefinementDao().uses(1)
        assertEquals(setOf(0, 1), uses.filter { it.current && it.illustrationId == saved.id }.map { it.chapterIndex }.toSet())
        assertEquals(2, uses.count { !it.current && it.illustrationId == old })
        val reader = IllustrationRepository(context, db.illustrationDao(), readerSettings).observeForReader(1).first()
        assertEquals(setOf(0, 1), reader.filter { it.id == saved.id }.map { it.chapterIndex }.toSet())
        assertTrue(reader.none { it.id == old })
        repository.clearHistory(1)
        assertEquals(2, db.illustrationDao().getForBook(1).size)
        assertTrue(File("${saved.imagePath}.recipe.json").isFile)
    }
    @Test fun databaseHistoryPagesAreDisjointAndExcludeWorkInProgress() = runBlocking {
        repeat(65) { i -> db.novelWorkbenchDao().saveTask(task("history-$i", status = "DONE").copy(updatedAt = i.toLong())) }
        db.novelWorkbenchDao().saveTask(task("review", status = "REVIEW"))
        val first = db.novelWorkbenchDao().observeHistory(1, 30, 0).first()
        val second = db.novelWorkbenchDao().observeHistory(1, 30, 30).first()
        val third = db.novelWorkbenchDao().observeHistory(1, 30, 60).first()
        assertEquals(listOf(30, 30, 5), listOf(first.size, second.size, third.size))
        assertEquals(65, (first + second + third).map { it.id }.toSet().size)
        assertTrue((first + second + third).none { it.status == "REVIEW" })
    }
    @Test fun rejectedCandidateIsCleanedAndAdoptionFailureKeepsSourceForRetry() = runBlocking {
        val png = File(context.filesDir, "illustrations/1/annotations/discard.png").apply { parentFile!!.mkdirs(); writeBytes(byteArrayOf(1)) }
        val candidate = IllustrationEntity(bookId = 1, prompt = "scene", imagePath = png.path, createdAt = 1)
        db.novelWorkbenchDao().saveTask(task("discard", "CG", "REVIEW").copy(candidateJson = WorkbenchCandidate.from(candidate).encode()))
        try { repository.adopt("discard"); fail("missing chapter mark must fail") } catch (_: IllegalStateException) { }
        assertTrue(png.isFile)
        assertEquals("REVIEW", db.novelWorkbenchDao().task("discard")!!.status)
        assertTrue(db.illustrationDao().getForBook(1).isEmpty())
        repository.discard("discard")
        assertFalse(png.exists())
        assertEquals("DISMISSED", db.novelWorkbenchDao().task("discard")!!.status)
    }
    @Test fun renamedCharacterPreservesRoleAndReferenceAndLockedAppearanceSurvivesImport() = runBlocking {
        val person = NovelWorkbenchCharacterEntity(1, "original", "Hero", appearance = "white coat", confirmed = true,
            roleId = 17, appearanceLocked = true, voiceLocked = true, updatedAt = 1)
        db.novelWorkbenchDao().saveCharacter(person)
        db.audiobookDao().upsertRoles(listOf(AudiobookRoleEntity(id = 17, bookId = 1, name = "Hero", kind = "CHARACTER", voiceId = "saved-voice")))
        coEvery { audiobook.getRoles(1) } coAnswers { db.audiobookDao().getRoles(1) }
        coEvery { audiobook.updateRole(any()) } coAnswers { db.audiobookDao().updateRole(firstArg()) }
        coEvery { consistency.looks(1) } returns listOf(LookSpec("look-id", "original", "Hero", referenceIds = listOf("reference-id")))
        val updated = slot<LookSpec>()
        coEvery { consistency.saveLook(1, capture(updated)) } just Runs
        repository.confirmCharacter(person.copy(name = "Renamed hero"))
        assertEquals(17L, db.novelWorkbenchDao().characters(1).single().roleId)
        assertEquals("saved-voice", db.audiobookDao().getRoles(1).single().voiceId)
        assertEquals(listOf("reference-id"), updated.captured.referenceIds)
        assertEquals("look-id", updated.captured.id)
        val suggested = NovelCastMark("Hero", "", "other", "new appearance", "new outfit", "", "", "")
        db.novelStageDao().saveMark(ChapterStageMarkEntity(1, 1, "revision", "DONE", marksJson =
            NovelMarksCodec.encode(emptyMarks.copy(cast = listOf(suggested))), updatedAt = 1))
        repository.importCharacters(1)
        assertEquals("white coat", db.novelWorkbenchDao().characters(1).single().appearance)
        assertTrue(db.novelWorkbenchDao().characters(1).single().voiceLocked)
    }
    @Test fun failedCharacterConfirmationRollsBackNewRoleAndLeavesProposalUnconfirmed() = runBlocking {
        val person = NovelWorkbenchCharacterEntity(1, "hero", "Hero", updatedAt = 1)
        db.novelWorkbenchDao().saveCharacter(person)
        coEvery { audiobook.getRoles(1) } returns emptyList()
        coEvery { audiobook.addRole(any()) } coAnswers {
            val role = firstArg<AudiobookRoleEntity>()
            role.copy(id = db.audiobookDao().upsertRoles(listOf(role)).single())
        }
        coEvery { consistency.saveLook(any(), any()) } throws IllegalStateException("storage unavailable")
        try { repository.confirmCharacter(person); fail("must propagate failure") } catch (_: IllegalStateException) { }
        assertTrue(db.audiobookDao().getRoles(1).isEmpty())
        assertFalse(db.novelWorkbenchDao().characters(1).single().confirmed)
    }
    @Test fun switchingPortraitRetainsOldVersionsUpdatesActualChapterUsesAndSurvivesHistoryCleanup() = runBlocking {
        val person = NovelWorkbenchCharacterEntity(1, "hero", "Hero", appearance = "robe", confirmed = true, updatedAt = 1)
        db.novelWorkbenchDao().saveCharacter(person)
        val ids = (1..2).map { index -> db.illustrationDao().insert(IllustrationEntity(bookId = 1,
            prompt = "portrait-$index", imagePath = "$index.png", recipeJson = ImageRecipe(seed = index.toLong()).encode(), createdAt = index.toLong())) }
        ids.forEachIndexed { index, id -> db.workbenchRefinementDao().saveUse(IllustrationUseEntity(1, "SPRITE:hero", id,
            null, 0, "", "SPRITE", "hero", index == 0, index.toLong())) }
        db.novelStageDao().saveAsset(StageArtAssetEntity(1, "SPRITE", "hero", ids[0], "portrait-1", 1))
        val marks = NovelMarkResult(mapOf(1 to listOf(NovelQuoteMark(who = "Hero", face = ""))), emptyList(), emptyList(), null)
        db.novelStageDao().saveMark(ChapterStageMarkEntity(1, 1, "revision", "DONE", marksJson = NovelMarksCodec.encode(marks), updatedAt = 1))
        repository.backfillUses(1)
        repository.switchCharacterPortrait(1, "hero", ids[1])
        assertEquals(ids[1], db.novelStageDao().getAssets(1).single().illustrationId)
        val uses = db.workbenchRefinementDao().uses(1)
        assertTrue(uses.filter { it.current }.all { it.illustrationId == ids[1] })
        assertTrue(uses.any { it.illustrationId == ids[0] && !it.current })
        assertTrue(uses.any { it.chapterIndex == 1 && it.current && it.illustrationId == ids[1] })
        db.novelWorkbenchDao().saveTask(task("old-generation", "SPRITE", "DONE").copy(assetKey = "hero", illustrationId = ids[0]))
        repository.clearHistory(1)
        val portraits = buildCharacterPortraitLibrary("hero", db.illustrationDao().getForBook(1), db.workbenchRefinementDao().uses(1),
            db.novelStageDao().getAssets(1), db.novelWorkbenchDao().tasks(1))
        assertEquals(ids[1], portraits.current!!.id)
        assertEquals(ids.toSet(), portraits.saved.map { it.image.id }.toSet())
        val regenerated = repository.regenerate(ids[0])
        assertEquals("SPRITE", regenerated.kind)
        assertEquals("hero", regenerated.assetKey)
        assertEquals(1L, ImageRecipeCodec.decode(regenerated.recipeJson)!!.seed)
    }

    @Test fun portraitSwitchRejectsAnotherCharactersImageWithoutChangingCurrentUses() = runBlocking {
        db.novelWorkbenchDao().saveCharacter(NovelWorkbenchCharacterEntity(1, "hero", "Hero", updatedAt = 1))
        val image = db.illustrationDao().insert(IllustrationEntity(bookId = 1, prompt = "other", imagePath = "other.png", createdAt = 1))
        db.workbenchRefinementDao().saveUse(IllustrationUseEntity(1, "SPRITE:other", image, null, 0, "", "SPRITE", "other", updatedAt = 1))
        assertTrue(runCatching { repository.switchCharacterPortrait(1, "hero", image) }.isFailure)
        assertTrue(db.workbenchRefinementDao().uses(1).none { it.characterKey == "hero" })
        assertTrue(db.novelStageDao().getAssets(1).isEmpty())
    }

}
