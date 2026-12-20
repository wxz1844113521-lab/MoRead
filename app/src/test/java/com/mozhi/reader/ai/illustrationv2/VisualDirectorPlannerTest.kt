package com.mozhi.reader.ai.illustrationv2

import com.mozhi.reader.ai.client.AiClientException
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.ChatDelta
import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ChatOptions
import com.mozhi.reader.ai.client.ChatRole
import com.mozhi.reader.ai.client.ResolvedChatClient
import kotlinx.coroutines.flow.flowOf
import com.mozhi.reader.ai.director.DirectorModelType
import com.mozhi.reader.ai.director.DirectorPresetSnapshot
import com.mozhi.reader.ai.director.DirectorPresets
import com.mozhi.reader.ai.lorebook.ActiveLore
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreHits
import com.mozhi.reader.ai.lorebook.LoreScope
import com.mozhi.reader.ai.lorebook.LoreSnapshot
import com.mozhi.reader.ai.media.CharacterSlot
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.ai.media.RecipeGenerationParameters
import com.mozhi.reader.ai.media.ReferenceKind
import com.mozhi.reader.ai.media.ReferenceSpec
import com.mozhi.reader.ai.media.ShotSpec
import com.mozhi.reader.core.database.entity.ModelRole
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VisualDirectorPlannerTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun realPlannerSendsOnlyChosenPassageAndMatchingLoreInStrictSlots() = runBlocking {
        val clients = mockk<AiClientFactory>()
        val chat = mockk<ResolvedChatClient>()
        val sent = mutableListOf<List<ChatMessage>>()
        every { chat.client } returns mockk()
        every { chat.options } returns ChatOptions()
        coEvery { clients.forRole(ModelRole.IMAGE_PROMPT) } returns chat
        every { chat.client.chatStream(any(), any(), any()) } answers {
            sent += firstArg<List<ChatMessage>>()
            flowOf(ChatDelta.Text("white dress, rainy night"))
        }
        val lore = LoreSnapshot(
            bookId = 7,
            libraryVersion = 1,
            fingerprint = "lore-v1",
            entries = listOf(
                lore("constant", "常驻服装", isConstant = true, content = "silver pendant"),
                lore("triggered", "回头镜头", keys = listOf("回头"), content = "turning toward camera"),
                lore("unmatched", "花园", keys = listOf("花园"), content = "flower garden")
            )
        )
        val input = sessionInput().copy(lore = lore)
        val shot = PlannedShot(
            id = "shot",
            order = 0,
            passageIds = listOf("two"),
            summary = "",
            loreWindow = "门口风声"
        )

        val plan = VisualDirectorPlanner(clients).analyze(input, shot)

        val messages = sent.single()
        assertEquals(listOf(ChatRole.SYSTEM, ChatRole.SYSTEM, ChatRole.SYSTEM, ChatRole.USER), messages.map { it.role })
        val joined = messages.joinToString("\n") { it.content }
        assertTrue(joined.contains("silver pendant"))
        assertTrue(joined.contains("turning toward camera"))
        assertFalse(joined.contains("flower garden"))
        assertFalse(joined.contains("雨停了"))
        assertTrue(joined.contains("她回头"))
        assertEquals("white dress, rainy night", plan.scene)
    }

    @Test fun rejectedAssistantPrefillRetriesWithoutTailMessageAndRestoresCanonicalPrefix() = runBlocking {
        val clients = mockk<AiClientFactory>()
        val chat = mockk<ResolvedChatClient>()
        val attempts = mutableListOf<List<ChatMessage>>()
        every { chat.client } returns mockk()
        every { chat.options } returns ChatOptions()
        coEvery { clients.forRole(ModelRole.IMAGE_PROMPT) } returns chat
        every { chat.client.chatStream(any(), any(), any()) } answers {
            attempts += firstArg<List<ChatMessage>>()
            if (attempts.size == 1) {
                kotlinx.coroutines.flow.flow {
                    throw AiClientException.Unsupported("trailing assistant is unsupported")
                }
            } else {
                flowOf(ChatDelta.Text("a silver-haired woman standing under rain"))
            }
        }
        coEvery { chat.client.chat(any(), any()) } answers {
            val msgs = firstArg<List<ChatMessage>>()
            if (msgs.lastOrNull()?.role == ChatRole.ASSISTANT) {
                throw AiClientException.Unsupported("trailing assistant is unsupported")
            }
            "a silver-haired woman standing under rain"
        }
        val natural = DirectorPresets.builtIn().first { it.targetModelType == DirectorModelType.NATURAL_LANGUAGE }
        val input = sessionInput().copy(director = DirectorPresetSnapshot.from(natural))
        val shot = PlannedShot("shot", 0, listOf("two"), "")

        val plan = VisualDirectorPlanner(clients).analyze(input, shot)
        val frozen = freezeDirectedPrompt(input, plan, sessionCaps) {
            error("英文结果不应再次整理")
        }

        assertEquals(2, attempts.size)
        assertEquals(ChatRole.ASSISTANT, attempts[0].last().role)
        assertEquals(ChatRole.USER, attempts[1].last().role)
        assertEquals("a silver-haired woman standing under rain", plan.scene)
        assertEquals(DirectorModelType.NATURAL_LANGUAGE, frozen.targetModelType)
        assertEquals("a silver-haired woman standing under rain", frozen.positive)
        assertFalse(frozen.draft)
    }

    @Test fun plannerFiltersReferencesAndClearsLegacyRecipeFields() = runBlocking {
        val clients = mockk<AiClientFactory>()
        val chat = mockk<ResolvedChatClient>()
        every { chat.client } returns mockk()
        every { chat.options } returns ChatOptions()
        coEvery { clients.forRole(ModelRole.IMAGE_PROMPT) } returns chat
        every { chat.client.chatStream(any(), any(), any()) } returns flowOf(ChatDelta.Text("white dress, rain"))
        val hash = "a".repeat(64)
        val base = sessionInput().copy(characterSnapshot = listOf(
            CharacterSnapshot("a", "Alice", "black hair", "red dress", 2, 20)
        ))
        val references = listOf(
            ReferenceSpec("char-a", ReferenceKind.CHARACTER, "a"),
            ReferenceSpec("char-b", ReferenceKind.CHARACTER, "b"),
            ReferenceSpec("style-1", ReferenceKind.STYLE)
        )
        val input = base.copy(recipe = base.recipe.copy(
            style = base.recipe.style.copy(tags = "watercolor", natural = "old style", fixedPositive = "old",
                referenceIds = listOf("style-1")),
            cast = listOf(
                LookSpec("a-look", "a", "Alice", referenceIds = listOf("char-a")),
                LookSpec("b-look", "b", "Bob", referenceIds = listOf("char-b"))
            ),
            shot = ShotSpec(action = "old action", characterSlots = listOf(CharacterSlot("a", pose = "old pose"))),
            references = references,
            referenceVersions = references.associate { it.assetId to hash },
            promptOverride = "old prompt",
            exactRequest = true,
            automaticRouting = true,
            useAdvancedRules = true,
            frozenCharacterPrompts = listOf("old character"),
            characterCenters = listOf(emptyList()),
            generation = RecipeGenerationParameters(23, "k_euler", 5f)
        ))

        val plan = VisualDirectorPlanner(clients).analyze(input, PlannedShot("shot", 0, listOf("two"), ""))

        assertTrue(plan.recipe.cast.isEmpty())
        assertEquals(ShotSpec(), plan.recipe.shot)
        assertTrue(plan.recipe.frozenCharacterPrompts == null)
        assertTrue(plan.recipe.characterCenters.isEmpty())
        assertEquals("", plan.recipe.promptOverride)
        assertFalse(plan.recipe.exactRequest)
        assertFalse(plan.recipe.automaticRouting)
        assertFalse(plan.recipe.useAdvancedRules)
        assertEquals("", plan.recipe.style.tags)
        assertEquals("", plan.recipe.style.natural)
        assertEquals("", plan.recipe.style.fixedPositive)
        assertEquals(listOf("char-a", "style-1"), plan.recipe.references.map { it.assetId })
        assertEquals(setOf("char-a", "style-1"), plan.recipe.referenceVersions.keys)
        assertEquals(23, plan.recipe.generation?.steps)
    }

    @Test fun freezeRetriesNonEnglishSceneAtMostOnceAndFallsBackToEditableDraft() = runBlocking {
        val input = sessionInput().copy(director = sessionDirector)
        val plan = DirectorPlan(input.recipe, scene = "月光下的白衣少女，雨夜", hits = LoreHits())
        var failedAttempts = 0
        val draft = freezeDirectedPrompt(input, plan, sessionCaps) {
            failedAttempts++
            error("文本模型不可用")
        }
        assertTrue(draft.draft)
        assertEquals(1, failedAttempts)
        assertTrue(draft.positive.contains("月光下的白衣少女"))
        var successfulAttempts = 0
        val fixed = freezeDirectedPrompt(input, plan, sessionCaps) {
            successfulAttempts++
            "white dress girl under moonlight, rainy night"
        }
        assertFalse(fixed.draft)
        assertEquals(1, successfulAttempts)
        assertTrue(fixed.positive.contains("white dress girl under moonlight"))
    }

    @Test fun directedFrozenPromptCarriesPresetNameAndLoreHitsForAudit() = runBlocking {
        val input = sessionInput().copy(director = sessionDirector)
        val hits = LoreHits(
            constant = listOf(ActiveLore("blue-1", "常驻画风", 0, "silver pendant", constant = true)),
            triggered = listOf(ActiveLore("green-1", "回头镜头", 1, "turning toward camera",
                constant = false, matchedKeys = listOf("回头")))
        )
        val frozen = freezeDirectedPrompt(input, DirectorPlan(input.recipe, "white dress, rain", hits),
            sessionCaps) { error("英文结果不应再次整理") }
        assertEquals(sessionDirector.name, frozen.directorPresetName)
        assertEquals(listOf("blue-1", "green-1"), frozen.loreHits.map { it.id })
        assertEquals(listOf(true, false), frozen.loreHits.map { it.constant })
        val constant = frozen.promptSources.single { it.id == "lore:blue-1" }
        assertEquals(PromptSourceKind.LORE_CONSTANT, constant.kind)
        assertTrue(constant.tags.contains("silver pendant"))
        val triggered = frozen.promptSources.single { it.id == "lore:green-1" }
        assertEquals(PromptSourceKind.LORE_TRIGGERED, triggered.kind)
        assertTrue(triggered.label.contains("回头镜头") && triggered.label.contains("回头"))
    }

    @Test fun promptEditNeverCallsPlannerAndRequiresFreshReview() = runBlocking {
        val fixture = SessionFixture(temporary.newFolder())
        val session = fixture.create()
        val old = fixture.service.analyze(session.id, session.shots.first().id).frozenPrompt!!
        val edited = fixture.service.editPrompt(session.id, session.shots.first().id, "garden, sunset", "text", emptyList())
        org.junit.Assert.assertNotEquals(old.fingerprint, edited.frozenPrompt!!.fingerprint)
        assertTrue(edited.frozenPrompt!!.promptSources.all { it.kind == PromptSourceKind.USER_OVERRIDE })
        assertEquals(
            setOf("user:manual-positive", "user:manual-negative"),
            edited.frozenPrompt!!.promptSources.map { it.id }.toSet()
        )
        assertEquals(1, fixture.gateway.analyses)
        assertTrue(runCatching { fixture.service.approve(session.id, session.shots.first().id, old.fingerprint) }.isFailure)
    }

    private fun lore(
        id: String,
        title: String,
        isConstant: Boolean = false,
        keys: List<String> = emptyList(),
        content: String
    ) = LoreEntry(
        id = id,
        title = title,
        scope = LoreScope.BOOK,
        bookId = 7,
        isConstant = isConstant,
        keys = keys,
        content = content
    )
}
