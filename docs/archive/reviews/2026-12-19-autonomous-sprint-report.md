# MoRead v1.33 最终收口交付报告（2026-12-19）

- **仓库**：`D:\1_ze zhuan yong\日用软件开发\MoRead`
- **分支 / 最终 HEAD**：`develop` / `17c8e5a`（`fix(test): 修复全量单元测试回归与过时UI断言`）
- **真机**：Xiaomi 25102RKBEC（1200×2608，480 dpi，Android 17），序列号 `6e2aaa98`
- **验收方式**：自动化单测 + 治理门禁 + 双变体打包 + 真机保留数据覆盖安装与逐屏实测；全程**零付费 LLM / 生图请求**，未执行 `git push`
- **未跟踪内容**：`docs/reviews/` 保持未跟踪，未提交

---

## 一、提交时间线（`63ceb1f` → `17c8e5a`）

| 提交 | 时间 | 说明 |
| --- | --- | --- |
| `63ceb1f` | 2026-12-19 17:54 | feat(stpreset): 全面对齐智绘姬(st-chatu8)引擎、补齐Wire参数冻结并打通真实大预设 |
| `10b17cc` | 2026-12-19 18:29 | feat(ui): 优化生图设置分层/删Key确认、重构向导单选列表与快捷浮层选中态 |
| `c0e7d35` | 2026-12-19 18:31 | feat(ui): 接通图文EPUB导出选项与预估、精修创作/图库空态与详情状态栏避让 |
| `aae2b32` | 2026-12-19 18:33 | fix(ui): 修复文字封面列序、重复章号、作者云重叠与伴读悬浮球贴边表现 |
| `e269863` | 2026-12-19 18:43 | feat(ui): 重构智绘角色页层级/锁定按钮/建议去重与批量确认，打磨设定集细节 |
| `7efe467` | 2026-12-19 18:44 | Merge branch 'feature/v133-export-create' into develop |
| `11423e3` | 2026-12-19 18:44 | Merge branch 'feature/v133-characters-lore' into develop |
| `5a46f21` | 2026-12-19 18:44 | Merge branch 'feature/v133-settings-wizard' into develop |
| `17c8e5a` | 2026-12-19 19:44 | fix(test): 修复全量单元测试回归与过时UI断言（本轮） |

---

## 二、ST 智绘姬对齐 + v1.33 A/B/C/D 落地摘要

### ST 预设引擎对齐（`63ceb1f`）
- 全面对齐智绘姬（st-chatu8）引擎渲染链路，补齐 Wire 参数冻结，打通真实「大乘初期—正文文生图」预设（启用 49 / 总 65 条，135523 字符）。
- 真机实测：渲染预览合并 48 条启用条目为 15 条消息、约 131745 字（估算 ~65873 tokens），跳过统计（已停用 16 条 · 条件未命中 0 条）与重内容 Token 提醒均清晰展示，0 报错、无崩溃。

### A 线：图文导出与创作/图库（`c0e7d35`，`feature/v133-export-create`）
- 「制作图文小说」改为纸墨底部弹层 `BookExportSheet`：真实体积预估数据源 `BookExportEstimateSource`、EPUB 导出选项接入（`BookExportEpubOptions`）、唯一黑色主按钮「导出图文 EPUB」，其余三项降为带说明的次级列表；删除永久占位与假进度条。
- 精修智绘中心创作页 / 图库空态（`IllustrationCenterDraftStage`、`IllustrationCenterGalleryEmpty`）。
- 书籍详情顶部新增 `BookDetailStatusScrim` 纸墨渐变遮罩，滚动内容在状态栏区域被遮蔽，不再与时钟文字相压。

### B 线：角色页与设定集（`e269863`，`feature/v133-characters-lore`）
- 角色页信息架构分层：一级「角色 / 服装」黑实心分段、二级「全部 / 主角 / 配角 / AI 划分」文字标签页。
- 锁定动作按钮化（描边胶囊 + 锁图标），角色操作收进竖向更多按钮；角色自动分析建议去重、批量通过加重数量确认；设定集细节打磨。

### C 线：生图设置、向导与快捷浮层（`10b17cc`，`feature/v133-settings-wizard`）
- 全局「生图设置」按「生图接口方案 / 方案 / 服务商 / 连接参数 / API Key」分层，服务商改双列单选网格，删除 Key 改为红色描边危险操作；新书默认配图策略独立分组。
- 「开启『智绘阅读』」向导重构为单选列表（推荐徽标 + 选中描边），底部唯一主按钮「开启智绘阅读」与次级「稍后再说」。
- 阅读页「正文配图」快捷浮层统一选中态。

### D 线：存量问题修复（`aae2b32`）
- 书架无封面书籍改左侧书脊线 + 横排主标题/作者文字封面，过滤元数据前缀、列序纠正、底部避让进度徽章。
- 正在阅读卡只展示单章号；作者云增加避让/过滤，消除压字；伴读悬浮球贴边表现修正。

---

## 三、测试修复复核与全量单元测试

### 工作区 8 个测试/基线文件复核结论
无临时诊断残留，无 `@Ignore`，无断言弱化；全部为对齐新设计/新引擎契约的断言更新：

1. `ImageRecipeTest.kt` — negative 期望改为 `mergeUniqueTags("watermark", NEGATIVE_GENERIC_TAGS)`，对齐通用负向标签合并。
2. `ImagePlannerInstructionTest.kt` — 对齐新 planner 指令（`characterSlots` 契约、Danbooru-style tags、附加方向位于内置约束之后）。
3. `ImageWorkflowRequestContractTest.kt` — `plan(...)` 显式传 `useAdvancedRules = true`，对齐高级规则默认路径。
4. `IllustrationCenterLoreDialogsTest.kt` — 对齐 ST 预览合并统计 `v132_st_preview_merged_stats`、未知指令告警（`{@custom::abc@}`）与跳过统计；补充 `zh-rCN`/sdk35 配置。
5. `NovelAiIllustrationHostVisualTest.kt` — 对齐合并后单草稿（10..33「雨停了\n她回头」），并断言 `unmergedDrafts` 仍保留原始两段。
6. `ReaderEpubImageDialogTest.kt` — 保存弹层断言改用本地化字符串 `保存到相册 / 导出文件 / 分享`。
7. `ReaderIllustrationTaskNavigationTest.kt` — 容器改为可滚动列并在点击前 `performScrollTo()`，避免小屏高度下节点不可见。
8. `hardcoded-han-baseline.txt` — `feature/bookshelf/BookshelfHeader.kt` 基线 31 → 28（随 D 线修复收紧）。

### 全量测试结果（`:app:testDebugUnitTest --rerun`，2026-12-19 19:37–19:41）
- 构建：**BUILD SUCCESSFUL in 3m 45s**（仅重跑 testDebugUnitTest，其余任务增量复用）
- 解析 `app/build/test-results/testDebugUnitTest/TEST-*.xml`：

| 指标 | 数值 |
| --- | --- |
| 测试类数 | **697** |
| 用例总数 | **3938** |
| Failures | **0** |
| Errors | **0** |
| Skipped | 18（既有条件/环境跳过，含需设备或夹具的用例） |

### 门禁与提交
- `py -3 scripts/check_governance.py` → **PASS: MoRead governance (1852 source files)**
- `git -c core.safecrlf=false diff --check` → 退出码 0，无空白错误
- 仅暂存 `app/` 提交：`17c8e5a fix(test): 修复全量单元测试回归与过时UI断言`（8 files changed, 71 insertions(+), 25 deletions(-)）；`docs/reviews/` 保持未跟踪；**未 push**。

---

## 四、双变体 APK 构建

| 变体 | 路径 | 大小（字节） | 修改时间 | SHA-256 |
| --- | --- | --- | --- | --- |
| Performance | `app\build\outputs\apk\performance\app-performance.apk` | 29,210,167 | 2026-12-19 19:48:26 | `6AD8661DB0680A5395F8F2AC4D753E655F3A565D006A2683181A32F6164B2D59` |
| Debug | `app\build\outputs\apk\debug\app-debug.apk` | 67,351,087 | 2026-12-19 19:49:39 | `EF8235DED81E6E0180DBE8B8EBBC73EC32BFE87F2B1AE481E44C8D401AA7F0DF` |

- `:app:assemblePerformance`：BUILD SUCCESSFUL in 3m 44s（54 tasks: 22 executed, 4 from cache, 28 up-to-date）
- `:app:assembleDebug`：BUILD SUCCESSFUL in 1m 07s（43 tasks: 18 executed, 25 up-to-date）

---

## 五、真机保留数据覆盖安装与冒烟验收

### 安装
- `adb logcat -c` 后执行 `adb install -r app\build\outputs\apk\performance\app-performance.apk` → **Success**
- `dumpsys package com.mozhi.reader`：`versionName=1.29.0`，`versionCode=126`，`lastUpdateTime=2026-12-19 19:49:54`
- 本地数据完整保留：书架 9 本、阅读进度/统计（当月 10h28m、14 天、9 本、AI 对话 4）、角色 14 与 43 条待确认建议、设定集、生图方案/Key 均在。

### 逐项验收结果

| 验收项 | 结论 | 证据截图（`app\build\outputs\device-test\20261219-v133-final\`） |
| --- | --- | --- |
| **ST 大乘预设预览（重点）** | **PASS**。设定集 → 整章多图模板（ST）显示「大乘初期—正文文生图 · 49 条启用 / 共 65 条」；ST 预设管理显示「启用 49 / 总 65 条 · 共 135523 字符 / 合并前启用 135523 字（约 67762 tokens）」；预览渲染弹窗清晰显示「发送 15 条消息（由 48 条启用条目合并）· 约 131745 字（估算 ~65873 tokens）」「跳过统计：已停用 16 条 · 条件未命中 0 条」「当前启用内容较重…节省 Token」重内容提醒；仅 1 条数据级告警「变量「彩蛋开关」未定义」。**0 报错、无崩溃、无 ANR**。 | `05-lore-tab.png`、`06-director-presets.png`、`07-presets-scrolled.png`、`08-st-preset-manager.png`、`09-st-preview-dialog-top.png` |
| **制作图文小说导出弹层** | **PASS**。纸墨底部弹层（拖动手柄 + 圆角米白卡片）；无永久假进度条，体积预估真实显示「约 5.5 MB · 0 张插图」；唯一黑色主按钮「导出图文 EPUB」；次级列表三项带一句说明与右箭头（导出插图画册 ZIP · 仅打包已采用插图 / 导出单书迁移 ZIP · 含书籍元数据与封面 / 校验并预览单书迁移 ZIP · 只校验文件并预览内容）；章节范围「当前：全书 1–196 章」与控件一致。 | `11-export-sheet.png` |
| **书籍详情顶部状态栏避让** | **PASS**。首屏标题栏/返回/编辑/书签位于状态栏下方；滚动后内容经 `BookDetailStatusScrim` 遮蔽，可读文字在状态栏以下，「19:51」时钟不被压字（遮罩顶部仅约 2% 透明度残影，无碰撞）。 | `01-book-detail.png`、`02-book-detail-scrolled.png`、`03-book-detail-bottom.png` |
| **智绘中心 4-Tab + 齿轮抽屉** | **PASS**。顶部固定 创作 / 图库 / 角色 / 设定集 四 Tab，右上齿轮「本书设置」打开底部抽屉（当前生图方案、方案横滑胶囊、本书自动化与角色分析/重新配置/设为新书默认、本书单独设置、高级创作折叠）。 | `04-illustration-center.png`、`05-lore-tab.png`、`14-illustration-settings-drawer.png` |
| **创作页** | **PASS**。5 步流程条（选段/分镜/审核/生成/采用）、已选正文空态卡片、底部唯一主按钮「本章智能配图」（空态禁用态）、方案/视觉设定/角色锁定入口层级清晰，无裁切重叠。 | `12-illustration-create.png` |
| **图库页** | **PASS**。全部图片 / 按章相册 / 生图队列 5 分段；空态插画 + 引导文案 +「去创作」次级按钮，无异常。 | `04-illustration-center.png` |
| **角色页** | **PASS**。一级「角色 14 / 服装 0」黑实心分段；「按剧情记外貌」开关 + 立即更新；二级筛选「全部 14 / 主角 2 / 配角 12 / AI 划分」；「角色自动分析 43」可展开；「固定外貌」配「一键锁定全部（8）/ 新增人物」描边胶囊；每张角色卡锁定为带锁图标的描边按钮 + 竖向更多，层级与操作明确。 | `13-illustration-characters.png` |
| **全局「生图设置」** | **PASS**。入口：本书设置 → 管理方案；「生图接口方案 / 方案 / 服务商 / 连接参数 / API Key / 新书默认配图策略」清晰分层；服务商双列单选网格带选中对勾（NovelAI 已选中）；删除 Key 为红色描边危险按钮、替换输入框 + 置灰保存；方案胶囊行可横滑，滑动后完整显示选中项「✓ NovelAI4.5」。 | `15-imagegen-settings.png`、`15b-imagegen-settings-chips-scrolled.png` |
| **智绘阅读向导** | **PASS**。「开启『智绘阅读』」弹层：第 1 步画风与预设分区清晰；提示词预设改为单选列表（跟随模型自动选择带「推荐」徽标，Tag 词组风格选中描边）；底部唯一主按钮「开启智绘阅读」+ 次级「稍后再说」（本次点「稍后再说」关闭，未改动数据）。 | `16-setup-wizard.png` |
| **存量修复抽检：书架文字封面与章号** | **PASS**。无封面书籍文字封面正常横排（「疯狂水世界 / 六位帝皇玩」「仙侠世界的和平之梦 / 君が来た」），无元数据前缀、无错列裁切；正在阅读卡「南琴梨 · 第13章 不要走」仅单章号，无重复章号。 | `00-launch.png`、`17-bookshelf-home.png`、`18-current.png` |
| **存量修复抽检：统计页作者云** | **PASS**。作者云 8 位作者（六位帝皇玩、多情石榴、연습용더미、漆黑烈焰使、南琴梨、君が来た、才不是足控、fark2026）按字号呈现，文字无压字重叠，无文件名式超长作者名。 | `19-stats-page.png`、`20-stats-authors.png`、`21-stats-authors2.png` |

### LOG 结论
- `adb logcat -d` 全量检索：**FATAL EXCEPTION = 0，ANR = 0**；`logcat -b crash` 中 **com.mozhi.reader 相关崩溃 = 0**；应用进程存活（pid 11834）。
- 备注：crash 缓冲区存在一条无关第三方应用 `hello.litiaotiao.app` 的 SIGABRT（19:55:35，系统 `BLASTBufferQueue` / Vulkan 图形层 `status=-24`），与 MoRead 无关，未计入本应用验收。
- 结论证据文件：`app\build\outputs\device-test\20261219-v133-final\logcat-summary.txt`。

### 观察（非阻塞，不触发返工）
- 「方案」横滑胶囊行在初始位置会截断右侧选中项（本书设置抽屉与全局生图设置均同），可横向滑动完整露出；如后续迭代可加右侧渐隐提示，不影响功能与验收。

---

## 六、结论

- 全仓单元测试 **697 类 / 3938 用例，0 failures / 0 errors**；治理门禁 PASS（1852 源文件），diff --check 干净。
- Performance 与 Debug 双变体均构建成功，SHA-256 已记录。
- 真机保留数据覆盖安装成功，ST 大乘预设预览、图文导出弹层、智绘中心 4-Tab 与设置/向导/角色/创作/图库、存量修复逐项通过，**0 崩溃、0 ANR、零付费请求**。
- 最终提交 `17c8e5a` 位于本地 `develop`，**未执行 `git push`**。