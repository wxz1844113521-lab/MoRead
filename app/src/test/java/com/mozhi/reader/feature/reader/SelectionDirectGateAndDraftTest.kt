package com.mozhi.reader.feature.reader

import com.mozhi.reader.ai.media.ComicPanelMode
import com.mozhi.reader.ai.media.ImageRecipe
import com.mozhi.reader.ai.media.ImageRecipeCodec
import com.mozhi.reader.core.media.IllustrationExecutionSettings
import com.mozhi.reader.core.media.IllustrationExecutionSettingsStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectionDirectGateAndDraftTest {

    @Test
    fun defaultSelectionDirectStateIsDirectSinglePanel() {
        val state = SelectionDirectSheetState()
        assertEquals(SelectionDirectGateMode.DIRECT, state.gateMode)
        assertEquals(ComicPanelMode.SINGLE, state.panelMode)
        assertFalse(state.draftConfirmOpen)
    }

    @Test
    fun switchingPanelModePreservesAndExpandsChineseDraft() {
        val initial = SelectionDirectSheetState(
            gateMode = SelectionDirectGateMode.DRAFT_FIRST,
            panelMode = ComicPanelMode.SINGLE,
            draftChineseOverview = "雨夜廊下，林晚撑伞转身。\n\n沈砚立在阶前未动。"
        )
        val twoPanel = SelectionDirectDraftReducer.switchPanelMode(initial, ComicPanelMode.TWO_PANEL)
        assertEquals(ComicPanelMode.TWO_PANEL, twoPanel.panelMode)
        assertEquals(2, twoPanel.draftPanelsZh.size)
        assertEquals("雨夜廊下，林晚撑伞转身。", twoPanel.draftPanelsZh[0])
        assertEquals("沈砚立在阶前未动。", twoPanel.draftPanelsZh[1])

        val edited = SelectionDirectDraftReducer.updateChinesePanel(twoPanel, 1, "沈砚抬眸看她，神情克制。")
        assertEquals("沈砚抬眸看她，神情克制。", edited.draftPanelsZh[1])
        assertTrue(edited.draftChineseOverview.contains("第2格：沈砚抬眸看她，神情克制。"))

        val backToSingle = SelectionDirectDraftReducer.switchPanelMode(edited, ComicPanelMode.SINGLE)
        assertEquals(ComicPanelMode.SINGLE, backToSingle.panelMode)
        assertTrue(backToSingle.draftChineseOverview.contains("林晚撑伞转身"))
        assertTrue(backToSingle.draftChineseOverview.contains("神情克制"))
    }

    @Test
    fun quickModifiersDeduplicateAndClearBusyResetsFlags() {
        val base = SelectionDirectSheetState(isDrafting = true, isGenerating = true)
        val tweaked = SelectionDirectDraftReducer.appendQuickModifier(base, "加深光影")
        val deduped = SelectionDirectDraftReducer.appendQuickModifier(tweaked, "加深光影")
        assertEquals("加深光影", deduped.quickModifier)

        val second = SelectionDirectDraftReducer.appendQuickModifier(deduped, "雨夜质感")
        assertEquals("加深光影；雨夜质感", second.quickModifier)

        val cancelled = SelectionDirectDraftReducer.clearBusyFlags(second)
        assertFalse(cancelled.isDrafting)
        assertFalse(cancelled.isGenerating)
    }

    @Test
    fun autoComicStrategyPersistsInMemoryExecutionStoreAndRecipeDefaults() = runTest {
        val store = IllustrationExecutionSettingsStore.inMemory(IllustrationExecutionSettings())
        assertEquals(0, store.current().autoComicStrategy)
        store.setAutoComicStrategy(2)
        assertEquals(2, store.current().autoComicStrategy)
        store.setAutoComicStrategy(99)
        assertEquals(2, store.current().autoComicStrategy)

        val legacyDecoded = ImageRecipeCodec.decode("""{"version":1,"nsfw":false}""")
        assertEquals(1, legacyDecoded?.comicPanelCount)
        val comicEncoded = ImageRecipe(comicPanelCount = 3).encode()
        assertEquals(3, ImageRecipeCodec.decode(comicEncoded)?.comicPanelCount)
    }
}
