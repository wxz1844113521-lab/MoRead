package com.mozhi.reader.ai.novel

import com.mozhi.reader.ai.client.AiClientException
import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.database.entity.NovelWorkbenchCharacterEntity
import com.mozhi.reader.core.database.entity.NovelWorkbenchTaskEntity
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class NovelWorkbenchModelsTest {
    private fun person(key: String, name: String = key, aliases: String = "") =
        NovelWorkbenchCharacterEntity(1, key, name, aliases, roleId = 17, updatedAt = 1)
    private fun task(status: String) = NovelWorkbenchTaskEntity("task", 1, 0, "CG", "0", "scene",
        sourceRevision = "r", status = status, createdAt = 1, updatedAt = 1)

    @Test fun renamedCharacterKeepsStableIdentityAndVoiceAssociation() {
        val renamed = person("old-name", "New name", "Old name; Captain")
        assertEquals(renamed, matchWorkbenchCharacter(listOf(renamed), "old-name", ""))
        assertEquals(renamed, matchWorkbenchCharacter(listOf(renamed), "CAPTAIN", ""))
        assertEquals(17L, renamed.roleId)
    }
    @Test fun ambiguousAliasesNeverMergeByPosition() {
        val people = listOf(person("one", aliases = "Captain"), person("two", aliases = "Captain"))
        assertNull(matchWorkbenchCharacter(people, "Captain", ""))
        assertNull(matchWorkbenchCharacter(people.reversed(), "Captain", ""))
    }
    @Test fun bulkRetryExcludesUnknownAndSuccessfulRequests() {
        assertTrue(task("FAILED").canRetry(null))
        listOf("UNKNOWN", "DONE", "REVIEW", "PAUSED", "RUNNING").forEach { assertFalse(task(it).canRetry(null)) }
        assertTrue(task("UNKNOWN").canRetry("task"))
        assertFalse(task("UNKNOWN").canRetry("other"))
    }
    @Test fun countsSeparateReviewFromPublishedResults() {
        val counts = WorkbenchCounts.of(listOf("DONE", "DISMISSED", "REVIEW", "FAILED", "UNKNOWN", "PENDING", "PAUSED", "RUNNING").map(::task))
        assertEquals(WorkbenchCounts(2, 1, 2, 2, 1), counts)
        assertEquals(8, counts.total)
        assertEquals(5f / 8, counts.fraction)
        assertEquals(0f, WorkbenchCounts.of(emptyList()).fraction)
    }
    @Test fun currentBatchStatisticsExcludeHistoryButRetainCompletedSlotsInActiveBatches() {
        val rows = listOf(
            com.mozhi.reader.core.database.dao.WorkbenchTaskCount("old", "DONE", 160),
            com.mozhi.reader.core.database.dao.WorkbenchTaskCount("active", "DONE", 2),
            com.mozhi.reader.core.database.dao.WorkbenchTaskCount("active", "REVIEW", 1),
            com.mozhi.reader.core.database.dao.WorkbenchTaskCount("active", "RUNNING", 1))
        assertEquals(WorkbenchCounts(2, 1, 0, 0, 1), WorkbenchCounts.fromBatches(activeWorkbenchBatches(rows).values.flatten()))
        assertTrue(activeWorkbenchBatches(rows.take(1)).isEmpty())
    }
    @Test fun unknownOutcomeIncludesTransportAndInvalidResponsesButNotRejectedRequests() {
        listOf(IOException(), AiClientException.Timeout(), AiClientException.Network(), AiClientException.Empty(),
            AiClientException.Malformed("bad image"), AiClientException.Http(503, null),
            AiClientException.FallbackExhausted(AiClientException.Http(400, null), AiClientException.Timeout()))
            .forEach { assertTrue(isWorkbenchRequestOutcomeUnknown(it)) }
        listOf(AiClientException.InvalidKey(), AiClientException.RateLimited(), AiClientException.Http(400, null),
            IllegalStateException("configuration")).forEach { assertFalse(isWorkbenchRequestOutcomeUnknown(it)) }
    }
    @Test fun candidateRoundTripKeepsAnchorRecipeAndPathWithoutPublishingAnId() {
        val image = IllustrationEntity(bookId = 1, chapterIndex = 2, charOffset = 42, sourceText = "quote",
            prompt = "scene", imagePath = "illustrations/1/annotations/candidate.png", mediaType = "image/png",
            pixelWidth = 32, pixelHeight = 48, recipeJson = "{\"seed\":42}", castKeys = "[\"one\"]",
            textAnchorJson = "{\"quote\":\"quote\"}", createdAt = 123)
        assertEquals(image, WorkbenchCandidate.decode(WorkbenchCandidate.from(image).encode())?.entity())
        assertNull(WorkbenchCandidate.decode("broken"))
    }
    @Test fun effectiveWorkbenchSizesMatchProviderPayloadAlignmentAndUnsupportedFields() {
        val sd = com.mozhi.reader.core.media.ImageApiSettings(provider = com.mozhi.reader.core.media.ImageApiProvider.SD_WEBUI)
        assertEquals("832x1216", sd.workbenchSize("835x1219"))
        assertEquals("", sd.workbenchSize("0x-1"))
        val openai = sd.copy(provider = com.mozhi.reader.core.media.ImageApiProvider.OPENAI_IMAGES)
        assertEquals("", openai.workbenchSize("832x1216"))
        assertEquals("1024x1536", openai.workbenchSize("1024x1536"))
        val nai = sd.copy(provider = com.mozhi.reader.core.media.ImageApiProvider.NOVELAI, freeTierOnly = false)
        assertEquals("832x1216", nai.workbenchSize("835x1219"))
        assertEquals("1216x832", nai.copy(freeTierOnly = true).workbenchSize("1536x1024"))
        assertEquals("", sd.copy(provider = com.mozhi.reader.core.media.ImageApiProvider.GEMINI).workbenchSize("835x1219"))
    }

    @Test fun portraitLibraryKeepsRetiredOutfitsAndPendingCandidatesScopedToStableCharacter() {
        fun image(id: Long) = IllustrationEntity(id, 1, prompt = "image-$id", imagePath = "$id.png", createdAt = id)
        val images = (1L..5L).map(::image)
        fun use(id: Long, kind: String, key: String = "hero", current: Boolean = true, chapter: Int? = null) =
            com.mozhi.reader.core.database.entity.IllustrationUseEntity(1, "$kind:$key", id, chapter, 0, "", kind, key, current, id)
        val uses = listOf(use(1, "SPRITE", current = false), use(2, "SPRITE"), use(3, "SPRITE_OUTFIT"),
            use(4, "SPRITE", "other"), use(5, "CG"), use(2, "SPRITE", chapter = 11).copy(useKey = "SPRITE:hero:chapter:11"))
        val candidate = WorkbenchCandidate.from(image(0).copy(imagePath = "annotations/candidate.png"))
        val pending = task("REVIEW").copy(kind = "SPRITE", assetKey = "hero", candidateJson = candidate.encode())
        val library = buildCharacterPortraitLibrary("hero", images, uses, emptyList(), listOf(pending))
        assertEquals(2L, library.current!!.id)
        assertEquals(listOf(2L, 3L, 1L), library.saved.map { it.image.id })
        assertEquals(listOf(11), library.saved.first().chapters)
        assertEquals("SPRITE_OUTFIT", library.saved[1].purpose)
        assertEquals(4, library.totalCount)
        assertEquals("annotations/candidate.png", library.pending.single().second.imagePath)
        assertTrue(buildCharacterPortraitLibrary("renamed-display-only", images, uses, emptyList(), listOf(pending)).saved.isEmpty())
        // The caller uses immutable characterKey, so changing the display name leaves all library entries intact.
        assertEquals(library, buildCharacterPortraitLibrary(person("hero", "New display name").characterKey,
            images, uses, emptyList(), listOf(pending)))
    }

    @Test fun legacyStagePortraitAndOutfitAreCollectedWithoutTaskHistory() {
        val images = (1L..3L).map { IllustrationEntity(it, 1, prompt = "portrait", imagePath = "$it.png", createdAt = it) }
        val assets = listOf(
            com.mozhi.reader.core.database.entity.StageArtAssetEntity(1, "SPRITE", "hero", 1, "", 1),
            com.mozhi.reader.core.database.entity.StageArtAssetEntity(1, "SPRITE_OUTFIT", "hero@winter", 2, "", 1),
            com.mozhi.reader.core.database.entity.StageArtAssetEntity(1, "SPRITE", "heroine", 3, "", 1))
        val result = buildCharacterPortraitLibrary("hero", images, emptyList(), assets, emptyList())
        assertEquals(1L, result.current!!.id)
        assertEquals(setOf(1L, 2L), result.saved.map { it.image.id }.toSet())
        assertEquals("SPRITE_OUTFIT", result.saved.last().purpose)
    }

}
