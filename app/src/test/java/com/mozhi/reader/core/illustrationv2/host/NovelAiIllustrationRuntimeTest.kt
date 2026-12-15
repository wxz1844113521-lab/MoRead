package com.mozhi.reader.core.illustrationv2.host

import android.content.Context
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.ResolvedImageGeneration
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ai.illustrationv2.sessionFingerprint
import com.mozhi.reader.ai.media.AiMediaGenerationService
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.ai.worldbook.WorldbookStage
import com.mozhi.reader.core.database.MoReadDatabase
import com.mozhi.reader.core.database.entity.BookEntity
import com.mozhi.reader.core.database.entity.BookSourceType
import com.mozhi.reader.core.database.entity.ChapterEntity
import com.mozhi.reader.core.library.ImageConsistencyRepository
import com.mozhi.reader.core.library.IllustrationRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.media.ImageApiPreset
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import com.mozhi.reader.core.media.ImageApiSettingsStore
import com.mozhi.reader.core.media.ImageProviderProfile
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NovelAiIllustrationRuntimeTest {
    @get:Rule val temporary = TemporaryFolder()
    private val library = mockk<LibraryRepository>()
    private val consistency = mockk<ImageConsistencyRepository>()
    private val database = mockk<MoReadDatabase>(relaxed = true)
    private val apiSettings = mockk<ImageApiSettingsStore>()
    private val clients = mockk<AiClientFactory>()
    private lateinit var runtime: NovelAiIllustrationRuntime
    private var body = "雨停了。" + "这是已经阅读的正文。".repeat(12)
    private var deletedBook: Long? = null
    private lateinit var documentId: String

    @Before fun setup() {
        val context = mockk<Context>()
        every { context.applicationContext } returns context
        every { context.filesDir } returns temporary.newFolder()
        coEvery { library.getBook(any()) } answers {
            val id = firstArg<Long>()
            if (deletedBook == id) null else BookEntity(id, "书名", "作者", null, "", BookSourceType.TXT,
                1, 1, maxReachedChapterIndex = 0, maxReachedCharOffset = body.length)
        }
        coEvery { library.getChapter(any(), 0) } answers { ChapterEntity(bookId = firstArg(), chapterIndex = 0,
            title = "第一章", href = "", charCount = body.length) }
        coEvery { library.readChapterTextStrict(any(), any()) } answers { body }
        coEvery { consistency.looks(any()) } returns emptyList()
        coEvery { consistency.style(any()) } returns StyleSpec()
        coEvery { database.novelWorkbenchDao().characters(any()) } returns emptyList()
        every { database.studioLibraryDao().observeMaterials(any()) } returns flowOf(emptyList())
        every { apiSettings.presets } returns flowOf(listOf(ImageApiPreset("scheme", "NovelAI", ImageApiProvider.NOVELAI,
            ImageProviderProfile(model = "nai-diffusion-4-5-full", size = "832x1216"))))
        coEvery { clients.imageGeneration("scheme") } returns ResolvedImageGeneration(mockk(), "NovelAI", presetId = "scheme",
            settings = ImageApiSettings(provider = ImageApiProvider.NOVELAI, model = "nai-diffusion-4-5-full"))
        runtime = NovelAiIllustrationRuntime(context, library, consistency, database, apiSettings, clients,
            mockk<AiMediaGenerationService>(), mockk<IllustrationRepository>())
        val document = runtime.worldbooks.import("""{"entries":{"0":{"uid":1,"comment":"正向","content":"red sky","constant":true,"disable":false}}}""", "规则")
        documentId = document.id
        runtime.worldbooks.setEntryStage(document.id, document.entries.first().id, WorldbookStage.POSITIVE)
        runtime.worldbooks.setMounted("7", document.id)
        runtime.worldbooks.setMounted("8", document.id)
    }

    private suspend fun create(bookId: Long = 7) = runtime.snapshot(bookId, 0,
        listOf(SelectedPassage("selected", 0, 0, 3, "雨停了")), emptyList(), "scheme", "只画此刻").let {
        runtime.create(it, listOf(listOf("selected")), emptyList())
    }

    @Test fun currentInputRebuildsSourceBodyRatherThanReusingSavedHash() = runBlocking {
        val session = create()
        assertEquals(sessionFingerprint(session.input), sessionFingerprint(runtime.currentInput(session)))
        body = body.dropLast(1) + "！"
        val live = runtime.currentInput(session)
        assertNotEquals(session.input.bodyHash, live.bodyHash)
        assertNotEquals(sessionFingerprint(session.input), sessionFingerprint(live))
        assertEquals(session.input.passages, live.passages)
    }

    @Test fun recoveryIsolatesDeletedBookAndNeverResendsOtherSession() = runBlocking {
        val broken = create(7)
        val healthy = create(8)
        deletedBook = 7
        runtime.service.recover()
        assertTrue(runtime.sessionNotices.value.containsKey(broken.id))
        assertFalse(runtime.sessionNotices.value.containsKey(healthy.id))
        assertEquals(sessionFingerprint(healthy.input), sessionFingerprint(runtime.currentInput(healthy)))
        assertTrue(runtime.sessions.store.load().sessions.all { it.shots.all { shot -> shot.versions.isEmpty() } })
    }

    @Test fun missingMountBlocksCreationAndRuleEditsInvalidateSavedReview() = runBlocking {
        val session = create()
        val entry = runtime.worldbooks.list().documents.first { it.id == documentId }.entries.first()
        runtime.worldbooks.setEntryEnabled(documentId, entry.id, false)
        assertNotEquals(sessionFingerprint(session.input), sessionFingerprint(runtime.currentInput(session)))
        runtime.worldbooks.setMounted("7", null)
        assertTrue(runCatching { runtime.currentInput(session) }.isFailure)
    }
}
