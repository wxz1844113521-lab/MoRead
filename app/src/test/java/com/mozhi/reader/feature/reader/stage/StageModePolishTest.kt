package com.mozhi.reader.feature.reader.stage

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.mozhi.reader.ai.knowledge.BookCharacter
import com.mozhi.reader.ai.knowledge.CharacterDossier
import com.mozhi.reader.ai.media.LookSpec
import com.mozhi.reader.core.database.entity.AudiobookRoleEntity
import com.mozhi.reader.core.datastore.ReaderTheme
import com.mozhi.reader.core.datastore.StageSettings
import com.mozhi.reader.core.datastore.StagePaperTexture
import com.mozhi.reader.core.datastore.StageTextReveal
import com.mozhi.reader.core.datastore.StageTheme
import com.mozhi.reader.core.datastore.StageWeather
import com.mozhi.reader.core.stage.BeatKind
import com.mozhi.reader.core.stage.SourceRange
import com.mozhi.reader.core.stage.StageSource
import com.mozhi.reader.core.stage.StageBeat
import com.mozhi.reader.core.stage.StageSpeaker
import com.mozhi.reader.feature.reader.SelectionMediaUiState
import com.mozhi.reader.feature.reader.readerPalette
import com.mozhi.reader.ui.theme.AppearanceSettings
import com.mozhi.reader.ui.theme.MoReadTheme
import com.mozhi.reader.ui.theme.ThemeMode
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 演出模式改动回归：角色名牌长按编辑、未识别先关联、生图弹层沿用演出配色。
 * 同时渲染真实 Compose 截图，便于人工核对（非概念图）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w412dp-h892dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StageModePolishTest {
    @get:Rule val compose = createComposeRule()

    private val people = listOf(
        BookCharacter("林玄言", emptyList(), sourceName = "lin"),
        BookCharacter("裴语涵", emptyList(), sourceName = "pei"),
        BookCharacter("俞小塘", emptyList(), sourceName = "yu", manualAliases = listOf("小塘", "小糖"))
    )

    @Test
    fun characterLookupMatchesIdentityNameAndUniqueAlias() {
        assertEquals("lin", stageCharacterFor("lin", people)?.identity)
        assertEquals("lin", stageCharacterFor("林玄言", people)?.identity)
        assertEquals("yu", stageCharacterFor("小塘", people)?.identity)
    }

    @Test
    fun ambiguousAliasAndUnknownLabelDoNotGuess() {
        val dup = people + BookCharacter("另一人", emptyList(), sourceName = "other", manualAliases = listOf("小塘"))
        assertNull(stageCharacterFor("小塘", dup))
        assertNull(stageCharacterFor("？？？", people))
    }

    @Test
    fun unknownLabelOffersLinkOrCreateThenSavesStageLabelAsAlias() {
        var saved: List<String?>? = null
        compose.setContent {
            MoReadTheme(AppearanceSettings(themeMode = ThemeMode.LIGHT)) {
                StageCharacterEditor("路人甲", people, {}, { identity, name, description, alias ->
                    saved = listOf(identity, name, description, alias)
                })
            }
        }
        compose.onNodeWithText("为“路人甲”选择人物").assertIsDisplayed()
        compose.onNodeWithText("新建人物").assertIsDisplayed()
        compose.onNodeWithText("裴语涵").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("保存人物").performClick()
        compose.waitForIdle()
        assertEquals(listOf("pei", "裴语涵", "", "路人甲"), saved)
    }

    @Test
    fun createPrefillsStageLabelAndDoesNotForceAlias() {
        var saved: List<String?>? = null
        compose.setContent {
            MoReadTheme(AppearanceSettings(themeMode = ThemeMode.LIGHT)) {
                StageCharacterEditor("路人甲", people, {}, { identity, name, description, alias ->
                    saved = listOf(identity, name, description, alias)
                })
            }
        }
        compose.onNodeWithText("新建人物").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("stage-character-name").assertTextContains("路人甲")
        compose.onNodeWithText("保存人物").performClick()
        compose.waitForIdle()
        assertEquals(listOf(null, "路人甲", "", null), saved)
    }

    @Test
    fun nameTagLongPressEditsAndTapAdvances() {
        var edits = 0
        var advances = 0
        compose.setContent {
            MoReadTheme(AppearanceSettings(themeMode = ThemeMode.DARK)) {
                CompositionLocalProvider(LocalStageCharacterEdit provides { edits++ }) {
                    StageNameTag(
                        speaker = StageSpeaker("林玄言", 1f, StageSource.RULE),
                        knownName = true,
                        palette = stagePalette(StageTheme.THEATER, readerPalette(ReaderTheme.DARK, true)),
                        fonts = StageFonts(FontFamily.Default),
                        stamp = false,
                        onTap = { advances++ }
                    )
                }
            }
        }
        compose.onNodeWithTag("stage-character-林玄言").performTouchInput { click() }
        compose.waitForIdle()
        assertEquals(0, edits)
        assertEquals(1, advances)
        compose.onNodeWithTag("stage-character-林玄言").performTouchInput { longClick() }
        compose.waitForIdle()
        assertEquals(1, edits)
        assertEquals(1, advances)
        screenshot("name-tag")
    }

    @Test
    fun theaterImageSheetUsesStageInkOnOpaqueSlip() {
        compose.setContent {
            MoReadTheme(AppearanceSettings(themeMode = ThemeMode.LIGHT)) {
                StageImageSheet(
                    state = SelectionMediaUiState(isImageWorking = true, imagePrompt = "白衣银带的女子坐在轮椅上"),
                    palette = stagePalette(StageTheme.THEATER, readerPalette(ReaderTheme.LIGHT, false)),
                    fonts = StageFonts(FontFamily.Default),
                    onReroll = { _, _, _, _ -> },
                    onDismiss = {}
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("这一屏的画").assertIsDisplayed()
        compose.onNodeWithText("收起").assertIsDisplayed()
        screenshot("image-sheet-theater")
    }

    @Test
    fun speakButtonSitsCompactBesideDialogueText() {
        compose.setContent {
            MoReadTheme(AppearanceSettings(themeMode = ThemeMode.DARK)) {
                androidx.compose.foundation.layout.Row(
                    Modifier.padding(16.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
                    androidx.compose.material3.Text(
                        "她抬手示意，声音压得很低。",
                        color = stagePalette(StageTheme.THEATER, readerPalette(ReaderTheme.DARK, true)).ink
                    )
                    StageSpeakButton(false, stagePalette(StageTheme.THEATER, readerPalette(ReaderTheme.DARK, true)), {})
                }
            }
        }
        compose.waitForIdle()
        screenshot("speak-button")
    }

    @Test
    fun characterEditingStaysInTheaterBottomSheetAndKeepsStageContext() {
        compose.setContent {
            MoReadTheme(AppearanceSettings(themeMode = ThemeMode.LIGHT)) {
                StageCharacterEditor("林玄言", people.map { person ->
                    if (person.identity == "lin") person.copy(manualAliases = listOf("叶临渊", "小师弟"),
                        dossier = CharacterDossier(tagline = "五百年闭关归来的剑道宗师", gender = "男", age = "少年（修道五百年）",
                            identity = "寒宫剑宗弟子", bio = "以少年之身重入师门，隐去过往身份，重新认识身边的人。")) else person
                }, {}, { _, _, _, _ -> })
            }
        }
        compose.onNodeWithText("编辑书中人物").assertIsDisplayed()
        compose.onNodeWithText("演出称呼：林玄言").assertIsDisplayed()
        compose.onNodeWithText("林玄言").assertIsDisplayed()
        compose.onNodeWithText("编辑资料").assertIsDisplayed()
        compose.onNodeWithText("以少年之身重入师门，隐去过往身份，重新认识身边的人。").assertIsDisplayed()
        screenshot("character-editor-theater-sheet")
    }

    @Test
    fun lookUsesSelectedCharacterAndCurrentChapterAndOpensExistingManager() {
        var opened: String? = null
        compose.setContent {
            MoReadTheme(AppearanceSettings(themeMode = ThemeMode.DARK)) {
                StageCharacterEditor("林玄言", people, {}, { _, _, _, _ -> }, chapterIndex = 2,
                    looks = listOf(LookSpec("old", "lin", "青衫", natural = "少年，青色长衫"),
                        LookSpec("future", "lin", "白衣", sinceChapter = 8, natural = "未来装束"),
                        LookSpec("other", "pei", "另一人物")), onOpenLook = { opened = it })
            }
        }
        compose.onNodeWithText("外貌").performClick()
        compose.onNodeWithText("青衫").assertIsDisplayed()
        screenshot("character-look-sheet")
        compose.onNodeWithText("打开外貌管理").performClick()
        assertEquals("lin", opened)
    }

    @Test
    fun voiceBindsStableIdentityAndUsesExistingRoleManagement() {
        var bound: Pair<String, Long?>? = null
        var managed: String? = null
        compose.setContent {
            MoReadTheme(AppearanceSettings(themeMode = ThemeMode.DARK)) {
                StageCharacterEditor("林玄言", people, {}, { _, _, _, _ -> },
                    roles = listOf(AudiobookRoleEntity(id = 7, bookId = 1, name = "林玄言", kind = "CHARACTER", voiceId = "test-voice")),
                    onBindRole = { key, id -> bound = key to id },
                    onOpenAudiobookRoles = { key, _ -> managed = key })
            }
        }
        compose.onNodeWithText("声音").performClick()
        screenshot("character-voice-sheet")
        compose.onNodeWithText("绑定 林玄言 · test-voice").performClick()
        compose.waitForIdle()
        assertEquals("lin" to 7L, bound)
        compose.onNodeWithText("管理有声书角色与音色").performClick()
        assertEquals("lin", managed)
    }

    @Test
    fun realDialogueBalloonsKeepReadableSpeakControlsOnBothSides() {
        compose.setContent {
            MoReadTheme(AppearanceSettings(themeMode = ThemeMode.DARK)) {
                val palette = stagePalette(StageTheme.THEATER, readerPalette(ReaderTheme.DARK, true))
                Column(Modifier.fillMaxSize().background(palette.background).padding(18.dp),
                    verticalArrangement = Arrangement.Center) {
                    listOf(StageSide.LEFT, StageSide.RIGHT).forEachIndexed { index, side ->
                        StageBalloon(
                            beat = StageBeat(BeatKind.DIALOGUE, if (index == 0) "师父，你先松手，想必是宗门遭贼了。师父最好设立一个剑阵严加守卫。" else "师弟，其实你可以修行的对吧？", SourceRange(0, 1),
                                speaker = StageSpeaker(if (index == 0) "林玄言" else "赵念", 1f, StageSource.RULE)),
                            presentation = null, side = side, showName = true, showAsides = false,
                            animate = false, clock = null, reveal = StageTextReveal.NONE, palette = palette,
                            fonts = StageFonts(FontFamily.Default), names = emptySet(), fontScale = 1f,
                            reduceMotion = true, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            onSpeak = {}
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("林玄言").assertIsDisplayed()
        compose.onNodeWithText("赵念").assertIsDisplayed()
        screenshot("theater-dialogue-balloons")
    }

    @Test
    fun rainBackdropStaysBehindReadableTheaterDialogue() {
        // Weather intentionally animates forever in the app; freeze the Compose clock for a stable render.
        compose.mainClock.autoAdvance = false
        compose.setContent {
            MoReadTheme(AppearanceSettings(themeMode = ThemeMode.DARK)) {
                val palette = stagePalette(StageTheme.THEATER, readerPalette(ReaderTheme.DARK, true))
                Box(Modifier.fillMaxSize()) {
                    StageBackdrop(
                        settings = StageSettings(
                            theme = StageTheme.THEATER,
                            weather = StageWeather.RAIN,
                            weatherDensity = 0.38f,
                            scenery = false,
                            texture = StagePaperTexture.NONE,
                            moodTint = false
                        ),
                        palette = palette,
                        imagePath = null,
                        scene = null,
                        era = null,
                        seed = 13,
                        weather = StageWeatherKind.RAIN,
                        animate = false
                    )
                    Column(
                        Modifier.fillMaxSize().padding(18.dp),
                        verticalArrangement = Arrangement.Center
                    ) {
                        StageBalloon(
                            beat = StageBeat(
                                BeatKind.DIALOGUE,
                                "林玄言望向窗外的雨幕，随后转身对赵念说：师弟，雨势渐渐小了，我们继续赶路。",
                                SourceRange(0, 1),
                                speaker = StageSpeaker("林玄言", 1f, StageSource.RULE)
                            ),
                            presentation = null,
                            side = StageSide.LEFT,
                            showName = true,
                            showAsides = false,
                            animate = false,
                            clock = null,
                            reveal = StageTextReveal.NONE,
                            palette = palette,
                            fonts = StageFonts(FontFamily.Default),
                            names = emptySet(),
                            fontScale = 1f,
                            reduceMotion = true,
                            modifier = Modifier.fillMaxWidth(),
                            onSpeak = {}
                        )
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(80)
        compose.waitForIdle()
        compose.onNodeWithText("林玄言").assertIsDisplayed()
        screenshot("rainy-theater-dialogue")
    }

    private fun screenshot(name: String) = compose.runOnIdle {
        val view = WindowInspector.getGlobalWindowViews().last { it.isShown && it.width > 0 }
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val file = File("build/outputs/stage-mode/$name.png")
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
}
