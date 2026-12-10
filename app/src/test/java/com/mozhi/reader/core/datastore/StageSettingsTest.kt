package com.mozhi.reader.core.datastore

import com.mozhi.reader.core.stage.StageIntensity
import com.mozhi.reader.core.stage.StageNarrationRhythm
import org.junit.Assert.*
import org.junit.Test

class StageSettingsTest {

    @org.junit.Test fun vnPresentationDefaultsMigrateAndRemainIndependentFromOrdinaryStage() {
        val old = StageSettings.decode("{\"revision\":5,\"fullscreen\":false}")
        org.junit.Assert.assertTrue(old.novelFullscreen)
        org.junit.Assert.assertTrue(old.novelMotion)
        org.junit.Assert.assertTrue(old.novelEnsemble)
        val saved = StageSettings.decode(StageSettings.encode(old.copy(novelFullscreen = false,
            novelMotion = false, novelEnsemble = false, novelTextSize = 26f, fullscreen = true)))
        org.junit.Assert.assertFalse(saved.novelFullscreen)
        org.junit.Assert.assertFalse(saved.novelMotion)
        org.junit.Assert.assertFalse(saved.novelEnsemble)
        org.junit.Assert.assertTrue(saved.fullscreen)
        org.junit.Assert.assertEquals(26f, saved.novelTextSize)
        org.junit.Assert.assertEquals(18f, old.copy(novelTextSize = Float.NaN).normalized().novelTextSize)
        org.junit.Assert.assertEquals(14f, old.copy(novelTextSize = 1f).normalized().novelTextSize)
    }
    @Test fun `默认值坏JSON与未知字段`() {
        val defaults = StageSettings()
        assertEquals(StageTheme.XUAN, defaults.theme)
        assertEquals(StageIntensity.STANDARD, defaults.intensity)
        assertEquals(StageNarrationRhythm.MERGE, defaults.narrationRhythm)
        assertEquals(1f, defaults.typingSpeed)
        assertEquals(1f, defaults.autoSpeed)
        assertTrue(defaults.ghost && defaults.showAsides && defaults.showPortraits)
        assertEquals(defaults, StageSettings.decode(null))
        assertEquals(defaults, StageSettings.decode("broken"))
        assertEquals(defaults, StageSettings.decode("""{"theme":"FUTURE"}"""))
        assertEquals(defaults, StageSettings.decode("""{"future":true}"""))
    }

    @Test fun `往返并归一化持久化值`() {
        val value = StageSettings(StageTheme.THEATER, StageIntensity.LAVISH, 1.5f, .75f, false, false, false)
        assertEquals(value, StageSettings.decode(StageSettings.encode(value)))
        assertEquals(.5f, StageSettings.decode("""{"typingSpeed":0.1}""").typingSpeed)
        val bad = StageSettings(typingSpeed = Float.NaN, autoSpeed = Float.POSITIVE_INFINITY)
        assertEquals(StageSettings(), bad.normalized())
        assertEquals(StageSettings(), StageSettings.decode(StageSettings.encode(bad)))
        assertEquals(.5f, StageSettings(typingSpeed = -2f).normalized().typingSpeed)
        assertEquals(2f, StageSettings(typingSpeed = 3f).normalized().typingSpeed)
        assertEquals(.5f, StageSettings(autoSpeed = -2f).normalized().autoSpeed)
        assertEquals(2f, StageSettings(autoSpeed = 3f).normalized().autoSpeed)
        assertEquals(1f, StageSettings(typingSpeed = Float.NEGATIVE_INFINITY).normalized().typingSpeed)
    }

    @Test fun `旁白节奏兼容旧JSON并保持整段设置`() {
        val old = StageSettings.decode("""{"theme":"THEATER","revision":3}""")
        assertEquals(StageTheme.THEATER, old.theme)
        assertEquals(StageNarrationRhythm.MERGE, old.narrationRhythm)
        val paragraph = old.copy(narrationRhythm = StageNarrationRhythm.PARAGRAPH)
        val encoded = StageSettings.encode(paragraph)
        assertTrue(encoded.contains("\"narrationRhythm\":\"PARAGRAPH\""))
        assertEquals(paragraph, StageSettings.decode(encoded))
    }

    @Test fun `旧版本存下的默认值换成新默认`() {
        val defaults = StageSettings()
        assertEquals(StageTextReveal.NONE, defaults.textReveal)
        assertEquals(StageHalo.NONE, defaults.halo)
        assertTrue(defaults.scenery && defaults.brush && !defaults.sound && !defaults.aiDirector)
        // 第一版：没有 revision 字段，整句淡入与顶部光晕都是当时的默认。
        val old = StageSettings.decode("""{"textReveal":"FADE","halo":"TOP","theme":"THEATER"}""")
        assertEquals(StageTextReveal.NONE, old.textReveal)
        assertEquals(StageHalo.NONE, old.halo)
        assertEquals(StageTheme.THEATER, old.theme)
        // 第二版的默认墨晕也收回到直接显示；用户在第一版里主动选的逐字保留。
        assertEquals(StageTextReveal.NONE, StageSettings.decode("""{"textReveal":"INK","revision":2}""").textReveal)
        assertEquals(StageTextReveal.TYPE, StageSettings.decode("""{"textReveal":"TYPE"}""").textReveal)
        // 新版本里主动选的显示效果与光晕不动。
        assertEquals(StageTextReveal.INK, StageSettings.decode("""{"textReveal":"INK","revision":3}""").textReveal)
        assertEquals(StageHalo.TOP, StageSettings.decode("""{"halo":"TOP","revision":3}""").halo)
        assertEquals(StageSettings.CURRENT_REVISION, StageSettings.decode(StageSettings.encode(defaults)).revision)
    }

    @Test fun `全屏演出默认关且能往返保存`() {
        assertFalse(StageSettings().fullscreen)
        assertFalse(StageSettings.decode("""{"theme":"PAPER","revision":3}""").fullscreen)
        assertTrue(StageSettings.decode(StageSettings.encode(StageSettings(fullscreen = true))).fullscreen)
    }

    @Test fun `读小说开关默认值与提前出图范围`() {
        val defaults = StageSettings()
        assertFalse(defaults.novelOverlay)
        assertFalse(defaults.novelMarking)
        assertEquals(1, defaults.novelAhead)
        assertEquals(2, defaults.novelParallel)
        assertEquals(NovelArtMode.VISUAL_NOVEL_ONLY, defaults.novelBackgroundMode)
        assertEquals(NovelArtMode.VISUAL_NOVEL_ONLY, defaults.novelSpriteMode)
        assertTrue(defaults.novelCg)
        assertFalse(defaults.novelPregenerateArt)
        assertEquals(defaults, StageSettings.decode("""{"revision":3}"""))
        // v4 默认曾打开读小说叠加层；升级到 v5 时未显式写出的配置收回为关闭，显式选开过的保留。
        assertFalse(StageSettings.decode("""{"revision":4}""").novelOverlay)
        assertTrue(StageSettings.decode("""{"novelOverlay":true,"revision":4}""").novelOverlay)
        assertFalse(defaults.backgroundEnabledFor("reader"))
        assertFalse(defaults.spriteEnabledFor("reader"))
        assertTrue(defaults.backgroundEnabledFor(StageSettings.OWNER_VISUAL_NOVEL))
        assertTrue(defaults.spriteEnabledFor(StageSettings.OWNER_VISUAL_NOVEL))
    }

    @Test fun `读小说设置往返并归一化章数`() {
        val value = StageSettings(
            novelOverlay = true,
            novelMarking = true,
            novelAhead = 3,
            novelParallel = 4,
            novelBackgroundMode = NovelArtMode.OFF,
            novelSpriteMode = NovelArtMode.ALWAYS,
            novelCg = false,
            novelPregenerateArt = true
        )
        assertEquals(value, StageSettings.decode(StageSettings.encode(value)))
        assertFalse(value.backgroundEnabledFor(StageSettings.OWNER_VISUAL_NOVEL))
        assertTrue(value.spriteEnabledFor("reader"))
        val normalized = value.copy(novelAhead = 99, novelParallel = -2).normalized()
        assertEquals(StageSettings.MAX_NOVEL_AHEAD, normalized.novelAhead)
        assertEquals(1, normalized.novelParallel)
        assertEquals(0, value.copy(novelAhead = -1).normalized().novelAhead)
    }

    @Test fun `视觉小说逐字默认关闭并独立于舞台显示效果保存`() {
        assertFalse(StageSettings().novelTypewriter)
        val old = StageSettings.decode("""{"textReveal":"TYPE","typingSpeed":1.6,"revision":5}""")
        assertFalse(old.novelTypewriter)
        assertEquals(StageTextReveal.TYPE, old.textReveal)

        val enabled = StageSettings.decode(StageSettings.encode(old.copy(novelTypewriter = true)))
        assertTrue(enabled.novelTypewriter)
        val disabled = StageSettings.decode(StageSettings.encode(enabled.copy(novelTypewriter = false)))
        assertFalse(disabled.novelTypewriter)
        assertEquals(StageTextReveal.TYPE, disabled.textReveal)
        assertEquals(1.6f, disabled.typingSpeed)
    }

    @Test fun `正文插图默认开启仅单本关闭`() {
        val settings = ReaderSettings(disabledEmbeddedArtBooks = setOf(42L))
        assertTrue(settings.isArtEmbedded(1L))
        assertFalse(settings.isArtEmbedded(42L))
    }
}
