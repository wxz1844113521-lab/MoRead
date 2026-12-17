package com.mozhi.reader.feature.reader

import android.app.Application
import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mozhi.reader.R
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.ai.media.LookAttribute
import com.mozhi.reader.ai.media.ImageRecipeCodec
import com.mozhi.reader.ai.novel.NovelWorkbenchRepository
import com.mozhi.reader.core.characteranalysis.AutoAnalysisSettings
import com.mozhi.reader.core.characteranalysis.CharacterAnalysisDocument
import com.mozhi.reader.core.characteranalysis.CharacterSuggestion
import com.mozhi.reader.core.characteranalysis.SuggestionFields
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.BookEntity
import com.mozhi.reader.core.database.entity.BookSourceType
import com.mozhi.reader.core.database.entity.CharacterLookEntity
import com.mozhi.reader.core.database.entity.ChapterEntity
import com.mozhi.reader.core.database.entity.NovelWorkbenchCharacterEntity
import com.mozhi.reader.core.database.entity.StudioMaterialEntity
import com.mozhi.reader.core.library.ImageConsistencyRepository
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.library.StudioLibraryRepository
import com.mozhi.reader.core.illustrationv2.host.NovelAiIllustrationRuntime
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.feature.reader.characters.ReaderCharacterLibraryViewModel
import com.mozhi.reader.feature.reader.characters.appearanceNeedsLock
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ReaderCharacterLibraryTest {
    @get:Rule val temporary = TemporaryFolder()
    private lateinit var database: MoReadDatabase
    private val library = mockk<LibraryRepository>()
    private val workbench = mockk<NovelWorkbenchRepository>()
    private val consistency = mockk<ImageConsistencyRepository>()
    private val materials = mockk<StudioLibraryRepository>()
    private lateinit var runtime: NovelAiIllustrationRuntime
    private lateinit var viewModel: ReaderCharacterLibraryViewModel
    private var bookId = 0L

    @Before
    fun setUp() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), MoReadDatabase::class.java).build()
        val book = BookEntity(title = "Local test", author = "", coverPath = null, epubPath = "",
            sourceType = BookSourceType.TXT, importedAt = 1, totalChapters = 8,
            maxReachedChapterIndex = 3, maxReachedCharOffset = 50)
        bookId = database.bookDao().insertBook(book)
        coEvery { library.getBook(bookId) } returns book.copy(id = bookId)
        every { workbench.dao } returns database.novelWorkbenchDao()
        every { materials.observeMaterials(bookId) } returns flowOf(emptyList())
        coEvery { consistency.saveLook(any(), any()) } returns Unit
        val settings = mockk<ImageApiSettingsStore>()
        every { settings.presets } returns flowOf(emptyList())
        runtime = NovelAiIllustrationRuntime(ApplicationProvider.getApplicationContext(), library, consistency,
            database, settings, mockk<AiClientFactory>(), mockk<AiMediaGenerationService>(),
            mockk<IllustrationRepository>())
        runtime.analysisStore.update { CharacterAnalysisDocument() }
        viewModel = ReaderCharacterLibraryViewModel(library, workbench, consistency, materials, database, runtime,
            ApplicationProvider.getApplicationContext<Context>())
    }

    @After
    fun tearDown() {
        viewModel.viewModelScope.cancel()
        database.close()
        Dispatchers.resetMain()
    }

    @Test
    fun manualCharacterIsSavedToExistingLocalStoreAndLookWithoutGeneration() = runBlocking {
        open()
        val look = slot<LookSpec>()
        coEvery { consistency.saveLook(bookId, capture(look)) } returns Unit
        viewModel.saveCharacter(null, " 小禾 ", "黑色长发，棕色眼睛", true)
        settled()
        val person = database.novelWorkbenchDao().characters(bookId).single()
        assertEquals("小禾", person.name)
        assertEquals(2, person.sinceChapter)
        assertTrue(person.confirmed && person.appearanceLocked)
        assertEquals(person.characterKey, look.captured.characterKey)
        assertEquals("manual", look.captured.source)
        assertEquals(person.appearance, look.captured.natural)
        coVerify(exactly = 0) { workbench.confirmCharacter(any()) }
        coEvery { consistency.looks(bookId) } returns listOf(look.captured)
        coEvery { library.getChapter(bookId, 2) } returns ChapterEntity(bookId = bookId, chapterIndex = 2,
            title = "Chapter", href = "", charCount = 3)
        coEvery { library.readChapterTextStrict(bookId, any()) } returns "正文。"
        val settings = mockk<ImageApiSettingsStore>()
        every { settings.presets } returns flowOf(emptyList())
        val context = mockk<Context>()
        every { context.applicationContext } returns context
        every { context.filesDir } returns temporary.newFolder()
        val runtime = NovelAiIllustrationRuntime(context, library, consistency, database, settings,
            mockk<AiClientFactory>(), mockk<AiMediaGenerationService>(), mockk<IllustrationRepository>())
        val available = runtime.context(bookId, 2).characters.single()
        assertEquals(person.characterKey, available.key)
        assertTrue(available.appearanceLocked)
        assertEquals(look.captured, available.appearances.single())
    }

    @Test
    fun futureCharactersStayHiddenAndCannotBeEdited() = runBlocking {
        database.novelWorkbenchDao().saveCharacter(NovelWorkbenchCharacterEntity(bookId, "future", "后文人物",
            sinceChapter = 4, updatedAt = 1))
        open()
        assertTrue(viewModel.state.value.characters.isEmpty())
        viewModel.saveCharacter("future", "改名", "外貌", true)
        settled()
        assertNotNull(viewModel.state.value.error)
        assertEquals("后文人物", database.novelWorkbenchDao().characters(bookId).single().name)
        coVerify(exactly = 0) { workbench.confirmCharacter(any()) }
    }

    @Test
    fun editingCreatesCurrentManualLookAndPreservesHistoricalEvidence() = runBlocking {
        database.novelWorkbenchDao().saveCharacter(NovelWorkbenchCharacterEntity(bookId, "existing", "人物",
            appearance = "旧外貌", sinceChapter = 0, updatedAt = 1))
        val original = LookSpec("old-look", "existing", "人物", sinceChapter = 0, natural = "旧外貌",
            source = "extracted", attributes = listOf(LookAttribute("眼睛", "黑色", 0, 0, 2, "原文")),
            referenceIds = listOf("old-reference"))
        val row = saveLookRow(original)
        open()
        val saved = slot<LookSpec>()
        coEvery { consistency.saveLook(bookId, capture(saved)) } returns Unit
        viewModel.saveCharacter("existing", "人物", "手动审核的新外貌", true)
        settled()
        val character = database.novelWorkbenchDao().characters(bookId).single()
        assertEquals(0, character.sinceChapter)
        assertTrue(character.confirmed && character.appearanceLocked)
        assertEquals(2, saved.captured.sinceChapter)
        assertEquals("manual", saved.captured.source)
        assertTrue(saved.captured.attributes.isEmpty() && saved.captured.referenceIds.isEmpty())
        assertEquals(row, database.imageConsistencyDao().looks(bookId).single())
        coVerify(exactly = 0) { workbench.confirmCharacter(any()) }
    }

    @Test
    fun sameChapterSourceEvidenceCannotBeOverwrittenOrPartiallyConfirmCharacter() = runBlocking {
        val character = NovelWorkbenchCharacterEntity(bookId, "existing", "人物", appearance = "原外貌",
            sinceChapter = 2, updatedAt = 1)
        database.novelWorkbenchDao().saveCharacter(character)
        val row = saveLookRow(LookSpec("evidence", "existing", "人物", sinceChapter = 2,
            natural = "原外貌", source = "extracted"))
        open()
        viewModel.saveCharacter("existing", "新名字", "新外貌", true)
        settled()
        assertEquals(ApplicationProvider.getApplicationContext<Context>().getString(R.string.nai_library_evidence_protected),
            viewModel.state.value.error)
        assertEquals(character, database.novelWorkbenchDao().characters(bookId).single())
        assertEquals(row, database.imageConsistencyDao().looks(bookId).single())
        coVerify(exactly = 0) { consistency.saveLook(any(), any()) }
    }

    @Test
    fun sameChapterManualLookKeepsItsIdentityWhenEdited() = runBlocking {
        database.novelWorkbenchDao().saveCharacter(NovelWorkbenchCharacterEntity(bookId, "existing", "人物",
            sinceChapter = 1, updatedAt = 1))
        saveLookRow(LookSpec("manual-id", "existing", "人物", sinceChapter = 2, natural = "手动外貌"))
        open()
        val saved = slot<LookSpec>()
        coEvery { consistency.saveLook(bookId, capture(saved)) } returns Unit
        viewModel.saveCharacter("existing", "人物", "修改手动外貌", true)
        settled()
        assertEquals("manual-id", saved.captured.id)
        assertEquals(2, saved.captured.sinceChapter)
        assertEquals("修改手动外貌", saved.captured.natural)
        assertEquals(1, database.novelWorkbenchDao().characters(bookId).single().sinceChapter)
    }

    @Test
    fun failedManualLookSaveRollsBackCharacterChanges() = runBlocking {
        val character = NovelWorkbenchCharacterEntity(bookId, "existing", "人物", sinceChapter = 1, updatedAt = 1)
        database.novelWorkbenchDao().saveCharacter(character)
        open()
        coEvery { consistency.saveLook(any(), any()) } throws IllegalStateException("storage error")
        viewModel.saveCharacter("existing", "新名字", "新外貌", true)
        settled()
        assertEquals("storage error", viewModel.state.value.error)
        assertEquals(character, database.novelWorkbenchDao().characters(bookId).single())
    }

    @Test
    fun outfitsAreExplicitBookProfilesAndGlobalProfilesCannotBeOverwritten() = runBlocking {
        open()
        val saved = slot<StudioMaterialEntity>()
        coEvery { materials.saveMaterial(capture(saved)) } returns Unit
        viewModel.saveOutfit(null, "雨衣", "深蓝色雨衣", true)
        settled()
        assertEquals(bookId, saved.captured.bookId)
        assertEquals("OUTFIT", saved.captured.kind)
        assertEquals("深蓝色雨衣", saved.captured.description)
        assertFalse(saved.captured.id.isBlank())
        coEvery { materials.getMaterial("global") } returns saved.captured.copy(id = "global", bookId = null)
        viewModel.saveOutfit("global", "改名", "变更", true)
        settled()
        assertNotNull(viewModel.state.value.error)
        coVerify(exactly = 1) { materials.saveMaterial(any()) }
    }

    @Test
    fun immediateAnalysisCheckWaitsUntilTheFirstChapterIsCompleted() = runBlocking {
        val stored = database.bookDao().getBook(bookId)!!
        coEvery { library.getBook(bookId) } returns stored.copy(maxReachedChapterIndex = 0)
        open()
        withTimeout(10_000) { viewModel.state.first { it.analysisNote != null && !it.analyzing } }
        assertEquals(ApplicationProvider.getApplicationContext<Context>().getString(
            R.string.nai_analysis_result_waiting, 0), viewModel.state.value.analysisNote)
    }

    @Test
    fun immediateAnalysisCheckExplainsWhenAutomaticAnalysisIsDisabled() = runBlocking {
        runtime.characterAnalysis.updateSettings(global = AutoAnalysisSettings(enabled = false))
        open()
        withTimeout(10_000) { viewModel.state.first { it.analysisNote != null && !it.analyzing } }
        assertEquals(ApplicationProvider.getApplicationContext<Context>().getString(
            R.string.nai_analysis_result_disabled), viewModel.state.value.analysisNote)
    }

    @Test
    fun immediateAnalysisCheckExplainsWhenSuggestionsPauseTheQueue() = runBlocking {
        runtime.characterAnalysis.updateSettings(autoApplyNonCriticalSuggestions = false)
        runtime.analysisStore.update { document -> document.copy(suggestions = listOf(
            CharacterSuggestion("pending", bookId, "character", "人物", "appearance", "旧", "新", 0, 4)
        )) }
        open()
        withTimeout(10_000) { viewModel.state.first { it.analysisNote != null && !it.analyzing } }
        assertEquals(ApplicationProvider.getApplicationContext<Context>().getString(
            R.string.nai_analysis_result_paused, 1), viewModel.state.value.analysisNote)
    }

    @Test
    fun quietModeSwitchPersistsAndPendingSuggestionsNeverPauseOrWarn() = runBlocking {
        val stored = database.bookDao().getBook(bookId)!!
        coEvery { library.getBook(bookId) } returns stored.copy(maxReachedChapterIndex = 0)
        runtime.analysisStore.update { document -> document.copy(suggestions = listOf(
            CharacterSuggestion("pending", bookId, "character", "人物", SuggestionFields.APPEARANCE, "旧", "新", 0, 4)
        )) }
        open()
        withTimeout(10_000) { viewModel.state.first { it.analysisNote != null && !it.analyzing && !it.busy } }
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertTrue(viewModel.state.value.autoApplyNonCriticalSuggestions)
        assertEquals(0, viewModel.state.value.pendingCount)
        assertEquals(1, viewModel.state.value.suggestions.size)
        assertFalse(viewModel.state.value.analysis.paused)
        assertEquals(context.getString(R.string.character_quiet_analysis_result_pending, 1), viewModel.state.value.analysisNote)

        viewModel.setAutoApplyNonCritical(false)
        settled()
        assertFalse(viewModel.state.value.autoApplyNonCriticalSuggestions)
        assertFalse(runtime.characterAnalysis.autoApplyNonCriticalSuggestions())
        assertEquals(1, viewModel.state.value.pendingCount)
        viewModel.setAutoApplyNonCritical(true)
        settled()
        assertTrue(viewModel.state.value.autoApplyNonCriticalSuggestions)
        assertTrue(runtime.characterAnalysis.autoApplyNonCriticalSuggestions())
        assertEquals(0, viewModel.state.value.pendingCount)
    }

    @Test
    fun immediateAnalysisCheckSurfacesFailureInsteadOfSilentlyIgnoringIt() = runBlocking {
        coEvery { library.getBook(bookId) } throws IllegalStateException("analysis unavailable")
        viewModel.open(bookId, 2)
        withTimeout(10_000) { viewModel.state.first { it.analysisNote != null && !it.analyzing } }
        assertEquals(ApplicationProvider.getApplicationContext<Context>().getString(
            R.string.nai_analysis_result_failed, "analysis unavailable"), viewModel.state.value.analysisNote)
    }

    @Test
    fun oneTapLockConfirmsCharacterAndCreatesManualLookForGeneration() = runBlocking {
        runtime.characterAnalysis.updateSettings(global = AutoAnalysisSettings(enabled = false))
        database.novelWorkbenchDao().saveCharacter(NovelWorkbenchCharacterEntity(bookId, "hero", "沈棠",
            appearance = "黑发红瞳", sinceChapter = 0, confirmed = false, appearanceLocked = false, updatedAt = 1))
        coEvery { consistency.looks(bookId) } returns emptyList()
        val savedLook = slot<LookSpec>()
        coEvery { consistency.saveLook(bookId, capture(savedLook)) } returns Unit
        open()
        assertTrue(appearanceNeedsLock(viewModel.state.value.characters.single()))
        viewModel.setAppearanceLocked("hero", true)
        settled()
        assertNull(viewModel.state.value.error)
        val stored = database.novelWorkbenchDao().characters(bookId).single()
        assertTrue(stored.confirmed && stored.appearanceLocked)
        assertFalse(appearanceNeedsLock(stored))
        assertEquals("hero", savedLook.captured.characterKey)
        assertEquals("黑发红瞳", savedLook.captured.natural)
        assertEquals("manual", savedLook.captured.source)
        assertEquals(0, savedLook.captured.sinceChapter)

        viewModel.setAppearanceLocked("hero", false)
        settled()
        val unlocked = database.novelWorkbenchDao().characters(bookId).single()
        assertFalse(unlocked.appearanceLocked)
        assertTrue(unlocked.confirmed)
        coVerify(exactly = 1) { consistency.saveLook(bookId, any()) }
    }

    @Test
    fun oneTapLockRejectsCharacterWithoutAppearance() = runBlocking {
        runtime.characterAnalysis.updateSettings(global = AutoAnalysisSettings(enabled = false))
        database.novelWorkbenchDao().saveCharacter(NovelWorkbenchCharacterEntity(bookId, "blank", "无名",
            appearance = "", sinceChapter = 0, updatedAt = 1))
        open()
        viewModel.setAppearanceLocked("blank", true)
        settled()
        assertEquals(ApplicationProvider.getApplicationContext<Context>().getString(
            R.string.nai_library_lock_requires_appearance), viewModel.state.value.error)
        val stored = database.novelWorkbenchDao().characters(bookId).single()
        assertFalse(stored.appearanceLocked)
        assertFalse(stored.confirmed)
        coVerify(exactly = 0) { consistency.saveLook(any(), any()) }
    }

    @Test
    fun lockAllLocksOnlyCharactersThatHaveAppearance() = runBlocking {
        runtime.characterAnalysis.updateSettings(global = AutoAnalysisSettings(enabled = false))
        val dao = database.novelWorkbenchDao()
        dao.saveCharacter(NovelWorkbenchCharacterEntity(bookId, "a", "甲", appearance = "青衣长发",
            sinceChapter = 0, confirmed = false, appearanceLocked = false, updatedAt = 1))
        dao.saveCharacter(NovelWorkbenchCharacterEntity(bookId, "b", "乙", appearance = "短发",
            sinceChapter = 0, confirmed = true, appearanceLocked = true, updatedAt = 1))
        dao.saveCharacter(NovelWorkbenchCharacterEntity(bookId, "c", "丙", appearance = "",
            sinceChapter = 0, confirmed = false, appearanceLocked = false, updatedAt = 1))
        coEvery { consistency.looks(bookId) } returns emptyList()
        val savedLook = slot<LookSpec>()
        coEvery { consistency.saveLook(bookId, capture(savedLook)) } returns Unit
        open()
        assertEquals(1, viewModel.state.value.characters.count { appearanceNeedsLock(it) })
        viewModel.lockAllAppearances()
        settled()
        assertNull(viewModel.state.value.error)
        val stored = dao.characters(bookId).associateBy { it.characterKey }
        assertTrue(stored.getValue("a").confirmed && stored.getValue("a").appearanceLocked)
        assertTrue(stored.getValue("b").confirmed && stored.getValue("b").appearanceLocked)
        assertFalse(stored.getValue("c").confirmed || stored.getValue("c").appearanceLocked)
        assertEquals("a", savedLook.captured.characterKey)
        assertEquals("青衣长发", savedLook.captured.natural)
        assertEquals("manual", savedLook.captured.source)
    }

    @Test
    fun acceptingAppearanceSuggestionLocksCharacterAndCreatesManualLook() = runBlocking {
        runtime.characterAnalysis.updateSettings(global = AutoAnalysisSettings(enabled = false))
        database.novelWorkbenchDao().saveCharacter(NovelWorkbenchCharacterEntity(bookId, "hero", "沈棠",
            appearance = "旧外貌", sinceChapter = 0, confirmed = true, appearanceLocked = false, updatedAt = 1))
        runtime.analysisStore.update { document ->
            document.copy(suggestions = listOf(
                CharacterSuggestion("s1", bookId, "hero", "沈棠", SuggestionFields.APPEARANCE,
                    "旧外貌", "新外貌", 0, 0)
            ))
        }
        coEvery { consistency.looks(bookId) } returns emptyList()
        val savedLook = slot<LookSpec>()
        coEvery { consistency.saveLook(bookId, capture(savedLook)) } returns Unit
        open()
        assertEquals(1, viewModel.state.value.suggestions.size)
        viewModel.reviewSuggestion("s1", true)
        settled()
        assertNull(viewModel.state.value.error)
        val stored = database.novelWorkbenchDao().characters(bookId).single()
        assertEquals("新外貌", stored.appearance)
        assertTrue(stored.confirmed && stored.appearanceLocked)
        assertEquals("hero", savedLook.captured.characterKey)
        assertEquals("新外貌", savedLook.captured.natural)
        assertEquals("manual", savedLook.captured.source)
    }

    @Test
    fun reviewAllAcceptanceLocksNewAppearanceCharacterForGeneration() = runBlocking {
        runtime.characterAnalysis.updateSettings(global = AutoAnalysisSettings(enabled = false))
        runtime.analysisStore.update { document ->
            document.copy(suggestions = listOf(
                CharacterSuggestion("s1", bookId, null, "阿青", SuggestionFields.APPEARANCE,
                    "", "青衫长发", 0, 1)
            ))
        }
        coEvery { consistency.looks(bookId) } returns emptyList()
        val savedLook = slot<LookSpec>()
        coEvery { consistency.saveLook(bookId, capture(savedLook)) } returns Unit
        open()
        viewModel.reviewAllSuggestions(true)
        settled()
        assertNull(viewModel.state.value.error)
        val stored = database.novelWorkbenchDao().characters(bookId).single()
        assertEquals("阿青", stored.name)
        assertTrue(stored.confirmed && stored.appearanceLocked)
        assertEquals(stored.characterKey, savedLook.captured.characterKey)
        assertEquals("青衫长发", savedLook.captured.natural)
        assertEquals("manual", savedLook.captured.source)
        assertEquals(0, savedLook.captured.sinceChapter)
    }

    @Test
    fun dnaStateExposesConflictsAndAliasMergeSuggestions() = runBlocking {
        runtime.characterAnalysis.updateSettings(global = AutoAnalysisSettings(enabled = false))
        val dao = database.novelWorkbenchDao()
        dao.saveCharacter(NovelWorkbenchCharacterEntity(bookId, "short", "林晚", sinceChapter = 0, updatedAt = 1))
        dao.saveCharacter(NovelWorkbenchCharacterEntity(bookId, "long", "林晚晚", aliases = "晚晚", sinceChapter = 0, updatedAt = 1))
        dao.saveCharacter(NovelWorkbenchCharacterEntity(bookId, "other", "顾沉", aliases = "晚晚", sinceChapter = 0, updatedAt = 1))
        open()
        val state = viewModel.state.value
        assertTrue(state.dnaConflicts.any { it.contains("晚晚") })
        val suggestion = state.aliasMergeSuggestions.single { it.alias == "林晚" }
        assertEquals("long", suggestion.canonicalKey)
        assertEquals("林晚晚", suggestion.canonicalName)
    }

    @Test
    fun mergingCharactersMovesLooksAndKeepsLockedTargetAppearance() = runBlocking {
        runtime.characterAnalysis.updateSettings(global = AutoAnalysisSettings(enabled = false))
        val dao = database.novelWorkbenchDao()
        dao.saveCharacter(NovelWorkbenchCharacterEntity(bookId, "long", "林晚晚", aliases = "晚晚", appearance = "已锁定的黑长发",
            sinceChapter = 0, confirmed = true, appearanceLocked = true, updatedAt = 1))
        dao.saveCharacter(NovelWorkbenchCharacterEntity(bookId, "short", "林晚", aliases = "小晚", appearance = "短发",
            sinceChapter = 0, confirmed = true, updatedAt = 1))
        saveLookRow(LookSpec("t-2", "long", "林晚晚", sinceChapter = 2, natural = "主角色风衣"))
        saveLookRow(LookSpec("s-0", "short", "林晚", sinceChapter = 0, natural = "白衬衫"))
        saveLookRow(LookSpec("s-2", "short", "林晚", sinceChapter = 2, natural = "冲突红裙"))
        val repository = ImageConsistencyRepository(database, library, mockk(relaxed = true), mockk(relaxed = true),
            mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true), ApplicationProvider.getApplicationContext<Context>())
        val vm = ReaderCharacterLibraryViewModel(library, workbench, repository, materials, database, runtime,
            ApplicationProvider.getApplicationContext<Context>())
        try {
            vm.open(bookId, 2)
            withTimeout(10_000) { vm.state.first { it.ready && !it.busy } }
            vm.mergeCharacters("short", "long")
            withTimeout(10_000) { vm.state.first { !it.busy && it.mergeNote != null } }
            val stored = dao.characters(bookId).single()
            assertEquals("long", stored.characterKey)
            assertEquals(listOf("晚晚", "林晚", "小晚"), stored.aliases.split('，'))
            assertEquals("已锁定的黑长发", stored.appearance)
            assertTrue(stored.appearanceLocked)
            val looks = database.imageConsistencyDao().looks(bookId)
            assertEquals(listOf(0, 2), looks.map { it.sinceChapter })
            assertTrue(looks.all { it.characterKey == "long" })
            val specs = looks.associate { it.sinceChapter to ImageRecipeCodec.json.decodeFromString<LookSpec>(it.specJson) }
            assertEquals("白衬衫", specs.getValue(0).natural)
            assertEquals("long", specs.getValue(0).characterKey)
            assertEquals("林晚晚", specs.getValue(0).name)
            assertEquals("主角色风衣", specs.getValue(2).natural)
            val state = vm.state.value
            assertEquals(1, state.characters.size)
            assertEquals(ApplicationProvider.getApplicationContext<Context>().getString(
                R.string.character_dna2_merge_done, "林晚", "林晚晚"), state.mergeNote)
            assertTrue(state.aliasMergeSuggestions.isEmpty() && state.dnaConflicts.isEmpty())
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    private suspend fun open() {
        viewModel.open(bookId, 2)
        withTimeout(10_000) { viewModel.state.first { it.ready && !it.busy } }
    }

    private suspend fun saveLookRow(look: LookSpec): CharacterLookEntity {
        val row = CharacterLookEntity(look.id, bookId, look.characterKey, look.sinceChapter,
            ImageRecipeCodec.json.encodeToString(look))
        database.imageConsistencyDao().saveLook(row)
        return row
    }

    private suspend fun settled() = withTimeout(10_000) { viewModel.state.first { !it.busy } }
}
