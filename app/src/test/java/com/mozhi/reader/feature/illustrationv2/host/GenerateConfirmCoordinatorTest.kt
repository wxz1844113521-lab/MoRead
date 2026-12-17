package com.mozhi.reader.feature.illustrationv2.host

import com.mozhi.reader.ai.director.DirectorModelType
import com.mozhi.reader.ai.director.DirectorPreset
import com.mozhi.reader.ai.illustrationv2.FrozenLoreHit
import com.mozhi.reader.ai.illustrationv2.SessionFixture
import com.mozhi.reader.ai.illustrationv2.ShotStatus
import com.mozhi.reader.ai.illustrationv2.activeVersion
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreScope
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GenerateConfirmCoordinatorTest {
    @get:Rule val temporary = TemporaryFolder()

    private val presets = listOf(
        DirectorPreset("tag-preset", "Tag 词组风格", targetModelType = DirectorModelType.TAG,
            systemPrompt = "tag director"),
        DirectorPreset("natural-preset", "自然语言长句风格",
            targetModelType = DirectorModelType.NATURAL_LANGUAGE, systemPrompt = "natural director")
    )
    private val lore = listOf(
        LoreEntry("const-1", "常驻画风", isConstant = true, content = "silver hair"),
        LoreEntry("trig-1", "雨夜触发", keys = listOf("雨"), content = "rainy night"),
        LoreEntry("extra-1", "备用设定", keys = listOf("剑"), order = 120, content = "glowing sword"),
        LoreEntry("disabled-1", "已停用设定", enabled = false, content = "should not appear")
    )
    private val target = GenerateConfirmTarget(
        shotId = "shot-1",
        title = "镜头 1",
        positive = "masterpiece, walking in rain",
        negative = "lowres",
        loreHits = listOf(
            FrozenLoreHit("const-1", "常驻画风", true, contentPreview = "silver hair"),
            FrozenLoreHit("trig-1", "雨夜触发", false, listOf("雨"), contentPreview = "rainy night")
        ),
        presetId = "tag-preset",
        presetName = "Tag 词组风格"
    )
    private val context = GenerateConfirmContext(
        schemeId = "scheme",
        characterNotes = listOf("主角" to "black hair"),
        instruction = "cinematic",
        selectionByShot = mapOf("shot-1" to "她回头"),
        windowByShot = mapOf("shot-1" to "雨停了")
    )

    private class FakePolisher(
        private val reply: (GenerateConfirmPolishRequest) -> GenerateConfirmPolishResult
    ) : GenerateConfirmPolisher {
        val requests = mutableListOf<GenerateConfirmPolishRequest>()
        var failure: Exception? = null
        override suspend fun polish(request: GenerateConfirmPolishRequest): GenerateConfirmPolishResult {
            requests += request
            failure?.let { throw it }
            return reply(request)
        }
    }

    private class RecordingSaver : GenerateConfirmPromptSaver {
        val saved = mutableListOf<Triple<String, String, String>>()
        var failure: Exception? = null
        override suspend fun save(shotId: String, positive: String, negative: String) {
            failure?.let { throw it }
            saved += Triple(shotId, positive, negative)
        }
    }

    private fun coordinator(
        targets: List<GenerateConfirmTarget> = listOf(target),
        polisher: GenerateConfirmPolisher = FakePolisher { GenerateConfirmPolishResult("polished positive", "polished negative") },
        saver: GenerateConfirmPromptSaver = RecordingSaver(),
        generated: MutableList<List<String>> = mutableListOf(),
        finished: () -> Unit = {}
    ) = GenerateConfirmCoordinator(
        targets = targets,
        presets = presets,
        availableLore = lore,
        context = context,
        polisher = polisher,
        promptSaver = saver,
        generator = { ids -> generated += ids },
        expectedImages = targets.size,
        onFinished = finished
    )

    @Test
    fun initialStateSelectsHitChipsAndListsOnlyAvailableLore() {
        val state = coordinator().state.value
        val active = requireNotNull(state.active)
        assertEquals("tag-preset", active.presetId)
        assertEquals(1, state.expectedImages)
        assertFalse(active.needsRepolish)
        assertTrue(state.canConfirm)
        val chips = active.chips.associateBy { it.id }
        assertTrue(chips.getValue("const-1").selected)
        assertTrue(chips.getValue("const-1").constant)
        assertTrue(chips.getValue("const-1").hit)
        assertTrue(chips.getValue("trig-1").selected)
        assertFalse(chips.getValue("trig-1").constant)
        assertEquals(listOf("雨"), chips.getValue("trig-1").matchedKeys)
        assertFalse(chips.getValue("extra-1").selected)
        assertFalse(chips.getValue("extra-1").hit)
        assertFalse(chips.containsKey("disabled-1"))
    }

    @Test
    fun chipToggleAndManualAddMarkDirtyAndFeedPolishRequest() = runBlocking {
        val polisher = FakePolisher { GenerateConfirmPolishResult("polished positive", "polished negative") }
        val coordinator = coordinator(polisher = polisher)

        coordinator.toggleChip("trig-1")
        assertTrue(coordinator.state.value.active!!.needsRepolish)
        assertFalse(coordinator.state.value.canConfirm)

        coordinator.toggleChip("extra-1")
        val toggled = coordinator.state.value.active!!
        assertFalse(toggled.chips.first { it.id == "trig-1" }.selected)
        assertTrue(toggled.chips.first { it.id == "extra-1" }.selected)
        assertTrue(toggled.needsRepolish)
        assertTrue(coordinator.repolish())

        val request = polisher.requests.single()
        assertEquals("tag-preset", request.preset.id)
        assertEquals(listOf("const-1"), request.constant.map { it.id })
        assertEquals(listOf("extra-1"), request.triggered.map { it.id })
        assertEquals("cinematic", request.instruction)
        assertEquals("她回头", request.selection)
        assertEquals("雨停了", request.window)
        assertEquals(listOf("主角" to "black hair"), request.characterNotes)
        assertEquals("scheme", request.schemeId)

        val polished = coordinator.state.value.active!!
        assertFalse(polished.needsRepolish)
        assertTrue(polished.repolished)
        assertEquals("polished positive", polished.positive)
        assertEquals("polished negative", polished.negative)
        assertTrue(polished.promptChanged)
        assertTrue(coordinator.state.value.canConfirm)

        coordinator.toggleChip("extra-1")
        coordinator.toggleChip("trig-1")
        assertTrue(coordinator.state.value.active!!.needsRepolish)
        coordinator.toggleChip("trig-1")
        coordinator.toggleChip("extra-1")
        assertFalse(coordinator.state.value.active!!.needsRepolish)
    }

    @Test
    fun switchingPresetMarksDirtyAndRepolishUsesSelectedPreset() = runBlocking {
        val polisher = FakePolisher { request ->
            GenerateConfirmPolishResult("${request.preset.id} positive", "${request.preset.id} negative")
        }
        val coordinator = coordinator(polisher = polisher)
        coordinator.selectPreset("natural-preset")

        val dirty = coordinator.state.value.active!!
        assertEquals("natural-preset", dirty.presetId)
        assertEquals("自然语言长句风格", dirty.presetName)
        assertTrue(dirty.needsRepolish)
        assertFalse(coordinator.state.value.canConfirm)
        assertTrue(coordinator.repolish())

        assertEquals("natural-preset", polisher.requests.single().preset.id)
        assertEquals(DirectorModelType.NATURAL_LANGUAGE, polisher.requests.single().preset.targetModelType)
        val refreshed = coordinator.state.value.active!!
        assertFalse(refreshed.needsRepolish)
        assertEquals("natural-preset positive", refreshed.positive)
        assertEquals("natural-preset negative", refreshed.negative)
    }

    @Test
    fun unchangedConfirmGeneratesDirectlyWhileManualEditSavesPromptFirst() = runBlocking {
        val untouchedSaver = RecordingSaver()
        val untouchedGenerated = mutableListOf<List<String>>()
        var untouchedFinished = 0
        val untouched = coordinator(saver = untouchedSaver, generated = untouchedGenerated,
            finished = { untouchedFinished++ })
        assertTrue(untouched.confirm())
        assertTrue(untouchedSaver.saved.isEmpty())
        assertEquals(listOf(listOf("shot-1")), untouchedGenerated)
        assertEquals(1, untouchedFinished)

        val saver = RecordingSaver()
        val generated = mutableListOf<List<String>>()
        val edited = coordinator(saver = saver, generated = generated)
        edited.editPositive("edited positive")
        edited.editNegative("edited negative")
        assertTrue(edited.state.value.active!!.promptChanged)
        assertTrue(edited.confirm())
        assertEquals(listOf(Triple("shot-1", "edited positive", "edited negative")), saver.saved)
        assertEquals(listOf(listOf("shot-1")), generated)
    }

    @Test
    fun onlyChangedShotsAreSavedAcrossSelectedShots() = runBlocking {
        val second = target.copy(shotId = "shot-2", title = "镜头 2")
        val saver = RecordingSaver()
        val generated = mutableListOf<List<String>>()
        val coordinator = coordinator(targets = listOf(target, second), saver = saver, generated = generated)

        coordinator.selectTarget("shot-2")
        coordinator.editPositive("second edited")
        assertTrue(coordinator.confirm())
        assertEquals(listOf(Triple("shot-2", "second edited", "lowres")), saver.saved)
        assertEquals(listOf(listOf("shot-1", "shot-2")), generated)
    }

    @Test
    fun polishFailureKeepsDirtyStateAndSaveFailureSkipsGeneration() = runBlocking {
        val failingPolisher = FakePolisher { GenerateConfirmPolishResult("x", "y") }
        failingPolisher.failure = IllegalStateException("model offline")
        val failedPolish = coordinator(polisher = failingPolisher)
        failedPolish.toggleChip("trig-1")
        assertFalse(failedPolish.repolish())
        assertEquals("model offline", failedPolish.state.value.error)
        assertTrue(failedPolish.state.value.active!!.needsRepolish)
        assertFalse(failedPolish.confirm())

        val saver = RecordingSaver()
        saver.failure = IllegalStateException("approve rejected")
        val generated = mutableListOf<List<String>>()
        val failedSave = coordinator(saver = saver, generated = generated)
        failedSave.editPositive("edited positive")
        assertFalse(failedSave.confirm())
        assertEquals("approve rejected", failedSave.state.value.error)
        assertTrue(generated.isEmpty())
    }

    @Test
    fun skipPreferenceBypassesDialogAndRunsOriginalGenerationChain() {
        var opened = 0
        var generatedDirectly = 0
        val openedWhenSkipped = GenerateConfirmGate.dispatch(
            skipGenerateConfirm = true,
            openDialog = { opened++ },
            generateDirectly = { generatedDirectly++ }
        )
        assertFalse(openedWhenSkipped)
        assertEquals(0, opened)
        assertEquals(1, generatedDirectly)

        val openedWhenEnabled = GenerateConfirmGate.dispatch(
            skipGenerateConfirm = false,
            openDialog = { opened++ },
            generateDirectly = { generatedDirectly++ }
        )
        assertTrue(openedWhenEnabled)
        assertEquals(1, opened)
        assertEquals(1, generatedDirectly)
    }

    @Test
    fun editedPromptIsSavedReapprovedAndSentThroughFakeGateway() = runBlocking {
        val fixture = SessionFixture(temporary.newFolder())
        val session = fixture.create()
        val shot = session.shots.first()
        fixture.approve(session, shot)
        val approved = fixture.repository.get(session.id)

        val targets = buildGenerateConfirmTargets(approved, mapOf(shot.id to "镜头 1"), listOf(shot.id))
        assertEquals(1, targets.size)
        val leaderContext = buildGenerateConfirmContext(approved)
        assertEquals("她回头", leaderContext.selectionByShot[shot.id])
        val saver = object : GenerateConfirmPromptSaver {
            override suspend fun save(shotId: String, positive: String, negative: String) {
                saveAndApproveEditedPrompt(fixture.repository, fixture.service, session.id, shotId, positive, negative)
            }
        }
        val submitted = mutableListOf<List<String>>()
        val coordinator = GenerateConfirmCoordinator(
            targets = targets,
            presets = listOf(DirectorPreset("tag-preset", "Tag 词组风格",
                targetModelType = DirectorModelType.TAG, systemPrompt = "tag director")),
            availableLore = emptyList(),
            context = leaderContext,
            polisher = FakePolisher { GenerateConfirmPolishResult("unused", "unused") },
            promptSaver = saver,
            generator = { ids -> submitted += ids },
            expectedImages = 1
        )
        coordinator.editPositive("garden, sunset")
        assertTrue(coordinator.confirm())
        assertEquals(listOf(listOf(shot.id)), submitted)

        val saved = fixture.repository.get(session.id).shots.first { it.id == shot.id }
        assertEquals(ShotStatus.APPROVED, saved.status)
        assertEquals("garden, sunset", saved.activeVersion().frozenPrompt.positive)
        assertEquals(0, fixture.gateway.sends.size)

        fixture.service.generateApproved(session.id, submitted.single())
        assertEquals(listOf(shot.id), fixture.gateway.sends)
        assertEquals(ShotStatus.CANDIDATE,
            fixture.repository.get(session.id).shots.first { it.id == shot.id }.status)
    }

    @Test
    fun invalidEditedPromptFailsApprovalAndNeverReachesGateway() = runBlocking {
        val fixture = SessionFixture(temporary.newFolder())
        val session = fixture.create()
        val shot = session.shots.first()
        fixture.approve(session, shot)
        val approved = fixture.repository.get(session.id)
        val coordinator = GenerateConfirmCoordinator(
            targets = buildGenerateConfirmTargets(approved, emptyMap(), listOf(shot.id)),
            presets = presets,
            availableLore = emptyList(),
            context = buildGenerateConfirmContext(approved),
            polisher = FakePolisher { GenerateConfirmPolishResult("unused", "unused") },
            promptSaver = object : GenerateConfirmPromptSaver {
                override suspend fun save(shotId: String, positive: String, negative: String) {
                    saveAndApproveEditedPrompt(fixture.repository, fixture.service, session.id, shotId, positive, negative)
                }
            },
            generator = { error("generation should not start") }
        )
        coordinator.editPositive("中文提示词")
        assertFalse(coordinator.confirm())
        assertNotNull(coordinator.state.value.error)
        assertTrue(fixture.gateway.sends.isEmpty())
        assertEquals(ShotStatus.REVIEW,
            fixture.repository.get(session.id).shots.first { it.id == shot.id }.status)
    }

    @Test
    fun availableLoreFiltersScopeAndIncludesChapterSnapshot() {
        val chapterLore = listOf(
            LoreEntry("book-1", "本书设定", scope = LoreScope.BOOK, bookId = 7, content = "blue robe"),
            LoreEntry("other-book", "他书设定", scope = LoreScope.BOOK, bookId = 8, content = "other"),
            LoreEntry("global-1", "全局设定", scope = LoreScope.GLOBAL, content = "watercolor"),
            LoreEntry("vision-1", "视觉记忆", scope = LoreScope.BOOK, bookId = 7, content = "candlelight")
        )
        val state = IllustrationHostState(
            chapter = com.mozhi.reader.core.illustrationv2.host.HostChapterContext(
                chapterTitle = "章节", body = "正文", readableEnd = 2,
                characters = emptyList(), outfits = emptyList(), schemes = emptyList(),
                lore = listOf(LoreEntry("vision-1", "视觉记忆", scope = LoreScope.BOOK, bookId = 7,
                    content = "candlelight")),
                loreWarnings = emptyList(), directorName = "", notices = emptyList()
            ),
            lore = LoreUiState(entries = chapterLore)
        )
        val ids = availableGenerateConfirmLore(state, 7).map { it.id }
        assertEquals(listOf("book-1", "global-1", "vision-1"), ids)
    }
}