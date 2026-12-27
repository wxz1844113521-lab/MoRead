package com.mozhi.reader.ai.stpreset

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StPresetQuickControlRefinementTest {

    private fun entry(id: String, name: String, enabled: Boolean, content: String = "body") =
        StPresetEntry(identifier = id, name = name, role = "system", enabled = enabled, content = content)

    @Test
    fun gpt26BracketBarMutexGroupsAreRecognizedWithCleanGroupAndOptionNames() {
        val doc = StPresetDocument(
            id = "gpt26-sample",
            name = "GPT 2.6 风格模板",
            entries = listOf(
                entry("g1", "[#02·互斥4选1｜电影二次元] 画面基调：剧场版动漫电影质感（含光影说明）", true),
                entry("g2", "[#02·互斥4选1｜轻小说插画] 画面基调：轻小说精致彩页质感", false),
                entry("g3", "[#02·互斥4选1｜水墨国风] 画面基调：宣纸淡彩水墨留白", false),
                entry("g4", "[#02·互斥4选1｜赛博霓虹] 画面基调：高对比夜景霓虹", false),
                entry("a1", "【勿动】## 条目七 [#03·互斥3选1｜角色情绪] 审美重心：角色情绪特写（含ToolCall说明）", false),
                entry("a2", "【勿动】## 条目七 [#03·互斥3选1｜场景氛围] 审美重心：环境氛围与光影构图", true),
                entry("a3", "【勿动】## 条目七 [#03·互斥3选1｜动作张力] 审美重心：动态透视与招式冲击", false)
            )
        )

        val summary = StPresetQuickControlAnalyzer.analyze(doc)
        assertTrue(summary.hasQuickControls)
        assertEquals(2, summary.mutexGroups.size)

        val tone = summary.mutexGroups.firstOrNull { it.label == "画面基调" }
        assertNotNull("应正确识别「画面基调」4选1互斥组", tone)
        assertEquals(listOf("电影二次元", "轻小说插画", "水墨国风", "赛博霓虹"), tone!!.options.map { it.label })
        assertEquals("电影二次元", tone.selectedOption?.label)

        val focus = summary.mutexGroups.firstOrNull { it.label == "审美重心" }
        assertNotNull("应清洗【勿动】与 ## 条目七 并识别「审美重心」", focus)
        assertEquals(listOf("角色情绪", "场景氛围", "动作张力"), focus!!.options.map { it.label })
        assertEquals("场景氛围", focus.selectedOption?.label)

        // 切换「画面基调」为「轻小说插画」
        val lightOpt = tone.options.first { it.label == "轻小说插画" }
        val switched = StPresetQuickControlApplier.selectMutexOption(doc, tone.id, lightOpt.id)
        val byId = switched.entries.associateBy { it.identifier }
        assertFalse(byId["g1"]!!.enabled)
        assertTrue(byId["g2"]!!.enabled)
        assertFalse(byId["g3"]!!.enabled)
        assertFalse(byId["g4"]!!.enabled)
    }

    @Test
    fun priCrossGateMatrixConvergesWithoutPureSlotIdsOrDuplicateOptionsAndReconcilesOnSwitch() {
        val longNoiseDesc = "15种漫画切法与载体专规（改单格通用构图须同步改槽位42）"
        val doc = StPresetDocument(
            id = "pri-dual-24",
            name = "pri双核全体验24",
            entries = listOf(
                entry(
                    "params",
                    "[#01·参数面板]",
                    true,
                    listOf(
                        "{@setvar::默认单章张数::2@}",
                        "{@setvar::气泡开关::开@}",
                        "{@setvar::彩蛋开关::关@}"
                    ).joinToString("\n")
                ),
                // 纯引擎槽 #05
                entry("zhjgate__engine_single__05", "[#05·互斥2选1｜引擎：单格] 单格通用总纲", true),
                entry("zhjgate__engine_multi__05", "[#05·互斥2选1｜引擎：多格] 多格分镜总纲", false),
                // 交叉槽 #06（引擎 × 彩蛋）
                entry("zhjgate__s_egg_on__06", "【勿动】[#06] 单格彩蛋开（含ToolCall）", false),
                entry("zhjgate__s_egg_off__06", "【勿动】[#06] 单格彩蛋关（含ToolCall）", true),
                entry("zhjgate__m_egg_on__06", "【勿动】[#06] 多格彩蛋开（含ToolCall）", false),
                entry("zhjgate__m_egg_off__06", "【勿动】[#06] 多格彩蛋关（含ToolCall）", false),
                // 交叉槽 #42（引擎 × 模式 × 气泡），故意给相同长标题验证防重名
                entry("zhjgate__smode_rot_bub_on__42", "[#42] $longNoiseDesc", true),
                entry("zhjgate__smode_rot_bub_off__42", "[#42] $longNoiseDesc", false),
                entry("zhjgate__smode_cg_bub_on__42", "[#42] $longNoiseDesc", false),
                entry("zhjgate__smode_cg_bub_off__42", "[#42] $longNoiseDesc", false),
                entry("zhjgate__mmode_rot_bub_on__42", "[#42] $longNoiseDesc", false),
                entry("zhjgate__mmode_rot_bub_off__42", "[#42] $longNoiseDesc", false)
            )
        )

        val summary = StPresetQuickControlAnalyzer.analyze(doc)
        // 绝不出现纯编号 #06 / #42，也不拆出重复的 s / m / smode / mmode 残行
        assertTrue(summary.mutexGroups.none { it.label.matches(Regex("^#?\\d+$")) })
        assertEquals(
            setOf("gate:zhjgate:engine", "gate:zhjgate:mode", "gate:zhjgate:bubble", "gate:zhjgate:egg"),
            summary.mutexGroups.map { it.id }.toSet()
        )
        // 所有组都不处于「未启用」空态
        assertTrue(summary.mutexGroups.all { it.selectedOption != null })

        // 模式滚轮选项无重名且具备可读中文短名
        val modeGroup = summary.mutexGroups.first { it.id == "gate:zhjgate:mode" }
        val modeLabels = modeGroup.options.map { it.label }
        assertEquals(modeLabels.distinct().size, modeLabels.size)
        assertTrue(modeLabels.containsAll(listOf("单格·轮换", "单格·纯插图", "多格·轮换")))
        assertEquals("单格·轮换", modeGroup.selectedOption?.label)

        // 1. 切换引擎为「多格」-> 自动切开 m_egg_off__06 + mmode_rot_bub_on__42，关掉其余所有交叉槽
        val engineGroup = summary.mutexGroups.first { it.id == "gate:zhjgate:engine" }
        val multiOpt = engineGroup.options.first { it.label == "多格" }
        val afterMulti = StPresetQuickControlApplier.selectMutexOption(doc, engineGroup.id, multiOpt.id)
        val map1 = afterMulti.entries.associateBy { it.identifier }
        assertTrue(map1["zhjgate__engine_multi__05"]!!.enabled)
        assertFalse(map1["zhjgate__engine_single__05"]!!.enabled)
        assertTrue(map1["zhjgate__m_egg_off__06"]!!.enabled)
        assertFalse(map1["zhjgate__s_egg_off__06"]!!.enabled)
        assertTrue(map1["zhjgate__mmode_rot_bub_on__42"]!!.enabled)
        assertFalse(map1["zhjgate__smode_rot_bub_on__42"]!!.enabled)

        // 2. 在多格下打开「彩蛋开关」-> 仅开启 m_egg_on__06，关闭 m_egg_off__06
        val afterEggOn = StPresetQuickControlApplier.toggleVariable(afterMulti, "彩蛋开关", checked = true)
        val map2 = afterEggOn.entries.associateBy { it.identifier }
        assertTrue(map2["zhjgate__m_egg_on__06"]!!.enabled)
        assertFalse(map2["zhjgate__m_egg_off__06"]!!.enabled)
        assertFalse(map2["zhjgate__s_egg_on__06"]!!.enabled)

        // 3. 在多格+彩蛋开下切换模式为「单格·纯插图」-> 自动联动引擎回单格、打开 s_egg_on__06 + smode_cg_bub_on__42
        val afterSummary = StPresetQuickControlAnalyzer.analyze(afterEggOn)
        val cgOpt = afterSummary.mutexGroups.first { it.id == "gate:zhjgate:mode" }.options.first { it.label == "单格·纯插图" }
        val afterCg = StPresetQuickControlApplier.selectMutexOption(afterEggOn, "gate:zhjgate:mode", cgOpt.id)
        val map3 = afterCg.entries.associateBy { it.identifier }
        assertTrue(map3["zhjgate__engine_single__05"]!!.enabled)
        assertTrue(map3["zhjgate__s_egg_on__06"]!!.enabled)
        assertFalse(map3["zhjgate__m_egg_on__06"]!!.enabled)
        assertTrue(map3["zhjgate__smode_cg_bub_on__42"]!!.enabled)
        assertFalse(map3["zhjgate__mmode_rot_bub_on__42"]!!.enabled)
    }

    @Test
    fun filtersTechnicalAndEmptyVariablesIntoAdvancedAndExtractsCommentSlashChoices() {
        val doc = StPresetDocument(
            id = "vars-sample",
            name = "变量分流与注释枚举样本",
            entries = listOf(
                entry(
                    "panel",
                    "[#01·参数面板]",
                    true,
                    listOf(
                        "//* 拍立得三档款式状态（轻小表情[现款默认] / 浓Emo贴纸 / 纯净无字） *//",
                        "{@setvar::拍立得风味档位::轻小表情@}",
                        "{@setvar::服装演出模式::自动@} {{// 可选（自动[默认] / 强制日常 / 锁定礼服） }}",
                        "{@setvar::默认画幅比例::竖屏@} //* （竖屏 / 横屏 / 方形） *//",
                        "{@setvar::payload_tag::image_block@}",
                        "{@setvar::hidden_tag::cot@}",
                        "{@setvar::think_tag::thought@}",
                        "{@setvar::ide_workspace::/tmp/work@}",
                        "{@setvar::ide_compiler_cmd::run@}",
                        "{@setvar::cot_egg_line::none@}",
                        "{@setvar::配额后缀英文长::, detailed@}",
                        "{@setvar::配额括号英文::(max 2)@}",
                        "{@setvar::彩蛋后缀英文短后::, bonus@}",
                        "{@setvar::空占位变量::@}"
                    ).joinToString("\n")
                ),
                entry(
                    "internal-helper",
                    "【勿动】内部拼接辅助",
                    true,
                    "{@setvar::辅助尾巴::, cinematic_lighting@}"
                )
            )
        )

        val summary = StPresetQuickControlAnalyzer.analyze(doc)
        val quickChoiceKeys = summary.choiceVars.map { it.key }.toSet()
        val advancedKeys = summary.advancedVars.map { it.key }.toSet()

        assertEquals(setOf("拍立得风味档位", "服装演出模式", "默认画幅比例"), quickChoiceKeys)
        assertTrue(
            advancedKeys.containsAll(
                listOf(
                    "payload_tag", "hidden_tag", "think_tag", "ide_workspace", "ide_compiler_cmd", "cot_egg_line",
                    "配额后缀英文长", "配额括号英文", "彩蛋后缀英文短后", "空占位变量", "辅助尾巴"
                )
            )
        )

        val polaroid = summary.choiceVars.first { it.key == "拍立得风味档位" }
        assertEquals(listOf("轻小表情", "浓Emo贴纸", "纯净无字"), polaroid.choiceOptions)

        val outfit = summary.choiceVars.first { it.key == "服装演出模式" }
        assertEquals(listOf("自动", "强制日常", "锁定礼服"), outfit.choiceOptions)

        val ratio = summary.choiceVars.first { it.key == "默认画幅比例" }
        assertEquals(listOf("竖屏", "横屏", "方形"), ratio.choiceOptions)
    }
}
