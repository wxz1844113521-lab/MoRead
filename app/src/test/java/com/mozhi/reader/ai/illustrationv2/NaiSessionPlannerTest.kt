package com.mozhi.reader.ai.illustrationv2

import com.mozhi.reader.ai.media.RecipeAssembler
import com.mozhi.reader.ai.client.AiClientFactory
import com.mozhi.reader.ai.client.ChatMessage
import com.mozhi.reader.ai.client.ResolvedChatClient
import com.mozhi.reader.core.database.entity.ModelRole
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NaiSessionPlannerTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun effectiveSwitchOverridesSourceWithoutRewritingSourceFidelity() {
        val enabled = RuleEntry("enabled", "显式开启", false, RuleStage.POSITIVE, "red sky", effectiveEnabled = true)
        val disabled = RuleEntry("disabled", "显式关闭", true, RuleStage.POSITIVE, "{{missing}}", effectiveEnabled = false)
        val input = sessionInput().copy(ruleSnapshot = RuleSnapshot("rules", 2, "current-rules", listOf(enabled, disabled)))
        assertFalse(inputIssues(input).hasBlockingIssues())
        val frozen = freezePrompt(input, input.recipe, sessionCaps)
        assertTrue(frozen.positive.contains("red sky"))
        assertFalse(frozen.positive.contains("missing"))
        assertFalse(input.ruleSnapshot.rules.first().sourceEnabled)
        assertTrue(input.ruleSnapshot.rules.last().sourceEnabled)
        assertNotEquals(sessionFingerprint(input), sessionFingerprint(input.copy(ruleSnapshot =
            input.ruleSnapshot.copy(rules = listOf(enabled.copy(sourceEnabled = true), disabled)))))
    }

    @Test fun stagedRulesRespectSourceSwitchesAndExactRequest() {
        val input = sessionInput().copy(ruleSnapshot = RuleSnapshot("rules", 1, "fingerprint", listOf(
            RuleEntry("p", "规划", true, RuleStage.PLANNING, "plan only"),
            RuleEntry("+", "正向", true, RuleStage.POSITIVE, "red sky"),
            RuleEntry("-", "负向", true, RuleStage.NEGATIVE, "rain"),
            RuleEntry("off", "禁用", false, RuleStage.POSITIVE, "disabled"))))
        val frozen = freezePrompt(input, input.recipe, sessionCaps)
        assertTrue(frozen.positive.endsWith("red sky"))
        assertTrue(frozen.negative.endsWith("rain"))
        assertFalse(frozen.positive.contains("plan only"))
        assertFalse(frozen.positive.contains("disabled"))
        val assembled = RecipeAssembler.assemble(frozen.recipe, sessionCaps)
        assertEquals(frozen.positive, assembled.prompt)
        assertEquals(frozen.negative, assembled.negative)
    }

    @Test fun unresolvedAndRequiredUnsupportedRulesBlock() {
        val input = sessionInput()
        val rules = listOf(RuleEntry("var", "变量", true, RuleStage.POSITIVE, "{{missing}}"),
            RuleEntry("required", "必需", true, RuleStage.UNSUPPORTED, "x", required = true),
            RuleEntry("optional", "可选", true, RuleStage.UNSUPPORTED, "y"))
        val issues = inputIssues(input.copy(ruleSnapshot = input.ruleSnapshot.copy(rules = rules)))
        assertEquals(setOf("UNRESOLVED_VARIABLE", "REQUIRED_STAGE_UNSUPPORTED", "STAGE_UNSUPPORTED"), issues.map { it.code }.toSet())
        assertTrue(issues.hasBlockingIssues())
        assertFalse(issues.filter { it.code == "STAGE_UNSUPPORTED" }.hasBlockingIssues())
        assertTrue(issues.all { it.message.isNotBlank() && it.ruleId != null })
    }

    @Test fun translatedAppearanceAndOutfitRemainLockedSeparateAndVisible() {
        val input = sessionInput().copy(characterSnapshot = listOf(CharacterSnapshot("a", "她", "黑发", "红色长裙", 2, 20)))
        val planned = parseSessionPlan(input, """{"shot":{"cast":["a"],"setting":"garden","characterSlots":[{"characterKey":"a","pose":"standing"}]},"characters":[{"key":"a","appearance":"black hair","wardrobe":"red dress"}]}""")
        val frozen = freezePrompt(input, planned, sessionCaps)
        assertEquals(listOf("black hair, red dress, standing"), frozen.character)
        assertEquals("黑发", planned.cast.first().natural)
        assertFalse(frozen.positive.contains("black hair"))
        assertTrue(runCatching { parseSessionPlan(input, """{"shot":{"cast":["unknown"]},"characters":[]}""") }.isFailure)
    }

    @Test fun emptyScenePlanIsRejectedAndFencedPayloadIsAccepted() {
        val input = sessionInput()
        assertTrue(runCatching { parseSessionPlan(input, """{"shot":{"cast":[]},"characters":[]}""") }.isFailure)
        val fenced = parseSessionPlan(input, "说明文字\n```json\n{\"shot\":{\"setting\":\"garden, sunset\"},\"characters\":[]}\n```\n")
        assertEquals("garden, sunset", fenced.shot.setting)
    }

    @Test fun unauthorizedOffsetsAndBrokenUtf16RangesAreRejected() {
        val input = sessionInput()
        assertTrue(inputIssues(input.copy(authorizedEndOffsets = mapOf(2 to 12))).hasBlockingIssues())
        assertTrue(inputIssues(input.copy(characterSnapshot = listOf(CharacterSnapshot("a", "a", "black hair", "", 3, 1)))).hasBlockingIssues())
        assertTrue(inputIssues(input.copy(passages = input.passages.map { it.copy(text = "wrong") })).hasBlockingIssues())
    }

    @Test fun promptEditNeverCallsPlannerAndRequiresFreshReview() = runBlocking {
        val fixture = SessionFixture(temporary.newFolder())
        val session = fixture.create()
        val old = fixture.service.analyze(session.id, session.shots.first().id).frozenPrompt!!
        val edited = fixture.service.editPrompt(session.id, session.shots.first().id, "garden, sunset", "text", emptyList())
        assertNotEquals(old.fingerprint, edited.frozenPrompt!!.fingerprint)
        assertEquals(1, fixture.gateway.analyses)
        assertTrue(runCatching { fixture.service.approve(session.id, session.shots.first().id, old.fingerprint) }.isFailure)
    }

    @Test fun realPlannerSendsOnlyChosenDiscreteExcerptsAndPlanningStage() = runBlocking {
        val clients = mockk<AiClientFactory>()
        val chat = mockk<ResolvedChatClient>()
        val messages = slot<List<ChatMessage>>()
        every { chat.client } returns mockk()
        every { chat.options } returns com.mozhi.reader.ai.client.ChatOptions()
        coEvery { clients.forRole(ModelRole.IMAGE_PROMPT) } returns chat
        coEvery { chat.client.chat(capture(messages), any()) } returns """{"shot":{"setting":"garden"},"characters":[]}"""
        val input = sessionInput().copy(ruleSnapshot = RuleSnapshot("rules", 1, "rules", listOf(
            RuleEntry("plan", "规划", true, RuleStage.PLANNING, "planning-only"),
            RuleEntry("positive", "正向", true, RuleStage.POSITIVE, "positive-only"),
            RuleEntry("disabled", "禁用", false, RuleStage.PLANNING, "disabled-only"))))
        NovelAiSessionPlanner(clients).analyze(input, PlannedShot("shot", 0, listOf("two"), "chosen"))
        val sent = messages.captured.joinToString { it.content }
        assertTrue(sent.contains("她回头"))
        assertFalse(sent.contains("雨停了"))
        assertTrue(sent.contains("planning-only"))
        assertFalse(sent.contains("positive-only"))
        assertFalse(sent.contains("disabled-only"))
    }
}
