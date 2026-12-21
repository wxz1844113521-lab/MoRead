package com.mozhi.reader.ai.illustrationv2

import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.director.DirectorPresets
import com.mozhi.reader.ai.lorebook.LoreHits
import com.mozhi.reader.ai.lorebook.LoreSnapshot
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.RecipeGenerationParameters
import com.mozhi.reader.ai.media.StyleSpec
import com.mozhi.reader.core.illustrationv2.GenerationSessionStore
import com.mozhi.reader.core.illustrationv2.IllustrationSessionRepository
import java.io.File
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

internal val sessionCaps = ImageCapabilities(tags = true, perCharacterPrompt = true, seed = true)
internal val sessionDirector = DirectorPresetSnapshot.from(DirectorPresets.defaultPreset())
internal val sessionLore = LoreSnapshot(bookId = 7, libraryVersion = 1, fingerprint = "lore-v1")

internal fun sessionInput() = GenerationSessionInput(7, 2, "anchor-one",
    listOf(SelectedPassage("one", 2, 10, 13, "雨停了", "anchor-one"),
        SelectedPassage("two", 2, 30, 33, "她回头", "anchor-two")),
    "body-v1", setOf(2), mapOf(2 to 40), emptyList(), sessionLore,
    ImageRecipe(style = StyleSpec(tags = "watercolor", negative = "text"), size = "832x1216", seed = 17,
        generation = RecipeGenerationParameters(23, "k_euler_ancestral", 5f)), "scheme", "config-v1",
    director = sessionDirector)

internal class TestSessionGateway(private val directory: File) : SessionGateway {
    var analyses = 0
    val sends: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private val assetCounter = AtomicInteger()
    var sending: suspend (String) -> Unit = {}
    var preparing: suspend () -> Unit = {}
    var failPreparingFor: Set<String> = emptySet()
    var failAfterSend = false
    var adoptionFailure = false
    var adoptionCount = 0
    var lastReplacement: Long? = null

    override suspend fun analyze(input: GenerationSessionInput, shot: PlannedShot): FrozenPrompt {
        analyses++
        return freezeDirectedPrompt(
            input,
            DirectorPlan(input.recipe, scene = "walking in rain", hits = LoreHits()),
            sessionCaps
        ) { error("测试不应调用英文整理") }
    }

    override suspend fun validateReview(input: GenerationSessionInput, prompt: FrozenPrompt) {
        require(prompt.approvedInputFingerprint == sessionFingerprint(input))
        validateFrozenFields(prompt.positive, prompt.negative, prompt.character, sessionCaps)
    }

    override suspend fun generate(input: GenerationSessionInput, shot: PlannedShot, prompt: FrozenPrompt,
        beforeSend: suspend () -> Unit, onSending: suspend () -> Unit): SessionAsset {
        if (shot.id in failPreparingFor) error("pre-send failure")
        preparing()
        beforeSend()
        onSending()
        sends += shot.id
        sending(shot.id)
        if (failAfterSend) error("transport interrupted")
        val file = File(directory, "candidate-${assetCounter.incrementAndGet()}.png").apply { writeText("test asset") }
        return SessionAsset(file.absolutePath, recipeJson = prompt.recipe.encode(), createdAt = 1)
    }

    override suspend fun adopt(input: GenerationSessionInput, shot: PlannedShot, asset: SessionAsset,
        replaceAssetId: Long?): SessionAsset {
        adoptionCount++
        lastReplacement = replaceAssetId
        if (adoptionFailure) error("adoption interrupted")
        val formal = File(directory, "formal-$adoptionCount.png")
        File(asset.path).copyTo(formal)
        File(asset.path).delete()
        return asset.copy(path = formal.absolutePath, assetId = adoptionCount.toLong())
    }

    override suspend fun assetExists(asset: SessionAsset): Boolean = File(asset.path).isFile
    override suspend fun confirmAdoption(input: GenerationSessionInput, shot: PlannedShot, asset: SessionAsset) = asset.assetId != null
}

internal class SessionFixture(directory: File) {
    val repository = IllustrationSessionRepository(GenerationSessionStore(File(directory, "sessions.json")))
    val gateway = TestSessionGateway(directory)
    var live = sessionInput()
    var anchorValid = true
    val service = IllustrationSessionService(repository, gateway, SessionEnvironment { SessionValidity(live, anchorValid) })

    suspend fun create() = repository.create(live, listOf(listOf("two"), listOf("one")))
    suspend fun approve(session: GenerationSession, shot: PlannedShot) {
        val preview = service.analyze(session.id, shot.id)
        service.approve(session.id, shot.id, preview.frozenPrompt!!.fingerprint)
    }
}
