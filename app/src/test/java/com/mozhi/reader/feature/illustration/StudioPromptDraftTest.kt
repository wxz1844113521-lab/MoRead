package com.mozhi.reader.feature.illustration

import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.StyleSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class StudioPromptDraftTest {
    private val body = "第一段。\n\n第二段。\n第三段。\n\n\n第四段。"
    private val paragraphs = StudioSegmentSelection.paragraphs(body)

    @Test
    fun `paragraphs skip blank lines and keep source order`() {
        assertEquals(4, paragraphs.size)
        assertEquals(listOf("第一段。", "第二段。", "第三段。", "第四段。"),
            paragraphs.map { body.substring(it.start, it.end) })
    }

    @Test
    fun `assemble joins selected paragraphs in original order`() {
        assertEquals("第一段。\n第三段。", StudioSegmentSelection.assemble(body, paragraphs, setOf(2, 0)))
        assertEquals("第二段。\n第三段。", StudioSegmentSelection.assemble(body, paragraphs, setOf(1, 2)))
    }

    @Test
    fun `assemble ignores empty selection and out of range indexes`() {
        assertEquals("", StudioSegmentSelection.assemble(body, paragraphs, emptySet()))
        assertEquals("", StudioSegmentSelection.assemble(body, paragraphs, setOf(9, -1)))
        assertEquals("第一段。", StudioSegmentSelection.assemble(body, paragraphs, setOf(0, 0)))
    }

    @Test
    fun `assemble drops duplicate paragraph text`() {
        val repeated = "同样的话。\n同样的话。"
        val spans = StudioSegmentSelection.paragraphs(repeated)
        assertEquals("同样的话。", StudioSegmentSelection.assemble(repeated, spans, spans.indices.toSet()))
    }

    @Test
    fun `assemble rejects source over the limit instead of silently dropping its ending`() {
        val long = "一二三四五\n六七八九十"
        val spans = StudioSegmentSelection.paragraphs(long)
        val error = assertThrows(SourceBudgetExceededException::class.java) {
            StudioSegmentSelection.assemble(long, spans, spans.indices.toSet(), limit = 5)
        }
        assertEquals(5, error.limit)
        assertTrue(error.length > error.limit)
    }

    @Test
    fun `range spans from first to last selected paragraph`() {
        val range = StudioSegmentSelection.range(paragraphs, setOf(1, 2))!!
        assertEquals(paragraphs[1].start, range.first)
        assertEquals(paragraphs[2].end, range.last + 1)
        assertNull(StudioSegmentSelection.range(paragraphs, emptySet()))
        assertNull(StudioSegmentSelection.range(paragraphs, setOf(7)))
    }

    @Test
    fun `prompt overrides write positive and negative into the recipe`() {
        val recipe = ImageRecipe(style = StyleSpec(negative = "old negative"))
        val edited = recipe.withPromptOverrides("  new prompt  ", "  new negative  ")
        assertEquals("new prompt", edited.promptOverride)
        assertEquals("new negative", edited.style.negative)
    }

    @Test
    fun `blank negative keeps the original style negative`() {
        val recipe = ImageRecipe(style = StyleSpec(negative = "keep me"))
        assertEquals("keep me", recipe.withPromptOverrides("p", "   ").style.negative)
        assertEquals("", recipe.withPromptOverrides("p", "").promptOverride.takeIf { it.isBlank() }.orEmpty())
    }

    @Test
    fun `draft tracks manual edits`() {
        val draft = StudioPromptDraft()
        assertFalse(draft.dirty)
        assertTrue(draft.isEmpty)

        val edited = draft.promptEdited("手改提示词")
        assertTrue(edited.promptDirty)
        assertTrue(edited.dirty)
        assertFalse(edited.isEmpty)

        val cleared = edited.promptEdited("   ")
        assertTrue(cleared.promptDirty)
        assertTrue(cleared.dirty)

        val generated = cleared.negativeEdited("bad hands").withGenerated("自动提示词", "默认负向")
        assertEquals("自动提示词", generated.prompt)
        assertEquals("默认负向", generated.negative)
        assertFalse(generated.dirty)
    }

    @Test
    fun `invalidate prompt clears recipe and manual flags`() {
        val state = StudioState(recipe = ImageRecipe(), promptOverride = "p", negativeOverride = "n",
            promptEditMode = PromptEditMode.EXACT, sceneDirection = "look left",
            promptDirty = true, negativeDirty = true, sceneDirty = true, regenerateConfirm = true)
        val cleared = state.invalidatePrompt()
        assertNull(cleared.recipe)
        assertEquals("", cleared.promptOverride)
        assertEquals("", cleared.negativeOverride)
        assertEquals("", cleared.sceneDirection)
        assertEquals(PromptEditMode.SCENE, cleared.promptEditMode)
        assertFalse(cleared.hasManualPrompt)
        assertFalse(cleared.regenerateConfirm)
    }

    @Test
    fun `scene mode preserves style and cast while there is no exact override`() {
        val look = com.mozhi.reader.ai.media.LookSpec("id", "lin", "林玄言", natural = "black hair")
        val recipe = ImageRecipe(style = StyleSpec(natural = "ink wash"), cast = listOf(look),
            shot = com.mozhi.reader.ai.media.ShotSpec(action = "stands at the gate"))
        val edited = recipe.applyPromptEditing(PromptEditMode.SCENE, "rain on his shoulders", "", "blur")
        assertEquals("", edited.promptOverride)
        assertFalse(edited.exactRequest)
        assertEquals("rain on his shoulders", edited.shot.userDirection)
        assertEquals("blur", edited.style.negative)
        val assembled = com.mozhi.reader.ai.media.RecipeAssembler
            .assemble(edited, com.mozhi.reader.ai.media.ImageCapabilities())
        assertTrue(assembled.prompt.contains("ink wash"))
        assertTrue(assembled.prompt.contains("black hair"))
        assertTrue(assembled.prompt.contains("rain on his shoulders"))
    }

    @Test
    fun `exact mode sends the user prompt without automatic assembly`() {
        val recipe = ImageRecipe(style = StyleSpec(natural = "ink wash"),
            shot = com.mozhi.reader.ai.media.ShotSpec(action = "planned scene"))
        val edited = recipe.applyPromptEditing(PromptEditMode.EXACT, "ignored", "  final prompt  ", "")
        assertTrue(edited.exactRequest)
        assertEquals("final prompt", edited.promptOverride)
        assertEquals("final prompt", com.mozhi.reader.ai.media.RecipeAssembler
            .assemble(edited, com.mozhi.reader.ai.media.ImageCapabilities()).prompt)
    }
}
