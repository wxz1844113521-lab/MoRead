package com.mozhi.reader.feature.illustration

import com.mozhi.reader.core.database.entity.IllustrationEntity
import com.mozhi.reader.core.database.entity.IllustrationQueueEntity
import com.mozhi.reader.core.database.entity.StudioMaterialEntity
import com.mozhi.reader.ai.media.ImageRecipe
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class StudioWorkbenchTest {
    private fun item(id: Long, chapter: Int?, offset: Int? = null, prompt: String = "scene $id",
        source: String = "text $id", cast: String = "[]", favorite: Boolean = false,
        createdAt: Long = id * 100, backend: String = "", mediaType: String? = null,
        imagePath: String = "/tmp/$id.png") = IllustrationEntity(
        id = id, bookId = 7, chapterIndex = chapter, charOffset = offset, sourceText = source,
        prompt = prompt, imagePath = imagePath, mediaType = mediaType, castKeys = cast,
        favorite = favorite, createdAt = createdAt,
        recipeJson = if (backend.isBlank()) "" else ImageRecipe(backend = backend).encode()
    )

    private fun material(id: String, name: String, category: String = "SCENE",
        positive: String = "", tags: String = "", favorite: Boolean = false,
        updatedAt: Long = 100) = StudioMaterialEntity(
        id = id, bookId = 7, name = name, category = category, positive = positive,
        tags = tags, favorite = favorite, createdAt = 1, updatedAt = updatedAt
    )

    private val items = listOf(
        item(1, chapter = 2, offset = 50, prompt = "Rainy gate", source = "沈砚撑伞", cast = "[\"shen\"]", createdAt = 300),
        item(2, chapter = 1, offset = 90, prompt = "Sunlit courtyard", source = "苏晚回头", cast = "[\"su\"]", favorite = true, createdAt = 100),
        item(3, chapter = 1, offset = 10, prompt = "night market", source = "灯笼", createdAt = 200)
    )

    private fun job(id: String, status: String, createdAt: Long, chapter: Int = 1,
        source: String = "queue $id", error: String = "") = IllustrationQueueEntity(
        id = id, bookId = 7, chapterIndex = chapter, sourceText = source,
        recipeJson = "", status = status, error = error, createdAt = createdAt
    )

    private val zone: ZoneId = ZoneId.systemDefault()
    private val now: Long = Instant.parse("2026-03-15T04:00:00Z").toEpochMilli()

    private fun at(daysAgo: Long, hour: Int = 12): Long =
        Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
            .minusDays(daysAgo).atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    private fun today(): LocalDate = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()

    @Test fun blankQueryReturnsEverythingInNewestOrder() {
        val result = StudioWorkbench.filterAndSort(items, "  ", WorkbenchFilter.ALL, WorkbenchSort.NEWEST, null)
        assertEquals(listOf(1L, 3L, 2L), result.map { it.id })
    }

    @Test fun searchMatchesPromptSourceAndCastCaseInsensitively() {
        assertEquals(listOf(1L), StudioWorkbench.filterAndSort(items, "RAINY", WorkbenchFilter.ALL, WorkbenchSort.NEWEST, null).map { it.id })
        assertEquals(listOf(2L), StudioWorkbench.filterAndSort(items, "苏晚", WorkbenchFilter.ALL, WorkbenchSort.NEWEST, null).map { it.id })
        assertEquals(listOf(1L), StudioWorkbench.filterAndSort(items, "shen", WorkbenchFilter.ALL, WorkbenchSort.NEWEST, null).map { it.id })
    }

    @Test fun searchAlsoMatchesTheGenerationService() {
        val mixed = listOf(item(1, chapter = 1, backend = "NovelAI"),
            item(2, chapter = 1, backend = "OpenAI"))
        assertEquals(listOf(1L), StudioWorkbench.filterAndSort(
            mixed, "novel", WorkbenchFilter.ALL, WorkbenchSort.NEWEST, null).map { it.id })
    }

    @Test fun byteSizesStayReadable() {
        assertEquals("0 B", StudioWorkbench.formatBytes(0))
        assertEquals("512 B", StudioWorkbench.formatBytes(512))
        assertEquals("1.5 KB", StudioWorkbench.formatBytes(1536))
        assertEquals("2.0 MB", StudioWorkbench.formatBytes(2L * 1024 * 1024))
        assertEquals("1.25 GB", StudioWorkbench.formatBytes((1.25 * 1024 * 1024 * 1024).toLong()))
        assertEquals("0 B", StudioWorkbench.formatBytes(-9))
    }

    @Test fun favoriteFiltersSplitTheLibrary() {
        assertEquals(listOf(2L), StudioWorkbench.filterAndSort(items, "", WorkbenchFilter.FAVORITE, WorkbenchSort.NEWEST, null).map { it.id })
        assertEquals(listOf(1L, 3L), StudioWorkbench.filterAndSort(items, "", WorkbenchFilter.UNFAVORITE, WorkbenchSort.NEWEST, null).map { it.id })
        val counts = StudioWorkbench.counts(items)
        assertEquals(3, counts.getValue(WorkbenchFilter.ALL))
        assertEquals(1, counts.getValue(WorkbenchFilter.FAVORITE))
        assertEquals(2, counts.getValue(WorkbenchFilter.UNFAVORITE))
    }

    @Test fun chapterFilterIsExactAndCombinesWithSearch() {
        assertEquals(listOf(3L, 2L), StudioWorkbench.filterAndSort(items, "", WorkbenchFilter.ALL, WorkbenchSort.NEWEST, 1).map { it.id })
        assertEquals(listOf(3L), StudioWorkbench.filterAndSort(items, "灯笼", WorkbenchFilter.ALL, WorkbenchSort.NEWEST, 1).map { it.id })
        assertTrue(StudioWorkbench.filterAndSort(items, "", WorkbenchFilter.ALL, WorkbenchSort.NEWEST, 9).isEmpty())
    }

    @Test fun backendFilterUsesRecipeServiceAndListsDistinctServices() {
        val mixed = listOf(
            item(1, chapter = 1, backend = "NovelAI"),
            item(2, chapter = 1, backend = "OpenAI"),
            item(3, chapter = 2, backend = "NovelAI")
        )
        assertEquals(listOf("NovelAI", "OpenAI"), StudioWorkbench.backends(mixed))
        assertEquals(listOf(3L, 1L), StudioWorkbench.filterAndSort(
            mixed, "", WorkbenchFilter.ALL, WorkbenchSort.NEWEST, null, "NovelAI"
        ).map { it.id })
        assertEquals(listOf(2L), StudioWorkbench.filterAndSort(
            mixed, "", WorkbenchFilter.ALL, WorkbenchSort.NEWEST, null, "OpenAI"
        ).map { it.id })
        assertEquals(listOf(3L), StudioWorkbench.filterAndSort(
            mixed, "", WorkbenchFilter.ALL, WorkbenchSort.NEWEST, 2, "NovelAI"
        ).map { it.id })
    }

    @Test fun sortsByNewestOldestAndChapterPosition() {
        assertEquals(listOf(2L, 3L, 1L), StudioWorkbench.filterAndSort(items, "", WorkbenchFilter.ALL, WorkbenchSort.OLDEST, null).map { it.id })
        assertEquals(listOf(3L, 2L, 1L), StudioWorkbench.filterAndSort(items, "", WorkbenchFilter.ALL, WorkbenchSort.CHAPTER, null).map { it.id })
    }

    @Test fun selectAllVisibleSkipsUnsavedRows() {
        val selected = StudioWorkbench.selectAllVisible(items + item(0, chapter = 1))
        assertEquals(setOf(1L, 2L, 3L), selected)
    }

    @Test fun cleanupTargetsAlwaysKeepFavoritesWhenRequested() {
        assertEquals(listOf(1L, 3L),
            StudioWorkbench.cleanupTargets(items, unfavoritedOnly = true).map { it.id })
        assertEquals(listOf(1L, 2L, 3L),
            StudioWorkbench.cleanupTargets(items, unfavoritedOnly = false).map { it.id })
        assertTrue(StudioWorkbench.cleanupTargets(items.filter { it.favorite }, true).isEmpty())
    }

    @Test fun cleanupTargetsNeverDeleteImagesStillReferencedByTheBook() {
        // item 1 仍被正文引用，即使它未收藏，也不能出现在任何清理模式里。
        val referenced = setOf(1L)
        assertEquals(listOf(3L),
            StudioWorkbench.cleanupTargets(items, unfavoritedOnly = true, referencedIds = referenced).map { it.id })
        assertEquals(listOf(2L, 3L),
            StudioWorkbench.cleanupTargets(items, unfavoritedOnly = false, referencedIds = referenced).map { it.id })
        // 全部被引用时，清理候选为空，界面据此禁用按钮而不是逐张失败。
        assertTrue(StudioWorkbench.cleanupTargets(
            items, unfavoritedOnly = false, referencedIds = setOf(1L, 2L, 3L)).isEmpty())
    }

    @Test fun metadataJsonKeepsLocationsPromptsAndEscapesText() {
        val json = Json.parseToJsonElement(
            StudioWorkbench.metadataJson(listOf(items[1].copy(sourceText = "他说：\"走吧\"")))
        ).jsonArray
        assertEquals(1, json.size)
        val row = json.single().jsonObject
        assertEquals("2", row.getValue("id").jsonPrimitive.content)
        assertEquals("1", row.getValue("chapterIndex").jsonPrimitive.content)
        assertEquals("90", row.getValue("charOffset").jsonPrimitive.content)
        assertEquals("他说：\"走吧\"", row.getValue("sourceText").jsonPrimitive.content)
        assertEquals("true", row.getValue("favorite").jsonPrimitive.content)
        assertEquals("[\"su\"]", row.getValue("castKeys").jsonPrimitive.content)
        // 序列化结果必须是合法 JSON，而不是手工拼出来的字符串。
        Json.parseToJsonElement(StudioWorkbench.metadataJson(items))
    }

    @Test fun metadataJsonUsesNullForMissingLocations() {
        val row = Json.parseToJsonElement(
            StudioWorkbench.metadataJson(listOf(item(4, chapter = null)))
        ).jsonArray.single().jsonObject
        assertEquals("null", row.getValue("chapterIndex").toString())
        assertEquals("null", row.getValue("charOffset").toString())
        assertEquals("null", row.getValue("mediaType").toString())
    }

    @Test fun materialSearchCategoryAndFavoriteOrderingStayPredictable() {
        val materials = listOf(
            material("a", "雨夜城门", "SCENE", "rainy night gate", "雨 城门", updatedAt = 300),
            material("b", "沈砚", "CHARACTER", "young swordsman", "剑客", favorite = true, updatedAt = 100),
            material("c", "旧灯笼", "PROP", "broken lantern", "灯笼", updatedAt = 200)
        )
        assertEquals(listOf("a"), StudioWorkbench.materials(materials, "雨", "ALL")
            .map { it.id })
        assertEquals(listOf("b", "a", "c"), StudioWorkbench.materials(materials, "", "ALL")
            .map { it.id })
        assertEquals(listOf("c"), StudioWorkbench.materials(materials, "灯笼", "PROP")
            .map { it.id })
        assertEquals(listOf("b"), StudioWorkbench.materials(materials, "", "CHARACTER")
            .map { it.id })
        assertEquals(listOf("b"), StudioWorkbench.materials(materials, "剑客", "ALL")
            .map { it.id })
    }

    @Test fun materialReferenceIdsToleratesLegacyAndDuplicateJson() {
        assertEquals(listOf("asset-a", "asset-b"), StudioWorkbench.materialReferenceIds(
            "[\"asset-a\",\"asset-b\",\"asset-a\",\"\"]"))
        assertTrue(StudioWorkbench.materialReferenceIds("not-json").isEmpty())
        assertTrue(StudioWorkbench.materialReferenceIds("[]").isEmpty())
    }

    @Test fun storageByFormatUsesMediaTypeThenFileExtension() {
        val formats = StudioWorkbench.storageByFormat(listOf(
            item(1, chapter = 1, mediaType = "image/png"),
            item(2, chapter = 1, mediaType = "image/webp", imagePath = "/tmp/2.bin"),
            item(3, chapter = 1, mediaType = "image/jpeg"),
            item(4, chapter = 1, imagePath = "/tmp/4.PNG"),
            item(5, chapter = 1, mediaType = null, imagePath = "/tmp/5")
        )).toMap()

        assertEquals(2, formats["PNG"])
        assertEquals(1, formats["WebP"])
        assertEquals(1, formats["JPG"])
        assertEquals(1, formats["OTHER"])
    }

    @Test fun insightsCountTodayWeekAndOlderWorksSeparately() {
        val gallery = listOf(
            item(1, chapter = 1, createdAt = at(0)),
            item(2, chapter = 1, createdAt = at(0, hour = 1), favorite = true),
            item(3, chapter = 1, createdAt = at(3)),
            item(4, chapter = 1, createdAt = at(6)),
            item(5, chapter = 1, createdAt = at(9)),
            item(6, chapter = 1, createdAt = 0)
        )
        val result = StudioWorkbench.insights(gallery, emptyList(), now)

        assertEquals(6, result.totalWorks)
        assertEquals(1, result.favoriteWorks)
        assertEquals(2, result.todayWorks)
        assertEquals(4, result.weekWorks)
        assertEquals(7, result.days.size)
        assertEquals(today(), result.days.last().date)
        assertEquals(today().minusDays(6), result.days.first().date)
        assertEquals(2, result.days.last().works)
        assertEquals(1, result.days.first().works)
        assertEquals(4, result.days.sumOf { it.works })
    }

    @Test fun insightsWindowIsExactlySevenLocalDays() {
        val gallery = listOf(
            item(1, chapter = 1, createdAt = at(6, hour = 0)),
            item(2, chapter = 1, createdAt = at(7, hour = 23)),
            item(3, chapter = 1, createdAt = at(30))
        )
        val result = StudioWorkbench.insights(gallery, emptyList(), now)

        assertEquals(1, result.weekWorks)
        assertEquals(1, result.days.first().works)
    }

    @Test fun insightsSuccessRateUsesFinishedJobsOnly() {
        val queue = listOf(
            job("a", "done", at(0)),
            job("b", "done", at(1)),
            job("c", "failed", at(2)),
            job("d", "pending", at(3)),
            job("e", "running", at(4))
        )
        val result = StudioWorkbench.insights(emptyList(), queue, now)

        assertEquals(5, result.queueTotal)
        assertEquals(2, result.queueDone)
        assertEquals(1, result.queueFailed)
        assertEquals(2, result.queuePending)
        assertEquals(2f / 3f, result.successRate!!, 0.0001f)
    }

    @Test fun insightsSuccessRateIsNullWithoutFinishedJobs() {
        val result = StudioWorkbench.insights(
            emptyList(), listOf(job("a", "pending", at(0))), now
        )
        assertNull(result.successRate)
        assertTrue(StudioWorkbench.insights(emptyList(), emptyList(), now).successRate == null)
    }

    @Test fun insightsOnEmptyDataStaysZeroed() {
        val result = StudioWorkbench.insights(emptyList(), emptyList(), now)

        assertEquals(0, result.totalWorks)
        assertEquals(0, result.favoriteWorks)
        assertEquals(0, result.todayWorks)
        assertEquals(0, result.weekWorks)
        assertEquals(0, result.queueTotal)
        assertEquals(0, result.queueDone)
        assertEquals(0, result.queueFailed)
        assertEquals(0, result.queuePending)
        assertEquals(0, result.days.sumOf { it.works })
        assertTrue(result.recent.isEmpty())
        assertNull(result.successRate)
    }

    @Test fun insightsRecentJobsAreNewestFirstAndCapped() {
        val queue = (1..20).map { index ->
            job("job-$index", "done", createdAt = index * 1_000L)
        }
        val result = StudioWorkbench.insights(emptyList(), queue, now)

        assertEquals(12, result.recent.size)
        assertEquals("job-20", result.recent.first().id)
        assertEquals("job-9", result.recent.last().id)
        assertEquals(
            result.recent.map { it.createdAt }.sortedDescending(),
            result.recent.map { it.createdAt }
        )
    }

    @Test fun historyGroupsOnlyByChapterAndCharacterOffset() {
        val gallery = listOf(
            item(1, chapter = 3, offset = 120, createdAt = 300),
            item(2, chapter = 3, offset = 120, createdAt = 100),
            item(3, chapter = 3, offset = 121, createdAt = 200),
            item(4, chapter = 4, offset = 120, createdAt = 400)
        )
        val history = StudioWorkbench.historyAt(gallery, gallery[0])

        assertEquals(listOf(2L, 1L), history.map { it.id })
        assertEquals(1, StudioWorkbench.historyIndex(history, gallery[0]))
    }

    @Test fun historyKeepsRecordsWithoutAnchorSeparate() {
        val gallery = listOf(
            item(1, chapter = null, offset = null, createdAt = 300),
            item(2, chapter = null, offset = null, createdAt = 100),
            item(3, chapter = 5, offset = null, createdAt = 200),
            item(4, chapter = null, offset = 40, createdAt = 250)
        )
        gallery.forEach { entry ->
            val history = StudioWorkbench.historyAt(gallery, entry)
            assertEquals("item ${entry.id} must stand alone", listOf(entry.id), history.map { it.id })
        }
    }

    @Test fun historyStepWrapsInBothDirections() {
        val gallery = listOf(
            item(1, chapter = 2, offset = 10, createdAt = 100),
            item(2, chapter = 2, offset = 10, createdAt = 200),
            item(3, chapter = 2, offset = 10, createdAt = 300)
        )
        val history = StudioWorkbench.historyAt(gallery, gallery[0])

        assertEquals(1L, StudioWorkbench.historyStep(history, gallery[2], 1)?.id)
        assertEquals(3L, StudioWorkbench.historyStep(history, gallery[0], -1)?.id)
        assertNull(StudioWorkbench.historyStep(listOf(gallery[0]), gallery[0], 1))
    }

    @Test fun historyFallsBackToTheItemWhenGalleryHasNotCaughtUp() {
        val fresh = item(9, chapter = 1, offset = 5, createdAt = 900)
        val history = StudioWorkbench.historyAt(emptyList(), fresh)

        assertEquals(listOf(9L), history.map { it.id })
        assertEquals(0, StudioWorkbench.historyIndex(history, fresh))
    }
}
