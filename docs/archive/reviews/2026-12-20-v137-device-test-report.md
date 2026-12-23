# MoRead v1.34～v1.37 真机验收测试报告

- **验收日期**：2026-12-20
- **代码基线**：`develop` @ `fda9785`（涵盖 v1.34～v1.37 全部增量）
- **验收模式**：零付费真机 UI / 交互验收 + 历史 API 调用日志核验 + logcat 稳定性检查（未修改源码、未卸载或清除数据、未执行 git commit/push）
- **证据目录**：`app\build\outputs\device-test\20261220-v137-verify\`

---

## 一、设备与目标包信息

| 项目 | 信息 |
| --- | --- |
| 设备序列号 | `6e2aaa98` |
| 设备型号 / 厂商 | Xiaomi `25102RKBEC` (`product:myron`) |
| 系统版本 | Android 17 (API 37) |
| 分辨率 / 密度 | `1200x2608` / `480 dpi` |
| 包名 / 版本 | `com.mozhi.reader` · `versionName=1.29.0` / `versionCode=126` (`minSdk=26`, `targetSdk=37`) |
| 安装时间 | `firstInstallTime=2026-12-04 08:03:34`；`lastUpdateTime=2026-12-20 18:23:17` |
| APK 路径 | `app\build\outputs\apk\performance\app-performance.apk` |
| APK 构建时间 / 大小 | `2026-12-20 17:57:35` / `29,287,123` 字节 |
| APK SHA-256 | `55CA2DF36F4F3F0D6D7C65C6C62514A7025067EA42A3F0A655F3CBFF5178CBF2`（与目标值完全一致） |

---

## 二、逐项验收结论表（v1.34 ～ v1.37）

| 序号 | 验收项 | 结论 | 证据截图 / 说明 |
| --- | --- | --- | --- |
| 1 | 启动与基础数据完整（清空 logcat 后冷启动，书架/进度/角色/插图完好） | **PASS** | `01_launch_bookshelf.png`（9 本书，正在阅读《【窃天】》第 6/18 章 8%）；`08_center_gallery_tab.png`（1 张正式插图完好）；`09_center_character_tab.png`（15 个角色 + 6 条待确认建议完好） |
| 2.1 | v1.34 阅读器顶部状态/进度条避挖孔靠右表现（1A） | **PASS** | `03_reader_immersive.png`：纯阅读态顶部章标题清晰落在居中挖孔下方，无遮挡；底部左显示 `28 / 122 页`，右显示 `7.8% · 20:19` 与电池图标 |
| 2.2 | v1.34 柔雾玻璃伴读悬浮球（2A）贴边与展开表现 | **PASS（附 P2 观察）** | `03_reader_immersive.png`（贴边柔雾玻璃气泡）；`04_assistant_companion.png`（轻点后展开为深色「阅」圆球）；`04c_orb_state.png`（数秒后自动缩回贴边态）。**注**：展开成「阅」球后，单次轻点未直接弹出伴读面板（见 P2-1） |
| 2.3 | v1.34 生图中心精简为 3-Tab（创作 / 图库 / 角色）及「伴读 ↔ 生图」分栏切换 | **PASS（部分 SKIP）** | `06_illustration_center.png`、`08_center_gallery_tab.png`、`09_center_character_tab.png`：确认智绘中心为 3-Tab（创作 / 图库 / 角色）并去除旧冗余分区。因伴读面板未从悬浮球展开，「伴读 ↔ 生图」分栏原地切换未在真机点测，记 **SKIP** |
| 3.1 | v1.34 全局纸墨风「生图设置」双入口（设置首页 & 本书设置抽屉） | **PASS** | `18_settings_home.png` → `18b_global_from_settings.png`（设置首页入口）；`10_book_settings_sheet.png` → `13_global_image_settings.png`（本书设置抽屉入口），均进入统一原生纸墨风页面 |
| 3.2 | v1.34 设定集外移承接、导演预设编辑改抽屉、ST 一键停用开关 | **PASS** | `16_global_lore.png`（全局视觉设定集独立页面承接）；`15c_director_edit_drawer.png`（导演预设编辑改为 `ModalBottomSheet` 底部抽屉）；`15_director_presets_st.png`（ST 卡片提供「管理预设」与「停用」按钮） |
| 4.1 | v1.35+v1.36 本书设置抽屉「本书视觉设定管理」入口及列表 | **PASS** | `10_book_settings_sheet.png`（显示 `启用 0 / 共 0 条 · 仅本书生效`）；`11_book_lore_sheet.png`（列表/筛选/搜索/新增本书设定/导入世界书入口齐全） |
| 4.2 | v1.36 世界书导入弹窗锁作用域为 `BOOK`（仅预览，不保存覆盖） | **PASS** | `12d_import_preview_scope.png`：从本书视觉设定选择 `st_worldbook_test.json` 进入「预览世界书导入」，弹窗**已隐藏全局/本书作用域切换器**，锁定为当前书籍作用域，宏警告与超长条目提示正常；已点击取消，未保存覆盖 |
| 5 | v1.35+v1.36 伴读「画这一幕」原地联动（Bug #3 / #4 / #7） | **SKIP** | 本轮通过底部工具栏「生图」→「智绘中心 ›」可正常进入当前章《【窃天】》第 6 章（`05_assistant_from_toolbar.png` → `06_illustration_center.png`）。因点击「阅」球后未弹出伴读面板（见 P2-1），未实操伴读「画这一幕」与重入切分栏路径，故该子项保守记为 **SKIP**，待排查 P2-1 后补测 |
| 6.1 | v1.36 嵌入镜头详情无双顶栏、无顶部异常留白（Bug #5） | **PASS** | `07_shot_detail.png`、`07b_shot_detail_scrolled.png`：仅显示单个顶栏 `← 镜头 1 / 原文位置 12351–12352`，无双顶栏、无顶部异常留白 |
| 6.2 | v1.36 提示词编辑弹窗及校验交互（Bug #1） | **SKIP** | 当前会话内唯一的镜头 1 为未分析空草稿（最终正向/负向/配方指纹均为空，`07b_shot_detail_scrolled.png`），为遵守零付费与不破坏正式插图原则，未对空镜头重新发起 LLM 分析，故未触发多角色 ST 提示词编辑弹窗 |
| 7.1 | v1.37 画风预设、导演预设（「跟随生图模型」/ 内置 / ST）展示与预览 | **PASS** | `14_style_presets.png`（4 套画风预设，「日系动漫厚涂」含画师权重串）；`15_director_presets_st.png`（「跟随生图模型」开关、内置 `Tag 词组风格` / `自然语言长句风格`、自定义精简版、蒸馏版及 ST 模板状态展示完整） |
| 7.2 | v1.37 「API 调用日志」页标记与展示核验 | **PASS** | `21_api_call_logs.png`：清晰展示 `对话/分析` 与 `生图` 分类标签、HTTP 状态码（200/404/500/502/网络失败）、耗时、请求体大小与时间戳；支持点击展开请求预览与错误信息（`21b_api_log_chat_detail.png`） |
| 7.3 | v1.37 提示词链路抽检（画师权重串确定性拼接） | **PASS（日志零成本核验）** | 未主动发新付费请求（且观察到 20:19～20:26 后台存在角色分析调用）。直接展开本次 APK 运行期间 `20:14:05` 的真实 `生图` `200 成功` 日志（`21c_api_log_image_detail.png`），可见 `input` 字段开头**完整、原样包含**画风预设的画师权重串：`-5::artist_collaboration::, 3::artist:herohero_(higashi_no_dou)::, ::ginhaha, atdan, hoprosuke::, ...`，证明本地确定性拼接链路在真机已生效 |
| 7.4 | v1.37 `<think>` 剥离与视觉设定注入抽检 | **SKIP** | 本轮未发起新 LLM 规划请求，且当前《【窃天】》启用视觉设定为 0 条，无对应响应体可供核验 |
| 8 | 稳定性与日志汇总（`logcat` + `logcat -b crash`） | **PASS** | 20,586 行 logcat 与 crash buffer 中：`FATAL EXCEPTION` **0**、ANR **0**、crash buffer 命中 **0** |

---

## 三、发现的问题清单（按 P0 / P1 / P2 分级）

本轮验收**未发现 P0（崩溃/数据丢失/阻塞）或 P1（核心功能不可用/作用域误写）缺陷**。共记录 **5 项 P2 交互/视觉观察**：

### P2-1：柔雾伴读悬浮球展开为「阅」后，第二次点击未弹出阅读助手面板
- **复现步骤**：
  1. 进入《【窃天】》阅读页，点空白收起上下工具栏（`03_reader_immersive.png`）。
  2. 点击右侧贴边柔雾伴读悬浮球 `(1138, 2174)`，球体展开为深色实心「阅」球（`04_assistant_companion.png`）。
  3. 立即再次点击「阅」球 `(1131, 2174)`，等待 1.8 秒（`04b_assistant_opened.png`）。
- **实际表现**：画面无变化（PNG 字节数完全一致 `671,138`），数秒后自动缩回贴边柔雾态（`04c_orb_state.png`）。
- **影响**：阻碍了自动化脚本从悬浮球直接核验「伴读 ↔ 生图」分栏与「画这一幕」原地联动；需人工确认该手势是“单击触发存在延迟/点击热区偏移”还是特定机型手势冲突。
- **证据**：`03_reader_immersive.png`、`04_assistant_companion.png`、`04b_assistant_opened.png`、`04c_orb_state.png`

### P2-2：图库卡片标题下方正文摘要首字孤行换行
- **复现步骤**：智绘中心 → `图库` Tab。
- **实际表现**：卡片摘要显示为 `里` 后直接换行接 `……`（`08_center_gallery_tab.png`）。
- **建议**：对摘要做单行裁剪（`maxLines = 1, overflow = TextOverflow.Ellipsis`）或去掉首尾换行符。

### P2-3：「本书设置」抽屉当前生图方案 chip 右侧轻微裁切
- **复现步骤**：智绘中心右上角点击设置图标打开「本书设置」抽屉。
- **实际表现**：横向滚动列表中的选中项显示为 `No`（实际为 `NovelAI` 系列），贴近容器右缘（`10_book_settings_sheet.png`）。
- **建议**：打开抽屉时自动将当前选中 chip 滚动至可见区域（或左侧）。

### P2-4：「导演预设与 ST 模板」中 ST 卡片底部两个按钮视觉基线略不齐
- **复现步骤**：生图设置 → `导演预设与 ST 模板`。
- **实际表现**：左下「管理预设」（无边框文字按钮）与右侧「停用」（描边胶囊按钮）垂直中心有轻微高低差感（`15_director_presets_st.png`）。
- **建议**：统一使用 `Row(verticalAlignment = Alignment.CenterVertically)` 并对齐最小高度。

### P2-5：「关于与诊断」页「API 调用日志」行上下分隔线左缩进不一致
- **复现步骤**：设置首页 → `关于与诊断`。
- **实际表现**：「API 调用日志」行上、下两条分隔线左侧缩进到了文字边缘（未像其他列表项那样贯通卡片宽度），且与上方「启动时自动检查」间距略紧凑（`20_about_diagnostics.png`）。

---

## 四、logcat 稳定性结论

- **采集文件**：`app\build\outputs\device-test\20261220-v137-verify\logcat_full.txt`（20,586 行）、`logcat_crash.txt`（0 行）、`logcat_summary.txt`
- **统计结果**：
  - `FATAL EXCEPTION`：**0**
  - `ANR` (`com.mozhi.reader`)：**0**
  - `crash` buffer 命中 (`com.mozhi.reader`)：**0**
- **备注**：仅出现 1 条系统记录 `CleanupIncAot: appDiedLocked pkg=com.mozhi.reader isCrashing=false fromBinderDied=true`，发生时间为 `20:18:19.800`，对应本轮开始前主动执行的 `am force-stop com.mozhi.reader` 冷启动操作，非异常崩溃。

---

## 五、下一步修复与补测建议

1. **优先排查 P2-1（伴读悬浮球二次点击展开）**：核对悬浮球在“贴边半透明态 → 展开态 → 点击打开阅读助手”的点击拦截逻辑与自动收起计时器，确认真机手势体验顺畅后，补测「伴读 ↔ 生图」分栏切换、伴读「画这一幕」原地联动（Bug #3 / #4 / #7）。
2. **补测空态外路径**：在测试专用书或允许付费的前提下，构造 1 条含多角色 ST 字段的镜头详情与 1 条启用的本书视觉设定，补验 Bug #1（提示词编辑校验弹窗）及 v1.37 视觉设定注入 + `<think>` 剥离效果。
3. **打磨 4 处 P2 视觉细节**：图库摘要换行、本书设置方案 chip 自动滚入、ST 按钮垂直对齐、「关于与诊断」分隔线缩进。
4. **注意后台角色分析并发**：验收期间在 API 调用日志中看到 `20:19:05`～`20:26:32` 有连续 6 次后台角色档案提取调用（单次上行 `80.3 KB`，其中包含 1 次 `502 失败` 与 1 次切后台导致的 `IOException: Canceled`）。建议用户日常使用时按需开启「全书库自动分析角色」，以节省额度。
