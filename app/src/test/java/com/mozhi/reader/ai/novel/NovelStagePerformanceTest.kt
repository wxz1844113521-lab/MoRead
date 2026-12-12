package com.mozhi.reader.ai.novel

import com.mozhi.reader.ai.knowledge.BookCharacter
import com.mozhi.reader.ai.knowledge.BookCharacterGuide
import com.mozhi.reader.ai.knowledge.BookCharactersRepository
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
import com.mozhi.reader.core.novel.NovelMarkResult
import com.mozhi.reader.core.novel.NovelMarksCodec
import com.mozhi.reader.core.novel.NovelQuoteMark
import com.mozhi.reader.core.speech.TapVoiceRoleNames
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import java.util.Collections
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NovelStagePerformanceTest {
    @Test fun `VN跨章别名合并与立绘解析不在收集线程执行`() = verifyPresentation(visualNovel = true)

    @Test fun `舞台状态跨章别名合并不在收集线程执行`() = verifyPresentation(visualNovel = false)

    private fun verifyPresentation(visualNovel: Boolean) = runTest {
        val dao = mockk<NovelStageDao>(relaxed = true)
        val library = mockk<LibraryRepository>(relaxed = true)
        val audiobook = mockk<AudiobookRepository>(relaxed = true)
        val illustrations = mockk<IllustrationRepository>(relaxed = true)
        val settings = mockk<ReaderSettingsRepository>(relaxed = true)
        val characters = mockk<BookCharactersRepository>(relaxed = true)
        val consistency = mockk<ImageConsistencyRepository>(relaxed = true)
        val previousMarks = NovelMarkResult(
            lines = emptyMap(), places = emptyList(),
            cast = listOf(NovelCastMark("Lin-Wan", "小林；林晚", "girl", "black hair", "white dress", "", "", "")),
            cg = null
        )
        val currentMarks = NovelMarkResult(
            lines = mapOf(1 to listOf(NovelQuoteMark("小林", "微笑"))),
            places = emptyList(), cast = emptyList(), cg = null
        )
        val entities = listOf(currentMarks, previousMarks).mapIndexed { index, marks ->
            ChapterStageMarkEntity(
                bookId = 18L, chapterIndex = 1 - index, sourceRevision = "rev-1",
                status = NovelMarkDirector.STATUS_DONE, marksJson = NovelMarksCodec.encode(marks), updatedAt = 1L
            )
        }
        val sprite = IllustrationEntity(
            id = 301L, bookId = 18L, chapterIndex = null, charOffset = null, textAnchorJson = "",
            sourceText = "", prompt = "base", imagePath = "/tmp/base.png", createdAt = 1L
        )
        every { dao.observeMarks(18L) } returns flowOf(entities)
        every { dao.observeAssets(18L) } returns flowOf(listOf(
            StageArtAssetEntity(18L, NovelStageRepository.ASSET_SPRITE, "lin_wan", sprite.id, "base", 1L)
        ))
        every { illustrations.observeForBook(18L) } returns flowOf(listOf(sprite))
        every { illustrations.observeUses(18L) } returns flowOf(emptyList())
        every { settings.stageSettings } returns flowOf(StageSettings(novelSpriteMode = NovelArtMode.ALWAYS))
        every { settings.ignoredNovelOutfits } returns flowOf(emptySet())
        coEvery { dao.getMark(18L, 1) } returns entities.first()
        coEvery { library.bookTextRevision(18L) } returns "rev-1"
        coEvery { library.getChapter(18L, 1) } returns ChapterEntity(2L, 18L, 1, "第二章", "", 100)
        coEvery { library.readChapterText(18L, any()) } returns "“早安。”小林说。"
        coEvery { audiobook.getRoles(18L) } returns emptyList()
        coEvery { characters.currentGuide(18L) } returns BookCharacterGuide(
            characters = listOf(BookCharacter(
                name = "林晚", evidence = emptyList(), manualDescription = "black hair", sourceName = "lin_wan"
            )),
            scannedChapters = 1, sourceCharacters = 100L
        )
        coEvery { consistency.looks(18L) } returns emptyList()
        val repository = NovelStageRepository(
            mockk(relaxed = true), dao, library, audiobook, illustrations,
            dagger.Lazy { mockk(relaxed = true) }, settings, characters, consistency, mockk(relaxed = true), backgroundScope
        )
        val collectorThread = Thread.currentThread().id
        val matchingThreads = Collections.synchronizedList(mutableListOf<Long>())
        mockkObject(TapVoiceRoleNames)
        try {
            every { TapVoiceRoleNames.matches(any(), any(), any()) } answers {
                matchingThreads += Thread.currentThread().id
                callOriginal()
            }
            if (visualNovel) {
                val chapter = repository.observeVnChapterData(18L, 1).first()!!
                assertEquals("/tmp/base.png", chapter.spritePaths["小林"])
                assertEquals("/tmp/base.png", chapter.spritePaths["林晚"])
            } else {
                val status = repository.observeStatus(18L, 1).first()
                assertEquals("林晚", status.sprites.single().name)
                assertEquals(NovelStageArtState.GENERATED, status.sprites.single().state)
                assertEquals(sprite.id, status.sprites.single().illustrationId)
            }
            assertTrue("必须实际执行角色名匹配", matchingThreads.isNotEmpty())
            assertTrue("名字匹配不能占用展示流收集线程", matchingThreads.all { it != collectorThread })
        } finally {
            unmockkObject(TapVoiceRoleNames)
        }
    }
}
