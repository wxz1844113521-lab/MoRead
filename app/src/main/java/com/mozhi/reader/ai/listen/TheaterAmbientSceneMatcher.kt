package com.mozhi.reader.ai.listen

import com.mozhi.reader.core.speech.TheaterAmbientScene
import com.mozhi.reader.core.stage.sound.StageMusic
import com.mozhi.reader.core.stage.sound.StageSoundLayer
import com.mozhi.reader.core.stage.sound.StageSoundScene

/**
 * Pure local matcher for chapter-driven ambient bed switching (zero cloud cost, no one-shot SFX).
 */
object TheaterAmbientSceneMatcher {
    fun match(chapterTitle: String, chapterOpening: String): TheaterAmbientScene? {
        val sample = "${chapterTitle}\n${chapterOpening.take(600)}".lowercase()
        return when {
            sample.containsAny("细雨", "雨夜", "雨声", "淋雨", "雨幕", "rain", "drizzle") ->
                TheaterAmbientScene.LIGHT_RAIN
            sample.containsAny("壁炉", "炉火", "营火", "篝火", "炭火", "fireplace", "hearth", "bonfire") ->
                TheaterAmbientScene.FIREPLACE
            sample.containsAny("咖啡", "茶馆", "茶楼", "小馆", "酒馆", "cafe", "coffee") ->
                TheaterAmbientScene.CAFE
            sample.containsAny("夜风", "寒风", "晚风", "山风", "风吹", "wind", "breeze") ->
                TheaterAmbientScene.NIGHT_WIND
            sample.containsAny("书房", "书斋", "台灯", "灯下", "图书馆", "study", "library") ->
                TheaterAmbientScene.QUIET_STUDY
            sample.containsAny("温柔", "宁静", "星夜", "月光", "梦境", "quiet", "peaceful") ->
                TheaterAmbientScene.SOFT_TONE
            else -> null
        }
    }

    /** Maps each looping bed preset onto the existing low-CPU on-device StageSynth DSP layers. */
    fun toSynthScene(scene: TheaterAmbientScene): StageSoundScene = when (scene) {
        TheaterAmbientScene.OFF, TheaterAmbientScene.LOCAL_CUSTOM -> StageSoundScene()
        TheaterAmbientScene.LIGHT_RAIN -> StageSoundScene(
            layers = mapOf(StageSoundLayer.RAIN to 0.72f)
        )
        TheaterAmbientScene.NIGHT_WIND -> StageSoundScene(
            layers = mapOf(
                StageSoundLayer.WIND to 0.52f,
                StageSoundLayer.INSECTS to 0.14f
            )
        )
        TheaterAmbientScene.FIREPLACE -> StageSoundScene(
            layers = mapOf(StageSoundLayer.FIRE to 0.68f)
        )
        TheaterAmbientScene.CAFE -> StageSoundScene(
            layers = mapOf(
                StageSoundLayer.CITY to 0.42f,
                StageSoundLayer.RAIN to 0.14f
            )
        )
        TheaterAmbientScene.QUIET_STUDY -> StageSoundScene(
            layers = mapOf(
                StageSoundLayer.LEAVES to 0.10f,
                StageSoundLayer.WIND to 0.08f
            ),
            music = StageMusic.NOCTURNE
        )
        TheaterAmbientScene.SOFT_TONE -> StageSoundScene(
            music = StageMusic.TENDER
        )
    }

    fun isMusicDominant(scene: TheaterAmbientScene): Boolean =
        scene == TheaterAmbientScene.QUIET_STUDY || scene == TheaterAmbientScene.SOFT_TONE

    private fun String.containsAny(vararg keywords: String): Boolean = keywords.any(::contains)
}
