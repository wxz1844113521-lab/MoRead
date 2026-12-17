package com.mozhi.reader.feature.illustrationv2.host

import com.mozhi.reader.ai.illustrationv2.*
import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.director.DirectorPresets
import com.mozhi.reader.ai.lorebook.LoreSnapshot
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.ShotSpec
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.ai.media.RecipeGenerationParameters
import com.mozhi.reader.feature.illustrationv2.ReviewStatus
import com.mozhi.reader.feature.illustrationv2.ShotStatus as UiStatus
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class IllustrationSessionUiMapperTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun input() = GenerationSessionInput(
        bookId = 7,
        chapterIndex = 0,
        stableAnchor = "real-anchor",
        passages = listOf(SelectedPassage("selected", 0, 0, 3, "雨停了", "real-anchor")),
        bodyHash = "body-hash",
        authorizedChapterIndexes = setOf(0),
        authorizedEndOffsets = mapOf(0 to 3),
        characterSnapshot = listOf(CharacterSnapshot("alice", "她", "黑发", "红裙", 0, 3)),
        lore = LoreSnapshot(bookId = 7, libraryVersion = 1, fingerprint = "effective-lore"),
        recipe = ImageRecipe(style = StyleSpec(tags = "watercolor"), shot = ShotSpec(setting = "garden")),
        schemeId = "scheme",
        configFingerprint = "api-config",
        director = DirectorPresetSnapshot.from(DirectorPresets.defaultPreset())
    )

    private fun version(id: String = "active", status: ShotStatus = ShotStatus.APPROVED,
        path: String? = null, input: GenerationSessionInput = input()) = ShotVersion(id,
        frozenPrompt = FrozenPrompt(
            recipe = input.recipe,
            positive = "watercolor, garden",
            negative = "text",
            character = listOf("black hair, red dress"),
            loreFingerprint = input.lore.fingerprint,
            configFingerprint = input.configFingerprint,
            bodyHash = input.bodyHash,
            fingerprint = "frozen-$id",
            approvedInputFingerprint = sessionFingerprint(input),
            directorPresetId = input.director.id,
            directorPresetName = input.director.name,
            targetModelType = input.director.targetModelType,
            qualityPrefix = input.director.qualityPrefix
        ),
        status = status, asset = path?.let { SessionAsset(it, recipeJson = input.recipe.encode(), createdAt = 1) }, createdAt = 1)

    private fun shot(status: ShotStatus = ShotStatus.APPROVED, versions: List<ShotVersion> = listOf(version(status = status)),
        adopted: String? = null, pending: String? = null) = PlannedShot("shot", 0, listOf("selected"), "她回头的时刻",
        status, versions, versions.lastOrNull()?.id, adopted, pending)

    private fun map(shot: PlannedShot, live: GenerationSessionInput? = input(), selected: String? = null,
        busy: Boolean = false) = shot.toIllustrationUi(GenerationSession("session", input(), listOf(shot), updatedAt = 1),
        selected, live, busy, "镜头一", "第一章 原文 0–3")

    @Test fun approvedCurrentReviewCanGenerateAndStaleConfigurationsCannot() {
        val shot = shot()
        val current = map(shot)
        assertEquals(UiStatus.REVIEWED, current.status)
        assertEquals(ReviewStatus.CURRENT, current.review)
        assertTrue(current.canGenerate)
        listOf(input().copy(configFingerprint = "changed-api"), input().copy(bodyHash = "changed-body"),
            input().copy(lore = input().lore.copy(fingerprint = "changed-lore")),
            input().copy(characterSnapshot = emptyList())).forEach { changed ->
            val stale = map(shot, changed)
            assertEquals(ReviewStatus.STALE, stale.review)
            assertFalse(stale.canGenerate)
            assertFalse(stale.canReview)
        }
        assertFalse(map(shot, null).canGenerate)
        assertFalse(map(shot, busy = true).canGenerate)
    }

    @Test fun reviewAndUnanalyzedRequireRealCurrentInput() {
        val review = map(shot(ShotStatus.REVIEW))
        assertTrue(review.canReview)
        assertTrue(review.canEditPrompt)
        assertFalse(review.canGenerate)
        val unanalyzed = shot(ShotStatus.UNANALYZED, emptyList())
        assertTrue(map(unanalyzed).canAnalyze)
        assertFalse(map(unanalyzed, input().copy(bodyHash = "stale")).canAnalyze)
        assertEquals(UiStatus.ANALYZING, map(unanalyzed, busy = true).status)
        assertFalse(map(unanalyzed, busy = true).canAnalyze)
    }

    @Test fun unknownAndPendingAdoptionNeverExposeGenerationOrRedraw() {
        val unknown = map(shot(ShotStatus.UNKNOWN))
        assertEquals(UiStatus.UNKNOWN, unknown.status)
        assertFalse(unknown.pendingAdoption)
        assertFalse(unknown.canGenerate)
        assertFalse(unknown.canRedraw)
        val pending = map(shot(ShotStatus.UNKNOWN, pending = "active"))
        assertTrue(pending.pendingAdoption)
        assertFalse(pending.canGenerate)
        assertFalse(pending.canAdopt)
        assertFalse(pending.canReview)
        assertFalse(pending.canAnalyze)
        assertFalse(pending.canRedraw)
        assertFalse(pending.canEditPrompt)
    }

    @Test fun historicalVersionsStaySeparateAndMissingFilesCannotBeAdopted() {
        val present = temporary.newFile("candidate.png").absolutePath
        val absent = java.io.File(temporary.root, "missing.png").absolutePath
        val historical = version("history", ShotStatus.ADOPTED, present)
        val candidate = version("candidate", ShotStatus.CANDIDATE, absent)
        val shot = shot(ShotStatus.CANDIDATE, listOf(historical, candidate), adopted = "history")
        val history = map(shot, selected = "history")
        assertEquals("history", history.selectedVersionId)
        assertEquals(listOf("history", "candidate"), history.versions.map { it.id })
        assertTrue(history.versions.first().assetAvailable)
        assertTrue(history.versions.first().adopted)
        assertFalse(history.versions.last().assetAvailable)
        assertFalse(history.canAdopt)
        assertFalse(map(shot).canAdopt)
        val available = map(shot(ShotStatus.CANDIDATE, listOf(version(status = ShotStatus.CANDIDATE, path = present))))
        assertTrue(available.canAdopt)
        assertTrue(available.canRedraw)
        val stale = map(shot, input().copy(configFingerprint = "changed"))
        assertFalse(stale.canAdopt)
        assertFalse(stale.canRedraw)
    }

    @Test fun frozenParametersComeFromSelectedVersionRatherThanLiveSchemeOrAnotherVersion() {
        val older = version("old").let { it.copy(frozenPrompt = it.frozenPrompt.copy(recipe = it.frozenPrompt.recipe.copy(
            size = "832x1216", seed = 4294967295L, backend = "Older channel",
            generation = RecipeGenerationParameters(23, "k_euler", 5f)))) }
        val newer = version("new").let { it.copy(frozenPrompt = it.frozenPrompt.copy(recipe = it.frozenPrompt.recipe.copy(
            size = "1024x1024", seed = 17L, backend = "New channel",
            generation = RecipeGenerationParameters(28, "k_dpmpp_2m", 6f)))) }
        val shot = shot(versions = listOf(older, newer))
        val oldParameters = map(shot, input().copy(recipe = ImageRecipe(size = "live-size", seed = 999)), "old").frozenParameters!!
        assertEquals("832x1216", oldParameters.dimensions)
        assertEquals(4294967295L, oldParameters.seed)
        assertEquals(23, oldParameters.steps)
        assertEquals("k_euler", oldParameters.sampler)
        assertEquals(5f, oldParameters.scale)
        assertEquals("Older channel", oldParameters.channel)
        assertEquals(17L, map(shot).frozenParameters!!.seed)
        assertEquals("New channel", map(shot).frozenParameters!!.channel)
        assertNull(map(shot(ShotStatus.UNANALYZED, emptyList())).frozenParameters)
        assertNull(map(shot()).frozenParameters!!.steps)
    }

    @Test fun promptSourceTagsFollowTheSelectedFrozenVersionIntoShotDetails() {
        val source = FrozenPromptSource("lore:entry-7", PromptSourceKind.LORE_TRIGGERED,
            "画风规则", PromptSourceField.POSITIVE, listOf("muted colors", "paper texture"))
        val older = version("old").let { it.copy(frozenPrompt = it.frozenPrompt.copy(promptSources = listOf(source))) }
        val newer = version("new")
        val shot = shot(versions = listOf(older, newer))

        assertEquals(listOf(source), map(shot, selected = "old").promptSources)
        assertTrue(map(shot, selected = "new").promptSources.isEmpty())
    }

    @Test fun effectivePresetNameAndLoreHitsFollowSelectedFrozenVersionIntoShotDetails() {
        val hits = listOf(
            FrozenLoreHit("blue-1", "常驻画风", true, contentPreview = "silver hair"),
            FrozenLoreHit("green-1", "雨夜触发", false, listOf("回头"), contentPreview = "rainy night")
        )
        val older = version("old").let { it.copy(frozenPrompt = it.frozenPrompt.copy(
            directorPresetName = "ST 多图导演", loreHits = hits)) }
        val newer = version("new").let { it.copy(frozenPrompt = it.frozenPrompt.copy(
            directorPresetName = "Tag 词组风格", loreHits = emptyList())) }
        val shot = shot(versions = listOf(older, newer))

        val historical = map(shot, selected = "old")
        assertEquals("ST 多图导演", historical.directorPresetName)
        assertEquals(hits, historical.loreHits)
        val active = map(shot)
        assertEquals("Tag 词组风格", active.directorPresetName)
        assertTrue(active.loreHits.isEmpty())
    }

    @Test fun legacyFrozenPromptWithoutPresetNameFallsBackToDirectorSourceLabel() {
        val source = FrozenPromptSource("director:legacy", PromptSourceKind.DIRECTOR_PRESET,
            "导演预设：Tag 词组风格", PromptSourceField.POSITIVE, listOf("1girl"))
        val legacy = version("legacy").let { it.copy(frozenPrompt = it.frozenPrompt.copy(
            directorPresetName = "", promptSources = listOf(source))) }
        val shot = shot(ShotStatus.APPROVED, listOf(legacy))

        assertEquals("Tag 词组风格", map(shot).directorPresetName)
    }

    @Test fun viewingHistoricalVersionCannotGenerateOrEditCurrentActiveReview() {
        val historic = version("historic", ShotStatus.CANDIDATE)
        val active = version("active", ShotStatus.APPROVED)
        val approved = shot(ShotStatus.APPROVED, listOf(historic, active))
        assertTrue(map(approved).canGenerate)
        val historical = map(approved, selected = "historic")
        assertFalse(historical.canGenerate)
        assertFalse(historical.canReview)
        assertFalse(historical.canEditPrompt)
    }
}
