package com.mozhi.reader.ai.media

import com.mozhi.reader.core.illustration.automation.IllustrationAutomationPolicy
import com.mozhi.reader.core.illustrationv2.host.SelectionDirectComicSupport
import com.mozhi.reader.core.illustrationv2.host.SelectionDirectOverrides
import com.mozhi.reader.core.media.ImageApiProvider
import com.mozhi.reader.core.media.ImageApiSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ComicPanelModeAndPromptTest {

    @Test
    fun defaultsStrictlyToSingleAndOffStrategy() {
        assertEquals(ComicPanelMode.SINGLE, ComicPanelMode.fromPanelCount(0))
        assertEquals(ComicPanelMode.SINGLE, ComicPanelMode.fromPanelCount(99))
        assertEquals(ComicPanelMode.SINGLE, ComicPanelMode.fromStorageKey(null))
        assertFalse(ComicPanelMode.SINGLE.isMultiPanel)
        assertTrue(ComicPanelMode.TWO_PANEL.isMultiPanel)
        assertTrue(ComicPanelMode.THREE_PANEL.isMultiPanel)
        assertTrue(ComicPanelMode.FOUR_PANEL.isMultiPanel)

        assertEquals(AutoComicStrategy.OFF, AutoComicStrategy.fromValue(-1))
        assertEquals(AutoComicStrategy.OFF, AutoComicStrategy.fromValue(99))
        assertEquals(
            ComicPanelMode.SINGLE,
            ComicPanelPromptSupport.resolveAutoComicMode(
                AutoComicStrategy.OFF,
                "他猛然挥剑逼近，冷笑着质问：“你到底想隐瞒什么？”空气骤然凝固。"
            )
        )
    }

    @Test
    fun autoComicStrategyDetectsConflictAndDialogue() {
        val tenseDialogue = """
            “你早就在等这一刻了？”林晚声音微冷，猛地推开木门，檐外冷雨随风扑进青石廊下，铜灯的火苗剧烈摇晃了一下。
            “不错。”沈砚眼神一冷，逼近一步低吼，“我忍了三年，今天必须当面揭穿真相，谁也别想再替她遮掩！”
            屋檐雨水骤然急促，两人对峙在明灭不定的廊灯下，呼吸几乎凝固，连夜风掠过阶前落叶的声响都清晰可闻，谁也没有退让半步。
        """.trimIndent()
        val quiet = "午后的风轻轻吹过院子，梧桐叶子落在石阶上。"

        assertEquals(
            ComicPanelMode.SINGLE,
            ComicPanelPromptSupport.resolveAutoComicMode(AutoComicStrategy.KEY_MOMENTS, quiet)
        )
        assertTrue(
            ComicPanelPromptSupport.resolveAutoComicMode(AutoComicStrategy.KEY_MOMENTS, tenseDialogue).isMultiPanel
        )
        assertTrue(
            ComicPanelPromptSupport.resolveAutoComicMode(AutoComicStrategy.ACTIVE, tenseDialogue).panelCount >= 3
        )
        assertEquals(
            "",
            SelectionDirectComicSupport.buildAutoComicInstruction(
                AutoComicStrategy.OFF.value, IllustrationAutomationPolicy(), tenseDialogue, chapterNsfw = false
            )
        )
    }

    @Test
    fun injectsNovelAiV5MultiPanelStructureIdempotently() {
        val injected = ComicPanelPromptSupport.injectComicPromptStructure(
            basePrompt = "silver hair, amber eyes, rainy courtyard",
            mode = ComicPanelMode.THREE_PANEL,
            panelDescriptions = listOf("wide shot under eaves", "close-up trembling fingers", "side profile turning away"),
            useTags = true,
            novelAiV5 = true
        )
        assertTrue(injected.contains("3koma"))
        assertTrue(injected.contains("3-panel comic"))
        assertTrue(injected.contains("Panel 1: wide shot under eaves"))
        assertTrue(injected.contains("Panel 3: side profile turning away"))
        assertTrue(injected.contains("silver hair"))

        val secondPass = ComicPanelPromptSupport.injectComicPromptStructure(
            basePrompt = injected,
            mode = ComicPanelMode.THREE_PANEL,
            panelDescriptions = listOf("wide shot under eaves"),
            useTags = true,
            novelAiV5 = true
        )
        assertEquals(injected, secondPass)
    }

    @Test
    fun nsfwMultiPanelGuidancePreservesPermanentTraitsAndSkipsDefaultOutfit() {
        val guidance = SelectionDirectComicSupport.buildEffectiveInstruction(
            overrides = SelectionDirectOverrides(
                isNsfw = true,
                panelMode = ComicPanelMode.TWO_PANEL,
                panelDrafts = listOf("近景相拥", "特写呼吸")
            ),
            useTags = true,
            preservePermanentTraitsOnly = true
        )
        assertTrue(guidance.contains("NSFW"))
        assertTrue(guidance.contains("do NOT re-introduce everyday clothing"))
        assertTrue(guidance.contains("Panel 1: 近景相拥"))
        assertTrue(guidance.contains("Panel 2: 特写呼吸"))
    }

    @Test
    fun comicCanvasSizeAndEmbeddedHeightCapAdaptCleanly() {
        assertEquals("832x1216", ComicPanelPromptSupport.preferredCanvasSize(ComicPanelMode.SINGLE, "832x1216"))
        assertEquals("832x1216", ComicPanelPromptSupport.preferredCanvasSize(ComicPanelMode.TWO_PANEL, "1024x1536"))
        assertEquals("1024x1024", ComicPanelPromptSupport.preferredCanvasSize(ComicPanelMode.FOUR_PANEL, "832x1216"))
        assertNull(ComicPanelPromptSupport.embeddedHeightFractionFor(1, 0.7f))
        assertEquals(0.68f, ComicPanelPromptSupport.embeddedHeightFractionFor(3, 0.68f))
        assertEquals(0.62f, ComicPanelPromptSupport.embeddedHeightFractionFor(4, 1.0f))

        val v5Settings = ImageApiSettings(provider = ImageApiProvider.NOVELAI, model = "nai-diffusion-5-curated-preview")
        val v4Settings = ImageApiSettings(provider = ImageApiProvider.NOVELAI, model = "nai-diffusion-4-5-full")
        assertTrue(ComicPanelPromptSupport.isNovelAiV5(v5Settings))
        assertFalse(ComicPanelPromptSupport.isNovelAiV5(v4Settings))
    }

    @Test
    fun splitsAndComposesChinesePanelDraftsCleanly() {
        val raw = "第1格：远景雨巷，檐灯摇晃。\n\n第2格：林晚回头，眸色一沉。\n\n第3格：沈砚抬手按住剑柄。"
        val split = ComicPanelPromptSupport.splitComicDraftPanels(raw, 3)
        assertEquals(listOf("远景雨巷，檐灯摇晃。", "林晚回头，眸色一沉。", "沈砚抬手按住剑柄。"), split)

        val composed = ComicPanelPromptSupport.composeComicDraftText(ComicPanelMode.THREE_PANEL, split)
        assertTrue(composed.contains("第1格：远景雨巷"))
        assertTrue(composed.contains("第3格：沈砚抬手按住剑柄"))
    }
}
