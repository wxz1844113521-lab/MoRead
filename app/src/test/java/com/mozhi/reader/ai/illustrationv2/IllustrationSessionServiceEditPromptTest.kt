package com.mozhi.reader.ai.illustrationv2

import com.mozhi.reader.ai.director.DirectorModelType
import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.director.DirectorPresets
import com.mozhi.reader.ai.lorebook.LoreHits
import com.mozhi.reader.ai.lorebook.LoreSnapshot
import com.mozhi.reader.ai.media.ImageCapabilities
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.stpreset.StDirectorCharacter
import com.mozhi.reader.ai.stpreset.StDirectorImage
import com.mozhi.reader.ai.stpreset.StDirectorSnapshot
import com.mozhi.reader.ai.stpreset.StPresetFrozenPrompt
import com.mozhi.reader.core.illustrationv2.GenerationSessionStore
import com.mozhi.reader.core.illustrationv2.IllustrationSessionRepository
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Manual prompt editing must survive ST multi-character slots, natural-language syntax and tag mode. */
class IllustrationSessionServiceEditPromptTest {
    @get:Rule val temporary = TemporaryFolder()

    private class EditPromptGateway(
        private val analyzeBlock: suspend (GenerationSessionInput, PlannedShot) -> FrozenPrompt,
        private val validateBlock: suspend (GenerationSessionInput, FrozenPrompt) -> Unit
    ) : SessionGateway {
        override suspend fun analyze(input: GenerationSessionInput, shot: PlannedShot): FrozenPrompt =
            analyzeBlock(input, shot)

        override suspend fun validateReview(input: GenerationSessionInput, prompt: FrozenPrompt) =
            validateBlock(input, prompt)

        override suspend fun generate(input: GenerationSessionInput, shot: PlannedShot, prompt: FrozenPrompt,
            beforeSend: suspend () -> Unit, onSending: suspend () -> Unit): SessionAsset = error("无需生图")

        override suspend fun adopt(input: GenerationSessionInput, shot: PlannedShot, asset: SessionAsset,
            replaceAssetId: Long?): SessionAsset = error("无需采用")

        override suspend fun assetExists(asset: SessionAsset): Boolean = false
        override suspend fun confirmAdoption(input: GenerationSessionInput, shot: PlannedShot,
            asset: SessionAsset): Boolean = false
    }

    private val stCaps = ImageCapabilities(
        tags = true, perCharacterPrompt = true, seed = true, maxCharacters = 6,
        maxPromptChars = 60, maxNegativePromptChars = 60, maxCharacterPromptChars = 40
    )

    private fun stInput(): GenerationSessionInput {
        val body = "雨停了，他站在河边。"
        val director = DirectorPresetSnapshot(
            id = DirectorPresets.TAG_ID, name = "Tag 词组风格",
            systemPrompt = "st system", qualityPrefix = "masterpiece", negativePrompt = "lowres"
        )
        val image = StDirectorImage(
            order = 0, regex = "雨停", titleStyled = "河畔", size = "832x1216",
            sceneComposition = "1girl, 1boy, moonlit river bank, glowing lantern, wide shot, detailed background",
            characters = listOf(
                StDirectorCharacter(1, "1.3::silver hair, blue eyes::, long white dress, gentle smile", centers = "center"),
                StDirectorCharacter(2, "1.2::black hair::, dark red coat, tall figure, holding a sword", centers = "left")
            )
        )
        return GenerationSessionInput(
            bookId = 7, chapterIndex = 0, stableAnchor = "anchor",
            passages = listOf(SelectedPassage("st-img-0", 0, 0, body.length, body, "anchor")),
            bodyHash = "body-st", authorizedChapterIndexes = setOf(0),
            authorizedEndOffsets = mapOf(0 to body.length), characterSnapshot = emptyList(),
            lore = LoreSnapshot(bookId = 7, libraryVersion = 1, fingerprint = "lore-st"),
            recipe = ImageRecipe(), schemeId = "scheme", configFingerprint = "config-st",
            director = director,
            stDirector = StDirectorSnapshot(presetId = "st-edit-test", presetName = "ST编辑测试", images = listOf(image))
        )
    }

    private fun stGateway() = EditPromptGateway(
        analyzeBlock = { input, shot -> StPresetFrozenPrompt.freeze(input, shot, stCaps) },
        validateBlock = { input, prompt ->
            require(prompt.approvedInputFingerprint == sessionFingerprint(input)) { "审核快照已变化。" }
            StPresetFrozenPrompt.validate(prompt.positive, prompt.negative, prompt.character, stCaps,
                allowNonTag = input.stDirector?.presetId == "builtin-multi-shot")
            require(!prompt.draft) { "当前提示词仍是草稿，请点击编辑修正后重新审核。" }
            require(prompt.recipe.exactRequest && prompt.recipe.promptOverride == prompt.positive &&
                prompt.recipe.style.negative == prompt.negative &&
                prompt.recipe.frozenCharacterPrompts == prompt.character)
        }
    )

    private fun service(input: GenerationSessionInput, gateway: SessionGateway): Pair<IllustrationSessionRepository,
        IllustrationSessionService> {
        val repository = IllustrationSessionRepository(
            GenerationSessionStore(File(temporary.newFolder(), "sessions.json"))
        )
        val service = IllustrationSessionService(repository, gateway, SessionEnvironment {
            SessionValidity(input, true)
        })
        return repository to service
    }

    @Test fun stMultiCharacterOverBudgetDraftIsEditedSavedAndApproved() = runBlocking {
        val input = stInput()
        val (repository, service) = service(input, stGateway())
        val session = repository.create(input, listOf(listOf("st-img-0")))
        val shotId = session.shots.single().id
        val analyzed = requireNotNull(service.analyze(session.id, shotId).frozenPrompt)
        assertTrue(analyzed.draft)
        assertEquals(2, analyzed.character.size)

        val preview = service.editPrompt(session.id, shotId,
            "1girl, 1boy, riverbank, night", "lowres",
            listOf("1.2::silver hair::, white dress", "1.1::black hair::, red coat"))
        val edited = requireNotNull(preview.frozenPrompt)
        assertFalse(edited.draft)
        assertEquals(edited.character, edited.recipe.frozenCharacterPrompts)
        assertEquals(listOf("1.2::silver hair::, white dress", "1.1::black hair::, red coat"), edited.character)
        val stored = repository.get(session.id).shots.single().activeVersion()
        assertFalse(stored.frozenPrompt.draft)
        assertEquals("", stored.error)
        assertTrue(stored.manualPromptEdited)
        assertEquals(ShotStatus.REVIEW, repository.get(session.id).shots.single().status)

        service.approve(session.id, shotId, edited.fingerprint)
        assertEquals(ShotStatus.APPROVED, repository.get(session.id).shots.single().status)
    }

    @Test fun clearingOneCharacterSlotDropsBlankInsteadOfRejectingValidation() = runBlocking {
        val input = stInput()
        val (repository, service) = service(input, stGateway())
        val session = repository.create(input, listOf(listOf("st-img-0")))
        val shotId = session.shots.single().id
        service.analyze(session.id, shotId)

        val edited = requireNotNull(service.editPrompt(session.id, shotId,
            "1girl, riverbank, night", "lowres",
            listOf("1.2::silver hair::, white dress", "   ")).frozenPrompt)
        assertEquals(listOf("1.2::silver hair::, white dress"), edited.character)
        assertEquals(edited.character, edited.recipe.frozenCharacterPrompts)

        service.approve(session.id, shotId, edited.fingerprint)
        assertEquals(ShotStatus.APPROVED, repository.get(session.id).shots.single().status)
    }

    @Test fun naturalLanguageEditKeepsSentenceStructureAndPeriods() = runBlocking {
        val natural = DirectorPresets.builtIn().first { it.id == DirectorPresets.NATURAL_ID }
        val input = sessionInput().copy(director = DirectorPresetSnapshot.from(natural))
        val caps = sessionCaps
        val gateway = EditPromptGateway(
            analyzeBlock = { i, _ ->
                freezeDirectedPrompt(i, DirectorPlan(i.recipe, "A quiet riverside at night.", LoreHits()), caps) {
                    error("自然语言结果不应触发英文整理")
                }
            },
            validateBlock = { i, prompt ->
                require(prompt.approvedInputFingerprint == sessionFingerprint(i)) { "审核快照已变化。" }
                validateDirectedFields(prompt.positive, prompt.negative, prompt.targetModelType, caps)
                require(!prompt.draft) { "当前提示词仍是草稿，请点击编辑修正后重新审核。" }
                require(prompt.recipe.exactRequest && prompt.recipe.promptOverride == prompt.positive &&
                    prompt.recipe.style.negative == prompt.negative &&
                    prompt.recipe.frozenCharacterPrompts == prompt.character)
            }
        )
        val (repository, service) = service(input, gateway)
        val session = repository.create(input, listOf(listOf("one")))
        val shotId = session.shots.single().id
        val analyzed = requireNotNull(service.analyze(session.id, shotId).frozenPrompt)
        assertEquals(DirectorModelType.NATURAL_LANGUAGE, analyzed.targetModelType)

        val sentence = "  A white-dressed girl stands under the moonlight. She holds a lantern, " +
            "smiling softly.\nThe river is calm.  "
        val edited = requireNotNull(service.editPrompt(session.id, shotId, sentence, " text, lowres ", emptyList())
            .frozenPrompt)
        assertEquals(sentence.trim(), edited.positive)
        assertTrue(edited.positive.contains(", smiling softly.\nThe river is calm."))
        assertEquals("text, lowres", edited.negative)

        service.approve(session.id, shotId, edited.fingerprint)
        assertEquals(ShotStatus.APPROVED, repository.get(session.id).shots.single().status)
    }

    @Test fun tagModeStillNormalizesChineseCommasAndExtraSpaces() = runBlocking {
        val fixture = SessionFixture(temporary.newFolder())
        val session = fixture.create()
        val shotId = session.shots.first().id
        fixture.service.analyze(session.id, shotId)

        val edited = requireNotNull(fixture.service.editPrompt(session.id, shotId,
            "  white dress girl，rainy    night,  moonlight ",
            "text，  lowres",
            listOf(" red    dress，smile ", "   ")).frozenPrompt)
        assertEquals("white dress girl, rainy night, moonlight", edited.positive)
        assertEquals("text, lowres", edited.negative)
        assertEquals(listOf("red dress, smile"), edited.character)
        assertEquals(edited.character, edited.recipe.frozenCharacterPrompts)
        val sourceIds = edited.promptSources.map { it.id }.toSet()
        assertTrue(sourceIds.containsAll(setOf("user:manual-positive", "user:manual-negative",
            "user:manual-character:0")))
        assertTrue(edited.promptSources.first { it.id == "user:manual-character:0" }.field ==
            PromptSourceField.CHARACTER)

        fixture.service.approve(session.id, shotId, edited.fingerprint)
        assertEquals(ShotStatus.APPROVED, fixture.repository.get(session.id).shots.first { it.id == shotId }.status)
    }
}