package com.mozhi.reader.feature.illustrationv2.center

import com.mozhi.reader.ai.illustrationv2.*
import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.director.DirectorPresets
import com.mozhi.reader.ai.lorebook.LoreSnapshot
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.ShotSpec
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.feature.illustrationv2.host.toIllustrationUi
import org.junit.Assert.*
import org.junit.Test

class IllustrationCenterRefillTest {
    private val input = GenerationSessionInput(
        7, 0, "anchor", listOf(SelectedPassage("passage", 0, 0, 4, "正文片段", "anchor")),
        "body", setOf(0), mapOf(0 to 4), emptyList(), LoreSnapshot(7, 1, "lore"),
        ImageRecipe(style = StyleSpec(tags = "watercolor"), shot = ShotSpec(setting = "garden")), "scheme", "config",
        director = DirectorPresetSnapshot.from(DirectorPresets.defaultPreset())
    )

    private fun shot(id: String, status: ShotStatus, requested: Int = 1, generated: Int = 0,
        pending: Boolean = false): PlannedShot {
        val frozen = FrozenPrompt(input.recipe, "scene", "negative", emptyList(), input.lore.fingerprint, "config", "body",
            "prompt-$id", sessionFingerprint(input))
        val assets = List(generated) { SessionAsset("/tmp/$id-$it.png", recipeJson = "{}", createdAt = it.toLong()) }
        val version = ShotVersion("version-$id", frozenPrompt = frozen, status = status, createdAt = 1,
            asset = assets.firstOrNull(), candidates = assets, requestedCandidates = requested)
        return PlannedShot(id, 0, listOf("passage"), id, status, listOf(version), version.id,
            adoptionPendingVersionId = if (pending) version.id else null)
    }

    private fun plan(shots: List<PlannedShot>, count: Int = 2, live: GenerationSessionInput = input): CenterGenerationPlan? {
        val session = GenerationSession("session", input, shots, SessionStatus.INTERRUPTED, updatedAt = 1)
        val ui = shots.map { shot ->
            shot.toIllustrationUi(session, liveInput = live, title = shot.id, anchorLabel = "chapter 1")
        }
        return centerGenerationPlan(session, ui, count)
    }

    @Test fun refillUsesOriginalTargetAndOnlyCountsMissingImages() {
        val approved = shot("approved", ShotStatus.APPROVED, requested = 1)
        val paused = shot("paused", ShotStatus.PAUSED, requested = 4, generated = 2)
        val plan = plan(listOf(approved, paused), count = 1)!!
        assertEquals(listOf("approved", "paused"), plan.ids)
        assertEquals(listOf(1, 2), plan.items.map { it.remaining })
        assertEquals(3, plan.total)
        assertTrue(plan.refill)
    }

    @Test fun uncertainPendingAndStaleShotsAreNeverRefillCandidates() {
        val approved = shot("approved", ShotStatus.APPROVED)
        val unknown = shot("unknown", ShotStatus.UNKNOWN)
        val pending = shot("pending", ShotStatus.UNKNOWN, pending = true)
        val changed = input.copy(bodyHash = "changed")
        val session = GenerationSession("session", input, listOf(approved, unknown, pending),
            SessionStatus.INTERRUPTED, updatedAt = 1)
        val ui = session.shots.map { shot -> shot.toIllustrationUi(session, liveInput = changed,
            title = shot.id, anchorLabel = "chapter 1") }
        assertNull(centerGenerationPlan(session, ui, 1))
        val onlyUnsafe = session.copy(shots = listOf(unknown, pending))
        val unsafeUi = onlyUnsafe.shots.map { shot -> shot.toIllustrationUi(onlyUnsafe, liveInput = input,
            title = shot.id, anchorLabel = "chapter 1") }
        assertNull(centerGenerationPlan(onlyUnsafe, unsafeUi, 1))
    }

    @Test fun refillSelectionCanOnlyNarrowTheCapturedSafePlan() {
        val first = shot("first", ShotStatus.APPROVED)
        val second = shot("second", ShotStatus.PAUSED, requested = 4, generated = 1)
        val plan = plan(listOf(first, second), count = 1)!!
        val selected = plan.selected(setOf("second"))
        assertEquals(listOf("second"), selected.ids)
        assertEquals(3, selected.total)
        assertEquals(4, plan.total)
    }
}
