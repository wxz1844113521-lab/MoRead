package com.mozhi.reader.feature.illustrationv2.center

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.mozhi.reader.ui.theme.MoReadTheme
import com.mozhi.reader.R
import com.mozhi.reader.ai.director.DirectorModelType
import com.mozhi.reader.ai.director.DirectorPreset
import com.mozhi.reader.ai.lorebook.LoreEntry
import com.mozhi.reader.ai.lorebook.LoreScope
import com.mozhi.reader.ai.lorebook.SelectiveLogic
import com.mozhi.reader.ai.stpreset.StPresetDocument
import com.mozhi.reader.ai.stpreset.StPresetEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class IllustrationCenterLoreDialogsTest {
    @get:Rule val compose = createComposeRule()

    private val context: Application = ApplicationProvider.getApplicationContext()

    @Test fun loreDialogParsesFieldsAndBlocksInvalidOrEmptyContent() {
        var saved: LoreEntry? = null
        val entry = LoreEntry(id = "lore", content = "")
        compose.setContent {
            MaterialTheme {
                Surface {
                    LoreEntryDialog(
                        entry = entry,
                        isNew = true,
                        currentBookId = 7L,
                        busy = false,
                        error = null,
                        onDismiss = {},
                        onSave = { saved = it }
                    )
                }
            }
        }

        compose.onNodeWithTag("lore-save").assertIsNotEnabled()
        compose.onNodeWithTag("lore-field-title").performScrollTo().performTextReplacement(" Rain cloak ")
        compose.onNodeWithTag("lore-field-content").performScrollTo()
            .performTextReplacement(" black cloak in the rain ")
        compose.onNodeWithTag("lore-field-order").performScrollTo().performTextReplacement("not-a-number")
        compose.onNodeWithTag("lore-save").assertIsNotEnabled()
        compose.onNodeWithText(context.getString(R.string.visual_lore_order_invalid)).assertIsDisplayed()

        compose.onNodeWithTag("lore-scope-global").performScrollTo().performClick()
        compose.onNodeWithTag("lore-field-keys").performScrollTo()
            .performTextReplacement("rain, moon\ncloak")
        compose.onNodeWithTag("lore-field-secondary-keys").performScrollTo()
            .performTextReplacement("night，wind")
        compose.onNodeWithTag("lore-logic-NOT_ANY")
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag("lore-field-order").performScrollTo().performTextReplacement("12")
        compose.onNodeWithTag("lore-save").assertIsEnabled().performClick()

        val actual = checkNotNull(saved)
        assertEquals("Rain cloak", actual.title)
        assertEquals("black cloak in the rain", actual.content)
        assertEquals(LoreScope.GLOBAL, actual.scope)
        assertNull(actual.bookId)
        assertEquals(listOf("rain", "moon", "cloak"), actual.keys)
        assertEquals(listOf("night", "wind"), actual.secondaryKeys)
        assertEquals(SelectiveLogic.NOT_ANY, actual.selectiveLogic)
        assertEquals(12, actual.order)
    }

    @Test fun directorDialogValidatesNumbersAndSavesNormalizedValues() {
        var saved: DirectorPreset? = null
        val preset = DirectorPreset(
            id = "custom",
            name = "Draft",
            targetModelType = DirectorModelType.TAG,
            systemPrompt = "direct the scene",
            temperature = 0.7f,
            topP = 0.9f,
            maxTokens = 1024
        )
        compose.setContent {
            MoReadTheme {
                Surface {
                    DirectorPresetDialog(
                        preset = preset,
                        busy = false,
                        error = null,
                        onDismiss = {},
                        onSave = { saved = it }
                    )
                }
            }
        }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("director-preset-sheet").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("director-preset-sheet").assertIsDisplayed()
        compose.onNodeWithTag("director-field-temperature").performScrollTo()
        compose.onNodeWithText(context.getString(R.string.v134_director_field_temperature_label))
            .assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.director_preset_field_temperature))
            .assertDoesNotExist()
        compose.onNodeWithTag("director-field-top-p").performScrollTo()
        compose.onNodeWithText(context.getString(R.string.v134_director_field_top_p_label))
            .assertIsDisplayed()
        compose.onNodeWithTag("director-field-max-tokens").performScrollTo()
        compose.onNodeWithText(context.getString(R.string.v134_director_field_max_tokens_label))
            .assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.director_preset_field_top_p))
            .assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.director_preset_field_max_tokens))
            .assertDoesNotExist()

        compose.onNodeWithTag("director-field-temperature").performScrollTo()
            .performTextReplacement("3")
        compose.onNodeWithTag("director-preset-save").assertIsNotEnabled()
        compose.onNodeWithText(context.getString(R.string.director_preset_temperature_range))
            .assertIsDisplayed()

        compose.onNodeWithTag("director-field-name").performScrollTo()
            .performTextReplacement("  Cinematic tag director  ")
        compose.onNodeWithTag("director-type-NATURAL_LANGUAGE").performScrollTo().performClick()
        compose.onNodeWithTag("director-field-system").performScrollTo()
            .performTextReplacement("  direct the current excerpt  ")
        compose.onNodeWithTag("director-field-prefill").performScrollTo()
            .performTextReplacement("  A scene of ")
        compose.onNodeWithTag("director-field-temperature").performScrollTo()
            .performTextReplacement("1.2")
        compose.onNodeWithTag("director-field-top-p").performScrollTo()
            .performTextReplacement("0.8")
        compose.onNodeWithTag("director-field-max-tokens").performScrollTo()
            .performTextReplacement("512")
        compose.onNodeWithTag("director-field-quality").performScrollTo()
            .performTextReplacement("  best quality  ")
        compose.onNodeWithTag("director-field-negative").performScrollTo()
            .performTextReplacement("  blurry  ")
        compose.onNodeWithTag("director-preset-save").performScrollTo().assertIsEnabled().performClick()

        val actual = checkNotNull(saved)
        assertEquals("Cinematic tag director", actual.name)
        assertEquals(DirectorModelType.NATURAL_LANGUAGE, actual.targetModelType)
        assertEquals("direct the current excerpt", actual.systemPrompt)
        assertEquals("A scene of", actual.prefill)
        assertEquals(1.2f, actual.temperature!!)
        assertEquals(0.8f, actual.topP!!)
        assertEquals(512, actual.maxTokens)
        assertEquals("best quality", actual.qualityPrefix)
        assertEquals("blurry", actual.negativePrompt)
        assertEquals("custom", actual.id)
    }

    @Test fun stImportReviewDialogShowsRecognizedRouteAndConfirms() {
        var confirmed = false
        val document = StPresetDocument(
            id = "st-review-fixture",
            name = "合成多图模板",
            entries = listOf(
                StPresetEntry("sys", "系统", "system", true, "输出 <images></images>", 0),
                StPresetEntry("usr", "正文", "user", true, "{{正文}}", 1)
            )
        )
        compose.setContent {
            MaterialTheme {
                Surface {
                    StPresetImportReviewDialog(
                        document = document,
                        busy = false,
                        error = null,
                        onDismiss = {},
                        onConfirm = { confirmed = true }
                    )
                }
            }
        }
        compose.onNodeWithTag("st-import-review-route").assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.st_import_route_multi_title)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.st_import_review_name, "合成多图模板")).assertIsDisplayed()
        compose.onNodeWithText(
            context.getString(R.string.st_import_review_entries, 2, 2)
        ).assertIsDisplayed()
        compose.onNodeWithTag("st-import-review-confirm").performClick()
        assertTrue(confirmed)
    }

    @Test fun stPresetPreviewDialogShowsRenderedMessagesAndWarnings() {
        val unknownDirective = "{@custom::abc@}"
        val document = StPresetDocument(
            id = "st-preview-fixture",
            name = "合成预览预设",
            entries = listOf(
                StPresetEntry("s", "设定", "system", true, "设定：{{世界书触发}}", 0),
                StPresetEntry("u", "正文", "user", true, "{{正文}} $unknownDirective", 1)
            )
        )
        compose.setContent {
            MaterialTheme {
                Surface {
                    StPresetPreviewDialog(document = document, onDismiss = {})
                }
            }
        }
        compose.onNodeWithText(context.getString(R.string.st_editor_preview_title)).assertIsDisplayed()
        val worldbook = context.getString(R.string.st_editor_preview_worldbook)
        val bodyPreview = context.getString(R.string.st_editor_preview_body)
        val sentChars = "设定：$worldbook".length + "$bodyPreview $unknownDirective".length
        val skipSummary = context.getString(R.string.st_trigger_preview_skip_summary, 0, 0)
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(skipSummary).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(
            context.getString(R.string.v132_st_preview_merged_stats, 2, 2, sentChars, (sentChars + 1) / 2)
        ).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.st_trigger_preview_skip_summary, 0, 0))
            .assertIsDisplayed()
        val warningTitle = context.getString(R.string.st_editor_preview_warnings)
        compose.onNodeWithText(warningTitle).assertIsDisplayed()
        compose.onNodeWithText("未知指令「$unknownDirective」已保留原文").assertIsDisplayed()
    }

    @Test @Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN")
    fun stPresetPreviewShowsThreeStatesMatchedBadgeAndCollapsibleSkipped() {
        val document = StPresetDocument(
            id = "st-preview-trigger", name = "条件触发预览",
            entries = listOf(
                StPresetEntry("on", "命中条目", "system", true, "{{世界书触发}}", 0,
                    triggerMode = "keyword", triggerWords = listOf("预览")),
                StPresetEntry("off", "停用条目", "system", false, "停用内容", 1),
                StPresetEntry("miss", "雨夜条目", "system", true, "不应显示", 2,
                    triggerMode = "keyword", triggerWords = listOf("雨夜", "不存在词"))
            )
        )
        compose.setContent {
            MaterialTheme { Surface { StPresetPreviewDialog(document = document, onDismiss = {}) } }
        }
        val worldbook = context.getString(R.string.st_editor_preview_worldbook)
        val statsText = context.getString(
            R.string.v132_st_preview_merged_stats,
            1, 1, worldbook.length, (worldbook.length + 1) / 2
        )
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(statsText).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(statsText).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.st_trigger_preview_skip_summary, 1, 1))
            .assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.st_trigger_preview_matched_label, "预览"))
            .assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.st_trigger_preview_skipped_condition_section, 1))
            .assertIsDisplayed()
        compose.onNodeWithText("雨夜条目").assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.st_editor_preview_warnings)).assertDoesNotExist()
        compose.onNodeWithTag("st-preview-skipped-toggle").performClick()
        compose.onNodeWithText("雨夜条目").assertIsDisplayed()
        compose.onNodeWithText(
            context.getString(R.string.st_trigger_preview_skipped_trigger_words, "雨夜、不存在词")
        ).assertIsDisplayed()
    }

    @Test fun stDirectorCardOffersOneTapDisableOnlyWhilePresetIsActive() {
        var disabled = false
        val document = StPresetDocument(
            id = "st-long",
            name = "超长名称的整章多图模板用于验证两行不截断",
            entries = listOf(StPresetEntry("sys", "系统", "system", true, "输出图片", 0))
        )
        var activeId by mutableStateOf<String?>("st-long")
        compose.setContent {
            MoReadTheme {
                Surface {
                    StDirectorPresetCard(
                        presets = listOf(document),
                        activeId = activeId,
                        busy = false,
                        onRun = {},
                        onManage = {},
                        onDisable = {
                            disabled = true
                            activeId = null
                        }
                    )
                }
            }
        }
        compose.onNodeWithTag("st-director-active-name").assertIsDisplayed()
        compose.onNodeWithTag("st-director-run").assertIsDisplayed()
        compose.onNodeWithTag("st-director-disable").assertIsDisplayed().performClick()
        assertTrue(disabled)
        compose.onNodeWithTag("st-director-disable").assertDoesNotExist()
        compose.onNodeWithTag("st-director-run").assertIsNotEnabled()
    }

    @Test fun cleanPreviewStripsCommentMarkersAndSeparatorLines() {
        val raw = "//* ===================================================== *// 【通用配置中心】核心控制区（方便直接套用与修改） */\n-----*\n//* 提示：修改以下变量 */\n<context>真实内容</context>"
        val preview = cleanPreview(raw)
        assertEquals("【通用配置中心】核心控制区（方便直接套用与修改） 提示：修改以下变量 真实内容", preview)
    }
}
